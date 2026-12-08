package app.carsound

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.media.AudioTrack
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import rikka.shizuku.Shizuku
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Shizuku: права оболочки без root (включается через «Отладку по Wi‑Fi» на самом телефоне). */
object ShizukuBridge {
    @Volatile var binder: IBinder? = null
    @Volatile var status = ""
    @Volatile var looping = false
    private var conn: ServiceConnection? = null
    private var th: Thread? = null
    @Volatile private var stopFlag = false
    /** Остановка петли: сначала свой звук плавно затихает (~80 мс), потом петля закрывается — без щелчка при выключении DSP или смене режима. */
    @Volatile private var fadeReq = false
    private fun fadeStep(at: android.media.AudioTrack, fo: Int, foN: Int): Boolean { val x = (1f - fo.toFloat() / foN).coerceIn(0f, 1f); runCatching { at.setVolume(x * x * (3 - 2 * x)) }; return fo >= foN }

    /** Shizuku запустился (после перезагрузки магнитолы он часто поднимается позже приложения) — то, что не дошло до DSP магнитолы,
     *  отправить заново. Раньше это ждало, пока человек что-нибудь не поменяет. */
    @Volatile private var listening = false
    private val onBinder = Shizuku.OnBinderReceivedListener { runCatching { DspLearn.onShizuku() } }
    fun listen() { if (listening) return; listening = true; runCatching { Shizuku.addBinderReceivedListenerSticky(onBinder) } }

