package app.hunter.nav.avisos

import app.hunter.nav.perigos.Perigo
import app.hunter.nav.perigos.PerigoPonto

/** Entrada do [Perigo] (categoria "Avisos da comunidade") que fala este tipo pelo avisador de perigos. */
fun TipoAviso.comoPerigo(): Perigo = when (this) {
    TipoAviso.BLITZ -> Perigo.COMUNIDADE_BLITZ
    TipoAviso.ACIDENTE -> Perigo.COMUNIDADE_ACIDENTE
    TipoAviso.BURACO -> Perigo.COMUNIDADE_BURACO
    TipoAviso.OBSTACULO -> Perigo.COMUNIDADE_OBSTACULO
    TipoAviso.ALAGAMENTO -> Perigo.COMUNIDADE_ALAGAMENTO
}

/** O tipo de aviso da comunidade de [this]; nulo para radar, lombada e demais perigos fixos. */
fun Perigo.tipoAviso(): TipoAviso? = TipoAviso.entries.firstOrNull { it.comoPerigo() == this }

/**
 * Ponto para a voz e o cartão: id estável "a:<id>" (não colide com "n123"/"w123" do OpenStreetMap), com o instante em que
 * vence ([validoAteMs]): o monitor descarta o vencido na hora de falar. O [AvisoComunitario.rumo] (se veio) vira a direção:
 * na rota, só fala para quem anda a menos de 90° dele ([app.hunter.nav.perigos.PerigosAdiante.vale]); sem rumo, vale nos dois sentidos.
 */
fun AvisoComunitario.comoPerigoPonto(): PerigoPonto =
    PerigoPonto(id = "a:$id", tipo = tipo.comoPerigo(), lat = lat, lon = lon, direcaoGraus = rumo?.toDouble(), validoAteMs = validoAteMs())
