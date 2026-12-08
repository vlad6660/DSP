package app.carsound

import android.graphics.*
import android.graphics.drawable.Drawable
import kotlin.math.*

/**
 * Темы «со своими фишками» (по эскизам): Хэллоуин (готика), Новый год, Лес, Океан, Неон, Чёрная (AMOLED), Тёмная.
 * Устроены как «Стекло» (тот же макет и все функции), но со своим фоном-рисунком, своими карточками и кнопками,
 * своим меню (снизу или слева), значками, сценой и эквалайзером. Всё рисуется кодом, картинок в сборке нет.
 */
object Fx {
    val keys = setOf("halloween", "newyear", "forest", "ocean", "neon", "amoled", "dark")
    val on get() = Skin.key in keys
    val k get() = Skin.key
    /** Меню слева (и на телефоне): Новый год — лента с шарами, Океан — перископ, AMOLED — вертикальные подписи. */
    val left get() = k == "newyear" || k == "ocean" || k == "amoled"
    /** Значки в «подложке» (шар, спил, пузырь) — крупнее обычных. */
    val bigIcons get() = k == "newyear" || k == "forest" || k == "ocean"
    /** Подпись выбранной кнопки (цвет на выделении). */
    fun onAcc(): Int = when (k) { "halloween" -> 0xFF1B0A02.toInt(); "newyear" -> 0xFFB0101E.toInt(); "forest" -> 0xFF0B2A0B.toInt(); "ocean" -> 0xFF021529.toInt()
        "amoled" -> Color.BLACK; else -> Color.WHITE }
    /** Шрифт заголовков. */
    fun title(): Typeface? = when (k) {
        "halloween", "newyear" -> Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC); "forest" -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
        "ocean", "amoled" -> Typeface.create("sans-serif-light", Typeface.NORMAL); "neon" -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD_ITALIC); else -> null }
    fun titleSpacing(): Float = when (k) { "ocean" -> 0.16f; "halloween" -> 0.06f; "neon" -> 0.06f; "forest" -> 0.04f; else -> 0f }
    private fun r(s: Double): Float { val x = sin(s) * 10000; return (x - floor(x)).toFloat() }
    private fun a(c: Int, al: Int) = (c and 0x00FFFFFF) or (al shl 24)

    /** Фон страницы — рисунок темы. */
    class Art(private val d: Float) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val path = Path()
        override fun draw(c: Canvas) {
            val b = bounds; val w = b.width().toFloat(); val h = b.height().toFloat(); if (w <= 0 || h <= 0) return
            p.style = Paint.Style.FILL; p.color = Color.BLACK
            when (k) {
                "halloween" -> {
                    p.shader = RadialGradient(w * 0.78f, h * 0.04f, rgR(max(w, h) * 0.75f), intArrayOf(0xFF3A2050.toInt(), 0xFF160B20.toInt(), 0xFF07040B.toInt()), floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP); c.drawRect(b, p); p.shader = null
                    // месяц
                    val mx = w * 0.62f; val my = 64 * d; p.color = 0x10FFE3B8; c.drawCircle(mx, my, 46 * d, p)
                    path.rewind(); path.addCircle(mx, my, 24 * d, Path.Direction.CW); val cut = Path().apply { addCircle(mx + 11 * d, my - 6 * d, 20 * d, Path.Direction.CW) }; path.op(cut, Path.Op.DIFFERENCE); p.color = 0xD8FFEFD2.toInt(); c.drawPath(path, p)
                    // летучие мыши
                    p.color = 0xFF07040B.toInt(); for ((x, y, s) in listOf(Triple(w * 0.80f, 120 * d, 1f), Triple(w * 0.20f, 150 * d, 0.7f))) { path.rewind(); path.moveTo(x, y); path.rQuadTo(6 * d * s, -6 * d * s, 12 * d * s, 0f); path.rQuadTo(3 * d * s, -3 * d * s, 6 * d * s, -1.5f * d * s); path.rQuadTo(-1.5f * d * s, 4.5f * d * s, 3 * d * s, 6 * d * s); path.rQuadTo(-6 * d * s, -1.5f * d * s, -9 * d * s, 3 * d * s); path.rQuadTo(-3 * d * s, -4.5f * d * s, -9 * d * s, -3 * d * s); path.rQuadTo(4.5f * d * s, -1.5f * d * s, 3 * d * s, -6 * d * s); path.close(); c.drawPath(path, p) }
                    // собор в тумане внизу
                    val g = h - 64 * d; p.color = 0xE60B0612.toInt(); path.rewind(); path.moveTo(0f, h); path.lineTo(0f, g)
                    val tw = listOf(0.08f to 40f, 0.30f to 58f, 0.66f to 48f, 0.90f to 34f)
                    var x0 = 0f; for ((fx, th) in tw) { val x = w * fx; path.lineTo(x - 16 * d, g); path.lineTo(x - 16 * d, g - th * 0.5f * d); path.lineTo(x, g - th * d); path.lineTo(x + 16 * d, g - th * 0.5f * d); path.lineTo(x + 16 * d, g); x0 = x }
                    path.lineTo(w, g); path.lineTo(w, h); path.close(); c.drawPath(path, p)
                    p.color = 0x0EB9A6D0; for (i in 0..2) c.drawOval(w * (0.2f + i * 0.33f) - 160 * d, g + (i * 10 - 22) * d, w * (0.2f + i * 0.33f) + 160 * d, g + (i * 10 + 22) * d, p)
                }
                "newyear" -> {
                    p.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(0xFF8D0F1C.toInt(), 0xFF6A0914.toInt(), 0xFF3A050C.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP); c.drawRect(b, p); p.shader = null
                    for (i in 0 until 80) { p.color = a(Color.WHITE, (60 + 140 * r(i + 2.0)).toInt()); c.drawCircle(r(i * 3.3) * w, r(i * 7.1) * h, (1 + 2.3f * r(i.toDouble())) * d, p) }
                    // гирлянда по верху
                    p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = 0xFF1E4A22.toInt(); path.rewind(); path.moveTo(-10f, 26 * d); var x = -10f; while (x < w) { path.quadTo(x + 25 * d, 40 * d, x + 50 * d, 26 * d); x += 50 * d }; c.drawPath(path, p); p.style = Paint.Style.FILL
                    val cols = intArrayOf(0xFFFFD36E.toInt(), 0xFF7FE0A0.toInt(), 0xFF9FD8FF.toInt(), 0xFFFF6B6B.toInt()); var i = 0; x = 15 * d
                    while (x < w) { p.color = a(cols[i % 4], 70); c.drawCircle(x, 34 * d, 9 * d, p); p.color = cols[i % 4]; c.drawCircle(x, 34 * d, 3.5f * d, p); x += 50 * d; i++ }
                }
                "forest" -> {
                    p.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(0xFF1B3A26.toInt(), 0xFF10261A.toInt(), 0xFF07130C.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP); c.drawRect(b, p); p.shader = null
                    p.color = 0xE60A1D10.toInt(); var i = 0; var x = -10 * d; while (x < w) { val th = (40 + 60 * r(i.toDouble())) * d; path.rewind(); path.moveTo(x, h); path.lineTo(x + 16 * d, h - th); path.lineTo(x + 32 * d, h); path.close(); c.drawPath(path, p); x += 30 * d; i++ }
                    for (j in 0 until 18) { val fx = r(j * 2.3) * w; val fy = h * 0.15f + r(j * 5.1) * h * 0.7f; p.color = 0x22E6FF7A; c.drawCircle(fx, fy, 6 * d, p); p.color = 0xCCE6FF7A.toInt(); c.drawCircle(fx, fy, 1.8f * d, p) }
                }
                "ocean" -> {
                    p.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(0xFF0B4A73.toInt(), 0xFF062C4D.toInt(), 0xFF021529.toInt()), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP); c.drawRect(b, p); p.shader = null
                    p.color = 0x08BFF0FF; for (i in 0 until 6) { val x = w * (0.15f + i * 0.16f); path.rewind(); path.moveTo(x, 0f); path.lineTo(x - 40 * d, h); path.lineTo(x + 20 * d, h); path.lineTo(x + 30 * d, 0f); path.close(); c.drawPath(path, p) }
                    p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = 0x48BFF0FF; for (i in 0 until 28) c.drawCircle(r(i * 4.1) * w, r(i * 2.9) * h, (1.5f + 5 * r(i.toDouble())) * d, p); p.style = Paint.Style.FILL
                }
                "neon" -> {
                    p.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(0xFF12002A.toInt(), 0xFF0A0018.toInt(), 0xFF050010.toInt()), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP); c.drawRect(b, p); p.shader = null
                    val hz = h - 110 * d; p.shader = RadialGradient(w / 2, h - 30 * d, 120 * d, 0x30FF3DF2, 0x00FF3DF2, Shader.TileMode.CLAMP); c.drawCircle(w / 2, h - 30 * d, 120 * d, p); p.shader = null
                    p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = 0x40FF3DF2; for (i in 0 until 6) { val y = hz + i * i * 4 * d; c.drawLine(0f, y, w, y, p) }
                    p.color = 0x333DF5FF; for (i in -9..9) c.drawLine(w / 2 + i * 10 * d, hz, w / 2 + i * 60 * d, h, p); p.style = Paint.Style.FILL
                    p.color = 0x99FFFFFF.toInt(); for (i in 0 until 30) c.drawCircle(r(i * 9.1) * w, r(i * 1.7) * h * 0.6f, 0.9f * d, p)
                }
                "amoled" -> c.drawColor(Color.BLACK)
                else -> { p.shader = LinearGradient(0f, 0f, 0f, h, 0xFF16191F.toInt(), 0xFF0F1115.toInt(), Shader.TileMode.CLAMP); c.drawRect(b, p); p.shader = null }
            }
        }
        override fun setAlpha(a: Int) {}; override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.OPAQUE
    }

    /** Фон бокового меню: лента с шарами (Новый год), латунная труба перископа (Океан), тонкая черта (AMOLED). */
    fun railBg(d: Float): Drawable = object : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(c: Canvas) { val b = bounds; val w = b.width().toFloat(); val h = b.height().toFloat()
            when (k) {
                "newyear" -> { p.shader = LinearGradient(0f, 0f, w, 0f, 0xFF5A0610.toInt(), 0xFF7A0B14.toInt(), Shader.TileMode.CLAMP); c.drawRect(b, p); p.shader = null
                    var y = 0f; var i = 0; while (y < h) { p.color = if (i % 2 == 0) 0xFFFFD36E.toInt() else Color.WHITE; c.drawRect(w / 2 - 1.5f * d, y, w / 2 + 1.5f * d, y + 8 * d, p); y += 8 * d; i++ }
                    p.color = Color.WHITE; c.drawRect(w - 3 * d, 0f, w, h, p) }
                "ocean" -> { p.shader = LinearGradient(0f, 0f, w, 0f, 0xFF04182B.toInt(), 0xFF0B2A44.toInt(), Shader.TileMode.CLAMP); c.drawRect(b, p)
                    p.shader = LinearGradient(w / 2 - 4 * d, 0f, w / 2 + 4 * d, 0f, intArrayOf(0xFF7A5A1E.toInt(), 0xFFE0C070.toInt(), 0xFF7A5A1E.toInt()), null, Shader.TileMode.CLAMP); c.drawRect(w / 2 - 4 * d, 0f, w / 2 + 4 * d, h, p); p.shader = null
                    p.color = 0xFFC9A24A.toInt(); c.drawRect(w - 3 * d, 0f, w, h, p) }
                else -> { c.drawColor(Color.BLACK); p.color = 0xFF1D1D1D.toInt(); c.drawRect(w - d, 0f, w, h, p) }
            } }
        override fun setAlpha(a: Int) {}; override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.OPAQUE
    }

    /** Карточки, кнопки, чипы (вместо «стекла»). sel — выбранная; strong — вторичная (кнопка/чип). */
    fun panel(c: Canvas, rc: RectF, r0: Float, sel: Boolean, strong: Boolean, d: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG); val rr = min(r0, rc.height() / 2)
        fun shape(top: Float, bot: Float) = Path().apply { addRoundRect(rc, floatArrayOf(top, top, top, top, bot, bot, bot, bot), Path.Direction.CW) }
        when (k) {
            "halloween" -> { // готика: верх скруглён сильнее (арка), низ — почти прямой; свет свечи снизу
                val big = rc.height() > 90 * d; val sh = shape(if (big) max(rr, 26 * d) else rr, if (big) 10 * d else rr * 0.4f)
                p.shader = if (sel) LinearGradient(0f, rc.top, 0f, rc.bottom, 0xFFFFB15A.toInt(), 0xFFE8641A.toInt(), Shader.TileMode.CLAMP)
                    else LinearGradient(0f, rc.top, 0f, rc.bottom, if (strong) 0xD8241630.toInt() else 0xE81A1024.toInt(), if (strong) 0xE0140A1C.toInt() else 0xF00C0712.toInt(), Shader.TileMode.CLAMP)
                c.drawPath(sh, p); p.shader = null
                if (!sel && big) { p.shader = LinearGradient(0f, rc.bottom - 40 * d, 0f, rc.bottom, 0x00FF8A1F, 0x1CFF8A1F, Shader.TileMode.CLAMP); c.drawPath(sh, p); p.shader = null }
                p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = if (sel) 0x66FFE2B0 else 0x40FFB15A; c.drawPath(sh, p)
            }
            "newyear" -> {
                val sh = shape(rr, rr)
                // тёмно-красная подложка гасит снег за текстом, сверху — белая дымка
                if (!sel) { p.color = 0xA6400810.toInt(); c.drawPath(sh, p) }
                p.color = if (sel) Color.WHITE else if (strong) 0x26FFFFFF else 0x1FFFFFFF; c.drawPath(sh, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = if (sel) Color.WHITE else 0x59FFFFFF; c.drawPath(sh, p)
                if (!sel && !strong && rc.height() > 110 * d) { // меховая опушка сверху у больших карточек
                    p.style = Paint.Style.FILL; p.color = 0xEEFFFFFF.toInt(); val s = 7 * d; var x = rc.left + rr; while (x < rc.right - rr) { c.drawCircle(x, rc.top + 1.5f * d, s * 0.62f, p); x += s * 1.15f } }
            }
            "forest" -> {
                val sh = shape(rr, rr)
                if (strong || sel) { // дерево: доска с волокнами
                    p.shader = LinearGradient(0f, rc.top, 0f, rc.bottom, if (sel) 0xFF9BE15D.toInt() else 0xFF8A5E3A.toInt(), if (sel) 0xFF4F9A2E.toInt() else 0xFF5C3D24.toInt(), Shader.TileMode.CLAMP); c.drawPath(sh, p); p.shader = null
                    c.save(); c.clipPath(sh); p.color = if (sel) 0x14000000 else 0x1C000000; var x = rc.left; while (x < rc.right) { c.drawRect(x, rc.top, x + 1.5f * d, rc.bottom, p); x += 11 * d }; c.restore()
                    p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = 0xFF3A2414.toInt(); c.drawPath(sh, p)
                } else { // карточка: тёмная зелень в деревянной рамке
                    p.color = 0xE6102418.toInt(); c.drawPath(sh, p); p.style = Paint.Style.STROKE; p.strokeWidth = 2.2f * d; p.color = 0xFF5C3D24.toInt(); c.drawPath(sh, p)
                    p.strokeWidth = d; p.color = 0x40A8774A; c.drawPath(Path().apply { val i = RectF(rc); i.inset(3 * d, 3 * d); addRoundRect(i, max(0f, rr - 3 * d), max(0f, rr - 3 * d), Path.Direction.CW) }, p) }
            }
            "ocean" -> {
                val sh = shape(rr, rr)
                p.shader = if (sel) RadialGradient(rc.centerX(), rc.centerY(), rgR(max(rc.width(), rc.height()) * 0.7f), 0xFF3FE0FF.toInt(), 0xFF1A8FC0.toInt(), Shader.TileMode.CLAMP)
                    else LinearGradient(0f, rc.top, 0f, rc.bottom, if (strong) 0xCC0A3358.toInt() else 0xB8062848.toInt(), if (strong) 0xDD04213C.toInt() else 0xD8021629.toInt(), Shader.TileMode.CLAMP)
                c.drawPath(sh, p); p.shader = null
                p.style = Paint.Style.STROKE; p.strokeWidth = (if (strong) 1.4f else 2f) * d; p.color = if (strong && !sel) 0xFF2A6D96.toInt() else 0xFFC9A24A.toInt(); c.drawPath(sh, p)
            }
            "neon" -> {
                val sh = shape(min(rr, 14 * d), min(rr, 14 * d))
                p.color = if (sel) 0x38FF3DF2 else if (strong) 0xCC0A0018.toInt() else 0xE6030008.toInt(); c.drawPath(sh, p)
                p.style = Paint.Style.STROKE
                if (sel) { p.strokeWidth = 4 * d; p.color = 0x55FF3DF2; c.save(); c.clipPath(sh); c.drawPath(sh, p); c.restore() }
                p.strokeWidth = (if (sel) 1.8f else 1.3f) * d; p.color = if (sel) 0xFFFF3DF2.toInt() else if (strong) 0xFF5A3A8A.toInt() else 0xFF2A1A40.toInt(); c.drawPath(sh, p)
            }
            "amoled" -> { val sh = shape(rr, rr); p.color = if (sel) Color.WHITE else Color.BLACK; c.drawPath(sh, p); p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = if (sel) Color.WHITE else 0xFF262626.toInt(); c.drawPath(sh, p) }
            else -> { val sh = shape(rr, rr)
                p.shader = if (sel) LinearGradient(rc.left, rc.top, rc.right, rc.bottom, 0xFF6C8CFF.toInt(), 0xFF46C2FF.toInt(), Shader.TileMode.CLAMP) else null
                p.color = if (strong) 0xFF1D2129.toInt() else 0xFF181B22.toInt(); c.drawPath(sh, p); p.shader = null
                p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = if (sel) 0x40FFFFFF else 0xFF272C36.toInt(); c.drawPath(sh, p) }
        }
    }

    /** Значок меню: «подложка» темы + знак. kind — как в NavIcon; i — номер пункта (цвет шара). */
    fun navIcon(c: Canvas, kind: String, col: Int, sel: Boolean, s: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        val idx = listOf("scene", "eq", "dyn", "bass", "q4", "play", "site", "web", "set", "info", "more", "space").indexOf(kind).coerceAtLeast(0)
        var symCol = col
        when (k) {
            "halloween" -> if (sel) { // арка и огонёк свечи
                val path = Path().apply { moveTo(3f, 24f); lineTo(3f, 11f); quadTo(3f, 2.5f, 12f, -1f); quadTo(21f, 2.5f, 21f, 11f); lineTo(21f, 24f); close() }
                p.style = Paint.Style.FILL; p.color = 0x26FF9632; c.drawPath(path, p); p.style = Paint.Style.STROKE; p.strokeWidth = 0.8f; p.color = 0x80FFB15A.toInt(); c.drawPath(path, p)
                p.style = Paint.Style.FILL; p.color = 0xFFFFD58A.toInt(); val f = Path().apply { moveTo(12f, -6f); cubicTo(9.6f, -2f, 10.4f, 1f, 12f, 1.6f); cubicTo(13.6f, 1f, 14.4f, -2f, 12f, -6f); close() }; c.drawPath(f, p) }
            "newyear" -> { val cols = intArrayOf(0xFFD7263D.toInt(), 0xFF2F8F4A.toInt(), 0xFF2B5FBF.toInt(), 0xFFC98A10.toInt(), 0xFF7A3FB0.toInt(), 0xFF0F7D78.toInt())
                p.style = Paint.Style.FILL; p.color = 0xFFFFD36E.toInt(); c.drawRoundRect(9.5f, -1.5f, 14.5f, 2.5f, 1f, 1f, p); p.color = cols[idx % cols.size]; c.drawCircle(12f, 13f, 11.5f, p)
                p.color = 0x55FFFFFF; c.drawOval(5.5f, 5f, 11.5f, 9f, p); if (sel) { p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f; p.color = Color.WHITE; c.drawCircle(12f, 13f, 12.2f, p) }; symCol = Color.WHITE }
            "forest" -> { p.style = Paint.Style.FILL; p.color = 0xFF5C3D24.toInt(); c.drawCircle(12f, 12f, 12f, p); p.color = if (sel) 0xFFC9935E.toInt() else 0xFFA8774A.toInt(); c.drawCircle(12f, 12f, 10.4f, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 0.5f; p.color = 0xAA8A5E3A.toInt(); for (rr in floatArrayOf(8f, 6f, 4f)) c.drawCircle(12f, 12f, rr, p)
                if (sel) { p.strokeWidth = 1.2f; p.color = 0xFFE6FF7A.toInt(); c.drawCircle(12f, 12.0f, 12.4f, p) }; symCol = if (sel) 0xFF2A1606.toInt() else 0xFF4A2E16.toInt() }
            "ocean" -> { p.style = Paint.Style.FILL; p.shader = RadialGradient(8f, 7f, 16f, intArrayOf(0x8CFFFFFF.toInt(), if (sel) 0xCC3FE0FF.toInt() else 0x662A6D96, if (sel) 0xFF1A8FC0.toInt() else 0x992A6D96.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
                c.drawCircle(12f, 12f, 11.5f, p); p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = 0.7f; p.color = if (sel) 0xFFBFF0FF.toInt() else 0xFF5AA6CF.toInt(); c.drawCircle(12f, 12f, 11.5f, p); symCol = if (sel) Color.WHITE else 0xFFBFE6F7.toInt() }
            "neon" -> if (sel) p.setShadowLayer(3f, 0f, 0f, col)
        }
        // сам знак (поменьше, если есть подложка)
        val inner = k == "newyear" || k == "forest" || k == "ocean"
        c.save(); if (inner) { c.translate(12f, 12.5f); c.scale(0.58f, 0.58f); c.translate(-12f, -12f) }
        p.style = Paint.Style.STROKE; p.strokeWidth = if (inner) 2.6f else 2f; p.color = symCol
        sym(c, kind, p); c.restore(); p.clearShadowLayer()
    }
    /** Знаки 24×24: общий для всех тем смысл. */
    fun sym(c: Canvas, kind: String, p: Paint) {
        fun dot(x: Float, y: Float, r: Float) { val st = p.style; p.style = Paint.Style.FILL; c.drawCircle(x, y, r, p); p.style = st }
        when (kind) {
            "space" -> { dot(5f, 12f, 2.2f); c.drawArc(RectF(1f, 6f, 13f, 18f), -45f, 90f, false, p); c.drawArc(RectF(-3f, 2f, 17f, 22f), -45f, 90f, false, p); c.drawArc(RectF(-7f, -2f, 21f, 26f), -45f, 90f, false, p) }
            "scene" -> { dot(12f, 12f, 2.6f); c.drawArc(RectF(6.5f, 6.5f, 17.5f, 17.5f), 130f, 100f, false, p); c.drawArc(RectF(6.5f, 6.5f, 17.5f, 17.5f), -50f, 100f, false, p); c.drawArc(RectF(2.5f, 2.5f, 21.5f, 21.5f), 140f, 80f, false, p); c.drawArc(RectF(2.5f, 2.5f, 21.5f, 21.5f), -40f, 80f, false, p) }
            "eq" -> { val hs = floatArrayOf(6f, 11f, 8f, 13f, 5f); for (i in 0..4) { val x = 4f + i * 4f; c.drawLine(x, 19f, x, 19f - hs[i], p) } }
            "dyn" -> { val pa = Path().apply { moveTo(2f, 15f); lineTo(6f, 9f); lineTo(10f, 16f); lineTo(14f, 7f); lineTo(18f, 15f); lineTo(22f, 11f) }; c.drawPath(pa, p) }
            "bass" -> { c.drawCircle(12f, 12f, 8.5f, p); c.drawCircle(12f, 12f, 4f, p); dot(12f, 12f, 1.4f) }
            "q4" -> for ((x, y) in listOf(4f to 4f, 13f to 4f, 4f to 13f, 13f to 13f)) c.drawRoundRect(x, y, x + 7f, y + 7f, 2f, 2f, p)
            "play" -> { val pa = Path().apply { moveTo(8f, 5f); lineTo(19f, 12f); lineTo(8f, 19f); close() }; val st = p.style; p.style = Paint.Style.FILL; c.drawPath(pa, p); p.style = st }
            "site" -> { c.drawCircle(12f, 12f, 8.5f, p); c.drawLine(3.5f, 12f, 20.5f, 12f, p); c.drawOval(8f, 3.5f, 16f, 20.5f, p) }
            "web" -> { c.drawCircle(12f, 12f, 8.5f, p); val pa = Path().apply { moveTo(15.5f, 8.5f); lineTo(13.4f, 13.4f); lineTo(8.5f, 15.5f); lineTo(10.6f, 10.6f); close() }; c.drawPath(pa, p) }
            "info" -> { c.drawCircle(12f, 12f, 8.5f, p); c.drawLine(12f, 11f, 12f, 16f, p); dot(12f, 7.8f, 1.2f) }
            "more" -> { dot(6f, 12f, 1.9f); dot(12f, 12f, 1.9f); dot(18f, 12f, 1.9f) }
            else -> { c.drawCircle(12f, 12f, 3f, p); for (a in 0 until 8) { val t = a * PI / 4; c.drawLine((12 + 6 * cos(t)).toFloat(), (12 + 6 * sin(t)).toFloat(), (12 + 8.5 * cos(t)).toFloat(), (12 + 8.5 * sin(t)).toFloat(), p) } }
        }
    }

    /** Сцена: рамка вокруг салона (витраж, снежный шар, поляна, сонар, экран монитора). b — контур машины. */
    fun sceneFrame(c: Canvas, b: RectF, w: Float, h: Float, d: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG); val cx = b.centerX(); val cy = b.centerY(); val R = min(w / 2 - 6 * d, h / 2 - 4 * d)
        when (k) {
            "halloween" -> { p.color = 0xFF0E0816.toInt(); c.drawCircle(cx, cy, R, p)
                val r0 = R * 0.66f; val cols = intArrayOf(0xFF3B1D52.toInt(), 0xFF2A1438.toInt(), 0xFF4A2412.toInt(), 0xFF2A1438.toInt())
                for (i in 0 until 12) { val a0 = i * 30f; val pa = Path().apply { arcTo(RectF(cx - R * 0.9f, cy - R * 0.9f, cx + R * 0.9f, cy + R * 0.9f), a0, 30f); arcTo(RectF(cx - r0, cy - r0, cx + r0, cy + r0), a0 + 30f, -30f); close() }
                    p.style = Paint.Style.FILL; p.color = cols[i % 4]; c.drawPath(pa, p); p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = 0x4DFFB15A; c.drawPath(pa, p) }
                p.style = Paint.Style.FILL; p.shader = RadialGradient(cx, cy, rgR(r0), 0x28FF9A2A, 0x00FF9A2A, Shader.TileMode.CLAMP); c.drawCircle(cx, cy, r0, p); p.shader = null
                p.style = Paint.Style.STROKE; p.strokeWidth = 2.5f * d; p.color = 0x73FFB15A; c.drawCircle(cx, cy, R, p) }
            "newyear" -> { p.color = 0x732A0408; c.drawCircle(cx, cy, R, p)
                p.color = 0xD9FFFFFF.toInt(); val pa = Path().apply { moveTo(cx - R * 0.86f, cy + R * 0.45f); quadTo(cx, cy + R * 0.25f, cx + R * 0.86f, cy + R * 0.45f); lineTo(cx + R * 0.72f, cy + R * 0.75f); quadTo(cx, cy + R * 0.92f, cx - R * 0.72f, cy + R * 0.75f); close() }; c.drawPath(pa, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 2.5f * d; p.color = 0x99FFFFFF.toInt(); c.drawCircle(cx, cy, R, p)
                p.strokeWidth = 4 * d; p.strokeCap = Paint.Cap.ROUND; p.color = 0x80FFFFFF.toInt(); c.drawArc(RectF(cx - R + 10 * d, cy - R + 10 * d, cx + R - 10 * d, cy + R - 10 * d), 200f, 50f, false, p) }
            "forest" -> { p.color = 0xFF0C1F12.toInt(); c.drawCircle(cx, cy, R, p)
                for (i in 0 until 16) { val a0 = i / 16.0 * 2 * PI; p.color = if (i % 2 == 0) 0xFF24502A.toInt() else 0xFF1D3D22.toInt(); c.drawCircle(cx + R * 0.86f * cos(a0).toFloat(), cy + R * 0.86f * sin(a0).toFloat(), R * (0.16f + 0.05f * r(i.toDouble())), p) }
                p.color = 0xFF3F6B2C.toInt(); c.drawCircle(cx, cy, R * 0.70f, p); p.shader = RadialGradient(cx, cy, rgR(R * 0.7f), 0x997FB04A.toInt(), 0x002A4A1C, Shader.TileMode.CLAMP); c.drawCircle(cx, cy, R * 0.7f, p); p.shader = null }
            "ocean" -> { p.color = 0xFF021A30.toInt(); c.drawCircle(cx, cy, R, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = 0x2E3FE0FF; for (f in floatArrayOf(0.72f, 0.45f)) c.drawCircle(cx, cy, R * f, p); c.drawLine(cx - R, cy, cx + R, cy, p); c.drawLine(cx, cy - R, cx, cy + R, p)
                p.style = Paint.Style.FILL; p.color = 0x243FE0FF; c.drawArc(RectF(cx - R, cy - R, cx + R, cy + R), -45f, 45f, true, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = 0xFF2A6D96.toInt(); c.drawCircle(cx, cy, R, p) }
            "neon" -> { p.color = 0x0AFFFFFF; var y = 0f; while (y < h) { c.drawRect(0f, y, w, y + d, p); y += 3 * d } }
        }
    }
    /** Динамик на сцене в стиле темы. Возвращает true — нарисован (обычный не нужен). */
    fun speaker(c: Canvas, x: Float, y: Float, col: Int, lv: Float, d: Float): Boolean {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (k) {
            "halloween" -> { p.color = a(col, 40); c.drawCircle(x, y, (12 + 6 * lv) * d, p); p.color = col
                val f = Path().apply { moveTo(x, y - 9 * d); cubicTo(x - 5 * d, y - d, x - 4 * d, y + 5 * d, x, y + 6 * d); cubicTo(x + 4 * d, y + 5 * d, x + 5 * d, y - d, x, y - 9 * d); close() }; c.drawPath(f, p); return true }
            "newyear" -> { p.color = 0xFFFFD36E.toInt(); c.drawRect(x - 2.5f * d, y - 11 * d, x + 2.5f * d, y - 7.5f * d, p); p.color = col; c.drawCircle(x, y, 8 * d, p); p.color = 0x99FFFFFF.toInt(); c.drawCircle(x - 2.5f * d, y - 2.5f * d, 2 * d, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f * d; p.color = a(col, 90); c.drawCircle(x, y, (12 + 6 * lv) * d, p); return true }
            "forest" -> { p.color = 0x2EE6FF7A; c.drawCircle(x, y, (13 + 6 * lv) * d, p); p.color = 0x66E6FF7A; c.drawCircle(x, y, 6.5f * d, p); p.color = 0xFFF8FFC8.toInt(); c.drawCircle(x, y, 3 * d, p); return true }
            "ocean" -> { p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = a(col, 90); c.drawCircle(x, y, (13 + 6 * lv) * d, p); p.color = a(col, 170); c.drawCircle(x, y, 8 * d, p); p.style = Paint.Style.FILL; p.color = col; c.drawCircle(x, y, 3.5f * d, p); return true }
            "neon" -> { p.style = Paint.Style.STROKE; p.strokeWidth = 2.6f * d; p.color = col; p.setShadowLayer(4 * d, 0f, 0f, col); c.drawRect(x - 8 * d, y - 8 * d, x + 8 * d, y + 8 * d, p); p.clearShadowLayer(); p.style = Paint.Style.FILL; c.drawRect(x - 3 * d, y - 3 * d, x + 3 * d, y + 3 * d, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = a(col, 80); val s = (12 + 6 * lv) * d; c.drawRect(x - s, y - s, x + s, y + s, p); return true }
            "amoled" -> { p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f * d; p.color = col; c.drawCircle(x, y, 7 * d, p); p.color = a(col, 60); c.drawCircle(x, y, (11 + 6 * lv) * d, p); return true }
        }
        return false
    }
    /** Слушатель в стиле темы. */
    fun head(c: Canvas, x: Float, y: Float, drag: Boolean, d: Float): Boolean {
        val p = Paint(Paint.ANTI_ALIAS_FLAG); val s = if (drag) 1.25f else 1f
        when (k) {
            "halloween" -> { p.color = 0x30FFB15A; c.drawCircle(x, y, 15 * d * s, p); p.color = 0xFF120A1A.toInt(); c.drawCircle(x, y, 8 * d * s, p); p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = 0xFFF6E9DD.toInt(); c.drawCircle(x, y, 8 * d * s, p); p.style = Paint.Style.FILL; c.drawCircle(x, y, 3 * d, p); return true }
            "newyear" -> { p.color = 0xFFFFE0C8.toInt(); c.drawCircle(x, y, 9 * d * s, p); p.color = 0xFFD0141F.toInt(); val pa = Path().apply { moveTo(x - 10 * d, y - 3 * d); quadTo(x - 2 * d, y - 24 * d, x + 14 * d, y - 11 * d); lineTo(x + 10 * d, y - 3 * d); close() }; c.drawPath(pa, p)
                p.color = Color.WHITE; c.drawRoundRect(x - 11 * d, y - 6 * d, x + 11 * d, y - 1.5f * d, 2.5f * d, 2.5f * d, p); c.drawCircle(x + 15 * d, y - 11 * d, 3.2f * d, p); return true }
            "neon" -> { p.color = Color.WHITE; c.drawRect(x - 6 * d * s, y - 6 * d * s, x + 6 * d * s, y + 6 * d * s, p); p.color = Color.BLACK; c.drawRect(x - 3 * d, y - 2 * d, x - d, y, p); c.drawRect(x + d, y - 2 * d, x + 3 * d, y, p); return true }
            "amoled" -> { p.color = Color.WHITE; c.drawCircle(x, y, 4.5f * d * s, p); return true }
        }
        return false
    }
    /** Кривая эквалайзера в стиле темы (поверх стандартной не рисуется). true — нарисовано. xs/ys — точки кривой. */
    fun eq(c: Canvas, path: Path, xs: FloatArray, ys: FloatArray, w: Float, h: Float, d: Float): Boolean {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (k) {
            "halloween" -> { val f = Path(path).apply { lineTo(w, h); lineTo(0f, h); close() }; p.shader = LinearGradient(0f, 0f, 0f, h, 0x66FFB15A, 0x00FFB15A, Shader.TileMode.CLAMP); c.drawPath(f, p); p.shader = null
                p.style = Paint.Style.STROKE; p.strokeWidth = 3 * d; p.strokeCap = Paint.Cap.ROUND; p.color = 0xFFFFB15A.toInt(); c.drawPath(path, p); p.strokeWidth = d; p.color = 0xCCFFE2B0.toInt(); c.drawPath(path, p); return true }
            "newyear" -> { p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = 0xFF1E4A22.toInt(); c.drawPath(path, p); p.style = Paint.Style.FILL
                val cols = intArrayOf(0xFFFF5A5A.toInt(), 0xFFFFD36E.toInt(), 0xFF7FE0A0.toInt(), 0xFF9FD8FF.toInt(), 0xFFFF9ADA.toInt()); val step = max(1, xs.size / 14)
                var j = 0; var i = 0; while (i < xs.size) { val col = cols[j % 5]; p.color = a(col, 64); c.drawCircle(xs[i], ys[i] + 6 * d, 8 * d, p); p.color = col; c.drawOval(xs[i] - 3.5f * d, ys[i] + 2 * d, xs[i] + 3.5f * d, ys[i] + 11 * d, p); i += step; j++ }; return true }
            "forest" -> { val f = Path(path).apply { lineTo(w, h); lineTo(0f, h); close() }; p.color = 0xFF26472A.toInt(); c.drawPath(f, p)
                p.color = 0xFF0F2A16.toInt(); var x = 6 * d; var i = 0; while (x < w) { val th = (8 + 12 * r(i + 3.0)) * d; val pa = Path().apply { moveTo(x - 5 * d, h); lineTo(x, h - th); lineTo(x + 5 * d, h); close() }; c.drawPath(pa, p); x += 22 * d; i++ }
                p.style = Paint.Style.STROKE; p.strokeWidth = 2.5f * d; p.color = 0xFF9BE15D.toInt(); c.drawPath(path, p); return true }
            "ocean" -> { val f = Path(path).apply { lineTo(w, h); lineTo(0f, h); close() }; p.shader = LinearGradient(0f, 0f, 0f, h, 0x8C3FE0FF.toInt(), 0x0D2B7BFF, Shader.TileMode.CLAMP); c.drawPath(f, p); p.shader = null
                p.style = Paint.Style.STROKE; p.strokeWidth = 2.5f * d; p.color = 0xFFBFF0FF.toInt(); c.drawPath(path, p); return true }
            "neon" -> { val zero = h / 2; val bw = max(3 * d, w / xs.size * 0.66f)
                for (i in xs.indices) { val top = ys[i]; var y = h - 3 * d; var n = 0; while (y > top) { p.color = if (y < zero - h * 0.25f) 0xFFFF3DF2.toInt() else if (y < zero) 0xFFFFE53D.toInt() else 0xFF3DF5FF.toInt(); c.drawRect(xs[i] - bw / 2, y - 3.5f * d, xs[i] + bw / 2, y, p); y -= 5.5f * d; n++ } }; return true }
            "amoled" -> { p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f * d; p.color = Color.WHITE; c.drawPath(path, p); p.color = 0xFF222222.toInt(); p.strokeWidth = d; c.drawLine(0f, h / 2, w, h / 2, p); return true }
        }
        return false
    }
}
