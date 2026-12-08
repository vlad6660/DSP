package app.carsound

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import kotlin.math.roundToInt

/** Цвета текущей темы (меняются на ходу — после смены окно пересобирается). */
/** «DSP»: полужирный — средней толщины (мягче, как на эскизе). */
val DSP_MED: Typeface by lazy { Typeface.create("sans-serif-medium", Typeface.NORMAL) }

object C {
    var bg = 0; var bg2 = 0; var card = 0; var card2 = 0; var line = 0; var text = 0; var mut = 0; var acc = 0; var acc2 = 0
    var grn = Color.parseColor("#3ECF8E"); var yel = Color.parseColor("#F2C14E"); var red = Color.parseColor("#FF6B6B"); var cyan = Color.parseColor("#53C7F0")
    var corner = intArrayOf(Color.parseColor("#7A8CFF"), Color.parseColor("#FF7A9C"), Color.parseColor("#3ECF8E"), Color.parseColor("#F2C14E"))
    var emoji = "🔊"
    var onAcc = Color.WHITE          // цвет текста на кнопке цвета акцента (в «Гараже» — чёрный на жёлтом)
    init { Theme.apply("dark") }
}

/** Темы оформления — общие для приложения и встроенного сайта (сайт красится CSS-переменными). */
object Theme {
    class T(val key: String, val title: String, val emoji: String, val bg: String, val bg2: String, val card: String, val card2: String, val line: String,
            val text: String, val mut: String, val acc: String, val acc2: String, val corner: List<String>)
    val all = listOf(
        T("dark", "Тёмная", "🔊", "#0F1115", "#16191F", "#181B22", "#1D2129", "#272C36", "#EEF1F5", "#8A93A3", "#6C8CFF", "#46C2FF", listOf("#6C8CFF", "#FF7AB6", "#5BE3B0", "#FFC65C")),
        T("amoled", "Чёрная (AMOLED)", "🖤", "#000000", "#000000", "#000000", "#0A0A0A", "#262626", "#FFFFFF", "#6A6A6A", "#FFFFFF", "#BBBBBB", listOf("#FFFFFF", "#CFCFCF", "#9A9A9A", "#6E6E6E")),
        T("halloween", "Хэллоуин", "🎃", "#07040B", "#0E0716", "#1A1024", "#24162F", "#3D2A48", "#F6E9DD", "#9F8BB0", "#FFB15A", "#E8641A", listOf("#FFB15A", "#C69CFF", "#8FE07A", "#FF7A7A")),
        T("newyear", "Новый год", "🎄", "#3A050C", "#4A060E", "#5C0A14", "#6E0F1A", "#A8505A", "#FFFFFF", "#FFD3D7", "#FFFFFF", "#FFD36E", listOf("#FFFFFF", "#FFD36E", "#7FE0A0", "#9FD8FF")),
        T("neon", "Неон", "🕹", "#050010", "#0A0018", "#0E0220", "#160530", "#3A1F5A", "#FBEFFF", "#A98BC4", "#FF3DF2", "#3DF5FF", listOf("#FF3DF2", "#3DF5FF", "#FFE53D", "#9B7AFF")),
        T("forest", "Лес", "🌲", "#07130C", "#0B1A10", "#13261A", "#1B3322", "#5C3D24", "#F4EBD8", "#B7C9AE", "#9BE15D", "#E6FF7A", listOf("#E6FF7A", "#E8C26A", "#6FD3C0", "#E89A6A")),
        T("ocean", "Океан", "🌊", "#021529", "#04213C", "#06284A", "#0A3358", "#2A6D96", "#E6F7FF", "#7FB8D6", "#3FE0FF", "#2B7BFF", listOf("#3FE0FF", "#FF8A7A", "#7CF5C8", "#FFD36E")),
        // «Гараж» — тема с собственными поверхностями (см. Skin): рифлёный пол, стальные пластины на заклёпках, сигнальная лента
        // «Стекло» и «Приборы» — темы с собственными поверхностями и выбором палитры (см. Skin)
        T("glass", "Стекло", "💎", "#0A0B14", "#0D0E19", "#1B1D2B", "#26283A", "#3A3D55", "#F3F4FB", "#A4A8C2", "#8B7CFF", "#4FD1FF", listOf("#8B7CFF", "#FF7AB6", "#3DE0C3", "#FFC857")),
        T("cockpit", "Приборы", "🎛", "#0B0C10", "#08090C", "#13151B", "#1A1D25", "#2B2F39", "#EDEFF4", "#7F8696", "#FFB020", "#FF7A1A", listOf("#FFB020", "#FF5D5D", "#3DDC97", "#42C6FF")),
        T("studio", "Студия", "🎚", "#101114", "#16181C", "#16181C", "#1E2126", "#2A2E35", "#F1F2F4", "#8A909B", "#C6F432", "#C6F432", listOf("#C6F432", "#C6F432", "#7CE0FF", "#7CE0FF")),
        T("premium", "Premium", "👑", "#0C0D11", "#0E1014", "#121418", "#17191E", "#23262D", "#ECEDEF", "#8D929B", "#D2A262", "#B8894B", listOf("#3BB0EC", "#B47CFB", "#2CC2B5", "#FF9038")),
        T("dsp", "DSP", "💠", "#0D1820", "#0F1B24", "#132029", "#172430", "#1F2D3A", "#DCE6EE", "#7D8C99", "#3A9BFF", "#9B6BFF", listOf("#4FA3FF", "#B07CFF", "#35D6C0", "#FFB04A")),
        T("aurora", "Аврора", "🌌", "#060A12", "#08101A", "#14202C", "#1C2B3A", "#2F4457", "#F1F7FB", "#8FA0B6", "#4FE3FF", "#FF8AD1", listOf("#4FE3FF", "#FF8AD1", "#7CF5B5", "#FFD36E")),
        T("carbon", "Карбон", "🏁", "#0A0A0D", "#0E0C0E", "#181215", "#21181C", "#30262A", "#F3EEEF", "#8D8590", "#FF4D4D", "#FF4D4D", listOf("#FF4D4D", "#FF9A3D", "#E8E8EE", "#9AA3B5")),
        T("garage", "Гараж", "🔧", "#17181B", "#101113", "#272A2F", "#33373D", "#4A4F57", "#EFE9DB", "#A39C8B", "#F5B800", "#F5B800", listOf("#F5B800", "#FF5A36", "#6BCB5B", "#5DB3E6"))
    )
    fun resolve(key: String): String = if (key == "auto") "dark" else key
    fun get(key: String) = all.firstOrNull { it.key == resolve(key) } ?: all[0]
    /** pal — палитра для тем с собственными поверхностями (пусто — своя по умолчанию). */
    fun apply(key: String, pal: String = "") {
        val t = get(key); fun c(s: String) = Color.parseColor(s)
        C.bg = c(t.bg); C.bg2 = c(t.bg2); C.card = c(t.card); C.card2 = c(t.card2); C.line = c(t.line); C.text = c(t.text); C.mut = c(t.mut); C.acc = c(t.acc); C.acc2 = c(t.acc2)
        C.corner = t.corner.map { c(it) }.toIntArray(); C.emoji = t.emoji
        Skin.key = t.key; C.onAcc = if (t.key == "garage") Color.parseColor("#15130C") else Color.WHITE
        if (Fx.on) C.onAcc = Fx.onAcc()
        if (Skin.real && !Fx.on) {
            // «DSP» — всегда свои цвета (как на эскизе): палитра других тем к ней не применяется, у каждого канала — свой цвет
            val pl = Skin.pals.firstOrNull { it.id == (if (t.key == "dsp") "hud" else if (t.key == "premium") "gold" else pal.ifEmpty { Skin.defPal(t.key) }) } ?: Skin.pals[0]
            C.acc = c(pl.acc); C.acc2 = if (Skin.glass) c(pl.acc2) else c(pl.acc); C.corner = (if (Skin.studio) listOf(pl.acc, pl.acc, pl.acc2, pl.acc2) else pl.corner).map { c(it) }.toIntArray()
            // текст на выбранной кнопке: «Стекло» — на градиенте; «Приборы» — цветом палитры на тёмной подсветке; «Гараж» — тёмный на табличке
            C.onAcc = if (Prem.on) Prem.GOLD_TXT else if (Skin.aurora || Skin.carbon || Dsp.on) Color.WHITE else if (Skin.cockpit) C.acc else Skin.onColor(C.acc)
        }
        PathCol.update()
    }
    /** CSS для встроенного сайта: его переменные + фон. */
    fun css(key: String): String { val t = get(key); val acc = if (Skin.real && Skin.key == t.key) String.format("#%06X", C.acc and 0xFFFFFF) else t.acc
        return ":root{--bg:${t.bg};--panel:${t.card};--panel2:${t.card2};--line:${t.line};--text:${t.text};--mut:${t.mut};--acc:${acc}}html,body{background:${t.bg}!important;color:${t.text}}svg[style*='#12151b']{background:${t.card}!important}" +
            (if (t.key == "garage") "body{background-image:repeating-linear-gradient(45deg,rgba(255,255,255,.022) 0 3px,transparent 3px 16px),repeating-linear-gradient(-45deg,rgba(0,0,0,.10) 0 3px,transparent 3px 16px)!important}" else "") }
}

