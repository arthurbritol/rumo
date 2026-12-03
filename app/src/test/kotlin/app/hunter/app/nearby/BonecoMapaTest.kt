package app.hunter.app.nearby

import app.hunter.nearby.Distancia
import app.hunter.nearby.Parada
import app.hunter.nearby.Participante
import app.hunter.nearby.PreferenciaVista
import app.hunter.nearby.Ritmo
import app.hunter.nearby.Veiculo
import app.hunter.nearby.Vizinho
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BonecoMapaTest {
    private val pref = PreferenciaVista(Ritmo.ANIMADO, Distancia.DE50A150, Parada.MIRANTE)

    private fun boneco(
        sessao: String,
        veiculo: Veiculo = Veiculo.MOTO,
        procurando: Boolean = false,
        combina: Boolean = false,
        rumo: Double? = 90.0,
        lat: Double = -20.0,
        lon: Double = -40.0,
    ) = Vizinho(sessao, lat, lon, rumo, if (procurando) pref else null, combina, veiculo, procurando)

    @Test
    fun `chave do icone e distinta nas 8 combinacoes`() {
        val chaves = Veiculo.entries.flatMap { v ->
            listOf(false, true).flatMap { anel -> listOf(false, true).map { escuro -> chaveDoIcone(v, anel, escuro) } }
        }
        assertEquals(8, chaves.size)
        assertEquals(8, chaves.toSet().size)
        assertEquals("boneco-moto-claro", chaveDoIcone(Veiculo.MOTO, false, false))
        assertEquals("boneco-carro-anel-escuro", chaveDoIcone(Veiculo.CARRO, true, true))
        assertTrue(chaveDaSeta(true) != chaveDaSeta(false))
        assertFalse(chaveDaSeta(true) in chaves)
    }

    @Test
    fun `interpolacao no inicio, na metade, no fim e sem duracao`() {
        val de = -20.0 to -40.0
        val para = -20.2 to -40.4
        assertEquals(de, posicaoInterpolada(de, para, 0))
        assertEquals(de, posicaoInterpolada(de, para, -50))
        val meio = posicaoInterpolada(de, para, 1000)
        assertEquals(-20.1, meio.first, 1e-9)
        assertEquals(-40.2, meio.second, 1e-9)
        assertEquals(para, posicaoInterpolada(de, para, 2000))
        assertEquals(para, posicaoInterpolada(de, para, 9000))
        assertEquals(para, posicaoInterpolada(de, para, 0, duracaoMs = 0))
        assertEquals(para, posicaoInterpolada(de, para, 500, duracaoMs = 0))
    }

    @Test
    fun `feature do boneco leva so id, rumo e icone`() {
        val f = bonecoFeatures(listOf(boneco("s1", rumo = 135.0)), emptyList(), null, Veiculo.MOTO, escuro = true).single()
        assertEquals(BonecoFeature("s1", -20.0, -40.0, 135.0, "boneco-moto-escuro"), f)
        // Nada de nome, uid, velocidade ou preferência: só estes campos existem na classe.
        assertEquals(
            listOf("id", "icone", "lat", "lon", "rumo").sorted(),
            BonecoFeature::class.java.declaredFields.map { it.name }.filter { !it.contains("$") }.sorted(),
        )
    }

    @Test
    fun `sem rumo o boneco fica sem seta`() {
        assertNull(bonecoFeatures(listOf(boneco("s1", rumo = null)), emptyList(), null, Veiculo.MOTO, false).single().rumo)
    }

    @Test
    fun `anel so para quem procura e combina, por veiculo e tema`() {
        val l = bonecoFeatures(
            listOf(
                boneco("a", Veiculo.MOTO, procurando = true, combina = true),
                boneco("b", Veiculo.MOTO, procurando = true, combina = false),
                boneco("c", Veiculo.CARRO, procurando = false, combina = true), // só visível nunca tem anel
                boneco("d", Veiculo.CARRO, procurando = true, combina = true),
            ),
            emptyList(), null, Veiculo.MOTO, escuro = false,
        )
        assertEquals(
            listOf("boneco-moto-anel-claro", "boneco-moto-claro", "boneco-carro-claro", "boneco-carro-anel-claro"),
            l.map { it.icone },
        )
    }

    @Test
    fun `a propria sessao fica de fora, inclusive no encontro`() {
        val participantes = listOf(
            Participante("eu", -20.0, -40.0, true, 1.0, 2.0, false),
            Participante("p1", -20.01, -40.01, true, 1.0, 2.0, false),
            Participante("sem-posicao", null, null, false, null, null, false),
        )
        val l = bonecoFeatures(listOf(boneco("eu"), boneco("x")), participantes, "eu", Veiculo.CARRO, escuro = true)
        assertEquals(listOf("x", "p1"), l.map { it.id })
        // Quem está no encontro é do mesmo tipo de quem olha, sem anel e sem seta (a lista do encontro não traz rumo).
        assertEquals(BonecoFeature("p1", -20.01, -40.01, null, "boneco-carro-escuro"), l[1])
    }

    @Test
    fun `participante que tambem e boneco aparece uma vez so`() {
        val l = bonecoFeatures(
            listOf(boneco("p1", lat = -20.5)),
            listOf(Participante("p1", -20.01, -40.01, true, 1.0, 2.0, false)),
            null, Veiculo.MOTO, false,
        )
        assertEquals(1, l.size)
        assertEquals(-20.5, l.single().lat)
    }

    @Test
    fun `quadro da animacao parte da posicao desenhada e chega na nova em 2 s`() {
        val alvo = listOf(BonecoFeature("a", -20.2, -40.2, 10.0, "i"), BonecoFeature("novo", -21.0, -41.0, null, "i"))
        val partida = mapOf("a" to (-20.0 to -40.0), "sumiu" to (0.0 to 0.0))
        val meio = quadroDosBonecos(partida, alvo, 1000)
        assertEquals(listOf("a", "novo"), meio.map { it.id }) // quem saiu da lista some na hora
        assertEquals(-20.1, meio[0].lat, 1e-9)
        assertEquals(-40.1, meio[0].lon, 1e-9)
        assertEquals(-21.0, meio[1].lat) // quem chegou aparece já no lugar
        assertEquals(alvo, quadroDosBonecos(partida, alvo, 2000))
        assertTrue(precisaAnimar(partida, alvo))
        assertFalse(precisaAnimar(mapOf("a" to (-20.2 to -40.2)), alvo))
    }

    @Test
    fun `cartao do boneco - rolê para quem procura, minimo para quem so aparece`() {
        assertEquals(CartaoDoBoneco.ROLE, cartaoDoBoneco(boneco("a", procurando = true), Veiculo.MOTO))
        assertEquals(CartaoDoBoneco.MINIMO, cartaoDoBoneco(boneco("b", procurando = false), Veiculo.MOTO))
        // Procurando sem preferência (lista estranha): só o mínimo, não um cartão vazio.
        assertEquals(CartaoDoBoneco.MINIMO, cartaoDoBoneco(boneco("c", procurando = true).copy(preferencia = null), Veiculo.MOTO))
        // Carro procurando rolê visto por quem está de moto: não dá para entrar no mesmo rolê.
        assertEquals(CartaoDoBoneco.MINIMO, cartaoDoBoneco(boneco("d", Veiculo.CARRO, procurando = true), Veiculo.MOTO))
    }

    @Test
    fun `textos do botao invisivel para o leitor de tela`() {
        assertEquals("Ficar invisível", rotuloInvisivel(invisivel = false))
        assertEquals("Voltar a aparecer", rotuloInvisivel(invisivel = true))
    }

    @Test
    fun `titulo do cartao minimo segue o veiculo do boneco`() {
        assertEquals("Moto por perto", tituloDoBoneco(Veiculo.MOTO))
        assertEquals("Carro por perto", tituloDoBoneco(Veiculo.CARRO))
    }
}
