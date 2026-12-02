package app.hunter.trips.service

import android.os.SystemClock
import app.hunter.model.TrackPoint

/**
 * Entrega cada ponto da fonte de localização: navegação e avisos primeiro (a resposta ao usuário não espera
 * o banco), gravação depois. Pontos [TrackPoint.apenasNavegacao] (rede/última posição conhecida) nunca vão
 * para a gravação e são descartados se tiverem mais de [IDADE_MAXIMA_NAV_NANOS] (10 s): última posição
 * conhecida velha faria a navegação e os avisos agirem em local desatualizado. Se o ponto não traz
 * `elapsedRealtimeNanos` (null ou 0), a idade é desconhecida e ele é descartado (só vale para apenasNavegacao).
 * Pontos de GPS normais nunca são descartados por idade. A ordem dos pontos é preservada (entrega sequencial).
 */
internal class RoteadorDePontos(
    private val navegacao: (TrackPoint) -> Unit,
    private val avisos: (TrackPoint) -> Unit,
    private val gravacao: suspend (TrackPoint) -> Unit,
    private val agoraNanos: () -> Long = { SystemClock.elapsedRealtimeNanos() },
) {
    suspend fun entregar(p: TrackPoint) {
        if (p.apenasNavegacao && velho(p)) return
        navegacao(p)
        avisos(p)
        if (!p.apenasNavegacao) gravacao(p)
    }

    private fun velho(p: TrackPoint): Boolean {
        val t = p.elapsedRealtimeNanos?.takeIf { it > 0 } ?: return true
        return agoraNanos() - t > IDADE_MAXIMA_NAV_NANOS
    }

    companion object {
        const val IDADE_MAXIMA_NAV_NANOS = 10_000_000_000L
    }
}
