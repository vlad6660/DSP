package app.carsound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Обучение: фильтр «на пару» (зона, как в родных меню) — один регулятор на ПЛ и ПП; шаги с пропуском; проверка магнитолы запоминается. */
@RunWith(RobolectricTestRunner::class)
class LearnZoneTest {
    private fun app(): android.content.Context { val a = org.robolectric.RuntimeEnvironment.getApplication(); Engine.app = a
        a.getSharedPreferences("hu_learn", 0).edit().clear().commit(); a.getSharedPreferences("learn", 0).edit().clear().commit(); Ak7604.presentC = false; Ak7604.familyC = false; return a }

    @Test fun pairKnob() { val c = app()
        // родное меню: «ФВЧ перед» — один ключ; было 0 → стало 80 (Гц)
        DspLearn.remember(c, "ФВЧ перед (пара)", DspLearn.Change("settings/system/xover_front_hpf", "0", "80"), "hz", 80.0)
        val kn = DspLearn.knobs(c); assertEquals(listOf("ФВЧ ПЛ", "ФВЧ ПП"), kn.map { it.name }); assertEquals(1, kn.map { it.key }.distinct().size)
        val ks = DspLearn.chipKinds(c); assertTrue(ks.containsAll(listOf("hp", "hp:0", "hp:1", "pair"))); assertFalse("hp:2" in ks)
        val p = Params(); p.huDelay = true; p.huChip = ks
        assertTrue("пара держится одинаковой", p.fltPaired()); assertTrue(p.chipDoes("hp", 1)); assertFalse("тыл — у движка", p.chipDoes("hp", 2))
        p.corners[0].hp = 100.0; p.alignPairs(); assertEquals(100.0, p.corners[1].hp, 0.0)
        assertEquals("100", DspLearn.desired(c, p)["settings/system/xover_front_hpf"])
        // догадка по ключу: зона без канала — пара, а не «ПЛ»
        assertEquals("ФВЧ перед (пара)", DspLearn.guessCh(DspLearn.Change("settings/system/xover_front_hpf", "60", "80")))
        assertEquals("ФНЧ тыл (пара)", DspLearn.guessCh(DspLearn.Change("persist.dsp.rear_lpf", "20000", "8000")))
    }

    @Test fun stepsAndSkip() { val c = app()
        val p0 = DspLearn.progress(c); assertEquals("Задержка ПЛ", DspLearn.nextStep(c)); assertTrue(DspLearn.stepHow("Задержка ПЛ").contains("ПЛ"))
        DspLearn.skip(c, "Задержка ПЛ"); val p1 = DspLearn.progress(c)
        assertEquals("пропущенное не входит в итог", p0.total - 1, p1.total); assertTrue("Задержка ПЛ" in p1.skipped); assertEquals("Задержка ПП", DspLearn.nextStep(c))
        assertEquals(6, DspLearn.stepNames("ФВЧ").size)
        DspLearn.resetLearning(c); assertTrue(DspLearn.skipped(c).isEmpty())
    }

    @Test fun waysRemembered() { val c = app()
        DspLearn.ways = null; c.getSharedPreferences("hu_learn", 0).edit().putString("ways", org.json.JSONArray().put(org.json.JSONObject().put("ok", true).put("t", "Shizuku").put("d", "есть")).toString()).commit()
        val w = DspLearn.waysSaved(c)!!; assertEquals("Shizuku", w[0].title); DspLearn.ways = null
    }
}
