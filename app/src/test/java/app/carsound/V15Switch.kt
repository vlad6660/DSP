package app.carsound

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.*

/** Переходы: одна и та же смена настроек на ходу в 1.0.15 и сейчас. Щелчок — всплеск 2-й разности на чистом синусе;
 *  провал/выброс — громкость окнами 10 мс в момент перехода против уровня до и после. */
@RunWith(RobolectricTestRunner::class)
class V15Switch {
    private val fs = 48000.0
    private val out = StringBuilder()
    private fun base(): Params { val p = Params(); p.fromJson(p.toJson()); return p }
    private fun scen(name: String, setA: (Params) -> Unit, setB: (Params) -> Unit) {
        for (dir in 0..1) {
            Procs.volDb = -20.0; Processor.agAllowed = true; Out.quadActive = false
            val p = base(); (if (dir == 0) setA else setB)(p)
            val pr = Processor(fs).apply { syncComp = true; configure(p, true) }
            val blk = 256; val nb = (2.0 * fs / blk).toInt(); val sw = nb / 2
            val y = FloatArray(nb * blk); var ph = 0.0; val b = FloatArray(blk * 2)
            for (k in 0 until nb) {
                if (k == sw) { (if (dir == 0) setB else setA)(p); pr.configure(p, true) }
                for (i in 0 until blk) { ph += 2 * PI * 200 / fs; val s = (0.25 * sin(ph)).toFloat(); b[2 * i] = s; b[2 * i + 1] = s }
                pr.process(b, blk); for (i in 0 until blk) y[k * blk + i] = b[2 * i]
            }
            val s0 = sw * blk; val pre = (s0 - 12000) until s0; val post = (s0 + 24000) until (s0 + 36000); val tr = s0 until (s0 + 24000)
            fun d2(i: Int): Double = abs(y[i] - 2.0 * y[i - 1] + y[i - 2])
            val bd = max(pre.maxOf { d2(it) }, post.maxOf { d2(it) }); val td = tr.maxOf { d2(it) }
            fun rmsDb(a: Int) = 10 * log10(max(1e-12, (a until a + 480).sumOf { y[it].toDouble() * y[it] } / 480))
            val lPre = rmsDb(s0 - 4800); val lPost = rmsDb(s0 + 30000)
            var lo = 99.0; var hi = -99.0; var a = s0; while (a + 480 <= s0 + 24000) { val l = rmsDb(a); lo = min(lo, l); hi = max(hi, l); a += 240 }
            run { val im = tr.maxByOrNull { d2(it) }!!; out.append("   [в ${(im - s0)} сэмпл.: " + (im - 4..im + 3).joinToString(" ") { String.format(java.util.Locale.US, "%.3f", y[it]) } + "]\n") }
            out.append(String.format(java.util.Locale.US, "%-28s %s  щелчок ×%5.1f  провал %6.1f дБ  выброс %+5.1f дБ  итог %+5.1f дБ\n", name, if (dir == 0) "вкл " else "выкл",
                td / max(bd, 1e-9), lo - min(lPre, lPost), hi - max(lPre, lPost), lPost - lPre))
        }
    }
    @Test fun switches() {
        scen("Компрессор", { it.comp.on = false }, { it.comp.on = true })
        scen("Лимитер", { it.lim.on = false }, { it.lim.on = true })
        scen("«Бас»", { it.bass.on = false }, { it.bass.on = true })
        scen("Loudness 100→150%", { it.smartLoudAmt = 1.0 }, { it.smartLoud = true; it.smartLoudAmt = 1.5 })
        scen("Бас-буст", { it.bbOn = false }, { it.bbOn = true; it.bbDb = 6.0 })
        scen("Линейная фаза", { it.eqLin = false; it.userN[3] = 4.0 }, { it.eqLin = true; it.userN[3] = 4.0 })
        scen("EQ пресет (+6 низ)", { for (i in it.userN.indices) it.userN[i] = 0.0 }, { for (i in it.userN.indices) it.userN[i] = if (i < 8) 6.0 else 0.0 })
        scen("Тембр", { it.toneOn = false }, { it.toneOn = true; it.tone[0] = 4.0; it.tone[3] = 3.0 })
        scen("Матрица 4→2", { it.matrix4 = false }, { it.matrix4 = true })
        scen("Сцена вкл/выкл", { it.sceneOn = false }, { it.sceneOn = true })
        scen("Задержки (тащу слушателя)", { it.corners[0].ms = 0.0 }, { it.corners[0].ms = 2.4; it.corners[2].ms = 3.0 })
        scen("DSP магнитолы ↔ движок", { it.huDelay = false; it.corners[0].ms = 1.5 }, { it.huDelay = true; it.corners[0].ms = 1.5 })
        scen("Наушники ↔ машина", { it.listen = "car" }, { it.listen = "hp" })
        java.io.File("/tmp/cmp/sw_last.txt").writeText(out.toString())
    }
}
