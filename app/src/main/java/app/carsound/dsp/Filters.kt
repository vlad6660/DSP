package app.carsound

import kotlin.math.*

// Базовые фильтры: биквад, 31-полосный EQ, задержка, фазовращатель, цепочка канала.

/** Бикуад (RBJ). Состояние на канал — отдельно. */
class Biquad {
    var b0 = 1.0; var b1 = 0.0; var b2 = 0.0; var a1 = 0.0; var a2 = 0.0
    private var z1 = 0.0; private var z2 = 0.0
    // входы расчёта — в разумных пределах: крайние значения из настроек (подъём ±1000 дБ, добротность 0, частота 0 или выше Найквиста)
    // давали NaN/∞ в коэффициентах, и фильтр навсегда глушил звук
    private fun fq(fs: Double, f: Double) = if (f.isFinite()) f.coerceIn(1.0, fs * 0.45) else 1000.0
    private fun gdb(db: Double) = if (db.isFinite()) db.coerceIn(-60.0, 40.0) else 0.0
    private fun qq(q: Double) = if (q.isFinite()) q.coerceIn(0.05, 40.0) else 0.707
    fun peaking(fs: Double, f0: Double, q0: Double, db0: Double) { val f = fq(fs, f0); val q = qq(q0); val db = gdb(db0)
        val A = 10.0.pow(db / 40.0); val w = 2 * PI * min(f, fs * 0.45) / fs; val al = sin(w) / (2 * q); val c = cos(w)
        val a0 = 1 + al / A
        b0 = (1 + al * A) / a0; b1 = -2 * c / a0; b2 = (1 - al * A) / a0; a1 = -2 * c / a0; a2 = (1 - al / A) / a0
    }
    fun pass(fs: Double, f0: Double, q0: Double, high: Boolean) { val f = fq(fs, f0); val q = qq(q0)
        val w = 2 * PI * min(f, fs * 0.45) / fs; val al = sin(w) / (2 * q); val c = cos(w); val a0 = 1 + al
        if (high) { b0 = (1 + c) / 2 / a0; b1 = -(1 + c) / a0; b2 = b0 } else { b0 = (1 - c) / 2 / a0; b1 = (1 - c) / a0; b2 = b0 }
        a1 = -2 * c / a0; a2 = (1 - al) / a0
    }
    /** Низкая полка (RBJ, S = 1): +дБ ниже f — «буст баса». */
    fun lowShelf(fs: Double, f0: Double, db0: Double) { val f = fq(fs, f0); val db = gdb(db0)
        val A = 10.0.pow(db / 40.0); val w = 2 * PI * min(f, fs * 0.45) / fs; val c = cos(w); val al = sin(w) / 2 * sqrt(2.0); val sa = 2 * sqrt(A) * al
        val a0 = (A + 1) + (A - 1) * c + sa
        b0 = A * ((A + 1) - (A - 1) * c + sa) / a0; b1 = 2 * A * ((A - 1) - (A + 1) * c) / a0; b2 = A * ((A + 1) - (A - 1) * c - sa) / a0
        a1 = -2 * ((A - 1) + (A + 1) * c) / a0; a2 = ((A + 1) + (A - 1) * c - sa) / a0
    }
    /** Высокая полка (RBJ, S = 1): +дБ выше f. */
    fun highShelf(fs: Double, f0: Double, db0: Double) { val f = fq(fs, f0); val db = gdb(db0)
        val A = 10.0.pow(db / 40.0); val w = 2 * PI * min(f, fs * 0.45) / fs; val c = cos(w); val al = sin(w) / 2 * sqrt(2.0); val sa = 2 * sqrt(A) * al
        val a0 = (A + 1) - (A - 1) * c + sa
        b0 = A * ((A + 1) + (A - 1) * c + sa) / a0; b1 = -2 * A * ((A - 1) + (A + 1) * c) / a0; b2 = A * ((A + 1) + (A - 1) * c - sa) / a0
        a1 = 2 * ((A - 1) - (A + 1) * c) / a0; a2 = ((A + 1) - (A - 1) * c - sa) / a0
    }
    fun process(x: Double): Double { val y = b0 * x + z1; z1 = b1 * x - a1 * y + z2; z2 = b2 * x - a2 * y; return y }
    fun reset() { z1 = 0.0; z2 = 0.0 }
    fun copyFrom(o: Biquad) { b0 = o.b0; b1 = o.b1; b2 = o.b2; a1 = o.a1; a2 = o.a2; z1 = o.z1; z2 = o.z2 }
    fun coefFrom(o: Biquad) { b0 = o.b0; b1 = o.b1; b2 = o.b2; a1 = o.a1; a2 = o.a2 }
    fun sameCoef(o: Biquad) = b0 == o.b0 && b1 == o.b1 && b2 == o.b2 && a1 == o.a1 && a2 == o.a2
    /** |H| в дБ на частоте f. */
    /** |H|² по готовым cos/sin частоты (быстро: без тригонометрии внутри) — для расчёта фильтра линейной фазы. */
    fun mag2(c1: Double, s1: Double, c2: Double, s2: Double): Double {
        val nr = b0 + b1 * c1 + b2 * c2; val ni = -(b1 * s1 + b2 * s2); val dr = 1 + a1 * c1 + a2 * c2; val di = -(a1 * s1 + a2 * s2)
        return (nr * nr + ni * ni) / (dr * dr + di * di).coerceAtLeast(1e-30)
    }
    fun magDb(fs: Double, f: Double): Double {
        val w = 2 * PI * f / fs; val c1 = cos(w); val s1 = sin(w); val c2 = cos(2 * w); val s2 = sin(2 * w)
        val nr = b0 + b1 * c1 + b2 * c2; val ni = -(b1 * s1 + b2 * s2)
        val dr = 1 + a1 * c1 + a2 * c2; val di = -(a1 * s1 + a2 * s2)
        return 10 * log10((nr * nr + ni * ni) / max(1e-18, dr * dr + di * di))
    }
}

