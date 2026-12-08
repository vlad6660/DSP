package app.carsound

import kotlin.math.*

/**
 * Наушники: 4 виртуальных динамика вокруг головы (ПЛ ПП ЗЛ ЗП) → 2 уха.
 * Модель сферической головы (радиус 8,75 см):
 *  - разница по времени между ушами (формула Вудвортса, до ~0,66 мс) — низ и середина слышны с нужной стороны;
 *  - «тень головы» (Brown–Duda): дальнее ухо теряет верха, ближнее чуть получает — направление на верхах;
 *  - тыл: ушная раковина приглушает верха у источников сзади — звук не путается с передом.
 * Без эха и гребёнки: каждый виртуальный динамик — один путь в каждое ухо.
 */
class Binaural(private val fs: Double) {
    private val a = 0.0875; private val c = 343.0; private val w0 = c / a
    private inner class Ear {
        val dl = Delay(96); var b0 = 1.0; var b1 = 0.0; var a1 = 0.0; var x1 = 0.0; var y1 = 0.0
        fun shadow(thetaEarDeg: Double) {
            // α(θ) = 1,05 + 0,95·cos(θ/150°·180°): 2 у самого уха (+6 дБ на верхах), 0,1 в тени (−20 дБ)
            val al = 1.05 + 0.95 * cos(Math.toRadians(thetaEarDeg.coerceIn(0.0, 180.0) / 150.0 * 180.0))
            val T = 1.0 / (2 * w0); val K = 2 * fs
            b0 = (1 + al * T * K) / (1 + T * K); b1 = (1 - al * T * K) / (1 + T * K); a1 = (1 - T * K) / (1 + T * K)
        }
        fun run(x: Double): Double { val d = dl.push(x.toFloat()).toDouble(); val y = b0 * d + b1 * x1 - a1 * y1; x1 = d; y1 = y; return y }
    }
    private inner class Src { val l = Ear(); val r = Ear(); var g = 1.0; var lp = 0.0; var k = 0.0 }
    private val src = Array(4) { Src() }
    private val lpc = exp(-2 * PI * 5000 / fs)
    /** Азимуты 4 источников, градусы: 0 — прямо, + влево, ±180 — сзади. */
    val az = doubleArrayOf(30.0, -30.0, 120.0, -120.0)
    fun set(azDeg: DoubleArray) {
        for (i in 0..3) {
            val th = azDeg[i]; az[i] = th
            val t = Math.toRadians(th); val lat = asin(sin(t))              // боковой угол (тыл сворачивается на перед)
            val itd = a / c * (abs(lat) + abs(sin(lat))) * fs               // сэмплов
            val s = src[i]
            if (lat >= 0) { s.l.dl.samples = 0.0; s.r.dl.samples = itd } else { s.l.dl.samples = itd; s.r.dl.samples = 0.0 }
            // угол между источником и осью уха: левое ухо смотрит на +90°, правое на −90°
            fun diff(x: Double): Double { var d = abs(x) % 360; if (d > 180) d = 360 - d; return d }
            s.l.shadow(diff(th - 90)); s.r.shadow(diff(th + 90))
            val back = ((diff(th) - 90) / 90).coerceIn(0.0, 1.0)   // 0 — сбоку/спереди, 1 — прямо сзади
            s.g = 10.0.pow(-4.5 * back / 20)
        }
    }
    init { set(az) }
    // «Комната»: несколько ранних отражений (как от стен небольшой студии) — звук выходит «из головы» наружу. 0 — выкл (чисто, без отражений)
    var room = 0.0
    // линия под отражения — по частоте: на 88,2/96/192 кГц (hi-res файл во встроенном плеере в наушниках) отражения дальше 2048 отсчётов,
    // раньше индекс уходил в минус и обработка наушников падала на каждом блоке
    private val rbN = Integer.highestOneBit(maxOf(64, (0.025 * fs).toInt() + 2)) shl 1
    private val rb = Array(2) { FloatArray(rbN) }; private var rw = 0; private val rlp = DoubleArray(2); private val rlc = exp(-2 * PI * 6000 / fs)
    private val tapsL = intArrayOf((0.0073 * fs).toInt(), (0.0119 * fs).toInt(), (0.0171 * fs).toInt(), (0.0237 * fs).toInt())
    private val tapsR = intArrayOf((0.0081 * fs).toInt(), (0.0127 * fs).toInt(), (0.0163 * fs).toInt(), (0.0219 * fs).toInt())
    private val tg = doubleArrayOf(0.30, 0.22, 0.16, 0.12)
    private var roomS = 0.0
    /** x — 4 источника; out[0] — левое ухо, out[1] — правое. */
    fun process(x: DoubleArray, out: DoubleArray) {
        var l = 0.0; var r = 0.0
        for (i in 0..3) {
            val s = src[i]; var v = x[i]
            if (s.g < 0.999) { s.lp = lpc * s.lp + (1 - lpc) * v; v = s.lp + s.g * (v - s.lp) }   // тыл: верха чуть тише
            l += s.l.run(v); r += s.r.run(v)
        }
        out[0] = l * 0.7071; out[1] = r * 0.7071; applyRoom(out)
    }
    /** Ранние отражения поверх двух ушей (и для частотной схемы HpRender). */
    fun applyRoom(o: DoubleArray) {
        var l = o[0]; var r = o[1]
        roomS += (room - roomS) * 0.001
        if (roomS > 1e-4) {
            val m = rb[0].size; rb[0][rw] = l.toFloat(); rb[1][rw] = r.toFloat()
            // отражения: чётные — со своей стороны, нечётные — с другой (стены слева/справа); верха стены съедают
            var el = 0.0; var er = 0.0
            for (k in 0..3) { val sL = if (k % 2 == 0) 0 else 1; val sR = 1 - sL
                el += tg[k] * rb[sL][(rw - tapsL[k] + m) % m]; er += tg[k] * rb[sR][(rw - tapsR[k] + m) % m] }
            rlp[0] = rlc * rlp[0] + (1 - rlc) * el; rlp[1] = rlc * rlp[1] + (1 - rlc) * er
            rw = (rw + 1) % m
            val g = roomS * 0.7; l = l * (1 - 0.25 * roomS) + g * rlp[0]; r = r * (1 - 0.25 * roomS) + g * rlp[1]
        }
        o[0] = l; o[1] = r
    }
}

