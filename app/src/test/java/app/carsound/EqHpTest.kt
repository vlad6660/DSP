package app.carsound
import org.junit.Test
import kotlin.math.*
class EqHpTest {
    init { Processor.agAllowed = true }
    @Test fun eqAudibleEverywhere() {
        val fs = 48000.0
        for (mode in listOf("car-dsp2", "hp", "car-matrix-ai")) for (ag in listOf(false, true)) {
            val p = Params(); p.comp.on = false; p.autoGain = ag; p.smartLoud = false
            when (mode) { "hp" -> p.listen = "hp"; "car-matrix-ai" -> { p.matrix4 = true; p.ai = true } }
            fun run(boost: Double): Pair<Double, Double> {
                for (k in 0 until 31) p.userN[k] = 0.0; p.userN[17] = boost   // 1 кГц
                val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, true, Eq31.fitGains(fs, p.curve()))
                val n = 48000 * 6; val blk = 512; val b = FloatArray(blk * 2); var e1 = 0.0; var e2 = 0.0; var t = 0
                val r = java.util.Random(3)
                while (t < n) { for (k in 0 until blk) { val s = (0.1 * sin(2 * PI * 1000 * (t + k) / fs) + 0.1 * sin(2 * PI * 300 * (t + k) / fs) + 0.02 * r.nextGaussian()).toFloat(); b[2 * k] = s; b[2 * k + 1] = s }
                    pr.process(b, blk)
                    if (t > n / 2) for (k in 0 until blk) { val w1 = 2 * PI * 1000 * (t + k) / fs; val w2 = 2 * PI * 300 * (t + k) / fs; e1 += b[2 * k] * sin(w1); e2 += b[2 * k] * sin(w2) }
                    t += blk }
                return 20 * log10(abs(e1) + 1e-9) to 20 * log10(abs(e2) + 1e-9)
            }
            val (a1, a2) = run(0.0); val (b1, b2) = run(10.0)
            println(String.format("%-14s AG=%-5s 1кГц %+.1f дБ, 300 Гц %+.1f дБ, разница %+.1f", mode, ag, b1 - a1, b2 - a2, (b1 - a1) - (b2 - a2)))
        }
    }
}
