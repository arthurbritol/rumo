package app.hunter.nav.overpass

import app.hunter.nav.Http
import app.hunter.nav.HttpFailure
import app.hunter.nav.lugares.Lugar
import app.hunter.nav.lugares.LugarSource
import app.hunter.nav.perigos.PerigoPonto
import app.hunter.nav.perigos.PerigoSource
import app.hunter.nav.perigos.TileId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ProxyOverpassTest {
    private val radar = """{"elements":[{"type":"node","id":7,"lat":-8.05,"lon":-34.93,"tags":{"highway":"speed_camera","maxspeed":"60"}}]}"""
    private val lugar = """{"elements":[{"type":"node","id":9,"lat":-8.05,"lon":-34.93,"tags":{"name":"Mirante","tourism":"viewpoint"}}]}"""
    private val vazio = """{"version":0.6,"elements":[]}"""
    private val tile = TileId(1450, 819)

    private class FakeHttp(var resposta: () -> String) : Http {
        val chamadas = ArrayList<String>()
        override suspend fun get(url: String): String { chamadas += url; return resposta() }
        override suspend fun postJson(url: String, body: String) = error("não usado")
    }

    private class FakePerigos : PerigoSource {
        var chamadas = 0
        override suspend fun buscar(tile: TileId): List<PerigoPonto> { chamadas++; return emptyList() }
    }

    private class FakeLugares : LugarSource {
        var chamadas = 0
        override suspend fun buscar(tile: TileId): List<Lugar> { chamadas++; return emptyList() }
    }

    @Test fun `url montada e sem barra dupla`() = runTest {
        val http = FakeHttp { vazio }
        ProxyOverpass("https://p.example", http).buscar("perigos", tile)
        ProxyOverpass("https://p.example/", http).buscar("lugares", TileId(3, -4))
        assertEquals(listOf("https://p.example/v1/perigos/1450/819", "https://p.example/v1/lugares/3/-4"), http.chamadas)
    }

    @Test fun `base com espacos e aparada e https vazio desliga`() = runTest {
        val http = FakeHttp { vazio }
        ProxyOverpass("  https://p  ", http).buscar("perigos", tile)
        assertEquals(listOf("https://p/v1/perigos/1450/819"), http.chamadas)
        val http2 = FakeHttp { vazio }
        assertNull(ProxyOverpass("https://", http2).buscar("perigos", tile))
        assertEquals(0, http2.chamadas.size)
    }

    @Test fun `base vazia ou invalida nunca chama o proxy`() = runTest {
        for (base in listOf("", "   ", "nao-e-url", "ftp://x")) {
            val http = FakeHttp { vazio }
            assertNull(ProxyOverpass(base, http).buscar("perigos", tile), base)
            assertEquals(0, http.chamadas.size, base)
        }
    }

    @Test fun `perigos proxy ok usa o corpo e nao chama espelhos`() = runTest {
        val http = FakeHttp { radar }
        val esp = FakePerigos()
        val ps = PerigoProxyOuEspelhos(ProxyOverpass("https://p", http), esp).buscar(tile)
        assertEquals(listOf("n7"), ps.map { it.id })
        assertEquals(0, esp.chamadas)
    }

    @Test fun `perigos proxy com elements vazio e resultado valido`() = runTest {
        val http = FakeHttp { vazio }
        val esp = FakePerigos()
        val src = PerigoProxyOuEspelhos(ProxyOverpass("https://p", http), esp)
        assertEquals(emptyList(), src.buscar(tile))
        assertEquals(0, esp.chamadas)
        src.buscar(tile)
        assertEquals(2, http.chamadas.size)
    }

    @Test fun `perigos proxy lanca cai nos espelhos e fica de lado 5 min`() = runTest {
        var t = 1_000L
        val http = FakeHttp { throw HttpFailure(500, "HTTP 500") }
        val esp = FakePerigos()
        val src = PerigoProxyOuEspelhos(ProxyOverpass("https://p", http) { t }, esp)
        src.buscar(tile)
        assertEquals(1, esp.chamadas)
        assertEquals(1, http.chamadas.size)
        t += ProxyOverpass.PAUSA_PROXY_MS - 1
        src.buscar(tile)
        assertEquals(2, esp.chamadas)
        assertEquals(1, http.chamadas.size)
        t += 1
        src.buscar(tile)
        assertEquals(3, esp.chamadas)
        assertEquals(2, http.chamadas.size)
    }

    @Test fun `perigos 404 do proxy cai nos espelhos sem pausar o proxy`() = runTest {
        var falha = true
        val http = FakeHttp { if (falha) throw HttpFailure(404, "HTTP 404") else radar }
        val esp = FakePerigos()
        val src = PerigoProxyOuEspelhos(ProxyOverpass("https://p", http) { 0L }, esp)
        src.buscar(tile)
        assertEquals(1, esp.chamadas)
        falha = false
        assertEquals(listOf("n7"), src.buscar(TileId(1, 1)).map { it.id })
        assertEquals(1, esp.chamadas)
        assertEquals(2, http.chamadas.size)
    }

    @Test fun `lugares 404 cai nos espelhos sem pausar e 500 pausa`() = runTest {
        val http404 = FakeHttp { throw HttpFailure(404, "HTTP 404") }
        val esp = FakeLugares()
        val src = LugarProxyOuEspelhos(ProxyOverpass("https://p", http404) { 0L }, esp)
        src.buscar(tile)
        src.buscar(tile)
        assertEquals(2, esp.chamadas)
        assertEquals(2, http404.chamadas.size)
        val http500 = FakeHttp { throw HttpFailure(500, "HTTP 500") }
        val esp2 = FakeLugares()
        val src2 = LugarProxyOuEspelhos(ProxyOverpass("https://p", http500) { 0L }, esp2)
        src2.buscar(tile)
        src2.buscar(tile)
        assertEquals(2, esp2.chamadas)
        assertEquals(1, http500.chamadas.size)
    }

    @Test fun `perigos corpo invalido ou remark cai nos espelhos e marca de lado`() = runTest {
        for (corpo in listOf("<html>oops</html>", """{"elements":[],"remark":"runtime error: Query timed out"}""")) {
            val http = FakeHttp { corpo }
            val esp = FakePerigos()
            val src = PerigoProxyOuEspelhos(ProxyOverpass("https://p", http) { 0L }, esp)
            src.buscar(tile)
            src.buscar(tile)
            assertEquals(2, esp.chamadas, corpo)
            assertEquals(1, http.chamadas.size, corpo)
        }
    }

    @Test fun `perigos base vazia vai direto aos espelhos`() = runTest {
        val http = FakeHttp { radar }
        val esp = FakePerigos()
        PerigoProxyOuEspelhos(ProxyOverpass("", http), esp).buscar(tile)
        assertEquals(1, esp.chamadas)
        assertEquals(0, http.chamadas.size)
    }

    @Test fun `lugares proxy ok usa o corpo e nao chama espelhos`() = runTest {
        val http = FakeHttp { lugar }
        val esp = FakeLugares()
        val ls = LugarProxyOuEspelhos(ProxyOverpass("https://p/", http), esp).buscar(tile)
        assertEquals(listOf("Mirante"), ls.map { it.nome })
        assertEquals(0, esp.chamadas)
        assertEquals(listOf("https://p/v1/lugares/1450/819"), http.chamadas)
    }

    @Test fun `lugares elements vazio e resultado valido`() = runTest {
        val esp = FakeLugares()
        assertEquals(emptyList(), LugarProxyOuEspelhos(ProxyOverpass("https://p", FakeHttp { vazio }), esp).buscar(tile))
        assertEquals(0, esp.chamadas)
    }

    @Test fun `lugares falha cai nos espelhos e fica de lado`() = runTest {
        var t = 0L
        val http = FakeHttp { throw java.io.IOException("sem rede") }
        val esp = FakeLugares()
        val src = LugarProxyOuEspelhos(ProxyOverpass("https://p", http) { t }, esp)
        src.buscar(tile)
        src.buscar(tile)
        assertEquals(2, esp.chamadas)
        assertEquals(1, http.chamadas.size)
        t = ProxyOverpass.PAUSA_PROXY_MS
        src.buscar(tile)
        assertEquals(2, http.chamadas.size)
    }

    @Test fun `lugares corpo invalido ou remark cai nos espelhos`() = runTest {
        for (corpo in listOf("nao json", """{"elements":[],"remark":"x"}""")) {
            val http = FakeHttp { corpo }
            val esp = FakeLugares()
            val src = LugarProxyOuEspelhos(ProxyOverpass("https://p", http) { 0L }, esp)
            src.buscar(tile)
            src.buscar(tile)
            assertEquals(2, esp.chamadas, corpo)
            assertEquals(1, http.chamadas.size, corpo)
        }
    }

    @Test fun `proxy compartilhado a falha de um lado poe os dois de lado`() = runTest {
        val http = FakeHttp { throw HttpFailure(503, "HTTP 503") }
        val proxy = ProxyOverpass("https://p", http) { 0L }
        PerigoProxyOuEspelhos(proxy, FakePerigos()).buscar(tile)
        LugarProxyOuEspelhos(proxy, FakeLugares()).buscar(tile)
        assertEquals(1, http.chamadas.size)
    }

    @Test fun `cancelamento propaga e nao poe o proxy de lado`() = runTest {
        var cancelar = true
        val http = FakeHttp { if (cancelar) throw CancellationException("cancelado") else vazio }
        val proxy = ProxyOverpass("https://p", http) { 0L }
        assertFailsWith<CancellationException> { proxy.buscar("perigos", tile) }
        val ep = FakePerigos()
        val el = FakeLugares()
        assertFailsWith<CancellationException> { PerigoProxyOuEspelhos(proxy, ep).buscar(tile) }
        assertFailsWith<CancellationException> { LugarProxyOuEspelhos(proxy, el).buscar(tile) }
        assertEquals(0, ep.chamadas)
        assertEquals(0, el.chamadas)
        assertEquals(3, http.chamadas.size)
        cancelar = false
        assertEquals(vazio, proxy.buscar("perigos", tile))
        assertEquals(4, http.chamadas.size)
    }
}
