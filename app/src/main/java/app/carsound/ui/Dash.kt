package app.carsound

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import kotlin.math.*

/** Элементы главного экрана тем «Стекло» и «Приборы» — рисуются кодом, по макету. */

/** Высота рисованного вида: задана точно — берём её; иначе (карточку меряют «по содержимому») — минимальная, а не «всё, что дали».
 *  Так вид в ряду с весом не раздувает карточку и не выдавливает соседний текст, а лишнее место получает уже потом, по весу. */
internal fun flexH(spec: Int, min: Int): Int = when (View.MeasureSpec.getMode(spec)) {
    View.MeasureSpec.EXACTLY -> View.MeasureSpec.getSize(spec)
    View.MeasureSpec.AT_MOST -> minOf(min, View.MeasureSpec.getSize(spec))
    else -> min }

/** Значки навигации (линейные, как на макете). */
class NavIcon(private val kind: String, var color: Int, private val d: Float, var sel: Boolean = false) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    override fun draw(c: Canvas) {
        val b = bounds; val s = minOf(b.width(), b.height()) / 24f; c.save(); c.translate(b.exactCenterX() - 12 * s, b.exactCenterY() - 12 * s); c.scale(s, s)
        // темы со своими фишками: значок на «подложке» темы (шар, спил, пузырь, арка со свечой, неон)
        if (Fx.on) { Fx.navIcon(c, kind, color, sel, s); c.restore(); return }
        p.color = color; p.strokeWidth = 2f; p.style = Paint.Style.STROKE
        fun dot(x: Float, y: Float, r: Float) { p.style = Paint.Style.FILL; c.drawCircle(x, y, r, p); p.style = Paint.Style.STROKE }
        // «Premium» (как на эскизе): линии тоньше; «Бас» — динамик в корпусе, «Пространство» — волны вверх и вниз, «Плеер» — контур
        if (Prem.on) { p.strokeWidth = 1.6f
            when (kind) {
                "bass" -> { c.drawRoundRect(3f, 3f, 21f, 21f, 4.5f, 4.5f, p); c.drawCircle(12f, 12f, 5.8f, p); c.drawCircle(12f, 12f, 2.6f, p); dot(6.2f, 6.2f, 0.9f); dot(17.8f, 6.2f, 0.9f); dot(6.2f, 17.8f, 0.9f); dot(17.8f, 17.8f, 0.9f); c.restore(); return }
                "space" -> { dot(12f, 12f, 1.7f); for (r in floatArrayOf(4.5f, 8.5f)) { c.drawArc(RectF(12 - r, 12 - r, 12 + r, 12 + r), 215f, 110f, false, p); c.drawArc(RectF(12 - r, 12 - r, 12 + r, 12 + r), 35f, 110f, false, p) }; c.restore(); return }
                "play" -> { path.rewind(); path.moveTo(7.5f, 4.5f); path.lineTo(19.5f, 12f); path.lineTo(7.5f, 19.5f); path.close(); c.drawPath(path, p); c.restore(); return }
                "dyn" -> { path.rewind(); path.moveTo(2f, 12.5f); path.lineTo(6.5f, 12.5f); path.lineTo(9f, 6f); path.lineTo(12.5f, 18.5f); path.lineTo(15f, 9.5f); path.lineTo(16.8f, 12.5f); path.lineTo(22f, 12.5f); c.drawPath(path, p); c.restore(); return }
                "scene" -> { dot(12f, 12f, 2.4f); c.drawArc(RectF(6f, 6f, 18f, 18f), 135f, 90f, false, p); c.drawArc(RectF(6f, 6f, 18f, 18f), -45f, 90f, false, p); c.drawArc(RectF(2f, 2f, 22f, 22f), 140f, 80f, false, p); c.drawArc(RectF(2f, 2f, 22f, 22f), -40f, 80f, false, p); c.restore(); return }
            } }
        when (kind) {
            "scene" -> { c.drawCircle(12f, 12f, 3f, p); c.drawArc(RectF(4f, 4f, 20f, 20f), 180f, 90f, false, p); c.drawArc(RectF(4f, 4f, 20f, 20f), 0f, 90f, false, p); c.drawArc(RectF(1.5f, 1.5f, 22.5f, 22.5f), 100f, 60f, false, p); c.drawArc(RectF(1.5f, 1.5f, 22.5f, 22.5f), 280f, 60f, false, p) }
            "eq" -> { for (x in floatArrayOf(5f, 12f, 19f)) c.drawLine(x, 4f, x, 20f, p); dot(5f, 14f, 2.4f); dot(12f, 8f, 2.4f); dot(19f, 15f, 2.4f) }
            "dyn" -> { path.rewind(); path.moveTo(3f, 17f); path.lineTo(8f, 8f); path.lineTo(12f, 14f); path.lineTo(15f, 10f); path.lineTo(21f, 17f); c.drawPath(path, p) }
            "q4" -> { for ((x, y) in listOf(3f to 3f, 14f to 3f, 3f to 14f, 14f to 14f)) c.drawRoundRect(x, y, x + 7f, y + 7f, 2f, 2f, p) }
            "play" -> { path.rewind(); path.moveTo(7f, 4f); path.lineTo(20f, 12f); path.lineTo(7f, 20f); path.close(); p.style = Paint.Style.FILL; c.drawPath(path, p) }
            "site" -> { c.drawCircle(12f, 12f, 9f, p); c.drawLine(3f, 12f, 21f, 12f, p); c.drawOval(8f, 3f, 16f, 21f, p) }
            "web" -> { c.drawCircle(12f, 12f, 9f, p); path.rewind(); path.moveTo(15.5f, 8.5f); path.lineTo(13.4f, 13.4f); path.lineTo(8.5f, 15.5f); path.lineTo(10.6f, 10.6f); path.close(); c.drawPath(path, p) }
            "bass" -> { c.drawCircle(12f, 12f, 9f, p); c.drawCircle(12f, 12f, 5f, p); dot(12f, 12f, 2f) }   // динамик: корзина, диффузор, колпачок
            "more" -> { dot(5f, 12f, 2f); dot(12f, 12f, 2f); dot(19f, 12f, 2f) }
            "space" -> { dot(5f, 12f, 2.2f); c.drawArc(RectF(1f, 6f, 13f, 18f), -45f, 90f, false, p); c.drawArc(RectF(-3f, 2f, 17f, 22f), -45f, 90f, false, p); c.drawArc(RectF(-7f, -2f, 21f, 26f), -45f, 90f, false, p) }
            "info" -> { c.drawCircle(12f, 12f, 9f, p); c.drawLine(12f, 11f, 12f, 16.5f, p); dot(12f, 7.6f, 1.3f) }
            else -> { c.drawCircle(12f, 12f, 3f, p); for (a in 0 until 8) { val t = a * PI / 4; c.drawLine((12 + 7 * cos(t)).toFloat(), (12 + 7 * sin(t)).toFloat(), (12 + 10 * cos(t)).toFloat(), (12 + 10 * sin(t)).toFloat(), p) } }
        }
        c.restore()
    }
    override fun getIntrinsicWidth() = (22 * d).toInt(); override fun getIntrinsicHeight() = (22 * d).toInt()
    override fun setAlpha(a: Int) {}; override fun setColorFilter(f: ColorFilter?) {}
    @Deprecated("") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Салон сверху по настоящим размерам: кузов, лобовое со «сценой», 4 динамика на своих местах, слушатель и лучи к динамикам.
 *  Слушателя можно тащить пальцем — задержки пересчитываются на ходу. Тап по динамику — его канал. */
