package app.hunter.nav.perigos

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RotuloVelocidadeTest {
    @Test fun `radar e radar de trecho com limite mostram o numero`() {
        assertEquals("60", rotuloVelocidadeDoRadar(perigo("a", 0.0, tipo = Perigo.RADAR, limite = 60)))
        assertEquals("80", rotuloVelocidadeDoRadar(perigo("b", 0.0, tipo = Perigo.RADAR_DE_TRECHO, limite = 80)))
    }

    @Test fun `radar sem limite ou com limite invalido nao mostra numero`() {
        assertNull(rotuloVelocidadeDoRadar(perigo("a", 0.0, tipo = Perigo.RADAR, limite = null)))
        assertNull(rotuloVelocidadeDoRadar(perigo("b", 0.0, tipo = Perigo.RADAR, limite = 0)))
    }

    @Test fun `semaforo com camera, lombada e demais perigos nunca mostram numero mesmo com limite`() {
        Perigo.values().filter { it != Perigo.RADAR && it != Perigo.RADAR_DE_TRECHO }.forEach {
            assertNull(rotuloVelocidadeDoRadar(perigo("x", 0.0, tipo = it, limite = 60)), it.name)
        }
    }
}
