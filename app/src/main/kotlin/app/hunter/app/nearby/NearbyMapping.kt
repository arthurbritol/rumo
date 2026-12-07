package app.hunter.app.nearby

import app.hunter.model.Geo
import app.hunter.nearby.Distancia
import app.hunter.nearby.MotivoDenuncia
import app.hunter.nearby.MotivoFim
import app.hunter.nearby.Parada
import app.hunter.nearby.Participante
import app.hunter.nearby.Proposta
import app.hunter.nearby.Ritmo
import app.hunter.nearby.Veiculo
import app.hunter.nearby.Vizinho
import java.util.Locale

// Funções puras (sem Android) do Rolê por perto: propriedades do mapa e textos em pt-BR.

/**
 * Propriedades de um boneco no mapa: só a sessão aleatória (`id`), a posição aproximada, o rumo (nulo: sem seta) e a
 * imagem. Nada de nome, uid, velocidade ou preferência.
 */
data class BonecoFeature(val id: String, val lat: Double, val lon: Double, val rumo: Double?, val icone: String)

/** Nome da imagem do boneco no estilo do mapa: uma por (veículo, anel de combina, tema), não por pessoa. */
fun chaveDoIcone(veiculo: Veiculo, anel: Boolean, escuro: Boolean): String =
    "boneco-" + (if (veiculo == Veiculo.CARRO) "carro" else "moto") + (if (anel) "-anel" else "") + (if (escuro) "-escuro" else "-claro")

/** Nome da imagem da seta da base (gira com o rumo numa camada própria; o boneco nunca gira). */
fun chaveDaSeta(escuro: Boolean): String = if (escuro) "seta-boneco-escuro" else "seta-boneco-claro"

/**
 * Bonecos do mapa: quem está por perto ([bonecos], já sem bloqueados) e quem está no encontro ([participantes], do
 * mesmo tipo de quem olha, sem anel e sem seta). A própria sessão ([minhaSessao]) nunca vira boneco, e quem já está na
 * lista de bonecos não é repetido pelo encontro. O anel é só de quem procura rolê e combina.
 */
fun bonecoFeatures(
    bonecos: List<Vizinho>,
    participantes: List<Participante>,
    minhaSessao: String?,
    meuVeiculo: Veiculo,
    escuro: Boolean,
): List<BonecoFeature> {
    val vistos = HashSet<String>()
    val out = ArrayList<BonecoFeature>()
    for (v in bonecos) {
        if (v.sessao == minhaSessao || !vistos.add(v.sessao)) continue
        out += BonecoFeature(v.sessao, v.lat, v.lon, v.rumo, chaveDoIcone(v.veiculo, v.procurando && v.combina, escuro))
    }
    for (p in participantes) {
        val la = p.lat ?: continue
        val lo = p.lon ?: continue
        if (p.sessao == minhaSessao || !vistos.add(p.sessao)) continue
        out += BonecoFeature(p.sessao, la, lo, null, chaveDoIcone(meuVeiculo, false, escuro))
    }
    return out
}

/** Duração da animação do boneco até a posição nova (sem extrapolar: depois fica parado até a próxima lista). */
const val DURACAO_BONECO_MS = 2_000L

/** Posição linear entre [de] e [para] no instante [tMs] de [duracaoMs]; antes do início fica em [de], depois em [para]. */
fun posicaoInterpolada(
    de: Pair<Double, Double>,
    para: Pair<Double, Double>,
    tMs: Long,
    duracaoMs: Long = DURACAO_BONECO_MS,
): Pair<Double, Double> {
    if (duracaoMs <= 0 || tMs >= duracaoMs) return para
    if (tMs <= 0) return de
    val f = tMs.toDouble() / duracaoMs
    return (de.first + (para.first - de.first) * f) to (de.second + (para.second - de.second) * f)
}

/**
 * Um quadro da animação: cada boneco de [alvos] sai da posição desenhada antes ([partida], por id) e chega na nova em
 * [duracaoMs]. Quem chegou agora aparece já no lugar; quem saiu da lista some na hora.
 */
