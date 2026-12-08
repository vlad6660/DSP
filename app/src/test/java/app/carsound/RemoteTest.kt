package app.carsound

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper
import java.net.Socket

/** Пульт по Wi-Fi: телефон с кодом привязывается, его правки меняют звук магнитолы; привязанный заходит без кода; отвязанный — только с кодом заново. */
@RunWith(RobolectricTestRunner::class)
class RemoteTest {
    private fun line(s: Socket) = s.getInputStream().bufferedReader().readLine()
    @Test fun pairSetUnpair() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); ShadowLooper.idleMainLooper()
        Remote.code = "123456"; Remote.startHost(a, 0); Thread.sleep(400)
        fun open(json: JSONObject): Pair<Socket, java.io.BufferedReader> { val s = Socket("127.0.0.1", Remote.PORT); val r = s.getInputStream().bufferedReader()
            s.getOutputStream().write((json.toString() + "\n").toByteArray()); s.getOutputStream().flush(); return s to r }
        // 1. новый телефон с кодом → привязан, получил настройки
        val (s1, r1) = open(JSONObject().put("t", "hello").put("code", "123456").put("id", "phone-1").put("who", "Pixel"))
        assertEquals("paired", JSONObject(r1.readLine()).optString("t")); assertEquals("state", JSONObject(r1.readLine()).optString("t"))
        assertEquals(1, Remote.paired(a).length())
        // 2. правка с телефона меняет магнитолу
        s1.getOutputStream().write((JSONObject().put("t", "set").put("id", "phone-1").put("p", JSONObject().put("ogain", 3.5)).toString() + "\n").toByteArray()); s1.getOutputStream().flush()
        Thread.sleep(300); ShadowLooper.idleMainLooper(); assertEquals(3.5, Engine.p.outGainDb, 1e-9); s1.close()
        // 3. привязанный — без кода
        val (s2, r2) = open(JSONObject().put("t", "hello").put("id", "phone-1").put("who", "Pixel"))
        assertEquals("paired", JSONObject(r2.readLine()).optString("t")); s2.close()
        // 4. чужой без кода — нет
        val (s3, r3) = open(JSONObject().put("t", "hello").put("id", "phone-2").put("code", "000000")); assertEquals("err", JSONObject(r3.readLine()).optString("t")); s3.close()
        // 5. отвязали — с сохранённым кодом сам не войдёт, с введённым заново (fresh) — войдёт
        Remote.unpair(a, "phone-1"); assertEquals(0, Remote.paired(a).length())
        val (s4, r4) = open(JSONObject().put("t", "hello").put("code", "123456").put("id", "phone-1")); assertEquals("err", JSONObject(r4.readLine()).optString("t")); s4.close()
        val (s5, r5) = open(JSONObject().put("t", "hello").put("code", "123456").put("id", "phone-1").put("fresh", true)); assertEquals("paired", JSONObject(r5.readLine()).optString("t")); s5.close()
        Remote.stop(a, true); assertTrue(Remote.role.isEmpty())
    }
}
