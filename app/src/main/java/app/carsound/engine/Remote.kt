package app.carsound

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.UUID

/**
 * Пульт: настройки магнитолы — с телефона.
 *  • Магнитола («хост») показывает код из 6 цифр и ждёт телефон.
 *  • Телефон («пульт») вводит код — получает настройки магнитолы (или отправляет свои — на выбор) и дальше всё, что двигаешь
 *    на телефоне, сразу меняет звук в машине. Сам телефон звук при этом не обрабатывает.
 * Связь, по очереди: одна Wi-Fi сеть (точка доступа магнитолы или телефона) — напрямую, мгновенно;
 * Bluetooth (если телефон с магнитолой сопряжены и у магнитолы обычный Bluetooth Android);
 * интернет через сайт (у магнитолы свой 4G) — с задержкой ~1–2 с.
 * Сообщения — строки JSON: hello / state / set / full / bye.
 */
object Remote {
    const val PORT = 47321
    const val SITE = "https://dsp-car.vercel.app/api/remote"
    val BT_UUID: UUID = UUID.fromString("6d1f8a2e-3c55-4b7e-9a51-0dc0a0d5b2f1")
    /** Только этого устройства (служебные отметки, свои пресеты, автозапуск) — пультом не передаются вовсе. */
    val LOCAL_KEYS = setOf("asd", "pin", "sxBad", "lpBad", "sxBad2", "lpBad2", "sxOk", "lpOk", "dirSnap", "dirRes", "dspMig", "appPre", "volP", "profCar", "profHp")
    /** Состояние магнитолы, у которого есть последствия (режим, «Прямое управление»), и её замеры: пульт их показывает,
     *  а меняет — командой (HuCtl), как кнопкой на магнитоле. Сам телефон их не шлёт. */
    val HOST_KEYS = setOf("mode", "dir", "qRes", "lvp", "lve")
    /** Звук самой магнитолы (буфер, эффекты Android, петля, цепляемые приложения, запас под EQ чипа, автозапуск): пульт меняет
     *  их как обычно, но «Отправить мои настройки на магнитолу» их не трогает — у телефона они свои. */
    val HU_KEYS = setOf("buf", "glob", "afx", "forced", "lout", "lvm", "chipHd", "auto")
    private val main = Handler(Looper.getMainLooper())
    /** Для тестов: выполнять «в главном потоке» сразу. */
    @Volatile var runMain: ((Runnable) -> Unit)? = null
    private fun post(r: () -> Unit) { val x = Runnable(r); runMain?.invoke(x) ?: main.post(x) }

    // ───────────── общее состояние ─────────────
    @Volatile var role = ""            // "" — выкл, "host" — магнитола, "client" — пульт
    @Volatile var code = ""
    @Volatile var link = ""            // как связаны сейчас: wifi / bt / net / ""
    @Volatile var status = ""
    @Volatile var peer = ""            // кто на той стороне
    var onUi: (() -> Unit)? = null
    private fun ui() = post { onUi?.invoke() }
    private fun say(s: String) { status = s; ui() }

