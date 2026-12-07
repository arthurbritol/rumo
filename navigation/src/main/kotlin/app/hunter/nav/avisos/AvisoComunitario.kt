package app.hunter.nav.avisos

import app.hunter.nav.LatLon
import app.hunter.nav.Route
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Tipos de aviso da comunidade. [limiaresM]: distâncias (m) em que a voz avisa, do mais longe ao mais perto. */
enum class TipoAviso(val id: String, val nome: String, val limiaresM: IntArray) {
    BLITZ("blitz", "Blitz", intArrayOf(800, 300)),
    ACIDENTE("acidente", "Acidente", intArrayOf(500)),
    BURACO("buraco", "Buraco", intArrayOf(150)),
    OBSTACULO("obstaculo", "Obstáculo na pista", intArrayOf(300)),
    ALAGAMENTO("alagamento", "Via alagada", intArrayOf(300));

    companion object {
        fun fromId(id: String?): TipoAviso? = entries.firstOrNull { it.id == id }
    }
}

enum class Voto { SIM, NAO }

/**
 * Aviso como o servidor devolve (tempos em milissegundos desde 1970). [rumo]: sentido de quem avisou (0..350, de 10 em 10),
 * quando ele andava; null em aviso antigo, parado ou servidor que ainda não manda o campo.
 */
data class AvisoComunitario(
    val id: String,
    val tipo: TipoAviso,
    val lat: Double,
    val lon: Double,
    val criadoEmMs: Long,
    val confirmadoEmMs: Long,
    val sim: Int,
    val nao: Int,
    val meuVoto: Voto?,
    val rumo: Int? = null,
)

private const val HORA_MS = 3_600_000L

/** Validade sem novo "sim" (a mesma do servidor). */
fun TipoAviso.validadeMs(): Long = when (this) {
    TipoAviso.BLITZ, TipoAviso.ACIDENTE -> 3 * HORA_MS
    TipoAviso.OBSTACULO -> 6 * HORA_MS
    TipoAviso.ALAGAMENTO -> 12 * HORA_MS
    TipoAviso.BURACO -> 14 * 24 * HORA_MS
}

/** Último "sim" há mais da metade da validade do tipo: o pino aparece como "antigo". */
fun AvisoComunitario.antigo(agoraMs: Long): Boolean = agoraMs - confirmadoEmMs > tipo.validadeMs() / 2

/** Instante (ms) em que o aviso vence sem novo "sim". */
fun AvisoComunitario.validoAteMs(): Long = confirmadoEmMs + tipo.validadeMs()

/** Vencido como no servidor (`ativo` exige agora < confirmadoEm + validade): não fala nem aparece no cartão. */
fun AvisoComunitario.vencido(agoraMs: Long): Boolean = agoraMs >= validoAteMs()

private const val M_POR_GRAU = 111_320.0

/** Alcance (m) da rota à frente cujos quadrados também entram na busca. */
const val ROTA_BUSCA_ALCANCE_M = 30_000.0

/** Passo (m) da amostragem da rota à frente: bem menor que um quadrado de 1° (~111 km), não pula nenhum. */
const val ROTA_BUSCA_PASSO_M = 1_000.0

/**
 * Pontos do traçado de [alongM] até [alcanceM] adiante (ou o fim), a cada no máximo [passoM] metros, na ordem da rota.
 * Vazio se o aparelho já passou do fim.
 */
fun pontosDaRotaAdiante(
    rota: Route,
    alongM: Double,
    alcanceM: Double = ROTA_BUSCA_ALCANCE_M,
    passoM: Double = ROTA_BUSCA_PASSO_M,
): List<LatLon> {
    if (rota.shape.isEmpty()) return emptyList()
    val ini = alongM.coerceAtLeast(0.0)
    val fim = min(ini + alcanceM, rota.lengthM)
    if (ini > fim) return emptyList()
    val out = ArrayList<LatLon>()
    var d = ini
    while (d < fim) {
        out += rota.pointAt(d)
        d += passoM
    }
    out += rota.pointAt(fim)
    return out
}

private fun quadradoDe(lat: Double, lon: Double): String = "${floor(lat).toInt()}:${floor(lon).toInt()}"

/**
 * Quadrados "la:lo" (1° x 1°, como no servidor) da busca; no máximo 4.
 * Sem [rotaAdiante]: os tocados pelo círculo de [raioKm] em volta do aparelho.
 * Com [rotaAdiante] (pontos da rota à frente, na ordem, ver [pontosDaRotaAdiante]): primeiro o quadrado do aparelho, depois
 * os da rota na ordem em que ela entra neles, e por fim os demais do círculo, do mais perto ao mais longe.
 */
fun quadradosParaBusca(lat: Double, lon: Double, raioKm: Double, rotaAdiante: List<LatLon>): List<String> {
    if (rotaAdiante.isEmpty()) return quadradosParaBusca(lat, lon, raioKm)
    val ids = LinkedHashSet<String>()
    ids += quadradoDe(lat, lon)
    for (p in rotaAdiante) {
        if (ids.size >= 4) break
        ids += quadradoDe(p.lat, p.lon)
    }
    if (ids.size < 4) {
        val circulo = quadradosDoCirculo(lat, lon, raioKm).sortedBy { it.second }
        for ((id, _) in circulo) {
            if (ids.size >= 4) break
            ids += id
        }
    }
    return ids.toList()
}

/** Ids "la:lo" (quadrados de 1° x 1°, como no servidor) tocados pelo círculo; no máximo 4. */
fun quadradosParaBusca(lat: Double, lon: Double, raioKm: Double): List<String> {
    val ids = quadradosDoCirculo(lat, lon, raioKm).map { it.first }.take(4).toMutableList()
    if (ids.isEmpty()) ids.add(quadradoDe(lat, lon))
    return ids
}

/** Quadrados tocados pelo círculo e a distância (m) do centro até o ponto mais perto de cada um, na ordem de varredura. */
private fun quadradosDoCirculo(lat: Double, lon: Double, raioKm: Double): List<Pair<String, Double>> {
    val rM = raioKm * 1000.0
    val cosLat = max(cos(lat * PI / 180.0), 1e-6)
    val dLat = rM / M_POR_GRAU
    val dLon = rM / (M_POR_GRAU * cosLat)
    val ids = ArrayList<Pair<String, Double>>()
    val la0 = floor(lat - dLat).toInt()
    val la1 = floor(lat + dLat).toInt()
    val lo0 = floor(lon - dLon).toInt()
    val lo1 = floor(lon + dLon).toInt()
    for (la in la0..la1) for (lo in lo0..lo1) {
        val nLat = min(max(lat, la.toDouble()), la + 1.0)
        val nLon = min(max(lon, lo.toDouble()), lo + 1.0)
        val dy = (nLat - lat) * M_POR_GRAU
        val dx = (nLon - lon) * M_POR_GRAU * cosLat
        val d = sqrt(dx * dx + dy * dy)
        if (d <= rM) ids.add("$la:$lo" to d)
        if (ids.size >= 4) return ids
    }
    return ids
}
