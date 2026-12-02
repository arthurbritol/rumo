package app.hunter.trips.service

import app.hunter.model.TrackPoint
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class RoteadorDePontosTest {
    private fun pt(t: Long, nav: Boolean = false) = TrackPoint(t, -8.0, -35.0, apenasNavegacao = nav)

    private fun montar(log: MutableList<String>) = RoteadorDePontos(
        navegacao = { log += "nav${it.timeMs}" },
        avisos = { log += "avisos${it.timeMs}" },
        gravacao = { log += "grava${it.timeMs}" },
    )

    @Test
    fun `navegacao e avisos vem antes da gravacao e a ordem dos pontos e mantida`() = runTest {
        val log = mutableListOf<String>()
        val r = montar(log)
        r.entregar(pt(1)); r.entregar(pt(2))
        assertEquals(listOf("nav1", "avisos1", "grava1", "nav2", "avisos2", "grava2"), log)
    }

    @Test
    fun `ponto apenas de navegacao chega a navegacao e avisos mas nao a gravacao`() = runTest {
        val log = mutableListOf<String>()
        montar(log).entregar(pt(5, nav = true))
        assertEquals(listOf("nav5", "avisos5"), log)
    }

    @Test
    fun `ponto de GPS vai aos tres`() = runTest {
        val log = mutableListOf<String>()
        montar(log).entregar(pt(7))
        assertEquals(listOf("nav7", "avisos7", "grava7"), log)
    }
}
