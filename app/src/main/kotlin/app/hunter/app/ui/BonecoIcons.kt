package app.hunter.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import app.hunter.nearby.Veiculo

// Boneco do Rumo (opção C do desenho): bonequinho de frente sobre uma base elíptica translúcida. A seta de direção é
// outra imagem, numa camada embaixo, que gira com o rumo; o boneco nunca gira. Desenho em unidades de uma grade
// 64 x 78 (o mockup C, deslocado 4 para a direita e 2 para baixo para caber o anel), escalada para o tamanho pedido.

private const val GRADE_L = 64f
private const val GRADE_A = 78f

/** Centro da base (onde fica a posição) na grade: a camada usa isto para ancorar o boneco no ponto. */
private const val BASE_Y = 64f

/** Quanto da altura do bitmap fica abaixo do centro da base (a camada desloca o boneco para baixo por isso). */
const val BONECO_BASE_ABAIXO = (GRADE_A - BASE_Y) / GRADE_A

/** Altura do bitmap do boneco (dp): a figura fica com ~40 dp de largura. */
const val BONECO_ALTURA_DP = 48

/** Lado do bitmap da seta (dp). */
const val SETA_LADO_DP = 20

private class CoresDoBoneco(val destaque: Int, val corpo: Int, val cabeca: Int, val viseira: Int, val anel: Int)

private fun cores(veiculo: Veiculo, escuro: Boolean): CoresDoBoneco = when {
    // Mapa escuro: laranja #f08a3c, cabeça branca; carro com boné/ombros cinza-claro.
    escuro && veiculo == Veiculo.MOTO -> CoresDoBoneco(0xFFF08A3C.toInt(), 0xFFF08A3C.toInt(), 0xFFFFFFFF.toInt(), 0xFF1B2430.toInt(), 0xFFF6B57A.toInt())
    escuro -> CoresDoBoneco(0xFFF08A3C.toInt(), 0xFFCFD6DF.toInt(), 0xFFFFFFFF.toInt(), 0xFFCFD6DF.toInt(), 0xFFF6B57A.toInt())
    // Mapa claro: laranja #d9692a, cabeça escura; o cinza do carro escurece para não sumir no fundo claro.
    veiculo == Veiculo.MOTO -> CoresDoBoneco(0xFFD9692A.toInt(), 0xFFD9692A.toInt(), 0xFF2A3442.toInt(), 0xFFFFFFFF.toInt(), 0xFFD9692A.toInt())
    else -> CoresDoBoneco(0xFFD9692A.toInt(), 0xFF7D8898.toInt(), 0xFF2A3442.toInt(), 0xFF7D8898.toInt(), 0xFFD9692A.toInt())
}

/**
 * Boneco de frente: base elíptica translúcida, ombros, cabeça e, por cima, capacete laranja com viseira (moto) ou boné
 * cinza (carro). Com [anel] (procura rolê e combina com você) ganha um anel laranja tracejado em volta da base.
 * [tamanhoPx] é a altura do bitmap; a largura segue a proporção da grade. Sem seta: ela é [setaBitmap].
 */
fun bonecoBitmap(veiculo: Veiculo, anel: Boolean, escuro: Boolean, tamanhoPx: Int): Bitmap {
    val alt = tamanhoPx.coerceAtLeast(2)
    val k = alt / GRADE_A
    val larg = (GRADE_L * k).toInt().coerceAtLeast(2)
    val bmp = Bitmap.createBitmap(larg, alt, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    c.scale(k, k)
    val cor = cores(veiculo, escuro)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)

    if (anel) {
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f
        p.color = cor.anel
        p.pathEffect = DashPathEffect(floatArrayOf(4f, 3f), 0f)
        c.drawOval(RectF(3f, BASE_Y - 11f, 61f, BASE_Y + 11f), p)
        p.pathEffect = null
    }

    // Base translúcida (a seta, desenhada embaixo pela outra camada, aparece através dela).
    p.style = Paint.Style.FILL
    p.color = cor.destaque
    p.alpha = (0.35f * 255).toInt()
    c.drawOval(RectF(12f, BASE_Y - 7f, 52f, BASE_Y + 7f), p)
    p.alpha = 255

    // Ombros: meia cúpula de x 16 a 48, de y 40 a 58.
    p.color = cor.corpo
    val ombros = Path().apply {
        moveTo(16f, 58f)
        quadTo(16f, 40f, 32f, 40f)
        quadTo(48f, 40f, 48f, 58f)
        close()
    }
    c.drawPath(ombros, p)

    // Cabeça.
    p.color = cor.cabeca
    c.drawCircle(32f, 26f, 12f, p)

    if (veiculo == Veiculo.MOTO) {
        // Capacete: metade de cima da cabeça, mais a viseira.
        p.color = cor.destaque
        c.drawArc(RectF(20f, 14f, 44f, 38f), 180f, 180f, true, p)
        p.color = cor.viseira
        c.drawRoundRect(RectF(24f, 24f, 40f, 30f), 3f, 3f, p)
    } else {
        // Boné: faixa arredondada no alto da cabeça.
        p.color = cor.viseira
        c.drawRoundRect(RectF(22f, 14f, 42f, 21f), 3f, 3f, p)
    }
    return bmp
}

/**
 * Seta da base, apontando para o norte em um quadrado de [tamanhoPx]: a camada a gira com o rumo em torno do centro,
 * que é o centro da base do boneco. Laranja do tema com contorno de contraste (#1B2430 no escuro, branco no claro): a
 * camada da seta fica acima do boneco, então apontando para cima ela passa à frente do corpo e precisa se destacar do
 * laranja do capacete e dos ombros.
 */
fun setaBitmap(escuro: Boolean, tamanhoPx: Int): Bitmap {
    val lado = tamanhoPx.coerceAtLeast(2)
    val bmp = Bitmap.createBitmap(lado, lado, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val k = lado / 32f
    c.scale(k, k)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.style = Paint.Style.FILL
    p.color = if (escuro) 0xFFF08A3C.toInt() else 0xFFD9692A.toInt()
    // Ponta 13 acima do centro, base 4 abaixo, meia largura 9 (o triângulo do mockup C, um pouco mais comprido); a
    // folga de 1,5 nas bordas deixa o contorno caber no bitmap.
    val seta = Path().apply {
        moveTo(16f, 3f)
        lineTo(25f, 20f)
        lineTo(7f, 20f)
        close()
    }
    c.drawPath(seta, p)
    p.style = Paint.Style.STROKE
    p.strokeWidth = 1.5f
    p.strokeJoin = Paint.Join.ROUND
    p.color = if (escuro) 0xFF1B2430.toInt() else 0xFFFFFFFF.toInt()
    c.drawPath(seta, p)
    return bmp
}
