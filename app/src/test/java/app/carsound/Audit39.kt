package app.carsound

import org.junit.Test
import kotlin.math.*

/**
 * Аудит test39: тональный баланс всех режимов (бас/середина/верх в проводах и в каждом угле отдельно),
 * новый компрессор (кривая, 3 полосы, параллельный, плавность), лимитер (потолок, усиление, мягкое ограничение), динамика каналов.
 * Отчёт — /tmp/audit39.txt
 */
class Audit39 {
    init { Processor.agAllowed = false }
    private val fs = 48000.0
    private val rep = StringBuilder()
    private fun say(s: String) { println(s); rep.append(s).append('\n') }
    private val fails = ArrayList<String>()
    private fun check(ok: Boolean, what: String) { if (!ok) fails.add(what); say((if (ok) "  ✔ " else "  ✘ ") + what) }

    /** Музыкоподобный сигнал: центр (голос, бас) + разные Л и П (инструменты по бокам) + «воздух», спектр — розовый. */
    private fun music(n: Int, seed: Long = 5): Pair<FloatArray, FloatArray> {
        val r = java.util.Random(seed); val l = FloatArray(n); val rr = FloatArray(n)
        fun pink(): () -> Double { var b0 = 0.0; var b1 = 0.0; var b2 = 0.0; return { val w = r.nextGaussian(); b0 = 0.99765 * b0 + w * 0.0990460; b1 = 0.96300 * b1 + w * 0.2965164; b2 = 0.57000 * b2 + w * 1.0526913; (b0 + b1 + b2 + w * 0.1848) * 0.11 } }
        val c = pink(); val a = pink(); val b = pink()
        for (i in 0 until n) { val m = c(); l[i] = (0.25 * (m + 0.45 * a())).toFloat(); rr[i] = (0.25 * (m + 0.45 * b())).toFloat() }
        return l to rr
    }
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
    /** Энергия сигнала в полосе f0..f1, дБ (два звена полосового фильтра, пропуская начало). */
    private fun band(x: FloatArray, f0: Double, f1: Double, skip: Int = 24000): Double {
        val h = Array(2) { Biquad().apply { pass(fs, f0, 0.7071, true) } }; val lo = Array(2) { Biquad().apply { pass(fs, f1, 0.7071, false) } }
        var e = 0.0; var c = 0
        for (i in x.indices) { val y = lo[1].process(lo[0].process(h[1].process(h[0].process(x[i].toDouble())))); if (i >= skip) { e += y * y; c++ } }
        return 10 * log10(max(1e-14, e / max(1, c)))
    }
    private val bands = listOf("бас 40–120" to (40.0 to 120.0), "середина 300–3к" to (300.0 to 3000.0), "верх 5–12к" to (5000.0 to 12000.0))
    private fun base(set: (Params) -> Unit) = Params().apply {
        comp.on = false; lim.on = false; preGain = 0.0; sceneOn = true; bassHz = 100.0; levelComp = true; autoGain = false; smartLoud = false
        corners[0].ms = 1.2; corners[1].ms = 0.0; corners[2].ms = 3.1; corners[3].ms = 2.0; set(this)
    }
    private fun proc(p: Params, quad: Boolean): Processor { Out.quadActive = quad; return Processor(fs).apply { syncComp = true; configure(p, true) } }

    class M(val name: String, val quad: Boolean, val tol: Double, val set: (Params) -> Unit)
    private val modes = listOf(
        M("Как DSP · 2 канала", false, 1.0) { it.matrix4 = false },
        M("4 динамика в 2 проводах", false, 1.0) { it.matrix4 = true; it.matrixKind = "soft"; it.matrixPos = "fixed" },
        M("4 динамика в 2 проводах + Пресет AI", false, 2.0) { it.matrix4 = true; it.matrixKind = "soft"; it.matrixPos = "fixed"; it.ai = true },
        M("Как DSP · 4 канала", true, 1.0) { it.matrix4 = true; it.outCh = 4 },
        M("Как DSP · 4 канала + Пресет AI", true, 99.0) { it.matrix4 = true; it.outCh = 4; it.ai = true },
        M("Матрица для декодера (классика)", false, 99.0) { it.matrix4 = true; it.matrixKind = "classic" },
        M("Наушники", false, 1.5) { it.listen = "hp"; it.hpRoom = 0.0 })

