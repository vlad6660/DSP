package app.carsound

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Пульт управляет магнитолой полностью: телефон показывает всё, что есть у неё (чип Topway / FYT, выученные регуляторы, режим,
 * «Прямое управление», петля, 4 канала, её приложения, её звук: буфер, запас под EQ чипа), а действия с последствиями
 * (режим, «Прямое управление», выходы, чип) отправляет командой — магнитола выполняет их как нажатие на своём экране.
 */
@RunWith(RobolectricTestRunner::class)
class RemoteFullTest {
    private fun until(ms: Long, f: () -> Boolean): Boolean { val t = System.currentTimeMillis(); while (System.currentTimeMillis() - t < ms) { if (f()) return true; Thread.sleep(30) }; return f() }
    private fun next(q: LinkedBlockingQueue<JSONObject>, ms: Long = 5000, f: (JSONObject) -> Boolean): JSONObject? { val t = System.currentTimeMillis()
        while (System.currentTimeMillis() - t < ms) { val m = q.poll(100, TimeUnit.MILLISECONDS) ?: continue; if (f(m)) return m }; return null }

    private fun caps(sayN: Int, sayT: String) = JSONObject().put("ak", false).put("akP", false).put("akK", false).put("kinds", JSONArray(listOf("dly"))).put("dly", true).put("hd", true)
        .put("dir", true).put("mode", "HU").put("chip", "Topway ROHM")
        .put("dk", JSONArray(listOf(true, true, false, false))).put("kk", JSONObject().put("lvl", JSONArray(listOf(true, false, false, false))))
        .put("kn", JSONArray(listOf("Задержка ПЛ", "Задержка ПП"))).put("ready", true).put("found", true)
        .put("fyt", JSONObject().put("use", true).put("act", true).put("cal", true).put("canD", true).put("want", true).put("on", true)
            .put("pf", JSONObject().put("n", "FYTX").put("max", 400).put("lv", true))
            .put("ctls", JSONArray().put(JSONObject().put("k", "bal").put("t", "Баланс").put("min", 0).put("max", 20).put("v", 10))))
        .put("tw", JSONObject().put("p", true).put("t", 1).put("w", true).put("on", true).put("d", "Topway ROHM").put("max", 14.0))
        .put("loop", true).put("shzI", true).put("shzR", true).put("shzG", true).put("shzS", "работает").put("shzK", 1)
        .put("qOk", "").put("apps", JSONArray().put(JSONArray().put("com.spotify.music").put("Spotify"))).put("hw", JSONObject().put("Эхо магнитолы", true))
        .put("sayN", sayN).put("sayT", sayT)

    /** Пульт: «Наушники» — это наушники у телефона: пульт выключается, телефону — его настройки, слушает в наушниках; магнитоле команда не уходит. */
    @Test fun headphonesTurnRemoteOff() {
        val app = org.robolectric.RuntimeEnvironment.getApplication(); Engine.init(app); Remote.runMain = { it.run() }
        app.getSharedPreferences("remote", 0).edit().clear().commit()
        val got = LinkedBlockingQueue<JSONObject>()
        val ss = java.net.ServerSocket(); ss.reuseAddress = true; ss.bind(java.net.InetSocketAddress(Remote.PORT))
        val hostP = JSONObject().put("ogain", 1.0).put("mode", "HU").put("dir", true).put("listen", "car").put("_caps", caps(1, ""))
        Thread { runCatching { while (!ss.isClosed) { val s = ss.accept(); Thread { runCatching { val r = s.getInputStream().bufferedReader(); val o = s.getOutputStream()
            while (true) { val l = r.readLine() ?: break; val m = JSONObject(l); got.offer(m)
                if (m.optString("t") == "hello") { synchronized(o) { o.write((JSONObject().put("t", "paired").put("name", "TS10").toString() + "\n").toByteArray())
                    o.write((JSONObject().put("t", "state").put("p", hostP).toString() + "\n").toByteArray()); o.flush() } } } } }.start() } } }.start()
        Remote.testHost = "127.0.0.1"; Ak7604.testCall = { _, _, _ -> 0 to null }
        try {
            val p = Engine.p; if (p.hp()) p.setListen("car"); p.mode = Mode.STEREO; p.direct = false; p.outGainDb = -2.0
            var ok: Boolean? = null; Remote.connect(app, "123456", true) { ok = it }
            assertTrue(until(15000) { ok != null }); assertEquals(true, ok); assertTrue(Remote.isClient()); assertEquals(Mode.HU, p.mode)
            got.clear(); assertTrue(HuCtl.hpFromRemote(app))
            assertFalse("пульт должен выключиться", Remote.isClient()); assertTrue("телефон — в наушниках", p.hp())
            assertEquals("свои настройки телефона", Mode.STEREO, p.mode); assertFalse(p.direct)
            assertNull("магнитоле «listen» не отправлять", next(got, 800) { it.optString("t") == "cmd" && it.optString("c") == "listen" })
            assertFalse("пульт не включается сам", app.getSharedPreferences("remote", 0).getBoolean("wasOn", false))
            assertFalse("без пульта — обычный путь", HuCtl.hpFromRemote(app)); HuCtl.listen(app, "car", null); assertFalse(p.hp())
        } finally { Remote.testHost = null; Ak7604.testCall = null; runCatching { ss.close() }; Remote.stop(app); Remote.runMain = null }
    }