class CarView(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density * Ui.k
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val rc = RectF(); private val path = Path()
    /** Геометрия в метрах: x — поперёк (− слева), z — от лобового назад. */
    var carW = 1.8; var zMax = 3.0
    val spk = Array(4) { DoubleArray(2) }; var hx = -0.37; var hz = 1.18
    var canDrag = true
    var onSpeaker: ((Int) -> Unit)? = null
    /** Выбранный динамик (его эквалайзер сейчас на экране), −1 — общий. */
    var sel = -1
    /** Слушателя двигают: x, z в метрах; true — палец отпущен. */
    var onHead: ((Double, Double, Boolean) -> Unit)? = null
    var mute = BooleanArray(4); var levels = DoubleArray(4) { -120.0 }
    // ореолы динамиков — от своей полосы своего канала (Procs.chBand): саб — низ, пищалка — верх, коаксиал — всё, мидбас — низ и середина.
    // У каждой полосы своя шкала (медленный максимум, спадает ~1 дБ/с): верх тише низа на 10–20 дБ — без своей шкалы пищалки едва светились бы
    private val bMax = Array(4) { DoubleArray(3) { -40.0 } }; private val bLv = Array(4) { FloatArray(3) }; private var bT = 0L
    private val bNow = Array(4) { DoubleArray(3) { -120.0 } }
    private fun updBands() { val now = android.os.SystemClock.uptimeMillis(); val dt = if (bT == 0L) 0.0 else ((now - bT) / 1000.0).coerceIn(0.0, 1.0); bT = now
        // полосы «как звучат сейчас» (LiveLv): встроенный плеер считает звук наперёд и пачками — ореолы брали уровни раньше звука
        val fresh = LiveLv.read(bNow, null)
        for (k in 0..3) for (b in 0..2) { val v = if (fresh) bNow[k][b] else -120.0; val m = bMax[k]
            m[b] = if (v > m[b]) v else maxOf(v, m[b] - dt).coerceAtLeast(-60.0)
            bLv[k][b] = if (v < -70 || (k < mute.size && mute[k])) 0f else ((v - (m[b] - 24)) / 24).coerceIn(0.0, 1.0).toFloat() } }   // окно 24 дБ: удары бочки и тарелки видно пульсом
    /** Насколько «играет» динамик s (0…1) — по его типу и каналу. */
    private fun bandsFresh() = System.nanoTime() - Procs.bandT < 400_000_000L
    private val bProbe = Array(4) { DoubleArray(3) }
    private fun spkLv(s: Params.Spk, ci: Int): Float = when {
        s.type == "sub" -> if (ci >= 0) bLv[ci][0] else maxOf(maxOf(bLv[0][0], bLv[1][0]), maxOf(bLv[2][0], bLv[3][0]))   // саб на своём выходе — бас всех каналов
        ci < 0 -> 0f
        s.type == "tw" -> bLv[ci][2]
        s.coax -> maxOf(bLv[ci][0], maxOf(bLv[ci][1], bLv[ci][2]))
        else -> maxOf(bLv[ci][0], bLv[ci][1]) }
    private fun chLv(i: Int): Float = maxOf(bLv[i][0], maxOf(bLv[i][1], bLv[i][2]))
    /** Кадры «Сцены» в секунду — для замера нагрузки (Настройки → Движок). */
    companion object { @Volatile var fps = 0; private var fN = 0; private var fT = 0L
        private fun fpsTick() { val now = android.os.SystemClock.uptimeMillis(); fN++; if (fT == 0L) fT = now; if (now - fT >= 1000) { fps = (fN * 1000 / (now - fT)).toInt(); fN = 0; fT = now } }
        /** «Сцену» не рисуют дольше 1,5 с — кадров нет. */
        fun fpsNow(): Int = if (android.os.SystemClock.uptimeMillis() - fT > 1500) 0 else fps }
    /** Совместимость: схема теперь всегда сама себя перерисовывает, пока играет музыка. */
    var selfAnim = false
    // ореолы — в реальном времени, ~30 кадров/с (как спектр на графиках), только пока играет музыка и схему видно; в тишине — проверка
    // раз в 0,25 с (батарея). Раньше схему перерисовывала страница раз в 0,4 с — ореолы прыгали «стоп-кадром»
    private val visR = android.graphics.Rect()
    private val anim = object : Runnable { override fun run() { if (!isAttachedToWindow) return
        val on = (LiveLv.read(bProbe, null) && bProbe.any { r -> r.any { it > -70 } }) || bLv.any { r -> r.any { it > 0.01f } }
        if (on && windowVisibility == View.VISIBLE && getLocalVisibleRect(visR)) invalidate()
        postDelayed(this, if (on) 33L else 250L) } }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); removeCallbacks(anim); postDelayed(anim, 33L) }
    override fun onDetachedFromWindow() { removeCallbacks(anim); stBmp?.recycle(); stBmp = null; stKey = ""; super.onDetachedFromWindow() }
    /** Динамик тащат пальцем: номер, x, z в метрах; true — отпустили. Без движения — это нажатие (выбор канала). */
    var onSpkMove: ((Int, Double, Double, Boolean) -> Unit)? = null
    private var spkDrag = -1; private var spkMoving = false
    /** Все динамики с сайта (на канале их бывает 2–3: мидбас, коаксиал, пищалка, саб): рисуются по размеру, каждый тянется пальцем. */
    var all: List<Params.Spk> = emptyList()
    /** Тащат один динамик: id сайта, x, z (м); true — отпустили. */
    var onOneMove: ((Int, Double, Double, Boolean) -> Unit)? = null
    private var oneDrag = -1
    // тема «DSP»: машина целиком (капот, багажник, зеркала) в настоящих пропорциях — своя раскладка метров по экрану
    // видно от приборной панели до заднего бампера (капот срезан краем, как на эскизе): так машина крупнее
    private val dZF = -1.25; private val dZT = -0.30; private val dZR get() = zMax + 0.40; private fun dHalf() = carW / 2 + 0.03; private fun dSpan() = 2 * (dHalf() * Dsp.KX + 0.18)
    private fun pxPerM(b: RectF) = if (carDsp) (b.width() / dSpan() * Dsp.KX).toFloat() else (b.width() * 0.5f * 0.80f / (carW / 2)).toFloat()
    /** Пиксели → метры (обратное к px/pz). */
    private fun xOf(b: RectF, x: Float): Double = if (carDsp) ((x - b.centerX()) / (b.width() / 2)).toDouble() * dSpan() / 2 / Dsp.KX else ((x - b.centerX()) / (b.width() * 0.5f * 0.80f)).coerceIn(-1f, 1f) * (carW / 2)
    private fun zOf(b: RectF, y: Float): Double = if (carDsp) dZT + ((y - b.top) / b.height()).toDouble() * (dZR - dZT) else ((((y - b.top) / b.height()) - 0.10f) / 0.84f).toDouble() * zMax
    private fun nearOne(b: RectF, x: Float, y: Float): Int { var best = -1; var bd = 26 * d
        for ((k, s) in all.withIndex()) { val dd = hypot(x - px(b, s.x), y - pz(b, s.z)); if (dd < bd) { bd = dd; best = k } }; return best }
    private var drag = false; private var downX = 0f; private var downY = 0f
    /** Наушники: вместо машины — голова и 4 виртуальных динамика (их можно тащить), тап — выбор канала. */
    var hpInner: HpView? = null
    override fun onMeasure(w: Int, h: Int) { setMeasuredDimension(getDefaultSize(suggestedMinimumWidth, w), flexH(h, (150 * d).toInt())) }
    private fun box(): RectF { val w = width.toFloat(); val h = height.toFloat()
        if (carDsp) { val ar = (dSpan() / (dZR - dZT)).toFloat(); val bw = minOf(w * 0.92f, h * 0.97f * ar); val bh = bw / ar; rc.set((w - bw) / 2, (h - bh) / 2, (w + bw) / 2, (h + bh) / 2); return rc }
        val bw = minOf(w * 0.88f, h * 0.62f); val bh = minOf(h * 0.96f, bw / 0.56f); rc.set((w - bw) / 2, (h - bh) / 2, (w + bw) / 2, (h + bh) / 2); return rc }
    private fun px(b: RectF, x: Double) = if (carDsp) (b.centerX() + x * Dsp.KX / (dSpan() / 2) * b.width() / 2).toFloat() else (b.centerX() + (x / (carW / 2)).coerceIn(-1.0, 1.0) * b.width() * 0.5 * 0.80).toFloat()
    private fun pz(b: RectF, z: Double) = if (carDsp) (b.top + (z - dZT) / (dZR - dZT) * b.height()).toFloat() else (b.top + (0.10 + 0.84 * (z / zMax).coerceIn(0.0, 1.0)) * b.height()).toFloat()
    /** Машина во всех темах — как в «DSP» (кузов, кресла, панель, руль), в цветах своей темы; раскладка метров — тоже как в «DSP». */
    private val carDsp = true
    // неподвижное (рамка темы, свечение, машина) рисуется один раз в картинку, кадр — картинка + динамики, ореолы, слушатель.
    // Раньше машина (сотни кривых, градиенты, тени) перерисовывалась 30 раз в секунду, пока играет музыка
    private var stBmp: Bitmap? = null; private var stKey = ""
    private fun staticKey(w: Int, h: Int) = "$w×$h|${Skin.key}|${Dsp.on}|${Fx.on}|${Fx.k}|${C.acc}|${C.mut}|${C.card}|${C.line}|${C.text}|${hx <= 0.05}|${zMax >= 2.4}|$carW|$zMax|$d"
    private fun drawStatic(c: Canvas, b: RectF, w: Float, h: Float) {
        if (Dsp.on) { Dsp.frame(c, w, h, d, p); Dsp.carTheme(null)
            c.save(); c.clipRect(0f, b.top, w, h); Dsp.car(c, { px(b, it) }, { pz(b, it) }, dHalf(), dZF, dZR - 0.02, 1.18, 0.37, hx <= 0.05, zMax >= 2.4, d, p); c.restore(); return }
        val cx = b.centerX()
        if (Fx.on) Fx.sceneFrame(c, b, w, h, d)
        if (!Fx.on || Fx.k == "dark") { p.style = Paint.Style.FILL; p.color = Color.BLACK; p.shader = RadialGradient(cx, b.top + b.height() * 0.15f, rgR(b.width() * 0.5f), (C.acc and 0x00FFFFFF) or 0x8C000000.toInt(), C.acc and 0x00FFFFFF, Shader.TileMode.CLAMP)
            c.save(); c.scale(1f, 0.42f, cx, b.top + b.height() * 0.15f); c.drawCircle(cx, b.top + b.height() * 0.15f, b.width() * 0.5f, p); c.restore(); p.shader = null }
        Dsp.carTheme(Skin.mix(C.mut, 1.1f), C.acc, C.card)
        try { c.save(); c.clipRect(0f, b.top, w, h); Dsp.car(c, { px(b, it) }, { pz(b, it) }, dHalf(), dZF, dZR - 0.02, 1.18, 0.37, hx <= 0.05, zMax >= 2.4, d, p); c.restore() }
        finally { Dsp.carTheme(null) }
    }
    private fun staticLayer(c: Canvas, b: RectF) {
        val w = width; val h = height
        if (w <= 1 || h <= 1) return   // ещё не измерен (0×0, 1×1): рисовать нечего, а контуры сцены из нулевых размеров ломали путь
        val k = staticKey(w, h)
        if (k != stKey || stBmp == null) { stBmp?.recycle(); stBmp = null
            val bm = runCatching { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) }.getOrNull()
            if (bm == null) { drawStatic(c, b, w.toFloat(), h.toFloat()); return }
            drawStatic(Canvas(bm), RectF(b), w.toFloat(), h.toFloat()); stBmp = bm; stKey = k }
        c.drawBitmap(stBmp!!, 0f, 0f, null)
    }
    override fun onDraw(c: Canvas) {
        fpsTick()
        hpInner?.let { v -> if (v.width != width || v.height != height) v.layout(0, 0, width, height); v.sel = sel.coerceAtLeast(-1); v.draw(c); if (Procs.hpLev.any { it > -100 }) postInvalidateDelayed(60); return }
        updBands()
        if (Dsp.on) { drawDsp(c); return }
        val b = RectF(box())
        staticLayer(c, b)
        val lx = px(b, hx); val ly = pz(b, hz)
        if (all.isNotEmpty()) {
            // все динамики: проводок между динамиками канала, лучи от центра канала к слушателю, сами динамики по размеру
            for (ch in SpkDraw.chains(all)) SpkDraw.wire(c, p, ch.map { px(b, it.x) to pz(b, it.z) }, SpkDraw.color(ch[0].ch), d)
            for (i in 0..3) { if (all.none { SpkDraw.chIdx(it.ch) == i }) continue; val x = px(b, spk[i][0]); val y = pz(b, spk[i][1]); val col = if (mute[i]) C.mut else C.corner[i]
                p.style = Paint.Style.STROKE; p.color = (col and 0x00FFFFFF) or 0x55000000; p.pathEffect = DashPathEffect(floatArrayOf(3 * d, 4 * d), 0f); p.strokeWidth = d; c.drawLine(x, y, lx, ly, p); p.pathEffect = null }
            val k = pxPerM(b)
            for ((n, s) in all.withIndex()) { val ci = SpkDraw.chIdx(s.ch); val lv = spkLv(s, ci)
                val x = px(b, s.x); val y = pz(b, s.z)
                if (lv > 0.05f) { p.style = Paint.Style.FILL; p.color = (SpkDraw.color(s.ch) and 0x00FFFFFF) or ((0x30 * lv).toInt() shl 24); c.drawCircle(x, y, (10 + 10 * lv) * d, p) }
                SpkDraw.draw(c, p, s, x, y, k, 4.5f * d, d, ci >= 0 && ci == sel || n == oneDrag, ci >= 0 && mute[ci]) }
        } else
        for (i in 0..3) {
            val x = px(b, spk[i][0]); val y = pz(b, spk[i][1]); val col = if (mute[i]) C.mut else C.corner[i]
            p.style = Paint.Style.STROKE; p.color = (col and 0x00FFFFFF) or 0x55000000; p.pathEffect = DashPathEffect(floatArrayOf(3 * d, 4 * d), 0f); p.strokeWidth = d; c.drawLine(x, y, lx, ly, p); p.pathEffect = null
            val lv = chLv(i)
            if (i == sel) { p.style = Paint.Style.STROKE; p.strokeWidth = 3f * d; p.color = Color.WHITE; p.setShadowLayer(10 * d, 0f, 0f, col); c.drawCircle(x, y, 22 * d, p); p.clearShadowLayer() }
            if (Fx.on && Fx.speaker(c, x, y, col, lv, d)) continue
            p.strokeWidth = 1.5f * d; p.color = (col and 0x00FFFFFF) or 0x30000000; c.drawCircle(x, y, (15 + 8 * lv) * d, p); p.color = (col and 0x00FFFFFF) or 0x50000000; c.drawCircle(x, y, (11 + 4 * lv) * d, p)
            p.style = Paint.Style.FILL; p.color = col; if (Skin.cockpit) p.setShadowLayer(6 * d, 0f, 0f, col); c.drawCircle(x, y, 7.5f * d, p); p.clearShadowLayer(); p.color = 0x99000000.toInt(); c.drawCircle(x, y, 2.6f * d, p)
        }
        // слушатель: кольцо побольше, когда его тащат
        if (Fx.on && Fx.head(c, lx, ly, drag, d)) return
        p.style = Paint.Style.FILL; p.color = (C.acc and 0x00FFFFFF) or 0x30000000; c.drawCircle(lx, ly, (if (drag) 24 else 17) * d, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 2f * d; p.color = C.acc; c.drawCircle(lx, ly, 11 * d, p); p.style = Paint.Style.FILL; c.drawCircle(lx, ly, 4.5f * d, p)
    }
    /** Тема «DSP»: чертёж машины, светящиеся динамики, пунктирные трассы к слушателю, слушатель — человек на сиденье. */
    private fun drawDsp(c: Canvas) {
        val b = RectF(box()); staticLayer(c, b)
        val lx = px(b, hx); val ly = pz(b, hz)
        if (all.isNotEmpty()) {
            for (ch in SpkDraw.chains(all)) SpkDraw.wire(c, p, ch.map { px(b, it.x) to pz(b, it.z) }, SpkDraw.color(ch[0].ch), d)
            for (i in 0..3) { if (all.none { SpkDraw.chIdx(it.ch) == i }) continue; Dsp.route(c, px(b, spk[i][0]), pz(b, spk[i][1]), lx, ly, if (mute[i]) C.mut else C.corner[i], d, p) }
            val k = pxPerM(b)
            for ((n, s) in all.withIndex()) { val ci = SpkDraw.chIdx(s.ch); val lv = spkLv(s, ci)
                val x = px(b, s.x); val y = pz(b, s.z)
                if (lv > 0.05f) { p.style = Paint.Style.FILL; p.color = (SpkDraw.color(s.ch) and 0x00FFFFFF) or ((0x40 * lv).toInt() shl 24); c.drawCircle(x, y, (10 + 12 * lv) * d, p) }
                SpkDraw.draw(c, p, s, x, y, k, 5.5f * d, d, ci >= 0 && ci == sel || n == oneDrag, ci >= 0 && mute[ci]) }
        } else for (i in 0..3) { val x = px(b, spk[i][0]); val y = pz(b, spk[i][1]); val col = C.corner[i]
            Dsp.route(c, x, y, lx, ly, if (mute[i]) C.mut else col, d, p)
            Dsp.speaker(c, x, y, 10.5f * d, 10.5f * d, col, chLv(i), i == sel, mute[i], d, p) }
        Dsp.listener(c, lx, ly, drag, d, p)
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        // наушники: страница прокручивается, если палец не взял виртуальный динамик (раньше схема держала любое касание)
        hpInner?.let { v -> val r = v.onTouchEvent(e); if (e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_POINTER_DOWN) parent?.requestDisallowInterceptTouchEvent(v.grabbing); invalidate(); return r }
        val b = RectF(box())
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; spkMoving = false
                drag = canDrag && hypot(e.x - px(b, hx), e.y - pz(b, hz)) < 34 * d
                oneDrag = if (drag || all.isEmpty()) -1 else nearOne(b, e.x, e.y)
                if (oneDrag >= 0) { if (canDrag && onOneMove != null) parent?.requestDisallowInterceptTouchEvent(true); invalidate(); return true }
                // не слушатель — может быть динамик: нажатие выберет его, а движение пальцем — сдвинет
                spkDrag = if (drag) -1 else (0..3).filter { hypot(e.x - px(b, spk[it][0]), e.y - pz(b, spk[it][1])) < 30 * d }.minByOrNull { hypot(e.x - px(b, spk[it][0]), e.y - pz(b, spk[it][1])) } ?: -1
                // держим палец только когда тащим слушателя или подвижный динамик; просто нажать на динамик (открыть его окно) — прокрутке не мешает
                if (drag || (spkDrag >= 0 && canDrag && onSpkMove != null)) parent?.requestDisallowInterceptTouchEvent(true)
                if (drag || spkDrag >= 0) invalidate(); return true }
            MotionEvent.ACTION_MOVE -> if (oneDrag >= 0) {
                if (canDrag && onOneMove != null && (spkMoving || hypot(e.x - downX, e.y - downY) > 10 * d)) { spkMoving = true; val s = all[oneDrag]
                    val x = xOf(b, e.x).coerceIn(-carW / 2, carW / 2); val z = zOf(b, e.y).coerceIn(0.0, zMax)
                    all = all.toMutableList().also { it[oneDrag] = s.at(x, z) }; onOneMove?.invoke(s.id, x, z, false); invalidate() } }
            else if (drag) {
                hx = xOf(b, e.x).coerceIn(-0.95 * carW / 2, 0.95 * carW / 2); hz = zOf(b, e.y).coerceIn(0.12 * zMax, 0.95 * zMax)
                onHead?.invoke(hx, hz, false); invalidate() }
                else if (spkDrag >= 0 && canDrag && onSpkMove != null && (spkMoving || hypot(e.x - downX, e.y - downY) > 10 * d)) { spkMoving = true
                    val i = spkDrag; spk[i][0] = xOf(b, e.x).coerceIn(-carW / 2, carW / 2); spk[i][1] = zOf(b, e.y).coerceIn(0.0, zMax)
                    onSpkMove?.invoke(i, spk[i][0], spk[i][1], false); invalidate() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (oneDrag >= 0) { val s = all[oneDrag]; val moved = spkMoving; oneDrag = -1; spkMoving = false; invalidate()
                    if (moved) onOneMove?.invoke(s.id, s.x, s.z, true)
                    else if (e.actionMasked == MotionEvent.ACTION_UP) SpkDraw.chIdx(s.ch).let { if (it >= 0) onSpeaker?.invoke(it) }
                    return true }
                if (drag) { drag = false; onHead?.invoke(hx, hz, true); invalidate() }
                else if (spkMoving) { val i = spkDrag; spkDrag = -1; spkMoving = false; invalidate(); if (i >= 0) onSpkMove?.invoke(i, spk[i][0], spk[i][1], true) }
                else if (e.actionMasked == MotionEvent.ACTION_UP && hypot(e.x - downX, e.y - downY) < 12 * d) for (i in 0..3) if (hypot(e.x - px(b, spk[i][0]), e.y - pz(b, spk[i][1])) < 30 * d) { onSpeaker?.invoke(i); break }
                spkDrag = -1 }
        }
        return true
    }
}

