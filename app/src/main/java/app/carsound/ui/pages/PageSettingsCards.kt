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

// Настройки: вид и темы, ИИ, «О программе», DSP магнитолы.
// Функции экрана — расширения MainActivity (состояние экрана — в MainActivity.kt).

    // ---------------- 5. Настройки ----------------
    fun MainActivity.uiPrefs() = getSharedPreferences("ui", 0)
    /** Тема по умолчанию проверена в этом запуске (время установки читается один раз). */
    private var themeChecked = false
    /** «Сцена» по размеру экрана (только горизонтально) — включено по умолчанию. */
    fun MainActivity.sceneFit() = uiPrefs().getBoolean("sceneFit", true)
    // стандартная — классическая тёмная («по календарю» убрано: сохранённое «auto» = тёмная)
    /** Палитра выбранной темы (у каждой «настоящей» темы — своя, запоминается отдельно). */
    fun MainActivity.palKey(theme: String = themeKey()) = uiPrefs().getString("pal_$theme", "") ?: ""
    // первый запуск (новая установка или переустановка) — тема «Premium»; у кого тема уже выбрана (обновление) — остаётся своя.
    // Переустановка узнаётся по времени установки: Android мог вернуть старые настройки из резервной копии — тогда в них чужое время
    fun MainActivity.themeKey(): String { val pr = uiPrefs()
        if (!themeChecked) { themeChecked = true; val inst = runCatching { packageManager.getPackageInfo(packageName, 0).firstInstallTime }.getOrDefault(0L)
            if (!pr.getBoolean("glassDef", false) || (inst > 0 && pr.getLong("instAt", inst) != inst)) pr.edit().putBoolean("glassDef", true).putLong("instAt", inst).putString("theme", "premium").apply()
            else if (inst > 0 && !pr.contains("instAt")) pr.edit().putLong("instAt", inst).apply() }
        return (pr.getString("theme", "premium") ?: "premium").let { if (it == "auto") "glass" else it } }
    /** Тема — и в приложении, и во встроенном сайте (его CSS-переменные). */
    fun MainActivity.applyTheme(key: String) {
        uiPrefs().edit().putString("theme", key).apply(); Theme.apply(key, palKey(key)); u = Ui(this); build(); siteTheme()
    }
    /** Ширина раскладки сайта = ширина окна / масштаб интерфейса: при 77 % сайт видит на 30 % больше места. */
    fun MainActivity.siteFit() {
        val wv = site ?: return
        val k = Ui.k.toDouble(); val d = resources.displayMetrics.density
        val px = if (wv.width > 0) wv.width else resources.displayMetrics.widthPixels - (if (isWide()) u.dp(93) else 0)
        val css = (px / d / k).roundToInt()
        val content = if (k > 0.99) "width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no" else "width=$css,initial-scale=$k,minimum-scale=$k,maximum-scale=$k,user-scalable=no"
        wv.evaluateJavascript("(function(){var m=document.querySelector('meta[name=viewport]');if(!m){m=document.createElement('meta');m.name='viewport';document.head.appendChild(m)}if(m.getAttribute('content')!=='$content')m.setAttribute('content','$content')})()", null)
        if (wv.width <= 0) wv.post { if (wv.width > 0) siteFit() }
    }
    /** Язык сайта вместе с приложением: на русский — перезагрузка страницы, на другие — перевод на лету. */
    fun MainActivity.siteLang(was: String) {
        val w = site ?: return
        if (L.lang == "ru" && was != "ru") w.reload() else w.evaluateJavascript("window.CSI18N&&CSI18N.set(${JSONObject.quote(L.lang)})", null)
    }
    /** Попросить сайт посчитать задержки для места головы его логикой; ответ — в каналы (ПЛ ПП ЗЛ ЗП). */
    fun MainActivity.siteHeadDelays(x: Double, y: Double, z: Double) {
        val w = site ?: run { P.headBySite = false; return }
        val seq = ++headSeq
        // динамики, сдвинутые в приложении, — в расчёт сайта (его формула: типы, размеры, АЧХ и направление каждого динамика)
        val mv = org.json.JSONArray(P.movedSpk().map { org.json.JSONObject().put("id", it.id).put("x", it.x).put("z", it.z) })
        w.evaluateJavascript("window.__csCalc?window.__csCalc($x,$y,$z,$mv):(window.__csHead?window.__csHead($x,$y,$z):null)") { r ->
            if (seq != headSeq || P.delaySrc != "head") return@evaluateJavascript
            val js = runCatching { if (r == null || r == "null") null else JSONObject(JSONObject("{\"v\":$r}").getString("v")) }.getOrNull()
            if (js == null) { P.headBySite = false; return@evaluateJavascript }
            val keys = arrayOf("FL", "FR", "RL", "RR")
            for (i in 0..3) if (js.has(keys[i])) P.corners[i].ms = js.optDouble(keys[i], P.corners[i].ms)
            if (P.subN > 0 && js.has("SB")) for (k in 0..1) P.subs[k].ms = js.optDouble("SB", P.subs[k].ms)
            for (k in listOf("SB", "TL", "TR")) if (js.has(k)) P.siteExtraMs[k] = js.optDouble(k)
            // цифры на странице — ответ сайта; пока палец на экране, их ведёт формула приложения (без прыжков между двумя формулами)
            P.headBySite = true; Engine.changed(); if (!fingerDown) updateTiles()
        }
    }
    fun MainActivity.siteTheme() {
        val css = JSONObject.quote(Theme.css(themeKey())); val bg = JSONObject.quote(Theme.get(themeKey()).bg)
        site?.evaluateJavascript("(function(){var s=document.getElementById('cs-theme');if(!s){s=document.createElement('style');s.id='cs-theme';document.head.appendChild(s)}s.textContent=$css;var m=document.querySelector('meta[name=theme-color]');if(m)m.content=$bg;})()", null)
        site?.setBackgroundColor(C.bg)
    }

    /** Цвета режимов любой темы (с её сохранённой палитрой) — для полосок под кнопками тем. */
    fun MainActivity.themePathCols(t: Theme.T): IntArray { fun c(x: String) = Color.parseColor(x)
        if (t.key in setOf("glass", "cockpit", "studio", "garage", "aurora", "carbon", "dsp", "premium")) {
            val pl = Skin.pals.firstOrNull { it.id == (if (t.key == "premium") "gold" else palKey(t.key).ifEmpty { Skin.defPal(t.key) }) } ?: Skin.pals[0]; val glassy = t.key in setOf("glass", "aurora", "carbon", "dsp", "premium")
            return PathCol.compute(c(pl.acc), c(if (glassy) pl.acc2 else pl.acc), (if (t.key == "studio") listOf(pl.acc, pl.acc, pl.acc2, pl.acc2) else pl.corner).map { c(it) }.toIntArray(), c(t.card), c(t.text)) }
        return PathCol.compute(c(t.acc), c(t.acc2), t.corner.map { c(it) }.toIntArray(), c(t.card), c(t.text)) }
    fun MainActivity.viewCard(): View {
        val c = u.card(); c.addView(u.h("Вид")); if (Skin.modern) { val st = u.flow(6); fillPills(st); st.addView(hintPill()); c.addView(st) }
        c.addView(u.switch("Цвета по исполнителю", PathCol.on, "Кнопки режимов подсвечены цветом своего пути звука: эффекты Android, DSP магнитолы или свой движок (Shizuku/ADB, root, перехват). Цвета берутся из текущей палитры и меняются вместе с ней.") {
            PathCol.on = it; uiPrefs().edit().putBoolean("pathCol", it).apply(); show() })
        c.addView(u.switch("Расширенный вид (подробнее)", PathCol.ext, ShizukuBridge.say("На карточках — метка, кто делает функцию, и рамка её цвета; в серых карточках — кнопка «Включить через Shizuku». Выключено — вид как обычно.")) {
            PathCol.ext = it; uiPrefs().edit().putBoolean("uiExt", it).apply(); show() })
        c.addView(u.switch("Во весь экран (как в играх)", fullOn(), "Строка уведомлений (время, значки) и кнопки Android спрятаны — приложению больше места. Показать — провести от верхнего или нижнего края, через пару секунд они прячутся сами. Если магнитола рисует свою строку прошивкой, она может не спрятаться — тогда ничего не меняется.") {
            uiPrefs().edit().putBoolean("full", it).apply(); immersive(it || siteFull(), true); show() })
        if (resources.configuration.let { it.screenWidthDp > it.screenHeightDp }) c.addView(u.switch("«Сцена» по размеру экрана", sceneFit(), "Только в горизонтальном положении (магнитола, планшет или телефон боком): страница «Сцена» целиком подгоняется под высоту экрана — без прокрутки. Сначала прячутся подсказки, потом всё чуть уменьшается, но не мельче 60 %. Выключено — как было: страница листается. Вертикально — всегда как было.") {
            uiPrefs().edit().putBoolean("sceneFit", it).apply(); show() })
        c.addView(u.switch("Предупреждение «Звук плоский»", flatWarn(), "Вверху «Динамики» — только когда звук правда сплющен, «как из старого радио» (перепады громкости записи сжаты втрое и больше); лёгкое поджатие пиков не в счёт. Карточку можно свернуть в одну строку. Выключено — не показывается.") {
            uiPrefs().edit().putBoolean("flatWarn", it).apply(); show() })
        c.addView(u.text("Тема", 14, C.text, true))
        val tr = u.row(6)
        // новые темы (со своими экранами) — первыми
        for (t in Theme.all.sortedBy { when (it.key) { "premium" -> -2; "dsp" -> -1; "glass" -> 0; "cockpit" -> 1; "studio" -> 2; "aurora" -> 3; "carbon" -> 4; "garage" -> 5; else -> 6 } })
            tr.addView(u.chip("${t.emoji} ${t.title}", themeKey() == t.key) { applyTheme(t.key) }.apply {
                // внутри кнопки темы, у нижнего края — полоска цветов режимов (для тем с палитрой — с её выбранной палитрой)
                if (PathCol.on) { val pc = themePathCols(t); background = StripeOver(background, intArrayOf(pc[1], pc[2], pc[0]), resources.displayMetrics.density) } })
        c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tr) })
        if (Skin.real && !Fx.on && !Dsp.on) { // у праздничных тем и «DSP» свои цвета — палитра к ним не применяется
            c.addView(u.text("Палитра", 14, C.text, true))
            val pr = u.row(8); val curP = palKey().ifEmpty { Skin.defPal(themeKey()) }
            for (pl in Skin.pals) pr.addView(TT(this@viewCard).apply {
                text = pl.title; textSize = 13f * Ui.k; gravity = Gravity.CENTER; minHeight = u.touch; setPadding(u.dp(14), u.dp(6), u.dp(14), u.dp(6))
                val a1 = Color.parseColor(pl.acc); val a2 = Color.parseColor(if (Skin.glass) pl.acc2 else pl.acc); setTextColor(Skin.onColor(a1)); typeface = android.graphics.Typeface.DEFAULT_BOLD
                background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(a1, a2)).apply { cornerRadius = u.dp(if (Skin.glass) 99 else 6).toFloat(); if (curP == pl.id) setStroke(u.dp(3), Color.WHITE) }
                setOnClickListener { uiPrefs().edit().putString("pal_" + themeKey(), pl.id).apply(); applyTheme(themeKey()) }
                // полоска цветов режимов этой палитры — внутри кнопки, на тёмной подложке (чтобы читалась на цветной кнопке)
                if (PathCol.on) { val pc = PathCol.compute(Color.parseColor(pl.acc), Color.parseColor(if (Skin.glass) pl.acc2 else pl.acc),
                        (if (Skin.studio) listOf(pl.acc, pl.acc, pl.acc2, pl.acc2) else pl.corner).map { Color.parseColor(it) }.toIntArray(), C.card, C.text)
                    background = StripeOver(background, intArrayOf(pc[1], pc[2], pc[0]), resources.displayMetrics.density) } })
            c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(pr) })
        }
        // легенда «Цвета по исполнителю» — напротив палитры: цвета текущей темы и палитры, полоской (те же цвета, что на кнопках режимов)
        run { val lg = u.col(0, 4); if (!PathCol.on) lg.alpha = 0.55f
            lg.addView(u.text(L.t("Цвета режимов в этой палитре"), 13, C.mut, true))
            for ((col, t, d) in listOf(Triple(PathCol.android, "Эффекты Android", "эквалайзер, компрессор, лимитер на плеерах — без перехвата"),
                    Triple(PathCol.chip, "DSP магнитолы", "чип или обученный DSP магнитолы: задержки, фильтры, EQ, Loudness"),
                    Triple(PathCol.engine, "Свой движок", "Shizuku/ADB, root, перехват или встроенный плеер — весь звук через приложение"),
                    Triple(C.mut, "Серый", "сейчас не работает"))) {
                val r = u.row(10); r.gravity = Gravity.CENTER_VERTICAL
                r.addView(View(this).apply { background = u.bgr(col, 99, col, 0) }, LinearLayout.LayoutParams(u.dp(28), u.dp(6)))
                r.addView(u.text(L.t(t), 13.5, col, true))
                lg.addView(r); lg.addView(u.text(L.t(d), 12.5, C.mut).apply { setPadding(u.dp(38), 0, 0, u.dp(4)) }) }
            c.addView(lg) }
        c.addView(u.text("Язык", 14, C.text, true))
        val lr = u.row(6)
        for ((k, n) in L.names) lr.addView(u.chip(n, L.lang == k) { val was = L.lang; L.set(this, k); build(); siteLang(was) })
        c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(lr) })
        c.addView(u.mut("Язык общий: приложение и сайт внутри него."))
        c.addView(u.text("Масштаб интерфейса", 14, C.text, true))
        val cur = uiPrefs().getFloat("scale", 0f); val sr = u.row(6)
        for ((v, t) in listOf(0f to "Авто (${(Ui.auto(resources.configuration) * 100).roundToInt()} %)", 0.7f to "70 %", 0.8f to "80 %", 0.9f to "90 %", 1f to "100 %", 1.1f to "110 %", 1.25f to "125 %"))
            sr.addView(u.chip(t, cur == v) { uiPrefs().edit().putFloat("scale", v).apply(); Ui.compute(this); u = Ui(this); build() })
        c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(sr) })
        c.addView(u.mut("Авто ужимает интерфейс на магнитолах с низким экраном (7\" 1024×600), чтобы всё влезало. Сайт внутри приложения подстраивает размер текста так же."))
        if (Variant.SHOTS) { c.addView(u.btn("📸 Снимки экрана для форума") { shotTour() })
        c.addView(u.mut("Приложение само откроет главные экраны («Сцена» и её шторку, «Динамика → Лимитер», «Пресеты», «Бас», «Эквалайзер») и сохранит снимки в «Изображения/DSP». Для темы на 4PDA или чтобы показать настройки. Звук и настройки не меняются.")) }
        return c
    }

    /** «Пресет AI»: песня раскладывается на 4 стороны по своей сцене + «соло» одного канала. */
    fun MainActivity.aiCard(): View {
        val c = u.card(color = C.card2)
        c.addView(u.switch("🤖 Пресет AI — сцена песни на 4 стороны", P.ai,
            "Каждая частота разбирается ~190 раз в секунду: что звучит слева — в ПЛ, справа — в ПП, вокал по центру — между передними, «воздух» и реверб — в тыл. Гитара, которая ходит по кругу, ходит и здесь. Бас идёт во все стороны поровну — задние динамики не остаются без низа. Каждая сторона — отдельный сигнал, задержки и EQ на неё ставятся без эха. Задержка анализа 21 мс одинаковая для всех каналов.") { on ->
            P.ai = on
            if (on && P.outCh != 4 && !P.matrix4) { P.matrix4 = true; P.matrixKind = "soft"; P.matrixDelay = "wire" }
            Engine.changed(); show() })
        if (P.ai) {
            c.addView(u.slider("Глубина — сколько «пространства» в тыл", 0.0, 1.0, 0.05, P.aiDepth, { "${(it * 100).roundToInt()} %" }) { v, f -> P.aiDepth = v; eqApply(f) })
            val ind = u.mut(""); c.addView(ind)
            val prev = live; live = { prev?.invoke(); val r = Procs.aiRear; ind.text = if (r < 0) L.t("Включится, когда заиграет музыка через приложение.") else L.t("Сейчас в тыл уходит") + " ${(r * 100).roundToInt()} %" }
            c.addView(u.note(if (P.outCh == 4) "4 выхода: каждая сторона играет из своего динамика — разделение настоящее."
                else "2 провода: тыл кладётся в провода фазой 90° (как матрица). Магнитола без DSP раздаёт провод Л одинаково на ПЛ и ЗЛ — перёд и тыл разделит только её «сурраунд» или 4-канальный выход («Как DSP · 4 канала»). Проверено на виртуальной машине.", 1))
        }
        // соло канала: слышно только его (остальные приглушены) — проверить канал на слух, не трогая настройки
        val sr = u.row(6); sr.addView(u.text("Соло:", 13.5, C.mut))
        val nm = arrayOf("ПЛ", "ПП", "ЗЛ", "ЗП")
        sr.addView(u.chip("выкл", P.solo < 0) { P.solo = -1; Engine.changed(false); show() })
        for (i in 0..3) if (i < 2 || P.matrix4 || P.outCh == 4) sr.addView(u.chip(nm[i], P.solo == i) { P.solo = i; Engine.changed(false); show() })
        c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(sr) })
        if (P.solo >= 0 && P.outCh != 4) c.addView(u.note("Соло ${nm[P.solo]} по 2 проводам: магнитола без DSP сыграет его и спереди, и сзади этой стороны — отрежь фейдером магнитолы. Чисто один динамик — в «Как DSP · 4 канала».", 1))
        return c
    }

    /** «Встроенный ADB (без Shizuku)»: своё подключение к adbd этого устройства — права оболочки, как у Shizuku. */
    fun MainActivity.adbCard(): View {
        val c = u.card(); c.addView(u.h("🔌 Встроенный ADB (без Shizuku)"))
        if (Remote.isClient()) { c.addView(u.mut("Настраивается на самой магнитоле (нужен её экран: код сопряжения вводится там). Состояние — в строке режима «Shizuku».")); return c }
        val on = AdbLocal.ready()
        c.addView(u.note(if (on) "✔ " + L.t("Подключён") + " (" + AdbLocal.how + "): " + L.t("права оболочки, как у Shizuku. Режим «Весь звук через Shizuku» работает без Shizuku.")
            else if (AdbLocal.busy) "⏳ " + L.t(AdbLocal.status) else ("⚠ " + L.t("Не подключён.") + (AdbLocal.status.takeIf { it.isNotEmpty() }?.let { " " + L.t(it) } ?: "")), if (on) 1 else 2))
        c.addView(u.mut("Приложение подключается к adb своей же магнитолы — как компьютер — и получает те же права, что даёт Shizuku: «Весь звук» (петля), выдача разрешений, чтение служб магнитолы. Root этим не заменить: права только оболочки."))
        c.addView(u.mut("Как у Shizuku: adb нужен один раз — через него запускается служба DSP, и дальше она работает сама, без adb и без Wi‑Fi, до перезагрузки. После перезагрузки — снова включить отладку по Wi‑Fi (или adb по сети): DSP сам запустит службу, сопрягать заново не нужно."))
        val wifi = android.os.Build.VERSION.SDK_INT >= 30   // отладка по Wi‑Fi и сопряжение кодом — с Android 11
        if (wifi) c.addView(u.text("Android 11+ — отладка по Wi‑Fi", 14, C.text, true))
        if (wifi) c.addView(u.mut("1. Настройки → Для разработчиков → «Отладка по Wi‑Fi» — включить (Wi‑Fi должен быть подключён; подойдёт точка доступа телефона).\n2. Нажми «Сопряжение» ниже — придёт уведомление DSP.\n3. В «Отладке по Wi‑Fi» нажми «Подключить устройство с кодом». Не закрывая окно, опусти шторку и введи 6 цифр в уведомление DSP.\nЭто один раз. Дальше DSP подключается сам, пока отладка по Wi‑Fi включена. После перезагрузки Android обычно её выключает — включи снова, сопрягать заново не нужно."))
        c.addView(u.text("Без Wi‑Fi или Android 10 — adb по сети", 14, C.text, true))
        c.addView(u.mut("Если магнитола слушает adb по сети (порт 5555 — на многих магнитолах включено с завода, или после «adb tcpip 5555» с компьютера), нажми «Подключить»: Android спросит «Разрешить отладку?» — отметь «Всегда» и «Разрешить»."))
        val r = u.flow(8)
        if (wifi) r.addView(u.btn("🔗 Сопряжение (код в уведомлении)", true) { if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 41)
            AdbCodeReceiver.show(this, L.t("Открой «Отладка по Wi‑Fi» → «Подключить устройство с кодом» и введи сюда 6 цифр из того окна (окно не закрывай)."))
            Tip.show(this, L.t("Уведомление DSP пришло — открой «Подключить устройство с кодом» и введи код в шторке"), true)
            runCatching { startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) } })
        r.addView(u.btn(if (AdbLocal.busy) "⏳ Подключаю…" else "▶ Подключить") { AdbLocal.connect(this) { ok, st -> runOnUiThread { Tip.show(this, (if (ok) "✔ " else "✖ ") + L.t(st), true); show() } }; show() })
        if (on) r.addView(u.btn("Остановить службу DSP") { Thread { AdbLocal.disconnect(); runOnUiThread { show() } }.start(); AdbLocal.setAuto(this, false) })
        c.addView(r)
        c.addView(u.switch("Подключаться самому при запуске", AdbLocal.auto(this), "Когда включено, DSP при запуске и раз в минуту, если нет Shizuku и root, сам подключается к adb.") { AdbLocal.setAuto(this, it); show() })
        return c }
    /** Окно «Вышла новая версия»: что нового, скачать и поставить / позже / не напоминать об этой версии. */
    fun MainActivity.offerUpdate(inf: AppUpdate.Info) {
        val notes = inf.notes.take(6).joinToString("\n") { "• " + L.t(it) }
        runCatching { AppAlert(this).setTitle(L.t("Вышла DSP") + " " + inf.name)
            .setMessage((if (notes.isNotEmpty()) notes + "\n\n" else "") + L.t("Сейчас стоит") + " " + AppUpdate.myName(this) + ". " + L.t("Настройки и выученное сохранятся."))
            .setPositiveButton(L.t("Скачать и поставить")) { _, _ -> startUpdate(inf) }
            .setNegativeButton(L.t("Позже"), null)
            .setNeutralButton(L.t("Не напоминать об этой версии")) { _, _ -> AppUpdate.skip(this, inf) }.show() } }
    /** Скачать и поставить: ход загрузки — в «О программе», итог — подсказкой. */
    fun MainActivity.startUpdate(inf: AppUpdate.Info) {
        Tip.show(this, L.t("Скачиваю обновление") + " " + inf.name + "…", true)
        AppUpdate.install(this, inf) { m -> runOnUiThread { Tip.show(this, m, true); if (page == "about") show() } }
        // пока качается — «О программе» показывает проценты
        val tick = object : Runnable { override fun run() { if (page == "about") show(); if (AppUpdate.busy) h.postDelayed(this, 1000) } }; h.postDelayed(tick, 1000) }
    fun MainActivity.aboutCard(): View {
        val c = u.card(); c.addView(u.h("ℹ️ О приложении"))
        val html = SiteSync.indexHtml(this)
        val ig = Regex("mx=\"([A-Za-z0-9_.]+)\"").find(html)?.groupValues?.get(1) ?: "x_punks_not_dead_x"
        val card = Regex("function myfCard\\(\\)\\{return\\[\"(\\d{4})\",\"(\\d{4})\",\"(\\d{4})\",\"(\\d{4})\"\\]").find(html)?.groupValues?.drop(1)?.joinToString(" ")
        val ver = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?"
        c.addView(u.text("${C.emoji} DSP", 18, C.text, true))
        c.addView(u.mut("Настройка автозвука под твою машину: сайт с 3D-расстановкой динамиков и задержками + свой DSP-движок — эквалайзер, компрессор, лимитер, матрица на 4 угла, обработка каждого канала. Родился из Ford Transit Connect автора."))
        c.addView(u.kv("Приложение", ver)); c.addView(u.kv("Сайт", (SiteSync.siteVer(html).ifEmpty { "?" }) + if (SiteSync.usingLive(this)) " (скачан с сайта)" else " (встроенный)"))
        val r = u.row(8)
        r.addView(u.btn("📷 Автор в Instagram", true) { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://instagram.com/$ig"))) } })
        r.addView(u.btn("💳 Поддержать") { cardShown = !cardShown; show() })
        c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(r) })
        if (cardShown) {
            // способы подписаны только по валюте и платёжной системе (как на сайте): разные карты работают в разных системах
            val dc = u.card(color = C.card2)
            fun open(url: String) { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure { Tip.show(this, url) } }
            dc.addView(u.mut("").apply { visibility = View.VISIBLE; text = android.text.SpannableString(L.t("Если приложение помогло — можно поддержать автора любым удобным способом. Спасибо! 🙏").replace(" 🙏", "\u00A0🙏")) })
            if (card != null) {
                dc.addView(u.text(L.t("💳 Карта monobank (гривны, ₴)"), 13.5, C.mut))
                dc.addView(u.text(card, 20, C.text, true).apply { gravity = Gravity.CENTER; letterSpacing = 0.06f })
                dc.addView(u.btn("📋 Скопировать номер") { val cm = getSystemService(android.content.ClipboardManager::class.java); cm.setPrimaryClip(android.content.ClipData.newPlainText("card", card.replace(" ", ""))); Tip.show(this, L.t("Номер скопирован")) })
            }
            dc.addView(u.flow(8).apply { addView(u.btn("🍩 Donatello — картой") { open("https://donatello.to/vlad6660") }) })
            dc.addView(u.text(L.t("Tribute — в Telegram или на сайте, без Telegram:"), 13.5, C.mut))
            dc.addView(u.flow(8).apply {
                addView(u.btn("✈️ Telegram · доллары ($)") { open("https://t.me/tribute/app?startapp=dVd1") }); addView(u.btn("🌐 Сайт · доллары ($)") { open("https://web.tribute.tg/d/Vd1") })
                addView(u.btn("✈️ Telegram · рубли (₽)") { open("https://t.me/tribute/app?startapp=dVcZ") }); addView(u.btn("🌐 Сайт · рубли (₽)") { open("https://web.tribute.tg/d/VcZ") }) })
            dc.addView(u.mut("Способов несколько только потому, что разные карты работают в разных платёжных системах. Выбирай любой, который принимает твоя карта, — проект один и тот же для всех.").apply { visibility = View.VISIBLE })
            dc.addView(u.mut("Или напиши автору в Instagram @$ig — идеи, ошибки, фото своей установки."))
            c.addView(dc)
        }
        // новая версия приложения
        c.addView(u.text("Обновление приложения", 14, C.text, true))
        val av = AppUpdate.available(this)
        c.addView(u.mut(if (av != null) L.t("Вышла новая версия") + " " + av.name + " · " + L.t("стоит") + " " + ver + "."
            else L.t("Стоит") + " " + ver + "." + (AppUpdate.checkedTime(this).takeIf { it > 0 }?.let { " " + L.t("Проверено:") + " " + java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.getDefault()).format(java.util.Date(it)) + "." } ?: "")
            + (if (AppUpdate.last.isNotEmpty() && av == null) " " + L.t(AppUpdate.last) else "")).apply { visibility = View.VISIBLE })
        c.addView(u.switch("Проверять обновления сам", AppUpdate.auto(this), "Раз в сутки, когда есть интернет, спрашивает сайт dsp-car.vercel.app, нет ли новой версии. Есть — предложит скачать и поставить; сама ничего не ставит без твоего «да».") {
            AppUpdate.setAuto(this, it); show() })
        val ur = u.flow(8)
        if (av != null) ur.addView(u.btn(if (AppUpdate.progress >= 0) "⏳ " + L.t("Скачиваю") + " ${AppUpdate.progress}%" else "⬇ " + L.t("Обновить до") + " " + av.name, true) { if (!AppUpdate.busy) startUpdate(av) })
        ur.addView(u.btn(if (AppUpdate.busy && AppUpdate.progress < 0) "⏳ Проверяю…" else "🔄 Проверить обновление") { AppUpdate.check(this, true) { inf, msg -> runOnUiThread { Tip.show(this, L.t(msg), true); if (inf != null) offerUpdate(inf); show() } }; show() })
        c.addView(ur)
        // свежий сайт
        c.addView(u.text("Сайт внутри приложения", 14, C.text, true))
        c.addView(u.mut((if (SiteSync.usingLive(this)) "Скачан с dsp-car.vercel.app: ${SiteSync.liveVersion(this)}" else "Встроенная копия (сборка ${SiteSync.built(this)}).") +
            (SiteSync.checkedTime(this).takeIf { it > 0 }?.let { " Проверено: " + java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.getDefault()).format(java.util.Date(it)) + "." } ?: "") +
            (if (SiteSync.last.isNotEmpty()) " " + SiteSync.last else "")))
        c.addView(u.switch("Обновлять сайт сам", SiteSync.auto(this), "Когда есть интернет — раз в 6 часов берёт свежую версию с dsp-car.vercel.app. Нет интернета — работает встроенная.") { SiteSync.setAuto(this, it) })
        val sr = u.flow(8)
        sr.addView(u.btn(if (SiteSync.busy) "⏳ Проверяю…" else "🔄 Проверить сейчас") { SiteSync.check(this, true) { upd, msg -> runOnUiThread { Tip.show(this, L.t(msg), true); if (upd) site?.reload(); show() } }; show() })
        if (SiteSync.usingLive(this)) sr.addView(u.btn("↩ Встроенная версия") { SiteSync.useBuiltIn(this); site?.reload(); show() })
        sr.addView(u.btn("🔒 Конфиденциальность") { go("site"); h.postDelayed({ site?.loadUrl("https://appassets.androidplatform.net/assets/site/privacy.html") }, 300) })
        c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(sr) })
        return c
    }

    /** DSP магнитолы (FYT): видно, только если подключились и прочитали заводские значения. Всё возвращается к заводскому при выключении и закрытии. */
    fun MainActivity.huDspCard(): View? {
        val f = HeadUnit.Fyt
        val chip = FytDsp.canDelay() || FytDsp.wanted(this)
        if (!f.canUse() && !chip) return twCard()
        val c = u.card(); c.addView(u.h("🎛 DSP магнитолы"))
        if (if (Remote.isClient()) Dev.ho("fyt").optBoolean("calg") else f.calibrating) { c.addView(u.note("⏳ Подключаюсь к DSP магнитолы: проверяю команды и диапазоны (звук на несколько секунд выключен)…", 2)); return c }
        if (f.canUse()) fytBasicTo(c)
        if (chip) fytChipTo(c)
        return c
    }
    /** Topway TS: EQ чипа (ROHM, AK7604) через TWUtil прошивки — без Shizuku и обучения. Видно только на Topway. */
    fun MainActivity.twCard(): View? {
        if (!TwDsp.present()) return null
        val c = u.card(); c.addView(u.h("🎛 DSP магнитолы · Topway"))
        val t = TwDsp.knownChip(this)
        if (t < 0) { c.addView(u.mut("Спрашиваю магнитолу, какой у неё звуковой чип…")); TwDsp.probeAsync(this) { runOnUiThread { if (page == "set") show() } }; return c }
        c.addView(u.kv("Звуковой чип", TwDsp.chipName(t), if (TwDsp.eqChipOk(t)) C.grn else C.yel))
        if (!TwDsp.eqChipOk(t)) { c.addView(u.note(L.t("Пока эквалайзер делает приложение, родной EQ Topway поставь ровным (все полосы в 0, без пресета) и выключи в нём Loudness и бас-буст — иначе два эквалайзера сложатся и бас перегрузится."), 2)); c.addView(u.mut(ShizukuBridge.say("У этого чипа другие команды — их без живой магнитолы не проверить, поэтому приложение их не шлёт. Эквалайзер и всё остальное — движком (Shizuku); то, что есть в родном EQ, можно выучить («Научить приложение»).")))
            return c }
        val on = TwDsp.wanted(this)
        c.addView(u.switch("Эквалайзер — чипом магнитолы", on, L.t("Кривая эквалайзера приложения уходит в 16 полос чипа") + " " + TwDsp.chipName(t) + " " +
            L.t("(±") + String.format("%.0f", TwDsp.maxDb(t)) + " " + L.t("дБ) — так же, как это делает родной EQ Topway: на любом звуке, даже радио и Bluetooth, без Shizuku. Пока включено, родной EQ стоит в режиме «Свой». Выключишь, выключишь обработку или закроешь приложение — полосы и режим вернутся, как были.")) { v ->
            if (Remote.isClient()) Remote.cmd(this, "tw", v) else HuCtl.tw(this, v)
            h.postDelayed({ if (page == "set") show() }, 400) })
        val fl = TwDsp.flatWanted(this)
        c.addView(u.switch("Родной EQ — ровно, пока эквалайзер делает приложение", fl, L.t("Когда эквалайзер делает движок приложения (не «DSP магнитолы» или EQ не чипом), все 16 полос родного EQ — 0 дБ: два эквалайзера не складываются. Выключишь обработку или закроешь приложение — родной EQ вернётся, как был.")) { v ->
            if (Remote.isClient()) Remote.cmd(this, "twFlat", v) else { TwDsp.setFlat(this, v); Engine.changed() }
            h.postDelayed({ if (page == "set") show() }, 400) })
        if ((!on && !fl) || TwDsp.badWhy(this) != null) c.addView(u.note(L.t("Пока эквалайзер делает приложение, родной EQ Topway поставь ровным (все полосы в 0, без пресета) и выключи в нём Loudness и бас-буст — иначе два эквалайзера сложатся и бас перегрузится."), 2))
        TwDsp.badWhy(this)?.let { c.addView(u.note(L.t("Выключилось само:") + " " + L.t(it) + ". " + L.t("Эквалайзер снова делает приложение. Включить снова — переключателем."), 3)) }
        if (on) {
            if (!P.huDelay || !P.eqChip) c.addView(u.note("Включи режим «DSP магнитолы» — тогда эквалайзер пойдёт в чип.", 2))
            c.addView(u.btn("↩ EQ чипа — как было") { if (Remote.isClient()) Remote.cmd(this, "twReset") else HuCtl.twReset(this, this); h.postDelayed({ show() }, 900) }) }
        c.addView(u.mut(TwDsp.describe(this)))
        return c
    }
    /** Эксперимент: задержки (и уровни) каналов делает сам чип за службой FYT. Видно, только если магнитола сама назвала подходящий чип. */
    fun MainActivity.fytChipTo(c: LinearLayout) {
        val pf = FytDsp.prof(); val on = FytDsp.on(this) && P.huDelay   // работает только в режиме «DSP магнитолы»
        c.addView(u.text(L.t("Каналы чипа · эксперимент"), 14, C.text, true).apply { setPadding(0, u.dp(8), 0, 0) })
        if (pf == null || !FytDsp.canDelay()) { c.addView(u.mut(if (if (Remote.isClient()) Dev.ho("fyt").optBoolean("stOk") else HeadUnit.Fyt.state.ok) "Магнитола больше не сообщает подходящий чип — задержки чипом сейчас не работают, их делает приложение." else "⏳ Жду ответа службы FYT…")); 
            if (FytDsp.wanted(this)) c.addView(u.btn("Выключить задержки чипом") { if (Remote.isClient()) Remote.cmd(this, "fytOff") else { FytDsp.setOn(this, false); Engine.changed() }; show() }); return }
        c.addView(u.switch("Задержки каналов — чипом", on, L.t("Магнитола сообщила: чип") + " " + pf.name + ", " + L.t("задержка каждого канала до 8 мс, шаг") + " " + String.format(java.util.Locale.US, "%.2f", 1.0 / pf.perMs) + " " + L.t("мс") + ". " +
            L.t("Включишь — задержки, которые ты настраиваешь в приложении, ставит сам чип: на любом звуке, даже радио и Bluetooth. Каждая команда проверяется по ответу магнитолы: не подтвердилось — всё возвращается как было и выключается само. Это эксперимент: команды взяты из кода службы FYT, на живой магнитоле их ещё никто не проверял — проверь на слух.")) { v ->
            if (Remote.isClient()) Remote.cmd(this, "fyt", v) else HuCtl.fyt(this, v)
            show() })
        FytDsp.badWhy(this)?.let { c.addView(u.note(L.t("Выключилось само:") + " " + L.t(it) + ". " + L.t("Всё вернул как было. Включить снова — переключателем."), 3)) }
        if (on) {
            if (pf.levels && FytDsp.canGain()) c.addView(u.switch("Уровни каналов — чипом (ступени ≈3 дБ)", FytDsp.lvlWanted(this), "Уровень, «Канал выключен» и «Соло» каждого угла делает чип. Ступени грубые (≈3 дБ), чип только убавляет. Пока включено, баланс и фейдер родного DSP не действуют — их делает приложение. Выключишь — уровни снова от баланса магнитолы.") { v ->
                if (Remote.isClient()) Remote.cmd(this, "fytLvl", v) else { FytDsp.setLvl(this, v); Engine.changed() }; show() })
            if (if (Remote.isClient()) Dev.ho("fyt").optBoolean("over") else FytDsp.over) c.addView(u.note("Чип умеет задержку до 8 мс — больше урезано. Обычно это значит, что в «Сцене» слишком большая разница расстояний.", 2))
            val last = if (Remote.isClient()) Dev.ho("fyt").optString("last") else FytDsp.lastPush; if (last.isNotEmpty()) c.addView(u.mut(last))
            c.addView(u.btn("↩ Задержки чипа — заводские") { if (Remote.isClient()) Remote.cmd(this, "fytReset") else HuCtl.fytReset(this, this); h.postDelayed({ show() }, 900) })
        }
    }
    /** Баланс, EQ, тонкомпенсация и саб родного DSP FYT — как раньше. */
    fun MainActivity.fytBasicTo(c: LinearLayout) {
        val f = HeadUnit.Fyt; val rm = Remote.isClient(); val y = Dev.ho("fyt")
        val active = if (rm) y.optBoolean("act") else f.active; val cal = if (rm) y.optBoolean("cal") else f.calibrated
        c.addView(u.switch("Использовать DSP магнитолы", active, "Найден встроенный процессор магнитолы (FYT). Включишь — приложение им управляет: по умолчанию делает его ровным (всё делает свой движок, без двойной обработки), а ниже можно подстроить его вручную. При выключении и закрытии приложения — назад к заводским.") { on ->
            if (rm) { Remote.cmd(this, "fytUse", on); return@switch }
            HuCtl.fytUse(this, on) { show() }
            show() })
        if (active && cal) {
            fun res(ok: Boolean) { if (!ok) Tip.show(this, L.t("✖ Магнитола не приняла")); h.postDelayed({ if (page == "set") show() }, 150) }
            // строки: свои регуляторы FYT или (пульт) присланные магнитолой — ключ, название, пределы, значение
            class Row(val key: String, val title: String, val min: Int, val max: Int, val v: Int, val set: (Int) -> Unit)
            val rows = if (rm) y.optJSONArray("ctls")?.let { a -> (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { o ->
                    Row(o.optString("k"), o.optString("t"), o.optInt("min"), o.optInt("max"), o.optInt("v")) { nv -> Remote.cmd(this, "fytSet", org.json.JSONObject().put("k", o.optString("k")).put("v", nv)) } } } } ?: emptyList()
                else f.ctls.filter { it.ok }.mapNotNull { x -> x.cur()?.let { v -> Row(x.key, x.title, x.min, x.max, v) { nv -> f.set(x, nv, ::res) } } }
            for (x in rows) {
                val v = x.v
                val r = u.row(8); r.addView(u.text(L.t(x.title), 14, C.text), u.lp(0, -2, 1f))
                r.addView(u.btn("−") { x.set(v - 1) })
                val mid = (x.min + x.max + 1) / 2
                r.addView(u.text(if (x.key == "loud") (if (v == x.min) L.t("выкл") else "$v") else String.format("%+d", v - mid), 15, C.text, true))
                r.addView(u.btn("+") { x.set(v + 1) })
                c.addView(r)
            }
            val br = u.row(8)
            br.addView(u.btn("⚖️ Магнитолу ровно") { if (rm) Remote.cmd(this, "fytFlat") else Thread { f.flat() }.start(); h.postDelayed({ show() }, 700) })
            br.addView(u.btn("↩ Заводские") { if (rm) Remote.cmd(this, "fytStock") else f.restore(); h.postDelayed({ show() }, 800) })
            c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(br) })
            val nok = if (rm) emptyList() else f.ctls.filterNot { it.ok }.map { L.t(it.title) }
            c.addView(u.mut("Управляется: " + rows.joinToString(", ") { L.t(it.title) } + if (nok.isNotEmpty()) ". Не принимает: " + nok.joinToString(", ") + "." else "."))
        }
    }

