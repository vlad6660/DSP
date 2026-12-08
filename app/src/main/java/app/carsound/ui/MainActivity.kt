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

class MainActivity : Activity() {
    lateinit var u: Ui
    lateinit var root: LinearLayout
    lateinit var content: FrameLayout
    var page = "site"
    var soundTab = "eq"
    var site: WebView? = null
    var web: WebView? = null
    var webLayer: View? = null
    val h = Handler(Looper.getMainLooper())
    var ticker: Runnable? = null
    var live: (() -> Unit)? = null
    /** Состояние пути звука, с которым нарисована шапка ([pillSig]); "" — на странице нет шапки со значками. */
    var pillsAt = ""
    var fileCb: ValueCallback<Array<Uri>>? = null
    var selCorner = 0
    val P get() = Engine.p

    companion object { const val RQ_PROJ = 11; const val RQ_FILES = 12; const val RQ_WEBFILE = 13; const val RQ_AUTOEQ = 14; const val RQ_ROOM = 15; const val RQ_IMPORT = 16; const val RQ_BK_SAVE = 17; const val RQ_BK_LOAD = 18; const val RQ_IR = 19; const val RQ_DSP_SAVE = 20; const val RQ_DSP_LOAD = 21; const val RQ_TREE = 22; const val SITE = "https://appassets.androidplatform.net/assets/site/index.html" }

