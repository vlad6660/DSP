package app.carsound

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Наушники: AutoEQ, коррекция только в наушниках, что работает без Shizuku; режимы вывода — те же настройки. */
@RunWith(RobolectricTestRunner::class)
class HpModeTest {
    private fun at(c: DoubleArray, f: Double) = c[ISO31.indices.minByOrNull { kotlin.math.abs(ISO31[it] - f) }!!]

    @Test fun graphicEq() {
        val c = AutoEq.parse("GraphicEQ: 20 -2.0; 1000 0.0; 20000 3.0")!!
        assertEquals(-2.0, at(c, 20.0), 0.2); assertEquals(0.0, at(c, 1000.0), 0.1); assertEquals(3.0, at(c, 20000.0), 0.3)
    }
    @Test fun parametricEq() {
        val c = AutoEq.parse("Preamp: -6.0 dB\nFilter 1: ON PK Fc 1000 Hz Gain 6.0 dB Q 1.00\nFilter 2: ON LSC Fc 105 Hz Gain 0.0 dB Q 0.70")!!
        assertEquals(0.0, at(c, 1000.0), 0.3); assertEquals(-6.0, at(c, 20.0), 0.3); assertEquals(-6.0, at(c, 16000.0), 0.5)
        assertNull(AutoEq.parse("просто текст"))
    }
    @Test fun hpEqOnlyInHeadphones() {
        val p = Params(); p.hpEq.fill(-3.0)
        p.listen = "car"; val car = p.sum(15); p.listen = "hp"; val hp = p.sum(15)
        assertEquals(-3.0, hp - car, 1e-9)
        val q = Params(); q.fromJson(p.toJson()); assertEquals(-3.0, q.hpEq[10], 1e-9)
        val old = Params(); old.fromJson(org.json.JSONObject(Params().toJson().apply { remove("hpEq"); remove("hpEqN") }.toString())); assertEquals(0.0, old.hpEq.sum(), 1e-9)
    }
    @Test @Config(sdk = [34]) fun withoutShizukuEarsWorkSceneGrey() {
        Robolectric.buildActivity(MainActivity::class.java).setup().get(); ShadowLooper.idleMainLooper()
        val p = Engine.p; p.enabled = true; p.mode = Mode.STEREO; p.androidFx = true; p.listen = "hp"
        assertNotNull("сцена без движка — серая", Caps.why(p, "hp")); assertNull("левое ухо без движка работает", Caps.why(p, "cheq", 0))
        assertNull(Caps.why(p, "chmain", 1)); assertNull(Caps.why(p, "chflt", 0)); assertNotNull("задние каналы — сцена", Caps.why(p, "cheq", 2))
    }
    @Test @Config(sdk = [34]) fun modeNamesKeepSettings() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); ShadowLooper.idleMainLooper()
        val name = MainActivity::class.java.dm("modeName").apply { isAccessible = true }
        val p = Engine.p; p.listen = "car"; p.huDelay = false; p.outCh = 2
        p.matrix4 = true; p.matrixKind = "soft"; p.matrixPos = "fixed"; assertEquals("2 канала · матрица", name.invoke(a))
        p.matrixKind = "classic"; assertEquals("2 канала · матрица (декодер)", name.invoke(a))
        p.matrix4 = false; assertEquals("2 канала", name.invoke(a)); p.outCh = 4; assertEquals("4 выхода Android", name.invoke(a))
    }
}
