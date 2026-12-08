package app.carsound

import org.junit.Test
import org.junit.Assert.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.math.*

/**
 * Ручное переключение трека: трек А (громкий) → пауза (0…900 мс, как у плееров при «⏭») → трек Б (громкий).
 * Меряем начало трека Б: насколько оно громче, чем Б через 1–3 с («скачок», пока компрессоры/нормализация не подхватили),
 * и щелчок на стыке (всплеск верхов > 6 кГц к обычному уровню верхов трека Б). Итог — /tmp/trackswitch.txt.
 */
@RunWith(RobolectricTestRunner::class)
class TrackSwitchTest {
    private val fs = 48000.0
    private fun song(sec: Double, seed: Long, gain: Double): Array<FloatArray> { val n = (fs * sec).toInt(); val r = java.util.Random(seed)
        val lp = Biquad().apply { pass(fs, 3000.0, 0.7071, false) }; val o = Array(2) { FloatArray(n) }; var ph = 0.0
        for (k in 0 until n) { val t = k / fs; val beat = 60.0 / (120 + seed % 20); val tb = t % beat; ph += 2 * PI * (45.0 + 8 * (seed % 3)) / fs
            val x = sin(ph) * exp(-tb * 2.0) * 0.8 + exp(-tb * 30) * sin(2 * PI * 60 * tb) * 0.6 + lp.process(r.nextGaussian()) * 0.25
            val y = (tanh(x * 1.4) / tanh(1.4) * 0.95 * gain).toFloat(); o[0][k] = y; o[1][k] = y * 0.97f }
        return o }
    private fun join(a: Array<FloatArray>, gapMs: Int, b: Array<FloatArray>, fadeA: Int): Pair<Array<FloatArray>, Int> {
        val g = (fs * gapMs / 1000).toInt(); val n = a[0].size + g + b[0].size; val o = Array(2) { FloatArray(n) }
        for (c in 0..1) { for (k in a[0].indices) { val f = if (k >= a[0].size - fadeA) (a[0].size - k).toFloat() / fadeA else 1f; o[c][k] = a[c][k] * f }
            System.arraycopy(b[c], 0, o[c], a[0].size + g, b[0].size) }
        return o to (a[0].size + g) }
    private fun run(p: Params, s: Array<FloatArray>): FloatArray { Processor.agAllowed = true; Procs.volDb = -10.0
        val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, true); val n = s[0].size; val out = FloatArray(n)
        var i = 0; while (i < n) { val m = minOf(480, n - i); val c = FloatArray(2 * m); for (k in 0 until m) { c[2 * k] = s[0][i + k]; c[2 * k + 1] = s[1][i + k] }; pr.process(c, m); for (k in 0 until m) out[i + k] = c[2 * k]; i += m }
        return out }
    private fun rmsDb(x: FloatArray, a: Int, b: Int): Double { var e = 0.0; for (k in a until b) e += x[k].toDouble().pow(2); return 10 * log10(e / (b - a) + 1e-20) }
    /** скачок: самое громкое окно 20 мс в первые 0,4 с трека Б против медианы окон через 1–3 с */
    private fun jump(x: FloatArray, at: Int): Double { val w = (fs * 0.02).toInt()
        val head = (0 until 20).map { rmsDb(x, at + it * w, at + (it + 1) * w) }.max()
        val steady = (0 until 100).map { rmsDb(x, at + (fs * 1).toInt() + it * w, at + (fs * 1).toInt() + (it + 1) * w) }.sorted()
        return head - steady[85] }   // к громким местам установившегося звука (85-й перцентиль) — удары бочки не в счёт
    /** щелчок: пик верхов (> 6 кГц) в ±15 мс у стыка к 99-му перцентилю верхов трека Б */
    private fun click(x: FloatArray, at: Int): Double { val h1 = Biquad().apply { pass(fs, 6000.0, 0.7071, true) }; val h2 = Biquad().apply { pass(fs, 6000.0, 0.7071, true) }
        val y = DoubleArray(x.size) { abs(h2.process(h1.process(x[it].toDouble()))) }; val w = (fs * 0.015).toInt()
        val jn = (at - w until at + w).maxOf { y[it] }; val ref = (at + (fs * 1).toInt() until at + (fs * 3).toInt()).map { y[it] }.sorted()
        return 20 * log10(jn / (ref[(ref.size * 0.99).toInt()] + 1e-12)) }

    @Test fun switch() {
        val sb = StringBuilder(); val was = CeilMode.soft
        try {
            for (soft in listOf(true, false)) { CeilMode.soft = soft
                val cases = listOf<Pair<String, () -> Params>>(
                    "по умолчанию" to { Params() },
                    "Фонк (мастер)" to { Params().also { MasterPresets.mix(it, listOf("phonk")) } },
                    "Рэп + Бас (мастер)" to { Params().also { MasterPresets.mix(it, listOf("rap", "bass")) } },
                    "Город (компрессор)" to { Params().also { MasterPresets.mix(it, listOf("city")) } },
                    "ИИ Фонк" to { AiPresets.build(Params(), "ai_phonk", null)!! },
                    "ИИ Трасса 110+" to { AiPresets.build(Params(), "ai_highway", null)!! },
                    "Одинаковая громкость" to { Params().also { it.normOn = true } },
                    "Фонк + одинак. громкость" to { Params().also { MasterPresets.mix(it, listOf("phonk")); it.normOn = true } })
                for ((name, mk) in cases) for (gap in listOf(0, 60, 250, 900)) {
                    // трек А тихий (−9 дБ) или громкий, трек Б громкий: самый неудобный случай — после тихого громкий
                    for (aGain in listOf(1.0, 0.35)) {
                        val (s, at) = join(song(12.0, 11, aGain), gap, song(4.0, 23, 1.0), if (gap == 0) 0 else (fs * 0.004).toInt())
                        val o = run(mk(), s); val j = jump(o, at); val c = click(o, at)
                        val l = String.format("%s %-26s пауза %3d мс, А %s → Б: скачок %+5.1f дБ, щелчок %+5.1f дБ", if (soft) "мягк" else "обыч", name, gap, if (aGain < 1) "тихий " else "громк.", j, c)
                        println(l); sb.append(l).append('\n')
                        File("/tmp/trackswitch.txt").writeText(sb.toString()) } } }
        } finally { CeilMode.soft = was }
    }

    @Test fun probe() { val was = CeilMode.soft; CeilMode.soft = true; val sb = StringBuilder()
        try { val (s, at) = join(song(12.0, 11, 1.0), 250, song(4.0, 23, 1.0), (fs * 0.004).toInt())
            val v = listOf<Pair<String, (Params) -> Unit>>("как есть" to {}, "без компрессора" to { it.comp.on = false }, "без Loudness" to { it.smartLoud = false; it.ldBase = 0.0 },
                "EQ ровно" to { it.userN.fill(0.0) }, "без лимитера низа" to { it.lim.bassFirst = false }, "лимитер выкл" to { it.lim.on = false }, "без авто-громкости" to { it.autoGain = false })
            for ((n, f) in v) { val p = AiPresets.build(Params(), "ai_highway", null)!!; f(p); val o = run(p, s)
                // где именно всплеск: время пика верхов от стыка
                val h1 = Biquad().apply { pass(fs, 6000.0, 0.7071, true) }; val h2 = Biquad().apply { pass(fs, 6000.0, 0.7071, true) }
                val y = DoubleArray(o.size) { abs(h2.process(h1.process(o[it].toDouble()))) }; val w = (fs * 0.015).toInt(); var bi = at - w; for (k in at - w until at + w) if (y[k] > y[bi]) bi = k
                val l = String.format("%-20s щелчок %+5.1f дБ, пик через %+5.1f мс, вход там %.3f выход %.3f", n, click(o, at), (bi - at) * 1000 / fs, s[0][bi], o[bi]); println(l); sb.append(l).append('\n') }
        } finally { CeilMode.soft = was }
        File("/tmp/probe.txt").writeText(sb.toString()) }

    @Test fun trace() { val was = CeilMode.soft; CeilMode.soft = true; val sb = StringBuilder()
        try { val (s, at) = join(song(12.0, 11, 1.0), 250, song(4.0, 23, 1.0), (fs * 0.004).toInt())
            val p = AiPresets.build(Params(), "ai_highway", null)!!; Processor.agAllowed = true; Procs.volDb = -10.0
            val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, true); val n = s[0].size
            var i = 0; while (i < n) { val m = minOf(240, n - i); val c = FloatArray(2 * m); var pk = 0f; var pi = 0f
                for (k in 0 until m) { c[2 * k] = s[0][i + k]; c[2 * k + 1] = s[1][i + k]; pi = max(pi, abs(c[2 * k])) }; pr.process(c, m); for (k in 0 until m) pk = max(pk, abs(c[2 * k]))
                if (i > at - 6000 && i < at + 24000) sb.append(String.format("%+6.1f мс вход %.3f выход %.3f сжатие %4.1f лим %4.1f\n", (i - at) * 1000 / fs, pi, pk, pr.comp.reduction, -20 * log10(pr.lim.lastG)))
                i += m }
        } finally { CeilMode.soft = was }
        File("/tmp/trace.txt").writeText(sb.toString()) }
}
