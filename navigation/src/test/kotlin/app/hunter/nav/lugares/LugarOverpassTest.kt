package app.hunter.nav.lugares

import app.hunter.nav.Http
import app.hunter.nav.HttpFailure
import app.hunter.nav.perigos.OverpassRemark
import app.hunter.nav.perigos.TileId
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class LugarOverpassTest {
    private val resposta = """{"version":0.6,"elements":[
      {"type":"node","id":11,"lat":-8.05,"lon":-34.91,"tags":{"amenity":"restaurant","name":"Cantina","opening_hours":"Mo-Su 11:00-23:00"}},
      {"type":"way","id":22,"center":{"lat":-8.06,"lon":-34.92},"tags":{"leisure":"park","name":"Parque Verde"}},
      {"type":"node","id":33,"lat":-8.07,"lon":-34.93,"tags":{"amenity":"restaurant"}},
      {"type":"node","id":44,"lat":-8.08,"lon":-34.94,"tags":{"historic":"memorial","name":"Placa"}}
    ]}"""

    @Test fun `consulta traz bbox com 4 casas e as etiquetas`() {
        val q = OverpassLugarSource.consulta(TileId(1450, 819))
        assertTrue("(-8.1000,-35.0000,-8.0000,-34.9000)" in q, q)
        for (k in listOf("amenity", "tourism", "leisure", "natural", "historic")) assertTrue(k in q, k)
        assertTrue("restaurant|cafe|fast_food|bar|pub|ice_cream|food_court|biergarten" in q, q)
        assertTrue("waterfall|peak" in q, q)
        assertTrue("historic\"~\"^(castle|monument|ruins|fort|archaeological_site|church|building)\$" in q, q)
        assertTrue("out center" in q)
    }

    @Test fun `parse fica so com lugares nomeados e interessantes`() {
        val ls = OverpassLugarSource.parse(resposta)
        assertEquals(listOf("node/11", "way/22"), ls.map { it.id })
        assertEquals(TipoLugar.COMIDA, ls[0].tipo)
        assertEquals(FaixaPreco.MEDIO, ls[0].faixa)
        assertEquals("Mo-Su 11:00-23:00", ls[0].horario)
        assertEquals(TipoLugar.PASSEIO, ls[1].tipo)
        assertEquals(FaixaPreco.BARATO, ls[1].faixa)
        assertEquals(-8.06, ls[1].lat)
        assertEquals(-34.92, ls[1].lon)
        assertEquals(null, ls[1].horario)
    }

    @Test fun `remark lanca`() {
        assertFailsWith<OverpassRemark> { OverpassLugarSource.parse("""{"elements":[],"remark":"runtime error: Query timed out"}""") }
    }

    private class FakeHttp(val respostas: Map<String, () -> String>) : Http {
        val chamadas = mutableListOf<String>()
        override suspend fun get(url: String): String {
            chamadas += url
            return (respostas.entries.firstOrNull { url.startsWith(it.key) }?.value ?: error("sem resposta"))()
        }
        override suspend fun postJson(url: String, body: String) = error("não usado")
    }

    @Test fun `primeiro espelho falha e o segundo responde`() = runTest {
        val a = "https://a/api"
        val b = "https://b/api"
        val http = FakeHttp(mapOf(a to { throw HttpFailure(502, "HTTP 502") }, b to { resposta }))
        val ls = OverpassLugarSource(http, listOf(a, b)).buscar(TileId(1450, 819))
        assertEquals(2, ls.size)
        assertEquals(listOf(a, b), http.chamadas.map { it.substringBefore("?") })
    }
}
