package app.carsound

import org.junit.Test
import kotlin.math.*

/**
 * Виртуальная машина: магнитола получает от приложения 2 провода (Л/П) или 4 канала и раздаёт их на 4 динамика.
 * У каждого динамика — «микрофон»: меряем, что реально из него звучит.
 *  - Обычная магнитола без DSP: фейдер по центру — ПЛ и ЗЛ получают ОДИН И ТОТ ЖЕ левый провод.
 *  - Пассивный сурраунд (Hafler): перед — Л и П, тыл — разность Л−П (так подключали тыл в старых машинах / режим «Surround» части магнитол).
 *  - 4 настоящих выхода (DSP · 4 канала): каждый динамик — свой канал приложения.
 */
class VirtualCar {
    init { Processor.agAllowed = false }
    private val fs = 48000.0
    private val rep = StringBuilder()
    private fun say(s: String) { println(s); rep.append(s).append('\n') }
    private val fails = ArrayList<String>()
    private fun check(ok: Boolean, what: String) { if (!ok) fails.add(what); say((if (ok) "  ✔ " else "  ✘ ") + what) }

    enum class Hu(val title: String) { PLAIN("магнитола без DSP"), HAFLER("пассивный сурраунд Л−П"), QUAD("4 выхода") }
    /** Провода приложения → 4 динамика (ПЛ ПП ЗЛ ЗП). */
    private fun speakers(hu: Hu, o: Array<FloatArray>): Array<FloatArray> = when (hu) {
        Hu.QUAD -> o
        Hu.PLAIN -> arrayOf(o[0], o[1], o[0], o[1])
        Hu.HAFLER -> { val d = FloatArray(o[0].size) { ((o[0][it] - o[1][it]) * 0.7071).toFloat() }; arrayOf(o[0], o[1], d, FloatArray(d.size) { -d[it] }) }
    }
    class M(val name: String, val quad: Boolean, val set: (Params) -> Unit)
    private val modes = listOf(
        M("Как DSP · 2", false) { it.matrix4 = false },
        M("Как DSP · 4", true) { it.matrix4 = false; it.outCh = 4 },
        M("Матрица мягкая", false) { it.matrix4 = true; it.matrixKind = "soft" },
        M("Матрица классика", false) { it.matrix4 = true; it.matrixKind = "classic" }
    )
    private fun base(m: M) = Params().apply { comp.on = false; lim.on = false; preGain = 0.0; sceneOn = true; bassHz = 0.0; levelComp = false; m.set(this) }
    private fun run(p: Params, quad: Boolean, l: FloatArray, r: FloatArray, test: Int = -1): Array<FloatArray> {
        Out.quadActive = quad
        val pr = Processor(fs); pr.configure(p, false); if (test >= 0) { pr.allowTest = true; pr.testCorner = test }
        val n = l.size; val ch = if (quad) 4 else 2; val out = Array(ch) { FloatArray(n) }; val blk = 512; val b = FloatArray(blk * 2); val q = FloatArray(blk * 4); var pos = 0
        while (pos < n) { val m = min(blk, n - pos); for (k in 0 until m) { b[2 * k] = l[pos + k]; b[2 * k + 1] = r[pos + k] }
            if (quad) { pr.process(b, m, q); for (k in 0 until m) for (c in 0..3) out[c][pos + k] = q[4 * k + c] } else { pr.process(b, m); for (k in 0 until m) { out[0][pos + k] = b[2 * k]; out[1][pos + k] = b[2 * k + 1] } }
            pos += m }
        Out.quadActive = false
        return out
    }
    private fun fftIn(re: DoubleArray, im: DoubleArray) {
        val n = re.size; var j = 0
        for (i in 1 until n) { var bit = n shr 1; while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }; j = j xor bit; if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t } }
        var len = 2
        while (len <= n) { val a = -2 * PI / len; val wr = cos(a); val wi = sin(a); var i = 0
            while (i < n) { var cr = 1.0; var ci = 0.0
                for (k in 0 until len / 2) { val ur = re[i + k]; val ui = im[i + k]; val vr = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci; val vi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k] = ur + vr; im[i + k] = ui + vi; re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi; val t = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = t }
                i += len }
            len = len shl 1 }
    }
    private fun pw(x: FloatArray, from: Int = x.size / 3) = (from until x.size).sumOf { x[it].toDouble().pow(2) } / (x.size - from)
    private fun db(x: Double) = 10 * log10(max(1e-20, x))
    private fun tone(x: FloatArray, f: Double, from: Int = x.size / 3): Double { var re = 0.0; var im = 0.0; val w = 2 * PI * f / fs; for (i in from until x.size) { re += x[i] * cos(w * i); im += x[i] * sin(w * i) }; return (re * re + im * im) / (x.size - from).toDouble().pow(2) }
    private val names = arrayOf("ПЛ", "ПП", "ЗЛ", "ЗП")
    private fun row(v: DoubleArray): String { val mx = v.max(); return (0..3).joinToString("  ") { "${names[it]} " + (if (v[it] <= mx - 60) "  —  " else String.format("%+5.1f", db(v[it]) - db(mx))) } }

    @Test fun car() {
        val n = 48000 * 2
        say("=== Виртуальная машина: тест «играет только ПЛ» (шум из угла ПЛ), дБ к самому громкому динамику ===")
        for (m in modes) for (hu in Hu.values()) {
            if (m.quad != (hu == Hu.QUAD)) continue
            val o = run(base(m), m.quad, FloatArray(n), FloatArray(n), test = 0)
            val sp = speakers(hu, o); val v = DoubleArray(4) { pw(sp[it]) }
            say("${m.name} → ${hu.title}: ${row(v)}")
            if (hu == Hu.QUAD) check(v[1] < v[0] * 1e-6 && v[2] < v[0] * 1e-6 && v[3] < v[0] * 1e-6, "4 выхода: звучит ТОЛЬКО ПЛ")
            if (hu == Hu.PLAIN) say("   → по 2 проводам ПЛ и ЗЛ — один и тот же провод: отделить перёд от тыла сигналом нельзя (только фейдером магнитолы)")
        }
        say("\n=== Музыка только в ПЛ (остальные каналы выключены в приложении) ===")
        val nl = java.util.Random(3).let { r -> FloatArray(n) { (r.nextGaussian() * 0.1).toFloat() } }; val nr = java.util.Random(4).let { r -> FloatArray(n) { (r.nextGaussian() * 0.1).toFloat() } }
        for (m in modes) for (hu in Hu.values()) {
            if (m.quad != (hu == Hu.QUAD)) continue
            val p = base(m); for (k in 1..3) p.corners[k].mute = true
            val sp = speakers(hu, run(p, m.quad, nl, nr)); val v = DoubleArray(4) { pw(sp[it]) }
            say("${m.name} → ${hu.title}: ${row(v)}")
        }

        say("\n=== Пресет AI: песня из 4 «инструментов» — где каждый звучит (4 выхода, задержки 0) ===")
        // гитара жёстко слева (440 Гц + гармоники), вокал по центру (1,2 кГц), бас по центру (60 Гц), «зал/реверб» — несогласованный шум 2–6 кГц с обеих сторон
        val N2 = 48000 * 4; val rg = java.util.Random(9); var a1 = 0.0; var a2 = 0.0; var b1 = 0.0; var b2 = 0.0
        val amL = FloatArray(N2); val amR = FloatArray(N2)
        // полоса ~2–6 кГц: ФНЧ 6 кГц минус ФНЧ 2 кГц (однополюсные)
        val k6 = exp(-2 * PI * 6000 / fs); val k2 = exp(-2 * PI * 2000 / fs)
        for (i in 0 until N2) { val w1 = rg.nextGaussian(); val w2 = rg.nextGaussian(); a1 = k6 * a1 + (1 - k6) * w1; a2 = k6 * a2 + (1 - k6) * w2; b1 = k2 * b1 + (1 - k2) * a1; b2 = k2 * b2 + (1 - k2) * a2; amL[i] = ((a1 - b1) * 0.15).toFloat(); amR[i] = ((a2 - b2) * 0.15).toFloat() }
        val gtr = FloatArray(N2) { (0.12 * (sin(2 * PI * 440 * it / fs) + 0.5 * sin(2 * PI * 880 * it / fs))).toFloat() }
        val voc = FloatArray(N2) { (0.1 * sin(2 * PI * 1200 * it / fs)).toFloat() }; val bas = FloatArray(N2) { (0.15 * sin(2 * PI * 60 * it / fs)).toFloat() }
        val L = FloatArray(N2) { gtr[it] + voc[it] + bas[it] + amL[it] }; val R = FloatArray(N2) { voc[it] + bas[it] + amR[it] }
        val pAi = base(modes[1]).apply { ai = true; aiDepth = 0.6 }
        val o = run(pAi, true, L, R)
        fun ambPw(x: FloatArray): Double { // мощность «зала» = всё минус тоны (вычитаем тоны по их амплитуде)
            var t = pw(x); for (f in listOf(60.0, 440.0, 880.0, 1200.0)) t -= 2 * tone(x, f); return max(t, 1e-20) }
        val g = DoubleArray(4) { tone(o[it], 440.0) }; val v = DoubleArray(4) { tone(o[it], 1200.0) }; val bb = DoubleArray(4) { tone(o[it], 60.0) }; val am = DoubleArray(4) { ambPw(o[it]) }
        say("Гитара (слева):  ${row(g)}"); say("Вокал (центр):   ${row(v)}"); say("Бас (центр):     ${row(bb)}"); say("Зал/реверб:      ${row(am)}")
        check(db(g[0]) - db(max(g[1], 1e-20)) > 30 && db(g[0]) - db(g[2]) > 6, "гитара осталась слева спереди")
        check(abs(db(v[0]) - db(v[1])) < 0.5 && db(v[0]) - db(v[2]) > 10, "вокал по центру спереди, в тыл почти не уходит")
        check(abs(db(bb[0]) - db(bb[2])) < 1.0 && abs(db(bb[0]) - db(bb[1])) < 0.5, "бас поровну во всех 4 динамиках (задние овалы/саб не без низа)")
        check(am[2] > am[0] * 0.5 && am[3] > am[1] * 0.5, "зал/реверб уходит в тыл (тыл ${String.format("%+.1f", db(am[2]) - db(am[0]))} дБ к переду)")
        // сохранение: сумма мощности 4 сторон = мощность песни
        val pin = pw(L) + pw(R); val pout = (0..3).sumOf { pw(o[it]) }
        check(abs(db(pout) - db(pin)) < 0.5, "громкость песни сохранена (${String.format("%+.2f", db(pout) - db(pin))} дБ)")

        say("\n=== Пресет AI: гитара ходит по кругу Л→П→Л (2 с), доля ПЛ по ходу ===")
        val N3 = 48000 * 4; val rot = DoubleArray(N3) { 0.5 + 0.5 * cos(2 * PI * it / (fs * 2)) }   // 1 — слева, 0 — справа
        val gL = FloatArray(N3) { (0.15 * sin(2 * PI * 700 * it / fs) * sqrt(rot[it])).toFloat() }; val gR = FloatArray(N3) { (0.15 * sin(2 * PI * 700 * it / fs) * sqrt(1 - rot[it])).toFloat() }
        val o3 = run(base(modes[1]).apply { ai = true }, true, gL, gR)
        var worst = 0.0; val sb = StringBuilder()
        for (t in 0 until 8) { val a = 48000 + t * 6000; val b = a + 2400; var fl = 0.0; var fr = 0.0; for (i in a until b) { fl += o3[0][i].toDouble().pow(2); fr += o3[1][i].toDouble().pow(2) }
            val got = fl / (fl + fr); val want = rot[(a + b) / 2 - Upmix.LATENCY]; worst = max(worst, abs(got - want)); sb.append(String.format("%.2f/%.2f ", got, want)) }
        say("  ПЛ доля (есть/песня): $sb")
        check(worst < 0.08, "движение гитары повторяется (ошибка ${String.format("%.3f", worst)})")

        say("\n=== Пресет AI: «хрип» — дрожание громкости на ровном звуке (аккорд + зал), 4 выхода и 2 провода ===")
        run {
            val n4 = 48000 * 4; val rz = java.util.Random(5); var z1 = 0.0; var z2 = 0.0
            val L4 = FloatArray(n4); val R4 = FloatArray(n4)
            for (i in 0 until n4) { z1 = 0.5 * z1 + rz.nextGaussian() * 0.012; z2 = 0.5 * z2 + rz.nextGaussian() * 0.012
                val ch = 0.08 * (sin(2 * PI * 330 * i / fs) + sin(2 * PI * 415 * i / fs) + sin(2 * PI * 494 * i / fs)); L4[i] = (ch * 1.2 + z1).toFloat(); R4[i] = (ch * 0.8 + z2).toFloat() }
            for ((nm, quad) in listOf("4 выхода" to true, "2 провода (матрица)" to false)) {
                val p = if (quad) base(modes[1]) else base(modes[2]); p.ai = true; p.aiDepth = 1.0
                val oo = run(p, quad, L4, R4)
                // огибающая тона 415 Гц в ПЛ/Л: окна по 20 мс, разброс в дБ — чем больше, тем сильнее «дрожит»
                fun jit(x: FloatArray): Double { val env = ArrayList<Double>(); var a = 48000 * 2; while (a + 960 < n4) { var re = 0.0; var im = 0.0; for (i in a until a + 960) { re += x[i] * cos(2 * PI * 415 * i / fs); im += x[i] * sin(2 * PI * 415 * i / fs) }; env.add(10 * log10(re * re + im * im)); a += 480 }; return env.max() - env.min() }
                val ref = max(jit(L4), jit(R4)); val worst = max(jit(oo[0]), jit(oo[1]))
                check(worst < ref + 1.0, "AI, $nm: громкость ровного аккорда дрожит на ${String.format("%.2f", worst)} дБ (в самой песне ${String.format("%.2f", ref)} дБ)")
            }
        }

        say("\n=== Пресет AI: насколько «дёргается» решение перед/тыл на ровной музыке (причина хрипа) ===")
        run {
            val u = Upmix(fs); u.depth = 0.6; val rz = java.util.Random(8); val o4 = FloatArray(4)
            val hist = ArrayList<DoubleArray>()
            for (i in 0 until 48000 * 4) { val c = rz.nextGaussian() * 0.05; u.process((c + 0.7 * rz.nextGaussian() * 0.05).toFloat(), (c + 0.7 * rz.nextGaussian() * 0.05).toFloat(), o4)
                if (i > 48000 && i % Upmix.HOP == 0) hist.add(u.share.copyOf()) }
            var jit = 0.0; var mean = 0.0; var cnt = 0
            for (k in 20 until 400) { val v = hist.map { it[k] }; val m = v.average(); mean += m; jit += sqrt(v.sumOf { (it - m) * (it - m) } / v.size); cnt++ }
            jit /= cnt; mean /= cnt
            say("  средняя доля в тыл ${String.format("%.2f", mean)}, дрожание ±${String.format("%.3f", jit)}")
            check(jit < 0.03, "решение держится ровно (дрожание ±${String.format("%.3f", jit)}, нужно < 0,03)")
        }

        say("\n=== Наушники: виртуальный ПЛ (шум из угла ПЛ) — что слышит каждое ухо ===")
        run {
            val p = Params().apply { comp.on = false; lim.on = false; preGain = 0.0; listen = "hp"; hpRoom = 0.0 }
            for ((i, nm) in listOf(0 to "ПЛ", 1 to "ПП", 2 to "ЗЛ", 3 to "ЗП")) {
                val o = run(p, false, FloatArray(96000), FloatArray(96000), test = i)
                // разница по времени: где максимум взаимной корреляции ушей; разница по громкости на верхах (выше 3 кГц)
                var best = 0; var bv = -1e9
                for (lag in -40..40) { var s = 0.0; for (k in 20000 until 90000) s += o[0][k] * o[1][k + lag]; if (s > bv) { bv = s; best = lag } }
                fun hi(x: FloatArray): Double { var y = 0.0; var e = 0.0; val c = exp(-2 * PI * 3000 / fs); var lp = 0.0; for (k in 20000 until 90000) { lp = c * lp + (1 - c) * x[k]; y = x[k] - lp; e += y * y }; return e }
                val ild = 10 * log10(hi(o[0]) / hi(o[1]))
                say("  $nm: правое ухо позже на ${best} сэмпл. (${String.format("%.2f", best / 48.0)} мс), левое громче на верхах на ${String.format("%.1f", ild)} дБ")
                if (i % 2 == 0) check(best in 8..34 && ild > 4, "$nm слышен слева: время и тень головы")
                else check(best in -34..-8 && ild < -4, "$nm слышен справа: время и тень головы")
            }
            say("\n=== Наушники, музыка (частотная схема): тембр, гребёнка, сторона, громкость ===")
            val n = 48000 * 4; val rz = java.util.Random(21)
            var b0 = 0.0; var b1 = 0.0; var b2 = 0.0
            val pink = FloatArray(n) { val w = rz.nextGaussian() * 0.05; b0 = 0.99765 * b0 + w * 0.0990460; b1 = 0.96300 * b1 + w * 0.2965164; b2 = 0.57000 * b2 + w * 1.0526913; (b0 + b1 + b2 + w * 0.1848).toFloat() }
            fun bands(x: FloatArray): DoubleArray { // мощность в полосах 1/3 октавы 100 Гц…12 кГц (через БПФ кусками)
                val fsz = 8192; val acc = DoubleArray(fsz / 2); var cnt = 0; var st = 48000
                while (st + fsz < n) { val re = DoubleArray(fsz) { x[st + it] * (0.5 - 0.5 * cos(2 * PI * it / fsz)) }; val im = DoubleArray(fsz)
                    // простое БПФ через ДПФ по полосам дорого — берём БПФ из AuditDsp-подобной реализации
                    fftIn(re, im); for (k in 0 until fsz / 2) acc[k] += re[k] * re[k] + im[k] * im[k]; cnt++; st += fsz }
                val out = ArrayList<Double>(); var f = 100.0
                while (f < 12000) { val a0 = (f / 1.12 / fs * fsz).toInt(); val a1 = (f * 1.12 / fs * fsz).toInt(); var e = 0.0; for (k in a0..a1) e += acc[k]; out.add(10 * log10(e / cnt)); f *= 1.26 }
                return out.toDoubleArray()
            }
            val ph = Params().apply { comp.on = false; lim.on = false; preGain = 0.0; listen = "hp"; hpRoom = 0.0; aiDepth = 0.5 }
            val oc = run(ph, false, pink, pink.copyOf())
            val bi = bands(pink); val bl = bands(oc[0]); val br = bands(oc[1])
            val dl = DoubleArray(bi.size) { bl[it] - bi[it] }; val dr = DoubleArray(bi.size) { br[it] - bi[it] }
            val rip = max(dl.max() - dl.min(), dr.max() - dr.min())
            say("  голос по центру: тембр в ушах неровный на ${String.format("%.2f", rip)} дБ (100 Гц–12 кГц), Л−П ${String.format("%.2f", abs(dl.average() - dr.average()))} дБ")
            check(rip < 1.5, "голос по центру без гребёнки и окраски")
            val zl = FloatArray(n)
            val oh = run(ph, false, pink, zl)
            var best2 = 0; var bv2 = -1e9
            for (lag in -40..40) { var s2 = 0.0; for (k in 48000 until 150000) s2 += oh[0][k] * oh[1][k + lag]; if (s2 > bv2) { bv2 = s2; best2 = lag } }
            val bl2 = bands(oh[0]); val br2 = bands(oh[1]); val hiD = (bl2.size - 6 until bl2.size).map { bl2[it] - br2[it] }.average()
            say("  гитара слева: правое ухо позже на $best2 сэмпл., левое громче на верхах на ${String.format("%.1f", hiD)} дБ")
            check(best2 in 8..20 && hiD > 4, "звук слева в миксе — слева в наушниках")
            val pin = (48000 until n).sumOf { pink[it].toDouble().pow(2) } * 2; val pout = (48000 until n).sumOf { oc[0][it].toDouble().pow(2) + oc[1][it].toDouble().pow(2) }
            check(abs(10 * log10(pout / pin)) < 1.5, "громкость как у песни (${String.format("%+.2f", 10 * log10(pout / pin))} дБ)")
            val t0 = System.nanoTime(); run(ph, false, FloatArray(480000), FloatArray(480000)); val sec = (System.nanoTime() - t0) / 1e9
            say("  нагрузка наушников: 10 с звука за ${String.format("%.3f", sec)} с (${String.format("%.1f", sec * 10)} % на ПК)")
            check(sec < 1.0, "наушники успевают с запасом")
        }

        say("\n=== Пресет AI: задержка анализа и стыковка с задержками сцены ===")
        val imp = FloatArray(8000).also { it[1000] = 0.5f }
        val oi = run(base(modes[1]).apply { ai = true; corners[0].ms = 1.0 }, true, imp, imp.copyOf())
        val pk = oi[0].indices.maxBy { abs(oi[0][it]) } - 1000
        check(pk == Upmix.LATENCY + 48, "ПЛ: анализ ${Upmix.LATENCY} + задержка 48 сэмплов = $pk")
        val t0 = System.nanoTime(); run(pAi, true, FloatArray(480000), FloatArray(480000)); val sec = (System.nanoTime() - t0) / 1e9
        say("  нагрузка AI + 4 канала: 10 с звука за ${String.format("%.3f", sec)} с (${String.format("%.1f", sec * 10)} % на ПК)")
        check(sec < 1.0, "AI успевает с запасом")

        java.io.File("/tmp/virtual_car.txt").writeText(rep.toString())
        if (fails.isNotEmpty()) throw AssertionError("Не прошло:\n" + fails.joinToString("\n"))
    }
}
