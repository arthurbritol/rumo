package app.hunter.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hunter.app.avisos.AVISO_MSG_LONGE
import app.hunter.app.avisos.podeVotar
import app.hunter.app.avisos.textoConfirmaram
import app.hunter.app.avisos.textoTempo
import app.hunter.nav.avisos.AvisoComunitario
import app.hunter.nav.avisos.Voto
import app.hunter.nav.avisos.antigo

/**
 * Cartão do aviso tocado no mapa: tipo, há quanto tempo, quantos confirmaram, distância do aparelho e os votos
 * "Ainda está aqui" / "Não está mais" (desligados, com a explicação, longe do aviso ou sem posição; o voto dado fica marcado).
 */
@Composable
fun AvisoCard(
    aviso: AvisoComunitario,
    agoraMs: Long,
    /** Distância do aparelho até o aviso (null sem posição). */
    distanciaM: Double?,
    enviando: Boolean,
    /** A última busca falhou: os dados podem estar velhos. */
    desatualizado: Boolean,
    onVotar: (Voto) -> Unit,
    onFechar: () -> Unit,
    modifier: Modifier = Modifier,
    /** Rola por dentro quando a altura vem limitada (na navegação, para não descer sobre o que fica embaixo). */
    scrollable: Boolean = false,
) {
    val density = LocalDensity.current.density
    val icone = remember(aviso.tipo, density) { avisoBitmap(aviso.tipo, (40 * density).toInt(), comPonta = false).asImageBitmap() }
    val pode = podeVotar(distanciaM)
    FloatingCard(modifier, scrollable = scrollable) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Image(icone, contentDescription = null, modifier = Modifier.size(40.dp))
            Column(Modifier.weight(1f)) {
                Text(aviso.tipo.nome, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val onde = distanciaM?.let { " · a ${fmtDist(it)}" }.orEmpty()
                Text(
                    "Avisado ${textoTempo(agoraMs, aviso.criadoEmMs)}$onde",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onFechar) { Icon(Icons.Default.Close, "Fechar", Modifier.size(20.dp)) }
        }
        Text(textoConfirmaram(aviso.sim), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        if (desatualizado || aviso.antigo(agoraMs)) {
            Text(
                if (desatualizado) "Sem atualização agora: mostrando o último recebido" else "Última confirmação ${textoTempo(agoraMs, aviso.confirmadoEmMs)}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!pode) {
            Text(
                if (distanciaM == null) "Sem a sua posição. $AVISO_MSG_LONGE" else AVISO_MSG_LONGE,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BotaoVoto("Ainda está aqui", aviso.meuVoto == Voto.SIM, pode && !enviando, { onVotar(Voto.SIM) }, Modifier.weight(1f))
            BotaoVoto("Não está mais", aviso.meuVoto == Voto.NAO, pode && !enviando, { onVotar(Voto.NAO) }, Modifier.weight(1f))
        }
    }
}

/** Botão de voto: preenchido quando é o voto já dado; apagado quando desligado. */
@Composable
private fun BotaoVoto(texto: String, marcado: Boolean, habilitado: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val fundo = if (marcado) cs.primary else cs.surfaceVariant
    val frente = if (marcado) cs.onPrimary else cs.onSurface
    Surface(
        onClick = onClick,
        enabled = habilitado,
        modifier = modifier.height(if (LocalCartaoCompacto.current) 44.dp else 52.dp)
            .semantics { selected = marcado; role = Role.Button },
        shape = RoundedCornerShape(16.dp),
        color = if (habilitado) fundo else fundo.copy(alpha = 0.4f),
        contentColor = if (habilitado) frente else frente.copy(alpha = 0.5f),
        border = BorderStroke(if (marcado) 2.dp else 1.dp, if (marcado) cs.primary else cs.outline.copy(alpha = 0.5f)),
    ) {
        Box(Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            Text(
                if (marcado) "✓ $texto" else texto,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
