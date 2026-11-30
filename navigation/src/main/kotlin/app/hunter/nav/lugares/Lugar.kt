package app.hunter.nav.lugares

enum class TipoLugar { COMIDA, BEBIDA, PASSEIO }

enum class FaixaPreco(val rotulo: String) { BARATO("$"), MEDIO("$$"), CARO("$$$") }

data class Lugar(
    val id: String,
    val nome: String,
    val lat: Double,
    val lon: Double,
    val tipo: TipoLugar,
    val faixa: FaixaPreco,
    val horario: String?,
)

data class LugarComDistancia(val lugar: Lugar, val distanciaKm: Double)
