package app.carsound

import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.log10

/**
 * Обработка каналов (EQ, буст баса, компрессор, лимитер канала) вместе с чипом: чип этого не умеет — делает приложение,
 * и в «DSP магнитолы + Shizuku» (движок, 2 канала: Л = ПЛ, П = ПП), и в «Прямом» (эффект Android по сторонам), и в 4 каналах.
 */
@RunWith(RobolectricTestRunner::class)
class ChanProcTest {
    private val fs = 48000.0
    private fun lv(y: FloatArray, c: Int, k: Int): Double { var e = 0.0; var n = 0; for (i in 4800 until y.size / k) { e += y[k * i + c].toDouble() * y[k * i + c]; n++ }; return 10 * log10(e / n + 1e-30) }
    private fun run2(p: Params, hz: Double): DoubleArray { Out.quadActive = false; val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, true)
        val n = 9600; val b = FloatArray(n * 2) { (0.2 * Math.sin(2 * Math.PI * hz * (it / 2) / fs)).toFloat() }; pr.process(b, n); return doubleArrayOf(lv(b, 0, 2), lv(b, 1, 2)) }
    private fun run4(p: Params, hz: Double): DoubleArray { Out.quadActive = true; val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, true)
        val n = 9600; val b = FloatArray(n * 2) { (0.2 * Math.sin(2 * Math.PI * hz * (it / 2) / fs)).toFloat() }; val q = FloatArray(n * 4); pr.process(b, n, q); Out.quadActive = false; return DoubleArray(4) { lv(q, it, 4) } }
    private fun base(ak: Boolean) = Params().apply { comp.on = false; lim.on = false; preGain = 0.0; sceneOn = true; matrix4 = false; huDelay = ak; huChip = if (ak) setOf("lvl", "inv", "hp", "lp", "eq", "bb", "ld", "dly") else emptySet() }

    @Test fun chanEqWithChip() {
        val a = org.robolectric.RuntimeEnvironment.getApplication(); Engine.init(a); val fails = ArrayList<String>()
        try {
            for (ak in listOf(true, false)) { Ak7604.on = ak; val who = if (ak) "с AK7604" else "без чипа"
                // EQ канала ПЛ +6 дБ на 1 кГц: в 2 каналах левый громче правого на ~6 дБ (чип EQ каналов не умеет — делает движок)
                val p = base(ak).apply { outCh = 2 }; p.corners[0].eq[5] = 6.0; val r = run2(p, 1000.0); val d = r[0] - r[1]
                if (d < 4.5 || d > 7.0) fails.add("$who, 2 канала: EQ канала ПЛ не сработал (Л−П ${"%.1f".format(d)} дБ)")
                // буст баса канала ПП +6 (полка до 60 Гц) на 40 Гц
                val p2 = base(ak).apply { outCh = 2 }; p2.corners[1].bb = 6.0; p2.corners[1].bbHz = 60.0; val r2 = run2(p2, 40.0); val d2 = r2[1] - r2[0]
                if (d2 < 3.5) fails.add("$who, 2 канала: буст баса канала ПП не сработал (П−Л ${"%.1f".format(d2)} дБ)")
                // лимитер канала ПЛ −10 дБFS: громкий синус (−14 дБ RMS ≈ −11 дБ пик… до −6) — левый ниже правого
                val p3 = base(ak).apply { outCh = 2 }; p3.corners[0].lOn = true; p3.corners[0].lCeil = -20.0; val r3 = run2(p3, 200.0); val d3 = r3[1] - r3[0]
                if (d3 < 1.0) fails.add("$who, 2 канала: лимитер канала ПЛ не сработал (П−Л ${"%.1f".format(d3)} дБ)")
                // 4 канала: EQ канала ЗП
                val p4 = base(ak).apply { outCh = 4 }; p4.corners[3].eq[5] = 6.0; val r4 = run4(p4, 1000.0); val d4 = r4[3] - r4[2]
                if (d4 < 4.5 || d4 > 7.0) fails.add("$who, 4 канала: EQ канала ЗП не сработал (ЗП−ЗЛ ${"%.1f".format(d4)} дБ)")
                // «Прямое» (эффект Android по сторонам): EQ ПЛ и буст баса ПП — в кривой стороны
                val pd = base(ak).apply { outCh = 2; direct = true }; pd.corners[0].eq[5] = 6.0; pd.corners[1].bb = 6.0; pd.corners[1].bbHz = 60.0
                val side = SessionFx::class.java.getDeclaredMethod("sideCurve", Params::class.java, Int::class.javaPrimitiveType).apply { isAccessible = true }
                val l = side.invoke(SessionFx, pd, 0) as DoubleArray; val rr = side.invoke(SessionFx, pd, 1) as DoubleArray
                if (l[17] < 4.0) fails.add("$who, Прямое: EQ канала ПЛ не в эффекте Android (${"%.1f".format(l[17])} дБ на 1 кГц)")
                if (rr[3] < 4.0) fails.add("$who, Прямое: буст баса ПП не в эффекте Android (${"%.1f".format(rr[3])} дБ на 40 Гц)") }
        } finally { Ak7604.on = false; Out.quadActive = false }
        fails.forEach { println("✘ $it") }; assertTrue("нарушений: ${fails.size}", fails.isEmpty())
    }

    /** Topway (чип только EQ) и DSP с ещё не выученными задержками: задержки каналов делает движок; чип умеет задержки — только чип. */
    @Test fun delaysWhoDoes() {
        val a = org.robolectric.RuntimeEnvironment.getApplication(); Engine.init(a)
        fun at(dly: Boolean): List<Int> { val p = Params().apply { comp.on = false; lim.on = false; preGain = 0.0; sceneOn = true; huDelay = true; huChip = setOf("eq"); huDly = dly; outCh = 4; matrix4 = false }
            for (i in 0..3) p.corners[i].ms = i.toDouble()
            Out.quadActive = true; val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, false)
            val n = 4800; val buf = FloatArray(n * 2); buf[0] = 1f; buf[1] = 1f; val q = FloatArray(n * 4); pr.process(buf, n, q); Out.quadActive = false
            return (0..3).map { c -> (0 until n).maxByOrNull { kotlin.math.abs(q[4 * it + c]) }!! } }
        val eng = at(false); val chip = at(true); println("задержки движком: $eng · чипом: $chip")
        assertTrue("Topway: задержки делает движок $eng", eng == listOf(0, 48, 96, 144))
        assertTrue("чип с задержками: движок их не повторяет $chip", chip.all { it == chip[0] })
    }
}
