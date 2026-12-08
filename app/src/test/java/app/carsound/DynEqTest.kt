package app.carsound

import org.junit.Test
import org.junit.Assert.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/**
 * Динамический EQ: каждый пресет на реальном треке и на «Самурае» (808 у потолка) в режиме мягкого звука.
 *  • работает ли (сколько и как часто меняются полосы);
 *  • нет ли «молнии» — грязи от быстрой смены усиления: разность «с ним − без него» для басовых полос не должна иметь верхов;
 *  • смена пресета и включение/выключение на ходу — без щелчка;
 *  • «Бас без хрипа» и «Защита саба» правда разгружают лимитеры;
 *  • нагрузка на процессор.
 * Итог — /tmp/dyneq.txt.
 */
@RunWith(RobolectricTestRunner::class)
class DynEqTest {
    private val fs = 48000.0
    private fun track(): Array<FloatArray> { val f = File("/home/claude/vid/audio/music.f32")
        if (!f.exists()) return PresetLab().master(10.0, false)
        val from = (176 * fs).toInt(); val n = (10 * fs).toInt(); val fb = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        return Array(2) { c -> FloatArray(n) { fb.get(2 * (from + it) + c) } } }
    private fun run(p: Params, s: Array<FloatArray>, at: Int = -1, change: ((Params) -> Unit)? = null): Triple<FloatArray, Double, Double> {
        Processor.agAllowed = true; Procs.volDb = -10.0
        val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, true); val n = s[0].size; val out = FloatArray(n)
        var lim = 0.0; var blim = 0.0; var cnt = 0
        var i = 0; while (i < n) { val m = minOf(480, n - i)
            if (at in i until i + m && change != null) { change(p); pr.configure(p, true) }
            val c = FloatArray(2 * m); for (k in 0 until m) { c[2 * k] = s[0][i + k]; c[2 * k + 1] = s[1][i + k] }; pr.process(c, m); for (k in 0 until m) out[i + k] = c[2 * k]
            if (i > fs * 2) { lim += -20 * log10(pr.lim.lastG); blim += -20 * log10(pr.blim.gain); cnt++ }; i += m }
        return Triple(out, lim / cnt, blim / cnt) }
    private fun hpE(x: DoubleArray, f: Double): Double { val a = Biquad().apply { pass(fs, f, 0.7071, true) }; val b = Biquad().apply { pass(fs, f, 0.7071, true) }; var e = 0.0; for (k in x.indices) { val y = b.process(a.process(x[k])); if (k > fs) e += y * y }; return e }
    /** щелчок: пик верхов > 6 кГц в ±20 мс у момента смены к 99,5-му перцентилю верхов вне его */
    private fun click(x: FloatArray, at: Int): Double { val h1 = Biquad().apply { pass(fs, 6000.0, 0.7071, true) }; val h2 = Biquad().apply { pass(fs, 6000.0, 0.7071, true) }
        val y = DoubleArray(x.size) { abs(h2.process(h1.process(x[it].toDouble()))) }; val w = (fs * 0.02).toInt()
        val jn = (at - w until at + w).maxOf { y[it] }; val ref = ((fs * 1).toInt() until at - w).map { y[it] }.sorted()
        return 20 * log10(jn / (ref[(ref.size * 0.995).toInt()] + 1e-12)) }

    @Test fun presets() {
        val was = CeilMode.soft; CeilMode.soft = true; val sb = StringBuilder()
        try {
            val sigs = listOf("трек" to track(), "самурай" to SoftLabSig.samurai(10.0))
            fun base() = Params().also { MasterPresets.mix(it, listOf("phonk")) }
            val tonalAll = ArrayList<Double>()
            for ((sn, s) in sigs) {
                val (o0, l0, b0) = run(base(), s)
                sb.append("== $sn, без динамического EQ: лимитер ${"%.2f".format(l0)} дБ, лимитер низа ${"%.2f".format(b0)} дБ\n")
                for (q in DynEqPresets.list) {
                    val p = base().also { it.eqDyn = true; it.dynEqP = q.id }
                    // активность полос — отдельным прогоном с записью Procs.dynEq
                    Processor.agAllowed = true; Procs.volDb = -10.0
                    val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, true); val nb = q.bands.size; val mx = DoubleArray(nb); val sum = DoubleArray(nb); var cnt = 0; val act = IntArray(nb)
                    val t0 = System.nanoTime(); var i = 0; val n = s[0].size
                    while (i < n) { val m = minOf(480, n - i); val c = FloatArray(2 * m); for (k in 0 until m) { c[2 * k] = s[0][i + k]; c[2 * k + 1] = s[1][i + k] }; pr.process(c, m)
                        if (i > fs * 2) { cnt++; for (b in 0 until nb) { val d = pr.dynEq.nowDb[b]; sum[b] += d; if (abs(d) > abs(mx[b])) mx[b] = d; if (abs(d) > 0.5) act[b]++ } }; i += m }
                    val ms = (System.nanoTime() - t0) / 1e6
                    val (o1, l1, b1) = run(base().also { it.eqDyn = true; it.dynEqP = q.id }, s)
                    // «молния»: разность с/без, её верхи (> 8 кГц) к ней всей — у басовых полос должна быть пустой
                    // «молния» — щелчки самого динамического EQ: он стоит после бас-процессора и компрессора, а мягкий лимитер на выходе
                    // по-разному скругляет чуть другой вход (его гармоники в разности — не про EQ). Поэтому EQ меряется отдельно: вход → EQ → разность
                    val oz0 = FloatArray(n) { s[0][it] }
                    val oz1 = run { val de = DynEq(fs); de.set(q, 1.0, { 0.0 }, false); val y = FloatArray(n); var j = 0
                        while (j < n) { val m = minOf(480, n - j); val c = FloatArray(2 * m); for (k in 0 until m) { c[2 * k] = s[0][j + k]; c[2 * k + 1] = s[1][j + k] }; de.process(c, m); for (k in 0 until m) y[j + k] = c[2 * k]; j += m }; y }
                    val la = DynEq(fs).latency; val d = DoubleArray(n) { if (it < la) 0.0 else oz1[it].toDouble() - oz0[it - la].toDouble() }
                    val dAll = hpE(d, 20.0); val dHi = hpE(d, 8000.0); val lowOnly = q.bands.all { it.f < 1000 && (it.detF == 0.0 || true) }
                    val zip = 10 * log10(dHi / (dAll + 1e-20) + 1e-20)
                    // средняя АЧХ: насколько динамический EQ сдвинул баланс (по полосам, дБ) — не должен «выравнивать»
                    val bands = listOf(25.0 to 60.0, 60.0 to 150.0, 150.0 to 500.0, 500.0 to 2000.0, 2000.0 to 6000.0, 6000.0 to 16000.0)
                    fun bE(x: FloatArray, lo: Double, hi: Double): Double { val a = Biquad().apply { pass(fs, hi, 0.7071, false) }; val a2 = Biquad().apply { pass(fs, hi, 0.7071, false) }; val c = Biquad().apply { pass(fs, lo, 0.7071, true) }; val c2 = Biquad().apply { pass(fs, lo, 0.7071, true) }
                        var e = 0.0; for (k in x.indices) { val y = c2.process(c.process(a2.process(a.process(x[k].toDouble())))); if (k > fs * 2) e += y * y }; return 10 * log10(e + 1e-20) }
                    val tonal = bands.map { (lo, hi) -> bE(o1, lo, hi) - bE(o0, lo, hi) }   // средняя АЧХ сдвигом не меняется
                    tonalAll.add(tonal.maxOf { abs(it) })
                    val l = String.format("%-28s АЧХ %s | %s | лимитер %.2f низ %.2f | грязь разности %+6.1f дБ%s | %4.0f мс на 10 с", q.name, tonal.joinToString("/") { String.format("%+.1f", it) },
                        (0 until nb).joinToString("  ") { b -> String.format("%s: ср %+4.1f макс %+4.1f работает %3.0f%%", hzs(q.bands[b].f), sum[b] / cnt, mx[b], 100.0 * act[b] / cnt) },
                        l1, b1, zip, if (lowOnly) " (басовые)" else "", ms)
                    println(l); sb.append(l).append('\n')
                    val sig = hpE(DoubleArray(n) { oz0[it].toDouble() }, 20.0)
                    if (lowOnly && dAll > sig * 1e-5) assertTrue("${q.id}: молния ($zip)", zip < -40)
                }
            }
            // смена пресета и вкл/выкл на ходу
            val s = track(); val at = (fs * 5).toInt()
            for ((name, ch) in listOf<Pair<String, (Params) -> Unit>>("включить" to { it.eqDyn = true }, "выключить" to { it.eqDyn = false }, "сменить пресет" to { it.dynEqP = "dq_deess" }, "сила 150 %" to { it.dynEqAmt = 1.5 })) {
                val start = { Params().also { MasterPresets.mix(it, listOf("phonk")); it.eqDyn = name != "включить"; it.dynEqP = "dq_loud" } }
                val (oA, _, _) = run(start(), s, at, ch); val (oB, _, _) = run(start(), s)
                val c1 = click(oA, at); val c0 = click(oB, at)
                val l = String.format("на ходу: %-16s щелчок %+5.1f дБ (без смены в том же месте %+5.1f)", name, c1, c0); println(l); sb.append(l).append('\n')
                assertTrue("$name: щелчок", c1 < c0 + 1.5) }
        } finally { CeilMode.soft = was; File("/tmp/dyneq.txt").writeText(sb.toString()) }
    }
    @Test fun levels() { val was = CeilMode.soft; CeilMode.soft = true; val sb = StringBuilder()
        try { for ((bn, mk) in listOf<Pair<String, () -> Params>>("без пресета" to { Params() }, "Фонк" to { Params().also { MasterPresets.mix(it, listOf("phonk")) } }, "ИИ Фонк" to { AiPresets.build(Params(), "ai_phonk", null)!! }))
            for ((sn, s) in listOf("трек" to track(), "самурай" to SoftLabSig.samurai(10.0))) for (q in DynEqPresets.list) {
                val p = mk().also { it.eqDyn = true; it.dynEqP = q.id; it.dynEqAmt = 0.0 }; Processor.agAllowed = true; Procs.volDb = -10.0
                val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, true); val nb = q.bands.size; val lv = Array(nb) { ArrayList<Double>() }; var i = 0; val n = s[0].size
                while (i < n) { val m = minOf(480, n - i); val c = FloatArray(2 * m); for (k in 0 until m) { c[2 * k] = s[0][i + k]; c[2 * k + 1] = s[1][i + k] }; pr.process(c, m); if (i > fs * 2) for (b in 0 until nb) lv[b].add(pr.dynEq.lvDb[b]); i += m }
                val l = String.format("%-10s %-8s %-28s %s", bn, sn, q.name, (0 until nb).joinToString("  ") { b -> val v = lv[b].sorted(); fun pc(x: Double) = v[((v.size - 1) * x).toInt()]
                    String.format("%s[%s] порог %+.0f: p50 %+.1f p85 %+.1f p97 %+.1f", hzs(q.bands[b].f), "RAW"[q.bands[b].det], q.bands[b].thr, pc(0.5), pc(0.85), pc(0.97)) })
                println(l); sb.append(l).append('\n') }
        } finally { CeilMode.soft = was; File("/tmp/dqlev.txt").writeText(sb.toString()) } }
    /** Рок с резкими ударами и обрывами: удары, стены гитар, обрывы на 30–80 мс, тихие куплеты. */
    private fun rock(sec: Double): Array<FloatArray> { val n = (fs * sec).toInt(); val r = java.util.Random(5); val o = Array(2) { FloatArray(n) }
        val g1 = Biquad().apply { pass(fs, 4000.0, 0.7071, false) }; val g2 = Biquad().apply { pass(fs, 150.0, 0.7071, true) }; val sib = Biquad().apply { pass(fs, 6000.0, 0.7071, true) }
        for (k in 0 until n) { val t = k / fs; val beat = 60.0 / 160; val tb = t % beat; val bar = (t / (beat * 4)).toInt()
            val stop = (t % (beat * 8)) in (beat * 7.6)..(beat * 7.6 + 0.03 + 0.05 * (bar % 2))   // обрыв перед долей
            val quiet = bar % 4 == 3
            val kick = exp(-tb * 30) * sin(2 * PI * (55 + 80 * exp(-tb * 40)) * tb) * 0.9
            val snare = if (((t / beat).toInt()) % 2 == 1) exp(-tb * 18) * r.nextGaussian() * 0.5 else 0.0
            val gtr = g2.process(g1.process(r.nextGaussian())) * (if (quiet) 0.08 else 0.45); val s = sib.process(r.nextGaussian()) * (if ((t * 3).toInt() % 4 == 0) 0.25 else 0.03)
            val x = if (stop) 0.0 else (kick + snare + gtr + s) * (if (quiet) 0.4 else 1.0)
            val y = (tanh(x * 1.3) / tanh(1.3) * 0.95).toFloat(); o[0][k] = y; o[1][k] = y * 0.98f }
        return o }
    @Test fun smooth() { val was = CeilMode.soft; CeilMode.soft = true; val sb = StringBuilder()
        try { val s = rock(16.0)
            for (q in DynEqPresets.list) { val p = AiPresets.build(Params(), "ai_metal", null)!!.also { it.eqDyn = true; it.dynEqP = q.id }
                Processor.agAllowed = true; Procs.volDb = -10.0; val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, true); val nb = q.bands.size
                val prev = DoubleArray(nb); var maxStep = 0.0; val rev = IntArray(nb); val dir = IntArray(nb); val ext = DoubleArray(nb); var i = 0; val n = s[0].size; val m = 48
                while (i < n) { val c = FloatArray(2 * m); for (k in 0 until m) { c[2 * k] = s[0][i + k]; c[2 * k + 1] = s[1][i + k] }; pr.process(c, m)
                    if (i in (fs * 2).toInt() - m until (fs * 2).toInt()) for (b in 0 until nb) prev[b] = pr.dynEq.curDb[b]
                    if (i >= fs * 2) for (b in 0 until nb) { val v = pr.dynEq.curDb[b]; val d = v - prev[b]; if (abs(d) > maxStep) { maxStep = abs(d); if (q.id == "dq_kick") sb.append(String.format("  шаг %.2f полоса %d t=%.3f с: %.2f → %.2f, цель %.2f, датчик %.1f\n", abs(d), b, i / fs, prev[b], v, pr.dynEq.nowDb[b], pr.dynEq.lvDb[b])) }
                        // разворот: полоса шла в одну сторону ≥ 0,5 дБ и пошла обратно
                        val nd = if (d > 1e-4) 1 else if (d < -1e-4) -1 else 0
                        if (nd != 0 && nd != dir[b]) { if (abs(v - ext[b]) >= 0.5 && dir[b] != 0) rev[b]++; dir[b] = nd; ext[b] = prev[b] }
                        prev[b] = v }
                    i += m }
                val secs = (n - fs * 2) / fs
                val l = String.format("%-28s самый резкий шаг %.2f дБ/мс · развороты ≥0,5 дБ в секунду: %s", q.name, maxStep, (0 until nb).joinToString(" ") { String.format("%.1f", rev[it] / secs) })
                println(l); sb.append(l).append('\n')
                assertTrue("${q.id}: рывок ${maxStep} дБ/мс", maxStep < 1.0) }
        } finally { CeilMode.soft = was; File("/tmp/dqsmooth.txt").writeText(sb.toString()) } }
    @Test fun combos() { val sb = StringBuilder(); val was = CeilMode.soft; CeilMode.soft = true
        try { val sets = listOf("dq_loud+dq_deess", "dq_bass_safe+dq_sub_guard+dq_loud", "dq_rock+dq_fatigue+dq_cymbals+dq_harsh", "dq_808_soft+dq_kick+dq_boom+dq_cabin+dq_mud+dq_rap", DynEqPresets.list.joinToString("+") { it.id })
            val s = track()
            for (k in sets) { val r = DynEqPresets.resolve(k)!!; val single = DynEqPresets.ids(k).map { DynEqPresets.byId(it)!! }
                assertTrue("$k: полос ${r.bands.size}", r.bands.size <= 8)
                // ни одна полоса набора не режет больше, чем самый сильный вырез из сложенных
                val maxCut = single.flatMap { it.bands }.filter { it.range < 0 }.minOfOrNull { it.range } ?: 0.0
                assertTrue("$k: вырез сложился", r.bands.filter { it.range < 0 }.all { it.range >= maxCut - 1e-9 })
                val p = Params().also { MasterPresets.mix(it, listOf("phonk")); it.eqDyn = true; it.dynEqP = k }; Processor.agAllowed = true; Procs.volDb = -10.0
                val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, true); var i = 0; val n = s[0].size; var mx = 0.0; val prev = DoubleArray(8); var first = true
                while (i < n) { val c = FloatArray(96); for (q in 0 until 48) { c[2 * q] = s[0][i + q]; c[2 * q + 1] = s[1][i + q] }; pr.process(c, 48)
                    if (i > fs * 2) { for (b in 0 until 8) { val v = pr.dynEq.curDb[b]; if (!first) mx = max(mx, abs(v - prev[b])); prev[b] = v }; first = false }; i += 48 }
                val l = String.format("%-60s → полос %d: %s · самый резкий шаг %.2f дБ/мс", k.take(60), r.bands.size, r.bands.joinToString(" ") { String.format("%s%s%.0f", hzs(it.f), if (it.range < 0) "−" else "+", abs(it.range)) }, mx)
                println(l); sb.append(l).append('\n'); assertTrue(mx < 1.0) }
        } finally { CeilMode.soft = was; File("/tmp/dqcombo.txt").writeText(sb.toString()) } }
    @Test fun withBassProc() { val sb = StringBuilder(); val was = CeilMode.soft; CeilMode.soft = true
        try { val s = track()
            for (bp in listOf("", "pump", "deep", "spl")) for (dq in listOf("dq_bass_safe", "dq_808_soft", "dq_loud")) {
                val p = Params().also { MasterPresets.mix(it, listOf("phonk")); if (bp.isNotEmpty()) BassPresets.apply(it.bass, bp) else it.bass.on = false; it.eqDyn = true; it.dynEqP = dq }
                Processor.agAllowed = true; Procs.volDb = -10.0; val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, true); val nb = DynEqPresets.byId(dq)!!.bands.size
                val act = IntArray(nb); val mx = DoubleArray(nb); var cnt = 0; var i = 0; val n = s[0].size
                while (i < n) { val c = FloatArray(960); for (k in 0 until 480) { c[2 * k] = s[0][i + k]; c[2 * k + 1] = s[1][i + k] }; pr.process(c, 480)
                    if (i > fs * 2) { cnt++; for (b in 0 until nb) { val v = pr.dynEq.curDb[b]; if (abs(v) > 0.3) act[b]++; if (abs(v) > abs(mx[b])) mx[b] = v } }; i += 480 }
                val l = String.format("бас-процессор %-5s + %-14s: %s", bp.ifEmpty { "выкл" }, dq, (0 until nb).joinToString("  ") { String.format("работает %3.0f%% макс %+.1f", 100.0 * act[it] / cnt, mx[it]) })
                println(l); sb.append(l).append('\n') }
        } finally { CeilMode.soft = was; File("/tmp/dqbass.txt").writeText(sb.toString()) } }
    private fun hzs(f: Double) = if (f >= 1000) "${f / 1000}к" else "${f.toInt()}"
}