/** 31 полоса: колокола 1/3 октавы, усиления подогнаны так, чтобы сумма совпала с целевой кривой (как «32 полосы» на сайте). */
class Eq31(private val fs: Double) {
    private val L = Array(31) { Biquad() }
    private val R = Array(31) { Biquad() }
    var active = BooleanArray(31)
    // ползунки EQ не на 31 полосу (10…30, 32): свои колокола ровно на частотах ползунков (усиления — после 31 ISO в том же массиве)
    private val uL = Array(UMAX) { Biquad() }; private val uR = Array(UMAX) { Biquad() }; private val uOn = BooleanArray(UMAX); private var uN = 0
    /** Только коэффициенты (дёшево, без сброса состояния) — подгонка считается заранее, вне звукового потока. */
    fun setGains(g: DoubleArray) {
        for (i in 0 until 31) {
            val on = abs(g[i]) > 0.01 && ISO31[i] < fs * 0.45
            if (on && !active[i]) { L[i].reset(); R[i].reset() }
            L[i].peaking(fs, ISO31[i], 4.32, g[i]); R[i].peaking(fs, ISO31[i], 4.32, g[i]); active[i] = on
        }
        val k = (g.size - 31).coerceIn(0, UMAX); val fc = if (k >= 2) Params.freqsN(k) else null; val q = uQ(k)
        for (i in 0 until UMAX) { val on = fc != null && i < k && abs(g[31 + i]) > 0.01 && fc[i] < fs * 0.45
            if (on && !uOn[i]) { uL[i].reset(); uR[i].reset() }
            if (on) { uL[i].peaking(fs, fc!![i], q, g[31 + i]); uR[i].peaking(fs, fc[i], q, g[31 + i]) }; uOn[i] = on }
        uN = if (fc != null) k else 0
    }
    fun set(target: DoubleArray, rightDiff: DoubleArray? = null) = setGains(fitGains(fs, target))
    companion object {
        const val UMAX = 32
        /** Добротность колокола ползунка: ширина полосы — ровно шаг между ползунками (у 31 полосы это 1/3 октавы → 4,32). */
        fun uQ(k: Int): Double { if (k < 2) return 4.32; val r = 2.0.pow(kotlin.math.ln(1000.0) / kotlin.math.ln(2.0) / (k - 1)); return sqrt(r) / (r - 1) }
        /** Колокола ползунков (не 31 полоса): подгонка так, чтобы на частоте каждого ползунка было ровно его значение. */
        fun fitUser(fs: Double, u: DoubleArray): DoubleArray {
            val k = u.size; val fc = Params.freqsN(k); val q = uQ(k); val bank = Array(k) { Biquad() }; val g = u.copyOf()
            // синусы частот ползунков — один раз (подгонка идёт и в потоке интерфейса: 16 проходов × k² откликов без тригонометрии)
            val c1 = DoubleArray(k) { cos(2 * PI * fc[it] / fs) }; val s1 = DoubleArray(k) { sin(2 * PI * fc[it] / fs) }
            val c2 = DoubleArray(k) { cos(4 * PI * fc[it] / fs) }; val s2 = DoubleArray(k) { sin(4 * PI * fc[it] / fs) }
            val on = BooleanArray(k) { fc[it] < fs * 0.45 }; for (i in 0 until k) if (!on[i]) g[i] = 0.0
            for (it in 0 until 16) {
                for (i in 0 until k) if (on[i]) bank[i].peaking(fs, fc[i], q, g[i])
                for (i in 0 until k) { if (!on[i]) continue
                    var m = 1.0; for (j in 0 until k) if (on[j]) m *= bank[j].mag2(c1[i], s1[i], c2[i], s2[i])
                    val r = 10 * log10(max(m, 1e-30))
                    g[i] = (g[i] + 0.75 * (u[i] - r)).coerceIn(-24.0, 24.0) }
            }
            return g
        }
        /** Что дают колокола ползунков (усиления g) на частотах f, дБ. */
        fun userResp(fs: Double, g: DoubleArray, f: DoubleArray): DoubleArray { val k = g.size; val fc = Params.freqsN(k); val q = uQ(k)
            val bells = (0 until k).filter { abs(g[it]) > 0.01 && fc[it] < fs * 0.45 }.map { Biquad().apply { peaking(fs, fc[it], q, g[it]) } }
            return DoubleArray(f.size) { i -> val w = 2 * PI * f[i] / fs; var m = 1.0; for (b in bells) m *= b.mag2(cos(w), sin(w), cos(2 * w), sin(2 * w)); 10 * log10(max(m, 1e-30)) } }
        /** Колокола ползунков для расчёта АЧХ (линейная фаза): частота, добротность, усиление. */
        fun userBells(fs: Double, g: DoubleArray): List<Biquad> { val k = g.size - 31; if (k < 2 || k > UMAX) return emptyList(); val fc = Params.freqsN(k); val q = uQ(k)
            return (0 until k).filter { abs(g[31 + it]) > 0.01 && fc[it] < fs * 0.45 }.map { Biquad().apply { peaking(fs, fc[it], q, g[31 + it]) } } }
        /** Подгонка 31 колокола под целевую кривую (тяжело: тысячи синусов) — вызывать НЕ в звуковом потоке. */
        fun fitGains(fs: Double, t: DoubleArray): DoubleArray {
            val bank = Array(31) { Biquad() }; val q = 4.32; val g = t.copyOf()
            for (it in 0 until 16) {
                for (i in 0 until 31) bank[i].peaking(fs, ISO31[i], q, g[i])
                for (i in 0 until 31) {
                    var r = 0.0; for (k in 0 until 31) r += bank[k].magDb(fs, ISO31[i])
                    g[i] = (g[i] + 0.75 * (t[i] - r)).coerceIn(-24.0, 24.0)
                }
            }
            return g
        }
    }
    fun process(buf: FloatArray, n: Int) {
        for (k in 0 until 31) {
            if (!active[k]) continue
            val bl = L[k]; val br = R[k]
            var i = 0
            while (i < n * 2) { buf[i] = bl.process(buf[i].toDouble()).toFloat(); buf[i + 1] = br.process(buf[i + 1].toDouble()).toFloat(); i += 2 }
        }
        for (k in 0 until uN) {
            if (!uOn[k]) continue
            val bl = uL[k]; val br = uR[k]
            var i = 0
            while (i < n * 2) { buf[i] = bl.process(buf[i].toDouble()).toFloat(); buf[i + 1] = br.process(buf[i + 1].toDouble()).toFloat(); i += 2 }
        }
    }
    fun reset() { L.forEach { it.reset() }; R.forEach { it.reset() }; uL.forEach { it.reset() }; uR.forEach { it.reset() } }
    fun copyFrom(o: Eq31) { for (i in 0 until 31) { L[i].copyFrom(o.L[i]); R[i].copyFrom(o.R[i]); active[i] = o.active[i] }
        for (i in 0 until UMAX) { uL[i].copyFrom(o.uL[i]); uR[i].copyFrom(o.uR[i]); uOn[i] = o.uOn[i] }; uN = o.uN }
}