/** TextView, который переводит свой текст на язык приложения при каждой установке (и при обновлениях на лету). */
/** Подпись в одну строку всегда целиком в своей кнопке: если не влезает (крупный шрифт системы, узкий экран) — шрифт уменьшается до minSp. */
fun TextView.fitWidth(minSp: Float = 7f) { val base = textSize
    addOnLayoutChangeListener { v, l, _, r, _, _, _, _, _ -> val tv = v as TextView; val avail = (r - l) - tv.totalPaddingLeft - tv.totalPaddingRight
        if (avail <= 0) return@addOnLayoutChangeListener
        val txt = (if (tv.isAllCaps) tv.text.toString().uppercase() else tv.text.toString())
        val p = android.graphics.Paint(tv.paint); var ts = base; val min = minSp * tv.resources.displayMetrics.scaledDensity.coerceAtMost(tv.resources.displayMetrics.density * 1.0f)
        p.textSize = ts; while (p.measureText(txt) * 1.04f > avail && ts > min) { ts -= 0.5f; p.textSize = ts }
        if (kotlin.math.abs(ts - tv.textSize) > 0.25f) tv.post { tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ts) } } }

class TT(ctx: Context) : TextView(ctx) {
    override fun setText(t: CharSequence?, type: BufferType?) { super.setText(if (t == null || t is android.text.Spanned) t else L.t(t), type) }
}

