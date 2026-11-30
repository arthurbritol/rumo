package app.hunter.nav.lugares

import app.hunter.nav.perigos.TileId
import app.hunter.nav.perigos.VALIDADE_CACHE_MS
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LugarCacheTest {
    private fun tmp(): File = java.nio.file.Files.createTempDirectory("lugares").toFile()

    @Test fun `grava e le de volta`() {
        val dir = tmp()
        val t = TileId(1450, 819)
        val ls = listOf(
            Lugar("node/1", "Cantina", -8.04, -34.92, TipoLugar.COMIDA, FaixaPreco.MEDIO, "Mo-Su 11:00-23:00"),
            Lugar("way/2", "Parque", -8.05, -34.93, TipoLugar.PASSEIO, FaixaPreco.BARATO, null),
        )
        ArquivoLugarCache(dir).gravar(t, LugarQuadrado(1_000, ls))
        val lido = ArquivoLugarCache(dir).ler(t)!!
        assertEquals(1_000, lido.buscadoEm)
        assertEquals(ls, lido.lugares)
        assertTrue(File(dir, "lugares-v1/1450_819.json").isFile)
    }

    @Test fun `quadrado vazio tambem e guardado`() {
        val c = ArquivoLugarCache(tmp())
        c.gravar(TileId(1, 2), LugarQuadrado(5, emptyList()))
        assertEquals(emptyList(), c.ler(TileId(1, 2))!!.lugares)
        assertNull(c.ler(TileId(1, 3)))
    }

    @Test fun `corrompido ou de outra versao e ausente`() {
        val dir = tmp()
        val sub = File(dir, "lugares-v1").also { it.mkdirs() }
        File(sub, "1_1.json").writeText("{ não é json")
        File(sub, "2_2.json").writeText("""{"v":99,"em":1,"l":[]}""")
        val c = ArquivoLugarCache(dir)
        assertNull(c.ler(TileId(1, 1)))
        assertNull(c.ler(TileId(2, 2)))
    }

    @Test fun `validade de 30 dias`() {
        val q = LugarQuadrado(1_000, emptyList())
        assertTrue(q.valido(1_000 + VALIDADE_CACHE_MS))
        assertFalse(q.valido(1_001 + VALIDADE_CACHE_MS))
        assertTrue(q.valido(500))
        assertFalse(q.valido(1_000 - VALIDADE_CACHE_MS - 1))
    }
}