    @Test fun tonalBalance() {
        say("═══ 1. Тональный баланс: сколько баса/середины/верха на выходе против исходной песни (0 дБ = как в песне) ═══")
        val n = 48000 * 4; val (l, r) = music(n)
        val ref = bands.map { (_, f) -> 10 * log10((10.0.pow(band(l, f.first, f.second) / 10) + 10.0.pow(band(r, f.first, f.second) / 10)) / 2) }
        for (m in modes) {
            say("— ${m.name}")
            val p = base(m.set); val o = run(proc(p, m.quad), m.quad, l, r)
            val ch = o.size
            val lv = bands.mapIndexed { bi, (_, f) -> 10 * log10(o.sumOf { 10.0.pow(band(it, f.first, f.second) / 10) } / 2) - ref[bi] - (if (ch == 4 && !p.ai) 3.0 else 0.0) }
            say("    все выходы вместе:  " + bands.indices.joinToString("   ") { bands[it].first + ": " + String.format("%+.1f дБ", lv[it]) })
            val tilt = lv[0] - lv[1]
            if (m.tol < 50) check(abs(tilt) <= m.tol, "бас относительно середины ${String.format("%+.1f", tilt)} дБ (допуск ±${m.tol})")
            else say("    (бас относительно середины ${String.format("%+.1f", tilt)} дБ — справочно)")
            // каждый угол отдельно («Соло»): есть ли в нём бас
            val names = arrayOf("ПЛ", "ПП", "ЗЛ", "ЗП")
            val sb = StringBuilder("    соло, бас/середина: ")
            val rearBass = DoubleArray(2); val frontBass = DoubleArray(2)
            for (k in 0..3) {
                val q = base(m.set); q.solo = k; val so = run(proc(q, m.quad), m.quad, l, r)
                val b = 10 * log10(so.sumOf { 10.0.pow(band(it, 40.0, 120.0) / 10) }) - ref[0]; val md = 10 * log10(so.sumOf { 10.0.pow(band(it, 300.0, 3000.0) / 10) }) - ref[1]
                sb.append(names[k]).append(String.format(" %+.0f/%+.0f  ", b, md)); if (k >= 2) rearBass[k - 2] = b else frontBass[k] = b
            }
            say(sb.toString())
            if (m.name.contains("4 канала") || m.name.contains("в 2 проводах") && !m.name.contains("AI")) check(rearBass.min() > frontBass.max() - 6.5, "задние каналы получают бас (не тише передних больше чем на 6 дБ)")
            if (m.name == "Наушники") check(rearBass.min() > frontBass.max() - 8.0, "виртуальный тыл в наушниках с басом")
        }
        Out.quadActive = false
    }

    private fun sine(n: Int, f: Double, a: Double) = FloatArray(n) { (a * sin(2 * PI * f * it / fs)).toFloat() }
    private fun rmsDb(x: FloatArray, from: Int, to: Int): Double { var e = 0.0; for (i in from until to) e += x[i] * x[i]; return 10 * log10(max(1e-14, e / (to - from))) + 3.01 }
    /** Самый большой скачок между соседними сэмплами сверх того, что даёт сам сигнал. */
    private fun maxJump(x: FloatArray, from: Int, to: Int): Double { var m = 0.0; for (i in from + 2 until to) { val d = abs(x[i] - 2 * x[i - 1] + x[i - 2]).toDouble(); if (d > m) m = d }; return m }