    // ── привязка: телефон и магнитола помнят друг друга ──
    private fun pr(ctx: Context) = ctx.getSharedPreferences("remote", 0)
    /** Свой постоянный номер устройства (по нему магнитола узнаёт телефон). */
    fun myId(ctx: Context): String = pr(ctx).getString("cid", null) ?: UUID.randomUUID().toString().also { pr(ctx).edit().putString("cid", it).apply() }
    /** Магнитола: привязанные телефоны [{id, name}]. */
    fun paired(ctx: Context): JSONArray = runCatching { JSONArray(pr(ctx).getString("paired", "[]")) }.getOrDefault(JSONArray())
    private fun isPaired(ctx: Context, id: String) = (0 until paired(ctx).length()).any { paired(ctx).optJSONObject(it)?.optString("id") == id }
    private fun revoked(ctx: Context) = pr(ctx).getStringSet("revoked", emptySet()) ?: emptySet()
    private fun addPaired(ctx: Context, id: String, name: String) { if (isPaired(ctx, id)) return; val a = paired(ctx); a.put(JSONObject().put("id", id).put("name", name).put("at", System.currentTimeMillis()))
        pr(ctx).edit().putString("paired", a.toString()).putStringSet("revoked", revoked(ctx) - id).apply() }
    /** Магнитола: отвязать телефон — сам он больше не подключится (только если снова ввести код). */
    fun unpair(ctx: Context, id: String) { val a = paired(ctx); val b = JSONArray(); for (i in 0 until a.length()) a.optJSONObject(i)?.let { if (it.optString("id") != id) b.put(it) }
        pr(ctx).edit().putString("paired", b.toString()).putStringSet("revoked", revoked(ctx) + id).apply(); kick.add(id) }
    private val kick = java.util.concurrent.CopyOnWriteArraySet<String>()
    /** Телефон: привязанная магнитола {code, name} или null. */
    fun hu(ctx: Context): JSONObject? = pr(ctx).getString("hu", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
    /** Телефон: отвязать магнитолу (и сказать ей об этом, если на связи). */
    fun forget(ctx: Context) { if (role == "client" && link.isNotEmpty()) { val m = JSONObject().put("t", "unpair").put("id", myId(ctx)); if (link == "net") Thread { http("POST", JSONObject().put("op", "cmd").put("code", code).put("msg", m.toString())) }.start() else cOut?.let { o -> Thread { send(o, m) }.start() } }
        pr(ctx).edit().remove("hu").putBoolean("wasOn", false).apply(); main.postDelayed({ stop(ctx) }, 300) }
    private lateinit var appCtx: Context

    /** Что уходит другой стороне. own — телефон отправляет свои собственные настройки (без звука самой магнитолы). */
    fun syncJson(p: Params, own: Boolean = false): JSONObject { val o = p.toJson(); for (k in LOCAL_KEYS) o.remove(k)
        if (role != "host") for (k in HOST_KEYS) o.remove(k)
        if (own) for (k in HU_KEYS) o.remove(k)
        // магнитола: что умеет и в каком состоянии её звук — телефон-пульт показывает её экраны как есть (Dev)
        if (role == "host") runCatching { o.put("_caps", Dev.collect(appCtx, p)) }; return o }
    /** Принять настройки с другой стороны: только звуковые и машинные, своё (режим, буфер, петля) не трогаем. */
    fun applyIn(p: Params, o: JSONObject) { val cur = p.toJson(); val ks = o.keys()
        while (ks.hasNext()) { val k = ks.next(); if (k in LOCAL_KEYS || k.startsWith("_") || (role == "host" && k in HOST_KEYS)) continue; cur.put(k, o.get(k)) }
        val listen = o.optString("lis", p.listen); runCatching { p.fromJson(cur) }; if (p.listen != listen) p.setListen(listen)
        // пульт: возможности и режим магнитолы — как у неё (EQ чипом, бас-буст/Loudness чипом, задержки чипом, «Прямое управление»), а не телефона
        if (role == "client") { o.optJSONObject("_caps")?.let { hostCaps = it }; hostCaps?.let { c -> mirror(p, c) } } }
    /** Пульт: то, что магнитола сообщает о себе, — в настройки на экране телефона (старая магнитола режим в настройках не шлёт). */
    private fun mirror(p: Params, c: JSONObject) { p.huChip = hostKinds; p.huDly = c.optBoolean("dly"); Ak7604.on = hostAk
        c.optString("mode").takeIf { it.isNotEmpty() }?.let { m -> runCatching { p.mode = Mode.valueOf(m) } }; if (c.has("dir")) p.direct = c.optBoolean("dir") }

    // ───────────── магнитола (хост) ─────────────
    private var server: ServerSocket? = null; private var bt: android.bluetooth.BluetoothServerSocket? = null
    private val clients = java.util.concurrent.CopyOnWriteArrayList<OutputStream>()
    private var nsd: android.net.nsd.NsdManager.RegistrationListener? = null
    @Volatile private var netUntil = 0L; @Volatile private var hostVer = 0
    private var lastSent = ""
    fun newCode() = (100000 + java.security.SecureRandom().nextInt(900000)).toString()

    /** Включить ожидание пульта на магнитоле. net — ждать и через интернет (сайт), минут. */
    fun startHost(ctx: Context, netMinutes: Int = 15) {
        stop(ctx); appCtx = ctx.applicationContext; role = "host"; ctx.getSharedPreferences("remote", 0).edit().putBoolean("hostAuto", true).apply(); if (code.isEmpty()) code = ctx.getSharedPreferences("remote", 0).getString("code", null) ?: newCode().also { ctx.getSharedPreferences("remote", 0).edit().putString("code", it).apply() }
        say(L.t("Жду телефон…"))
        // Wi-Fi: сервер + объявление в сети
        Thread { runCatching { val ss = ServerSocket(); ss.reuseAddress = true; ss.bind(InetSocketAddress(PORT)); server = ss
            while (role == "host" && !ss.isClosed) { val s = ss.accept()
                // не больше 16 соединений, ещё не назвавших код: иначе любой в той же Wi-Fi мог открыть тысячи «пустых» соединений (по потоку на каждое)
                if (preAuth.incrementAndGet() > 16) { preAuth.decrementAndGet(); runCatching { s.close() }; continue }
                runCatching { s.soTimeout = 20000 }   // молчит 20 с до кода — закрыть; после кода связь постоянная
                Thread { var counted = true
                    try { serve(s.getInputStream(), s.getOutputStream(), "wifi", s.inetAddress.hostAddress ?: "") { runCatching { s.soTimeout = 0 }; if (counted) { counted = false; preAuth.decrementAndGet() } } }
                    finally { if (counted) preAuth.decrementAndGet(); runCatching { s.close() } } }.start() } } }.start()
        runCatching { val nm = ctx.getSystemService(android.net.nsd.NsdManager::class.java)
            val info = android.net.nsd.NsdServiceInfo().apply { serviceName = "DSP-$code"; serviceType = "_dspcar._tcp."; port = PORT }
            val l = object : android.net.nsd.NsdManager.RegistrationListener { override fun onServiceRegistered(i: android.net.nsd.NsdServiceInfo) {}; override fun onRegistrationFailed(i: android.net.nsd.NsdServiceInfo, e: Int) {}
                override fun onServiceUnregistered(i: android.net.nsd.NsdServiceInfo) {}; override fun onUnregistrationFailed(i: android.net.nsd.NsdServiceInfo, e: Int) {} }
            nm.registerService(info, android.net.nsd.NsdManager.PROTOCOL_DNS_SD, l); nsd = l }
        // Bluetooth (если у магнитолы обычный Bluetooth Android)
        Thread { runCatching { val ad = ctx.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter ?: return@runCatching
            @Suppress("MissingPermission") val ss = ad.listenUsingInsecureRfcommWithServiceRecord("DSP пульт", BT_UUID); bt = ss
            while (role == "host") { val s = ss.accept() ?: break; Thread { @Suppress("MissingPermission") serve(s.inputStream, s.outputStream, "bt", runCatching { s.remoteDevice.name }.getOrNull() ?: "") }.start() } } }.start()
        // интернет: сайт держит очередь команд, магнитола забирает её (часто — пока пульт на связи, редко — пока ждёт)
        netUntil = if (netMinutes > 0) System.currentTimeMillis() + netMinutes * 60_000L else 0L; netForever = netMinutes > 0; hostGen++
        if (netMinutes > 0) Thread { netHost() }.start()
        val my = hostGen; Thread { while (role == "host" && my == hostGen) { runCatching { Thread.sleep(2500) }; if (clients.isNotEmpty() || link == "net") post { runCatching { hostChanged() } } } }.start()
    }
    private val preAuth = java.util.concurrent.atomic.AtomicInteger(0)
    /** Строка не длиннее max: раньше одна бесконечная строка без перевода (до проверки кода) забивала память и закрывала приложение. */
    private fun readLineMax(r: BufferedReader, max: Int = 4 shl 20): String? { val sb = StringBuilder()
        while (true) { val c = r.read(); if (c < 0) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) return sb.toString(); if (c == '\r'.code) continue
            if (sb.length >= max) throw java.io.IOException("слишком длинная строка"); sb.append(c.toChar()) } }
    private fun serve(inp: java.io.InputStream, out: OutputStream, how: String, who: String, onAuth: (() -> Unit)? = null) {
        val r = BufferedReader(InputStreamReader(inp, Charsets.UTF_8)); var ok = false
        try { while (role == "host") { val line = readLineMax(r, if (ok) 4 shl 20 else 64 shl 10) ?: break; val m = runCatching { JSONObject(line) }.getOrNull() ?: continue
            if (!ok) { val id = m.optString("id"); val fresh = m.optBoolean("fresh", false)
                val allow = m.optString("t") == "hello" && id.isNotEmpty() && (isPaired(appCtx, id) || (m.optString("code") == code && (fresh || id !in revoked(appCtx))))
                // подбор кода по Wi-Fi: после 10 неверных кодов за 10 мин новых телефонов не пускаем 10 мин (привязанные — как всегда)
                val locked = !isPaired(appCtx, id) && System.currentTimeMillis() < lockUntil
                if (allow && !locked) { ok = true; onAuth?.invoke(); addPaired(appCtx, id, m.optString("who", who)); kick.remove(id); clients.add(out); cHow[out] = how; link = how; peer = m.optString("who", who); say(L.t("Телефон на связи") + " (" + linkName(how) + ")")
                    send(out, JSONObject().put("t", "paired").put("name", android.os.Build.MODEL).put("code", code))
                    send(out, JSONObject().put("t", "state").put("p", syncJson(Engine.p)).put("v", ++hostVer)) }
                else { if (!locked) badCode(); runCatching { Thread.sleep(700) }; send(out, JSONObject().put("t", "err").put("m", "code")); break }; continue }
            if (m.optString("id").let { it.isNotEmpty() && it in kick }) break
            handle(m, out) } } catch (_: Exception) {}
        clients.remove(out); cHow.remove(out); runCatching { inp.close(); out.close() }
        // телефон подключался сразу двумя путями (Wi-Fi и Bluetooth) и лишний закрыл — подпись связи — по оставшемуся
        if (clients.isEmpty() && link == how) { link = ""; say(L.t("Жду телефон…")) } else if (clients.isNotEmpty() && link == how) { cHow[clients.last()]?.let { link = it; say(L.t("Телефон на связи") + " (" + linkName(it) + ")") } } }
    private val cHow = java.util.concurrent.ConcurrentHashMap<OutputStream, String>()
    @Volatile private var lockUntil = 0L; private val bad = ArrayDeque<Long>()
    @Synchronized private fun badCode() { val now = System.currentTimeMillis(); bad.addLast(now); while (bad.isNotEmpty() && now - bad.first() > 600_000L) bad.removeFirst()
        if (bad.size >= 10) { lockUntil = now + 600_000L; bad.clear() } }
    private fun handle(m: JSONObject, from: OutputStream?) { when (m.optString("t")) {
        "unpair" -> m.optString("id").takeIf { it.isNotEmpty() }?.let { id -> post { unpair(appCtx, id); ui() } }
        // команда пульта — в потоке интерфейса с подстраховкой: испорченное сообщение не закрывает приложение (и звук)
        "set", "full" -> { val p = m.optJSONObject("p") ?: return; val full = m.optString("t") == "full"
            post { runCatching { val b = Engine.p.toJson(); applyIn(Engine.p, p); lastSent = syncJson(Engine.p).toString(); Engine.changed(); HuCtl.afterSet(appCtx, b)
                // всё сразу (подключение, «Отправить мои») — телефону в ответ всё, что есть у магнитолы (режим, её звук, возможности)
                if (full) hostChanged(true) else hostChanged(); ui() }.onFailure { NoCrash.soft("пульт", it) } } }
        // действие с пульта (режим, «Прямое управление», выходы, чип…) — как нажатие на самой магнитоле
        "cmd" -> { val c = m.optString("c"); val v = m.opt("v"); post { runCatching { HuCtl.run(appCtx, c, v); hostChanged(); ui() }.onFailure { NoCrash.soft("пульт", it) } } }
        "get" -> from?.let { send(it, JSONObject().put("t", "state").put("p", syncJson(Engine.p)).put("v", ++hostVer)) } } }
    private fun send(o: OutputStream, m: JSONObject) = runCatching { synchronized(o) { o.write((m.toString() + "\n").toByteArray(Charsets.UTF_8)); o.flush() } }
    /** Настройки магнитолы поменялись (на самой магнитоле) — показать пульту. */
    fun hostChanged(force: Boolean = false) { if (role != "host") return; val s = syncJson(Engine.p).toString(); if (s == lastSent && !force) return; lastSent = s
        val m = JSONObject().put("t", "state").put("p", JSONObject(s)).put("v", ++hostVer); for (c in clients) send(c, m)
        if (System.currentTimeMillis() < netUntil || link == "net" || netForever) netPostSoon() }
    // на сайт — не чаще раза в 1,5 с (ползунок тянут — раньше уходил запрос на каждый шаг), последнее состояние
    @Volatile private var netPostAt = 0L; private val netPostPend = java.util.concurrent.atomic.AtomicBoolean(false)
    private fun netPostSoon() { if (!netPostPend.compareAndSet(false, true)) return
        main.postDelayed({ Thread { netPostPend.set(false); netPostAt = System.currentTimeMillis(); if (role == "host") http("POST", JSONObject().put("op", "host").put("code", code).put("state", syncJson(Engine.p)).put("v", hostVer)) }.start() },
            maxOf(0L, 1500 - (System.currentTimeMillis() - netPostAt))) }
    /** Интернет: первые минуты (и после каждого телефона) — опрос раз в 5 с; потом — раз в минуту, сколько угодно (раньше через
     *  15 минут ожидание кончалось, и телефон потом не мог подключиться через интернет вовсе); телефон на связи — раз в 1,2 с.
     *  Редкий опрос — лёгкий («wait»: на связи ли телефон и есть ли команды), полный — только когда есть что забрать. */
    private fun netHost() {
        fun post() = http("POST", JSONObject().put("op", "host").put("code", code).put("state", syncJson(Engine.p)).put("v", ++hostVer))
        post(); var posted = System.currentTimeMillis()
        var alive = false; val my = hostGen
        while (role == "host" && my == hostGen && (netForever || System.currentTimeMillis() < netUntil || alive)) {
            val fast = alive || System.currentTimeMillis() < netUntil
            // настройки на сайте живут сутки — обновить раз в 6 часов, иначе телефон через сутки «не находит» магнитолу
            if (System.currentTimeMillis() - posted > 6 * 3600_000L) { post(); posted = System.currentTimeMillis() }
            if (!fast) { val w = http("GET", null, "?op=wait&code=$code")
                if (w != null && !w.optBoolean("alive", false) && w.optInt("n", 0) == 0) { Thread.sleep(60_000); continue } }
            val r = http("GET", null, "?op=poll&code=$code")
            if (r != null) { alive = r.optBoolean("alive", false); val q = r.optJSONArray("q") ?: JSONArray()
                if (alive && link != "net" && clients.isEmpty()) { link = "net"; say(L.t("Телефон на связи") + " (" + linkName("net") + ")") }
                if (!alive && link == "net") { link = ""; say(L.t("Жду телефон…")) }
                for (i in 0 until q.length()) runCatching { JSONObject(q.getString(i)) }.getOrNull()?.let { m ->
                    // через интернет: свой телефон (привязан) или новый с кодом; отвязанный — только с кодом, введённым заново
                    val id = m.optString("id"); val fresh = m.optBoolean("fresh", false)
                    if (id.isEmpty() || !(isPaired(appCtx, id) || fresh || id !in revoked(appCtx))) return@let
                    if (m.optString("t") != "unpair") addPaired(appCtx, id, m.optString("who", "")); if (id in kick && !fresh) return@let
                    if (m.optString("t") == "get") http("POST", JSONObject().put("op", "host").put("code", code).put("state", syncJson(Engine.p)).put("v", ++hostVer)) else handle(m, null) } }
            if (alive) netUntil = maxOf(netUntil, System.currentTimeMillis() + 5 * 60_000L)   // телефон был — ещё 5 минут опрашивать часто
            Thread.sleep(if (alive) 1200 else if (fast) 5000 else 60_000) }
        if (link == "net") link = "" }
    /** Ждать через интернет всё время (переключатель «Ждать и через интернет»), а не только первые 15 минут. */
    @Volatile private var netForever = false; @Volatile private var hostGen = 0

