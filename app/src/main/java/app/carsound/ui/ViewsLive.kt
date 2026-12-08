package app.carsound

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import kotlin.math.*

/** Радиус для RadialGradient: в Android радиус ≤ 0 (вид ещё не разложен, 0×0, сворачивается анимацией) — исключение и падение
 *  приложения. Стресс-проверка видов на размерах 0×0…24×18 это ловила (машина на «Сцене», подсветки «DSP»). */
/** На сколько dp от кружочка палец ещё «берёт» его. Дальше — касание не трогает настройку, а прокручивает страницу
 *  (раньше графики компрессора, лимитера, «Баса» и эквалайзеры брали любое касание — страница не листалась, а настройка менялась). */
const val GRAB_DP = 30f
fun rgR(r: Float): Float = if (r > 0.5f) r else 0.5f
/** coerceIn, который не падает, когда места меньше, чем нужно подписи (узкий экран, крупный шрифт, вид сворачивается):
 *  тогда — середина между краями. Обычный coerceIn при min > max бросает исключение — в onDraw это падение приложения. */
/** Подпись в ширину [maxW]: сначала шрифт меньше (до [minTs]), потом обрезка с «…». Возвращает строку; размер — в [p]. */
fun fitText(s: String, maxW: Float, ts: Float, minTs: Float, p: Paint): String {
    p.textSize = ts; if (maxW <= 0f) return ""
    while (p.measureText(s) > maxW && p.textSize > minTs) p.textSize = maxOf(minTs, p.textSize - 0.5f)
    if (p.measureText(s) <= maxW) return s
    var e = s.length; while (e > 1 && p.measureText(s.substring(0, e).trimEnd() + "…") > maxW) e--
    return s.substring(0, e).trimEnd() + "…"
}
fun Float.fitIn(lo: Float, hi: Float): Float = if (hi < lo) (lo + hi) / 2 else if (this < lo) lo else if (this > hi) hi else this

// Живые части графиков: перерисовка (пока график виден), спектр с тем, что поджимается, «шарик» уровня, график лимитера баса.

/** Перерисовка графика ~25 раз в секунду, пока он на экране: ползунки двигают точки сразу, спектр и шарик живые.
 *  Свёрнутое приложение, закрытый экран или график за краем прокрутки — не рисует (батарея). */
class LiveTick(private val v: View, private val ms: Long = 40) : Runnable {
    private val r = Rect()
    override fun run() { if (!v.isAttachedToWindow) return
        if (v.windowVisibility == View.VISIBLE && v.getLocalVisibleRect(r)) v.invalidate(); v.postDelayed(this, ms) }
    fun start() { v.removeCallbacks(this); v.postDelayed(this, ms) }
    fun stop() { v.removeCallbacks(this) }
}

/** «Шарик» уровня на кривой: где сейчас звук на входе. Вверх — сразу, вниз — плавно (~30 дБ/с), без звука — гаснет. */
class LiveBall {
    var db = -120.0; private set
    var alpha = 0f; private set
    private var lastT = 0L
    fun update(v: Double?) {
        val now = System.nanoTime(); val dt = if (lastT == 0L) 0.04 else ((now - lastT) / 1e9).coerceIn(0.0, 0.2); lastT = now
        if (v == null || v < -100) { alpha = max(0f, alpha - (dt * 3).toFloat()); return }
        db = if (v > db || alpha <= 0f) v else max(v, db - 30.0 * dt); alpha = min(1f, alpha + (dt * 6).toFloat())
    }
    /** Нарисовать в точке (x, y); hot — сейчас поджимает (жёлтый/красный), иначе белый. */
    fun draw(c: Canvas, x: Float, y: Float, hot: Double, d: Float, p: Paint) {
        if (alpha <= 0.01f) return
        val col = if (hot > 6) C.red else if (hot > 0.3) C.yel else Color.WHITE
        val a = (alpha * 255).toInt()
        p.style = Paint.Style.FILL
        p.color = (col and 0x00FFFFFF) or ((a * 0x50 / 255) shl 24); c.drawCircle(x, y, 13 * d, p)
        p.color = (col and 0x00FFFFFF) or (a shl 24); c.drawCircle(x, y, 6 * d, p)
    }
}

/** Только живой звук: обработка шла недавно и звук не тишина. */
internal fun liveSound() = Rta.live() && android.os.SystemClock.uptimeMillis() - Procs.peakAt < 700 && Procs.peak > -70

/**
 * Полоса снизу графика: спектр музыки (как в эквалайзере) и поверх — сколько убирает динамика на каждой частоте.
 * Частоты — только те, на которые этот блок влияет: у баса 20–320 Гц, у общего компрессора и лимитера — весь звук.
 *  kind: "comp" — общий компрессор; "lim" — лимитер (+ «не упираться в потолок» и лимитер низа);
 *        "bass" — «Бас» целиком (компрессор и лимитер баса); "bassc" — только компрессор баса; "bassl" — только лимитер баса.
 */
