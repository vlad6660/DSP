package app.carsound

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import kotlin.math.*

// Графики EQ: оси, кривая EQ, мини-кривые, сравнение пресетов.

internal fun fmtF(f: Double) = if (f >= 1000) (if (f % 1000 == 0.0) "${(f / 1000).toInt()}k" else String.format(java.util.Locale.US, "%.2gk", f / 1000).replace("0k", "k")) else (if (f % 1.0 == 0.0) f.toInt().toString() else f.toString())

/**
 * Эквалайзер: 31 полоса ползунками. Тянешь — значение меняется сразу (и в звуке).
 * Показываем итог (сайт DSP + Precise Volume + правка). Номер полосы и частота — под ползунком.
 */
/** Шкала дБ сбоку от эквалайзера (не листается вместе с полосами): +10, +5, 0, −5, −10 — на тех же высотах, что и сетка. */
class EqAxis(ctx: Context, private val range: Double = 12.0, private val right: Boolean = false) : View(ctx) {
    private val d = resources.displayMetrics.density * Ui.k
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.mut; textSize = 9.5f * d; textAlign = if (right) Paint.Align.LEFT else Paint.Align.RIGHT }
    override fun onDraw(c: Canvas) {
        val top = 18 * d; val bot = height - 34 * d
        var g = -(range / 5).toInt() * 5.0
        while (g <= range + 1e-9) {
            val yy = (top + (bot - top) * (0.5 - g / (2 * range))).toFloat()
            p.color = if (abs(g) < 1e-9) C.text else C.mut
            c.drawText(if (g > 0) "+${g.toInt()}" else if (g < 0) "−${(-g).toInt()}" else "0", if (right) 3 * d else width - 3 * d, yy + 3.4f * d, p)
            g += 5.0
        }
    }
}