/** Динамика → Лимитер: «Режим мягкого звука» — отдельно включается и выключается. Включён — потолок и пресеты как до 1.0.40:
 *  мягкость лимитера всегда, лимитер низа убавляет бас при любом пике, без «Не упираться в потолок», пресеты как тогда
 *  (сочетание складывает тембр и берёт большие подъёмы, без бюджета и запаса до потолка). Выключен — как сейчас. */
fun MainActivity.ceilCard(): View { val c = u.card(); c.addView(u.h("🔊 Режим мягкого звука"))
    c.addView(u.switch("Режим мягкого звука", P.softCeil(), if (P.softCeil()) "Мягкость лимитера — всегда, лимитер низа убавляет бас при любом пике, «Не упираться в потолок» выключено, пресеты складываются мягче и громче (тембр суммируется, запас — только под подъём низа). Звук ровный и мягкий; если магнитола на большой громкости хрипит — опусти «Громкость DSP»."
        else "Выключен: лимитер низа режет только низ, «Не упираться в потолок» следит за лимитером, запас под усилитель магнитолы — только когда её громкость у верха (переключатель ниже).") {
        CeilMode.set(this, it)
        // стоящий набор пресетов (если его не правили руками) — пересобрать под режим
        runCatching { MasterPresets.reapply(this, P) }
        Engine.changed(); show() })
    if (!P.hp()) c.addView(u.switch("Запас под усилитель на большой громкости", AmpGuard.on, "Вкл (обычно): когда громкость магнитолы у верха, потолок плавно опускается до −3,5 дБ на максимуме — её усилитель не хрипит; на средней и тихой громкости не действует. Выкл: потолок всегда полный — на максимуме до 3,5 дБ громче; захрипит — включи обратно.") {
        AmpGuard.set(this, it); Engine.changed(); show() })
    return c }

