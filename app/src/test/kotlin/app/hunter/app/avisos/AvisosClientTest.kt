package app.hunter.app.avisos

import app.hunter.nav.avisos.TipoAviso
import app.hunter.nav.avisos.Voto
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AvisosClientTest {
    private lateinit var server: MockWebServer
    private val pedidosDeToken = mutableListOf<Boolean>()

    @BeforeTest fun up() { server = MockWebServer(); server.start() }
    @AfterTest fun down() { server.shutdown() }

    private fun client(token: String? = "tok") = AvisosClient(
        server.url("/").toString(),
        { forcar -> pedidosDeToken.add(forcar); if (token == null) null else if (forcar) "novo" else token },
    )

    private val avisoJson = """{"id":"-21:-41:0123456789abcdef","tipo":"blitz","lat":-20.5,"lon":-40.5,"criadoEm":1000,"confirmadoEm":2000,"sim":2,"nao":1,"meuVoto":"sim","extra":1}"""
    private val id = "-21:-41:0123456789abcdef"

    @Test fun listar200DevolveNovoComEtag(): Unit = runBlocking {
        server.enqueue(MockResponse().setBody("""{"avisos":[$avisoJson,{"id":"x","tipo":"desconhecido","lat":0,"lon":0,"criadoEm":1,"confirmadoEm":1,"sim":0,"nao":0,"meuVoto":null}]}""").setHeader("ETag", "\"abc\""))
        val r = client().listar("-21:-41")
        assertIs<ResultadoLista.Novo>(r)
        assertEquals("\"abc\"", r.etag)
        assertEquals(1, r.avisos.size)
        val a = r.avisos[0]
        assertEquals(TipoAviso.BLITZ, a.tipo)
        assertEquals(2000L, a.confirmadoEmMs)
        assertEquals(Voto.SIM, a.meuVoto)
        val req = server.takeRequest()
        assertEquals("-21:-41", req.requestUrl?.queryParameter("cell"))
        assertEquals("Bearer tok", req.getHeader("Authorization"))
        assertNull(req.getHeader("If-None-Match"))
    }

    @Test fun listar304EnviaIfNoneMatch(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(304))
        assertEquals(ResultadoLista.NaoMudou, client().listar("-21:-41", "\"abc\""))
        assertEquals("\"abc\"", server.takeRequest().getHeader("If-None-Match"))
    }

    @Test fun listar401RenovaUmaVezEDepoisFunciona(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setBody("""{"avisos":[]}"""))
        assertIs<ResultadoLista.Novo>(client().listar("-21:-41"))
        assertEquals(listOf(false, true), pedidosDeToken)
        server.takeRequest()
        assertEquals("Bearer novo", server.takeRequest().getHeader("Authorization"))
    }

    @Test fun listar401PersistenteViraSemSessao(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(401))
        assertEquals(ResultadoLista.SemSessao, client().listar("-21:-41"))
        assertEquals(2, server.requestCount)
    }

    @Test fun semTokenViraSemSessaoSemChamarServidor(): Unit = runBlocking {
        assertEquals(ResultadoLista.SemSessao, client(null).listar("-21:-41"))
        assertEquals(ResultadoEscrita.SemSessao, client(null).criar(TipoAviso.BURACO, -20.0, -40.0))
        assertEquals(0, server.requestCount)
    }

    @Test fun listar500e503ViramFalha(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500))
        assertIs<ResultadoLista.Falha>(client().listar("-21:-41"))
        server.enqueue(MockResponse().setResponseCode(503))
        val f = client().listar("-21:-41")
        assertIs<ResultadoLista.Falha>(f)
        assertTrue(f.motivo.contains("temporario"))
    }

    @Test fun listarCorpoInvalidoViraFalha(): Unit = runBlocking {
        server.enqueue(MockResponse().setBody("nao e json"))
        assertIs<ResultadoLista.Falha>(client().listar("-21:-41"))
    }

    @Test fun criar201(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"aviso":$avisoJson}"""))
        val r = client().criar(TipoAviso.BLITZ, -20.5, -40.5)
        assertIs<ResultadoEscrita.Ok>(r)
        assertFalse(r.existente)
        assertFalse(r.removido)
        assertEquals("blitz", r.aviso?.tipo?.id)
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/avisos", req.path)
        assertTrue(req.body.readUtf8().contains("\"tipo\":\"blitz\""))
    }

    @Test fun criar200Existente(): Unit = runBlocking {
        server.enqueue(MockResponse().setBody("""{"aviso":$avisoJson,"existente":true}"""))
        val r = client().criar(TipoAviso.BLITZ, -20.5, -40.5)
        assertIs<ResultadoEscrita.Ok>(r)
        assertTrue(r.existente)
    }

    @Test fun criar429EsperaComRetryAfter(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "42"))
        assertEquals(ResultadoEscrita.Espera(42), client().criar(TipoAviso.BLITZ, -20.5, -40.5))
    }

    @Test fun criar403Suspenso(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(403))
        assertEquals(ResultadoEscrita.Suspenso, client().criar(TipoAviso.BLITZ, -20.5, -40.5))
    }

    @Test fun criar503NaoEEspera(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503))
        val r = client().criar(TipoAviso.BLITZ, -20.5, -40.5)
        assertIs<ResultadoEscrita.Falha>(r)
        assertTrue(r.motivo.contains("temporario"))
    }

    @Test fun votar422Longe(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(422))
        assertEquals(ResultadoEscrita.Longe, client().votar(id, Voto.NAO, -20.5, -40.5))
        val req = server.takeRequest()
        assertEquals("/avisos/$id/voto", req.path)
        assertTrue(req.body.readUtf8().contains("\"voto\":\"nao\""))
    }

    @Test fun votarRemovido(): Unit = runBlocking {
        server.enqueue(MockResponse().setBody("""{"removido":true}"""))
        val r = client().votar(id, Voto.NAO, -20.5, -40.5)
        assertIs<ResultadoEscrita.Ok>(r)
        assertTrue(r.removido)
        assertNull(r.aviso)
    }

    @Test fun votar404ViraFalha(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404))
        assertIs<ResultadoEscrita.Falha>(client().votar(id, Voto.SIM, -20.5, -40.5))
    }

    @Test fun redeCaidaNaoLanca(): Unit = runBlocking {
        val c = client()
        server.shutdown()
        assertIs<ResultadoLista.Falha>(c.listar("-21:-41"))
        assertIs<ResultadoEscrita.Falha>(c.criar(TipoAviso.BLITZ, -20.5, -40.5))
        assertIs<ResultadoEscrita.Falha>(c.votar(id, Voto.SIM, -20.5, -40.5))
    }

    @Test fun criarComRumoMandaOCampoESemRumoNao(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"aviso":$avisoJson}"""))
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"aviso":$avisoJson}"""))
        client().criar(TipoAviso.BLITZ, -20.5, -40.5, rumo = 90)
        client().criar(TipoAviso.BLITZ, -20.5, -40.5)
        assertTrue(server.takeRequest().body.readUtf8().contains("\"rumo\":90"))
        assertFalse(server.takeRequest().body.readUtf8().contains("rumo"))
    }

    @Test fun rumoDoAvisoOpcional(): Unit = runBlocking {
        val comRumo = avisoJson.replace("\"extra\":1", "\"rumo\":270")
        val rumoNulo = avisoJson.replace("\"extra\":1", "\"rumo\":null")
        val rumoInvalido = avisoJson.replace("\"extra\":1", "\"rumo\":400")
        server.enqueue(MockResponse().setBody("""{"avisos":[$comRumo,$rumoNulo,$avisoJson,$rumoInvalido]}"""))
        val r = client().listar("-21:-41")
        assertIs<ResultadoLista.Novo>(r)
        assertEquals(listOf(270, null, null, null), r.avisos.map { it.rumo })
    }
}
