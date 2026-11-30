package app.hunter.nav.lugares

import app.hunter.nav.perigos.TileId
import app.hunter.nav.perigos.VALIDADE_CACHE_MS
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Conteúdo de um quadrado em cache. Quadrado sem lugares também é guardado (lista vazia). */
data class LugarQuadrado(val buscadoEm: Long, val lugares: List<Lugar>) {
    fun valido(agora: Long) = agora - buscadoEm in -VALIDADE_CACHE_MS..VALIDADE_CACHE_MS
}

/** Onde os quadrados ficam guardados. Trocável nos testes. */
interface LugarCacheStore {
    fun ler(tile: TileId): LugarQuadrado?
    fun gravar(tile: TileId, q: LugarQuadrado)
}

@Serializable
private class ArquivoLugares(
    @SerialName("v") val versao: Int,
    @SerialName("em") val buscadoEm: Long,
    @SerialName("l") val itens: List<ItemLugar>,
)

@Serializable
private class ItemLugar(
    val id: String,
    @SerialName("n") val nome: String,
    val lat: Double,
    val lon: Double,
    @SerialName("t") val tipo: String,
    @SerialName("f") val faixa: String,
    @SerialName("h") val horario: String? = null,
)

/**
 * Um arquivo JSON por quadrado em [raiz] (`lugares-v1/{ix}_{iy}.json`), com versão no conteúdo. Escrita atômica;
 * arquivo corrompido ou de outra versão conta como ausente. Sem Room: é só cache descartável.
 */
class ArquivoLugarCache(raiz: File) : LugarCacheStore {
    private val dir = File(raiz, "lugares-v$VERSAO")
    private val json = Json { ignoreUnknownKeys = true }

    private fun arquivo(t: TileId) = File(dir, "${t.ix}_${t.iy}.json")

    override fun ler(tile: TileId): LugarQuadrado? {
        val f = arquivo(tile)
        if (!f.isFile) return null
        return try {
            val a = json.decodeFromString(ArquivoLugares.serializer(), f.readText())
            if (a.versao != VERSAO) return null
            LugarQuadrado(a.buscadoEm, a.itens.mapNotNull { i ->
                val tipo = runCatching { TipoLugar.valueOf(i.tipo) }.getOrNull() ?: return@mapNotNull null
                val faixa = runCatching { FaixaPreco.valueOf(i.faixa) }.getOrNull() ?: return@mapNotNull null
                Lugar(i.id, i.nome, i.lat, i.lon, tipo, faixa, i.horario)
            })
        } catch (e: Exception) {
            null
        }
    }

    override fun gravar(tile: TileId, q: LugarQuadrado) {
        try {
            dir.mkdirs()
            val a = ArquivoLugares(VERSAO, q.buscadoEm, q.lugares.map { ItemLugar(it.id, it.nome, it.lat, it.lon, it.tipo.name, it.faixa.name, it.horario) })
            val tmp = File(dir, "${tile.ix}_${tile.iy}.tmp")
            tmp.writeText(json.encodeToString(ArquivoLugares.serializer(), a))
            val alvo = arquivo(tile)
            try {
                java.nio.file.Files.move(tmp.toPath(), alvo.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
                java.nio.file.Files.move(tmp.toPath(), alvo.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: Exception) {
            // cache é só otimização
        }
    }

    companion object { const val VERSAO = 1 }
}
