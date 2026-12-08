package app.carsound

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.io.IOException
import java.net.NetworkInterface

/**
 * Встроенный ADB на этом же устройстве — своя замена Shizuku. Приложение подключается к своему же adbd (как компьютер
 * с adb) и получает права оболочки: петля «Весь звук», выдача прав, чтение служб магнитолы — всё, что делал Shizuku.
 *
 * Пути (по порядку):
 *  1) «Отладка по Wi-Fi» (Android 11+): один раз сопряжение по 6-значному коду, дальше вход по ключу сам; порт ищется
 *     через mDNS (_adb-tls-connect._tcp) — Android меняет его при каждом включении.
 *  2) adb по сети без шифрования (порт 5555; на многих магнитолах включён с завода, или «adb tcpip 5555» с компьютера):
 *     первый раз Android спросит «Разрешить отладку?» — «Всегда» и «Разрешить».
 * Как у Shizuku, adb нужен один раз: через него запускается своя служба оболочки ([ShellServer]) — она живёт сама, без adb
 * и без Wi-Fi, до перезагрузки. После перезагрузки — снова один раз adb (отладку по Wi-Fi включить; сопрягать заново не нужно).
 * Честные пределы: без Wi-Fi отладка по Wi-Fi не включается (подойдёт точка доступа телефона); root это не заменяет —
 * права только оболочки, как у Shizuku.
 */
object AdbLocal {
    @Volatile private var conn: AdbConn? = null
    @Volatile var status = ""; @Volatile var busy = false
    @Volatile var how = ""   // каким путём подключились: «Wi-Fi :порт» / «порт 5555»
    private fun prefs(c: Context) = c.getSharedPreferences("adb", 0)
    /** Своя служба оболочки жива (проверена пингом). */
    @Volatile var srv = false
    fun ready() = srv || conn?.closed == false
    fun auto(c: Context) = prefs(c).getBoolean("auto", false)
    fun setAuto(c: Context, v: Boolean) = prefs(c).edit().putBoolean("auto", v).apply()
    fun paired(c: Context) = prefs(c).getBoolean("paired", false)
    private fun keyName() = "DSP@" + (android.os.Build.MODEL ?: "android").replace(' ', '_')
    private fun key(c: Context) = AdbKey.load(java.io.File(c.filesDir, "adb"))

    /** Команда оболочки (как ShizukuBridge.exec): вывод и ошибки одной строкой. */
    fun exec(cmd: String, timeoutS: Long = 60): String {
        val p = try { process(cmd) } catch (e: Throwable) { return "ERR adb: ${e.message}" }
        // вывод и ошибки читаются в своих нитях: зависшая команда не держит вызывающего дольше timeoutS
        val out = StringBuilder(); val err = StringBuilder()
        val t = Thread { runCatching { out.append(p.inputStream.bufferedReader().readText()) } }.apply { start() }
        val te = Thread { runCatching { err.append(p.errorStream.bufferedReader().readText()) } }.apply { start() }
        t.join(timeoutS * 1000); te.join(2000); if (t.isAlive) { p.destroy(); return "ERR adb: команда не уложилась в $timeoutS с" }
        return (out.toString() + err.toString()).ifBlank { "ok" }
    }
    /** Долгий процесс (петля): stdout, stderr, stdin — как у Shizuku.newProcess. Есть служба DSP — через неё (не зависит от Wi-Fi). */
    fun process(cmd: String): Process {
        if (srv) { val app = Engine.app; try { return srvExec(app, cmd) } catch (e: Throwable) { if (!ping(app)) { srv = false; if (conn?.closed != false) how = ""; Engine.note("adb: служба DSP не отвечает — ${e.message}") } else throw e } }
        val c = conn?.takeIf { !it.closed } ?: throw IOException("adb не подключён")
        val v2 = "shell_v2" in c.features
        return AdbProcess(c.open(if (v2) "shell,v2,raw:$cmd" else "exec:$cmd"), v2) }