/** Кривая эквалайзера: «Стекло» — градиентная линия с заливкой; «Приборы» — светящаяся линия на сетке. */
/** Наложение «Баса» на график: оранжевая штриховка между lo и hi и пунктир итога. xs — абсциссы, Y — дБ → y. */
internal fun drawBassVis(c: Canvas, vis: Array<BassVis?>, xs: FloatArray, Y: (Double) -> Float, d: Float) {
    if (vis.all { it == null }) return
    val col = if (Prem.on) Prem.BASS else 0xFFFF9A3D.toInt(); val p = Paint(Paint.ANTI_ALIAS_FLAG)
    // штрих: по каждому участку, где hi − lo заметно
    val area = Path(); var open = false; val lows = ArrayList<Pair<Float, Float>>()
    fun close() { if (!open) return; for (k in lows.indices.reversed()) area.lineTo(lows[k].first, lows[k].second); area.close(); open = false; lows.clear() }
    for (i in vis.indices) { val v = vis[i]; if (v == null || v.hi - v.lo < 0.15) { close(); continue }
        if (!open) { area.moveTo(xs[i], Y(v.hi)); open = true } else area.lineTo(xs[i], Y(v.hi)); lows.add(xs[i] to Y(v.lo)) }
    close()
    if (!area.isEmpty) { p.style = Paint.Style.FILL; p.color = (col and 0x00FFFFFF) or 0x40000000; c.drawPath(area, p)
        c.save(); c.clipPath(area); p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f * d; p.color = (col and 0x00FFFFFF) or 0xB0000000.toInt()
        val b = RectF(); area.computeBounds(b, true); var x = b.left - b.height(); while (x < b.right) { c.drawLine(x, b.bottom, x + b.height(), b.top, p); x += 5 * d }; c.restore() }
    // итог с басом — пунктир
    val t = Path(); var first = true; for (i in vis.indices) { val v = vis[i] ?: continue; if (first) { t.moveTo(xs[i], Y(v.total)); first = false } else t.lineTo(xs[i], Y(v.total)) }
    p.style = Paint.Style.STROKE; p.strokeWidth = 1.8f * d; p.color = col; p.pathEffect = DashPathEffect(floatArrayOf(5 * d, 4 * d), 0f); c.drawPath(t, p)
}

