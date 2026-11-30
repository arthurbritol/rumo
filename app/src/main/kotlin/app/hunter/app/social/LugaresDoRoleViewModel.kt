package app.hunter.app.social

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.hunter.nav.lugares.Lugar
import app.hunter.nav.lugares.LugarComDistancia
import app.hunter.nav.lugares.LugarRepositorio
import app.hunter.nav.lugares.ResultadoLugares
import app.hunter.nav.lugares.TipoLugar
import app.hunter.nav.lugares.centroDoGrupo
import app.hunter.nav.lugares.distanciaKm
import app.hunter.nav.lugares.faixasAceitas
import app.hunter.nav.lugares.filtrarOrdenar
import app.hunter.nav.lugares.menorOrcamento
import app.hunter.social.LiveLocation
import app.hunter.social.Member
import app.hunter.social.MemberState
import app.hunter.social.NoReach
import app.hunter.social.RolePlan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Situação da seção "Sugestões para o rolê". */
enum class EstadoLugares { SEM_ALCANCE, SEM_ORCAMENTO, SEM_POSICAO, CARREGANDO, OK, VAZIO, ERRO, OFFLINE }

/**
 * Estado das sugestões. [selecionadoId]: cartão escolhido (lista e toque no mapa compartilham); some quando o lugar sai de [itens].
 * [menorOrcamento]: o valor usado para as faixas aceitas ("Para o menor orçamento do grupo: R$ X").
 */
data class LugaresUi(
    val estado: EstadoLugares,
    val itens: List<LugarComDistancia>,
    val raioKm: Double,
    val podeAmpliar: Boolean,
    val tipo: TipoLugar?,
    val menorOrcamento: Double?,
    val selecionadoId: String? = null,
)

/** Posições ao vivo dos participantes que aceitaram (só quem compartilha, coordenada válida e não expirada); o resto é ignorado. */
fun posicoesDosParticipantes(members: List<Member>, aoVivo: Map<String, LiveLocation>, agora: Long): List<Pair<Double, Double>> =
    members.asSequence()
        .filter { it.state == MemberState.ACCEPTED }
        .mapNotNull { aoVivo[it.uid] }
        .filter { it.isValid() && !it.isExpired(agora) }
        .map { it.latitude to it.longitude }
        .toList()

/**
 * Sugestões de lugares do rolê aberto: centro (média das posições dos amigos ao vivo e da própria), raio em passos
 * 25 → 50 → 100 km → alcance do rolê, menor orçamento → faixas aceitas.
 *
 * Refaz a busca só quando o centro andou mais de [MOVIMENTO_MIN_KM] do último buscado, ou o menor orçamento ou o alcance mudou;
 * filtrar por tipo e selecionar não vão ao repositório. Uma busca nova cancela a anterior.
 *
 * [aoVivo]: posições ao vivo por uid (no app, `SocialViewModel.activeFriendsOnRoad.value`). [semRede]: sem conexão, só cache.
 * [scope] existe para os testes (padrão: `viewModelScope`).
 */