    fun installed(): Boolean = runCatching { Engine.app.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0); true }.getOrDefault(false)
    fun running(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    fun granted(): Boolean = running() && runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)
    fun request(code: Int = 7) { runCatching { Shizuku.requestPermission(code) } }
    /** Права оболочки есть: Shizuku разрешён или подключён встроенный ADB (своя замена Shizuku, [AdbLocal]). */
    fun shellOk(): Boolean = granted() || AdbLocal.ready()
    /** Как называть права оболочки в подписях: что работает сейчас — «Shizuku» или «ADB» (встроенный); ничего — «Shizuku/ADB». */
    fun shellName(): String = if (granted()) "Shizuku" else if (AdbLocal.ready()) "ADB" else "Shizuku/ADB"
    /** Текст для экрана: перевод и «Shizuku» → то, что сейчас даёт права оболочки (Shizuku или встроенный ADB). Только для подписей
     *  о пути звука и правах — не для инструкций про само приложение Shizuku (установить, запустить, разрешить). */
    fun say(s: String): String { val n = Dev.shellName(); val t = L.t(s); return if (n == "Shizuku") t else t.replace(BOTH, "\u0001").replace("Shizuku", n).replace("\u0001", "Shizuku") }
    /** «Shizuku/ADB», «Shizuku или встроенный ADB» — уже про оба пути, не трогать. */
    private val BOTH = Regex("Shizuku(?=\\s*/\\s*ADB|\\s+(?:или|або|or|и|і|та|and)\\s+(?:встро|вбудо|built|the built|ADB))")
    /** Оболочка — через встроенный ADB (Shizuku нет). */
    private fun viaAdb(): Boolean = !granted() && AdbLocal.ready()

    fun state(): Pair<String, Int> = when {
        // встроенный ADB подключён — Shizuku не нужен
        !granted() && AdbLocal.ready() -> (if (looping) "весь звук идёт через DSP (встроенный ADB)" else "встроенный ADB: ${AdbLocal.how}") to 1
        !installed() -> "Shizuku не установлен — подключи встроенный ADB" to 3
        !running() -> "Shizuku не запущен" to 2
        !granted() -> "нужно разрешение" to 2
        binder == null -> "готов" to 1
        looping -> "весь звук идёт через DSP" to 1
        else -> "подключён" to 1
    }

    @Volatile var lastBind = 0L
    private fun svcArgs() = Shizuku.UserServiceArgs(ComponentName(Engine.app.packageName, ShellService::class.java.name))
        .daemon(false).processNameSuffix("shell").tag("carsound-shell").debuggable(false).version(5)
    /** DSP выключен: петлю — стоп, служба оболочки (процесс от Shizuku) — закрыть совсем. Нужна будет — поднимется заново. */
    fun release() {
        stopLoop()
        val c = conn ?: return
        conn = null; binder = null
        runCatching { Shizuku.unbindUserService(svcArgs(), c, true) }
        Engine.note("Shizuku: служба оболочки закрыта — DSP выключен, Shizuku не используется")
    }
    fun bind(onReady: (() -> Unit)? = null) {
        if (!granted()) { status = "Shizuku: нет разрешения"; return }
        if (status.contains("нет разрешения")) status = ""
        if (binder != null) { onReady?.invoke(); return }
        val args = svcArgs()
        val c = object : ServiceConnection {
            override fun onServiceConnected(n: ComponentName?, b: IBinder?) { binder = b; status = "Shizuku: служба оболочки запущена"; Engine.note(status); onReady?.invoke() }
            override fun onServiceDisconnected(n: ComponentName?) { binder = null; looping = false; Engine.note("Shizuku: служба оболочки остановлена") }
            override fun onNullBinding(n: ComponentName?) { status = "Shizuku: служба оболочки вернула пустой ответ"; Engine.note(status) }
            override fun onBindingDied(n: ComponentName?) { binder = null; status = "Shizuku: служба оболочки упала"; Engine.note(status) }
        }
        lastBind = System.currentTimeMillis()
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ if (binder == null && conn === c) { status = "Shizuku: служба оболочки не поднялась за 8 с (версия Shizuku? попробуй перезапустить Shizuku)"; Engine.note(status) } }, 8000)
        conn = c
        runCatching { Shizuku.bindUserService(args, c) }.onFailure { status = "Shizuku: служба не запустилась (${it.message})"; Engine.note(status) }
    }

    private fun call(code: Int, w: (Parcel) -> Unit): String {
        val b = binder ?: return "ERR нет службы"
        val d = Parcel.obtain(); val r = Parcel.obtain()
        return try { w(d); b.transact(code, d, r, 0); r.readString() ?: "" } catch (e: Throwable) { "ERR ${e.message}" } finally { d.recycle(); r.recycle() }
    }

    @Volatile var lastGrant = ""

    /** Команда от имени оболочки: через нашу службу, а если она не поднялась — напрямую через Shizuku (запасной путь). */
    fun exec(cmd: String): String {
        // без Shizuku, но с root (режим «Root», su найден) — те же команды через открытую оболочку root (обучение, чип, права)
        if (!granted() && Root.known == true) return Root.exec(cmd)?.ifBlank { "ok" } ?: "ERR root: нет ответа"
        // без Shizuku и root — встроенный ADB (права оболочки те же)
        if (viaAdb()) return AdbLocal.exec(cmd)
        if (binder != null) { val r = call(ShellService.T_EXEC) { it.writeString(cmd) }; if (!r.startsWith("ERR")) return r }
        return try {
            val m = Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java).apply { isAccessible = true }
            val p = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
            val out = p.inputStream.bufferedReader().readText() + p.errorStream.bufferedReader().readText(); p.waitFor(); out.ifBlank { "ok" }
        } catch (e: Throwable) { "ERR ${e.cause?.message ?: e.message}" }
    }

    /** Выдать себе права через оболочку: DUMP (видеть все сессии), PROJECT_MEDIA (перехват без запроса), батарея. */
    fun grantAll(): String {
        val pkg = Engine.app.packageName
        val r = exec("pm grant $pkg android.permission.DUMP 2>&1; appops set $pkg PROJECT_MEDIA allow 2>&1; dumpsys deviceidle whitelist +$pkg 2>&1; echo done")
        val ok = Sessions.hasDump(Engine.app)
        lastGrant = (if (ok) "✔ DUMP выдан" else "✖ DUMP не выдан") + ": " + r.trim().replace("\n", " · ").take(200)
        Engine.note("Shizuku: $lastGrant"); return lastGrant
    }

    /** Выдать права: подключиться (до 5 с), иначе — запасной путь без службы. */
    fun grantAsync(done: (String) -> Unit) {
        // встроенный ADB: службы Shizuku нет — права сразу через оболочку adb
        if (viaAdb()) { val h0 = android.os.Handler(android.os.Looper.getMainLooper()); Thread { val r = grantAll(); h0.post { done(r) } }.start(); return }
        if (!granted()) { done("✖ Shizuku не дал разрешение"); return }
        var fired = false
        val h = android.os.Handler(android.os.Looper.getMainLooper())
        val go = { if (!fired) { fired = true; Thread { val r = grantAll(); h.post { done(r) } }.start() } }
        bind { go() }
        h.postDelayed({ if (!fired) { Engine.note("Shizuku: служба не ответила за 5 с — выдаю права напрямую"); go() } }, 5000)
    }

    private var proc: Process? = null
    @Volatile var path = ""

    /** Включить петлю: через службу Shizuku, а если она не поднялась за 6 с — через app_process (как scrcpy). */
    @Volatile private var ensuring = false
    /** Петля на паузе после тишины: снова включится сама, когда музыку поставят на паузу / сменят трек (плеер заново откроет поток). */
    @Volatile var hold = false
    /** Запуск магнитолы: плеер (радио, музыка) начинает играть раньше петли, и его поток в петлю не попадает до паузы или смены
     *  трека — обработка не начиналась, пока что-нибудь не переключишь (EQ движком ↔ чипом). Первые 3 минуты после запуска приложения
     *  петля после такой тишины сама пробует снова — через 8, 20, 45 и 90 с (то же, что ручное переключение). Звук не теряется:
     *  пока петля молчит, музыка идёт как была, а тишину петля распознаёт сама за 4 с. */
    private val bornAt = System.currentTimeMillis(); @Volatile private var bootTries = 0
    private fun bootRetry() {
        if (System.currentTimeMillis() - bornAt > 180_000 || bootTries >= 4) return
        val wait = longArrayOf(8_000, 20_000, 45_000, 90_000)[bootTries++]; val n = bootTries
        Thread { runCatching { Thread.sleep(wait)
            if (hold && !looping && Engine.p.enabled) { hold = false; Engine.note("Автостарт: петля — ещё раз ($n/4): плеер начал играть раньше неё")
                android.os.Handler(android.os.Looper.getMainLooper()).post { runCatching { Engine.route() } } } } }.start() }
    @Volatile private var silentRuns = 0
    private fun saveSoon() { android.os.Handler(android.os.Looper.getMainLooper()).post { runCatching { Params.save(Engine.app, Engine.p) } } }
    private fun viaRoot() = Engine.p.mode == Mode.ROOT
    /** 1) петля AudioPolicy (48 кГц, на HyperOS ловит и Spotify); 2) если не вышла — submix (как scrcpy). */
    private fun tryModes() {
        val r = if (Engine.p.loopBad) "ERR петля ранее не дала звука" else startLoopProcess("loop")
        if (r.startsWith("ok")) return
        Engine.note("петля: $r — пробую submix")
        val r2 = if (Engine.p.submixBad) "ERR submix ранее не дал звука" else startLoopProcess("submix")
        if (!r2.startsWith("ok")) Engine.note("submix: $r2")
    }
    /** «Прямое управление» без EQ в чипе: петля заиграла — передать обработку движку (эффект Android снимается, EQ подхватывает движок с плавной сменой). */
    private fun directHandover() { if (Engine.p.direct) android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ if (looping && Engine.p.direct) runCatching { Engine.route() } }, 200) }
    @Synchronized fun ensureLoop() {   // проверка «уже запускается» и отметка — одним шагом: иначе два вызова подряд запускали две петли
        if (looping || ensuring || hold) return
        if (Engine.p.submixBad && Engine.p.loopBad) return
        if (!viaRoot() && !shellOk()) return
        ensuring = true
        Thread {
            try {
                if (viaRoot()) {
                    // магнитола/телефон с root: тот же «весь звук», процесс запускается через su (Android 10+);
                    // su нет, а Shizuku сам от root (запущен через Magisk) — дальше обычным путём Shizuku, он и есть root
                    if (Root.available()) { tryModes(); return@Thread }
                    if (!granted()) { Engine.note("Root: su не найден (искал: PATH, /sbin, /system/xbin, /system/bin, /debug_ramdisk, KernelSU…)"); return@Thread }
                    Engine.note("Root: su не найден — работаю через Shizuku" + (if (Root.shizukuRoot()) " (он от root)" else ""))
                }
                // встроенный ADB вместо Shizuku: службы Shizuku нет — сразу петля отдельным процессом оболочки
                if (viaAdb()) { tryModes(); return@Thread }
                if (binder == null) { android.os.Handler(android.os.Looper.getMainLooper()).post { bind() }; var t = 0; while (binder == null && t < 60) { Thread.sleep(100); t++ } }
                val r = if (binder != null) startLoop() else "ERR нет службы"
                if (!r.startsWith("ok")) {
                    // 1) весь звук (и Spotify) 48 кГц — submix; 2) если не вышло — петля для всех, кроме запретивших
                    tryModes()
                }
            } finally { ensuring = false; lastBind = System.currentTimeMillis() }
        }.start()
    }

    /** Петля в отдельном процессе оболочки: `app_process` с нашим APK (не нужна служба Shizuku). */
    @Volatile var mode = ""
    /** Разрядность петли: основная (AudioPolicy) — 32 бит float, запасная submix — 16 бит. */
    fun bits() = if (mode == "submix") 16 else 32
    /** Играет ли сейчас чужое приложение, чей звук петля обязана поймать. */
    private fun othersShouldBeHere(md: String, am: android.media.AudioManager): Boolean {
        val act = Engine.dumpSessions.values.filter { it.active && it.pkg != Engine.app.packageName }
        if (act.isNotEmpty()) return if (md == "submix") true else act.any { Sessions.captureAllowed(Engine.app, it.pkg) == true }
        return md == "submix" && am.isMusicActive && Engine.player?.playing != true
    }
    @Volatile var inDb = -140.0; @Volatile var outDb = -140.0; @Volatile var outName = ""
    /** Счёт тишины одной петли. */
    private class Guard(val md: String, val rate: Int, val frames: Int) { var silentMs = 0L; var heardMs = 0L; val t0 = System.currentTimeMillis() }
    /** Что делать, когда играет чужое приложение, а в петлю 4 с не приходит звук (его звук идёт мимо DSP):
     *  "bad" — способ здесь не работает (ни разу не дал звука, тишина повторилась); "again" — перезапустить петлю (способ уже работал);
     *  "hold" — ждать паузы или следующего трека (плеер открыл поток раньше петли). */
    fun silenceAction(worked: Boolean, silentRuns: Int): String = if (!worked && silentRuns >= 2) "bad" else if (worked && silentRuns == 1) "again" else "hold"
    /** Автозащита петли — одна на оба пути: отдельный процесс (встроенный ADB, root, запасной путь Shizuku) и служба Shizuku.
     *  Раньше она была только у отдельного процесса: петля службы Shizuku молчала сколько угодно (плеер заиграл раньше неё),
     *  музыка шла мимо DSP, а шапка писала «Свой движок: весь звук». true — петлю остановить (решение уже принято). */
    private fun guard(g: Guard, pk: Float, am: android.media.AudioManager, viaService: Boolean): Boolean {
        val dt = g.frames * 1000L / g.rate
        if (pk < 1e-5f) g.silentMs += dt else {
            g.silentMs = 0; SoundRoute.heardAt = android.os.SystemClock.elapsedRealtime()
            // звук чужого приложения реально прошёл через петлю — способ рабочий на этом устройстве (запоминается навсегда)
            if (Engine.player?.playing != true) { g.heardMs += dt
                if (g.heardMs > 1500) { silentRuns = 0
                    if (g.md == "submix" && !Engine.p.submixOk) { Engine.p.submixOk = true; saveSoon() }
                    if (g.md == "loop" && !Engine.p.loopOk) { Engine.p.loopOk = true; saveSoon() } } } }
        // тишина в петле считается бедой, только если играет ДРУГОЕ приложение, звук которого петля должна была поймать (наш плеер не в счёт)
        if (!(g.silentMs > 4000 && System.currentTimeMillis() - g.t0 > 5000 && othersShouldBeHere(g.md, am))) return false
        silentRuns++; val md = g.md
        val worked = if (md == "submix") Engine.p.submixOk else Engine.p.loopOk
        val again: () -> String = if (viaService) { { startLoop() } } else { { startLoopProcess(md) } }
        // Тишина бывает и на рабочем устройстве: плеер играл ДО запуска петли (переустановка, перезапуск приложения) и его поток
        // не перевёлся. Поэтому «не работает» навсегда — только если способ ни разу не дал звука и тишина повторилась после паузы/смены трека.
        when (silenceAction(worked, silentRuns)) {
            "bad" -> {
                Engine.note("В петле ($md) снова тишина 4 с, хотя музыка играет — этот способ здесь не работает, звук вернулся как был")
                if (md == "submix") { Engine.p.submixBad = true; Engine.changed() }
                else { Engine.p.loopBad = true; Engine.changed(); if (!Engine.p.submixBad) Thread { Thread.sleep(400); val r = startLoopProcess("submix"); if (!r.startsWith("ok")) Engine.note("submix: $r") }.start() } }
            "again" -> {
                Engine.note("В петле ($md) тишина 4 с — перезапускаю петлю (на этом устройстве она уже работала)")
                Thread { Thread.sleep(400); if (!hold && Engine.p.enabled) { val r = again(); if (!r.startsWith("ok")) { Engine.note("петля: $r"); hold = true } } }.start() }
            else -> {
                hold = true
                Engine.note("В петле ($md) тишина 4 с — звук вернулся как был; петля включится сама на паузе или со следующим треком")
                bootRetry() }
        }
        return true
    }
    @Synchronized fun startLoopProcess(md: String): String {   // два перезапуска одновременно (тишина + сторож) — не две петли с двойным звуком
        stopLoop()
        val rate = 48000; val frames = Engine.p.bufferFrames.coerceIn(128, 4096)
        val apk = Engine.app.applicationInfo.sourceDir
        // наш выход — прямо на магнитолу (до старта петли, пока устройство видно)
        Out.pinned = if (md == "submix") Out.realOutput(Engine.app) else null
        if (md == "submix" && Out.pinned == null) return "ERR не нашёл реальный выход"
        val cmd = "CLASSPATH=$apk exec app_process /system/bin app.carsound.ShellMain ${android.os.Process.myUid()} $rate $frames $md"
        val p = try {
            if (viaRoot() && Root.known == true) Root.process(cmd)
            else if (viaAdb()) AdbLocal.process(cmd)
            else { val m = Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java).apply { isAccessible = true }
                m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process }
        } catch (e: Throwable) { return "ERR ${e.cause?.message ?: e.message}" }
        // первая строка stderr — итог открытия петли
        val err = p.errorStream.bufferedReader()
        val first = try { err.readLine() ?: "нет ответа" } catch (e: Throwable) { "ERR ${e.message}" }
        if (!first.startsWith("OPEN ok")) { runCatching { p.destroy() }; Out.pinned = null; return first }
        Thread { try { while (true) { val l = err.readLine() ?: break; Engine.note("петля: $l") } } catch (_: Throwable) {} }.start()
        proc = p; stopFlag = false; looping = true; directHandover(); path = "app_process"
        mode = md
        th = Thread({
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO) }
            // запас от рывков трубы Shizuku: буфер побольше и предзаполнение тишиной (~3 блока)
            val usage = if (md == "submix" && Engine.p.loopOut == "alarm") android.media.AudioAttributes.USAGE_ALARM else android.media.AudioAttributes.USAGE_MEDIA
            var at = Out.track(rate, frames * 2, usage); var gen = Out.gen
            // громкость — прочитать ДО старта (иначе первый блок без «возврата», потом прыжок); предзаполнение ~100 мс тишины
            VolFix.reset(LoopVol); VolFix.prime(Engine.app.getSystemService(android.media.AudioManager::class.java), at)
            // запас от рывков трубы — ~60 мс тишины (было 100 мс + ещё 300 мс ожидания: это и была пауза при включении)
            run { val z = FloatArray(frames * 2); repeat(maxOf(3, (rate * 0.06 / frames).toInt() + 1)) { at.write(z, 0, z.size, AudioTrack.WRITE_NON_BLOCKING) } }
            at.play()
            // защита от эха (наш звук ушёл в submix) — проверяется уже на ходу, в первые ~0,3 с, а не ожиданием до старта
            var echoCheck = md == "submix"; val tPlay = System.currentTimeMillis()
            var pr = Engine.newProcessor(rate.toDouble(), false)
            val bytes = ByteArray(frames * 8); val fl = FloatArray(frames * 2); val fbv = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()   // один вид на буфер — без мусора на каждом блоке
            val ins = p.inputStream
            outName = runCatching { at.routedDevice?.let { "${it.productName} (тип ${it.type})" } }.getOrNull() ?: "?"
            val am = Engine.app.getSystemService(android.media.AudioManager::class.java)
            val gd = Guard(md, rate, frames)
            // обработка включается плавно, но быстро: ~0,15 с (оригинал система уже увела — дольше = слышная яма)
            var fi = 0; val fiN = maxOf(3, (rate * 0.15 / frames).toInt()); runCatching { at.setVolume(0f) }
            var fo = 0; val foN = maxOf(2, (rate * 0.08 / frames).toInt())
            try {
                while (!stopFlag) {
                    if (echoCheck) { val rd = runCatching { at.routedDevice }.getOrNull()
                        if (rd != null && rd.type != android.media.AudioDeviceInfo.TYPE_REMOTE_SUBMIX) echoCheck = false
                        else if (rd?.type == android.media.AudioDeviceInfo.TYPE_REMOTE_SUBMIX || System.currentTimeMillis() - tPlay > 300) {
                            Engine.note("submix: наш выход попал в петлю (${rd?.type}) — откат на петлю без Spotify")
                            Out.release(at); runCatching { p.destroy() }; looping = false; Out.pinned = null
                            Thread { val r = startLoopProcess("loop"); if (!r.startsWith("ok")) Engine.note("петля: $r") }.start(); return@Thread } }
                    var got = 0
                    while (got < bytes.size) { val n = ins.read(bytes, got, bytes.size - got); if (n < 0) throw java.io.EOFException(); got += n }
                    fbv.rewind(); fbv.get(fl)
                    var pk = 0f; for (x in fl) { val a = kotlin.math.abs(x); if (a > pk) pk = a }
                    inDb = if (pk < 1e-7f) -140.0 else 20 * kotlin.math.log10(pk.toDouble())
                    // выход 2 ↔ 4 канала сменился — переоткрываем только свой выход, захват (и музыка в других приложениях) не прерывается
                    if (gen != Out.gen || Out.stale(at)) { gen = Out.gen; at = Out.swap(at, rate, frames * 2, usage); VolFix.reset(LoopVol); outName = runCatching { at.routedDevice?.let { "${it.productName} (тип ${it.type})" } }.getOrNull() ?: "?" }
                    VolFix.block(LoopVol, fl, frames, am, at)
                    Engine.refreshProcessor(pr, false); Smooth.before(at); Out.emit(at, pr, fl, frames); if (pr.poisoned) pr = Engine.newProcessor(rate.toDouble(), false)
                    if (fadeReq) { fo++; if (fadeStep(at, fo, foN)) break } else
                    if (fi < fiN && pk > 1e-5f) { fi++; val x = fi.toFloat() / fiN; runCatching { at.setVolume(x * x * (3 - 2 * x)) } }
                    outDb = Procs.peak
                    // автозащита: музыка играет, а в петлю ничего не приходит 4 с — выключить петлю, вернуть звук как был (общая с петлёй службы Shizuku)
                    if (guard(gd, pk, am, false)) { stopFlag = true; break }
                }
            } catch (e: Throwable) { if (!stopFlag) Engine.note("Петля оборвалась: ${e.message} — звук вернулся как был") }
            finally { looping = false; runCatching { p.destroy() }; runCatching { at.pause(); at.flush() }; Out.release(at); if (md == "submix") Out.pinned = null }
        }, "cs-shizuku-proc").also { it.priority = Thread.MAX_PRIORITY; it.start() }
        status = if (md == "submix") "Весь звук телефона (и Spotify) идёт через DSP — 48 кГц" else "Звук приложений идёт через DSP (Spotify — отдельно, с EQ)"; Engine.note(status)
        return "ok"
    }

    /** Весь медиа-звук телефона → наш движок → магнитола. Оригинал не играет (его уводит система) — клона нет. */
    fun startLoop(): String {
        if (binder == null) return "ERR нет службы"
        stopLoop()
        val rate = 48000; val frames = Engine.p.bufferFrames.coerceIn(128, 4096)
        val pipe = ParcelFileDescriptor.createPipe()
        val res = call(ShellService.T_START) { it.writeParcelable(pipe[1], 0); it.writeInt(android.os.Process.myUid()); it.writeInt(rate); it.writeInt(frames) }
        runCatching { pipe[1].close() }
        if (!res.startsWith("ok")) { runCatching { pipe[0].close() }; status = "Петля не включилась: $res"; Engine.note(status); return res }
        stopFlag = false; looping = true; directHandover()
        th = Thread({
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO) }
            var at = Out.track(rate, frames); VolFix.reset(LoopVol); VolFix.prime(Engine.app.getSystemService(android.media.AudioManager::class.java), at); at.play(); var gen = Out.gen
            val am2 = Engine.app.getSystemService(android.media.AudioManager::class.java)
            var pr = Engine.newProcessor(rate.toDouble(), false)
            val bytes = ByteArray(frames * 8); val fl = FloatArray(frames * 2); val fbv = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()   // один вид на буфер — без мусора на каждом блоке
            val ins = FileInputStream(pipe[0].fileDescriptor)
            var fi = 0; val fiN = maxOf(3, (rate * 0.15 / frames).toInt()); runCatching { at.setVolume(0f) }   // плавное, но быстрое включение (~0,15 с)
            var fo = 0; val foN = maxOf(2, (rate * 0.08 / frames).toInt())
            // уровни входа/выхода и автозащита от тишины — как у петли отдельным процессом (раньше здесь их не было: «вход −140 дБ» всегда)
            val gd = Guard("loop", rate, frames); outName = runCatching { at.routedDevice?.let { "${it.productName} (тип ${it.type})" } }.getOrNull() ?: "?"
            var silenced = false
            try {
                while (!stopFlag) {
                    var got = 0
                    while (got < bytes.size) { val n = ins.read(bytes, got, bytes.size - got); if (n < 0) throw java.io.EOFException(); got += n }
                    fbv.rewind(); fbv.get(fl)
                    var pk = 0f; for (x in fl) { val a = kotlin.math.abs(x); if (a > pk) pk = a }
                    inDb = if (pk < 1e-7f) -140.0 else 20 * kotlin.math.log10(pk.toDouble())
                    if (gen != Out.gen || Out.stale(at)) { gen = Out.gen; at = Out.swap(at, rate, frames, android.media.AudioAttributes.USAGE_MEDIA); VolFix.reset(LoopVol); outName = runCatching { at.routedDevice?.let { "${it.productName} (тип ${it.type})" } }.getOrNull() ?: "?" }
                    VolFix.block(LoopVol, fl, frames, am2, at)
                    Engine.refreshProcessor(pr, false)
                    Smooth.before(at); Out.emit(at, pr, fl, frames); if (pr.poisoned) pr = Engine.newProcessor(rate.toDouble(), false)
                    if (fadeReq) { fo++; if (fadeStep(at, fo, foN)) break } else
                    if (fi < fiN) { fi++; val x = fi.toFloat() / fiN; runCatching { at.setVolume(x * x * (3 - 2 * x)) } }
                    outDb = Procs.peak
                    if (guard(gd, pk, am2, true)) { stopFlag = true; silenced = true; break }
                }
            } catch (e: Throwable) { if (!stopFlag) Engine.note("Петля Shizuku оборвалась: ${e.message} — звук вернулся как был") }
            finally { looping = false; runCatching { ins.close(); pipe[0].close() }; runCatching { at.pause(); at.flush() }; Out.release(at)
                // петля снята из-за тишины — политику в службе снять сразу (иначе она держится до первой записи в закрытую трубу)
                if (silenced) runCatching { if (binder != null) call(ShellService.T_STOP) {} } }
        }, "cs-shizuku").also { it.priority = Thread.MAX_PRIORITY; it.start() }
        status = "Весь звук идёт через DSP (Shizuku)"; path = "служба"; mode = "loop"; Engine.note(status)
        return "ok"
    }

    fun stopLoop() {
        // идёт обработка — сначала плавно затихнуть (поток сам выходит после затухания); музыка на паузе — ждём не дольше 0,2 с
        val t = th
        if (looping && t != null && t.isAlive && Thread.currentThread() !== t) { fadeReq = true; runCatching { t.join(200) } }
        fadeReq = false
        stopFlag = true
        proc?.let { runCatching { it.destroy() } }; proc = null
        if (binder != null) call(ShellService.T_STOP) {}
        th?.join(800); th = null; looping = false
    }
}
