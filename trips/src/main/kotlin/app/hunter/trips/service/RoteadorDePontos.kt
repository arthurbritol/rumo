package app.hunter.trips.service

import app.hunter.model.TrackPoint

/**
 * Entrega cada ponto da fonte de localização: navegação e avisos primeiro (a resposta ao usuário não espera
 * o banco), gravação depois. Pontos [TrackPoint.apenasNavegacao] (rede/última posição conhecida) nunca vão
 * para a gravação. A ordem dos pontos é preservada (entrega sequencial).
 */
internal class RoteadorDePontos(
    private val navegacao: (TrackPoint) -> Unit,
    private val avisos: (TrackPoint) -> Unit,
    private val gravacao: suspend (TrackPoint) -> Unit,
) {
    suspend fun entregar(p: TrackPoint) {
        navegacao(p)
        avisos(p)
        if (!p.apenasNavegacao) gravacao(p)
    }
}