/** Настройки → «Громкость и динамика»: видит ли приложение громкость кнопок/крутилки и выключатель «Динамика от громкости» —
 *  только когда видит (деление громкости хоть раз поменялось у приложения на глазах). Иначе выключатель не показывается: работать нечему. */
/** Громкость, видит ли её приложение, и «Динамика от громкости» (порог хрипа) — в «Громкость и динамика» и во вкладке
 *  «Бас» → Защита (там её ищут, когда хрипит на басу). */
fun MainActivity.volDynBlock(c: LinearLayout) {
    val v0 = Dev.vol(this)
    // дБ деления: на магнитоле с AK7604 громкость делает чип — его таблица; иначе — шкала Android (как для тонкомпенсации)
    fun volText(v: Dev.Vol) = if (v.idx < 0) L.t("Громкость: ещё не прочитана") else L.t("Громкость:") + " ${v.idx} " + L.t("из") + " ${v.max} · " + String.format("%+.0f", v.db) + " " + L.t("дБ")
    val now = u.text(volText(v0), 15, C.text, true); c.addView(now)
    val seenT = u.note(if (v0.seen) "✔ Приложение видит громкость, которую ставишь кнопками или крутилкой" else "Пока не видел, чтобы громкость менялась. Покрути её кнопками или крутилкой (во время музыки или без) — если приложение её видит, здесь появится выключатель. Не появился — на этой магнитоле крутилка меняет громкость мимо Android, и привязать к ней динамику нельзя.", if (v0.seen) 1 else 2)
    c.addView(seenT)
    val pv = live; live = { pv?.invoke(); val v = Dev.vol(this); now.text = volText(v); if (v.seen != v0.seen) show() }
    if (v0.seen) volDynBody(c, v0)
}
fun MainActivity.volDynCard(): View? {
    if (P.hp()) return null
    val c = u.card(); c.addView(u.h("🔊 Громкость и динамика"))
    volDynBlock(c)
    // защита от просадки питания — здесь же, рядом с запасом под усилитель: про то же (хрип на ударах баса). Тот же выключатель, что во
    // вкладке «Бас» → «Защита»; сама не включается
    c.addView(u.switch("Защита от просадки питания (резкие удары)", P.bass.sag, "Слабое питание магнитолы или усилителя (провод через ISO-разъём) на резком ударе баса проседает — динамики хрипят, а длинный ровный бас играет чисто. Включишь — удар баса не выше среднего баса больше чем на заданное; на большой громкости — сильнее, на тихой — не трогает.") {
        P.bass.sag = it; Engine.changed(); show() })
    if (P.bass.sag) { c.addView(u.slider("Удар выше среднего баса — не больше", 3.0, 12.0, 0.5, P.bass.sagDb, { String.format("%.1f дБ", it) }, { P.bass.sagDb }) { v, f -> P.bass.sagDb = v; if (f) Engine.changed() else Engine.changed(false) })
        if (!P.bass.on) c.addView(u.note("Работает, когда включён «Бас» (вкладка «Бас»).", 2))
        // замер (Crash amp): от хрипа усилителя на громкости эта защита почти не помогает (всплесков столько же), помогает «Динамика от громкости»
        if (Dev.vol(this).seen && !P.volDyn) c.addView(u.note("Хрип усилителя от громкости (на всём громком, не только на ударах) эта защита не уберёт — для него «Динамика от громкости» выше.", 2)) }
    return c }
