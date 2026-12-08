package app.carsound

import android.graphics.*
import android.graphics.drawable.Drawable
import kotlin.math.*

/**
 * Тема «DSP» — экран калибровки (по эскизу владельца): тёмный графитово-синий фон без узора, матовые панели с тонкой
 * кромкой, кнопки выпуклые (свет сверху, тень снизу), выбранное — синяя светящаяся кромка, «Pro» — фиолетовая;
 * салон — чертёж сверху тонкими светящимися линиями
 * (кузов, стёкла, приборная панель с рулём, сиденья), динамики — светящиеся кольца цвета своего канала,
 * от каждого к слушателю — пунктирная дуга. Слушатель — человек на сиденье (голова и плечи), а не значок.
 * Макет и все функции — как в «Стекле» (тема из его семьи), меняются только поверхности и рисунки.
 */
object Dsp {
    /** Темы семьи «DSP»: сама «DSP» и «Premium» (тот же макет, свои поверхности — см. [Prem]). */
    val on get() = Skin.key == "dsp" || Skin.key == "premium"
    private fun a(c: Int, al: Int) = (c and 0x00FFFFFF) or (al.coerceIn(0, 255) shl 24)
    /** Линии чертежа машины. */
    val ink = 0xFF9AB4C8.toInt()
    /** Цвета схемы машины (линии, свечение, заливки) — в теме «DSP» свои; другие темы рисуют ту же машину в своих цветах (carTheme). */
    var carInk = 0xFF9AB4C8.toInt(); var carGlow = 0xFF37AEFF.toInt(); private var carTint: ((Int) -> Int)? = null
    private fun tf(c: Int): Int = carTint?.invoke(c) ?: c
    /** Машину рисовать в цветах текущей темы (ink — линии, glow — свечение, base — тон заливок) или в своих (null — «DSP»). */
    fun carTheme(ink: Int?, glow: Int = 0, base: Int = 0) {
        if (ink == null) { if (Prem.on) { carTheme(Prem.INK, 0xFF4A4E56.toInt(), 0xFF16181D.toInt()); return }
            carInk = 0xFF9AB4C8.toInt(); carGlow = 0xFF37AEFF.toInt(); carTint = null; return }
        carInk = ink; carGlow = glow
        // заливки «DSP» — тёмно-синие; в теме — тот же тон по яркости, но из цвета карточки темы (прозрачность та же)
        carTint = { c -> val al = (c ushr 24) and 0xFF; val lum = (0.3f * ((c shr 16) and 0xFF) + 0.59f * ((c shr 8) and 0xFF) + 0.11f * (c and 0xFF)) / 255f
            (al shl 24) or (Skin.mix(base, (0.55f + lum * 2.2f).coerceIn(0.4f, 1.6f)) and 0x00FFFFFF) }
    }
    /** Свечение линий чертежа и плиток — сине-голубое (как на эскизе), не зависит от палитры. */
    val glow get() = if (Prem.on) Prem.GOLD else 0xFF37AEFF.toInt()
    /** Схема салона чуть шире настоящей (как на эскизе): так кресла и динамики крупнее, машина не «карандаш». */
    const val KX = 1.18
    /** Скругление: однострочная кнопка — «таблетка», в две строки и выше — прямоугольник со скруглением (буквы не вылезают за край). */
    fun capR(r: Float, h: Float, d: Float) = if (h <= 48 * d) min(r, h / 2) else min(r, 18 * d)
    /** Подпись-«назначение» рядом с заголовком страницы (как на экранах калибровки). */
    fun subtitle(title: String): String? = when (title) {
        "Сцена", "Процессор" -> "CALIBRATION / DSP ROUTING ENGINE"
        "Сцена подробно" -> "SCENE / DELAYS · CHANNELS"
        "Эквалайзер" -> "EQUALIZER / CURVE · BANDS"
        "Динамика" -> "DYNAMICS / COMPRESSOR · LIMITER"
        "Бас" -> "LOW END / BASS PROCESSOR"
        "Пространство" -> "SPACE / REVERB · DELAY"
        "Пресеты" -> "PRESETS / SOUND LIBRARY"
        "Плеер" -> "PLAYER / SOURCE"
        "Сайт" -> "CAR PROFILE / SITE SYNC"
        "Браузер" -> "BROWSER"
        "Настройки" -> "SYSTEM / SETTINGS"
        "О программе" -> "ABOUT / BUILD"
        "4 канала" -> "OUTPUTS / 4 CHANNELS"
        else -> null }

