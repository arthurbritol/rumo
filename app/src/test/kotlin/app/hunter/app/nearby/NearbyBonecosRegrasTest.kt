package app.hunter.app.nearby

import app.hunter.nearby.Veiculo
import app.hunter.nearby.cellsInRadius
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Regras puras dos bonecos por perto: quadrados de leitura, ritmo da posição e quadrado onde publicar. */
class NearbyBonecosRegrasTest {
    private val moto = TipoLeitura(Veiculo.MOTO, somenteLeitura = false)
    private val carroLeitor = TipoLeitura(Veiculo.CARRO, somenteLeitura = true)

    @Test
    fun `meio do quadrado e um proprio e um oposto`() {
        val q = quadradosDeLeitura(-20.5, -40.5, meuTipo = Veiculo.MOTO)
        assertEquals(setOf("-21:-41" to moto, "-21:-41" to carroLeitor), q)
    }

    @Test
    fun `carro le a moto como leitor`() {
        val q = quadradosDeLeitura(-20.5, -40.5, meuTipo = Veiculo.CARRO)
        assertEquals(
            setOf("-21:-41" to TipoLeitura(Veiculo.CARRO, false), "-21:-41" to TipoLeitura(Veiculo.MOTO, true)),
            q,
        )
    }

    @Test
    fun `esquina e quatro proprios e quatro opostos`() {
        val q = quadradosDeLeitura(-21.0, -41.0, meuTipo = Veiculo.MOTO)
        val celulas = setOf("-22:-42", "-22:-41", "-21:-42", "-21:-41")
        assertEquals(celulas, q.filter { it.second == moto }.map { it.first }.toSet())
        assertEquals(celulas, q.filter { it.second == carroLeitor }.map { it.first }.toSet())
        assertEquals(8, q.size)
    }

    @Test
    fun `so os quadrados que o raio de 5 km toca`() {
        // A ~4,2 km da divisa oeste (lon -41): o raio de 5 km toca 2 quadrados; o de 3 km, só 1.
        val lat = -20.5
        val lon = -40.96
        val q = quadradosDeLeitura(lat, lon, meuTipo = Veiculo.MOTO)
        assertEquals(cellsInRadius(lat, lon, 5.0), q.filter { !it.second.somenteLeitura }.map { it.first }.toSet())
        assertEquals(2, q.count { !it.second.somenteLeitura })
        assertEquals(1, quadradosDeLeitura(lat, lon, raioKm = 3.0, meuTipo = Veiculo.MOTO).count { it.second.somenteLeitura })
    }

    @Test
    fun `intervalo de posicao nos limites`() {
        assertEquals(30_000L, intervaloDePosicaoMs(null))
        assertEquals(30_000L, intervaloDePosicaoMs(0.0))
        assertEquals(30_000L, intervaloDePosicaoMs(9.99))
        assertEquals(15_000L, intervaloDePosicaoMs(10.0))
        assertEquals(15_000L, intervaloDePosicaoMs(120.0))
    }

    @Test
    fun `leitura vai a cada 60 s ou ao andar mais de 300 m`() {
        assertTrue(leituraDevida(null, 0.0, 0.0, 0L, -20.5, -40.5)) // primeira
        assertFalse(leituraDevida(0L, -20.5, -40.5, 59_999L, -20.5, -40.5))
        assertTrue(leituraDevida(0L, -20.5, -40.5, 60_000L, -20.5, -40.5))
        assertFalse(leituraDevida(0L, -20.5, -40.5, 20_000L, -20.5, -40.5 + 0.0025)) // ~260 m
        assertTrue(leituraDevida(0L, -20.5, -40.5, 20_000L, -20.5, -40.5 + 0.0035)) // ~365 m
        assertFalse(leituraDevida(0L, -20.5, -40.5, 5_000L, -20.5, -40.6)) // longe, mas antes do piso de 11 s
    }

    @Test
    fun `imagem do boneco segue o veiculo de cada um`() {
        fun v(veiculo: Veiculo, combina: Boolean) =
            app.hunter.nearby.Vizinho("s", -20.5, -40.5, null, null, combina, veiculo, procurando = combina)
        assertEquals(RIDER_ICON, v(Veiculo.MOTO, false).toRiderFeature().icon)
        assertEquals(RIDER_ICON_COMBINA, v(Veiculo.MOTO, true).toRiderFeature().icon)
        assertEquals(CAR_ICON, v(Veiculo.CARRO, false).toRiderFeature().icon)
        assertEquals(CAR_ICON_COMBINA, v(Veiculo.CARRO, true).toRiderFeature().icon)
    }

    @Test
    fun `casa so muda depois de 300 m dentro do quadrado novo`() {
        assertEquals("-21:-41", escolherCasa(null, -20.5, -40.5))
        // Acabou de passar a divisa (lon -41) para oeste: continua publicando no quadrado anterior.
        assertEquals("-21:-41", escolherCasa("-21:-41", -20.5, -41.001))
        // Bem dentro do quadrado novo: muda.
        assertEquals("-21:-42", escolherCasa("-21:-41", -20.5, -41.01))
        // Casa antiga longe demais (saltou): muda.
        assertEquals("-21:-42", escolherCasa("-10:-10", -20.5, -41.001))
    }
}
