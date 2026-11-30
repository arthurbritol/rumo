package app.hunter.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import app.hunter.nav.lugares.LugarComDistancia
import app.hunter.nav.lugares.TipoLugar
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

/** Id da imagem do tipo no estilo do mapa (uma por tipo, não por ponto). */
fun lugarIconId(t: TipoLugar): String = when (t) {
    TipoLugar.COMIDA -> "lugar-comida"
    TipoLugar.BEBIDA -> "lugar-bebida"
    TipoLugar.PASSEIO -> "lugar-passeio"
}

/**
 * Os pinos e o cartão só valem no Mapa ou em Amigos (onde o rolê abre), fora da navegação e sem gravação; nas outras abas
 * ficariam parados. (Em Amigos a tela é opaca: os pinos só se veem na aba Mapa.)
 */
fun lugaresVisiveis(tab: Tab, navegando: Boolean, gravando: Boolean): Boolean =
    !navegando && !gravando && (tab == Tab.Map || tab == Tab.Friends)

/**
 * O cartão do lugar escolhido só aparece com o mapa ocioso e nenhum outro cartão/painel na faixa de baixo (prévia, posto, moto,
 * proposta, encontro, busca, gravação). A seleção não muda: o cartão volta quando o outro some.
 */
fun lugarCardVisivel(
    temLugar: Boolean,
    ocioso: Boolean,
    navegando: Boolean,
    previa: Boolean,
    posto: Boolean,
    moto: Boolean,
    proposta: Boolean,
    encontro: Boolean,
    buscando: Boolean,
    gravando: Boolean,
): Boolean = temLugar && ocioso && !navegando && !previa && !posto && !moto && !proposta && !encontro && !buscando && !gravando

/** Um ponto por lugar, só com `icon` e `id`: sem texto no mapa (não depende de fonte) e sem dado de pessoa. */
fun lugaresFeatures(itens: List<LugarComDistancia>): FeatureCollection =
    FeatureCollection.fromFeatures(itens.map { i ->
        Feature.fromGeometry(Point.fromLngLat(i.lugar.lon, i.lugar.lat)).also {
            it.addStringProperty("icon", lugarIconId(i.lugar.tipo))
            it.addStringProperty("id", i.lugar.id)
        }
    })

private const val BRANCO = 0xFFFFFFFF.toInt()
private const val LARANJA = 0xFFE8590C.toInt()
private const val ROXO = 0xFF7B3FA0.toInt()
private const val VERDE = 0xFF2E7D32.toInt()

/**
 * Pino de gota (ponta embaixo) desenhado em código, como os demais do mapa: laranja com talher (comida), roxo com taça (bebida)
 * e verde com árvore (passeio). Quadrado de [sizePx] px, fundo transparente; a ponta fica no meio da borda de baixo.
 */
fun lugarBitmap(tipo: TipoLugar, sizePx: Int): Bitmap {
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val s = sizePx.toFloat()
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val cor = when (tipo) { TipoLugar.COMIDA -> LARANJA; TipoLugar.BEBIDA -> ROXO; TipoLugar.PASSEIO -> VERDE }
    val cx = s / 2
    val cy = s * 0.38f
    val r = s * 0.34f
    val gota = Path().apply {
        moveTo(cx, s * 0.97f)
        lineTo(cx - r * 0.78f, cy + r * 0.62f)
        arcTo(RectF(cx - r, cy - r, cx + r, cy + r), 140f, 260f)
        close()
    }
    p.style = Paint.Style.FILL; p.color = cor; c.drawPath(gota, p)
    p.style = Paint.Style.STROKE; p.color = BRANCO; p.strokeWidth = s * 0.05f; p.strokeJoin = Paint.Join.ROUND
    c.drawPath(gota, p)
    p.color = BRANCO; p.strokeCap = Paint.Cap.ROUND
    when (tipo) {
        TipoLugar.COMIDA -> {
            // garfo (esquerda) e faca (direita)
            p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.045f
            c.drawLine(cx - r * 0.38f, cy - r * 0.45f, cx - r * 0.38f, cy + r * 0.50f, p)
            c.drawLine(cx - r * 0.60f, cy - r * 0.45f, cx - r * 0.60f, cy - r * 0.10f, p)
            c.drawLine(cx - r * 0.16f, cy - r * 0.45f, cx - r * 0.16f, cy - r * 0.10f, p)
            p.style = Paint.Style.FILL
            c.drawRoundRect(RectF(cx + r * 0.20f, cy - r * 0.45f, cx + r * 0.45f, cy + r * 0.05f), s * 0.03f, s * 0.03f, p)
            p.style = Paint.Style.STROKE
            c.drawLine(cx + r * 0.33f, cy - r * 0.05f, cx + r * 0.33f, cy + r * 0.50f, p)
        }
        TipoLugar.BEBIDA -> {
            // taça: copo triangular, haste e base
            p.style = Paint.Style.FILL
            val copo = Path().apply {
                moveTo(cx - r * 0.55f, cy - r * 0.50f); lineTo(cx + r * 0.55f, cy - r * 0.50f)
                lineTo(cx, cy + r * 0.10f); close()
            }
            c.drawPath(copo, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.045f
            c.drawLine(cx, cy + r * 0.10f, cx, cy + r * 0.52f, p)
            c.drawLine(cx - r * 0.32f, cy + r * 0.52f, cx + r * 0.32f, cy + r * 0.52f, p)
        }
        TipoLugar.PASSEIO -> {
            // árvore: copa em círculo e tronco
            p.style = Paint.Style.FILL
            c.drawCircle(cx, cy - r * 0.14f, r * 0.42f, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.055f
            c.drawLine(cx, cy + r * 0.20f, cx, cy + r * 0.55f, p)
        }
    }
    return bmp
}
