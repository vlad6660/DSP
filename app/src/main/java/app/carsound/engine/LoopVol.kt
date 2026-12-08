package app.carsound

import android.media.AudioManager
import android.media.AudioTrack
import kotlin.math.*

/**
 * «Двойная громкость» в петле. Когда весь звук идёт через DSP (Shizuku/root/перехват), на многих прошивках
 * звук попадает в петлю УЖЕ убавленным ползунком громкости, а потом наш выход убавляется этим же ползунком ещё раз.
 * На громкости «половина» это −20 дБ дважды — отсюда «со сценой намного тише».
 *
 * Определяем сами: когда меняешь громкость во время музыки, смотрим, поменялся ли уровень, пришедший в петлю,
 * на те же децибелы. Если да (2 раза подряд) — добавляем обратно ровно столько, сколько срезал ползунок (один раз).
 * Режим можно поставить вручную: auto / on / off.
 */
object LoopVol {
    @Volatile var gainDb = 0.0            // сколько сейчас добавляем
    @Volatile var volDb = 0.0             // где сейчас ползунок громкости, дБ
    @Volatile var note = ""
    private var lastIdx = -1; private var lastVolDb = 0.0; private var pollT = 0L
    private val hist = ArrayDeque<Pair<Long, Double>>()          // (время, уровень блока дБ) за последние ~3 с
    private var pend: Triple<Long, Double, Double>? = null       // (время смены, уровень до, Δгромкости дБ)
    private var acc = 0.0; private var accN = 0; private var accT = 0L

    fun idxDb(am: AudioManager, idx: Int, dev: Int): Double =
        runCatching { am.getStreamVolumeDb(AudioManager.STREAM_MUSIC, idx, dev).toDouble() }.getOrDefault(Double.NaN).let {
            if (it.isNaN() || it.isInfinite()) { val mx = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1); if (idx <= 0) -60.0 else 40 * log10(idx.toDouble() / mx) } else it.coerceAtLeast(-60.0) }

    /** Вызывать из звукового потока петли на каждый блок ДО обработки: меряет, учится, возвращает множитель. */
    fun block(buf: FloatArray, n: Int, am: AudioManager?, at: AudioTrack?): Float {
        val p = Engine.p; val now = System.currentTimeMillis()
        var e = 0.0; for (i in 0 until n * 2) e += buf[i] * buf[i]
        acc += e; accN += n * 2
        if (now - accT >= 100) { val db = if (acc <= 1e-14 * accN) -140.0 else 10 * log10(acc / accN); hist.addLast(now to db); while (hist.isNotEmpty() && now - hist.first().first > 3000) hist.removeFirst(); acc = 0.0; accN = 0; accT = now }
        if (am != null && now - pollT > 250) {
            pollT = now
            val dev = runCatching { at?.routedDevice?.type }.getOrNull() ?: android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            val idx = am.getStreamVolume(AudioManager.STREAM_MUSIC); val vdb = idxDb(am, idx, dev); volDb = vdb
            if (lastIdx >= 0 && idx != lastIdx && pend == null) {
                val before = hist.filter { now - it.first in 300..1500 }.map { it.second }.sorted().let { if (it.isEmpty()) -140.0 else it[it.size / 2] }
                pend = Triple(now, before, vdb - lastVolDb)
            }
            lastIdx = idx; lastVolDb = vdb
        }
        pend?.let { (t, before, dv) ->
            if (now - t > 1400) {
                pend = null
                val after = hist.filter { it.first - t in 300..1400 }.map { it.second }.sorted().let { if (it.isEmpty()) -140.0 else it[it.size / 2] }
                if (abs(dv) >= 2.5 && before > -60 && after > -70) {
                    val r = (after - before) / dv
                    val vote = if (r > 0.6) 1 else if (abs(r) < 0.3) -1 else 0
                    if (vote != 0) { p.loopVolEv = (p.loopVolEv + vote).coerceIn(-3, 3); if (p.loopVolEv >= 2) p.loopVolPost = 1 else if (p.loopVolEv <= -2) p.loopVolPost = 0 }
                    note = String.format("громкость %+.1f дБ → в петле %+.1f дБ", dv, after - before)
                }
            }
        }
        val on = when (p.loopVolMode) { "on" -> true; "off" -> false; else -> p.loopVolPost == 1 }
        val want = if (on) (-volDb).coerceIn(0.0, 36.0) else 0.0
        gainDb += (want - gainDb) * 0.2
        // плавно внутри блока — без ступенек
        val g1 = 10.0.pow(gainDb / 20).toFloat(); val g0 = lastLin
        if (g0 != 1f || g1 != 1f) for (i in 0 until n) { val g = g0 + (g1 - g0) * (i + 1) / n; buf[2 * i] *= g; buf[2 * i + 1] *= g }
        lastLin = g1
        return g1
    }
    private var lastLin = 1f
    fun reset() { lastIdx = -1; pend = null; hist.clear(); gainDb = 0.0; lastLin = 1f }
}
