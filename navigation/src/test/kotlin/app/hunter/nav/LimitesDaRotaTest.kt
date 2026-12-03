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

    /** Aresta com limite (null = ausente) e comprimento em metros (o servidor responde em km). */
    private fun aresta(kmh: Int?, m: Double, extra: String = ""): String {
        val lim = if (kmh != null) "\"speed_limit\":$kmh," else ""
        return "{" + lim + "\"length\":" + (m / 1000.0) + extra + "}"
    }
    private fun edges(vararg a: String) = "{\"edges\":[" + a.joinToString(",") + "],\"units\":\"kilometers\"}"

    @Test fun `parse posiciona as arestas pelo comprimento e trata limite presente ausente e zero`() {
        val cum = rota(13).cumulativeM
        val d = cum[12]
        val r = ValhallaClient.parseLimites(edges(aresta(50, d * .4), aresta(null, d * .3), aresta(0, d * .1), aresta(80, d * .2)), 0, 12, cum)
        assertEquals(listOf(50, null, null, 80), r.map { it.limiteKmh })
        assertEquals(0.0, r[0].deM, 1e-9)
        assertEquals(d * .4, r[0].ateM, 1e-6)
        assertEquals(r[0].ateM, r[1].deM, 1e-9)
        assertEquals(d, r[3].ateM, 1e-9)
    }

    @Test fun `parse parte do inicio da fatia na rota inteira`() {
        val cum = rota(2000).cumulativeM
        val d = cum[1500] - cum[999]
        val r = ValhallaClient.parseLimites(edges(aresta(50, d / 2), aresta(70, d / 2)), 999, 1500, cum)
        assertEquals(cum[999], r[0].deM, 1e-9)
        assertEquals(cum[999] + d / 2, r[0].ateM, 1e-6)
        assertEquals(cum[1500], r[1].ateM, 1e-9)
    }

    @Test fun `parse ignora indices de forma e normaliza a escala dentro de 15 por cento`() {
        val cum = rota(13).cumulativeM
        val d = cum[12]
        // indices absurdos (forma do servidor diferente da enviada) sao ignorados; soma 10% maior e normalizada
        val r = ValhallaClient.parseLimites(
            edges(aresta(50, d * .55, ",\"begin_shape_index\":500,\"end_shape_index\":900"), aresta(80, d * .55, ",\"begin_shape_index\":3,\"end_shape_index\":1")), 0, 12, cum)
        assertEquals(2, r.size)
        assertEquals(cum[12] / 2, r[0].ateM, 1e-6)
        assertEquals(cum[12], r[1].ateM, 1e-9)
        for (i in r.indices) { assertTrue(r[i].deM < r[i].ateM); assertTrue(r[i].deM >= cum[0] && r[i].ateM <= cum[12]) }
    }

    @Test fun `parse com soma divergente ou aresta sem comprimento e desconhecida`() {
        val cum = rota(13).cumulativeM
        val d = cum[12]
        assertTrue(ValhallaClient.parseLimites(edges(aresta(50, d * 1.3)), 0, 12, cum).isEmpty())
        assertTrue(ValhallaClient.parseLimites(edges(aresta(50, d * .7)), 0, 12, cum).isEmpty())
        assertTrue(ValhallaClient.parseLimites(edges(aresta(50, d / 2), "{\"speed_limit\":40}"), 0, 12, cum).isEmpty())
        assertTrue(ValhallaClient.parseLimites("{\"trip\":{}}", 0, 12, cum).isEmpty())
        assertTrue(ValhallaClient.parseLimites(edges(), 0, 12, cum).isEmpty())
        assertFailsWith<Exception> { ValhallaClient.parseLimites("nao e json", 0, 12, cum) }
    }

    @Test fun `fatiar por pontos repete um ponto entre fatias e cobre tudo`() {
        assertEquals(listOf(0..9), ValhallaClient.fatiar(rota(10).cumulativeM, 1000))
        assertEquals(listOf(0..999), ValhallaClient.fatiar(rota(1000).cumulativeM))
        assertEquals(listOf(0..999, 999..1500), ValhallaClient.fatiar(rota(1501).cumulativeM))
        assertEquals(listOf(0..3, 3..6, 6..9), ValhallaClient.fatiar(rota(10).cumulativeM, 4))
        assertTrue(ValhallaClient.fatiar(rota(1).cumulativeM).isEmpty())
    }

    private fun esparsa() = Route(List(31) { LatLon(0.0, it * 0.1) }, emptyList(), 0.0, 0.0, false, false, RouteProfile.FASTEST)

    @Test fun `fatiar por distancia limita cada fatia a 100 km mesmo com poucos pontos`() {
        val cum = esparsa().cumulativeM // 31 pontos a ~11,1 km: ~334 km
        val f = ValhallaClient.fatiar(cum)
        assertTrue(f.size >= 3, "fatias: $f")
        assertEquals(0, f.first().first)
        assertEquals(30, f.last().last)
        for (i in f.indices) {
            assertTrue(cum[f[i].last] - cum[f[i].first] <= 100_000.0 + 1e-6)
            if (i > 0) assertEquals(f[i - 1].last, f[i].first)
        }
        assertEquals(listOf(0..1), ValhallaClient.fatiar(doubleArrayOf(0.0, 250_000.0))) // segmento unico longo
    }

    @Test fun `pedido usa costing, forma casada e atributos`() {
        val pts = listOf(LatLon(-8.0, -34.0), LatLon(-8.001, -34.002))
        val moto = Json.parseToJsonElement(ValhallaClient.buildLimitesRequest(pts, TipoDeRota.MOTO)).jsonObject
        assertEquals("motorcycle", moto["costing"]!!.jsonPrimitive.content)
        assertEquals("edge_walk", moto["shape_match"]!!.jsonPrimitive.content)
        assertEquals(Polyline.encode(pts, 6), moto["encoded_polyline"]!!.jsonPrimitive.content)
        val f = moto["filters"]!!.jsonObject
        assertEquals("include", f["action"]!!.jsonPrimitive.content)
        assertEquals(listOf("edge.speed_limit", "edge.length", "edge.road_class"), f["attributes"]!!.jsonArray.map { it.jsonPrimitive.content })
        val carro = Json.parseToJsonElement(ValhallaClient.buildLimitesRequest(pts, TipoDeRota.CARRO)).jsonObject
        assertEquals("auto", carro["costing"]!!.jsonPrimitive.content)
    }

    @Test fun `limites de rota curta faz um pedido`() = runBlocking {
        val r = rota(13)
        val d = r.cumulativeM[12]
        val http = FakeHttp { _, _ -> edges(aresta(50, d * .8), aresta(80, d * .2)) }
        val l = ValhallaClient(http, "http://x").limites(r, TipoDeRota.MOTO)
        assertEquals(1, http.corpos.size)
        assertEquals(50, l!!.limiteEm(10.0))
        assertEquals(80, l.limiteEm(r.cumulativeM[11]))
    }

    /** Resposta da fatia [ini]..[fim] com um limite so, comprimento exato. */
    private fun fatia(r: Route, ini: Int, fim: Int, kmh: Int) = edges(aresta(kmh, r.cumulativeM[fim] - r.cumulativeM[ini]))

    @Test fun `rota longa e fatiada e posicionada pela distancia`() = runBlocking {
        val r = rota(1501)
        val http = FakeHttp { i, _ -> if (i == 0) fatia(r, 0, 999, 50) else fatia(r, 999, 1500, 70) }
        val l = ValhallaClient(http, "http://x").limites(r, TipoDeRota.CARRO)!!
        assertEquals(2, http.corpos.size)
        assertEquals(50, l.limiteEm(r.cumulativeM[500]))
        assertEquals(70, l.limiteEm(r.cumulativeM[1200]))
        assertEquals(r.cumulativeM[999], l.intervalos[1].deM, 1e-6)
        assertEquals(r.cumulativeM[1500], l.intervalos[1].ateM, 1e-6)
    }

    @Test fun `rota esparsa de 300 km gera varias fatias`() = runBlocking {
        val r = esparsa()
        val fat = ValhallaClient.fatiar(r.cumulativeM)
        val http = FakeHttp { i, _ -> fatia(r, fat[i].first, fat[i].last, 60 + i) }
        val l = ValhallaClient(http, "http://x").limites(r, TipoDeRota.CARRO)!!
        assertTrue(http.corpos.size >= 3)
        assertEquals(fat.size, http.corpos.size)
        assertEquals(60, l.limiteEm(r.cumulativeM[1]))
        assertEquals(60 + fat.size - 1, l.limiteEm(r.cumulativeM[30]))
    }

    @Test fun `aoProgresso recebe o acumulado a cada fatia na ordem`() = runBlocking {
        val r = rota(1501)
        val http = FakeHttp { i, _ -> if (i == 0) fatia(r, 0, 999, 50) else fatia(r, 999, 1500, 70) }
        val parciais = ArrayList<LimitesDaRota>()
        val l = ValhallaClient(http, "http://x").limites(r, TipoDeRota.CARRO) { parciais += it }!!
        assertEquals(2, parciais.size)
        assertEquals(listOf<Int?>(50), parciais[0].intervalos.map { it.limiteKmh })
        assertNull(parciais[0].limiteEm(r.cumulativeM[1200])) // ainda nao buscado = desconhecido
        assertEquals(listOf<Int?>(50, 70), parciais[1].intervalos.map { it.limiteKmh })
        assertEquals(l.intervalos, parciais[1].intervalos)
    }

    @Test fun `fatia que falha ou diverge fica desconhecida e as outras seguem`() = runBlocking {
        val r = rota(1501)
        val http = FakeHttp { i, _ ->
            if (i == 0) throw HttpFailure(400, "HTTP 400") else fatia(r, 999, 1500, 70)
        }
        val l = ValhallaClient(http, "http://x").limites(r, TipoDeRota.MOTO)!!
        assertNull(l.limiteEm(r.cumulativeM[500]))
        assertEquals(70, l.limiteEm(r.cumulativeM[1200]))
        val diverge = FakeHttp { i, _ -> if (i == 0) edges(aresta(50, 5.0)) else fatia(r, 999, 1500, 70) }
        val l2 = ValhallaClient(diverge, "http://x").limites(r, TipoDeRota.MOTO)!!
        assertNull(l2.limiteEm(r.cumulativeM[500]))
        assertEquals(70, l2.limiteEm(r.cumulativeM[1200]))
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

    @Test fun `estimadoEm devolve o estimado so em trecho sem limite real`() {
        val l = LimitesDaRota(listOf(Intervalo(100.0, 200.0, 50), Intervalo(200.0, 300.0, null, 30), Intervalo(300.0, 400.0, null)))
        assertNull(l.estimadoEm(150.0)) // limite real no trecho
        assertEquals(30, l.estimadoEm(200.0))
        assertEquals(30, l.estimadoEm(299.9))
        assertNull(l.estimadoEm(300.0)) // trecho sem nada
        assertNull(l.estimadoEm(99.9))
        assertNull(l.estimadoEm(400.1))
        assertNull(l.estimadoEm(Double.NaN))
        assertNull(LimitesDaRota(emptyList()).estimadoEm(0.0))
        val ultimo = LimitesDaRota(listOf(Intervalo(0.0, 100.0, null, 60)))
        assertEquals(60, ultimo.estimadoEm(100.0)) // fim do ultimo vale
        assertNull(ultimo.limiteEm(50.0)) // limiteEm ignora o estimado
    }

    @Test fun `parse preenche o estimado so sem limite real e pela classe`() {
        val cum = rota(13).cumulativeM
        val d = cum[12]
        val r = ValhallaClient.parseLimites(
            edges(
                aresta(50, d * .25, ",\"road_class\":\"secondary\""),
                aresta(null, d * .25, ",\"road_class\":\"residential\""),
                aresta(null, d * .25, ",\"road_class\":\"bridleway\""),
                aresta(null, d * .25),
            ), 0, 12, cum)
        assertEquals(listOf<Int?>(50, null, null, null), r.map { it.limiteKmh })
        assertEquals(listOf<Int?>(null, 30, null, null), r.map { it.estimadoKmh })
    }

    @Test fun `limiteEstimadoDaClasse segue a tabela`() {
        val tab = mapOf("motorway" to 100, "trunk" to 80, "primary" to 60, "secondary" to 60,
            "tertiary" to 40, "unclassified" to 40, "residential" to 30, "service_other" to 30)
        for ((c, v) in tab) assertEquals(v, ValhallaClient.limiteEstimadoDaClasse(c), c)
        assertNull(ValhallaClient.limiteEstimadoDaClasse(null))
        assertNull(ValhallaClient.limiteEstimadoDaClasse("xyz"))
    }
}
