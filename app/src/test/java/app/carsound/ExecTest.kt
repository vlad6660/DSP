package app.carsound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Кто делает компрессор/лимитер, когда движок работает: по умолчанию — как было (движок); выбран «Android» — Android (без своего EQ),
 *  движок без своего компрессора; «Android + движок» — компрессор Android, лимитер движок. */
@RunWith(RobolectricTestRunner::class)
class ExecTest {
    private fun setup(): Params { val app = org.robolectric.RuntimeEnvironment.getApplication(); Engine.app = app
        app.getSharedPreferences("hu_learn", 0).edit().clear().commit(); ShizukuBridge.looping = true
        return Params().also { it.enabled = true; it.comp.on = true; it.lim.on = true; it.mode = Mode.SHIZUKU } }
    @Test fun defaultsUnchanged() { val p = setup()
        assertFalse(p.androidDynLoop()); assertEquals("engine", Caps.who(p, "comp")); assertEquals("engine", Caps.who(p, "lim"))
        p.direct = true; p.eqChip = false; assertFalse(p.androidDynLoop()); assertEquals("engine", Caps.who(p, "comp")) }
    @Test fun androidChosenWithEngine() { val p = setup(); p.dynLoopAndroid = true
        assertTrue(p.androidDynLoop()); assertEquals("android", Caps.who(p, "comp")); assertEquals("android", Caps.who(p, "lim"))
        p.direct = true; p.eqChip = false; p.dynPart = true
        assertTrue(p.androidDynLoop()); assertEquals("android", Caps.who(p, "comp")); assertEquals("engine", Caps.who(p, "lim"))
        // движок сам сжимать не будет, график — по уровню
        val q = p.withoutComp(); assertFalse(q.comp.on); assertTrue(q.compByAndroid); assertTrue(q.lim.on)
        // петля встала — Android делает всё, как обычно
        ShizukuBridge.looping = false; assertFalse(p.androidDynLoop()); ShizukuBridge.looping = true }
    @Test fun transientCopied() { val p = setup(); p.huChip = setOf("lvl", "hp", "lp"); p.huDly = true; p.solo = 2
        val q = p.withoutComp(); assertEquals(p.huChip, q.huChip); assertTrue(q.huDly); assertEquals(2, q.solo) }
    /** «DSP + движок»: Loudness делает движок (чип не перегружается на тихой), бас-буст — чип. Без петли — чип, как раньше. */
    @Test fun loudByEngine() { val p = setup(); p.huDelay = true; p.huChip = setOf("bb", "ld"); p.chipFx = true; p.smartLoud = true; p.smartLoudAmt = 1.1; p.ldBase = 1.0
        assertTrue(p.ldChipNow()); assertEquals(0.0, p.loudBassDb(-35.0), 1e-9); assertEquals("chip", Caps.who(p, "loud"))
        p.ldEng = true; assertFalse(p.ldChipNow()); assertTrue(p.loudBassDb(-35.0) > 8.0); assertTrue(p.keepVolDb(-35.0) > 0.0)
        val q = p.withoutComp(); assertTrue(q.ldEng); assertTrue(q.loudBassDb(-35.0) > 8.0)
        ShizukuBridge.looping = false; assertTrue(p.ldChipNow()); assertEquals(0.0, p.loudBassDb(-35.0), 1e-9); ShizukuBridge.looping = true
        // JSON туда-обратно
        val r = Params(); r.fromJson(org.json.JSONObject(p.toJson().toString())); assertTrue(r.ldEng) }
    /** Пресеты сами переводят Loudness на движок (когда он работает) — бас пресетов и Loudness чипа больше не складываются. */
    @Test fun presetsLoudByEngine() { val p = setup(); p.chipFx = true; MasterPresets.mix(p, listOf("heavy")); assertTrue(p.ldEng) }
    /** Пресеты сами выбирают исполнителя лимитера: «Прямое» с движком — лимитер низа басового набора делает движок («Android + движок»);
     *  обычный режим, где всё делает движок, — ничего не меняется. */
    @Test fun presetsPickLimiterExec() { val p = setup(); p.direct = true; p.eqChip = false; p.huDelay = true
        MasterPresets.mix(p, listOf("heavy")); assertTrue(p.lim.on); assertTrue(MasterPresets.lowLift(p) > 4.0 || p.lim.drive > 2.05 || p.lim.soft >= 0.3); assertTrue(p.dynPart)
        val q = setup(); MasterPresets.mix(q, listOf("heavy")); assertFalse(q.dynPart)
        val r = setup(); r.dynLoopAndroid = true; MasterPresets.mix(r, listOf("heavy")); assertTrue(r.dynPart); assertEquals("engine", Caps.who(r, "lim")); assertEquals("android", Caps.who(r, "comp")) }
    /** Петля запустилась после маршрута (компрессор «Android» при движке) — пересчёт на ближайшем тике, а не при следующей правке. */
    @Test fun loopStartReroutes() { val a = org.robolectric.RuntimeEnvironment.getApplication(); Engine.init(a); val p = Engine.p
        p.enabled = true; p.mode = Mode.SHIZUKU; p.direct = false; p.comp.on = true; p.lim.on = true; p.dynLoopAndroid = true; p.dynEng = false
        ShizukuBridge.looping = false; Engine.syncSolo(); val v0 = Engine.ver
        Engine.syncSolo(); assertEquals(v0, Engine.ver)   // ничего не поменялось — ничего не делается
        ShizukuBridge.looping = true; Engine.syncSolo(); assertTrue(Engine.ver > v0)
        val v1 = Engine.ver; Engine.syncSolo(); assertEquals(v1, Engine.ver)
        ShizukuBridge.looping = false; Engine.syncSolo(); assertTrue(Engine.ver > v1); ShizukuBridge.looping = true }
    /** Компрессор Android у пресета «по громкости песни»: порог — от средней громкости, которую меряет движок (петля); без неё — +8 дБ к базовому. */
    @Test fun androidCompFollowsSong() { val c = Comp(); c.preset("rock", "city"); assertTrue(c.adapt)
        Procs.progT = 0L; assertEquals(c.thr + 8.0, c.thrNow(), 1e-9)
        val p = setup(); p.comp.preset("rock", "city"); val q = p.withoutComp(); assertTrue(q.compByAndroid); assertTrue(q.comp.adapt)
        val pr = Processor(48000.0).apply { syncComp = true; configure(q, true) }
        val n = 48000 * 6; val B = 512; val buf = FloatArray(B * 2); var pos = 0
        while (pos + B <= n) { for (i in 0 until B) { val v = (0.25 * Math.sin(2 * Math.PI * 300.0 * (pos + i) / 48000.0)).toFloat(); buf[2 * i] = v; buf[2 * i + 1] = v }; pr.process(buf, B); pos += B }
        assertTrue("громкость песни не измерена: ${Procs.progDb}", Procs.progDb > -30 && Procs.progDb < -5)
        val t = c.thrNow(); assertEquals(Math.round((Procs.progDb + c.adaptOff).coerceIn(c.thr - 6, c.thr + 16)).toDouble(), t, 1e-9)
        assertTrue(c.makeupAt(t) < c.makeup())   // порог выше базового — компенсация меньше (не громче, чем задумано)
        val b = Comp(); b.preset("talk", "city"); assertTrue(!b.adapt); assertEquals(b.thr, b.thrNow(), 1e-9) }
}