    @Test fun compressor() {
        say("═══ 2. Компрессор ═══")
        val n = 48000 * 2
        // кривая: синус −6 дБ, порог −18, 3:1 → на выходе −18 + 12/3 = −14 дБ
        fun one(set: (Comp) -> Unit, f: Double = 1000.0, a: Double = 0.5): Double {
            val c = Compressor(fs); val cp = Comp(true, -18.0, 3.0, 5.0, 100.0, 0.0, 0.0).apply(set); c.set(cp)
            val b = FloatArray(n * 2); val s = sine(n, f, a); for (i in 0 until n) { b[2 * i] = s[i]; b[2 * i + 1] = s[i] }
            var pos = 0; while (pos < n) { val m = min(256, n - pos); val t = b.copyOfRange(pos * 2, (pos + m) * 2); c.process(t, m); System.arraycopy(t, 0, b, pos * 2, m * 2); pos += m }
            return rmsDb(FloatArray(n) { b[2 * it] }, n / 2, n)
        }
        val a0 = one({}); check(abs(a0 - (-14.0)) < 1.0, "кривая по пикам: −6 дБ на входе → ${String.format("%.1f", a0)} дБ (расчёт −14,0)")
        val a1 = one({ it.rms = true }); check(abs(a1 - (-14.0)) < 0.8, "кривая RMS: ${String.format("%.1f", a1)} дБ (расчёт −14,0)")
        val a2 = one({ it.mix = 0.5 }); val exp2 = 20 * log10(0.5 * 10.0.pow(-6 / 20.0) + 0.5 * 10.0.pow(-14 / 20.0)); check(abs(a2 - exp2) < 0.6, "параллельное 50 %: ${String.format("%.1f", a2)} дБ (расчёт ${String.format("%.1f", exp2)})")
        val a3 = one({ it.auto = true }); check(abs(a3 - (-14.0 + 6.0)) < 0.7, "авто-компенсация: ${String.format("%.1f", a3)} дБ (расчёт −8,0: +6 дБ)")
        val a4 = one({ it.scHp = 150.0 }, 50.0); check(a4 > -7.5, "фильтр детектора 150 Гц: бас 50 Гц проходит без сжатия (${String.format("%.1f", a4)} дБ при −6 на входе)")
        val a5 = one({ it.mb = true }); check(abs(a5 - (-14.0)) < 1.3, "3 полосы, тон 1 кГц: ${String.format("%.1f", a5)} дБ (расчёт −14,0)")
        // 3 полосы: тихий сигнал (ниже порога) проходит ровно на всех частотах — сумма полос не красит звук
        var worst = 0.0
        for (f in listOf(40.0, 80.0, 120.0, 160.0, 220.0, 500.0, 1000.0, 1800.0, 2500.0, 3500.0, 6000.0, 12000.0)) { val v = one({ it.mb = true }, f, 0.02); worst = max(worst, abs(v - 20 * log10(0.02))) }
        check(worst < 0.15, "3 полосы без сжатия: АЧХ ровная, отклонение ${String.format("%.2f", worst)} дБ (40 Гц…12 кГц, включая разделы 160 Гц и 2,5 кГц)")
        // 3 полосы: громкий бас не сжимает верх
        run {
            val c = Compressor(fs); c.set(Comp(true, -24.0, 4.0, 5.0, 100.0, 0.0, 0.0).apply { mb = true })
            val c1 = Compressor(fs); c1.set(Comp(true, -24.0, 4.0, 5.0, 100.0, 0.0, 0.0))
            val lo = sine(n, 60.0, 0.6); val hi = sine(n, 6000.0, 0.02)
            fun go(cc: Compressor): Double { val b = FloatArray(n * 2); for (i in 0 until n) { b[2 * i] = lo[i] + hi[i]; b[2 * i + 1] = b[2 * i] }; var pos = 0; while (pos < n) { val m = min(256, n - pos); val t = b.copyOfRange(pos * 2, (pos + m) * 2); cc.process(t, m); System.arraycopy(t, 0, b, pos * 2, m * 2); pos += m }
                return band(FloatArray(n) { b[2 * it] }, 4000.0, 9000.0, n / 2) }
            val inHi = band(hi, 4000.0, 9000.0, n / 2); val mbv = go(c) - inHi; val sb = go(c1) - inHi
            say("    громкая бочка 60 Гц + тихие тарелки 6 кГц: тарелки в 1 полосе ${String.format("%+.1f", sb)} дБ, в 3 полосах ${String.format("%+.1f", mbv)} дБ")
            check(mbv > -1.0 && sb < -6.0, "3 полосы: бас не давит верх (в одной полосе давит)")
        }
        // плавность: включение/выключение, смена пресетов и режима 3 полос на ходу — без щелчков
        run {
            val p = base { it.matrix4 = false; it.sceneOn = false }; val pr = proc(p, false); val s = sine(n, 200.0, 0.5)
            val ids = CompPresets.music.map { it.id }; val pls = CompPresets.places.map { it.id }
            val o = run(pr, false, s, s, 256) { bi -> if (bi > 20 && bi % 12 == 0) { val k = bi / 12; if (k % 5 == 0) p.comp.on = !p.comp.on else p.comp.preset(ids[k % ids.size], pls[k % pls.size]); pr.configure(p, true) } }
            val ref = maxJump(s, 1000, n); val j = maxJump(o[0], 6000, n)
            say("    переключение пресетов/вкл-выкл каждые 64 мс на тоне 200 Гц: скачок ${String.format("%.5f", j)} (у самого тона ${String.format("%.5f", ref)})")
            check(j < ref * 4 + 0.004, "смена пресетов компрессора без щелчков")
        }
        say("    пресеты: " + CompPresets.music.size + " стилей музыки × " + CompPresets.places.size + " мест = " + CompPresets.music.size * CompPresets.places.size + " сочетаний")
        for (m in CompPresets.music) for (w in CompPresets.places) { val c = Comp(); c.preset(m.id, w.id); if (c.thr > 0 || c.thr < -40 || c.ratio < 1 || c.makeup() > 12 || c.makeup() < 0) fails.add("пресет ${m.id}/${w.id} вне пределов") }
        check(true, "все сочетания пресетов в допустимых пределах (порог −40…0, степень ≥ 1, компенсация 0…12 дБ)")
    }

    @Test fun limiter() {
        say("═══ 3. Лимитер ═══")
        val n = 48000 * 2; val (l, r) = music(n, 9)
        for (q in LimPresets.list) {
            val lm = Lim().apply { apply(q.id) }; val li = Limiter(fs); li.set(lm)
            val b = FloatArray(n * 2); for (i in 0 until n) { b[2 * i] = l[i] * 3.2f; b[2 * i + 1] = r[i] * 3.2f }   // горячая запись: пики выше 0 дБ
            var inE = 0.0; for (v in b) inE += v * v
            var pos = 0; while (pos < n) { val m = min(256, n - pos); val t = b.copyOfRange(pos * 2, (pos + m) * 2); li.process(t, m); System.arraycopy(t, 0, b, pos * 2, m * 2); pos += m }
            var pk = 0f; var e = 0.0; for (v in b) { if (abs(v) > pk) pk = abs(v); e += v * v }
            val pkDb = 20 * log10(pk.toDouble()); val gain = 10 * log10(e / inE)
            say("    ${q.name.padEnd(18)} потолок ${String.format("%+.1f", q.ceil)} · пик на выходе ${String.format("%+.2f", pkDb)} дБ · громкость против входа ${String.format("%+.1f", gain)} дБ")
            check(pkDb <= q.ceil + 0.02, "«${q.name}»: потолок не превышен")
        }
        // мягкое ограничение: на коротком пике громкость рядом с ним не проседает
        run {
            fun dip(soft: Double): Double { val li = Limiter(fs); li.set(Lim(true, -1.0, 80.0, 5.0).apply { this.soft = soft })
                val x = sine(n, 500.0, 0.6); x[30000] = 1.15f; x[30001] = 1.1f
                val b = FloatArray(n * 2); for (i in 0 until n) { b[2 * i] = x[i]; b[2 * i + 1] = x[i] }
                var pos = 0; while (pos < n) { val m = min(256, n - pos); val t = b.copyOfRange(pos * 2, (pos + m) * 2); li.process(t, m); System.arraycopy(t, 0, b, pos * 2, m * 2); pos += m }
                return rmsDb(FloatArray(n) { b[2 * it] }, 30300, 30600) - rmsDb(FloatArray(n) { b[2 * it] }, 20000, 24000) }
            val d0 = dip(0.0); val d1 = dip(1.0)
            say("    короткий пик +1,2 дБ над потолком: громкость рядом проседает на ${String.format("%.2f", -d0)} дБ (жёстко) и ${String.format("%.2f", -d1)} дБ (мягко)")
            // мягкость подаёт на вход чуть больше (Limiter.SOFT_MK × мягкость): громкость до пика выше на столько же — провал считаем без неё
            check(d1 + Limiter.SOFT_MK * 1.0 > d0 - 0.05, "мягкое ограничение не проседает сильнее жёсткого")
        }
        // усиление на входе меняется на ходу без щелчков
        run {
            val p = base { it.matrix4 = false; it.sceneOn = false; it.lim.on = true }; val pr = proc(p, false); val s = sine(n, 200.0, 0.3)
            val ids = LimPresets.list.map { it.id }
            val o = run(pr, false, s, s, 256) { bi -> if (bi > 20 && bi % 15 == 0) { p.lim.apply(ids[(bi / 15) % ids.size]); pr.configure(p, true) } }
            val ref = maxJump(s, 1000, n); val j = maxJump(o[0], 6000, n)
            say("    смена пресетов лимитера каждые 80 мс: скачок ${String.format("%.5f", j)} (у тона ${String.format("%.5f", ref)})")
            check(j < ref * 6 + 0.006, "смена пресетов лимитера без щелчков")
        }
    }

