package app.hunter.app.ui

import app.hunter.nav.lugares.FaixaPreco
import app.hunter.nav.lugares.Lugar
import app.hunter.nav.lugares.LugarComDistancia
import app.hunter.nav.lugares.TipoLugar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LugarMarkersTest {
    private fun item(id: String, tipo: TipoLugar, lat: Double, lon: Double) =
        LugarComDistancia(Lugar(id, "Nome $id", lat, lon, tipo, FaixaPreco.MEDIO, "Seg-Dom 10:00-22:00"), 1.5)

    @Test
    fun `um id de imagem distinto por tipo`() {
        assertEquals("lugar-comida", lugarIconId(TipoLugar.COMIDA))
        assertEquals("lugar-bebida", lugarIconId(TipoLugar.BEBIDA))
        assertEquals("lugar-passeio", lugarIconId(TipoLugar.PASSEIO))
        assertEquals(TipoLugar.values().size, TipoLugar.values().map(::lugarIconId).toSet().size)
    }

    @Test
    fun `tres itens viram tres pontos com icon e id e nada mais`() {
        val fc = lugaresFeatures(
            listOf(
                item("node/1", TipoLugar.COMIDA, -23.5, -46.6),
                item("node/2", TipoLugar.BEBIDA, -23.6, -46.7),
                item("way/3", TipoLugar.PASSEIO, -23.7, -46.8),
            ),
        )
        val fs = fc.features()
        assertNotNull(fs)
        assertEquals(3, fs.size)
        assertEquals(listOf("lugar-comida", "lugar-bebida", "lugar-passeio"), fs.map { it.getStringProperty("icon") })
        assertEquals(listOf("node/1", "node/2", "way/3"), fs.map { it.getStringProperty("id") })
        fs.forEach { assertEquals(setOf("icon", "id"), it.properties()!!.keySet().toSet()) }
        val p = fs[0].geometry() as org.maplibre.geojson.Point
        assertEquals(-46.6, p.longitude())
        assertEquals(-23.5, p.latitude())
    }

    @Test
    fun `pinos so no mapa ou em amigos, sem navegacao nem gravacao`() {
        assertTrue(lugaresVisiveis(Tab.Map, navegando = false, gravando = false))
        assertTrue(lugaresVisiveis(Tab.Friends, navegando = false, gravando = false))
        assertEquals(false, lugaresVisiveis(Tab.Map, navegando = true, gravando = false))
        assertEquals(false, lugaresVisiveis(Tab.Friends, navegando = true, gravando = false))
        assertEquals(false, lugaresVisiveis(Tab.Map, navegando = false, gravando = true))
        assertEquals(false, lugaresVisiveis(Tab.Friends, navegando = false, gravando = true))
        assertEquals(false, lugaresVisiveis(Tab.Trips, navegando = false, gravando = false))
        assertEquals(false, lugaresVisiveis(Tab.Garage, navegando = false, gravando = false))
        assertEquals(false, lugaresVisiveis(Tab.Pod, navegando = false, gravando = false))
    }

    @Test
    fun `cartao do lugar some com qualquer outro cartao ou painel`() {
        fun v(
            temLugar: Boolean = true, ocioso: Boolean = true, navegando: Boolean = false, previa: Boolean = false,
            posto: Boolean = false, moto: Boolean = false, proposta: Boolean = false, encontro: Boolean = false,
            buscando: Boolean = false, gravando: Boolean = false,
        ) = lugarCardVisivel(temLugar, ocioso, navegando, previa, posto, moto, proposta, encontro, buscando, gravando)
        assertTrue(v())
        assertEquals(false, v(temLugar = false))
        assertEquals(false, v(ocioso = false))
        assertEquals(false, v(navegando = true, gravando = false))
        assertEquals(false, v(previa = true))
        assertEquals(false, v(posto = true))
        assertEquals(false, v(moto = true))
        assertEquals(false, v(proposta = true))
        assertEquals(false, v(encontro = true))
        assertEquals(false, v(buscando = true))
        assertEquals(false, v(gravando = true))
    }

    @Test
    fun `lista vazia gera colecao vazia`() {
        assertTrue(lugaresFeatures(emptyList()).features().isNullOrEmpty())
    }
}
