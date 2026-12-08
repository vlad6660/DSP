package app.carsound

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import kotlin.math.*

// Графики динамики: компрессор, лимитер, бас, шкала громкости.

/** График компрессора: вход → выход. */
class CompGraph(ctx: Context) : View(ctx) {
    var comp = Comp(); var reduction = 0.0
    /** График правят пальцем: точка порога — порог; правый край — степень сжатия; левый край — громкость (компенсация). true — палец отпущен. */
    var onEdit: ((Boolean) -> Unit)? = null
    /** Перед каждым рисованием — свежие значения (у «Баса» график рисует копию его настроек: ползунки двигают точки сразу). */
    var pull: (() -> Unit)? = null
    /** Снизу — спектр и что поджимается (только частоты этого компрессора); null — без него. */
    var spec: SqueezeStrip? = null
    /** Шарик: уровень на датчике компрессора сейчас, дБ (null — выключен или нет звука); сколько сжимает сейчас, дБ. */
    var liveIn: (() -> Double?)? = null; var liveRed: (() -> Double)? = null
    private val d = resources.displayMetrics.density * Ui.k
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var grab = ""
    private val tick = LiveTick(this); private var rtaOn = false; private val ball = LiveBall()
    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (spec != null) { Rta.attach(); rtaOn = true }; tick.start() }
    override fun onDetachedFromWindow() { if (rtaOn) { Rta.detach(); rtaOn = false }; tick.stop(); super.onDetachedFromWindow() }
    private val specH get() = if (spec != null) 100 * d else 0f
    /** Высота самой кривой (под ней — спектр). */
    private val gh get() = height - specH
    private val m get() = 30 * d
    private fun X(db: Double) = (m + (width - 8 * d - m) * (db + 60) / 60).toFloat()
    private fun Y(db: Double) = (gh - m - (gh - m - 8 * d) * (db + 60) / 60).toFloat()
    private fun dbX(x: Float) = ((x - m) / (width - 8 * d - m) * 60 - 60).toDouble()
    private fun dbY(y: Float) = ((gh - m - y) / (gh - m - 8 * d) * 60 - 60).toDouble()
    private fun out(x: Double): Double { val dd = x - comp.thr; val k = comp.knee
        val g = when { !comp.on -> 0.0; 2 * dd < -k -> 0.0; 2 * abs(dd) <= k && k > 0 -> (1 / comp.ratio - 1) * (dd + k / 2).pow(2) / (2 * k); else -> (1 / comp.ratio - 1) * dd }
        return x + g + (if (comp.on) comp.makeup() else 0.0) }
    override fun onDraw(c: Canvas) {
        pull?.invoke()
        val w = width.toFloat(); val h = gh
        p.style = Paint.Style.FILL; p.color = if (Skin.glass) 0x33000000 else C.bg2; c.drawRoundRect(m, 8 * d, w - 8 * d, h - m, 10 * d, 10 * d, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1 * d; p.color = C.line; p.pathEffect = DashPathEffect(floatArrayOf(4 * d, 4 * d), 0f)
        c.drawLine(X(-60.0), Y(-60.0), X(0.0), Y(0.0), p); p.pathEffect = null
        val path = Path(); var first = true; var x = -60.0
        while (x <= 0.0) { val yv = out(x).coerceIn(-60.0, 0.0); if (first) { path.moveTo(X(x), Y(yv)); first = false } else path.lineTo(X(x), Y(yv)); x += 0.5 }
        p.color = C.acc; p.strokeWidth = 3 * d; c.drawPath(path, p)
        val ty = Y(out(comp.thr).coerceIn(-60.0, 0.0))
        if (onEdit != null && comp.on) {
            // ручки: порог (большая), степень (справа), громкость (слева)
            p.style = Paint.Style.FILL; p.color = (C.acc and 0x00FFFFFF) or 0x40000000; c.drawCircle(X(comp.thr), ty, (if (grab == "thr") 20 else 14) * d, p)
            p.color = (C.acc and 0x00FFFFFF) or 0x40000000; c.drawCircle(X(0.0) - 6 * d, Y(out(0.0).coerceIn(-60.0, 0.0)), (if (grab == "ratio") 18 else 12) * d, p); c.drawCircle(X(-50.0), Y(out(-50.0).coerceIn(-60.0, 0.0)), (if (grab == "gain") 18 else 12) * d, p)
            p.color = C.acc; c.drawCircle(X(0.0) - 6 * d, Y(out(0.0).coerceIn(-60.0, 0.0)), 5 * d, p); c.drawCircle(X(-50.0), Y(out(-50.0).coerceIn(-60.0, 0.0)), 5 * d, p)
        }
        p.style = Paint.Style.FILL; p.color = Color.WHITE; c.drawCircle(X(comp.thr), ty, 6 * d, p)
        p.color = C.mut; p.textSize = 11 * d; c.drawText(L.t("вход −60"), m, h - 10 * d, p); c.drawText(L.t("0 дБ"), w - 44 * d, h - 10 * d, p)
        p.color = C.text; p.textSize = 12 * d
        val lbl = L.t("порог") + " ${comp.thr.roundToInt()} " + L.t("дБ") + String.format(" · %.1f:1 · +%.1f ", comp.ratio, comp.makeup()) + L.t("дБ")
        c.drawText(lbl, (X(comp.thr) + 12 * d).coerceAtMost(w - 12 * d - p.measureText(lbl)).coerceAtLeast(m + 6 * d), (ty + 22 * d).coerceAtMost(h - m - 6 * d), p)
        // шарик: где сейчас звук на входе компрессора — и сколько он сжимает
        val li = liveIn?.let { f -> if (comp.on && liveSound()) f() else null }; ball.update(li)
        if (ball.alpha > 0.01f) { val bx = ball.db.coerceIn(-60.0, 0.0); val red = liveRed?.invoke() ?: 0.0; ball.draw(c, X(bx), Y(out(bx).coerceIn(-60.0, 0.0)), red, d, p)
            if (red > 0.05) { p.color = if (red > 6) C.red else C.yel; p.textSize = 12 * d; val tt = L.t("сейчас") + String.format(" −%.1f ", red).replace('.', ',') + L.t("дБ"); c.drawText(tt, m + 10 * d, 26 * d, p) } }
        spec?.draw(c, m, h + 4 * d, w - 8 * d, height.toFloat(), d)
    }
    // палец взял кружочек не точно в центр — кружочек едет вместе с пальцем, без скачка на расстояние промаха
    private var offX = 0f; private var offY = 0f; private var y0 = 0f; private var want0 = 0.0
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN || !(grab.isNotEmpty())) return touch(e)
        e.offsetLocation(offX, offY); try { return touch(e) } finally { e.offsetLocation(-offX, -offY) }
    }
    private fun touch(e: MotionEvent): Boolean {
        if (onEdit == null || !comp.on) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (e.y > gh) return false
                // берём только кружочки: порог (белая точка), правый край — степень, левый — громкость; мимо — страница листается
                val ty = Y(out(comp.thr).coerceIn(-60.0, 0.0))
                val dT = hypot(e.x - X(comp.thr), e.y - ty); val dR = hypot(e.x - (X(0.0) - 6 * d), e.y - Y(out(0.0).coerceIn(-60.0, 0.0))); val dG = hypot(e.x - X(-50.0), e.y - Y(out(-50.0).coerceIn(-60.0, 0.0)))
                val best = minOf(dT, dR, dG); if (best > GRAB_DP * d) return false
                grab = if (best == dT) "thr" else if (best == dR) "ratio" else "gain"
                y0 = e.y; want0 = out(0.0)
                when (grab) { "thr" -> { offX = X(comp.thr) - e.x; offY = ty - e.y }; "ratio" -> { offX = X(0.0) - 6 * d - e.x; offY = Y(out(0.0).coerceIn(-60.0, 0.0)) - e.y }; else -> { offX = X(-50.0) - e.x; offY = Y(out(-50.0).coerceIn(-60.0, 0.0)) - e.y } }
                parent?.requestDisallowInterceptTouchEvent(true); invalidate(); return true }
            MotionEvent.ACTION_MOVE -> {
                when (grab) {
                    "thr" -> comp.thr = Math.round(dbX(e.x)).toDouble().coerceIn(-40.0, 0.0)
                    // степень: подбираем ту, при которой правый край кривой (вход 0 дБ) ближе всего к пальцу.
                    // Компенсация громкости сама зависит от степени — раньше это давало качели 1:1 ↔ 10:1 при каждом сдвиге пальца.
                    "ratio" -> if (comp.thr < -1.0) { val want = want0 + (y0 + offY - e.y) / (gh - m - 8 * d) * 60.0; val keep = comp.ratio; var best = keep; var bd = Double.MAX_VALUE
                        var r = 1.0; while (r <= 10.0) { comp.ratio = r; val dd = abs(out(0.0) - want) + abs(r - keep) * 0.02; if (dd < bd) { bd = dd; best = r }; r += 0.5 }
                        comp.ratio = best }
                    "gain" -> { comp.auto = false; comp.post = (Math.round((dbY(e.y) - dbX(e.x)) * 2) / 2.0).coerceIn(0.0, 12.0) }
                }
                comp.style = ""; comp.place = ""; onEdit?.invoke(false); invalidate() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { val was = grab; grab = ""; invalidate(); if (was.isNotEmpty() || e.actionMasked == MotionEvent.ACTION_UP) onEdit?.invoke(true) }
        }
        return true
    }
}

