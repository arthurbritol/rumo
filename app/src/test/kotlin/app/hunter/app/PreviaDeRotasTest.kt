package app.hunter.app

import app.hunter.nav.Place
import app.hunter.nav.Route
import app.hunter.nav.RouteProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PreviaDeRotasTest {
    private fun rota(km: Double) = Route(emptyList(), emptyList(), km * 1000, km * 60, false, false, RouteProfile.FASTEST)
    private val lugar = Place("A", "A", 1.0, 1.0)
    private val outro = Place("B", "B", 2.0, 2.0)
    private val principal = rota(10.0)
    private val alt1 = rota(11.0)
    private val alt2 = rota(12.0)
    private fun previa(place: Place = lugar, perfil: RouteProfile = RouteProfile.FASTEST, via: Place? = null) =
        PreviewUi(place, perfil, routes = listOf(principal), loading = false, via = via)

    @Test
    fun `principal e publicada antes de pedir as alternativas`() { runBlocking {
        val log = mutableListOf<String>()
        carregarRotasEmDuasEtapas(
            pedir = { n -> log += "pedir$n"; if (n == 0) listOf(principal) else listOf(principal, alt1, alt2) },
            publicarPrincipal = { log += "publicar" },
            anexar = { _, alts -> log += "anexar${alts.size}" },
        )
        assertEquals(listOf("pedir0", "publicar", "pedir2", "anexar3"), log)
    }
    }

    @Test
    fun `falha das alternativas e silenciosa e cancelamento propaga`() { runBlocking {
        var publicou = false
        carregarRotasEmDuasEtapas(
            pedir = { n -> if (n == 0) listOf(principal) else error("timeout") },
            publicarPrincipal = { publicou = true },
            anexar = { _, _ -> error("nao deveria anexar") },
        )
        assertTrue(publicou)
        assertFailsWith<CancellationException> {
            carregarRotasEmDuasEtapas(
                pedir = { n -> if (n == 0) listOf(principal) else throw CancellationException("x") },
                publicarPrincipal = {}, anexar = { _, _ -> },
            )
        }
    }
    }

    @Test
    fun `com via nao pede alternativas`() { runBlocking {
        val pedidos = mutableListOf<Int>()
        carregarRotasEmDuasEtapas(
            pedir = { n -> pedidos += n; listOf(principal) },
            publicarPrincipal = {}, anexar = { _, _ -> }, comAlternativas = false,
        )
        assertEquals(listOf(0), pedidos)
    }
    }

    @Test
    fun `anexa depois da principal mantendo a selecao`() {
        val r = previa().comAlternativas(previa(), principal, listOf(principal, alt1, alt2))!!
        assertEquals(listOf(principal, alt1, alt2), r.routes)
        assertEquals(0, r.selected)
        assertSame(principal, r.route)
    }

    @Test
    fun `descarta se destino perfil ou via mudou`() {
        val req = previa()
        for (cur in listOf(previa(place = outro), previa(perfil = RouteProfile.CURVES), previa(via = outro))) {
            assertSame(cur, cur.comAlternativas(req, principal, listOf(principal, alt1)))
        }
    }

    @Test
    fun `descarta se a rota principal nao e mais a primeira ou previa sumiu`() {
        val req = previa()
        val trocada = req.copy(routes = listOf(rota(10.0)))
        assertSame(trocada, trocada.comAlternativas(req, principal, listOf(principal, alt1)))
        assertEquals(null, (null as PreviewUi?).comAlternativas(req, principal, listOf(principal, alt1)))
    }

    @Test
    fun `selecao ja avancada nao e sobrescrita`() {
        val req = previa()
        val cur = req.copy(selected = 1)
        assertSame(cur, cur.comAlternativas(req, principal, listOf(principal, alt1)))
    }
}