    @Test fun channelDyn() {
        say("═══ 4. Компрессор и лимитер каналов ═══")
        val n = 48000
        for (q in ChanDynPresets.list) {
            val c = Corner(); ChanDynPresets.apply(c, q.id); val d = ChanDyn(fs); d.set(c)
            var pk = 0.0; var e = 0.0
            for (i in 0 until n) { val y = d.process(0.9 * sin(2 * PI * 80 * i / fs)); if (i > n / 2) { pk = max(pk, abs(y)); e += y * y } }
            val pkDb = 20 * log10(max(1e-9, pk))
            say("    ${q.name.padEnd(18)} тон 80 Гц −0,9 дБ → пик ${String.format("%+.1f", pkDb)} дБ, громкость ${String.format("%+.1f", 10 * log10(e / (n / 2)) + 3.01)} дБ")
            if (q.lOn) check(pkDb <= q.ceil + 0.05, "«${q.name}»: потолок канала ${q.ceil} дБ держится")
        }
        // наушники: динамика канала реально уменьшает уровень
        run {
            val (l, r) = music(48000 * 3, 3)
            fun lev(set: (Params) -> Unit): Double { val p = base { it.listen = "hp"; it.hpRoom = 0.0; set(it) }; val o = run(proc(p, false), false, l, r); return 10 * log10(10.0.pow(band(o[0], 40.0, 12000.0, 48000) / 10) + 10.0.pow(band(o[1], 40.0, 12000.0, 48000) / 10)) }
            val a = lev {}; val b = lev { for (c in it.hpCorners) { c.cOn = true; c.cThr = -40.0; c.cRat = 4.0 } }; val c2 = lev { for (c in it.hpCorners) { c.cOn = true; c.cThr = -40.0; c.cRat = 4.0; c.cPost = 6.0 } }
            say("    наушники: без динамики ${String.format("%.1f", a)} дБ, компрессор каналов ${String.format("%.1f", b)} дБ, с компенсацией +6: ${String.format("%.1f", c2)} дБ")
            check(b < a - 2.0 && c2 > b + 4.0, "в наушниках компрессор каналов и его компенсация работают")
        }
    }

