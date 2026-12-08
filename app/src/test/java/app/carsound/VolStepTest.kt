package app.carsound

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.*

/** Шаг громкости в петле «после громкости»: на выходе — ровно один шаг, без скачка «через пару делений». */
class VolStepTest {
    private fun run(delayMs: Long): Double {
        val core = VolCore(); core.reset(true)
        val fs = 48000.0; val blk = 480; val lagMs = 140L   // звук в петле опаздывает на ~140 мс от «громкость поменялась»
        fun volAt(t: Long) = if (t < 6000) -24.0 else if (t < 9000) -21.0 else -27.0   // вверх на 2 деления, потом вниз
        var worst = 0.0; var t = 0L; var ph = 0.0
        val hist = ArrayDeque<Pair<Long, Double>>(); var applied = volAt(0); var seen = Double.NaN
        while (t < 12000) {
            val inVol = volAt(t - lagMs)                       // что уже слышно в захвате
            val buf = FloatArray(blk * 2) { i -> if (i % 2 == 0) { ph += 2 * PI * 200 / fs }; (0.5 * sin(ph) * 10.0.pow(inVol / 20)).toFloat() }
            val now = volAt(t); if (now != seen) { seen = now; hist.addLast(t to now) }
            while (hist.isNotEmpty() && t - hist.first().first >= delayMs) applied = hist.removeFirst().second
            core.step(buf, blk, fs, "on", applied, t, 0.0)
            var pk = 0f; for (x in buf) pk = max(pk, abs(x)); val outDb = 20 * log10(pk / 0.5)
            val want = volAt(t - lagMs) + min(36.0, -volAt(t - lagMs))   // «как у оригинала»: 0 дБ
            if (t > 1000 && abs(outDb - want) > 1.0) worst += 10.0   // сколько мс звук «не там» больше чем на 1 дБ
            t += 10
        }
        return worst
    }
    @Test fun step() {
        val now = run(0); val fix = run(140)
        println("Скачок на шагах громкости (мс с ошибкой >1 дБ): сразу ${now.toInt()} мс, с задержкой как у звука ${fix.toInt()} мс")
        assertTrue(fix < now && fix <= 20.0)
    }
}