class EqView(ctx: Context, val freqs: DoubleArray = ISO31) : View(ctx) {
    private val nb = freqs.size
    var values = DoubleArray(nb); var dsp = DoubleArray(nb); var pv = DoubleArray(nb); var car = DoubleArray(nb)
    /** «Бас» на полосах (null — без наложения): штрих и пунктир итога — оранжевым. */
    var bass: Array<BassVis?>? = null
    var range = 12.0
    var onChange: ((Int, Double, Boolean) -> Unit)? = null
    var onTap: ((Int) -> Unit)? = null
    private val d = resources.displayMetrics.density * Ui.k
    private val pTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.mut; textSize = 9.5f * d; textAlign = Paint.Align.CENTER }
    private val pVal = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.text; textSize = 10f * d; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private val pBar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.line; strokeWidth = 1f * d }
    private val pCurve = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.2f * d; color = Color.WHITE }
    private val pDash = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.3f * d; pathEffect = DashPathEffect(floatArrayOf(5 * d, 4 * d), 0f) }
    private var drag = -1; private var downX = 0f; private var downY = 0f; private var moved = false; private var held = false

    private fun top() = 18 * d; private fun bot() = height - 34 * d
    // спектр музыки, которая играет, — фоном под полосами (как в программах обработки звука)
    private val rta = RtaLayer(96)
    private val tick = LiveTick(this, 50)
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Rta.attach(); tick.start() }
    override fun onDetachedFromWindow() { Rta.detach(); tick.stop(); super.onDetachedFromWindow() }
    private fun rtaF(i: Int): Double { val t = i / 95.0 * (nb - 1); val a = t.toInt().coerceIn(0, nb - 1); val b = min(nb - 1, a + 1); val u = t - a
        return freqs[a] * (freqs[b] / freqs[a]).pow(u) }
    private fun y(v: Double) = (top() + (bot() - top()) * (0.5 - v / (2 * range))).toFloat()
    private fun bandW() = (width - 8 * d) / nb.toFloat()
    private fun bx(i: Int) = 4 * d + bandW() * (i + 0.5f)

    override fun onDraw(c: Canvas) {
        val z = y(0.0)
        // сетка через 5 дБ — как подписи на шкалах по бокам (EqAxis)
        var g = -(range / 5).toInt() * 5.0; while (g <= range + 1e-9) { val yy = y(g); pLine.color = if (abs(g) < 1e-9) C.acc2 else C.line; c.drawLine(4 * d, yy, width - 4 * d, yy, pLine); g += 5.0 }
        rta.draw(c, { rtaF(it) }, { bx(0) + (bx(nb - 1) - bx(0)) * it / 95f }, top(), bot(), C.acc, d)
        val bw = bandW() * 0.62f
        for (i in 0 until nb) {
            val v = values[i]; val x = bx(i); val yy = y(v.coerceIn(-range, range))
            pBar.color = if (v > 4.5) C.yel else if (v >= 0) C.acc else C.cyan
            c.drawRoundRect(x - bw / 2, min(z, yy), x + bw / 2, max(z, yy) + 0.5f, 3 * d, 3 * d, pBar)
            pBar.color = Color.WHITE; c.drawCircle(x, yy, if (drag == i) 7 * d else 4.5f * d, pBar)
            pVal.color = if (drag == i) C.yel else C.text
            c.drawText(String.format(java.util.Locale.US, if (abs(v) < 10) "%.1f" else "%.0f", v).replace(".0", ""), x, top() - 5 * d, pVal)
            c.drawText(fmtF(freqs[i]), x, height - 19 * d, pTxt)
            c.drawText("${i + 1}", x, height - 6 * d, pTxt)
        }
        // пунктиром — из чего складывается: DSP с сайта и Precise Volume
        val path = Path(); for (i in 0 until nb) { val yy = y(dsp[i].coerceIn(-range, range)); if (i == 0) path.moveTo(bx(i), yy) else path.lineTo(bx(i), yy) }
        pDash.color = C.acc; c.drawPath(path, pDash)
        val p2 = Path(); for (i in 0 until nb) { val yy = y(pv[i].coerceIn(-range, range)); if (i == 0) p2.moveTo(bx(i), yy) else p2.lineTo(bx(i), yy) }
        // что в машине: магнитола + приложение
        val p3 = Path(); for (i in 0 until nb) { val yy = y(car[i].coerceIn(-range, range)); if (i == 0) p3.moveTo(bx(i), yy) else p3.lineTo(bx(i), yy) }
        pCurve.color = C.yel; pCurve.strokeWidth = 2f * d; c.drawPath(p3, pCurve); pCurve.color = Color.WHITE; pCurve.strokeWidth = 2.2f * d
        if (pv.any { kotlin.math.abs(it) > 0.01 }) { pDash.color = C.cyan; c.drawPath(p2, pDash) }
        bass?.let { v -> if (v.size == nb) drawBassVis(c, v, FloatArray(nb) { bx(it) }, { y(it.coerceIn(-range, range)) }, d) }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            // полоса меняется, только если палец взял её кружочек; иначе касание — нажатие по полосе (как было), а провёл пальцем — страница листается
            MotionEvent.ACTION_DOWN -> { drag = ((e.x - 4 * d) / bandW()).toInt().coerceIn(0, nb - 1); downX = e.x; downY = e.y; moved = false
                held = abs(e.y - y(values[drag])) <= GRAB_DP * d; if (held) parent?.requestDisallowInterceptTouchEvent(true); invalidate() }
            MotionEvent.ACTION_MOVE -> if (drag >= 0 && held) {
                if (!moved && hypot(e.x - downX, e.y - downY) > 4 * d) moved = true
                if (moved) { val v = ((0.5 - (e.y - top()) / (bot() - top())) * 2 * range).coerceIn(-range, range); val r = (v * 10).roundToInt() / 10.0;   /* шаг 0,1 дБ (было 0,5) */ if (r != values[drag]) { car[drag] += r - values[drag]; values[drag] = r; onChange?.invoke(drag, r, false); invalidate() } }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { val k = drag; val h = held; drag = -1; held = false; invalidate()
                // не за кружочек: короткое нажатие — как раньше (выбор полосы), прокрутка страницы (CANCEL) — ничего не меняет
                if (k >= 0) { if (!moved && e.actionMasked == MotionEvent.ACTION_UP && hypot(e.x - downX, e.y - downY) < 10 * d) onTap?.invoke(k) else if (h && moved) onChange?.invoke(k, values[k], true) } }
        }
        return true
    }
}

