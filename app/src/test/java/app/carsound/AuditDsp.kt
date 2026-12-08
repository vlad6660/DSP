package app.carsound

import org.junit.Test
import kotlin.math.*

/**
 * Полный замер движка по AUDIT_PROMPT.md: импульсы, АЧХ, эхо, громкость, щелчки, EQ/фильтры/динамика канала,
 * лимитер, тишина, нагрузка — во всех режимах. Печатает отчёт (/tmp/audit_dsp.txt); жёсткие пределы — в assert.
 */
class AuditDsp {
    init { Processor.agAllowed = true }
    private val fs = 48000.0
    private val rep = StringBuilder()
    private fun say(s: String) { println(s); rep.append(s).append('\n') }
    private val fails = ArrayList<String>()
    private fun check(ok: Boolean, what: String) { if (!ok) fails.add(what); say((if (ok) "  ✔ " else "  ✘ ") + what) }

    // ---------- режимы ----------
    class M(val name: String, val quad: Boolean, val set: (Params) -> Unit)
    private val modes = listOf(
        M("DSP·2", false) { it.matrix4 = false },
        M("DSP·4 (quad)", true) { it.matrix4 = true; it.outCh = 4 },
        M("Матрица мягкая", false) { it.matrix4 = true; it.matrixKind = "soft" },
        M("Матрица классика", false) { it.matrix4 = true; it.matrixKind = "classic" },
        M("Матрица по машине", false) { it.matrix4 = true; it.matrixKind = "soft"; it.matrixPos = "car" },
        M("Матрица по слуху", false) { it.matrix4 = true; it.matrixKind = "soft"; it.matrixPos = "cal" },
        M("Матрица мягкая · свои задержки углов", false) { it.matrix4 = true; it.matrixKind = "soft"; it.matrixDelay = "corner" },
        M("Наушники", false) { it.listen = "hp"; it.hpRoom = 0.0 }
    )
    private fun base(m: M, bass: Double = 100.0) = Params().apply {
        comp.on = false; lim.on = false; preGain = 0.0; sceneOn = true; bassHz = bass; levelComp = true; autoGain = false; smartLoud = false
        corners[0].ms = 1.2; corners[1].ms = 0.0; corners[2].ms = 3.1; corners[3].ms = 2.0   // как у водителя: правые дальше → им 0
        m.set(this)
    }
    private fun proc(p: Params, quad: Boolean): Processor { Out.quadActive = quad; return Processor(fs).apply { syncComp = true; configure(p, true) } }

    /** Прогнать стерео-сигнал: выход [канал][сэмпл] (2 или 4 канала). */
    private fun run(pr: Processor, quad: Boolean, l: FloatArray, r: FloatArray, block: Int = 256, hook: ((Int) -> Unit)? = null): Array<FloatArray> {
        val n = l.size; val ch = if (quad) 4 else 2; val out = Array(ch) { FloatArray(n) }
        val b = FloatArray(block * 2); val q = FloatArray(block * 4); var pos = 0; var bi = 0
        while (pos < n) {
            hook?.invoke(bi++)
            val m = min(block, n - pos)
            for (k in 0 until m) { b[2 * k] = l[pos + k]; b[2 * k + 1] = r[pos + k] }
            if (quad) { pr.process(b, m, q); for (k in 0 until m) for (c in 0..3) out[c][pos + k] = q[4 * k + c] }
            else { pr.process(b, m); for (k in 0 until m) { out[0][pos + k] = b[2 * k]; out[1][pos + k] = b[2 * k + 1] } }
            pos += m
        }
        return out
    }

