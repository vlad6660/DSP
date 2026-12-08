package app.carsound

import org.junit.Test
import kotlin.math.*

/** Насколько реально слышно каждую функцию: шум как музыка, настройки по умолчанию (компрессор, лимитер, «громкость как у оригинала» — как у пользователя). */
class EffectAudit {
    private val fs = 48000.0
    var amp = 0.18
    private fun noise(n: Int): FloatArray { val r = java.util.Random(7); val b = FloatArray(n * 2); var p0 = 0.0; var p1 = 0.0; var p2 = 0.0
        for (k in 0 until n) { val w = r.nextGaussian(); p0 = 0.997 * p0 + 0.03 * w; p1 = 0.96 * p1 + 0.08 * w; p2 = 0.6 * p2 + 0.2 * w   // розоватый: как музыка, низа больше
            val s = (amp * (p0 + p1 + p2 + 0.05 * w)).toFloat(); b[2 * k] = s; b[2 * k + 1] = s }; return b }
    private fun bands(p: Params, vol: Double): DoubleArray {
        Procs.volDb = vol
        val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, true)
        val n = 48000 * 4; val buf = noise(n); val blk = 960
        var i = 0; while (i < n) { val m = minOf(blk, n - i); val t = buf.copyOfRange(2 * i, 2 * (i + m)); pr.process(t, m); System.arraycopy(t, 0, buf, 2 * i, 2 * m); i += m }
        return doubleArrayOf(60.0, 250.0, 1000.0, 4000.0, 10000.0).map { f -> val bp = Biquad().apply { pass(fs, f, 4.0, false) }; val bq = Biquad().apply { pass(fs, f, 4.0, true) }
            // полоса ~1/3 октавы: ФНЧ+ФВЧ с высокой добротностью
            var e = 0.0; for (k in n / 2 until n) { val v = bq.process(bp.process(buf[2 * k].toDouble())); e += v * v }; 10 * log10(e / (n / 2) + 1e-20) }.toDoubleArray()
    }
    @Test fun audit() {
        val names = arrayOf("60", "250", "1k", "4k", "10k")
        fun base() = Params()
        val ref = bands(base(), -20.0)
        fun show(t: String, p: Params, vol: Double = -20.0) { val b = bands(p, vol); println(String.format("%-38s", t) + names.indices.joinToString("  ") { names[it] + " " + String.format("%+5.1f", b[it] - ref[it]) } + String.format("   лимитер −%.1f", Procs.limCut)) }
        println("Дефолт: comp=${base().comp.on} lim=${base().lim.on} autoGain=${base().autoGain} smartLoud=${base().smartLoud} toneSoft=${base().toneSoft}")
        val i1k = ISO31.indexOfFirst { abs(it - 1000.0) < 1 }; val i63 = ISO31.indexOfFirst { abs(it - 63.0) < 1 }
        show("EQ 1k +6", base().apply { userN[i1k] = 6.0 })
        show("EQ 1k +6 (autoGain off)", base().apply { userN[i1k] = 6.0; autoGain = false })
        show("EQ 63 +6", base().apply { userN[i63] = 6.0 })
        show("EQ 63 +6 (autoGain off)", base().apply { userN[i63] = 6.0; autoGain = false })
        show("Тембр бас +6", base().apply { toneOn = true; tone[0] = 6.0 })
        show("Тембр бас +6 (мягкость 0)", base().apply { toneOn = true; tone[0] = 6.0; toneSoft = 0.0 })
        show("Тембр верх +6", base().apply { toneOn = true; tone[3] = 6.0 })
        show("Тонкомп. vol −30 (vs −20)", base(), -30.0)
        show("Loudness постоянно +6", base().apply { ldBase = 6.0 })
        show("Бас-буст 60 +6", base().apply { bbOn = true; bbHz = 60.0; bbDb = 6.0; bbSmart = false })
        show("Бас-буст 60 +6 (autoGain off)", base().apply { bbOn = true; bbHz = 60.0; bbDb = 6.0; bbSmart = false; autoGain = false })
        show("«Бас» soft (обволакивающий)", base().apply { BassPresets.apply(bass, "soft") })
        show("«Бас» pump", base().apply { BassPresets.apply(bass, "pump") })
        show("«Бас» deep", base().apply { BassPresets.apply(bass, "deep") })
        show("Пресет Рок", base().apply { MasterPresets.apply(this, "rock") })
        show("Пресет Бас", base().apply { MasterPresets.apply(this, "bass") })
        show("Пресет Тяжёлый рок", base().apply { MasterPresets.apply(this, "heavy") })
        show("Пресет Резкие удары", base().apply { MasterPresets.apply(this, "hits") })
        show("Loudness Как на магнитоле", base().apply { smartLoud = true; smartLoudAmt = 0.0; ldBase = 6.0 })
        Procs.keepDb = 10.0   // петля «после громкости», громкость магнитолы ~−20 дБ: 10 дБ места даёт сама громкость
        show("Бас + место от громкости", base().apply { MasterPresets.apply(this, "bass") })
        show("Объёмно+Рок + место", base().apply { MasterPresets.apply(this, "full"); MasterPresets.add(this, "rock") })
        Procs.keepDb = 0.0
        show("Пресет Драйв", base().apply { MasterPresets.apply(this, "drive") })
        show("Пресет Рок без запаса", base().apply { MasterPresets.apply(this, "rock"); dynHead = 0.0 })
        val b0 = noise(48000); var pk = 0.0; var e = 0.0; for (v in b0) { pk = max(pk, abs(v.toDouble())); e += v * v.toDouble() }; println("тихий сигнал: пик ${20 * log10(pk)} дБ, RMS ${10 * log10(e / b0.size)} дБ")
    }
    /** Тишина → резкий удар (бас+бочка+гитары) → тишина → ещё резче: пик на выходе не выше потолка, звук не пропадает. */
    @Test fun hits() {
        for (id in listOf("hits", "heavy", "rock", "spl")) {
            val p = Params().apply { MasterPresets.apply(this, id) }; Procs.volDb = -10.0
            val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, true)
            val n = 48000 * 6; val b = FloatArray(n * 2); val r = java.util.Random(3)
            for (k in 0 until n) { val t = k / fs; val on = (t in 1.0..1.6) || (t in 3.0..3.8); val a = if (t > 3.0) 0.98 else 0.7
                val v = if (on) a * (0.6 * sin(2 * PI * 55 * t) + 0.25 * sin(2 * PI * 110 * t) + 0.15 * r.nextGaussian()) else 0.0
                b[2 * k] = v.toFloat(); b[2 * k + 1] = v.toFloat() }
            var i = 0; while (i < n) { val m = minOf(960, n - i); val t = b.copyOfRange(2 * i, 2 * (i + m)); pr.process(t, m); System.arraycopy(t, 0, b, 2 * i, 2 * m); i += m }
            var pk = 0.0; var e1 = 0.0; var e2 = 0.0
            for (k in 0 until n) { val v = abs(b[2 * k].toDouble()); pk = max(pk, v); val t = k / fs; if (t in 1.1..1.5) e1 += v * v; if (t in 3.1..3.7) e2 += v * v }
            println(String.format("УДАРЫ %-6s пик %.2f дБ · удар1 %.1f дБ · удар2 %.1f дБ", id, 20 * log10(pk), 10 * log10(e1 / (0.4 * fs)), 10 * log10(e2 / (0.6 * fs))))
            org.junit.Assert.assertTrue("$id: перегруз", pk <= 1.0)
        }
    }
    @Test fun auditHot() {
        // как настоящая мастеренная музыка: пики у 0 дБ
        val b0 = noise(48000); var pk = 0.0; for (v in b0) pk = max(pk, abs(v.toDouble())); amp = 0.18 / pk * 0.95
        println("ГОРЯЧИЙ сигнал (пики −0,5 дБ):"); audit()
    }
}