fun quadroDosBonecos(
    partida: Map<String, Pair<Double, Double>>,
    alvos: List<BonecoFeature>,
    tMs: Long,
    duracaoMs: Long = DURACAO_BONECO_MS,
): List<BonecoFeature> = alvos.map { a ->
    val de = partida[a.id] ?: return@map a
    val (la, lo) = posicaoInterpolada(de, a.lat to a.lon, tMs, duracaoMs)
    if (la == a.lat && lo == a.lon) a else a.copy(lat = la, lon = lo)
}

/** Algum boneco que já estava desenhado mudou de lugar (senão basta um quadro só). */
fun precisaAnimar(partida: Map<String, Pair<Double, Double>>, alvos: List<BonecoFeature>): Boolean =
    alvos.any { a -> partida[a.id]?.let { it != (a.lat to a.lon) } ?: false }

/**
 * Qual cartão o toque no boneco abre: o do rolê (quem procura, do mesmo tipo de veículo, com preferência) ou o mínimo
 * (só Bloquear e Denunciar). Quem procura rolê do outro tipo não pode entrar no mesmo rolê: cartão mínimo.
 */
enum class CartaoDoBoneco { ROLE, MINIMO }

fun cartaoDoBoneco(v: Vizinho, meuVeiculo: Veiculo): CartaoDoBoneco =
    if (v.procurando && v.preferencia != null && v.veiculo == meuVeiculo) CartaoDoBoneco.ROLE else CartaoDoBoneco.MINIMO

/** Título do cartão mínimo: só o tipo de veículo, nada que identifique a pessoa. */
fun tituloDoBoneco(veiculo: Veiculo): String = if (veiculo == Veiculo.CARRO) "Carro por perto" else "Moto por perto"

/** Texto do botão "Invisível" (e do leitor de tela): o que o toque faz. */
fun rotuloInvisivel(invisivel: Boolean): String = if (invisivel) "Voltar a aparecer" else "Ficar invisível"

/** Imagem do marcador do próprio usuário: a moto laranja enquanto procura rolê, o marcador de sempre fora disso. */
const val OWN_ICON_SEARCHING = "rider-self"
const val OWN_ICON_DEFAULT = "me"

fun ownMarkerIcon(procurando: Boolean, carro: Boolean = false): String =
    if (!procurando) OWN_ICON_DEFAULT else if (carro) OWN_ICON_SEARCHING_CARRO else OWN_ICON_SEARCHING

/** Marcador próprio procurando rolê de carro. */
const val OWN_ICON_SEARCHING_CARRO = "car-self"

private val PT_BR = Locale.forLanguageTag("pt-BR")

/** "ninguém por perto ainda", "1 pessoa por perto", "N pessoas por perto". */
fun pessoasPorPerto(n: Int): String = when {
    n <= 0 -> "ninguém por perto ainda"
    n == 1 -> "1 pessoa por perto"
    else -> "$n pessoas por perto"
}

/** Texto da faixa no mapa. */
fun faixaProcurando(n: Int): String = "Procurando rolê · ${pessoasPorPerto(n)}"

const val NEARBY_ENCONTRO_INVISIVEL = "Encontro em andamento. Você está invisível no mapa."

/** Texto da faixa e da folha do rolê: "Procurando rolê · N pessoas" ou, invisível durante um encontro, que o encontro segue. */
fun textoRole(estado: NearbyUiState.Procurando): String =
    if (estado.encontroInvisivel) NEARBY_ENCONTRO_INVISIVEL else faixaProcurando(estado.vizinhos.size)

/**
 * Distância arredondada até a posição aproximada de quem está por perto: "a 1,2 km", "a 12 km". A posição já
 * vem com desvio do servidor, então abaixo de 1 km não finge precisão.
 */