    override fun onCreate(b: Bundle?) {
        Remote.onUi = { runOnUiThread { if (!isFinishing) show() } }
        // пульт: подсказка, которую показала магнитола (ответ на команду) — и на телефоне
        Remote.onSay = { t -> runOnUiThread { if (!isFinishing) Tip.show(this, t, true) } }
        super.onCreate(b); registerBack()
        Crash.install(applicationContext); NoCrash.install(this)
        // простой режим — только у новой установки (настроек ещё нет); у кого настройки уже есть — Pro, как было
        getSharedPreferences("ui", 0).let { up -> if (!up.contains("simple")) up.edit().putBoolean("simple", !getSharedPreferences("cs", 0).contains("params_v1")).apply()
            if (up.getBoolean("simple", false)) page = "simple" }
        Engine.init(this); L.init(this); Ui.compute(this); Theme.apply(themeKey(), palKey()); u = Ui(this)
        WebView.setWebContentsDebuggingEnabled(false)
        Engine.onUi = { if (page == "set" || page == "compat") {} ; live?.invoke() }
        Engine.onPower = { if (!isFinishing) runCatching { go() } }
        askPerms()
        (if (Crash.peekSoft(this) != null && !java.io.File(filesDir, "crash.txt").exists()) Crash.takeSoft(this) else null)?.let { rep -> h.postDelayed({ runCatching { AppAlert(this).setTitle(L.t("Была ошибка — приложение не закрылось")).setMessage(L.t("Скопируй отчёт и отправь автору — Instagram в «О программе». По отчёту причину найдут и исправят.") + "\n\n" + rep.take(1500))
            .setPositiveButton(L.t("Копировать")) { _, _ -> runCatching { getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("crash", Crash.short(rep))) }; Tip.show(this, L.t("Скопировано")) }.setNegativeButton(L.t("Закрыть"), null).show() } }, 600) }
        Crash.take(this)?.let { rep -> h.postDelayed({ runCatching { AppAlert(this).setTitle(L.t("Приложение закрылось с ошибкой")).setMessage(L.t("Скопируй отчёт и отправь автору — Instagram в «О программе». По отчёту причину найдут и исправят.") + "\n\n" + rep.take(1500))
            .setPositiveButton(L.t("Копировать")) { _, _ -> runCatching { getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("crash", Crash.short(rep))) }; Tip.show(this, L.t("Скопировано")) }.setNegativeButton(L.t("Закрыть"), null).show() } }, 600) }
        runCatching { rikka.shizuku.Shizuku.addRequestPermissionResultListener(shizukuListener) }
        startEngine()
        build()
        // голова на схеме → задержки той же логикой, что на сайте (если сайт загружен), иначе простой расчёт
        P.onHead = { p -> siteHeadDelays(p.head[0], p.head[1], p.head[2]) }
        // сайт подгружается в фоне — его данные (пресеты каналов, задержки, EQ) приходят сразу, без открытия вкладки
        h.postDelayed({ if (site == null) runCatching { preloadSite() } }, 1500)
        // DSP магнитолы (FYT): только чтение при запуске; кнопка появится, если подключились
        HeadUnit.Fyt.onChange = { if (page == "set" || page == "compat") show() }
        HeadUnit.Fyt.connect(this)
        // свежий сайт с dsp-car.vercel.app — сам, не чаще раза в 6 часов
        SiteSync.check(this) { upd, msg -> if (upd) runOnUiThread { Tip.show(this, L.t(msg)); site?.reload() } }
        // новая версия приложения — раз в сутки спросить сайт (version.json); есть новее и не «не напоминать» — окно с предложением
        AppUpdate.check(this) { inf, _ -> if (inf != null && !AppUpdate.skipped(this, inf)) runOnUiThread { if (!isFinishing) offerUpdate(inf) } }
        // экран пересоздан (вернули из памяти) — ссылку пульта / файл / «в фон» уже обработали при первом запуске
        if (b == null) openData(intent)
    }

    // уже запущено (одна копия): ссылка пульта из QR или аудиофайл «Открыть в DSP» приходят сюда — раньше файл в этом случае не добавлялся
    override fun onNewIntent(i: Intent) { super.onNewIntent(i)
        // ответ установщика Android на обновление (подтвердить, готово, ошибка) — не данные запуска
        if (i.action == AppUpdate.ACTION) { AppUpdate.onStatus(this, i)?.let { Tip.show(this, it, true) }; return }
        setIntent(i); openData(i) }
    /** Данные запуска: ссылка пульта (QR магнитолы) — подключиться; иначе — аудиофайл в плеер; «bg» от сторожа сна — обработку и в фон.
     *  Обработанное помечается: пересоздание экрана (recreate после загрузки копии) не подключает пульт и не добавляет файл ещё раз. */
    private fun openData(i: Intent?) { if (i == null || i.getBooleanExtra("csDone", false)) return
        val d = i.data; val bg = i.getBooleanExtra("bg", false); if (d == null && !bg) return
        i.putExtra("csDone", true)
        if (bg) { startEngine(); h.post { runCatching { moveTaskToBack(true) } } }
        if (d == null) return
        if (pultLink(d)) return
        addFiles(listOf(d)); page = "player"; show() }

    // в фоне (пишешь сообщение) — не тратим процессор на экран и сайт: звуку нужнее
    override fun onPause() { super.onPause(); ticker?.let { h.removeCallbacks(it) }; runCatching { site?.onPause() } }
    override fun onResume() {
        super.onResume()
        runCatching { site?.onResume() }; ticker?.let { h.removeCallbacks(it); h.postDelayed(it, 400) }
        // вернулся из настроек Android (батарея, автозапуск, разрешения) — сразу перерисовать проверки
        if (::content.isInitialized && (page == "compat" || page == "set" || page == "player")) show()
        if (P.enabled) startEngine()
    }

    // окно снова в фокусе (закрыли окно-диалог, шторку, вернулись из другого приложения): на Android 10 и старых прошивках
    // магнитол «во весь экран» после этого слетает — ставим заново
    override fun onWindowFocusChanged(has: Boolean) { super.onWindowFocusChanged(has); if (has && immersed) runCatching { immersive(true, true) } }
    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); Ui.compute(this); u = Ui(this); build() }

    // ---------------- каркас: колонка слева (планшет/магнитола) или панель снизу (телефон) ----------------
    val RAIL = listOf(Triple("site", "🌐", "Сайт"), Triple("sound", "🎚", "Звук"), Triple("player", "▶️", "Плеер"), Triple("web", "🧭", "Браузер"), Triple("set", "⚙️", "Настройки"))

    lateinit var rail: LinearLayout
    /** Навигация тем по макету: ключ страницы (звук — с вкладкой), значок, подпись. */
    val NAV = listOf(Triple("dash", "scene", "Сцена"), Triple("sound:comp", "dyn", "Динамика"), Triple("sound:bass", "bass", "Бас"), Triple("sound:space", "space", "Пространство"), Triple("presets", "q4", "Пресеты"), Triple("player", "play", "Плеер"), Triple("site", "site", "Сайт"), Triple("web", "web", "Браузер"), Triple("set", "set", "Настройки"), Triple("about", "info", "О программе"))
    var firstBuild = true
    // прокрутка страницы сохраняется, когда та же страница перерисовывается (кнопки, переключатели) — вверх кидает только при смене вкладки
    var curScroll: ScrollView? = null; var scrollKey = ""
    /** Держать прокрутку на месте, пока перерисованная страница дорисовывается (схема, ряды кнопок меряются позже);
     *  как только пользователь сам тронул экран — отпускаем. */
    var holdY = 0; var holdUntil = 0L
    /** Палец на экране сейчас; номер касания (каждое новое касание отменяет «удержание прокрутки» после перестройки). */
    var fingerDown = false; var touchSeq = 0; var showWait = false
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> { fingerDown = true; touchSeq++; holdUntil = 0L }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> fingerDown = false }
        val r = super.dispatchTouchEvent(e)
        // перестройку, попросившуюся, пока палец вёл по экрану, делаем сразу после отпускания — не посреди жеста
        if (!fingerDown && showWait) { showWait = false; h.post { show() } }
        return r
    }
    var scnInfo: TextView? = null
    /** Срез низа передних, который убрала кнопка «Вернуть бас» — чтобы его можно было вернуть. */
    var hpfUndo: DoubleArray? = null
    val scnTiles = ArrayList<Pair<TextView, TextView>>()
    /** Обновить цифры задержек на текущей странице без перестройки (сайт досчитал место слушателя позже, чем перерисовалась страница). */
    val delayHooks = ArrayList<() -> Unit>()
    val scnArcs = ArrayList<Skin.Arc>()
    var curPage: View? = null
    // плавающее окно поверх страницы (эквалайзер, тембр): выезжает снизу, закрывается кнопкой, тапом мимо или «назад»
    /** Шапка страницы «Сцена» показана (по умолчанию свёрнута — страница во весь экран). */
    var dashHeadOpen = false
    /** Шторка «Сцены» (кнопки сверху поверх страницы) — «Назад» закрывает её, если открыта. */
    var dashShade: Shade? = null
    var sheet: View? = null; var sheetHold: SafeFrame? = null; var sheetMake: (() -> View)? = null
    /** Перестроить содержимое окна. Только отложенно (следующий проход главного потока): окно перестраивают кнопки и переключатели
     *  внутри него же — если удалить вид прямо во время нажатия, Android потом раскладывает массив детей с дырой (NullPointerException). */
    var sheetPend = false
    var inShow = false; var showAgain = false
    val subSel = HashMap<String, String>()
    /** Сайт на телефоне лёжа: прячем строку состояния и полосу жестов — сайту нужна вся высота (свайп от края возвращает их на время). */
    var immersed = false
    inner class Bridge {
        @JavascriptInterface fun push(json: String) {
            // данные со страницы сайта — в потоке интерфейса, но с подстраховкой: что бы ни прислала страница, приложение не закроется
            runCatching { val j = JSONObject(json); runOnUiThread { NoCrash.act("данные с сайта") { P.applySite(j); Engine.changed() } } }
        }
        @JavascriptInterface fun info(): String = JSONObject().put("app", "DSP").put("ver", "1.0").put("mode", P.mode.name).toString()
        @JavascriptInterface fun lang(): String = L.lang
        @JavascriptInterface fun toast(s: String) { runOnUiThread { Tip.show(this@MainActivity, L.t(s.take(200))) } }
    }

    val SLOPES = listOf(12 to "12 дБ/окт", 24 to "24 дБ/окт", 25 to "24 дБ/окт · стык")
    var eqPending = false
    /** Способ, который сейчас проверяется на вкладке «4 канала» (пусто — проверка не идёт). */
    var quadTry = ""
    var quadCl: Map<String, Out.Claim>? = null
    // =====================================================================================
    //  Главный экран по макету: «Стекло» (плитки и карточки), «Приборы» (круглые приборы вокруг салона), «Студия» (полосы каналов)
    // =====================================================================================
    val chFull = arrayOf("Перед левый", "Перед правый", "Зад левый", "Зад правый"); val chShort = arrayOf("ПЛ", "ПП", "ЗЛ", "ЗП"); val chMid = arrayOf("Перед Л", "Перед П", "Зад Л", "Зад П")
    /** Канал, чей эквалайзер сейчас на главном экране (−1 — общий). Выбирается тапом по динамику на схеме или чипом. */
    var dashCh = -1
    // ---------------- окно канала: вкладки «Уровень и задержка / Эквалайзер / Фильтры / Компрессор / Лимитер» ----------------
    var chTab = "main"
    /** Серые ручки не меняют настройку молча, а предлагают включить то, без чего они не работают. */
    // ---------------- AutoEQ: поиск по встроенной базе и в интернете ----------------
    var aeqQ = ""; var aeqT: Char? = null
    var offerOpen = false
    var presetPick = ""
    /** Вкладка «Пресеты»: полные пресеты на всю систему с предпросмотром — что изменится (кривая + список) до нажатия «Применить». */
    // ---------------- Простой режим ----------------
    // Тот же движок и те же настройки, что в Pro: ручки здесь меняют те же флаги (Loudness, бас-буст, кривую EQ, компрессор/лимитер
    // из каталога), а кто исполняет — чип или приложение — решается ровно так же, как в Pro. Второго звукового тракта нет.
    val simple get() = uiPrefs().getBoolean("simple", false)
    val SNAV = listOf(Triple("simple", "eq", "Звук"), Triple("player", "play", "Плеер"), Triple("site", "site", "Сайт"), Triple("web", "web", "Браузер"), Triple("set", "set", "Настройки"))
    val SRAIL = listOf(Triple("simple", "🎚", "Звук"), Triple("site", "🌐", "Сайт"), Triple("player", "▶️", "Плеер"), Triple("web", "🧭", "Браузер"), Triple("set", "⚙️", "Настройки"))
    val OCT = doubleArrayOf(31.5, 63.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0)

    var hpSel = 0



    // ---------------- подгонка под слух ----------------
    val HEAR_F = doubleArrayOf(250.0, 500.0, 1000.0, 2000.0, 3000.0, 4000.0, 6000.0, 8000.0)
    var hearEar = 0; var hearStep = -1; val hearThr = Array(2) { DoubleArray(8) { -50.0 } }
    var roomMsg = ""
    var irMsg = ""
    /** «Сгладить наложение»: что поменялось (показывается над кнопкой, пока подъёмы низа не трогали) и итог после. */
    var stackDone = ""; var stackAfter = 0.0
    /** Менеджер файлов: выбранные (полные пути) и фильтр (all / ir / ddc / preset). */
    val fileSel = HashSet<String>(); var fileFilter = "all"
    var roomAll = ""
    /** Подстройка матрицы под магнитолу по слуху: крутишь баланс и фазу, пока шум не пойдёт только из выбранного угла. */
    var calCorner = 2
    // ---------------- 3. Плеер ----------------
    var filter = ""
    // список плеера пересоздаётся при каждой перерисовке страницы (статус, кнопки, окончание прокрутки пальцем) —
    // запоминаем, где он стоял, и ставим туда же, иначе после прокрутки список прыгает в самый верх
    var plFirst = 0; var plTop = 0; var plList: ListView? = null; var plFling = false
    override fun onRequestPermissionsResult(rq: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(rq, perms, res)
        if (perms.indices.any { perms[it] == Library.perm() && res.getOrNull(it) == PackageManager.PERMISSION_GRANTED }) scanLibrary(true)
    }

    var headSeq = 0
    /** О приложении: версии, автор, донат (данные — с сайта, тот же номер и ссылка), обновление сайта, политика. */
    var cardShown = false
    // ---------- обучение DSP любой магнитолы ----------
    var learnBusy = ""
    val KNOB_NAMES = listOf("Задержка ПЛ", "Задержка ПП", "Задержка ЗЛ", "Задержка ЗП", "Фейдер", "Баланс", "Громкость канала ПЛ", "Громкость канала ПП", "Громкость канала ЗЛ", "Громкость канала ЗП", "Фаза ПЛ", "Фаза ПП", "Фаза ЗЛ", "Фаза ЗП", "ФВЧ ПЛ", "ФВЧ ПП", "ФВЧ ЗЛ", "ФВЧ ЗП", "ФНЧ ПЛ", "ФНЧ ПП", "ФНЧ ЗЛ", "ФНЧ ЗП", "ФВЧ перед (пара)", "ФНЧ перед (пара)", "ФВЧ тыл (пара)", "ФНЧ тыл (пара)", "Бас-буст (сила)", "Loudness", "Реверберация магнитолы", "Эхо магнитолы", "Звуковое поле магнитолы", "Эквалайзер — полоса…", "Бас", "Сабвуфер", "Тонкомпенсация", "Эквалайзер", "Фаза", "Другое")
    val shizukuListener = rikka.shizuku.Shizuku.OnRequestPermissionResultListener { _, res ->
        if (res == PackageManager.PERMISSION_GRANTED) runOnUiThread { shizukuFlow() } else runOnUiThread { Tip.show(this, L.t("Shizuku: разрешение не дано")) }
    }

    /** Файл, выбранный пользователем, — не больше [max] байт. Раньше читался целиком: случайно выбранное видео на гигабайты
     *  забивало память (OutOfMemoryError мог задеть и звуковой поток). Больше — null (или первые [max] байт, если [cut]). */
    fun readUri(uri: Uri, max: Int, cut: Boolean = false): ByteArray? = runCatching {
        contentResolver.openInputStream(uri)?.use { ins -> val bo = java.io.ByteArrayOutputStream(); val b = ByteArray(65536); var t = 0
            while (true) { val n = ins.read(b, 0, minOf(b.size, max + 1 - t)); if (n <= 0) break; bo.write(b, 0, n); t += n; if (t > max) break }
            if (t > max) { if (cut) bo.toByteArray().copyOf(max) else null } else bo.toByteArray() } }.getOrNull()
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(rq: Int, rc: Int, data: Intent?) {
        super.onActivityResult(rq, rc, data)
        when (rq) {
            RQ_PROJ -> if (rc == RESULT_OK && data != null) {
                startForegroundService(Intent(this, EngineService::class.java).putExtra("projCode", rc).putExtra("projData", data))
                h.postDelayed({ show() }, 800)
            } else { Tip.show(this, L.t("Без разрешения матрица работает только во встроенном плеере"), true) }
            RQ_FILES -> if (rc == RESULT_OK && data != null) {
                val l = ArrayList<Uri>(); data.clipData?.let { cd -> for (i in 0 until cd.itemCount) l.add(cd.getItemAt(i).uri) } ?: data.data?.let { l.add(it) }
                addFiles(l); show()
            }
            RQ_TREE -> if (rc == RESULT_OK) data?.data?.let { addTree(it) }
            RQ_WEBFILE -> { fileCb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(rc, data)); fileCb = null }
            RQ_BK_SAVE -> if (rc == RESULT_OK) data?.data?.let { uri -> runCatching { contentResolver.openOutputStream(uri, "wt")?.use { it.write(Backup.export(this).toByteArray()) }; Tip.show(this, L.t("Настройки сохранены в файл")) }.onFailure { Tip.show(this, L.t("Не удалось сохранить:") + " " + it.message, true) } }
            RQ_DSP_SAVE -> if (rc == RESULT_OK) data?.data?.let { uri -> runCatching { val v = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrDefault("?") ?: "?"
                    contentResolver.openOutputStream(uri, "wt")?.use { it.write(DspLearn.profileJson(this, v).toByteArray()) }; Tip.show(this, L.t("Профиль DSP сохранён в файл")) }.onFailure { Tip.show(this, L.t("Не удалось сохранить:") + " " + it.message, true) } }
            RQ_DSP_LOAD -> if (rc == RESULT_OK) data?.data?.let { uri -> dspProfileAsk(readUri(uri, 4_000_000)?.let { String(it) } ?: "") }
            RQ_BK_LOAD -> if (rc == RESULT_OK) data?.data?.let { uri ->
                val txt = readUri(uri, 48_000_000)?.let { String(it) } ?: ""
                val bad = Backup.check(txt)
                if (bad != null) Tip.show(this, bad, true)
                else AppAlert(this).setTitle(L.t("Загрузить настройки?")).setMessage(L.t("Все текущие настройки заменятся настройками из файла."))
                    .setPositiveButton(L.t("Загрузить")) { _, _ -> runCatching { Backup.import(this, txt); Engine.changed(); Engine.route(); Tip.show(this, L.t("Настройки загружены")); recreate() }.onFailure { Tip.show(this, L.t("Не удалось:") + " " + it.message, true) } }
                    .setNegativeButton(L.t("Отмена"), null).show() }
            RQ_IMPORT -> if (rc == RESULT_OK && data != null) {
                val l = ArrayList<Uri>(); data.clipData?.let { cd -> for (i in 0 until cd.itemCount) l.add(cd.getItemAt(i).uri) } ?: data.data?.let { l.add(it) }
                val res = ArrayList<String>()
                for (uri in l) runCatching { val nm = fileName(uri); val b = readUri(uri, 64_000_000) ?: return@runCatching; res.add(Import.add(this, nm, b, P)) }.onFailure { res.add(L.t("ошибка:") + " " + it.message) }
                Engine.changed(); AppAlert(this).setTitle(L.t("Загрузка файлов")).setMessage(res.joinToString("\n")).setPositiveButton("OK", null).show(); show() }
            RQ_ROOM -> if (rc == RESULT_OK && data != null) {
                val l = ArrayList<Uri>(); data.clipData?.let { cd -> for (i in 0 until cd.itemCount) l.add(cd.getItemAt(i).uri) } ?: data.data?.let { l.add(it) }
                var last = ""; var bad = 0
                for (uri in l) runCatching { val nm = fileName(uri); val b = readUri(uri, 80_000_000) ?: run { bad++; return@runCatching }
                    if (b.size > 80_000_000) { bad++; return@runCatching }
                    if (RoomLib.readWav(b) == null && !RoomLib.isAudio(nm)) { bad++; return@runCatching }
                    last = RoomLib.importFile(this, nm, b) }.onFailure { bad++ }
                if (last.isNotEmpty()) { P.space.room = last; P.space.revOn = true; P.space.revPre = ""; Engine.changed() }
                roomMsg = (if (last.isNotEmpty()) L.t("Добавлено:") + " " + (l.size - bad) else "") + (if (bad > 0) " · " + L.t("не подошло:") + " $bad" else ""); show() }
            RQ_IR -> if (rc == RESULT_OK && data != null) {
                val l = ArrayList<Uri>(); data.clipData?.let { cd -> for (i in 0 until cd.itemCount) l.add(cd.getItemAt(i).uri) } ?: data.data?.let { l.add(it) }
                var last = ""; var bad = 0
                for (uri in l) runCatching { val nm = fileName(uri); val b = readUri(uri, 80_000_000) ?: run { bad++; return@runCatching }
                    if (b.size > 80_000_000 || (RoomLib.readWav(b) == null && !RoomLib.isAudio(nm))) { bad++; return@runCatching }
                    last = RoomLib.importFile(this, nm, b) }.onFailure { bad++ }
                if (last.isNotEmpty()) { P.ir.key = last; P.ir.on = true; Engine.changed() }
                irMsg = (if (last.isNotEmpty()) L.t("Добавлено:") + " " + (l.size - bad) else "") + (if (bad > 0) " · " + L.t("не подошло:") + " $bad" else ""); show() }
            RQ_AUTOEQ -> if (rc == RESULT_OK) data?.data?.let { uri ->
                val txt = readUri(uri, 200_000, cut = true)?.toString(Charsets.UTF_8) ?: ""
                val c = AutoEq.parse(txt)
                if (c == null) Tip.show(this, L.t("Это не файл AutoEQ: нужен GraphicEQ.txt или ParametricEQ.txt с autoeq.app"), true)
                else { c.copyInto(P.hpEq); P.hpEqF = AutoEq.parametric(txt)?.let { "${it.first}|${AutoEq.pack(it.second)}" } ?: ""; P.hpEqName = (runCatching { contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { q -> if (q.moveToFirst()) q.getString(0) else null } }.getOrNull() ?: "AutoEQ").substringBeforeLast('.')
                    Engine.changed(); Tip.show(this, L.t("Коррекция наушников загружена:") + " " + P.hpEqName); show() } }
        }
    }

    // Android 13+ (и обязательно с целевой версией 16+): «Назад» приходит через OnBackInvokedCallback, onBackPressed не вызывается
    var backCb: Any? = null
    @Deprecated("старые Android (до 13)") override fun onBackPressed() { if (!handleBack()) @Suppress("DEPRECATION") super.onBackPressed() }

    override fun onDestroy() {
        if (isFinishing && HeadUnit.Fyt.active) HeadUnit.Fyt.use(false)   // закрыли приложение — DSP магнитолы к заводским
        ticker?.let { h.removeCallbacks(it) }; runCatching { rikka.shizuku.Shizuku.removeRequestPermissionResultListener(shizukuListener) }
        // служба звука живёт дальше (часами в фоне) — ни одна долгоживущая ссылка не должна держать закрытый экран:
        // раньше пульт, плеер, голова сцены, DSP магнитолы и сетка безопасности держали его вместе с сайтом (WebView, десятки МБ).
        // Новый экран мог уже открыться (singleTask) — тогда его колбэки не трогаем
        h.removeCallbacksAndMessages(null)
        if (NoCrash.act === this || NoCrash.act == null) { Engine.onUi = null; Engine.onPower = null; Remote.onUi = null; Remote.onSay = null; HeadUnit.Fyt.onChange = null; Engine.player?.onChange = null; P.onHead = null; NoCrash.act = null }
        runCatching { site?.let { (it.parent as? ViewGroup)?.removeView(it); it.destroy() } }; site = null
        runCatching { web?.let { (it.parent as? ViewGroup)?.removeView(it); it.destroy() } }; web = null
        super.onDestroy() }
    val init_content get() = ::content.isInitialized
}

