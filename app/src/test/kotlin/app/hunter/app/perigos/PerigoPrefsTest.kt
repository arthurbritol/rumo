package app.hunter.app.perigos

import android.content.SharedPreferences
import app.hunter.nav.perigos.CategoriaPerigo
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals

class PerigoPrefsTest {
    private fun memoryPrefs(): SharedPreferences {
        val data = HashMap<String, Boolean>()
        val editorType = SharedPreferences.Editor::class.java
        return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, m, args ->
            when (m.name) {
                "getBoolean" -> data[args[0] as String] ?: (args[1] as Boolean)
                "edit" -> Proxy.newProxyInstance(javaClass.classLoader, arrayOf(editorType)) { editor, em, eargs ->
                    if (em.name == "putBoolean") data[eargs[0] as String] = eargs[1] as Boolean
                    if (em.returnType == editorType) editor else if (em.returnType == Boolean::class.java) true else null
                }
                else -> error("método não usado: ${m.name}")
            }
        } as SharedPreferences
    }

    @Test
    fun `padrao e tudo ligado menos pontos de atencao`() {
        assertEquals(CategoriaPerigo.values().toSet() - CategoriaPerigo.ATENCAO, PerigoPrefs.ler(memoryPrefs()))
    }

    @Test
    fun `cada interruptor e independente e persiste`() {
        val p = memoryPrefs()
        val c = CategoriaPerigo.COMUNIDADE
        PerigoPrefs.gravar(p, CategoriaPerigo.LOMBADAS, false)
        assertEquals(setOf(CategoriaPerigo.RADARES, CategoriaPerigo.TRAVESSIAS, c), PerigoPrefs.ler(p))
        PerigoPrefs.gravar(p, CategoriaPerigo.ATENCAO, true)
        assertEquals(setOf(CategoriaPerigo.RADARES, CategoriaPerigo.TRAVESSIAS, CategoriaPerigo.ATENCAO, c), PerigoPrefs.ler(p))
        PerigoPrefs.gravar(p, CategoriaPerigo.ATENCAO, false)
        PerigoPrefs.gravar(p, CategoriaPerigo.RADARES, false)
        assertEquals(setOf(CategoriaPerigo.TRAVESSIAS, c), PerigoPrefs.ler(p))
        PerigoPrefs.gravar(p, CategoriaPerigo.LOMBADAS, true)
        assertEquals(setOf(CategoriaPerigo.LOMBADAS, CategoriaPerigo.TRAVESSIAS, c), PerigoPrefs.ler(p))
    }

    @Test
    fun `avisos da comunidade ligados por padrao e com interruptor proprio`() {
        val p = memoryPrefs()
        assertEquals(true, CategoriaPerigo.COMUNIDADE in PerigoPrefs.ler(p))
        assertEquals("perigo_comunidade", PerigoPrefs.chave(CategoriaPerigo.COMUNIDADE))
        PerigoPrefs.gravar(p, CategoriaPerigo.COMUNIDADE, false)
        assertEquals(CategoriaPerigo.values().toSet() - CategoriaPerigo.ATENCAO - CategoriaPerigo.COMUNIDADE, PerigoPrefs.ler(p))
        PerigoPrefs.gravar(p, CategoriaPerigo.COMUNIDADE, true)
        assertEquals(true, CategoriaPerigo.COMUNIDADE in PerigoPrefs.ler(p))
    }

    @Test
    fun `alternar liga e desliga sem tocar nas outras`() {
        val todas = CategoriaPerigo.values().toSet()
        assertEquals(todas - CategoriaPerigo.RADARES, PerigoPrefs.alternar(todas, CategoriaPerigo.RADARES, false))
        assertEquals(todas, PerigoPrefs.alternar(todas - CategoriaPerigo.RADARES, CategoriaPerigo.RADARES, true))
    }

    @Test
    fun `preferencias do Pardal tem padrao true e persistem`() {
        val p = memoryPrefs()
        assertEquals(true, PerigoPrefs.pardalAtivo(p))
        assertEquals(true, PerigoPrefs.pardalSoWifi(p))
        PerigoPrefs.gravarPardalAtivo(p, false)
        PerigoPrefs.gravarPardalSoWifi(p, false)
        assertEquals(false, PerigoPrefs.pardalAtivo(p))
        assertEquals(false, PerigoPrefs.pardalSoWifi(p))
    }
}
