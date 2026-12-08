package app.carsound

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import android.widget.*
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.roundToInt
import app.carsound.MainActivity.Companion.RQ_PROJ
import app.carsound.MainActivity.Companion.RQ_FILES
import app.carsound.MainActivity.Companion.RQ_WEBFILE
import app.carsound.MainActivity.Companion.RQ_AUTOEQ
import app.carsound.MainActivity.Companion.RQ_ROOM
import app.carsound.MainActivity.Companion.RQ_IMPORT
import app.carsound.MainActivity.Companion.RQ_BK_SAVE
import app.carsound.MainActivity.Companion.RQ_BK_LOAD
import app.carsound.MainActivity.Companion.SITE

// Каркас окна: разрешения, боковое меню и нижняя навигация, сборка экрана, шапка, кнопка DSP, удержание прокрутки.
// Функции экрана — расширения MainActivity (состояние экрана — в MainActivity.kt).

    fun MainActivity.askPerms() {
        val need = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.POST_NOTIFICATIONS)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.RECORD_AUDIO)
        if (checkSelfPermission(Library.perm()) != PackageManager.PERMISSION_GRANTED) need.add(Library.perm()) else scanLibrary()
        if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 1)
    }

    fun MainActivity.startEngine() { if (P.enabled) runCatching { startForegroundService(Intent(this, EngineService::class.java)) } }

    fun MainActivity.isWide(): Boolean { val c = resources.configuration; return c.screenWidthDp >= c.screenHeightDp || c.smallestScreenWidthDp >= 600 }

    /** Сменить вкладку без пересборки окна: браузер и сайт не отцепляются и продолжают играть. */
    fun MainActivity.go(k: String? = null) { if (k != null) { closeSheet(false); page = k }; fillRail(); show() }

    fun MainActivity.navOn(k: String) = when (k) { "dash" -> page == "dash"; "sound:eq" -> page == "sound" && soundTab == "eq"; "sound:comp" -> page == "sound" && (soundTab == "comp" || soundTab == "lim")
        "sound:quad" -> page == "sound" && soundTab == "quad"; "sound:bass" -> page == "sound" && soundTab == "bass"; "sound:space" -> page == "sound" && soundTab == "space"; "sound:scene" -> page == "sound" && soundTab == "scene"; "set" -> page == "set" || page == "compat"; else -> page == k }
    fun MainActivity.navGo(k0: String) { closeSheet(false); val k = k0; if (k.startsWith("sound:")) { page = "sound"; soundTab = k.substringAfter(':') } else page = k; fillRail(); show() }
    /** «Ещё» в нижнем меню телефона: остальные разделы крупными строками. */
    fun MainActivity.moreSheet() = openSheet(L.t("Ещё")) { u.col(0, 8).apply {
        run { val st = u.flow(6); fillPills(st); st.addView(hintPill()); addView(st) }
        for ((k, ic, t, about) in listOf(listOf("sound:space", "space", "Пространство", "Реверберация, дилей, комнаты: зал, клуб, собор, эхо"), listOf("presets", "q4", "Пресеты", "Полные пресеты на всю систему: Рок, Рэп, Электро… — с предпросмотром"), listOf("sound:scene", "scene", "Сцена подробно", "Режим, источник задержек, проверка"), listOf("site", "site", "Сайт", "Замер, задержки, фильтры и эквалайзер под твою машину"), listOf("web", "web", "Браузер", "YouTube и сайты со звуком через DSP"),
                listOf("set", "set", "Настройки", "Вид, палитра, язык, подключение"), listOf("about", "info", "О программе", "Версия, автор, обновление")).filter { !P.hp() || it[0] !in setOf("sound:scene", "site") }) {
            val r = u.row(14).apply { background = u.plate(if (navOn(k)) C.acc2 else C.card, 18, C.line); setPadding(u.dp(16), u.dp(13), u.dp(16), u.dp(13)); setOnClickListener { navGo(k) } }
            val colr = if (navOn(k)) C.onAcc else C.text
            r.addView(View(this@moreSheet).apply { background = NavIcon(ic, colr, u.d) }, LinearLayout.LayoutParams(u.dp(24), u.dp(24)))
            val tx = u.col(0, 1); tx.addView(u.text(t, 15.5, colr, true)); tx.addView(u.text(about, 12.5, if (navOn(k)) C.onAcc else C.mut)); r.addView(tx, u.lp(0, -2, 1f)); addView(r) } } }
    /** «Студия» на узкой магнитоле или с крупным масштабом: боковое меню — значками (как в «Стекле»), иначе экрану не хватает ширины. */
    fun MainActivity.studioSlim() = Skin.studio && (resources.displayMetrics.widthPixels - u.dp(190)) < u.dp(620)
    fun MainActivity.railW() = if (studioSlim()) u.dp(86) else u.dp(190)
    fun MainActivity.fillRailModern() {
        // лёжа меню сбоку во всех темах (как в «DSP»): «Приборы», «Карбон» и «Аврора» раньше держали его сверху/снизу — оно забирало высоту у «Сцены»
        val wide = isWide(); val side = wide || Fx.left; rail.removeAllViews(); val slim = studioSlim()
        if (Skin.studio && side && slim) rail.addView(FrameLayout(this).apply { setOnClickListener { togglePower() }; setPadding(0, u.dp(6), 0, u.dp(10))
            addView(View(this@fillRailModern).apply { background = Skin.ChipIcon(if (P.enabled) C.acc else C.red, P.enabled, u.d) }, FrameLayout.LayoutParams(u.dp(26), u.dp(26), Gravity.CENTER)) }, LinearLayout.LayoutParams(-1, -2))
        else if (Skin.studio && side) {
            // «Студия»: боковой список — название, состояние DSP, пункты строками
            val hd = u.row(10); hd.setPadding(u.dp(8), u.dp(4), u.dp(4), u.dp(14)); hd.setOnClickListener { togglePower() }
            hd.addView(View(this).apply { background = Skin.ChipIcon(if (P.enabled) C.acc else C.red, P.enabled, u.d) }, LinearLayout.LayoutParams(u.dp(24), u.dp(24)))
            val tx = u.col(0, 0); tx.addView(u.text("DSP", 15, C.text, true)); tx.addView(u.text(if (P.enabled) "DSP включён" else "DSP выключен", 11, if (P.enabled) C.acc else C.red)); hd.addView(tx); rail.addView(hd, LinearLayout.LayoutParams(-1, -2))
        }
        // наушники — те же вкладки, что в машине: «Сцена» — главный экран (эквалайзер, громкость, пресеты), только вместо салона — схема наушников
        val nav = NAV
        val items = if (simple) SNAV else if (wide || side) nav else nav.filter { it.first in setOf("dash", "sound:eq", "sound:comp", "sound:bass", "player") } + Triple("more", "more", "Ещё")
        for ((k, ic, t) in items) {
            // AMOLED сбоку: только подписи, вертикально; выбранная — белая, с чертой
            if (Fx.on && Fx.k == "amoled" && side) { val on0 = navOn(k)
                val fr = FrameLayout(this).apply { setOnClickListener { navGo(k) } }
                fr.addView(u.text(t, 12.5, if (on0) Color.WHITE else C.mut, on0).apply { gravity = Gravity.CENTER; maxLines = 1; rotation = -90f; letterSpacing = 0.06f; fitWidth() }, FrameLayout.LayoutParams(u.dp(110), u.dp(26), Gravity.CENTER))
                if (on0) fr.addView(View(this).apply { setBackgroundColor(Color.WHITE) }, FrameLayout.LayoutParams(u.dp(2), u.dp(56), Gravity.CENTER_VERTICAL or Gravity.END))
                rail.addView(fr, LinearLayout.LayoutParams(-1, u.dp(110))); continue }
            val on = if (k == "more") nav.any { it.first !in setOf("dash", "sound:eq", "sound:comp", "sound:bass", "player") && navOn(it.first) } else navOn(k); val fxPill = Fx.on && on && !Fx.left && Fx.k in setOf("dark", "amoled", "neon")
            val col = if (Prem.on) (if (on) Prem.GOLD_TXT else 0xFFB9BEC6.toInt()) else if (Fx.on && on) (if (fxPill) C.onAcc else C.acc) else if (on) (if (Skin.carbon) Color.WHITE else if (Skin.cockpit) C.acc else if (Skin.studio && !side) C.acc else C.onAcc) else C.mut
            val row = Skin.studio && side && !slim
            // нижняя панель узкая (9 пунктов) — подписи короче
            val t = if (side || !wide) t else when (t) { "Эквалайзер" -> "EQ"; "Настройки" -> "Настр."; "О программе" -> "Инфо"; "4 канала" -> "4 кан."; else -> t }
            // сбоку пункт «значок над подписью» — не капсула, а скруглённый прямоугольник (как на референсе DSP): у капсулы скругление
            // съедает углы, и длинная подпись («Пространство», «О программе») заходила за кромку
            val vr = side && !row; val gr = u.dp(if (vr) 12 else 18).toFloat()
            val b = RailItem(this, u.dp(11)).apply {
                orientation = if (row) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL; gravity = if (Skin.studio && side) Gravity.CENTER_VERTICAL else Gravity.CENTER
                background = when { Prem.on -> if (on) Prem.RailSel(u.d) else null
                    Fx.on -> if (fxPill) Skin.Glass(gr, u.d, true, false) else null
                    Skin.glass -> if (on) Skin.Glass(gr, u.d, true, false) else null
                    Skin.cockpit -> if (on) Skin.Line(C.card, if (Skin.carbon) u.dp(14).toFloat() else 0f, u.d, true) else null
                    Skin.garage -> if (on) u.plate(C.card2, 10, C.acc, glow = true) else null
                    else -> if (on && side) u.bgr(C.acc, 10, C.acc, 0) else null }
                // поля сверху/снизу у «значка над подписью»: подсветка выбранного рисуется с отступом от краёв — содержимое должно быть внутри неё
                if (Skin.studio && side) setPadding(u.dp(12), if (row) 0 else u.dp(5), u.dp(8), if (row) 0 else u.dp(5)) else if (vr && !(Fx.on && Fx.left)) setPadding(0, u.dp(5), 0, u.dp(5))
                // AMOLED: без значков — только подпись (сбоку — вертикально)
                if (!(Fx.on && Fx.k == "amoled")) { val isz = if (Fx.on && Fx.bigIcons) (if (Fx.left && !wide) 28 else 32) else if (Fx.on && Fx.k == "halloween") 26 else if (wide) 21 else 20
                    addView(View(this@fillRailModern).apply { background = NavIcon(ic, if (Prem.on && !on) 0xFF9CA1AA.toInt() else if (Fx.on && !on && Fx.k != "neon") C.mut else col, u.d, on); icon = this }, LinearLayout.LayoutParams(u.dp(isz), u.dp(isz))) }
                addView(u.text(t, if (row) 12.5 else if (wide) 10 else 11, col, on).apply { label = this; gravity = Gravity.CENTER; maxLines = 1; if (Skin.cockpit) { isAllCaps = true; letterSpacing = 0.06f }
                    // боковая лента тем (гирлянда, латунная труба) идёт под подписью — тень делает текст читаемым
                    if (Fx.on && Fx.left) setShadowLayer(u.dp(3).toFloat(), 0f, 0f, 0xE6000000.toInt())
                    // поля по бокам: подпись ужимается внутри кнопки, а не до самой кромки (раньше «Пространство», «О программе» вылезали за скругление)
                    if (row) setPadding(u.dp(if (Skin.studio) 12 else 8), 0, 0, 0) else { setPadding(u.dp(if (vr) 7 else 5), u.dp(if (vr) 2 else 3), u.dp(if (vr) 7 else 5), 0); if (vr) includeFontPadding = false }; fitWidth() }, LinearLayout.LayoutParams(if (row) -2 else -1, -2))
                setOnClickListener { if (k == "more") moreSheet() else navGo(k) }
            }
            if (side) { rail.addView(b, LinearLayout.LayoutParams(-1, if (Skin.studio) u.dp(if (slim) 56 else 42) else 0, if (Skin.studio) 0f else 1f).apply { topMargin = u.dp(2) })
                // «Premium»: тонкие разделители между группами (звук · плеер | сайт · браузер | настройки · о программе), как на эскизе
                if (Prem.on && (k == "player" || k == "web")) rail.addView(View(this).apply { setBackgroundColor(Prem.EDGE) }, LinearLayout.LayoutParams(-1, maxOf(1, u.dp(1))).apply { setMargins(u.dp(12), u.dp(4), u.dp(12), u.dp(2)) }) }
            else rail.addView(b, LinearLayout.LayoutParams(0, u.dp(if (wide) 46 else 58), 1f))
        }
    }
    /** Пункт меню «значок над подписью». Меню сбоку — в прокрутке, и пункты брали высоту по содержимому: значок + подпись
     *  впритык, а подсветка выбранного рисуется с отступом от краёв — подпись ложилась на нижнюю кромку и вылезала за скругление.
     *  Теперь у пункта есть поля сверху/снизу (паддинг), а если высота задана ([FitRail] вписывает меню в экран) — значок
     *  уменьшается ровно настолько, чтобы и он, и подпись были внутри кнопки (не меньше [minIcon]). */
    class RailItem(ctx: android.content.Context, private val minIcon: Int) : LinearLayout(ctx) {
        var icon: View? = null; var label: android.widget.TextView? = null; private var base = 0
        /** false — даже с самым маленьким значком подпись внутри кнопки не помещается (тогда меню листается). */
        var fits = true; private set
        override fun onMeasure(wSpec: Int, hSpec: Int) {
            val ic = icon; val lb = label; fits = true
            if (ic != null && lb != null && orientation == VERTICAL) {
                val lp = ic.layoutParams; if (base == 0) base = lp.height
                var s = base
                if (View.MeasureSpec.getMode(hSpec) == View.MeasureSpec.EXACTLY) {
                    lb.measure(View.MeasureSpec.makeMeasureSpec(View.MeasureSpec.getSize(wSpec), View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                    val room = View.MeasureSpec.getSize(hSpec) - paddingTop - paddingBottom - lb.measuredHeight
                    fits = room >= minOf(minIcon, base); s = room.coerceIn(minOf(minIcon, base), base) }
                if (lp.height != s) { lp.width = s; lp.height = s }
            }
            super.onMeasure(wSpec, hSpec)
        }
    }
    /** Боковое меню: сначала пробуем вписать все пункты в высоту экрана (значки чуть меньше — как на референсе DSP),
     *  и только если даже так не влезает — меню листается, как раньше. */
    class FitRail(ctx: android.content.Context) : LinearLayout(ctx) {
        var fit = true
        override fun onMeasure(wSpec: Int, hSpec: Int) {
            val hint = View.MeasureSpec.getSize(hSpec)
            if (fit && orientation == VERTICAL && View.MeasureSpec.getMode(hSpec) == View.MeasureSpec.UNSPECIFIED && hint > 0) {
                super.onMeasure(wSpec, View.MeasureSpec.makeMeasureSpec(hint, View.MeasureSpec.EXACTLY))
                var used = paddingTop + paddingBottom; var ok = true
                for (i in 0 until childCount) { val c = getChildAt(i); if (c.visibility == View.GONE) continue
                    val lp = c.layoutParams as? ViewGroup.MarginLayoutParams; used += c.measuredHeight + (lp?.topMargin ?: 0) + (lp?.bottomMargin ?: 0)
                    if (c is RailItem && !c.fits) ok = false }
                if (ok && used <= hint + 1) return
            }
            super.onMeasure(wSpec, hSpec)
        }
    }
    fun MainActivity.fillRail() {
        if (Skin.modern) { fillRailModern(); return }
        val wide = isWide(); rail.removeAllViews()
        // главный выключатель — первым, над вкладками: сразу видно, включена ли обработка
        if (wide) rail.addView(powerBtn(), LinearLayout.LayoutParams(u.dp(78), u.dp(62)))
        for ((k, ic, t) in (if (simple) SRAIL else RAIL)) {
            val on = page == k || (page == "compat" && k == "set")
            val b = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                background = if (Skin.garage) u.plate(if (on) C.card2 else C.card, 18, if (on) C.acc else C.line, glow = on) else if (Skin.real) u.plate(if (on) C.acc2 else C.card, 18, C.line) else u.bgr(if (on) C.acc2 else C.card, 18, if (on) C.acc2 else C.line)
                addView(u.text(ic, if (wide) 24 else 19).apply { gravity = Gravity.CENTER })
                addView(u.text(t, 11, if (on) (if (Skin.garage) C.acc else if (Skin.real) C.onAcc else Color.WHITE) else C.mut).apply { gravity = Gravity.CENTER; maxLines = 1; setPadding(u.dp(5), 0, u.dp(5), 0); fitWidth() }, LinearLayout.LayoutParams(-1, -2))
                setOnClickListener { go(k) }
            }
            if (wide) rail.addView(b, LinearLayout.LayoutParams(u.dp(76), u.dp(66)).apply { topMargin = u.dp(6) })
            else rail.addView(b, LinearLayout.LayoutParams(0, u.dp(58), 1f).apply { leftMargin = u.dp(3); rightMargin = u.dp(3) })
        }
        if (wide) rail.addView(u.text("${C.emoji} DSP", 9.5, C.mut).apply { gravity = Gravity.CENTER; setPadding(0, u.dp(10), 0, 0) })
    }

    fun MainActivity.build() {
        val wide = isWide()
        // окно поверх всего (оно теперь не внутри страницы) — убрать вместе со старым экраном, размытие снять
        sheet?.let { (it.parent as? ViewGroup)?.removeView(it) }; if (android.os.Build.VERSION.SDK_INT >= 31) runCatching { root.setRenderEffect(null) }
        sheet = null; sheetHold = null; sheetMake = null
        (webLayer?.parent as? ViewGroup)?.removeView(webLayer)
        val modern = Skin.modern; val side = wide || (modern && Fx.left)
        if (modern && (page == "site" && firstBuild)) page = "dash"; if (!modern && page == "dash") { page = "sound"; soundTab = "scene" }; firstBuild = false
        root = LinearLayout(this).apply { orientation = if (side) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL; Skin.pageBg(resources)?.takeIf { modern }?.let { background = it } ?: setBackgroundColor(C.bg) }
        content = SafeFrame(this)
        rail = FitRail(this).apply {
            // темы с крупными значками-«подложками» (Fx) своё меню не ужимают — листается, как задумано
            fit = !Fx.on
            orientation = if (side) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            if (modern) { background = when { Fx.on && Fx.left -> null; Prem.on && side -> null; Skin.glass -> Skin.Glass(u.dp(if (Skin.aurora) 99 else 26).toFloat(), u.d, false, false); Skin.carbon -> Skin.Line(C.card, u.dp(18).toFloat(), u.d, false); Skin.cockpit -> android.graphics.drawable.ColorDrawable(C.bg2); Skin.garage -> u.barBg(true); else -> null }
                gravity = Gravity.CENTER_HORIZONTAL; if (Skin.glass) setPadding(u.dp(7), u.dp(7), u.dp(7), u.dp(7)) else if (Skin.studio && side) setPadding(u.dp(10), u.dp(14), u.dp(10), u.dp(10)) else setPadding(u.dp(4), 0, u.dp(4), if (wide) 0 else u.dp(6)) }
            else { if (!(wide && Skin.garage)) setBackgroundColor(C.bg2); gravity = Gravity.CENTER_HORIZONTAL; setPadding(u.dp(8), u.dp(10), u.dp(8), u.dp(10)) }
        }
        fillRail()
        if (modern) {
            if (side) {
                // меню сбоку листается, если пункты не влезают по высоте (телефон лёжа) — иначе до «Настроек» не добраться
                if (Fx.on && Fx.left) root.addView(ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; background = Fx.railBg(u.d); addView(rail, ViewGroup.LayoutParams(-1, -2)) }, LinearLayout.LayoutParams(u.dp(if (Fx.k == "amoled") (if (wide) 50 else 40) else if (wide) 78 else 62), -1))
                // «Premium»: меню прижато к левому краю, своя подложка и черта справа (как на эскизе)
                else if (Prem.on) { root.addView(ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; setBackgroundColor(Prem.RAIL); addView(rail, ViewGroup.LayoutParams(-1, -2)) }, LinearLayout.LayoutParams(u.dp(92), -1))
                    root.addView(View(this).apply { setBackgroundColor(Prem.EDGE) }, LinearLayout.LayoutParams(maxOf(1, u.dp(1)), -1)) }
                else if (Skin.glass) root.addView(ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; addView(rail, ViewGroup.LayoutParams(-1, -2)) }, LinearLayout.LayoutParams(u.dp(84), -1).apply { setMargins(u.dp(12), u.dp(12), 0, u.dp(12)) })
                // «Приборы» и «Карбон» лёжа: узкое меню значками сбоку, как в «DSP» (своя подложка темы)
                else if (Skin.cockpit) root.addView(ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; addView(rail, ViewGroup.LayoutParams(-1, -2)) }, LinearLayout.LayoutParams(u.dp(88), -1).apply { if (Skin.carbon) setMargins(u.dp(10), u.dp(10), 0, u.dp(10)) })
                else { root.addView(ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; setBackgroundColor(C.bg2); addView(rail, ViewGroup.LayoutParams(-1, -2)) }, LinearLayout.LayoutParams(railW(), -1)); root.addView(View(this).apply { setBackgroundColor(C.line) }, LinearLayout.LayoutParams(u.dp(1), -1)) }
                root.addView(content, LinearLayout.LayoutParams(0, -1, 1f))
            } else {
                // «Карбон» на магнитоле: меню сверху, низ экрана — под приборы
                if (Skin.carbon && wide) root.addView(rail, LinearLayout.LayoutParams(-1, -2).apply { setMargins(u.dp(14), u.dp(8), u.dp(14), u.dp(2)) })
                root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
                if (!Skin.glass && !Skin.carbon) root.addView(View(this).apply { setBackgroundColor(C.line) }, LinearLayout.LayoutParams(-1, u.dp(1)))
                if (!(Skin.carbon && wide)) root.addView(rail, LinearLayout.LayoutParams(-1, -2).apply { if (Skin.aurora && wide) setMargins(u.dp(90), u.dp(2), u.dp(90), u.dp(8)) else if (Skin.glass) setMargins(u.dp(12), u.dp(4), u.dp(12), u.dp(10)) else if (Skin.carbon) setMargins(u.dp(10), u.dp(2), u.dp(10), u.dp(8)) })
            }
        } else if (wide) {
            // колонка листается, если кнопки не влезают по высоте (магнитолы с низким экраном)
            val rs = ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; background = u.barBg(side = true); addView(rail, ViewGroup.LayoutParams(-1, -2)) }
            root.addView(rs, LinearLayout.LayoutParams(u.dp(92), -1))
            root.addView(View(this).apply { setBackgroundColor(C.line) }, LinearLayout.LayoutParams(u.dp(1), -1))
            root.addView(content, LinearLayout.LayoutParams(0, -1, 1f))
        } else {
            root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
            root.addView(View(this).apply { setBackgroundColor(C.line) }, LinearLayout.LayoutParams(-1, u.dp(1)))
            root.addView(rail, LinearLayout.LayoutParams(-1, -2))
        }
        // Android 15+: приложение рисуется под шторкой и полосой жестов — отступаем на их высоту, чтобы надписи не залезали
        root.setOnApplyWindowInsetsListener { v, ins ->
            // getInsets есть с Android 11; на Android 10 (многие магнитолы) — старый способ, иначе вылет при запуске
            if (android.os.Build.VERSION.SDK_INT >= 30) { val b = ins.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout()); v.setPadding(b.left, b.top, b.right, b.bottom) }
            else @Suppress("DEPRECATION") v.setPadding(ins.systemWindowInsetLeft, ins.systemWindowInsetTop, ins.systemWindowInsetRight, ins.systemWindowInsetBottom)
            ins
        }
        window.statusBarColor = C.bg2; window.navigationBarColor = C.bg2
        setContentView(root)
        root.requestApplyInsets()
        show()
    }

    fun MainActivity.togglePower() { Engine.setEnabled(this, !P.enabled, fromScreen = true); go() }
    fun MainActivity.powerBtn() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        background = u.bgr(if (P.enabled) (C.grn and 0x00FFFFFF) or 0x33000000 else C.card, 16, if (P.enabled) C.grn else C.red, 2)
        addView(View(this@powerBtn).apply { background = Skin.ChipIcon(if (P.enabled) C.grn else C.red, P.enabled, u.d) }, LinearLayout.LayoutParams(u.dp(28), u.dp(28)))
        addView(u.text(if (P.enabled) "DSP вкл" else "DSP выкл", 11, if (P.enabled) C.grn else C.red, true).apply { gravity = Gravity.CENTER; maxLines = 1 })
        setOnClickListener { togglePower() }
    }
    /** Телефон: тот же выключатель — первым в строке заголовка. */
    fun MainActivity.powerPill() = u.text(if (P.enabled) "DSP вкл" else "DSP выкл", 14, if (P.enabled) Color.WHITE else C.red, true).apply {
        // значок — микросхема: горит, когда обработка включена
        val ic = Skin.ChipIcon(if (P.enabled) Color.WHITE else C.red, P.enabled, u.d).apply { setBounds(0, 0, u.dp(20), u.dp(20)) }
        setCompoundDrawables(ic, null, null, null); compoundDrawablePadding = u.dp(8)
        gravity = Gravity.CENTER; minHeight = u.touch; setPadding(u.dp(14), u.dp(6), u.dp(14), u.dp(6))
        background = u.bgr(if (P.enabled) C.grn else C.card, 99, if (P.enabled) C.grn else C.red, 2)
        setOnClickListener { togglePower() }
    }

    fun MainActivity.topBar(title: String): LinearLayout {
        if (Skin.modern) return modernTop(title) as LinearLayout
        if (!isWide()) {
            // телефон: заголовок отдельной строкой, значки — строкой ниже (листаются), ничего не наезжает
            val box = u.col(0, 6); box.background = u.barBg(); box.setPadding(u.dp(16), u.dp(10), u.dp(12), u.dp(if (Skin.garage) 12 else 8))
            val tr = u.row(12); tr.addView(powerPill()); tr.addView(u.text(title, 18, C.text, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.CENTER_VERTICAL; setAutoSizeTextTypeUniformWithConfiguration(11, 18, 1, android.util.TypedValue.COMPLEX_UNIT_SP) }, u.lp(0, u.dp(30), 1f)); tr.addView(hintChip().apply { text = android.text.SpannableString("ⓘ"); minWidth = u.touch; gravity = Gravity.CENTER }); box.addView(tr)
            val pr = u.row(6); pr.addView(modeSwitch()); fillPills(pr)
            box.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(pr) })
            return box
        }
        // планшет/магнитола: заголовок в одну строку (не переносится в столбик), значки справа листаются
        val r = u.row(10); r.background = u.barBg(); r.setPadding(u.dp(16), u.dp(8), u.dp(12), u.dp(if (Skin.garage) 12 else 8))
        r.addView(u.text(title, 17, C.text, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        val pr = u.row(6); pr.addView(modeSwitch()); fillPills(pr)
        r.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(pr) }, u.lp(0, -2, 1f))
        // значки прижаты вправо — сразу, без анимации (анимация при каждой перерисовке выглядела как рывок шапки)
        (pr.parent as? HorizontalScrollView)?.let { hs -> hs.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean { if (hs.width > 0) { runCatching { hs.viewTreeObserver.removeOnPreDrawListener(this) }; if (hs.tag != "touched") hs.scrollTo(maxOf(0, pr.width - hs.width), 0) }; return true } }) }
        r.addView(hintChip())
        return r
    }

    /** Кнопка в шапке: показать или спрятать длинные пояснения на всех страницах. */
    /** «Пояснения» среди значков состояния — того же размера и формы, что соседние пилюли. */
    fun MainActivity.hintPill() = u.pill("ⓘ Пояснения").apply {
        if (Ui.hints) { setTextColor(C.acc); background = u.bgr((C.acc and 0x00FFFFFF) or 0x22000000, 99, (C.acc and 0x00FFFFFF) or 0x66000000) }
        setOnClickListener { Ui.hints = !Ui.hints; getSharedPreferences("ui", 0).edit().putBoolean("hints", Ui.hints).apply()
            Tip.show(this@hintPill, L.t(if (Ui.hints) "Пояснения показаны" else "Пояснения скрыты — экран короче")); show() } }
    fun MainActivity.hintChip() = u.chip("ⓘ Пояснения", Ui.hints) {
        Ui.hints = !Ui.hints; getSharedPreferences("ui", 0).edit().putBoolean("hints", Ui.hints).apply()
        Tip.show(this, L.t(if (Ui.hints) "Пояснения показаны" else "Пояснения скрыты — экран короче")); show() }

    /** Низкий экран (магнитолы 7"): строки шапки объединяются, чтобы настройки начинались выше. */
    fun MainActivity.lowScreen() = isWide() && resources.configuration.screenHeightDp < 520

    /** Что видно в шапке о пути звука: поменялось (петля встала на паузу, пропали права, звук пошёл мимо DSP, пульт потерял связь) —
     *  шапка перерисовывается сама (раньше — только после любого нажатия). */
    fun MainActivity.pillSig(): String = runCatching { listOf(P.enabled, Dev.loop, Dev.hold, Dev.shellOk(), Dev.loopBad, Dev.submixBad, Dev.capture, Dev.route(this).first, Remote.isClient() && Remote.link.isEmpty(), Dev.xrun().first >= 3).joinToString("|") }.getOrDefault("")
    /** Беда с путём звука — что написать и что сделать по нажатию. replace — вместо значка движка (петля нужна, а не идёт). */
    class SoundAlert(val text: String, val kind: Int, val replace: Boolean, val act: () -> Unit)
    fun MainActivity.soundAlert(withDeny: Boolean): SoundAlert? {
        val lp = Dev.loop
        // петля нужна, но не идёт — показать настоящую причину (а не «жду плеер», когда плеер играет); тап — починить
        val wantLoop = P.enabled && !lp && !P.direct && P.loopy() && (P.needEngine() || P.huLoop())
        val why = if (!wantLoop) null else when {
            // права оболочки есть (Shizuku или встроенный ADB) — про Shizuku не писать
            P.mode != Mode.ROOT && !Dev.shellOk() && !Remote.isClient() && (AdbLocal.paired(this) || AdbLocal.auto(this)) -> "● Встроенный ADB не подключён — нажми"
            P.mode != Mode.ROOT && !Dev.shellOk() && !Dev.shzInstalled() -> "● Нет Shizuku или встроенного ADB — нажми"
            P.mode != Mode.ROOT && !Dev.shellOk() && !Dev.shzRunning() -> "● Shizuku не запущен, встроенный ADB не подключён — нажми"
            P.mode != Mode.ROOT && !Dev.shellOk() -> "● Shizuku: нужно разрешение — нажми"
            Dev.hold -> "● Звук идёт мимо DSP: плеер заиграл раньше петли — нажми"
            Dev.loopBad && Dev.submixBad -> "● Петля не дала звука — нажми, чтобы попробовать снова"
            else -> null }
        if (why != null) return SoundAlert(why, 2, true) {
            if (P.mode != Mode.ROOT && !Dev.shellOk()) shizukuOffer()
            else if (Dev.hold) { if (Remote.isClient()) Remote.cmd(this, "loopKick") else HuCtl.loopKick(this); Tip.show(this, L.t("Пауза → петля заново → Play: плеер начнёт заново, и звук пойдёт через DSP"), true) }
            else if (Remote.isClient()) { Remote.cmd(this, "loopRetry"); Tip.show(this, L.t("Включаю петлю заново")) }
            else { P.submixBad = false; P.loopBad = false; ShizukuBridge.hold = false; Engine.changed(); Engine.route(); Tip.show(this, L.t("Включаю петлю заново")) } }
        if (!P.enabled) return null
        // звук идёт мимо движка, хотя он слушает: назвать приложение и дать починить (или объяснить, если это не поломка)
        val (rt, apps) = Dev.route(this); val who = apps.take(2).joinToString(", ").ifEmpty { L.t("музыка") }
        if (rt == "miss") return SoundAlert("⚠ " + L.t("Играет") + " «$who», " + L.t("а на входе DSP тишина — нажми"), 2, false) {
            if (Remote.isClient()) Remote.cmd(this, "loopKick") else HuCtl.loopKick(this)
            Tip.show(this, L.t("Пауза → петля заново → Play. Не помогло — этот плеер играет не через Android (радио, Bluetooth магнитолы): ему работает только DSP магнитолы."), true) }
        // треск от нехватки процессора: вывод пустел ≥ 3 раз за минуту — это не перегруз и не усилитель, лечится по-другому
        val xr = Dev.xrun().first
        if (xr >= 3) return SoundAlert("⚠ " + L.t("Звук прерывается: обработка не успевает") + " ($xr/" + L.t("мин") + ") — " + L.t("нажми"), 2, false) {
            Tip.show(this, L.t("Каждый сбой слышен щелчком или треском: вывод на долю секунды остался без звука, потому что процессор не успел. Это не перегруз и не усилитель. Чаще всего помогает: выключить линейную фазу эквалайзера, закрыть «Сцену» (анимация) и лишние приложения. Нагрузка — в Настройках, строка «Нагрузка»."), true) }
        if (withDeny && rt == "deny") return SoundAlert("«$who»: " + L.t("EQ Android, без движка"), 0, false) {
            Tip.show(this, "«$who» " + L.t("запрещает перехват своего звука: основная петля его не слышит, EQ ему делает Android (без матрицы, линейной фазы и компрессора движка). Это не поломка. Весь звук, и его тоже, ловит запасная петля submix (16 бит)."), true) }
        return null }
    /** Темы по макету (Premium, Стекло, DSP, Гараж…): значков в шапке нет — беда с путём звука показывается отдельной строкой
     *  под заголовком, только когда она есть (раньше «Звук мимо DSP», «Нет Shizuku/ADB» в этих темах были видны только в «Ещё»). */
    fun MainActivity.alertStrip(): View? { pillsAt = pillSig()
        val a = soundAlert(false) ?: return null
        return u.pill(a.text, a.kind).apply { maxLines = 3; setOnClickListener { NoCrash.act("предупреждение о звуке") { a.act(); show() } } } }
    fun MainActivity.fillPills(r: ViewGroup) {
        pillsAt = pillSig()
        // пульт без связи: что было на магнитоле — уже не правда; не показывать старое «Свой движок» как текущее
        if (Remote.isClient() && Remote.link.isEmpty()) { r.addView(u.pill("● Магнитола не на связи — подключусь сам", 2)); return }
        val glob = Dev.hasGlobal(); val ses = Dev.sessions()
        val lp = Dev.loop
        val al = soundAlert(true)
        if (al != null && al.replace) r.addView(u.pill(al.text, al.kind).apply { setOnClickListener { al.act(); show() } })
        else
        r.addView(u.pill(if (!P.enabled) "● выкл" else if (lp) (if (Dev.bits() == 16) "● Свой движок: весь звук · 16 бит" else "● Свой движок: весь звук · 32 бит float") else if (!P.androidFx) "● Свой движок" else if (glob) "● EQ: общий выход" else if (ses > 0) "● EQ: $ses плеер(а)" else "● EQ: жду плеер", if (!P.enabled) 0 else if (lp || glob || ses > 0 || !P.androidFx) 1 else 2))
        if (al != null && !al.replace) r.addView(u.pill(al.text, al.kind).apply { setOnClickListener { al.act(); show() } })
        run {
            val mOn = Dev.capture || Dev.loop || (P.sceneOn && Dev.playing)
            if (P.hp()) r.addView(u.pill("🎧 Наушники", 1)) else r.addView(u.pill(if (mOn) "Матрица: вкл" else "Матрица: выкл", if (mOn) 1 else 0))
            r.addView(u.pill("🔊 " + outName()))
        }
    }

    fun MainActivity.outName(): String {
        val am = getSystemService(AudioManager::class.java)
        val ds = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        ds.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }?.let { return "Bluetooth · ${it.productName}" }
        ds.firstOrNull { it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET }?.let { return "USB" }
        ds.firstOrNull { it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_AUX_LINE }?.let { return "AUX" }
        return "динамик телефона"
    }

    fun MainActivity.holdScroll(sc: ScrollView, y: Int, page: Boolean = true) {
        val child = sc.getChildAt(0) ?: return
        val t0 = android.os.SystemClock.uptimeMillis(); val seq0 = touchSeq; var touched = false
        if (page) { holdY = y; holdUntil = t0 + 900 }
        // новое касание где угодно (резкий свайп, другой ползунок) — больше не тянем прокрутку назад
        fun t(): Boolean { if (touchSeq != seq0 || fingerDown) touched = true; return touched }   // окно канала не трогает запомненную прокрутку страницы под ним
        val vto = child.viewTreeObserver
        val l = object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                if (!t() && sc.scrollY != y) sc.scrollTo(0, y)
                if (touched || android.os.SystemClock.uptimeMillis() - t0 > 900) runCatching { child.viewTreeObserver.removeOnGlobalLayoutListener(this) }
            }
        }
        vto.addOnGlobalLayoutListener(l)
        // до первого кадра: новая страница сразу рисуется на месте, без мигания сверху
        val pd = object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (!t() && sc.scrollY != y) sc.scrollTo(0, y)
                if (touched || android.os.SystemClock.uptimeMillis() - t0 > 900) runCatching { sc.viewTreeObserver.removeOnPreDrawListener(this) }
                return true
            }
        }
        sc.viewTreeObserver.addOnPreDrawListener(pd)
        sc.setOnTouchListener { _, _ -> touched = true; holdUntil = 0L; false }
        sc.post { if (!t()) sc.scrollTo(0, y) }
        sc.postDelayed({ if (!t()) sc.scrollTo(0, y) }, 120)
        sc.postDelayed({ if (!t() && kotlin.math.abs(sc.scrollY - y) > 2) sc.scrollTo(0, y) }, 350)
    }