fun distanciaAproximada(meLat: Double, meLon: Double, v: Vizinho): String {
    val m = Geo.distanceM(meLat, meLon, v.lat, v.lon)
    return when {
        m < 1000 -> "a menos de 1 km"
        m < 10_000 -> "a " + String.format(PT_BR, "%.1f", m / 1000) + " km"
        else -> "a " + String.format(PT_BR, "%.0f", m / 1000) + " km"
    }
}

val Ritmo.rotulo: String
    get() = when (this) {
        Ritmo.TRANQUILO -> "Tranquilo"
        Ritmo.MODERADO -> "Moderado"
        Ritmo.ANIMADO -> "Animado"
    }

val Distancia.rotulo: String
    get() = when (this) {
        Distancia.ATE50 -> "Até 50 km"
        Distancia.DE50A150 -> "50 a 150 km"
        Distancia.MAIS150 -> "Mais de 150 km"
    }

val Parada.rotulo: String
    get() = when (this) {
        Parada.CAFE -> "Café ou lanche"
        Parada.MIRANTE -> "Mirante"
        Parada.SO_ESTRADA -> "Só estrada"
        Parada.SEM_PARADA -> "Sem parada"
    }

// ---- Encontros ----

/** Nomes da camada e das imagens do ponto de encontro. */
const val PROPOSAL_ICON = "proposal-pin"
const val PROPOSAL_ICON_COMBINA = "proposal-pin-combina"
const val ENCOUNTER_ICON = "encounter-pin"

/** Propriedades de um ponto de proposta no mapa: o texto é "ocupadas de total" (ex.: "2 de 4"). */
data class ProposalFeature(val id: String, val lat: Double, val lon: Double, val label: String, val icon: String)

fun ocupacao(vagasLivres: Int, vagasTotal: Int): String = "${(vagasTotal - vagasLivres).coerceAtLeast(0)} de $vagasTotal"

fun Proposta.toProposalFeature(): ProposalFeature = ProposalFeature(
    id = id,
    lat = lat,
    lon = lon,
    label = ocupacao(vagasLivres, vagasTotal),
    icon = if (combina) PROPOSAL_ICON_COMBINA else PROPOSAL_ICON,
)

/** "1 vaga livre" / "N vagas livres". */
fun vagasLivresTexto(n: Int): String = if (n == 1) "1 vaga livre" else "$n vagas livres"

/** "3,2 km · 12 min"; sem dado ainda: "calculando…". */
fun distEtaTexto(distKm: Double?, etaMin: Double?): String {
    if (distKm == null || etaMin == null) return "calculando…"
    return String.format(PT_BR, "%.1f", distKm) + " km · " + etaMin.toInt() + " min"
}

/** Texto do erro do servidor para a tela (sem termos técnicos); `null` quando não há o que mostrar. */
fun textoDoErro(codigo: String, restanteMs: Long?): String? = when (codigo) {
    "cheio" -> "Esse encontro já está cheio"
    "ja_tem_proposta" -> "Você já tem uma proposta aberta"
    "espera" -> {
        val min = ((restanteMs ?: 0L) + 59_999L) / 60_000L
        when {
            restanteMs == null -> "Espere um pouco para tentar de novo"
            restanteMs < 60_000L -> "Espere menos de 1 min para propor de novo"
            else -> "Espere $min min para propor de novo"
        }
    }
    "inexistente" -> "Esse encontro não existe mais"
    "ja_em_encontro" -> "Você já está em um encontro"
    "indisponivel" -> "Não foi possível propor agora. Tente de novo daqui a pouco"
    "ponto_invalido" -> "Esse ponto não serve para um encontro"
    "nao_procurando", "posicao_implausivel" -> null // tratados em silêncio
    // Dos bonecos (visibilidade) ou de um servidor que ainda não os conhece: nada que a pessoa possa fazer.
    "invisivel", "somente_leitura", "mensagem_invalida" -> null
    else -> "Algo deu errado. Tente de novo"
}

