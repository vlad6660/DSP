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

// Система: выбор режима, Shizuku, захват экрана, совместимость с прошивкой, автозапуск, «Назад».
// Функции экрана — расширения MainActivity (состояние экрана — в MainActivity.kt).

    fun MainActivity.selectMode(md: Mode, user: Boolean = true) {
        // пульт: режим магнитолы меняет она сама (там Shizuku, перехват, root) — как выбор на её экране
        if (Remote.isClient()) { Remote.cmd(this, "mode", md.name); return }
        HuCtl.mode(this, md, user, this)
    }

    fun MainActivity.shizukuFlow() {
        // пульт: Shizuku — на магнитоле; там же и разрешение (экран магнитолы покажет запрос)
        if (Remote.isClient()) { Remote.cmd(this, "shz")
            Tip.show(this, L.t(when { Dev.shellOk() -> "Включаю на магнитоле…"; !Dev.shzInstalled() -> "На магнитоле нет Shizuku: подключи там встроенный ADB («Настройки» → «Подключение») — ставить ничего не нужно."
                !Dev.shzRunning() -> "Shizuku на магнитоле не запущен: открой его там и нажми «Запустить» — или подключи там встроенный ADB."
                !Dev.shzGranted() -> "Разреши приложению DSP пользоваться Shizuku — на экране магнитолы."
                else -> "Включаю на магнитоле…" }), true); return }
        when {
            // встроенный ADB подключён — Shizuku не нужен: те же права оболочки
            !ShizukuBridge.granted() && AdbLocal.ready() -> { if (P.mode == Mode.SHIZUKU && !P.sceneOn) { P.sceneOn = true; Engine.changed() }
                ShizukuBridge.grantAsync { r -> Tip.show(this, L.t(r), true); Engine.route(); show() } }
            // Shizuku не установлен — свой встроенный ADB (ставить ничего не нужно); Shizuku из Google Play — по кнопке в той же карточке
            !ShizukuBridge.installed() -> { Tip.show(this, L.t("Shizuku не установлен — подключи встроенный ADB (ставить ничего не нужно)"), true); openSheet(L.t("Встроенный ADB")) { adbCard() } }
            !ShizukuBridge.running() -> { Tip.show(this, L.t("Открой Shizuku и нажми «Запустить» (через отладку по Wi‑Fi), потом вернись сюда"), true)
                runCatching { packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")?.let { startActivity(it) } } }
            !ShizukuBridge.granted() -> ShizukuBridge.request()
            else -> { if (P.mode == Mode.SHIZUKU && !P.sceneOn) { P.sceneOn = true; Engine.changed() }
                ShizukuBridge.grantAsync { r -> Tip.show(this, L.t(r), true); Engine.route(); show() } }
        }
        show()
    }

    fun MainActivity.askProjection() {
        if (Remote.isClient()) { Remote.cmd(this, "proj"); Tip.show(this, L.t("Перехват звука: разреши его на экране магнитолы (открой там приложение)."), true); return }
        val mpm = getSystemService(MediaProjectionManager::class.java)
        runCatching { startActivityForResult(mpm.createScreenCaptureIntent(), RQ_PROJ) }.onFailure { Tip.show(this, L.t("Перехват звука недоступен: ${it.message}"), true) }
    }

    fun MainActivity.musicApps(): List<Pair<String, String>> = Dev.musicApps(this, P)

    // ---------------- Проверка совместимости ----------------
    fun MainActivity.compatPage(): View {
        val col = u.col(0, 10); col.setPadding(u.dp(14), u.dp(12), u.dp(14), u.dp(20))
        val rom = romName()
        val hd = u.card(); hd.addView(u.text("📱 ${Build.MANUFACTURER} ${Build.MODEL} · $rom · Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})", 16, C.text, true))
        hd.addView(u.mut("Шаги ниже — под эту прошивку. Каждая строка проверяется сама.")); col.addView(hd)
        // железо магнитолы: платформа, звуковой чип, DSP
        val hw = u.card(); hw.addView(u.text("🔧 Железо магнитолы", 15, C.text, true))
        val rep = Probe.report(HeadUnit, this)
        hw.addView(u.text(rep, 11.5, C.mut).apply { typeface = android.graphics.Typeface.MONOSPACE; setTextIsSelectable(true) })
        val hr = u.row(8)
        hr.addView(u.btn("📋 Скопировать отчёт") { getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("DSP", rep)); Tip.show(this, L.t("Отчёт скопирован — отправь автору (Instagram в «О программе»)")) })
        hr.addView(u.btn("🔄 Проверить снова") { HeadUnit.Fyt.disconnect(this); HeadUnit.Fyt.connect(this); h.postDelayed({ if (page == "compat") show() }, 3000); show() })
        hw.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(hr) })
        col.addView(hw)
        // приложения, которые сейчас без матрицы (временно — снова пробуем сами через минуту), и ручной сброс
        Engine.blocked.takeIf { it.isNotEmpty() }?.let { bl -> val bc = u.card(); bc.addView(u.text("🧩 Без матрицы сейчас", 15, C.text, true))
            bc.addView(u.mut(bl.joinToString { it.substringAfterLast('.') } + " — " + L.t("играют с EQ, без матрицы. Через минуту приложение пробует снова само.")))
            bc.addView(u.btn("⟲ Сбросить блоки матрицы") { Engine.resetBlocks(); h.postDelayed({ if (page == "compat") show() }, 500) }); col.addView(bc) }
        fun item(ok: Int, title: String, sub: String, action: (() -> Unit)?) {
            val n = u.note("${if (ok == 1) "✔" else if (ok == 2) "⚠" else "✖"}  $title" + (if (sub.isNotEmpty()) "\n$sub" else ""), ok)
            if (action != null && ok != 1) { val r = u.row(8, false); r.addView(n, u.lp(0, -2, 1f)); r.addView(u.btn("Открыть") { action() }); col.addView(r) } else col.addView(n)
        }
        val notif = Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        item(if (notif) 1 else 3, "Уведомления", "нужны, чтобы Android не останавливал обработку") { askPerms() }
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        item(if (mic) 1 else 3, "Запись звука", "для перехвата (матрица) и замеров микрофоном на сайте") { askPerms() }
        val pw = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        item(if (pw) 1 else 3, "Батарея: без ограничений", if (rom.contains("HyperOS") || rom.contains("MIUI")) "HyperOS: «Контроль активности» → «Нет ограничений», иначе обработку выгрузит через ~10 мин" else "иначе система может остановить обработку в фоне") {
            runCatching { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) }
        }
        autostartIntent()?.let { itn ->
            if (P.autostartDone) item(1, "Автозапуск ($rom)", "отмечено тобой", null)
            else { item(2, "Автозапуск ($rom)", "включи «Автозапуск» для DSP. Android не даёт приложению проверить эту галку — после включения нажми «Сделал»") { runCatching { startActivity(itn) }.onFailure { appDetails() } }
                col.addView(u.btn("✔ Сделал — автозапуск включён") { P.autostartDone = true; Engine.changed(); show() }) }
        }
        if (rom.contains("HyperOS") || rom.contains("MIUI")) {
            if (P.pinnedDone) item(1, "Закреплено в недавних", "", null)
            else { item(2, "Закрепи DSP в недавних (🔒)", "открой список недавних, зажми карточку DSP → замок. HyperOS не будет его закрывать", null)
                col.addView(u.btn("✔ Сделал — закрепил") { P.pinnedDone = true; Engine.changed(); show() }) }
        }
        val glob = Dev.hasGlobal()
        if (Dev.loop) item(1, "Свой движок: весь звук", if (Dev.bits() == 16) "Петля submix: 48 кГц, 16 бит (качество CD) — основная петля на этой магнитоле не завелась. EQ, компрессор, лимитер и матрица — свои, для всех приложений (и Spotify)." else "Петля 48 кГц, 32 бит float — без потерь на округлении. EQ, компрессор, лимитер и матрица — свои, для всех приложений (и Spotify). Эффекты Android выключены.", null)
        else if (!P.androidFx) item(2, "Эффекты Android выключены", "свой движок обрабатывает только встроенный плеер; весь звук — режим «Весь звук через Shizuku/ADB/root»", null)
        else item(if (glob) 1 else 2, "EQ Android для приложений", if (glob) "общий выход работает" else "цепляется к каждому плееру отдельно (общий выход: Настройки → Движок)", null)
        val ses = Engine.broadcastSessions.size + Engine.dumpSessions.size
        val am = getSystemService(AudioManager::class.java); val playing = runCatching { am.activePlaybackConfigurations.size }.getOrDefault(0)
        val music = am.isMusicActive
        item(if (ses > 0 || (glob && music)) 1 else 2, "Плееры: ${if (ses > 0) "вижу $ses" else if (music) "музыка играет" else "тишина"}",
            when { ses > 0 -> Engine.broadcastSessions.values.plus(Engine.dumpSessions.values.map { it.pkg }).distinct().joinToString() + (if (glob) " · EQ работает через общий выход" else "")
                   music && glob -> "звук идёт ($playing пот.) — EQ работает через общий выход; имя плеера видно с разрешением DUMP"
                   music -> "звук идёт ($playing пот.), но плеер о себе не сообщил — выдай DUMP, чтобы цепляться принудительно"
                   else -> "включи музыку в Spotify — строка обновится сама" }, null)
        val dump = Sessions.hasDump(this)
        item(if (dump) 1 else 2, "DUMP: принудительно цеплять любые приложения", if (dump) "есть" else "adb shell pm grant $packageName android.permission.DUMP", null)
        val (shz, shk) = Dev.shzState()
        item(if (shk == 1) 1 else 2, (if (Dev.shellOk()) Dev.shellName() else "Shizuku / ADB") + ": $shz", if (shk == 1) "права оболочки есть: DUMP, перехват без запроса, режим «Весь звук» (и Spotify)" else "не обязателен, но даёт «Весь звук через Shizuku/ADB» — Spotify и любые приложения в матрице, без root") { shizukuFlow() }
        val rootSt = Dev.root
        item(if (rootSt == true) 1 else 2, "Root", if (rootSt == null) "не проверял — выбери режим «Root» в настройках" else if (rootSt) "есть: права выдаются автоматически" else "нет (не обязателен)", null)
        item(if (Dev.proj) 1 else 2, "Перехват звука (для матрицы)", if (Dev.proj) "разрешён" else "разрешение спрашивается при включении матрицы; на Android 14+ — после каждого перезапуска") { askProjection() }
        val bt = outName(); item(if (bt.startsWith("Bluetooth")) 1 else 2, "Выход: $bt", if (bt.startsWith("Bluetooth")) "" else "подключись к магнитоле по Bluetooth или AUX", null)
        val sum = u.card(); sum.addView(u.h("Что работает на этом устройстве"))
        sum.addView(u.kv("EQ · компрессор · лимитер", if (Dev.loop) "свой движок — весь звук" else if (P.androidFx) "Android — приложения, свой — плеер" else "свой — встроенный плеер", C.grn))
        sum.addView(u.kv("Матрица 4 угла с задержками", if (Dev.proj) "да (для разрешающих перехват)" else "после разрешения", if (Dev.proj) C.grn else C.yel))
        sum.addView(u.kv("  • Spotify в матрице", "нет — Spotify запрещает перехват (играет с EQ)", C.yel))
        sum.addView(u.kv("Встроенный плеер", "всё, включая матрицу", C.grn))
        sum.addView(u.kv("Root", if (rootSt == true) "да" else "нет", if (rootSt == true) C.grn else C.mut))
        col.addView(sum)
        col.addView(u.btn("◀ Назад в настройки") { go("set") })
        val sig = compatSig()
        live = { if (compatSig() != sig) show() }      // что-то поменялось (батарея, музыка, разрешения) — обновить сразу
        return page("Проверка совместимости", col)
    }

    /** Что видно на «Настройках»: поменялось — перерисовать сразу (выдал права, подключил Shizuku, получил разрешение). */
    fun MainActivity.setSig() = listOf(Sessions.hasDump(this), ShizukuBridge.state().first, ShizukuBridge.lastGrant, Engine.projection != null, Root.known, P.mode, SessionFx.hasGlobal()).joinToString("|")

    fun MainActivity.compatSig(): String {
        val am = getSystemService(AudioManager::class.java)
        return listOf(getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName), am.isMusicActive, Engine.broadcastSessions.size, Engine.dumpSessions.size,
            Sessions.hasDump(this), Engine.projection != null, SessionFx.hasGlobal(), outName(), checkSelfPermission(Manifest.permission.RECORD_AUDIO),
            if (Build.VERSION.SDK_INT >= 33) checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) else 0, Root.known).joinToString("|")
    }

    fun MainActivity.romName(): String {
        fun prop(k: String) = runCatching { Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, k) as String }.getOrDefault("")
        val hyper = prop("ro.mi.os.version.name"); if (hyper.isNotEmpty()) return "HyperOS $hyper"
        val miui = prop("ro.miui.ui.version.name"); if (miui.isNotEmpty()) return "MIUI $miui"
        val oneui = prop("ro.build.version.oneui"); if (oneui.isNotEmpty()) return "One UI ${oneui.toIntOrNull()?.let { "${it / 10000}.${(it / 100) % 100}" } ?: oneui}"
        val color = prop("ro.build.version.opporom"); if (color.isNotEmpty()) return "ColorOS $color"
        val emui = prop("ro.build.version.emui"); if (emui.isNotEmpty()) return emui
        return Build.DISPLAY.take(30)
    }

    fun MainActivity.autostartIntent(): Intent? {
        val m = Build.MANUFACTURER.lowercase()
        val cn = when {
            m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") -> ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
            m.contains("huawei") || m.contains("honor") -> ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")
            m.contains("oppo") || m.contains("realme") || m.contains("oneplus") -> ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")
            m.contains("vivo") -> ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")
            m.contains("samsung") -> ComponentName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity")
            else -> null
        } ?: return null
        val i = Intent().setComponent(cn)
        return if (packageManager.resolveActivity(i, 0) != null) i else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
    }
    fun MainActivity.appDetails() = runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }

    /** «Назад»: закрыть окно, шаг назад по сайту/браузеру, из проверки совместимости — в настройки. true — обработали сами. */
    fun MainActivity.handleBack(): Boolean {
        if (sheet != null) { closeSheet(); return true }
        dashShade?.let { sh -> if (page == "dash" && sh.open && sh.isAttachedToWindow) { sh.settle(false); return true } }
        val w = if (page == "site") site else if (page == "web") web else null
        if (w != null && w.canGoBack()) { w.goBack(); return true }
        if (page == "compat") { go("set"); return true }
        if (page == "player" && PlUi.tab == "folders" && PlUi.folder != null) { PlUi.folder = null; show(); return true }
        On.shadeRef?.let { sh -> if (page == "player" && PlUi.tab == "online" && sh.open && sh.isAttachedToWindow) { sh.settle(false); return true } }
        if (page == "player" && PlUi.tab == "online" && onlineBack()) return true
        return false
    }
    fun MainActivity.registerBack() { if (android.os.Build.VERSION.SDK_INT < 33 || backCb != null) return
        val cb = android.window.OnBackInvokedCallback { if (!handleBack()) moveTaskToBack(true) }
        runCatching { onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb); backCb = cb } }
