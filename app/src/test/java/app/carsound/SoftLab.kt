package app.carsound

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/**
 * Лаборатория пресетов «как в машине автора»: режим мягкого звука включён, саб на общем канале (ЗЛ), пищалки, громко (−8 дБ).
 * Сигналы: кусок реального трека (самый басовитый), синтетический «Самурай» (длинные 808 38–55 Гц у самого 0 дБ),
 * громкий рок-мастер, «808 + тон 1 кГц» (видно, как бас качает и «пачкает» голос).
 * Метрики (изменение к входу): тональный баланс по полосам (к середине 500–2000 Гц), работа лимитеров и компрессора,
 * «качели» середины (разброс её громкости от баса), грязь на голосе (боковые полосы вокруг 1 кГц), пик и уровень баса на выходе.
 * Итог — /tmp/softlab.txt (и /tmp/softlab.tsv для разбора).
 */
@RunWith(RobolectricTestRunner::class)
class SoftLab {
    private val fs = 48000.0
    private val vol = (System.getProperty("lab.vol") ?: File("/tmp/lab.vol").takeIf { it.exists() }?.readText()?.trim() ?: "-8").toDouble()

    // ── сигналы ──
    private fun track(): Array<FloatArray>? { val f = File("/home/claude/vid/audio/music.f32"); if (!f.exists()) return null
        val from = (180 * fs).toInt(); val n = (16 * fs).toInt()
        val fb = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        return Array(2) { c -> FloatArray(n) { fb.get(2 * (from + it) + c) } } }
    /** «Самурай»: 808 (38–55 Гц, долгий хвост, со скольжением), бочка, хэты, «голос» (полосный шум 300–3000), мастер до −0,3 дБ. */
    private fun samurai(sec: Double): Array<FloatArray> { val n = (fs * sec).toInt(); val r = java.util.Random(7); val notes = doubleArrayOf(41.2, 41.2, 49.0, 36.7, 43.65, 41.2, 55.0, 38.9)
        val v1 = Biquad().apply { pass(fs, 3000.0, 0.7071, false) }; val v2 = Biquad().apply { pass(fs, 300.0, 0.7071, true) }
        val h1 = Biquad().apply { pass(fs, 8000.0, 0.7071, true) }
        val o = Array(2) { FloatArray(n) }; var ph = 0.0
        for (k in 0 until n) { val t = k / fs; val beat = 60.0 / 140; val bar = (t / (beat * 2)).toInt(); val tb = t % (beat * 2)
            val f0 = notes[bar % notes.size]; val glide = if (bar % 4 == 3 && tb > beat) 1.0 + 0.25 * min(1.0, (tb - beat) / 0.15) else 1.0
            ph += 2 * PI * f0 * glide / fs
            val e808 = exp(-tb * 0.9) * min(1.0, tb / 0.004)
            val b808 = sin(ph + 0.6 * sin(ph)) * e808 * 1.1
            val tk = t % beat; val kick = exp(-tk * 25) * sin(2 * PI * (50 + 90 * exp(-tk * 35)) * tk) * (if (((t / beat).toInt()) % 2 == 0) 0.9 else 0.0)
            val hat = h1.process(r.nextGaussian()) * exp(-((t % (beat / 2)) * 60)) * 0.25
            val voc = v2.process(v1.process(r.nextGaussian())) * 0.35 * (0.6 + 0.4 * sin(2 * PI * 3.1 * t).absoluteValue)
            for (c in 0..1) { val x = b808 + kick + hat * (if (c == 0) 1.0 else 0.8) + voc * (if (c == 0) 0.9 else 1.0)
                o[c][k] = (tanh(x * 1.3) / tanh(1.3) * 0.966).toFloat() } }
        return o }
    private val huLd = (File("/tmp/lab.hu").takeIf { it.exists() }?.readText()?.trim() ?: "6").toDouble()
    private val lab = PresetLab()
    /** 808 (45 Гц, нотами по 1 с) + чистый тон 1 кГц: всё, что появится вокруг 1 кГц, — грязь от того, что бас качает остальной звук. */
    private fun fuzzSig(sec: Double): Array<FloatArray> { val n = (fs * sec).toInt(); val o = Array(2) { FloatArray(n) }
        for (k in 0 until n) { val t = k / fs; val tb = t % 1.0; val b = sin(2 * PI * 45 * t) * exp(-tb * 1.2) * min(1.0, tb / 0.005) * 0.85; val v = sin(2 * PI * 1000 * t) * 0.12
            val x = (b + v).toFloat(); o[0][k] = x; o[1][k] = x }
        return o }