/** Линия задержки (точность — 1 сэмпл, без потерь верхов). */
class Delay(maxSamples: Int) {
    private val d = FloatArray(maxSamples + 4); private var w = 0
    private var cur = 0.0; private var old = 0.0; private var fade = 1f; private val fadeStep = 1f / 960f   // смена задержки — плавный переход ~20 мс, без щелчка
    var samples: Double
        get() = cur
        // новая задержка во время перехода ждёт его конца (раньше переход обрывался на середине — щелчок при перетаскивании головы)
        set(v) { if (first) { first = false; cur = v; old = v; fade = 1f; return }; if (fade < 1f) { pending = v; return }; if (abs(v - cur) < 1e-6) return; old = cur; cur = v; fade = 0f }
    private var first = true; private var pending = Double.NaN
    // целые сэмплы (шаг 0,02 мс = 7 мм пути звука), как в DSP магнитол: интерполяция между сэмплами работала бы как фильтр
    // и глушила верха (до −3 дБ и больше на высоких, и по-разному при разных задержках) — звук становился «глуховатым»
    fun clear() { d.fill(0f); pending = Double.NaN; fade = 1f; old = cur }
    private fun tap(s0: Double): Float {
        val i0 = Math.round(s0.coerceIn(0.0, (d.size - 3).toDouble())).toInt()
        return d[(w - i0 + d.size) % d.size]
    }
    fun push(x: Float): Float {
        d[w] = x
        val y = if (fade >= 1f) tap(cur) else { val f = fade; fade = minOf(1f, fade + fadeStep); tap(old) * (1f - f) + tap(cur) * f }
        if (fade >= 1f && !pending.isNaN()) { val p = pending; pending = Double.NaN; if (abs(p - cur) > 1e-6) { old = cur; cur = p; fade = 0f } }
        w = (w + 1) % d.size
        return y
    }
}

