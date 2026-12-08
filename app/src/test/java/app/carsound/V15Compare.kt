package app.carsound

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.*

/** Сравнение 1.0.15 и текущей версии: один и тот же файл теста в обеих версиях, одни сигналы и настройки — громкость, пики, клиппинг, искажения, АЧХ. */
@RunWith(RobolectricTestRunner::class)
class V15Compare {
    private val fs = 48000.0
    private fun music(n: Int, peakDb: Double): FloatArray {     // стерео: бочка 50 Гц, бас 80 Гц, середина, хэт — громкий мастер
        val r = java.util.Random(7); val b = FloatArray(n * 2); var mx = 0.0
        for (i in 0 until n) { val t = i / fs; val beat = (t * 2.0) % 1.0
            val kick = sin(2 * PI * 50 * t) * exp(-beat * 9) * 0.9; val bass = sin(2 * PI * 80 * t) * 0.35 * (0.6 + 0.4 * sin(2 * PI * 0.5 * t))
            val mid = (sin(2 * PI * 440 * t) + 0.5 * sin(2 * PI * 1250 * t)) * 0.18; val hat = (r.nextGaussian() * 0.05) * exp(-((t * 4) % 1.0) * 30)
            val l = kick + bass + mid + hat; val rr = kick + bass + 0.8 * mid + hat * 0.9; b[2 * i] = l.toFloat(); b[2 * i + 1] = rr.toFloat(); mx = max(mx, max(abs(l), abs(rr))) }
        val g = 10.0.pow(peakDb / 20) / mx; for (k in b.indices) b[k] = (b[k] * g).toFloat(); return b }
    private fun sine(n: Int, f: Double, db: Double): FloatArray { val a = 10.0.pow(db / 20); return FloatArray(n * 2) { (a * sin(2 * PI * f * (it / 2) / fs)).toFloat() } }
    private fun run(p: Params, x: FloatArray, quad: Boolean): Pair<FloatArray, Int> {
        Out.quadActive = quad; val pr = Processor(fs).apply { syncComp = true; configure(p, true) }
        val n = x.size / 2; val ch = if (quad) 4 else 2; val out = FloatArray(n * ch); val b = FloatArray(512); val q = FloatArray(1024); var pos = 0
        while (pos < n) { val m = min(256, n - pos); for (k in 0 until m * 2) b[k] = x[pos * 2 + k]
            if (quad) { pr.process(b, m, q); for (k in 0 until m * 4) out[pos * 4 + k] = q[k] } else { pr.process(b, m); for (k in 0 until m * 2) out[pos * 2 + k] = b[k] }
            pos += m }
        if (System.getProperty("cmp.clamp") != null || clamp) for (k in out.indices) out[k] = out[k].coerceIn(-1f, 1f)
        return out to ch }
    private var clamp = false
    private fun goertzel(y: FloatArray, ch: Int, c: Int, f: Double, from: Int): Double { val w = 2 * PI * f / fs; val k = 2 * cos(w); var s1 = 0.0; var s2 = 0.0; val n = y.size / ch
        for (i in from until n) { val s = y[i * ch + c] + k * s1 - s2; s2 = s1; s1 = s }; return sqrt(max(0.0, s1 * s1 + s2 * s2 - k * s1 * s2)) / ((n - from) / 2.0) }
    private val out = StringBuilder()
    private fun base(): Params { val p = Params(); p.fromJson(p.toJson()); return p }   // как после установки
    private fun measure(name: String, p: Params, quad: Boolean = false, vol: Double = -12.0) {
        Procs.volDb = vol; Processor.agAllowed = true
        for ((sig, x) in listOf("громко" to music(144000, -0.3), "тихо" to music(144000, -18.0))) {
            val (y, ch) = run(p, x, quad); val from = 48000 * y.size / ch / 144000 * 0 + 48000
            var e = 0.0; var pk = 0.0; var clips = 0; for (i in from * ch until y.size) { val a = abs(y[i].toDouble()); e += a * a; pk = max(pk, a); if (a >= 0.9999) clips++ }
            var ei = 0.0; for (i in from * 2 until x.size) ei += x[i] * x[i].toDouble()
            val rms = 10 * log10(e / ((y.size / ch - from) * ch)); val rmsIn = 10 * log10(ei / (x.size - from * 2))
            out.append(String.format(java.util.Locale.US, "%-34s %-6s RMS %6.2f дБ (вход %6.2f) пик %6.2f дБ клипов %d\n", name, sig, rms, rmsIn, 20 * log10(max(pk, 1e-9)), clips)) }
        // искажения: синус 1 кГц −6 дБ и 60 Гц −6 дБ — гармоники 2..5 к основной
        for (f in listOf(60.0, 1000.0)) { val (y, ch) = run(p, sine(96000, f, -6.0), quad); val fund = goertzel(y, ch, 0, f, 48000)
            val h = sqrt((2..5).sumOf { val v = goertzel(y, ch, 0, f * it, 48000); v * v })
            out.append(String.format(java.util.Locale.US, "%-34s синус %4.0f Гц: уровень %6.2f дБ, THD %6.3f %%\n", name, f, 20 * log10(max(fund, 1e-9)), 100 * h / max(fund, 1e-12))) }
        // АЧХ тихим синусом (−30 дБ) на 7 частотах
        val sb = StringBuilder(); for (f in listOf(40.0, 80.0, 160.0, 500.0, 1000.0, 4000.0, 12000.0)) { val (y, ch) = run(p, sine(48000, f, -30.0), quad); sb.append(String.format(java.util.Locale.US, " %5.0f:%+6.2f", f, 20 * log10(max(goertzel(y, ch, 0, f, 24000), 1e-9)) + 30)) }
        out.append(String.format("%-34s АЧХ%s\n", name, sb))
    }
    @Test fun compare() {
        measure("1 по умолчанию (2 канала)", base())
        measure("2 по умолчанию, громкость −30", base(), vol = -30.0)
        measure("3 Loudness 150% + бас-буст 6 дБ", base().apply { smartLoud = true; smartLoudAmt = 1.5; bbOn = true; bbDb = 6.0 }, vol = -30.0)
        measure("4 компрессор + лимитер", base().apply { comp.on = true; lim.on = true })
        measure("5 «Бас» вкл", base().apply { bass.on = true })
        measure("6 всё сразу (EQ+6 низ, LD, BB, Бас)", base().apply { for (i in userN.indices) userN[i] = if (i < 8) 6.0 else 0.0; smartLoud = true; smartLoudAmt = 1.5; bbOn = true; bbDb = 6.0; bass.on = true; comp.on = true; lim.on = true }, vol = -30.0)
        measure("7 лимитер выкл, EQ +6 низ", base().apply { lim.on = false; for (i in userN.indices) userN[i] = if (i < 8) 6.0 else 0.0 })
        clamp = true
        measure("7r то же, что слышно (выход ≤ 0 дБ)", base().apply { lim.on = false; for (i in userN.indices) userN[i] = if (i < 8) 6.0 else 0.0 })
        clamp = false
        measure("8 матрица 4→2", base().apply { matrix4 = true })
        measure("9 4 выхода", base().apply { outCh = 4 }, quad = true)
        measure("10 DSP магнитолы (задержки чипом)", base().apply { huDelay = true })
        measure("11 линейная фаза", base().apply { eqLin = true; for (i in userN.indices) userN[i] = if (i < 8) 3.0 else 0.0 })
        java.io.File("/tmp/cmp/result_" + System.getProperty("cmp.tag", "x") + ".txt").writeText(out.toString())
        java.io.File("/tmp/cmp/last.txt").writeText(out.toString())
    }
}
