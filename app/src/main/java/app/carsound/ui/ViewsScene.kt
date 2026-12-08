package app.carsound

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import kotlin.math.*

// Сцена: машина с головой, наушники, мини-схема пространства; фон WebView; полосы-подсветка.

/**
 * Сцена сверху по настоящей расстановке: динамики стоят там, где они на сайте. Голову («слушателя») можно взять пальцем
 * и пересадить куда угодно — хоть под лобовое; задержки пересчитываются сразу. Тап по динамику — открыть его канал.
 */
/** Наушники: голова сверху, 4 виртуальных динамика по кругу. Размер точки — сколько сейчас звучит канал.
 *  Тап — выбрать канал; потянуть передний/задний — шире/уже (пара двигается симметрично). */
class HpView(ctx: Context) : View(ctx) {
    lateinit var p: Params
    var sel = 0
    var onSel: ((Int) -> Unit)? = null; var onMove: ((Boolean) -> Unit)? = null
    private val d = resources.displayMetrics.density * Ui.k
    private val pt = Paint(Paint.ANTI_ALIAS_FLAG); private val ps = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val tx = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private val lvS = DoubleArray(4) { -60.0 }
    private fun R() = min(width, height) * 0.36f
    private fun pos(i: Int): PointF { val a = Math.toRadians(p.hpAz()[i]); val r = R() * p.hpDist[i].toFloat(); return PointF((width / 2f - r * sin(a)).toFloat(), (height / 2f - r * cos(a)).toFloat()) }
    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val r = R()
        ps.color = C.line; ps.strokeWidth = 1.2f * d; c.drawCircle(cx, cy, r, ps)
        ps.pathEffect = DashPathEffect(floatArrayOf(4 * d, 5 * d), 0f); c.drawCircle(cx, cy, r * 0.62f, ps); ps.pathEffect = null
        // кольцо поворота: тяни по нему пальцем (или крути двумя пальцами) — вся сцена поворачивается вокруг головы
        ps.color = (C.acc and 0x00FFFFFF) or 0x30000000; ps.strokeWidth = 7f * d; c.drawCircle(cx, cy, r * RING, ps)
        run { val a = Math.toRadians(p.hpRot); ps.color = C.acc; ps.strokeWidth = 3f * d
            c.drawArc(cx - r * RING, cy - r * RING, cx + r * RING, cy + r * RING, (-90 - p.hpRot - 8).toFloat(), 16f, false, ps)
            if (abs(p.hpRot) > 0.5) { tx.textSize = 10.5f * d; tx.color = C.acc; c.drawText((if (p.hpRot > 0) "⟲ " else "⟳ ") + "${abs(p.hpRot).roundToInt()}°", (cx - r * RING * sin(a)).toFloat(), (cy - r * RING * cos(a) + 16 * d).toFloat(), tx) } }
        tx.textSize = 10.5f * d; tx.color = C.mut; c.drawText(L.t("ПЕРЕД"), cx, cy - r - 12 * d, tx)
        // голова: нос вперёд, уши по бокам
        pt.color = C.card2; c.drawCircle(cx, cy, 22 * d, pt); ps.color = C.mut; ps.strokeWidth = 1.5f * d; c.drawCircle(cx, cy, 22 * d, ps)
        pt.color = C.mut; c.drawCircle(cx, cy - 24 * d, 4 * d, pt); c.drawOval(cx - 27 * d, cy - 7 * d, cx - 20 * d, cy + 7 * d, pt); c.drawOval(cx + 20 * d, cy - 7 * d, cx + 27 * d, cy + 7 * d, pt)
        val nm = arrayOf("ПЛ", "ПП", "ЗЛ", "ЗП")
        for (i in 0..3) {
            lvS[i] += (Procs.hpLev[i] - lvS[i]) * 0.35
            val q = pos(i); val col = C.corner[i]; val mute = p.hpCorners[i].mute || (p.solo in 0..3 && p.solo != i)
            val lv = ((lvS[i] + 45) / 40).coerceIn(0.0, 1.0).toFloat()
            pt.color = (col and 0x00FFFFFF) or (if (mute) 0x18000000 else 0x40000000); c.drawCircle(q.x, q.y, (14 + 16 * lv) * d, pt)
            pt.color = if (mute) C.mut else col; c.drawCircle(q.x, q.y, 11 * d, pt)
            if (i == sel) { ps.color = Color.WHITE; ps.strokeWidth = 2.5f * d; c.drawCircle(q.x, q.y, 15 * d, ps) }
            ps.color = (col and 0x00FFFFFF) or 0x55000000; ps.strokeWidth = 1f * d; c.drawLine(cx, cy, q.x, q.y, ps)
            tx.textSize = 11.5f * d; tx.color = col; c.drawText(L.t(nm[i]), q.x, q.y - 20 * d, tx)
        }
        if (Procs.hpLev.any { it > -100 }) postInvalidateDelayed(60)
    }
    private var drag = -1; private var moved = false
    /** Поворот сцены: -1 — нет; 1 — одним пальцем по кольцу; 2 — двумя пальцами. rot0/ang0 — с чего начали. */
    private var turn = -1; private var rot0 = 0.0; private var ang0 = 0.0; private var lastTap = 0L
    /** Палец взял виртуальный динамик или крутит сцену (тогда страницу не прокручиваем). */
    val grabbing get() = drag >= 0 || turn > 0
    private fun angAt(x: Float, y: Float) = Math.toDegrees(atan2((width / 2f - x).toDouble(), (height / 2f - y).toDouble()))
    private fun ang2(e: MotionEvent) = Math.toDegrees(atan2((e.getX(1) - e.getX(0)).toDouble(), (e.getY(1) - e.getY(0)).toDouble()))
    private fun setRot(v: Double) { var r = ((v + 540) % 360) - 180; if (abs(r) < 3) r = 0.0; p.hpRot = r; moved = true; invalidate(); onMove?.invoke(false) }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { drag = (0..3).minByOrNull { val q = pos(it); hypot(q.x - e.x, q.y - e.y) } ?: -1; if (drag >= 0 && hypot(pos(drag).x - e.x, pos(drag).y - e.y) > 40 * d) drag = -1; moved = false; turn = -1
                val rr = hypot(e.x - width / 2f, e.y - height / 2f)
                // двойной тап по голове — всё на место: динамики и поворот
                if (drag < 0 && rr < 30 * d) { val now = System.currentTimeMillis(); if (now - lastTap < 350) { p.hpReset(); p.hpRot = 0.0; invalidate(); onMove?.invoke(true); lastTap = 0 } else lastTap = now }
                if (drag < 0 && abs(rr - R() * RING) < 22 * d) { turn = 1; rot0 = p.hpRot; ang0 = angAt(e.x, e.y) }
                parent?.requestDisallowInterceptTouchEvent(drag >= 0 || turn > 0); return true }
            MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount == 2) { if (drag >= 0 && moved) onMove?.invoke(true); drag = -1; turn = 2; rot0 = p.hpRot; ang0 = ang2(e); parent?.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_POINTER_UP -> if (turn == 2) { if (moved) onMove?.invoke(true); turn = 0; moved = false }
            MotionEvent.ACTION_MOVE -> if (turn == 1) setRot(rot0 + (angAt(e.x, e.y) - ang0)) else if (turn == 2 && e.pointerCount >= 2) setRot(rot0 + (ang2(e) - ang0)) else if (drag >= 0) {
                // динамик ставится куда угодно: свой угол и расстояние (ближе — громче); симметричная расстановка — ползунками
                val ang = Math.toDegrees(atan2((width / 2f - e.x).toDouble(), (height / 2f - e.y).toDouble()))
                val base = when (drag) { 0 -> p.hpFront; 1 -> -p.hpFront; 2 -> p.hpRear; else -> -p.hpRear } + p.hpRot
                p.hpOff[drag] = ((ang - base + 540) % 360) - 180
                p.hpDist[drag] = (hypot(e.x - width / 2f, e.y - height / 2f) / R()).toDouble().coerceIn(0.5, 1.6)
                if (abs(p.hpDist[drag] - 1) < 0.06) p.hpDist[drag] = 1.0      // у круга — «прилипает» к нему
                moved = true; invalidate(); onMove?.invoke(false)
            }
            MotionEvent.ACTION_UP -> { if (turn > 0) { if (moved) onMove?.invoke(true) } else if (drag >= 0) { if (moved) onMove?.invoke(true) else { sel = drag; invalidate(); onSel?.invoke(drag) } }; drag = -1; turn = -1 }
            MotionEvent.ACTION_CANCEL -> { if ((drag >= 0 || turn > 0) && moved) onMove?.invoke(true); drag = -1; turn = -1 }
        }
        return true
    }
    companion object { /** радиус кольца поворота — снаружи динамиков (они стоят на 1,0; дальше 1,6 не уходят) */ const val RING = 1.22f }
}