private fun MainActivity.volDynBody(c: LinearLayout, v0: Dev.Vol) {
    val chip = v0.chip
    fun stepDb(i: Int, m: Int): Double = if (m <= 0) 0.0 else if (chip) Ak7604.volDb(i, m) else if (i <= 0) -60.0 else (40 * kotlin.math.log10(i.toDouble() / m)).coerceAtLeast(-60.0)
    fun stepOf(db: Double, m: Int): Int = (0..m).minByOrNull { kotlin.math.abs(stepDb(it, m) - db) } ?: 0
    c.addView(u.switch("Динамика от громкости", P.volDyn, "Громче порога, где усилитель магнитолы начинает хрипеть, — потолок звука опускается на столько же, на сколько прибавил громкость: удары в усилитель не растут, звук плотнее, хрипа нет. Тише −24 дБ — плотнее (тихие места не тонут в шуме дороги). Выключено — обычный запас до −3,5 дБ у самого верха.") {
        P.volDyn = it; Engine.changed(); show() })
    if (!P.volDyn) return
    if (!P.lim.on) c.addView(u.note("⚠ Лимитер выключен — потолок держать нечем. Включи его: Динамика → Лимитер.", 2))
    val m = if (v0.max > 0) v0.max else 40
    val st0 = stepOf(P.ampVol, m)
    c.addView(u.slider("Хрип усилителя начинается с громкости", 1.0, m.toDouble(), 1.0, st0.toDouble(), { "${it.toInt()} " + L.t("из") + " $m (" + String.format("%+.0f", stepDb(it.toInt(), m)) + " " + L.t("дБ") + ")" }) { x, fin ->
        P.ampVol = stepDb(x.toInt(), m); if (fin) Engine.changed() else Engine.changed(false) })
    // громкость сейчас не прочитана (после запуска, пульт без данных) — строка пустая (выше уже «ещё не прочитана»), а не «потолок ниже на 9 дБ» от нуля
    fun cutText(v: Dev.Vol): String { if (v.idx < 0) return ""; val cut = VolDyn.cut(v.db, P.ampVol); val dn = VolDyn.dense(v.db)
        return L.t("Сейчас:") + " " + (if (cut > 0.05) L.t("потолок ниже на") + " " + String.format("%.1f", cut) + " " + L.t("дБ") + " — " + L.t("запас под усилитель") else if (dn > 0.05) L.t("плотнее на") + " +" + String.format("%.1f", dn) + " " + L.t("дБ") else L.t("ничего не меняется (середина громкости)")) }
    val nowCut = u.text(cutText(v0), 13, C.text); c.addView(nowCut)
    val pv2 = live; live = { pv2?.invoke(); nowCut.text = cutText(Dev.vol(this)) }
    // «Найти на слух» убрано (сборка 184): тон одной частоты (55 Гц) хрипит не так, как музыка, — порог по нему врал. Порог — ползунком.
    c.addView(u.mut("Порог — деление громкости, с которого на громкой музыке начинает хрипеть. Ставь по своему слуху на любимых треках."))
}
