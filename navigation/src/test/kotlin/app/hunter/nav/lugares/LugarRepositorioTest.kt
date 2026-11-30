package app.hunter.nav.lugares

import app.hunter.nav.perigos.TileId
import app.hunter.nav.perigos.VALIDADE_CACHE_MS
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class LugarRepositorioTest {
    private val agora = 100L * VALIDADE_CACHE_MS
    private val lat = -8.05
    private val lon = -34.93

    private class MemoriaCache : LugarCacheStore {
        val dados = HashMap<TileId, LugarQuadrado>()
        val lidos = ArrayList<TileId>()
        override fun ler(tile: TileId): LugarQuadrado? { lidos += tile; return dados[tile] }
        override fun gravar(tile: TileId, q: LugarQuadrado) { dados[tile] = q }
    }

    private class FonteFalsa(
        var falhar: Boolean = false,
        val atraso: Long = 0,
        val conteudo: (TileId) -> List<Lugar> = { emptyList() },
    ) : LugarSource {
        val pedidos = ArrayList<TileId>()
        var emAndamento = 0
        var maxEmAndamento = 0
        override suspend fun buscar(tile: TileId): List<Lugar> {
            pedidos += tile
            emAndamento++
            maxEmAndamento = maxOf(maxEmAndamento, emAndamento)
            try {
                if (atraso > 0) delay(atraso)
                if (falhar) throw IOException("sem rede")
                return conteudo(tile)
            } finally {
                emAndamento--
            }
        }
    }

    private fun lugarEm(t: TileId) = Lugar("node/${t.ix}_${t.iy}", "L ${t.ix}", t.sul + 0.05, t.oeste + 0.05, TipoLugar.COMIDA, FaixaPreco.BARATO, null)

    private fun repo(fonte: LugarSource, cache: LugarCacheStore) =
        LugarRepositorio(fonte, cache, { agora }, intervaloMinMs = 0, io = EmptyCoroutineContext)

    @Test fun `cache valido nao chama a fonte`() = runTest {
        val cache = MemoriaCache()
        val tiles = quadradosNoRaio(lat, lon, 10.0)
        tiles.forEach { cache.dados[it] = LugarQuadrado(agora - 1_000, listOf(lugarEm(it))) }
        val fonte = FonteFalsa()
        val r = repo(fonte, cache).carregar(lat, lon, 10.0)
        assertEquals(emptyList(), fonte.pedidos)
        val ok = assertIs<ResultadoLugares.Ok>(r)
        assertEquals(false, ok.incompleto)
        assertEquals(tiles.size, ok.lugares.size)
    }

    @Test fun `quadrados em ordem de proximidade e so os que tocam o circulo`() = runTest {
        val tiles = quadradosNoRaio(lat, lon, 25.0)
        val c = TileId.de(lat, lon)
        assertEquals(c, tiles.first())
        fun dCentro(t: TileId) = distanciaKm(lat, lon, t.sul + 0.05, t.oeste + 0.05)
        val ds = tiles.map(::dCentro)
        assertEquals(ds.sorted(), ds)
        // Todos tocam o círculo: o ponto do quadrado mais perto do centro está a <= 25 km.
        tiles.forEach { t ->
            val pl = lat.coerceIn(t.sul, t.norte)
            val po = lon.coerceIn(t.oeste, t.leste)
            assertTrue(distanciaKm(lat, lon, pl, po) <= 25.0, "$t fora do círculo")
        }
        // E os vizinhos do retângulo que não tocam ficaram de fora (os cantos da grade 5x5 a ~25 km).
        assertTrue(tiles.size in 20..40, "tiles=${tiles.size}")
        val canto = TileId(c.ix + 3, c.iy + 3)
        assertTrue(canto !in tiles)

        val fonte = FonteFalsa()
        repo(fonte, MemoriaCache()).carregar(lat, lon, 25.0)
        assertEquals(tiles, fonte.pedidos)
    }

    @Test fun `falha da fonte com cache vencido devolve ok incompleto`() = runTest {
        val cache = MemoriaCache()
        val tiles = quadradosNoRaio(lat, lon, 5.0)
        tiles.forEach { cache.dados[it] = LugarQuadrado(agora - 2 * VALIDADE_CACHE_MS, listOf(lugarEm(it))) }
        val r = repo(FonteFalsa(falhar = true), cache).carregar(lat, lon, 5.0)
        val ok = assertIs<ResultadoLugares.Ok>(r)
        assertTrue(ok.incompleto)
        assertEquals(tiles.size, ok.lugares.size)
    }

    @Test fun `falha sem cache devolve erro`() = runTest {
        val r = repo(FonteFalsa(falhar = true), MemoriaCache()).carregar(lat, lon, 5.0)
        assertEquals(ResultadoLugares.Erro, r)
    }

    @Test fun `falha entra em recuo e nao martela a fonte nos outros quadrados`() = runTest {
        val fonte = FonteFalsa(falhar = true)
        repo(fonte, MemoriaCache()).carregar(lat, lon, 25.0)
        assertEquals(1, fonte.pedidos.size)
    }

    @Test fun `sucesso grava no cache e quadrado vazio conta como resposta`() = runTest {
        val cache = MemoriaCache()
        val r = repo(FonteFalsa(), cache).carregar(lat, lon, 5.0)
        assertEquals(ResultadoLugares.Ok(emptyList(), incompleto = false), r)
        assertEquals(quadradosNoRaio(lat, lon, 5.0).toSet(), cache.dados.keys)
    }

    @Test fun `offline usa so o cache, mesmo vencido, sem ir a rede`() = runTest {
        val cache = MemoriaCache()
        val tiles = quadradosNoRaio(lat, lon, 5.0)
        cache.dados[tiles.first()] = LugarQuadrado(agora - 2 * VALIDADE_CACHE_MS, listOf(lugarEm(tiles.first())))
        val fonte = FonteFalsa()
        val r = repo(fonte, cache).carregar(lat, lon, 5.0, offline = true)
        assertEquals(emptyList(), fonte.pedidos)
        val ok = assertIs<ResultadoLugares.Ok>(r)
        assertTrue(ok.incompleto)
        assertEquals(1, ok.lugares.size)
        assertEquals(ResultadoLugares.Erro, repo(fonte, MemoriaCache()).carregar(lat, lon, 5.0, offline = true))
    }

    @Test fun `nunca mais que um quadrado em andamento`() = runTest {
        val fonte = FonteFalsa(atraso = 100, conteudo = { listOf(lugarEm(it)) })
        val r = repo(fonte, MemoriaCache())
        launch { r.carregar(lat, lon, 15.0) }
        launch { r.carregar(lat + 0.3, lon, 15.0) }
        advanceUntilIdle()
        assertEquals(1, fonte.maxEmAndamento)
        assertTrue(fonte.pedidos.size > 1)
    }

    @Test fun `lugar repetido na divisa conta uma vez`() = runTest {
        val cache = MemoriaCache()
        val tiles = quadradosNoRaio(lat, lon, 5.0)
        val mesmo = Lugar("way/9", "Parque", lat, lon, TipoLugar.PASSEIO, FaixaPreco.BARATO, null)
        tiles.forEach { cache.dados[it] = LugarQuadrado(agora, listOf(mesmo)) }
        val ok = assertIs<ResultadoLugares.Ok>(repo(FonteFalsa(), cache).carregar(lat, lon, 5.0))
        assertEquals(listOf(mesmo), ok.lugares)
    }

    @Test fun `centro do grupo`() {
        assertEquals(Pair(-8.0, -35.0), centroDoGrupo(listOf(-7.0 to -34.0, -9.0 to -36.0), propria = 1.0 to 1.0))
        assertEquals(Pair(1.0, 2.0), centroDoGrupo(emptyList(), propria = 1.0 to 2.0))
        assertEquals(null, centroDoGrupo(emptyList(), propria = null))
    }

    @Test fun `avisa o acumulado a cada quadrado, do mais proximo para fora`() = runTest {
        val tiles = quadradosNoRaio(lat, lon, 15.0)
        val parciais = ArrayList<List<Lugar>>()
        val r = repo(FonteFalsa(conteudo = { listOf(lugarEm(it)) }), MemoriaCache())
            .carregar(lat, lon, 15.0) { parciais += it }
        assertEquals(tiles.size, parciais.size)
        assertEquals(listOf(lugarEm(tiles.first())), parciais.first())
        assertEquals((1..tiles.size).toList(), parciais.map { it.size })
        assertEquals(parciais.last(), assertIs<ResultadoLugares.Ok>(r).lugares)
    }
}
