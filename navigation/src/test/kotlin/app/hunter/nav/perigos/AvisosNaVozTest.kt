package app.hunter.nav.perigos

import app.hunter.model.TrackPoint
import app.hunter.nav.NavProgress
import app.hunter.nav.NavUiState
import app.hunter.nav.avisos.AvisoComunitario
import app.hunter.nav.avisos.TipoAviso
import app.hunter.nav.avisos.comoPerigoPonto
import app.hunter.nav.avisos.validoAteMs
import app.hunter.nav.avisos.vencido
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

    // ---------- validade (relógio injetado no monitor) ----------

    private val hora = 3_600_000L
    private val dia = 24 * hora

    /** Uma passada do monitor no instante [agoraMs] com um aviso confirmado em [confirmadoEm]: o que fala e o cartão. */
    private fun falaEm(tipo: TipoAviso, confirmadoEm: Long, agoraMs: Long): Pair<List<String>, AlertaPerigo?> {
        val a = AvisoComunitario("v", tipo, 0.0, 1_100.0 / M, confirmadoEm, confirmadoEm, 1, 0, null).comoPerigoPonto()
        var relogio = agoraMs
        val m = PerigoMonitor(
            repo = null, categorias = { CategoriaPerigo.padrao() }, publicar = { publicados += it }, agora = { relogio },
            perigos = { emptyList() }, comunidade = { listOf(a) },
        )
        relogio = agoraMs
        val falas = m.onPoint(ponto(1_000.0), navegando(1_000.0))
        return falas to publicados.last()
    }

    @Test fun `blitz fala ate pouco antes de 3 h e vencida nao fala nem aparece no cartao`() {
        assertEquals(1, falaEm(TipoAviso.BLITZ, 0L, 3 * hora - 1).first.size)
        for (t in listOf(3 * hora, 3 * hora + 1)) {
            val (falas, alerta) = falaEm(TipoAviso.BLITZ, 0L, t)
            assertTrue(falas.isEmpty())
            assertNull(alerta)
        }
    }

    @Test fun `buraco vale 14 dias`() {
        assertEquals(1, falaEm(TipoAviso.BURACO, 0L, 13 * dia).first.size)
        assertTrue(falaEm(TipoAviso.BURACO, 0L, 14 * dia + 1).first.isEmpty())
        assertNull(falaEm(TipoAviso.BURACO, 0L, 14 * dia + 1).second)
    }

    @Test fun `aviso renovado volta a valer e o vencimento segue o relogio do monitor`() {
        var relogio = 0L
        var lista = listOf(AvisoComunitario("r", TipoAviso.ACIDENTE, 0.0, 1_300.0 / M, 0L, 0L, 1, 0, null).comoPerigoPonto())
        val m = PerigoMonitor(
            repo = null, categorias = { CategoriaPerigo.padrao() }, publicar = { publicados += it }, agora = { relogio },
            perigos = { emptyList() }, comunidade = { lista },
        )
        relogio = 3 * hora - 10_000
        assertEquals("a:r", m.let { it.onPoint(ponto(1_000.0), navegando(1_000.0)); publicados.last()!!.perigo.id })
        // mesma lista, só o relógio andou: venceu e o cartão some
        relogio = 3 * hora + 1
        assertTrue(m.onPoint(ponto(1_000.0), navegando(1_000.0)).isEmpty())
        assertNull(publicados.last())
        // um novo "sim" chegou na busca seguinte: vale de novo
        lista = listOf(AvisoComunitario("r", TipoAviso.ACIDENTE, 0.0, 1_300.0 / M, 0L, 3 * hora, 2, 0, null).comoPerigoPonto())
        relogio += 1_000
        m.onPoint(ponto(1_000.0), navegando(1_000.0))
        assertEquals("a:r", publicados.last()!!.perigo.id)
    }

    @Test fun `vencido segue a regra do servidor`() {
        val a = AvisoComunitario("x", TipoAviso.OBSTACULO, 0.0, 0.0, 0L, 100L, 1, 0, null)
        assertEquals(100L + 6 * hora, a.validoAteMs())
        assertTrue(!a.vencido(100L + 6 * hora - 1))
        assertTrue(a.vencido(100L + 6 * hora))
        assertEquals(a.validoAteMs(), a.comoPerigoPonto().validoAteMs)
    }

    @Test fun `pinos do mapa nunca levam avisos da comunidade`() {
        val ps = listOf(perigo("r", 100.0), aviso("x", TipoAviso.BLITZ, 100.0).comoPerigoPonto())
        assertEquals(listOf("r"), PerigosNoMapa.selecionar(ps, CategoriaPerigo.values().toSet(), 0.0, 0.0).map { it.id })
    }

    // ---------- rumo do aviso (A2) ----------

    private fun comRumo(rumo: Int?) =
        AvisoComunitario("r", TipoAviso.BLITZ, 20.0 / M, 1_300.0 / M, 0L, 0L, 1, 0, null, rumo = rumo).comoPerigoPonto()

    private fun adianteNaRotaLeste(p: PerigoPonto) = PerigosAdiante.adiante(ll(1_000.0), 90.0, 15.0, rota, 1_000.0, listOf(p))

    @Test fun `aviso com rumo do mesmo sentido da rota vale`() {
        assertEquals(1, adianteNaRotaLeste(comRumo(90)).size)
        assertEquals(1, adianteNaRotaLeste(comRumo(10)).size) // 80 graus
        assertEquals(1, adianteNaRotaLeste(comRumo(170)).size) // 80 graus
    }

    @Test fun `aviso com rumo da pista oposta nao vale`() {
        assertTrue(adianteNaRotaLeste(comRumo(270)).isEmpty())
        assertTrue(adianteNaRotaLeste(comRumo(0)).isEmpty()) // 90 graus exatos: não fala
        assertTrue(adianteNaRotaLeste(comRumo(180)).isEmpty())
    }

    @Test fun `aviso sem rumo fala como antes`() {
        val p = comRumo(null)
        assertNull(p.direcaoGraus)
        assertEquals(1, adianteNaRotaLeste(p).size)
    }

    @Test fun `rumo do aviso vira direcao do ponto`() {
        assertEquals(270.0, comRumo(270).direcaoGraus)
    }

    @Test fun `monitor nao fala aviso da pista oposta`() {
        val oposto = listOf(AvisoComunitario("o", TipoAviso.ACIDENTE, 10.0 / M, 1_400.0 / M, 0L, 0L, 1, 0, null, rumo = 270).comoPerigoPonto())
        val m = PerigoMonitor(
            repo = null, categorias = { CategoriaPerigo.padrao() }, publicar = { publicados += it }, agora = { t },
            perigos = { emptyList() }, comunidade = { oposto },
        )
        assertTrue(m.onPoint(ponto(910.0), navegando(910.0)).isEmpty())
        assertNull(publicados.last())
    }
}
