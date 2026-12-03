package app.hunter.app.nearby

import android.content.SharedPreferences

/** Onde [VisibilidadePrefs] guarda os valores; em produção, as `SharedPreferences` do app; nos testes, um mapa. */
interface ArmazemDeChaves {
    fun lerBoolean(chave: String, padrao: Boolean): Boolean
    fun gravarBoolean(chave: String, valor: Boolean)
}

/**
 * Preferência dos bonecos por perto, só no aparelho (o servidor não guarda preferência por pessoa; reinstalar
 * volta ao padrão). Padrão: ainda não aceitou a explicação única e não está invisível. A pessoa só aparece
 * para os outros depois de aceitar a explicação e enquanto não estiver invisível.
 */
class VisibilidadePrefs(private val armazem: ArmazemDeChaves) {
    val aceitouExplicacao: Boolean get() = armazem.lerBoolean(CHAVE_ACEITOU, false)
    val invisivel: Boolean get() = armazem.lerBoolean(CHAVE_INVISIVEL, false)

    /** Confirmou a explicação ("outros usuários por perto veem um boneco seu"). Não mexe no invisível. */
    fun aceitar() = armazem.gravarBoolean(CHAVE_ACEITOU, true)

    fun definirInvisivel(valor: Boolean) = armazem.gravarBoolean(CHAVE_INVISIVEL, valor)

    companion object {
        private const val CHAVE_ACEITOU = "bonecos_explicacao_aceita"
        private const val CHAVE_INVISIVEL = "bonecos_invisivel"

        fun de(sp: SharedPreferences) = VisibilidadePrefs(object : ArmazemDeChaves {
            override fun lerBoolean(chave: String, padrao: Boolean) = sp.getBoolean(chave, padrao)
            override fun gravarBoolean(chave: String, valor: Boolean) { sp.edit().putBoolean(chave, valor).apply() }
        })

        /** Só em memória (testes e o padrão do [NearbyViewModel] sem preferências: nunca aparece). */
        fun emMemoria() = VisibilidadePrefs(object : ArmazemDeChaves {
            private val mapa = mutableMapOf<String, Boolean>()
            override fun lerBoolean(chave: String, padrao: Boolean) = mapa[chave] ?: padrao
            override fun gravarBoolean(chave: String, valor: Boolean) { mapa[chave] = valor }
        })
    }
}