    // ── моя система (как на сайте у автора): перёд 16 см + пищалка, ЗЛ — овал + саб 30 см + пищалка, ЗП — два овала + пищалка ──
    private fun sysParams(): Params = Params().also { p ->
        p.allSpk.add(Params.Spk("FL", "nch", "c16", -0.7, 0.5, 1.2)); p.allSpk.add(Params.Spk("FL", "tw", "tw25", -0.6, 0.9, 1.5))
        p.allSpk.add(Params.Spk("FR", "nch", "c16", 0.7, 0.5, 1.2)); p.allSpk.add(Params.Spk("FR", "tw", "tw25", 0.6, 0.9, 1.5))
        p.allSpk.add(Params.Spk("RL", "nch", "o69", -0.75, 0.6, -0.8)); p.allSpk.add(Params.Spk("RL", "sub", "sub30", -0.3, 0.2, -1.4)); p.allSpk.add(Params.Spk("RL", "tw", "tw25", -0.7, 1.0, -0.8))
        p.allSpk.add(Params.Spk("RR", "nch", "o69", 0.6, 0.6, -1.6)); p.allSpk.add(Params.Spk("RR", "nch", "o69", -0.2, 0.6, -1.6)); p.allSpk.add(Params.Spk("RR", "tw", "tw25", 0.7, 1.0, -0.8)) }