    fun disconnect() { conn?.close(); conn = null; if (srv) runCatching { srvCall(Engine.app, "quit") }; srv = false; how = ""; status = "отключён" }

    // ---- своя служба оболочки (как сервер Shizuku) ----
    /** Сеть в главном потоке Android запрещает — соединение со службой (даже 127.0.0.1) в отдельной нити. */
    private fun <T> offMain(f: () -> T): T = if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) f()
        else { var r: Result<T>? = null; val t = Thread { r = runCatching(f) }; t.start(); t.join(5000); (r ?: Result.failure(IOException("служба DSP: нет ответа"))).getOrThrow() }
    private fun srvSock(c: Context, op: String, timeoutMs: Int = 1500): Pair<java.net.Socket, java.io.DataInputStream> = offMain { srvSock0(c, op, timeoutMs) }
    private fun srvSock0(c: Context, op: String, timeoutMs: Int): Pair<java.net.Socket, java.io.DataInputStream> {
        val port = prefs(c).getInt("srvPort", 0); val tok = prefs(c).getString("srvTok", "") ?: ""
        if (port <= 0 || tok.isEmpty()) throw IOException("служба DSP не запускалась")
        val s = java.net.Socket(); s.connect(java.net.InetSocketAddress("127.0.0.1", port), timeoutMs); s.tcpNoDelay = true
        val o = java.io.DataOutputStream(s.getOutputStream()); o.writeUTF(tok); o.writeUTF(op); o.flush(); return s to java.io.DataInputStream(s.getInputStream()) }
    private fun srvCall(c: Context, op: String): String = offMain { val (s, i) = srvSock0(c, op, 1500); try { s.soTimeout = 3000; i.readUTF() } finally { runCatching { s.close() } } }
    /** Жива ли служба (и какой она версии): null — нет. */
    fun pingVer(c: Context): String? = runCatching { srvCall(c, "ping").takeIf { it.startsWith("pong") }?.removePrefix("pong")?.trim() }.getOrNull()
    fun ping(c: Context): Boolean = pingVer(c) != null
    private fun srvExec(c: Context, cmd: String): Process { val s = offMain { val (s, _) = srvSock0(c, "exec", 3000); java.io.DataOutputStream(s.getOutputStream()).apply { writeUTF(cmd); flush() }; s }; return AdbProcess(SockChan(s), true) }
    /** Запрос к системной службе от имени оболочки — через службу DSP (как ShizukuBinderWrapper у Shizuku). Ответ — байты Parcel. */
    fun binder(name: String, code: Int, data: ByteArray, flags: Int): ByteArray = offMain {
        val (s, i) = srvSock0(Engine.app, "binder", 1500)
        try { s.soTimeout = 5000; val o = java.io.DataOutputStream(java.io.BufferedOutputStream(s.getOutputStream()))
            o.writeUTF(name); o.writeInt(code); o.writeInt(flags); o.writeInt(data.size); o.write(data); o.flush()
            if (!i.readBoolean()) throw IOException("служба DSP: " + i.readUTF())
            val n = i.readInt(); if (n !in 0..(1 shl 22)) throw IOException("служба DSP: ответ $n байт"); ByteArray(n).also { i.readFully(it) } }
        finally { runCatching { s.close() } } }
    private fun myVer(c: Context) = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).longVersionCode.toString() }.getOrDefault("0")
    /** Через adb запустить службу DSP: отдельная сессия (setsid), вывод — в никуда; adb и Wi-Fi после этого не нужны. */
    private fun startServer(c: Context): Boolean = startServer0(c, false) || startServer0(c, true)   // порт занят чужим — второй раз на новом
    private fun startServer0(c: Context, newPort: Boolean): Boolean {
        // порт 20000–31999: ниже временных портов Linux (32768+), чтобы не столкнуться с чужими соединениями
        val pr = prefs(c); val port = pr.getInt("srvPort", 0).takeIf { it > 0 && !newPort } ?: (20000 + java.security.SecureRandom().nextInt(12000))
        val tok = ByteArray(24).also { java.security.SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        if (!(pr.getString("srvTok", "") ?: "").isEmpty()) runCatching { srvCall(c, "quit") }   // прежняя служба (другой версии) — выключить
        pr.edit().putInt("srvPort", port).putString("srvTok", tok).apply()
        val apk = c.applicationInfo.sourceDir; val v = myVer(c); srv = false   // запуск — именно через adb
        exec(ShellServer.launcher("CLASSPATH='$apk' app_process /system/bin app.carsound.ShellServer $port $tok $v"), 20)
        for (i in 0 until 25) { Thread.sleep(200); if (ping(c)) return true }
        return false }


    /** Подключиться (в фоне). onDone — итог (не главный поток). */
    fun connect(c: Context, interactive: Boolean = true, onDone: (Boolean, String) -> Unit = { _, _ -> }) {
        if (busy) return; if (ready() && !srv) { onDone(true, status); return }
        busy = true; val app = c.applicationContext; val was = ready()
        Thread {
            var ok = false
            try {
                // 0) своя служба уже запущена (после прошлого adb) — Wi-Fi и adb не нужны
                val sv = pingVer(app)
                if (sv != null) { srv = true; how = "служба DSP"; status = "работает служба DSP — adb и Wi-Fi не нужны (до перезагрузки)"; ok = true
                    if (sv != myVer(app) && conn?.closed == false) { Engine.note("adb: служба DSP старой версии ($sv) — перезапускаю"); if (!startServer(app)) srv = ping(app) }
                    return@Thread }
                srv = false
                if (conn?.closed == false) { ok = true; if (startServer(app)) { srv = true; how = "служба DSP"; status = "служба DSP запущена — дальше adb и Wi-Fi не нужны (до перезагрузки)" }; return@Thread }
                key(app); status = "ищу adb…"
                // 1) отладка по Wi-Fi: сохранённый порт, потом поиск mDNS
                val ports = LinkedHashSet<Int>(); prefs(app).getInt("tls", 0).takeIf { it > 0 }?.let { ports.add(it) }
                if (paired(app)) find(app, "_adb-tls-connect._tcp", 3500)?.let { ports.add(it) }
                for (pt in ports) if (tryConn(app, pt, "Wi-Fi :$pt")) { prefs(app).edit().putInt("tls", pt).apply(); ok = true; break }
                // 2) adb по сети (5555 или порт из service.adb.tcp.port)
                if (!ok) { val lp = LinkedHashSet<Int>(); prop("service.adb.tcp.port")?.toIntOrNull()?.takeIf { it > 0 }?.let { lp.add(it) }; prop("persist.adb.tcp.port")?.toIntOrNull()?.takeIf { it > 0 }?.let { lp.add(it) }; lp.add(5555)
                    for (pt in lp) if (tryConn(app, pt, "порт $pt", allowWaitS = if (interactive) 40 else 0)) { ok = true; break } }
                // adb есть — запустить свою службу: дальше она работает без adb и Wi-Fi
                if (ok) { if (startServer(app)) { srv = true; how = "служба DSP"; status = "служба DSP запущена — дальше adb и Wi-Fi не нужны (до перезагрузки)" }
                    else { status = "подключён ($how), но служба DSP не запустилась — работаю через adb (нужен Wi-Fi)"; Engine.note("adb: служба DSP не запустилась") } }
                if (!ok && status.startsWith("ищу")) status = if (paired(app)) "adb не найден: включи «Отладку по Wi-Fi» (Wi-Fi должен быть подключён)" else "adb не найден: сделай сопряжение или включи adb по сети (порт 5555)"
            } catch (e: Throwable) { status = "ошибка: ${e.message}" }
            // в журнал и перестройку звука — только когда что-то поменялось (ежеминутная проверка живой службы звук не трогает)
            finally { busy = false; val changed = ok != was; if (interactive || changed) Engine.note("adb: $status"); if (ok) setAuto(app, true)
                // права оболочки появились или пропали — перестроить путь звука (пропали — звук идёт как без Shizuku, не тишина)
                if (changed) android.os.Handler(android.os.Looper.getMainLooper()).post { runCatching { Engine.route() } }; onDone(ok, status) }
        }.start()
    }
    private fun tryConn(c: Context, port: Int, name: String, allowWaitS: Int = 0): Boolean {
        val x = try { AdbConn.connect("127.0.0.1", port, keyName(), allowWaitS, 1500) } catch (e: java.net.ConnectException) { return false } catch (e: Throwable) { status = "$name: ${e.message}"; return false }
        conn = x; how = name; status = "подключён ($name) — права оболочки, как у Shizuku"; return true
    }
    private fun prop(k: String): String? = runCatching { val p = Runtime.getRuntime().exec(arrayOf("getprop", k)); p.inputStream.bufferedReader().readText().trim().also { p.waitFor() } }.getOrNull()?.ifBlank { null }

    /** Сопряжение кодом из «Подключить устройство с кодом»: порт сопряжения ищется сам (mDNS), пока открыто то окно. */
    fun pair(c: Context, code: String, onDone: (Boolean, String) -> Unit) {
        val app = c.applicationContext
        Thread {
            val r = try { key(app)
                if (android.os.Build.VERSION.SDK_INT < 30) throw IOException("сопряжение кодом — с Android 11; на Android 10 — adb по сети (порт 5555), кнопка «Подключить»")
                val digits = code.filter(Char::isDigit); if (digits.length != 6) throw IOException("нужен код из 6 цифр")
                val pt = find(app, "_adb-tls-pairing._tcp", 6000) ?: throw IOException("не вижу окно сопряжения: открой «Подключить устройство с кодом» и не закрывай его")
                AdbPair.pair("127.0.0.1", pt, digits, keyName())
                prefs(app).edit().putBoolean("paired", true).putBoolean("auto", true).apply(); "сопряжено" }
            catch (e: Throwable) { "✖ " + (e.message ?: e.javaClass.simpleName) }
            Engine.note("adb: сопряжение — $r")
            if (r == "сопряжено") { Thread.sleep(1500); connect(app, true) { ok, s -> onDone(ok, if (ok) "✔ Сопряжено и подключено" else "✔ Сопряжено. Подключение: $s") } }
            else onDone(false, r)
        }.start()
    }

    /** Найти порт службы mDNS на этом устройстве (по своим адресам; одна служба — берём её). */
    fun find(c: Context, type: String, waitMs: Long): Int? {
        val nsd = c.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return null
        val found = java.util.concurrent.LinkedBlockingQueue<NsdServiceInfo>(); val res = java.util.concurrent.LinkedBlockingQueue<NsdServiceInfo>()
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String?) {}; override fun onDiscoveryStopped(t: String?) {}
            override fun onStartDiscoveryFailed(t: String?, e: Int) {}; override fun onStopDiscoveryFailed(t: String?, e: Int) {}
            override fun onServiceFound(s: NsdServiceInfo) { found.offer(s) }; override fun onServiceLost(s: NsdServiceInfo?) {} }
        runCatching { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, l) }.onFailure { return null }
        val mine = runCatching { NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }.map { it.hostAddress?.substringBefore('%') }.toSet() }.getOrDefault(emptySet())
        val until = System.currentTimeMillis() + waitMs; val all = ArrayList<NsdServiceInfo>()
        try {
            while (System.currentTimeMillis() < until) {
                val s = found.poll(300, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
                @Suppress("DEPRECATION") nsd.resolveService(s, object : NsdManager.ResolveListener { override fun onResolveFailed(x: NsdServiceInfo?, e: Int) {}; override fun onServiceResolved(x: NsdServiceInfo) { res.offer(x) } })
                val r = res.poll(2500, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
                all.add(r); @Suppress("DEPRECATION") val ha = r.host?.hostAddress?.substringBefore('%')
                if (ha != null && ha in mine) return r.port
            }
        } finally { runCatching { nsd.stopServiceDiscovery(l) } }
        return all.singleOrNull()?.port
    }
}