class SceneView(ctx: Context) : View(ctx) {
    lateinit var p: Params
    var sel = 0
    var onPick: ((Int) -> Unit)? = null
    var onHead: ((Boolean) -> Unit)? = null      // голову двигают (true — отпустили)
    private val d = resources.displayMetrics.density * Ui.k
    private val pt = Paint(Paint.ANTI_ALIAS_FLAG)
    private val names = arrayOf("ПЛ", "ПП", "ЗЛ", "ЗП")
    private var dragHead = false
    /** Один динамик с сайта тащат пальцем: id, x, z (м); true — отпустили. */
    var onOneMove: ((Int, Double, Double, Boolean) -> Unit)? = null
    private var oneDrag = -1; private var oneMoved = false; private var dx0 = 0f; private var dy0 = 0f
    private var x0 = -1.0; private var x1 = 1.0; private var z0 = -0.6; private var z1 = 3.0; private var sc = 100f; private var ox = 0f; private var oy = 0f

    private fun bounds() {
        // кузов — только по размерам машины и динамикам (не по голове): машина не растягивается, когда тянешь слушателя
        val cw = if (p.carW in 1.2..2.6) p.carW else 1.8
        val ax = p.allSpk.maxOfOrNull { abs(it.x) } ?: 0.0; val az0 = p.allSpk.minOfOrNull { it.z } ?: 9.0; val az1 = p.allSpk.maxOfOrNull { it.z } ?: 0.0
        val w = max(cw, 2 * (max(p.spk.maxOf { abs(it[0]) }, ax) + 0.12)); x0 = -w / 2; x1 = w / 2
        z0 = min(-0.45, min(p.spk.minOf { it[2] }, az0) - 0.3); z1 = max(max(p.spk.maxOf { it[2] }, az1) + 0.35, 2.0)
        // тема «DSP»: машина целиком — с капотом и багажником (чертёж в настоящих размерах)
        if (Dsp.on) { z0 = min(z0, -0.30); z1 = max(z1, max(3.35, p.siteHead[2] + 2.15)) }
        // место по бокам под подписи — не больше пятой части ширины (раньше 120 dp: на узком экране машина схлопывалась в точку)
        val pad = 16 * d; val side = min(64 * d, width * 0.12f)
        sc = min((width - 2 * side) / ((x1 - x0) * kx).toFloat(), (height - 2 * pad) / (z1 - z0).toFloat()).coerceAtLeast(8f)
        ox = width / 2f; oy = (height - (z1 - z0).toFloat() * sc) / 2f
    }
    /** «DSP»: схема чуть шире настоящей (как на эскизе). */
    private val kx get() = if (Dsp.on) Dsp.KX else 1.0
    private fun X(x: Double) = ox + (x * kx).toFloat() * sc
    private fun Y(z: Double) = oy + (z - z0).toFloat() * sc

