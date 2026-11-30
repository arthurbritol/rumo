package app.hunter.nav.lugares

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private val CUISINE_CARA = setOf("steak_house", "sushi", "japanese", "french", "italian_fine")
private val HISTORIC_OK = setOf("castle", "monument", "ruins", "fort", "archaeological_site", "church", "building")
private val PASSEIO_BARATO = setOf("viewpoint", "picnic_site", "attraction", "artwork")
private val PASSEIO_MEDIO = setOf("museum", "gallery", "aquarium")
private val LEISURE_BARATO = setOf("park", "garden", "nature_reserve", "beach_resort")

private fun precoAlto(tags: Map<String, String>): Boolean {
    val pr = (tags["price_range"] ?: tags["charge"])?.trim().orEmpty()
    return pr == "$$$" || pr == "$$$$" || pr.equals("expensive", true) || pr.equals("high", true)
}

/** Tags do OSM -> (tipo, faixa). Nulo quando não interessa ou não tem `name`. */
fun classificar(tags: Map<String, String>): Pair<TipoLugar, FaixaPreco>? {
    if (tags["name"].isNullOrBlank()) return null
    val amenity = tags["amenity"]?.trim()
    val tourism = tags["tourism"]?.trim()
    val leisure = tags["leisure"]?.trim()
    val historic = tags["historic"]?.trim()
    val natural = tags["natural"]?.trim()
    val semTaxa = tags["fee"]?.trim()?.lowercase() == "no"
    return when {
        amenity == "fast_food" || amenity == "ice_cream" || amenity == "food_court" -> TipoLugar.COMIDA to FaixaPreco.BARATO
        amenity == "cafe" -> TipoLugar.COMIDA to FaixaPreco.BARATO
        amenity == "restaurant" -> {
            val cozinhas = tags["cuisine"]?.split(';')?.map { it.trim() }.orEmpty()
            val caro = cozinhas.any { it in CUISINE_CARA } || precoAlto(tags)
            TipoLugar.COMIDA to if (caro) FaixaPreco.CARO else FaixaPreco.MEDIO
        }
        amenity == "biergarten" -> TipoLugar.BEBIDA to FaixaPreco.MEDIO
        amenity == "bar" || amenity == "pub" -> TipoLugar.BEBIDA to FaixaPreco.MEDIO
        tourism == "theme_park" || tourism == "zoo" -> TipoLugar.PASSEIO to FaixaPreco.CARO
        tourism in PASSEIO_BARATO -> TipoLugar.PASSEIO to FaixaPreco.BARATO
        tourism in PASSEIO_MEDIO -> TipoLugar.PASSEIO to if (semTaxa) FaixaPreco.BARATO else FaixaPreco.MEDIO
        natural == "waterfall" || natural == "peak" -> TipoLugar.PASSEIO to FaixaPreco.BARATO
        leisure in LEISURE_BARATO -> TipoLugar.PASSEIO to FaixaPreco.BARATO
        historic in HISTORIC_OK -> TipoLugar.PASSEIO to if (semTaxa) FaixaPreco.BARATO else FaixaPreco.MEDIO
        else -> null
    }
}

/** Menor orçamento do grupo: R$ 120 -> só $; R$ 300 -> até $$; acima, tudo. */
fun faixasAceitas(menorOrcamento: Double): Set<FaixaPreco> = when {
    menorOrcamento < 120.0 -> setOf(FaixaPreco.BARATO)
    menorOrcamento < 300.0 -> setOf(FaixaPreco.BARATO, FaixaPreco.MEDIO)
    else -> FaixaPreco.values().toSet()
}

fun menorOrcamento(orcamentos: List<Double?>): Double? = orcamentos.filterNotNull().filter { it > 0.0 }.minOrNull()

/** Distância em linha reta (km) entre dois pontos. */
fun distanciaKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6371.0088
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * r * atan2(sqrt(a), sqrt(1 - a))
}

fun filtrarOrdenar(
    lugares: List<Lugar>,
    centroLat: Double,
    centroLon: Double,
    raioKm: Double,
    aceitas: Set<FaixaPreco>,
    tipo: TipoLugar?,
    limite: Int = 40,
): List<LugarComDistancia> = lugares.asSequence()
    .filter { it.faixa in aceitas && (tipo == null || it.tipo == tipo) }
    .map { LugarComDistancia(it, distanciaKm(centroLat, centroLon, it.lat, it.lon)) }
    .filter { it.distanciaKm <= raioKm }
    .sortedBy { it.distanciaKm }
    .take(limite)
    .toList()
