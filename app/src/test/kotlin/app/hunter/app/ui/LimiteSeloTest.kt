package app.hunter.app.ui

import app.hunter.nav.Intervalo
import app.hunter.nav.LimitesDaRota
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LimiteSeloTest {
    private val limites = LimitesDaRota(
        listOf(
            Intervalo(0.0, 500.0, 60),
            Intervalo(500.0, 900.0, null),
            Intervalo(900.0, 2000.0, 80),
            Intervalo(2000.0, 2500.0, null, 30),
        ),
    )

    @Test fun limiteDentroDaRota() {
        assertEquals(LimiteExibido(60, false), limiteParaSelo(limites, 100.0))
        assertEquals(LimiteExibido(80, false), limiteParaSelo(limites, 900.0))
    }

    @Test fun semLimiteRealUsaOEstimado() {
        assertEquals(LimiteExibido(30, true), limiteParaSelo(limites, 2200.0))
    }

    @Test fun limiteRealVenceOEstimado() {
        val l = LimitesDaRota(listOf(Intervalo(0.0, 100.0, 50, 30)))
        assertEquals(LimiteExibido(50, false), limiteParaSelo(l, 10.0))
    }

    @Test fun trechoDesconhecidoForaDaRotaOuSemLimitesNaoMostra() {
        assertNull(limiteParaSelo(limites, 600.0))
        assertNull(limiteParaSelo(limites, -1.0))
        assertNull(limiteParaSelo(limites, 9000.0))
        assertNull(limiteParaSelo(null, 100.0))
        assertNull(limiteParaSelo(limites, null))
    }

    @Test fun excessoSoAcimaDeLimiteMaisCinco() {
        assertFalse(excedeu(65.0, 60))
        assertTrue(excedeu(65.1, 60))
        assertFalse(excedeu(40.0, 60))
    }

    @Test fun semVelocidadeOuSemLimiteNaoExcede() {
        assertFalse(excedeu(null, 60))
        assertFalse(excedeu(200.0, null))
        assertFalse(excedeu(null, null))
        assertFalse(excedeu(Double.NaN, 60))
    }
}
