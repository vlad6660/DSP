package app.carsound

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/**
 * Качество звука на настоящей музыке (трек промо-видео, 48 кГц): ровная ли громкость посреди песни, одинаковая ли
 * громкость на разных пресетах, нет ли перегруза (пики выше потолка) и искажений баса (синус 45 Гц на полной громкости).
 * Отчёт: /tmp/audio_quality.txt
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AudioQuality {
    private val fs = 48000.0; private var diag = DoubleArray(5)
    private fun music(): FloatArray {
        val raw = File("/home/claude/vid/audio/music_orig.f32").takeIf { it.exists() }?.readBytes() ?: File("/home/claude/vid/audio/music.f32").readBytes()
        val fb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer(); val x = FloatArray(fb.remaining()); fb.get(x)
        val a = (20 * fs).toInt() * 2; val b = minOf(x.size, (95 * fs).toInt() * 2); return x.copyOfRange(a, b)   // 75 с: вступление, дроп, брейк, дроп
    }
    private fun run(q: Params, x: FloatArray, volDb: Double = -12.0): Pair<FloatArray, Processor> {
        Processor.agAllowed = true; Procs.volDb = volDb
        q.outCh = 2; Out.quadActive = false; q.matrix4 = false; q.enabled = true
        val pr = Processor(fs).apply { syncComp = true }; pr.configure(q, true)
        val out = x.copyOf(); val blk = 480; var i = 0; val nFr = x.size / 2
        val fl = Processor::class.java.getDeclaredField("lim").apply { isAccessible = true }.get(pr) as Limiter; val fb = Processor::class.java.getDeclaredField("blim").apply { isAccessible = true }.get(pr) as BassLimiter
        diag = DoubleArray(5); var nb = 0
        while (i < nFr) { val m = minOf(blk, nFr - i); val c = FloatArray(m * 2); System.arraycopy(out, 2 * i, c, 0, 2 * m); pr.process(c, m); System.arraycopy(c, 0, out, 2 * i, 2 * m); i += m
            if (i > fs * 3) { nb++; diag[0] = max(diag[0], fl.lastAvgDb); diag[1] += fl.lastAvgDb; diag[2] = max(diag[2], fb.lastAvgDb); diag[3] += fb.lastAvgDb; diag[4] = max(diag[4], fl.guardDb) } }
        diag[1] /= max(1, nb); diag[3] /= max(1, nb)
        return out to pr
    }
    private fun blocksDb(x: FloatArray, ms: Int = 400): DoubleArray { val n = (fs * ms / 1000).toInt(); val k = x.size / 2 / n
        return DoubleArray(k) { b -> var e = 0.0; for (j in b * n until (b + 1) * n) { e += x[2 * j] * x[2 * j] + x[2 * j + 1] * x[2 * j + 1] }; 10 * log10(e / (2 * n) + 1e-20) } }
    private fun stats(name: String, inp: FloatArray, out: FloatArray, pr: Processor): String {
        val bi = blocksDb(inp); val bo = blocksDb(out); val skip = (3000 / 400)
        val d = (skip until minOf(bi.size, bo.size)).filter { bi[it] > -40 }.map { bo[it] - bi[it] }
        val mean = d.average(); val sd = sqrt(d.map { (it - mean).pow(2) }.average())
        val sorted = d.sorted(); val p5 = sorted[(sorted.size * 0.05).toInt()]; val p95 = sorted[(sorted.size * 0.95).toInt()]
        // «проседание»: самое низкое значение сглаженной (2 с) разницы относительно медианы
        val sm = d.windowed(5, 1) { it.average() }; val med = sorted[sorted.size / 2]; val sag = med - (sm.minOrNull() ?: med)
        var pk = 0f; for (v in out) pk = max(pk, abs(v))
        return String.format("%-14s громкость %+5.1f дБ | разброс σ %.2f дБ (5–95%%: %.1f…%.1f) | провал %.1f дБ | пик %+.2f дБFS | у потолка %d | лим ср %.1f макс %.1f | бас-лим ср %.1f макс %.1f | анти-потолок %.1f",
            name, mean, sd, p5, p95, sag, 20 * log10(pk.toDouble()), out.count { abs(it) > 0.995f }, diag[1], diag[0], diag[3], diag[2], diag[4])
    }
    private fun thd(q: Params, hz: Double, amp: Double): String {
        val n = (fs * 3).toInt(); val x = FloatArray(n * 2) { val t = (it / 2) / fs; (amp * sin(2 * PI * hz * t)).toFloat() }
        val (y, _) = run(q, x, -6.0)
        val N = 32768; val off = n - N; fun mag(f: Double): Double { var re = 0.0; var im = 0.0; for (j in 0 until N) { val w = 0.5 - 0.5 * cos(2 * PI * j / N); val v = y[2 * (off + j)] * w; re += v * cos(2 * PI * f * j / fs); im -= v * sin(2 * PI * f * j / fs) }; return sqrt(re * re + im * im) }
        val f0 = mag(hz); var h = 0.0; for (k in 2..7) h += mag(hz * k).pow(2)
        var pk = 0f; for (j in off until n) pk = max(pk, abs(y[2 * j]))
        return String.format("THD %.0f Гц (вход %.0f%%): %.2f %%  пик %+.1f дБFS", hz, amp * 100, 100 * sqrt(h) / f0, 20 * log10(pk.toDouble()))
    }
    @Test fun quality() {
        val x = music(); val sb = StringBuilder()
        fun base() = Params().apply { listen = "car" }
        val vars = ArrayList<Pair<String, Params>>()
        vars += "по умолчанию" to base()
        for (id in listOf("clean", "bass", "rap", "edm", "rock", "phonk", "heavy", "full")) vars += id to base().also { MasterPresets.apply(it, id) }
        for (id in listOf("ai_ref", "ai_deep", "ai_wall", "ai_808", "ai_loud", "ai_phonk", "ai_club", "ai_trap")) vars += id to base().also { p -> AiPresets.list.firstOrNull { it.id == id }?.set?.invoke(p) }
        for ((nm, q) in vars) { val (y, pr) = run(q, x); sb.append(stats(nm, x, y, pr)).append('\n') }
        sb.append('\n')
        for ((nm, q) in vars.filter { it.first in setOf("по умолчанию", "bass", "ai_808", "ai_deep") }) { sb.append(nm).append(": ").append(thd(q, 45.0, 0.9)).append(" | ").append(thd(q, 1000.0, 0.9)).append('\n') }
        File("/tmp/audio_quality.txt").writeText(sb.toString()); println(sb)
    }

    /** Смена пресета на ходу: громкость сразу после смены не проваливается (ни на миг, ни на секунды «подстройки»). */
    @Test fun presetSwitch() {
        val x = music(); val sb = StringBuilder(); Processor.agAllowed = true; Procs.volDb = -12.0
        fun base() = Params().apply { listen = "car"; outCh = 2; matrix4 = false; enabled = true }
        val seq = listOf("clean" to { p: Params -> MasterPresets.apply(p, "clean") }, "ai_deep" to { p: Params -> AiPresets.list.first { it.id == "ai_deep" }.set(p) },
            "bass" to { p: Params -> MasterPresets.apply(p, "bass") }, "ai_ref" to { p: Params -> AiPresets.list.first { it.id == "ai_ref" }.set(p) }, "edm" to { p: Params -> MasterPresets.apply(p, "edm") })
        val pr = Processor(fs).apply { syncComp = true }; var q = base().also { seq[0].second(it) }; pr.configure(q, true); Out.quadActive = false
        val out = x.copyOf(); val blk = 480; var i = 0; val nFr = x.size / 2; val sw = (fs * 12).toInt(); var k = 1
        while (i < nFr) { if (i >= sw * k && k < seq.size) { q = base().also { seq[k].second(it) }; pr.configure(q, true); k++ }
            val m = minOf(blk, nFr - i); val c = FloatArray(m * 2); System.arraycopy(out, 2 * i, c, 0, 2 * m); pr.process(c, m); System.arraycopy(c, 0, out, 2 * i, 2 * m); i += m
            if (i % (fs.toInt() * 2) < blk) { fun f(n: String) = runCatching { Processor::class.java.getDeclaredField(n).apply { isAccessible = true }.get(pr).toString() }.getOrDefault("?")
                sb.append(String.format("t=%3.0f ag=%s mk=%s pre=%s hd=%s eq=%s\n", i / fs, f("agG").take(5), f("mkS").take(5), f("preS").take(5), f("hdT").take(5), f("useEq"))) } }
        val bi = blocksDb(x, 200); val bo = blocksDb(out, 200); val per = 12 * 5
        for (s in 1 until seq.size) { val a = s * per
            val steady = (a + 25 until a + 55).filter { bi[it] > -40 }.map { bo[it] - bi[it] }.average()
            val early = (a until a + 15).filter { bi[it] > -40 }.map { bo[it] - bi[it] }; val dip = steady - (early.minOrNull() ?: steady)
            val before = (a - 20 until a).filter { bi[it] > -40 }.map { bo[it] - bi[it] }.average()
            sb.append(String.format("%-8s → %-8s: до %+.1f дБ, после %+.1f дБ, провал в первые 3 с %.1f дБ\n", seq[s - 1].first, seq[s].first, before, steady, dip)) }
        // тонко: 20 мс окна вокруг смены
        val fi = blocksDb(x, 20); val fo = blocksDb(out, 20)
        for (s in 1 until seq.size) { val a = s * 12 * 50; val ref = (a - 50 until a).map { fo[it] - fi[it] }.average()
            sb.append(seq[s].first + ": " + (a - 2 until a + 30).joinToString(" ") { String.format("%.0f", fo[it] - fi[it] - ref) } + "\n") }
        File("/tmp/audio_switch.txt").writeText(sb.toString()); println(sb)
    }
}