    override fun onDraw(c: Canvas) {
        if (!::p.isInitialized) return
        bounds()
        if (Dsp.on) { Dsp.frame(c, width.toFloat(), height.toFloat(), d, pt); val cw = if (p.carW in 1.2..2.6) p.carW else 1.8
            c.save(); c.clipRect(0f, Y(z0), width.toFloat(), height.toFloat()); Dsp.carTheme(null)
            Dsp.car(c, { X(it) }, { Y(it) }, cw / 2 + 0.03, -1.25, z1 - 0.03, p.siteHead[2], abs(p.siteHead[0]).coerceIn(0.25, 0.55), p.siteHead[0] <= 0, z1 - p.siteHead[2] > 1.6, d, pt); c.restore() }
        else drawBody(c)
        speakersAndHead(c)
    }
    private fun drawBody(c: Canvas) {
        // кузов: колёса, корпус с покатым передом, стёкла, сиденья
        val bw = (X(x1) - X(x0)); val r0 = bw * 0.22f
        pt.style = Paint.Style.FILL; pt.color = C.line
        val ww = bw * 0.07f; val wl = (Y(z0 + 0.62) - Y(z0)).coerceAtLeast(10 * d)
        for (zz in doubleArrayOf(z0 + 0.25, z1 - 0.75)) for (xx in floatArrayOf(X(x0) - ww * 0.55f, X(x1) - ww * 0.45f))
            c.drawRoundRect(xx, Y(zz), xx + ww, Y(zz) + wl, ww / 2, ww / 2, pt)
        val body = Path().apply {
            moveTo(X(x0) + r0, Y(z0)); lineTo(X(x1) - r0, Y(z0)); quadTo(X(x1), Y(z0), X(x1), Y(z0) + r0)
            lineTo(X(x1), Y(z1) - r0 * 0.5f); quadTo(X(x1), Y(z1), X(x1) - r0 * 0.5f, Y(z1)); lineTo(X(x0) + r0 * 0.5f, Y(z1))
            quadTo(X(x0), Y(z1), X(x0), Y(z1) - r0 * 0.5f); lineTo(X(x0), Y(z0) + r0); quadTo(X(x0), Y(z0), X(x0) + r0, Y(z0)); close() }
        pt.color = C.bg2; c.drawPath(body, pt)
        pt.style = Paint.Style.STROKE; pt.strokeWidth = 2 * d; pt.color = C.line; c.drawPath(body, pt)
        // зеркала
        pt.style = Paint.Style.FILL; pt.color = C.line
        c.drawRoundRect(X(x0) - bw * 0.06f, Y(0.1), X(x0) + 2 * d, Y(0.22), 4 * d, 4 * d, pt); c.drawRoundRect(X(x1) - 2 * d, Y(0.1), X(x1) + bw * 0.06f, Y(0.22), 4 * d, 4 * d, pt)
        // стёкла: лобовое и заднее
        pt.color = (C.cyan and 0x00FFFFFF) or 0x30000000
        c.drawRoundRect(X(x0 + 0.1), Y(-0.05), X(x1 - 0.1), Y(0.2), 8 * d, 8 * d, pt)
        c.drawRoundRect(X(x0 + 0.14), Y(z1 - 0.2), X(x1 - 0.14), Y(z1 - 0.06), 6 * d, 6 * d, pt)
        // сиденья: передние по месту водителя с сайта, сзади диван
        pt.color = (C.mut and 0x00FFFFFF) or 0x2A000000
        val sz = p.siteHead[2]; val sx0 = abs(p.siteHead[0]).coerceIn(0.25, 0.55)
        for (sx in doubleArrayOf(-sx0, sx0)) c.drawRoundRect(X(sx - 0.24), Y(sz - 0.2), X(sx + 0.24), Y(sz + 0.32), 10 * d, 10 * d, pt)
        if (z1 - sz > 1.2) c.drawRoundRect(X(x0 + 0.15), Y(sz + 0.75), X(x1 - 0.15), Y(sz + 1.2), 10 * d, 10 * d, pt)
        // лобовое (z = 0)
        // (лобовое — стеклом выше)
        pt.style = Paint.Style.FILL; pt.color = C.mut; pt.textSize = 11 * d; pt.textAlign = Paint.Align.CENTER
        c.drawText(L.t("ПЕРЕД"), X(0.0), Y(z0) + 16 * d, pt)
    }
    private fun speakersAndHead(c: Canvas) {
        // все динамики машины (на канале их бывает 2–3): цвет — канал, размер и форма — как на сайте, динамики канала связаны проводком
        for (ch in SpkDraw.chains(p.allSpk)) SpkDraw.wire(c, pt, ch.map { X(it.x) to Y(it.z) }, SpkDraw.color(ch[0].ch), d)
        for ((n, s) in p.allSpk.withIndex()) { val ci = SpkDraw.chIdx(s.ch)
            SpkDraw.draw(c, pt, s, X(s.x), Y(s.z), sc, 4.5f * d, d, n == oneDrag, ci >= 0 && p.corners[ci].mute) }
        // лучи и центры каналов
        val cs = p.sound()
        for (i in 0..3) {
            if (!p.spkOk[i] || (!p.matrix4 && p.outCh != 4 && i >= 2)) continue
            val q = p.spk[i]; val col = C.corner[i]; val sx = X(q[0]); val sy = Y(q[2])
            pt.style = Paint.Style.STROKE; pt.strokeWidth = 1.3f * d; pt.color = (col and 0x00FFFFFF) or 0x99000000.toInt()
            if (Dsp.on) Dsp.route(c, sx, sy, X(p.head[0]), Y(p.head[2]), col, d, pt)
            else { pt.pathEffect = DashPathEffect(floatArrayOf(5 * d, 5 * d), 0f); c.drawLine(sx, sy, X(p.head[0]), Y(p.head[2]), pt); pt.pathEffect = null }
            val many = p.allSpk.any { SpkDraw.chIdx(it.ch) == i }
            if (Dsp.on && !many) { Dsp.speaker(c, sx, sy, 9 * d, 9 * d, col, 0f, sel == i, p.corners[i].mute, d, pt); pt.color = if (p.corners[i].mute) C.mut else col }
            else { pt.style = Paint.Style.FILL; pt.color = (col and 0x00FFFFFF) or (if (many) 0x1E000000 else 0x33000000); c.drawCircle(sx, sy, (if (sel == i) 26 else 18) * d, pt)
            pt.color = if (p.corners[i].mute) C.mut else col; if (!many) c.drawCircle(sx, sy, 10 * d, pt) else { pt.style = Paint.Style.STROKE; pt.strokeWidth = 2f * d; c.drawCircle(sx, sy, 6 * d, pt); pt.style = Paint.Style.FILL } }
            val right = q[0] > 0; val narrow = X(x0) < 70 * d   // узко (магнитола) — подписи под точкой, а не сбоку
            pt.textAlign = if (narrow) Paint.Align.CENTER else if (right) Paint.Align.LEFT else Paint.Align.RIGHT   // подписи — наружу от машины
            val tx = if (narrow) sx else sx + (if (right) 18 else -18) * d
            if (Dsp.on) pt.setShadowLayer(4 * d, 0f, 0f, 0xE0000000.toInt())   // «DSP»: подписи поверх чертежа — с тенью, читаются
            pt.textSize = 13 * d; pt.typeface = Typeface.DEFAULT_BOLD; c.drawText(L.t(names[i]), tx, sy - 16 * d, pt)
            pt.typeface = Typeface.DEFAULT; pt.color = C.text; pt.textSize = 11.5f * d
            val info = L.t(String.format(java.util.Locale.US, "%.2f мс · %.0f см", p.corners[i].ms, p.dist(i) * 100).replace('.', ','))
            // подпись «мс · см» всегда внутри вида (в «DSP» динамики стоят у самых краёв — на узкой карточке её обрезало)
            run { val tw = pt.measureText(info); val ax = when (pt.textAlign) { Paint.Align.LEFT -> tx.fitIn(2 * d, width - tw - 2 * d); Paint.Align.RIGHT -> tx.fitIn(tw + 2 * d, width - 2 * d); else -> tx.fitIn(tw / 2 + 2 * d, width - tw / 2 - 2 * d) }
                c.drawText(info, ax, sy + 26 * d, pt) }
            pt.clearShadowLayer()
        }
        // голова
        val hx = X(p.head[0]); val hy = Y(p.head[2])
        pt.textAlign = Paint.Align.CENTER
        if (Dsp.on) Dsp.listener(c, hx, hy, dragHead, d, pt)
        else { pt.color = (C.acc and 0x00FFFFFF) or 0x40000000; c.drawCircle(hx, hy, (if (dragHead) 34 else 26) * d, pt)
            pt.color = C.acc; c.drawCircle(hx, hy, 15 * d, pt)
            pt.textSize = 15 * d; c.drawText("🎧", hx, hy + 5 * d, pt) }
        pt.style = Paint.Style.FILL
        pt.color = Color.WHITE; pt.textSize = 11 * d
        c.drawText(L.t(if (dragHead) "веди пальцем" else "тяни голову"), hx, hy + 32 * d, pt)
        // сайт-место слушателя — пунктирное кольцо
        if (abs(p.siteHead[0] - p.head[0]) + abs(p.siteHead[2] - p.head[2]) > 0.03) {
            pt.style = Paint.Style.STROKE; pt.color = C.mut; pt.strokeWidth = 1.2f * d; pt.pathEffect = DashPathEffect(floatArrayOf(3 * d, 3 * d), 0f)
            c.drawCircle(X(p.siteHead[0]), Y(p.siteHead[2]), 14 * d, pt); pt.pathEffect = null; pt.style = Paint.Style.FILL
        }
        if (cs <= 0) return
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!::p.isInitialized) return false
        bounds()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragHead = hypot(e.x - X(p.head[0]), e.y - Y(p.head[2])) < 44 * d
                if (dragHead) { parent?.requestDisallowInterceptTouchEvent(true); invalidate() }
                else { oneDrag = -1; var bd = 24 * d; for ((n, s) in p.allSpk.withIndex()) { val dd = hypot(e.x - X(s.x), e.y - Y(s.z)); if (dd < bd && s.id >= 0) { bd = dd; oneDrag = n } }
                    dx0 = e.x; dy0 = e.y; oneMoved = false; if (oneDrag >= 0 && onOneMove != null) { parent?.requestDisallowInterceptTouchEvent(true); invalidate() } }
            }
            MotionEvent.ACTION_MOVE -> if (oneDrag >= 0 && onOneMove != null) {
                if (oneMoved || hypot(e.x - dx0, e.y - dy0) > 10 * d) { oneMoved = true; val s = p.allSpk[oneDrag]
                    onOneMove?.invoke(s.id, ((e.x - ox) / sc / kx).toDouble().coerceIn(x0, x1), ((e.y - oy) / sc + z0).coerceIn(z0, z1), false); invalidate() }
            } else if (dragHead) {
                p.head[0] = ((e.x - ox) / sc / kx).toDouble().coerceIn(x0 + 0.08, x1 - 0.08)
                p.head[2] = ((e.y - oy) / sc + z0).coerceIn(z0 + 0.08, z1 - 0.08)
                onHead?.invoke(false); invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (oneDrag >= 0 && oneMoved) { val s = p.allSpk[oneDrag]; oneDrag = -1; oneMoved = false; onOneMove?.invoke(s.id, s.x, s.z, true); invalidate(); return true }
                val tapped = oneDrag.takeIf { it >= 0 }?.let { SpkDraw.chIdx(p.allSpk[it].ch) } ?: -1; oneDrag = -1
                if (dragHead) { dragHead = false; onHead?.invoke(true); invalidate() }
                else if (e.actionMasked == MotionEvent.ACTION_UP && tapped >= 0) { sel = tapped; invalidate(); onPick?.invoke(tapped) }
                else if (e.actionMasked == MotionEvent.ACTION_UP) {
                    var best = -1; var bd = Float.MAX_VALUE
                    for (i in 0..3) { if (!p.spkOk[i] || (!p.matrix4 && p.outCh != 4 && i >= 2)) continue; val dd = hypot(X(p.spk[i][0]) - e.x, Y(p.spk[i][2]) - e.y); if (dd < bd) { bd = dd; best = i } }
                    if (best >= 0 && bd < 70 * d) { sel = best; invalidate(); onPick?.invoke(best) }
                }
            }
        }
        return true
    }
}