/** Пресеты: что станет со звуком — «сейчас» (серым) и «после пресета» (цветом): тембр, «Бас», Loudness (на текущей громкости), бас-буст. */
class PresetCurve(ctx: Context) : View(ctx) {
    var a: Params? = null; var b: Params? = null; var vol = -20.0
    private val d = resources.displayMetrics.density * Ui.k
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    companion object {
        /** Итоговый подъём/спад на частоте f (дБ) от тембра, «Баса», Loudness и бас-буста. */
        fun resp(q: Params, f: Double, v: Double): Double { val fs = 48000.0; var s = 0.0
            if (q.toneOn) for (i in 0..3) { val g = q.tone[i]; if (abs(g) < 0.01) continue
                s += Biquad().apply { when (i) { 0 -> lowShelf(fs, Tone4.FREQ[0], g); 3 -> highShelf(fs, Tone4.FREQ[3], g); else -> peaking(fs, Tone4.FREQ[i], 0.6, g) } }.magDb(fs, f) }
            if (q.bass.on) s += q.bass.addAt(f)
            if (q.smartLoud && !q.ldChipNow()) { val lb = q.loudBassDb(v); val lt = q.loudTrebDb(v)
                s += Biquad().apply { lowShelf(fs, 90.0, lb * 0.86) }.magDb(fs, f) + Biquad().apply { lowShelf(fs, 200.0, lb * 0.36) }.magDb(fs, f) + Biquad().apply { highShelf(fs, 10000.0, lt) }.magDb(fs, f) }
            if (q.bbOn) { val g = if (q.chipFxNow()) q.bbDb.coerceIn(0.0, 8.0) else q.bbNowDb(v); if (g > 0.01) s += Biquad().apply { peaking(fs, q.bbHz, if (q.chipFxNow()) 0.707 else q.bbQ(), g) }.magDb(fs, f) }
            return s }
    }
    private val l get() = 30 * d; private val r get() = width - 8 * d; private val t get() = 8 * d; private val bt get() = height - 20 * d
    private fun X(f: Double) = (l + (r - l) * ln(f / 20.0) / ln(1000.0)).toFloat()
    private fun Y(db: Double) = (t + (bt - t) * (15 - db.coerceIn(-12.0, 15.0)) / 27).toFloat()
    private fun curve(c: Canvas, q: Params, col: Int, w: Float) {
        val path = Path(); var f = 20.0; var first = true
        while (f <= 20000.0) { val y = Y(resp(q, f, vol)); if (first) { path.moveTo(X(f), y); first = false } else path.lineTo(X(f), y); f *= 1.06 }
        p.style = Paint.Style.STROKE; p.strokeWidth = w; p.color = col; c.drawPath(path, p) }
    override fun onDraw(c: Canvas) {
        p.style = Paint.Style.FILL; p.color = if (Skin.glass) 0x33000000 else C.bg2; c.drawRoundRect(l, t, r, bt, 10 * d, 10 * d, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1 * d; p.color = C.line
        for (db in intArrayOf(-6, 0, 6, 12)) c.drawLine(l, Y(db.toDouble()), r, Y(db.toDouble()), p)
        for (f in intArrayOf(50, 100, 1000, 10000)) c.drawLine(X(f.toDouble()), t, X(f.toDouble()), bt, p)
        a?.let { curve(c, it, C.mut, 2 * d) }; b?.let { curve(c, it, C.acc, 3.2f * d) }
        p.style = Paint.Style.FILL; p.textSize = 10.5f * d; p.color = C.mut
        for ((f, s) in listOf(50 to "50", 100 to "100", 1000 to "1k", 10000 to "10k")) c.drawText(s, X(f.toDouble()) - 8 * d, height - 5 * d, p)
        for (db in intArrayOf(-6, 0, 6, 12)) c.drawText((if (db > 0) "+" else "") + db, 3 * d, Y(db.toDouble()) + 4 * d, p)
    }
}

/** Мини-график кривой эквалайзера (31 полоса, 20 Гц–20 кГц): цвет — из палитры темы. pre — предусиление (пунктир), если показывать «как есть». */
class EqMini(ctx: android.content.Context, private val curve: DoubleArray?, private val col: Int = C.acc, private val shape: Boolean = true, private val pre: Double = 0.0) : android.view.View(ctx) {
    private val d = resources.displayMetrics.density
    private val ln = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeWidth = 1.7f * d; color = col; strokeJoin = android.graphics.Paint.Join.ROUND }
    private val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = (col and 0x00FFFFFF) or 0x30000000 }
    private val zero = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = C.line; strokeWidth = 1f * d }
    private val dash = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = (C.mut and 0x00FFFFFF) or 0xAA000000.toInt(); strokeWidth = 1f * d; pathEffect = android.graphics.DashPathEffect(floatArrayOf(4 * d, 3 * d), 0f) }
    override fun onDraw(cv: android.graphics.Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val pad = 2 * d
        if (curve == null || curve.isEmpty()) { cv.drawLine(pad, h / 2, w - pad, h / 2, dash); return }
        // форма кривой — без предусиления (оно опускает всё целиком), шкала по самому большому отклонению, не меньше ±6 дБ
        val v = DoubleArray(curve.size) { curve[it] - (if (shape) pre else 0.0) }
        val r = maxOf(6.0, v.maxOf { kotlin.math.abs(it) }) * 1.1
        fun y(db: Double) = (h / 2 - (db / r) * (h / 2 - pad)).toFloat()
        fun x(i: Int) = pad + (w - 2 * pad) * i / (curve.size - 1f)
        cv.drawLine(pad, h / 2, w - pad, h / 2, zero)
        if (!shape && pre != 0.0) cv.drawLine(pad, y(pre), w - pad, y(pre), dash)
        val p = android.graphics.Path(); val pf = android.graphics.Path()
        for (i in v.indices) { if (i == 0) { p.moveTo(x(i), y(v[i])); pf.moveTo(x(i), h / 2); pf.lineTo(x(i), y(v[i])) } else { p.lineTo(x(i), y(v[i])); pf.lineTo(x(i), y(v[i])) } }
        pf.lineTo(x(v.size - 1), h / 2); pf.close(); cv.drawPath(pf, fill); cv.drawPath(p, ln)
    }
}