    /** Фон страницы: тёмный графитово-синий, свет чуть сверху-слева и мягкое затемнение к краям — без сетки и узоров. */
    class Bg(private val d: Float) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG); private var sh: Array<Shader>? = null
        override fun onBoundsChange(b: Rect) {
            val w = b.width().toFloat().coerceAtLeast(1f); val h = b.height().toFloat().coerceAtLeast(1f); val r = max(w, h)
            sh = arrayOf(LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(), intArrayOf(0xFF122029.toInt(), 0xFF0D1820.toInt(), 0xFF09121A.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP),
                RadialGradient(b.left + w * 0.30f, b.top + h * 0.10f, rgR(r * 0.60f), 0x2A2C4A60, 0x002C4A60, Shader.TileMode.CLAMP),
                RadialGradient(b.exactCenterX(), b.exactCenterY(), rgR(r * 0.75f), intArrayOf(0x00000000, 0x00000000, 0x66000000), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP))
        }
        override fun draw(c: Canvas) { val b = bounds; p.style = Paint.Style.FILL; p.color = Color.BLACK; sh?.forEach { p.shader = it; c.drawRect(b, p) }; p.shader = null }
        override fun setAlpha(al: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.OPAQUE
    }

    /** Панель. Карточка — матовая, тонкая кромка (сверху светлее), еле заметный блик. Кнопка (strong) — выпуклая: тень под ней,
     *  свет сверху, тёмный низ. Выбранная — синяя светящаяся кромка и подсвеченное стекло. glowCol — цвет выбранного (у «Pro» — фиолетовый). */
    fun panel(c: Canvas, rc0: RectF, r: Float, sel: Boolean, strong: Boolean, d: Float, p: Paint, glowCol: Int = C.acc) {
        if (Prem.on) { Prem.panel(c, rc0, r, sel, strong, d, p); return }
        val ins = if (sel) 2.5f * d else if (strong) 1.2f * d else 0f
        val rc = RectF(rc0.left + ins, rc0.top + ins, rc0.right - ins, rc0.bottom - ins - (if (strong && !sel) 0.8f * d else 0f)); val rr = capR(r, rc.height(), d)
        p.style = Paint.Style.FILL
        if (sel) {
            p.color = Color.BLACK; p.shader = LinearGradient(0f, rc.top, 0f, rc.bottom, Skin.mix(glowCol, 0.30f), Skin.mix(glowCol, 0.14f), Shader.TileMode.CLAMP); c.drawRoundRect(rc, rr, rr, p); p.shader = null
            p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f * d; p.color = glowCol; glowEdge(c, rc, rr, ins, a(glowCol, 0xD0), d, p)
            p.strokeWidth = d; p.color = 0x40FFFFFF; c.drawLine(rc.left + rr * 0.8f, rc.top + 1.6f * d, rc.right - rr * 0.8f, rc.top + 1.6f * d, p)
            return }
        if (strong) {
            // тень под кнопкой — она «стоит» над панелью
            p.color = 0x80000000.toInt(); c.drawRoundRect(RectF(rc.left, rc.top + 1.5f * d, rc.right, rc.bottom + 1.5f * d), rr, rr, p)
            p.color = Color.BLACK; p.shader = LinearGradient(0f, rc.top, 0f, rc.bottom, intArrayOf(0xFF1E2B37.toInt(), 0xFF141E28.toInt(), 0xFF0E161E.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP); c.drawRoundRect(rc, rr, rr, p); p.shader = null
            p.style = Paint.Style.STROKE; p.strokeWidth = d; p.shader = LinearGradient(0f, rc.top, 0f, rc.bottom, 0xFF33475A.toInt(), 0xFF1A2531.toInt(), Shader.TileMode.CLAMP); c.drawRoundRect(rc, rr, rr, p); p.shader = null
            p.color = 0x30FFFFFF; c.drawLine(rc.left + rr * 0.8f, rc.top + 1.2f * d, rc.right - rr * 0.8f, rc.top + 1.2f * d, p)
            return }
        p.color = Color.BLACK; p.shader = LinearGradient(0f, rc.top, 0f, rc.bottom, 0xF2152330.toInt(), 0xF20D1821.toInt(), Shader.TileMode.CLAMP); c.drawRoundRect(rc, rr, rr, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = d; p.shader = LinearGradient(0f, rc.top, 0f, rc.bottom, 0xFF2A3B4B.toInt(), 0xFF141E28.toInt(), Shader.TileMode.CLAMP); c.drawRoundRect(rc, rr, rr, p); p.shader = null
        p.color = 0x16FFFFFF; c.drawLine(rc.left + rr, rc.top + d, rc.right - rr, rc.top + d, p)
    }
    /** Светящаяся кромка (p — уже обводка нужного цвета и толщины). Свечение наружу — не дальше отступа ins до края вида и обрезано
     *  скруглённым краем: раньше тень 5–6 dp при отступе 2,5–3 dp обрезал прямоугольник вида — вокруг нажатой (выбранной) кнопки
     *  был виден квадратный засвет. Внутрь — полное мягкое свечение (там оно не обрезается). */
    fun glowEdge(c: Canvas, rc: RectF, rr: Float, ins: Float, glowA: Int, d: Float, p: Paint) {
        c.save(); c.clipPath(Path().apply { addRoundRect(rc, rr, rr, Path.Direction.CW) }); p.setShadowLayer(6 * d, 0f, 0f, glowA); c.drawRoundRect(rc, rr, rr, p); c.restore()
        if (ins > d) { val o = RectF(rc.left - ins, rc.top - ins, rc.right + ins, rc.bottom + ins); val or = rr + ins
            c.save(); c.clipPath(Path().apply { addRoundRect(o, or, or, Path.Direction.CW) }); p.setShadowLayer(ins * 0.55f, 0f, 0f, glowA); c.drawRoundRect(rc, rr, rr, p); c.restore() }
        p.clearShadowLayer() }
    /** Подложка переключателя «Простой | Pro»: утопленная тёмная таблетка. */
    class Seg(private val d: Float) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val rc = RectF()
        override fun draw(c: Canvas) { val b = bounds; rc.set(b.left + d, b.top + d, b.right - d, b.bottom - d); val rr = capR(99 * d, rc.height(), d)
            if (Prem.on) { Prem.seg(c, rc, d, p); return }
            p.style = Paint.Style.FILL; p.color = 0xFF070C11.toInt(); c.drawRoundRect(rc, rr, rr, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = d; p.shader = LinearGradient(0f, rc.top, 0f, rc.bottom, 0xFF05080B.toInt(), 0xFF2A3A4A.toInt(), Shader.TileMode.CLAMP); c.drawRoundRect(rc, rr, rr, p); p.shader = null }
        override fun setAlpha(al: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
    /** Выбранный пункт с цветом свечения (у «Pro» — фиолетовый). */
    class Lit(private val col: Int, private val r: Float, private val d: Float) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val rc = RectF()
        override fun draw(c: Canvas) { val b = bounds; rc.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
            if (Prem.on) { Prem.panel(c, RectF(rc.left + 1.5f * d, rc.top + 1.5f * d, rc.right - 1.5f * d, rc.bottom - 1.5f * d), r, false, false, d, p, lit = true); return }
            panel(c, rc, r, true, false, d, p, col) }
        override fun setAlpha(al: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
    /** Ручка ползунка — металлический шарик с бликом. */
    class Knob(private val d: Float) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(c: Canvas) { val b = bounds; val x = b.exactCenterX(); val y = b.exactCenterY(); val r = min(b.width(), b.height()) / 2f - 2 * d
            p.style = Paint.Style.FILL; p.color = 0x90000000.toInt(); c.drawCircle(x, y + 1.5f * d, r, p)
            p.shader = RadialGradient(x - r * 0.35f, y - r * 0.4f, rgR(r * 1.5f), intArrayOf(0xFFFFFFFF.toInt(), 0xFFC4CED6.toInt(), 0xFF6E7B86.toInt()), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP); c.drawCircle(x, y, r, p); p.shader = null
            p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = 0xFF46525C.toInt(); c.drawCircle(x, y, r, p) }
        override fun getIntrinsicWidth() = (24 * d).toInt()
        override fun getIntrinsicHeight() = (24 * d).toInt()
        override fun setAlpha(al: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** Плитка задержки канала (как на эскизе): тёмное стекло, сине-голубая светящаяся кромка, справа — точечная матрица
     *  (серые точки, часть горит цветом канала). */
    class Tile(private val col: Int, private val d: Float) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val rc = RectF()
        override fun draw(c: Canvas) {
            val b = bounds; rc.set(b.left + 3 * d, b.top + 3 * d, b.right - 3 * d, b.bottom - 3 * d); val r = 10 * d
            p.style = Paint.Style.FILL; p.shader = LinearGradient(0f, rc.top, 0f, rc.bottom, 0xFF132332.toInt(), 0xFF0A141D.toInt(), Shader.TileMode.CLAMP); c.drawRoundRect(rc, r, r, p); p.shader = null
            p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f * d; p.color = 0xFF6F95B8.toInt(); glowEdge(c, rc, r, 3 * d, a(glow, 0x80), d, p)
            p.strokeWidth = d; p.color = 0x26FFFFFF; c.drawLine(rc.left + r, rc.top + 1.6f * d, rc.right - r, rc.top + 1.6f * d, p)
            p.color = a(glow, 0x55); c.drawLine(rc.left + r, rc.bottom - 1.4f * d, rc.right - r, rc.bottom - 1.4f * d, p)
            // матрица 4×4: серые точки, некоторые горят цветом канала
            p.style = Paint.Style.FILL; val s = 4.6f * d; val x0 = rc.right - 4 * s - 4 * d; val y0 = rc.top + (rc.height() - 4 * s) / 2 + s * 0.25f
            for (i in 0 until 4) for (j in 0 until 4) { val lit = ((i * 5 + j * 3 + (col and 7)) % 7) == 0
                p.color = if (lit) a(col, 0xE0) else 0x3390A4B6; c.drawRoundRect(x0 + i * s, y0 + j * s, x0 + i * s + s * 0.62f, y0 + j * s + s * 0.62f, 0.8f * d, 0.8f * d, p) }
        }
        override fun setAlpha(al: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** Значок процессора в квадратной рамке со свечением — кнопка «DSP» в шапке (выключено — красная). */
    class ChipBadge(private val on: Boolean, private val d: Float) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val rc = RectF()
        override fun draw(c: Canvas) {
            val b = bounds; val col = if (on) (if (Prem.on) Prem.GOLD_TXT else 0xFF8FC0E8.toInt()) else C.red; rc.set(b.left + 3 * d, b.top + 3 * d, b.right - 3 * d, b.bottom - 3 * d)
            if (Prem.on) { p.style = Paint.Style.FILL; p.color = Prem.BTN; c.drawRoundRect(rc, 7 * d, 7 * d, p); p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = if (on) Prem.a(Prem.GOLD, 0x90) else col; c.drawRoundRect(rc, 7 * d, 7 * d, p)
                val ic = Skin.ChipIcon(col, on, d); val m = (rc.width() * 0.2f).toInt(); ic.setBounds(rc.left.toInt() + m, rc.top.toInt() + m, rc.right.toInt() - m, rc.bottom.toInt() - m); ic.draw(c); return }
            p.style = Paint.Style.FILL; p.shader = LinearGradient(0f, rc.top, 0f, rc.bottom, 0xFF1A2836.toInt(), 0xFF0C141C.toInt(), Shader.TileMode.CLAMP); c.drawRoundRect(rc, 6 * d, 6 * d, p); p.shader = null
            p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f * d; p.color = a(if (on) glow else col, 0x90); glowEdge(c, rc, 6 * d, 3 * d, a(if (on) glow else col, 0xA0), d, p)
            val ic = Skin.ChipIcon(col, on, d); val m = (rc.width() * 0.2f).toInt(); ic.setBounds(rc.left.toInt() + m, rc.top.toInt() + m, rc.right.toInt() - m, rc.bottom.toInt() - m); ic.draw(c)
        }
        override fun getIntrinsicWidth() = (30 * d).toInt()
        override fun getIntrinsicHeight() = (30 * d).toInt()
        override fun setAlpha(al: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** Декор схемы (как на эскизе): точечные сетки в углах с подписями «x», «Y», «Sub», квадратная сетка справа сверху. */
    fun frame(c: Canvas, w: Float, h: Float, d: Float, p: Paint) {
        if (Prem.on) { Prem.grid(c, w, h, d, p); return }
        p.style = Paint.Style.FILL
        fun dots(x0: Float, y0: Float, n: Int, m: Int) { for (i in 0 until n) for (j in 0 until m) { p.color = if ((i * 3 + j) % 7 == 0) 0x669FB6C8 else 0x2A9FB6C8; c.drawCircle(x0 + i * 10 * d, y0 + j * 10 * d, 1.1f * d, p) } }
        fun box(x0: Float, y0: Float, s: Float) { p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, 0.6f * d); p.color = 0x229FB6C8; var k = 0f; while (k <= s + 0.1f) { c.drawLine(x0 + k, y0, x0 + k, y0 + s, p); c.drawLine(x0, y0 + k, x0 + s, y0 + k, p); k += s / 4 }; p.style = Paint.Style.FILL }
        dots(12 * d, 22 * d, 6, 5); dots(12 * d, h - 58 * d, 5, 5)
        box(w - 46 * d, 26 * d, 34 * d); box(w - 46 * d, h - 46 * d, 34 * d)
        p.color = 0x2A3EA6FF; c.drawCircle(w - 29 * d, 43 * d, 1.6f * d, p)
        p.textSize = 9 * d; p.color = 0x8C9FB6C8.toInt(); p.typeface = Typeface.MONOSPACE
        c.drawText("x", 12 * d, 15 * d, p); c.drawText("x", w - 14 * d, 22 * d, p); c.drawText("Y", 12 * d, h - 64 * d, p); c.drawText("Sub", w - 46 * d, h - 50 * d, p); p.typeface = Typeface.DEFAULT
    }

    /**
     * Машина сверху — чертёж тонкими светящимися линиями, в настоящих размерах (метры): кузов, колёса, зеркала, капот,
     * лобовое и заднее стёкла, приборная панель с экраном магнитолы и рулём (руль — перед водителем), консоль, передние
     * кресла, задний диван (или грузовой отсек фургона), двери. X(x), Z(z) — метры → пиксели (x — поперёк, z — от лобового
     * назад, перед — сверху). w2 — половина ширины кузова; zF/zR — передний и задний бампер; headZ — где голова сидящих
     * впереди (кресла ставятся под неё), seatX — от середины до кресла; driverLeft — руль слева; rear — есть задний ряд.
     */
    fun car(c: Canvas, X: (Double) -> Float, Z: (Double) -> Float, w2: Double, zF: Double, zR: Double, headZ: Double, seatX: Double, driverLeft: Boolean, rear: Boolean, d: Float, p: Paint) {
        if (Prem.on && carTint == null) carTheme(null)   // «Premium» — свои цвета чертежа (серые линии без синего свечения)
        fun x(f: Double) = X(f * w2)
        val body = Path().apply {
            moveTo(X(0.0), Z(zF))
            cubicTo(x(-0.55), Z(zF), x(-0.88), Z(zF + 0.02), x(-0.93), Z(zF + 0.16))
            cubicTo(x(-0.97), Z(zF + 0.35), x(-0.95), Z(zF + 0.65), x(-0.91), Z(zF + 0.95))
            cubicTo(x(-0.97), Z(0.55), x(-1.0), Z(zR - 1.8), x(-1.0), Z(zR - 0.95))
            cubicTo(x(-1.0), Z(zR - 0.5), x(-0.97), Z(zR - 0.12), x(-0.82), Z(zR - 0.03))
            cubicTo(x(-0.6), Z(zR), x(-0.3), Z(zR), X(0.0), Z(zR))
            cubicTo(x(0.3), Z(zR), x(0.6), Z(zR), x(0.82), Z(zR - 0.03))
            cubicTo(x(0.97), Z(zR - 0.12), x(1.0), Z(zR - 0.5), x(1.0), Z(zR - 0.95))
            cubicTo(x(1.0), Z(zR - 1.8), x(0.97), Z(0.55), x(0.91), Z(zF + 0.95))
            cubicTo(x(0.95), Z(zF + 0.65), x(0.97), Z(zF + 0.35), x(0.93), Z(zF + 0.16))
            cubicTo(x(0.88), Z(zF + 0.02), x(0.55), Z(zF), X(0.0), Z(zF)); close() }
        // кузов: тёмная заливка, кромка светится
        p.style = Paint.Style.FILL; p.shader = LinearGradient(0f, Z(zF), 0f, Z(zR), intArrayOf(tf(0x40182A3A), tf(0x30101E2C), tf(0x400C1722)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP); c.drawPath(body, p); p.shader = null
        // зеркала у основания стоек
        for (sd in intArrayOf(-1, 1)) { val m = Path().apply { moveTo(X(sd * (w2 * 0.92)), Z(-0.10)); lineTo(X(sd * (w2 + 0.15)), Z(-0.05)); quadTo(X(sd * (w2 + 0.19)), Z(0.04), X(sd * (w2 + 0.14)), Z(0.10)); lineTo(X(sd * (w2 * 0.93)), Z(0.10)); close() }
            p.style = Paint.Style.FILL; p.color = tf(0xF00E1C2A.toInt()); c.drawPath(m, p); stroke(c, m, p, d, 0x90) }
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d; p.color = if (carTint == null) 0xD8C2D3E0.toInt() else a(carInk, 0xD8); p.setShadowLayer(5 * d, 0f, 0f, a(carGlow, 0x55)); c.drawPath(body, p); p.clearShadowLayer()
        // капот: две выштамповки и решётка радиатора
        stroke(c, Path().apply { moveTo(x(-0.50), Z(zF + 0.10)); quadTo(x(-0.62), Z((zF - 0.6) / 2), x(-0.58), Z(-0.62)); moveTo(x(0.50), Z(zF + 0.10)); quadTo(x(0.62), Z((zF - 0.6) / 2), x(0.58), Z(-0.62))
            moveTo(x(-0.40), Z(zF + 0.035)); quadTo(X(0.0), Z(zF + 0.07), x(0.40), Z(zF + 0.035)) }, p, d, 0x58)
        // фары
        for (sd in intArrayOf(-1, 1)) stroke(c, Path().apply { moveTo(x(sd * 0.62), Z(zF + 0.05)); quadTo(x(sd * 0.86), Z(zF + 0.08), x(sd * 0.90), Z(zF + 0.22)) }, p, d, 0xB0, 1.8f, glow = true)
        // лобовое: от капота к крыше, заметно сужается
        // лобовое: от капота к крыше (перед панелью), заметно сужается
        val ws = Path().apply { moveTo(x(-0.92), Z(-0.56)); quadTo(X(0.0), Z(-0.70), x(0.92), Z(-0.56)); lineTo(x(0.84), Z(0.0)); quadTo(X(0.0), Z(-0.07), x(-0.84), Z(0.0)); close() }
        p.style = Paint.Style.FILL; p.shader = LinearGradient(0f, Z(-0.66), 0f, Z(0.0), a(carGlow, 0x2E), a(carGlow, 0x08), Shader.TileMode.CLAMP); c.drawPath(ws, p); p.shader = null; stroke(c, ws, p, d, 0x9A)
        // блики на стекле
        stroke(c, Path().apply { moveTo(x(-0.55), Z(-0.50)); lineTo(x(-0.30), Z(-0.12)); moveTo(x(-0.42), Z(-0.52)); lineTo(x(-0.22), Z(-0.22)) }, p, d, 0x30)
        // крыша: стойки по бокам салона
        val zw = zR - 1.05
        stroke(c, Path().apply { moveTo(x(-0.84), Z(0.0)); cubicTo(x(-0.88), Z(0.9), x(-0.88), Z(zw - 0.6), x(-0.80), Z(zw)); moveTo(x(0.84), Z(0.0)); cubicTo(x(0.88), Z(0.9), x(0.88), Z(zw - 0.6), x(0.80), Z(zw)) }, p, d, 0x70)
        // заднее стекло и крышка багажника
        val rw = Path().apply { moveTo(x(-0.80), Z(zw)); quadTo(X(0.0), Z(zw - 0.06), x(0.80), Z(zw)); lineTo(x(0.70), Z(zR - 0.52)); quadTo(X(0.0), Z(zR - 0.46), x(-0.70), Z(zR - 0.52)); close() }
        p.style = Paint.Style.FILL; p.color = a(carGlow, 0x12); c.drawPath(rw, p); stroke(c, rw, p, d, 0x90)
        stroke(c, Path().apply { moveTo(x(-0.78), Z(zR - 0.24)); quadTo(X(0.0), Z(zR - 0.17), x(0.78), Z(zR - 0.24)) }, p, d, 0x50)
        for (sd in intArrayOf(-1, 1)) stroke(c, Path().apply { moveTo(x(sd * 0.60), Z(zR - 0.05)); quadTo(x(sd * 0.85), Z(zR - 0.08), x(sd * 0.92), Z(zR - 0.25)) }, p, d, 0x90, 1.6f)
        // двери: зазоры и ручки по бортам
        for (gz in doubleArrayOf(0.02, headZ + 0.42, zw - 0.05)) stroke(c, Path().apply { moveTo(x(-0.99), Z(gz)); lineTo(x(-0.90), Z(gz)); moveTo(x(0.99), Z(gz)); lineTo(x(0.90), Z(gz)) }, p, d, 0x60)
        // приборная панель: дуга во всю ширину сразу за стеклом, экран магнитолы посередине светится
        val dash = Path().apply { moveTo(x(-0.86), Z(0.10)); quadTo(X(0.0), Z(0.0), x(0.86), Z(0.10)); lineTo(x(0.84), Z(0.30)); quadTo(X(0.0), Z(0.22), x(-0.84), Z(0.30)); close() }
        p.style = Paint.Style.FILL; p.color = tf(0x80102233.toInt()); c.drawPath(dash, p); stroke(c, dash, p, d, 0x88)
        p.style = Paint.Style.FILL; p.color = a(carGlow, 0x40); p.setShadowLayer(4 * d, 0f, 0f, a(carGlow, 0x90)); c.drawRoundRect(X(-0.13), Z(0.09), X(0.13), Z(0.17), 2 * d, 2 * d, p); p.clearShadowLayer()
        // щиток приборов перед водителем — полукруглый козырёк
        val dx = (if (driverLeft) -1 else 1) * seatX
        stroke(c, Path().apply { moveTo(X(dx - 0.20), Z(0.24)); quadTo(X(dx), Z(0.10), X(dx + 0.20), Z(0.24)) }, p, d, 0x99, 1.2f)
        // дефлекторы по краям панели
        for (sd in intArrayOf(-1, 1)) stroke(c, Path().apply { addRoundRect(RectF(min(x(sd * 0.70), x(sd * 0.58)), Z(0.12), max(x(sd * 0.70), x(sd * 0.58)), Z(0.20)), 2 * d, 2 * d, Path.Direction.CW) }, p, d, 0x66)
        // кресла: голова сидящего — у переднего края спинки
        for (sd in intArrayOf(-1, 1)) seat(c, X(sd * seatX), headZ, X, Z, sd * seatX, d, p)
        // руль — перед водителем: обод (сверху — овал), ступица, спицы
        val wx = X((if (driverLeft) -1 else 1) * seatX); val wz = min(headZ - 0.56, 0.62); val wr = (X(0.19) - X(0.0)); val wy = Z(wz); val wry = Z(wz + 0.075) - wy
        p.style = Paint.Style.STROKE; p.strokeWidth = 2.2f * d; p.color = a(carInk, 0xD8); p.setShadowLayer(5 * d, 0f, 0f, a(carGlow, 0x90)); c.drawOval(wx - wr, wy - wry, wx + wr, wy + wry, p); p.clearShadowLayer()
        p.strokeWidth = 1.4f * d; c.drawLine(wx - wr * 0.92f, wy, wx + wr * 0.92f, wy, p); c.drawLine(wx, wy, wx, wy + wry * 0.95f, p)
        p.style = Paint.Style.FILL; p.color = a(carInk, 0xB8); c.drawOval(wx - wr * 0.24f, wy - wry * 0.35f, wx + wr * 0.24f, wy + wry * 0.35f, p)
        // центральная консоль с ручкой КПП
        val cr = RectF(X(-0.09), Z(0.29), X(0.09), Z(headZ + 0.08)); p.style = Paint.Style.FILL; p.color = tf(0xB00E1D2C.toInt()); c.drawRoundRect(cr, 6 * d, 6 * d, p)
        stroke(c, Path().apply { addRoundRect(cr, 6 * d, 6 * d, Path.Direction.CW) }, p, d, 0x80)
        p.style = Paint.Style.FILL; p.color = a(carInk, 0x99); c.drawCircle(X(0.0), Z(headZ - 0.36), 3.4f * d, p)
        // задний ряд: диван на три места с подголовниками — или грузовой отсек (фургон)
        val rz = headZ + 0.88
        if (rear && rz + 0.2 < zw + 0.25) {
            val bench = RectF(x(-0.80), Z(rz - 0.42), x(0.80), Z(rz - 0.02)); p.style = Paint.Style.FILL; p.shader = LinearGradient(0f, bench.top, 0f, bench.bottom, tf(0xC0213140.toInt()), tf(0xC0141F2A.toInt()), Shader.TileMode.CLAMP); c.drawRoundRect(bench, 10 * d, 10 * d, p); p.shader = null
            stroke(c, Path().apply { addRoundRect(bench, 10 * d, 10 * d, Path.Direction.CW) }, p, d, 0x99)
            for (k in 1..2) { val sx = bench.left + bench.width() * k / 3f; stroke(c, Path().apply { moveTo(sx, bench.top + 6 * d); lineTo(sx, bench.bottom - 3 * d) }, p, d, 0x55) }
            val back = RectF(x(-0.82), Z(rz - 0.03), x(0.82), Z(rz + 0.17)); p.style = Paint.Style.FILL; p.shader = LinearGradient(0f, back.top, 0f, back.bottom, tf(0xD0273A4C.toInt()), tf(0xD0152230.toInt()), Shader.TileMode.CLAMP); c.drawRoundRect(back, 8 * d, 8 * d, p); p.shader = null
            stroke(c, Path().apply { addRoundRect(back, 8 * d, 8 * d, Path.Direction.CW) }, p, d, 0x99)
            for (k in 0..2) { val sx = bench.left + bench.width() * (k + 0.5f) / 3f; val hw = (X(0.12) - X(0.0)); val hr = RectF(sx - hw, Z(rz + 0.03), sx + hw, Z(rz + 0.12))
                p.style = Paint.Style.FILL; p.color = tf(0xD0152B3E.toInt()); c.drawRoundRect(hr, 5 * d, 5 * d, p); stroke(c, Path().apply { addRoundRect(hr, 5 * d, 5 * d, Path.Direction.CW) }, p, d, 0x80) }
        } else if (!rear) {
            stroke(c, Path().apply { moveTo(x(-0.86), Z(headZ + 0.30)); lineTo(x(0.86), Z(headZ + 0.30)) }, p, d, 0x80, 1.4f)
            var rzz = headZ + 0.5; while (rzz < zR - 0.4) { stroke(c, Path().apply { moveTo(x(-0.70), Z(rzz)); lineTo(x(0.70), Z(rzz)) }, p, d, 0x24); rzz += 0.22 } }
    }
    private fun seat(c: Canvas, sx: Float, headZ: Double, X: (Double) -> Float, Z: (Double) -> Float, xm: Double, d: Float, p: Paint) {
        val hw = (X(xm + 0.25) - X(xm)); val r = hw * 0.34f
        fun fill(rc: RectF, rr: Float, top: Int, bot: Int) { p.style = Paint.Style.FILL; p.shader = LinearGradient(0f, rc.top, 0f, rc.bottom, top, bot, Shader.TileMode.CLAMP); c.drawRoundRect(rc, rr, rr, p); p.shader = null }
        // подушка (впереди головы) с боковыми валиками и строчкой, спинка (у головы, скруглённая), подголовник за головой
        val cush = RectF(sx - hw * 0.88f, Z(headZ - 0.52), sx + hw * 0.88f, Z(headZ - 0.03))
        fill(cush, r, tf(0xC0213140.toInt()), tf(0xC0141F2A.toInt())); stroke(c, Path().apply { addRoundRect(cush, r, r, Path.Direction.CW) }, p, d, 0xB0)
        val inner = RectF(cush.left + hw * 0.26f, cush.top + hw * 0.18f, cush.right - hw * 0.26f, cush.bottom - hw * 0.08f)
        stroke(c, Path().apply { addRoundRect(inner, r * 0.6f, r * 0.6f, Path.Direction.CW) }, p, d, 0x60)
        for (k in 1..3) { val yy = inner.top + inner.height() * k / 4f; stroke(c, Path().apply { moveTo(inner.left + 2 * d, yy); lineTo(inner.right - 2 * d, yy) }, p, d, 0x30) }
        val back = Path().apply { moveTo(sx - hw, Z(headZ - 0.02)); quadTo(sx, Z(headZ - 0.10), sx + hw, Z(headZ - 0.02)); lineTo(sx + hw * 0.92f, Z(headZ + 0.17)); quadTo(sx, Z(headZ + 0.22), sx - hw * 0.92f, Z(headZ + 0.17)); close() }
        p.style = Paint.Style.FILL; p.shader = LinearGradient(0f, Z(headZ - 0.08), 0f, Z(headZ + 0.2), tf(0xD0273A4C.toInt()), tf(0xD0152230.toInt()), Shader.TileMode.CLAMP); c.drawPath(back, p); p.shader = null; stroke(c, back, p, d, 0xC0)
        val hr = RectF(sx - hw * 0.46f, Z(headZ + 0.04), sx + hw * 0.46f, Z(headZ + 0.13))
        fill(hr, 5 * d, tf(0xE02C4155.toInt()), tf(0xE01A2836.toInt())); stroke(c, Path().apply { addRoundRect(hr, 5 * d, 5 * d, Path.Direction.CW) }, p, d, 0xA0)
    }
    private fun stroke(c: Canvas, path: Path, p: Paint, d: Float, al: Int, wk: Float = 1f, glow: Boolean = false) {
        p.style = Paint.Style.STROKE; p.strokeWidth = wk * d; p.color = a(carInk, al)
        if (glow) p.setShadowLayer(6 * d, 0f, 0f, a(carGlow, 0x90)); c.drawPath(path, p); if (glow) p.clearShadowLayer()
    }

    /** Динамик — светящиеся кольца цвета канала: ореол, внешнее кольцо с засечками, яркое кольцо, тёмный диффузор, центр.
     *  lv — уровень сейчас (0…1): ореол растёт; sel — выбранный канал (белое кольцо); rx/ry — размер (овал). */
    fun speaker(c: Canvas, x: Float, y: Float, rx: Float, ry: Float, col: Int, lv: Float, sel: Boolean, mute: Boolean, d: Float, p: Paint) {
        if (Prem.on) { Prem.speaker(c, x, y, rx, ry, col, lv, sel, mute, d, p); return }
        val cl = if (mute) C.mut else col
        val g = max(rx, ry) * (2.3f + 0.6f * lv)
        p.style = Paint.Style.FILL; p.shader = RadialGradient(x, y, rgR(g), a(cl, (0x70 + 0x50 * lv).toInt()), a(cl, 0), Shader.TileMode.CLAMP); c.drawCircle(x, y, g, p); p.shader = null
        // внешнее кольцо с засечками (как шкала)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.1f * d; p.color = a(cl, 0x80)
        val o = RectF(x - rx * 1.55f, y - ry * 1.55f, x + rx * 1.55f, y + ry * 1.55f)
        for (k in 0 until 4) c.drawArc(o, k * 90f + 12f, 66f, false, p)
        p.strokeWidth = 2.4f * d; p.color = cl; p.setShadowLayer(7 * d, 0f, 0f, cl); c.drawOval(x - rx, y - ry, x + rx, y + ry, p); p.clearShadowLayer()
        p.style = Paint.Style.FILL; p.color = 0xE0060D15.toInt(); c.drawOval(x - rx * 0.72f, y - ry * 0.72f, x + rx * 0.72f, y + ry * 0.72f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = a(cl, 0xA0); c.drawOval(x - rx * 0.48f, y - ry * 0.48f, x + rx * 0.48f, y + ry * 0.48f, p)
        p.style = Paint.Style.FILL; p.color = cl; c.drawCircle(x, y, max(1.6f * d, min(rx, ry) * 0.18f), p)
        if (sel) { p.style = Paint.Style.STROKE; p.strokeWidth = 2.2f * d; p.color = Color.WHITE; p.setShadowLayer(8 * d, 0f, 0f, cl); c.drawOval(x - rx * 1.85f, y - ry * 1.85f, x + rx * 1.85f, y + ry * 1.85f, p); p.clearShadowLayer() }
        p.style = Paint.Style.FILL
    }
    /** Сабвуфер — квадратный корпус с диффузором (как на чертеже), свечение цвета канала. */
    fun sub(c: Canvas, x: Float, y: Float, s: Float, col: Int, lv: Float, sel: Boolean, mute: Boolean, d: Float, p: Paint) {
        if (Prem.on) { Prem.sub(c, x, y, s, lv, sel, mute, d, p); return }
        val cl = if (mute) C.mut else col
        p.style = Paint.Style.FILL; p.shader = RadialGradient(x, y, rgR(s * 2.2f), a(cl, (0x60 + 0x50 * lv).toInt()), a(cl, 0), Shader.TileMode.CLAMP); c.drawCircle(x, y, s * 2.2f, p); p.shader = null
        val bx = RectF(x - s, y - s, x + s, y + s)
        p.shader = LinearGradient(0f, bx.top, 0f, bx.bottom, 0xFF1A2A38.toInt(), 0xFF0B141D.toInt(), Shader.TileMode.CLAMP); c.drawRoundRect(bx, s * 0.22f, s * 0.22f, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f * d; p.color = a(cl, 0xC0); p.setShadowLayer(6 * d, 0f, 0f, cl); c.drawRoundRect(bx, s * 0.22f, s * 0.22f, p); p.clearShadowLayer()
        p.style = Paint.Style.FILL; p.shader = RadialGradient(x - s * 0.2f, y - s * 0.25f, rgR(s * 0.8f), 0xFF3A4652.toInt(), 0xFF05090D.toInt(), Shader.TileMode.CLAMP); c.drawCircle(x, y, s * 0.74f, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = 0x55FFFFFF; c.drawCircle(x, y, s * 0.74f, p); c.drawCircle(x, y, s * 0.3f, p)
        if (sel) { p.strokeWidth = 2.2f * d; p.color = Color.WHITE; c.drawRoundRect(RectF(bx.left - 5 * d, bx.top - 5 * d, bx.right + 5 * d, bx.bottom + 5 * d), s * 0.3f, s * 0.3f, p) }
        p.style = Paint.Style.FILL
    }
    /** Пунктирная дуга от динамика к слушателю (как трасса сигнала на схеме), со свечением. */
    fun route(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, col: Int, d: Float, p: Paint) {
        if (Prem.on) { Prem.route(c, x0, y0, x1, y1, col, d, p); return }
        val mx = (x0 + x1) / 2; val my = (y0 + y1) / 2; val dx = x1 - x0; val dy = y1 - y0; val k = 0.18f
        val path = Path().apply { moveTo(x0, y0); quadTo(mx - dy * k, my + dx * k, x1, y1) }
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.3f * d; p.color = a(col, 0xA8); p.pathEffect = DashPathEffect(floatArrayOf(2.5f * d, 4f * d), 0f)
        p.setShadowLayer(4 * d, 0f, 0f, a(col, 0xA0)); c.drawPath(path, p); p.clearShadowLayer(); p.pathEffect = null
    }
    /** Слушатель сверху: человек в кресле — плечи, голова (волосы сзади, лицо вперёд), впереди — стрелка «смотрит вперёд».
     *  Мягкое свечение и пунктирное кольцо — за него берут пальцем; тащат — кольцо и свечение больше. */
    fun listener(c: Canvas, x: Float, y: Float, drag: Boolean, d: Float, p: Paint) {
        if (Prem.on) { Prem.listener(c, x, y, drag, d, p); return }
        val g = (if (drag) 36 else 28) * d
        p.style = Paint.Style.FILL; p.shader = RadialGradient(x, y, rgR(g), a(glow, 0x50), a(glow, 0), Shader.TileMode.CLAMP); c.drawCircle(x, y, g, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = a(glow, if (drag) 0xD0 else 0x66); p.pathEffect = DashPathEffect(floatArrayOf(3 * d, 3 * d), 0f); c.drawCircle(x, y, (if (drag) 24 else 20) * d, p); p.pathEffect = null
        // плечи: широкий овал, руки чуть вперёд (к рулю)
        val sh = Path().apply { moveTo(x - 15 * d, y + 7 * d); quadTo(x - 16 * d, y - 1 * d, x - 9 * d, y - 2 * d); lineTo(x + 9 * d, y - 2 * d); quadTo(x + 16 * d, y - 1 * d, x + 15 * d, y + 7 * d)
            quadTo(x, y + 12 * d, x - 15 * d, y + 7 * d); close() }
        p.style = Paint.Style.FILL; p.shader = LinearGradient(0f, y - 2 * d, 0f, y + 11 * d, a(glow, 0xF0), a(Skin.mix(glow, 0.5f), 0xF0), Shader.TileMode.CLAMP); c.drawPath(sh, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f * d; p.color = a(Skin.mix(glow, 1.35f), 0xE0); c.drawPath(sh, p)
        p.strokeWidth = 2.6f * d; p.strokeCap = Paint.Cap.ROUND; p.color = a(Skin.mix(glow, 0.8f), 0xE0)
        c.drawLine(x - 13 * d, y + 1 * d, x - 11 * d, y - 8 * d, p); c.drawLine(x + 13 * d, y + 1 * d, x + 11 * d, y - 8 * d, p); p.strokeCap = Paint.Cap.BUTT
        // голова: лицо (светлое) и волосы (сзади), тёмная обводка — отделяет от плеч
        val hy = y - 2.5f * d; val hr = 7.4f * d
        p.style = Paint.Style.FILL; p.color = 0xFFE8F4FF.toInt(); p.setShadowLayer(6 * d, 0f, 0f, glow); c.drawCircle(x, hy, hr, p); p.clearShadowLayer()
        p.color = 0xFF27394B.toInt(); c.drawArc(RectF(x - hr, hy - hr, x + hr, hy + hr), 20f, 140f, true, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f * d; p.color = 0xFF0A1622.toInt(); c.drawCircle(x, hy, hr, p)
        // куда смотрит — вперёд
        p.color = a(glow, 0xE0); p.strokeWidth = 1.8f * d; p.strokeCap = Paint.Cap.ROUND
        c.drawLine(x - 4 * d, hy - hr - 3 * d, x, hy - hr - 7 * d, p); c.drawLine(x + 4 * d, hy - hr - 3 * d, x, hy - hr - 7 * d, p); p.strokeCap = Paint.Cap.BUTT; p.style = Paint.Style.FILL
    }
}