/** Темы, где под графиками эквалайзера главного экрана прыгает спектр музыки, которая играет (как в «DSP»).
 *  В «Новом годе» и «Неоне» график — сам рисунок темы (гирлянда, столбики), спектр под ним его бы испортил. */
object RtaTheme {
    private val keys = setOf("dsp", "premium", "glass", "cockpit", "studio", "aurora", "carbon", "garage", "dark", "amoled", "halloween", "forest", "ocean")
    val on get() = Skin.key in keys
    /** Цвет спектра — в тон кривой темы. */
    fun color(): Int = when { Dsp.on -> Dsp.glow; Fx.on && Fx.k == "halloween" -> 0xFFFFB15A.toInt(); Fx.on && Fx.k == "forest" -> 0xFF9BE15D.toInt()
        Fx.on && Fx.k == "ocean" -> 0xFF7FE6FF.toInt(); Fx.on && Fx.k == "amoled" -> 0xFFBDBDBD.toInt(); else -> C.acc }
}

class CurveView(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density * Ui.k
    var values = DoubleArray(31); var range = 12.0
    /** Спектр музыки фоном (в темах [RtaTheme]); у крошечных кривых в полосах каналов — нет. */
    var spectrum = true
    /** «Бас» на этих частотах (null — без наложения). */
    var bass: Array<BassVis?>? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val path = Path(); private val fill = Path()
    // «DSP»: как на эскизе — сетка, спектр музыки фоном, синяя линия со свечением; в других темах — спектр фоном под их кривой
    private val rta = RtaLayer(90); private var rtaOn = false; private val tick = LiveTick(this, 60)
    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (Dsp.on || (spectrum && RtaTheme.on)) { Rta.attach(); rtaOn = true; tick.start() } }
    override fun onDetachedFromWindow() { if (rtaOn) { Rta.detach(); rtaOn = false }; tick.stop(); super.onDetachedFromWindow() }
    /** Наименьшая высота графика (dp): по ней страница решает, влезает ли она; «Premium» лёжа — выше, чтобы кнопки не сплющили график. */
    var minDp = 56f
    override fun onMeasure(w: Int, h: Int) { setMeasuredDimension(getDefaultSize(suggestedMinimumWidth, w), flexH(h, (minDp * d).toInt())) }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); if (w <= 0 || h <= 0) return
        val n = values.size
        fun X(i: Int): Float = w * i / (n - 1)
        fun Y(v: Double): Float = (h / 2 - (v / range).coerceIn(-1.0, 1.0) * (h / 2 - 5 * d)).toFloat()
        if (Dsp.on) { drawDsp(c, w, h, n, ::X, ::Y); return }
        if (Skin.cockpit) { p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = Skin.mix(C.card, 1.06f); for (k in 0..10) c.drawLine(w * k / 10, 0f, w * k / 10, h, p); p.color = Skin.mix(C.line, 1.15f); c.drawLine(0f, h / 2, w, h / 2, p) }
        // спектр музыки — фоном, под кривой (20 Гц…20 кГц, как и 31 полоса)
        if (rtaOn) rta.draw(c, { 20.0 * 1000.0.pow(it / 89.0) }, { w * it / 89f }, 0f, h, RtaTheme.color(), d)
        path.rewind(); path.moveTo(X(0), Y(values[0]))
        for (i in 1 until n) { val x0 = X(i - 1); val x1 = X(i); val m = (x0 + x1) / 2; path.cubicTo(m, Y(values[i - 1]), m, Y(values[i]), x1, Y(values[i])) }
        if (Fx.on && Fx.eq(c, path, FloatArray(n) { X(it) }, FloatArray(n) { Y(values[it]) }, w, h, d)) { bass?.let { v -> if (v.size == n) drawBassVis(c, v, FloatArray(n) { X(it) }, { Y(it) }, d) }; return }
        if (!Skin.cockpit) { fill.set(path); fill.lineTo(w, h); fill.lineTo(0f, h); fill.close(); p.style = Paint.Style.FILL; p.color = Color.BLACK; p.shader = LinearGradient(0f, 0f, 0f, h, (C.acc and 0x00FFFFFF) or 0x70000000, C.acc and 0x00FFFFFF, Shader.TileMode.CLAMP); c.drawPath(fill, p) }
        p.style = Paint.Style.STROKE; p.strokeWidth = (if (Skin.cockpit) 2.4f else 3f) * d; p.strokeCap = Paint.Cap.ROUND
        p.shader = if (Skin.cockpit) null else LinearGradient(0f, 0f, w, 0f, C.acc, C.acc2, Shader.TileMode.CLAMP); p.color = C.acc
        if (Skin.cockpit) p.setShadowLayer(5 * d, 0f, 0f, C.acc); c.drawPath(path, p); p.clearShadowLayer(); p.shader = null
        bass?.let { v -> if (v.size == n) drawBassVis(c, v, FloatArray(n) { X(it) }, { Y(it) }, d) }
    }
    private fun drawDsp(c: Canvas, w: Float, h: Float, n: Int, X: (Int) -> Float, Y: (Double) -> Float) {
        if (Prem.on) { drawPrem(c, w, h, n, X, Y); return }
        p.style = Paint.Style.STROKE; p.strokeWidth = maxOf(1f, 0.7f * d); p.color = 0x1C9FB6C8
        for (k in 0..10) c.drawLine(w * k / 10, 0f, w * k / 10, h, p)
        for (v in doubleArrayOf(-range / 2, range / 2)) c.drawLine(0f, Y(v), w, Y(v), p)
        p.color = 0x449FB6C8; c.drawLine(0f, Y(0.0), w, Y(0.0), p)
        // спектр музыки — фоном, по тем же 31 полосам (20 Гц…20 кГц)
        rta.draw(c, { 20.0 * 1000.0.pow(it / 89.0) }, { w * it / 89f }, 0f, h, Dsp.glow, d)
        path.rewind(); path.moveTo(X(0), Y(values[0]))
        for (i in 1 until n) { val x0 = X(i - 1); val x1 = X(i); val m = (x0 + x1) / 2; path.cubicTo(m, Y(values[i - 1]), m, Y(values[i]), x1, Y(values[i])) }
        fill.set(path); fill.lineTo(w, h); fill.lineTo(0f, h); fill.close(); p.style = Paint.Style.FILL; p.color = Color.BLACK
        p.shader = LinearGradient(0f, 0f, 0f, h, (Dsp.glow and 0x00FFFFFF) or 0x3A000000, Dsp.glow and 0x00FFFFFF, Shader.TileMode.CLAMP); c.drawPath(fill, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 2.4f * d; p.strokeCap = Paint.Cap.ROUND; p.color = Dsp.glow; p.setShadowLayer(6 * d, 0f, 0f, (Dsp.glow and 0x00FFFFFF) or 0xB0000000.toInt()); c.drawPath(path, p); p.clearShadowLayer()
        // точки на кривой — как ручки на эскизе (каждая 6-я полоса)
        p.style = Paint.Style.FILL; for (i in 3 until n step 6) { p.color = (Dsp.glow and 0x00FFFFFF) or 0x55000000; c.drawCircle(X(i), Y(values[i]), 5.5f * d, p); p.color = 0xFFE6F2FF.toInt(); c.drawCircle(X(i), Y(values[i]), 2.6f * d, p) }
        bass?.let { v -> if (v.size == n) drawBassVis(c, v, FloatArray(n) { X(it) }, { Y(it) }, d) }
    }
    /** «Premium»: рамка и сетка с подписями (дБ, частоты), спектр музыки фоном, золотая кривая с заливкой, «Бас» пунктиром, золотые ручки. */
    private fun drawPrem(c: Canvas, w: Float, h: Float, n: Int, X: (Int) -> Float, Y: (Double) -> Float) {
        if (n == 31) Prem.eqGrid(c, w, h, n, range, X, Y, d, p)
        rta.draw(c, { 20.0 * 1000.0.pow(it / 89.0) }, { w * it / 89f }, 0f, h, Dsp.glow, d)
        path.rewind(); path.moveTo(X(0), Y(values[0]))
        for (i in 1 until n) { val x0 = X(i - 1); val x1 = X(i); val m = (x0 + x1) / 2; path.cubicTo(m, Y(values[i - 1]), m, Y(values[i]), x1, Y(values[i])) }
        Prem.eqCurve(c, path, fill, w, h, d, p)
        bass?.let { v -> if (v.size == n) drawBassVis(c, v, FloatArray(n) { X(it) }, { Y(it) }, d) }
        Prem.knobs(c, (3 until n step 6).map { X(it) to Y(values[it]) }, d, p)
    }
}

