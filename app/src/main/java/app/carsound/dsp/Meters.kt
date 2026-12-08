package app.carsound

import kotlin.math.*

/**
 * Уровни каналов и полос для приборов главного экрана и ореолов динамиков «Сцены».
 * Только меряет: звуковой поток не трогает (вынесено из Processor без изменений арифметики).
 *
 * Полосы — по 12 дБ/окт из однополюсных звеньев: низ — ФНЧ 120 Гц, середина — ФВЧ 120 Гц + ФНЧ 4 кГц,
 * верх — ФВЧ 4 кГц; пик за блок и огибающая (спад 0,15 с).
 */
class ChanMeters(private val fs: Double) {
    private val chPk = DoubleArray(4)
    private val bz = Array(4) { DoubleArray(8) }
    private val bPk = Array(4) { DoubleArray(3) }
    private val bEnv = Array(4) { DoubleArray(3) }
    private val bAlo = exp(-2 * PI * 120.0 / fs)
    private val bAhi = exp(-2 * PI * 4000.0 / fs)

    /** Один отсчёт канала k (0 ЛП, 1 ПП, 2 ЛЗ, 3 ПЗ): пик канала и пики трёх полос. */
    fun acc(k: Int, y: Double) {
        val ay = abs(y)
        if (ay > chPk[k]) chPk[k] = ay
        band(k, y)
    }

    private fun band(k: Int, y: Double) {
        val z = bz[k]
        // низ
        z[0] = y + (z[0] - y) * bAlo
        z[1] = z[0] + (z[1] - z[0]) * bAlo
        val lo = z[1]
        // верх
        z[2] = y + (z[2] - y) * bAhi
        val h1 = y - z[2]
        z[3] = h1 + (z[3] - h1) * bAhi
        val hi = h1 - z[3]
        // середина: ФВЧ 120…
        z[4] = y + (z[4] - y) * bAlo
        val m1 = y - z[4]
        z[5] = m1 + (z[5] - m1) * bAlo
        val m2 = m1 - z[5]
        // …и ФНЧ 4 кГц
        z[6] = m2 + (z[6] - m2) * bAhi
        z[7] = z[6] + (z[7] - z[6]) * bAhi
        val mid = z[7]
        val pk = bPk[k]
        val a = abs(lo)
        val b = abs(mid)
        val c = abs(hi)
        if (a > pk[0]) pk[0] = a
        if (b > pk[1]) pk[1] = b
        if (c > pk[2]) pk[2] = c
    }

    /** Без сцены и 4 каналов: на выходе просто Л и П (стерео, чередуются). Пик канала за блок — как был: заменяет, а не копит. */
    fun lr(out: FloatArray, n: Int) {
        var a0 = 0f
        var a1 = 0f
        var j = 0
        while (j < n * 2) {
            val x = abs(out[j])
            val y = abs(out[j + 1])
            if (x > a0) a0 = x
            if (y > a1) a1 = y
            band(0, out[j].toDouble())
            band(1, out[j + 1].toDouble())
            j += 2
        }
        chPk[0] = a0.toDouble()
        chPk[1] = a1.toDouble()
    }

    /** «DSP магнитолы»: стерео уходит в чип, он сам раскладывает на 4 угла (свои уровни/выкл) — показываем все четыре. */
    fun huMap(huG: DoubleArray) {
        val sL = chPk[0]
        val sR = chPk[1]
        for (k in 0..3) chPk[k] = (if (k % 2 == 0) sL else sR) * huG[k]
        for (k in 2..3) for (b in 0..2) bPk[k][b] = bPk[k - 2][b] * huG[k]
        for (k in 0..1) for (b in 0..2) bPk[k][b] *= huG[k]
    }

    /** 2 канала: магнитола сама отдаёт Л и П и на перёд, и на зад — зад (и саб на заднем канале) играет то же, что перёд. */
    fun mirrorRear() {
        chPk[2] = chPk[0]
        chPk[3] = chPk[1]
        for (b in 0..2) {
            bPk[2][b] = bPk[0][b]
            bPk[3][b] = bPk[1][b]
        }
    }

    /** Уровни каналов за блок в Procs.chLev (если этот поток пишет приборы) и сброс пиков. */
    fun levels(pub: Boolean) {
        for (k in 0..3) {
            if (pub) Procs.chLev[k] = if (chPk[k] < 1e-6) -120.0 else 20 * log10(chPk[k])
            chPk[k] = 0.0
        }
    }

    /** Огибающая полос за блок (спад 0,15 с) в Procs.chBand и сброс пиков полос. */
    fun flush(n: Int, pub: Boolean = true) {
        val rel = exp(-n / (0.15 * fs))
        for (k in 0..3) for (b in 0..2) {
            val e = max(bPk[k][b], bEnv[k][b] * rel)
            bEnv[k][b] = if (e.isFinite()) e else 0.0
            bPk[k][b] = 0.0
            if (pub) Procs.chBand[k][b] = if (bEnv[k][b] < 1e-6) -120.0 else 20 * log10(bEnv[k][b])
        }
    }
}
