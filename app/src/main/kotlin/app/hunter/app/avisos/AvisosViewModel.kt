package app.hunter.app.avisos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.hunter.app.BuildConfig
import app.hunter.app.HunterApp
import app.hunter.nav.LatLon
import app.hunter.nav.avisos.AvisoComunitario
import app.hunter.nav.avisos.TipoAviso
import app.hunter.nav.avisos.Voto
import app.hunter.nav.avisos.comoPerigoPonto
import app.hunter.nav.avisos.quadradosParaBusca
import app.hunter.nav.perigos.PerigoStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Avisos da comunidade no mapa: busca periódica (com ETag por quadrado, no máximo 4 quadrados, só em memória), criação e voto.
 * Falha de rede nunca apaga o que já foi recebido: a lista fica e [desatualizado] marca os pinos como antigos.
 * Tudo roda em [dispatcher] (a thread principal em produção), então o estado não precisa de trava. Posição não vai para log.
 */
class AvisosViewModel(
    private val api: AvisosApi,
    private val clock: () -> Long = System::currentTimeMillis,
    dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val intervaloMs: Long = 60_000,
    /** Sem posição (GPS ainda não respondeu): tenta de novo antes do intervalo cheio. */
    private val semPosicaoMs: Long = 10_000,
    private val raioKm: Double = RAIO_BUSCA_KM,
    /** Recebe cada lista publicada (a fábrica a repassa ao [PerigoStatus.comunidade] para a voz do serviço de navegação). */
    private val aoPublicar: (List<AvisoComunitario>) -> Unit = {},
) : ViewModel() {

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private val _avisos = MutableStateFlow<List<AvisoComunitario>>(emptyList())

    /** Avisos ativos dos quadrados buscados (mais os criados ou votados agora), sem repetição. */
    val avisos: StateFlow<List<AvisoComunitario>> = _avisos.asStateFlow()

    private val _desatualizado = MutableStateFlow(false)

    /** A última rodada falhou em algum quadrado: a lista é a anterior e os pinos aparecem como antigos. */
    val desatualizado: StateFlow<Boolean> = _desatualizado.asStateFlow()

    private val _mensagem = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** Resultado de avisar/votar em português ("Aviso enviado", "Chegue perto para confirmar"...), para mostrar uma vez. */
    val mensagem: SharedFlow<String> = _mensagem.asSharedFlow()

    private val _enviando = MutableStateFlow(false)

    /** Um aviso ou voto está a caminho: os botões ficam desligados (evita toque duplo). */
    val enviando: StateFlow<Boolean> = _enviando.asStateFlow()

    private val porQuadrado = LinkedHashMap<String, List<AvisoComunitario>>()
    private val etags = HashMap<String, String>()
    private var polling: Job? = null

    /** Muda a cada [limpar] (saída da conta): resposta de escrita que chega depois é de outra sessão e é descartada. */
    private var geracao = 0

    /** Agora (ms) do relógio do ViewModel; a tela usa para "há N min" e o anel de antigo. */
    fun agoraMs(): Long = clock()

    /** Busca só no raio em volta de [centro] (sem rota). */
    fun iniciarPolling(centro: () -> Pair<Double, Double>?) = iniciarPolling(centro) { emptyList() }

    /**
     * Busca já e depois a cada [intervaloMs] em volta de [centro] (lat, lon); substitui um polling anterior.
     * [rotaAdiante]: pontos da rota à frente (navegando, ver `pontosDaRotaAdiante`); os quadrados deles também entram,
     * sempre no máximo 4 por rodada. Vazio = só o raio em volta do centro.
     */
    fun iniciarPolling(centro: () -> Pair<Double, Double>?, rotaAdiante: () -> List<LatLon>) {
        polling?.cancel()
        polling = scope.launch {
            while (isActive) {
                val c = centro()
                if (c == null) {
                    delay(semPosicaoMs)
                    continue
                }
                buscar(c.first, c.second, rotaAdiante())
                delay(intervaloMs)
            }
        }
    }

    fun parar() {
        polling?.cancel()
        polling = null
    }

    /** Saiu da conta (ou o servidor não está configurado): para e esquece tudo. */
    fun limpar() {
        geracao++
        parar()
        porQuadrado.clear()
        etags.clear()
        _desatualizado.value = false
        publicar()
    }

    private suspend fun buscar(lat: Double, lon: Double, rota: List<LatLon>) {
        val cells = quadradosParaBusca(lat, lon, raioKm, rota)
        var falhou = false
        for (cell in cells) {
            val r = try {
                api.listar(cell, etags[cell])
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ResultadoLista.Falha("erro")
            }
            when (r) {
                is ResultadoLista.Novo -> {
                    porQuadrado[cell] = r.avisos
                    if (r.etag.isNullOrBlank()) etags.remove(cell) else etags[cell] = r.etag
                }
                ResultadoLista.NaoMudou -> {}
                ResultadoLista.SemSessao, is ResultadoLista.Falha -> falhou = true
            }
        }
        // Só os quadrados de agora ficam em memória (o ETag de um quadrado esquecido também sai, para não receber 304 sem lista).
        val manter = cells.toSet()
        porQuadrado.keys.retainAll(manter)
        etags.keys.retainAll(manter)
        _desatualizado.value = falhou
        publicar()
    }

    /** [rumo]: o do aparelho andando (ver [rumoParaEnviar]); null manda o aviso sem rumo. */
    fun avisar(tipo: TipoAviso, lat: Double, lon: Double, rumo: Int? = null) {
        if (_enviando.value) return
        val minha = geracao
        scope.launch {
            _enviando.value = true
            try {
                val r = escrever { api.criar(tipo, lat, lon, rumo) }
                if (minha != geracao) return@launch
                when (r) {
                    is ResultadoEscrita.Ok -> {
                        r.aviso?.let(::guardar)
                        emitir(if (r.existente) AVISO_MSG_EXISTENTE else AVISO_MSG_ENVIADO)
                    }
                    else -> emitir(textoDoErro(r))
                }
            } finally {
                _enviando.value = false
            }
        }
    }

    /** [lat]/[lon] é a posição do aparelho (o servidor confere os 2 km). */
    fun votar(id: String, voto: Voto, lat: Double, lon: Double) {
        if (_enviando.value) return
        val minha = geracao
        scope.launch {
            _enviando.value = true
            try {
                val r = escrever { api.votar(id, voto, lat, lon) }
                if (minha != geracao) return@launch
                when (r) {
                    is ResultadoEscrita.Ok -> when {
                        r.removido -> {
                            remover(id)
                            emitir(AVISO_MSG_REMOVIDO)
                        }
                        else -> {
                            r.aviso?.let(::guardar)
                            emitir(if (voto == Voto.SIM) AVISO_MSG_CONFIRMADO else AVISO_MSG_DESMENTIDO)
                        }
                    }
                    is ResultadoEscrita.Falha -> if (r.motivo == "http_404") {
                        remover(id)
                        emitir(AVISO_MSG_SUMIU)
                    } else {
                        emitir(textoDoErro(r))
                    }
                    else -> emitir(textoDoErro(r))
                }
            } finally {
                _enviando.value = false
            }
        }
    }

    private suspend fun escrever(bloco: suspend () -> ResultadoEscrita): ResultadoEscrita = try {
        bloco()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ResultadoEscrita.Falha("erro")
    }

    private fun textoDoErro(r: ResultadoEscrita): String = when (r) {
        is ResultadoEscrita.Espera -> textoEspera(r.segundos)
        ResultadoEscrita.Suspenso -> AVISO_MSG_SUSPENSO
        ResultadoEscrita.SemSessao -> AVISO_MSG_SEM_SESSAO
        ResultadoEscrita.Longe -> AVISO_MSG_LONGE
        is ResultadoEscrita.Falha -> when (r.motivo) {
            "indisponivel_temporario" -> AVISO_MSG_INDISPONIVEL
            "sem_rede" -> AVISO_MSG_SEM_REDE
            else -> AVISO_MSG_FALHOU // 400, 404 na criação, resposta inválida...: não é culpa da internet
        }
        is ResultadoEscrita.Ok -> AVISO_MSG_ENVIADO
    }

    /** Põe (ou troca, no mesmo lugar) o aviso no quadrado do seu id. */
    private fun guardar(a: AvisoComunitario) {
        val cell = quadradoDoId(a.id) ?: return
        val atual = porQuadrado[cell].orEmpty()
        porQuadrado[cell] = if (atual.any { it.id == a.id }) atual.map { if (it.id == a.id) a else it } else atual + a
        publicar()
    }

    private fun remover(id: String) {
        for (cell in porQuadrado.keys.toList()) {
            porQuadrado[cell] = porQuadrado[cell].orEmpty().filter { it.id != id }
        }
        publicar()
    }

    private fun publicar() {
        _avisos.value = porQuadrado.values.flatten().distinctBy { it.id }
        aoPublicar(_avisos.value)
    }

    private fun emitir(texto: String) {
        _mensagem.tryEmit(texto)
    }

    override fun onCleared() {
        scope.cancel()
    }
}

/** Uso: `viewModel<AvisosViewModel>(factory = avisosViewModelFactory(app))`. A identidade vai só no token do Firebase. */
fun avisosViewModelFactory(app: HunterApp): ViewModelProvider.Factory = viewModelFactory {
    initializer {
        val gateway = app.account.gateway
        AvisosViewModel(
            AvisosClient(BuildConfig.NEARBY_URL, { forceRefresh -> gateway.idToken(forceRefresh) }),
            // Voz: o serviço de navegação lê o singleton (mesmo processo), sem depender do ViewModel da tela.
            aoPublicar = { lista -> PerigoStatus.definirComunidade(lista.map { it.comoPerigoPonto() }) },
        )
    }
}
