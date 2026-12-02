package app.hunter.trips.service

import app.hunter.model.TrackPoint
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class RoteadorDePontosTest {
    private val agora = 100_000_000_000L

    private fun pt(t: Long, nav: Boolean = false, el: Long? = agora) =
        TrackPoint(t, -8.0, -35.0, elapsedRealtimeNanos = el, apenasNavegacao = nav)

    private fun montar(log: MutableList<String>) = RoteadorDePontos(
        navegacao = { log += "nav${it.timeMs}" },
        avisos = { log += "avisos${it.timeMs}" },
        gravacao = { log += "grava${it.timeMs}" },
        agoraNanos = { agora },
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

    @Test
    fun `ponto apenasNavegacao com mais de 10 s e descartado de tudo`() = runTest {
        val log = mutableListOf<String>()
        montar(log).entregar(pt(1, nav = true, el = agora - 10_000_000_001L))
        assertEquals(emptyList(), log)
    }

    @Test
    fun `ponto apenasNavegacao sem idade conhecida e descartado`() = runTest {
        val log = mutableListOf<String>()
        val r = montar(log)
        r.entregar(pt(1, nav = true, el = null)); r.entregar(pt(2, nav = true, el = 0L))
        assertEquals(emptyList(), log)
    }

    @Test
    fun `ponto apenasNavegacao recente chega a navegacao e avisos mas nao a gravacao`() = runTest {
        val log = mutableListOf<String>()
        montar(log).entregar(pt(3, nav = true, el = agora - 9_000_000_000L))
        assertEquals(listOf("nav3", "avisos3"), log)
    }

    @Test
    fun `ponto de GPS nunca e descartado por idade`() = runTest {
        val log = mutableListOf<String>()
        val r = montar(log)
        r.entregar(pt(4, el = agora - 60_000_000_000L)); r.entregar(pt(5, el = null))
        assertEquals(listOf("nav4", "avisos4", "grava4", "nav5", "avisos5", "grava5"), log)
    }
}
