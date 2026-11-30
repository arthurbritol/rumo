package app.hunter.app.ui

import app.hunter.app.social.EstadoLugares
import app.hunter.app.social.LugaresUi
import app.hunter.app.social.noReachMessage
import app.hunter.nav.lugares.FaixaPreco
import app.hunter.nav.lugares.TipoLugar
import app.hunter.social.NoReach
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LugaresTextosTest {
    private fun ui(estado: EstadoLugares, menor: Double? = null) =
        LugaresUi(estado, emptyList(), 25.0, false, null, menor)

    @Test
    fun `sem orcamento reutiliza a mensagem do planejador`() {
        assertEquals(noReachMessage(NoReach.NO_BUDGETS), textoDoEstado(EstadoLugares.SEM_ORCAMENTO, ui(EstadoLugares.SEM_ORCAMENTO)))
    }

    @Test
    fun `vazio offline e carregando`() {
        assertEquals("Nada encontrado no alcance", textoDoEstado(EstadoLugares.VAZIO, ui(EstadoLugares.VAZIO, 100.0)))
        assertEquals("Sem conexão. Mostrando o último dado carregado.", textoDoEstado(EstadoLugares.OFFLINE, ui(EstadoLugares.OFFLINE, 100.0)))
        assertTrue(textoDoEstado(EstadoLugares.CARREGANDO, ui(EstadoLugares.CARREGANDO, 100.0)).isNotBlank())
    }

    @Test
    fun `erro sem posicao e sem alcance tem texto proprio`() {
        val textos = listOf(EstadoLugares.ERRO, EstadoLugares.SEM_POSICAO, EstadoLugares.SEM_ALCANCE)
            .map { textoDoEstado(it, ui(it)) }
        assertTrue(textos.all { it.isNotBlank() })
        assertEquals(textos.size, textos.toSet().size)
    }

    @Test
    fun `ok mostra a faixa do menor orcamento e o aviso de cobertura do OpenStreetMap`() {
        val t = textoDoEstado(EstadoLugares.OK, ui(EstadoLugares.OK, 150.0))
        assertTrue(t.contains("Faixa de preço estimada para o menor orçamento do grupo: R$ 150,00"), t)
        assertTrue(t.contains("OpenStreetMap"), t)
        assertTrue(AVISO_COBERTURA_OSM.contains("OpenStreetMap"))
    }

    @Test
    fun `rotulo da faixa`() {
        assertEquals("$ estimado", rotuloFaixa(FaixaPreco.BARATO))
        assertEquals("$$ estimado", rotuloFaixa(FaixaPreco.MEDIO))
        assertEquals("$$$ estimado", rotuloFaixa(FaixaPreco.CARO))
    }

    @Test
    fun `rotulo do tipo e do filtro`() {
        assertEquals("Todos", rotuloFiltro(null))
        assertEquals("Comida", rotuloFiltro(TipoLugar.COMIDA))
        assertEquals("Bebida", rotuloFiltro(TipoLugar.BEBIDA))
        assertEquals("Passeios", rotuloFiltro(TipoLugar.PASSEIO))
    }

    @Test
    fun `distancia em km`() {
        assertEquals("850 m", rotuloDistancia(0.85))
        assertEquals("3,4 km", rotuloDistancia(3.42))
        assertEquals("27 km", rotuloDistancia(27.3))
    }
}
