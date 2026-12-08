package app.carsound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.*

/** «Бас-бустер» (1.0.92): предел подъёма баса до +30 дБ тумблером. Сверх того, что дают эквалайзеры и «Бас», середина и верх тише
 *  на разницу, низ остаётся где был. Выход не выше потолка, выключен — бит в бит как без него. */
class BoosterTest {
    private val fs = 48000.0
    private fun base(): Params { val p = Params(); p.comp.on = false; p.autoGain = false; p.dynAuto = false; p.lim.on = true; p.lim.apply("clean"); p.lim.ceil = -1.0
        p.smartLoud = false; p.bbOn = false; p.bass.on = true; p.bass.boost = 0.0; p.bass.sub = 0.0; p.bass.eqMode = "cap"; p.bass.cOn = false; p.bass.limOn = false; return p }
    private fun sine(f: Double, db: Double, sec: Double = 3.0): FloatArray { val n = (fs * sec).toInt(); val a = 10.0.pow(db / 20); val b = FloatArray(n * 2)
        for (k in 0 until n) { val v = (a * sin(2 * PI * f * k / fs)).toFloat(); b[2 * k] = v; b[2 * k + 1] = v }; return b }
    private fun run(p: Params, x: FloatArray): FloatArray { Processor.agAllowed = false; Procs.volDb = -10.0
        val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, true); val b = x.copyOf(); val n = b.size / 2
        var i = 0; while (i < n) { val m = minOf(480, n - i); val c = b.copyOfRange(2 * i, 2 * (i + m)); pr.process(c, m); System.arraycopy(c, 0, b, 2 * i, 2 * m); i += m }; return b }
    private fun rmsDb(b: FloatArray): Double { val n = b.size / 2; var e = 0.0; for (k in n / 2 until n) e += b[2 * k].toDouble().pow(2); return 10 * log10(e / (n - n / 2) + 1e-20) }
    private fun pkDb(b: FloatArray): Double { var m = 0.0; for (v in b) { assertTrue("NaN", v.isFinite()); m = max(m, abs(v.toDouble())) }; return 20 * log10(m + 1e-20) }

    @Test fun offIsBitIdentical() {
        val x = sine(55.0, -20.0); val y = sine(1000.0, -20.0); val s = FloatArray(x.size) { x[it] + y[it] }
        val a = run(base(), s); val p = base(); p.bstOn = false; p.bstCap = 30.0; val b = run(p, s)
        assertTrue("выключен — бит в бит", a.contentEquals(b))
        // включён, но предел не выше того, что уже есть, — бустер не работает, тоже бит в бит
        // (действует предел бустера — как предел «Баса» той же величины)
        val q = base(); q.bstOn = true; q.bstCap = 6.0; q.bass.boost = 8.0; val r = base(); r.bass.boost = 8.0; r.bass.cap = 6.0
        assertEquals(0.0, q.boosterDb(), 0.0); assertTrue("предел бустера ниже суммы — бустер молчит", run(q, s).contentEquals(run(r, s)))
    }

    @Test fun midsDownBassStays() {
        val on = base(); on.bstOn = true; on.bstCap = 18.0
        assertEquals("бустер = предел − то, что уже есть", 18.0, on.boosterDb(), 0.01)
        val k0 = rmsDb(run(base(), sine(1000.0, -20.0))); val k1 = rmsDb(run(on, sine(1000.0, -20.0)))
        val b0 = rmsDb(run(base(), sine(55.0, -20.0))); val b1Out = run(on, sine(55.0, -20.0)); val b1 = rmsDb(b1Out)
        println(String.format("1 кГц: %.1f → %.1f дБ; 55 Гц: %.1f → %.1f дБ", k0, k1, b0, b1))
        assertEquals("1 кГц тише на 18 дБ", -18.0, k1 - k0, 1.0)
        assertEquals("55 Гц на месте", 0.0, b1 - b0, 1.5)
        assertTrue("55 Гц не выше потолка", pkDb(b1Out) <= -1.0 + 0.05)
    }

    @Test fun neverAboveCeiling() {
        // поверх «Баса» с объёмом +12, громкий бас и середина вместе — пиков выше потолка нет
        val p = base(); p.bass.boost = 12.0; p.bass.sub = 6.0; p.bstOn = true; p.bstCap = 30.0
        assertTrue(p.boosterDb() > 5.0)
        val x = sine(45.0, -3.0); val y = sine(1000.0, -6.0); val s = FloatArray(x.size) { x[it] + y[it] }
        val o = run(p, s); val pk = pkDb(o)
        println(String.format("бустер %.1f дБ, пик %.2f дБFS", p.boosterDb(), pk))
        assertTrue("пик $pk выше потолка", pk <= -1.0 + 0.05)
    }

    @Test fun jsonKeepsFields() {
        val p = Params(); p.bstOn = true; p.bstCap = 27.0
        val q = Params(); q.fromJson(p.toJson()); assertTrue(q.bstOn); assertEquals(27.0, q.bstCap, 0.0)
        val o = p.toJson(); o.remove("bstOn"); o.remove("bstCap"); val r = Params(); r.fromJson(o)
        assertTrue("старый файл — бустер выкл", !r.bstOn); assertEquals(24.0, r.bstCap, 0.0)
        val w = p.toJson(); w.put("bstCap", 99.0); val z = Params(); z.fromJson(w); assertEquals("предел не выше +30", 30.0, z.bstCap, 0.0)
    }

    @Test fun capIsFactual() {
        // без бустера предел выше того, что дают эквалайзеры и «Бас», ничего не меняет: фактический = min(предел, сумма)
        val p = base(); p.bass.boost = 8.0; p.bass.sub = 4.0; p.bass.cap = 30.0
        val nat = p.bassNatural(); assertTrue("сумма $nat", nat in 11.0..13.0)
        val s = sine(55.0, -20.0); val a = run(p, s); val q = base(); q.bass.boost = 8.0; q.bass.sub = 4.0; q.bass.cap = kotlin.math.ceil(nat)
        assertTrue("предел +30 и предел = сумме — звук тот же", a.contentEquals(run(q, s)))
    }
}
