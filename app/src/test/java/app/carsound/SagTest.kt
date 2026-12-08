package app.carsound
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.*
/** «Защита от просадки питания»: резкий удар баса после тишины и бочка поверх ровного баса — ниже на всплеске, ровный бас тот же;
 *  выключена или на тихой громкости — звук бит в бит как без неё. */
class SagTest {
    private val fs = 48000.0
    private fun run(sag: Boolean, amt: Double, x: FloatArray): FloatArray { val b = BassFx().apply { on = true; boost = 0.0; sub = 0.0; cOn = false; limOn = false; subsonic = 0.0; smooth = 0.0; warm = 0.0; boomCut = 0.0; mono = true; this.sag = sag; sagDb = 6.0; fc = 100.0 }
        val p = BassProc(fs); p.set(b); p.sagAmt = amt; val y = x.copyOf(); val B = 480; var i = 0; while (i + B <= y.size / 2) { val c = y.copyOfRange(2 * i, 2 * (i + B)); p.sagAmt = amt; p.process(c, B); System.arraycopy(c, 0, y, 2 * i, 2 * B); i += B }; return y }
    private fun pk(y: FloatArray, a: Double, b: Double): Double { var m = 0.0; for (i in (a * fs).toInt() until (b * fs).toInt()) m = max(m, abs(y[2 * i].toDouble())); return 20 * log10(m + 1e-9) }
    @Test fun sag() {
        val n = (6 * fs).toInt(); val x = FloatArray(n * 2)
        for (i in 0 until n) { val t = i / fs; var v = 0.0
            if (t >= 1.0 && t < 3.0) v += 0.45 * sin(2 * PI * 45 * t)          // ровный длинный бас
            if (t >= 4.0) { val k = (t - 4.0) % 0.5; v += 0.08 * sin(2 * PI * 50 * t) + 0.85 * exp(-k * 14) * sin(2 * PI * (45 + 30 * exp(-k * 30)) * k) }   // удары после тишины поверх тихого баса
            x[2 * i] = v.toFloat(); x[2 * i + 1] = v.toFloat() }
        val off = run(false, 1.0, x); val on = run(true, 1.0, x); val quiet = run(true, 0.0, x)
        val sOff = pk(off, 1.5, 2.9); val sOn = pk(on, 1.5, 2.9); val hOff = pk(off, 4.4, 5.9); val hOn = pk(on, 4.4, 5.9)
        println(String.format("ровный бас: %.2f → %.2f дБ · удары: %.2f → %.2f дБ", sOff, sOn, hOff, hOn))
        assertTrue("ровный бас не трогается", abs(sOn - sOff) < 0.3)
        assertTrue("удары ниже хотя бы на 2,5 дБ", hOff - hOn > 2.5)
        assertTrue("на тихой громкости — бит в бит", quiet.indices.all { quiet[it] == off[it] })
        // ровный бас — ни на каком уровне не тише (защита срезает только всплеск удара)
        for (amp in listOf(0.2, 0.5, 0.9)) { val t = FloatArray(n * 2) { val tt = (it / 2) / fs; (amp * sin(2 * PI * 50 * tt)).toFloat() }
            val d = pk(run(false, 1.0, t), 2.0, 5.0) - pk(run(true, 1.0, t), 2.0, 5.0); assertTrue("ровный бас $amp не тише: $d", abs(d) < 0.1) }
    }
}
