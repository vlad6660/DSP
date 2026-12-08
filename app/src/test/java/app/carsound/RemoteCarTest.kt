package app.carsound

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.Socket

/** Пульт машины: телефон видит, что умеет магнитола (чип); связь пропала — настраивать можно, изменения уходят сами при подключении. */
@RunWith(RobolectricTestRunner::class)
class RemoteCarTest {
    @Test fun carRemote() {
        val a = org.robolectric.RuntimeEnvironment.getApplication(); Engine.init(a); Remote.runMain = { it.run() }
        a.getSharedPreferences("remote", 0).edit().clear().commit(); a.getSharedPreferences("learn", 0).edit().clear().commit()
        val got = java.util.concurrent.LinkedBlockingQueue<JSONObject>()
        val ss = java.net.ServerSocket(); ss.reuseAddress = true; ss.bind(java.net.InetSocketAddress(Remote.PORT))
        val socks = java.util.concurrent.CopyOnWriteArrayList<Socket>()
        // «магнитола»: на hello — paired + state с возможностями чипа; дальше копит, что прислал телефон
        Thread { runCatching { while (!ss.isClosed) { val s = ss.accept(); socks.add(s); Thread { runCatching { val r = s.getInputStream().bufferedReader(); val o = s.getOutputStream()
            while (true) { val l = r.readLine() ?: break; val m = JSONObject(l); got.offer(m)
                if (m.optString("t") == "hello") { o.write((JSONObject().put("t", "paired").put("name", "TS18").toString() + "\n").toByteArray())
                    val st = JSONObject().put("ogain", 1.0).put("_caps", JSONObject().put("ak", true).put("kinds", org.json.JSONArray(listOf("eq", "bb", "ld", "dly"))).put("dly", true).put("hd", true).put("chip", "AK7604"))
                    o.write((JSONObject().put("t", "state").put("p", st).toString() + "\n").toByteArray()); o.flush() } } } }.start() } } }.start()
        Remote.testHost = "127.0.0.1"
        try {
            Engine.p.outGainDb = 0.0; var ok: Boolean? = null
            Remote.connect(a, "123456", true) { ok = it }
            val t0 = System.currentTimeMillis(); while (ok == null && System.currentTimeMillis() - t0 < 15000) { Thread.sleep(50) }
            assertEquals(true, ok); assertEquals("wifi", Remote.link)
            assertEquals(1.0, Engine.p.outGainDb, 1e-9)
            // телефон видит чип магнитолы
            assertTrue(Remote.hostAk); assertTrue(Ak7604.active(a)); assertTrue("eq" in DspLearn.chipKinds(a)); assertTrue("eq" in Engine.p.huChip); assertTrue(Engine.p.huDly)
            // связь пропала (магнитолу выключили)
            for (s in socks) s.close(); socks.clear()
            val t1 = System.currentTimeMillis(); while (Remote.link.isNotEmpty() && System.currentTimeMillis() - t1 < 5000) Thread.sleep(50)
            assertTrue(Remote.link.isEmpty()); assertTrue(Remote.isClient())
            // дома, без связи: настроили
            Engine.p.outGainDb = 2.5; Engine.changed(); assertTrue(Remote.pend)
            assertTrue(a.getSharedPreferences("remote", 0).getString("cstate", "")!!.contains("2.5"))
            // магнитола снова на месте — телефон сам подключился и отправил своё
            got.clear(); val t2 = System.currentTimeMillis(); var full: JSONObject? = null
            while (full == null && System.currentTimeMillis() - t2 < 20000) { val m = got.poll(200, java.util.concurrent.TimeUnit.MILLISECONDS); if (m?.optString("t") == "full") full = m }
            assertTrue("телефон не отправил изменения", full != null); assertEquals(2.5, full!!.getJSONObject("p").getDouble("ogain"), 1e-9)
            val t3 = System.currentTimeMillis(); while (Remote.pend && System.currentTimeMillis() - t3 < 3000) Thread.sleep(50)
            assertTrue(!Remote.pend); assertEquals("wifi", Remote.link)
            Remote.stop(a, true); assertTrue(Remote.role.isEmpty()); assertEquals(0.0, Engine.p.outGainDb, 1e-9); assertTrue(!Ak7604.active(a) || Ak7604.present(a))
        } finally { Remote.testHost = null; runCatching { ss.close() }; Remote.stop(a); Remote.runMain = null }
    }
}