class Ui(val ctx: Context) {
    companion object {
        /** Масштаб интерфейса: магнитолы 7" (1024×600 при плотности 240 → всего 400 dp по высоте) — всё ужимается, чтобы влезало как на планшете. */
        @JvmStatic var k = 1f
        /** Показывать длинные серые пояснения. Выключено — экран короче; включается кнопкой «ⓘ Пояснения» в шапке. */
        @JvmStatic var hints = false
        /** С какой длины серый текст считается пояснением (короткие подписи остаются всегда). */
        const val HINT_LEN = 70
        fun auto(c: android.content.res.Configuration): Float {
            val hdp = minOf(c.screenHeightDp, c.screenWidthDp).toFloat()
            return if (c.screenWidthDp > c.screenHeightDp && hdp < 520) (hdp / 520f).coerceIn(0.7f, 1f) else 1f
        }
        fun compute(ctx: Context): Float {
            val s = ctx.getSharedPreferences("ui", 0).getFloat("scale", 0f)
            hints = ctx.getSharedPreferences("ui", 0).getBoolean("hints", false)
            PathCol.on = ctx.getSharedPreferences("ui", 0).getBoolean("pathCol", false)
            PathCol.ext = ctx.getSharedPreferences("ui", 0).getBoolean("uiExt", false)
            k = if (s > 0f) s else auto(ctx.resources.configuration); return k
        }
    }
    val d = ctx.resources.displayMetrics.density * k
    /** Палец в машине: кнопка не ниже 34 dp на самом экране, даже когда интерфейс ужат (магнитолы 7"). */
    val touch = (34 * ctx.resources.displayMetrics.density).toInt()
    fun dp(v: Number) = (v.toFloat() * d + 0.5f).toInt()
    fun bgr(color: Int, r: Number = 14, stroke: Int = C.line, sw: Number = 1): GradientDrawable = CapGd(d).apply { setColor(color); cornerRadius = dp(if (Skin.garage) minOf(r.toFloat(), 5f) else if (Skin.cockpit) minOf(r.toFloat(), 10f) else if (Skin.studio) minOf(r.toFloat(), 10f) else if (Skin.glass) maxOf(r.toFloat(), 16f) else r).toFloat(); want = cornerRadius; if (sw.toFloat() > 0) setStroke(dp(sw), stroke) }
    /** Фон кнопки: однострочная — «таблетка», выше двух строк — скругление не больше 18 dp (иначе буквы по краям вылезают за кромку). */
    class CapGd(private val dd: Float) : GradientDrawable() { var want = 0f
        override fun onBoundsChange(r: android.graphics.Rect) { super.onBoundsChange(r); if (want > 0f) { val h = r.height().toFloat(); cornerRadius = if (h > 48 * dd) minOf(want, 18 * dd) else minOf(want, h / 2) } } }
    /** Поверхность кнопки/карточки: в «Гараже» — стальная пластина, иначе обычная заливка. */
    fun plate(color: Int, r: Number, stroke: Int, rivets: Boolean = false, glow: Boolean = false): android.graphics.drawable.Drawable =
        if (Skin.garage) Skin.Plate(color, dp(minOf(r.toFloat(), 5f)).toFloat(), rivets, d, stroke, glow)
        else if (Skin.glass) Skin.Glass(dp(maxOf(r.toFloat(), 18f)).toFloat(), d, color == C.acc2 || color == C.acc, color == C.card2)
        else if (Skin.cockpit) Skin.Line(color, dp(minOf(r.toFloat(), if (Skin.carbon) 16f else 10f)).toFloat(), d, color == C.acc2 || color == C.acc)
        else bgr(color, r, stroke)
    /** Фон шапки: в «Гараже» — с сигнальной лентой по нижнему краю. */
    fun barBg(side: Boolean = false): android.graphics.drawable.Drawable = if (Skin.garage) Skin.Hazard(C.bg2, d, side) else android.graphics.drawable.ColorDrawable(if (Prem.on) 0xF00E1014.toInt() else if (Dsp.on) 0xD007111B.toInt() else if (Skin.glass) 0xCC0A0B14.toInt() else C.bg2)