const val TEXTO_FORA_DA_AREA = "Escolha um ponto dentro da sua área de busca"
/**
 * Aviso ao propor um ponto longe de quem propõe: o servidor só mostra a proposta a quem está a até [raioKm] do PONTO,
 * então, se o ponto fica além do raio de quem propõe, ele mesmo pode não ser visto por ninguém por perto. Não bloqueia.
 * `null` quando a posição é desconhecida ou o ponto está dentro do raio.
 */
fun avisoPontoLonge(meLat: Double?, meLon: Double?, ptLat: Double, ptLon: Double, raioKm: Int): String? {
    if (meLat == null || meLon == null) return null
    val km = Geo.distanceM(meLat, meLon, ptLat, ptLon) / 1000.0
    if (km <= raioKm) return null
    return "Esse ponto fica a " + String.format(PT_BR, "%.0f", km) + " km de você. Só quem estiver a até $raioKm km do ponto vê o encontro."
}

const val TEXTO_SEM_RESPOSTA = "O servidor não respondeu. Tente de novo"

fun textoDoFim(motivo: MotivoFim): String = when (motivo) {
    MotivoFim.CANCELADO -> "O encontro foi cancelado"
    MotivoFim.EXPIROU -> "Ninguém entrou a tempo e a proposta expirou"
    MotivoFim.NINGUEM_CHEGOU -> "Ninguém chegou ao ponto a tempo"
    MotivoFim.CHEGARAM -> "Todo mundo chegou ao ponto. Bom rolê!"
    MotivoFim.SAIU -> "Você saiu do encontro"
    MotivoFim.OUTRO -> "O encontro terminou"
}

const val TEXTO_ESPERA_ENTRAR = "Aguarde um instante e tente de novo"

// ---- Bloquear e denunciar ----

const val REF_BLOQUEIO = "bloqueio"
const val REF_DENUNCIA = "denuncia"
const val REF_AMIGO = "amigo"
const val TEXTO_CONVITE_ENVIADO = "Convite de amizade enviado"
const val TEXTO_AMIGOS_AGORA = "Vocês agora são amigos"
const val TEXTO_SUSPENSO = "Recurso indisponível por denúncias. Fale com o dono do Rumo."
const val TEXTO_DENUNCIA_ENVIADA = "Denúncia enviada"
const val TEXTO_CONFIRMAR_BLOQUEIO = "Você não verá mais essa pessoa e ela não verá você"

val MotivoDenuncia.rotulo: String
    get() = when (this) {
        MotivoDenuncia.INCOMODO -> "Incômodo"
        MotivoDenuncia.COMPORTAMENTO -> "Comportamento"
        MotivoDenuncia.FALSO -> "Perfil falso"
        MotivoDenuncia.OUTRO -> "Outro"
    }

/** Aviso curto para um erro de `bloquear`/`denunciar` ([ref] = "bloqueio" ou "denuncia"). */
fun textoDaModeracao(codigo: String, restanteMs: Long?, ref: String): String {
    val acao = when (ref) {
        REF_BLOQUEIO -> "bloquear"
        REF_AMIGO -> "marcar"
        else -> "denunciar"
    }
    return when (codigo) {
        "inexistente" -> "Não foi possível encontrar essa pessoa. Ela pode ter saído"
        "limite" -> when (ref) {
            REF_BLOQUEIO -> "Você atingiu o limite de pessoas bloqueadas"
            REF_AMIGO -> "Você já marcou muitas pessoas. Tente de novo mais tarde"
            else -> "Muitas denúncias seguidas. Tente de novo mais tarde"
        }
        "espera" -> if (restanteMs != null && restanteMs >= 60_000L) {
            "Espere ${(restanteMs + 59_999L) / 60_000L} min para $acao de novo"
        } else {
            "Espere um instante para $acao de novo"
        }
        "sessao_propria" -> "Essa é a sua própria sessão"
        else -> "Não foi possível $acao agora. Tente de novo daqui a pouco"
    }
}
