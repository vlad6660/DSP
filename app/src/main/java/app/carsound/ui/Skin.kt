package app.carsound

import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable

/**
 * «Настоящие» темы: меняют не только цвета, а сами поверхности — фон, карточки, кнопки, шапку.
 * Гараж: пол из рифлёного листа, карточки — стальные пластины на заклёпках, шапка с сигнальной лентой,
 * выбранные кнопки — жёлтые таблички с чёрным текстом. Всё рисуется кодом, картинок в сборке нет.
 */
object Skin {
    @Volatile var key = "dark"
    val garage get() = key == "garage"
    /** «Аврора» — родня «Стекла» (холодное стекло + круглые приборы), «Карбон» — родня «Приборов» (карбон, красный свет, меню сверху). */
    val aurora get() = key == "aurora"
    val carbon get() = key == "carbon"
    /** Темы со своими фишками (Fx) устроены как «Стекло»: тот же макет и все функции, свои поверхности. */
    val glass get() = key == "glass" || aurora || key == "dsp" || key == "premium" || Fx.on
    val cockpit get() = key == "cockpit" || carbon
    /** Темы с собственными поверхностями (не просто цвета). */
    val studio get() = key == "studio"
    val real get() = garage || glass || cockpit || studio
    /** Темы с главным экраном по макету (свой экран «Сцена»/«Процессор», своя навигация). */
    val modern get() = glass || cockpit || studio || garage   // «Гараж» — тот же макет и все функции, что в «Стекле», свои стальные поверхности
    /** Палитры для «настоящих» тем: акцент, второй цвет градиента, цвета 4 каналов. */
    class Pal(val id: String, val title: String, val acc: String, val acc2: String, val corner: List<String>)
    val pals = listOf(
        Pal("violet", "Фиолет", "#8B7CFF", "#4FD1FF", listOf("#8B7CFF", "#FF7AB6", "#3DE0C3", "#FFC857")),
        Pal("amber", "Янтарь", "#FFB020", "#FF7A1A", listOf("#FFB020", "#FF5D5D", "#3DDC97", "#42C6FF")),
        Pal("ice", "Лёд", "#42C6FF", "#7CF0E0", listOf("#42C6FF", "#B08CFF", "#3DDC97", "#FFC857")),
        Pal("lime", "Лайм", "#B6E82E", "#3DDC97", listOf("#B6E82E", "#42C6FF", "#FFB020", "#FF7AB6")),
        Pal("ruby", "Рубин", "#FF4D6D", "#FF9A5C", listOf("#FF4D6D", "#FFC857", "#42C6FF", "#3DDC97")),
        Pal("red", "Красный", "#FF2D2D", "#FF6A3D", listOf("#FF2D2D", "#FF2D2D", "#FF9A5C", "#FF9A5C")),
        Pal("mint", "Изумруд", "#34E3A1", "#1FB6FF", listOf("#34E3A1", "#1FB6FF", "#FFC857", "#FF7AB6")),
        // «DSP»: циан и фиолет, каналы — фиолетовые спереди, бирюзовый и янтарный сзади (как на экране калибровки)
        // «DSP» (как на эскизе): синий акцент, фиолетовый «Pro»; у каждого канала свой цвет — ПЛ синий, ПП фиолетовый, ЗЛ бирюзовый, ЗП янтарный
        Pal("hud", "Калибровка", "#3A9BFF", "#9B6BFF", listOf("#4FA3FF", "#B07CFF", "#35D6C0", "#FFB04A")),
        // «Premium» (как на эскизе): золото; каналы — ПЛ голубой, ПП фиолетовый, ЗЛ бирюзовый, ЗП оранжевый
        Pal("gold", "Золото", "#D2A262", "#B8894B", listOf("#3BB0EC", "#B47CFB", "#2CC2B5", "#FF9038")))
    fun defPal(skin: String) = when (skin) { "dsp" -> "hud"; "premium" -> "gold"; "aurora" -> "ice"; "carbon" -> "red"; "cockpit" -> "amber"; "garage" -> "amber"; "studio" -> "lime"; else -> "violet" }
    private fun lum(c: Int) = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0
    fun onColor(c: Int) = if (lum(c) > 0.6) 0xFF10121A.toInt() else Color.WHITE
    private var tile: Bitmap? = null; private var tileKey = ""