/** Шкала громкости ТВОЕЙ магнитолы: где чисто, где осторожно, где хрип. */
class VolumeBar(ctx: Context) : View(ctx) {
    var max = 40; var clip = 33; var headroomDb = 0.0
    private val d = resources.displayMetrics.density * Ui.k
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val n = max.coerceIn(10, 100); val w = width.toFloat() / n; val safe = clip - 2
        for (i in 1..n) {
            p.color = when { i <= safe - 2 -> C.grn; i <= safe -> C.yel; else -> C.red }
            val hh = (height - 18 * d) * (0.25f + 0.75f * i / n)
            c.drawRoundRect((i - 1) * w + 1, height - 18 * d - hh, i * w - 1, height - 18 * d, 2 * d, 2 * d, p)
        }
        // подписи шкалы не наезжают друг на друга: «N рабочая» у правого края сдвигается влево от последней цифры (раньше «31 рабочая40»)
        p.color = C.mut; p.textSize = 11 * d; val y = height - 4 * d; val nT = "$n"; val nX = width - p.measureText(nT) - 2 * d
        c.drawText("1", 0f, y, p); c.drawText(nT, nX, y, p)
        val sT = L.t("$safe рабочая"); val sW = p.measureText(sT); val sX = ((safe - 1) * w).coerceAtMost(nX - 8 * d - sW).coerceAtLeast(p.measureText("1") + 8 * d)
        if (sX + sW <= nX - 4 * d) c.drawText(sT, sX, y, p)
    }
}

