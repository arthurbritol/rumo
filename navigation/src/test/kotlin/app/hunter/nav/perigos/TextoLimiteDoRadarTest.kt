package app.hunter.nav.perigos

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TextoLimiteDoRadarTest {
    private fun alerta(tipo: Perigo, limite: Int?) = perigo("a", 0.0, tipo = tipo, limite = limite).let { AlertaPerigo(it, 300, limite, false) }

    @Test fun `radar com limite`() = assertEquals("Limite 60 km/h", textoLimiteDoRadar(alerta(Perigo.RADAR, 60)))

    @Test fun `radar de trecho mostra media`() = assertEquals("Média de 80 km/h", textoLimiteDoRadar(alerta(Perigo.RADAR_DE_TRECHO, 80)))

    @Test fun `radar de velocidade sem limite diz desconhecido`() {
        assertEquals("Limite desconhecido", textoLimiteDoRadar(alerta(Perigo.RADAR, null)))
        assertEquals("Limite desconhecido", textoLimiteDoRadar(alerta(Perigo.RADAR_DE_TRECHO, null)))
    }

    @Test fun `semaforo com camera, lombada e demais nunca mostram linha de limite`() {
        Perigo.values().filter { !it.ehRadarDeVelocidade() }.forEach {
            assertNull(textoLimiteDoRadar(alerta(it, null)), it.name)
            assertNull(textoLimiteDoRadar(alerta(it, 60)), it.name)
        }
    }
}
