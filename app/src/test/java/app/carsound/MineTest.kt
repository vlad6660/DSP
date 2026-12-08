package app.carsound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** «⭐ Мои» пресеты мастера: сохраняют всё (тембр, компрессор, лимитер, «Бас» с его компрессором и лимитером, Loudness, бас-буст, запас), эквалайзер приложения, динамический EQ, антишипение, верха, голос и ширину, пространство — тоже (с 1.0.57 «Мои» хранят всё звучание); сцену — нет. */
@RunWith(RobolectricTestRunner::class)
class MineTest {
    @Test fun saveApply() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication(); val p = Params()
        MasterPresets.apply(p, "rawbass"); p.comp.on = true; p.comp.thr = -17.0; p.bass.on = true; p.bass.limOn = true; p.bass.ceil = -3.5; p.toneSoftOn = true; p.toneSoft = 0.25; p.tone[2] = 2.5
        MasterPresets.saveMine(ctx, p, "Мой бас")
        assertTrue(MasterPresets.isMine(ctx, p, 0))
        val eq0 = p.userN.copyOf()
        MasterPresets.apply(p, "rock"); p.userN[3] = 4.0; assertFalse(MasterPresets.isMine(ctx, p, 0))
        MasterPresets.applyMine(ctx, p, 0)
        assertTrue(MasterPresets.isMine(ctx, p, 0))
        assertTrue(p.comp.on); assertEquals(-17.0, p.comp.thr, 1e-9); assertTrue(p.bass.on && p.bass.limOn); assertEquals(-3.5, p.bass.ceil, 1e-9)
        assertTrue(p.toneSoftOn); assertEquals(0.25, p.toneSoft, 1e-9); assertEquals(2.5, p.tone[2], 1e-9); assertTrue(!p.lim.on)
        assertEquals("эквалайзер приложения — из своего пресета", eq0[3], p.userN[3], 1e-9); assertTrue(eq0.size == p.userN.size)
        // то же имя — перезапись, не дубль
        p.comp.thr = -12.0; MasterPresets.saveMine(ctx, p, "Мой бас"); assertEquals(1, MasterPresets.mine(ctx).length())
        MasterPresets.saveMine(ctx, p, "Второй"); assertEquals(2, MasterPresets.mine(ctx).length())
        MasterPresets.delMine(ctx, 0); assertEquals("Второй", MasterPresets.mine(ctx).optJSONObject(0).optString("name"))
        // «↩ Как было до пресета» работает и после своего
        assertTrue(MasterPresets.hasUndo(ctx))
    }
}