/** Круглый прибор канала («Приборы»): дуга 270°, подпись, число, единица. */
class DialView(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density * Ui.k
    var color = C.acc; var label = ""; var value = ""; var unit = ""; var frac = 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val rc = RectF()
    override fun onMeasure(w: Int, h: Int) {
        // высота задана точно — вписываемся в неё; иначе (меряют «по содержимому») — небольшой прибор, вырастет потом по весу
        val cap = if (MeasureSpec.getMode(h) == MeasureSpec.EXACTLY) (170 * d).toInt() else (84 * d).toInt()
        val s = minOf(MeasureSpec.getSize(w).takeIf { it > 0 } ?: 9999, MeasureSpec.getSize(h).takeIf { it > 0 && MeasureSpec.getMode(h) != MeasureSpec.UNSPECIFIED } ?: 9999, cap); setMeasuredDimension(s, s) }
    override fun onDraw(c: Canvas) {
        val s = minOf(width, height).toFloat(); val cx = width / 2f; val cy = height / 2f; val r = s / 2 - 9 * d
        rc.set(cx - r, cy - r, cx + r, cy + r)
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = s * 0.05f; p.color = Skin.mix(C.card, 1.10f); c.drawArc(rc, 135f, 270f, false, p)
        p.color = color; p.setShadowLayer(7 * d, 0f, 0f, color); c.drawArc(rc, 135f, maxOf(3f, 270f * frac.coerceIn(0f, 1f)), false, p); p.clearShadowLayer()
        p.style = Paint.Style.FILL; p.textAlign = Paint.Align.CENTER
        p.color = color; p.textSize = s * 0.085f; p.letterSpacing = 0.14f; p.typeface = Typeface.DEFAULT_BOLD; c.drawText(label.uppercase(), cx, cy - s * 0.14f, p)
        p.color = C.text; p.textSize = s * 0.21f; p.letterSpacing = -0.02f; c.drawText(value, cx, cy + s * 0.075f, p)
        p.color = C.mut; p.textSize = s * 0.075f; p.letterSpacing = 0.14f; p.typeface = Typeface.DEFAULT; c.drawText(unit.uppercase(), cx, cy + s * 0.20f, p); p.letterSpacing = 0f
    }
}

