package app.carsound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Задержки и уровни каналов чипа на FYT — против «магнитолы», собранной по коду самой службы com.syu.ms
 * (module.sound.ck → AudioDevice → C7604 / C32107S, сборка 2021-11-11): те же проверки диапазонов, те же ответы.
 */
@RunWith(RobolectricTestRunner::class)
class FytDspTest {
    /** Служба FYT с драйвером AK7604 (C7604): команды 32/53/55, ответы 1/34/53/55/64 — как в прошивке. */
    open class FakeFyt(val chipId: Int = 11) {
        val ch = intArrayOf(69632, 73728, 135168, 139264)
        var dj = true; val dg = intArrayOf(25, 12, 12, 0); val dc = intArrayOf(8, 8, 8, 8, 8, 8); var da = true
        var bal = 8; var fade = 8; var mode = 1; var field = 1
        var ignoreDelay = false; val log = ArrayList<String>()
        fun up(code: Int, vararg a: Int) = FytDsp.onUpdate(code, a)
        /** Подписка: служба сразу присылает текущие значения (flush). */
        open fun subscribe() {
            FytDsp.subscribing()
            up(1, chipId); up(64, if (dj) 1 else 0); up(32, field); up(33, mode)
            for (i in 0..3) up(34, ch[i], dg[i])
            for (i in 0..3) up(53, ch[i], dc[i]); up(53, 65536, dc[4])   // как хранит драйвер: 16 − уровень
            up(55, if (da) 1 else 0)
            FytDsp.flushUntil = 0   // окно «как хранит драйвер» закончилось
        }
        private fun idx(c: Int) = ch.indexOf(c)
        open fun cmd(code: Int, a: IntArray): Boolean {
            log.add("$code ${a.joinToString(",")}")
            when (code) {
                32 -> if (a.size >= 2 && dj && !ignoreDelay) { var v = a[1]; if (v > 100 || v < 0) v = 0; val i = idx(a[0]); if (i >= 0 && dg[i] != v) { dg[i] = v; up(34, a[0], v) } }
                55 -> if (a.isNotEmpty()) { val z = a[0] != 1; if (da == z) { da = !z; if (da) field2Ic(); up(55, if (z) 0 else 1) } }
                53 -> if (a.size >= 2) speakerGain(a[0], a[1])
            }
            return true
        }
        fun speakerGain(c: Int, g: Int) { val i = idx(c); if (i < 0) return; if (dc[i] != 16 - g) { dc[i] = 16 - g; up(53, c, g) } }
        fun field2Ic() { if (!da) return; speakerGain(ch[0], maxOf(bal, fade)); speakerGain(ch[1], maxOf(16 - bal, fade)); speakerGain(ch[2], maxOf(bal, 16 - fade)); speakerGain(ch[3], maxOf(16 - bal, 16 - fade)) }
        fun level(i: Int) = 16 - dc[i]
    }
    /** Драйвер ADI C32107S: шкала задержки 0…160 (при режиме 33 = 1), каналы те же. */
    class FakeAdiS : FakeFyt(10) {
        init { dg.fill(0) }
        override fun cmd(code: Int, a: IntArray): Boolean { log.add("$code ${a.joinToString(",")}")
            if (code == 32 && a.size >= 2) { var v = a[1]; if (v > 160 || v < 0) v = 0; val i = ch.indexOf(a[0]); if (i >= 0 && dg[i] != v) { dg[i] = v; up(34, a[0], v) } }
            return true }
    }

    private fun fresh(f: FakeFyt): android.content.Context {
        FytDsp.chip = -1; FytDsp.stereo = -1; FytDsp.indep = -1; FytDsp.field = -1; FytDsp.mode = -1; FytDsp.dly.clear(); FytDsp.gain.clear(); FytDsp.resend()
        FytDsp.pending = false; FytDsp.lastPush = ""; FytDsp.echoMs = 150
        FytDsp.tx = { code, a -> f.cmd(code, a) }
        val app = org.robolectric.RuntimeEnvironment.getApplication(); Engine.app = app
        app.getSharedPreferences("fytdsp", 0).edit().clear().commit(); app.getSharedPreferences("hu_learn", 0).edit().clear().commit()
        f.subscribe(); return app
    }
    private fun params(vararg ms: Double) = Params().also { p -> p.huDelay = true; for (i in 0..3) p.corners[i].ms = ms[i] }

