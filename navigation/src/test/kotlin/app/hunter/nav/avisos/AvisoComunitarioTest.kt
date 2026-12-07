package app.hunter.nav.avisos

import app.hunter.nav.LatLon
import app.hunter.nav.Maneuver
import app.hunter.nav.Route
import app.hunter.nav.RouteProfile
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

    // ---------- busca pela rota (A1) ----------

    @Test fun semRotaOrdemDeSempre() {
        assertEquals(
            listOf("-21:-41", "-21:-40", "-20:-41", "-20:-40"),
            quadradosParaBusca(-20.1, -40.1, 20.0, rotaAdiante = emptyList()),
        )
    }

    @Test fun rotaAdianteEntraLogoDepoisDoQuadradoDoAparelho() {
        // Indo para o norte: cruza a divisa -20 a ~11 km; esse quadrado sobe para logo depois do do aparelho.
        val rota = (0..30).map { LatLon(-20.1 + it * 0.009, -40.1) }
        assertEquals(
            listOf("-21:-41", "-20:-41", "-21:-40", "-20:-40"),
            quadradosParaBusca(-20.1, -40.1, 20.0, rota),
        )
    }

    @Test fun rotaAdianteAcrescentaQuadradoForaDoRaio() {
        // Aparelho a ~21 km da divisa leste (fora dos 20 km): sem rota um quadrado só; a rota para o leste traz o vizinho.
        assertEquals(listOf("-21:-41"), quadradosParaBusca(-20.5, -40.2, 20.0))
        val rota = (0..30).map { LatLon(-20.5, -40.2 + it * 0.0096) }
        assertEquals(listOf("-21:-41", "-21:-40"), quadradosParaBusca(-20.5, -40.2, 20.0, rota))
    }

    @Test fun rotaNuncaPassaDeQuatroEPriorizaOsPrimeirosDaRota() {
        val rota = listOf(
            LatLon(-20.5, -40.5), LatLon(-19.5, -40.5), LatLon(-18.5, -40.5), LatLon(-17.5, -40.5), LatLon(-16.5, -40.5),
        )
        assertEquals(listOf("-21:-41", "-20:-41", "-19:-41", "-18:-41"), quadradosParaBusca(-20.5, -40.5, 1.0, rota))
    }

    private fun rotaNorte(km: Int): Route {
        // vértices a cada 5 km para o norte, a partir de (-20.5, -40.5)
        val passo = 5_000.0 / 111_194.9
        val shape = (0..km / 5).map { LatLon(-20.5 + it * passo, -40.5) }
        val ms = listOf(Maneuver(1, "Siga", "Siga.", null, km * 1000.0, 600.0, 0, shape.lastIndex, null))
        return Route(shape, ms, km * 1000.0, 600.0, false, false, RouteProfile.FASTEST)
    }

    @Test fun pontosDaRotaAdianteVaoAte30kmComPassoDeAte1km() {
        val rota = rotaNorte(100)
        val pts = pontosDaRotaAdiante(rota, 10_000.0)
        assertTrue(pts.size in 31..40, "${pts.size}")
        // começa onde o aparelho está e para em ~40 km do início (10 + 30)
        assertEquals(-20.5 + 10_000.0 / 111_194.9, pts.first().lat, 1e-6)
        assertEquals(-20.5 + 40_000.0 / 111_194.9, pts.last().lat, 1e-6)
        for (i in 1 until pts.size) {
            val d = (pts[i].lat - pts[i - 1].lat) * 111_194.9
            assertTrue(d > 0.0 && d <= 1_000.0 + 1e-6, "passo $d")
        }
    }

    @Test fun pontosDaRotaAdiantePertoDoFimParamNoFim() {
        val rota = rotaNorte(20)
        val pts = pontosDaRotaAdiante(rota, 15_000.0)
        assertEquals(rota.shape.last().lat, pts.last().lat, 1e-9)
        assertTrue(pts.size in 5..7)
        assertTrue(pontosDaRotaAdiante(rota, 25_000.0).size <= 1)
    }

    @Test fun rumoAusenteENulo() {
        assertNull(aviso(TipoAviso.BLITZ, 0L).rumo)
        assertEquals(90, aviso(TipoAviso.BLITZ, 0L).copy(rumo = 90).rumo)
    }
}
