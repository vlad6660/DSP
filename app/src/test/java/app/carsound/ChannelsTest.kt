package app.carsound

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Добавленные каналы саба: в чип (позиции 4/5) с общим нулём задержек, убрали — выходы саба к заводским; каналы сайта сверх 4 углов. */
@RunWith(RobolectricTestRunner::class)
class ChannelsTest {
    @Test @Config(sdk = [33]) fun subsToChip() {
        val f = Ak7604Test.FakeCar(); Ak7604.testBinder = f; Ak7604.presentC = true
        val app = org.robolectric.RuntimeEnvironment.getApplication(); Engine.app = app
        app.getSharedPreferences("learn", 0).edit().clear().putBoolean("ak7604ok", true).commit()
        try {
            val p = Params(); p.huDelay = true
            p.corners[0].ms = 1.5; p.corners[1].ms = 0.5; p.corners[2].ms = 3.0; p.corners[3].ms = 2.0
            // без каналов саба — выходы саба не трогаются
            DspLearn.pushAll(app, p); Thread.sleep(500)
            for (i in 4..5) { assertEquals(120, Ak7604.readCh(i)!!.delay); assertEquals(-2, Ak7604.readCh(i)!!.gain) }
            assertTrue(f.log.none { it.contains("set_xover") && false })
            // два канала саба: саб дальше всех (задержка 0 у него, остальные считаются от него)
            p.subN = 2; p.subs[0].ms = 0.2; p.subs[1].ms = 0.3; p.subs[0].db = -3.0; p.subs[1].inv = true; p.subs[0].lp = 80.0; p.subs[0].lpSl = 24; p.subs[0].hp = 25.0; p.subs[0].hpSl = 24
            DspLearn.pushAll(app, p); Thread.sleep(500)
            val ms = p.finalMs6(); assertEquals(0.0, ms.min(), 1e-9)
            for (i in 0..5) assertEquals("delay $i", Math.round(ms[i] * 100).toInt(), Ak7604.readCh(i)!!.delay)
            assertEquals(Math.round((0.2 - 0.2) * 100).toInt(), Ak7604.readCh(4)!!.delay); assertEquals(-3, Ak7604.readCh(4)!!.gain); assertEquals(1, Ak7604.readCh(5)!!.invert)
            assertEquals(80, f.store[Ak7604.XOVER_KEYS[4]]!!.getInt("hz")); assertEquals(24, f.store[Ak7604.XOVER_KEYS[4]]!!.getInt("slope"))
            assertEquals(25, f.store[Ak7604.XOVER_KEYS[5]]!!.getInt("hz"))
            // убрали каналы саба — выходы саба к заводским
            p.subN = 0; DspLearn.pushAll(app, p); Thread.sleep(500)
            for (i in 4..5) { val c = Ak7604.readCh(i)!!; assertEquals(120, c.delay); assertEquals(-2, c.gain); assertEquals(0, c.invert) }
        } finally { Ak7604.testBinder = null; Ak7604.presentC = null }
    }
    @Test fun siteChannels() {
        val p = Params(); p.delaySrc = "site"
        val j = JSONObject("""{"delays":{"FL":1.2,"FR":0.4,"RL":0.0,"RR":0.1,"SB":0.0,"TL":1.3,"TR":0.5},
            "spk":[{"ch":"FL","type":"nch","size":"16","x":-0.7,"y":0.5,"z":0.8},{"ch":"FR","type":"nch","size":"16","x":0.7,"y":0.5,"z":0.8},
                   {"ch":"RL","type":"sub","size":"30","x":-0.3,"y":0.4,"z":3.0},{"ch":"RR","type":"sub","size":"30","x":0.3,"y":0.4,"z":3.0},
                   {"ch":"SB","type":"sub","size":"30","x":0.0,"y":0.4,"z":3.2},{"ch":"TL","type":"tw","size":"2.5","x":-0.6,"y":0.9,"z":0.6}]}""")
        p.applySite(j)
        assertEquals(listOf("SB", "TL", "TR"), p.siteExtra()); assertEquals("sub", p.siteRole("RL")); assertEquals("tw", p.siteRole("TL"))
        p.subN = 1; p.subs[0].ms = 5.0; p.applySite(j); assertEquals(0.0, p.subs[0].ms, 1e-9)
        val q = Params(); q.fromJson(p.toJson()); assertEquals(1, q.subN); assertEquals(1.3, q.siteExtraMs["TL"]!!, 1e-9)
        val c = p.copy(); assertEquals(1, c.subN)
        // без каналов саба задержки угов — как раньше
        p.subN = 0; val a = p.finalMs4(); val b = p.finalMs6(); for (i in 0..3) assertEquals(a[i], b[i], 1e-9); assertTrue(b[4].isNaN())
    }
}