/** АЧХ канала так, как её делает CornerChain (ФВЧ/ФНЧ, 10 полос, буст, мягкость верха), дБ — только для рисунка: что играет на канале. */
object ChanResp {
    fun db(c: Corner, f: Double, fs: Double = 48000.0): Double { var db = 0.0; val b = Biquad()
        fun pass(fc: Double, sl: Int, high: Boolean) { if (fc <= 0) return
            if (sl == 25) { b.pass(fs, fc, 0.7071, high); db += 2 * b.magDb(fs, f) }
            else if (sl >= 24) { b.pass(fs, fc, 0.5412, high); db += b.magDb(fs, f); b.pass(fs, fc, 1.3066, high); db += b.magDb(fs, f) }
            else { b.pass(fs, fc, 0.7071, high); db += b.magDb(fs, f) } }
        pass(c.hp, c.hpSl, true); pass(c.lp, c.lpSl, false)
        for (k in 0 until 10) if (abs(c.eq[k]) > 0.01 && OCT10[k] < fs * 0.45) { b.peaking(fs, OCT10[k], 1.41, c.eq[k]); db += b.magDb(fs, f) }
        if (abs(c.bb) > 0.01) { b.lowShelf(fs, c.bbHz.coerceIn(30.0, 200.0), c.bb.coerceIn(-12.0, 12.0)); db += b.magDb(fs, f) }
        if (c.soft > 0.05) { b.highShelf(fs, 5000.0, -c.soft.coerceIn(0.0, 12.0)); db += b.magDb(fs, f) }
        return db }
}
/** kind «chc» / «chl» — компрессор / лимитер канала ch; shape — АЧХ канала (спектр — того, что играет на этом канале). */
class SqueezeStrip(private val kind: String, private val ch: Int = -1, private val shape: ((Double) -> Double)? = null) {
    private val bassK = kind.startsWith("bass")
    private val fLo = 20.0; private val fHi = if (bassK) 320.0 else 20000.0
    private val n = 120; private val rta = RtaLayer(n, fine = bassK); private val shown = DoubleArray(n)
    private val pLine = Paint(Paint.ANTI_ALIAS_FLAG); private val pTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val pVal = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.LEFT; typeface = Typeface.DEFAULT_BOLD }
    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }; private val pEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var lastT = 0L
    private fun fAt(i: Int) = fLo * (fHi / fLo).pow(i / (n - 1.0))
    /** Доля полосы ниже раздела fc на частоте f (плавно, как фильтр 2-го порядка). */
    private fun below(f: Double, fc: Double) = 1.0 / (1.0 + (f / fc).pow(4))
    /** Сколько сейчас убирается на частоте f, дБ (≥ 0). */
    fun cut(f: Double): Double { val p = Engine.p
        return when (kind) {
            "comp" -> { if (!p.comp.on) 0.0 else if (p.comp.mb) { val b0 = Procs.compBand[0]; val b1 = Procs.compBand[1]; val b2 = Procs.compBand[2]
                    val lo = below(f, 160.0); val hi = 1 - below(f, 2500.0); b0 * lo + b2 * hi + b1 * (1 - lo) * (1 - hi) }
                else { val c = max(0.0, Procs.compRed)
                    // «Бас» со своим компрессором забирает низ себе: общий компрессор его не сжимает
                    if (p.bass.on && p.bass.cOn) c * (1 - below(f, p.bass.fc)) else c } }
            "lim" -> { if (!p.lim.on) 0.0 else Procs.limNow + max(0.0, Procs.guardDb) + Procs.bLimNow * below(f, 140.0) }
            // канал: сжимает весь свой сигнал — показываем там, где канал вообще играет (его фильтры пропускают)
            "chc", "chl" -> { val v = if (ch !in 0..3) 0.0 else if (kind == "chc") Procs.chRed[ch] else Procs.chLim[ch]
                if (v <= 0.0 || (shape != null && shape.invoke(f) < -24.0)) 0.0 else v }
            "bassc" -> if (!p.bass.on || !p.bass.cOn) 0.0 else max(0.0, Procs.bassRed) * below(f, p.bass.fc)
            "bassl" -> if (!p.bass.on || !p.bass.limOn) 0.0 else max(0.0, Procs.bassCut) * below(f, p.bass.fc)
            else -> { if (!p.bass.on) 0.0 else (max(0.0, Procs.bassRed) + max(0.0, Procs.bassCut)) * below(f, p.bass.fc) } } }
    /** Рисует в прямоугольнике l..r × t..b (подписи частот — внизу, внутри). */
    fun draw(c: Canvas, l: Float, t: Float, r: Float, b: Float, d: Float) {
        val now = System.nanoTime(); val dt = if (lastT == 0L) 0.04 else ((now - lastT) / 1e9).coerceIn(0.0, 0.2); lastT = now
        val bt = b - 16 * d; val y0 = t + (bt - t) * 0.12f
        fun x(f: Double) = (l + (r - l) * ln(f / fLo) / ln(fHi / fLo)).toFloat()
        fun y(db: Double) = (y0 + (bt - y0) * (db.coerceIn(0.0, 12.0) / 12.0)).toFloat()
        pFill.color = if (Skin.glass) 0x33000000 else C.bg2; c.drawRoundRect(l, t, r, bt, 8 * d, 8 * d, pFill)
        pLine.strokeWidth = d
        for (g in doubleArrayOf(0.0, 6.0, 12.0)) { pLine.color = if (g == 0.0) C.acc2 else C.line; c.drawLine(l, y(g), r, y(g), pLine) }
        pTxt.color = C.mut; pTxt.textSize = 9.5f * d
        val marks = if (bassK) doubleArrayOf(30.0, 50.0, 80.0, 120.0, 200.0) else doubleArrayOf(50.0, 100.0, 200.0, 500.0, 1000.0, 2000.0, 5000.0, 10000.0)
        for (f in marks) { pLine.color = C.line; c.drawLine(x(f), t, x(f), bt, pLine); c.drawText(fmtF(f), x(f), b - 3 * d, pTxt) }
        // канал: его фильтры и эквалайзер — пунктиром (ниже линии — тише, до −24 дБ), видно и без звука, где канал играет
        shape?.let { sh -> val pp = Path()
            for (i in 0 until n) { val xx = l + (r - l) * i / (n - 1f); val yy = (y0 + (bt - y0) * ((-sh(fAt(i))).coerceIn(0.0, 24.0) / 24.0)).toFloat(); if (i == 0) pp.moveTo(xx, yy) else pp.lineTo(xx, yy) }
            pEdge.color = (C.mut and 0x00FFFFFF) or 0xCC000000.toInt(); pEdge.strokeWidth = 1.5f * d; pEdge.pathEffect = android.graphics.DashPathEffect(floatArrayOf(5 * d, 4 * d), 0f)
            c.drawPath(pp, pEdge); pEdge.pathEffect = null
            pTxt.textAlign = Paint.Align.RIGHT; c.drawText(L.t("пунктир — фильтры и эквалайзер канала"), r - 6 * d, y0 - 3 * d, pTxt); pTxt.textAlign = Paint.Align.CENTER }
        rta.draw(c, { fAt(it) }, { l + (r - l) * it / (n - 1f) }, t, bt, C.acc, d, shape)
        // что поджимается: сразу вверх, вниз плавно (~15 дБ/с) — видно и короткие удары
        var mx = 0.0; var fMx = fLo; val live = liveSound()
        for (i in 0 until n) { val v = if (live) cut(fAt(i)) else 0.0; shown[i] = if (v >= shown[i]) v else max(v, shown[i] - 15.0 * dt); if (shown[i] > mx) { mx = shown[i]; fMx = fAt(i) } }
        pTxt.textAlign = Paint.Align.LEFT
        if (mx < 0.05) { c.drawText(L.t(if (live) "сейчас ничего не поджимается" else "нет звука"), l + 6 * d, y0 - 3 * d, pTxt); pTxt.textAlign = Paint.Align.CENTER; return }
        pTxt.textAlign = Paint.Align.CENTER
        val path = Path(); path.moveTo(l, y0); for (i in 0 until n) path.lineTo(l + (r - l) * i / (n - 1f), y(shown[i])); path.lineTo(r, y0); path.close()
        val col = if (mx > 6) C.red else C.yel
        pFill.color = (col and 0x00FFFFFF) or (0x55 shl 24); c.drawPath(path, pFill)
        val edge = Path(); for (i in 0 until n) { val xx = l + (r - l) * i / (n - 1f); if (i == 0) edge.moveTo(xx, y(shown[i])) else edge.lineTo(xx, y(shown[i])) }
        pEdge.color = col; pEdge.strokeWidth = 2f * d; c.drawPath(edge, pEdge)
        pVal.color = col; pVal.textSize = 11f * d; val txt = String.format("−%.1f ", mx).replace('.', ',') + L.t("дБ")
        val tx = (x(fMx) + 4 * d).coerceAtMost(r - pVal.measureText(txt) - 2 * d); c.drawText(txt, tx, (y(mx) + 13 * d).coerceAtMost(bt - 2 * d), pVal)
    }
}

