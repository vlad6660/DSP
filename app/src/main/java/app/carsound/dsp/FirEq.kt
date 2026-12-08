package app.carsound

import kotlin.math.*

/**
 * Эквалайзер с линейной фазой: та же АЧХ, что у 31 колокола обычного EQ, но все частоты задерживаются одинаково —
 * форма волны (атака барабана, щипок струны) не «размазывается» по времени.
 *
 * Как устроен: АЧХ обычного EQ превращается в симметричный фильтр из 8192 отводов (расчёт — в фоне, не в звуковом потоке),
 * звук сворачивается с ним по блокам через БПФ (32 куска по 256 отводов — нагрузка маленькая и ровная).
 * Цена: задержка 4352 сэмпла (91 мс при 48 кГц): узкие полосы баса (63 Гц, 1/3 октавы) короче не сделать точно — музыке всё равно, видео чуть отстаёт.
 * Смена кривой — плавный переход за один блок (5 мс), без щелчка.
 */
class FirEq(private val fs: Double) {
    companion object {
        const val B = 256; const val P = 32; const val TAPS = B * P; const val N = 2 * B
        /** Полная задержка, сэмплы: середина фильтра + один блок накопления. */
        const val LATENCY = TAPS / 2 + B
        private val pool = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "cs-fir").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    }
    private class Filt { val re = Array(P) { FloatArray(B + 1) }; val im = Array(P) { FloatArray(B + 1) } }
    @Volatile private var cur: Filt? = null
    @Volatile private var next: Filt? = null
    private val want = java.util.concurrent.atomic.AtomicReference<DoubleArray?>(null)
    var sync = false
    val ready get() = cur != null || next != null

    // БПФ на 512 точек (блок) и на 8192 (расчёт фильтра)
    private class Fft(val n: Int) {
        val rev = IntArray(n).also { r -> var j = 0; for (i in 0 until n) { r[i] = j; var b = n shr 1; while (j and b != 0) { j = j xor b; b = b shr 1 }; j = j or b } }
        val cs = DoubleArray(n / 2) { cos(-2 * PI * it / n) }; val sn = DoubleArray(n / 2) { sin(-2 * PI * it / n) }
        fun run(r: DoubleArray, i: DoubleArray, inv: Boolean) {
            for (k in 0 until n) { val j = rev[k]; if (k < j) { var t = r[k]; r[k] = r[j]; r[j] = t; t = i[k]; i[k] = i[j]; i[j] = t } }
            var len = 2
            while (len <= n) { val st = n / len; var s = 0
                while (s < n) { for (k in 0 until len / 2) { val wr = cs[k * st]; val wi = if (inv) -sn[k * st] else sn[k * st]; val p = s + k; val q = p + len / 2
                    val xr = r[q] * wr - i[q] * wi; val xi = r[q] * wi + i[q] * wr; r[q] = r[p] - xr; i[q] = i[p] - xi; r[p] += xr; i[p] += xi }; s += len }
                len = len shl 1 }
        }
    }
    private val fft = Fft(N)

    /** Новая кривая (усиления 31 колокола, как у обычного EQ). Расчёт фильтра — в фоне; звук подхватит его на границе блока. */
    fun setGains(g: DoubleArray) {
        val gg = g.copyOf()
        if (sync || !ready) { next = design(gg); return }
        want.set(gg); pool.execute { want.getAndSet(null)?.let { next = design(it) } }
    }
    private fun design(g: DoubleArray): Filt {
        val big = Fft(TAPS); val re = DoubleArray(TAPS); val im = DoubleArray(TAPS)
        val bank = ArrayList<Biquad>(); for (i in 0 until 31) if (abs(g[i]) > 0.01 && ISO31[i] < fs * 0.45) bank.add(Biquad().apply { peaking(fs, ISO31[i], 4.32, g[i]) })
        bank.addAll(Eq31.userBells(fs, g))   // ползунки не на 31 полосу — их колокола (как у обычного EQ)
        for (k in 0..TAPS / 2) {
            val w = 2 * PI * k / TAPS; val c1 = cos(w); val s1 = sin(w); val c2 = cos(2 * w); val s2 = sin(2 * w)
            var m = 1.0; for (b in bank) m *= b.mag2(c1, s1, c2, s2)
            val a = sqrt(m); re[k] = a; if (k in 1 until TAPS / 2) re[TAPS - k] = a
        }
        big.run(re, im, true)                                   // нулевая фаза: отклик симметричен вокруг 0
        val h = DoubleArray(TAPS)
        // сдвиг в середину + окно (края отклика плавно сходят в ноль — без ряби в АЧХ)
        for (n in 0 until TAPS) { val src = (n - TAPS / 2 + TAPS) % TAPS; val x = (n - TAPS / 2).toDouble() / (TAPS / 2); val ax = abs(x).coerceAtMost(1.0); val win = if (ax < 0.7) 1.0 else 0.5 + 0.5 * cos(PI * (ax - 0.7) / 0.3); h[n] = re[src] / TAPS * win }
        val f = Filt(); val r = DoubleArray(N); val i = DoubleArray(N)
        for (p in 0 until P) {
            java.util.Arrays.fill(r, 0.0); java.util.Arrays.fill(i, 0.0)
            for (k in 0 until B) r[k] = h[p * B + k]
            fft.run(r, i, false)
            for (k in 0..B) { f.re[p][k] = r[k].toFloat(); f.im[p][k] = i[k].toFloat() }
        }
        return f
    }

    // --- звук ---
    private val inp = Array(2) { DoubleArray(N) }               // [предыдущий блок | текущий блок]
    private val out = Array(2) { FloatArray(B) }
    private val xr = Array(2) { Array(P) { FloatArray(B + 1) } }; private val xi = Array(2) { Array(P) { FloatArray(B + 1) } }
    private var head = 0; private var pos = 0
    private val tr = DoubleArray(N); private val ti = DoubleArray(N); private val yr = DoubleArray(N); private val yi = DoubleArray(N); private val o2 = FloatArray(B)

    fun reset() { for (c in 0..1) { java.util.Arrays.fill(inp[c], 0.0); java.util.Arrays.fill(out[c], 0f); for (p in 0 until P) { java.util.Arrays.fill(xr[c][p], 0f); java.util.Arrays.fill(xi[c][p], 0f) } }; pos = 0; head = 0 }

    fun process(buf: FloatArray, n: Int) {
        var j = 0
        while (j < n) {
            val l = buf[2 * j]; val r = buf[2 * j + 1]
            buf[2 * j] = out[0][pos]; buf[2 * j + 1] = out[1][pos]
            inp[0][B + pos] = l.toDouble(); inp[1][B + pos] = r.toDouble()
            pos++; if (pos == B) { pos = 0; block() }
            j++
        }
    }
    private fun conv(c: Int, f: Filt, dst: FloatArray) {
        java.util.Arrays.fill(yr, 0.0); java.util.Arrays.fill(yi, 0.0)
        for (p in 0 until P) {
            val s = (head - p + P) % P; val ar = xr[c][s]; val ai = xi[c][s]; val hr = f.re[p]; val hi = f.im[p]
            for (k in 0..B) { yr[k] += ar[k] * hr[k] - ai[k] * hi[k]; yi[k] += ar[k] * hi[k] + ai[k] * hr[k] }
        }
        for (k in 1 until B) { yr[N - k] = yr[k]; yi[N - k] = -yi[k] }
        fft.run(yr, yi, true)
        for (k in 0 until B) dst[k] = (yr[B + k] / N).toFloat()
    }
    private fun block() {
        if (cur == null) next?.let { cur = it; next = null }
        // новый фильтр берём ОДИН раз на блок: фоновый расчёт может закончиться посреди блока, и каналы разошлись бы
        val f = cur; val g = next
        head = (head + 1) % P
        for (c in 0..1) {
            System.arraycopy(inp[c], 0, tr, 0, N); java.util.Arrays.fill(ti, 0.0)
            fft.run(tr, ti, false)
            val ar = xr[c][head]; val ai = xi[c][head]
            for (k in 0..B) { ar[k] = tr[k].toFloat(); ai[k] = ti[k].toFloat() }
            System.arraycopy(inp[c], B, inp[c], 0, B)
            if (f == null) { java.util.Arrays.fill(out[c], 0f); continue }
            conv(c, f, out[c])
            if (g != null) { conv(c, g, o2); for (k in 0 until B) { val t = (k + 1f) / B; out[c][k] = out[c][k] * (1 - t) + o2[k] * t } }
        }
        if (g != null) { cur = g; if (next === g) next = null }
    }
}