/** Уровни 4 каналов светодиодными столбиками («Приборы») или полосками («Стекло»). */
class MeterView(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density * Ui.k
    /** Уровни каналов, дБ. Procs.chLev (живые) — прибор сам берёт уровень «как звучит сейчас» и рисует себя каждый кадр экрана. */
    var levels = DoubleArray(4) { -120.0 }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val ch = DoubleArray(4); private val tg = FloatArray(4)
    // плавно: вверх ~40 мс, вниз ~0,3 с. Раньше прибор обновляла страница раз в 0,4 с — полоски прыгали рывками
    private val sm = SmoothLv(4, 0.04, 0.30)
    override fun onMeasure(w: Int, h: Int) { setMeasuredDimension(getDefaultSize(suggestedMinimumWidth, w), flexH(h, (40 * d).toInt())) }
    override fun onDraw(c: Canvas) {
        val live = levels === Procs.chLev
        val src = if (live) { if (LiveLv.read(null, ch)) ch else null } else levels
        for (i in 0..3) { val lv = src?.getOrNull(i) ?: -120.0; tg[i] = (if (lv.isNaN()) 0.0 else ((lv + 48) / 48).coerceIn(0.0, 1.0)).toFloat() }
        val on = sm.step(tg)
        val w = width.toFloat(); val h = height.toFloat(); val cw = w / 4; val rows = 11; val rh = h / rows
        for (i in 0..3) { val f = sm.v[i] * rows; val full = f.toInt()
            for (j in 0 until rows) { val off = Skin.mix(C.card, 1.10f)
                // верхний сегмент — частично (по доле): полоса растёт плавно, а не ступенькой в сегмент
                p.color = when { j < full -> C.corner[i]; j == full && f - full > 0.02f -> blend(off, C.corner[i], f - full); else -> off }
                c.drawRoundRect(i * cw + cw * 0.14f, h - (j + 1) * rh + rh * 0.2f, (i + 1) * cw - cw * 0.14f, h - j * rh - rh * 0.2f, 1.5f * d, 1.5f * d, p) } }
        if (live && on) postInvalidateOnAnimation()
    }
    private fun blend(a: Int, b: Int, t: Float): Int { val u = t.coerceIn(0f, 1f)
        fun ch(sh: Int) = (((a shr sh) and 0xFF) * (1 - u) + ((b shr sh) and 0xFF) * u).toInt()
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0) }
}