/**
 * Лимитер баса на картинке — три части в одном окне, всё тянется пальцем:
 *  1) вход → выход: полка — потолок (вверх-вниз), точка колена — мягкость (влево — мягче, раньше начинает поджимать);
 *     шарик — где сейчас бас на входе;
 *  2) как лимитер отвечает на удар баса (сжатие во времени): точки — атака, удержание, отпускание (по времени, влево-вправо);
 *  3) спектр баса 20–320 Гц и сколько лимитер убирает сейчас.
 */
class BassLimGraph(ctx: Context) : View(ctx) {
    private val labRc = ArrayList<RectF>(6)
    var b = BassFx(); var onEdit: ((Boolean) -> Unit)? = null
    /** Спектр снизу (только если звук делает движок приложения). */
    var spec: SqueezeStrip? = null
    private val d = resources.displayMetrics.density * Ui.k
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private var grab = ""
    private val tick = LiveTick(this); private var rtaOn = false
    private val ball = LiveBall()
    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (spec != null) { Rta.attach(); rtaOn = true }; tick.start() }
    override fun onDetachedFromWindow() { if (rtaOn) { Rta.detach(); rtaOn = false }; tick.stop(); super.onDetachedFromWindow() }
    // разметка: слева подписи, части — сверху вниз
    private val l get() = 34 * d; private val r get() = width - 8 * d
    private val t1 get() = 8 * d; private val b1 get() = t1 + (height - specH - t1) * 0.56f          // вход → выход
    private val t2 get() = b1 + 38 * d; private val b2 get() = height - specH - 20 * d                // во времени
    private val specH get() = if (spec != null) 100 * d else 0f
    // 1) вход → выход: −24…+6 дБ (уровень баса относительно полной шкалы)
    private val lo = -24.0; private val hi = 6.0
    private fun X(db: Double) = (l + (r - l) * (db - lo) / (hi - lo)).toFloat()
    private fun Y(db: Double) = (b1 - (b1 - t1) * (db.coerceIn(lo, hi) - lo) / (hi - lo)).toFloat()
    private fun dbX(x: Float) = lo + (x - l) / (r - l) * (hi - lo)
    private fun dbY(y: Float) = lo + (b1 - y) / (b1 - t1) * (hi - lo)
    private fun ceilDb() = (if (b.ceil < -0.05) b.ceil else -1.0).coerceIn(-18.0, 0.0)
    private fun kneeDb() = b.limSoft.coerceIn(0.0, 100.0) / 100.0 * 12.0
    /** Статическая кривая — ровно как в BassProc: колено вокруг потолка, выше — ровно потолок. */
    private fun out(x: Double): Double { if (!b.limOn) return x; val c = ceilDb(); val k = kneeDb(); val over = x - c
        return when { k < 0.01 -> min(x, c); 2 * over <= -k -> x; 2 * over <= k -> x - (over + k / 2).pow(2) / (2 * k); else -> c } }
    // 2) во времени: удар баса выше потолка на 6 дБ длиной 80 мс; шкала времени — корень (атака в мс видна так же, как отпускание в сотни мс)
    private val burst = 80.0; private val over = 6.0; private val tMax = 1000.0
    private fun T(ms: Double) = (l + (r - l) * sqrt((ms / tMax).coerceIn(0.0, 1.0))).toFloat()
    private fun msT(x: Float) = ((x - l) / (r - l)).toDouble().coerceIn(0.0, 1.0).pow(2) * tMax
    private fun G(db: Double) = (t2 + (b2 - t2) * (db / (over + 1)).coerceIn(0.0, 1.0).toFloat())
    /** Сжатие во времени, дБ (≥ 0) — та же схема, что в BassProc: удержание от последнего пика, плавный спуск за «атаку»
     *  (постоянная — треть атаки), подъём — сразу за удержанием с «отпусканием». Считается заново, только когда ручки сдвинули. */
    private val dtMs = 0.25; private val grTab = DoubleArray((tMax / dtMs).toInt() + 2); private var grKey = ""
    private fun grAt(t: Double): Double {
        val key = "${b.limAtk}|${b.limHold}|${b.limRel}"
        if (key != grKey) { grKey = key
            val gTgt = 10.0.pow(-over / 20.0); val aK = exp(-dtMs / max(0.05, b.limAtk.coerceIn(0.5, 30.0) / 3.0)); val rK = exp(-dtMs / b.limRel.coerceIn(20.0, 500.0))
            val holdN = (b.limHold.coerceIn(0.0, 100.0) / dtMs).toInt(); var lg = 1.0; var lHold = 1.0; var hc = 0
            for (i in grTab.indices) { val need = if (i * dtMs < burst) gTgt else 1.0
                if (need <= lHold) { lHold = need; hc = holdN } else if (hc > 0) hc -= 1 else lHold = rK * lHold + (1 - rK)
                lg = if (lHold < lg) aK * lg + (1 - aK) * lHold else lHold
                grTab[i] = -20 * log10(lg.coerceIn(1e-6, 1.0)) } }
        val x = (t / dtMs).coerceIn(0.0, grTab.size - 1.001); val k = x.toInt(); val u = x - k
        return grTab[k] * (1 - u) + grTab[k + 1] * u }
    private fun handles(): List<Triple<String, Float, Float>> {
        val c = ceilDb(); val k = kneeDb(); val kx = c - k / 2
        val list = ArrayList<Triple<String, Float, Float>>()
        list.add(Triple("ceil", X(hi) - 10 * d, Y(c))); list.add(Triple("knee", X(kx), Y(out(kx))))
        val ta = b.limAtk.coerceIn(0.5, 30.0); list.add(Triple("atk", T(ta), G(grAt(ta))))
        val th = burst + b.limHold; list.add(Triple("hold", T(th), G(grAt(th))))
        val tr = burst + b.limHold + b.limRel; list.add(Triple("rel", T(tr), G(grAt(tr))))
        return list }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        p.style = Paint.Style.FILL; p.color = if (Skin.glass) 0x33000000 else C.bg2
        c.drawRoundRect(l, t1, r, b1, 10 * d, 10 * d, p); c.drawRoundRect(l, t2, r, b2, 10 * d, 10 * d, p)
        // 1) вход → выход
        p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = C.line; p.pathEffect = DashPathEffect(floatArrayOf(4 * d, 4 * d), 0f)
        c.drawLine(X(lo), Y(lo), X(hi), Y(hi), p); p.pathEffect = null
        for (g in doubleArrayOf(-18.0, -12.0, -6.0, 0.0)) { p.color = if (g == 0.0) C.acc2 else C.line; c.drawLine(l, Y(g), r, Y(g), p) }
        val cd = ceilDb(); val kd = kneeDb()
        if (b.limOn) { p.style = Paint.Style.FILL; p.color = (C.red and 0x00FFFFFF) or 0x22000000; c.drawRect(l, t1, r, Y(cd), p)
            if (kd > 0.05) { p.color = (C.yel and 0x00FFFFFF) or 0x1C000000; c.drawRect(X(cd - kd / 2), t1, X(min(hi, cd + kd / 2)), b1, p) } }
        val path = Path(); var x = lo; var first = true
        while (x <= hi + 1e-9) { val y = Y(out(x)); if (first) { path.moveTo(X(x), y); first = false } else path.lineTo(X(x), y); x += 0.25 }
        p.style = Paint.Style.STROKE; p.strokeWidth = 3 * d; p.color = if (b.limOn) C.acc else C.mut; c.drawPath(path, p)
        // шарик: бас на входе лимитера сейчас
        val inDb = if (b.on && b.limOn && liveSound()) Procs.bassLimIn else null
        ball.update(inDb); if (ball.alpha > 0.01f) { val bx = ball.db.coerceIn(lo, hi); ball.draw(c, X(bx), Y(out(bx)), Procs.bassCut, d, p) }
        p.style = Paint.Style.FILL; p.textSize = 10.5f * d; p.color = C.mut
        c.drawText(L.t("вход") + " −24", l + 4 * d, b1 + 13 * d, p); val r6 = "+6 " + L.t("дБ"); c.drawText(r6, r - p.measureText(r6) - 2 * d, b1 + 13 * d, p)
        for (g in intArrayOf(-18, -12, -6, 0)) c.drawText(if (g == 0) "0" else "−${-g}", 4 * d, Y(g.toDouble()) + 4 * d, p)
        p.color = C.text; p.textSize = 12 * d
        val lbl = L.t("потолок") + String.format(" %.1f ", cd).replace('.', ',').replace('-', '−') + L.t("дБ") + (if (kd > 0.05) " · " + L.t("колено") + String.format(" %.0f ", kd) + L.t("дБ") else "")
        c.drawText(lbl, l + 8 * d, (Y(cd) + 18 * d).fitIn(t1 + 14 * d, b1 - 6 * d), p)
        if (ball.alpha > 0.01f && Procs.bassCut > 0.05) { p.color = if (Procs.bassCut > 6) C.red else C.yel; val tt = L.t("сейчас") + String.format(" −%.1f ", Procs.bassCut).replace('.', ',') + L.t("дБ")
            c.drawText(tt, r - p.measureText(tt) - 8 * d, t1 + 16 * d, p) }
        // 2) во времени
        p.style = Paint.Style.FILL; p.color = (C.acc and 0x00FFFFFF) or 0x18000000; c.drawRect(T(0.0), t2, T(burst), b2, p)   // где идёт удар баса
        p.color = C.mut; p.textSize = 10 * d; c.drawText(L.t("удар"), T(burst * 0.55) - p.measureText(L.t("удар")) / 2, t2 + 14 * d, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = C.line
        for (ms in doubleArrayOf(10.0, 50.0, 100.0, 200.0, 500.0)) c.drawLine(T(ms), t2, T(ms), b2, p)
        p.color = C.acc2; c.drawLine(l, t2, r, t2, p)
        val tp = Path(); var i = 0; while (i <= 200) { val tt = (i / 200.0).pow(2) * tMax; val xx = T(tt); val yy = G(grAt(tt)); if (i == 0) tp.moveTo(xx, yy) else tp.lineTo(xx, yy); i++ }
        p.strokeWidth = 2.5f * d; p.color = if (b.limOn) C.yel else C.mut; c.drawPath(tp, p)
        p.style = Paint.Style.FILL; p.color = C.mut; p.textSize = 9.5f * d
        for (ms in intArrayOf(10, 50, 100, 200, 500)) c.drawText("$ms", T(ms.toDouble()) - 6 * d, b2 + 12 * d, p)
        c.drawText(L.t("мс"), r - 14 * d, b2 + 12 * d, p)
        p.textSize = 10.5f * d; p.color = C.text; val cap = L.t("сжатие во времени — удар баса на 6 дБ выше потолка")
        // узкая карточка (телефон, крупный шрифт, длинный перевод): подпись ужимается до 8,5, дальше — «…», а не уходит за край
        fitText(cap, r - l - 4 * d, 10.5f * d, 8.5f * d, p).let { c.drawText(it, l + 2 * d, t2 - 6 * d, p) }
        // ручки
        labRc.clear(); run { val ut = L.t("удар"); p.textSize = 10 * d; val ux = T(burst * 0.55) - p.measureText(ut) / 2; labRc.add(RectF(ux - 2 * d, t2 + 4 * d, ux + p.measureText(ut) + 2 * d, t2 + 17 * d)) }
        if (b.limOn && onEdit != null) { val names = mapOf("ceil" to "потолок", "knee" to "колено", "atk" to "атака", "hold" to "удержание", "rel" to "отпускание")
            for ((id, hx, hy) in handles()) {
                p.color = (C.acc and 0x00FFFFFF) or 0x40000000; c.drawCircle(hx, hy, (if (grab == id) 18 else 12) * d, p)
                p.color = if (id == "ceil") Color.WHITE else C.acc; c.drawCircle(hx, hy, 5 * d, p)
                if (id == "atk" || id == "hold" || id == "rel") { p.color = C.text; p.textSize = 10 * d; val tl = L.t(names[id] ?: id); val tw = p.measureText(tl)
                    // атака — подпись справа от точки (под ней — край окна), остальные — над точкой. Точки рядом (короткие атака и
                    // удержание, пресет «Рок») — подписи налезали друг на друга: тогда следующая встаёт под точкой, выше или правее
                    val cands = if (id == "atk") arrayOf(hx + 15 * d, (hy - 8 * d).fitIn(t2 + 26 * d, b2 - 4 * d), hx + 15 * d, hy + 20 * d, hx - tw / 2, hy - 24 * d)
                        else arrayOf(hx - tw / 2, (hy - 14 * d).fitIn(t2 + 12 * d, b2 - 16 * d), hx - tw / 2, hy + 24 * d, hx + 15 * d, hy + 4 * d, hx - tw / 2, hy - 28 * d)
                    var k = 0; var fx = 0f; var fy = 0f
                    while (k < cands.size) { val x = cands[k].fitIn(l + 2 * d, r - tw - 2 * d); val y = cands[k + 1].fitIn(t2 + 12 * d, b2 - 4 * d)
                        if (k == 0) { fx = x; fy = y }
                        val rc = RectF(x - 2 * d, y - 10 * d, x + tw + 2 * d, y + 3 * d)
                        if (labRc.none { RectF.intersects(it, rc) }) { fx = x; fy = y; labRc.add(rc); break }; k += 2 }
                    c.drawText(tl, fx, fy, p) } } }
        // 3) спектр баса
        spec?.draw(c, l, height - specH + 6 * d, r, height.toFloat(), d)
    }
    // палец взял кружочек не точно в центр — кружочек едет вместе с пальцем, без скачка на расстояние промаха
    private var offX = 0f; private var offY = 0f
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN || !(grab.isNotEmpty())) return touch(e)
        e.offsetLocation(offX, offY); try { return touch(e) } finally { e.offsetLocation(-offX, -offY) }
    }
    private fun touch(e: MotionEvent): Boolean {
        if (onEdit == null || !b.limOn) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (e.y > b2 + 6 * d) return false
                val inTop = e.y < (b1 + t2) / 2
                val cand = handles().filter { (id, _, _) -> if (inTop) id == "ceil" || id == "knee" else id != "ceil" && id != "knee" }
                // только кружочки (потолок, колено, атака, удержание, отпускание); мимо — страница листается
                val near = cand.minByOrNull { (_, hx, hy) -> hypot(e.x - hx, e.y - hy) }
                if (near == null || hypot(e.x - near.second, e.y - near.third) > GRAB_DP * d) return false
                grab = near.first; offX = near.second - e.x; offY = near.third - e.y; parent?.requestDisallowInterceptTouchEvent(true); invalidate(); return true }
            MotionEvent.ACTION_MOVE -> {
                when (grab) {
                    "ceil" -> b.ceil = (Math.round(dbY(e.y) * 2) / 2.0).coerceIn(-12.0, -0.5)
                    // точка колена — где лимитер начинает поджимать: потолок − колено/2; колено до 12 дБ = мягкость 100 %
                    "knee" -> { val k = (2 * (ceilDb() - dbX(e.x))).coerceIn(0.0, 12.0); b.limSoft = (Math.round(k / 12.0 * 20) * 5.0).coerceIn(0.0, 100.0) }
                    "atk" -> b.limAtk = (Math.round(msT(e.x) * 2) / 2.0).coerceIn(0.5, 30.0)
                    "hold" -> b.limHold = (Math.round((msT(e.x) - burst) / 5) * 5.0).coerceIn(0.0, 100.0)
                    "rel" -> b.limRel = (Math.round((msT(e.x) - burst - b.limHold) / 10) * 10.0).coerceIn(20.0, 500.0)
                    else -> return true
                }
                b.limP = ""; b.preset = ""; onEdit?.invoke(false); invalidate() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { val was = grab; grab = ""; invalidate(); if (was.isNotEmpty()) onEdit?.invoke(true) }
        }
        return true
    }
}