class LugaresDoRoleViewModel(
    private val repo: LugarRepositorio,
    scope: CoroutineScope? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val aoVivo: () -> Map<String, LiveLocation> = { emptyMap() },
    private val semRede: () -> Boolean = { false },
) : ViewModel() {
    private val scope: CoroutineScope = scope ?: viewModelScope

    private val _ui = MutableStateFlow(LugaresUi(EstadoLugares.SEM_ALCANCE, emptyList(), 0.0, false, null, null))
    val ui: StateFlow<LugaresUi> = _ui.asStateFlow()

    private var job: Job? = null
    /** Sobe a cada busca nova ou parada; só a busca da geração atual publica. */
    private var geracao = 0
    private var alcance: Double? = null
    private var menor: Double? = null
    /** Centro da última busca. */
    private var centro: Pair<Double, Double>? = null
    private var raio = 0.0
    private var tipo: TipoLugar? = null
    private var selecionado: String? = null
    private var lugares: List<Lugar> = emptyList()
    /** Situação da busca: CARREGANDO, OK, ERRO, OFFLINE ou um dos "sem ..." (VAZIO sai do OK sem itens). */
    private var situacao = EstadoLugares.SEM_ALCANCE
    /** Varredura interrompida por [pausar]; a próxima [atualizar] ou [tentarNovamente] a refaz. */
    private var pausado = false

    /** Como o outro, com as posições dos participantes vindas de [aoVivo]. */
    fun atualizar(members: List<Member>, plan: RolePlan, propria: Pair<Double, Double>?) =
        atualizar(members, plan, posicoesDosParticipantes(members, aoVivo(), clock()), propria)

    fun atualizar(members: List<Member>, plan: RolePlan, posicoes: List<Pair<Double, Double>>, propria: Pair<Double, Double>?) {
        val reach = plan.suggestedReachKm?.takeIf { it.isFinite() && it > 0.0 }
        val m = menorOrcamento(members.filter { it.state == MemberState.ACCEPTED }.map { it.budget })
        if (reach == null) {
            parar(if (plan.noReach == NoReach.NO_BUDGETS) EstadoLugares.SEM_ORCAMENTO else EstadoLugares.SEM_ALCANCE, m)
            return
        }
        if (m == null) {
            parar(EstadoLugares.SEM_ORCAMENTO, null)
            return
        }
        // A posição do próprio aparelho entra na média junto com a dos amigos ao vivo (aoVivo só traz amigos: sem duplicar).
        val c = centroDoGrupo(if (propria != null) posicoes + propria else posicoes, null)
        if (c == null) {
            parar(EstadoLugares.SEM_POSICAO, m)
            return
        }
        val anterior = centro
        val antes = alcance
        val mudouAlcance = antes == null || abs(reach - antes) > TOLERANCIA_ALCANCE_KM
        // Depois de ERRO/OFFLINE, com rede de novo, tenta outra vez mesmo sem mudança.
        val repetir = ((situacao == EstadoLugares.ERRO || situacao == EstadoLugares.OFFLINE) && !semRede()) || pausado
        val refazer = anterior == null || mudouAlcance || m != menor || repetir ||
            distanciaKm(anterior.first, anterior.second, c.first, c.second) > MOVIMENTO_MIN_KM
        if (!refazer) return
        if (mudouAlcance) {
            // Mantém o raio que o usuário ampliou; só corta se o alcance novo ficou abaixo dele.
            raio = maxOf(raio, proximoPasso(0.0, reach)).coerceAtMost(reach)
            alcance = reach
        }
        menor = m
        centro = c
        buscar()
    }

    /** "Ver mais longe": próximo passo do raio, até o alcance do rolê. */
    fun ampliar() {
        val r = alcance ?: return
        if (centro == null || raio >= r) return
        raio = proximoPasso(raio, r)
        buscar()
    }

    /** Refaz a busca no raio atual (ex.: depois de ERRO ou OFFLINE). Sem busca anterior, não faz nada. */
    fun tentarNovamente() {
        if (centro == null || alcance == null) return
        buscar()
    }

    /** Rolê fechado (ou ainda sem participantes): cancela a busca e volta ao estado inicial. */
    fun parar() = parar(EstadoLugares.SEM_ALCANCE, null)

    /**
     * App saiu da tela: cancela a varredura em andamento, mantendo itens parciais e seleção. A próxima [atualizar] (ou
     * [tentarNovamente]) refaz a busca. Sem varredura em andamento, não faz nada.
     */
    fun pausar() {
        if (job?.isActive != true) return
        job?.cancel()
        job = null
        geracao++
        pausado = true
    }

    fun filtrar(tipo: TipoLugar?) {
        this.tipo = tipo
        publicar()
    }

    fun selecionar(id: String?) {
        selecionado = id
        publicar()
    }

    private fun buscar() {
        val c = centro ?: return
        val r = raio
        job?.cancel()
        pausado = false
        val minha = ++geracao
        situacao = EstadoLugares.CARREGANDO
        publicar()
        job = scope.launch {
            val res = repo.carregar(c.first, c.second, r, offline = semRede()) { parcial ->
                // Uma varredura cancelada/substituída nunca escreve por cima da nova.
                if (minha == geracao) {
                    lugares = parcial
                    publicar()
                }
            }
            if (minha != geracao) return@launch
            when (res) {
                is ResultadoLugares.Ok -> {
                    lugares = res.lugares
                    situacao = if (res.incompleto) EstadoLugares.OFFLINE else EstadoLugares.OK
                }
                ResultadoLugares.Erro -> {
                    lugares = emptyList()
                    situacao = EstadoLugares.ERRO
                }
            }
            publicar()
        }
    }

    private fun parar(estado: EstadoLugares, m: Double?) {
        job?.cancel()
        geracao++
        job = null
        pausado = false
        alcance = null
        centro = null
        raio = 0.0
        lugares = emptyList()
        menor = m
        situacao = estado
        publicar()
    }

    private fun publicar() {
        val c = centro
        val m = menor
        val itens = if (c != null && m != null) filtrarOrdenar(lugares, c.first, c.second, raio, faixasAceitas(m), tipo) else emptyList()
        val estado = if (situacao == EstadoLugares.OK && itens.isEmpty()) EstadoLugares.VAZIO else situacao
        selecionado = selecionado?.takeIf { id -> itens.any { it.lugar.id == id } }
        val r = alcance
        _ui.value = LugaresUi(estado, itens, raio, r != null && raio < r, tipo, m, selecionado)
    }

    companion object {
        /** Quanto o centro precisa andar (km) para refazer a busca. */
        const val MOVIMENTO_MIN_KM = 2.0
        /** Variação do alcance sugerido (km) abaixo da qual ele conta como o mesmo. */
        const val TOLERANCIA_ALCANCE_KM = 0.5
        /** Passos de "ver mais longe" (km); o último passo é sempre o alcance do rolê. */
        val PASSOS_KM = listOf(25.0, 50.0, 100.0)

        /** Próximo raio depois de [atual]: o primeiro passo maior, ou o [alcance] quando nenhum passo cabe abaixo dele. */
        fun proximoPasso(atual: Double, alcance: Double): Double =
            PASSOS_KM.firstOrNull { it > atual && it < alcance } ?: alcance
    }
}