    @Test fun channelEq() {
        say("═══ 5. Эквалайзер, фильтры и буст отдельных каналов: +9 дБ на 1 кГц в одном канале → что на выходе ═══")
        val n = 48000 * 3; val (l, r) = music(n, 21); val names = arrayOf("ПЛ", "ПП", "ЗЛ", "ЗП")
        for (m in modes) {
            val hp = m.name == "Наушники"; val sb = StringBuilder("    ${m.name}: ")
            var ok = true
            for (k in 0..3) {
                if (m.name.contains("2 канала") && k >= 2) continue
                fun lev(eq: Boolean, f0: Double, f1: Double): Double { val p = base(m.set); p.solo = k; val c = if (hp) p.hpCorners[k] else p.corners[k]; if (eq) c.eq[5] = 9.0
                    val o = run(proc(p, m.quad), m.quad, l, r); return 10 * log10(o.sumOf { 10.0.pow(band(it, f0, f1, 48000) / 10) }) }
                val d = lev(true, 800.0, 1250.0) - lev(false, 800.0, 1250.0); val side = lev(true, 5000.0, 12000.0) - lev(false, 5000.0, 12000.0)
                sb.append(names[k]).append(String.format(" %+.1f (верх %+.1f)  ", d, side)); if (d < 6.0 || abs(side) > 1.0) ok = false
            }
            say(sb.toString()); check(ok, "${m.name}: EQ каждого канала меняет звук своего канала (+7…9 дБ на 1 кГц, верх не тронут)")
            // без «Соло»: слышно ли в общем звуке
            run { fun lev(eq: Boolean): Double { val p = base(m.set); val c = if (hp) p.hpCorners[0] else p.corners[0]; if (eq) c.eq[5] = 9.0; val o = run(proc(p, m.quad), m.quad, l, r); return 10 * log10(10.0.pow(band(o[0], 800.0, 1250.0, 48000) / 10)) }
                val d = lev(true) - lev(false); say("      в общем звуке (левый выход), EQ ПЛ: ${String.format("%+.1f", d)} дБ"); check(d > 1.5, "${m.name}: EQ ПЛ слышен в общем звуке") }
        }
        // на ходу: музыка уже играет, ползунок EQ канала двигают — звук должен измениться (как в приложении), и вернуться обратно
        for (m in modes) {
            val hp = m.name == "Наушники"; val p = base(m.set); val pr = proc(p, m.quad); if (hp) pr.syncComp = true
            val c = if (hp) p.hpCorners[0] else p.corners[0]
            val o = run(pr, m.quad, l, r, 256) { bi -> if (bi == 188) { c.eq[5] = 9.0; pr.configure(p, true) }; if (bi == 376) { c.eq[5] = 0.0; pr.configure(p, true) } }
            fun seg(a: Int, b: Int) = 10 * log10(band(o[0].copyOfRange(a, b), 800.0, 1250.0, 4000).let { 10.0.pow(it / 10) })
            val d1 = seg(60000, 94000) - seg(10000, 46000); val d2 = seg(106000, 140000) - seg(10000, 46000)
            say("    ${m.name}: EQ ПЛ включили на ходу ${String.format("%+.1f", d1)} дБ, убрали ${String.format("%+.1f", d2)} дБ")
            check(d1 > 1.5 && abs(d2) < 1.2, "${m.name}: EQ канала меняется на ходу")
        }
        // задержки делает магнитола (сцена выключена): обработка каналов всё равно работает
        run { fun lev(eq: Boolean): Double { val p = base { it.matrix4 = false; it.sceneOn = false }; if (eq) p.corners[0].eq[5] = 9.0; val o = run(proc(p, false), false, l, r); return band(o[0], 800.0, 1250.0, 48000) }
            val d = lev(true) - lev(false); check(d > 6.0, "сцена выключена (задержки в магнитоле): EQ канала работает, ${String.format("%+.1f", d)} дБ") }
        Out.quadActive = false
    }

    /** Независимость каналов: что сделано в одном канале, не должно менять другие — во всех режимах. */
    @Test fun channelIndependence() {
        say("═══ 6. Каналы независимы: фильтр/пресет/компрессор/лимитер одного канала не трогают остальные ═══")
        val n = 48000 * 3; val (l, r) = music(n, 33)
        for (m in modes) {
            val hp = m.name == "Наушники"
            fun cs(p: Params) = if (hp) p.hpCorners else p.corners
            // ПЛ — «твитер» (срез низа 3 кГц), ПП — «саб» (срез верха 120 Гц): слева должен остаться только верх, справа — только низ
            val p = base(m.set); cs(p)[0].hp = 3000.0; cs(p)[0].hpSl = 24; cs(p)[1].lp = 120.0; cs(p)[1].lpSl = 24
            if (hp) { p.hpFront = 90.0 }   // левый канал — в левое ухо (иначе модель головы законно даёт часть звука в другое ухо)
            // только передние: тыл в 2 проводах ложится в тот же провод
            for (k in 2..3) cs(p)[k].mute = true
            val o = run(proc(p, m.quad), m.quad, l, r)
            val p0 = base(m.set); if (hp) p0.hpFront = 90.0; for (k in 2..3) cs(p0)[k].mute = true
            val o0 = run(proc(p0, m.quad), m.quad, l, r)
            fun d(ch: Int, f0: Double, f1: Double) = band(o[ch], f0, f1, 48000) - band(o0[ch], f0, f1, 48000)
            val lb = d(0, 40.0, 100.0); val lh = d(0, 5000.0, 12000.0); val rb = d(1, 40.0, 100.0); val rh = d(1, 5000.0, 12000.0)
            say("    ${m.name}: левый выход — бас ${String.format("%+.0f", lb)}, верх ${String.format("%+.0f", lh)} дБ · правый выход — бас ${String.format("%+.0f", rb)}, верх ${String.format("%+.0f", rh)} дБ")
            val tolKeep = if (hp) 4.0 else 1.5
            if (hp) { say("      (наушники — это виртуальные динамики: бас правого «динамика» слышат оба уха, как в комнате; верх разделяется)")
                check(abs(lh) < tolKeep && rh < -15, "Наушники: верх остался только слева (ПЛ=твитер), справа срезан (ПП=саб)") }
            else check(lb < -20 && abs(lh) < tolKeep && rh < -20 && abs(rb) < tolKeep, "${m.name}: ПЛ=твитер режет низ только слева, ПП=саб режет верх только справа")
            // лимитер только на ПЛ (−12 дБ): правый выход не должен стать тише
            val q = base(m.set); if (hp) q.hpFront = 90.0; for (k in 2..3) cs(q)[k].mute = true; cs(q)[0].lOn = true; cs(q)[0].lCeil = -12.0; cs(q)[0].cOn = true; cs(q)[0].cThr = -40.0; cs(q)[0].cRat = 6.0
            val o2 = run(proc(q, m.quad), m.quad, l, r)
            val dl = band(o2[0], 40.0, 12000.0, 48000) - band(o0[0], 40.0, 12000.0, 48000); val dr = band(o2[1], 40.0, 12000.0, 48000) - band(o0[1], 40.0, 12000.0, 48000)
            say("      компрессор+лимитер только на ПЛ: левый ${String.format("%+.1f", dl)} дБ, правый ${String.format("%+.1f", dr)} дБ")
            check(dl < -3.0 && abs(dr) < (if (hp) 2.5 else 0.5), "${m.name}: динамика ПЛ сжимает левый канал и не трогает правый")
        }
        // «4 динамика в 2 проводах»: динамика заднего канала не трогает передний в том же проводе
        run {
            val set: (Params) -> Unit = { it.matrix4 = true; it.matrixKind = "soft"; it.matrixPos = "fixed" }
            fun solo(k: Int, dynOn: Int): Double { val p = base(set); p.solo = k; if (dynOn >= 0) { p.corners[dynOn].cOn = true; p.corners[dynOn].cThr = -40.0; p.corners[dynOn].cRat = 6.0 }; val o = run(proc(p, false), false, l, r); return band(o[0], 40.0, 12000.0, 48000) }
            val f0 = solo(0, -1); val f1 = solo(0, 2); val r0 = solo(2, -1); val r1 = solo(2, 2); val f2 = solo(0, 0)
            say("    4 динамика в 2 проводах: компрессор ЗЛ → ЗЛ ${String.format("%+.1f", r1 - r0)} дБ, ПЛ ${String.format("%+.1f", f1 - f0)} дБ; компрессор ПЛ → ПЛ ${String.format("%+.1f", f2 - f0)} дБ")
            check(r1 - r0 < -3 && abs(f1 - f0) < 0.3 && f2 - f0 < -3, "в одном проводе у передней и задней копии своя динамика")
        }
        Out.quadActive = false
    }

