package app.carsound

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.*

/**
 * Анализатор спектра музыки, которая играет (как в программах обработки звука): фон под графиками эквалайзеров.
 * Звуковой поток только складывает моно-сэмплы в кольцо (и только пока график на экране); спектр считает экран —
 * БПФ 4096 с окном Ханна, сглаживание по 1/6 октавы, «пики» поднимаются сразу и плавно опускаются.
 * Берётся звук после всей обработки (EQ, динамический EQ, компрессор, бас) — видно, что выпирает на самом деле.
 */
object Rta {
    private const val N = 8192; private const val F = 4096
    private val ring = FloatArray(N); @Volatile private var w = 0
    @Volatile private var users = 0
    /** Есть ли на экране график, которому нужен спектр (иначе звуковой поток ничего не делает). */
    val on get() = users > 0
    fun attach() { users++ }
    fun detach() { users = max(0, users - 1) }
    /** Из звукового потока: стерео → моно в кольцо. */
    fun push(buf: FloatArray, n: Int) { if (users <= 0) return; var p = w; var j = 0
        while (j < n * 2) { ring[p] = 0.5f * (buf[j] + buf[j + 1]); p = (p + 1) and (N - 1); j += 2 }; w = p; last = System.nanoTime() }
    @Volatile private var last = 0L
    /** Звук шёл недавно (иначе график тихо гаснет). */
    fun live() = System.nanoTime() - last < 400_000_000L
    private val win = DoubleArray(F) { 0.5 - 0.5 * cos(2 * PI * it / F) }
    private val re = DoubleArray(F); private val im = DoubleArray(F); private val pw = DoubleArray(F / 2)
    // для графиков баса (20–400 Гц) — БПФ на всё кольцо (8192): шаг 5,9 Гц вместо 11,7, низ не «ступеньками»
    private val winB by lazy { DoubleArray(N) { 0.5 - 0.5 * cos(2 * PI * it / N) } }
    private val reB by lazy { DoubleArray(N) }; private val imB by lazy { DoubleArray(N) }; private val pwB by lazy { DoubleArray(N / 2) }
    /** Спектр в точках freqs (дБ, 1/6 октавы) — в out. fine — точнее по частоте (для графиков баса). */
    @Synchronized fun spectrum(freqs: DoubleArray, out: DoubleArray, fs: Double = 48000.0, fine: Boolean = false) {
        val M = if (fine) N else F; val wn = if (fine) winB else win; val r = if (fine) reB else re; val ii = if (fine) imB else im; val pp = if (fine) pwB else pw
        val e = w; for (k in 0 until M) { r[k] = ring[(e - M + k + N) and (N - 1)] * wn[k]; ii[k] = 0.0 }
        fft(r, ii); for (k in 0 until M / 2) pp[k] = r[k] * r[k] + ii[k] * ii[k]
        val bin = fs / M
        for (i in freqs.indices) { val f = freqs[i]; val a = f * 2.0.pow(-1.0 / 12) / bin; val b = f * 2.0.pow(1.0 / 12) / bin
            val s = if (b - a < 1.5) {
                // окно уже одного отсчёта БПФ (низ) — между соседними отсчётами плавно, без «ступенек»
                val x = (f / bin).coerceIn(1.0, M / 2 - 2.0); val k = x.toInt(); val u = x - k; pp[k] * (1 - u) + pp[k + 1] * u
            } else { val lo = max(1, a.toInt()); val hi = min(M / 2 - 1, max(lo, b.toInt())); var t = 0.0; for (k in lo..hi) t += pp[k]; t / (hi - lo + 1) }
            // наклон +3 дБ/окт: розовый шум — ровная линия (как в анализаторах для музыки); БПФ вдвое длиннее — та же шкала (−3 дБ на удвоение)
            out[i] = 10 * log10(s + 1e-20) + 10 * log10(f / 1000.0) * 1.0 - (if (fine) 10 * log10(2.0) else 0.0) }
    }
    private fun fft(re: DoubleArray, im: DoubleArray) { val n = re.size; var j = 0
        for (i in 1 until n) { var bit = n shr 1; while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }; j = j xor bit; if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t } }
        var len = 2; while (len <= n) { val a = -2 * PI / len; val wr = cos(a); val wi = sin(a); var i = 0
            while (i < n) { var cr = 1.0; var ci = 0.0; val h = len / 2
                for (k in 0 until h) { val ur = re[i + k]; val ui = im[i + k]; val vr = re[i + k + h] * cr - im[i + k + h] * ci; val vi = re[i + k + h] * ci + im[i + k + h] * cr
                    re[i + k] = ur + vr; im[i + k] = ui + vi; re[i + k + h] = ur - vr; im[i + k + h] = ui - vi; val t = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = t }
                i += len }
            len = len shl 1 } }
}

/** Рисует фон-спектр под графиком: заливка и тонкая линия в цвете темы, полупрозрачно — кривые эквалайзера поверх читаются. */
class RtaLayer(private val pts: Int = 96, private val fine: Boolean = false) {
    private val disp = DoubleArray(pts) { -120.0 }; private val raw = DoubleArray(pts); private val fq = DoubleArray(pts); private var ref = -30.0; private var lastT = 0L
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    /** freqAt(i) — частота точки i (0…pts−1), xAt(i) — её x; top/bot — область графика. */
    fun draw(c: Canvas, freqAt: (Int) -> Double, xAt: (Int) -> Float, top: Float, bot: Float, color: Int, density: Float, shape: ((Double) -> Double)? = null) {
        val now = System.nanoTime()
        if (now - lastT > 40_000_000L) { lastT = now
            // shape — АЧХ канала (его фильтры, EQ, буст), дБ: спектр того, что играет именно на этом канале
            if (Rta.live()) { for (i in 0 until pts) fq[i] = freqAt(i); Rta.spectrum(fq, raw, fine = fine); if (shape != null) for (i in 0 until pts) raw[i] += shape(fq[i])
                for (i in 0 until pts) disp[i] = if (raw[i] > disp[i]) raw[i] else disp[i] - 1.2 }   // вверх сразу, вниз ~30 дБ/с
            else for (i in 0 until pts) disp[i] -= 2.0
            val mx = disp.max(); ref = if (mx > ref) mx else ref - 0.15 }
        if (disp.max() < ref - 70) return
        // 60 дБ на высоту: верх — чуть выше самого громкого места
        fun y(v: Double) = (top + (bot - top) * ((ref + 3 - v) / 60.0).coerceIn(0.0, 1.0)).toFloat()
        val p = Path(); p.moveTo(xAt(0), bot); for (i in 0 until pts) p.lineTo(xAt(i), y(disp[i])); p.lineTo(xAt(pts - 1), bot); p.close()
        fill.color = (color and 0x00FFFFFF) or (0x2E shl 24); c.drawPath(p, fill)
        val l = Path(); for (i in 0 until pts) { if (i == 0) l.moveTo(xAt(i), y(disp[i])) else l.lineTo(xAt(i), y(disp[i])) }
        line.color = (color and 0x00FFFFFF) or (0x70 shl 24); line.strokeWidth = 1.2f * density; c.drawPath(l, line)
    }
}
