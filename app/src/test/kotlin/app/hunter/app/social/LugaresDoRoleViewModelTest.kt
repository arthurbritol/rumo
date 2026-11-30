package app.hunter.app.social

import app.hunter.nav.lugares.FaixaPreco
import app.hunter.nav.lugares.Lugar
import app.hunter.nav.lugares.LugarCacheStore
import app.hunter.nav.lugares.LugarQuadrado
import app.hunter.nav.lugares.LugarRepositorio
import app.hunter.nav.lugares.LugarSource
import app.hunter.nav.lugares.TipoLugar
import app.hunter.nav.lugares.quadradosNoRaio
import app.hunter.nav.perigos.TileId
import app.hunter.social.LiveLocation
import app.hunter.social.Member
import app.hunter.social.MemberState
import app.hunter.social.NoReach
import app.hunter.social.RolePlan
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class LugaresDoRoleViewModelTest {
    private var agora = 1_000_000_000_000L
    private val lat = -8.05
    private val lon = -34.93

    private class MemoriaCache : LugarCacheStore {
        val dados = HashMap<TileId, LugarQuadrado>()
        var leituras = 0
        override fun ler(tile: TileId): LugarQuadrado? { leituras++; return dados[tile] }
        override fun gravar(tile: TileId, q: LugarQuadrado) { dados[tile] = q }
    }

    private class Fonte(
        var falhar: Boolean = false,
        val atraso: Long = 0,
        val conteudo: (TileId) -> List<Lugar> = { emptyList() },
    ) : LugarSource {
        val pedidos = ArrayList<TileId>()
        override suspend fun buscar(tile: TileId): List<Lugar> {
            pedidos += tile
            if (atraso > 0) delay(atraso)
            if (falhar) throw IOException("sem rede")
            return conteudo(tile)
        }
    }

    private val cache = MemoriaCache()
    private var fonte = Fonte()
    private var semRedeAgora = false

    private fun TestScope.vm(semRede: Boolean = false, aoVivo: Map<String, LiveLocation> = emptyMap()): LugaresDoRoleViewModel {
        semRedeAgora = semRede
        return LugaresDoRoleViewModel(
            LugarRepositorio(fonte, cache, { agora }, intervaloMinMs = 0, io = EmptyCoroutineContext),
            backgroundScope,
            clock = { agora },
            aoVivo = { aoVivo },
            semRede = { semRedeAgora },
        )
    }

    /** Um lugar $ no meio de cada quadrado. */
    private fun umPorQuadrado(t: TileId) =
        listOf(Lugar("q${t.ix}_${t.iy}", "q", t.sul + 0.05, t.oeste + 0.05, TipoLugar.COMIDA, FaixaPreco.BARATO, null))

    private fun membro(uid: String, budget: Double?, state: MemberState = MemberState.ACCEPTED) = Member(uid, uid, state, budget, 1.0)
    private fun plano(reach: Double?, noReach: NoReach? = null) = RolePlan(200.0, 1.0, reach, noReach, emptyList())
    private val membros = listOf(membro("a", 150.0), membro("b", null))

    private fun lugar(id: String, faixa: FaixaPreco, tipo: TipoLugar = TipoLugar.COMIDA, dLat: Double = 0.01) =
        Lugar(id, id, lat + dLat, lon, tipo, faixa, null)

    @Test fun `sem orcamentos mostra SEM_ORCAMENTO`() = runTest {
        val v = vm()
        v.atualizar(listOf(membro("a", null)), plano(null, NoReach.NO_BUDGETS), emptyList(), lat to lon)
        runCurrent()
        assertEquals(EstadoLugares.SEM_ORCAMENTO, v.ui.value.estado)
        assertEquals(emptyList(), fonte.pedidos)
    }

    @Test fun `sem alcance mostra SEM_ALCANCE`() = runTest {
        val v = vm()
        v.atualizar(membros, plano(null, NoReach.NO_CONSUMPTION_DATA), emptyList(), lat to lon)
        runCurrent()
        assertEquals(EstadoLugares.SEM_ALCANCE, v.ui.value.estado)
        assertEquals(emptyList(), fonte.pedidos)
    }

    @Test fun `sem nenhuma posicao mostra SEM_POSICAO`() = runTest {
        val v = vm()
        v.atualizar(membros, plano(80.0), emptyList(), null)
        runCurrent()
        assertEquals(EstadoLugares.SEM_POSICAO, v.ui.value.estado)
        assertEquals(emptyList(), fonte.pedidos)
    }

    @Test fun `menor orcamento 150 aceita so $ e $$`() = runTest {
        fonte = Fonte { t ->
            if (t == TileId.de(lat + 0.01, lon)) listOf(
                lugar("barato", FaixaPreco.BARATO), lugar("medio", FaixaPreco.MEDIO, dLat = 0.02), lugar("caro", FaixaPreco.CARO),
            ) else emptyList()
        }
        val v = vm()
        v.atualizar(membros, plano(80.0), emptyList(), lat to lon)
        assertEquals(EstadoLugares.CARREGANDO, v.ui.value.estado)
        runCurrent()
        val ui = v.ui.value
        assertEquals(EstadoLugares.OK, ui.estado)
        assertEquals(150.0, ui.menorOrcamento)
        assertEquals(listOf("barato", "medio"), ui.itens.map { it.lugar.id })
        assertEquals(setOf(FaixaPreco.BARATO, FaixaPreco.MEDIO), ui.itens.map { it.lugar.faixa }.toSet())
    }

    @Test fun `filtrar por tipo nao vai a rede`() = runTest {
        fonte = Fonte { t ->
            if (t == TileId.de(lat + 0.01, lon)) listOf(lugar("comida", FaixaPreco.BARATO), lugar("bar", FaixaPreco.MEDIO, TipoLugar.BEBIDA)) else emptyList()
        }
        val v = vm()
        v.atualizar(membros, plano(10.0), emptyList(), lat to lon)
        runCurrent()
        val antes = fonte.pedidos.size
        val leituras = cache.leituras
        v.filtrar(TipoLugar.BEBIDA)
        runCurrent()
        assertEquals(listOf("bar"), v.ui.value.itens.map { it.lugar.id })
        assertEquals(TipoLugar.BEBIDA, v.ui.value.tipo)
        v.filtrar(null)
        assertEquals(2, v.ui.value.itens.size)
        assertEquals(antes, fonte.pedidos.size)
        assertEquals(leituras, cache.leituras)
    }

    @Test fun `nada encontrado mostra VAZIO e falha sem cache mostra ERRO`() = runTest {
        val v = vm()
        v.atualizar(membros, plano(10.0), emptyList(), lat to lon)
        runCurrent()
        assertEquals(EstadoLugares.VAZIO, v.ui.value.estado)

        fonte = Fonte(falhar = true)
        val w = vm()
        w.atualizar(membros, plano(10.0), emptyList(), lat + 5.0 to lon)
        runCurrent()
        assertEquals(EstadoLugares.ERRO, w.ui.value.estado)
    }

    @Test fun `sem rede com cache mostra OFFLINE`() = runTest {
        val t = TileId.de(lat, lon)
        cache.dados[t] = LugarQuadrado(0L, listOf(lugar("velho", FaixaPreco.BARATO, dLat = 0.0)))
        val v = vm(semRede = true)
        v.atualizar(membros, plano(10.0), emptyList(), lat to lon)
        runCurrent()
        assertEquals(EstadoLugares.OFFLINE, v.ui.value.estado)
        assertEquals(listOf("velho"), v.ui.value.itens.map { it.lugar.id })
        assertEquals(emptyList(), fonte.pedidos)
    }

    @Test fun `ampliar vai de 25 a 50 a 100 e ao alcance`() = runTest {
        val v = vm()
        v.atualizar(membros, plano(130.0), emptyList(), lat to lon)
        runCurrent()
        assertEquals(25.0, v.ui.value.raioKm)
        assertTrue(v.ui.value.podeAmpliar)
        v.ampliar(); runCurrent()
        assertEquals(50.0, v.ui.value.raioKm)
        v.ampliar(); runCurrent()
        assertEquals(100.0, v.ui.value.raioKm)
        assertTrue(v.ui.value.podeAmpliar)
        v.ampliar(); runCurrent()
        assertEquals(130.0, v.ui.value.raioKm)
        assertFalse(v.ui.value.podeAmpliar)
        val pedidos = fonte.pedidos.size
        v.ampliar(); runCurrent()
        assertEquals(130.0, v.ui.value.raioKm)
        assertEquals(pedidos, fonte.pedidos.size)
        // Cada quadrado foi à rede uma vez só, mesmo ampliando.
        assertEquals(fonte.pedidos.size, fonte.pedidos.toSet().size)
    }

    @Test fun `alcance menor que 25 busca so o alcance e nao amplia`() = runTest {
        val v = vm()
        v.atualizar(membros, plano(12.0), emptyList(), lat to lon)
        runCurrent()
        assertEquals(12.0, v.ui.value.raioKm)
        assertFalse(v.ui.value.podeAmpliar)
    }

    @Test fun `alcance de 200 km no primeiro carregamento busca so ate 25 km`() = runTest {
        val v = vm()
        v.atualizar(membros, plano(200.0), emptyList(), lat to lon)
        runCurrent()
        val esperado = quadradosNoRaio(lat, lon, 25.0)
        assertEquals(esperado, fonte.pedidos)
        assertTrue(fonte.pedidos.size <= 40)
    }

    @Test fun `mover o centro 1 km nao refaz a busca e 3 km refaz`() = runTest {
        val v = vm()
        v.atualizar(membros, plano(10.0), emptyList(), lat to lon)
        runCurrent()
        val leituras = cache.leituras
        v.atualizar(membros, plano(10.0), emptyList(), lat + 0.009 to lon) // ~1 km
        runCurrent()
        assertEquals(leituras, cache.leituras)
        v.atualizar(membros, plano(10.0), emptyList(), lat + 0.027 to lon) // ~3 km do último buscado
        runCurrent()
        assertTrue(cache.leituras > leituras)
    }

    @Test fun `mudar orcamento ou alcance refaz a busca`() = runTest {
        val v = vm()
        v.atualizar(membros, plano(10.0), emptyList(), lat to lon)
        runCurrent()
        var leituras = cache.leituras
        v.atualizar(listOf(membro("a", 400.0)), plano(10.0), emptyList(), lat to lon)
        runCurrent()
        assertTrue(cache.leituras > leituras)
        assertEquals(400.0, v.ui.value.menorOrcamento)
        leituras = cache.leituras
        v.atualizar(listOf(membro("a", 400.0)), plano(20.0), emptyList(), lat to lon)
        runCurrent()
        assertTrue(cache.leituras > leituras)
        assertEquals(20.0, v.ui.value.raioKm)
    }

    @Test fun `o centro e a media das posicoes dos participantes`() = runTest {
        val v = vm()
        v.atualizar(membros, plano(10.0), listOf(lat + 0.5 to lon, lat - 0.5 to lon), null)
        runCurrent()
        assertEquals(TileId.de(lat, lon), fonte.pedidos.first())
    }

    @Test fun `o aparelho proprio entra na media com o amigo ao vivo`() = runTest {
        val v = vm()
        // amigo 0,6 grau ao norte + aparelho 0,6 ao sul: média = lat
        v.atualizar(membros, plano(10.0), listOf(lat + 0.6 to lon), lat - 0.6 to lon)
        runCurrent()
        assertEquals(TileId.de(lat, lon), fonte.pedidos.first())
    }

    @Test fun `so o aparelho proprio vira o centro`() = runTest {
        val v = vm()
        v.atualizar(membros, plano(10.0), emptyList(), lat to lon)
        runCurrent()
        assertEquals(TileId.de(lat, lon), fonte.pedidos.first())
    }

    @Test fun `o aparelho proprio nao duplica quando so ha ele`() = runTest {
        val v = vm(aoVivo = mapOf("b" to LiveLocation(lat + 0.6, lon, updatedAtMs = agora)))
        v.atualizar(membros, plano(10.0), propria = lat - 0.6 to lon)
        runCurrent()
        assertEquals(TileId.de(lat, lon), fonte.pedidos.first())
    }

    @Test fun `pausar cancela a varredura sem apagar os itens`() = runTest {
        fonte = Fonte(atraso = 100, conteudo = ::umPorQuadrado)
        val v = vm()
        v.atualizar(membros, plano(25.0), emptyList(), lat to lon)
        runCurrent()
        advanceTimeBy(150)
        runCurrent()
        val antes = v.ui.value.itens
        assertTrue(antes.isNotEmpty())
        v.selecionar(antes.first().lugar.id)
        v.pausar()
        val pedidos = fonte.pedidos.size
        advanceTimeBy(100L * 80)
        runCurrent()
        assertEquals(pedidos, fonte.pedidos.size, "nenhum quadrado novo depois de pausar")
        assertEquals(antes, v.ui.value.itens)
        assertEquals(antes.first().lugar.id, v.ui.value.selecionadoId)
    }

    @Test fun `depois de pausar o proximo atualizar retoma a varredura`() = runTest {
        fonte = Fonte(atraso = 100, conteudo = ::umPorQuadrado)
        val v = vm()
        v.atualizar(membros, plano(25.0), emptyList(), lat to lon)
        runCurrent()
        advanceTimeBy(150)
        runCurrent()
        v.pausar()
        advanceTimeBy(100L * 80)
        runCurrent()
        assertTrue(v.ui.value.estado != EstadoLugares.OK)
        v.atualizar(membros, plano(25.0), emptyList(), lat to lon) // mesma posição e alcance
        advanceTimeBy(100L * 80)
        runCurrent()
        assertEquals(EstadoLugares.OK, v.ui.value.estado)
    }

    @Test fun `pausar sem varredura em andamento nao muda nada`() = runTest {
        fonte = Fonte(conteudo = ::umPorQuadrado)
        val v = vm()
        v.atualizar(membros, plano(10.0), emptyList(), lat to lon)
        runCurrent()
        val pedidos = fonte.pedidos.size
        v.pausar()
        v.atualizar(membros, plano(10.0), emptyList(), lat to lon)
        runCurrent()
        assertEquals(pedidos, fonte.pedidos.size)
        assertEquals(EstadoLugares.OK, v.ui.value.estado)
    }

    @Test fun `selecionar guarda o cartao escolhido`() = runTest {
        fonte = Fonte { t -> if (t == TileId.de(lat + 0.01, lon)) listOf(lugar("node/1", FaixaPreco.BARATO)) else emptyList() }
        val v = vm()
        v.atualizar(membros, plano(10.0), emptyList(), lat to lon)
        runCurrent()
        assertNull(v.ui.value.selecionadoId)
        v.selecionar("node/1")
        assertEquals("node/1", v.ui.value.selecionadoId)
        v.filtrar(TipoLugar.BEBIDA) // some da lista: a seleção cai
        assertNull(v.ui.value.selecionadoId)
        v.filtrar(null)
        v.selecionar("node/1")
        v.selecionar(null)
        assertNull(v.ui.value.selecionadoId)
    }

    @Test fun `posicoes ao vivo so de quem aceitou, valida e nao expirada`() = runTest {
        val vivo = mapOf(
            "a" to LiveLocation(-8.0, -35.0, updatedAtMs = agora - 1_000),
            "b" to LiveLocation(-9.0, -36.0, updatedAtMs = agora - 10 * 60_000L), // expirada
            "c" to LiveLocation(-7.0, -34.0, updatedAtMs = agora), // convidado, não aceitou
            "d" to LiveLocation(-6.0, -33.0, updatedAtMs = agora), // não é do rolê
        )
        val ms = listOf(membro("a", 150.0), membro("b", 150.0), membro("c", 150.0, MemberState.INVITED))
        assertEquals(listOf(-8.0 to -35.0), posicoesDosParticipantes(ms, vivo, agora))

        val v = vm(aoVivo = mapOf("a" to LiveLocation(lat, lon, updatedAtMs = agora)))
        v.atualizar(ms, plano(10.0), propria = null)
        runCurrent()
        assertEquals(TileId.de(lat, lon), fonte.pedidos.first())
    }

    @Test fun `publica os lugares parciais enquanto a varredura anda`() = runTest {
        fonte = Fonte(atraso = 100, conteudo = ::umPorQuadrado)
        val v = vm()
        v.atualizar(membros, plano(25.0), emptyList(), lat to lon)
        runCurrent()
        advanceTimeBy(150) // 1º quadrado (o do centro) respondeu, o 2º está em andamento
        runCurrent()
        val parcial = v.ui.value
        assertEquals(EstadoLugares.CARREGANDO, parcial.estado)
        val c = TileId.de(lat, lon)
        assertEquals(listOf("q${c.ix}_${c.iy}"), parcial.itens.map { it.lugar.id })
        advanceTimeBy(100L * 40)
        runCurrent()
        assertEquals(EstadoLugares.OK, v.ui.value.estado)
        assertEquals(quadradosNoRaio(lat, lon, 25.0).size, fonte.pedidos.size)
        assertTrue(v.ui.value.itens.size > 1)
    }

    @Test fun `nova busca cancela a varredura em andamento e ela nao sobrescreve o estado novo`() = runTest {
        // Só a região do primeiro centro tem lugares; o novo centro (5° ao norte) não tem nada.
        fonte = Fonte(atraso = 100, conteudo = { t -> if (t.iy < 850) umPorQuadrado(t) else emptyList() })
        val v = vm()
        v.atualizar(membros, plano(25.0), emptyList(), lat to lon)
        runCurrent()
        advanceTimeBy(250)
        runCurrent()
        assertTrue(v.ui.value.itens.isNotEmpty())
        v.atualizar(membros, plano(25.0), emptyList(), lat + 5.0 to lon)
        advanceTimeBy(100L * 80)
        runCurrent()
        assertEquals(EstadoLugares.VAZIO, v.ui.value.estado)
        assertEquals(emptyList(), v.ui.value.itens)
        val antigos = quadradosNoRaio(lat, lon, 25.0).toSet()
        assertTrue(fonte.pedidos.count { it in antigos } < antigos.size, "a varredura antiga devia ter parado")
    }

    @Test fun `ampliar no meio da varredura cancela a anterior e fica com o raio novo`() = runTest {
        fonte = Fonte(atraso = 100, conteudo = ::umPorQuadrado)
        val v = vm()
        v.atualizar(membros, plano(130.0), emptyList(), lat to lon)
        runCurrent()
        advanceTimeBy(250)
        runCurrent()
        v.ampliar()
        advanceTimeBy(100L * 200)
        runCurrent()
        val ui = v.ui.value
        assertEquals(50.0, ui.raioKm)
        assertEquals(EstadoLugares.OK, ui.estado)
        assertTrue(ui.itens.any { it.distanciaKm > 25.0 })
    }

    @Test fun `tentar novamente depois de ERRO refaz a busca`() = runTest {
        fonte = Fonte(falhar = true, conteudo = ::umPorQuadrado)
        val v = vm()
        v.atualizar(membros, plano(10.0), emptyList(), lat to lon)
        runCurrent()
        assertEquals(EstadoLugares.ERRO, v.ui.value.estado)
        fonte.falhar = false
        agora += 3_600_000L // passou o recuo
        v.tentarNovamente()
        runCurrent()
        assertEquals(EstadoLugares.OK, v.ui.value.estado)
    }

    @Test fun `atualizar depois de ERRO refaz a busca mesmo sem mover`() = runTest {
        fonte = Fonte(falhar = true, conteudo = ::umPorQuadrado)
        val v = vm()
        v.atualizar(membros, plano(10.0), emptyList(), lat to lon)
        runCurrent()
        assertEquals(EstadoLugares.ERRO, v.ui.value.estado)
        fonte.falhar = false
        agora += 3_600_000L
        v.atualizar(membros, plano(10.0), emptyList(), lat to lon)
        runCurrent()
        assertEquals(EstadoLugares.OK, v.ui.value.estado)
    }

    @Test fun `OFFLINE refaz ao atualizar quando a rede volta, e nao refaz enquanto continua sem rede`() = runTest {
        fonte = Fonte(conteudo = ::umPorQuadrado)
        cache.dados[TileId.de(lat, lon)] = LugarQuadrado(0L, listOf(lugar("velho", FaixaPreco.BARATO, dLat = 0.0)))
        val v = vm(semRede = true)
        v.atualizar(membros, plano(10.0), emptyList(), lat to lon)
        runCurrent()
        assertEquals(EstadoLugares.OFFLINE, v.ui.value.estado)
        val leituras = cache.leituras
        v.atualizar(membros, plano(10.0), emptyList(), lat to lon)
        runCurrent()
        assertEquals(leituras, cache.leituras)
        assertEquals(emptyList(), fonte.pedidos)
        semRedeAgora = false
        v.atualizar(membros, plano(10.0), emptyList(), lat to lon)
        runCurrent()
        assertEquals(EstadoLugares.OK, v.ui.value.estado)
        assertTrue(fonte.pedidos.isNotEmpty())
    }

    @Test fun `mudanca do alcance nao desfaz o raio ampliado`() = runTest {
        val v = vm()
        v.atualizar(membros, plano(130.0), emptyList(), lat to lon)
        runCurrent()
        v.ampliar(); runCurrent()
        v.ampliar(); runCurrent()
        assertEquals(100.0, v.ui.value.raioKm)
        val leituras = cache.leituras
        v.atualizar(membros, plano(130.3), emptyList(), lat to lon) // dentro da tolerância: nada muda
        runCurrent()
        assertEquals(leituras, cache.leituras)
        assertEquals(100.0, v.ui.value.raioKm)
        v.atualizar(membros, plano(160.0), emptyList(), lat to lon)
        runCurrent()
        assertEquals(100.0, v.ui.value.raioKm)
        assertTrue(v.ui.value.podeAmpliar)
        v.atualizar(membros, plano(80.0), emptyList(), lat to lon)
        runCurrent()
        assertEquals(80.0, v.ui.value.raioKm)
        assertFalse(v.ui.value.podeAmpliar)
    }
}
