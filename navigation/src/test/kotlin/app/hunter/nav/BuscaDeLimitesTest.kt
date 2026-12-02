package app.hunter.nav

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class BuscaDeLimitesTest {
    @BeforeTest @AfterTest
    fun reset() = NavStatus.stop()

    private val dest = Place("Destino", null, 0.0, 0.01)
    private fun route(): Route {
        val shape = listOf(LatLon(0.0, 0.0), LatLon(0.0, 0.01))
        return Route(shape, emptyList(), 1000.0, 100.0, false, false, RouteProfile.FASTEST)
    }
    private val lim = LimitesDaRota(listOf(Intervalo(0.0, 1000.0, 60)))
    private val lim2 = LimitesDaRota(listOf(Intervalo(0.0, 1000.0, 80)))

    @Test
    fun setLimitesDescartaVersaoVelhaEInativa() {
        NavStatus.start(route(), dest)
        val v = NavStatus.state.value.routeVersion
        NavStatus.setLimites(v - 1, lim)
        assertNull(NavStatus.state.value.limites)
        NavStatus.setLimites(v, lim)
        assertEquals(lim, NavStatus.state.value.limites)
        NavStatus.stop()
        NavStatus.setLimites(NavStatus.state.value.routeVersion, lim)
        assertNull(NavStatus.state.value.limites)
    }

    @Test
    fun setRouteStartEStopZeramLimites() {
        NavStatus.start(route(), dest)
        NavStatus.setLimites(NavStatus.state.value.routeVersion, lim)
        NavStatus.setRoute(route())
        assertNull(NavStatus.state.value.limites)
        NavStatus.setLimites(NavStatus.state.value.routeVersion, lim)
        NavStatus.start(route(), dest)
        assertNull(NavStatus.state.value.limites)
        NavStatus.setLimites(NavStatus.state.value.routeVersion, lim)
        NavStatus.stop()
        assertNull(NavStatus.state.value.limites)
    }

    @Test
    fun publicaLimitesDaRotaAtiva() = runTest {
        val busca = BuscaDeLimites(TestScope(StandardTestDispatcher(testScheduler))) { _, _ -> lim }
        val job = busca.iniciar()
        runCurrent()
        assertNull(NavStatus.state.value.limites)
        NavStatus.start(route(), dest)
        runCurrent()
        assertEquals(lim, NavStatus.state.value.limites)
        job.cancel()
    }

    @Test
    fun novaVersaoCancelaBuscaAnteriorEDescartaResultadoVelho() = runTest {
        val escopo = CoroutineScope(StandardTestDispatcher(testScheduler))
        val primeira = CompletableDeferred<LimitesDaRota?>()
        var chamadas = 0
        var canceladaPrimeira = false
        val busca = BuscaDeLimites(escopo) { _, _ ->
            chamadas++
            if (chamadas == 1) {
                try { primeira.await() } catch (e: CancellationException) { canceladaPrimeira = true; throw e }
            } else lim2
        }
        val job = busca.iniciar()
        NavStatus.start(route(), dest)
        runCurrent()
        NavStatus.setRoute(route())
        runCurrent()
        assertTrue(canceladaPrimeira)
        assertEquals(lim2, NavStatus.state.value.limites)
        primeira.complete(lim)
        runCurrent()
        assertEquals(lim2, NavStatus.state.value.limites)
        job.cancel()
    }

    @Test
    fun falhaNaoPropagaENaoPublica() = runTest {
        val escopo = CoroutineScope(StandardTestDispatcher(testScheduler))
        val job = BuscaDeLimites(escopo) { _, _ -> error("rede") }.iniciar()
        NavStatus.start(route(), dest)
        runCurrent()
        assertNull(NavStatus.state.value.limites)
        assertTrue(job.isActive)
        NavStatus.setRoute(route())
        runCurrent()
        assertTrue(job.isActive)
        job.cancel()
    }

    @Test
    fun pararNavegacaoCancelaBuscaEmAndamento() = runTest {
        val escopo = CoroutineScope(StandardTestDispatcher(testScheduler))
        var cancelada = false
        val job = BuscaDeLimites(escopo) { _, _ ->
            try { awaitCancellation() } catch (e: CancellationException) { cancelada = true; throw e }
        }.iniciar()
        NavStatus.start(route(), dest)
        runCurrent()
        NavStatus.stop()
        runCurrent()
        assertTrue(cancelada)
        job.cancel()
    }
}
