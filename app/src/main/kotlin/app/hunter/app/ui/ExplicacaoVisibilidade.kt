package app.hunter.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Texto da explicação única dos bonecos (citado na política de privacidade). */
const val TEXTO_EXPLICACAO_BONECOS =
    "Outros usuários por perto veem um boneco seu, sem nome, a uma posição aproximada. Dá para ficar invisível no mapa."

/**
 * Explicação única dos bonecos, mostrada na primeira vez que o mapa aparece com conta logada. "Entendi, aparecer" começa a
 * aparecer; "Agora não" deixa invisível (continua vendo os outros). Fechar a folha sem escolher não decide nada: o mapa
 * segue usável e a pessoa não aparece (a folha volta numa próxima abertura do app).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExplicacaoVisibilidadeSheet(onAparecer: () -> Unit, onAgoraNao: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Você no mapa", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(TEXTO_EXPLICACAO_BONECOS, style = MaterialTheme.typography.bodyLarge)
            Text(
                "Só aparece com o app aberto no mapa ou navegando. O botão com o olho, junto dos botões do mapa, liga e desliga.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PrimaryButton("Entendi, aparecer", onAparecer)
            TextButton(onClick = onAgoraNao, modifier = Modifier.fillMaxWidth()) { Text("Agora não") }
        }
    }
}
