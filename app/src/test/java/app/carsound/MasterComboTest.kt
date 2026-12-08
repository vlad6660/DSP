package app.carsound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MasterComboTest {
    @Test fun combineAndUndo() {
        val c = org.robolectric.RuntimeEnvironment.getApplication(); c.getSharedPreferences("master", 0).edit().clear().commit()
        val p = Params(); p.tone[0] = 1.0; p.toneOn = false; p.fromJson(p.toJson()); val orig = p.toJson().toString()   // как после загрузки
        MasterPresets.tap(c, p, "full"); assertEquals(listOf("full"), MasterPresets.selected(c, p)); assertEquals(3.0, p.tone[0], 1e-9)
        MasterPresets.setCombine(c, true)
        MasterPresets.tap(c, p, "rock")                                  // «Объёмно» + «Рок»
        assertEquals(listOf("full", "rock"), MasterPresets.selected(c, p)); assertEquals(3.0, p.tone[0], 1e-9)   // бюджет низа: с «Басом» низ тембра ≤ 3
        assertEquals(3.0, p.dynHead, 1e-9); assertTrue(p.comp.on)        // компрессор «Объёмно» остаётся (у «Рока» его нет)
        MasterPresets.tap(c, p, "full")                                  // убрать «Объёмно» — остаётся чистый «Рок»
        assertEquals(listOf("rock"), MasterPresets.selected(c, p)); assertEquals(3.0, p.tone[0], 1e-9); assertTrue(!p.comp.on)
        MasterPresets.setCombine(c, false); MasterPresets.tap(c, p, "pop"); assertEquals(listOf("pop"), MasterPresets.selected(c, p))
        p.tone[1] = 2.0                                                  // руками поменял — набор больше не «выбран»
        assertTrue(MasterPresets.selected(c, p).isEmpty())
        assertTrue(MasterPresets.undo(c, p)); assertEquals(orig.replace("\"mP\":\"\"", ""), p.toJson().toString().replace("\"mP\":\"\"", ""))
    }
}
