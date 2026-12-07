package app.hunter.app.avisos

import android.content.SharedPreferences
import app.hunter.nav.avisos.AvisoComunitario
import app.hunter.nav.avisos.antigo

/** Voto só vale com a pessoa a menos disto do aviso (a mesma regra do servidor, que recusa com 422 `longe`). */
const val RAIO_VOTO_M = 2000.0

/** Raio (km) em volta do centro da busca: escolhe os quadrados de 1° (no máximo 4) pedidos a cada rodada. */
const val RAIO_BUSCA_KM = 20.0

const val AVISO_MSG_ENVIADO = "Aviso enviado"
const val AVISO_MSG_EXISTENTE = "Esse aviso já existia, confirmado"
const val AVISO_MSG_LONGE = "Chegue perto para confirmar"
const val AVISO_MSG_SUMIU = "Esse aviso não existe mais"
const val AVISO_MSG_REMOVIDO = "Aviso removido. Obrigado!"
const val AVISO_MSG_CONFIRMADO = "Obrigado por confirmar"
const val AVISO_MSG_DESMENTIDO = "Obrigado por avisar que não está mais"
const val AVISO_MSG_SEM_SESSAO = "Entre na sua conta para avisar"
const val AVISO_MSG_SUSPENSO = "Sua conta está suspensa e não pode enviar avisos"
const val AVISO_MSG_SEM_REDE = "Não foi possível enviar. Confira a internet"
const val AVISO_MSG_FALHOU = "Não foi possível enviar o aviso. Tente de novo."
const val AVISO_MSG_INDISPONIVEL = "Serviço indisponível agora. Tente de novo em instantes"
const val AVISO_MSG_SEM_POSICAO = "Sem a sua posição atual. Ligue a localização para avisar"

/**
 * Centro (lat, lon) da busca dos avisos. Navegando é sempre a posição do aparelho ([live]): um gesto no mapa solta a câmera
 * (`follow = false`), mas a lista também alimenta a voz da rota e não pode trocar pelos avisos em volta da câmera. Fora da
 * navegação, com o mapa solto, o meio da tela ([centroTela]); seguindo (ou sem a tela ainda), a posição do aparelho.
 */
fun centroDosAvisos(
    navegando: Boolean,
    follow: Boolean,
    live: Pair<Double, Double>?,
    centroTela: Pair<Double, Double>?,
): Pair<Double, Double>? =
    if (navegando || follow) live else centroTela ?: live

/** Abaixo disto (10 km/h) o rumo do GPS não é confiável: o aviso vai sem rumo. */
const val VELOCIDADE_MIN_RUMO_MPS = 10.0f / 3.6f

/**
 * Rumo (0..359) que vai com o aviso novo: o do aparelho, só andando a 10 km/h ou mais; senão null (o campo é omitido e o
 * aviso vale nos dois sentidos). O servidor arredonda para múltiplos de 10.
 */
fun rumoParaEnviar(rumoGraus: Float?, velocidadeMps: Float?): Int? {
    if (rumoGraus == null || velocidadeMps == null || !rumoGraus.isFinite()) return null
    if (velocidadeMps < VELOCIDADE_MIN_RUMO_MPS) return null
    return ((Math.round(rumoGraus) % 360) + 360) % 360
}

/** Verdadeiro só com a posição do aparelho conhecida e a menos de 2 km do aviso. */
fun podeVotar(distanciaM: Double?): Boolean = distanciaM != null && distanciaM < RAIO_VOTO_M

/** "agora", "há N min", "há N h" ou "há N d" (arredondado para baixo; relógio adiantado do servidor vira "agora"). */
fun textoTempo(agoraMs: Long, desdeMs: Long): String {
    val min = (agoraMs - desdeMs).coerceAtLeast(0) / 60_000L
    return when {
        min < 1 -> "agora"
        min < 60 -> "há $min min"
        min < 24 * 60 -> "há ${min / 60} h"
        else -> "há ${min / (24 * 60)} d"
    }
}

fun textoConfirmaram(n: Int): String = when {
    n <= 0 -> "Ninguém confirmou ainda"
    n == 1 -> "1 confirmou"
    else -> "$n confirmaram"
}

fun textoEspera(segundos: Long?): String = "Muitos avisos seguidos. Tente de novo em " + when {
    segundos == null || segundos <= 0 -> "instantes"
    segundos < 60 -> "$segundos s"
    else -> "${(segundos + 59) / 60} min"
}

private val QUADRADO_DO_ID = Regex("^(-?\\d{1,3}):(-?\\d{1,3}):")

/** O id do aviso começa pelo quadrado (`<lat>:<lon>:<aleatório>`); null se não tiver esse formato. */
fun quadradoDoId(id: String): String? = QUADRADO_DO_ID.find(id)?.let { "${it.groupValues[1]}:${it.groupValues[2]}" }

/** O pino ganha o anel cinza quando o último "sim" é antigo ou quando a lista não pôde ser atualizada (sem rede). */
fun pinoAntigo(aviso: AvisoComunitario, agoraMs: Long, desatualizado: Boolean): Boolean = desatualizado || aviso.antigo(agoraMs)

/** A explicação de que o aviso é visível para todos por perto (sem nome) aparece uma vez só. Preferências "app". */
object AvisosPrefs {
    private const val CHAVE_EXPLICACAO = "avisos_explicacao_vista"
    fun explicacaoVista(p: SharedPreferences): Boolean = p.getBoolean(CHAVE_EXPLICACAO, false)
    fun marcarExplicacaoVista(p: SharedPreferences) { p.edit().putBoolean(CHAVE_EXPLICACAO, true).apply() }
}