    fun text(s: CharSequence, size: Number = 14, color: Int = C.text, bold: Boolean = false) = TT(ctx).apply {
        text = s; textSize = size.toFloat() * k; setTextColor(color); if (bold) typeface = if (Dsp.on) DSP_MED else Typeface.DEFAULT_BOLD; setLineSpacing(0f, 1.12f)
    }
    fun h(s: String) = text(s, 16, C.text, true).apply { setPadding(0, 0, 0, dp(8)); if (Dsp.on) { typeface = Typeface.create("sans-serif", Typeface.NORMAL); textSize = 17f * k }
        // «Гараж»: заголовки — как трафаретная маркировка: узкий жирный шрифт, заглавные, жёлтые
        if (Skin.garage) { typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD); isAllCaps = true; letterSpacing = 0.07f; setTextColor(C.acc) }
        // «Приборы»: подписи разделов — мелкие заглавные с разрядкой, как на приборной панели
        if (Skin.cockpit) { isAllCaps = true; letterSpacing = 0.12f; textSize = 12.5f * k; setTextColor(C.acc) } }
    fun mut(s: CharSequence, size: Number = 12.5) = text(s, size, C.mut).apply { if (!hints && s.length > HINT_LEN) visibility = View.GONE }

    fun col(pad: Int = 0, gap: Int = 10): LinearLayout = GapLayout(ctx, dp(gap)).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(pad), dp(pad), dp(pad), dp(pad)) }
    fun row(gap: Int = 8, center: Boolean = true): LinearLayout = GapLayout(ctx, dp(gap)).apply { orientation = LinearLayout.HORIZONTAL; if (center) gravity = Gravity.CENTER_VERTICAL }
    fun card(pad: Int = 14, color: Int = C.card): LinearLayout = col(0, 8).apply { background = plate(color, 14, C.line, rivets = true); setPadding(dp(pad), dp(pad - 2), dp(pad), dp(pad - 2)); cardColor[this] = color }

    fun btn(s: String, primary: Boolean = false, onClick: (View) -> Unit) = TT(ctx).apply {
        text = s; textSize = 14f * k; setTextColor(if (primary) C.onAcc else C.text); gravity = Gravity.CENTER
        background = plate(if (primary) C.acc2 else C.card2, 10, if (primary) C.acc2 else C.line, glow = true); setPadding(dp(14), dp(9), dp(14), dp(9))
        if (Skin.garage) typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        if (Skin.cockpit) { isAllCaps = true; letterSpacing = 0.06f; textSize = 12.5f * k }
        minHeight = touch
        // однострочная кнопка не уже своего текста (+ запас на наклон шрифта) — без обрезанных букв
        if (!text.contains('\n') && paint.measureText(text.toString()) < dp(260)) minWidth = kotlin.math.ceil(paint.measureText(if (isAllCaps) text.toString().uppercase() else text.toString()) * 1.03f).toInt() + paddingLeft + paddingRight + dp(3)
        setOnClickListener { v -> NoCrash.act("кнопка «$s»") { onClick(v) } }; isClickable = true
    }
    fun chip(s: String, on: Boolean, onClick: (View) -> Unit) = TT(ctx).apply {
        text = s; textSize = 13f * k; setTextColor(if (on) C.onAcc else C.mut); gravity = Gravity.CENTER
        if (Skin.garage) { typeface = Typeface.create("sans-serif-condensed", if (on) Typeface.BOLD else Typeface.NORMAL); if (!on) setTextColor(C.text) }
        if (Skin.glass && !on) setTextColor(C.text); if (Skin.cockpit) { isAllCaps = true; letterSpacing = 0.06f; textSize = 12f * k; if (on) typeface = Typeface.DEFAULT_BOLD }
        background = plate(if (on) C.acc2 else C.card2, 99, if (on) Skin.mix(C.acc2, 0.7f) else C.line, glow = on); setPadding(dp(12), dp(6), dp(12), dp(6)); setOnClickListener { v -> NoCrash.act("кнопка «$s»") { onClick(v) } }; minHeight = touch
        isSelected = on   // по этой отметке ряд чипов прокручивается к выбранному
        // ширина — как у жирного (выбранного) варианта: включил/выключил — соседние кнопки не перепрыгивают на другую строку
        // (жирный только в «Гараже» и «Кокпите» — там и считаем по жирному; в остальных темах — по обычному + чуть запаса от обрезки букв)
        if (Skin.garage || Skin.cockpit) { val bp = android.graphics.Paint(paint).apply { typeface = Typeface.create(typeface, Typeface.BOLD); isFakeBoldText = false }
            val tx = text.toString().let { if (isAllCaps) it.uppercase() else it }
            minWidth = kotlin.math.ceil(bp.measureText(tx) * 1.01f).toInt() + paddingLeft + paddingRight + dp(2) }
    }
    fun pill(s: String, kind: Int = 0) = TT(ctx).apply {   // 0 обычный, 1 зелёный, 2 жёлтый, 3 красный
        text = s; textSize = 12.5f * k
        val c = when (kind) { 1 -> C.grn; 2 -> C.yel; 3 -> C.red; else -> C.mut }
        setTextColor(c); background = if (Dsp.on && kind == 0) Skin.Glass(dp(99).toFloat(), d, false, true) else bgr(if (kind == 0) C.card else (c and 0x00FFFFFF) or 0x22000000, 99, if (kind == 0) C.line else (c and 0x00FFFFFF) or 0x66000000)
        setPadding(dp(10), dp(4), dp(10), dp(4))
    }
    fun note(s: CharSequence, kind: Int) = TT(ctx).apply {  // 1 ок, 2 внимание, 3 плохо
        text = s; textSize = 13f * k
        val c = when (kind) { 1 -> C.grn; 2 -> C.yel; else -> C.red }
        setTextColor(when (kind) { 1 -> Color.parseColor("#9FF0C9"); 2 -> Color.parseColor("#F6D58A"); else -> Color.parseColor("#FFB3B3") })
        background = bgr((c and 0x00FFFFFF) or 0x16000000, 12, (c and 0x00FFFFFF) or 0x66000000); setPadding(dp(12), dp(9), dp(12), dp(9))
    }
    // длинное значение (английский, узкий экран) уходит под подпись, а не сжимает её до столбика букв
    fun kv(k: String, v: CharSequence, vColor: Int = C.text) = KvRow(ctx, dp(8)).apply {
        gravity = android.view.Gravity.CENTER_VERTICAL
        addView(text(k, 13.5, C.mut), LinearLayout.LayoutParams(0, -2, 1f)); addView(text(v, 13.5, vColor, true), LinearLayout.LayoutParams(-2, -2))
        setPadding(0, dp(4), 0, dp(4))
    }

    /** Ползунок с подписью и значением, значение меняется сразу. */
    /** Ползунок. get — откуда брать значение заново, когда его меняют не им самим (график тянут пальцем): см. syncSliders. */
    fun slider(label: String, min: Double, max: Double, step: Double, value: Double, fmt: (Double) -> String, get: (() -> Double)? = null, onChange: (Double, Boolean) -> Unit): LinearLayout {
        val box = col(0, 2)
        val top = row(8); val lab = text(label, 13.5, C.mut); val v = text(fmt(value), 13.5, C.text, true)
        top.addView(lab, LinearLayout.LayoutParams(0, -2, 1f)); top.addView(v)
        val steps = ((max - min) / step).toInt()
        val sb = SeekBar(ctx).apply {
            this.max = steps; progress = ((value - min) / step).toInt().coerceIn(0, steps)
            progressTintList = android.content.res.ColorStateList.valueOf(C.acc); thumbTintList = android.content.res.ColorStateList.valueOf(if (Skin.garage || Skin.cockpit) C.acc else Color.WHITE)
            if (Prem.on) { thumb = Prem.Knob(d); thumbTintList = null; splitTrack = false; progressTintList = null; progressBackgroundTintList = null
                // дорожка — слой «progress» (у слоёв «background» и «secondaryProgress» — пустые): иначе SeekBar ставил бы уровень
                // вторичного прогресса (0) всей дорожке, и золото пропадало до первого касания
                progressDrawable = android.graphics.drawable.LayerDrawable(arrayOf(android.graphics.drawable.ColorDrawable(0), android.graphics.drawable.ColorDrawable(0), Prem.Track(d))).apply {
                    setId(0, android.R.id.background); setId(1, android.R.id.secondaryProgress); setId(2, android.R.id.progress) } }
            else if (Dsp.on) { thumb = Dsp.Knob(d); thumbTintList = null; splitTrack = false }
            if (!Prem.on) progressBackgroundTintList = android.content.res.ColorStateList.valueOf(C.line)
            // резкий горизонтальный рывок — сразу ползунку: как только палец ушёл вбок на 4 dp сильнее, чем вверх-вниз,
            // прокрутке страницы жест больше не отдаём (раньше быстрый диагональный рывок уходил странице, и она «прыгала»)
            var dx0 = 0f; var dy0 = 0f
            setOnTouchListener { v, e -> when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { dx0 = e.x; dy0 = e.y }
                android.view.MotionEvent.ACTION_MOVE -> { val ax = kotlin.math.abs(e.x - dx0); val ay = kotlin.math.abs(e.y - dy0); if (ax > dp(4) && ax > ay) v.parent?.requestDisallowInterceptTouchEvent(true) } }; false }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { if (!fromUser) return; val x = min + p * step; v.text = fmt(x); NoCrash.act("ползунок «$label»") { onChange(x, false) } }
                override fun onStartTrackingTouch(s: SeekBar?) { tag = TOUCHING }
                override fun onStopTrackingTouch(s: SeekBar?) { tag = null; NoCrash.act("ползунок «$label»") { onChange(min + (s?.progress ?: 0) * step, true) } }
            })
        }
        // подстроиться под значение, поменянное не этим ползунком (точку на графике тянут пальцем) — пока его самого не держат
        if (get != null) box.tag = Runnable { if (sb.tag !== TOUCHING) { val x = get(); val pr = ((x - min) / step).roundToInt().coerceIn(0, steps); if (sb.progress != pr) sb.progress = pr; val t = fmt(x); if (v.text.toString() != t) v.text = t } }
        box.addView(top); box.addView(sb, LinearLayout.LayoutParams(-1, dp(36)))
        return box
    }

    private val TOUCHING = Any()
    /** Ползунки внутри root (с get) — к текущим значениям: график правят пальцем, а ползунки под ним едут следом. */
    fun syncSliders(root: View?) { when (root) { null -> {}; is ViewGroup -> { (root.tag as? Runnable)?.run(); for (i in 0 until root.childCount) syncSliders(root.getChildAt(i)) }; else -> (root.tag as? Runnable)?.run() } }

    /** «DSP»: ручка переключателя — металлическая (включён — с синим отливом), дорожка — тёмная, включён — синяя. */
    private fun swThumb(on: Boolean) = if (Prem.on) (if (on) 0xFFF3E7D2.toInt() else 0xFF8D939C.toInt()) else if (Dsp.on) (if (on) 0xFFD8E8F6.toInt() else 0xFF9AA6B0.toInt()) else if (on) C.acc else C.mut
    // «Premium»: выключен — серая дорожка (как на эскизе), включён — золотая
    private fun swTrack() = android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf((C.acc and 0x00FFFFFF) or 0xB0000000.toInt(), if (Prem.on) 0xFF2A2E35.toInt() else 0xFF1C2833.toInt()))
    /** Переключатель в стиле темы (без подписи) — для карточек. */
    fun switchOnly(on: Boolean, onChange: (Boolean) -> Unit) = Switch(ctx).apply { isChecked = on; thumbTintList = android.content.res.ColorStateList.valueOf(swThumb(on)); if (Dsp.on) trackTintList = swTrack()
        setOnCheckedChangeListener { b, c -> (b as Switch).thumbTintList = android.content.res.ColorStateList.valueOf(swThumb(c)); NoCrash.act("переключатель") { onChange(c) } } }
    fun switch(label: String, on: Boolean, sub: String? = null, onChange: (Boolean) -> Unit): LinearLayout {
        val r = row(10); val t = col(0, 1); t.addView(text(label, 14, C.text, true)); if (sub != null) t.addView(mut(sub))
        r.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        val sw = Switch(ctx).apply { isChecked = on; thumbTintList = android.content.res.ColorStateList.valueOf(swThumb(on)); if (Dsp.on) trackTintList = swTrack()
            setOnCheckedChangeListener { b, c -> (b as Switch).thumbTintList = android.content.res.ColorStateList.valueOf(swThumb(c)); NoCrash.act("переключатель «$label»") { onChange(c) } } }
        r.addView(sw)
        // нажатие на подпись тоже переключает (не только сам переключатель)
        r.isClickable = true; r.setOnClickListener { sw.toggle() }
        return r
    }

    fun number(value: Double, onDone: (Double) -> Unit) = EditText(ctx).apply {
        setText(String.format(java.util.Locale.US, "%.2f", value)); inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
        setTextColor(C.text); textSize = 15f * k; background = bgr(C.bg, 10); setPadding(dp(10), dp(8), dp(10), dp(8))
        setOnEditorActionListener { _, _, _ -> text.toString().replace(',', '.').toDoubleOrNull()?.let(onDone); false }
        setOnFocusChangeListener { _, f -> if (!f) text.toString().replace(',', '.').toDoubleOrNull()?.let(onDone) }
    }

    fun flow(gap: Int = 8) = Flow(ctx, dp(gap), dp(gap))
    fun scroll(child: View) = ScrollView(ctx).apply { isFillViewport = true; addView(child, ViewGroup.LayoutParams(-1, -2))
        // полоса прокрутки — тонкая и нейтральная (в цвет палитры она светилась красной чертой по краю в «Карбоне»)
        scrollBarSize = dp(3); runCatching { verticalScrollbarThumbDrawable = GradientDrawable().apply { setColor(0x33FFFFFF); cornerRadius = dp(2).toFloat() } } }
    fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
}

