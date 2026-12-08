package app.carsound

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.*

/** «Громкость в петле — Авто» на телефоне: громкость не ниже −12 дБ, шаг кнопки 1,5–3 дБ.
 *  Замер при смене громкости должен решить сам: звук приходит убавленным → «добавлять», полным → «не добавлять». */
class VolMeasureTest {
    /** post — звук в петлю приходит уже убавленным громкостью; step — шаг одного нажатия, дБ. */
    private fun run(post: Boolean, step: Double): VolCore {
        val core = VolCore(); core.reset(false)
        val fs = 48000.0; val blk = 480; val lag = 140L
        // громкость −8 дБ; три нажатия вниз (по 300 мс), пауза, три вверх, пауза, ещё раз вниз и вверх
        val ev = ArrayList<Pair<Long, Double>>(); var v = -8.0; ev.add(0L to v)
        var t0 = 6000L
        repeat(2) { for (k in 0 until 3) { v -= step; ev.add(t0 + k * 300L to v) }; t0 += 4000; for (k in 0 until 3) { v += step; ev.add(t0 + k * 300L to v) }; t0 += 4000 }
        fun volAt(t: Long): Double { var x = ev[0].second; for ((tt, vv) in ev) if (tt <= t) x = vv; return x }
        var t = 0L; var ph = 0.0
        while (t < t0 + 3000) {
            val inVol = if (post) volAt(t - lag) else 0.0
            val env = 0.35 + 0.15 * sin(2 * PI * t / 700.0)   // музыка: уровень гуляет
            val buf = FloatArray(blk * 2) { i -> if (i % 2 == 0) ph += 2 * PI * 220 / fs; (env * sin(ph) * 10.0.pow(inVol / 20)).toFloat() }
            core.step(buf, blk, fs, "auto", volAt(t - lag), t, 0.0)
            t += 10
        }
        println("post=$post шаг ${step} дБ → решено: post=${core.post} veto=${core.veto} голоса ${core.votes} замер ${core.measured}")
        return core
    }
    @Test fun phoneSmallSteps() {
        val a = run(true, 1.5); assertTrue("убавленный звук: должно решиться «добавлять»", a.post && !a.veto)
        val b = run(false, 1.5); assertTrue("полный звук: должно решиться «не добавлять»", b.veto && !b.post)
        val c = run(true, 3.0); assertTrue("шаг 3 дБ, убавленный: «добавлять»", c.post && !c.veto)
        val d = run(false, 3.0); assertTrue("шаг 3 дБ, полный: «не добавлять»", d.veto && !d.post)
    }
}
