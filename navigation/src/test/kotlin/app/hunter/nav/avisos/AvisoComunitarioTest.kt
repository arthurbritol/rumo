package app.hunter.nav.avisos

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AvisoComunitarioTest {
    private val h = 3_600_000L

    private fun aviso(tipo: TipoAviso, confirmadoEm: Long) =
        AvisoComunitario("1:2:abc", tipo, -20.0, -40.0, confirmadoEm, confirmadoEm, 1, 0, null)

    @Test fun fromIdCobreOsCincoEInvalido() {
        assertEquals(TipoAviso.BLITZ, TipoAviso.fromId("blitz"))
        assertEquals(TipoAviso.ACIDENTE, TipoAviso.fromId("acidente"))
        assertEquals(TipoAviso.BURACO, TipoAviso.fromId("buraco"))
        assertEquals(TipoAviso.OBSTACULO, TipoAviso.fromId("obstaculo"))
        assertEquals(TipoAviso.ALAGAMENTO, TipoAviso.fromId("alagamento"))
        assertNull(TipoAviso.fromId("radar"))
        assertNull(TipoAviso.fromId(""))
    }

    @Test fun limiaresEnomes() {
        assertEquals(listOf(800, 300), TipoAviso.BLITZ.limiaresM.toList())
        assertEquals(listOf(500), TipoAviso.ACIDENTE.limiaresM.toList())
        assertEquals(listOf(150), TipoAviso.BURACO.limiaresM.toList())
        assertEquals("Obstáculo na pista", TipoAviso.OBSTACULO.nome)
        assertEquals("Via alagada", TipoAviso.ALAGAMENTO.nome)
    }

    @Test fun antigoNosLimitesPorTipo() {
        // metade da validade: blitz/acidente 1,5 h; obstaculo 3 h; alagamento 6 h; buraco 7 d
        val casos = mapOf(
            TipoAviso.BLITZ to (3 * h / 2),
            TipoAviso.ACIDENTE to (3 * h / 2),
            TipoAviso.OBSTACULO to (6 * h / 2),
            TipoAviso.ALAGAMENTO to (12 * h / 2),
            TipoAviso.BURACO to (14 * 24 * h / 2),
        )
        for ((tipo, metade) in casos) {
            val a = aviso(tipo, 1_000_000L)
            assertFalse(a.antigo(1_000_000L + metade), "$tipo no limite exato nao e antigo")
            assertTrue(a.antigo(1_000_000L + metade + 1), "$tipo passou da metade")
            assertFalse(a.antigo(1_000_000L), "$tipo recem confirmado")
        }
    }

    @Test fun quadradosDentroDoQuadradoDevolveUm() {
        assertEquals(listOf("-21:-41"), quadradosParaBusca(-20.5, -40.5, 1.0))
    }

    @Test fun quadradosPertoDaDivisaDevolveAteQuatro() {
        val q = quadradosParaBusca(-20.001, -40.001, 5.0)
        assertEquals(setOf("-21:-41", "-21:-40", "-20:-41", "-20:-40"), q.toSet())
        assertEquals(4, q.size)
        val dois = quadradosParaBusca(-20.5, -40.001, 5.0)
        assertEquals(setOf("-21:-41", "-21:-40"), dois.toSet())
    }

    @Test fun quadradosNuncaPassamDeQuatro() {
        assertTrue(quadradosParaBusca(-20.0, -40.0, 500.0).size <= 4)
    }
}