/** График лимитера: вход → выход. Наклонная часть — усиление на входе, полка — потолок. Обе части можно тянуть пальцем. */
class LimGraph(ctx: Context) : View(ctx) {
    var lim = Lim(); var onEdit: ((Boolean) -> Unit)? = null
    /** Шарик не общего лимитера, а своего (лимитер канала): уровень на входе и срез сейчас, дБ. null — общий лимитер. */
    var liveIn: (() -> Double?)? = null; var liveRed: (() -> Double)? = null
    /** Перед каждым рисованием — свежие значения (ползунки двигают график сразу). */
    var pull: (() -> Unit)? = null
    /** Снизу — спектр всего звука и что лимитер убирает; null — без него. */
    var spec: SqueezeStrip? = null
    private val d = resources.displayMetrics.density * Ui.k
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private var grab = ""
    private val tick = LiveTick(this); private var rtaOn = false; private val ball = LiveBall()
    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (spec != null) { Rta.attach(); rtaOn = true }; tick.start() }
    override fun onDetachedFromWindow() { if (rtaOn) { Rta.detach(); rtaOn = false }; tick.stop(); super.onDetachedFromWindow() }
    private val specH get() = if (spec != null) 100 * d else 0f
    private val gh get() = height - specH
    private val m get() = 30 * d
    private val lo = -30.0
    private fun X(db: Double) = (m + (width - 8 * d - m) * (db - lo) / -lo).toFloat()
    private fun Y(db: Double) = (gh - m - (gh - m - 8 * d) * (db - lo) / -lo).toFloat()
    private fun dbY(y: Float) = ((gh - m - y) / (gh - m - 8 * d) * -lo + lo).toDouble()
    private fun dbX(x: Float) = ((x - m) / (width - 8 * d - m) * -lo + lo).toDouble()
    private fun out(x: Double) = if (lim.on) minOf(x + lim.drive, lim.ceil) else x
    override fun onDraw(c: Canvas) {
        pull?.invoke()
        val w = width.toFloat(); val h = gh
        p.style = Paint.Style.FILL; p.color = if (Skin.glass) 0x33000000 else C.bg2; c.drawRoundRect(m, 8 * d, w - 8 * d, h - m, 10 * d, 10 * d, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = C.line; p.pathEffect = DashPathEffect(floatArrayOf(4 * d, 4 * d), 0f); c.drawLine(X(lo), Y(lo), X(0.0), Y(0.0), p); p.pathEffect = null
        // зона выше потолка — «сюда звук не попадёт»
        if (lim.on) { p.style = Paint.Style.FILL; p.color = (C.red and 0x00FFFFFF) or 0x22000000; c.drawRect(m, 8 * d, w - 8 * d, Y(lim.ceil), p) }
        val path = Path(); var x = lo; var first = true
        while (x <= 0.0) { val y = out(x).coerceIn(lo, 0.0); if (first) { path.moveTo(X(x), Y(y)); first = false } else path.lineTo(X(x), Y(y)); x += 0.25 }
        p.style = Paint.Style.STROKE; p.color = C.acc; p.strokeWidth = 3 * d; c.drawPath(path, p)
        if (lim.on && onEdit != null) { val kx = (lim.ceil - lim.drive).coerceIn(lo, 0.0)
            p.style = Paint.Style.FILL; p.color = (C.acc and 0x00FFFFFF) or 0x40000000
            c.drawCircle(X(0.0) - 8 * d, Y(lim.ceil), (if (grab == "ceil") 18 else 12) * d, p); c.drawCircle(X(kx - 8), Y(out(kx - 8)), (if (grab == "drive") 18 else 12) * d, p)
            p.color = Color.WHITE; c.drawCircle(X(0.0) - 8 * d, Y(lim.ceil), 5 * d, p); p.color = C.acc; c.drawCircle(X(kx - 8), Y(out(kx - 8)), 5 * d, p) }
        p.style = Paint.Style.FILL; p.color = C.mut; p.textSize = 11 * d; c.drawText(L.t("вход") + " −30", m, h - 10 * d, p); c.drawText(L.t("0 дБ"), w - 44 * d, h - 10 * d, p)
        p.color = C.text; p.textSize = 12 * d; val lbl = L.t("потолок") + String.format(" %.1f ", lim.ceil) + L.t("дБ") + (if (lim.drive > 0.05) String.format(" · +%.1f ", lim.drive) + L.t("дБ") else "")
        c.drawText(lbl, w - 14 * d - p.measureText(lbl), (Y(lim.ceil) + 20 * d).coerceAtMost(h - m - 6 * d), p)
        // шарик: пик на входе лимитера сейчас (до усиления на входе) — и сколько он срезает
        val li = if (lim.on && liveSound()) (if (liveIn != null) liveIn!!.invoke() else Procs.limIn) else null; ball.update(li)
        if (ball.alpha > 0.01f) { val bx = ball.db.coerceIn(lo, 0.0); val red = liveRed?.invoke() ?: (Procs.limNow + max(0.0, Procs.guardDb)); ball.draw(c, X(bx), Y(out(bx).coerceIn(lo, 0.0)), red, d, p)
            if (red > 0.05) { p.color = if (red > 6) C.red else C.yel; p.textSize = 12 * d; val tt = L.t("сейчас") + String.format(" −%.1f ", red).replace('.', ',') + L.t("дБ"); c.drawText(tt, m + 10 * d, 26 * d, p) } }
        spec?.draw(c, m, h + 4 * d, w - 8 * d, height.toFloat(), d)
    }
    // палец взял кружочек не точно в центр — кружочек едет вместе с пальцем, без скачка на расстояние промаха
    private var offX = 0f; private var offY = 0f
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN || !(grab.isNotEmpty())) return touch(e)
        e.offsetLocation(offX, offY); try { return touch(e) } finally { e.offsetLocation(-offX, -offY) }
    }
    private fun touch(e: MotionEvent): Boolean {
        if (onEdit == null || !lim.on) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { if (e.y > gh) return false
                // только кружочки: потолок (белая точка справа) и усиление на входе (точка на наклоне); мимо — страница листается
                val kx = (lim.ceil - lim.drive).coerceIn(lo, 0.0)
                val dC = hypot(e.x - (X(0.0) - 8 * d), e.y - Y(lim.ceil)); val dD = hypot(e.x - X(kx - 8), e.y - Y(out(kx - 8)))
                if (minOf(dC, dD) > GRAB_DP * d) return false
                grab = if (dC <= dD) "ceil" else "drive"; if (grab == "ceil") { offX = X(0.0) - 8 * d - e.x; offY = Y(lim.ceil) - e.y } else { offX = X(kx - 8) - e.x; offY = Y(out(kx - 8)) - e.y }; parent?.requestDisallowInterceptTouchEvent(true); invalidate(); return true }
            MotionEvent.ACTION_MOVE -> { if (grab == "ceil") lim.ceil = (Math.round(dbY(e.y) * 2) / 2.0).coerceIn(-12.0, 0.0) else lim.drive = (Math.round((dbY(e.y) - dbX(e.x)) * 2) / 2.0).coerceIn(0.0, 12.0)
                lim.preset = ""; onEdit?.invoke(false); invalidate() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { val was = grab; grab = ""; invalidate(); if (was.isNotEmpty() || e.actionMasked == MotionEvent.ACTION_UP) onEdit?.invoke(true) }
        }
        return true
    }
}