/** Динамический EQ: спектр музыки фоном, живая кривая (что полосы делают прямо сейчас) и точки полос. ±12 дБ, 20 Гц…20 кГц. */
class DynEqView(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density * Ui.k
    private val rta = RtaLayer(120)
    private val pLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1f * d }
    private val pTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.mut; textSize = 9.5f * d; textAlign = Paint.Align.CENTER }
    private val pCurve = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.2f * d }
    private val pDot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tick = LiveTick(this)
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Rta.attach(); tick.start() }
    override fun onDetachedFromWindow() { Rta.detach(); tick.stop(); super.onDetachedFromWindow() }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (150 * d).toInt())
    private val l get() = 6 * d; private val r get() = width - 6 * d; private val t get() = 8 * d; private val bt get() = height - 18 * d
    private fun x(f: Double) = (l + (r - l) * ln(f / 20.0) / ln(1000.0)).toFloat()
    private fun y(db: Double) = (t + (bt - t) * (0.5 - db.coerceIn(-12.0, 12.0) / 24)).toFloat()
    override fun onDraw(c: Canvas) {
        for (g in listOf(-12.0, -6.0, 0.0, 6.0, 12.0)) { pLine.color = if (g == 0.0) C.acc2 else C.line; c.drawLine(l, y(g), r, y(g), pLine) }
        for (f in listOf(50.0, 100.0, 200.0, 500.0, 1000.0, 2000.0, 5000.0, 10000.0)) { pLine.color = C.line; c.drawLine(x(f), t, x(f), bt, pLine); c.drawText(fmtF(f), x(f), height - 5 * d, pTxt) }
        rta.draw(c, { 20.0 * 1000.0.pow(it / 119.0) }, { l + (r - l) * it / 119f }, t, bt, C.acc, d)
        val p = DynEqPresets.resolve(Engine.p.dynEqP) ?: return
        val bands = p.bands.take(8)
        // живая кривая: |1 + (G − 1)·BP(f)| по всем полосам
        val path = Path(); val n = 160
        for (i in 0 until n) { val f = 20.0 * 1000.0.pow(i / (n - 1.0)); var db = 0.0
            for ((k, b) in bands.withIndex()) { val g = 10.0.pow(Procs.dynEq[k] / 20); val u = f / b.f; val q = b.q
                val nr = 0.0; val ni = u / q; val dr = 1 - u * u; val di = u / q; val den = dr * dr + di * di
                val bpr = (nr * dr + ni * di) / den; val bpi = (ni * dr - nr * di) / den
                val hr = 1 + (g - 1) * bpr; val hi = (g - 1) * bpi; db += 10 * log10(hr * hr + hi * hi + 1e-12) }
            if (i == 0) path.moveTo(x(f), y(db)) else path.lineTo(x(f), y(db)) }
        pCurve.color = C.yel; c.drawPath(path, pCurve)
        for ((k, b) in bands.withIndex()) { val v = Procs.dynEq[k]; pDot.color = if (b.range < 0) C.cyan else C.acc
            c.drawCircle(x(b.f), y(v), 5f * d, pDot); pDot.color = Color.WHITE; c.drawCircle(x(b.f), y(v), 2f * d, pDot) }
    }
}

/**
 * Что сейчас поджимается: спектр звука и поверх — сколько убирает динамика на каждой частоте (как у динамического EQ).
 *  kind = "comp" — общий компрессор (одна полоса — все частоты; «3 полосы» — низ/середина/верх отдельно; бас со своим компрессором — без низа);
 *  kind = "lim"  — лимитер (все частоты), «не упираться в потолок» (весь вход) и лимитер низа (до 140 Гц);
 *  kind = "bass" — «Бас»: только низ (до частоты раздела «Баса»), его компрессор и лимитер.
 */
class SqueezeView(ctx: Context, kind: String) : View(ctx) {
    private val d = resources.displayMetrics.density * Ui.k
    private val strip = SqueezeStrip(kind); private val tick = LiveTick(this)
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Rta.attach(); tick.start() }
    override fun onDetachedFromWindow() { Rta.detach(); tick.stop(); super.onDetachedFromWindow() }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (128 * d).toInt())
    override fun onDraw(c: Canvas) = strip.draw(c, 6 * d, 8 * d, width - 6 * d, height.toFloat(), d)
}
