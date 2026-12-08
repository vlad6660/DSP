package app.carsound

import org.junit.Test
import org.junit.Assert.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.*

/**
 * Лаборатория пресетов: каждый полный пресет на «громком современном мастере» (рок −9 дБ RMS, пики −0,2 дБ)
 * и на «резких ударах» (тишина → удар). Считает, сколько режет лимитер и насколько сплющивается звук.
 * Итог — /tmp/presetlab.txt. Цель: лимитер работает только на редких пиках (в среднем < 1 дБ, > 3 дБ — редко).
 */
@RunWith(RobolectricTestRunner::class)
class PresetLab {
    private val fs = 48000.0
    private fun pink(n: Int, seed: Long): DoubleArray { val r = java.util.Random(seed); var b0 = 0.0; var b1 = 0.0; var b2 = 0.0; var b3 = 0.0; var b4 = 0.0; var b5 = 0.0; var b6 = 0.0
        return DoubleArray(n) { val w = r.nextGaussian(); b0 = 0.99886 * b0 + w * 0.0555179; b1 = 0.99332 * b1 + w * 0.0750759; b2 = 0.96900 * b2 + w * 0.1538520; b3 = 0.86650 * b3 + w * 0.3104856; b4 = 0.55000 * b4 + w * 0.5329522; b5 = -0.7616 * b5 - w * 0.0168980; val o = b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362; b6 = w * 0.115926; o } }
    /** Громкий мастер: розовый шум + бочка 55 Гц каждые 0,5 с, мягко «заклипованный» как у современных мастеров. */
    fun master(sec: Double, dynamic: Boolean): Array<FloatArray> { val n = (fs * sec).toInt(); val a = pink(n, 1); val b = pink(n, 2)
        val o = Array(2) { FloatArray(n) }
        var rms = 0.0; for (k in 0 until n) rms += a[k] * a[k]; rms = sqrt(rms / n)
        for (k in 0 until n) { val t = k / fs; val ph = t % 0.5; val kick = exp(-ph * 18) * sin(2 * PI * (55 + 60 * exp(-ph * 40)) * ph) * 1.4
            val env = if (!dynamic) 1.0 else if ((t % 3.0) < 1.6) 0.03 else 1.0
            for (c in 0..1) { val x = ((if (c == 0) a[k] else 0.7 * a[k] + 0.3 * b[k]) / rms * 0.33 + kick) * env
                o[c][k] = (tanh(x * 1.6) / tanh(1.6) * 0.977).toFloat() } }
        return o }
    class R(val hiRel: Double, val bassRel: Double, val limAvg: Double, val limP95: Double, val limMax: Double, val peak: Double, val crestIn: Double, val crestOut: Double, val gainDb: Double, val compAvg: Double)
    fun run(p: Params, sig: Array<FloatArray>, volDb: Double = -15.0): R {
        Processor.agAllowed = true; Procs.volDb = volDb
        val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, true)
        val n = sig[0].size; val out = FloatArray(n * 2); val gr = ArrayList<Double>(); val bg = ArrayList<Double>()
        var i = 0; while (i < n) { val m = minOf(480, n - i); val c = FloatArray(m * 2); for (k in 0 until m) { c[2 * k] = sig[0][i + k]; c[2 * k + 1] = sig[1][i + k] }
            pr.process(c, m); System.arraycopy(c, 0, out, 2 * i, 2 * m); if (i > fs * 3) { gr.add(-20 * log10(pr.lim.lastG)); bg.add(-20 * log10(pr.blim.gain)) }; i += m }
        val from = (fs * 3).toInt()
        var pIn = 0.0; var sIn = 0.0; var pOut = 0.0; var sOut = 0.0
        for (k in from until n) { val x = sig[0][k].toDouble(); pIn = max(pIn, abs(x)); sIn += x * x; val y = out[2 * k].toDouble(); pOut = max(pOut, abs(y)); sOut += y * y }
        val rIn = sqrt(sIn / (n - from)); val rOut = sqrt(sOut / (n - from)); gr.sort()
        // баланс низа: насколько низ (< 120 Гц) изменился относительно середины (300 Гц…3 кГц)
        fun band(x: (Int) -> Double, lo: Double, hi: Double): Double { val a = Biquad().apply { pass(fs, hi, 0.7071, false) }; val a2 = Biquad().apply { pass(fs, hi, 0.7071, false) }
            val b1 = Biquad().apply { pass(fs, max(lo, 10.0), 0.7071, true) }; val b2 = Biquad().apply { pass(fs, max(lo, 10.0), 0.7071, true) }; var e = 0.0
            for (k in 0 until n) { val y = b2.process(b1.process(a2.process(a.process(x(k))))); if (k >= from) e += y * y }; return 10 * log10(e + 1e-20) }
        val bIn = band({ sig[0][it].toDouble() }, 20.0, 120.0) - band({ sig[0][it].toDouble() }, 300.0, 3000.0)
        val bOut = band({ out[2 * it].toDouble() }, 20.0, 120.0) - band({ out[2 * it].toDouble() }, 300.0, 3000.0)
        val hIn = band({ sig[0][it].toDouble() }, 5000.0, 12000.0) - band({ sig[0][it].toDouble() }, 300.0, 3000.0)
        val hOut = band({ out[2 * it].toDouble() }, 5000.0, 12000.0) - band({ out[2 * it].toDouble() }, 300.0, 3000.0)
        return R(hOut - hIn, bOut - bIn, gr.average(), gr[(gr.size * 0.95).toInt()], gr.last(), 20 * log10(pOut), 20 * log10(pIn / rIn), 20 * log10(pOut / rOut), 20 * log10(rOut / rIn), bg.average())
    }
    @Test fun lab() {
        val rock = master(12.0, false); val dyn = master(12.0, true); val sb = StringBuilder()
        fun line(name: String, p: () -> Params) { val a = run(p(), rock); val b = run(p(), dyn)
            val s = String.format("%-28s низ %+5.1f · рок: лим ср %4.1f p95 %4.1f макс %4.1f низ %3.1f · пик %+5.1f · пик/RMS %4.1f→%4.1f · уровень %+5.1f | удары: лим ср %4.1f p95 %4.1f · пик/RMS %4.1f→%4.1f",
                name, a.bassRel, a.limAvg, a.limP95, a.limMax, a.compAvg, a.peak, a.crestIn, a.crestOut, a.gainDb, b.limAvg, b.limP95, b.crestIn, b.crestOut)
            println(s); sb.append(s).append('\n') }
        val guard = System.getProperty("lab.guard") ?: java.io.File("/tmp/lab.guard").takeIf { it.exists() }?.readText()?.trim() ?: "both"
        line("по умолчанию") { Params() }
        for (q in MasterPresets.list) {
            if (guard == "both") line(q.id + " " + q.name) { Params().also { MasterPresets.apply(it, q.id); it.lim.guard = false } }
            if (guard != "off") line("  ↳ с анти-потолком") { Params().also { MasterPresets.apply(it, q.id); it.lim.guard = true } } }
        for (q in AiPresets.list) line("AI " + q.id + " " + q.name) { AiPresets.build(Params(), q.id)!! }
        java.io.File("/tmp/presetlab.txt").writeText(sb.toString())
    }

    /** Сочетания «Несколько сразу»: как было (сумма) и как стало (mix) — низ, верх (шипящие 5–12 кГц), работа лимитера. */
    @Test fun combos() {
        val rock = master(12.0, false); val sb = StringBuilder()
        val sets = listOf(listOf("phonk", "quiet"), listOf("phonk", "edm", "trap"), listOf("rock", "drive"), listOf("bass", "rap"), listOf("full", "pop"),
            listOf("heavy", "hits"), listOf("night", "chill"), listOf("open", "rock"), listOf("city", "bass"), listOf("road", "edm"), listOf("vocal", "rap"))
        fun old(p: Params, sel: List<String>) { sel.forEachIndexed { i, id -> if (i == 0) MasterPresets.apply(p, id) else MasterPresets.add(p, id) }; MasterPresets.budget(p, false) }
        for (hp in listOf(false, true)) for (sel in sets) {
            fun mk(new: Boolean) = Params().also { if (hp) it.setListen("hp"); if (new) MasterPresets.mix(it, sel) else old(it, sel) }
            val a = run(mk(false), rock); val b = run(mk(true), rock); val pb = mk(true)
            val l = String.format("%-3s %-22s было: низ %+5.1f верх %+5.1f лим %4.1f/%4.1f · стало: низ %+5.1f верх %+5.1f лим %4.1f/%4.1f антиш %3.0f%% тембр %s",
                if (hp) "🎧" else "🚗", sel.joinToString("+"), a.bassRel, a.hiRel, a.limAvg, a.limP95, b.bassRel, b.hiRel, b.limAvg, b.limP95, pb.deEss * 100, pb.tone.joinToString("/") { String.format("%.1f", it) })
            println(l); sb.append(l).append('\n')
            assertTrue("$sel: верх выпирает (${b.hiRel})", b.hiRel < (if (hp) 4.0 else 6.0))
            assertTrue("$sel: лимитер работает постоянно (${b.limAvg})", b.limAvg < 2.0) }
        java.io.File("/tmp/combolab.txt").writeText(sb.toString())
    }
}
