package app.carsound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Переключение режимов: «DSP магнитолы» → 4 канала → обратно — настройки звука не теряются; «Прямое управление» возвращается само. */
@RunWith(RobolectricTestRunner::class)
class ModeSwitchTest {
    private val modeKeys = setOf("huDel", "outCh", "m4", "q", "quadWay", "listen", "dir", "dirSnap", "dirRes", "mode", "mP", "sceneOn", "solo", "eqChip", "chipFx", "afx", "eqLin")
    private fun sound(p: Params) = p.toJson().apply { for (k in modeKeys) remove(k) }.toString()
    @Test @Config(sdk = [33]) fun roundTrip() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val P = Engine.p; val cl = MainActivity::class.java
        fun call(n: String) { cl.dm(n).apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper() }
        val setDirect = cl.dm("setDirect", Boolean::class.java).apply { isAccessible = true }
        P.corners[0].ms = 1.23; P.corners[2].db = -4.0; P.comp.on = true; P.comp.thr = -15.0; P.tone[0] = 5.0; P.toneOn = true; P.outGainDb = -3.0; P.bass.on = true; P.bass.limOn = true
        call("enterHu"); val before = sound(P)
        call("leaveHu"); P.outCh = 4; Out.quadActive = true; Engine.changed()
        call("enterHu")
        assertTrue(P.huDelay); assertEquals(2, P.outCh)
        assertEquals("настройки звука после «4 канала → DSP магнитолы» те же", before, sound(P))
        // «Прямое управление» → другой режим → «DSP магнитолы» — снова прямое
        setDirect.invoke(a, true); ShadowLooper.idleMainLooper(); assertTrue(P.direct)
        call("leaveHu"); assertTrue(!P.direct && P.directResume)
        call("enterHu"); assertTrue("вернулось «Прямое управление»", P.direct)
        assertEquals(-3.0, P.outGainDb, 1e-9); assertEquals(1.23, P.corners[0].ms, 1e-9)
    }
    @Test fun learnedMath() {
        // полоса EQ родного DSP: 0 дБ = 12, +3 дБ = 15 (шаг 1) — сдвиг и масштаб по двум показаниям
        val k = DspLearn.Knob("EQ 125 Гц", "settings/system/eq3", "12", "db", 1.0, null, 12.0)
        assertEquals("15", k.raw(3.0)); assertEquals(-2.0, k.value("10")!!, 1e-9)
        val p = Params(); p.useDsp = false; p.setEqTarget(listOf(125.0 to 4.0, 4000.0 to -2.0))
        val c = p.curve(); val i125 = ISO31.indexOfFirst { it >= 125.0 }; val i4k = ISO31.indexOfFirst { it >= 4000.0 }
        assertTrue("EQ 125 Гц → +4: ${c[i125]}", kotlin.math.abs(c[i125] - 4.0) < 0.6); assertTrue("EQ 4 кГц → −2: ${c[i4k]}", kotlin.math.abs(c[i4k] + 2.0) < 0.6)
    }
    @Test fun caps() {
        val p = Params(); p.enabled = true; p.direct = false
        assertTrue("без перехвата тембр — серый", Caps.why(p, "tone") != null)
        p.direct = true; assertTrue("в прямом тембр уходит в EQ — работает", Caps.why(p, "tone") == null); assertTrue(Caps.why(p, "bassdyn") != null)
        assertTrue("общий эквалайзер не гасится", Caps.why(p, "eq") == null)
        // без движка каналы — попарно: перед (сторона) работает, тыл — серый с пояснением
        p.direct = false; p.androidFx = true
        assertTrue(Caps.why(p, "cheq", 0) == null && Caps.why(p, "chdyn", 1) == null && Caps.why(p, "chflt", 1) == null)
        assertTrue(Caps.why(p, "cheq", 2) != null && Caps.why(p, "chdyn", 3) != null)
        // движок нужен только для того, что без него не сделать
        val q = Params(); q.sceneOn = false; q.toneOn = false; q.bass.on = false; q.vBass = 0.0; q.eqLin = false; q.smartLoud = false; q.bbOn = false
        for (c in q.corners) c.procClear()
        assertTrue("только EQ/компрессор/лимитер — без петли", !q.needEngine())
        q.bass.on = true; assertTrue("«Бас» — нужен движок", q.needEngine()); q.bass.on = false
        q.toneOn = true; q.tone[0] = 3.0; assertTrue(q.needEngine()); q.direct = true; assertTrue("в прямом тембр уходит в EQ", !q.needEngine()); q.direct = false; q.toneOn = false
        q.sceneOn = true; assertTrue("сцена — движок (как раньше)", q.needEngine())
    }
}
