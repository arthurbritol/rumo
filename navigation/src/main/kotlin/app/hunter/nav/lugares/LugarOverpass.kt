package app.hunter.nav.lugares

import app.hunter.nav.Http
import app.hunter.nav.HttpFailure
import app.hunter.nav.perigos.OverpassPerigoSource
import app.hunter.nav.perigos.OverpassRemark
import app.hunter.nav.perigos.TileId
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.util.Locale

/** De onde vêm os lugares de um quadrado. Trocável nos testes. */
interface LugarSource {
    suspend fun buscar(tile: TileId): List<Lugar>
}

/**
 * Consulta o Overpass (OpenStreetMap) por quadrado, mesmo esquema de espelhos dos perigos: um espelho que falhou fica de lado
 * por [OverpassPerigoSource.PAUSA_ESPELHO_MS]; se todos estão de lado, tenta todos. Só manda o retângulo arredondado do quadrado.
 */
class OverpassLugarSource(
    private val http: Http,
    private val espelhos: List<String> = OverpassPerigoSource.ESPELHOS,
    private val agora: () -> Long = System::currentTimeMillis,
) : LugarSource {
    private val falhouAte = HashMap<String, Long>()

    override suspend fun buscar(tile: TileId): List<Lugar> {
        val query = consulta(tile)
        val t = agora()
        val bons = synchronized(falhouAte) { espelhos.filter { (falhouAte[it] ?: 0L) <= t } }
        val ordem = bons.ifEmpty { espelhos }
        var ultimo: Exception? = null
        var espera: Long? = null
        for (base in ordem) {
            try {
                val lista = parse(http.get("$base?data=${URLEncoder.encode(query, "UTF-8")}"))
                synchronized(falhouAte) { falhouAte.remove(base) }
                return lista
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ultimo = e
                synchronized(falhouAte) { falhouAte[base] = agora() + OverpassPerigoSource.PAUSA_ESPELHO_MS }
                (e as? HttpFailure)?.retryAfterMs?.let { espera = maxOf(espera ?: 0L, it) }
            }
        }
        val e = ultimo ?: IllegalStateException("sem espelho do Overpass")
        throw if (espera != null && e !is HttpFailure) HttpFailure(0, e.message.orEmpty(), espera) else e
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** Consulta OverpassQL de um quadrado (sul,oeste,norte,leste, com 4 casas). Só o que tem `name`. */
        fun consulta(t: TileId): String {
            val bbox = String.format(Locale.ROOT, "%.4f,%.4f,%.4f,%.4f", t.sul, t.oeste, t.norte, t.leste)
            return "[out:json][timeout:25];(" +
                "nwr[\"name\"][\"amenity\"~\"^(restaurant|cafe|fast_food|bar|pub|ice_cream|food_court|biergarten)\$\"]($bbox);" +
                "nwr[\"name\"][\"tourism\"~\"^(viewpoint|picnic_site|attraction|artwork|museum|gallery|zoo|aquarium|theme_park)\$\"]($bbox);" +
                "nwr[\"name\"][\"leisure\"~\"^(park|garden|nature_reserve|beach_resort)\$\"]($bbox);" +
                "nwr[\"name\"][\"natural\"~\"^(waterfall|peak)\$\"]($bbox);" +
                "nwr[\"name\"][\"historic\"~\"^(castle|monument|ruins|fort|archaeological_site|church|building)\$\"]($bbox);" +
                ");out center tags;"
        }

        /** Resposta do Overpass -> lugares. Lança [OverpassRemark] se veio `remark`; ignora sem coordenada, sem `name` ou sem interesse. */
        fun parse(texto: String): List<Lugar> {
            val raiz = json.parseToJsonElement(texto).jsonObject
            raiz["remark"]?.let { throw OverpassRemark(it.jsonPrimitive.contentOrNull ?: "remark") }
            val elementos = raiz["elements"] as? JsonArray ?: return emptyList()
            val out = ArrayList<Lugar>()
            for (e in elementos) {
                val o = e as? JsonObject ?: continue
                val center = o["center"] as? JsonObject
                val lat = (o["lat"] ?: center?.get("lat"))?.jsonPrimitive?.doubleOrNull ?: continue
                val lon = (o["lon"] ?: center?.get("lon"))?.jsonPrimitive?.doubleOrNull ?: continue
                val tags = (o["tags"] as? JsonObject)?.mapValues { it.value.jsonPrimitive.contentOrNull.orEmpty() } ?: continue
                if (tags["name"].isNullOrBlank()) continue
                val (tipo, faixa) = classificar(tags) ?: continue
                val tipoOsm = o["type"]?.jsonPrimitive?.contentOrNull ?: continue
                val idOsm = o["id"]?.jsonPrimitive?.contentOrNull ?: continue
                out += Lugar("$tipoOsm/$idOsm", tags.getValue("name").trim(), lat, lon, tipo, faixa, tags["opening_hours"]?.takeIf { it.isNotBlank() })
            }
            return out
        }
    }
}
