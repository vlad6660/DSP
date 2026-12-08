package app.carsound

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

/** «Динамика от громкости»: выше порога хрипа усилителя пик на выходе ниже ровно на столько, на сколько громкость выше порога;
 *  в середине громкости звук бит в бит как без неё; на тихой — плотнее, без клипов; в наушниках не работает. */
class VolDynTest {
    private fun sig(sec: Double = 3.0): FloatArray { val n = (48000 * sec).toInt()
        return FloatArray(n * 2) { val t = (it / 2) / 48000.0; (0.7 * sin(2 * PI * 50 * t) * (0.5 + 0.5 * sin(2 * PI * 2 * t)) + 0.2 * sin(2 * PI * 1000 * t)).toFloat() } }
    private fun run(p: Params, vol: Double, x: FloatArray = sig()): FloatArray { Processor.agAllowed = true; Out.quadActive = false; Procs.volDb = vol
        val pr = Processor(48000.0).apply { syncComp = true; configure(p, true) }; val y = x.copyOf(); val b = FloatArray(960); var i = 0
        while (i < y.size / 2) { val m = min(480, y.size / 2 - i); System.arraycopy(y, 2 * i, b, 0, 2 * m); pr.process(b, m); System.arraycopy(b, 0, y, 2 * i, 2 * m); i += m }; return y }
    private fun pk(y: FloatArray, from: Int = 48000) = 20 * log10((from until y.size).maxOf { abs(y[it]).toDouble() })
    private fun base() = Params().also { it.fromJson(it.toJson()); it.lim.on = true; it.lim.apply("solid"); it.lim.guard = false; it.autoGain = false }

    @Test fun cutAndDense() {
        assertEquals(0.0, VolDyn.cut(-20.0, -12.0), 1e-9); assertEquals(1.0, VolDyn.cut(-12.0, -12.0), 1e-9); assertEquals(4.0, VolDyn.cut(-9.0, -12.0), 1e-9)
        assertEquals(9.0, VolDyn.cut(0.0, -20.0), 1e-9); assertEquals(0.0, VolDyn.cut(Double.NaN, -12.0), 1e-9)
        assertEquals(0.0, VolDyn.dense(-20.0), 1e-9); assertEquals(3.0, VolDyn.dense(-40.0), 1e-9); assertEquals(1.5, VolDyn.dense(-32.0), 1e-9)
    }
    @Test fun deterministic() { val a = run(base(), -18.0); val b = run(base(), -18.0); val d = a.indices.count { a[it] != b[it] }; println("разных отсчётов при одинаковых настройках: $d"); assertEquals(0, d) }
    @Test fun midVolumeBitExact() {
        // середина громкости: ни потолка, ни плотности — бит в бит как без выключателя
        val a = run(base(), -18.0); val b = run(base().also { it.volDyn = true; it.ampVol = -12.0 }, -18.0)
        assertTrue(a.indices.all { a[it] == b[it] })
    }
    @Test fun aboveAmpCeilingDrops() {
        val off = pk(run(base(), -6.0)); val on = pk(run(base().also { it.volDyn = true; it.ampVol = -12.0 }, -6.0))
        println("громкость −6, порог −12: пик без %.2f, с %.2f".format(off, on))
        // запас считается от −1 дБ: без выключателя (−6+14)/14·3,5 = 2 дБ; с ним — 7 дБ (−6 − (−12) + 1)
        assertEquals(-1.0 - 2.0, off, 0.3); assertEquals(-1.0 - 7.0, on, 0.3)
    }
    @Test fun quietDenserNoClip() {
        // тихое место песни (−26 дБ): на громкости −40 — на 3 дБ громче; громкое место — без клипов, не выше потолка
        val q = sig().also { for (i in it.indices) it[i] *= 0.05f }
        val off = run(base(), -40.0, q); val on = run(base().also { it.volDyn = true }, -40.0, q)
        fun rms(y: FloatArray) = 10 * log10((48000 until y.size).sumOf { y[it] * y[it].toDouble() } / (y.size - 48000))
        val d = rms(on) - rms(off); println("тихо −40, тихое место: громче на %.2f дБ".format(d)); assertEquals(3.0, d, 0.3)
        val loud = run(base().also { it.volDyn = true }, -40.0); println("тихо −40, громкое место: пик %.2f".format(pk(loud))); assertTrue(pk(loud) <= -0.9)
    }
    @Test fun headphonesUntouched() {
        val p1 = base().also { it.setListen("hp") }; val p2 = base().also { it.setListen("hp"); it.volDyn = true; it.ampVol = -30.0 }
        val a = run(p1, -3.0); val b = run(p2, -3.0); assertTrue(a.indices.all { a[it] == b[it] })
    }
    @Test fun saved() { val p = base(); p.volDyn = true; p.ampVol = -17.0; val q = Params(); q.fromJson(p.toJson()); assertTrue(q.volDyn); assertEquals(-17.0, q.ampVol, 1e-9) }
}