    fun mix(c: Int, k: Float): Int {   // k > 1 — светлее, k < 1 — темнее
        fun f(v: Int) = if (k >= 1f) (v + (255 - v) * (k - 1f)).toInt().coerceIn(0, 255) else (v * k).toInt().coerceIn(0, 255)
        return Color.argb(Color.alpha(c), f(Color.red(c)), f(Color.green(c)), f(Color.blue(c)))
    }

    /** Фон страницы: рифлёный лист («ёлочка» из ромбов), еле заметный — текст поверх читается. */
    fun pageBg(res: android.content.res.Resources): Drawable? {
        if (Fx.on) return Fx.Art(res.displayMetrics.density)
        if (Prem.on) return Prem.Bg()
        if (Dsp.on) return Dsp.Bg(res.displayMetrics.density)
        if (glass) return Aurora(res.displayMetrics.density)
        if (cockpit) return Cockpit(res.displayMetrics.density)
        if (!garage) return null
        val d = res.displayMetrics.density; val k = "$d|${C.bg}"
        if (tile == null || tileKey != k) {
            val s = (44 * d).toInt().coerceAtLeast(24); val b = runCatching { Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888) }.getOrNull() ?: return null; val c = Canvas(b)
            c.drawColor(C.bg)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            fun diamond(cx: Float, cy: Float, ang: Float) {
                c.save(); c.rotate(ang, cx, cy)
                val w = s * 0.30f; val h = s * 0.075f
                p.color = mix(C.bg, 0.72f); c.drawOval(cx - w + d * 0.8f, cy - h + d * 0.9f, cx + w + d * 0.8f, cy + h + d * 0.9f, p)   // тень
                p.color = mix(C.bg, 1.07f); c.drawOval(cx - w, cy - h, cx + w, cy + h, p)                                           // выступ
                p.color = mix(C.bg, 1.13f); c.drawOval(cx - w * 0.8f, cy - h * 0.75f, cx + w * 0.5f, cy - h * 0.1f, p)                // блик
                c.restore()
            }
            val q = s / 4f
            diamond(q, q, 45f); diamond(3 * q, 3 * q, 45f); diamond(3 * q, q, -45f); diamond(q, 3 * q, -45f)
            tile = b; tileKey = k
        }
        return BitmapDrawable(res, tile).apply { setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
    }