    @Test fun linearPhaseEq() {
        say("═══ 7. Эквалайзер с линейной фазой ═══")
        val curve = DoubleArray(31).also { c -> for (i in 0 until 31) { val f = ISO31[i]; c[i] = 6.0 * exp(-(ln(f / 60.0)).pow(2) / 0.5) - 4.0 * exp(-(ln(f / 3000.0)).pow(2) / 0.3) + 3.0 * exp(-(ln(f / 10000.0)).pow(2) / 0.4) } }
        val g = Eq31.fitGains(fs, curve)
        fun ir(lin: Boolean): FloatArray {
            val p = base { it.matrix4 = false; it.sceneOn = false; it.eqLin = lin }; Out.quadActive = false
            val pr = Processor(fs).apply { syncComp = true; configure(p, true, g) }
            val n = 16384; val x = FloatArray(n); x[100] = 0.5f; return run(pr, false, x, x)[0]
        }
        fun hDb(h: FloatArray, f: Double): Double { var re = 0.0; var im = 0.0; val w = 2 * PI * f / fs; for (i in h.indices) { re += h[i] * cos(w * i); im -= h[i] * sin(w * i) }; return 10 * log10(re * re + im * im) - 20 * log10(0.5) }
        val a = ir(false); val b = ir(true)
        var worst = 0.0; var wf = 0.0; val sb = StringBuilder("    АЧХ обычный → линейная фаза, дБ: ")
        for (f in listOf(31.5, 40.0, 63.0, 100.0, 160.0, 250.0, 500.0, 1000.0, 2000.0, 3150.0, 5000.0, 8000.0, 10000.0, 16000.0)) { val d = hDb(b, f) - hDb(a, f); if (f >= 40 && abs(d) > worst) { worst = abs(d); wf = f }; sb.append("${f.toInt()}: ${String.format("%+.1f", hDb(a, f))}→${String.format("%+.1f", hDb(b, f))}  ") }
        say(sb.toString())
        check(worst < 0.6, "та же кривая, что у обычного EQ: наибольшая разница ${String.format("%.2f", worst)} дБ (на ${wf.toInt()} Гц)")
        // линейная фаза = отклик симметричен вокруг своей середины
        val c = 100 + FirEq.LATENCY; var asym = 0.0; var en = 0.0
        for (k in 1 until 2000) { asym += (b[c + k] - b[c - k]).toDouble().pow(2); en += b[c + k].toDouble().pow(2) + b[c - k].toDouble().pow(2) }
        var pk = 0; for (i in b.indices) if (abs(b[i]) > abs(b[pk])) pk = i
        say("    середина отклика на ${pk - 100} сэмпле (расчёт ${FirEq.LATENCY} = ${String.format("%.0f", FirEq.LATENCY * 1000.0 / fs)} мс); несимметрия ${String.format("%.1f", 10 * log10(max(1e-20, asym / max(1e-20, en))))} дБ")
        check(pk - 100 == FirEq.LATENCY && asym / max(1e-20, en) < 1e-6, "отклик симметричен — фаза линейная, задержка ровно ${FirEq.LATENCY} сэмплов")
        // обычный EQ: задержка разных частот разная (это и есть фазовые сдвиги)
        // кривую двигают на ходу и переключают режим — без щелчков
        run {
            val n = 48000 * 2; val s = sine(n, 200.0, 0.3); val p = base { it.matrix4 = false; it.sceneOn = false; it.eqLin = true }
            val pr = Processor(fs).apply { configure(p, true, g) }   // расчёт фильтра в фоне, как в приложении
            val o = run(pr, false, s, s, 256) { bi -> if (bi > 30 && bi % 20 == 0) { val g2 = g.copyOf(); for (i in 0 until 31) g2[i] += 3.0 * sin(bi * 0.7 + i); pr.configure(p, true, g2) }; if (bi % 20 == 10) Thread.sleep(2) }
            val ref = maxJump(s, 1000, n); val j = maxJump(o[0], 9000, n)
            say("    кривую меняют каждые 107 мс: скачок ${String.format("%.5f", j)} (у тона ${String.format("%.5f", ref)})"); check(j < ref * 5 + 0.004, "смена кривой в режиме линейной фазы без щелчков")
            val p2 = base { it.matrix4 = false; it.sceneOn = false }; val pr2 = Processor(fs).apply { syncComp = true; configure(p2, true, g) }
            val o2 = run(pr2, false, s, s, 256) { bi -> if (bi > 30 && bi % 60 == 0) { p2.eqLin = !p2.eqLin; pr2.configure(p2, true, g) } }
            val j2 = maxJump(o2[0], 9000, n); say("    режим переключают каждые 320 мс: скачок ${String.format("%.5f", j2)}"); check(j2 < ref * 5 + 0.004, "включение/выключение линейной фазы без щелчков")
        }
        // нагрузка
        run { val n = 48000 * 20; val (l, r) = music(48000); val p = base { it.matrix4 = false; it.sceneOn = false; it.eqLin = true }; val pr = Processor(fs).apply { syncComp = true; configure(p, true, g) }
            val bf = FloatArray(512); val t0 = System.nanoTime(); var pos = 0; while (pos < n) { for (k in 0 until 256) { bf[2 * k] = l[(pos + k) % 48000]; bf[2 * k + 1] = r[(pos + k) % 48000] }; pr.process(bf, 256); pos += 256 }
            val ms = (System.nanoTime() - t0) / 1e6; say("    нагрузка: 20 с звука обработаны за ${String.format("%.0f", ms)} мс (${String.format("%.2f", ms / 200)} % одного ядра этого компьютера)") }
    }