/** Тестовые сигналы, общие для лабораторий. */
object SoftLabSig {
    fun samurai(sec: Double): Array<FloatArray> { val fs = 48000.0; val n = (fs * sec).toInt(); val r = java.util.Random(7); val notes = doubleArrayOf(41.2, 41.2, 49.0, 36.7, 43.65, 41.2, 55.0, 38.9)
        val v1 = Biquad().apply { pass(fs, 3000.0, 0.7071, false) }; val v2 = Biquad().apply { pass(fs, 300.0, 0.7071, true) }; val h1 = Biquad().apply { pass(fs, 8000.0, 0.7071, true) }
        val o = Array(2) { FloatArray(n) }; var ph = 0.0
        for (k in 0 until n) { val t = k / fs; val beat = 60.0 / 140; val bar = (t / (beat * 2)).toInt(); val tb = t % (beat * 2)
            val f0 = notes[bar % notes.size]; val glide = if (bar % 4 == 3 && tb > beat) 1.0 + 0.25 * min(1.0, (tb - beat) / 0.15) else 1.0
            ph += 2 * PI * f0 * glide / fs; val b808 = sin(ph + 0.6 * sin(ph)) * exp(-tb * 0.9) * min(1.0, tb / 0.004) * 1.1
            val tk = t % beat; val kick = exp(-tk * 25) * sin(2 * PI * (50 + 90 * exp(-tk * 35)) * tk) * (if (((t / beat).toInt()) % 2 == 0) 0.9 else 0.0)
            val hat = h1.process(r.nextGaussian()) * exp(-((t % (beat / 2)) * 60)) * 0.25; val voc = v2.process(v1.process(r.nextGaussian())) * 0.35 * (0.6 + 0.4 * abs(sin(2 * PI * 3.1 * t)))
            for (c in 0..1) { val x = b808 + kick + hat * (if (c == 0) 1.0 else 0.8) + voc * (if (c == 0) 0.9 else 1.0); o[c][k] = (tanh(x * 1.3) / tanh(1.3) * 0.966).toFloat() } }
        return o }
}
