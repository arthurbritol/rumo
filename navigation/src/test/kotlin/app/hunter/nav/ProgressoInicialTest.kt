package app.hunter.nav

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProgressoInicialTest {
    private val shape = listOf(LatLon(0.0, 0.0), LatLon(0.0, 0.009), LatLon(0.009, 0.009))

    private fun rota(manobras: List<Maneuver>, pts: List<LatLon> = shape) =
        Route(pts, manobras, 2000.0, 220.0, false, false, RouteProfile.FASTEST)

    private val manobras = listOf(
        Maneuver(1, "Siga para leste", null, "Rua A", 1000.0, 100.0, 0, 1, null),
        Maneuver(15, "Vire à esquerda", null, "Rua B", 1000.0, 120.0, 1, 2, null),
        Maneuver(4, "Você chegou", null, null, 0.0, 0.0, 2, 2, null),
    )

    @Test
    fun `com posicao preenche o progresso`() {
        val p = assertNotNull(progressoInicial(rota(manobras), LatLon(0.0, 0.0), 10f))
        assertTrue(p.upcomingIndex >= 1, "a partida já passou")
        assertTrue(p.distanceToUpcomingM in 900.0..1100.0, "obtido=${p.distanceToUpcomingM}")
        assertTrue(p.remainingM > 1900.0)
    }

    @Test
    fun `sem posicao devolve null`() {
        assertNull(progressoInicial(rota(manobras), null))
    }

    @Test
    fun `rota sem manobras ou sem geometria devolve null sem lancar`() {
        assertNull(progressoInicial(rota(emptyList()), LatLon(0.0, 0.0)))
        assertNull(progressoInicial(rota(manobras, listOf(LatLon(0.0, 0.0))), LatLon(0.0, 0.0)))
    }
}
