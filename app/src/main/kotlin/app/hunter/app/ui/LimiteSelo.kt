package app.hunter.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hunter.nav.LimitesDaRota

/** Tolerância (km/h) acima do limite antes de o selo ficar vermelho (erro do GPS e do velocímetro). */
const val TOLERANCIA_LIMITE_KMH = 5

/** Limite da via no ponto [alongM] da rota; null quando não há limites, posição, ou o trecho é desconhecido (nunca chuta). */
fun limiteParaSelo(limites: LimitesDaRota?, alongM: Double?): Int? {
    if (limites == null || alongM == null) return null
    return limites.limiteEm(alongM)
}

/** Excesso: velocidade conhecida e acima de limite + 5. Sem velocidade ou sem limite, nunca excede. */
fun excedeu(velocidadeKmh: Double?, limite: Int?): Boolean {
    if (velocidadeKmh == null || velocidadeKmh.isNaN() || limite == null) return false
    return velocidadeKmh > limite + TOLERANCIA_LIMITE_KMH
}

private val BordaPlaca = Color(0xFFD32F2F)

/** Selo circular estilo placa de limite: borda vermelha e fundo branco; excedendo, fundo vermelho e número branco. */
@Composable
fun LimiteSelo(limite: Int, excedendo: Boolean, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier
            .size(60.dp)
            .semantics { contentDescription = "Limite da via: $limite quilômetros por hora" },
        shape = CircleShape,
        color = if (excedendo) BordaPlaca else Color.White,
        border = BorderStroke(6.dp, BordaPlaca),
        shadowElevation = 4.dp,
    ) {
        androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
            Text(
                limite.toString(),
                fontSize = if (limite >= 100) 20.sp else 24.sp,
                fontWeight = FontWeight.Black,
                color = if (excedendo) Color.White else Color.Black,
                maxLines = 1,
            )
        }
    }
}
