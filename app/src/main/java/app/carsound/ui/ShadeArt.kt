package app.carsound

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.View
import kotlin.math.*

/** Поверхность шторки «Сцены»: рисунок своей темы (тот же, что у страницы: луна и собор, снег и гирлянда, лес, лучи в воде, неоновая
 *  сетка, сияние, приборная панель, HUD), чуть притушенный, чтобы текст читался; низ скруглён, по нижней кромке — светящаяся полоса
 *  цветов темы. Темы без рисунка получают свой рельеф: «Гараж» — сталь, заклёпки и сигнальная лента, «Студия» — рэковая панель
 *  с винтами, «Тёмная» — мягкий градиент с точечной сеткой. Тень шторки — по этому же скруглённому краю (getOutline). */
class ShadeFace(private val res: android.content.res.Resources, private val d: Float, private val r: Float) : Drawable() {
    private val art: Drawable? = runCatching { if (Skin.garage || Skin.studio) null else Skin.pageBg(res) }.getOrNull()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val path = Path(); private val rc = RectF()
    private fun a(c: Int, al: Int) = (c and 0x00FFFFFF) or (al.coerceIn(0, 255) shl 24)
    override fun draw(c: Canvas) {
        val b = bounds; val w = b.width().toFloat(); val h = b.height().toFloat(); if (w <= 0f || h <= 0f) return
        rc.set(b); path.rewind(); path.addRoundRect(rc, floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r), Path.Direction.CW)
        c.save(); c.clipPath(path)
        p.style = Paint.Style.FILL; p.shader = null
        if (art != null) {
            art.setBounds(b.left, b.top, b.right, b.bottom); art.draw(c)
            // притушить рисунок: кнопки и текст шторки должны читаться (AMOLED — чёрный и так)
            if (Skin.key != "amoled") { p.color = a(C.bg, if (Fx.on) 0x52 else 0x38); c.drawRect(rc, p) }
        } else if (Skin.garage) {
            // сталь: вертикальный отлив и тонкая шлифовка
            p.shader = LinearGradient(0f, rc.top, 0f, rc.bottom, intArrayOf(Skin.mix(C.card, 1.10f), C.card, Skin.mix(C.card, 0.82f)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(rc, p); p.shader = null
            p.strokeWidth = maxOf(1f, d * 0.5f); var y = rc.top + 2 * d; var i = 0
            while (y < rc.bottom) { p.color = if (i % 2 == 0) 0x0AFFFFFF else 0x0A000000; c.drawLine(rc.left, y, rc.right, y, p); y += 2.5f * d; i++ }
        } else if (Skin.studio) {
            // рэковая панель: матовый металл, горизонтальные «юниты»
            p.shader = LinearGradient(0f, rc.top, 0f, rc.bottom, Skin.mix(C.card, 1.06f), Skin.mix(C.bg, 0.92f), Shader.TileMode.CLAMP); c.drawRect(rc, p); p.shader = null
            p.strokeWidth = maxOf(1f, d * 0.6f); var y = rc.top + 44 * d
            while (y < rc.bottom - 12 * d) { p.color = 0x14000000; c.drawLine(rc.left, y, rc.right, y, p); p.color = 0x08FFFFFF; c.drawLine(rc.left, y + d, rc.right, y + d, p); y += 44 * d }
        } else {
            p.shader = LinearGradient(0f, rc.top, 0f, rc.bottom, Skin.mix(C.bg2, 1.12f), C.bg, Shader.TileMode.CLAMP); c.drawRect(rc, p); p.shader = null
            p.color = 0x0DFFFFFF; var y = rc.top + 10 * d
            while (y < rc.bottom) { var x = rc.left + 10 * d; while (x < rc.right) { c.drawCircle(x, y, 0.9f * d, p); x += 18 * d }; y += 18 * d }
        }
        // мягкий свет сверху (шторка «выезжает» из-под края экрана)
        p.shader = LinearGradient(0f, rc.top, 0f, rc.top + min(h, 60 * d), 0x14FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP); c.drawRect(rc.left, rc.top, rc.right, rc.top + min(h, 60 * d), p); p.shader = null
        if (Skin.garage) {
            // сигнальная лента по низу и заклёпки по углам
            val t = 6 * d; val st = 12 * d; c.save(); c.clipRect(rc.left, rc.bottom - t, rc.right, rc.bottom)
            p.color = 0xFF15130C.toInt(); c.drawRect(rc.left, rc.bottom - t, rc.right, rc.bottom, p); p.color = C.acc
            var x = rc.left - st; while (x < rc.right + st) { path.rewind(); path.moveTo(x, rc.bottom); path.lineTo(x + t, rc.bottom - t); path.lineTo(x + t + st * 0.5f, rc.bottom - t); path.lineTo(x + st * 0.5f, rc.bottom); path.close(); c.drawPath(path, p); x += st }
            c.restore()
            for (cx in floatArrayOf(rc.left + 12 * d, rc.right - 12 * d)) for (cy in floatArrayOf(rc.top + 12 * d, rc.bottom - t - 10 * d)) rivet(c, cx, cy)
        }
        if (Skin.studio) for (cx in floatArrayOf(rc.left + 14 * d, rc.right - 14 * d)) for (cy in floatArrayOf(rc.top + 14 * d, rc.bottom - 14 * d)) screw(c, cx, cy)
        if (Dsp.on) hud(c)
        c.restore()
        // светящаяся кромка снизу — цвета темы
        val y = rc.bottom - (if (Skin.garage) 6.5f * d else 1.2f * d); val x0 = rc.left + r * 0.7f; val x1 = rc.right - r * 0.7f
        val g1 = if (Skin.key == "amoled") 0xFFFFFFFF.toInt() else C.acc; val g2 = if (Skin.key == "amoled") 0xFF8A8A8A.toInt() else C.acc2
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
        p.shader = LinearGradient(x0, 0f, x1, 0f, intArrayOf(a(g1, 0), a(g1, 0x55), a(g2, 0x55), a(g2, 0)), floatArrayOf(0f, 0.3f, 0.7f, 1f), Shader.TileMode.CLAMP)
        p.strokeWidth = 7 * d; c.drawLine(x0, y - 2 * d, x1, y - 2 * d, p)
        p.shader = LinearGradient(x0, 0f, x1, 0f, intArrayOf(a(g1, 0), g1, g2, a(g2, 0)), floatArrayOf(0f, 0.25f, 0.75f, 1f), Shader.TileMode.CLAMP)
        p.strokeWidth = 1.8f * d; c.drawLine(x0, y, x1, y, p); p.shader = null
        // тонкая кромка по контуру
        p.strokeWidth = maxOf(1f, d); p.color = if (Skin.real) a(C.acc, 0x66) else C.line; c.drawPath(path, p); p.style = Paint.Style.FILL
    }
    private fun rivet(c: Canvas, x: Float, y: Float) { p.style = Paint.Style.FILL
        p.color = 0x66000000; c.drawCircle(x + 0.8f * d, y + 1f * d, 3.2f * d, p)
        p.shader = RadialGradient(x - d, y - d, 3.6f * d, intArrayOf(Skin.mix(C.card2, 1.5f), Skin.mix(C.card2, 0.8f)), null, Shader.TileMode.CLAMP); c.drawCircle(x, y, 3f * d, p); p.shader = null }
    private fun screw(c: Canvas, x: Float, y: Float) { p.style = Paint.Style.FILL
        p.color = 0x55000000; c.drawCircle(x, y + 0.8f * d, 4.2f * d, p); p.color = Skin.mix(C.card2, 1.25f); c.drawCircle(x, y, 4f * d, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f * d; p.color = 0x88000000.toInt(); c.drawLine(x - 2.4f * d, y - 2.4f * d, x + 2.4f * d, y + 2.4f * d, p); p.style = Paint.Style.FILL }
    /** DSP: уголки «прицела» и тонкая сетка, как на экране калибровки. */
    private fun hud(c: Canvas) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f * d; p.color = a(C.acc, 0x66); val L = 14 * d; val i = 8 * d
        val l = rc.left + i; val t = rc.top + i; val rr = rc.right - i; val bb = rc.bottom - i - 4 * d
        c.drawLine(l, t, l + L, t, p); c.drawLine(l, t, l, t + L, p); c.drawLine(rr, t, rr - L, t, p); c.drawLine(rr, t, rr, t + L, p)
        c.drawLine(l, bb, l + L, bb, p); c.drawLine(l, bb, l, bb - L, p); c.drawLine(rr, bb, rr - L, bb, p); c.drawLine(rr, bb, rr, bb - L, p)
        p.style = Paint.Style.FILL; p.color = 0x10FFFFFF; var y = rc.top + 24 * d
        while (y < rc.bottom - 12 * d) { var x = rc.left + 24 * d; while (x < rc.right - 12 * d) { c.drawCircle(x, y, 0.8f * d, p); x += 24 * d }; y += 24 * d }
    }
    override fun getOutline(o: Outline) { val b = bounds; o.setRoundRect(b.left, b.top - r.toInt() - 2, b.right, b.bottom, r) }
    override fun setAlpha(al: Int) {}
    override fun setColorFilter(f: ColorFilter?) {}
    @Deprecated("") override fun getOpacity() = PixelFormat.OPAQUE
}

/** Логотип шторки «Сцены»: неоновая машина, «DSP» и звуковая волна (рисунок от автора приложения, сделан в Gemini).
 *  В приложении он хранится не картинкой с фоном, а тремя масками света (assets/logo): «холодный» свет, «тёплый» и белые блики.
 *  Рисуется сложением света (ADD) прямо на шторку — фона у логотипа нет, поэтому нет и «прямоугольника» другого цвета на любой теме.
 *  Цвета — из темы: холодный свет — акцент темы, тёплый — самый далёкий по оттенку цвет её палитры (у DSP — синий и янтарный,
 *  почти как в оригинале), блики — белые. */
object LogoArt {
    /** Рисунок шторки: машина (автомобиль) или голова в наушниках (режим «Наушники») — три маски (холодный свет, тёплый, блики),
     *  цвета берутся из темы. top — верх рисунка по 48 столбцам (доля высоты): кнопка «DSP» не должна лечь на рисунок. */
    class Art(val prefix: String, val aspect: Float, val top: FloatArray)
    private val CAR_TOP = floatArrayOf(0.57f, 0.51f, 0.46f, 0.50f, 0.45f, 0.41f, 0.39f, 0.37f, 0.24f, 0.23f, 0.24f, 0.24f, 0.24f, 0.24f, 0.22f, 0.21f, 0.21f, 0.18f, 0.14f, 0.12f, 0.09f, 0.07f, 0.06f, 0.06f,
        0.06f, 0.06f, 0.06f, 0.06f, 0.06f, 0.08f, 0.09f, 0.06f, 0.06f, 0.06f, 0.10f, 0.06f, 0.03f, 0.17f, 0.15f, 0.11f, 0.17f, 0.17f, 0.17f, 0.18f, 0.17f, 0.37f, 0.52f, 0.57f)
    private val HP_TOP = floatArrayOf(1f, 1f, 0.37f, 0.34f, 0.31f, 0.34f, 0.28f, 0.28f, 0.31f, 0.33f, 0.29f, 0.29f, 0.23f, 0.2f, 0.16f, 0.13f, 0.12f, 0.12f, 0.09f, 0.07f, 0.07f, 0.04f, 0.03f, 0.03f,
        0.03f, 0.03f, 0.03f, 0.04f, 0.07f, 0.07f, 0.08f, 0.09f, 0.13f, 0.14f, 0.25f, 0.26f, 0.23f, 0.23f, 0.31f, 0.24f, 0.32f, 0.31f, 0.31f, 0.31f, 0.32f, 0.37f, 0.39f, 1f)
    val CAR = Art("", 1100f / 406f, CAR_TOP)
    val HP = Art("hp_", 767f / 556f, HP_TOP)
    /** Какой рисунок сейчас: в режиме «Наушники» — голова в наушниках, иначе — машина. */
    fun cur(): Art = if (runCatching { Engine.p.hp() }.getOrDefault(false)) HP else CAR
    val ASPECT: Float get() = cur().aspect
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Array<Bitmap>>(); private val failed = java.util.Collections.synchronizedSet(HashSet<String>())
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    fun masks(ctx: Context, art: Art = cur()): Array<Bitmap>? { cache[art.prefix]?.let { return it }; if (art.prefix in failed) return null
        return runCatching { arrayOf("cool", "warm", "white").map { n -> ctx.assets.open("logo/${art.prefix}$n.png").use { s -> val b = BitmapFactory.decodeStream(s)!!; val a = b.extractAlpha(); b.recycle(); a } }.toTypedArray() }
            .onFailure { failed.add(art.prefix) }.getOrNull()?.also { cache[art.prefix] = it } }
    private fun hsv(c: Int) = FloatArray(3).also { Color.colorToHSV(c, it) }
    /** Цвета: холодный свет, тёплый свет, блики. */
    fun colors(): IntArray {
        val white = 0xFFFFFFFF.toInt()
        return when (Skin.key) {
            "amoled" -> intArrayOf(0xFFE6E6E6.toInt(), 0xFF8C8C8C.toInt(), white)
            "newyear" -> intArrayOf(white, 0xFFFFD36E.toInt(), white)
            "forest" -> intArrayOf(C.acc, 0xFFE8C26A.toInt(), white)
            else -> { val c1 = C.acc; val h1 = hsv(c1)[0]
                val c2 = (listOf(C.acc2) + C.corner.toList()).filter { hsv(it)[1] > 0.35f }.maxByOrNull { val dd = abs(hsv(it)[0] - h1); min(dd, 360f - dd) }
                    ?.takeIf { val dd = abs(hsv(it)[0] - h1); min(dd, 360f - dd) >= 40f } ?: 0xFFE6E6E6.toInt()
                intArrayOf(c1, c2, white) } }
    }
    /** Нарисовать в dst; alpha — общая яркость. */
    fun draw(c: Canvas, ctx: Context, dst: RectF, alpha: Int = 255, art: Art = cur()) {
        val m = masks(ctx, art) ?: return; val cols = colors()
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
        for (i in 0..2) { p.color = cols[i]; p.alpha = alpha; c.drawBitmap(m[i], null, dst, p) }
        p.xfermode = null
    }
    /** Вписать в area (align 0 — по центру, 1 — к правому краю) не выше hMax и не ниже hMin; кнопка btn не должна лечь на рисунок
     *  (над низкой частью рисунка — можно: там, где он начинается ниже кнопки). null — не влезает. */
    fun place(area: RectF, btn: RectF?, align: Int, hMax: Float, hMin: Float, gap: Float, art: Art = cur()): RectF? {
        val ASPECT = art.aspect; val TOP = art.top
        var H = minOf(hMax, area.height(), area.width() / ASPECT)
        // крупнее — лучше: для каждой высоты ищем место без кнопки, ближайшее к желаемому (центр или правый край);
        // справа рисунок низкий (волна) — под кнопку «DSP» может заходить, если начинается ниже неё
        while (H >= hMin) {
            val W = H * ASPECT; val wantX = if (align == 1) area.right - W else area.centerX() - W / 2; val wantY = area.centerY() - H / 2
            var best: RectF? = null; var bd = Float.MAX_VALUE; val step = maxOf(1f, H * 0.04f)
            var y = area.top; while (y <= area.bottom - H + 0.5f) { var x = area.left
                while (x <= area.right - W + 0.5f) { val dd = abs(x - wantX) + 1.5f * abs(y - wantY)
                    if (dd < bd) { val r = RectF(x, y, x + W, y + H); if (clear(r, btn, gap, TOP)) { bd = dd; best = r } }; x += step }
                y += step }
            if (best != null) return best
            H *= 0.96f
        }
        return null
    }
    private fun clear(r: RectF, b: RectF?, gap: Float, TOP: FloatArray): Boolean {
        if (b == null || b.right + gap <= r.left || b.left - gap >= r.right || b.bottom + gap <= r.top || b.top - gap >= r.bottom) return true
        val n = TOP.size; val i0 = floor((b.left - gap - r.left) / r.width() * n).toInt().coerceIn(0, n - 1); val i1 = ceil((b.right + gap - r.left) / r.width() * n).toInt().coerceIn(1, n) - 1
        for (i in i0..i1) if (r.top + TOP[i] * r.height() < b.bottom + gap) return false
        return true
    }
}

/** Логотип в шторке. band — отдельной полосой во всю ширину (вертикально: внизу шторки), иначе — слоем за кнопками
 *  в свободной части справа (горизонтально), где area — свободное место, btn — кнопка «DSP», которую рисунок не задевает. */
class ShadeLogo(ctx: Context, private val d: Float, private val band: Boolean) : View(ctx) {
    var area: () -> RectF? = { null }
    var btn: () -> RectF? = { null }
    var hMax = 150f
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onMeasure(ws: Int, hs: Int) {
        if (!band) { super.onMeasure(ws, hs); return }
        val w = MeasureSpec.getSize(ws); setMeasuredDimension(w, minOf((w - paddingLeft - paddingRight) / LogoArt.ASPECT, hMax * d).toInt().coerceAtLeast(0) + paddingTop)
    }
    private var key = ""; private var last: RectF? = null
    override fun onDraw(c: Canvas) {
        val ar = if (band) null else runCatching { area() }.getOrNull(); val br = if (band) null else runCatching { btn() }.getOrNull()
        val art = LogoArt.cur()
        val k = "$width:$height:$ar:$br:${art.prefix}"; if (k != key) { key = k; last = place(ar, br, art) }
        last?.let { LogoArt.draw(c, context, it, 255, art) }
    }
    private fun place(ar: RectF?, br: RectF?, art: LogoArt.Art): RectF? = if (band) RectF(paddingLeft.toFloat(), paddingTop.toFloat(), (width - paddingRight).toFloat(), height.toFloat()).let { a -> LogoArt.place(a, null, 0, a.height(), 24 * d, 0f, art) }
            else ar?.let { a -> LogoArt.place(a, br, 0, hMax * d, 56 * d, 10 * d, art) }
}