/** Браузер, который не засыпает: Android думает, что он всегда на экране — музыка и видео играют в фоне и при смене вкладок. */
class BgWebView(ctx: Context) : android.webkit.WebView(ctx) {
    override fun onWindowVisibilityChanged(visibility: Int) { if (visibility != View.GONE) super.onWindowVisibilityChanged(View.VISIBLE) }
    override fun onVisibilityChanged(changedView: View, visibility: Int) { super.onVisibilityChanged(changedView, View.VISIBLE) }
}


/** Фон кнопки + тонкая полоска цветов режимов у нижнего края (внутри кнопки — раскладка не меняется). */
class StripeOver(private val base: android.graphics.drawable.Drawable?, private val cols: IntArray, private val dens: Float) : android.graphics.drawable.Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun draw(c: Canvas) {
        base?.draw(c); val b = bounds; val h = 3f * dens; val inset = maxOf(8f * dens, b.width() * 0.14f); val gap = 2f * dens
        val w = (b.width() - 2 * inset - 2 * gap) / cols.size; val y = b.bottom - h - 3f * dens
        for ((i, col) in cols.withIndex()) { p.color = col; val x = b.left + inset + i * (w + gap); c.drawRoundRect(RectF(x, y, x + w, y + h), h / 2, h / 2, p) }
    }
    override fun onBoundsChange(b: Rect) { base?.bounds = b }
    override fun isStateful() = base?.isStateful == true
    override fun onStateChange(state: IntArray): Boolean = base?.setState(state) == true
    override fun setAlpha(a: Int) { base?.alpha = a; p.alpha = a }
    override fun setColorFilter(cf: ColorFilter?) { base?.colorFilter = cf }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    override fun getPadding(padding: Rect): Boolean = base?.getPadding(padding) ?: false
}

