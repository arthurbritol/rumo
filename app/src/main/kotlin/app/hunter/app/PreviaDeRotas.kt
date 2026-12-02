package app.hunter.app

import app.hunter.nav.Route
import kotlinx.coroutines.CancellationException

/**
 * Anexa as alternativas (já pedidas em segundo plano) depois da rota principal da prévia.
 * Descarta (devolve a própria prévia) se a prévia mudou de destino/perfil/parada ou se a rota
 * principal não é mais a primeira; nunca altera `selected`, então a rota escolhida não muda.
 */
fun PreviewUi?.comAlternativas(requisicao: PreviewUi, principal: Route, alternativas: List<Route>): PreviewUi? {
    val cur = this ?: return null
    if (cur.place != requisicao.place || cur.profile != requisicao.profile || cur.via != requisicao.via) return cur
    if (cur.routes.firstOrNull() !== principal || cur.selected != 0) return cur
    val extras = alternativas.drop(1) // o pedido de alternativas repete a principal em primeiro
    if (extras.isEmpty()) return cur
    return cur.copy(routes = listOf(principal) + extras)
}

/**
 * Pede só a principal, publica, e depois pede as alternativas em segundo plano.
 * Falha das alternativas é silenciosa (a principal permanece); cancelamento sempre propaga.
 */
suspend fun carregarRotasEmDuasEtapas(
    pedir: suspend (alternativas: Int) -> List<Route>,
    publicarPrincipal: suspend (List<Route>) -> Unit,
    anexar: suspend (principal: Route, alternativas: List<Route>) -> Unit,
    /** Com parada intermediária (`via`) não há alternativas: nem pede. */
    comAlternativas: Boolean = true,
) {
    val principal = pedir(0)
    publicarPrincipal(principal)
    val p = principal.firstOrNull() ?: return
    if (!comAlternativas) return
    try {
        anexar(p, pedir(2))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // silencioso: fica só a principal
    }
}
