package app.carsound

import android.graphics.*
import android.graphics.drawable.Drawable
import kotlin.math.*

/**
 * Тема «Premium» (по эскизу владельца): тёмный графит, золотой акцент, моноширинные цифры, точечные матрицы на плитках,
 * салон — тонкий чертёж седана на сетке, динамики — цветные кольца, сабвуферы — золотые, к слушателю — пунктир из точек.
 * Это тема из семьи «DSP» ([Dsp.on] = true): тот же макет и все функции (плитки задержек справа, салон во всю высоту слева),
 * меняются только поверхности и рисунки — они здесь. «DSP» и остальные темы этот код не трогает.
 */
object Prem {
    val on get() = Skin.key == "premium"
    /** Золото: кривая EQ, ползунок, бегунок, сабвуферы. */
    const val GOLD = 0xFFD2A262.toInt()
    /** Подпись на приглушённом золоте (выбранная кнопка, пункт меню). */
    const val GOLD_TXT = 0xFFE4C28E.toInt()
    /** Подпись на ярком золоте (выбранный пункт переключателя «Движок | лин. фаза | Динамический»). */
    const val ON_GOLD = 0xFF1C150B.toInt()
    const val BG = 0xFF0C0D11.toInt()
    const val CARD = 0xFF121418.toInt()
    const val EDGE = 0xFF23262D.toInt()
    const val BTN = 0xFF15171C.toInt()
    const val BTN_EDGE = 0xFF34373F.toInt()
    const val TRACK = 0xFF0E1015.toInt()
    /** Меню слева и окна (листы, диалоги). */
    const val RAIL = 0xFF0E1014.toInt()
    const val SHEET = 0xFF14161B.toInt()
    /** Линии чертежа машины. */
    const val INK = 0xFF8E949E.toInt()
    /** Слушатель — голубая точка (как на эскизе). */
    const val HEAD = 0xFF3BB8E8.toInt()
    /** «Бас» на графике EQ — приглушённое золото (штрих и пунктир). */
    const val BASS = 0xFFC08A4E.toInt()
    fun a(c: Int, al: Int) = (c and 0x00FFFFFF) or (al.coerceIn(0, 255) shl 24)
    /** Цифры задержек — моноширинные. */
    val mono: Typeface by lazy { Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) }

    /** Фон страницы: ровный графит, чуть светлее сверху. */
    class Bg : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG); private var sh: Shader? = null
        override fun onBoundsChange(b: Rect) { sh = LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(), intArrayOf(0xFF0F1014.toInt(), BG, 0xFF0A0B0E.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP) }
        override fun draw(c: Canvas) { p.style = Paint.Style.FILL; p.color = BG; p.shader = sh; c.drawRect(bounds, p); p.shader = null }
        override fun setAlpha(al: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.OPAQUE
    }

    /** Панель. Карточка — графит с тонкой кромкой; кнопка (strong) — чуть светлее, серая кромка, скругление как на эскизе (не «таблетка»);
     *  выбранная — приглушённое золото с золотой кромкой; lit — яркое золото (выбранный пункт переключателя). */
    fun panel(c: Canvas, rc: RectF, r: Float, sel: Boolean, strong: Boolean, d: Float, p: Paint, lit: Boolean = false) {
        val rr = Dsp.capR(min(r, (if (sel || strong || lit) 8f else 12f) * d), rc.height(), d)
        p.style = Paint.Style.FILL; p.color = Color.BLACK
        if (lit) { p.shader = LinearGradient(0f, rc.top, 0f, rc.bottom, 0xFFE0B676.toInt(), 0xFFC6965A.toInt(), Shader.TileMode.CLAMP); c.drawRoundRect(rc, rr, rr, p); p.shader = null
            p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = 0x40FFFFFF; c.drawLine(rc.left + rr, rc.top + d, rc.right - rr, rc.top + d, p); return }
        if (sel) { p.shader = LinearGradient(0f, rc.top, 0f, rc.bottom, 0xFF4B3C28.toInt(), 0xFF3A2F20.toInt(), Shader.TileMode.CLAMP); c.drawRoundRect(rc, rr, rr, p); p.shader = null
            p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = a(GOLD, 0x6A); c.drawRoundRect(inset(rc, d * 0.5f), rr, rr, p); return }
        if (strong) { p.color = BTN; c.drawRoundRect(rc, rr, rr, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = BTN_EDGE; c.drawRoundRect(inset(rc, d * 0.5f), rr, rr, p); return }
        p.color = CARD; c.drawRoundRect(rc, rr, rr, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = EDGE; c.drawRoundRect(inset(rc, d * 0.5f), rr, rr, p)
        p.color = 0x0AFFFFFF; c.drawLine(rc.left + rr, rc.top + 1.5f * d, rc.right - rr, rc.top + 1.5f * d, p)
    }
    private fun inset(r: RectF, k: Float) = RectF(r.left + k, r.top + k, r.right - k, r.bottom - k)

    /** Подложка переключателя (Водитель | Центр | Своё место; Движок | лин. фаза | Динамический): тёмная дорожка с кромкой. */
    fun seg(c: Canvas, rc: RectF, d: Float, p: Paint) { val rr = Dsp.capR(9 * d, rc.height(), d)
        p.style = Paint.Style.FILL; p.color = TRACK; c.drawRoundRect(rc, rr, rr, p)
        // кромка дорожки — как у кнопок (BTN_EDGE): на телефоне тёмная кромка терялась, и переключатель читался как надписи
        p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = BTN_EDGE; c.drawRoundRect(inset(rc, d * 0.5f), rr, rr, p) }
    /** Выбранный пункт переключателя: bright — яркое золото (тёмный текст), иначе приглушённое (золотой текст). */
    class Pick(private val bright: Boolean, private val d: Float) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(c: Canvas) { val b = bounds; panel(c, RectF(b.left + 1.5f * d, b.top + 1.5f * d, b.right - 1.5f * d, b.bottom - 1.5f * d), 8 * d, !bright, false, d, p, bright) }
        override fun setAlpha(al: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
    /** Плашка без кромки (строка «Пресет … Свой ›»). */
    class Bar(private val d: Float) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(c: Canvas) { val b = bounds; val rc = RectF(b); val rr = Dsp.capR(8 * d, rc.height(), d)
            p.style = Paint.Style.FILL; p.color = 0xFF1B1E24.toInt(); c.drawRoundRect(rc, rr, rr, p) }
        override fun setAlpha(al: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
    /** Выбранный пункт бокового меню: тёплая приглушённая подложка без кромки. */
    class RailSel(private val d: Float) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(c: Canvas) { val b = bounds; val rc = RectF(b.left + 4 * d, b.top + 2 * d, b.right - 4 * d, b.bottom - 2 * d); val rr = 10 * d
            p.style = Paint.Style.FILL; p.shader = LinearGradient(0f, rc.top, 0f, rc.bottom, 0xFF3D3227.toInt(), 0xFF332A20.toInt(), Shader.TileMode.CLAMP); c.drawRoundRect(rc, rr, rr, p); p.shader = null }
        override fun setAlpha(al: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** Ячейка плитки задержки: справа — точечная матрица (серые точки), справа по краю — разделитель (кроме последней). */
    class Cell(private val last: Boolean, private val d: Float) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(c: Canvas) { val b = bounds
            p.style = Paint.Style.FILL; p.color = 0x30A4AAB4; val s = 4.4f * d; val nx = 7; val ny = 7
            val x0 = b.right - nx * s - 10 * d; val y0 = b.top + (b.height() - (ny - 1) * s) / 2f
            if (x0 > b.left + b.width() * 0.45f) for (i in 0 until nx) for (j in 0 until ny) c.drawCircle(x0 + i * s, y0 + j * s, 0.8f * d, p)
            if (!last) { p.color = EDGE; c.drawRect(b.right - d, b.top + 6 * d, b.right.toFloat(), b.bottom - 6 * d, p) } }
        override fun setAlpha(al: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
    /** Цветная точка канала перед подписью «ПЛ · мс». */
    class Dot(private val col: Int, private val d: Float) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(c: Canvas) { val b = bounds; p.style = Paint.Style.FILL; p.color = col; c.drawCircle(b.exactCenterX(), b.exactCenterY(), min(b.width(), b.height()) / 2f, p) }
        override fun getIntrinsicWidth() = (8 * d).toInt()
        override fun getIntrinsicHeight() = (8 * d).toInt()
        override fun setAlpha(al: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** Дорожка ползунка: толстая, слева золото до бегунка, справа тёмная. Уровень (0…10000) ставит сам SeekBar. */
    class Track(private val d: Float) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onLevelChange(level: Int): Boolean { invalidateSelf(); return true }
        override fun draw(c: Canvas) { val b = bounds; val h = 7 * d; val cy = b.exactCenterY(); val rc = RectF(b.left.toFloat(), cy - h / 2, b.right.toFloat(), cy + h / 2); val rr = h / 2
            p.style = Paint.Style.FILL; p.color = 0xFF22262D.toInt(); c.drawRoundRect(rc, rr, rr, p)
            val x = rc.left + rc.width() * (level / 10000f)
            if (x > rc.left + 1) { p.shader = LinearGradient(0f, rc.top, 0f, rc.bottom, 0xFFDCB070.toInt(), 0xFFC4955A.toInt(), Shader.TileMode.CLAMP); c.drawRoundRect(RectF(rc.left, rc.top, x, rc.bottom), rr, rr, p); p.shader = null } }
        override fun setAlpha(al: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
    /** Бегунок — металлический (серебро с бликом и тонкими кольцами). */
    class Knob(private val d: Float) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(c: Canvas) { val b = bounds; val x = b.exactCenterX(); val y = b.exactCenterY(); val r = min(b.width(), b.height()) / 2f - 1.5f * d
            p.style = Paint.Style.FILL; p.color = 0x90000000.toInt(); c.drawCircle(x, y + 1.2f * d, r, p)
            p.shader = RadialGradient(x - r * 0.3f, y - r * 0.35f, rgR(r * 1.5f), intArrayOf(0xFFFFFFFF.toInt(), 0xFFC9CBCF.toInt(), 0xFF7D8087.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP); c.drawCircle(x, y, r, p); p.shader = null
            p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, 0.6f * d); p.color = 0x33FFFFFF; c.drawCircle(x, y, r * 0.62f, p); c.drawCircle(x, y, r * 0.35f, p)
            p.strokeWidth = d; p.color = 0xFF55585F.toInt(); c.drawCircle(x, y, r, p) }
        override fun getIntrinsicWidth() = (24 * d).toInt()
        override fun getIntrinsicHeight() = (24 * d).toInt()
        override fun setAlpha(al: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** Фон схемы салона: сетка из тонких квадратов (как миллиметровка). */
    fun grid(c: Canvas, w: Float, h: Float, d: Float, p: Paint) {
        p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, 0.6f * d); p.color = 0x12FFFFFF; p.pathEffect = null; p.shader = null
        val s = 22 * d; var x = (w % s) / 2; while (x <= w) { c.drawLine(x, 0f, x, h, p); x += s }
        var y = 0f; while (y <= h) { c.drawLine(0f, y, w, y, p); y += s }
    }
    /** Динамик: цветное кольцо, тёмная середина с оттенком канала, точка в центре; играет — мягкий ореол. */
    fun speaker(c: Canvas, x: Float, y: Float, rx: Float, ry: Float, col: Int, lv: Float, sel: Boolean, mute: Boolean, d: Float, p: Paint) {
        val cl = if (mute) C.mut else col; val r = max(rx, ry) * 1.35f
        if (lv > 0.02f) { p.style = Paint.Style.FILL; p.shader = RadialGradient(x, y, rgR(r * (2f + lv)), a(cl, (0x60 * lv).toInt()), a(cl, 0), Shader.TileMode.CLAMP); c.drawCircle(x, y, r * (2f + lv), p); p.shader = null }
        p.style = Paint.Style.FILL; p.color = 0xF0101217.toInt(); c.drawCircle(x, y, r, p); p.color = a(cl, 0x38); c.drawCircle(x, y, r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 2f * d; p.color = cl; c.drawCircle(x, y, r - d, p)
        p.style = Paint.Style.FILL; p.color = cl; c.drawCircle(x, y, max(2.4f * d, r * 0.32f), p)
        if (sel) { p.style = Paint.Style.STROKE; p.strokeWidth = 1.8f * d; p.color = Color.WHITE; c.drawCircle(x, y, r + 4 * d, p) }
        p.style = Paint.Style.FILL
    }
    /** Сабвуфер: золотое кольцо, внутреннее кольцо, точка (как на эскизе). */
    fun sub(c: Canvas, x: Float, y: Float, s: Float, lv: Float, sel: Boolean, mute: Boolean, d: Float, p: Paint) {
        val cl = if (mute) C.mut else GOLD; val r = s * 1.05f
        if (lv > 0.02f) { p.style = Paint.Style.FILL; p.shader = RadialGradient(x, y, rgR(r * 2f), a(cl, (0x50 * lv).toInt()), a(cl, 0), Shader.TileMode.CLAMP); c.drawCircle(x, y, r * 2f, p); p.shader = null }
        p.style = Paint.Style.FILL; p.color = 0xF0121014.toInt(); c.drawCircle(x, y, r, p); p.color = a(cl, 0x30); c.drawCircle(x, y, r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.8f * d; p.color = cl; c.drawCircle(x, y, r - d, p)
        p.strokeWidth = d; p.color = a(cl, 0x99); c.drawCircle(x, y, r * 0.66f, p)
        p.style = Paint.Style.FILL; p.color = cl; c.drawCircle(x, y, max(2.2f * d, r * 0.17f), p)
        if (sel) { p.style = Paint.Style.STROKE; p.strokeWidth = 1.8f * d; p.color = Color.WHITE; c.drawCircle(x, y, r + 4 * d, p) }
        p.style = Paint.Style.FILL
    }
    /** От динамика к слушателю — прямой пунктир из точек цвета канала. */
    fun route(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, col: Int, d: Float, p: Paint) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.7f * d; p.strokeCap = Paint.Cap.ROUND; p.color = a(col, 0xD8)
        p.pathEffect = DashPathEffect(floatArrayOf(0.01f, 3.6f * d), 0f); c.drawLine(x0, y0, x1, y1, p); p.pathEffect = null; p.strokeCap = Paint.Cap.BUTT
    }
    /** Слушатель — голубая точка с кольцом; тащат — кольцо и ореол больше. */
    fun listener(c: Canvas, x: Float, y: Float, drag: Boolean, d: Float, p: Paint) {
        val g = (if (drag) 26 else 16) * d
        p.style = Paint.Style.FILL; p.shader = RadialGradient(x, y, rgR(g), a(HEAD, 0x55), a(HEAD, 0), Shader.TileMode.CLAMP); c.drawCircle(x, y, g, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = a(HEAD, if (drag) 0xD0 else 0x70); c.drawCircle(x, y, (if (drag) 14 else 9) * d, p)
        p.style = Paint.Style.FILL; p.color = 0xFF0B1A22.toInt(); c.drawCircle(x, y, 6 * d, p); p.color = HEAD; c.drawCircle(x, y, 4.6f * d, p)
    }

    /** График эквалайзера: рамка, сетка с подписями (дБ слева, частоты снизу — по настоящим полосам 20 Гц…20 кГц).
     *  X(i) — полоса i из n (1/3 октавы от 20 Гц). */
    fun eqGrid(c: Canvas, w: Float, h: Float, n: Int, range: Double, X: (Int) -> Float, Y: (Double) -> Float, d: Float, p: Paint) {
        val fr = RectF(0.5f * d, 0.5f * d, w - 0.5f * d, h - 0.5f * d)
        p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = EDGE; c.drawRoundRect(fr, 6 * d, 6 * d, p)
        fun fx(f: Double) = X(0) + (X(n - 1) - X(0)) * (3 * ln(f / 20.0) / ln(2.0) / 30.0).toFloat()
        p.strokeWidth = max(1f, 0.6f * d); p.color = 0x16FFFFFF
        for (f in doubleArrayOf(30.0, 40.0, 50.0, 60.0, 70.0, 80.0, 90.0, 100.0, 200.0, 300.0, 400.0, 500.0, 600.0, 700.0, 800.0, 900.0, 1000.0, 2000.0, 3000.0, 4000.0, 5000.0, 6000.0, 7000.0, 8000.0, 9000.0, 10000.0)) { val x = fx(f); if (x > fr.left + 2 && x < fr.right - 2) c.drawLine(x, fr.top, x, fr.bottom, p) }
        for (v in doubleArrayOf(-12.0, -6.0, 6.0, 12.0)) if (v.absoluteValue <= range) c.drawLine(fr.left, Y(v), fr.right, Y(v), p)
        p.color = 0x2EFFFFFF; p.pathEffect = DashPathEffect(floatArrayOf(4 * d, 4 * d), 0f); c.drawLine(fr.left, Y(0.0), fr.right, Y(0.0), p); p.pathEffect = null
        p.style = Paint.Style.FILL; p.textSize = 9.5f * d; p.color = 0xFF8D929B.toInt(); p.typeface = Typeface.DEFAULT
        val ty = fr.bottom - 5 * d; val th = p.textSize
        // подписи дБ — над своей чертой; у верхнего края — под ней (не за край); на низком графике подпись, налезающая на
        // частоты, не пишется (черта остаётся) — проверено TextAudit на магнитоле и телефоне
        for (v in doubleArrayOf(12.0, 0.0, -12.0)) if (v.absoluteValue <= range) { var y = Y(v) - 3 * d; if (y - th < fr.top + d) y = Y(v) + th + 2 * d
            if (y > ty - th - 2 * d) continue
            c.drawText((if (v > 0) "+" else if (v < 0) "−" else "") + "${v.absoluteValue.toInt()} dB", fr.left + 6 * d, y, p) }
        for ((f, t) in listOf(30.0 to "30", 50.0 to "50", 100.0 to "100", 200.0 to "200", 1000.0 to "1 k", 2000.0 to "2 k", 4000.0 to "4 k")) { val x = fx(f); c.drawText(t, x - p.measureText(t) / 2, ty, p) }
        val last = "16 kHz"; c.drawText(last, min(fx(16000.0) - p.measureText(last) / 2, fr.right - p.measureText(last) - 5 * d), ty, p)
    }
    /** Кривая: заливка золотом сверху вниз и линия (path — уже построенная кривая). */
    fun eqCurve(c: Canvas, path: Path, fill: Path, w: Float, h: Float, d: Float, p: Paint) {
        fill.set(path); fill.lineTo(w, h); fill.lineTo(0f, h); fill.close()
        p.style = Paint.Style.FILL; p.color = Color.BLACK; p.shader = LinearGradient(0f, 0f, 0f, h, a(GOLD, 0x50), a(GOLD, 0x04), Shader.TileMode.CLAMP); c.drawPath(fill, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 2.2f * d; p.strokeCap = Paint.Cap.ROUND; p.color = GOLD; c.drawPath(path, p); p.strokeCap = Paint.Cap.BUTT
    }
    /** Ручки на кривой — золотые точки с тёмной обводкой. */
    fun knobs(c: Canvas, xs: List<Pair<Float, Float>>, d: Float, p: Paint) {
        for ((x, y) in xs) { p.style = Paint.Style.FILL; p.color = 0xFF17130C.toInt(); c.drawCircle(x, y, 6.2f * d, p); p.color = GOLD; c.drawCircle(x, y, 4.8f * d, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = 0x40FFFFFF; c.drawCircle(x, y, 4.8f * d, p) }
        p.style = Paint.Style.FILL
    }
}