/** Пара фазовращателей ≈90° (Niemitalo) — для кодирования тыла в стерео-матрицу. */
class Hilbert {
    private val ca = doubleArrayOf(0.6923878, 0.9360654322959, 0.9882295226860, 0.9987488452737).map { it * it }
    private val cb = doubleArrayOf(0.4021921162426, 0.8561710882420, 0.9722909545651, 0.9952884791278).map { it * it }
    private val xa = Array(4) { DoubleArray(2) }; private val ya = Array(4) { DoubleArray(2) }
    private val xb = Array(4) { DoubleArray(2) }; private val yb = Array(4) { DoubleArray(2) }
    private var aDelay = 0.0
    private fun stage(c: List<Double>, xs: Array<DoubleArray>, ys: Array<DoubleArray>, x0: Double): Double {
        var x = x0
        for (k in 0 until 4) { val y = c[k] * (x + ys[k][1]) - xs[k][1]; xs[k][1] = xs[k][0]; xs[k][0] = x; ys[k][1] = ys[k][0]; ys[k][0] = y; x = y }
        return x
    }
    fun reset() { for (k in 0 until 4) { xa[k].fill(0.0); ya[k].fill(0.0); xb[k].fill(0.0); yb[k].fill(0.0) }; aDelay = 0.0 }
    /** a — «0°», b — «90°». */
    // лишний сэмпл задержки — на ветке «0°» (а не «90°»): иначе разница фаз была 90° только до ~200 Гц, а к 5 кГц ≈15°, к 16 кГц −150°
    // (тыл на верхах складывался с передом почти в фазе/противофазе — «глухо» и гребёнка). Сейчас 90° ± 1,7° от 20 Гц до 20 кГц
    fun process(x: Double, out: DoubleArray) { val a = stage(ca, xa, ya, x); out[0] = aDelay; aDelay = a; out[1] = stage(cb, xb, yb, x) }
}

