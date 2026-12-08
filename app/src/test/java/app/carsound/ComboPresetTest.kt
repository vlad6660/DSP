package app.carsound

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Пресеты сторон складываются: тип динамика один, подгонки поверх; «Ровно» сбрасывает; правка вручную снимает выбор. */
@RunWith(RobolectricTestRunner::class)
class ComboPresetTest {
    private fun p(id: String) = ChPresets.all.first { it.id == id }
    @Test fun combine() {
        val c = Corner()
        ChPresets.toggle(c, "mid16"); ChPresets.toggle(c, "nohum"); ChPresets.toggle(c, "bass")
        assertEquals(listOf("mid16", "nohum", "bass"), ChPresets.selected(c))
        assertEquals(60.0, c.hp, 1e-9)                                     // защитный срез — от типа динамика (выше «баса»)
        for (k in 0 until 10) assertEquals((p("mid16").eq[k] + p("nohum").eq[k] + p("bass").eq[k]).coerceIn(-12.0, 12.0), c.eq[k], 1e-9)
        assertEquals(4.0, c.bb, 1e-9); assertEquals(80.0, c.bbHz, 1e-9)
        ChPresets.toggle(c, "coax"); assertEquals(listOf("nohum", "bass", "coax"), ChPresets.selected(c))   // тип заменился
        ChPresets.toggle(c, "bass"); assertFalse("bass" in ChPresets.selected(c))                        // повторно — снять
        c.eq[3] += 1.0; assertTrue("правка вручную — выбор снят", ChPresets.selected(c).isEmpty())
        ChPresets.toggle(c, "flat"); assertEquals(0.0, c.eq.sum(), 1e-9); assertEquals(0.0, c.hp, 1e-9); assertEquals("", c.pre)
    }
    @Test fun saved() {
        val c = Corner(); ChPresets.toggle(c, "mid16"); ChPresets.toggle(c, "voice")
        val d = Corner(); d.procFrom(c.toJson()); assertEquals(listOf("mid16", "voice"), ChPresets.selected(d))
        val old = Corner(); ChPresets.apply(old, p("coax")); assertEquals(listOf("coax"), ChPresets.selected(old))   // как раньше: один пресет
    }
    @Test fun autoEngineOnlyWhenNeeded() {
        val q = Params(); q.mode = Mode.STEREO; q.sceneOn = true; q.bass.on = false; q.toneOn = false
        assertFalse("без Shizuku движок сам не включается", q.autoEng())
        q.bass.on = true; assertTrue(q.engineOnly())
        assertFalse("деление Loudness выключено по умолчанию", q.ldShare); assertFalse(q.ldHybrid())
    }
}