/** Бегущие полоски сжатия (карточка «Компрессор» в «Стекле»): высота — сколько компрессор сжимал в последние секунды. */
class BarsView(ctx: Context) : View(ctx) {
    private val hist = FloatArray(26); private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onMeasure(w: Int, h: Int) { setMeasuredDimension(getDefaultSize(suggestedMinimumWidth, w), flexH(h, (20 * resources.displayMetrics.density * Ui.k).toInt())) }
    fun push(v: Float) { System.arraycopy(hist, 1, hist, 0, hist.size - 1); hist[hist.size - 1] = v.coerceIn(0f, 1f); invalidate() }
    override fun onDraw(c: Canvas) { val w = width.toFloat(); val h = height.toFloat(); val bw = w / hist.size
        for (i in hist.indices) { val v = 0.08f + 0.92f * hist[i]; p.color = (C.acc and 0x00FFFFFF) or ((90 + 165 * v).toInt() shl 24); c.drawRoundRect(i * bw + bw * 0.18f, h - v * h, (i + 1) * bw - bw * 0.18f, h, bw * 0.2f, bw * 0.2f, p) } }
}

/** Вертикальный фейдер уровня канала («Студия»): тянешь ручку — уровень меняется сразу. */
class FaderView(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density * Ui.k
    var min = -24.0; var max = 6.0; var value = 0.0; var onChange: ((Double, Boolean) -> Unit)? = null
    private var active = false
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private fun y(v: Double) = (8 * d + (height - 16 * d) * (1 - (v - min) / (max - min))).toFloat()
    override fun onDraw(c: Canvas) {
        val cx = width / 2f; p.style = Paint.Style.FILL; p.color = Skin.mix(C.card, 1.14f); c.drawRoundRect(cx - d, 6 * d, cx + d, height - 6 * d, d, d, p)
        p.color = C.mut; c.drawRect(cx - 5 * d, y(0.0) - 0.5f * d, cx + 5 * d, y(0.0) + 0.5f * d, p)
        val yy = y(value); p.color = 0xFFE8EAEE.toInt(); p.setShadowLayer(4 * d, 0f, 2 * d, 0xAA000000.toInt()); c.drawRoundRect(cx - 10 * d, yy - 7 * d, cx + 10 * d, yy + 7 * d, 3.5f * d, 3.5f * d, p); p.clearShadowLayer()
        p.color = 0xFF30333A.toInt(); c.drawRect(cx - 7 * d, yy - 0.75f * d, cx + 7 * d, yy + 0.75f * d, p)
    }
    private var offY = 0f
    override fun onTouchEvent(e: MotionEvent): Boolean {
        // окончание жеста — ровно один раз: если страница перестроится по отпусканию, Android шлёт нам ещё и ACTION_CANCEL —
        // раньше это снова звало перестройку, та снова CANCEL… и так до переполнения стека (вылет test54)
        when (e.actionMasked) {
            // фейдер берёт только его ручка; касание мимо — страница листается (раньше любое касание двигало значение и держало страницу)
            MotionEvent.ACTION_DOWN -> { if (abs(e.y - y(value)) > GRAB_DP * d) return false
                active = true; offY = y(value) - e.y; parent?.requestDisallowInterceptTouchEvent(true); return true }
            MotionEvent.ACTION_MOVE -> if (!active) return true
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { if (!active) return true; active = false } }
        val fin = e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL
        val v = (max - (e.y + offY - 8 * d) / (height - 16 * d) * (max - min)).coerceIn(min, max); value = Math.round(v * 2) / 2.0; invalidate()
        onChange?.invoke(value, fin); return true
    }
}
/** Узкий столбик уровня канала («Студия»). */
class VuBar(ctx: Context) : View(ctx) {
    /** ch ≥ 0 — канал: уровень берётся сам «как звучит сейчас», прибор рисует себя каждый кадр (плавно); −1 — level задают снаружи. */
    var level = -120.0; var color = C.acc; var ch = -1; private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sm = SmoothLv(1, 0.04, 0.30); private val tg = FloatArray(1); private val lv4 = DoubleArray(4)
    override fun onDraw(c: Canvas) {
        val lv = if (ch in 0..3) (if (LiveLv.read(null, lv4)) lv4[ch] else -120.0) else level
        tg[0] = (if (lv.isNaN()) 0.0 else ((lv + 48) / 48).coerceIn(0.0, 1.0)).toFloat(); val on = sm.step(tg); val v = sm.v[0]
        val w = width.toFloat(); val h = height.toFloat()
        p.shader = null; p.color = Skin.mix(C.bg, 0.8f); c.drawRoundRect(0f, 0f, w, h, w / 2, w / 2, p)
        if (v > 0.01f) { p.shader = LinearGradient(0f, h, 0f, 0f, color, Skin.mix(color, 1.5f), Shader.TileMode.CLAMP); c.drawRoundRect(0f, h * (1 - v), w, h, w / 2, w / 2, p); p.shader = null }
        if (ch in 0..3 && on) postInvalidateOnAnimation()
    }
}

/** «Карбон»: шкала из сегментов — доля от наибольшей задержки (или уровень канала в наушниках). */
class SegBar(ctx: Context) : View(ctx) {
    var frac = 0f; var color = C.acc; private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val rc = RectF()
    override fun onDraw(c: Canvas) { val n = 14; val d = resources.displayMetrics.density; val gap = 2 * d; val w = (width - gap * (n - 1)) / n; val on = Math.round(frac.coerceIn(0f, 1f) * n).coerceAtLeast(1)
        for (i in 0 until n) { p.color = if (i < on) color else C.line; rc.set(i * (w + gap), 0f, i * (w + gap) + w, height.toFloat()); c.drawRoundRect(rc, 2 * d, 2 * d, p) } }
}