/** Мини-график «Пространства»: ранние отражения (штрихи) и хвост реверберации, повторы дилея — в цветах палитры. */
class SpaceMini(ctx: android.content.Context, private val s: Space, private val col: Int) : View(ctx) {
    private val d = resources.displayMetrics.density * Ui.k
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    // ползунки ниже меняют настройки — картинка перерисовывается сразу (раньше — только после выхода со страницы)
    private val tick = LiveTick(this, 60)
    override fun onAttachedToWindow() { super.onAttachedToWindow(); tick.start() }
    override fun onDetachedFromWindow() { tick.stop(); super.onDetachedFromWindow() }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val span = max(1.0, max(if (s.revOn) s.decay * 1.1 + s.pre / 1000 else 0.0, if (s.dlOn) s.dlMs / 1000 * 6 else 0.0)).coerceAtMost(8.0)
        fun x(t: Double) = (t / span * (w - 4 * d)).toFloat() + 2 * d
        fun y(db: Double) = (h - 3 * d) - ((db + 60) / 60).coerceIn(0.0, 1.0).toFloat() * (h - 8 * d)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1f * d; p.color = C.line; c.drawLine(0f, h - 3 * d, w, h - 3 * d, p)
        p.color = C.text; p.strokeWidth = 2f * d; c.drawLine(x(0.0), y(0.0), x(0.0), h - 3 * d, p)          // сам звук
        if (s.revOn) {
            val pre = s.pre / 1000; val path = Path(); p.color = col; p.style = Paint.Style.FILL; p.alpha = 70
            path.moveTo(x(pre), h - 3 * d); var t = pre; while (t < span) { path.lineTo(x(t), y(s.mix - 60 * (t - pre) / s.decay)); t += span / 120 }; path.lineTo(x(span), h - 3 * d); path.close(); c.drawPath(path, p)
            p.alpha = 255; p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d
            if (s.er > 0.02) for (j in 0 until 8) { val te = pre / 3 + (0.004 + (0.01 + 0.07 * s.size) * (j + 0.5) / 8); c.drawLine(x(te), h - 3 * d, x(te), y(s.mix + 20 * log10(s.er * 0.9 * exp(-j / 4.5) + 1e-3)), p) }
        }
        if (s.dlOn) { p.color = C.acc2; p.strokeWidth = 2.5f * d; var a = s.dlMix; var t = s.dlMs / 1000; var k = 0
            while (t < span && a > -60 && k < 30) { c.drawLine(x(t), h - 3 * d, x(t), y(a), p); a += if (s.fb > 0.01) 20 * log10(s.fb) else -99.0; t += s.dlMs / 1000; k++ } }
    }
}
