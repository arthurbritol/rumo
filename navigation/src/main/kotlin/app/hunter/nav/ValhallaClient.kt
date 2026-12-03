package app.hunter.nav

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/**
 * Rotas com o Valhalla (OpenStreetMap), custo `motorcycle` (moto) ou `auto` (carro). O servidor público
 * (valhalla1.openstreetmap.de) é de uso justo: bom para uso pessoal; para uso intenso, hospedar o próprio.
 */
class ValhallaClient(
    private val http: Http = UrlConnectionHttp(),
    private val baseUrl: String = "https://valhalla1.openstreetmap.de",
) {
    /**
     * Rota principal primeiro; até [alternates] alternativas depois. Com [via] (paradas intermediárias, ex.: um
     * posto) a rota passa por elas na ordem e não há alternativas.
     */
    suspend fun route(from: LatLon, to: LatLon, profile: RouteProfile, alternates: Int = 0, via: List<LatLon> = emptyList(), tipo: TipoDeRota = TipoDeRota.MOTO): List<Route> {
        val body = buildRequest(from, to, profile, if (via.isEmpty()) alternates else 0, via, tipo)
        val text = http.postJson("$baseUrl/route", body)
        return parse(text, profile)
    }

    /**
     * Limites de velocidade da via ao longo de [route] (Valhalla `/trace_attributes`, em fatias de até
     * [PONTOS_POR_FATIA] pontos e [METROS_POR_FATIA] m, cada uma repetindo o último ponto da anterior). As arestas são
     * posicionadas pelo `edge.length` (não pelos índices de forma do servidor). Fatia que falha (rede, servidor, forma
     * que não casa com o grafo, comprimentos que não batem) fica sem intervalo (desconhecida) sem afetar as outras.
     * [aoProgresso] recebe, após cada fatia, os intervalos acumulados até então (o que ainda não foi buscado fica
     * desconhecido). Nunca lança por falha (só repassa o cancelamento); null se nenhuma fatia trouxe limites.
     */
    suspend fun limites(route: Route, tipo: TipoDeRota, aoProgresso: (LimitesDaRota) -> Unit = {}): LimitesDaRota? {
        val cum = route.cumulativeM
        val intervalos = ArrayList<Intervalo>()
        for (f in fatiar(cum)) {
            val parte = try {
                val body = buildLimitesRequest(route.shape.subList(f.first, f.last + 1), tipo)
                parseLimites(http.postJson("$baseUrl/trace_attributes", body), f.first, f.last, cum)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            if (parte.isNotEmpty()) {
                intervalos += parte
                aoProgresso(LimitesDaRota(intervalos.toList()))
            }
        }
        return if (intervalos.isNotEmpty()) LimitesDaRota(intervalos.toList()) else null
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** Máximo de pontos da geometria por pedido de limites. */
        const val PONTOS_POR_FATIA = 1000

        /** Máximo de distância por pedido (o servidor público recusa traços acima de 200 km). */
        const val METROS_POR_FATIA = 100_000.0

        /**
         * Faixas de índices (inclusivas) que cobrem a rota de distâncias acumuladas [cum]; cada uma começa no último
         * índice da anterior, tem no máximo [maxPontos] pontos e [maxM] metros (exceto um único segmento mais longo).
         */
        fun fatiar(cum: DoubleArray, maxPontos: Int = PONTOS_POR_FATIA, maxM: Double = METROS_POR_FATIA): List<IntRange> {
            val total = cum.size
            if (total < 2) return emptyList()
            val out = ArrayList<IntRange>()
            var ini = 0
            while (ini < total - 1) {
                var fim = ini + 1
                while (fim + 1 < total && fim + 1 - ini < maxPontos && cum[fim + 1] - cum[ini] <= maxM) fim++
                out += ini..fim
                ini = fim
            }
            return out
        }

        /** Limite estimado (km/h) pela classe da via do Valhalla; classe desconhecida ou ausente = sem estimativa. */
        fun limiteEstimadoDaClasse(roadClass: String?): Int? = when (roadClass) {
            "motorway" -> 100
            "trunk" -> 80
            "primary", "secondary" -> 60
            "tertiary", "unclassified" -> 40
            "residential", "service_other" -> 30
            else -> null
        }

        fun buildLimitesRequest(pontos: List<LatLon>, tipo: TipoDeRota): String {
            val costing = if (tipo == TipoDeRota.CARRO) "auto" else "motorcycle"
            return """{"encoded_polyline":"${Polyline.encode(pontos, 6).replace("\\", "\\\\")}","costing":"$costing",""" +
                """"shape_match":"edge_walk","filters":{"attributes":["edge.speed_limit","edge.length","edge.road_class"],"action":"include"}}"""
        }

        /**
         * Lê a resposta do `/trace_attributes` da fatia que vai do ponto [ini] ao [fim] da rota. Os índices de forma das
         * arestas não são usados (referem-se à forma montada pelo servidor): cada aresta é posicionada acumulando o
         * `edge.length` (km) desde cum[ini], normalizado para a distância da fatia. Aresta sem comprimento válido, soma
         * que diverge mais de 15% da distância da fatia ou fatia sem distância: devolve vazio (desconhecida).
         * speed_limit ausente/0 = null.
         */
        fun parseLimites(texto: String, ini: Int, fim: Int, cum: DoubleArray): List<Intervalo> {
            val edges = json.parseToJsonElement(texto).jsonObject["edges"] as? JsonArray ?: return emptyList()
            if (edges.isEmpty() || ini < 0 || fim >= cum.size || fim <= ini) return emptyList()
            val dist = cum[fim] - cum[ini]
            if (!(dist > 0.0)) return emptyList()
            val comp = DoubleArray(edges.size)
            val kmh = arrayOfNulls<Int>(edges.size)
            val est = arrayOfNulls<Int>(edges.size)
            var soma = 0.0
            edges.forEachIndexed { i, el ->
                val e = el as? JsonObject ?: return emptyList()
                val l = e["length"]?.jsonPrimitive?.doubleOrNull?.times(1000.0) ?: return emptyList()
                if (l.isNaN() || l.isInfinite() || l < 0.0) return emptyList()
                comp[i] = l
                soma += l
                kmh[i] = e["speed_limit"]?.jsonPrimitive?.doubleOrNull?.toInt()?.takeIf { it > 0 }
                if (kmh[i] == null) est[i] = limiteEstimadoDaClasse((e["road_class"] as? JsonPrimitive)?.contentOrNull)
            }
            if (!(soma > 0.0) || Math.abs(soma - dist) / dist > 0.15) return emptyList()
            val escala = dist / soma
            val out = ArrayList<Intervalo>()
            var acc = 0.0
            for (i in comp.indices) {
                val de = cum[ini] + acc * escala
                acc += comp[i]
                val ate = if (i == comp.lastIndex) cum[fim] else minOf(cum[ini] + acc * escala, cum[fim])
                if (ate > de) out += Intervalo(de, ate, kmh[i], est[i])
            }
            return out
        }

        fun buildRequest(from: LatLon, to: LatLon, profile: RouteProfile, alternates: Int = 0, via: List<LatLon> = emptyList(), tipo: TipoDeRota = TipoDeRota.MOTO): String {
            val stops = listOf(from) + via + to
            val locations = stops.joinToString(",") { """{"lat":${it.lat},"lon":${it.lon},"type":"break"}""" }
            val (costing, opts) = when (tipo) {
                TipoDeRota.MOTO -> "motorcycle" to when (RouteProfile.valido(profile, tipo)) {
                    RouteProfile.CURVES -> """"use_highways":0.0,"use_tolls":0.0,"use_trails":0.0"""
                    RouteProfile.NO_TOLLS -> """"use_highways":1.0,"use_tolls":0.0"""
                    RouteProfile.NO_DIRT -> """"use_highways":1.0,"use_tolls":0.5,"use_trails":0.0,"exclude_unpaved":true"""
                    else -> """"use_highways":1.0,"use_tolls":0.5"""
                }
                // `auto` aceita use_highways, use_tolls e use_ferry; sem use_trails (só moto/bicicleta).
                TipoDeRota.CARRO -> "auto" to when (RouteProfile.valido(profile, tipo)) {
                    RouteProfile.NO_TOLLS -> """"use_highways":1.0,"use_tolls":0.0,"use_ferry":0.5"""
                    RouteProfile.NO_FERRY -> """"use_highways":1.0,"use_tolls":0.5,"use_ferry":0.0"""
                    else -> """"use_highways":1.0,"use_tolls":0.5,"use_ferry":0.5"""
                }
            }
            return """{"locations":[$locations],""" +
                """"costing":"$costing","costing_options":{"$costing":{$opts}},""" +
                """"directions_options":{"language":"pt-BR","units":"kilometers"},"alternates":$alternates}"""
        }

        fun parse(text: String, profile: RouteProfile): List<Route> {
            val root = json.parseToJsonElement(text).jsonObject
            val routes = mutableListOf<Route>()
            root["trip"]?.let { routes += parseTrip(it.jsonObject, profile) }
            (root["alternates"] as? JsonArray)?.forEach { alt ->
                alt.jsonObject["trip"]?.let { routes += parseTrip(it.jsonObject, profile) }
            }
            return routes
        }

        private fun parseTrip(trip: JsonObject, profile: RouteProfile): Route {
            // Com paradas intermediárias há uma "leg" por trecho: junta tudo numa geometria só (o primeiro ponto de
            // cada trecho repete o último do anterior) e desloca os índices das manobras.
            val shape = ArrayList<LatLon>()
            val maneuvers = ArrayList<Maneuver>()
            trip["legs"]!!.jsonArray.forEachIndexed { i, legEl ->
                val leg = legEl.jsonObject
                val pts = Polyline.decode(leg["shape"]!!.jsonPrimitive.content, 6)
                val offset = if (i == 0) 0 else shape.size - 1
                shape += if (i == 0) pts else pts.drop(1)
                leg["maneuvers"]!!.jsonArray.forEach { m ->
                    val mm = m.jsonObject.toManeuver()
                    maneuvers += mm.copy(beginShapeIndex = mm.beginShapeIndex + offset, endShapeIndex = mm.endShapeIndex + offset)
                }
            }
            val summary = trip["summary"]!!.jsonObject
            return Route(
                shape = shape,
                maneuvers = maneuvers,
                distanceM = summary["length"]!!.jsonPrimitive.double * 1000.0,
                durationS = summary["time"]!!.jsonPrimitive.double,
                hasToll = summary["has_toll"]?.jsonPrimitive?.boolean ?: false,
                hasHighway = summary["has_highway"]?.jsonPrimitive?.boolean ?: false,
                profile = profile,
            )
        }

        private fun JsonObject.toManeuver() = Maneuver(
            type = get("type")!!.jsonPrimitive.int,
            instruction = get("instruction")?.jsonPrimitive?.content.orEmpty(),
            verbalPre = get("verbal_pre_transition_instruction")?.jsonPrimitive?.content,
            streetName = (get("street_names") as? JsonArray)?.firstOrNull()?.jsonPrimitive?.content,
            lengthM = get("length")?.jsonPrimitive?.double?.times(1000.0) ?: 0.0,
            timeS = get("time")?.jsonPrimitive?.double ?: 0.0,
            beginShapeIndex = get("begin_shape_index")!!.jsonPrimitive.int,
            endShapeIndex = get("end_shape_index")!!.jsonPrimitive.int,
            roundaboutExit = get("roundabout_exit_count")?.jsonPrimitive?.int,
        )
    }
}
