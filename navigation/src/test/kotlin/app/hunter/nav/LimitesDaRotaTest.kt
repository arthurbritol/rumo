package app.hunter.nav

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LimitesDaRotaTest {
    /** Linha reta para o leste: ponto i fica a ~(i * 11,1 m) do início. */
    private fun rota(n: Int) = Route(
        shape = List(n) { LatLon(0.0, it * 0.0001) },
        maneuvers = emptyList(), distanceM = 0.0, durationS = 0.0, hasToll = false, hasHighway = false,
        profile = RouteProfile.FASTEST,
    )

    private class FakeHttp(val resp: (Int, String) -> String) : Http {
        val corpos = ArrayList<String>()
        override suspend fun get(url: String) = error("sem GET")
        override suspend fun postJson(url: String, body: String): String {
            corpos += body
            return resp(corpos.size - 1, body)
        }
    }

    private val exemplo = """{"edges":[
        {"speed_limit":50,"begin_shape_index":0,"end_shape_index":4,"length":0.05},
        {"begin_shape_index":4,"end_shape_index":7},
        {"speed_limit":0,"begin_shape_index":7,"end_shape_index":9},
        {"speed_limit":80,"begin_shape_index":9,"end_shape_index":12}],"units":"kilometers"}"""

    @Test fun `parse trata limite presente ausente e zero`() {
        val cum = rota(13).cumulativeM
        val r = ValhallaClient.parseLimites(exemplo, 0, cum)
        assertEquals(listOf(50, null, null, 80), r.map { it.limiteKmh })
        assertEquals(cum[4], r[0].ateM, 1e-9)
        assertEquals(cum[4], r[1].deM, 1e-9)
        assertEquals(cum[12], r[3].ateM, 1e-9)
    }

    @Test fun `parse desloca os indices da fatia para a rota inteira`() {
        val cum = rota(2000).cumulativeM
        val r = ValhallaClient.parseLimites(exemplo, 999, cum)
        assertEquals(cum[999], r[0].deM, 1e-9)
        assertEquals(cum[1003], r[0].ateM, 1e-9)
        assertEquals(cum[1011], r[3].ateM, 1e-9)
    }

    @Test fun `parse ignora arestas invalidas e resposta sem edges`() {
        val cum = rota(5).cumulativeM
        assertTrue(ValhallaClient.parseLimites("""{"edges":[{"speed_limit":40,"begin_shape_index":3,"end_shape_index":99},{"speed_limit":40}]}""", 0, cum).isEmpty())
        assertTrue(ValhallaClient.parseLimites("""{"trip":{}}""", 0, cum).isEmpty())
        assertFailsWith<Exception> { ValhallaClient.parseLimites("nao e json", 0, cum) }
    }

    @Test fun `fatiar repete um ponto entre fatias e cobre tudo`() {
        assertEquals(listOf(0..9), ValhallaClient.fatiar(10, 1000))
        assertEquals(listOf(0..999), ValhallaClient.fatiar(1000))
        assertEquals(listOf(0..999, 999..1500), ValhallaClient.fatiar(1501))
        assertEquals(listOf(0..3, 3..6, 6..9), ValhallaClient.fatiar(10, 4))
        assertTrue(ValhallaClient.fatiar(1).isEmpty())
    }

    @Test fun `pedido usa costing, forma casada e atributos`() {
        val pts = listOf(LatLon(-8.0, -34.0), LatLon(-8.001, -34.002))
        val moto = Json.parseToJsonElement(ValhallaClient.buildLimitesRequest(pts, TipoDeRota.MOTO)).jsonObject
        assertEquals("motorcycle", moto["costing"]!!.jsonPrimitive.content)
        assertEquals("edge_walk", moto["shape_match"]!!.jsonPrimitive.content)
        assertEquals(Polyline.encode(pts, 6), moto["encoded_polyline"]!!.jsonPrimitive.content)
        val f = moto["filters"]!!.jsonObject
        assertEquals("include", f["action"]!!.jsonPrimitive.content)
        assertEquals(listOf("edge.speed_limit", "edge.begin_shape_index", "edge.end_shape_index"), f["attributes"]!!.jsonArray.map { it.jsonPrimitive.content })
        val carro = Json.parseToJsonElement(ValhallaClient.buildLimitesRequest(pts, TipoDeRota.CARRO)).jsonObject
        assertEquals("auto", carro["costing"]!!.jsonPrimitive.content)
    }

    @Test fun `limites de rota curta faz um pedido`() = runBlocking {
        val http = FakeHttp { _, _ -> exemplo }
        val l = ValhallaClient(http, "http://x").limites(rota(13), TipoDeRota.MOTO)
        assertEquals(1, http.corpos.size)
        assertEquals(50, l!!.limiteEm(10.0))
        assertEquals(80, l.limiteEm(rota(13).cumulativeM[11]))
    }

    @Test fun `rota longa e fatiada e indices sao deslocados`() = runBlocking {
        val r = rota(1501)
        val http = FakeHttp { i, _ ->
            if (i == 0) """{"edges":[{"speed_limit":50,"begin_shape_index":0,"end_shape_index":999}]}"""
            else """{"edges":[{"speed_limit":70,"begin_shape_index":0,"end_shape_index":501}]}"""
        }
        val l = ValhallaClient(http, "http://x").limites(r, TipoDeRota.CARRO)!!
        assertEquals(2, http.corpos.size)
        assertEquals(50, l.limiteEm(r.cumulativeM[500]))
        assertEquals(70, l.limiteEm(r.cumulativeM[1200]))
        assertEquals(r.cumulativeM[999], l.intervalos[1].deM, 1e-9)
        assertEquals(r.cumulativeM[1500], l.intervalos[1].ateM, 1e-9)
    }

    @Test fun `fatia que falha fica desconhecida e as outras seguem`() = runBlocking {
        val r = rota(1501)
        val http = FakeHttp { i, _ ->
            if (i == 0) throw HttpFailure(400, "HTTP 400") else """{"edges":[{"speed_limit":70,"begin_shape_index":0,"end_shape_index":501}]}"""
        }
        val l = ValhallaClient(http, "http://x").limites(r, TipoDeRota.MOTO)!!
        assertNull(l.limiteEm(r.cumulativeM[500]))
        assertEquals(70, l.limiteEm(r.cumulativeM[1200]))
    }

    @Test fun `todas as fatias falhando devolve null sem lancar`() = runBlocking {
        val http = FakeHttp { _, _ -> throw IOException("sem rede") }
        assertNull(ValhallaClient(http, "http://x").limites(rota(1501), TipoDeRota.MOTO))
        val ruim = FakeHttp { _, _ -> "lixo" }
        assertNull(ValhallaClient(ruim, "http://x").limites(rota(20), TipoDeRota.MOTO))
        assertNull(ValhallaClient(ruim, "http://x").limites(rota(1), TipoDeRota.MOTO))
    }

    @Test fun `cancelamento e relancado`() {
        val http = FakeHttp { _, _ -> throw CancellationException("cancelado") }
        assertFailsWith<CancellationException> { runBlocking { ValhallaClient(http, "http://x").limites(rota(20), TipoDeRota.MOTO) } }
    }

    @Test fun `limiteEm nas bordas antes depois e vazio`() {
        val l = LimitesDaRota(listOf(Intervalo(100.0, 200.0, 50), Intervalo(200.0, 300.0, null), Intervalo(300.0, 400.0, 80)))
        assertNull(l.limiteEm(99.9))
        assertEquals(50, l.limiteEm(100.0))
        assertEquals(50, l.limiteEm(199.9))
        assertNull(l.limiteEm(200.0)) // divisa: vale o trecho seguinte (desconhecido)
        assertEquals(80, l.limiteEm(300.0))
        assertEquals(80, l.limiteEm(400.0)) // fim do último vale
        assertNull(l.limiteEm(400.1))
        assertNull(l.limiteEm(Double.NaN))
        assertNull(LimitesDaRota(emptyList()).limiteEm(0.0))
        assertNotNull(l.intervalos)
    }
}
