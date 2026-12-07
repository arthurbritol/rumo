package app.hunter.app.avisos

import app.hunter.nav.avisos.AvisoComunitario
import app.hunter.nav.avisos.TipoAviso
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AvisosRegrasTest {
    @Test
    fun `centro dos avisos navegando e sempre a posicao do aparelho`() {
        val aqui = -23.5 to -46.6
        val tela = -22.9 to -43.2
        assertEquals(aqui, centroDosAvisos(navegando = true, follow = false, live = aqui, centroTela = tela))
        assertEquals(aqui, centroDosAvisos(navegando = true, follow = true, live = aqui, centroTela = tela))
        assertEquals(tela, centroDosAvisos(navegando = false, follow = false, live = aqui, centroTela = tela))
        assertEquals(aqui, centroDosAvisos(navegando = false, follow = true, live = aqui, centroTela = tela))
        // sem GPS: navegando espera a posicao; mapa solto usa a tela; seguindo sem GPS, nada; solto sem tela, o GPS
        assertNull(centroDosAvisos(navegando = true, follow = false, live = null, centroTela = tela))
        assertNull(centroDosAvisos(navegando = false, follow = true, live = null, centroTela = tela))
        assertEquals(aqui, centroDosAvisos(navegando = false, follow = false, live = aqui, centroTela = null))
        assertNull(centroDosAvisos(navegando = false, follow = false, live = null, centroTela = null))
    }

    private val min = 60_000L
    private val hora = 60 * min
    private val dia = 24 * hora

    @Test
    fun `podeVotar so com posicao e a menos de 2000 m`() {
        assertFalse(podeVotar(null))
        assertTrue(podeVotar(1999.0))
        assertFalse(podeVotar(2000.0))
        assertFalse(podeVotar(2001.0))
        assertTrue(podeVotar(0.0))
        assertFalse(podeVotar(Double.NaN))
    }

    @Test
    fun `textoTempo nos limites`() {
        val agora = 100 * dia
        assertEquals("agora", textoTempo(agora, agora))
        assertEquals("agora", textoTempo(agora, agora - min + 1))
        assertEquals("há 1 min", textoTempo(agora, agora - min))
        assertEquals("há 59 min", textoTempo(agora, agora - hora + 1))
        assertEquals("há 1 h", textoTempo(agora, agora - hora))
        assertEquals("há 23 h", textoTempo(agora, agora - dia + 1))
        assertEquals("há 1 d", textoTempo(agora, agora - dia))
        assertEquals("há 14 d", textoTempo(agora, agora - 14 * dia))
        // Relógio do aparelho atrasado em relação ao servidor: nunca "há -N".
        assertEquals("agora", textoTempo(agora, agora + 5 * min))
    }

    @Test
    fun `texto de quantos confirmaram`() {
        assertEquals("Ninguém confirmou ainda", textoConfirmaram(0))
        assertEquals("1 confirmou", textoConfirmaram(1))
        assertEquals("7 confirmaram", textoConfirmaram(7))
    }

    @Test
    fun `quadrado do id do aviso`() {
        assertEquals("-24:-47", quadradoDoId("-24:-47:0123456789abcdef"))
        assertEquals("5:-60", quadradoDoId("5:-60:ff"))
        assertNull(quadradoDoId("lixo"))
        assertNull(quadradoDoId("a:b:c"))
    }

    @Test
    fun `pino antigo pela idade do ultimo sim ou pela lista desatualizada`() {
        val agora = 10 * dia
        val novo = AvisoComunitario("-24:-47:a", TipoAviso.BLITZ, -23.5, -46.6, agora, agora, 1, 0, null)
        assertFalse(pinoAntigo(novo, agora, desatualizado = false))
        assertTrue(pinoAntigo(novo, agora, desatualizado = true))
        val velho = novo.copy(confirmadoEmMs = agora - 2 * hora) // blitz: metade da validade é 1 h 30
        assertTrue(pinoAntigo(velho, agora, desatualizado = false))
    }

    @Test
    fun `mensagens de espera em portugues`() {
        assertEquals("Muitos avisos seguidos. Tente de novo em instantes", textoEspera(null))
        assertEquals("Muitos avisos seguidos. Tente de novo em 45 s", textoEspera(45))
        assertEquals("Muitos avisos seguidos. Tente de novo em 2 min", textoEspera(90))
    }

    @Test
    fun `rumo do aviso so vai andando a 10 kmh ou mais`() {
        assertNull(rumoParaEnviar(rumoGraus = 90f, velocidadeMps = null))
        assertNull(rumoParaEnviar(rumoGraus = null, velocidadeMps = 20f))
        assertNull(rumoParaEnviar(rumoGraus = 90f, velocidadeMps = 2.7f)) // 9,7 km/h
        assertEquals(90, rumoParaEnviar(rumoGraus = 90f, velocidadeMps = 2.8f)) // 10,1 km/h
        assertEquals(0, rumoParaEnviar(rumoGraus = 359.7f, velocidadeMps = 20f))
        assertEquals(271, rumoParaEnviar(rumoGraus = -89.4f, velocidadeMps = 20f))
        assertNull(rumoParaEnviar(rumoGraus = Float.NaN, velocidadeMps = 20f))
    }
}
