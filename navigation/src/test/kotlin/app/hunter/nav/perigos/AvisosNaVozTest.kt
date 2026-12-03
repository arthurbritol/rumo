package app.hunter.nav.perigos

import app.hunter.model.TrackPoint
import app.hunter.nav.NavProgress
import app.hunter.nav.NavUiState
import app.hunter.nav.avisos.AvisoComunitario
import app.hunter.nav.avisos.TipoAviso
import app.hunter.nav.avisos.comoPerigoPonto
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val M = 111_194.9

private fun aviso(id: String, tipo: TipoAviso, eastM: Double, northM: Double = 0.0) =
    AvisoComunitario(id, tipo, northM / M, eastM / M, 0L, 0L, 1, 0, null)

class AvisosNaVozTest {
    private val rota = rotaLeste()

    @Test fun `os 5 tipos viram perigos da categoria comunidade com os limiares do plano`() {
        val esperado = mapOf(
            TipoAviso.BLITZ to intArrayOf(800, 300),
            TipoAviso.ACIDENTE to intArrayOf(500),
            TipoAviso.OBSTACULO to intArrayOf(300),
            TipoAviso.BURACO to intArrayOf(150),
            TipoAviso.ALAGAMENTO to intArrayOf(300),
        )
        for ((tipo, limiares) in esperado) {
            val p = aviso("1:2:abc", tipo, 10.0).comoPerigoPonto()
            assertEquals(CategoriaPerigo.COMUNIDADE, p.tipo.categoria)
            assertContentEquals(limiares, p.tipo.limiaresM)
            assertEquals(tipo.nome, p.tipo.nome)
            assertEquals("a:1:2:abc", p.id)
            assertNull(p.direcaoGraus)
        }
        // um Perigo por tipo, sem repetir
        assertEquals(5, TipoAviso.entries.map { aviso("x", it, 0.0).comoPerigoPonto().tipo }.toSet().size)
    }

    @Test fun `categoria comunidade ligada por padrao`() {
        assertTrue(CategoriaPerigo.COMUNIDADE in CategoriaPerigo.padrao())
        assertEquals("Avisos da comunidade", CategoriaPerigo.COMUNIDADE.rotulo)
    }

    @Test fun `aviso a 39 m da rota entra e a 41 m nao`() {
        val ps = listOf(
            aviso("perto", TipoAviso.BURACO, 1_300.0, 39.0).comoPerigoPonto(),
            aviso("longe", TipoAviso.BURACO, 1_400.0, 41.0).comoPerigoPonto(),
        )
        val r = PerigosAdiante.adiante(ll(1_000.0), 90.0, 15.0, rota, 1_000.0, ps)
        assertEquals(listOf("a:perto"), r.map { it.perigo.id })
    }

    @Test fun `radar continua com 30 m de desvio`() {
        val r = PerigosAdiante.adiante(ll(1_000.0), 90.0, 15.0, rota, 1_000.0, listOf(perigo("r", 1_300.0, 35.0)))
        assertTrue(r.isEmpty())
    }

    @Test fun `aviso atras do usuario nao toca`() {
        val av = AvisadorDePerigos()
        val ps = listOf(aviso("atras", TipoAviso.BLITZ, 800.0).comoPerigoPonto())
        val r = av.atualizar(ll(1_000.0), 90.0, 15.0, rota, 1_000.0, ps)
        assertNull(r.alerta)
        assertTrue(r.falas.isEmpty())
    }

    @Test fun `blitz fala a 800 e a 300 m na rota`() {
        val av = AvisadorDePerigos()
        val ps = listOf(aviso("b", TipoAviso.BLITZ, 2_000.0, 20.0).comoPerigoPonto())
        assertEquals(listOf("Blitz à frente, 800 metros."), av.atualizar(ll(1_210.0), 90.0, 15.0, rota, 1_210.0, ps).falas)
        assertTrue(av.atualizar(ll(1_400.0), 90.0, 15.0, rota, 1_400.0, ps).falas.isEmpty())
        assertEquals(listOf("Blitz à frente, 300 metros."), av.atualizar(ll(1_710.0), 90.0, 15.0, rota, 1_710.0, ps).falas)
    }

    @Test fun `sem rota o aviso da comunidade nao toca`() {
        val av = AvisadorDePerigos()
        val ps = listOf(aviso("b", TipoAviso.ACIDENTE, 1_300.0).comoPerigoPonto())
        val r = av.atualizar(ll(1_000.0), 90.0, 15.0, null, null, ps)
        assertNull(r.alerta)
        assertTrue(r.falas.isEmpty())
    }

    // ---------- monitor ----------

    private var t = 0L
    private var cats = CategoriaPerigo.padrao()
    private val publicados = mutableListOf<AlertaPerigo?>()

    private fun ponto(along: Double) = TrackPoint(t, 0.0, along / M, speedMps = 15f, accuracyM = 5f, bearingDeg = 90f)

    private fun navegando(along: Double): NavUiState {
        val m = rota.maneuvers
        val prog = NavProgress(along, 5_000 - along, 0.0, 0, m[0], 0.0, m[1], 2.0, false, false)
        return NavUiState(active = true, route = rota, progress = prog, routeVersion = 1)
    }

    @Test fun `monitor fala os avisos da comunidade e respeita o interruptor`() {
        val comunidade = listOf(aviso("ac", TipoAviso.ACIDENTE, 1_400.0, 10.0).comoPerigoPonto())
        val m = PerigoMonitor(
            repo = null, categorias = { cats }, publicar = { publicados += it }, agora = { t },
            perigos = { emptyList() }, comunidade = { comunidade },
        )
        assertEquals(listOf("Acidente à frente, 500 metros."), m.onPoint(ponto(910.0), navegando(910.0)))
        assertEquals("a:ac", publicados.last()!!.perigo.id)

        val desligado = PerigoMonitor(
            repo = null, categorias = { cats }, publicar = { publicados += it }, agora = { t },
            perigos = { emptyList() }, comunidade = { comunidade },
        )
        cats = cats - CategoriaPerigo.COMUNIDADE
        assertTrue(desligado.onPoint(ponto(910.0), navegando(910.0)).isEmpty())
        assertNull(publicados.last())
    }

    @Test fun `pinos do mapa nunca levam avisos da comunidade`() {
        val ps = listOf(perigo("r", 100.0), aviso("x", TipoAviso.BLITZ, 100.0).comoPerigoPonto())
        assertEquals(listOf("r"), PerigosNoMapa.selecionar(ps, CategoriaPerigo.values().toSet(), 0.0, 0.0).map { it.id })
    }
}