    class M(val lvl: Double, val d: DoubleArray, val lim: Double, val lim95: Double, val blim: Double, val comp: Double, val pump: Double, val peak: Double, val low: Double, val hd: Double = 0.0, val ag: Double = 0.0, val huPk: Double = 0.0, val huClip: Double = 0.0)
    private val bands = listOf(25.0 to 45.0, 45.0 to 120.0, 200.0 to 450.0, 500.0 to 2000.0, 2000.0 to 5000.0, 5000.0 to 12000.0)
    private fun bandE(x: FloatArray, lo: Double, hi: Double, from: Int, env: DoubleArray? = null, win: Int = 2400): Double {
        val a = Biquad().apply { pass(fs, hi, 0.7071, false) }; val a2 = Biquad().apply { pass(fs, hi, 0.7071, false) }
        val b1 = Biquad().apply { pass(fs, lo, 0.7071, true) }; val b2 = Biquad().apply { pass(fs, lo, 0.7071, true) }; var e = 0.0; var w = 0.0
        for (k in x.indices) { val y = b2.process(b1.process(a2.process(a.process(x[k].toDouble())))); if (k >= from) { e += y * y; w += y * y; if (env != null && (k - from + 1) % win == 0) { val j = (k - from) / win; if (j < env.size) env[j] = 10 * log10(w / win + 1e-14); w = 0.0 } } }
        return 10 * log10(e / max(1, x.size - from) + 1e-20) }
    fun run(p: Params, sig: Array<FloatArray>): Pair<M, FloatArray> {
        Processor.agAllowed = true; Procs.volDb = vol
        val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, true)
        val n = sig[0].size; val out = FloatArray(n); val from = (fs * 3).toInt()
        var gr = 0.0; val grs = ArrayList<Double>(); var bg = 0.0; var cg = 0.0; var cnt = 0
        var i = 0; while (i < n) { val m = minOf(480, n - i); val c = FloatArray(m * 2); for (k in 0 until m) { c[2 * k] = sig[0][i + k]; c[2 * k + 1] = sig[1][i + k] }
            pr.process(c, m); for (k in 0 until m) out[i + k] = c[2 * k]
            if (i > from) { val g = -20 * log10(pr.lim.lastG); gr += g; grs.add(g); bg += -20 * log10(pr.blim.gain); cg += pr.comp.reduction; cnt++ }; i += m }
        grs.sort()
        val nw = (n - from) / 2400; val eIn = DoubleArray(nw); val eOut = DoubleArray(nw)
        val dIn = bands.mapIndexed { j, (lo, hi) -> bandE(sig[0], lo, hi, from, if (j == 3) eIn else null) }
        val dOut = bands.mapIndexed { j, (lo, hi) -> bandE(out, lo, hi, from, if (j == 3) eOut else null) }
        // «качели»: разброс (дБ) того, как меняется громкость середины от окна к окну (50 мс), только там, где середина звучит
        val diffs = (0 until nw).filter { eIn[it] > dIn[3] - 15 }.map { eOut[it] - eIn[it] }; val mu = diffs.average(); val pump = sqrt(diffs.sumOf { (it - mu).pow(2) } / max(1, diffs.size))
        var sIn = 0.0; var sOut = 0.0; var pk = 0.0; for (k in from until n) { sIn += sig[0][k].toDouble().pow(2); sOut += out[k].toDouble().pow(2); pk = max(pk, abs(out[k].toDouble())) }
        val d = DoubleArray(6) { j -> if (j == 3) 0.0 else (dOut[j] - dOut[3]) - (dIn[j] - dIn[3]) }
        val low = bandE(out, 25.0, 90.0, from)
        // магнитола ПОСЛЕ приложения: её Loudness (низ +6 дБ ниже 100 Гц, верх +3 дБ) поверх нашего выхода — сколько уходит за потолок чипа
        val ls = Biquad().apply { lowShelf(fs, 100.0, huLd) }; val hs = Biquad().apply { highShelf(fs, 10000.0, huLd / 2) }; var hpk = 0.0; var hcl = 0
        for (k in 0 until n) { val y = hs.process(ls.process(out[k].toDouble())); if (k >= from) { hpk = max(hpk, abs(y)); if (abs(y) > 1.0) hcl++ } }
        return M(10 * log10(sOut / sIn), d, gr / cnt, grs[(grs.size * 0.95).toInt()], bg / cnt, cg / cnt, pump, 20 * log10(pk), low, Procs.headDb, Procs.agDb, 20 * log10(hpk), 100.0 * hcl / (n - from)) to out }
    /** Грязь на голосе: мощность в ±20…300 Гц вокруг 1 кГц к мощности тона (дБ). */
    private fun fuzz(x: FloatArray): Double { val N = 1 shl 17; val from = x.size - N; val re = DoubleArray(N) { x[from + it] * (0.5 - 0.5 * cos(2 * PI * it / N)) }; val im = DoubleArray(N); fft(re, im)
        val bin = fs / N; var t = 0.0; var s = 0.0
        for (k in 1 until N / 2) { val f = k * bin; val pw = re[k] * re[k] + im[k] * im[k]; val df = abs(f - 1000); if (df < 6) t += pw else if (df in 20.0..300.0) s += pw }
        return 10 * log10(s / t + 1e-20) }
    private fun fft(re: DoubleArray, im: DoubleArray) { val n = re.size; var j = 0
        for (i in 1 until n) { var bit = n shr 1; while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }; j = j xor bit; if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t } }
        var len = 2; while (len <= n) { val a = -2 * PI / len; val wr = cos(a); val wi = sin(a); var i = 0
            while (i < n) { var cr = 1.0; var ci = 0.0; for (k in 0 until len / 2) { val ur = re[i + k]; val ui = im[i + k]; val vr = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci; val vi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                re[i + k] = ur + vr; im[i + k] = ui + vi; re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi; val t = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = t }; i += len }; len = len shl 1 } }

    @Test fun lab() {
        val soft = (System.getProperty("lab.soft") ?: File("/tmp/lab.soft").takeIf { it.exists() }?.readText()?.trim() ?: "1") == "1"
        val was = CeilMode.soft; CeilMode.soft = soft
        try {
            val sys = SystemFit.of(sysParams())!!
            val sigs = listOfNotNull(track()?.let { "трек" to it }, "самурай" to samurai(14.0), "рок" to lab.master(12.0, false))
            val fz = fuzzSig(7.0); val fzIn = fuzz(fz[0])
            val sb = StringBuilder(); val tsv = StringBuilder()
            sb.append("Система: ${sys.desc}; мягкий режим ${if (soft) "ВКЛ" else "выкл"}; громкость $vol дБ; грязь на входе ${"%.1f".format(fzIn)} дБ\n")
            sb.append("полосы: саб 25–45 | бас 45–120 | муть 200–450 | (середина 500–2к) | голос 2–5к | верх 5–12к — изменение к середине, дБ\n")
            fun line(name: String, mk: () -> Params) {
                val parts = StringBuilder(); val row = ArrayList<String>(); row.add(name)
                for ((sn, s) in sigs) { val (m, _) = run(mk(), s)
                    parts.append(String.format(" ‖ %s: ур %+5.1f саб %+5.1f бас %+5.1f муть %+5.1f гол %+5.1f верх %+5.1f · лим %4.1f/%4.1f низ %4.1f сж %4.1f · качели %4.1f · пик %+5.1f бас %+6.1f",
                        sn, m.lvl, m.d[0], m.d[1], m.d[2], m.d[4], m.d[5], m.lim, m.lim95, m.blim, m.comp, m.pump, m.peak, m.low))
                    row.addAll(listOf(m.lvl, m.d[0], m.d[1], m.d[2], m.d[4], m.d[5], m.lim, m.lim95, m.blim, m.comp, m.pump, m.peak, m.low, m.hd, m.ag, m.huPk, m.huClip).map { "%.2f".format(it) }) }
                val (_, fo) = run(mk(), fz); val fzz = fuzz(fo); row.add("%.2f".format(fzz))
                val s = String.format("%-30s грязь %+6.1f", name, fzz) + parts; println(s); sb.append(s).append('\n'); tsv.append(row.joinToString("\t")).append('\n') }
            val only = File("/tmp/lab.only").takeIf { it.exists() }?.readText()?.trim()?.split(",")?.filter { it.isNotEmpty() }
            fun want(id: String) = only == null || id in only
            if (want("default")) line("по умолчанию") { Params() }
            for (q in MasterPresets.list) if (want(q.id)) line("M " + q.id + " " + q.name) { sysParams().also { MasterPresets.mix(it, listOf(q.id)); SystemFit.fit(it, sys, false) } }
            for (q in AiPresets.list) if (want(q.id)) line("AI " + q.id + " " + q.name) { AiPresets.build(sysParams(), q.id, sys)!! }
            val combos = listOf(listOf("phonk", "bass"), listOf("rap", "trap"), listOf("full", "phonk"), listOf("bass", "spl"), listOf("phonk", "drive"), listOf("heavyrap", "dubstep"))
            for (c in combos) if (want(c.joinToString("+"))) line("C " + c.joinToString("+")) { sysParams().also { MasterPresets.mix(it, c); if (c.size > 1) MasterPresets.budget(it, false); SystemFit.fit(it, sys, false) } }
            File("/tmp/softlab.txt").writeText(sb.toString()); File("/tmp/softlab.tsv").writeText(tsv.toString())
        } finally { CeilMode.soft = was }
    }
}
