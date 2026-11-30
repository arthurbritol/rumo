package app.hunter.nav.lugares

import app.hunter.nav.HttpFailure
import app.hunter.nav.perigos.TileId
import app.hunter.nav.perigos.recuoMs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext
import kotlin.math.cos

/** Resultado de uma busca de lugares num raio. */
sealed interface ResultadoLugares {
    /** [incompleto]: algum quadrado ficou sem resposta nova (sem rede ou falha) e entrou o cache vencido ou nada. */
    data class Ok(val lugares: List<Lugar>, val incompleto: Boolean) : ResultadoLugares
    /** Nenhum quadrado com dado (nem da rede nem do cache). */
    data object Erro : ResultadoLugares
}

/** Centro da busca: média das posições ao vivo; sem nenhuma, a posição do próprio aparelho; sem isso, nulo. */
fun centroDoGrupo(posicoes: List<Pair<Double, Double>>, propria: Pair<Double, Double>?): Pair<Double, Double>? =
    if (posicoes.isEmpty()) propria else posicoes.map { it.first }.average() to posicoes.map { it.second }.average()

/** Km por grau de latitude, arredondado para cima (a varredura pega um pouco a mais e o filtro do círculo corta). */
private const val KM_POR_GRAU = 111.0

/**
 * Quadrados ([TileId]) que tocam o círculo de [raioKm] em volta do centro, do mais próximo ao mais distante
 * (distância do centro do quadrado ao centro do grupo). Quadrado "toca" se o ponto dele mais perto do centro está no raio.
 */
fun quadradosNoRaio(lat: Double, lon: Double, raioKm: Double): List<TileId> {
    if (raioKm <= 0.0 || !raioKm.isFinite()) return emptyList()
    val dLat = raioKm / KM_POR_GRAU
    val dLon = raioKm / (KM_POR_GRAU * cos(Math.toRadians(lat)).coerceAtLeast(0.01))
    val a = TileId.de((lat - dLat).coerceAtLeast(-90.0), lon - dLon)
    val b = TileId.de((lat + dLat).coerceAtMost(89.9999), lon + dLon)
    val meio = TileId.TAMANHO_GRAUS / 2
    val out = ArrayList<Pair<TileId, Double>>()
    for (iy in a.iy..b.iy) for (ix in a.ix..b.ix) {
        val t = TileId(ix, iy)
        val perto = distanciaKm(lat, lon, lat.coerceIn(t.sul, t.norte), lon.coerceIn(t.oeste, t.leste))
        if (perto <= raioKm) out += t to distanciaKm(lat, lon, t.sul + meio, t.oeste + meio)
    }
    return out.sortedWith(compareBy({ it.second }, { it.first.iy }, { it.first.ix })).map { it.first }
}

/**
 * Lugares por quadrado: cache em disco (válido por 30 dias) e, quando falta ou venceu, o [source].
 *
 * - Quadrados do centro para fora, um por vez; no máximo UMA consulta de rede em andamento (mesmo com buscas simultâneas)
 *   e pelo menos [intervaloMinMs] entre elas.
 * - Falha de rede: recuo exponencial ([recuoMs], ou o Retry-After se maior); durante o recuo só o cache (mesmo vencido) é usado.
 * - Sem resposta nova para um quadrado: usa o cache vencido e marca [ResultadoLugares.Ok.incompleto]; sem nenhum dado, [ResultadoLugares.Erro].
 */
class LugarRepositorio(
    private val source: LugarSource,
    private val cache: LugarCacheStore,
    private val agora: () -> Long = System::currentTimeMillis,
    private val intervaloMinMs: Long = 2_000,
    private val io: CoroutineContext = Dispatchers.IO,
) {
    private val rede = Mutex()

    // Só lidos/escritos com [rede] travado.
    private var falhasSeguidas = 0
    private var bloqueadoAte = Long.MIN_VALUE / 2
    private var ultimaRede = Long.MIN_VALUE / 2

    /**
     * [aoProgresso] recebe o acumulado (sem repetidos) depois de cada quadrado que trouxe lugar novo, na ordem da varredura (do centro para
     * fora), para a tela mostrar os mais próximos enquanto os distantes ainda chegam. Chamado no contexto de quem chamou.
     */
    suspend fun carregar(
        centroLat: Double,
        centroLon: Double,
        raioKm: Double,
        offline: Boolean = false,
        aoProgresso: (List<Lugar>) -> Unit = {},
    ): ResultadoLugares {
        val tiles = quadradosNoRaio(centroLat, centroLon, raioKm)
        val lugares = LinkedHashMap<String, Lugar>()
        var incompleto = false
        var algum = tiles.isEmpty()
        for (t in tiles) {
            val emCache = withContext(io) { cache.ler(t) }
            val novo = when {
                emCache != null && emCache.valido(agora()) -> emCache
                offline -> null
                else -> daRede(t)
            }
            val q = novo ?: emCache.also { incompleto = true }
            if (q != null) {
                algum = true
                // Lugar na divisa pode vir nos dois quadrados com o mesmo id.
                val antes = lugares.size
                q.lugares.forEach { lugares.putIfAbsent(it.id, it) }
                if (lugares.size > antes) aoProgresso(lugares.values.toList())
            }
        }
        return if (algum) ResultadoLugares.Ok(lugares.values.toList(), incompleto) else ResultadoLugares.Erro
    }

    /** Consulta um quadrado (um por vez). Nulo em recuo ou falha. */
    private suspend fun daRede(tile: TileId): LugarQuadrado? = rede.withLock {
        // Outra busca pode ter trazido este quadrado enquanto esta esperava a vez.
        withContext(io) { cache.ler(tile) }?.takeIf { it.valido(agora()) }?.let { return@withLock it }
        if (agora() < bloqueadoAte) return@withLock null
        val espera = ultimaRede + intervaloMinMs - agora()
        if (espera > 0) delay(espera)
        ultimaRede = agora()
        try {
            val q = LugarQuadrado(agora(), source.buscar(tile))
            withContext(io) { cache.gravar(tile, q) }
            falhasSeguidas = 0
            q
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            falhasSeguidas++
            bloqueadoAte = agora() + maxOf(recuoMs(falhasSeguidas), (e as? HttpFailure)?.retryAfterMs ?: 0L)
            null
        }
    }
}