/**
 * Прокрутка страницы «Сцена» со сворачиваемой шапкой: у самого верха потянул вниз — шапка (заголовок, режимы) выезжает;
 * потянул вверх (страница не листается) или пролистал шапку за край — уезжает. Жесты, которые забрал элемент страницы
 * (тащат слушателя, ползунок, точку эквалайзера), шапку не трогают.
 */
class PullScroll(ctx: Context, private val d: Float) : android.widget.ScrollView(ctx) {
    /** «Сцена» на широком экране (магнитола): не влезает по высоте — второстепенные строки (подсказки) прячутся по порядку, пока
     *  страница не влезет целиком; стало просторнее (свернули шапку, спрятали шторку) — возвращаются. Страница листается, только если
     *  не влезает и без них. */
    var fitViews: List<View> = emptyList()
    /** Что мерить для подгонки (страница внутри FitFrame); по умолчанию — сам ребёнок. */
    var fitTarget: View? = null
    private val fitHidden = HashSet<View>()
    fun fitNow() {
        if (fitViews.isEmpty() || height <= 0 || width <= 0) return; val ch = fitTarget ?: getChildAt(0) ?: return
        val avail = height - paddingTop - paddingBottom; val ws = MeasureSpec.makeMeasureSpec(width - paddingLeft - paddingRight, MeasureSpec.EXACTLY)
        var changed = false
        for (v in fitHidden) if (v.visibility == View.GONE) { v.visibility = View.VISIBLE; changed = true }
        fitHidden.clear()
        fun need(): Int { ch.measure(ws, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)); return ch.measuredHeight }
        var n = need()
        for (v in fitViews) { if (n <= avail) break; if (v.visibility != View.VISIBLE) continue; v.visibility = View.GONE; fitHidden.add(v); changed = true; n = need() }
        if (changed) { fitDirty = true; requestLayout() }
    }
    // подгонка — до первого кадра: раньше она шла следующим сообщением (post), и на долю секунды была видна страница прежнего
    // размера, а потом она «прыгала» в меньшую (при входе на «Сцену» и при переключении вкладок). Теперь кадр с неподогнанной
    // страницей пропускается: подогнали → перекладка → рисуется уже готовая
    private val fitPre = object : android.view.ViewTreeObserver.OnPreDrawListener { override fun onPreDraw(): Boolean {
        runCatching { viewTreeObserver.removeOnPreDrawListener(this) }
        val ff = getChildAt(0) as? FitFrame; val s0 = ff?.scale
        fitNow(); ff?.let { f -> f.requestLayout(); f.measure(MeasureSpec.makeMeasureSpec(width - paddingLeft - paddingRight, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)) }
        return !(fitDirty || (ff != null && ff.scale != s0)).also { fitDirty = false } } }
    private var fitDirty = false
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh)
        if (fitViews.isNotEmpty() || getChildAt(0) is FitFrame) { runCatching { viewTreeObserver.removeOnPreDrawListener(fitPre) }; viewTreeObserver.addOnPreDrawListener(fitPre) } }
    /** true — потянули вниз у верха (показать), false — вверх (спрятать). */
    var onPull: ((Boolean) -> Unit)? = null
    var isOpen: () -> Boolean = { false }
    var onScrolled: ((Int, Int) -> Unit)? = null
    private var x0 = 0f; private var y0 = 0f; private var claimed = false; private var fired = false; private var atTop = false; private var swallow = false
    /** Шторка поверх страницы: потянули вниз у самого верха — шторка выезжает за пальцем (onPull тогда не нужен). */
    var shade: Shade? = null
    private var pulling = false; private var overSaved = -1
    /** Жест начался у самого верха при закрытой шторке: «растяжку» края Android 12+ на это время выключаем — вниз тянется шторка,
     *  а не страница (иначе первые миллиметры страница тянется, потом отскакивает — рывок). Конец жеста — как было. */
    private fun overOff() { if (overSaved < 0) { overSaved = overScrollMode; overScrollMode = OVER_SCROLL_NEVER } }
    private fun overBack() { if (overSaved >= 0) { overScrollMode = overSaved; overSaved = -1 } }
    override fun requestDisallowInterceptTouchEvent(dis: Boolean) { if (dis) claimed = true; super.requestDisallowInterceptTouchEvent(dis) }
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        val sh = shade
        if (sh != null) {
            if (pulling) { when (e.actionMasked) { MotionEvent.ACTION_MOVE -> sh.dragMove(e.rawY, e.eventTime)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { pulling = false; overBack(); sh.dragEnd() } }; return true }
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY; claimed = false; atTop = scrollY == 0; overBack(); if (atTop && !sh.open) overOff() }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { val r = super.dispatchTouchEvent(e); overBack(); return r }
                MotionEvent.ACTION_POINTER_DOWN -> claimed = true
                // порог больше обычного (16 dp): графики и схема салона успевают забрать свой жест (они забирают с касания или с 8 dp)
                MotionEvent.ACTION_MOVE -> if (!claimed && !sh.open && atTop && scrollY == 0) { val dy = e.rawY - y0; val dx = e.rawX - x0
                    if (dy > 16 * d && dy > 1.5f * abs(dx)) { val cancel = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }; super.dispatchTouchEvent(cancel); cancel.recycle()
                        pulling = true; sh.dragBegin(e.rawY, e.eventTime); return true } }
            }
            return super.dispatchTouchEvent(e)
        }
        // жест сработал — остаток жеста странице не отдаём (иначе «растяжка» края Android 12+ отпускается одновременно с шапкой — прыжок)
        if (swallow) { if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) swallow = false; return true }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY; claimed = false; fired = false; atTop = scrollY == 0 }
            MotionEvent.ACTION_POINTER_DOWN -> claimed = true
            MotionEvent.ACTION_MOVE -> if (!claimed && !fired) { val dy = e.rawY - y0; val dx = e.rawX - x0
                if (abs(dy) > 60 * d && abs(dy) > 2 * abs(dx)) {
                    // вверх у самого верха — свернуть (раньше только если страница не листается: на длинной странице свернуть можно было лишь «ручкой»);
                    // дальше вверх — обычная прокрутка
                    val open = if (dy > 0 && atTop && scrollY == 0 && !isOpen()) true else if (dy < 0 && isOpen() && atTop && scrollY == 0) false else null
                    if (open != null) { fired = true; val cancel = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }; super.dispatchTouchEvent(cancel); cancel.recycle(); swallow = true; onPull?.invoke(open); return true } } }
        }
        return super.dispatchTouchEvent(e)
    }
    override fun onScrollChanged(l: Int, t: Int, ol: Int, ot: Int) { super.onScrollChanged(l, t, ol, ot); onScrolled?.invoke(t, ot) }
}