/** Цепочка канала (угла): ФВЧ/ФНЧ 12/24 дБ/окт + свой EQ 10 полос + буст баса.
 *  Смена настроек — плавный переход 15 мс со старых фильтров на новые (мгновенная смена коэффициентов щёлкала). */
class CornerChain(private val fs: Double) {
    private val bq = Array(16) { Biquad() }; private val on = BooleanArray(16)
    private val ob = Array(16) { Biquad() }; private val oon = BooleanArray(16)
    private val nb = Array(16) { Biquad() }; private val non = BooleanArray(16)
    private var xf = 1f; private val xfStep = 1f / (0.015f * fs.toFloat()); private var first = true
    private var pend: Corner? = null
    private fun idle(b: Biquad) { b.b0 = 1.0; b.b1 = 0.0; b.b2 = 0.0; b.a1 = 0.0; b.a2 = 0.0 }
    fun set(c: Corner) {
        if (xf < 1f) { pend = Corner().also { c.copyTo(it) }; return }
        fun pass(i0: Int, f: Double, sl: Int, high: Boolean) {
            if (f <= 0) { idle(nb[i0]); idle(nb[i0 + 1]); non[i0] = false; non[i0 + 1] = false; return }
            if (sl == 25) { nb[i0].pass(fs, f, 0.7071, high); nb[i0 + 1].pass(fs, f, 0.7071, high); non[i0] = true; non[i0 + 1] = true }   // Линквиц-Райли 24: −6 дБ на срезе, ФВЧ+ФНЧ в сумме ровно
            else if (sl >= 24) { nb[i0].pass(fs, f, 0.5412, high); nb[i0 + 1].pass(fs, f, 1.3066, high); non[i0] = true; non[i0 + 1] = true }
            else { nb[i0].pass(fs, f, 0.7071, high); idle(nb[i0 + 1]); non[i0] = true; non[i0 + 1] = false }
        }
        pass(0, c.hp, c.hpSl, true); pass(2, c.lp, c.lpSl, false)
        for (k in 0 until 10) { val b = nb[4 + k]; if (abs(c.eq[k]) > 0.01 && OCT10[k] < fs * 0.45) { b.peaking(fs, OCT10[k], 1.41, c.eq[k]); non[4 + k] = true } else { idle(b); non[4 + k] = false } }
        if (abs(c.bb) > 0.01) { nb[14].lowShelf(fs, c.bbHz.coerceIn(30.0, 200.0), c.bb.coerceIn(-12.0, 12.0)); non[14] = true } else { idle(nb[14]); non[14] = false }
        if (c.soft > 0.05) { nb[15].highShelf(fs, 5000.0.coerceAtMost(fs * 0.4), -c.soft.coerceIn(0.0, 12.0)); non[15] = true } else { idle(nb[15]); non[15] = false }
        var same = true; for (k in 0 until 16) if (non[k] != on[k] || (non[k] && !nb[k].sameCoef(bq[k]))) same = false
        if (same && !first) return
        if (!first) { for (k in 0 until 16) { ob[k].copyFrom(bq[k]); oon[k] = on[k] }; xf = 0f }
        first = false
        for (k in 0 until 16) { if (non[k] && !on[k]) bq[k].reset(); bq[k].coefFrom(nb[k]); on[k] = non[k] }
    }
    fun process(x: Double): Double {
        var y = x; for (k in 0 until 16) if (on[k]) y = bq[k].process(y)
        if (xf < 1f) {
            var yo = x; for (k in 0 until 16) if (oon[k]) yo = ob[k].process(yo)
            val f = xf; xf = minOf(1f, xf + xfStep); y = yo * (1 - f) + y * f
            if (xf >= 1f) pend?.let { pend = null; set(it) }
        }
        return y
    }
}