/** Эквалайзер канала «как в магнитоле»: плавная кривая с заливкой, полосы тянутся пальцем вверх-вниз,
 *  у каждой — точка и подпись частоты, при касании — пузырь со значением. Двойной тап по полосе — в ноль. */
class TouchEq(ctx: Context, val freqs: DoubleArray) : View(ctx) {
    private val d = resources.displayMetrics.density * Ui.k
    var values = DoubleArray(freqs.size); var range = 12.0; var color = C.acc
    /** «Бас» на этих частотах (null — без наложения). */
    var bass: Array<BassVis?>? = null
    var onChange: ((Int, Double, Boolean) -> Unit)? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val path = Path(); private val fill = Path()
    private var drag = -1; private var lastTap = 0L; private var lastBand = -1
    // спектр музыки фоном (в темах [RtaTheme]) — как под общей кривой
    private val rta = RtaLayer(80); private var rtaOn = false; private val tick = LiveTick(this, 60)
    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (RtaTheme.on) { Rta.attach(); rtaOn = true; tick.start() } }
    override fun onDetachedFromWindow() { if (rtaOn) { Rta.detach(); rtaOn = false }; tick.stop(); super.onDetachedFromWindow() }
    private fun rtaF(i: Int): Double { val a = freqs.first(); val b = freqs.last(); return a * (b / a).pow(i / 79.0) }
    private fun top() = 26 * d; private fun bot() = height - 26 * d
    private fun X(i: Int) = 18 * d + (width - 36 * d) * i / (freqs.size - 1f)
    private fun Y(v: Double) = (top() + (bot() - top()) * (0.5 - v / (2 * range))).toFloat()
    private fun fmt(f: Double) = if (f >= 1000) (if (f % 1000 == 0.0) "${(f / 1000).toInt()}k" else String.format("%.1fk", f / 1000)) else "${f.roundToInt()}"
    override fun onMeasure(w: Int, h: Int) { setMeasuredDimension(getDefaultSize(suggestedMinimumWidth, w), flexH(h, (150 * d).toInt())) }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val n = freqs.size
        // сетка: 0 дБ и ±6/±12
        p.style = Paint.Style.STROKE; p.strokeWidth = d; p.shader = null
        for (db in listOf(-12.0, -6.0, 0.0, 6.0, 12.0)) { p.color = if (db == 0.0) Skin.mix(C.line, 1.4f) else (C.line and 0x00FFFFFF) or 0x40000000; c.drawLine(10 * d, Y(db), w - 10 * d, Y(db), p) }
        p.textSize = 9.5f * d; p.style = Paint.Style.FILL; p.color = C.mut; p.textAlign = Paint.Align.LEFT
        c.drawText("+12", 2 * d, Y(12.0) - 3 * d, p); c.drawText("−12", 2 * d, Y(-12.0) - 3 * d, p)
        if (rtaOn && n > 1) rta.draw(c, { rtaF(it) }, { X(0) + (X(n - 1) - X(0)) * it / 79f }, top(), bot(), if (Dsp.on) Dsp.glow else color, d)
        // кривая
        path.rewind(); path.moveTo(X(0), Y(values[0]))
        for (i in 1 until n) { val m = (X(i - 1) + X(i)) / 2; path.cubicTo(m, Y(values[i - 1]), m, Y(values[i]), X(i), Y(values[i])) }
        fill.set(path); fill.lineTo(X(n - 1), Y(0.0)); fill.lineTo(X(0), Y(0.0)); fill.close()
        p.style = Paint.Style.FILL; p.shader = LinearGradient(0f, top(), 0f, bot(), (color and 0x00FFFFFF) or 0x66000000, (color and 0x00FFFFFF) or 0x10000000, Shader.TileMode.CLAMP); c.drawPath(fill, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 3f * d; p.strokeCap = Paint.Cap.ROUND; p.color = color; p.setShadowLayer(6 * d, 0f, 0f, color); c.drawPath(path, p); p.clearShadowLayer()
        bass?.let { v -> if (v.size == n) drawBassVis(c, v, FloatArray(n) { X(it) }, { Y(it) }, d) }
        // точки и частоты
        for (i in 0 until n) {
            val on = i == drag; p.style = Paint.Style.FILL; p.color = if (on) Color.WHITE else color
            c.drawCircle(X(i), Y(values[i]), (if (on) 9f else 6f) * d, p); p.color = 0xCC000000.toInt(); c.drawCircle(X(i), Y(values[i]), 2.2f * d, p)
            p.color = if (on) C.text else C.mut; p.textSize = 10f * d; p.textAlign = Paint.Align.CENTER; c.drawText(fmt(freqs[i]), X(i), height - 8 * d, p)
        }
        if (drag >= 0) { val v = values[drag]; val s = (if (v > 0) "+" else "") + String.format("%.1f", v).replace('.', ',') + " дБ"; p.textSize = 12.5f * d; p.typeface = Typeface.DEFAULT_BOLD
            val tw = p.measureText(s) + 16 * d; val bx = X(drag).fitIn(tw / 2 + 2, w - tw / 2 - 2); val by = (Y(v) - 22 * d).coerceAtLeast(14 * d)
            p.color = 0xEE0B0E1A.toInt(); c.drawRoundRect(bx - tw / 2, by - 13 * d, bx + tw / 2, by + 6 * d, 8 * d, 8 * d, p); p.color = Color.WHITE; c.drawText(s, bx, by, p); p.typeface = Typeface.DEFAULT }
    }
    private fun band(x: Float): Int { var b = 0; var best = Float.MAX_VALUE; for (i in freqs.indices) { val dd = kotlin.math.abs(x - X(i)); if (dd < best) { best = dd; b = i } }; return b }
    // палец взял кружочек не точно в центр — кружочек едет вместе с пальцем, без скачка на расстояние промаха
    private var offX = 0f; private var offY = 0f
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN || !(drag >= 0)) return touch(e)
        e.offsetLocation(offX, offY); try { return touch(e) } finally { e.offsetLocation(-offX, -offY) }
    }
    private fun touch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { val b = band(e.x)
                // полосу тянет только её кружочек (двойное касание по нему — в ноль); мимо — страница листается
                if (abs(e.y - Y(values[b])) > GRAB_DP * d || abs(e.x - X(b)) > GRAB_DP * d) { drag = -1; return false }
                parent?.requestDisallowInterceptTouchEvent(true); drag = b; offX = 0f; offY = Y(values[b]) - e.y
                val now = System.currentTimeMillis(); if (drag == lastBand && now - lastTap < 300) { values[drag] = 0.0; onChange?.invoke(drag, 0.0, true); drag = -1; invalidate(); return true }; lastTap = now; lastBand = drag; set(e.y + offY, false) }
            MotionEvent.ACTION_MOVE -> if (drag >= 0) set(e.y, false)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { val k = drag; drag = -1; invalidate(); if (k >= 0) set(e.y, true, k) }
        }
        return true
    }
    private fun set(y: Float, fin: Boolean, k: Int = drag) { if (k < 0) return; val v = ((0.5 - (y - top()) / (bot() - top())) * 2 * range).coerceIn(-range, range); val r = Math.round(v * 2) / 2.0
        if (r != values[k] || fin) { values[k] = r; invalidate(); onChange?.invoke(k, r, fin) } }
}
