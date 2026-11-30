package app.hunter.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.hunter.app.social.EstadoLugares
import app.hunter.app.social.LugaresUi
import app.hunter.app.social.moneyLabel
import app.hunter.app.social.noReachMessage
import app.hunter.nav.lugares.FaixaPreco
import app.hunter.nav.lugares.Lugar
import app.hunter.nav.lugares.LugarComDistancia
import app.hunter.nav.lugares.TipoLugar
import app.hunter.social.NoReach
import java.util.Locale

private val PT_BR: Locale = Locale.forLanguageTag("pt-BR")

const val AVISO_COBERTURA_OSM =
    "Os dados vêm do OpenStreetMap e a cobertura no Brasil é incompleta: pode faltar lugar ou informação."

/** "$ estimado", "$$ estimado", "$$$ estimado": a faixa é uma estimativa, nunca um preço real. */
fun rotuloFaixa(f: FaixaPreco): String = f.rotulo + " estimado"

fun rotuloFiltro(t: TipoLugar?): String = when (t) {
    null -> "Todos"
    TipoLugar.COMIDA -> "Comida"
    TipoLugar.BEBIDA -> "Bebida"
    TipoLugar.PASSEIO -> "Passeios"
}

fun rotuloTipo(t: TipoLugar): String = when (t) {
    TipoLugar.COMIDA -> "Comida"
    TipoLugar.BEBIDA -> "Bebida"
    TipoLugar.PASSEIO -> "Passeio"
}

/** Menos de 1 km em metros ("850 m"); até 10 km com uma casa ("3,4 km"); acima, inteiro ("27 km"). */
fun rotuloDistancia(km: Double): String = when {
    km < 1.0 -> "${Math.round(km * 1000.0)} m"
    km < 10.0 -> String.format(PT_BR, "%.1f km", km)
    else -> "${Math.round(km)} km"
}

/** Faixa de preço estimada para o menor orçamento do grupo (quando há) e o aviso de cobertura do OpenStreetMap. */
fun notaDeCobertura(ui: LugaresUi): String =
    (ui.menorOrcamento?.let { "Faixa de preço estimada para o menor orçamento do grupo: ${moneyLabel(it)}. " } ?: "") + AVISO_COBERTURA_OSM

/** Sem conexão mas com itens na lista (cache): o texto do estado não traz a nota, então ela vem à parte. Nulo nos demais casos. */
fun notaAvulsa(ui: LugaresUi): String? =
    if (ui.estado == EstadoLugares.OFFLINE && ui.itens.isNotEmpty()) notaDeCobertura(ui) else null

/** Texto principal de cada situação da seção (OK e VAZIO trazem a faixa do menor orçamento e o aviso de cobertura). */
fun textoDoEstado(e: EstadoLugares, ui: LugaresUi): String = when (e) {
    EstadoLugares.SEM_ALCANCE -> "Ainda não há alcance sugerido para este rolê, então não dá para sugerir lugares."
    EstadoLugares.SEM_ORCAMENTO -> noReachMessage(NoReach.NO_BUDGETS)
    EstadoLugares.SEM_POSICAO -> "Ative a localização para ver sugestões perto do grupo."
    EstadoLugares.CARREGANDO -> "Buscando lugares…"
    EstadoLugares.OK -> notaDeCobertura(ui)
    EstadoLugares.VAZIO -> "Nada encontrado no alcance. " + notaDeCobertura(ui)
    EstadoLugares.ERRO -> "Não foi possível buscar os lugares agora."
    EstadoLugares.OFFLINE -> "Sem conexão. Mostrando o último dado carregado."
}

/**
 * Seção "Sugestões para o rolê". [onSelecionar] marca o cartão (o mesmo `selecionadoId` que o mapa usa);
 * [onTentarNovamente] aparece em erro e sem conexão.
 */
@Composable
fun LugaresSection(
    ui: LugaresUi,
    onFiltro: (TipoLugar?) -> Unit,
    onAmpliar: () -> Unit,
    onIr: (Lugar) -> Unit,
    onSelecionar: (Lugar) -> Unit,
    modifier: Modifier = Modifier,
    onTentarNovamente: () -> Unit = {},
) {
    val semBusca = ui.estado == EstadoLugares.SEM_ALCANCE || ui.estado == EstadoLugares.SEM_ORCAMENTO || ui.estado == EstadoLugares.SEM_POSICAO
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Sugestões para o rolê")
        if (semBusca) {
            HCard {
                Text(textoDoEstado(ui.estado, ui), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Column
        }

        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf<TipoLugar?>(null, TipoLugar.COMIDA, TipoLugar.BEBIDA, TipoLugar.PASSEIO).forEach { t ->
                FiltroChip(rotuloFiltro(t), selecionado = ui.tipo == t, onClick = { onFiltro(t) })
            }
        }

        when (ui.estado) {
            EstadoLugares.OK, EstadoLugares.CARREGANDO ->
                Text(
                    textoDoEstado(ui.estado, ui),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            else -> HCard {
                Text(
                    textoDoEstado(ui.estado, ui),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (ui.estado == EstadoLugares.ERRO) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
                if (ui.estado == EstadoLugares.ERRO || ui.estado == EstadoLugares.OFFLINE) {
                    RumoSecondaryButton(text = "Tentar de novo", onClick = onTentarNovamente)
                }
            }
        }

        notaAvulsa(ui)?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
        }

        ui.itens.forEach { item ->
            LugarCard(item, selecionado = item.lugar.id == ui.selecionadoId, onSelecionar = onSelecionar, onIr = onIr)
        }

        if (ui.podeAmpliar && ui.estado != EstadoLugares.CARREGANDO) {
            RumoSecondaryButton(text = "Ver mais longe", onClick = onAmpliar)
        }
    }
}

@Composable
private fun FiltroChip(texto: String, selecionado: Boolean, onClick: () -> Unit) {
    val cor = if (selecionado) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        onClick = onClick,
        modifier = Modifier.semantics { selected = selecionado; role = Role.RadioButton },
        shape = RoundedCornerShape(50),
        color = if (selecionado) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (selecionado) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
        ),
    ) {
        Text(
            texto,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selecionado) FontWeight.Bold else FontWeight.Medium,
            color = cor,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

/** Cartão do lugar, o mesmo na lista e sobre o mapa. [onFechar] (só sobre o mapa) mostra o botão "Fechar". */
@Composable
fun LugarCard(
    item: LugarComDistancia,
    selecionado: Boolean,
    onSelecionar: (Lugar) -> Unit,
    onIr: (Lugar) -> Unit,
    modifier: Modifier = Modifier,
    onFechar: (() -> Unit)? = null,
) {
    val l = item.lugar
    Surface(
        onClick = { onSelecionar(l) },
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = if (selecionado) BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        else BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    l.nome,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                RumoBadge(text = rotuloTipo(l.tipo))
            }
            Text(
                rotuloFaixa(l.faixa) + " · " + rotuloDistancia(item.distanciaKm) + " do centro do grupo",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            l.horario?.takeIf { it.isNotBlank() }?.let {
                Text("Horário: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            RumoSecondaryButton(
                text = "Ir até lá", onClick = { onIr(l) },
                modifier = Modifier.semantics { contentDescription = "Ir até ${l.nome}" },
            )
            if (onFechar != null) {
                RumoSecondaryButton(
                    text = "Fechar", onClick = onFechar,
                    modifier = Modifier.semantics { contentDescription = "Fechar" },
                )
            }
        }
    }
}