/** «Бас» на графике: итоговая АЧХ низа (раздел, объём, глубина, против гула, мягкость, срез инфранизких).
 *  Точки тянутся пальцем: ● объём (вверх-вниз), ● гул (по частоте и вниз), ● мягкость (по частоте), ● срез инфранизких (по частоте). */
class BassCurve(ctx: Context) : View(ctx) {
    var b = BassFx(); var onEdit: ((Boolean) -> Unit)? = null
    /** Спектр баса фоном (как в эквалайзере) и живой провал — сколько компрессор и лимитер баса убирают сейчас.
     *  false — без них (звук делает не движок приложения: спектра нет). */
    var live = true
    private val d = resources.displayMetrics.density * Ui.k
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var grab = ""
    private val tick = LiveTick(this); private var rtaOn = false
    private val rta = RtaLayer(100, fine = true); private var sq = 0.0; private var lastT = 0L
    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (live) { Rta.attach(); rtaOn = true }; tick.start() }
    override fun onDetachedFromWindow() { if (rtaOn) { Rta.detach(); rtaOn = false }; tick.stop(); super.onDetachedFromWindow() }
    // кривая считается заново только когда поменялись ручки (ползунки двигают её сразу, без лишней работы 25 раз в секунду)
    private var cKey = ""; private val cF = DoubleArray(110); private val cDb = DoubleArray(110); private var cN = 0
    private fun curve() { val k = "${b.fc}|${b.boost}|${b.sub}|${b.subsonic}|${b.boomF}|${b.boomCut}|${b.boomQ}|${b.smooth}"
        if (k == cKey) return; cKey = k; var f = 20.0; var i = 0; while (f <= 400.0 && i < cF.size) { cF[i] = f; cDb[i] = resp(f); f *= 1.03; i++ }; cN = i }
    private val fs = 48000.0
    private val l get() = 34 * d; private val r get() = width - 10 * d; private val t get() = 10 * d; private val bt get() = height - 22 * d
    private fun X(f: Double) = (l + (r - l) * ln(f / 20.0) / ln(400.0 / 20.0)).toFloat()
    private fun fX(x: Float) = 20.0 * exp((x - l) / (r - l) * ln(400.0 / 20.0).toFloat()).toDouble()
    private fun Y(db: Double) = (t + (bt - t) * (15 - db.coerceIn(-18.0, 15.0)) / 33).toFloat()
    private fun dbY(y: Float) = 15 - (y - t) / (bt - t) * 33.0
    private fun smF() = 300.0 - b.smooth.coerceIn(0.0, 100.0) / 100.0 * (300.0 - max(60.0, b.fc.coerceIn(40.0, 250.0) * 1.15))
    private fun h(q: Biquad, w: Double): DoubleArray {   // комплексный отклик биквада
        val c1 = cos(w); val s1 = -sin(w); val c2 = cos(2 * w); val s2 = -sin(2 * w)
        val nr = q.b0 + q.b1 * c1 + q.b2 * c2; val ni = q.b1 * s1 + q.b2 * s2; val dr = 1 + q.a1 * c1 + q.a2 * c2; val di = q.a1 * s1 + q.a2 * s2
        val dd = dr * dr + di * di; return doubleArrayOf((nr * dr + ni * di) / dd, (ni * dr - nr * di) / dd) }
    private fun mul(a: DoubleArray, c: DoubleArray) = doubleArrayOf(a[0] * c[0] - a[1] * c[1], a[0] * c[1] + a[1] * c[0])
    /** Отклик на частоте f, дБ; skip — без одного звена (чтобы точку тянуть от «как было бы без неё»). */
    fun resp(f: Double, skip: String = ""): Double {
        val w = 2 * PI * f / fs; val fc = b.fc.coerceIn(40.0, 250.0)
        val lp = Biquad().apply { pass(fs, fc, 0.7071, false) }; val hp = Biquad().apply { pass(fs, fc, 0.7071, true) }
        var lo = mul(h(lp, w), h(lp, w)); val hi = mul(h(hp, w), h(hp, w))
        if (skip != "ss" && b.subsonic >= 10) { val s = Biquad().apply { pass(fs, b.subsonic.coerceIn(10.0, 45.0), 0.7071, true) }; lo = mul(lo, mul(h(s, w), h(s, w))) }
        lo = mul(lo, h(Biquad().apply { lowShelf(fs, 45.0, b.sub.coerceIn(0.0, 12.0)) }, w))
        if (skip != "boom") lo = mul(lo, h(Biquad().apply { peaking(fs, b.boomF.coerceIn(60.0, 250.0), b.boomQ.coerceIn(0.4, 4.0), b.boomCut.coerceIn(-15.0, 0.0)) }, w))
        if (skip != "sm") lo = mul(lo, h(Biquad().apply { pass(fs, smF(), 0.6, false) }, w))
        val g = if (skip == "g") 1.0 else 10.0.pow(b.boost.coerceIn(-12.0, 15.0) / 20.0); lo = doubleArrayOf(lo[0] * g, lo[1] * g)
        val re = lo[0] + hi[0]; val im = lo[1] + hi[1]; return 10 * log10(re * re + im * im + 1e-12)
    }
    private fun pts(): List<Triple<String, Double, Double>> {   // id, частота, дБ
        val fb = (b.fc * 0.55).coerceIn(30.0, 120.0)
        return listOfNotNull(Triple("g", fb, resp(fb)), Triple("boom", b.boomF, resp(b.boomF)), Triple("sm", smF().coerceAtMost(390.0), resp(smF().coerceAtMost(390.0))),
            Triple("ss", if (b.subsonic >= 10) b.subsonic else 22.0, resp(if (b.subsonic >= 10) b.subsonic else 22.0)))
    }
    private val names = mapOf("g" to "объём", "boom" to "гул", "sm" to "мягкость", "ss" to "срез")
    private val labs = FloatArray(16)
    override fun onDraw(c: Canvas) {
        p.style = Paint.Style.FILL; p.color = if (Skin.glass) 0x33000000 else C.bg2; c.drawRoundRect(l, t, r, bt, 10 * d, 10 * d, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1 * d; p.color = C.line
        for (db in intArrayOf(-12, -6, 0, 6, 12)) { if (db == 0) p.pathEffect = null else p.pathEffect = DashPathEffect(floatArrayOf(3 * d, 4 * d), 0f); c.drawLine(l, Y(db.toDouble()), r, Y(db.toDouble()), p) }
        p.pathEffect = null
        for (f in intArrayOf(30, 50, 100, 200)) c.drawLine(X(f.toDouble()), t, X(f.toDouble()), bt, p)
        // спектр баса, который играет, — фоном (20–400 Гц, точнее обычного: БПФ на 8192)
        if (live) rta.draw(c, { 20.0 * 20.0.pow(it / 99.0) }, { X(20.0 * 20.0.pow(it / 99.0)) }, t, bt, C.acc, d)
        curve()
        val path = Path(); for (i in 0 until cN) { val y = Y(cDb[i]); if (i == 0) path.moveTo(X(cF[i]), y) else path.lineTo(X(cF[i]), y) }
        p.style = Paint.Style.STROKE; p.color = if (b.on) C.acc else C.mut; p.strokeWidth = 3 * d; c.drawPath(path, p)
        // живой провал: столько сейчас убирают компрессор и лимитер баса (ниже раздела) — кривая «проседает» на глазах
        val now = System.nanoTime(); val dt = if (lastT == 0L) 0.04 else ((now - lastT) / 1e9).coerceIn(0.0, 0.2); lastT = now
        val v = if (live && b.on && liveSound()) (if (b.cOn) max(0.0, Procs.bassRed) else 0.0) + (if (b.limOn) max(0.0, Procs.bassCut) else 0.0) else 0.0
        sq = if (v >= sq) v else max(v, sq - 15.0 * dt)
        if (sq > 0.05 && cN > 1) { val fc = b.fc.coerceIn(40.0, 250.0); val col = if (sq > 6) C.red else C.yel
            val dip = Path(); val fill = Path()
            for (i in 0 until cN) { val k = 1.0 / (1.0 + (cF[i] / fc).pow(4)); val y = Y(cDb[i] - sq * k); if (i == 0) { dip.moveTo(X(cF[i]), y); fill.moveTo(X(cF[i]), Y(cDb[i])) } else dip.lineTo(X(cF[i]), y) }
            for (i in 1 until cN) fill.lineTo(X(cF[i]), Y(cDb[i])); for (i in cN - 1 downTo 0) { val k = 1.0 / (1.0 + (cF[i] / fc).pow(4)); fill.lineTo(X(cF[i]), Y(cDb[i] - sq * k)) }; fill.close()
            p.style = Paint.Style.FILL; p.color = (col and 0x00FFFFFF) or (0x40 shl 24); c.drawPath(fill, p)
            p.style = Paint.Style.STROKE; p.color = col; p.strokeWidth = 2 * d; p.pathEffect = DashPathEffect(floatArrayOf(5 * d, 4 * d), 0f); c.drawPath(dip, p); p.pathEffect = null
            p.style = Paint.Style.FILL; p.textSize = 11.5f * d; p.typeface = Typeface.DEFAULT_BOLD; val tt = L.t("сейчас") + String.format(" −%.1f ", sq).replace('.', ',') + L.t("дБ")
            c.drawText(tt, r - p.measureText(tt) - 8 * d, t + 16 * d, p); p.typeface = Typeface.DEFAULT }
        p.style = Paint.Style.FILL; p.textSize = 10.5f * d
        // подписи точек не налезают друг на друга: если место занято — подпись с другой стороны точки или ниже
        var nLab = 0
        if (b.on) for ((id, fq, db) in pts()) { val x = X(fq); val y = Y(db)
            p.color = (C.acc and 0x00FFFFFF) or 0x40000000; c.drawCircle(x, y, (if (grab == id) 18 else 12) * d, p)
            p.color = Color.WHITE; c.drawCircle(x, y, 5 * d, p)
            p.color = C.text; val tl = L.t(names[id]!!); val tw = p.measureText(tl); val tx = (x - tw / 2).fitIn(l + 2 * d, r - tw - 2 * d)
            val up = y - 16 * d; val dn = y + 26 * d
            fun free(ty: Float): Boolean { for (k in 0 until nLab) { val o = k * 4; if (tx < labs[o + 2] && tx + tw > labs[o] && ty - 11 * d < labs[o + 3] && ty > labs[o + 1]) return false }; return true }
            var ty = if (up > t + 10 * d) up else dn
            if (!free(ty)) ty = if (ty == up) dn else up
            if (!free(ty) || ty < t + 10 * d) { ty = dn; while (!free(ty) && ty < bt) ty += 13 * d }
            if (nLab < 4) { val o = nLab * 4; labs[o] = tx; labs[o + 1] = ty - 11 * d; labs[o + 2] = tx + tw; labs[o + 3] = ty; nLab++ }
            c.drawText(tl, tx, ty, p) }
        p.color = C.mut; for (fq in intArrayOf(30, 50, 100, 200)) c.drawText("$fq", X(fq.toDouble()) - 8 * d, height - 6 * d, p)
        c.drawText(L.t("Гц"), r - 18 * d, height - 6 * d, p); for (db in intArrayOf(-12, 0, 12)) c.drawText((if (db > 0) "+" else "") + db, 4 * d, Y(db.toDouble()) + 4 * d, p)
    }
    // палец взял кружочек не точно в центр — кружочек едет вместе с пальцем, без скачка на расстояние промаха
    private var offX = 0f; private var offY = 0f; private var y0 = 0f; private var boost0 = 0.0; private var cut0 = 0.0
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN || !(grab.isNotEmpty())) return touch(e)
        e.offsetLocation(offX, offY); try { return touch(e) } finally { e.offsetLocation(-offX, -offY) }
    }
    private fun touch(e: MotionEvent): Boolean {
        if (onEdit == null || !b.on) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { val near = pts().minByOrNull { (_, fq, db) -> hypot(e.x - X(fq), e.y - Y(db)) }
                // только кружочки; мимо — страница листается (раньше любое касание брало ближайшую точку)
                if (near == null || hypot(e.x - X(near.second), e.y - Y(near.third)) > GRAB_DP * d) return false
                grab = near.first; offX = X(near.second) - e.x; offY = Y(near.third) - e.y; y0 = e.y + offY; boost0 = b.boost; cut0 = b.boomCut
                parent?.requestDisallowInterceptTouchEvent(true); invalidate(); return true }
            MotionEvent.ACTION_MOVE -> {
                val fq = fX(e.x.fitIn(l, r)); val db = dbY(e.y)
                when (grab) {
                    // уровни — от того, где палец взял точку (сдвиг вверх-вниз): точка у верхнего края графика нарисована прижатой,
                    // и раньше одно касание без движения сразу убавляло «Объём» (замер: пресет «Качалово»)
                    "g" -> { val dd = (y0 - e.y) / (bt - t) * 33.0; b.boost = (Math.round((boost0 + dd) * 2) / 2.0).coerceIn(-6.0, 12.0) }
                    "boom" -> { val dd = (y0 - e.y) / (bt - t) * 33.0; b.boomF = (Math.round(fq / 5) * 5.0).coerceIn(70.0, 220.0); b.boomCut = (Math.round((cut0 + dd) * 2) / 2.0).coerceIn(-12.0, 0.0) }
                    "sm" -> { val lo = max(60.0, b.fc.coerceIn(40.0, 250.0) * 1.15); b.smooth = (Math.round((300.0 - fq.coerceIn(lo, 300.0)) / (300.0 - lo) * 20) * 5.0).coerceIn(0.0, 100.0) }
                    "ss" -> b.subsonic = if (fq < 12) 0.0 else Math.round(fq).toDouble().coerceIn(10.0, 45.0)
                }
                b.preset = ""; onEdit?.invoke(false); invalidate() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { grab = ""; invalidate(); onEdit?.invoke(true) }
        }
        return true
    }
}