    @Test fun truePeak() {
        say("═══ 8. Лимитер: пики между сэмплами (True Peak) ═══")
        val n = 48000
        // тон 12 кГц (fs/4) со сдвигом 45°: сэмплы видят только 0,707 от настоящей амплитуды
        fun go(tp: Boolean, amp: Double): Double { val li = Limiter(fs); li.set(Lim(true, -1.0, 60.0, 5.0).apply { this.tp = tp })
            val b = FloatArray(n * 2); for (i in 0 until n) { val v = (amp * sin(2 * PI * 12000.0 * i / fs + PI / 4)).toFloat(); b[2 * i] = v; b[2 * i + 1] = v }
            var pos = 0; while (pos < n) { val m = min(256, n - pos); val t = b.copyOfRange(pos * 2, (pos + m) * 2); li.process(t, m); System.arraycopy(t, 0, b, pos * 2, m * 2); pos += m }
            // настоящая амплитуда тона = √2 × среднеквадратичное
            var e = 0.0; for (i in n / 2 until n) e += b[2 * i].toDouble().pow(2); return 10 * log10(e / (n / 2)) + 3.01 }
        val off = go(false, 1.2); val on = go(true, 1.2)
        say("    тон 12 кГц с настоящим пиком +1,6 дБ (по сэмплам всего −1,4 дБ), потолок −1 дБ: без контроля выходит ${String.format("%+.2f", off)} дБ, с контролем ${String.format("%+.2f", on)} дБ")
        check(off > 0.5 && on <= -1.0 + 0.35, "лимитер ловит пик между сэмплами (без контроля он проходит выше 0 дБ)")
        val q = go(true, 0.5); check(abs(q - 20 * log10(0.5)) < 0.05, "тихий сигнал контроль не трогает (${String.format("%+.2f", q)} дБ при −6,02 на входе)")
    }