/** Страница всегда «видима»: видео и музыка в браузере не встают на паузу при переключении вкладок и в фоне. */
const val KEEP_PLAYING_JS = """(function(){try{Object.defineProperty(document,'visibilityState',{get:function(){return 'visible'},configurable:true});Object.defineProperty(document,'hidden',{get:function(){return false},configurable:true});Object.defineProperty(document,'webkitVisibilityState',{get:function(){return 'visible'},configurable:true});
['visibilitychange','webkitvisibilitychange','pagehide','blur'].forEach(function(e){window.addEventListener(e,function(ev){ev.stopImmediatePropagation()},true);document.addEventListener(e,function(ev){ev.stopImmediatePropagation()},true)})}catch(e){}})();"""

/** Мост: сайт сам отдаёт приложению свои настройки (EQ, Precise Volume, компрессор, лимитер, задержки, фильтры, шкалу магнитолы). */
const val BRIDGE_JS = """(function(){if(window.__csb)return;window.__csb=1;window.__csbLast='';
window.__csHead=function(x,y,z){try{var M=window.MYF;if(!M||!M.m||!window.__T200)return null;var m=M.m,e=m.listener,lm=m.lmode,r;try{m.listener=Object.assign({},e||{},{x:x,y:y,z:z,preset:'custom'});m.lmode=null;r=window.__T200.computeAll()}finally{m.listener=e;m.lmode=lm}var d={};for(var k in r.out)d[k]=r.out[k].ms;return JSON.stringify(d)}catch(err){return null}};
window.__csCalc=function(x,y,z,mv){try{var M=window.MYF;if(!M||!M.m||!window.__T200)return null;var m=M.m,e=m.listener,lm=m.lmode,sv=[],r;try{(mv||[]).forEach(function(q){var s=(m.speakers||[]).filter(function(t){return t.id===q.id})[0];if(s){sv.push([s,s.x,s.z]);s.x=q.x;s.z=q.z}});m.listener=Object.assign({},e||{},{x:x,y:y,z:z,preset:'custom'});m.lmode=null;r=window.__T200.computeAll()}finally{m.listener=e;m.lmode=lm;sv.forEach(function(a){a[0].x=a[1];a[0].z=a[2]})}var d={};for(var k in r.out)d[k]=r.out[k].ms;return JSON.stringify(d)}catch(err){return null}};
function st(){try{var M=window.MYF;if(!M||!M.m)return null;var p=M.me()||{},o={};
var d={};try{var r=window.__T200&&window.__T200.computeAll&&window.__T200.computeAll();if(r&&r.out)for(var k in r.out)d[k]=r.out[k].ms}catch(e){}
o.eq={f:M.ce(),g:p.g?Array.prototype.slice.call(p.g):[],bg:p.bg||0,name:p.name||''};try{var F=window.__T200&&window.__T200.fn;if(F&&F.huDb){o.eq.hu=[20,25,31.5,40,50,63,80,100,125,160,200,250,315,400,500,630,800,1000,1250,1600,2000,2500,3150,4000,5000,6300,8000,10000,12500,16000,20000].map(function(f){return +F.huDb(f).toFixed(2)})}}catch(e){}try{o.styles=M.styles().map(function(x){return{k:x.k,name:x.name,g:x.g,comp:x.comp}});o.style=M.m.eq.preset||''}catch(e){}o.comp=p.comp||null;o.lim=p.lim||null;
o.pv=(M.m.eq&&M.m.eq.pv)||[];o.pvName=(M.m.eq&&M.m.eq.pvName)||'';o.delays=d;o.trim=M.m.trim||{};o.flt=M.m.flt||{};o.my=M.m.my||{};o.spk=(M.m.speakers||[]).filter(function(s){return s.use!==false}).map(function(s){return{ch:s.ch,type:s.type,size:s.size,x:s.x,y:s.y,z:s.z,id:s.id,coax:!!s.coax}});o.lis=M.m.listener||null;o.temp=M.m.temp;o.dims=M.m.car&&M.m.car.id!=='ford'?{L:M.m.car.L,W:M.m.car.W}:{L:4.278,W:1.795};o.car=M.m.car&&(M.m.car.name||M.m.car.id)||'';try{if(window.CSCH){o.chp=CSCH.get();o.chpList=CSCH.presets()}}catch(e){}return o}catch(e){return null}}
var lastM='';setInterval(function(){try{var M=window.MYF;if(!M||!M.m)return;var sm=JSON.stringify(M.m);if(sm===lastM&&window.__csbLast)return;lastM=sm;var s=st();if(!s)return;var j=JSON.stringify(s);if(j!==window.__csbLast){window.__csbLast=j;CarSoundApp.push(j)}}catch(e){}},1500)})();"""
