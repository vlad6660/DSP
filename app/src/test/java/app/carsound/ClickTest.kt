package app.carsound
import org.junit.Test
import org.junit.Assert.assertTrue
import kotlin.math.*
class ClickTest {
    init { Processor.agAllowed = false }
    @Test fun noClicksWhileDragging() {
        val p = Params(); p.sceneOn = true; p.matrix4 = true; p.comp.on = false
        val pr = Processor(48000.0); pr.configure(p, true)
        val n = 512; val buf = FloatArray(n * 2); var ph = 0.0; var prev = 0f; var maxJump = 0f; var base = 0f
        for (b in 0 until 400) {
            if (b > 100 && b % 3 == 0) { p.corners[0].ms = (b % 40) * 0.2; p.corners[2].db = -((b % 7).toDouble()); p.corners[1].hp = if (b % 2 == 0) 80.0 else 0.0; pr.configure(p, true, Eq31.fitGains(48000.0, p.curve())) }
            for (k in 0 until n) { ph += 2 * PI * 200 / 48000; val s = (0.3 * sin(ph)).toFloat(); buf[2 * k] = s; buf[2 * k + 1] = s }
            pr.process(buf, n)
            for (k in 0 until n) { val j = abs(buf[2 * k] - prev); prev = buf[2 * k]; if (b in 20..100) base = max(base, j) else if (b > 100) maxJump = max(maxJump, j) }
        }
        println("скачок без изменений $base, при перетаскивании $maxJump")
        assertTrue(maxJump < base * 3)
    }
}