    @Test fun probeReadOnly() {
        val f = FakeFyt(); val app = fresh(f)
        assertTrue(FytDsp.canDelay()); assertTrue(FytDsp.canGain()); assertEquals("AK7604", FytDsp.prof()!!.name)
        assertEquals(8, FytDsp.gain[69632]); assertEquals(25, FytDsp.dly[69632])
        assertTrue("подписка ничего не шлёт", f.log.isEmpty())
        assertFalse("выключено, пока человек не включил", FytDsp.on(app))
        assertTrue(DspLearn.delayKnobs(app).all { it == null })
        println(FytDsp.describe())
    }
    @Test fun delaysPushVerifyRestore() {
        val f = FakeFyt(); val app = fresh(f); FytDsp.setOn(app, true)
        assertTrue(DspLearn.delayKnobs(app).all { it?.key == "fyt" })
        val p = params(1.5, 0.0, 3.0, 2.0); val ms = p.finalMs4()
        FytDsp.pushNow(app, p)
        for (i in 0..3) assertEquals("канал $i", Math.round(ms[i] * 12.5).toInt(), f.dg[i])
        assertTrue(FytDsp.lastPush, FytDsp.lastPush.startsWith("✔"))
        // ещё раз то же — ни одной команды
        val n0 = f.log.size; FytDsp.pushNow(app, p); assertEquals(n0, f.log.size)
        // магнитола после сна вернула своё — сверка досылает только расходящееся
        f.dg[2] = 7; f.up(34, 135168, 7)
        assertEquals(1, FytDsp.verify(app, p)); assertEquals(Math.round(ms[2] * 12.5).toInt(), f.dg[2])
        // «Как было»: заводские 25/12/12/0
        FytDsp.setOn(app, false); FytDsp.restore(app); Thread.sleep(400)
        assertEquals(listOf(25, 12, 12, 0), f.dg.toList())
    }
    @Test fun over8msClamped() {
        val f = FakeFyt(); val app = fresh(f); FytDsp.setOn(app, true)
        val p = params(0.0, 0.0, 11.0, 11.0); FytDsp.pushNow(app, p)
        assertTrue(FytDsp.over); assertEquals(100, f.dg[2]); assertEquals(0, f.dg[0])
    }
    @Test fun levelsIndependentAndBack() {
        val f = FakeFyt(); val app = fresh(f); FytDsp.setOn(app, true); FytDsp.setLvl(app, true)
        assertTrue(FytDsp.lvlOn(app)); assertTrue("lvl" in DspLearn.chipKinds(app))
        val p = params(0.0, 0.0, 0.0, 0.0); p.corners[0].db = 0.0; p.corners[1].db = -6.0; p.corners[2].db = -3.0; p.corners[3].mute = true
        FytDsp.pushNow(app, p)
        assertFalse("уровни отдельно от баланса", f.da)
        assertEquals(8, f.level(0)); assertEquals(6, f.level(1)); assertEquals(7, f.level(2)); assertEquals(0, f.level(3))
        // выключил уровни — снова от баланса (служба сама пересчитала)
        FytDsp.setLvl(app, false); FytDsp.pushNow(app, p)
        assertTrue(f.da); assertEquals(8, f.level(3))
    }
    @Test fun noEchoTurnsItselfOff() {
        val f = FakeFyt(); val app = fresh(f); FytDsp.setOn(app, true); f.ignoreDelay = true
        FytDsp.pushNow(app, params(3.0, 0.0, 0.0, 0.0))
        assertFalse(FytDsp.on(app)); assertTrue(FytDsp.badWhy(app)!!.contains("не подтвердила"))
        assertTrue(DspLearn.delayKnobs(app).all { it == null })
        println("сам выключился: ${FytDsp.lastPush}")
    }
    @Test fun otherChipNotOffered() {
        val f = FakeFyt(9); val app = fresh(f); FytDsp.setOn(app, true)
        assertFalse(FytDsp.canDelay()); assertFalse(FytDsp.on(app))
        FytDsp.pushNow(app, params(2.0, 0.0, 0.0, 0.0)); assertTrue(f.log.isEmpty())
    }
    @Test fun ak7604DelaysOffWhenStereoOff() {
        val f = FakeFyt(); f.dj = false; val app = fresh(f); FytDsp.setOn(app, true); assertFalse(FytDsp.on(app))
    }
    @Test fun adiScale160() {
        val f = FakeAdiS(); val app = fresh(f); FytDsp.setOn(app, true)
        assertEquals("ADI (C32107S)", FytDsp.prof()!!.name); assertFalse("уровни — только AK7604", FytDsp.canGain())
        val p = params(4.0, 0.0, 0.0, 0.0); FytDsp.pushNow(app, p)
        assertEquals(Math.round(p.finalMs4()[0] * 20.0).toInt(), f.dg[0])
    }
    @Test fun serviceDownIsPendingNotCached() {
        val f = FakeFyt(); val app = fresh(f); FytDsp.setOn(app, true)
        FytDsp.tx = { _, _ -> false }
        FytDsp.pushNow(app, params(3.0, 0.0, 0.0, 0.0)); assertTrue(FytDsp.pending); assertEquals(25, f.dg[0])
        FytDsp.tx = { code, a -> f.cmd(code, a) }
        FytDsp.verify(app, params(3.0, 0.0, 0.0, 0.0)); assertFalse(FytDsp.pending); assertEquals(38, f.dg[0])
    }
}