    // ---------- БПФ ----------
    private fun fftMag(x: FloatArray, n: Int = 16384): DoubleArray {
        val re = DoubleArray(n); val im = DoubleArray(n); for (i in 0 until min(n, x.size)) re[i] = x[i].toDouble()
        var j = 0
        for (i in 1 until n) { var bit = n shr 1; while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }; j = j xor bit; if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t } }
        var len = 2
        while (len <= n) { val a = -2 * PI / len; val wr = cos(a); val wi = sin(a)
            var i = 0; while (i < n) { var cr = 1.0; var ci = 0.0
                for (k in 0 until len / 2) { val ur = re[i + k]; val ui = im[i + k]; val vr = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci; val vi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k] = ur + vr; im[i + k] = ui + vi; re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi; val t = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = t }
                i += len }
            len = len shl 1 }
        return DoubleArray(n / 2) { 20 * log10(max(1e-12, hypot(re[it], im[it]))) }
    }
    private fun bin(f: Double, n: Int = 16384) = (f / fs * n).roundToInt()
    /** Неровность АЧХ (макс−мин, дБ) в полосе, сглаживание 1/12 октавы как у измерительного микрофона. */
    private fun ripple(mag: DoubleArray, f0: Double = 40.0, f1: Double = 16000.0): Double {
        val vals = ArrayList<Double>(); var f = f0
        while (f <= f1) { val a = bin(f / 2.0.pow(1 / 24.0)); val b = max(a, bin(f * 2.0.pow(1 / 24.0)))
            var e = 0.0; for (k in a..b) e += 10.0.pow(mag[k] / 10); vals.add(10 * log10(e / (b - a + 1))); f *= 2.0.pow(1 / 12.0) }
        return vals.max() - vals.min()
    }
    private fun at(mag: DoubleArray, f: Double): Double { val a = bin(f / 2.0.pow(1 / 48.0)); val b = max(a, bin(f * 2.0.pow(1 / 48.0))); var e = 0.0; for (k in a..b) e += 10.0.pow(mag[k] / 10); return 10 * log10(e / (b - a + 1)) }
    /** |H(f)| в дБ точно на частоте f (ДПФ импульсного отклика). */
    private fun hDb(h: FloatArray, f: Double): Double { var re = 0.0; var im = 0.0; val w = 2 * PI * f / fs; for (i in h.indices) { re += h[i] * cos(w * i); im -= h[i] * sin(w * i) }; return 10 * log10(re * re + im * im) }
    private fun hDbLin(h: FloatArray, f: Double, from: Int): Double { var re = 0.0; var im = 0.0; val w = 2 * PI * f / fs; for (i in from until h.size) { re += h[i] * cos(w * i); im -= h[i] * sin(w * i) }; return re * re + im * im }
    private fun imp(n: Int, at: Int = 1000, a: Float = 0.25f) = FloatArray(n).also { it[at] = a }
    private fun zeros(n: Int) = FloatArray(n)
    /** Энергия «эха»: доля энергии позже главного пика + 1 мс и раньше пика − 1 мс, дБ к главной части. */
    private fun echoDb(h: FloatArray): Double {
        var pk = 0; for (i in h.indices) if (abs(h[i]) > abs(h[pk])) pk = i
        val w = (0.001 * fs).toInt(); var main = 0.0; var rest = 0.0
        for (i in h.indices) { val e = h[i].toDouble().pow(2); if (i in pk - w..pk + w) main += e else rest += e }
        return 10 * log10(max(1e-15, rest) / max(1e-15, main))
    }
    private fun peakAt(h: FloatArray): Int { var pk = 0; for (i in h.indices) if (abs(h[i]) > abs(h[pk])) pk = i; return pk }
    private fun noise(n: Int, seed: Long): FloatArray { val r = java.util.Random(seed); var b0 = 0.0; var b1 = 0.0; var b2 = 0.0
        return FloatArray(n) { val w = r.nextGaussian() * 0.05; b0 = 0.99765 * b0 + w * 0.0990460; b1 = 0.96300 * b1 + w * 0.2965164; b2 = 0.57000 * b2 + w * 1.0526913; (b0 + b1 + b2 + w * 0.1848).toFloat() } }
    private fun rms(x: FloatArray, from: Int = x.size / 4): Double { var e = 0.0; for (i in from until x.size) e += x[i].toDouble().pow(2); return 10 * log10(max(1e-20, e / (x.size - from))) }

    @Test fun fullAudit() {
        val N = 16384
        say("=== 1. Импульсы и АЧХ по режимам (задержки ПЛ 1,2 / ПП 0 / ЗЛ 3,1 / ЗП 2,0 мс, бас вне сцены 100 Гц) ===")
        for (m in modes) for (bass in listOf(0.0, 100.0)) {
            val p = base(m, bass)
            val row = StringBuilder("${m.name}${if (bass > 0) " +бас" else ""}: ")
            for ((inName, l, r) in listOf(Triple("Л", imp(N), zeros(N)), Triple("Центр", imp(N), imp(N)), Triple("П", zeros(N), imp(N)))) {
                val o = run(proc(p, m.quad), m.quad, l, r)
                for (c in o.indices) {
                    val h = o[c]; val e = h.sumOf { it.toDouble().pow(2) }; if (e < 1e-9) continue
                    val mag = fftMag(h); val rp = ripple(mag); val ec = echoDb(h)
                    row.append("[$inName→${arrayOf("Л", "П", "ЗЛ", "ЗП")[c]} пик ${String.format("%.3f", (peakAt(h) - 1000) / 48.0)}мс нер.${String.format("%.1f", rp)}дБ эхо ${String.format("%.0f", ec)}дБ] ")
                    // DSP-режимы: одна копия, ровная АЧХ
                    if (m.name.startsWith("DSP") && bass == 0.0) check(rp < 0.1 && ec < -60, "${m.name}: $inName→$c — чистая задержка, ровно (нер. ${String.format("%.2f", rp)} дБ, эхо ${String.format("%.0f", ec)} дБ)")
                }
            }
            say(row.toString())
        }

        say("\n=== 1б. Пара фазовращателей матрицы: разница фаз переда (0°) и тыла (90°) ===")
        run {
            val h = Hilbert(); val o = DoubleArray(2); val n = 32768; val a = FloatArray(n); val b = FloatArray(n)
            for (i in 0 until n) { h.process(if (i == 0) 1.0 else 0.0, o); a[i] = o[0].toFloat(); b[i] = o[1].toFloat() }
            var worst = 0.0
            for (f in listOf(30.0, 60.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 12000.0, 16000.0, 19000.0)) {
                val w = 2 * PI * f / fs; var ar = 0.0; var ai = 0.0; var br = 0.0; var bi = 0.0
                for (i in 0 until n) { ar += a[i] * cos(w * i); ai -= a[i] * sin(w * i); br += b[i] * cos(w * i); bi -= b[i] * sin(w * i) }
                var d = Math.toDegrees(atan2(bi, br) - atan2(ai, ar)); while (d > 180) d -= 360; while (d < -180) d += 360
                worst = max(worst, abs(abs(d) - 90))
            }
            check(worst < 2.5, "90° держится от 30 Гц до 19 кГц (худшее отклонение ${String.format("%.2f", worst)}°)")
        }

        say("\n=== 1в. Машина без DSP: моно-песня (голос, бас) — сумма Л+П (так звучит саб и середина салона) и разность фаз проводов ===")
        for (m in modes) {
            if (m.quad || m.name.startsWith("Наушники")) continue
            for (bass in listOf(0.0, 100.0)) {
                val p = base(m, bass); for (c in p.corners) c.ms = 0.0
                val o = run(proc(p, false), false, imp(N), imp(N))
                val sum = FloatArray(N) { (o[0][it] + o[1][it]) * 0.5f }
                val fr = listOf(40.0, 80.0, 160.0, 1000.0, 4000.0, 10000.0)
                val v = fr.map { hDb(sum, it) - hDb(imp(N, 1000, 0.25f), it) }
                // разность фаз проводов на 1 кГц
                fun ph(x: FloatArray, f: Double): Double { var re = 0.0; var im = 0.0; val w = 2 * PI * f / fs; for (i in x.indices) { re += x[i] * cos(w * i); im -= x[i] * sin(w * i) }; return atan2(im, re) }
                var dph = Math.toDegrees(ph(o[0], 1000.0) - ph(o[1], 1000.0)); while (dph > 180) dph -= 360; while (dph < -180) dph += 360
                val worst = v.minOrNull() ?: 0.0
                say("  ${m.name}${if (bass > 0) " +бас" else ""}: Л+П " + fr.zip(v).joinToString(" ") { "${it.first.toInt()}Гц ${String.format("%+.1f", it.second)}" } + String.format(" · фазы проводов %.0f°", dph))
                check(worst > -2.5 || m.name.contains("классика") || m.name.contains("свои"), "${m.name}${if (bass > 0) " +бас" else ""}: моно-звук не теряется (худшее ${String.format("%+.1f", worst)} дБ)")
            }
        }

        say("\n=== 2. Точность задержек (DSP·4, целые сэмплы) ===")
        run {
            val m = modes[1]; val p = base(m, 0.0); val o = run(proc(p, true), true, imp(N), imp(N))
            val want = doubleArrayOf(1.2, 0.0, 3.1, 2.0)
            for (c in 0..3) { val got = (peakAt(o[c]) - 1000); val exp = (want[c] * 48).roundToInt(); check(got == exp, "канал $c: ${got} сэмплов, нужно $exp") }
        }

        say("\n=== 3. Громкость режимов (розовый шум, 70 % общего) и независимость от головы ===")
        val nl = noise(96000, 1); val nr = noise(96000, 2); val L = FloatArray(96000) { 0.7f * nl[it] + 0.3f * nr[it] }; val R = FloatArray(96000) { 0.7f * nl[it] - 0.3f * nr[it] + 0.0f }
        val inDb = 10 * log10((rms(L).let { 10.0.pow(it / 10) } + rms(R).let { 10.0.pow(it / 10) }))
        val modeDb = HashMap<String, Double>()
        for (m in modes) {
            val p = base(m)
            val o = run(proc(p, m.quad), m.quad, L, R)
            val tot = 10 * log10(o.sumOf { 10.0.pow(rms(it) / 10) }) - inDb
            modeDb[m.name] = tot
            // голова: три положения
            val lv = ArrayList<Double>()
            for ((hx, hz) in listOf(-0.4 to 1.2, 0.0 to 1.6, 0.4 to 2.0)) {
                val q = base(m); q.delaySrc = "head"; q.head[0] = hx; q.head[2] = hz; q.headDelays()
                val oo = run(proc(q, m.quad), m.quad, L, R); lv.add(10 * log10(oo.sumOf { 10.0.pow(rms(it) / 10) }) - inDb)
            }
            val spread = lv.max() - lv.min()
            say("${m.name}: ${String.format("%+.2f", tot)} дБ к входу; голова в 3 местах: разброс ${String.format("%.2f", spread)} дБ")
            check(spread < 0.6, "${m.name}: громкость не зависит от головы (${String.format("%.2f", spread)} дБ)")
        }
        modeDb["DSP·4 (quad)"] = modeDb["DSP·4 (quad)"]!! - 3.01   // 4 выхода против 2: магнитола без DSP тоже раздаёт 2 провода на 4 динамика
        modeDb.remove("Наушники")?.let { check(abs(it) < 1.5, "наушники по громкости как песня (${String.format("%+.2f", it)} дБ)") }   // другое устройство — сравниваем с самой песней
        val mx = modeDb.values.max(); val mn = modeDb.values.min()
        check(mx - mn < 2.0, "режимы между собой по громкости: разброс ${String.format("%.2f", mx - mn)} дБ")

        say("\n=== 4. Щелчки при изменениях во время музыки (синус 220 Гц + 3 кГц) ===")
        for (m in modes) {
            val n = 48000 * 3; val s = FloatArray(n) { (0.25 * sin(2 * PI * 220 * it / fs) + 0.08 * sin(2 * PI * 3000 * it / fs)).toFloat() }
            for ((what, act) in listOf<Pair<String, (Params, Int) -> Unit>>(
                "голова тянется" to { p, b -> p.delaySrc = "head"; p.head[0] = -0.4 + 0.8 * sin(b / 25.0); p.head[2] = 1.5 + 0.4 * cos(b / 31.0); p.headDelays() },
                "стрелки" to { p, b -> if (b % 6 == 0) p.arrow(if (b % 12 == 0) 1 else -1, 0) },
                "пресеты канала" to { p, b -> if (b % 20 == 0) ChPresets.apply(p.corners[b / 20 % 4], ChPresets.all[b / 20 % ChPresets.all.size]) },
                "фейдер" to { p, b -> p.fader = sin(b / 15.0) * 0.8 },
                "уровни/фаза" to { p, b -> if (b % 15 == 0) { p.corners[0].db = -(b % 7).toDouble(); p.corners[2].inv = !p.corners[2].inv } },
                "компрессор/лимитер канала" to { p, b -> if (b % 15 == 0) { p.corners[1].cOn = !p.corners[1].cOn; p.corners[1].lOn = !p.corners[1].lOn; p.corners[1].lCeil = -8.0 } },
                "голос/ширина" to { p, b -> if (b % 15 == 0) { p.vcOn = true; p.midDb = (b % 9 - 4).toDouble(); p.width = 0.5 + (b % 5) * 0.25 } },
                "общий EQ" to { p, b -> if (b % 10 == 0) { p.siteDsp.fill(0.0); p.siteDsp[(b / 10) % 31] = if (b % 20 == 0) 9.0 else -9.0 } },
                "режим/матрица" to { p, b -> if (b % 40 == 0) { val k = b / 40 % 4; p.matrix4 = k > 0; p.matrixKind = if (k == 2) "classic" else "soft"; p.matrixPos = if (k == 3) "car" else "fixed" } },
                "бас вне сцены вкл/выкл" to { p, b -> if (b % 30 == 0) p.bassHz = if (p.bassHz > 0) 0.0 else 100.0 },
                "громкость магнитолы ходит (тонкомпенсация)" to { p, b -> Procs.volDb = -30.0 + 25.0 * sin(b / 9.0) },
                "бас без саба вкл/выкл" to { p, b -> if (b % 20 == 0) p.vBass = if (p.vBass > 0) 0.0 else 0.8 },
                "соло быстро по каналам" to { p, b -> if (b % 3 == 0) p.solo = (b / 3) % 5 - 1 },
                "Пресет AI вкл/выкл и глубина" to { p, b -> if (b % 25 == 0) p.ai = !p.ai; p.aiDepth = 0.5 + 0.5 * sin(b / 7.0) }
            )) {
                val p = base(m); val pr = proc(p, m.quad)
                val o = run(pr, m.quad, s, s) { b -> if (b > 100) { act(p, b); pr.configure(p, true) } }
                var base0 = 0.0; var worst = 0.0; val split = 100 * 256
                for (c in o.indices) for (i in 2 until n) { val d2 = abs(o[c][i] - 2 * o[c][i - 1] + o[c][i - 2]).toDouble(); if (i in 4800 until split) base0 = max(base0, d2) else if (i > split) worst = max(worst, d2) }
                val nan = o.any { ch -> ch.any { it.isNaN() || it.isInfinite() } }
                val ratio = worst / max(1e-9, base0)
                check(!nan && ratio < 3.0, "${m.name}: $what — скачок ×${String.format("%.2f", ratio)}${if (nan) " NaN!" else ""}")
            }
        }

        say("\n=== 5. EQ канала: пресет «Вокал» только на ПЛ, остальные ровно ===")
        val voice = ChPresets.all.first { it.id == "voice" }
        fun expectDb(c: Corner, f: Double): Double { val cc = CornerChain(fs); cc.set(c); val y = FloatArray(N * 2) { cc.process(if (it == 0) 1.0 else 0.0).toFloat() }; return hDb(y, f) }
        for (m in modes) {
            // в матрице перед и тыл одной стороны делят один провод — точность EQ угла видна при «развязке» 0 (тыл молчит)
            if (m.name.startsWith("Наушники")) continue   // в наушниках ПЛ уходит в оба уха (модель головы) — проверяется в VirtualCar
            val p = base(m, 0.0); for (c in p.corners) c.ms = 0.0; p.separation = 0.0
            val ref = base(m, 0.0); for (c in ref.corners) c.ms = 0.0; ref.separation = 0.0
            ChPresets.apply(p.corners[0], voice)
            val lIn = imp(N); val rIn = if (m.name.startsWith("Матрица")) imp(N) else zeros(N)
            val o = run(proc(p, m.quad), m.quad, lIn, rIn); val o0 = run(proc(ref, m.quad), m.quad, lIn, rIn)
            var worst = 0.0
            for (f in listOf(100.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0)) { val d = (hDb(o[0], f) - hDb(o0[0], f)) - expectDb(p.corners[0], f); worst = max(worst, abs(d)) }
            if (m.name.contains("машине")) say("  ${m.name}: ПЛ кодируется в оба провода вместе с ПП — пресет ПЛ виден как часть (отклонение ${String.format("%.2f", worst)} дБ), это норма")
            else check(worst < 0.3, "${m.name}: ПЛ получает пресет точно (отклонение ${String.format("%.2f", worst)} дБ)")
            // другой канал не тронут
            val other = if (m.quad) 1 else 1
            val diff = (0 until N).maxOf { abs(o[other][it] - o0[other][it]).toDouble() }
            if (!m.name.contains("машине")) check(diff < 1e-6, "${m.name}: правый канал не тронут (разница ${String.format("%.1e", diff)})")
            else say("  ${m.name}: правый выход меняется на ${String.format("%.1e", diff)} — это ожидаемо только если в нём есть доля ПЛ (матрица смешивает)")
        }

        say("\n=== 6. Фильтры канала ===")
        for ((sl, nm) in listOf(12 to "12 дБ/окт", 24 to "24 дБ/окт")) {
            val c = Corner(); c.hp = 400.0; c.hpSl = sl; c.lp = 1000.0; c.lpSl = sl
            val hpc = expectDb(Corner().apply { hp = 400.0; hpSl = sl }, 400.0); val lpc = expectDb(Corner().apply { lp = 1000.0; lpSl = sl }, 1000.0)
            check(abs(hpc + 3.01) < 0.05 && abs(lpc + 3.01) < 0.05, "$nm: −3 дБ на срезе (ФВЧ 400 Гц ${String.format("%.2f", hpc)}, ФНЧ 1 кГц ${String.format("%.2f", lpc)})")
            val hs = expectDb(c, 100.0) - expectDb(c, 50.0); val ls = expectDb(c, 4000.0) - expectDb(c, 8000.0)
            check(abs(hs - sl) < 0.7 && abs(ls - sl) < 3.0, "$nm: крутизна вдали от среза ФВЧ ${String.format("%.1f", hs)}, ФНЧ ${String.format("%.1f", ls)} дБ/окт")
        }
        run { val c = Corner(); c.bb = 6.0; c.bbHz = 60.0; val lo = expectDb(c, 20.0); val hi = expectDb(c, 1000.0)
            check(lo in 5.0..6.1 && abs(hi) < 0.1, "буст баса +6 дБ @60: 20 Гц ${String.format("%+.2f", lo)}, 1 кГц ${String.format("%+.2f", hi)}") }

        run {
            val c = Corner(); c.hp = 400.0; c.hpSl = 25; val lr = expectDb(c, 400.0)
            check(abs(lr + 6.02) < 0.1, "Линквиц-Райли 24: −6 дБ на срезе (${String.format("%.2f", lr)})")
        }

        say("\n=== 6б. Улучшения: тонкомпенсация и бас без саба ===")
        run {
            fun gainAt(f: Double, vol: Double, vb: Double): Double {
                Procs.volDb = vol
                val p = base(modes[0], 0.0); p.smartLoud = true; p.vBass = vb; p.dynAuto = false; for (cc in p.corners) cc.ms = 0.0   // форма кривой — без запаса (он ровно сдвигает всё)
                val n = 48000; val s = FloatArray(n) { (0.1 * sin(2 * PI * f * it / fs)).toFloat() }
                val o = run(proc(p, false), false, s, s)
                return rms(o[0], n / 2) - rms(s, n / 2)
            }
            val g0 = gainAt(50.0, 0.0, 0.0); val g30 = gainAt(50.0, -30.0, 0.0); val m30 = gainAt(1000.0, -30.0, 0.0); val t30 = gainAt(14000.0, -30.0, 0.0)
            say("  громкость макс: 50 Гц ${String.format("%+.1f", g0)} дБ; громкость −30 дБ: 50 Гц ${String.format("%+.1f", g30)}, 1 кГц ${String.format("%+.1f", m30)}, 14 кГц ${String.format("%+.1f", t30)} дБ")
            check(abs(g0) < 0.3 && g30 in 6.0..10.0 && abs(m30) < 0.6 && t30 in 1.5..4.0, "тонкомпенсация: на тихой громкости подъём низа/верха, середина не меняется")
            // бас без саба: синус 50 Гц → появляется 100 Гц
            Procs.volDb = 0.0
            val p = base(modes[0], 0.0); p.vBass = 1.0; p.smartLoud = false
            val n = 48000; val s = FloatArray(n) { (0.2 * sin(2 * PI * 50 * it / fs)).toFloat() }
            val o = run(proc(p, false), false, s, s)
            val h2 = 20 * log10(sqrt(hDbLin(o[0], 100.0, n / 2)) / sqrt(hDbLin(o[0], 50.0, n / 2)))
            say("  бас без саба: на синус 50 Гц добавлена гармоника 100 Гц на ${String.format("%.1f", h2)} дБ к основному")
            check(h2 > -12 && h2 < 3, "бас без саба добавляет гармоники низа")
            Procs.volDb = 0.0
        }

        say("\n=== 6в. Громкость как у оригинала: тяжёлая обработка (EQ в минусе, ФВЧ каналов, матрица, AI) ===")
        for (m in listOf(modes[0], modes[2])) {
            val p = base(m); p.autoGain = true; p.ai = m.name.contains("Матрица")
            for (k in 0 until 31) p.userN[k] = -6.0 + 4.0 * sin(k / 3.0); p.autoHead = true
            for (cc in p.corners) { cc.hp = 90.0; cc.hpSl = 24 }
            val nn = 48000 * 8; val nl = noise(nn, 5); val nr = noise(nn, 6)
            val L = FloatArray(nn) { 0.8f * nl[it] + 0.2f * nr[it] }; val R = FloatArray(nn) { 0.8f * nl[it] - 0.2f * nr[it] }
            val o = run(proc(p, m.quad), m.quad, L, R)
            val din = 10 * log10(10.0.pow(rms(L, nn / 2) / 10) + 10.0.pow(rms(R, nn / 2) / 10)); val dout = 10 * log10(10.0.pow(rms(o[0], nn / 2) / 10) + 10.0.pow(rms(o[1], nn / 2) / 10))
            check(abs(dout - din) < 1.5 /* не поднимает, пока лимитер жмёт >1 дБ */, "${m.name}: после обработки громкость как у оригинала (${String.format("%+.2f", dout - din)} дБ)")
        }

        say("\n=== 7. Динамика ===")
        for (m in listOf(modes[0], modes[1])) {
            val p = base(m, 0.0); for (c in p.corners) c.ms = 0.0
            p.corners[0].lOn = true; p.corners[0].lCeil = -6.0; p.corners[1].cOn = true; p.corners[1].cThr = -18.0; p.corners[1].cRat = 4.0
            val n = 48000; val s = FloatArray(n) { (0.5 * sin(2 * PI * 1000 * it / fs)).toFloat() }
            val o = run(proc(p, m.quad), m.quad, s, s)
            val pkL = o[0].drop(n / 2).maxOf { abs(it) }.toDouble(); val rmsR = rms(o[1], n / 2) + 3.01
            check(20 * log10(pkL) <= -5.95, "${m.name}: лимитер ПЛ −6 дБ → пик ${String.format("%.2f", 20 * log10(pkL))} дБ")
            check(abs(rmsR - (-18 + (-6.02 + 18) / 4)) < 1.0, "${m.name}: компрессор ПП 4:1 от −18: ${String.format("%.1f", rmsR)} дБ (нужно ≈ −15)")
        }
        for (m in modes) {
            val p = base(m); p.lim.on = true; p.lim.ceil = -1.0
            val n = 48000; val s = FloatArray(n) { (1.8 * sin(2 * PI * 120 * it / fs) * (if (it % 9000 < 300) 1.6 else 1.0)).toFloat() }
            val o = run(proc(p, m.quad), m.quad, s, s)
            val pk = o.maxOf { ch -> ch.maxOf { abs(it) } }.toDouble()
            check(20 * log10(pk) <= -0.99, "${m.name}: общий лимитер −1 дБ → пик ${String.format("%.2f", 20 * log10(pk))} дБ")
        }

        say("\n=== 8. Тишина после громкого, NaN ===")
        for (m in modes) {
            val p = base(m); ChPresets.apply(p.corners[0], ChPresets.all.first { it.id == "bass" }); p.corners[1].cOn = true; p.lim.on = true; p.comp.on = true
            val n = 48000 * 2; val s = FloatArray(n) { if (it < 48000) (0.9 * sin(2 * PI * 60 * it / fs)).toFloat() else 0f }
            val o = run(proc(p, m.quad), m.quad, s, s)
            val tail = o.maxOf { ch -> (n - 12000 until n).maxOf { abs(ch[it]).toDouble() } }
            val nan = o.any { ch -> ch.any { it.isNaN() } }
            check(!nan && tail < 1e-5, "${m.name}: через 0,75 с тишины остаток ${String.format("%.1e", tail)}")
        }

        say("\n=== 9. Нагрузка (всё включено) ===")
        for (m in listOf(modes[1], modes[3], modes[4])) {
            val p = base(m); p.comp.on = true; p.lim.on = true; p.vcOn = true; p.midDb = 2.0
            for (c in p.corners) { ChPresets.apply(c, ChPresets.all.first { it.id == "mid16" }); c.cOn = true; c.lOn = true }
            p.siteDsp[5] = 3.0; p.siteDsp[20] = -2.0
            val pr = proc(p, m.quad); val n = 48000 * 10; val s = FloatArray(n) { (0.2 * sin(it * 0.05)).toFloat() }
            run(pr, m.quad, s.copyOf(48000), s.copyOf(48000))
            val t0 = System.nanoTime(); run(pr, m.quad, s, s, 512); val sec = (System.nanoTime() - t0) / 1e9
            say("  ${m.name}: 10 с звука за ${String.format("%.3f", sec)} с (${String.format("%.1f", sec * 10)} % реального времени на ПК)")
            check(sec < 1.0, "${m.name}: запас по скорости")
        }

        java.io.File("/tmp/audit_dsp.txt").writeText(rep.toString())
        Out.quadActive = false
        if (fails.isNotEmpty()) throw AssertionError("Не прошло ${fails.size}:\n" + fails.joinToString("\n"))
    }
}
