package app.hunter.nav.perigos

import app.hunter.model.TrackPoint
import app.hunter.nav.LatLon
import app.hunter.nav.NavUiState
import app.hunter.nav.UrlConnectionHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/** Estado dos avisos visível para a UI e o serviço (mesmo processo → singleton, como o [app.hunter.nav.NavStatus]). */
object PerigoStatus {
    private val _alerta = MutableStateFlow<AlertaPerigo?>(null)
    /** Próximo perigo à frente (cartão do mapa); nulo quando não há. */
    val alerta: StateFlow<AlertaPerigo?> = _alerta.asStateFlow()
    fun publicar(a: AlertaPerigo?) { _alerta.value = a }

    private val _categorias = MutableStateFlow(CategoriaPerigo.padrao())
    /** Categorias ligadas (padrão: todas menos "Pontos de atenção"). A UI de configurações grava aqui e persiste nas preferências. */
    val categorias: StateFlow<Set<CategoriaPerigo>> = _categorias.asStateFlow()
    fun definirCategorias(c: Set<CategoriaPerigo>) { _categorias.value = c }

    private val _comunidade = MutableStateFlow<List<PerigoPonto>>(emptyList())
    /**
     * Avisos da comunidade já convertidos ([app.hunter.nav.avisos.comoPerigoPonto]) para a voz e o cartão. O app publica aqui a
     * cada busca (60 s, mapa à vista ou navegando) e esvazia ao sair da conta; o serviço lê sem depender da UI.
     */
    val comunidade: StateFlow<List<PerigoPonto>> = _comunidade.asStateFlow()
    fun definirComunidade(l: List<PerigoPonto>) { _comunidade.value = l }

    @Volatile private var repo: PerigoRepositorio? = null
    /** Nulo até [iniciar] (a Application chama); sem ele, tudo vira no-op. */
    val repositorio: PerigoRepositorio? get() = repo

    /** Cria o repositório com cache em [dirCache] e o Overpass como fonte. Chamar uma vez, na Application. */
    fun iniciar(
        dirCache: File,
        versaoApp: String = "0",
        /** Pardal (radares/lombadas/pontos de atenção baixados); nulo = só Overpass. */
        local: PardalSource? = null,
        pardalAtivo: () -> Boolean = { true },
        /** Deixa o app envolver a fonte do Overpass (proxy com queda para os espelhos); padrão: a fonte como está. */
        envolverFonte: (PerigoSource) -> PerigoSource = { it },
    ) {
        if (repo != null) return
        val cache = ArquivoPerigoCache(dirCache)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        // Limpeza de arquivos antigos fora da thread principal.
        scope.launch(Dispatchers.IO) { runCatching { cache.limpar(System.currentTimeMillis()) } }
        repo = PerigoRepositorio(
            source = envolverFonte(
                OverpassPerigoSource(
                    UrlConnectionHttp(userAgent = userAgent(versaoApp), connectTimeoutMs = 6_000, readTimeoutMs = 25_000, attempts = 1),
                ),
            ),
            cache = cache,
            scope = scope,
            local = local,
            pardalAtivo = pardalAtivo,
        )
    }

    /** Quem quiser saber de cada posição válida do serviço (o app liga o gatilho de download do Pardal aqui). */
    @Volatile var aoPosicaoValida: ((Double, Double) -> Unit)? = null

    /** Identificação para os servidores públicos do Overpass (política de uso justo pede um contato). */
    fun userAgent(versaoApp: String) = "Rumo/$versaoApp (app de navegação para motos; https://github.com/arthurbritol/rumo)"
}

/**
 * Roda a checagem de proximidade a ~1 Hz no fluxo de posição que o serviço já tem (nenhum listener de GPS novo):
 * pede quadrados ao repositório (mudança de quadrado e rota nova), calcula o alvo e devolve o que falar.
 */
