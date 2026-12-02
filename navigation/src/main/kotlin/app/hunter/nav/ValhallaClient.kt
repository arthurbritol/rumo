package app.hunter.nav

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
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
     * [PONTOS_POR_FATIA] pontos, cada uma repetindo o último ponto da anterior). Fatia que falha (rede, servidor, forma
     * que não casa com o grafo) fica desconhecida sem afetar as outras. Nunca lança por falha (só repassa o
     * cancelamento); null se nenhuma fatia respondeu.
     */
    suspend fun limites(route: Route, tipo: TipoDeRota): LimitesDaRota? {
        val cum = route.cumulativeM
        val fatias = fatiar(route.shape.size)
        val intervalos = ArrayList<Intervalo>()
        var algumaOk = false
        for (f in fatias) {
            val parte = try {
                val body = buildLimitesRequest(route.shape.subList(f.first, f.last + 1), tipo)
                parseLimites(http.postJson("$baseUrl/trace_attributes", body), f.first, cum).also { algumaOk = true }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                listOf(Intervalo(cum[f.first], cum[f.last], null))
            }
            intervalos += parte
        }
        return if (algumaOk) LimitesDaRota(intervalos) else null
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** Máximo de pontos da geometria por pedido de limites. */
        const val PONTOS_POR_FATIA = 1000

        /** Faixas de índices (inclusivas) que cobrem [total] pontos; cada uma começa no último índice da anterior. */
        fun fatiar(total: Int, max: Int = PONTOS_POR_FATIA): List<IntRange> {
            if (total < 2) return emptyList()
            val out = ArrayList<IntRange>()
            var ini = 0
            while (ini < total - 1) {
                val fim = minOf(ini + max - 1, total - 1)
                out += ini..fim
                ini = fim
            }
            return out
        }

        fun buildLimitesRequest(pontos: List<LatLon>, tipo: TipoDeRota): String {
            val costing = if (tipo == TipoDeRota.CARRO) "auto" else "motorcycle"
            return """{"encoded_polyline":"${Polyline.encode(pontos, 6).replace("\\", "\\\\")}","costing":"$costing",""" +
                """"shape_match":"edge_walk","filters":{"attributes":["edge.speed_limit","edge.begin_shape_index","edge.end_shape_index"],"action":"include"}}"""
        }

        /**
         * Lê a resposta do `/trace_attributes` de uma fatia que começa no ponto [offsetIndice] da rota: os índices das
         * arestas são da fatia, então são deslocados e convertidos em metros por [cum]. speed_limit ausente/0 = null.
         */
        fun parseLimites(texto: String, offsetIndice: Int, cum: DoubleArray): List<Intervalo> {
            val edges = json.parseToJsonElement(texto).jsonObject["edges"] as? JsonArray ?: return emptyList()
            val out = ArrayList<Intervalo>()
            for (el in edges) {
                val e = el as? JsonObject ?: continue
                val ini = (e["begin_shape_index"]?.jsonPrimitive?.intOrNull ?: continue) + offsetIndice
                val fim = (e["end_shape_index"]?.jsonPrimitive?.intOrNull ?: continue) + offsetIndice
                if (ini < 0 || fim >= cum.size || fim <= ini) continue
                val kmh = e["speed_limit"]?.jsonPrimitive?.doubleOrNull?.toInt()?.takeIf { it > 0 }
                out += Intervalo(cum[ini], cum[fim], kmh)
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
