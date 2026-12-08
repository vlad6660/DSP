package app.carsound

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

/** Дополнения движка: восстановление верхов, одинаковая громкость треков, ширина по частотам, коррекция по ушам. Отчёт — /tmp/extras.txt. */
class ExtrasTest {
    private val fs = 48000.0; private val rep = StringBuilder()
    private fun noise(n: Int, seed: Int, lpHz: Double, amp: Double): FloatArray { val r = java.util.Random(seed.toLong()); val lp = Array(8) { Biquad().apply { pass(fs, lpHz, 0.7071, false) } }
        return FloatArray(n * 2) { i -> var x = r.nextGaussian() * amp; if (lpHz < 20000) for (k in (if (i % 2 == 0) 0 until 4 else 4 until 8)) x = lp[k].process(x); x.toFloat() } }
    private fun run(f: (FloatArray, Int) -> Unit, x: FloatArray): FloatArray { val y = x.copyOf(); val b = FloatArray(512); var p = 0; while (p < y.size / 2) { val m = min(256, y.size / 2 - p); System.arraycopy(y, 2 * p, b, 0, 2 * m); f(b, m); System.arraycopy(b, 0, y, 2 * p, 2 * m); p += m }; return y }
    private fun bandDb(y: FloatArray, lo: Double, hi: Double, from: Int): Double { val n = 8192; val a = DoubleArray(2 * n); var e = 0.0; var cnt = 0
        var st = from; while (st + n <= y.size / 2) { for (k in 0 until n) { a[2 * k] = y[2 * (st + k)] * (0.5 - 0.5 * cos(2 * PI * k / n)); a[2 * k + 1] = 0.0 }; Convolver.fft(a, false)
            for (k in (lo / fs * n).toInt() until (hi / fs * n).toInt()) e += a[2 * k] * a[2 * k] + a[2 * k + 1] * a[2 * k + 1]; cnt++; st += n }
        return 10 * log10(e / cnt + 1e-30) }
    @Test fun hfRestore() {
        val ex = Extras(fs); ex.hfAmt = 1.0
        // как у MP3: шум, срезанный «стеной» на 16 кГц (БПФ)
        val N = 1 shl 18; val r = java.util.Random(1); val x = FloatArray(N * 2)
        for (c in 0..1) { val a = DoubleArray(2 * N); for (k in 0 until N) a[2 * k] = r.nextGaussian() * 0.1; Convolver.fft(a, false)
            for (k in 0 until N) { val f = (if (k <= N / 2) k else N - k) * fs / N; if (f > 16000) { a[2 * k] = 0.0; a[2 * k + 1] = 0.0 } }; Convolver.fft(a, true); for (k in 0 until N) x[2 * k + c] = (a[2 * k] / N).toFloat() }
        val y = run({ b, n -> ex.hfr(b, n) }, x)
        val before = bandDb(x, 16500.0, 20000.0, 96000); val after = bandDb(y, 16500.0, 20000.0, 96000); val below = bandDb(x, 12000.0, 15000.0, 96000)
        rep.append(String.format("верх срезан на 16 кГц → найден срез %.0f Гц; 16,5–20 кГц было %.0f дБ, стало %.0f дБ (под срезом %.0f дБ)\n", ex.cutHz, before - below, after - below, below - below))
        assertTrue(ex.cutHz in 14500.0..17500.0); assertTrue(after > before + 15)
        val ex2 = Extras(fs); ex2.hfAmt = 1.0; val f = noise(48000 * 3, 2, 30000.0, 0.1); val g = run({ b, n -> ex2.hfr(b, n) }, f)
        var d = 0.0; for (i in f.indices) d = max(d, abs((g[i] - f[i]).toDouble()))
        rep.append(String.format("полная полоса → срез %.0f Гц, изменение звука %.1e\n", ex2.cutHz, d)); assertEquals(0.0, ex2.cutHz, 0.1); assertTrue(d < 1e-3)
    }
    @Test fun trackLevels() {
        val ex = Extras(fs); ex.normOn = true; ex.target = -16.0
        val loud = noise(48000 * 8, 3, 20000.0, 0.3); val gap = FloatArray(48000 * 2 * 2); val quiet = noise(48000 * 8, 4, 20000.0, 0.03)
        val x = loud + gap + quiet; val y = run({ b, n -> ex.norm(b, n) }, x)
        fun lvl(a: FloatArray, s: Int, e: Int) = 10 * log10((s until e).sumOf { a[it].toDouble().pow(2) } / (e - s))
        val l1 = lvl(y, 2 * 48000 * 6, 2 * 48000 * 8); val l2 = lvl(y, 2 * 48000 * 16, 2 * 48000 * 18); val q0 = lvl(y, 2 * 48000 * 10, 2 * 48000 * 10 + 2 * 4800)
        rep.append(String.format("громкий трек → %.1f дБ, тихий (−20 дБ) → %.1f дБ: разница %.1f дБ (было 20); начало тихого трека — %.1f дБ к исходному\n", l1, l2, l1 - l2, q0 - lvl(x, 2 * 48000 * 10, 2 * 48000 * 10 + 2 * 4800)))
        assertTrue(abs(l1 - l2) < 6.0)   // тихий поднимается не больше +9 дБ — честный предел
    }
    @Test fun widthAndEar() {
        val ex = Extras(fs); ex.setWidth(120.0, 6.0); val r = java.util.Random(5)
        val mono = FloatArray(48000) { i -> if (i % 2 == 0) (r.nextGaussian() * 0.1).toFloat() else 0f }.also { for (i in 0 until it.size step 2) it[i + 1] = it[i] }
        val y = run({ b, n -> ex.width(b, n) }, mono); var d = 0.0; for (i in 4800 until y.size) d = max(d, abs((y[i] - mono[i]).toDouble()))
        rep.append(String.format("бас в центр + верхи шире: моно-звук изменился на %.1e (не меняется)\n", d)); assertTrue(d < 1e-4)
        val e = Extras(fs); val L = DoubleArray(10); L[6] = 6.0; e.setEar(true, L, DoubleArray(10)); val s = FloatArray(48000 * 2) { i -> (0.1 * sin(2 * PI * 2000 * (i / 2) / fs)).toFloat() }
        val z = run({ b, n -> e.ear(b, n) }, s); val gl = 20 * log10(z.filterIndexed { i, _ -> i % 2 == 0 }.drop(20000).maxOf { abs(it) } / 0.1); val gr = 20 * log10(z.filterIndexed { i, _ -> i % 2 == 1 }.drop(20000).maxOf { abs(it) } / 0.1)
        rep.append(String.format("ухо: левое +6 дБ на 2 кГц → %.1f / правое %.1f дБ\n", gl, gr)); assertTrue(abs(gl - 6) < 0.6 && abs(gr) < 0.2)
    }
    @org.junit.After fun out() { java.io.File("/tmp/extras.txt").appendText(rep.toString()) }
}