    /** Телефон: экраны — как у магнитолы; кнопки с последствиями — командой; свой чип/Shizuku телефона не трогаются. */
    @Test fun phoneMirrorsHeadUnit() {
        val a = org.robolectric.RuntimeEnvironment.getApplication(); Engine.init(a); Remote.runMain = { it.run() }
        a.getSharedPreferences("remote", 0).edit().clear().commit()
        val got = LinkedBlockingQueue<JSONObject>(); val outs = java.util.concurrent.CopyOnWriteArrayList<java.io.OutputStream>()
        val ss = java.net.ServerSocket(); ss.reuseAddress = true; ss.bind(java.net.InetSocketAddress(Remote.PORT)); val socks = java.util.concurrent.CopyOnWriteArrayList<Socket>()
        fun state(p: JSONObject) = (JSONObject().put("t", "state").put("p", p).toString() + "\n").toByteArray()
        val hostP = JSONObject().put("ogain", 1.0).put("mode", "HU").put("dir", true).put("chipHd", true).put("buf", 2048).put("_caps", caps(5, "старое"))
        Thread { runCatching { while (!ss.isClosed) { val s = ss.accept(); socks.add(s); Thread { runCatching { val r = s.getInputStream().bufferedReader(); val o = s.getOutputStream(); outs.add(o)
            while (true) { val l = r.readLine() ?: break; val m = JSONObject(l); got.offer(m)
                if (m.optString("t") == "hello") { synchronized(o) { o.write((JSONObject().put("t", "paired").put("name", "TS10").toString() + "\n").toByteArray()); o.write(state(hostP)); o.flush() } } } } }.start() } } }.start()
        Remote.testHost = "127.0.0.1"
        val said = java.util.concurrent.CopyOnWriteArrayList<String>(); Remote.onSay = { said.add(it) }
        val calls = java.util.concurrent.CopyOnWriteArrayList<String>(); Ak7604.testCall = { _, k, _ -> calls.add(k); 0 to null }
        try {
            val p = Engine.p; p.mode = Mode.STEREO; p.direct = false; p.chipHead = false; p.bufferFrames = 512; p.outGainDb = 0.0
            var ok: Boolean? = null; Remote.connect(a, "123456", true) { ok = it }
            assertTrue(until(15000) { ok != null }); assertEquals(true, ok)
            // экраны телефона — как у магнитолы
            assertEquals(Mode.HU, p.mode); assertTrue(p.direct); assertTrue(p.chipHead); assertEquals(2048, p.bufferFrames); assertEquals(1.0, p.outGainDb, 1e-9)
            assertTrue(TwDsp.present()); assertTrue(TwDsp.on(a)); assertEquals(1, TwDsp.knownChip(a)); assertEquals(14.0, TwDsp.maxDb(1), 1e-9)
            assertTrue(FytDsp.canDelay()); assertEquals("FYTX", FytDsp.prof()?.name); assertTrue(HeadUnit.Fyt.canUse())
            val dk = DspLearn.delayKnobs(a); assertNotNull(dk[0]); assertNotNull(dk[1]); assertNull(dk[2]); assertNotNull(DspLearn.kindKnobs(a, "lvl")[0]); assertNull(DspLearn.kindKnobs(a, "lvl")[1])
            assertEquals(2, DspLearn.knobs(a).size); assertTrue(DspLearn.ready()); assertTrue(Dev.found(a)); assertTrue(Dev.loop); assertTrue(Dev.shzGranted())
            assertEquals("com.spotify.music", Dev.apps()!![0].first); assertTrue(Caps.extras(p)); assertTrue(Dev.ho("hw").optBoolean("Эхо магнитолы"))
            assertFalse(Ak7604.present(a))
            assertTrue("старую подсказку магнитолы не показывать", said.isEmpty())
            // свой чип телефона не трогается: записи на пульте выключены
            Ak7604.setLoudness(true); DspLearn.restoreAll(a, true); assertTrue(calls.isEmpty()); assertFalse(DspLearn.write(a, "x", "1"))
            // режим — командой, у себя не меняется
            got.clear(); Remote.cmd(a, "mode", "STEREO")
            val c1 = next(got) { it.optString("t") == "cmd" }; assertNotNull(c1); assertEquals("mode", c1!!.optString("c")); assertEquals("STEREO", c1.optString("v")); assertEquals(Mode.HU, p.mode)
            // звук самой магнитолы (запас под EQ чипа) — как обычная настройка; режим и «Прямое» в настройках не уходят
            got.clear(); p.chipHead = false; Engine.changed()
            val s1 = next(got) { it.optString("t") == "set" }; assertNotNull(s1); assertFalse(s1!!.getJSONObject("p").optBoolean("chipHd", true))
            assertFalse(s1.getJSONObject("p").has("mode")); assertFalse(s1.getJSONObject("p").has("dir"))
            // порядок: команда, следом настройки — так и приходят
            got.clear(); Remote.cmd(a, "huOff"); p.matrix4 = !p.matrix4; Engine.changed()
            val o1 = next(got) { it.optString("t") == "cmd" || it.optString("t") == "set" }; val o2 = next(got) { it.optString("t") == "cmd" || it.optString("t") == "set" }
            assertEquals("cmd", o1?.optString("t")); assertEquals("set", o2?.optString("t"))
            // подсказка магнитолы в ответ — на телефоне; старый ответ магнитолы не откатывает только что подвинутое
            p.outGainDb = 3.0; Engine.changed(); Thread.sleep(100)
            val p2 = JSONObject(hostP.toString()).put("ogain", 1.0).put("_caps", caps(6, HuCtl.directText(false)))
            for (o in outs) runCatching { synchronized(o) { o.write(state(p2)); o.flush() } }
            assertTrue(until(3000) { said.isNotEmpty() }); assertEquals(L.t(HuCtl.directText(false)), said[0]); assertEquals(3.0, p.outGainDb, 1e-9)
            // связь пропала: команда ждёт и уходит сама после настроек; «только на связи» — не копится
            for (s in socks) s.close(); socks.clear(); outs.clear()
            assertTrue(until(5000) { Remote.link.isEmpty() })
            Remote.cmd(a, "dir", false); Remote.cmd(a, "akProbe"); assertTrue(Remote.pend)
            got.clear()
            val f = next(got, 25000) { it.optString("t") == "full" }; assertNotNull("телефон не отправил профиль машины", f)
            val c2 = next(got, 5000) { it.optString("t") == "cmd" }; assertNotNull("команда без связи не ушла", c2); assertEquals("dir", c2!!.optString("c")); assertFalse(c2.optBoolean("v", true))
            assertNull(next(got, 800) { it.optString("t") == "cmd" && it.optString("c") == "akProbe" })
            // отключились — свои настройки телефона на месте
            Remote.stop(a, true); assertEquals(Mode.STEREO, p.mode); assertFalse(p.direct); assertFalse(p.chipHead); assertEquals(512, p.bufferFrames); assertFalse(FytDsp.canDelay()); assertFalse(Remote.isClient())
            // «Отправить мои на магнитолу»: звук самой магнитолы и её режим не уходят
            got.clear(); ok = null; Remote.connect(a, "123456", false) { ok = it }
            val f2 = next(got, 15000) { it.optString("t") == "full" }; assertNotNull(f2)
            for (k in listOf("chipHd", "buf", "afx", "glob", "forced", "lout", "lvm", "auto", "mode", "dir", "qRes")) assertFalse("своё «$k» ушло на магнитолу", f2!!.getJSONObject("p").has(k))
            assertTrue(f2!!.getJSONObject("p").has("ogain"))
        } finally { Remote.testHost = null; Ak7604.testCall = null; Remote.onSay = null; runCatching { ss.close() }; Remote.stop(a); Remote.runMain = null }
    }

