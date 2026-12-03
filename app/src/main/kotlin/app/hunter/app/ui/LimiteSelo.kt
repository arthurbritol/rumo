package app.hunter.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hunter.nav.LimitesDaRota

/** Tolerância (km/h) acima do limite antes de o selo ficar vermelho (erro do GPS e do velocímetro). */
const val TOLERANCIA_LIMITE_KMH = 5

/** Limite a exibir no selo; [estimado] = deduzido da classe da via (não vem do mapa). */
data class LimiteExibido(val kmh: Int, val estimado: Boolean)

/** Limite da via no ponto [alongM]: o real primeiro, senão o estimado, senão null (sem limites, posição ou dado). */
fun limiteParaSelo(limites: LimitesDaRota?, alongM: Double?): LimiteExibido? {
    if (limites == null || alongM == null) return null
    limites.limiteEm(alongM)?.let { return LimiteExibido(it, false) }
    return limites.estimadoEm(alongM)?.let { LimiteExibido(it, true) }
}

/** Excesso: velocidade conhecida e acima de limite + 5. Sem velocidade ou sem limite, nunca excede. */
fun excedeu(velocidadeKmh: Double?, limite: Int?): Boolean {
    if (velocidadeKmh == null || velocidadeKmh.isNaN() || limite == null) return false
    return velocidadeKmh > limite + TOLERANCIA_LIMITE_KMH
}

/** Tamanho da fonte do selo, em dp: proporcional ao círculo e menor quanto mais caracteres ("~100" cabe em 60 e 46 dp). */
fun fonteDoSeloDp(texto: String, tamanhoDp: Float): Float = tamanhoDp * when {
    texto.length <= 2 -> 0.40f
    texto.length == 3 -> 0.33f
    else -> 0.27f
}

private val BordaPlaca = Color(0xFFD32F2F)

/**
 * Selo circular estilo placa de limite: borda vermelha e fundo branco; excedendo, fundo vermelho e número branco.
 * [estimado]: "~N", fundo branco, borda tracejada, nunca vermelho (ignora [excedendo]).
 */
@Composable
fun LimiteSelo(
    limite: Int,
    excedendo: Boolean,
    modifier: Modifier = Modifier,
    estimado: Boolean = false,
    tamanho: Dp = 60.dp,
) {
    val vermelho = excedendo && !estimado
    Surface(
        modifier = modifier
            .size(tamanho)
            .semantics {
                contentDescription = if (estimado) "Limite estimado da via: $limite quilômetros por hora"
                else "Limite da via: $limite quilômetros por hora"
            },
        shape = CircleShape,
        color = if (vermelho) BordaPlaca else Color.White,
        border = if (estimado) null else BorderStroke(tamanho * 0.1f, BordaPlaca),
        shadowElevation = 4.dp,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = if (estimado) Modifier.drawBehind {
                val w = (tamanho * 0.08f).toPx()
                drawCircle(
                    color = BordaPlaca,
                    radius = (size.minDimension - w) / 2f,
                    style = Stroke(width = w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(w * 1.6f, w * 1.2f))),
                )
            } else Modifier,
        ) {
            Text(
                if (estimado) "~$limite" else limite.toString(),
                // Em dp convertido por fontScale: a fonte grande do sistema nunca alarga o texto além do círculo.
                fontSize = (fonteDoSeloDp(if (estimado) "~$limite" else limite.toString(), tamanho.value) / LocalDensity.current.fontScale).sp,
                fontWeight = FontWeight.Black,
                color = if (vermelho) Color.White else Color.Black,
                maxLines = 1,
            )
        }
    }
}