    // ───────────── телефон (пульт) ─────────────
    // «Пульт машины»: телефон привязан к магнитоле и помнит её профиль (настройки и что умеет её чип). Нет связи — настраивать
    // всё равно можно (дома): изменения копятся и уходят в машину сами, как только магнитола появится (Wi-Fi, Bluetooth, интернет).
    // Связь ищется сразу всеми путями (раньше — по очереди: 4 с ожидания Wi-Fi, потом Bluetooth по всем сопряжённым устройствам
    // до 10 с на каждое, и только потом интернет — через интернет подключение шло минутами). Пропала — переподключается сам.
    private var cOut: OutputStream? = null; private var cSock: java.io.Closeable? = null
    @Volatile private var cVer = 0; private var mine: String? = null; private var sent = ""; private var cid = ""; private var fr = true
    /** Что умеет магнитола (присылает она сама): чип AK7604, регуляторы чипа (eq, bb, ld, …), задержки чипом, название. */
    @Volatile var hostCaps: JSONObject? = null
    val hostAk: Boolean get() = hostCaps?.optBoolean("ak") == true
    val hostKinds: Set<String> get() = hostCaps?.optJSONArray("kinds")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() } ?: emptySet()
    /** Телефон: есть изменения, которые ещё не ушли в машину (настраивали без связи). */
    @Volatile var pend = false
    @Volatile private var joining = false; @Volatile private var joinerOn = false; @Volatile private var gen = 0
    @Volatile private var quiet = false
    /** Подключиться к магнитоле. take=true — взять настройки магнитолы; false — отправить на магнитолу свои. */
    fun connect(ctx: Context, c: String, take: Boolean, fresh: Boolean = true, done: (Boolean) -> Unit) {
        stop(ctx); appCtx = ctx.applicationContext; role = "client"; code = c.filter { it.isDigit() }; cid = myId(ctx); fr = fresh; say(L.t("Ищу магнитолу…"))
        mine = Engine.p.toJson().toString()     // свои настройки телефона — вернутся при отключении
        pend = !take; own = !take; val known = hu(ctx)?.optString("code") == code
        pr(ctx).edit().putString("last", code).putString("mine", mine).remove("cstate").putBoolean("pend", pend).apply()
        Thread {
            val ok = join(ctx, full = true)
            if (ok) pr(ctx).edit().putBoolean("wasOn", true).putString("hu", JSONObject().put("code", code).put("name", (hu(ctx)?.optString("name") ?: "").ifEmpty { peer.ifEmpty { L.t("Магнитола") } }).toString()).apply()
            if (!ok) { if (known && !fresh) { say(offText()); startJoiner(ctx) }   // своя магнитола: ждать её дальше, настраивать можно
                else { role = ""; say(L.t("Магнитола не найдена. Проверь код, и что на магнитоле открыто «Пульт» (а для связи по интернету — что у обоих есть интернет).")) } }
            post { done(ok) } }.start()
    }
    private fun offText() = L.t("Нет связи с магнитолой — подключусь сам, как только она появится.") + " " + L.t(if (pend) "Изменения сохранены — уйдут в машину при подключении." else "Можно настраивать — изменения уйдут в машину при подключении.")
    private class Conn(val how: String, val sock: java.io.Closeable?, val out: OutputStream?, val r: BufferedReader?, val state: JSONObject, val v: Int = 0)
    /** Связь всеми путями сразу; Wi-Fi (быстрее всех) ждём до 3,5 с, иначе — кто первый. full — ещё и Bluetooth по всем сопряжённым. */
    private fun join(ctx: Context, full: Boolean): Boolean {
        if (joining) return false; joining = true
        try {
            val take = !pend; val my = ++gen; val q = java.util.concurrent.LinkedBlockingQueue<Any>(); val t0 = System.currentTimeMillis()
            val tries = listOf<() -> Conn?>({ openWifi(ctx, take) }, { openBt(ctx, take, full) }, { openNet() })
            for (f in tries) Thread { q.offer(runCatching { f() }.getOrNull() ?: "none") }.start()
            var got: Conn? = null; var best: Conn? = null; var left = tries.size
            while (left > 0 && got == null) { val wait = if (best != null) maxOf(1L, 3500 - (System.currentTimeMillis() - t0)) else 25_000L
                val x = q.poll(wait, java.util.concurrent.TimeUnit.MILLISECONDS)
                if (x == null) { if (best != null) got = best; break }
                left--; if (x !is Conn) continue
                if (x.how == "wifi") { best?.let { close(it) }; got = x } else if (best == null) best = x else close(x) }
            if (got == null) got = best
            // опоздавшие — закрыть
            if (left > 0) Thread { repeat(left) { val x = q.poll(30, java.util.concurrent.TimeUnit.SECONDS); if (x is Conn && x !== got) close(x) } }.start()
            val c = got ?: return false
            if (role != "client" || my != gen) { close(c); return false }
            install(ctx, c, take); return true
        } finally { joining = false } }
    private fun close(c: Conn) { runCatching { c.sock?.close() } }
    private fun install(ctx: Context, c: Conn, take: Boolean) {
        cSock = c.sock; cOut = c.out; link = c.how; say(L.t("На связи с магнитолой") + " (" + linkName(c.how) + ")")
        c.state.optJSONObject("_caps")?.let { hostCaps = it; seenSay = it.optInt("sayN"); pr(ctx).edit().putString("caps", it.toString()).apply() }
        if (take) post { quiet = true; applyIn(Engine.p, c.state); quiet = false; sent = syncJson(Engine.p).toString(); saveC(); Engine.changed(false); ui() }
        else { sent = syncJson(Engine.p).toString(); pend = false; pr(ctx).edit().putBoolean("pend", false).apply() }
        if (c.how == "net") { cVer = c.v
            if (take) http("POST", JSONObject().put("op", "cmd").put("code", code).put("msg", JSONObject().put("t", "hello").put("id", cid).put("fresh", fr).put("who", android.os.Build.MODEL).toString()))
            else http("POST", JSONObject().put("op", "cmd").put("code", code).put("msg", JSONObject().put("t", "full").put("id", cid).put("fresh", fr).put("who", android.os.Build.MODEL).put("p", syncJson(Engine.p, own)).toString()))
            val my = gen
            Thread { var miss = 0
                while (role == "client" && link == "net" && my == gen) { Thread.sleep(2000)
                    val x = http("GET", null, "?op=state&code=$code&v=$cVer&alive=1")
                    if (x == null) { if (++miss > 5) { lost(ctx, "net"); break }; continue }; miss = 0
                    val v = x.optInt("v", cVer); val s = x.optJSONObject("state")
                    if (s != null && v > cVer) { cVer = v; post { if (syncJson(Engine.p).toString() == sent) { onState(s) } } } } }.start()
        } else { val r = c.r ?: return; val my = gen
            Thread { try { while (role == "client" && my == gen) { val l = r.readLine() ?: break; val x = runCatching { JSONObject(l) }.getOrNull() ?: continue
                    if (x.optString("t") == "state") post { onState(x.optJSONObject("p") ?: JSONObject()) } } } catch (_: Exception) {}
                if (my == gen) lost(ctx, c.how) }.start() }
        own = false; flushCmds(ctx) }
    private fun onState(s0: JSONObject) { val s = JSONObject(s0.toString())
        s.optJSONObject("_caps")?.let { hostCaps = it; runCatching { pr(appCtx).edit().putString("caps", it.toString()).apply() }
            // магнитола что-то сказала в ответ на команду (или на своём экране) — показать и здесь
            val n = it.optInt("sayN"); if (n > seenSay) it.optString("sayT").takeIf { t -> t.isNotEmpty() }?.let { t -> onSay?.invoke(L.t(t)) }; seenSay = n }
        // только что подвинутое на телефоне — не откатывать старым ответом магнитолы (он мог уйти раньше, чем дошло новое)
        val now = System.currentTimeMillis(); for ((k, v) in recent) if (now - v.first < 1500) s.put(k, v.second) else recent.remove(k)
        quiet = true; applyIn(Engine.p, s); quiet = false; sent = syncJson(Engine.p).toString(); saveC(); Engine.changed(false); ui() }
    /** Текущий профиль машины на телефоне — переживает перезапуск приложения (настраивали без связи). */
    private fun saveC() { runCatching { pr(appCtx).edit().putString("cstate", Engine.p.toJson().toString()).putBoolean("pend", pend).apply() } }
    private fun lost(ctx: Context, how: String) { if (role != "client" || link != how) return
        link = ""; runCatching { cSock?.close() }; cSock = null; cOut = null; say(offText()); startJoiner(ctx) }
    /** Ждать магнитолу и подключиться самому: через 3 с, потом реже (до 30 с между попытками). */
    private fun startJoiner(ctx: Context) { if (joinerOn) return; joinerOn = true
        Thread { var d = 3000L
            try { while (role == "client" && link.isEmpty()) { Thread.sleep(d); if (role != "client" || link.isNotEmpty()) break
                    if (join(ctx, full = false)) break; d = minOf(30_000L, d * 2) } } catch (_: InterruptedException) {} finally { joinerOn = false } }.start() }
    private fun hello(o: OutputStream, take: Boolean) { send(o, JSONObject().put("t", "hello").put("code", code).put("id", cid).put("fresh", fr).put("who", android.os.Build.MODEL))
        if (!take) send(o, JSONObject().put("t", "full").put("p", syncJson(Engine.p, own))) }
    /** Ответ магнитолы на hello: «paired» (имя), затем «state». null — не пустили. */
    private fun firstState(r: BufferedReader): JSONObject? { var first = runCatching { r.readLine() }.getOrNull() ?: return null
        runCatching { JSONObject(first) }.getOrNull()?.takeIf { it.optString("t") == "paired" }?.let { pm -> peer = pm.optString("name"); first = runCatching { r.readLine() }.getOrNull() ?: return null }
        val m = runCatching { JSONObject(first) }.getOrNull() ?: return null; return if (m.optString("t") == "state") (m.optJSONObject("p") ?: JSONObject()) else null }
    private fun openWifi(ctx: Context, take: Boolean): Conn? {
        val host = findNsd(ctx) ?: return null
        val s = Socket(); return runCatching { s.connect(InetSocketAddress(host, PORT), 2500); hello(s.getOutputStream(), take)
            val r = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8)); val st = firstState(r) ?: run { s.close(); return null }
            Conn("wifi", s, s.getOutputStream(), r, st) }.getOrElse { runCatching { s.close() }; null } }
    /** Для тестов: адрес сайта пульта (свой сервер вместо dsp-car.vercel.app). */
    @Volatile var siteUrl = SITE
    /** Для тестов: адрес магнитолы без поиска в сети и без интернета. */
    @Volatile var testHost: String? = null
    private fun findNsd(ctx: Context): String? { testHost?.let { return it }; val nm = ctx.getSystemService(android.net.nsd.NsdManager::class.java) ?: return null
        val found = java.util.concurrent.ArrayBlockingQueue<String>(1)
        val dl = object : android.net.nsd.NsdManager.DiscoveryListener {
            override fun onServiceFound(s: android.net.nsd.NsdServiceInfo) { if (s.serviceName == "DSP-$code") runCatching { @Suppress("DEPRECATION") nm.resolveService(s, object : android.net.nsd.NsdManager.ResolveListener {
                override fun onServiceResolved(r: android.net.nsd.NsdServiceInfo) { @Suppress("DEPRECATION") r.host?.hostAddress?.let { found.offer(it) } }; override fun onResolveFailed(r: android.net.nsd.NsdServiceInfo, e: Int) {} }) } }
            override fun onDiscoveryStarted(t: String) {}; override fun onDiscoveryStopped(t: String) {}; override fun onServiceLost(s: android.net.nsd.NsdServiceInfo) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) {}; override fun onStopDiscoveryFailed(t: String, e: Int) {} }
        runCatching { nm.discoverServices("_dspcar._tcp.", android.net.nsd.NsdManager.PROTOCOL_DNS_SD, dl) }.onFailure { return null }
        val h = found.poll(4, java.util.concurrent.TimeUnit.SECONDS); runCatching { nm.stopServiceDiscovery(dl) }; return h }
    /** Bluetooth: сначала магнитола, с которой уже связывались; все сопряжённые — только при ручном подключении (каждое — до 10 с). */
    @Suppress("MissingPermission")
    private fun openBt(ctx: Context, take: Boolean, all: Boolean): Conn? = runCatching {
        val ad = ctx.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter ?: return null
        if (!ad.isEnabled) return null
        val mem = pr(ctx).getString("btAddr", null); val ds = ad.bondedDevices.sortedByDescending { it.address == mem }.filter { all || it.address == mem }
        for (d in ds) { if (role != "client") return null
            val c = runCatching { val s = d.createInsecureRfcommSocketToServiceRecord(BT_UUID); s.connect(); hello(s.outputStream, take)
                val r = BufferedReader(InputStreamReader(s.inputStream, Charsets.UTF_8)); val st = firstState(r) ?: run { s.close(); null }
                st?.let { Conn("bt", s, s.outputStream, r, it) } }.getOrNull()
            if (c != null) { if (peer.isEmpty()) peer = runCatching { d.name }.getOrNull() ?: ""; pr(ctx).edit().putString("btAddr", d.address).apply(); return c } }
        null }.getOrNull()
    private fun openNet(): Conn? { if (testHost != null) return null; val r = http("GET", null, "?op=state&code=$code") ?: return null; val st = r.optJSONObject("state") ?: return null
        return Conn("net", null, null, null, st, r.optInt("v", 0)) }
    /** Телефон: настройки изменились — отправить на магнитолу только то, что поменялось. Нет связи — запомнить (уйдёт при подключении). */
    fun clientChanged() { if (role != "client" || quiet) return
        if (link.isEmpty()) { pend = true; saveC(); ui(); return }
        saveC()
        val now = syncJson(Engine.p); val was = runCatching { JSONObject(sent) }.getOrNull() ?: JSONObject(); val diff = JSONObject()
        val ks = now.keys(); while (ks.hasNext()) { val k = ks.next(); if (was.opt(k)?.toString() != now.opt(k)?.toString()) diff.put(k, now.get(k)) }
        if (diff.length() == 0) return; sent = now.toString()
        val t = System.currentTimeMillis(); val dk = diff.keys(); while (dk.hasNext()) { val k = dk.next(); recent[k] = t to diff.get(k) }
        tx(JSONObject().put("t", "set").put("id", cid).put("p", diff)) }
    /** Только что отправленное с телефона (ключ → время, значение). */
    private val recent = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Any>>()
    /** Всё, что телефон шлёт магнитоле, — по очереди, одним потоком: команда и следом настройки приходят в том же порядке. */
    private val txq = java.util.concurrent.Executors.newSingleThreadExecutor()
    private fun tx(m: JSONObject) { val net = link == "net"; val o = cOut; val c = code
        txq.execute { runCatching { if (net) http("POST", JSONObject().put("op", "cmd").put("code", c).put("msg", m.toString())) else o?.let { send(it, m) } } } }
    /** Что магнитола сказала (подсказка на её экране) — показать на телефоне. */
    @Volatile var onSay: ((String) -> Unit)? = null
    @Volatile private var seenSay = 0
    /** Телефон отправляет свои настройки (а не профиль машины): звук самой магнитолы (HU_KEYS) не трогать. */
    @Volatile private var own = false
    /** Только на связи: показать на экране магнитолы или прочитать там (проба чипа, разрешения, «Забрать из DSP»). */
    private val ONLINE = setOf("akProbe", "quadTest", "shz", "proj", "root", "import", "restore", "fytSet", "fytFlat", "fytStock", "loopRetry", "loopKick")
    /** Пульт: действие на магнитоле (режим, «Прямое управление», выходы, чип…) — как нажать там. Нет связи — уйдёт при подключении. */
    fun cmd(ctx: Context, c: String, v: Any = true) { if (role != "client") return
        if (link.isEmpty()) {
            if (c in ONLINE) { onSay?.invoke(L.t("Нет связи с магнитолой — это делается, когда она на связи.")); return }
            val q = runCatching { JSONArray(pr(ctx).getString("pcmd", "[]")) }.getOrDefault(JSONArray()); val n = JSONArray()
            for (i in 0 until q.length()) q.optJSONArray(i)?.let { if (it.optString(0) != c) n.put(it) }; n.put(JSONArray().put(c).put(v))
            pr(ctx).edit().putString("pcmd", n.toString()).apply(); pend = true; saveC(); say(offText()); ui()
            onSay?.invoke(L.t("Нет связи с магнитолой — отправлю, как только она появится.")); return }
        tx(JSONObject().put("t", "cmd").put("id", cid).put("c", c).put("v", v)) }
    /** Подключились: команды, накопленные без связи, — магнитоле (после настроек). */
    private fun flushCmds(ctx: Context) { val q = runCatching { JSONArray(pr(ctx).getString("pcmd", "[]")) }.getOrDefault(JSONArray()); if (q.length() == 0) return
        pr(ctx).edit().remove("pcmd").apply()
        for (i in 0 until q.length()) q.optJSONArray(i)?.let { tx(JSONObject().put("t", "cmd").put("id", cid).put("c", it.optString(0)).put("v", it.opt(1))) } }

    /** Отключиться. Пульт возвращает телефону его собственные настройки. */
    fun stop(ctx: Context, user: Boolean = false) {
        val was = role; if (user && was == "host") ctx.getSharedPreferences("remote", 0).edit().putBoolean("hostAuto", false).apply()
        if (user && was == "client") ctx.getSharedPreferences("remote", 0).edit().putBoolean("wasOn", false).remove("cstate").remove("pcmd").putBoolean("pend", false).apply()
        role = ""; link = ""; peer = ""; gen++; pend = false; own = false; recent.clear()
        runCatching { server?.close() }; server = null; runCatching { bt?.close() }; bt = null; clients.clear(); cHow.clear()
        nsd?.let { l -> runCatching { ctx.getSystemService(android.net.nsd.NsdManager::class.java).unregisterService(l) } }; nsd = null
        runCatching { cSock?.close() }; cSock = null; cOut = null; netUntil = 0; netForever = false; hostGen++
        if (was == "client") { val m = mine ?: ctx.getSharedPreferences("remote", 0).getString("mine", null); mine = null; hostCaps = null; Ak7604.on = false   // дальше — свой чип телефона (пересчитается)
            m?.let { runCatching { Engine.p.fromJson(JSONObject(it)) }; Engine.changed() }; ctx.getSharedPreferences("remote", 0).edit().remove("mine").apply() }
        status = ""; ui() }
    fun isClient() = role == "client"
    /** Магнитола ждала телефон до перезапуска — ждать снова (Wi-Fi, Bluetooth и интернет). Телефон: своя магнитола привязана и
     *  в прошлый раз был на связи — снова пульт машины (с её профилем и тем, что успели настроить), подключится сам. */
    fun autoStart(ctx: Context) { val pr = ctx.getSharedPreferences("remote", 0); if (role.isNotEmpty()) return
        if (pr.getBoolean("hostAuto", false)) { code = pr.getString("code", "") ?: ""; startHost(ctx, pr.getInt("net", 15)); return }
        val h = hu(ctx) ?: return; if (!pr.getBoolean("wasOn", false)) return
        resume(ctx, h.optString("code")) }
    /** Телефон: снова пульт своей магнитолы, без сброса — профиль машины из памяти, связь — сама. */
    fun resume(ctx: Context, c: String) { if (role == "client") return
        appCtx = ctx.applicationContext; role = "client"; code = c.filter { it.isDigit() }; cid = myId(ctx); fr = false; gen++
        val pr = pr(ctx); mine = pr.getString("mine", null) ?: Engine.p.toJson().toString().also { pr.edit().putString("mine", it).apply() }
        hostCaps = pr.getString("caps", null)?.let { runCatching { JSONObject(it) }.getOrNull() }; pend = pr.getBoolean("pend", false)
        // профиля машины в памяти нет — на экране пока свои настройки телефона: звук самой магнитолы ими не трогать
        own = pr.getString("cstate", null) == null
        pr.getString("cstate", null)?.let { cs -> quiet = true; runCatching { Engine.p.fromJson(JSONObject(cs)) }; hostCaps?.let { c -> mirror(Engine.p, c); seenSay = c.optInt("sayN") }; Engine.changed(false); quiet = false }
        pr.edit().putBoolean("wasOn", true).apply(); say(L.t("Ищу магнитолу…")); ui()
        Thread { if (!join(ctx, full = false)) { say(offText()); startJoiner(ctx) } }.start() }
    fun linkName(l: String) = L.t(when (l) { "wifi" -> "Wi-Fi"; "bt" -> "Bluetooth"; "net" -> "интернет"; else -> "—" })

    private fun http(method: String, body: JSONObject?, q: String = ""): JSONObject? = runCatching {
        val c = URL(siteUrl + q).openConnection() as HttpURLConnection; c.connectTimeout = 6000; c.readTimeout = 8000; c.requestMethod = method
        if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) } }
        try { if (c.responseCode != 200) null else JSONObject(c.inputStream.bufferedReader().readText()) } finally { c.disconnect() } }.getOrNull()
}