/** LinearLayout с промежутками между детьми. */
/** Ряд «подпись … значение»: помещается в одну строку — стоит в строку; подпись пришлось бы рвать посреди слова
 *  (узкая колонка на магнитоле 7") — значение уходит под подпись. Дети: [0] подпись, [1] значение. */
/** Строка «название — значение». Если не влезает в ширину — значение уходит под название.
 *  Решение принимается по ширине, а не по тому, как сейчас перенёсся текст, и для чисел резервируется место под самое широкое
 *  значение («-00,00 дБ»): пока тянешь ползунок, строка не прыгает между «в ряд» и «в столбик» и не дёргает всю страницу. */
class KvRow(ctx: Context, private val gap: Int) : LinearLayout(ctx) {
    /** >0: решение «в строку / в столбик» по этой ширине, а не по длине текста — заголовок меняется, а раскладка не прыгает */
    var labMin = 0
    override fun onMeasure(w: Int, h: Int) {
        val a = getChildAt(0) as? TextView; val b = getChildAt(1)
        if (childCount != 2 || a == null || b == null) { super.onMeasure(w, h); return }
        val la = a.layoutParams as LayoutParams; val lb = b.layoutParams as LayoutParams
        var valW: Int
        if (b is TextView) {
            val t = b.text.toString(); val last = t.indexOfLast { it.isDigit() }
            b.minWidth = if (last >= 0) kotlin.math.ceil(b.paint.measureText("-00,00" + t.substring(last + 1))).toInt() + b.paddingLeft + b.paddingRight else 0
            valW = maxOf(b.minWidth, kotlin.math.ceil(b.paint.measureText(t)).toInt() + b.paddingLeft + b.paddingRight)
        } else { b.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)); valW = b.measuredWidth }
        val labW = if (labMin > 0) labMin else kotlin.math.ceil(a.paint.measureText(a.text.toString())).toInt() + a.paddingLeft + a.paddingRight
        val avail = MeasureSpec.getSize(w) - paddingLeft - paddingRight
        val stack = MeasureSpec.getMode(w) != MeasureSpec.UNSPECIFIED && labW + gap + valW > avail
        if (!stack) { orientation = HORIZONTAL; la.width = 0; la.weight = 1f; lb.width = -2; lb.weight = 0f; lb.leftMargin = gap; lb.topMargin = 0; (b as? TextView)?.gravity = android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL }
        else { orientation = VERTICAL; la.width = -1; la.weight = 0f; lb.width = -1; lb.weight = 0f; lb.leftMargin = 0; lb.topMargin = gap / 3; (b as? TextView)?.gravity = android.view.Gravity.START }
        super.onMeasure(w, h)
    }
}

