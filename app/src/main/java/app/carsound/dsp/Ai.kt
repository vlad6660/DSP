package app.carsound

import kotlin.math.*

/**
 * «Пресет AI»: раскладка стерео-песни на 4 стороны (ПЛ ПП ЗЛ ЗП) с сохранением её сцены.
 *
 * Каждая частота (512 полос) анализируется ~190 раз в секунду:
 *  - баланс Л/П (где звук в стерео) — гитара слева остаётся слева, справа — справа, вокал по центру — между передними;
 *  - согласованность Л и П: прямой звук (инструменты, голос) согласован → вперёд;
 *    «воздух», реверб, широкие подклады несогласованы → в тыл, каждой стороне своё.
 * Решение пересчитывается постоянно — если гитара ходит по кругу, она ходит и здесь.
 * Бас (< 150 Гц) не раскладывается: он идёт во все углы (см. bassF/bassR). Выше — сумма мощности 4 частей = мощности песни.
 *
 * Задержка 1024 сэмпла (21 мс) — одинаковая для всех каналов, сцену не сдвигает.
 */
class Upmix(private val fs: Double) {
    companion object { const val N = 1024; const val HOP = 256; const val LATENCY = N }
    var depth = 0.6                    // 0 — всё спереди, 1 — максимум «пространства» в тыл
    /** Бас (< 150 Гц, плавно до 300) не раскладывается по сторонам — он идёт во все углы: bassF — доля в передние, bassR — в задние.
     *  4 настоящих канала: 0,71 и 0,71 (бас поровну во все 4 динамика, общая мощность — как у песни: задние овалы/саб не остаются без низа).
     *  Матрица с противофазой: 1 и 0 (бас в тыл кодировать нельзя — погаснет). */
    @Volatile var bassF = 1.0; @Volatile var bassR = 0.0; @Volatile var coherent = false
    private val win = DoubleArray(N) { sqrt(0.5 - 0.5 * cos(2 * PI * it / N)) }
    private val inL = DoubleArray(N); private val inR = DoubleArray(N)
    private val ola = Array(4) { DoubleArray(N) }
    private val ready = Array(4) { FloatArray(HOP) }
    private var pos = 0
    private val nb = N / 2 + 1
    private val pll = DoubleArray(nb); private val prr = DoubleArray(nb); private val plrR = DoubleArray(nb); private val plrI = DoubleArray(nb)
    private val spec = DoubleArray(2 * (N / 2 + 1)); private val specR = DoubleArray(2 * (N / 2 + 1))
    private val aS = DoubleArray(nb); private val aT = DoubleArray(nb); private val pre = DoubleArray(nb + 1); private val pw = DoubleArray(nb + 1)
    /** Доля «в тыл» по полосам — для проверки (как ровно держится решение). */
    val share: DoubleArray get() = aS
    private val alpha = exp(-HOP / (fs * 0.15))          // статистика: окно ~150 мс (короче — решение «дрожит», звук хрипит)
    private val glide = 1 - exp(-HOP / (fs * 0.09))      // доля перед/тыл меняется плавно, ~90 мс
    private val gate = DoubleArray(nb) { k -> val f = k * fs / N; ((f - 150) / 150).coerceIn(0.0, 1.0) }   // бас всегда спереди
    // БПФ
    private val re = DoubleArray(N); private val im = DoubleArray(N); private val re2 = DoubleArray(N); private val im2 = DoubleArray(N)
    private val rev = IntArray(N).also { r -> var j = 0; for (i in 0 until N) { r[i] = j; var b = N shr 1; while (j and b != 0) { j = j xor b; b = b shr 1 }; j = j or b } }
    private val cs = DoubleArray(N / 2) { cos(-2 * PI * it / N) }; private val sn = DoubleArray(N / 2) { sin(-2 * PI * it / N) }
    @Volatile var rearShare = 0.0       // сколько сейчас уходит в тыл (для индикатора), 0..1

    private fun fft(r: DoubleArray, i: DoubleArray, inv: Boolean) {
        for (k in 0 until N) { val j = rev[k]; if (k < j) { var t = r[k]; r[k] = r[j]; r[j] = t; t = i[k]; i[k] = i[j]; i[j] = t } }
        var len = 2
        while (len <= N) {
            val st = N / len; var s = 0
            while (s < N) {
                for (k in 0 until len / 2) {
                    val wr = cs[k * st]; val wi = if (inv) -sn[k * st] else sn[k * st]
                    val a = s + k; val b = a + len / 2
                    val xr = r[b] * wr - i[b] * wi; val xi = r[b] * wi + i[b] * wr
                    r[b] = r[a] - xr; i[b] = i[a] - xi; r[a] += xr; i[a] += xi
                }
                s += len
            }
            len = len shl 1
        }
    }

    /** Один сэмпл стерео → 4 угла (ПЛ, ПП, ЗЛ, ЗП) с задержкой LATENCY. */
    fun process(l: Float, r: Float, out: FloatArray) {
        for (c in 0..3) out[c] = ready[c][pos]
        inL[N - HOP + pos] = l.toDouble(); inR[N - HOP + pos] = r.toDouble()
        pos++
        if (pos == HOP) { pos = 0; frame() }
    }

