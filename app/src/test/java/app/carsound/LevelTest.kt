package app.carsound
import org.junit.Test
import kotlin.math.*
class LevelTest {
    init { Processor.agAllowed = false }
    @Test fun levelOverTime() {
        for (eqOn in listOf(true, false)) for (m4 in listOf(true, false)) {
            val p = Params(); p.sceneOn = true; p.matrix4 = m4; p.corners[0].ms = 3.28; p.corners[1].ms = 2.02; p.corners[2].ms = 2.24
            val pr = Processor(48000.0); pr.configure(p, eqOn)
            val r = java.util.Random(3); val n = 512; val buf = FloatArray(n * 2); var ph = 0.0
            val sb = StringBuilder("eq=$eqOn m4=$m4: ")
            for (sec in 0 until 8) { var e = 0.0; var c = 0
                for (b in 0 until 94) { for (k in 0 until n) { ph += 2 * PI * 110 / 48000; val s = (0.3 * sin(ph) + 0.1 * r.nextGaussian()).toFloat(); buf[2 * k] = s; buf[2 * k + 1] = s * 0.8f }
                    pr.process(buf, n); for (x in buf) { e += x * x; c++ } }
                sb.append(String.format("%.1f ", 10 * log10(e / c))) }
            println(sb)
        }
    }
}