class PerigoMonitor(
    private val repo: PerigoRepositorio?,
    private val categorias: () -> Set<CategoriaPerigo> = { PerigoStatus.categorias.value },
    private val publicar: (AlertaPerigo?) -> Unit = PerigoStatus::publicar,
    private val agora: () -> Long = System::currentTimeMillis,
    private val perigos: () -> List<PerigoPonto> = { repo?.perigos?.value.orEmpty() },
    /** Avisos da comunidade (lista à parte: os pinos do mapa não os recebem). */
    private val comunidade: () -> List<PerigoPonto> = { PerigoStatus.comunidade.value },
) {
    private val avisador = AvisadorDePerigos()
    private var ultimoCalculo = Long.MIN_VALUE / 2
    private var ultimaTentativa = agora()
    private var versaoRota = -1
    private var alongDaJanela = 0.0
    private var estavaAtivo = false

    private var listaOrigem: List<PerigoPonto>? = null
    private var listaComunidade: List<PerigoPonto>? = null
    private var listaCategorias: Set<CategoriaPerigo>? = null
    private var listaFiltrada: List<PerigoPonto> = emptyList()
    private var fixosFiltrados: List<PerigoPonto> = emptyList()
    private var comunidadeLigada: List<PerigoPonto> = emptyList()

    /** @return frases a falar (pode ser vazio). */
    fun onPoint(p: TrackPoint, nav: NavUiState): List<String> {
        val t = agora()
        if (t - ultimoCalculo < INTERVALO_MS) return emptyList()
        ultimoCalculo = t

        // Sem nenhuma categoria ligada não há motivo para consultar a rede. O serviço só roda navegando/gravando: 3x3.
        // Os avisos da comunidade não vêm do repositório: só eles ligados não justificam buscar perigos fixos.
        val ligado = categorias().any { it != CategoriaPerigo.COMUNIDADE }
        if (ligado) repo?.aoMudarPosicao(p.latitude, p.longitude, amplo = true)
        if (ligado) PerigoStatus.aoPosicaoValida?.invoke(p.latitude, p.longitude)
        if (ligado && t - ultimaTentativa >= RETENTAR_MS) { ultimaTentativa = t; repo?.tentarDeNovo() }
        val route = nav.route
        // Janela de ~25 km à frente: ao iniciar/recalcular a rota e de novo a cada 10 km andados.
        if (ligado && nav.active && route != null) {
            val along = nav.progress?.alongM ?: 0.0
            if (nav.routeVersion != versaoRota || along - alongDaJanela >= REPOR_JANELA_M) {
                versaoRota = nav.routeVersion
                alongDaJanela = along
                repo?.aoNavegar(route, along)
            }
        }
        if (nav.active != estavaAtivo) { estavaAtivo = nav.active; avisador.reset() }

        val acc = p.accuracyM
        val lista = filtrados(perigos(), comunidade(), t)
        if (lista.isEmpty() || (acc != null && acc > PRECISAO_MAX_M)) {
            publicar(null)
            return emptyList()
        }
        val progress = nav.progress
        val naRota = nav.active && route != null && progress != null && !progress.offRoute && !nav.rerouting && !nav.arrived
        val r = avisador.atualizar(
            aqui = LatLon(p.latitude, p.longitude),
            rumoGraus = p.bearingDeg?.toDouble(),
            velocidadeMps = (p.speedMps ?: 0f).toDouble(),
            rota = if (naRota) route else null,
            alongM = if (naRota) progress?.alongM else null,
            perigos = lista,
        )
        publicar(r.alerta)
        return r.falas
    }

    /** Fim da viagem: limpa o cartão e a memória de "já avisei". */
    fun encerrar() {
        avisador.reset()
        publicar(null)
    }

    /** Perigos fixos das categorias ligadas mais os avisos da comunidade ainda válidos em [t] (vencido nunca fala). */
    private fun filtrados(todos: List<PerigoPonto>, daComunidade: List<PerigoPonto>, t: Long): List<PerigoPonto> {
        val cats = categorias()
        if (todos !== listaOrigem || daComunidade !== listaComunidade || cats != listaCategorias) {
            listaOrigem = todos
            listaComunidade = daComunidade
            listaCategorias = cats
            fixosFiltrados = todos.filter { it.tipo.categoria in cats && it.tipo.categoria != CategoriaPerigo.COMUNIDADE }
            comunidadeLigada = if (CategoriaPerigo.COMUNIDADE in cats) daComunidade else emptyList()
            listaFiltrada = if (comunidadeLigada.isEmpty()) fixosFiltrados else fixosFiltrados + comunidadeLigada
        }
        if (comunidadeLigada.none { vencido(it, t) }) return listaFiltrada
        return fixosFiltrados + comunidadeLigada.filterNot { vencido(it, t) }
    }

    private fun vencido(p: PerigoPonto, t: Long): Boolean = p.validoAteMs?.let { t >= it } ?: false

    private companion object {
        const val INTERVALO_MS = 900L
        const val RETENTAR_MS = 5 * 60_000L
        const val REPOR_JANELA_M = 10_000.0
        const val PRECISAO_MAX_M = 100f
    }
}
