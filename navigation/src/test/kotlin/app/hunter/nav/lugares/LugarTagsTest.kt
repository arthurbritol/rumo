package app.hunter.nav.lugares

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LugarTagsTest {
    private fun c(vararg p: Pair<String, String>) = classificar(mapOf("name" to "Lugar") + p)

    @Test fun `fast food e comida barata`() = assertEquals(TipoLugar.COMIDA to FaixaPreco.BARATO, c("amenity" to "fast_food"))
    @Test fun `restaurante simples e medio`() = assertEquals(TipoLugar.COMIDA to FaixaPreco.MEDIO, c("amenity" to "restaurant"))
    @Test fun `churrascaria e cara`() = assertEquals(TipoLugar.COMIDA to FaixaPreco.CARO, c("amenity" to "restaurant", "cuisine" to "steak_house"))
    @Test fun `cafe e barato`() = assertEquals(TipoLugar.COMIDA to FaixaPreco.BARATO, c("amenity" to "cafe"))
    @Test fun `sorveteria e praca de alimentacao sao comida barata`() {
        assertEquals(TipoLugar.COMIDA to FaixaPreco.BARATO, c("amenity" to "ice_cream"))
        assertEquals(TipoLugar.COMIDA to FaixaPreco.BARATO, c("amenity" to "food_court"))
    }
    @Test fun `biergarten e bebida media`() = assertEquals(TipoLugar.BEBIDA to FaixaPreco.MEDIO, c("amenity" to "biergarten"))
    @Test fun `zoologico e caro`() = assertEquals(TipoLugar.PASSEIO to FaixaPreco.CARO, c("tourism" to "zoo"))
    @Test fun `bar e bebida media`() = assertEquals(TipoLugar.BEBIDA to FaixaPreco.MEDIO, c("amenity" to "bar"))
    @Test fun `mirante e passeio barato`() = assertEquals(TipoLugar.PASSEIO to FaixaPreco.BARATO, c("tourism" to "viewpoint"))
    @Test fun `parque e barato`() = assertEquals(TipoLugar.PASSEIO to FaixaPreco.BARATO, c("leisure" to "park"))
    @Test fun `museu sem fee e medio`() = assertEquals(TipoLugar.PASSEIO to FaixaPreco.MEDIO, c("tourism" to "museum"))
    @Test fun `museu com fee no e barato`() = assertEquals(TipoLugar.PASSEIO to FaixaPreco.BARATO, c("tourism" to "museum", "fee" to "no"))
    @Test fun `parque tematico e caro`() = assertEquals(TipoLugar.PASSEIO to FaixaPreco.CARO, c("tourism" to "theme_park"))
    @Test fun `memorial nao interessa`() = assertNull(c("historic" to "memorial"))
    @Test fun `castelo e passeio`() = assertEquals(TipoLugar.PASSEIO, c("historic" to "castle")?.first)
    @Test fun `cachoeira e pico sao passeio barato`() {
        assertEquals(TipoLugar.PASSEIO to FaixaPreco.BARATO, c("natural" to "waterfall"))
        assertEquals(TipoLugar.PASSEIO to FaixaPreco.BARATO, c("natural" to "peak"))
    }
    @Test fun `natural sem nome nao interessa`() {
        assertNull(classificar(mapOf("natural" to "waterfall")))
        assertNull(classificar(mapOf("natural" to "peak", "name" to "  ")))
    }
    @Test fun `sem nome nao interessa`() {
        assertNull(classificar(mapOf("amenity" to "restaurant")))
        assertNull(classificar(mapOf("amenity" to "bar")))
        assertNull(classificar(mapOf("tourism" to "viewpoint")))
        assertNull(classificar(mapOf("historic" to "castle")))
    }

    @Test fun `faixas aceitas nos limites`() {
        assertEquals(setOf(FaixaPreco.BARATO), faixasAceitas(119.99))
        assertEquals(setOf(FaixaPreco.BARATO, FaixaPreco.MEDIO), faixasAceitas(120.0))
        assertEquals(setOf(FaixaPreco.BARATO, FaixaPreco.MEDIO), faixasAceitas(299.99))
        assertEquals(FaixaPreco.values().toSet(), faixasAceitas(300.0))
    }

    @Test fun `menor orcamento ignora nulos e zero`() {
        assertEquals(80.0, menorOrcamento(listOf(null, 150.0, 80.0, 0.0)))
        assertNull(menorOrcamento(listOf(null)))
    }

    private fun l(id: String, lat: Double, tipo: TipoLugar = TipoLugar.COMIDA, faixa: FaixaPreco = FaixaPreco.BARATO) =
        Lugar(id, id, lat, 0.0, tipo, faixa, null)

    private val todos = listOf(
        l("longe", 0.5), // ~55 km
        l("c", 0.03),
        l("a", 0.01),
        l("b", 0.02, TipoLugar.BEBIDA),
        l("caro", 0.015, faixa = FaixaPreco.CARO),
    )

    @Test fun `corta por raio e ordena por distancia`() {
        val r = filtrarOrdenar(todos, 0.0, 0.0, 10.0, FaixaPreco.values().toSet(), null)
        assertEquals(listOf("a", "caro", "b", "c"), r.map { it.lugar.id })
        assertEquals(true, r.zipWithNext().all { (x, y) -> x.distanciaKm <= y.distanciaKm })
        assertEquals(1.11, r[0].distanciaKm, 0.02)
    }

    @Test fun `respeita faixa, tipo e limite`() {
        val barato = setOf(FaixaPreco.BARATO)
        assertEquals(listOf("a", "c"), filtrarOrdenar(todos, 0.0, 0.0, 10.0, barato, TipoLugar.COMIDA).map { it.lugar.id })
        assertEquals(listOf("b"), filtrarOrdenar(todos, 0.0, 0.0, 10.0, barato, TipoLugar.BEBIDA).map { it.lugar.id })
        assertEquals(listOf("a", "b"), filtrarOrdenar(todos, 0.0, 0.0, 10.0, barato, null, limite = 2).map { it.lugar.id })
    }
}