class GapLayout(ctx: Context, private val gap: Int) : LinearLayout(ctx) {
    override fun addView(child: View?, index: Int, params: ViewGroup.LayoutParams?) {
        val lp = (params as? LayoutParams) ?: generateLayoutParams(params)
        if (childCount > 0) { if (orientation == VERTICAL) lp.topMargin += gap else lp.leftMargin += gap }
        super.addView(child, index, lp)
    }
}


/** Ряд, который переносит кнопки на следующую строку, когда они не влезают по ширине — ничего не уезжает за край экрана. */
class Flow(ctx: Context, private val gx: Int, private val gy: Int) : ViewGroup(ctx) {
    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val wMode = MeasureSpec.getMode(wSpec); val maxW = if (wMode == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE else MeasureSpec.getSize(wSpec) - paddingLeft - paddingRight
        var x = 0; var y = 0; var lineH = 0; var used = 0
        for (i in 0 until childCount) { val c = getChildAt(i); if (c.visibility == GONE) continue
            c.measure(MeasureSpec.makeMeasureSpec(if (maxW == Int.MAX_VALUE) 0 else maxW, if (maxW == Int.MAX_VALUE) MeasureSpec.UNSPECIFIED else MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            if (x > 0 && x + c.measuredWidth > maxW) { x = 0; y += lineH + gy; lineH = 0 }
            x += c.measuredWidth + gx; lineH = maxOf(lineH, c.measuredHeight); used = maxOf(used, x - gx) }
        setMeasuredDimension(if (wMode == MeasureSpec.EXACTLY) MeasureSpec.getSize(wSpec) else used + paddingLeft + paddingRight, y + lineH + paddingTop + paddingBottom)
    }
    override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val maxW = r - l - paddingLeft - paddingRight; var x = 0; var y = 0; var lineH = 0
        for (i in 0 until childCount) { val c = getChildAt(i); if (c.visibility == GONE) continue
            if (x > 0 && x + c.measuredWidth > maxW) { x = 0; y += lineH + gy; lineH = 0 }
            c.layout(paddingLeft + x, paddingTop + y, paddingLeft + x + c.measuredWidth, paddingTop + y + c.measuredHeight)
            x += c.measuredWidth + gx; lineH = maxOf(lineH, c.measuredHeight) }
    }
}

/** Карточка → цвет её фона (чтобы перекрасить рамку, не меняя заливку). */
val cardColor = java.util.WeakHashMap<android.view.View, Int>()

/** Цвета «кто исполняет»: приложение (Shizuku/root/перехват), эффекты Android, DSP магнитолы.
 *  Берутся из текущей палитры (акцент и цвета углов): три самых различимых по оттенку; если палитра одноцветная —
 *  треугольник оттенков от акцента той же насыщенности и яркости; монохромная (AMOLED) — три серых разной яркости. */
object PathCol {
    @Volatile var on = false
    /** «Расширенный вид»: метки исполнителя и рамки на карточках, кнопка «Включить через Shizuku» в серых. По умолчанию — как было. */
    @Volatile var ext = false
    var engine = 0; var android = 0; var chip = 0
    private fun hsv(c: Int) = FloatArray(3).also { Color.colorToHSV(c, it) }
    private fun hueDist(a: Float, b: Float) = kotlin.math.abs(a - b).let { minOf(it, 360f - it) }
    fun update() { val r = compute(C.acc, C.acc2, C.corner, C.card, C.text); engine = r[0]; android = r[1]; chip = r[2] }
    /** Три цвета (свой движок, Android, DSP магнитолы) для любой палитры — и для текущей, и для предпросмотра в выборе палитры. */
    fun compute(acc: Int, acc2: Int, corner: IntArray, card: Int, text: Int): IntArray {
        var engine: Int; var android: Int; var chip: Int
        val ha = hsv(acc)
        if (ha[1] < 0.18f) return intArrayOf(text, Color.rgb(0xB0, 0xB0, 0xB0), Color.rgb(0x78, 0x78, 0x78))
        // кандидаты из палитры: достаточно насыщенные и не тёмные
        val cand = (listOf(acc, acc2) + corner.toList()).distinct().filter { val h = hsv(it); h[1] >= 0.25f && h[2] >= 0.45f && contrast(it, card) >= 3.2 }
        val others = cand.filter { hueDist(hsv(it)[0], ha[0]) >= 40f }
        var best: Pair<Int, Int>? = null; var bestD = 0f
        for (i in others.indices) for (j in i + 1 until others.size) {
            val hi = hsv(others[i])[0]; val hj = hsv(others[j])[0]
            val d = minOf(hueDist(hi, hj), hueDist(hi, ha[0]), hueDist(hj, ha[0])); if (d > bestD) { bestD = d; best = others[i] to others[j] } }
        engine = acc
        if (best != null && bestD >= 40f) { android = best.first; chip = best.second }
        else {
            // одноцветная палитра: треугольник оттенков от акцента — мягче и светлее (пастель), чтобы не было «кислотных» красного-зелёного-синего
            fun rot(dh: Float): Int { var sat = ha[1].coerceIn(0.35f, 0.6f); var c: Int
                do { c = Color.HSVToColor(floatArrayOf((ha[0] + dh + 360f) % 360f, sat, 0.95f)); sat -= 0.06f } while (contrast(c, card) < 4.0 && sat > 0.1f)
                return c }
            android = rot(120f); chip = rot(-120f) }
        return intArrayOf(engine, android, chip)
    }
    private fun lum(c: Int): Double { fun ch(v: Int) = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
        return 0.2126 * ch(Color.red(c)) + 0.7152 * ch(Color.green(c)) + 0.0722 * ch(Color.blue(c)) }
    private fun contrast(a: Int, b: Int) = (maxOf(lum(a), lum(b)) + 0.05) / (minOf(lum(a), lum(b)) + 0.05)
    fun of(who: String) = when (who) { "chip" -> chip; "android" -> android; else -> engine }
}
