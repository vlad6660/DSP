package app.carsound

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.CornerPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.widget.TextView

/**
 * Знаки плеера — рисованные, одного вида везде: ▶ играть, ❚❚ пауза, ⏮ ⏭, перемешать, повтор (все / трек).
 * Раньше это были символы шрифта: «⏸» Android рисует цветной эмодзи-плашкой, «▶» — простым знаком, «🔀 🔁» — эмодзи;
 * рядом они выглядели вразнобой («одно в ореоле, другое нет»). Здесь — одна толщина, скругления и цвет текста кнопки.
 * Сетка 24×24, знак — по центру своих границ, размер size (px).
 */
class Glyph(kind: String, var color: Int, private val size: Float) : Drawable() {
    var kind = kind; set(v) { if (field != v) { field = v; invalidateSelf() } }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; pathEffect = CornerPathEffect(1.6f) }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    override fun draw(c: Canvas) {
        val b = bounds; if (b.isEmpty) return
        val s = minOf(size, b.width().toFloat(), b.height().toFloat()) / 24f
        c.save(); c.translate(b.exactCenterX() - 12f * s, b.exactCenterY() - 12f * s); c.scale(s, s)
        fill.color = color; line.color = color
        draw24(c, kind, fill, line)
        c.restore()
    }
    override fun setAlpha(a: Int) { fill.alpha = a; line.alpha = a }
    override fun setColorFilter(cf: ColorFilter?) { fill.colorFilter = cf; line.colorFilter = cf }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    override fun getIntrinsicWidth() = size.toInt()
    override fun getIntrinsicHeight() = size.toInt()

    companion object {
        /** Знак в сетке 24×24. Треугольник «играть» сдвинут вправо на 1 — на глаз по центру круга. */
        fun draw24(c: Canvas, kind: String, f: Paint, l: Paint) {
            fun tri(x0: Float, x1: Float, right: Boolean) = Path().apply { if (right) { moveTo(x0, 5f); lineTo(x1, 12f); lineTo(x0, 19f) } else { moveTo(x1, 5f); lineTo(x0, 12f); lineTo(x1, 19f) }; close() }
            when (kind) {
                "play" -> c.drawPath(tri(7.5f, 19.5f, true), f)
                "pause" -> { c.drawRoundRect(RectF(6.5f, 5f, 10.5f, 19f), 1.4f, 1.4f, f); c.drawRoundRect(RectF(13.5f, 5f, 17.5f, 19f), 1.4f, 1.4f, f) }
                "stop" -> c.drawRoundRect(RectF(6.5f, 6.5f, 17.5f, 17.5f), 2f, 2f, f)
                "prev" -> { c.drawRoundRect(RectF(5f, 5.5f, 7.6f, 18.5f), 1.2f, 1.2f, f); c.drawPath(tri(8.5f, 19f, false), f) }
                "next" -> { c.drawRoundRect(RectF(16.4f, 5.5f, 19f, 18.5f), 1.2f, 1.2f, f); c.drawPath(tri(5f, 15.5f, true), f) }
                "shuffle" -> { c.drawPath(Path().apply { moveTo(4f, 7f); lineTo(8f, 7f); cubicTo(12f, 7f, 12f, 17f, 16f, 17f); lineTo(19.5f, 17f) }, l)
                    c.drawPath(Path().apply { moveTo(4f, 17f); lineTo(8f, 17f); cubicTo(12f, 17f, 12f, 7f, 16f, 7f); lineTo(19.5f, 7f) }, l)
                    c.drawPath(Path().apply { moveTo(17f, 4.5f); lineTo(19.8f, 7f); lineTo(17f, 9.5f) }, l); c.drawPath(Path().apply { moveTo(17f, 14.5f); lineTo(19.8f, 17f); lineTo(17f, 19.5f) }, l) }
                "repeat", "repeat1" -> { c.drawPath(Path().apply { moveTo(5f, 11f); lineTo(5f, 9.5f); quadTo(5f, 7f, 7.5f, 7f); lineTo(18.5f, 7f) }, l)
                    c.drawPath(Path().apply { moveTo(16f, 4.5f); lineTo(18.6f, 7f); lineTo(16f, 9.5f) }, l)
                    c.drawPath(Path().apply { moveTo(19f, 13f); lineTo(19f, 14.5f); quadTo(19f, 17f, 16.5f, 17f); lineTo(5.5f, 17f) }, l)
                    c.drawPath(Path().apply { moveTo(8f, 14.5f); lineTo(5.4f, 17f); lineTo(8f, 19.5f) }, l)
                    if (kind == "repeat1") { val st = l.strokeWidth; l.strokeWidth = 1.7f; c.drawLine(12f, 10f, 12f, 14f, l); c.drawLine(10.8f, 11f, 12f, 10f, l); l.strokeWidth = st } }
            }
        }
        /** Кнопка-знак: текст пустой, знак рисуется поверх по центру (foreground) цветом текста кнопки. Снова вызвать — сменить знак. */
        fun set(v: TextView, kind: String, sizePx: Float) {
            val g = v.foreground as? Glyph
            if (g != null) { g.color = v.currentTextColor; g.kind = kind; v.invalidate(); return }
            v.text = ""; v.foreground = Glyph(kind, v.currentTextColor, sizePx)
        }
        /** Знак слева от подписи («▶ Играть», «❚❚ Пауза»): та же форма, что на круглых кнопках. */
        fun lead(v: TextView, kind: String, label: String) {
            val px = v.textSize * 1.15f
            val g = (v.compoundDrawablesRelative[0] as? Glyph)?.also { it.kind = kind; it.color = v.currentTextColor } ?: Glyph(kind, v.currentTextColor, px).apply { setBounds(0, 0, px.toInt(), px.toInt()) }
            v.setCompoundDrawablesRelative(g, null, null, null); v.compoundDrawablePadding = (v.textSize * 0.4f).toInt(); v.text = label
        }
    }
}
