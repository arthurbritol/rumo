package app.hunter.nav

/**
 * Trecho da rota (distância ao longo dela, em metros) com o limite de velocidade da via; null = desconhecido.
 * [estimadoKmh] é o limite estimado pela classe da via, só preenchido quando [limiteKmh] é null.
 */
data class Intervalo(val deM: Double, val ateM: Double, val limiteKmh: Int?, val estimadoKmh: Int? = null)

/** Limites de velocidade ao longo da rota, em ordem crescente de distância. */
class LimitesDaRota(val intervalos: List<Intervalo>) {
    /**
     * Limite (km/h) em [alongM]: o intervalo [deM, ateM) que contém o ponto (na divisa vale o trecho seguinte; o fim do
     * último trecho também vale). Antes do início, depois do fim, sem dados ou trecho desconhecido: null.
     */
    fun limiteEm(alongM: Double): Int? = intervaloEm(alongM)?.limiteKmh

    /** Limite estimado (pela classe da via) em [alongM]; null se o trecho tem limite real, nada ou [alongM] fora da rota. */
    fun estimadoEm(alongM: Double): Int? = intervaloEm(alongM)?.let { if (it.limiteKmh == null) it.estimadoKmh else null }

    private fun intervaloEm(alongM: Double): Intervalo? {
        if (alongM.isNaN()) return null
        var lo = 0
        var hi = intervalos.size - 1
        var achado = -1
        while (lo <= hi) { // último intervalo com deM <= alongM
            val mid = (lo + hi) ushr 1
            if (intervalos[mid].deM <= alongM) { achado = mid; lo = mid + 1 } else hi = mid - 1
        }
        if (achado < 0) return null
        val iv = intervalos[achado]
        val dentro = alongM < iv.ateM || (achado == intervalos.size - 1 && alongM == iv.ateM)
        return if (dentro) iv else null
    }
}
