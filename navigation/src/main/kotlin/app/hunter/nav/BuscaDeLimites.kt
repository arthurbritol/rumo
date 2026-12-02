package app.hunter.nav

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch

/**
 * Busca os limites de velocidade a cada nova rota (mudança de `routeVersion` com navegação ativa),
 * publicando cada fatia assim que chega e cancelando a busca anterior. Falha ou resultado nulo não faz nada; nunca derruba o chamador.
 */
class BuscaDeLimites(
    private val scope: CoroutineScope,
    private val estado: Flow<NavUiState> = NavStatus.state,
    private val publicar: (Int, LimitesDaRota?) -> Unit = NavStatus::setLimites,
    /** Busca os limites; chama o terceiro argumento a cada resultado parcial (por fatia). */
    private val buscar: suspend (Route, TipoDeRota, (LimitesDaRota) -> Unit) -> LimitesDaRota?,
) {
    /** Inicia a observação; cancelar o [Job] devolvido (ou o escopo) encerra também a busca em andamento. */
    fun iniciar(): Job = scope.launch {
        var busca: Job? = null
        try {
            estado.distinctUntilChangedBy { it.routeVersion }.collect { s ->
                busca?.cancel()
                busca = null
                val route = s.route
                if (s.active && route != null) {
                    val versao = s.routeVersion
                    busca = launch {
                        try {
                            val r = buscar(route, s.tipo) { parcial -> publicar(versao, parcial) }
                            if (r != null) publicar(versao, r)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // falha de rede/servidor: a navegação segue sem limite
                        }
                    }
                }
            }
        } finally {
            busca?.cancel()
        }
    }
}
