package app.carsound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Выбранные пресеты на всю систему: подсветка не гаснет от того, что приложение меняет само (замеры петли и т. п.);
 *  повторное нажатие / второй пресет собираются от «как было», а не поверх уже применённого (бас не складывается);
 *  правки того, что пресеты не трогают, не теряются при пересборке набора. */
@RunWith(RobolectricTestRunner::class)
class PresetSelTest {
    private fun ctx(): android.content.Context { val app = org.robolectric.RuntimeEnvironment.getApplication(); Engine.app = app
        app.getSharedPreferences("master", 0).edit().clear().commit(); return app }
    @Test fun selectionSurvivesAutoChanges() {
        val c = ctx(); val p = Params(); p.sceneOn = false
        MasterPresets.tap(c, p, "heavy"); assertEquals(listOf("heavy"), MasterPresets.selected(c, p))
        // приложение само: замер петли, признак исправности, режим громкости петли
        p.submixOk = !p.submixOk; p.loopVolMode = p.loopVolMode + 1
        assertEquals("подсветка на месте", listOf("heavy"), MasterPresets.selected(c, p))
        // ручная правка того, что пресет поменял (эквалайзер/тембр) — выбор снимается, как и задумано
        val q = Params().also { it.fromJson(p.toJson()) }; q.tone[0] = q.tone[0] + 3.0
        assertTrue(MasterPresets.selected(c, q).isEmpty())
    }
    @Test fun noStackingAfterAutoChange() {
        val c = ctx(); val p = Params(); p.sceneOn = false; MasterPresets.setCombine(c, true)
        MasterPresets.tap(c, p, "bass"); val once = p.toJson().toString()
        p.submixOk = !p.submixOk   // само поменялось
        MasterPresets.tap(c, p, "rap"); MasterPresets.tap(c, p, "rap")   // добавил и убрал «Рэп»
        val a = org.json.JSONObject(once); val b = org.json.JSONObject(p.toJson().toString())
        // всё, что задаёт пресет, — как после одного «Баса» (раньше второй круг строился поверх уже поднятого)
        for (k in listOf("tone", "bassFx", "comp", "lim", "userN", "sLd", "bbDb")) assertEquals(k, a.opt(k)?.toString(), b.opt(k)?.toString())
    }
    @Test fun unrelatedEditsKept() {
        val c = ctx(); val p = Params(); p.sceneOn = false; MasterPresets.setCombine(c, true)
        MasterPresets.tap(c, p, "heavy")
        p.corners[0].ms = 2.75   // задержка ПЛ — пресеты её не трогают
        MasterPresets.tap(c, p, "vocal")
        assertEquals(2.75, p.corners[0].ms, 1e-9); assertEquals(setOf("heavy", "vocal"), MasterPresets.selected(c, p).toSet())
    }
}

/** Пресеты вкладок (EQ, «Бас», динамика): подсветка держится и с целыми числами в настройках. */
@RunWith(RobolectricTestRunner::class)
class AreaPresetTest {
    @Test fun areaHighlightWholeNumbers() {
        val app = org.robolectric.RuntimeEnvironment.getApplication(); Engine.app = app; app.getSharedPreferences("pundo", 0).edit().clear().commit()
        val p = Params(); p.preGain = -1.5
        PresetUndo.apply(app, "dyn", "x", p) { q -> q.preGain = -3.0; q.comp.thr = -20.0 }
        assertEquals("x", PresetUndo.current(app, "dyn", p))
        p.loopVolMode = p.loopVolMode + 1; assertEquals("x", PresetUndo.current(app, "dyn", p))
        p.preGain = -2.0; assertEquals(null, PresetUndo.current(app, "dyn", p))
    }
}
