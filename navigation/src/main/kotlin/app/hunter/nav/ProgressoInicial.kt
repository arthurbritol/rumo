package app.hunter.nav

/**
 * Primeiro [NavProgress] de uma navegação recém-iniciada, calculado já com a última posição conhecida
 * (para a tela de navegação não ficar vazia até o primeiro ponto do serviço). Não fala nada.
 * Devolve null sem posição ou com rota inválida (sem geometria/manobras).
 */
fun progressoInicial(route: Route, pos: LatLon?, accuracyM: Float? = null): NavProgress? {
    if (pos == null) return null
    return try {
        NavEngine(route).update(pos, accuracyM)
    } catch (e: IllegalArgumentException) {
        null
    }
}
