package app.hunter.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hunter.nav.avisos.TipoAviso

/**
 * Folha do "Avisar": cinco botões grandes, um por tipo; um toque envia na posição atual e fecha (quem chama mostra o resultado).
 * Na primeira vez ([mostrarExplicacao]) aparece antes a explicação de que o aviso fica visível para todos por perto, sem nome.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AvisarSheet(
    mostrarExplicacao: Boolean,
    onEntendi: () -> Unit,
    onEscolher: (TipoAviso) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (mostrarExplicacao) {
                Text("Avisos da comunidade", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    "O aviso fica no mapa, no ponto onde você está agora, visível para todos que passam por perto. " +
                        "Ninguém vê o seu nome nem quem avisou.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    "Quem passa pelo lugar confirma se ainda está lá; o aviso some sozinho quando fica velho ou quando outras pessoas dizem que não está mais.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PrimaryButton("Entendi", onEntendi)
            } else {
                Text("Avisar", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    "Um toque envia o aviso na sua posição atual, sem nome.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TipoAviso.entries.chunked(2).forEach { linha ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        linha.forEach { tipo -> BotaoTipoAviso(tipo, { onEscolher(tipo) }, Modifier.weight(1f)) }
                        if (linha.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun BotaoTipoAviso(tipo: TipoAviso, onClick: () -> Unit, modifier: Modifier) {
    val density = LocalDensity.current.density
    val icone = remember(tipo, density) { avisoBitmap(tipo, (44 * density).toInt(), comPonta = false).asImageBitmap() }
    Surface(
        onClick = onClick,
        modifier = modifier.height(76.dp),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Image(icone, contentDescription = null, modifier = Modifier.size(44.dp))
            Text(tipo.nome, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
