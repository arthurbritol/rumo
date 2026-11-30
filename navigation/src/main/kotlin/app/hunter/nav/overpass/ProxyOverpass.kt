package app.hunter.nav.overpass

import app.hunter.nav.Http
import app.hunter.nav.HttpFailure
import app.hunter.nav.lugares.Lugar
import app.hunter.nav.lugares.LugarSource
import app.hunter.nav.lugares.OverpassLugarSource
import app.hunter.nav.perigos.OverpassPerigoSource
import app.hunter.nav.perigos.PerigoPonto
import app.hunter.nav.perigos.PerigoSource
import app.hunter.nav.perigos.TileId
import kotlinx.coroutines.CancellationException

/**
 * Cliente do proxy do Overpass (Cloudflare Worker em workers/overpass-proxy): `GET {base}/v1/{perigos|lugares}/{ix}/{iy}`
 * devolve o JSON cru do Overpass do quadrado. Qualquer falha (exceto HTTP 404, quadrado fora da cobertura: só aquele quadrado usa os espelhos) põe o proxy de lado por [PAUSA_PROXY_MS] (5 min) e quem chamou
 * usa os servidores públicos. [base] vazia ou que não seja http(s) = proxy desligado (sempre `null`). O cabeçalho
 * `x-rumo-origem` é ignorado. Uma instância só para perigos e lugares: a pausa vale para os dois.
 */
class ProxyOverpass(
    base: String,
    private val http: Http,
    private val agora: () -> Long = System::currentTimeMillis,
) {
    private val raiz: String? = base.trim().trimEnd('/').takeIf { it.startsWith("http://") || it.startsWith("https://") }
    @Volatile private var deLadoAte = 0L

    /** Corpo JSON do quadrado, ou `null` se o proxy está desligado, de lado ou falhou agora (e então fica de lado). */
    suspend fun buscar(tipo: String, tile: TileId): String? {
        val r = raiz ?: return null
        if (agora() < deLadoAte) return null
        return try {
            http.get("$r/v1/$tipo/${tile.ix}/${tile.iy}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpFailure) {
            // 404 = quadrado fora do retângulo do Brasil (o Worker recusa): não é falha do proxy.
            if (e.code != 404) marcarFalha()
            null
        } catch (e: Exception) {
            marcarFalha()
            null
        }
    }

    /** O corpo veio mas não serve (JSON ruim, `remark`): põe o proxy de lado. */
    fun marcarFalha() {
        deLadoAte = agora() + PAUSA_PROXY_MS
    }

    companion object {
        const val PAUSA_PROXY_MS = 5 * 60_000L
    }
}

/** Perigos: tenta o [proxy]; se ele não responde ou responde algo inútil, [espelhos] (os servidores públicos) como hoje. */
class PerigoProxyOuEspelhos(private val proxy: ProxyOverpass, private val espelhos: PerigoSource) : PerigoSource {
    override suspend fun buscar(tile: TileId): List<PerigoPonto> {
        val corpo = proxy.buscar("perigos", tile)
        if (corpo != null) {
            try {
                return OverpassPerigoSource.parse(corpo)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                proxy.marcarFalha()
            }
        }
        return espelhos.buscar(tile)
    }
}

/** Lugares: mesmo esquema de [PerigoProxyOuEspelhos]. */
class LugarProxyOuEspelhos(private val proxy: ProxyOverpass, private val espelhos: LugarSource) : LugarSource {
    override suspend fun buscar(tile: TileId): List<Lugar> {
        val corpo = proxy.buscar("lugares", tile)
        if (corpo != null) {
            try {
                return OverpassLugarSource.parse(corpo)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                proxy.marcarFalha()
            }
        }
        return espelhos.buscar(tile)
    }
}