/** Шторка «Сцены»: кнопки сверху (заголовок, режимы, карточка «DSP магнитолы») выезжают ПОВЕРХ страницы, как шторка Android, — в любом
 *  положении экрана. Страница под шторкой не двигается и не перестраивается: едет только сама шторка (сдвиг на видеокарте), поэтому плавно
 *  на любом экране. Раньше шапка была частью страницы и при сворачивании менялась её высота — каждый кадр страница раскладывалась
 *  заново (с подгонкой «Сцены» под экран — ещё и пересчитывала масштаб), отсюда рывки.
 *  Шторка идёт за пальцем: тянуть «ручку», тянуть вниз у верха страницы, тянуть вверх по шторке или по затемнению; отпустил — доезжает сама
 *  (быстрый жест — куда тянул, медленный — куда ближе). Тап по «ручке» — открыть/закрыть, тап по затемнению или «Назад» — закрыть.
 *  peek — высота «ручки»: видна всегда, страница начинается под ней. card — прокручиваемая часть с кнопками (если шторка выше экрана). */
class Shade(ctx: Context, private val d: Float, val peek: Int, val panel: View, private val card: View) : android.widget.FrameLayout(ctx) {
    private val scrim = View(ctx).apply { setBackgroundColor(0xFF000000.toInt()); alpha = 0f; visibility = GONE; isClickable = true
        setOnClickListener { if (!dragging) settle(false) } }
    var open = false; private set
    var onState: ((Boolean) -> Unit)? = null
    private val elev = 8 * d
    private var anim: android.animation.ValueAnimator? = null
    private var dragging = false; private var cand = false; private var p0 = 0f; private var yd = 0f
    private var x0 = 0f; private var y0 = 0f; private var vy = 0f; private var lastY = 0f; private var lastT = 0L
    private val slop = 12 * d
    init { addView(scrim, LayoutParams(-1, -1)); addView(panel, LayoutParams(-1, -2, android.view.Gravity.TOP)) }
    /** Шторка не выше 92 % экрана — остальное листается внутри неё. */
    override fun onMeasure(ws: Int, hs: Int) { super.onMeasure(ws, hs)
        if (measuredHeight > 0) panel.measure(MeasureSpec.makeMeasureSpec(measuredWidth, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec((measuredHeight * 0.92f).toInt(), MeasureSpec.AT_MOST)) }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) { super.onLayout(changed, l, t, r, b); if (!dragging && anim == null) put(if (open) 1f else 0f) }
    private fun travel() = (panel.height - peek).coerceAtLeast(1)
    /** 0 — закрыта (видна только «ручка»), 1 — открыта. */
    fun pos(): Float = (1f + panel.translationY / travel()).coerceIn(0f, 1f)
    private fun put(p: Float) { panel.translationY = -(1f - p) * travel(); scrim.alpha = 0.45f * p; scrim.visibility = if (p > 0.002f) VISIBLE else GONE
        card.elevation = elev * p }
    /** Сразу, без анимации (страница строится заново — шторка остаётся как была). */
    fun setOpenNow(o: Boolean) { anim?.cancel(); open = o; put(if (o) 1f else 0f) }
    /** Доехать до открытой/закрытой. Длительность — по оставшемуся пути, кривая «быстро → мягко» (как шторки Android). */
    fun settle(o: Boolean) {
        anim?.cancel(); if (open != o) { open = o; onState?.invoke(o) }
        val from = pos(); val to = if (o) 1f else 0f
        if (!isLaidOut || android.os.Build.FINGERPRINT == "robolectric" || abs(to - from) < 0.002f) { put(to); return }
        panel.setLayerType(LAYER_TYPE_HARDWARE, null)
        val a = android.animation.ValueAnimator.ofFloat(from, to)
        a.duration = (300 * abs(to - from)).toLong().coerceIn(140L, 300L)
        a.interpolator = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
        a.addUpdateListener { put(it.animatedValue as Float) }
        a.addListener(object : android.animation.AnimatorListenerAdapter() { override fun onAnimationEnd(x: android.animation.Animator) {
            if (anim === a) { anim = null; panel.setLayerType(LAYER_TYPE_NONE, null) } } })
        anim = a; a.start()
    }
    // ---- шторка за пальцем (сама и по просьбе страницы: потянули вниз у её верха) ----
    fun dragBegin(rawY: Float, t: Long) { anim?.cancel(); anim = null; dragging = true; p0 = pos(); yd = rawY; lastY = rawY; lastT = t; vy = 0f
        panel.setLayerType(LAYER_TYPE_HARDWARE, null); parent?.requestDisallowInterceptTouchEvent(true) }
    fun dragMove(rawY: Float, t: Long) { if (!dragging) return; put((p0 + (rawY - yd) / travel()).coerceIn(0f, 1f))
        val dt = (t - lastT).coerceAtLeast(1L); vy = 0.6f * ((rawY - lastY) * 1000f / dt) + 0.4f * vy; lastY = rawY; lastT = t }
    fun dragEnd() { if (!dragging) return; dragging = false; panel.setLayerType(LAYER_TYPE_NONE, null)
        val fl = 500 * d; val p = pos(); settle(if (vy > fl) true else if (vy < -fl) false else p > 0.5f) }
    /** Касание в видимой части шторки (закрыта — только «ручка»). */
    private fun inPanel(y: Float) = y < panel.bottom + panel.translationY
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = e.x; y0 = e.y; cand = open || inPanel(e.y)
                // шторка ещё едет — палец её ловит
                if (anim != null && inPanel(e.y)) { dragBegin(e.rawY, e.eventTime); return true } }
            MotionEvent.ACTION_MOVE -> if (cand && !dragging) { val dy = e.y - y0; val dx = e.x - x0
                if (abs(dy) > slop && abs(dy) > 1.5f * abs(dx)) {
                    val ok = if (open) dy < 0 && !(inPanel(y0) && card.canScrollVertically(1)) else dy > 0
                    if (ok) { cand = false; dragBegin(e.rawY, e.eventTime); return true } } }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> cand = false
        }
        return dragging
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!dragging) return super.onTouchEvent(e)
        when (e.actionMasked) { MotionEvent.ACTION_MOVE -> dragMove(e.rawY, e.eventTime); MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragEnd() }
        return true
    }
}