    /** Стальная пластина: градиент, фаска сверху, заклёпки по углам (для карточек). */
    class Plate(private val base: Int, private val r: Float, private val rivets: Boolean, private val d: Float, private val stroke: Int, private val glow: Boolean = false) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val rc = RectF(); private var sh: Shader? = null
        override fun onBoundsChange(b: Rect) { sh = LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(), intArrayOf(mix(base, if (glow) 1.18f else 1.09f), base, mix(base, 0.86f)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP) }
        override fun draw(c: Canvas) {
            val b = bounds; rc.set(b.left + d * 0.5f, b.top + d * 0.5f, b.right - d * 0.5f, b.bottom - d * 0.5f)
            p.style = Paint.Style.FILL; p.color = Color.BLACK; p.shader = sh; c.drawRoundRect(rc, r, r, p); p.shader = null
            p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = stroke; c.drawRoundRect(rc, r, r, p)
            // фаска: светлая кромка сверху, тёмная снизу
            p.color = 0x30FFFFFF; c.drawLine(rc.left + r, rc.top + d, rc.right - r, rc.top + d, p)
            p.color = 0x50000000; c.drawLine(rc.left + r, rc.bottom - d, rc.right - r, rc.bottom - d, p)
            if (rivets && b.width() > 60 * d && b.height() > 40 * d) {
                val o = 7.5f * d; val rr = 2.3f * d
                for ((x, y) in listOf(rc.left + o to rc.top + o, rc.right - o to rc.top + o, rc.left + o to rc.bottom - o, rc.right - o to rc.bottom - o)) {
                    p.style = Paint.Style.FILL; p.color = 0x70000000; c.drawCircle(x + d * 0.5f, y + d * 0.6f, rr, p)
                    p.color = mix(base, 1.28f); c.drawCircle(x, y, rr, p)
                    p.color = 0x66FFFFFF; c.drawCircle(x - rr * 0.3f, y - rr * 0.35f, rr * 0.38f, p)
                }
            }
        }
        override fun setAlpha(a: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** Полоса с сигнальной лентой (жёлто-чёрные косые полосы) по нижнему или правому краю — шапка и боковая колонка. */
    class Hazard(private val base: Int, private val d: Float, private val side: Boolean = false) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val path = Path()
        override fun draw(c: Canvas) {
            val b = bounds; p.style = Paint.Style.FILL; p.color = base; c.drawRect(b, p)
            val t = 4f * d; val st = 9f * d
            c.save()
            if (side) c.clipRect(b.right - t, b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat()) else c.clipRect(b.left.toFloat(), b.bottom - t, b.right.toFloat(), b.bottom.toFloat())
            p.color = 0xFF15130C.toInt(); c.drawRect(b, p)
            p.color = C.acc
            if (side) { var y = b.top - st; while (y < b.bottom + st) { path.rewind(); path.moveTo(b.right - t, y); path.lineTo(b.right.toFloat(), y - t); path.lineTo(b.right.toFloat(), y - t + st); path.lineTo(b.right - t, y + st); path.close(); c.drawPath(path, p); y += st * 2 } }
            else { var x = b.left - st; while (x < b.right + st) { path.rewind(); path.moveTo(x, b.bottom.toFloat()); path.lineTo(x + t, b.bottom - t); path.lineTo(x + t + st, b.bottom - t); path.lineTo(x + st, b.bottom.toFloat()); path.close(); c.drawPath(path, p); x += st * 2 } }
            c.restore()
        }
        override fun setAlpha(a: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.OPAQUE
        override fun getPadding(r: Rect): Boolean { r.set(0, 0, if (side) (4 * d).toInt() else 0, if (side) 0 else (4 * d).toInt()); return false }
    }

    /** «Стекло»: тёмный фон с мягкими цветными пятнами (цвета — из палитры). */
    class Aurora(private val d: Float) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG); private var sh: Array<Shader>? = null
        override fun onBoundsChange(b: Rect) {
            val w = b.width().toFloat().coerceAtLeast(1f); val h = b.height().toFloat().coerceAtLeast(1f); val r = maxOf(w, h)
            fun g(cx: Float, cy: Float, rr: Float, c: Int, a: Int) = RadialGradient(b.left + cx * w, b.top + cy * h, rgR(rr), (c and 0x00FFFFFF) or (a shl 24), c and 0x00FFFFFF, Shader.TileMode.CLAMP)
            sh = if (aurora) arrayOf(g(0.0f, 0.0f, r * 0.80f, mix(C.acc, 0.38f), 0xA0), g(1.0f, 1.0f, r * 0.72f, mix(C.corner[1], 0.34f), 0x90), g(0.60f, 0.42f, r * 0.42f, mix(C.acc, 0.30f), 0x55))
                else arrayOf(g(0.10f, -0.05f, r * 0.75f, mix(C.acc, 0.75f), 0x8C), g(1.0f, 1.05f, r * 0.70f, mix(C.acc2, 0.62f), 0x80), g(0.72f, 0.0f, r * 0.50f, mix(C.corner[1], 0.55f), 0x66))
        }
        override fun draw(c: Canvas) { c.drawColor(C.bg); p.style = Paint.Style.FILL; sh?.forEach { p.shader = it; c.drawRect(bounds, p) }; p.shader = null }
        override fun setAlpha(a: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.OPAQUE
    }
    /** «Приборы»: тёмная панель со светом в центре и тонкими строчными линиями, как экран в машине. */
    class Cockpit(private val d: Float) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG); private var sh: Shader? = null
        override fun onBoundsChange(b: Rect) { sh = RadialGradient(b.exactCenterX(), b.top + b.height() * 0.42f, rgR(maxOf(b.width(), b.height()) * 0.62f), if (carbon && !Engine.p.enabled) Color.rgb((Color.red(C.bg) + 0xFF / 9).coerceAtMost(255), Color.green(C.bg), Color.blue(C.bg)) else mix(C.bg, 1.07f), C.bg, Shader.TileMode.CLAMP) }
        override fun draw(c: Canvas) {
            val b = bounds; p.style = Paint.Style.FILL; p.color = Color.BLACK; p.shader = sh; c.drawRect(b, p); p.shader = null   // кисть непрозрачная: иначе градиент брал альфу 0x05 от прошлой линии плетения, и фон страницы становился почти прозрачным
            if (carbon) {   // плетение карбона: две тонкие диагональные сетки
                p.strokeWidth = maxOf(1f, d * 0.9f); val st = 6 * d; val h = b.height().toFloat(); var x = b.left - h
                p.color = 0x07FFFFFF; while (x < b.right) { c.drawLine(x, b.bottom.toFloat(), x + h, b.top.toFloat(), p); x += st }
                x = b.left - h; p.color = 0x05FFFFFF; while (x < b.right) { c.drawLine(x, b.top.toFloat(), x + h, b.bottom.toFloat(), p); x += st }
                return }
            p.color = 0x06FFFFFF; p.strokeWidth = maxOf(1f, d * 0.5f); var y = b.top.toFloat(); val st = 4 * d
            while (y < b.bottom) { c.drawLine(b.left.toFloat(), y, b.right.toFloat(), y, p); y += st }
        }
        override fun setAlpha(a: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.OPAQUE
    }
    /** Панель «Стекло»: полупрозрачная, со светлой кромкой; выбранная — градиент палитры со свечением. */
    class Glass(private val r: Float, private val d: Float, private val sel: Boolean, private val strong: Boolean) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val rc = RectF(); private var sh: Shader? = null
        override fun onBoundsChange(b: Rect) { sh = if (sel) LinearGradient(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), C.acc, C.acc2, Shader.TileMode.CLAMP) else LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(), if (strong) 0x26FFFFFF else 0x1CFFFFFF, if (strong) 0x14FFFFFF else 0x0CFFFFFF, Shader.TileMode.CLAMP) }
        override fun draw(c: Canvas) {
            // в две строки и выше — не «таблетка», а скруглённый прямоугольник: буквы у краёв не вылезают за кромку
            val b = bounds; rc.set(b.left + d * 0.5f, b.top + d * 0.5f, b.right - d * 0.5f, b.bottom - d * 0.5f); val rr = Dsp.capR(r, rc.height(), d)
            if (Fx.on) { Fx.panel(c, rc, if (rc.height() > 48 * d) minOf(r, 18 * d) else r, sel, strong, d); return }
            if (Dsp.on) { Dsp.panel(c, rc, r, sel, strong, d, p); return }
            if (sel && aurora) {   // «Аврора»: выбранное не заливается, а светится — подкрашенное стекло и яркая кромка
                p.style = Paint.Style.FILL; p.color = (C.acc and 0x00FFFFFF) or 0x30000000; c.drawRoundRect(rc, rr, rr, p)
                // свечение — только внутрь кнопки: снаружи его обрезали бы края вида, и вокруг пилюли был виден квадрат
                c.save(); c.clipPath(Path().apply { addRoundRect(rc, rr, rr, Path.Direction.CW) })
                p.style = Paint.Style.STROKE; p.strokeWidth = 2.8f * d; p.color = (C.acc and 0x00FFFFFF) or 0xB0000000.toInt(); p.setShadowLayer(7 * d, 0f, 0f, C.acc); c.drawRoundRect(rc, rr, rr, p); p.clearShadowLayer(); c.restore(); return }
            p.style = Paint.Style.FILL; p.color = Color.BLACK; p.shader = sh; c.drawRoundRect(rc, rr, rr, p); p.shader = null
            p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = if (sel) 0x55FFFFFF else 0x2EFFFFFF; c.drawRoundRect(rc, rr, rr, p)
            p.color = if (sel) 0x66FFFFFF else 0x30FFFFFF; c.drawLine(rc.left + rr, rc.top + d, rc.right - rr, rc.top + d, p)
        }
        override fun setAlpha(a: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
    /** Панель «Приборы»: тёмная с тонкой рамкой; выбранная — мягкое рассеянное свечение цвета палитры, без жёстких краёв
     *  (как подсветка в салоне дорогой машины: свет «растекается» из-под кнопки). */
    class Line(private val base: Int, private val r: Float, private val d: Float, private val sel: Boolean) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val rc = RectF(); private var sh: Shader? = null; private var glow: Shader? = null
        override fun onBoundsChange(b: Rect) {
            sh = LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(), mix(base, 1.06f), mix(base, 0.82f), Shader.TileMode.CLAMP)
            // свет снизу: широкий мягкий овал, к краям сходит в ноль
            glow = RadialGradient(b.exactCenterX(), b.bottom.toFloat(), maxOf(b.width() * 0.62f, 1f), intArrayOf((C.acc and 0x00FFFFFF) or 0x66000000, (C.acc and 0x00FFFFFF) or 0x26000000, C.acc and 0x00FFFFFF), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        }
        override fun draw(c: Canvas) {
            val b = bounds; val rr = if (sel) maxOf(r, 12 * d).coerceAtMost(b.height() / 2f) else minOf(r, b.height() / 2f)
            rc.set(b.left + d * 0.5f, b.top + d * 0.5f, b.right - d * 0.5f, b.bottom - d * 0.5f)
            p.style = Paint.Style.FILL
            if (!sel) { p.color = Color.BLACK; p.shader = sh; c.drawRoundRect(rc, rr, rr, p); p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = C.line; c.drawRoundRect(rc, rr, rr, p); return }
            if (carbon) {   // «Карбон»: мягкая светящаяся кнопка — свет сверху вниз и кромка цвета палитры
                p.color = Color.BLACK; p.shader = LinearGradient(0f, rc.top, 0f, rc.bottom, (C.acc and 0x00FFFFFF) or 0x5C000000, (C.acc and 0x00FFFFFF) or 0x1A000000, Shader.TileMode.CLAMP); c.drawRoundRect(rc, rr, rr, p); p.shader = null
                c.save(); c.clipPath(Path().apply { addRoundRect(rc, rr, rr, Path.Direction.CW) })
                p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = (C.acc and 0x00FFFFFF) or 0x90000000.toInt(); p.setShadowLayer(6 * d, 0f, 0f, C.acc); c.drawRoundRect(rc, rr, rr, p); p.clearShadowLayer(); c.restore(); return }
            // выбранная: стекло с лёгкой подсветкой + растёкшийся свет, рамка едва видна
            p.color = (C.acc and 0x00FFFFFF) or 0x14000000; c.drawRoundRect(rc, rr, rr, p)
            c.save(); val path = Path().apply { addRoundRect(rc, rr, rr, Path.Direction.CW) }; c.clipPath(path)
            c.scale(1f, 0.9f, b.exactCenterX(), b.bottom.toFloat()); p.shader = glow; c.drawRect(b.left.toFloat(), b.top - b.height().toFloat(), b.right.toFloat(), b.bottom.toFloat(), p); p.shader = null; c.restore()
            p.style = Paint.Style.STROKE; p.strokeWidth = d; p.shader = LinearGradient(0f, rc.top, 0f, rc.bottom, (C.acc and 0x00FFFFFF) or 0x18000000, (C.acc and 0x00FFFFFF) or 0x70000000, Shader.TileMode.CLAMP); c.drawRoundRect(rc, rr, rr, p); p.shader = null
            // мягкая светящаяся черта снизу
            c.save(); c.clipPath(Path().apply { addRoundRect(rc, rr, rr, Path.Direction.CW) })
            p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = 2.4f * d; p.color = C.acc; p.setShadowLayer(9 * d, 0f, 0f, C.acc)
            c.drawLine(rc.left + rc.width() * 0.22f, rc.bottom - 2.2f * d, rc.right - rc.width() * 0.22f, rc.bottom - 2.2f * d, p); p.clearShadowLayer(); c.restore()
        }
        override fun setAlpha(a: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
    /** Круглый прибор за цифрой задержки канала («Приборы»): дуга 270°, заполнение — доля от наибольшей задержки. */
    class Arc(private val color: Int, private val d: Float) : Drawable() {
        @Volatile var value = 0f
        private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val rc = RectF()
        override fun draw(c: Canvas) {
            val b = bounds; val s = minOf(b.width(), b.height()) - 12 * d; if (s <= 0) return
            rc.set(b.exactCenterX() - s / 2, b.exactCenterY() - s / 2, b.exactCenterX() + s / 2, b.exactCenterY() + s / 2)
            p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = 5.5f * d; p.color = mix(C.card, 1.25f); c.drawArc(rc, 135f, 270f, false, p)
            p.color = color; p.setShadowLayer(6 * d, 0f, 0f, color); c.drawArc(rc, 135f, maxOf(2f, 270f * value.coerceIn(0f, 1f)), false, p); p.clearShadowLayer()
        }
        override fun setAlpha(a: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** Значок процессора (микросхема): корпус с ножками и «кристаллом»; включён — кристалл залит. */
    class ChipIcon(private val color: Int, private val on: Boolean, private val d: Float) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val rc = RectF()
        override fun draw(c: Canvas) {
            val b = bounds; val s = minOf(b.width(), b.height()).toFloat(); val x0 = b.left + (b.width() - s) / 2; val y0 = b.top + (b.height() - s) / 2
            val m = s * 0.20f; val sw = maxOf(1.2f * d, s * 0.075f)
            p.color = color; p.style = Paint.Style.STROKE; p.strokeWidth = sw; p.strokeCap = Paint.Cap.ROUND
            // ножки: по три с каждой стороны
            for (i in 0..2) { val t = m + (s - 2 * m) * (0.2f + 0.3f * i)
                c.drawLine(x0 + t, y0 + sw / 2, x0 + t, y0 + m, p); c.drawLine(x0 + t, y0 + s - m, x0 + t, y0 + s - sw / 2, p)
                c.drawLine(x0 + sw / 2, y0 + t, x0 + m, y0 + t, p); c.drawLine(x0 + s - m, y0 + t, x0 + s - sw / 2, y0 + t, p) }
            rc.set(x0 + m, y0 + m, x0 + s - m, y0 + s - m); c.drawRoundRect(rc, s * 0.08f, s * 0.08f, p)
            val k = s * 0.36f; rc.set(x0 + k, y0 + k, x0 + s - k, y0 + s - k)
            p.style = if (on) Paint.Style.FILL else Paint.Style.STROKE; c.drawRoundRect(rc, s * 0.04f, s * 0.04f, p)
        }
        override fun getIntrinsicWidth() = (22 * d).toInt()
        override fun getIntrinsicHeight() = (22 * d).toInt()
        override fun setAlpha(a: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
