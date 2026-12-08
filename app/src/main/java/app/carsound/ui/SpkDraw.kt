package app.carsound

import android.graphics.Canvas
import android.graphics.Paint

/** Динамики с сайта на 2D-схеме салона: размер и форма — по размеру на сайте, цвет — канал, динамики одного канала соединены тонким проводком. */
object SpkDraw {
    /** Канал → номер цвета (как у углов); пищалки на своих каналах — цвет своей стороны, саб на своём канале — свой. */
    fun chIdx(ch: String): Int = when (ch) { "FL", "TL" -> 0; "FR", "TR" -> 1; "RL" -> 2; "RR" -> 3; else -> -1 }
    fun color(ch: String): Int = chIdx(ch).let { if (it >= 0) C.corner[it] else C.acc }
    /** Размер по коду сайта, см (ширина × длина): c16 → 16, o69 → 6×9″, tw25 → 25 мм, tube30 → 30. */
    fun sizeCm(size: String, type: String): Pair<Double, Double> {
        val s = size.lowercase(); val num = Regex("\\d+(\\.\\d+)?").find(s)?.value
        Regex("^o(\\d)(\\d)").find(s)?.let { val a = it.groupValues[1].toDouble() * 2.54; val b = it.groupValues[2].toDouble() * 2.54; return a to b }
        if (s.startsWith("tw") || s.startsWith("dome")) return ((num?.toDoubleOrNull() ?: 25.0) / 10).let { it to it }
        val v = num?.toDoubleOrNull() ?: when (type) { "sub" -> 30.0; "tw" -> 2.5; else -> 16.0 }
        val cm = if (v > 60) v / 10 else v   // «165» — это мм
        return cm to cm
    }
    /** Провод канала: динамики одного канала по цепочке (от ближнего к лобовому). */
    fun chains(all: List<Params.Spk>): List<List<Params.Spk>> = all.groupBy { it.ch }.values.filter { it.size > 1 }.map { g -> g.sortedWith(compareBy({ it.z }, { it.x })) }
    /**
     * Нарисовать один динамик. pxPerM — масштаб схемы; minR — наименьший радиус (чтобы пищалку было видно и можно было взять пальцем).
     * Овал вдоль борта (двери) — длинной стороной вдоль машины, на полке/в центре — поперёк.
     */
    fun draw(c: Canvas, p: Paint, s: Params.Spk, x: Float, y: Float, pxPerM: Float, minR: Float, d: Float, sel: Boolean, mute: Boolean) {
        val (w, h) = sizeCm(s.size, s.type); val col = if (mute) C.mut else color(s.ch)
        var rx = maxOf(minR, (w / 200.0 * pxPerM * 1.25).toFloat()); var ry = maxOf(minR, (h / 200.0 * pxPerM * 1.25).toFloat())
        if (kotlin.math.abs(s.x) < 0.55) { val t = rx; rx = ry; ry = t }   // в центре (полка, торпедо) — овал поперёк
        // тема «DSP»: светящиеся кольца, саб — квадратный корпус с диффузором
        if (Dsp.on) { if (s.type == "sub") Dsp.sub(c, x, y, maxOf(rx, ry), color(s.ch).let { if (chIdx(s.ch) < 0) 0xFFFFB24A.toInt() else it }, 0f, sel, mute, d, p) else Dsp.speaker(c, x, y, rx, ry, col, 0f, sel, mute, d, p); return }
        p.style = Paint.Style.FILL; p.color = (col and 0x00FFFFFF) or 0x44000000
        if (s.type == "sub") c.drawRoundRect(x - rx - 3 * d, y - ry - 3 * d, x + rx + 3 * d, y + ry + 3 * d, 4 * d, 4 * d, p) else c.drawOval(x - rx - 3 * d, y - ry - 3 * d, x + rx + 3 * d, y + ry + 3 * d, p)
        p.color = (col and 0x00FFFFFF) or 0xDD000000.toInt()
        if (s.type == "sub") c.drawRoundRect(x - rx, y - ry, x + rx, y + ry, 3 * d, 3 * d, p) else c.drawOval(x - rx, y - ry, x + rx, y + ry, p)
        // диффузор: тёмная середина; коаксиал — с точкой пищалки посередине
        p.color = 0x88000000.toInt(); c.drawOval(x - rx * 0.45f, y - ry * 0.45f, x + rx * 0.45f, y + ry * 0.45f, p)
        if (s.coax && s.type != "tw") { p.color = col; c.drawCircle(x, y, maxOf(1.5f * d, minOf(rx, ry) * 0.2f), p) }
        if (sel) { p.style = Paint.Style.STROKE; p.strokeWidth = 2.5f * d; p.color = android.graphics.Color.WHITE; c.drawOval(x - rx - 5 * d, y - ry - 5 * d, x + rx + 5 * d, y + ry + 5 * d, p) }
        p.style = Paint.Style.FILL
    }
    /** Тонкий проводок между динамиками одного канала. */
    fun wire(c: Canvas, p: Paint, pts: List<Pair<Float, Float>>, col: Int, d: Float) {
        if (pts.size < 2) return
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.3f * d; p.color = (col and 0x00FFFFFF) or 0xAA000000.toInt(); p.pathEffect = null
        val path = android.graphics.Path(); path.moveTo(pts[0].first, pts[0].second)
        for (k in 1 until pts.size) { val (x0, y0) = pts[k - 1]; val (x1, y1) = pts[k]; path.quadTo((x0 + x1) / 2 + (y1 - y0) * 0.12f, (y0 + y1) / 2 - (x1 - x0) * 0.12f, x1, y1) }
        c.drawPath(path, p); p.style = Paint.Style.FILL
    }
}