/**
 * Наушники без гребёнки: песня разбирается по частотам (как «Пресет AI»), и КАЖДАЯ частота ставится в одно место вокруг головы —
 * туда, где она стоит в миксе (между ПЛ и ПП по балансу). В каждое ухо она приходит ОДИН раз: с задержкой между ушами
 * и тенью головы для этого угла. Пространство (несогласованное) — в тыл: левое к ЗЛ, правое к ЗП.
 * Тембр выровнен: мощность каждой частоты в двух ушах = исходной (модель головы не окрашивает звук), тыл чуть темнее.
 * EQ/фильтры/уровень виртуальных каналов — по частотам (линейная фаза). Задержка 21 мс.
 * Таблицы (углы × частоты, EQ каналов) считаются в фоне при смене настроек — звуковой поток их только читает.
 */
class HpRender(private val fs: Double) {
    companion object {
        const val N = 1024; const val HOP = 256; const val PANS = 33
        private val pool = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "cs-hp").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    }
    private val nb = N / 2 + 1
    private class Tab(nb: Int) {
        val dML = Array(PANS) { FloatArray(nb) }; val dMR = Array(PANS) { FloatArray(nb) }; val dTL = DoubleArray(PANS); val dTR = DoubleArray(PANS)
        val aML = Array(2) { FloatArray(nb) }; val aMR = Array(2) { FloatArray(nb) }; val aTL = DoubleArray(2); val aTR = DoubleArray(2)
        val w = Array(4) { FloatArray(nb) }; var depth = 0.5
    }
    @Volatile private var tab: Tab? = null
    private val pend = java.util.concurrent.atomic.AtomicReference<Params?>(null)
    private val win = DoubleArray(N) { sqrt(0.5 - 0.5 * cos(2 * PI * it / N)) }
    private val inL = DoubleArray(N); private val inR = DoubleArray(N)
    private val ola = Array(2) { DoubleArray(N) }; private val ready = Array(2) { FloatArray(HOP) }; private var pos = 0
    private val pll = DoubleArray(nb); private val prr = DoubleArray(nb); private val plrR = DoubleArray(nb); private val plrI = DoubleArray(nb)
    private val aS = DoubleArray(nb); private val panS = DoubleArray(nb); private val w = Array(4) { DoubleArray(nb) { 1.0 } }
    private val alpha = exp(-HOP / (fs * 0.15)); private val glide = 1 - exp(-HOP / (fs * 0.09))
    private val gate = DoubleArray(nb) { k -> val f = k * fs / N; ((f - 150) / 150).coerceIn(0.0, 1.0) }
    private val re = DoubleArray(N); private val im = DoubleArray(N)
    private val rev = IntArray(N).also { r -> var j = 0; for (i in 0 until N) { r[i] = j; var b = N shr 1; while (j and b != 0) { j = j xor b; b = b shr 1 }; j = j or b } }
    private val cs = DoubleArray(N / 2) { cos(-2 * PI * it / N) }; private val sn = DoubleArray(N / 2) { sin(-2 * PI * it / N) }
    val lev = DoubleArray(4)
    // компрессор и лимитер по каналам: усиление веса канала раз в кадр
    private val dst = HpDyn.create(fs); private val dg = dst.gains()
    private val a = 0.0875; private val c = 343.0; private val w0 = c / a
    var sync = false                    // тесты: считать таблицы сразу

    fun set(p: Params) { val q = p.copy(); dst.set(q); if (sync || tab == null) build(q) else { pend.set(q); pool.execute { pend.getAndSet(null)?.let { build(it) } } } }
    private fun build(p: Params) {
        val t = Tab(nb); t.depth = p.aiDepth.coerceIn(0.0, 1.0)
        val m = DoubleArray(4)
        val az = p.hpAz()
        // перед: между ПП (pn = −1) и ПЛ (pn = +1); без сдвигов — ровно pn·ширина + поворот, как раньше
        for (pi in 0 until PANS) { val pn = -1.0 + 2.0 * pi / (PANS - 1); val th = az[1] + (pn + 1) / 2 * (az[0] - az[1])
            for (k in 0 until nb) { head(th, k * fs / N, m); t.dML[pi][k] = m[0].toFloat(); t.dMR[pi][k] = m[1].toFloat(); t.dTL[pi] = m[2]; t.dTR[pi] = m[3] } }
        for ((j, th) in listOf(az[2], az[3]).withIndex())
            for (k in 0 until nb) { head(th, k * fs / N, m); t.aML[j][k] = m[0].toFloat(); t.aMR[j][k] = m[1].toFloat(); t.aTL[j] = m[2]; t.aTR[j] = m[3] }
        for (ch in 0..3) {
            val cr = p.hpCorners[ch]
            val g = if (p.solo in 0..3 && p.solo != ch) 0.0 else if (cr.mute) 0.0 else Params.db2lin(cr.db + cr.lvl + p.hpDistDb(ch)) * (if (cr.inv) -1.0 else 1.0)
            for (k in 0 until nb) t.w[ch][k] = (g * 10.0.pow(chainDb(cr, max(10.0, k * fs / N)) / 20)).toFloat()
        }
        tab = t
    }
    /** |H| цепочки канала на частоте f, дБ (фильтры, 10 полос, буст). */
    private fun chainDb(cr: Corner, f: Double): Double {
        var db = 0.0; val b = Biquad()
        fun pass(fc: Double, sl: Int, high: Boolean) { if (fc <= 0) return; if (sl == 25) { b.pass(fs, fc, 0.7071, high); db += 2 * b.magDb(fs, f) } else if (sl >= 24) { b.pass(fs, fc, 0.5412, high); db += b.magDb(fs, f); b.pass(fs, fc, 1.3066, high); db += b.magDb(fs, f) } else { b.pass(fs, fc, 0.7071, high); db += b.magDb(fs, f) } }
        pass(cr.hp, cr.hpSl, true); pass(cr.lp, cr.lpSl, false)
        for (k in 0 until 10) if (abs(cr.eq[k]) > 0.01 && OCT10[k] < fs * 0.45) { b.peaking(fs, OCT10[k], 1.41, cr.eq[k]); db += b.magDb(fs, f) }
        if (abs(cr.bb) > 0.01) { b.lowShelf(fs, cr.bbHz.coerceIn(30.0, 200.0), cr.bb.coerceIn(-12.0, 12.0)); db += b.magDb(fs, f) }
        if (cr.soft > 0.05) { b.highShelf(fs, 5000.0, -cr.soft.coerceIn(0.0, 12.0)); db += b.magDb(fs, f) }
        return db
    }
    /** Модель головы для угла th на частоте f → (|Л|, |П|, задержка Л, задержка П в с). Мощность двух ушей = 1 (без окраски), тыл — темнее на верхах. */
    private fun head(th: Double, f: Double, o: DoubleArray) {
        val t = Math.toRadians(th); val lat = asin(sin(t)); val itd = a / c * (abs(lat) + abs(sin(lat)))
        fun dif(x: Double): Double { var d = abs(x) % 360; if (d > 180) d = 360 - d; return d }
        fun mag(te: Double): Double { val al = 1.05 + 0.95 * cos(Math.toRadians(dif(te) / 150.0 * 180.0).coerceAtMost(PI)); val x = 2 * PI * f / (2 * w0); return sqrt((1 + al * al * x * x) / (1 + x * x)) }
        var ml = mag(th - 90); var mr = mag(th + 90)
        val n = sqrt((ml * ml + mr * mr) / 2).coerceAtLeast(1e-9); ml /= n; mr /= n
        val back = ((dif(th) - 90) / 90).coerceIn(0.0, 1.0)
        if (back > 0) { val g = 10.0.pow(-4.5 * back / 20); val k = f * f / (f * f + 5000.0 * 5000.0); val s = 1 - (1 - g) * k; ml *= s; mr *= s }
        o[0] = ml; o[1] = mr; o[2] = if (lat >= 0) 0.0 else itd; o[3] = if (lat >= 0) itd else 0.0
    }

    private fun fft(r: DoubleArray, i: DoubleArray, inv: Boolean) {
        for (k in 0 until N) { val j = rev[k]; if (k < j) { var t = r[k]; r[k] = r[j]; r[j] = t; t = i[k]; i[k] = i[j]; i[j] = t } }
        var len = 2
        while (len <= N) { val st = N / len; var s = 0
            while (s < N) { for (k in 0 until len / 2) { val wr = cs[k * st]; val wi = if (inv) -sn[k * st] else sn[k * st]; val p = s + k; val q = p + len / 2
                val xr = r[q] * wr - i[q] * wi; val xi = r[q] * wi + i[q] * wr; r[q] = r[p] - xr; i[q] = i[p] - xi; r[p] += xr; i[p] += xi }; s += len }
            len = len shl 1 }
    }
    fun process(l: Float, r: Float, out: DoubleArray) {
        out[0] = ready[0][pos].toDouble(); out[1] = ready[1][pos].toDouble()
        inL[N - HOP + pos] = l.toDouble(); inR[N - HOP + pos] = r.toDouble()
        pos++; if (pos == HOP) { pos = 0; frame() }
    }
    private val oLr = DoubleArray(nb); private val oLi = DoubleArray(nb); private val oRr = DoubleArray(nb); private val oRi = DoubleArray(nb)
    private val levE = DoubleArray(4)
    private val nW = DoubleArray(nb); private val nG = DoubleArray(nb)
    private var accLr = 0.0; private var accLi = 0.0; private var accRr = 0.0; private var accRi = 0.0
    private fun add(sr: Double, si: Double, ml: Double, mr: Double, tl: Double, tr: Double, om: Double) {
        val cL = cos(om * tl); val sL = -sin(om * tl); val cR = cos(om * tr); val sR = -sin(om * tr)
        accLr += ml * (sr * cL - si * sL); accLi += ml * (sr * sL + si * cL); accRr += mr * (sr * cR - si * sR); accRi += mr * (sr * sR + si * cR)
    }
    private fun frame() {
        val t = tab ?: return
        for (k in 0 until N) { re[k] = inL[k] * win[k]; im[k] = inR[k] * win[k] }
        fft(re, im, false)
        levE.fill(0.0)
        for (k in 0 until nb) {
            val k2 = (N - k) % N; val om = 2 * PI * k * fs / N
            val lr = 0.5 * (re[k] + re[k2]); val li = 0.5 * (im[k] - im[k2]); val rr = 0.5 * (im[k] + im[k2]); val ri = -0.5 * (re[k] - re[k2])
            val el = lr * lr + li * li; val er = rr * rr + ri * ri
            pll[k] = alpha * pll[k] + (1 - alpha) * el; prr[k] = alpha * prr[k] + (1 - alpha) * er
            plrR[k] = alpha * plrR[k] + (1 - alpha) * (lr * rr + li * ri); plrI[k] = alpha * plrI[k] + (1 - alpha) * (li * rr - lr * ri)
            val pp = pll[k] * prr[k]; val sum = pll[k] + prr[k]
            // согласованность со знаком: противофаза (широкие синты) — тоже «пространство», а не центр
            val coh = if (pp < 1e-24) 1.0 else (plrR[k] / sqrt(pp)).coerceIn(-1.0, 1.0)
            val pan = if (sum < 1e-12) 0.0 else (pll[k] - prr[k]) / sum
            val aT = ((1 - max(0.0, coh)) * (1 - pan * pan) * t.depth * 1.6).coerceIn(0.0, 0.9) * gate[k]
            for (ch in 0..3) w[ch][k] += (t.w[ch][k] * dg[ch] - w[ch][k]) * glide
            // Каналы — как настоящие динамики: ПЛ обрабатывает ЛЕВЫЙ сигнал песни, ПП — ПРАВЫЙ (EQ, фильтры, уровень, компрессор, лимитер —
            // у каждого свои и друг друга не трогают). Бас не имеет направления: половина его идёт через передний канал своей стороны, половина — через задний.
            val low = 1 - gate[k]
            val a0 = w[0][k] * (1 - 0.5 * low) + w[2][k] * 0.5 * low; val a1 = w[1][k] * (1 - 0.5 * low) + w[3][k] * 0.5 * low
            // где теперь звучит полоса: по мощности уже обработанных Л и П (срезал верх слева — верх уходит вправо, как было бы с динамиками)
            val wl = a0 * a0 * pll[k]; val wq = a1 * a1 * prr[k]; val panW = if (wl + wq < 1e-14) pan else (wl - wq) / (wl + wq)
            aS[k] += (aT - aS[k]) * glide; panS[k] += (panW - panS[k]) * glide
            val gF = sqrt(1 - aS[k]); val gR = sqrt(aS[k]); val pn = panS[k]
            val fLr = a0 * lr; val fLi = a0 * li; val fRr = a1 * rr; val fRi = a1 * ri; val e0 = a0 * a0 * el; val e1 = a1 * a1 * er
            // прямой звук: один источник на угле его баланса; сила = мощность обработанных Л+П, фаза — от их суммы (или от громкой стороны)
            val dr0 = fLr + fRr; val di0 = fLi + fRi; val dm = sqrt(e0 + e1) * gF; val dd = hypot(dr0, di0)
            var pr: Double; var pi: Double
            if (dd > 1e-15 && dd > 0.3 * sqrt(e0 + e1)) { pr = dr0 / dd; pi = di0 / dd } else if (e0 >= e1) { val m = sqrt(e0).coerceAtLeast(1e-30); pr = fLr / m; pi = fLi / m } else { val m = sqrt(e1).coerceAtLeast(1e-30); pr = fRr / m; pi = fRi / m }
            val wD = 1.0
            val x = (pn + 1) / 2 * (PANS - 1); val i0 = x.toInt().coerceIn(0, PANS - 2); val fr = x - i0
            val ml = t.dML[i0][k] * (1 - fr) + t.dML[i0 + 1][k] * fr; val mr = t.dMR[i0][k] * (1 - fr) + t.dMR[i0 + 1][k] * fr
            val tl = t.dTL[i0] * (1 - fr) + t.dTL[i0 + 1] * fr; val tr = t.dTR[i0] * (1 - fr) + t.dTR[i0 + 1] * fr
            accLr = 0.0; accLi = 0.0; accRr = 0.0; accRi = 0.0
            add(dm * pr * wD, dm * pi * wD, ml, mr, tl, tr, om)
            // пространство: левое — к ЗЛ, правое — к ЗП, со своим EQ
            if (gR > 1e-4) {
                add(gR * lr * w[2][k], gR * li * w[2][k], t.aML[0][k].toDouble(), t.aMR[0][k].toDouble(), t.aTL[0], t.aTR[0], om)
                add(gR * rr * w[3][k], gR * ri * w[3][k], t.aML[1][k].toDouble(), t.aMR[1][k].toDouble(), t.aTL[1], t.aTR[1], om)
            }
            // прямой звук и «воздух» — части одной песни: в ушах они складываются по амплитуде и середина выходила громче баса (до +3 дБ).
            // Держим мощность полосы такой, какой она должна быть (сумма мощностей частей); множитель — плавный, ±3 дБ
            if (gR > 1e-4) {
                val want = dm * dm * wD * wD * (ml * ml + mr * mr) + aS[k] * (el * w[2][k] * w[2][k] * (t.aML[0][k] * t.aML[0][k] + t.aMR[0][k] * t.aMR[0][k]) + er * w[3][k] * w[3][k] * (t.aML[1][k] * t.aML[1][k] + t.aMR[1][k] * t.aMR[1][k]))
                val got = accLr * accLr + accLi * accLi + accRr * accRr + accRi * accRi
                nW[k] = alpha * nW[k] + (1 - alpha) * want; nG[k] = alpha * nG[k] + (1 - alpha) * got
                val g = if (nG[k] > 1e-20) sqrt(nW[k] / nG[k]).coerceIn(0.7, 1.41) else 1.0
                accLr *= g; accLi *= g; accRr *= g; accRi *= g
            }
            oLr[k] = accLr; oLi[k] = accLi; oRr[k] = accRr; oRi[k] = accRi
            val fq = (1 - 0.5 * low) * (1 - 0.5 * low) * (1 - aS[k]); val bq = 0.25 * low * low * (1 - aS[k])
            levE[0] += fq * w[0][k] * w[0][k] * el; levE[1] += fq * w[1][k] * w[1][k] * er
            levE[2] += (aS[k] + bq) * el * w[2][k] * w[2][k]; levE[3] += (aS[k] + bq) * er * w[3][k] * w[3][k]
        }
        for (ch in 0..3) lev[ch] = 10 * log10(max(1e-12, levE[ch] / (N.toDouble() * N * 0.375 * HOP)))
        dst.frame(lev, dg)
        // Z = Л + jП → один обратный БПФ
        for (k in 0 until nb) {
            re[k] = oLr[k] - oRi[k]; im[k] = oLi[k] + oRr[k]
            if (k in 1 until N / 2) { val k2 = N - k; re[k2] = oLr[k] + oRi[k]; im[k2] = -oLi[k] + oRr[k] }
        }
        fft(re, im, true)
        val sc = 0.5 / N * 0.7071   // два уха: мощность песни делится на оба
        for (k in 0 until N) { ola[0][k] += re[k] * win[k] * sc; ola[1][k] += im[k] * win[k] * sc }
        for (ch in 0..1) { for (k in 0 until HOP) ready[ch][k] = ola[ch][k].toFloat(); System.arraycopy(ola[ch], HOP, ola[ch], 0, N - HOP); java.util.Arrays.fill(ola[ch], N - HOP, N, 0.0) }
        System.arraycopy(inL, HOP, inL, 0, N - HOP); System.arraycopy(inR, HOP, inR, 0, N - HOP)
    }
}
