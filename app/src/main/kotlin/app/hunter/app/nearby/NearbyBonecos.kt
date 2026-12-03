package app.hunter.app.nearby

import app.hunter.model.Geo
import app.hunter.nearby.Veiculo
import app.hunter.nearby.Vizinho
import app.hunter.nearby.cellId
import app.hunter.nearby.cellsInRadius

// Regras puras (sem Android) dos bonecos por perto: de onde ler, quando mandar a posição e onde publicar.

/** Raio de visibilidade dos bonecos (o mesmo do servidor). */
const val RAIO_BONECOS_KM = 5.0

// Auxiliar de teste: o ViewModel não usa TipoLeitura/quadradosDeLeitura (abre os quadrados direto com cellsInRadius).
/** Uma conexão de leitura: a Celula do [veiculo]; [somenteLeitura] é o leitor do tipo oposto (`ro=1`). */
data class TipoLeitura(val veiculo: Veiculo, val somenteLeitura: Boolean)

fun Veiculo.oposto(): Veiculo = if (this == Veiculo.MOTO) Veiculo.CARRO else Veiculo.MOTO

/**
 * Quadrados que o raio toca, dos dois tipos: os do próprio tipo (conexão normal, onde a pessoa publica num deles e
 * olha dos outros) e os do tipo oposto (leitor `ro=1`). No meio do quadrado, 1 + 1; perto de uma esquina, até 4 + 4.
 */
fun quadradosDeLeitura(lat: Double, lon: Double, raioKm: Double = RAIO_BONECOS_KM, meuTipo: Veiculo): Set<Pair<String, TipoLeitura>> {
    val celulas = cellsInRadius(lat, lon, raioKm)
    val proprio = TipoLeitura(meuTipo, somenteLeitura = false)
    val oposto = TipoLeitura(meuTipo.oposto(), somenteLeitura = true)
    return celulas.map { it to proprio }.toSet() + celulas.map { it to oposto }
}

/** Velocidade a partir da qual a pessoa está "andando" (abaixo: devagar ou parada). */
const val VELOCIDADE_ANDANDO_KMH = 10.0

/** Ritmo da posição publicada: 15 s andando, 30 s devagar ou parado (sem velocidade conta como devagar). */
fun intervaloDePosicaoMs(velocidadeKmh: Double?): Long =
    if (velocidadeKmh != null && velocidadeKmh >= VELOCIDADE_ANDANDO_KMH) 15_000L else 30_000L

const val LEITURA_INTERVALO_MS = 60_000L
const val LEITURA_DISTANCIA_M = 300.0

/** Piso do servidor (10 s) com 1 s de folga: abaixo disso a posição seria descartada e ainda cobrada. */
const val PISO_POSICAO_MS = 11_000L

/**
 * Posição de quem só olha (leitor do tipo oposto e quadrados do próprio tipo onde não publica): serve só para o
 * servidor filtrar o raio de 5 km, então vai a cada [LEITURA_INTERVALO_MS] ou ao andar [LEITURA_DISTANCIA_M],
 * nunca antes do piso. [ultimoMs] nulo: nunca mandou.
 */
fun leituraDevida(ultimoMs: Long?, ultimoLat: Double, ultimoLon: Double, agoraMs: Long, lat: Double, lon: Double): Boolean {
    if (ultimoMs == null) return true
    val passou = agoraMs - ultimoMs
    if (passou < PISO_POSICAO_MS) return false
    return passou >= LEITURA_INTERVALO_MS || Geo.distanceM(ultimoLat, ultimoLon, lat, lon) >= LEITURA_DISTANCIA_M
}

/** Distância abaixo da qual dois bonecos de quadrados diferentes (mesmo veículo) são a mesma pessoa. */
const val MESMA_PESSOA_M = 25.0

/** Um boneco como chegou de uma conexão: [origem] identifica a Celula (quadrado e tipo); [proprio] é do próprio tipo. */
data class EntradaDeBoneco(val vizinho: Vizinho, val origem: String, val proprio: Boolean)

/**
 * Junta as listas de todas as conexões numa lista de bonecos. Mesma sessão vale uma vez (a última). Quem procura rolê
 * perto da divisa está em mais de um quadrado com sessões diferentes, mas na mesma posição aproximada (o desvio é por
 * pessoa e dia): entradas de quadrados diferentes, mesmo veículo, a até [MESMA_PESSOA_M] viram um grupo, e fica uma
 * (a que procura, depois a do próprio tipo). Se alguma sessão do grupo foi bloqueada, o grupo todo some.
 */
fun juntarBonecos(entradas: List<EntradaDeBoneco>, bloqueadas: Set<String>): List<Vizinho> {
    val porSessao = LinkedHashMap<String, EntradaDeBoneco>()
    for (e in entradas) {
        porSessao.remove(e.vizinho.sessao)
        porSessao[e.vizinho.sessao] = e
    }
    val grupos = ArrayList<MutableList<EntradaDeBoneco>>()
    for (e in porSessao.values) {
        val v = e.vizinho
        val grupo = grupos.firstOrNull { g ->
            g.none { it.origem == e.origem } && g.first().vizinho.veiculo == v.veiculo &&
                Geo.distanceM(g.first().vizinho.lat, g.first().vizinho.lon, v.lat, v.lon) <= MESMA_PESSOA_M
        }
        if (grupo != null) grupo += e else grupos += mutableListOf(e)
    }
    return grupos
        .filter { g -> g.none { it.vizinho.sessao in bloqueadas } }
        .map { g -> (g.firstOrNull { it.vizinho.procurando } ?: g.firstOrNull { it.proprio } ?: g.first()).vizinho }
}

/** Folga para trocar o quadrado onde publica: só muda depois de entrar [FOLGA_CASA_KM] no quadrado novo. */
const val FOLGA_CASA_KM = 0.3

/**
 * Quadrado onde a pessoa publica (a "casa"): o dela, mas com folga de 300 m na divisa, para quem anda junto à linha
 * não ficar trocando de registro (cada troca é um id de sessão novo no servidor).
 */
fun escolherCasa(atual: String?, lat: Double, lon: Double): String {
    if (atual != null && atual in cellsInRadius(lat, lon, FOLGA_CASA_KM)) return atual
    return cellId(lat, lon)
}
