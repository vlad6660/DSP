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

// Страница «Настройки»: петля захвата и все разделы.
// Функции экрана — расширения MainActivity (состояние экрана — в MainActivity.kt).

    /** Управление петлёй захвата (Shizuku/root): куда отдавать звук, повторная попытка, аварийный возврат обычного звука. */
    fun MainActivity.loopCard(): View? {
        if (!P.loopy()) return null
        val c = u.card(); c.addView(u.h("Петля захвата"))
        val lo = u.row(6); lo.addView(u.mut("Выход петли:"))
        // пульт: петля — на магнитоле, перезапускается там (раньше телефон перезапускал свою, а у магнитолы выход не менялся)
        fun loopOut(v: String) { P.loopOut = v; Engine.changed(); if (Remote.isClient()) Remote.cmd(this, "loopRestart") else { ShizukuBridge.stopLoop(); Engine.route() }; show() }
        lo.addView(u.chip("Медиа (обычный)", P.loopOut == "media") { loopOut("media") })
        lo.addView(u.chip("Обход (поток будильника)", P.loopOut == "alarm") { loopOut("alarm") })
        c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(lo) })
        c.addView(u.mut("Если «вход» есть, а звука не слышно — переключи на «Обход»: громкость тогда регулируется ползунком будильника."))
        if (Dev.submixBad || Dev.loopBad) {
            c.addView(u.note((if (Dev.loopBad) "Петля на этом устройстве не дала звука. " else "") + (if (Dev.submixBad) "submix на этом устройстве не дал звука. " else ""), 2))
            c.addView(u.btn("↻ Попробовать снова") { if (Remote.isClient()) { Remote.cmd(this, "loopRetry"); return@btn }; P.submixBad = false; P.loopBad = false; ShizukuBridge.hold = false; Engine.changed(); ShizukuBridge.stopLoop(); Engine.route(); show() })
        }
        c.addView(u.btn("⏹ Вернуть обычный звук (выключить петлю)") { if (Remote.isClient()) { Remote.cmd(this, "loopOff"); return@btn }; ShizukuBridge.stopLoop(); P.mode = Mode.STEREO; Engine.changed(); Engine.route(); show() })
        return c
    }

    /** Открыть проверку/настройку 4 каналов (Настройки → «4 канала»). */
    fun MainActivity.openQuad() { if (!Skin.modern) { page = "sound"; soundTab = "quad"; fillRail(); show(); return }; page = "set"; subSel["set"] = "4 канала"; fillRail(); show() }
    fun MainActivity.setPage(): View {
        val col = u.col(0, 12); col.setPadding(u.dp(14), u.dp(12), u.dp(14), u.dp(20))
        // управление DSP магнитолы отключено: оно меняло настройки самой магнитолы, а после удаления приложения вернуть их было некому
        col.addView(viewCard())
        // подходит ли это устройство для 4 настоящих каналов — одной строкой, с переходом к проверке
        // (в наушниках машинных разделов нет: 4 канала, DSP магнитолы, прямое управление, обучение регуляторам)
        if (!P.hp()) run {
            val (txt, kind) = (if (Remote.isClient()) Dev.quadVerdict() else null) ?: quadVerdict(); val q = u.card(); q.addView(u.h("4 настоящих канала (как DSP)"))
            q.addView(u.note(txt, kind)); col.addView(q)
            // «4 канала» — теперь здесь, в Настройках (раздел «4 канала»), а не отдельной вкладкой меню
            if (Skin.modern) { val qt = quadTab(); while (qt.childCount > 0) { val v = qt.getChildAt(0); qt.removeViewAt(0); col.addView(v) } }
            else q.addView(u.btn("Открыть проверку 4 каналов", kind != 1) { page = "sound"; soundTab = "quad"; show() })
        }
        if (!P.hp()) { huDspCard()?.let { col.addView(it) }; col.addView(directCard()); col.addView(learnCard()) }
        else col.addView(u.card().apply { addView(u.h("🎧 Наушники")); addView(u.mut(L.t("Здесь только то, что нужно наушникам."))) })
        val m = u.card(); m.addView(u.h(if (P.hp()) "Как звук попадает в приложение" else "Как работает матрица с задержками"))
        m.addView(u.mut("Эквалайзер, компрессор и лимитер работают всегда и со всеми приложениями. Здесь выбирается только способ для матрицы 4 угла с задержками."))
        val glob = Dev.hasGlobal()
        for (md in Mode.values()) {
            if (md == Mode.HU && P.hp()) continue   // DSP магнитолы — путь для машины, в наушниках его нет
            val (badge, kind) = when (md) {
                Mode.STEREO -> (if (P.androidFx) "EQ Android" else "только плеер") to 1
                Mode.MATRIX -> (if (Dev.proj) "разрешено" else "нужно разрешение") to (if (Dev.proj) 1 else 2)
                Mode.ROOT -> (if (Dev.root == true) "root есть" else if (Dev.rootShz()) "root через Shizuku" else if (Dev.root == false) "нет root" else "проверить") to (if (Dev.root == true || Dev.rootShz()) 1 else 2)
                Mode.SHIZUKU -> Dev.shzState()
                Mode.HU -> if (!Ak7604.active(this) && DspLearn.delayKnobs(this).none { it != null }) "чип не найден — научи" to 2 else Dev.shzState()
            }
            val on = P.mode == md
            // «Цвета по исполнителю»: режим — цветом своего пути (эффекты Android / DSP магнитолы / свой движок)
            val mc = if (PathCol.on) modeCol(md) else C.acc2; val mr = if (PathCol.on) modeCol(md) else C.acc
            val r = u.row(12, false); r.background = u.bgr(if (on) ((mc and 0x00FFFFFF) or 0x40000000) else C.card2, 12, if (on) mc else if (PathCol.on) (mc and 0x00FFFFFF) or 0x66000000 else C.line); r.setPadding(u.dp(12), u.dp(10), u.dp(12), u.dp(10))
            r.addView(u.text(if (on) "◉" else "○", 18, if (on || PathCol.on) mr else C.mut))
            val t = u.col(0, 2); t.addView(u.text(if (md == Mode.SHIZUKU || md == Mode.HU) ShizukuBridge.say(md.title) else md.title, 15, if (PathCol.on) mr else C.text, true))
            if (isWide()) { t.addView(u.mut(md.about)); r.addView(t, u.lp(0, -2, 1f)); r.addView(u.pill(badge, kind).apply { maxWidth = u.dp(240) }) }
            else { t.addView(u.pill(badge, kind), LinearLayout.LayoutParams(-2, -2).apply { topMargin = u.dp(3); bottomMargin = u.dp(2) }); t.addView(u.mut(md.about)); r.addView(t, u.lp(0, -2, 1f)) }
            r.setOnClickListener { selectMode(md) }
            m.addView(r)
        }
        col.addView(m)
        loopCard()?.let { col.addView(it) }
        volDynCard()?.let { col.addView(it) }
        if (!P.hp() || P.mode == Mode.SHIZUKU) col.addView(adbCard())
        val f = u.card(); f.addView(u.h("Принудительно цеплять приложения"))
        val dump = Dev.dump(this)
        f.addView(u.note(if (dump) "✔ Разрешение DUMP есть — вижу звук всех приложений, даже тех, что не сообщают о себе." else "⚠ Без разрешения DUMP вижу только плееры, которые сообщают о себе (Spotify, YouTube Music…). Чтобы цеплять любые приложения принудительно — один раз выдай разрешение (root — сам, кнопкой ниже; без root — командой через компьютер).", if (dump) 1 else 2))
        if (!dump) {
            f.addView(u.text("adb shell pm grant $packageName android.permission.DUMP", 12.5, C.cyan).apply { setTextIsSelectable(true) })
            val (shz, _) = Dev.shzState()
            f.addView(u.btn(if (Dev.shellOk()) ShizukuBridge.say("Выдать через Shizuku") + " (" + shz + ")" else "Выдать через Shizuku — сначала разрешить") { shizukuFlow() })
            if (Dev.lastGrant().isNotEmpty()) f.addView(u.note(Dev.lastGrant(), if (Dev.lastGrant().startsWith("✔")) 1 else 3))
            f.addView(u.btn("Выдать через root") { if (Remote.isClient()) { Remote.cmd(this, "root"); return@btn }; Thread { Root.available(true); val r = Root.grantAll(packageName); runOnUiThread { Tip.show(this, L.t("root: $r"), true); show() } }.start() })
        }
        f.addView(u.mut("Отметь приложения. Пусто — цепляюсь ко всем, что играют."))
        for ((pkg, name) in Dev.apps() ?: musicApps()) {
            f.addView(u.switch(name, pkg in P.forced, pkg) { on -> if (on) P.forced.add(pkg) else P.forced.remove(pkg); Engine.changed(); Engine.route() })
        }
        col.addView(f)
        // Spotify запрещает перехват своего звука — матрица на нём возможна только с пропатченным Spotify (как у RootlessJamesDSP)
        val sp = u.card(); sp.addView(u.h("Spotify в матрице"))
        val spInst = Sessions.installed(this, "com.spotify.music"); val spAllowed = if (spInst) Sessions.captureAllowed(this, "com.spotify.music") else null
        sp.addView(u.note(when { !spInst -> "Spotify не установлен."; P.shz() && ShizukuBridge.looping -> ShizukuBridge.say("✔ Режим «Весь звук через Shizuku» работает — Spotify идёт через матрицу без всяких патчей."); spAllowed == null -> ShizukuBridge.say("Не могу проверить без разрешения DUMP — по умолчанию Spotify запрещает перехват. Проще всего: режим «Весь звук через Shizuku»."); spAllowed == true -> "✔ Этот Spotify разрешает перехват — матрица с задержками на нём работает."
            else -> "⚠ " + ShizukuBridge.say("Этот Spotify запрещает перехват: EQ, компрессор и лимитер на нём работают, а в режиме «Матрица» задержек нет. Выход без патча — режим «Весь звук через Shizuku».") }, if (spAllowed == true || (P.shz() && ShizukuBridge.looping)) 1 else 2))
        if (spAllowed == false && !(P.shz() && ShizukuBridge.looping)) {
            sp.addView(u.mut("Как сделать, чтобы работала и матрица (так же делают в RootlessJamesDSP):\n" +
                "1) Установи ReVanced Manager с официального сайта revanced.app.\n" +
                "2) Установи обычный Spotify из Google Play (если ещё нет).\n" +
                "3) В ReVanced Manager выбери Spotify и включи патч «Remove screen capture restriction» (снимает запрет перехвата звука).\n" +
                "4) Собери и установи пропатченный Spotify (обычный перед этим удали — иначе конфликт подписи).\n" +
                "5) Вернись сюда — эта карточка станет зелёной сама.\n" +
                "Важно: это изменённая версия Spotify — делаешь на свой риск, обновления Spotify придётся патчить заново."))
            sp.addView(u.btn("🌐 Открыть revanced.app") { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://revanced.app"))) } })
            sp.addView(u.mut("Без патча: слушай через встроенный плеер (матрица работает всегда) или через приложения, которые разрешают перехват — режим «Матрица» покажет, кто разрешает."))
        }
        if (!Remote.isClient()) col.addView(sp)   // пульт: это про Spotify самой магнитолы — проверяется на ней
        if (!P.hp()) col.addView(remoteCard())   // пульт — для магнитолы, в наушниках его нет
        col.addView(backupCard()); col.addView(importCard())
        val e = u.card(); e.addView(u.h("Движок"))
        val br = u.row(6); br.addView(u.mut("Буфер:")); for (b in listOf(256, 512, 1024, 2048)) br.addView(u.chip("$b", P.bufferFrames == b) { P.bufferFrames = b; Engine.changed(); Engine.route(); show() })
        e.addView(br); e.addView(u.mut("Меньше — меньше задержка звука, но на слабых магнитолах возможны щелчки. Есть щелчки — увеличь."))
        e.addView(u.note(ShizukuBridge.say("Свой движок: эквалайзер (подгонка 31 полосы до 0,03 дБ), компрессор, лимитер с просмотром вперёд, матрица и задержки. В режиме «Весь звук через Shizuku/root» им обрабатывается всё, включая Spotify, а эффекты Android выключаются сами — двойного EQ нет."), 1))
        e.addView(u.switch("Эффекты Android для других приложений (режимы без петли)", P.androidFx, "«Без матрицы» и «Матрица (перехват)»: EQ цепляется к плееру средствами Android. Работает не на всех прошивках.") { P.androidFx = it; Engine.changed(); Engine.route(); show() })
        if (P.androidFx) e.addView(u.switch("…и общий выход (сессия 0)", P.useGlobal, "На новых Android часто «включается», но звук не меняет.") { P.useGlobal = it; Engine.changed(); Engine.route(); show() })
        val loadKv = u.kv("Нагрузка", ""); e.addView(loadKv)
        e.addView(u.mut("Сколько времени процессор тратит на обработку звука от длины блока (100 % — не успевает, будут щелчки) и сколько кадров в секунду рисует «Сцена». Замерь до и после обновления — увидишь разницу на своей магнитоле."))
        e.addView(u.switch("Автостарт", P.autoStart, "Обработка включается сама после перезагрузки и после сна магнитолы. Магнитолы, которые при выключении зажигания закрывают приложения (FYT и многие другие), будит Shizuku или встроенный ADB — один из них должен быть подключён.") { P.autoStart = it; Engine.changed(); show() })
        if (P.autoStart && P.enabled && runCatching { DspLearn.headUnit(this).yes }.getOrDefault(false)) e.addView(u.kv(L.t("После сна магнитолы"), WakeWatch.text(), if (WakeWatch.state == "ok") C.acc else C.mut))
        e.addView(u.kv("Сайт внутри приложения", "v55 (встроен)"))
        val sb = u.flow(8); sb.addView(u.btn("🌐 Открыть онлайн-версию") { site?.loadUrl("https://dsp-car.vercel.app/"); go("site") }); sb.addView(u.btn("↩ Встроенная") { site?.loadUrl(SITE); go("site") }); e.addView(sb)
        col.addView(e)
        col.addView(u.btn("🩺 Проверка совместимости", true) { go("compat") })
        val lg = u.card(); lg.addView(u.h("Журнал")); val lt = u.mut(""); lg.addView(lt); col.addView(lg)
        val sig = setSig()
        if (!Skin.modern) col.addView(aboutCard())   // в темах по макету «О программе» — отдельный пункт меню
        // не затирать «вживую» карточек выше (громкость в «Громкость и динамика», «Сейчас срезано…», тыл ИИ): раньше цифра громкости
        // менялась только после выхода со вкладки и возврата
        val pvSet = live; live = { pvSet?.invoke(); lt.text = synchronized(Engine.log) { Engine.log.take(12).joinToString("\n") }.ifEmpty { "пока пусто" }; if (setSig() != sig) show()
            (loadKv.getChildAt(1) as? TextView)?.text = if (System.nanoTime() - Procs.loadAt > 1_000_000_000L) L.t("обработка сейчас не идёт") + (CarView.fpsNow().takeIf { it > 0 }?.let { " · «Сцена» $it " + L.t("к/с") } ?: "")
                else String.format("%.1f %% ", Procs.loadPct) + L.t("(пик") + String.format(" %.0f %%) · ", Procs.loadMax) + L.t("блок") + String.format(" %.1f ", Procs.blockMs) + L.t("мс") + (CarView.fpsNow().takeIf { it > 0 }?.let { " · «Сцена» $it " + L.t("к/с") } ?: "")
                    // сбои вывода (щелчки от нехватки процессора): за минуту и всего с запуска
                    .plus(Dev.xrun().let { (m, t) -> if (t == 0) " · " + L.t("сбоев вывода нет") else " · " + L.t("сбоев вывода:") + " $m/" + L.t("мин") + ", " + L.t("всего") + " $t" }) }
        if (Skin.modern) return modernPage("Настройки", subPaged("set", col, listOf("Вид" to listOf("Вид"), "4 канала" to listOf("4 настоящих", "Все способы", "Проверка всех углов", "Сейчас шум должен идти"), "Магнитола" to listOf("Прямое управление DSP", "DSP магнитолы"), "Громкость" to listOf("Громкость и динамика"), "Подключение" to listOf("Как работает матрица", "Как звук попадает", "Принудительно", "Spotify", "Петля", "Shizuku", "Встроенный ADB"), "Пульт" to listOf("📱"), "Файлы" to listOf("💾", "📥"), "Движок и журнал" to listOf("Движок", "Журнал")), "Подключение"))
        return page("Настройки", col)
    }

