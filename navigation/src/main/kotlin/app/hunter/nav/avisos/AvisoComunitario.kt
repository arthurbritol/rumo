package app.hunter.nav.avisos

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

/** Aviso como o servidor devolve (tempos em milissegundos desde 1970). */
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

/** Ids "la:lo" (quadrados de 1° x 1°, como no servidor) tocados pelo círculo; no máximo 4. */
fun quadradosParaBusca(lat: Double, lon: Double, raioKm: Double): List<String> {
    val rM = raioKm * 1000.0
    val cosLat = max(cos(lat * PI / 180.0), 1e-6)
    val dLat = rM / M_POR_GRAU
    val dLon = rM / (M_POR_GRAU * cosLat)
    val ids = ArrayList<String>()
    val la0 = floor(lat - dLat).toInt()
    val la1 = floor(lat + dLat).toInt()
    val lo0 = floor(lon - dLon).toInt()
    val lo1 = floor(lon + dLon).toInt()
    for (la in la0..la1) for (lo in lo0..lo1) {
        val nLat = min(max(lat, la.toDouble()), la + 1.0)
        val nLon = min(max(lon, lo.toDouble()), lo + 1.0)
        val dy = (nLat - lat) * M_POR_GRAU
        val dx = (nLon - lon) * M_POR_GRAU * cosLat
        if (sqrt(dx * dx + dy * dy) <= rM) ids.add("$la:$lo")
        if (ids.size >= 4) return ids
    }
    if (ids.isEmpty()) ids.add("${floor(lat).toInt()}:${floor(lon).toInt()}")
    return ids
}
