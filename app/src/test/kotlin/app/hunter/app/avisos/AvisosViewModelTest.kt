package app.hunter.app.avisos

import app.hunter.nav.avisos.AvisoComunitario
import app.hunter.nav.avisos.TipoAviso
import app.hunter.nav.avisos.Voto
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class FakeAvisosApi : AvisosApi {
    val listas = ArrayDeque<ResultadoLista>()
    var padraoLista: ResultadoLista = ResultadoLista.NaoMudou
    val pedidos = mutableListOf<Pair<String, String?>>()
    var escrita: ResultadoEscrita = ResultadoEscrita.Falha("sem_rede")
    val criados = mutableListOf<TipoAviso>()
    val votos = mutableListOf<Pair<String, Voto>>()

    override suspend fun listar(cell: String, etag: String?): ResultadoLista {
        pedidos += cell to etag
        return listas.removeFirstOrNull() ?: padraoLista
    }

    override suspend fun criar(tipo: TipoAviso, lat: Double, lon: Double): ResultadoEscrita {
        criados += tipo
        return escrita
    }

    override suspend fun votar(id: String, voto: Voto, lat: Double, lon: Double): ResultadoEscrita {
        votos += id to voto
        return escrita
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AvisosViewModelTest {
    // Meio do quadrado -24:-47 (um só quadrado no raio de busca).
    private val lat = -23.5
    private val lon = -46.5
    private val cell = "-24:-47"

    private fun aviso(id: String, tipo: TipoAviso = TipoAviso.BLITZ, sim: Int = 1, meu: Voto? = null) =
        AvisoComunitario("$cell:$id", tipo, lat, lon, 1_000L, 1_000L, sim, 0, meu)

    private class Rig(val api: FakeAvisosApi, val vm: AvisosViewModel, val msgs: MutableList<String>)

    private fun TestScope.rig(): Rig {
        val api = FakeAvisosApi()
        val vm = AvisosViewModel(api, clock = { testScheduler.currentTime }, dispatcher = UnconfinedTestDispatcher(testScheduler))
        val msgs = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.mensagem.collect { msgs += it } }
        return Rig(api, vm, msgs)
    }

    @Test
    fun `polling guarda o ultimo resultado e manda o ETag na rodada seguinte`() = runTest {
        val r = rig()
        val a = aviso("a")
        r.api.listas += ResultadoLista.Novo(listOf(a), "\"e1\"")
        r.vm.iniciarPolling { lat to lon }
        assertEquals(listOf(a), r.vm.avisos.value)
        assertEquals(listOf<Pair<String, String?>>(cell to null), r.api.pedidos)
        assertFalse(r.vm.desatualizado.value)

        advanceTimeBy(60_001)
        assertEquals(cell to "\"e1\"", r.api.pedidos.last())
        assertEquals(2, r.api.pedidos.size)
        r.vm.parar()
    }

    @Test
    fun `NaoMudou mantem a lista`() = runTest {
        val r = rig()
        val a = aviso("a")
        r.api.listas += ResultadoLista.Novo(listOf(a), "\"e1\"")
        r.api.listas += ResultadoLista.NaoMudou
        r.vm.iniciarPolling { lat to lon }
        advanceTimeBy(60_001)
        assertEquals(listOf(a), r.vm.avisos.value)
        assertFalse(r.vm.desatualizado.value)
        r.vm.parar()
    }

    @Test
    fun `falha mantem a lista anterior marcada como antiga e o sucesso seguinte desmarca`() = runTest {
        val r = rig()
        val a = aviso("a")
        r.api.listas += ResultadoLista.Novo(listOf(a), "\"e1\"")
        r.api.listas += ResultadoLista.Falha("sem_rede")
        r.api.listas += ResultadoLista.SemSessao
        r.api.listas += ResultadoLista.NaoMudou
        r.vm.iniciarPolling { lat to lon }
        advanceTimeBy(60_001)
        assertEquals(listOf(a), r.vm.avisos.value)
        assertTrue(r.vm.desatualizado.value)
        advanceTimeBy(60_000)
        assertEquals(listOf(a), r.vm.avisos.value)
        assertTrue(r.vm.desatualizado.value)
        advanceTimeBy(60_000)
        assertFalse(r.vm.desatualizado.value)
        assertEquals(listOf(a), r.vm.avisos.value)
        r.vm.parar()
    }

    @Test
    fun `sem posicao nao busca e tenta de novo depois`() = runTest {
        val r = rig()
        var pos: Pair<Double, Double>? = null
        r.vm.iniciarPolling { pos }
        assertTrue(r.api.pedidos.isEmpty())
        pos = lat to lon
        advanceTimeBy(10_001)
        assertEquals(1, r.api.pedidos.size)
        r.vm.parar()
    }

    @Test
    fun `parar interrompe o polling`() = runTest {
        val r = rig()
        r.vm.iniciarPolling { lat to lon }
        r.vm.parar()
        advanceTimeBy(200_000)
        assertEquals(1, r.api.pedidos.size)
    }

    @Test
    fun `avisar novo mostra Aviso enviado e poe o aviso na lista`() = runTest {
        val r = rig()
        val a = aviso("n", TipoAviso.BURACO)
        r.api.escrita = ResultadoEscrita.Ok(a, removido = false, existente = false)
        r.vm.avisar(TipoAviso.BURACO, lat, lon)
        assertEquals(listOf(TipoAviso.BURACO), r.api.criados)
        assertEquals(listOf("Aviso enviado"), r.msgs)
        assertEquals(listOf(a), r.vm.avisos.value)
    }

    @Test
    fun `avisar existente mostra que ja existia e confirmou`() = runTest {
        val r = rig()
        val a = aviso("x", sim = 3, meu = Voto.SIM)
        r.api.escrita = ResultadoEscrita.Ok(a, removido = false, existente = true)
        r.vm.avisar(TipoAviso.BLITZ, lat, lon)
        assertEquals(listOf("Esse aviso já existia, confirmado"), r.msgs)
        assertEquals(listOf(a), r.vm.avisos.value)
    }

    @Test
    fun `erros de escrita viram mensagens em portugues`() = runTest {
        val r = rig()
        r.api.escrita = ResultadoEscrita.Espera(90)
        r.vm.avisar(TipoAviso.BLITZ, lat, lon)
        r.api.escrita = ResultadoEscrita.Espera(null)
        r.vm.avisar(TipoAviso.BLITZ, lat, lon)
        r.api.escrita = ResultadoEscrita.Suspenso
        r.vm.avisar(TipoAviso.BLITZ, lat, lon)
        r.api.escrita = ResultadoEscrita.SemSessao
        r.vm.avisar(TipoAviso.BLITZ, lat, lon)
        r.api.escrita = ResultadoEscrita.Falha("sem_rede")
        r.vm.avisar(TipoAviso.BLITZ, lat, lon)
        r.api.escrita = ResultadoEscrita.Falha("indisponivel_temporario")
        r.vm.avisar(TipoAviso.BLITZ, lat, lon)
        assertEquals(
            listOf(
                "Muitos avisos seguidos. Tente de novo em 2 min",
                "Muitos avisos seguidos. Tente de novo em instantes",
                "Sua conta está suspensa e não pode enviar avisos",
                "Entre na sua conta para avisar",
                "Não foi possível enviar. Confira a internet",
                "Serviço indisponível agora. Tente de novo em instantes",
            ),
            r.msgs,
        )
        assertTrue(r.vm.avisos.value.isEmpty())
    }

    @Test
    fun `voto aceito atualiza o aviso na lista`() = runTest {
        val r = rig()
        val a = aviso("a")
        r.api.listas += ResultadoLista.Novo(listOf(a), "\"e1\"")
        r.vm.iniciarPolling { lat to lon }
        val votado = a.copy(sim = 2, meuVoto = Voto.SIM)
        r.api.escrita = ResultadoEscrita.Ok(votado, removido = false, existente = false)
        r.vm.votar(a.id, Voto.SIM, lat, lon)
        assertEquals(listOf(a.id to Voto.SIM), r.api.votos)
        assertEquals(listOf(votado), r.vm.avisos.value)
        assertEquals(listOf("Obrigado por confirmar"), r.msgs)
        r.vm.parar()
    }

    @Test
    fun `voto que remove, aviso que sumiu e voto de longe`() = runTest {
        val r = rig()
        val a = aviso("a")
        val b = aviso("b")
        val c = aviso("c")
        r.api.listas += ResultadoLista.Novo(listOf(a, b, c), "\"e1\"")
        r.vm.iniciarPolling { lat to lon }

        r.api.escrita = ResultadoEscrita.Ok(null, removido = true, existente = false)
        r.vm.votar(a.id, Voto.NAO, lat, lon)
        assertEquals(listOf(b, c), r.vm.avisos.value)

        r.api.escrita = ResultadoEscrita.Falha("http_404")
        r.vm.votar(b.id, Voto.SIM, lat, lon)
        assertEquals(listOf(c), r.vm.avisos.value)

        r.api.escrita = ResultadoEscrita.Longe
        r.vm.votar(c.id, Voto.SIM, lat, lon)
        assertEquals(listOf(c), r.vm.avisos.value)

        assertEquals(listOf("Aviso removido. Obrigado!", "Esse aviso não existe mais", "Chegue perto para confirmar"), r.msgs)

        // A remoção vale mesmo com a próxima resposta 304 (a lista guardada não volta a ter o aviso).
        advanceTimeBy(60_001)
        assertEquals(listOf(c), r.vm.avisos.value)
        r.vm.parar()
    }
}
