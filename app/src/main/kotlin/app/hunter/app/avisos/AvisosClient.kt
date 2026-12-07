package app.hunter.app.avisos

import app.hunter.nav.avisos.AvisoComunitario
import app.hunter.nav.avisos.TipoAviso
import app.hunter.nav.avisos.Voto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

sealed interface ResultadoLista {
    data class Novo(val avisos: List<AvisoComunitario>, val etag: String?) : ResultadoLista
    data object NaoMudou : ResultadoLista
    data object SemSessao : ResultadoLista
    data class Falha(val motivo: String) : ResultadoLista
}

sealed interface ResultadoEscrita {
    data class Ok(val aviso: AvisoComunitario?, val removido: Boolean, val existente: Boolean) : ResultadoEscrita
    data object Longe : ResultadoEscrita

    /** 429: cota do servidor; [segundos] vem do Retry-After, se veio. */
    data class Espera(val segundos: Long? = null) : ResultadoEscrita
    data object Suspenso : ResultadoEscrita
    data object SemSessao : ResultadoEscrita
    data class Falha(val motivo: String) : ResultadoEscrita
}

/** O que o [AvisosViewModel] usa do servidor (o [AvisosClient] em produção; um falso nos testes). */
interface AvisosApi {
    suspend fun listar(cell: String, etag: String? = null): ResultadoLista
    /** [rumo] (0..359) só quando a pessoa anda; null omite o campo (servidor antigo ignora o que não conhece). */
    suspend fun criar(tipo: TipoAviso, lat: Double, lon: Double, rumo: Int? = null): ResultadoEscrita
    suspend fun votar(id: String, voto: Voto, lat: Double, lon: Double): ResultadoEscrita
}

/**
 * Cliente HTTP dos avisos da comunidade (Worker do Rolê por perto, rotas `/avisos`). Token do Firebase como no
 * `NearbyClient`: `tokenProvider(forceRefresh)`; em 401 renova uma vez. Nunca lança por falha de rede.
 * O ETag do servidor é por pessoa: [listar] manda `If-None-Match` com o [etag] da última lista, se passado.
 */
