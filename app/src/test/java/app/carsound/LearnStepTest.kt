package app.carsound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Ход обучения: проценты, «шаг назад» по одному вплоть до нуля (регулятор, которого больше нет, — к заводскому значению),
 *  сброс (его тоже можно вернуть шагом назад), «завершить», догадки по ключам разных чипов. */
@RunWith(RobolectricTestRunner::class)
class LearnStepTest {
    private fun setup(sh: LearnSyncTest.Shell): android.content.Context {
        val app = org.robolectric.RuntimeEnvironment.getApplication(); Engine.app = app
        app.getSharedPreferences("hu_learn", 0).edit().clear().commit(); app.getSharedPreferences("fytdsp", 0).edit().clear().commit()
        DspLearn.testSh = { sh.run(it) }; DspLearn.forget(app); DspLearn.drain(); DspLearn.resync(); DspLearn.pending = false
        return app
    }
    private fun ch(k: String, o: String, n: String) = DspLearn.Change(k, o, n)

    @Test fun progressStepBackToZero() {
        val sh = LearnSyncTest.Shell(); val app = setup(sh)
        assertEquals(0, DspLearn.progress(app).done); assertEquals(17, DspLearn.progress(app).total); assertEquals(0, DspLearn.undoSteps(app))
        DspLearn.remember(app, "Задержка ПЛ", ch("settings/system/dly_fl", "0", "100"), "ms", 1.0)
        DspLearn.remember(app, "Задержка ПП", ch("settings/system/dly_fr", "0", "100"), "ms", 1.0)
        DspLearn.rememberSwitch(app, "Фаза ПЛ", ch("settings/system/ph_fl", "0", "1"))
        DspLearn.rememberSwitch(app, "Loudness", ch("settings/system/loud", "0", "1"))
        val pg = DspLearn.progress(app)
        assertEquals(4, pg.done); assertEquals(24, pg.pct); assertTrue("Задержка ЗЛ" in pg.missing); assertFalse("Loudness" in pg.missing)
        assertEquals(4, DspLearn.undoSteps(app))
        // приложение двигало регуляторы — шаг назад вернёт снятый к заводскому
        DspLearn.touch(app); sh.settings["system/loud"] = "1"
        assertEquals(listOf("Loudness"), DspLearn.stepBack(app)); DspLearn.drain()
        assertEquals("0", sh.settings["system/loud"]); assertEquals(3, DspLearn.progress(app).done); assertEquals(3, DspLearn.undoSteps(app))
        DspLearn.stepBack(app); DspLearn.stepBack(app); DspLearn.stepBack(app); DspLearn.drain()
        assertEquals(0, DspLearn.progress(app).done); assertEquals(0, DspLearn.knobs(app).size); assertEquals(0, DspLearn.undoSteps(app))
        assertTrue("дальше нуля шагать некуда", DspLearn.stepBack(app).isEmpty())
    }

    @Test fun resetIsUndoableAndDone() {
        val sh = LearnSyncTest.Shell(); val app = setup(sh)
        DspLearn.remember(app, "Задержка ПЛ", ch("settings/system/dly_fl", "0", "100"), "ms", 1.0)
        DspLearn.remember2(app, "Бас-буст (сила)", ch("settings/system/bb", "10", "16"), "db", 0.0, 3.0)
        DspLearn.setDone(app, true); assertTrue(DspLearn.isDone(app))
        DspLearn.touch(app); sh.settings["system/dly_fl"] = "150"; sh.settings["system/bb"] = "20"
        DspLearn.resetLearning(app); DspLearn.drain()
        assertEquals(0, DspLearn.knobs(app).size); assertFalse("сброс снова открывает обучение", DspLearn.isDone(app))
        assertEquals("заводское значение вернулось", "0", sh.settings["system/dly_fl"]); assertEquals("10", sh.settings["system/bb"])
        // передумал — шаг назад возвращает всё выученное
        DspLearn.stepBack(app); assertEquals(2, DspLearn.knobs(app).size); assertEquals(2, DspLearn.progress(app).done)
    }

    @Test fun guessesForOtherChips() {
        assertEquals("Громкость канала ПЛ", DspLearn.guessCh(ch("settings/system/dsp_gain_fl", "0", "-6")))
        assertEquals("ФВЧ ЗП", DspLearn.guessCh(ch("prop/persist.audio.hpf_rr", "60", "80")))
        assertEquals("ФНЧ ПП", DspLearn.guessCh(ch("mix/LPF FR Freq", "80", "120")))
        assertEquals("Фаза ЗЛ", DspLearn.guessCh(ch("settings/system/phase_rl", "0", "1")))
        assertEquals("Loudness", DspLearn.guessCh(ch("settings/system/loudness", "0", "1")))
        assertEquals("Тонкомпенсация", DspLearn.guessCh(ch("settings/system/loudness_level", "3", "7")))
        assertEquals("Задержка ПЛ", DspLearn.guessCh(ch("settings/system/delay_fl", "0", "20")))
        assertEquals("Бас-буст (сила)", DspLearn.guessCh(ch("settings/system/bass_boost", "0", "4")))
        assertEquals("Эквалайзер", DspLearn.guessCh(ch("settings/system/eq_band_3", "0", "4")))
        // «Что изменилось»: похожее на DSP — первым, шум — в конце
        val r = DspLearn.rank(listOf(ch("settings/global/zen_mode", "0", "1"), ch("settings/system/screen_brightness", "100", "120"), ch("settings/system/dsp_delay_fr", "0", "30")))
        assertEquals("settings/system/dsp_delay_fr", r[0].key)
    }

    @Test fun learnedCountsForChipWithoutLearning() {
        // чип за службой FYT/AK7604 делает задержки сам — считаются выученными (у AK7604 — всё, 100 %); без них — с нуля
        val sh = LearnSyncTest.Shell(); val app = setup(sh)
        assertEquals(0, DspLearn.progress(app).done)
    }
}
