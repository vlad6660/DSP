package app.carsound

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.*

/** Лимитер низа: на ударах баса голос (1 кГц) не проседает, пик — под потолком. */
class BassLimTest {
    private fun run(bassFirst: Boolean): Triple<Double, Double, Double> {
        val fs = 48000.0; Processor.agAllowed = false; Procs.volDb = -10.0
        val p = Params(); p.comp.on = false; p.autoGain = false; p.dynAuto = false; p.lim.apply("clean"); p.lim.bassFirst = bassFirst
        p.bbOn = true; p.bbHz = 54.0; p.bbDb = 8.0; p.bbSmart = false; p.smartLoud = false
        val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, true)
        val n = (fs * 4).toInt(); val b = FloatArray(n * 2)
        for (k in 0 until n) { val t = k / fs; val bassOn = (t % 1.0) < 0.5
            val v = 0.25 * sin(2 * PI * 1000 * t) + (if (bassOn) 0.6 * sin(2 * PI * 55 * t) else 0.0); b[2 * k] = v.toFloat(); b[2 * k + 1] = v.toFloat() }
        var i = 0; while (i < n) { val m = minOf(480, n - i); val c = b.copyOfRange(2 * i, 2 * (i + m)); pr.process(c, m); System.arraycopy(c, 0, b, 2 * i, 2 * m); i += m }
        // 1 кГц: узкая полоса
        val bp1 = Biquad().apply { pass(fs, 1000.0, 8.0, false) }; val bp2 = Biquad().apply { pass(fs, 1000.0, 8.0, true) }
        var eOn = 0.0; var nOn = 0; var eOff = 0.0; var nOff = 0; var pk = 0.0
        for (k in 0 until n) { val t = k / fs; val x = b[2 * k].toDouble(); pk = max(pk, abs(x)); val y = bp2.process(bp1.process(x))
            if (t > 1.0) { val ph = t % 1.0; if (ph in 0.1..0.45) { eOn += y * y; nOn++ } else if (ph in 0.6..0.95) { eOff += y * y; nOff++ } } }
        val pump = 10 * log10((eOn / nOn) / (eOff / nOff))
        return Triple(pump, 20 * log10(pk), Procs.limCut)
    }
    @Test fun noPumping() {
        val ag = Processor.agAllowed; val vd = Procs.volDb; val off = run(false); val on = run(true); Processor.agAllowed = ag; Procs.volDb = vd
        println(String.format("Голос на ударе баса: общий лимитер %.1f дБ (пик %.2f, лимитер −%.1f); с лимитером низа %.1f дБ (пик %.2f, лимитер −%.1f)", off.first, off.second, off.third, on.first, on.second, on.third))
        assertTrue(abs(on.first) < 1.0 && abs(on.first) < abs(off.first) && on.second <= 0.0)
    }
}
