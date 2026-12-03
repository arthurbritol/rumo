package app.hunter.app.nearby

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VisibilidadePrefsTest {
    @Test
    fun `padrao e nao aceitou e nao invisivel`() {
        val p = VisibilidadePrefs.emMemoria()
        assertFalse(p.aceitouExplicacao)
        assertFalse(p.invisivel)
    }

    @Test
    fun `aceitar nao liga o invisivel`() {
        val p = VisibilidadePrefs.emMemoria()
        p.aceitar()
        assertTrue(p.aceitouExplicacao)
        assertFalse(p.invisivel)
    }

    @Test
    fun `invisivel fica guardado no armazem`() {
        val mapa = mutableMapOf<String, Boolean>()
        val armazem = object : ArmazemDeChaves {
            override fun lerBoolean(chave: String, padrao: Boolean) = mapa[chave] ?: padrao
            override fun gravarBoolean(chave: String, valor: Boolean) { mapa[chave] = valor }
        }
        VisibilidadePrefs(armazem).apply {
            aceitar()
            definirInvisivel(true)
        }
        val outra = VisibilidadePrefs(armazem) // como reabrir o app
        assertTrue(outra.aceitouExplicacao)
        assertTrue(outra.invisivel)
        outra.definirInvisivel(false)
        assertFalse(VisibilidadePrefs(armazem).invisivel)
    }
}
