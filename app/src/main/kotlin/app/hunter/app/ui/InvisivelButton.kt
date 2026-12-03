package app.hunter.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.hunter.app.R
import app.hunter.app.nearby.rotuloInvisivel

/**
 * Botão "Invisível" do mapa (olho). Aparecendo: olho aberto, botão comum. Invisível: olho cortado, botão destacado (a chave
 * está ligada). O leitor de tela diz o que o toque faz ("Ficar invisível" / "Voltar a aparecer") e o estado atual.
 */
@Composable
fun InvisivelButton(invisivel: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    SquircleIconButton(
        iconRes = if (invisivel) R.drawable.ic_olho_cortado else R.drawable.ic_olho,
        description = rotuloInvisivel(invisivel),
        onClick = onClick,
        modifier = modifier.semantics { stateDescription = if (invisivel) "Invisível no mapa" else "Aparecendo no mapa" },
        selected = invisivel,
    )
}