class AvisosClient(
    baseUrl: String,
    private val tokenProvider: suspend (forceRefresh: Boolean) -> String?,
    private val http: OkHttpClient = defaultHttp,
) : AvisosApi {
    private val base = baseUrl.trim().trimEnd('/')

    override suspend fun listar(cell: String, etag: String?): ResultadoLista {
        val r = chamar { token ->
            val url = try {
                "$base/avisos".toHttpUrl().newBuilder().addQueryParameter("cell", cell).build()
            } catch (e: IllegalArgumentException) {
                return@chamar null
            }
            Request.Builder().url(url).get().header("Authorization", "Bearer $token")
                .apply { if (!etag.isNullOrBlank()) header("If-None-Match", etag) }.build()
        }
        return when (r) {
            is Bruto.SemSessao -> ResultadoLista.SemSessao
            is Bruto.Rede -> ResultadoLista.Falha(r.motivo)
            is Bruto.Resp -> when (r.code) {
                304 -> ResultadoLista.NaoMudou
                200 -> {
                    val avisos = parseLista(r.corpo)
                    if (avisos == null) ResultadoLista.Falha("resposta_invalida") else ResultadoLista.Novo(avisos, r.etag)
                }
                503 -> ResultadoLista.Falha("indisponivel_temporario")
                else -> ResultadoLista.Falha("http_${r.code}")
            }
        }
    }

    override suspend fun criar(tipo: TipoAviso, lat: Double, lon: Double, rumo: Int?): ResultadoEscrita {
        val corpo = buildJsonObject {
            put("tipo", tipo.id); put("lat", lat); put("lon", lon)
            if (rumo != null) put("rumo", rumo)
        }.toString()
        return escrever("$base/avisos", corpo)
    }

    override suspend fun votar(id: String, voto: Voto, lat: Double, lon: Double): ResultadoEscrita {
        val corpo = buildJsonObject {
            put("voto", if (voto == Voto.SIM) "sim" else "nao"); put("lat", lat); put("lon", lon)
        }.toString()
        val url = try {
            "$base/avisos".toHttpUrl().newBuilder().addPathSegment(id).addPathSegment("voto").build().toString()
        } catch (e: IllegalArgumentException) {
            return ResultadoEscrita.Falha("url_invalida")
        }
        return escrever(url, corpo)
    }

    private suspend fun escrever(url: String, corpo: String): ResultadoEscrita {
        val r = chamar { token ->
            try {
                Request.Builder().url(url).post(corpo.toRequestBody(JSON_MEDIA)).header("Authorization", "Bearer $token").build()
            } catch (e: IllegalArgumentException) {
                null
            }
        }
        return when (r) {
            is Bruto.SemSessao -> ResultadoEscrita.SemSessao
            is Bruto.Rede -> ResultadoEscrita.Falha(r.motivo)
            is Bruto.Resp -> when (r.code) {
                200, 201 -> okDaEscrita(r.corpo)
                403 -> ResultadoEscrita.Suspenso
                422 -> ResultadoEscrita.Longe
                429 -> ResultadoEscrita.Espera(r.retryAfter)
                503 -> ResultadoEscrita.Falha("indisponivel_temporario")
                else -> ResultadoEscrita.Falha("http_${r.code}")
            }
        }
    }

    private fun okDaEscrita(corpo: String): ResultadoEscrita {
        val o = parseObjeto(corpo) ?: return ResultadoEscrita.Falha("resposta_invalida")
        if ((o["removido"] as? JsonPrimitive)?.booleanOrNull == true) return ResultadoEscrita.Ok(null, removido = true, existente = false)
        val aviso = (o["aviso"] as? JsonObject)?.let(::parseAviso) ?: return ResultadoEscrita.Falha("resposta_invalida")
        return ResultadoEscrita.Ok(aviso, removido = false, existente = (o["existente"] as? JsonPrimitive)?.booleanOrNull == true)
    }

    private sealed interface Bruto {
        data object SemSessao : Bruto
        data class Rede(val motivo: String) : Bruto
        data class Resp(val code: Int, val corpo: String, val etag: String?, val retryAfter: Long?) : Bruto
    }

    /** Token, requisição e, se vier 401, uma renovação do token. [montar] devolve null se não der para montar a requisição. */
    private suspend fun chamar(montar: (String) -> Request?): Bruto {
        var forcar = false
        repeat(2) {
            val token = try {
                tokenProvider(forcar)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } ?: return Bruto.SemSessao
            val req = montar(token) ?: return Bruto.Rede("url_invalida")
            val r = executar(req)
            if (r is Bruto.Resp && r.code == 401) {
                forcar = true
                return@repeat
            }
            return r
        }
        return Bruto.SemSessao
    }

    private suspend fun executar(req: Request): Bruto = withContext(Dispatchers.IO) {
        try {
            http.newCall(req).execute().use { resp: Response ->
                Bruto.Resp(
                    code = resp.code,
                    corpo = if (resp.code == 304) "" else resp.body.string(),
                    etag = resp.header("ETag"),
                    retryAfter = resp.header("Retry-After")?.trim()?.toLongOrNull(),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Bruto.Rede("sem_rede")
        }
    }

    private fun parseObjeto(texto: String): JsonObject? = try {
        Json.parseToJsonElement(texto) as? JsonObject
    } catch (e: Exception) {
        null
    }

    private fun parseLista(texto: String): List<AvisoComunitario>? {
        val arr = parseObjeto(texto)?.get("avisos") as? JsonArray ?: return null
        return arr.mapNotNull { (it as? JsonObject)?.let(::parseAviso) }
    }

    private fun parseAviso(o: JsonObject): AvisoComunitario? {
        fun p(k: String): JsonPrimitive? = o[k] as? JsonPrimitive
        val id = p("id")?.contentOrNull ?: return null
        val tipo = TipoAviso.fromId(p("tipo")?.contentOrNull) ?: return null
        val lat = p("lat")?.doubleOrNull ?: return null
        val lon = p("lon")?.doubleOrNull ?: return null
        val criado = p("criadoEm")?.longOrNull ?: return null
        val confirmado = p("confirmadoEm")?.longOrNull ?: return null
        val meu = when (p("meuVoto")?.contentOrNull) {
            "sim" -> Voto.SIM
            "nao" -> Voto.NAO
            else -> null
        }
        // `rumo` é opcional (servidor antigo não manda): ausente, null ou fora de 0..359 vira null.
        val rumo = p("rumo")?.intOrNull?.takeIf { it in 0..359 }
        return AvisoComunitario(id, tipo, lat, lon, criado, confirmado, p("sim")?.intOrNull ?: 0, p("nao")?.intOrNull ?: 0, meu, rumo)
    }

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val defaultHttp: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
