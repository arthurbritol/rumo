package app.hunter.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import app.hunter.nav.avisos.TipoAviso

/** Id da imagem do pino do aviso no estilo do mapa: uma por tipo e por "antigo" (10 no total). */
fun avisoIconId(tipo: TipoAviso, antigo: Boolean): String = "aviso-" + tipo.id + if (antigo) "-antigo" else ""

/** Cor de fundo do tipo (distinta dos radares/lombadas: lá é disco branco de aro vermelho ou triângulo amarelo). */
fun avisoCor(tipo: TipoAviso): Int = when (tipo) {
    TipoAviso.BLITZ -> 0xFF1E4FB8.toInt()
    TipoAviso.ACIDENTE -> 0xFFD84315.toInt()
    TipoAviso.BURACO -> 0xFF6D4C41.toInt()
    TipoAviso.OBSTACULO -> 0xFFEF6C00.toInt()
    TipoAviso.ALAGAMENTO -> 0xFF0277BD.toInt()
}

private const val BRANCO = 0xFFFFFFFF.toInt()
private const val CINZA = 0xFF8A8F98.toInt()
private const val ESCURO = 0xFF1B2230.toInt()

/**
 * Pino do aviso da comunidade desenhado em código (como [perigoBitmap]): balão redondo na cor do tipo com o desenho em branco e
 * uma ponta embaixo ([comPonta], para ancorar no mapa pela base). [antigo]: anel cinza grosso no lugar do aro branco.
 * Quadrado de [sizePx] px, fundo transparente.
 */
fun avisoBitmap(tipo: TipoAviso, sizePx: Int, antigo: Boolean = false, comPonta: Boolean = true): Bitmap {
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val s = sizePx.toFloat()
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val cx = s * 0.5f
    val cy = if (comPonta) s * 0.42f else s * 0.5f
    val r = if (comPonta) s * 0.38f else s * 0.46f
    val aro = if (antigo) CINZA else BRANCO
    if (comPonta) {
        val ponta = Path().apply { moveTo(cx - r * 0.45f, cy + r * 0.8f); lineTo(cx, s * 0.98f); lineTo(cx + r * 0.45f, cy + r * 0.8f); close() }
        p.style = Paint.Style.FILL; p.color = aro; c.drawPath(ponta, p)
    }
    p.style = Paint.Style.FILL; p.color = aro; c.drawCircle(cx, cy, r, p)
    p.color = if (antigo) desbotada(avisoCor(tipo)) else avisoCor(tipo)
    c.drawCircle(cx, cy, r * (if (antigo) 0.78f else 0.86f), p)
    desenho(c, p, tipo, cx, cy, r * 0.62f)
    return bmp
}

/** Mistura 35% de cinza na cor (o pino antigo fica apagado, mas o tipo continua reconhecível). */
private fun desbotada(cor: Int): Int {
    fun mix(a: Int, b: Int) = (a * 0.65f + b * 0.35f).toInt().coerceIn(0, 255)
    val r = mix((cor shr 16) and 0xFF, 0x9E); val g = mix((cor shr 8) and 0xFF, 0x9E); val b = mix(cor and 0xFF, 0x9E)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}

/** Desenho branco do tipo dentro de um quadrado de lado 2*[h] centrado em ([cx], [cy]). */
private fun desenho(c: Canvas, p: Paint, tipo: TipoAviso, cx: Float, cy: Float, h: Float) {
    fun x(f: Float) = cx + f * h // f em [-1, 1]
    fun y(f: Float) = cy + f * h
    p.style = Paint.Style.FILL; p.color = BRANCO; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
    when (tipo) {
        TipoAviso.BLITZ -> {
            // Giroflex: cúpula sobre a base, com raios de luz dos lados.
            c.drawArc(RectF(x(-0.5f), y(-0.55f), x(0.5f), y(0.45f)), 180f, 180f, true, p)
            c.drawRoundRect(RectF(x(-0.75f), y(-0.05f), x(0.75f), y(0.32f)), h * 0.08f, h * 0.08f, p)
            c.drawRect(RectF(x(-0.85f), y(0.42f), x(0.85f), y(0.62f)), p)
            p.style = Paint.Style.STROKE; p.strokeWidth = h * 0.16f
            c.drawLine(x(-0.95f), y(-0.55f), x(-0.68f), y(-0.35f), p)
            c.drawLine(x(0.95f), y(-0.55f), x(0.68f), y(-0.35f), p)
            c.drawLine(x(0f), y(-0.98f), x(0f), y(-0.72f), p)
        }
        TipoAviso.ACIDENTE -> {
            // Estrela de batida (explosão de 8 pontas).
            val path = Path()
            for (i in 0 until 16) {
                val ang = Math.PI * 2 * i / 16 - Math.PI / 2
                val rr = if (i % 2 == 0) 0.95f else 0.45f
                val px = x((Math.cos(ang) * rr).toFloat()); val py = y((Math.sin(ang) * rr).toFloat())
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path.close()
            c.drawPath(path, p)
            p.color = avisoCor(tipo)
            c.drawRoundRect(RectF(x(-0.09f), y(-0.42f), x(0.09f), y(0.12f)), h * 0.05f, h * 0.05f, p)
            c.drawCircle(x(0f), y(0.3f), h * 0.1f, p)
        }
        TipoAviso.BURACO -> {
            // Buraco no asfalto: elipse escura de borda branca e rachaduras.
            c.drawOval(RectF(x(-0.9f), y(-0.35f), x(0.9f), y(0.45f)), p)
            p.color = ESCURO
            c.drawOval(RectF(x(-0.68f), y(-0.18f), x(0.68f), y(0.3f)), p)
            p.color = BRANCO; p.style = Paint.Style.STROKE; p.strokeWidth = h * 0.12f
            c.drawLine(x(-0.2f), y(-0.35f), x(-0.35f), y(-0.75f), p)
            c.drawLine(x(0.3f), y(-0.35f), x(0.5f), y(-0.7f), p)
        }
        TipoAviso.OBSTACULO -> {
            // Cone de trânsito.
            val cone = Path().apply { moveTo(x(0f), y(-0.95f)); lineTo(x(0.5f), y(0.55f)); lineTo(x(-0.5f), y(0.55f)); close() }
            c.drawPath(cone, p)
            c.drawRoundRect(RectF(x(-0.85f), y(0.55f), x(0.85f), y(0.8f)), h * 0.06f, h * 0.06f, p)
            p.color = avisoCor(tipo)
            c.drawRect(RectF(x(-0.33f), y(-0.05f), x(0.33f), y(0.15f)), p)
            c.drawRect(RectF(x(-0.18f), y(-0.5f), x(0.18f), y(-0.32f)), p)
        }
        TipoAviso.ALAGAMENTO -> {
            // Três ondas.
            p.style = Paint.Style.STROKE; p.strokeWidth = h * 0.18f
            for (k in 0..2) {
                val yy = -0.5f + k * 0.5f
                val onda = Path().apply {
                    moveTo(x(-0.85f), y(yy))
                    quadTo(x(-0.64f), y(yy - 0.28f), x(-0.42f), y(yy))
                    quadTo(x(-0.21f), y(yy + 0.28f), x(0f), y(yy))
                    quadTo(x(0.21f), y(yy - 0.28f), x(0.42f), y(yy))
                    quadTo(x(0.64f), y(yy + 0.28f), x(0.85f), y(yy))
                }
                c.drawPath(onda, p)
            }
        }
    }
    p.style = Paint.Style.FILL
}
