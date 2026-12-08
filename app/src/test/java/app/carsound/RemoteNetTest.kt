package app.carsound

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Сайт пульта в памяти — те же операции, что api/remote.js (host / cmd / poll / state / wait). */
class FakeSite {
    val st = HashMap<String, String>(); val ver = HashMap<String, Int>(); val q = HashMap<String, ArrayList<String>>(); val alive = HashMap<String, Long>(); var waits = 0; var polls = 0
    private val srv = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
    val url get() = "http://127.0.0.1:" + srv.localPort + "/api/remote"
    // простой HTTP/1.1: одна просьба — одно соединение
    init { Thread { while (!srv.isClosed) { val s = runCatching { srv.accept() }.getOrNull() ?: break
            Thread { runCatching { s.use { so -> val inp = java.io.BufferedInputStream(so.getInputStream())
                fun line(): String { val sb = StringBuilder(); while (true) { val c = inp.read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) sb.append(c.toChar()) }; return sb.toString() }
                val rl = line().split(' '); var len = 0; while (true) { val h = line(); if (h.isEmpty()) break; if (h.lowercase().startsWith("content-length:")) len = h.substringAfter(':').trim().toInt() }
                val body = ByteArray(len); var got = 0; while (got < len) { val k = inp.read(body, got, len - got); if (k < 0) break; got += k }
                val path = rl.getOrElse(1) { "/" }; val r = runCatching { handle(rl[0], path.substringAfter('?', ""), String(body, Charsets.UTF_8)) }.getOrElse { 500 to JSONObject().put("err", it.toString()) }
                val out = r.second.toString().toByteArray(Charsets.UTF_8)
                so.getOutputStream().write(("HTTP/1.1 ${r.first} X\r\nContent-Type: application/json\r\nContent-Length: ${out.size}\r\nConnection: close\r\n\r\n").toByteArray() + out); so.getOutputStream().flush() } } }.start() } }.start() }
    fun stop() = srv.close()
    private fun handle(method: String, query: String, body: String): Pair<Int, JSONObject> { synchronized(this) {
        val b = if (method == "POST") JSONObject(body) else JSONObject().also { o -> query.split('&').filter { '=' in it }.forEach { kv -> o.put(kv.substringBefore('='), java.net.URLDecoder.decode(kv.substringAfter('='), "UTF-8")) } }
        val code = b.optString("code"); val op = b.optString("op"); val now = System.currentTimeMillis()
        when {
            method == "POST" && op == "host" -> { st[code] = b.getJSONObject("state").toString(); ver[code] = b.optInt("v"); return 200 to JSONObject().put("ok", 1) }
            method == "POST" && op == "cmd" -> { if (code !in ver) return 404 to JSONObject().put("err", "nohost"); q.getOrPut(code) { ArrayList() }.add(b.getString("msg")); alive[code] = now + 20000; return 200 to JSONObject().put("ok", 1) }
            op == "poll" -> { polls++; val l = q.remove(code) ?: ArrayList(); return 200 to JSONObject().put("q", JSONArray(l)).put("alive", (alive[code] ?: 0) > now) }
            op == "wait" -> { waits++; return 200 to JSONObject().put("alive", (alive[code] ?: 0) > now).put("n", q[code]?.size ?: 0) }
            op == "state" -> { val v = ver[code] ?: return 404 to JSONObject().put("err", "nohost"); if (b.has("alive")) alive[code] = now + 20000
                if (b.has("v") && b.optInt("v") >= v) return 200 to JSONObject().put("v", v); return 200 to JSONObject().put("v", v).put("state", JSONObject(st[code] ?: "{}")) }
        }
        return 400 to JSONObject().put("err", "op") } }
}

/** Пульт через интернет: телефон подключается через сайт и меняет звук; магнитола забирает команды телефона с сайта. */
@RunWith(RobolectricTestRunner::class)
class RemoteNetTest {
    private fun until(ms: Long, f: () -> Boolean): Boolean { val t = System.currentTimeMillis(); while (System.currentTimeMillis() - t < ms) { if (f()) return true; Thread.sleep(50) }; return f() }
    @Test fun phoneOverNet() {
        val a = org.robolectric.RuntimeEnvironment.getApplication(); Engine.init(a); Remote.runMain = { it.run() }; a.getSharedPreferences("remote", 0).edit().clear().commit()
        val fs = FakeSite(); Remote.siteUrl = fs.url
        try {
            fs.st["654321"] = JSONObject().put("ogain", 1.0).put("_caps", JSONObject().put("ak", true).put("kinds", JSONArray(listOf("eq")))).toString(); fs.ver["654321"] = 3
            Engine.p.outGainDb = 0.0; var ok: Boolean? = null
            Remote.connect(a, "654321", true) { ok = it }
            assertTrue(until(20000) { ok != null }); assertEquals(true, ok); assertEquals("net", Remote.link); assertEquals(1.0, Engine.p.outGainDb, 1e-9); assertTrue(Remote.hostAk)
            assertTrue("hello не пришёл", until(3000) { fs.q["654321"]?.any { JSONObject(it).optString("t") == "hello" } == true })
            // правка с телефона — команда на сайт
            Engine.p.outGainDb = 2.0; Engine.changed()
            assertTrue("правка не ушла", until(5000) { fs.q["654321"]?.any { val m = JSONObject(it); m.optString("t") == "set" && m.optJSONObject("p")?.optDouble("ogain") == 2.0 } == true })
            // магнитола поменялась сама — телефон видит
            synchronized(fs) { fs.st["654321"] = JSONObject().put("ogain", 3.0).toString(); fs.ver["654321"] = 9 }
            assertTrue("новое состояние магнитолы не пришло", until(8000) { Math.abs(Engine.p.outGainDb - 3.0) < 1e-9 })
        } finally { Remote.stop(a); Remote.siteUrl = Remote.SITE; Remote.runMain = null; fs.stop() }
    }
    @Test fun hostOverNet() {
        val a = org.robolectric.RuntimeEnvironment.getApplication(); Engine.init(a); Remote.runMain = { it.run() }; a.getSharedPreferences("remote", 0).edit().clear().commit()
        val fs = FakeSite(); Remote.siteUrl = fs.url
        try {
            Engine.p.outGainDb = 0.0; Remote.code = "111222"; Remote.startHost(a, 15)
            assertTrue("магнитола не выложила настройки", until(5000) { "111222" in fs.ver })
            assertTrue("нет возможностей магнитолы", JSONObject(fs.st["111222"]!!).has("_caps"))
            synchronized(fs) { fs.q.getOrPut("111222") { ArrayList() }.add(JSONObject().put("t", "set").put("id", "phone-x").put("fresh", true).put("who", "Pixel").put("p", JSONObject().put("ogain", 4.5)).toString()); fs.alive["111222"] = System.currentTimeMillis() + 20000 }
            assertTrue("команда телефона не применилась", until(12000) { Math.abs(Engine.p.outGainDb - 4.5) < 1e-9 })
            assertTrue(until(5000) { Remote.link == "net" })
        } finally { Remote.stop(a, true); Remote.siteUrl = Remote.SITE; Remote.runMain = null; fs.stop() }
    }
}