    private fun frame() {
        // Л и П одним комплексным БПФ: z = Л + jП
        for (k in 0 until N) { re[k] = inL[k] * win[k]; im[k] = inR[k] * win[k] }
        fft(re, im, false)
        var amb = 0.0; var tot = 0.0
        for (k in 0 until nb) {
            val k2 = (N - k) % N
            val lr = 0.5 * (re[k] + re[k2]); val li = 0.5 * (im[k] - im[k2])      // X_Л
            val rr = 0.5 * (im[k] + im[k2]); val ri = -0.5 * (re[k] - re[k2])     // X_П
            val el = lr * lr + li * li; val er = rr * rr + ri * ri
            pll[k] = alpha * pll[k] + (1 - alpha) * el; prr[k] = alpha * prr[k] + (1 - alpha) * er
            plrR[k] = alpha * plrR[k] + (1 - alpha) * (lr * rr + li * ri); plrI[k] = alpha * plrI[k] + (1 - alpha) * (li * rr - lr * ri)
            val pp = pll[k] * prr[k]; val sum = pll[k] + prr[k]
            val coh = if (pp < 1e-24) 1.0 else (hypot(plrR[k], plrI[k]) / sqrt(pp)).coerceIn(0.0, 1.0)
            val pan = if (sum < 1e-12) 0.0 else (pll[k] - prr[k]) / sum
            // несогласованное И звучащее с обеих сторон — это «пространство»; звук с одной стороны — прямой (гитара слева)
            aT[k] = ((1 - coh) * (1 - pan * pan) * depth * 1.6).coerceIn(0.0, 0.9) * gate[k]
            spec[2 * k] = lr; spec[2 * k + 1] = li; specR[2 * k] = rr; specR[2 * k + 1] = ri
        }
        // соседние частоты решают вместе (≈ 1/4 октавы): одна полоса не прыгает отдельно от соседей — нет «хруста»
        // среднее с весом по громкости полосы: громкий голос/инструмент решает за себя сам и не уезжает в тыл из-за «зала» вокруг
        pre[0] = 0.0; pw[0] = 0.0; for (k in 0 until nb) { val e = pll[k] + prr[k] + 1e-20; pre[k + 1] = pre[k] + aT[k] * e; pw[k + 1] = pw[k] + e }
        for (k in 0 until nb) {
            val w = max(1, k / 12); val a0 = max(0, k - w); val a1 = min(nb - 1, k + w)
            val a = (pre[a1 + 1] - pre[a0]) / (pw[a1 + 1] - pw[a0])
            aS[k] += (a - aS[k]) * glide
            val low = 1 - gate[k]
            // coherent: перед и тыл потом складываются в одном проводе — делим по амплитуде (перед + тыл = песня, без подъёма середины)
            val gF = (if (coherent) 1 - aS[k] else sqrt(1 - aS[k])) * (1 - low * (1 - bassF)); val gR = (if (coherent) aS[k] else sqrt(aS[k])) + low * bassR
            val lr = spec[2 * k]; val li = spec[2 * k + 1]; val rr = specR[2 * k]; val ri = specR[2 * k + 1]
            val el = lr * lr + li * li; val er = rr * rr + ri * ri
            amb += aS[k] * (el + er); tot += el + er
            val k2 = (N - k) % N
            // перед: ПЛ + jПП; тыл: ЗЛ + jЗП (каждая пара — одним обратным БПФ)
            val fLr = gF * lr; val fLi = gF * li; val fRr = gF * rr; val fRi = gF * ri
            val bLr = gR * lr; val bLi = gR * li; val bRr = gR * rr; val bRi = gR * ri
            // Z = A + jB  →  Zr = Ar − Bi, Zi = Ai + Br; для k2 — сопряжённые A и B
            re[k] = fLr - fRi; im[k] = fLi + fRr; re2[k] = bLr - bRi; im2[k] = bLi + bRr
            if (k in 1 until N / 2) { re[k2] = fLr + fRi; im[k2] = -fLi + fRr; re2[k2] = bLr + bRi; im2[k2] = -bLi + bRr }
        }
        rearShare = if (tot > 1e-12) amb / tot else 0.0
        fft(re, im, true); fft(re2, im2, true)
        val sc = 0.5 / N        // окно² при шаге N/4 даёт сумму 2 → ×0,5; обратное БПФ без 1/N
        for (k in 0 until N) {
            ola[0][k] += re[k] * win[k] * sc; ola[1][k] += im[k] * win[k] * sc
            ola[2][k] += re2[k] * win[k] * sc; ola[3][k] += im2[k] * win[k] * sc
        }
        for (c in 0..3) {
            for (k in 0 until HOP) ready[c][k] = ola[c][k].toFloat()
            System.arraycopy(ola[c], HOP, ola[c], 0, N - HOP); java.util.Arrays.fill(ola[c], N - HOP, N, 0.0)
        }
        System.arraycopy(inL, HOP, inL, 0, N - HOP); System.arraycopy(inR, HOP, inR, 0, N - HOP)
    }
}