    @Test fun tone4() {
        say("═══ 9. Тембр — 4 широкие полосы ═══")
        val n = 48000 * 3; val (l, r) = music(n, 41)
        fun lev(set: (Params) -> Unit, amp: Float = 1f): DoubleArray { val p = base { it.matrix4 = false; it.sceneOn = false; set(it) }; Out.quadActive = false; val pr = Processor(fs).apply { syncComp = true; configure(p, true, DoubleArray(31)) }
            val a = FloatArray(n) { l[it] * amp }; val b = FloatArray(n) { r[it] * amp }; val o = run(pr, false, a, b)
            return doubleArrayOf(band(o[0], 30.0, 70.0, 48000), band(o[0], 220.0, 400.0, 48000), band(o[0], 2200.0, 4000.0, 48000), band(o[0], 10000.0, 16000.0, 48000)) }
        val z = lev({}); val names = arrayOf("бас", "тело", "голос", "верх")
        for (b in 0..3) { val x = lev({ it.toneOn = true; it.tone[b] = 6.0; it.toneSoft = 0.0 }); val d = DoubleArray(4) { x[it] - z[it] }
            say("    +6 дБ «${names[b]}», жёстко: " + (0..3).joinToString("  ") { names[it] + " " + String.format("%+.1f", d[it]) })
            check(d[b] > 3.5 && (0..3).filter { kotlin.math.abs(it - b) >= 2 }.all { abs(d[it]) < 1.0 }, "ручка «${names[b]}» поднимает свою полосу и не трогает дальние") }
        val quiet = lev({ it.toneOn = true; it.tone[0] = 8.0; it.toneSoft = 1.0; it.toneSoftOn = true }, 0.03f)[0] - lev({}, 0.03f)[0]; val loud = lev({ it.toneOn = true; it.tone[0] = 8.0; it.toneSoft = 1.0; it.toneSoftOn = true }, 2.5f)[0] - lev({}, 2.5f)[0]
        say("    бас +8 дБ, мягкость 100 %: на тихой музыке ${String.format("%+.1f", quiet)} дБ, на громкой ${String.format("%+.1f", loud)} дБ")
        check(quiet > 6.0 && loud < quiet - 2.5, "мягкость: на громких местах добавка меньше, чем на тихих")
        val off = lev({ it.toneOn = false; it.tone[0] = 8.0 }); check((0..3).all { abs(off[it] - z[it]) < 0.05 }, "выключенный тембр звук не меняет")
        run { val s = sine(48000 * 2, 100.0, 0.3); val p = base { it.matrix4 = false; it.sceneOn = false; it.toneOn = true }; val pr = Processor(fs).apply { syncComp = true; configure(p, true, DoubleArray(31)) }
            val o = run(pr, false, s, s, 256) { bi -> if (bi > 20 && bi % 10 == 0) { val g = TonePresets.list[(bi / 10) % TonePresets.list.size].second; for (i in 0..3) p.tone[i] = g[i]; p.toneOn = bi % 70 != 0; pr.configure(p, true, DoubleArray(31)) } }
            val ref = maxJump(s, 1000, s.size); val j = maxJump(o[0], 6000, s.size); say("    пресеты тембра каждые 53 мс: скачок ${String.format("%.5f", j)} (у тона ${String.format("%.5f", ref)})"); check(j < ref * 4 + 0.004, "смена пресетов тембра без щелчков") }
    }

    @Test fun logic() {
        say("═══ 10. Формулы и логика без звука ═══")
        // способы 4 каналов: в каждом все 4 угла попадают в выход, число каналов сходится с маской
        for (w in Out.ways) { val need = Integer.bitCount(w.mask); check(w.map.size == need && (0..3).all { it in w.map }, "способ «${w.name}»: каналов ${w.map.size} (в маске $need), все 4 угла на месте") }
        // пресеты мастера: применили — он же и определяется как выбранный
        for (q in MasterPresets.list) { val p = Params(); MasterPresets.apply(p, q.id); check(MasterPresets.match(p) == q.id, "пресет мастера «${q.name}» ставится и узнаётся") }
        run { val p = Params(); MasterPresets.apply(p, "drive"); p.tone[0] += 1.0; check(MasterPresets.match(p) == "", "после ручной правки пресет мастера больше не подсвечен") }
        // задержки по месту слушателя: ближний динамик задерживается сильнее всех, дальний — 0; 1 мс = 34,3 см
        run { val p = Params(); p.delaySrc = "head"; p.outCh = 4; p.head[0] = p.spk[0][0] * 0.9; p.head[1] = p.spk[0][1]; p.head[2] = p.spk[0][2] + 0.1; p.headDelays()
            val d = DoubleArray(4) { p.corners[it].ms }; say("    слушатель у переднего левого: задержки ПЛ ${String.format("%.2f", d[0])}, ПП ${String.format("%.2f", d[1])}, ЗЛ ${String.format("%.2f", d[2])}, ЗП ${String.format("%.2f", d[3])} мс")
            check(d[0] == d.max() && d.min() < 0.01, "ближний динамик задержан больше всех, самый дальний — без задержки")
            fun dist(k: Int) = sqrt((p.spk[k][0] - p.head[0]).pow(2) + (p.spk[k][1] - p.head[1]).pow(2) + (p.spk[k][2] - p.head[2]).pow(2))
            val far = (0..3).maxByOrNull { dist(it) }!!; val exp = (dist(far) - dist(0)) / p.sound() * 1000
            check(abs(d[0] - exp) < 0.03, "задержка = разница расстояний / скорость звука: ${String.format("%.2f", d[0])} мс при расчёте ${String.format("%.2f", exp)} мс") }
        // Precise Volume из текста GraphicEQ
        run { val p = Params(); val n = p.pvFromText("GraphicEQ: 20 -8.0; 100 -1,5; 1000 0; 5000 2.5; 10000 -3; 20000 0"); check(n == 6 && abs(p.sitePv[ISO31.indexOfFirst { it == 1000.0 }]) < 0.01 && abs(p.sitePv[0] + 8.0) < 0.01, "текст GraphicEQ читается ($n точек, запятая как десятичный знак — тоже)")
            check(p.pvFromText("привет") == 0, "мусор вместо GraphicEQ не принимается") }
        // авто-компенсация компрессора: половина того, что он снимает на 0 дБ
        run { val c = Comp(true, -20.0, 4.0).apply { auto = true }; check(abs(c.makeup() - 7.5) < 0.01, "авто-компенсация: порог −20, степень 4 → +${c.makeup()} дБ (расчёт +7,5)") }
    }

    @Test fun zReport() { }
    @org.junit.After fun done() {
        java.io.File("/tmp/audit39_" + System.nanoTime() + ".txt").writeText(rep.toString())
        if (fails.isNotEmpty()) throw AssertionError("Не прошло:\n" + fails.joinToString("\n"))
    }
}