/** «Сцена по размеру экрана»: страница целиком уменьшается одинаково по ширине и высоте, чтобы влезть в экран по высоте без прокрутки.
 *  Ширина под уменьшение берётся больше (страница «шире»), поэтому после уменьшения она занимает весь экран, без пустых полос сбоку.
 *  Влезает и так — как было (карточки делят высоту по весам). Мельче minScale не уменьшает: тогда тоже как было — страница листается.
 *  Касания к уменьшенной странице Android пересчитывает сам (обычное преобразование вида). */
// не мельче 0,8: раньше страница ужималась до 0,6 — на магнитоле текст, переключатели и динамики салона становились слишком мелкими
// (не попасть пальцем). Не влезает и при 0,8 — страница просто листается
class FitFrame(ctx: Context, private val availH: () -> Int, private val minScale: Float = 0.8f) : android.view.ViewGroup(ctx) {
    var scale = 1f; private set
    override fun onMeasure(ws: Int, hs: Int) {
        val ch = getChildAt(0); val w = MeasureSpec.getSize(ws)
        val hh = if (MeasureSpec.getMode(hs) == MeasureSpec.UNSPECIFIED) availH() else MeasureSpec.getSize(hs)
        if (ch == null || w <= 0) { setMeasuredDimension(w, 0); return }
        fun natural(width: Int): Int { ch.measure(MeasureSpec.makeMeasureSpec(width.coerceAtLeast(1), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)); return ch.measuredHeight }
        var s = 1f
        if (hh > 0) { val h0 = natural(w)
            if (h0 > hh) { s = hh.toFloat() / h0; repeat(3) { s = (hh.toFloat() / natural((w / s).toInt()).coerceAtLeast(1)).coerceIn(0.05f, 1f) }
                if (s < minScale) s = 0f } }   // не влезает даже мельче — как было
        if (hh <= 0 || s == 0f) { scale = 1f; val n = natural(w); setMeasuredDimension(w, n); return }
        scale = s
        ch.measure(MeasureSpec.makeMeasureSpec((w / s).toInt(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec((hh / s).toInt(), MeasureSpec.EXACTLY))
        setMeasuredDimension(w, hh)
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val ch = getChildAt(0) ?: return
        ch.layout(0, 0, ch.measuredWidth, ch.measuredHeight); ch.pivotX = 0f; ch.pivotY = 0f; ch.scaleX = scale; ch.scaleY = scale
    }
}

/** Уровни «как звучат сейчас»: из истории Procs берётся снимок, момент звучания которого уже наступил. Плеер и петля считают звук
 *  наперёд (на буфер выхода, 0,2–0,3 с) и пачками — без этого ореолы и приборы опережали музыку и дёргались. */
object LiveLv {
    /** bands[4][3] (дБ полос), ch[4] (дБ пика каналов) — заполняет; false — звука нет (последний снимок отзвучал больше 0,4 с назад). */
    fun read(bands: Array<DoubleArray>?, ch: DoubleArray?): Boolean {
        val n = Procs.bandHistN; if (n == 0L) return false
        val now = System.nanoTime(); val cnt = minOf(n, 128L).toInt()
        if (now - Procs.bandHistT[((n - 1) and 127L).toInt()] > 400_000_000L) return false
        var k = -1
        for (j in 0 until cnt) { val i = ((n - 1 - j) and 127L).toInt(); if (Procs.bandHistT[i] <= now) { k = i; break } }
        if (k < 0) k = ((n - cnt) and 127L).toInt()
        val h = Procs.bandHist[k]
        if (bands != null) for (c in 0..3) for (b in 0..2) bands[c][b] = h[c * 3 + b]
        if (ch != null) for (c in 0..3) ch[c] = h[12 + c]
        return true
    }
}

/** Плавное значение 0…1 по времени кадра: вверх быстро (атака), вниз медленнее (спад) — без рывков при любой частоте кадров. */
class SmoothLv(n: Int, private val atk: Double = 0.04, private val rel: Double = 0.30) {
    val v = FloatArray(n); private var t = 0L
    /** true — что-то ещё светится/движется. */
    fun step(target: FloatArray): Boolean { val now = System.nanoTime(); val dt = if (t == 0L) 0.016 else ((now - t) / 1e9).coerceIn(0.0, 0.25); t = now; var on = false
        for (i in v.indices) { val g = target.getOrElse(i) { 0f }; val tau = if (g > v[i]) atk else rel; v[i] += ((g - v[i]) * (1 - Math.exp(-dt / tau))).toFloat(); if (v[i] < 0.002f) v[i] = 0f; if (v[i] > 0f || g > 0f) on = true }
        return on }
}