    /** Магнитола: команда пульта — как нажатие на её экране; настройки пульта — с тем, что при этом делает экран. */
    @Test fun headUnitRunsPhoneCommands() {
        val a = org.robolectric.RuntimeEnvironment.getApplication(); Engine.init(a); Remote.runMain = { it.run() }
        a.getSharedPreferences("remote", 0).edit().clear().commit(); a.getSharedPreferences("ui", 0).edit().clear().commit()
        val p = Engine.p; p.mode = Mode.STEREO; p.direct = false; p.directResume = false; p.eqLin = true; p.huDelay = false; p.outCh = 2; p.chipHead = false; p.enabled = true
        Remote.code = "123456"; Remote.startHost(a, 0); Thread.sleep(400)
        val s = Socket("127.0.0.1", Remote.PORT); val r = s.getInputStream().bufferedReader(); val o = s.getOutputStream()
        val got = LinkedBlockingQueue<JSONObject>()
        Thread { runCatching { while (true) { val l = r.readLine() ?: break; got.offer(JSONObject(l)) } } }.start()
        fun send(m: JSONObject) { o.write((m.toString() + "\n").toByteArray()); o.flush() }
        try {
            send(JSONObject().put("t", "hello").put("code", "123456").put("id", "phone-1").put("who", "Pixel"))
            assertNotNull(next(got) { it.optString("t") == "paired" })
            val st = next(got) { it.optString("t") == "state" }!!.getJSONObject("p")
            // магнитола шлёт свой режим и всё, что у неё есть
            assertEquals("STEREO", st.optString("mode")); assertTrue(st.has("dir")); val cp = st.getJSONObject("_caps")
            for (k in listOf("dk", "kk", "kn", "fyt", "tw", "loop", "shzG", "found", "ready", "qOk", "hw")) assertTrue("нет «$k» в возможностях", cp.has(k))
            // «Прямое управление» с пульта: включилось, как кнопкой (с запоминанием), и подсказка ушла телефону
            send(JSONObject().put("t", "cmd").put("id", "phone-1").put("c", "dir").put("v", true))
            assertTrue(until(3000) { p.direct && !p.eqLin }); assertTrue(p.directSnap.isNotEmpty())
            val say = next(got) { it.optString("t") == "state" && it.getJSONObject("p").getJSONObject("_caps").optInt("sayN") > 0 }
            assertNotNull(say); assertEquals(HuCtl.directText(true), say!!.getJSONObject("p").getJSONObject("_caps").optString("sayT"))
            // выключили — всё вернулось, как было до него
            send(JSONObject().put("t", "cmd").put("id", "phone-1").put("c", "dir").put("v", false))
            assertTrue(until(3000) { !p.direct && p.directSnap.isEmpty() }); assertTrue(p.eqLin)
            // режим — тоже командой; из настроек пульта режим не меняется
            send(JSONObject().put("t", "cmd").put("id", "phone-1").put("c", "mode").put("v", "HU"))
            assertTrue(until(3000) { p.mode == Mode.HU && p.huDelay }); assertEquals(2, p.outCh)
            send(JSONObject().put("t", "set").put("id", "phone-1").put("p", JSONObject().put("mode", "STEREO").put("dir", true).put("chipHd", true)))
            assertTrue(until(3000) { p.chipHead }); Thread.sleep(200); assertEquals(Mode.HU, p.mode); assertFalse(p.direct)
            // выход «2 канала» с пульта: из «DSP магнитолы» — как кнопкой
            send(JSONObject().put("t", "cmd").put("id", "phone-1").put("c", "out").put("v", "2"))
            assertTrue(until(3000) { !p.huDelay }); assertEquals(2, p.outCh)
            // обработка выкл с пульта — как кнопкой на магнитоле (через setEnabled: возврат чипа и т. п.)
            send(JSONObject().put("t", "set").put("id", "phone-1").put("p", JSONObject().put("enabled", false)))
            assertTrue(until(3000) { !p.enabled })
            send(JSONObject().put("t", "set").put("id", "phone-1").put("p", JSONObject().put("enabled", true)))
            assertTrue(until(3000) { p.enabled })
            // неизвестная или битая команда — ничего не ломает
            send(JSONObject().put("t", "cmd").put("id", "phone-1").put("c", "zzz").put("v", 1)); send(JSONObject().put("t", "cmd").put("id", "phone-1").put("c", "mode").put("v", "NOPE"))
            send(JSONObject().put("t", "cmd").put("id", "phone-1").put("c", "fytSet").put("v", "x"))
            Thread.sleep(300); assertEquals(Mode.HU, p.mode); assertEquals("host", Remote.role)
        } finally { runCatching { s.close() }; Remote.stop(a, true); Remote.runMain = null }
    }
}
