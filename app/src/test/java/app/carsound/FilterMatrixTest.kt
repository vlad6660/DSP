package app.carsound

import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * ФВЧ и ФНЧ каналов — во всех режимах и с любым DSP магнитолы: каждый фильтр каждого канала делает ровно один исполнитель
 * (чип, движок или эффект Android), не два и не ноль. Чипы: AK7604 (все каналы), выученный DSP со всеми каналами, выученный
 * только с передними (у задних фильтр — приложение), выученный только ФВЧ (ФНЧ — приложение), Topway (только EQ), FYT (уровни), без чипа.
 * Движок проверяется по звуку (4 канала: синус 40 Гц под ФВЧ 80 Гц, 10 кГц под ФНЧ 3 кГц), эффект Android — по его кривой стороны.
 */
@RunWith(RobolectricTestRunner::class)
class FilterMatrixTest {
    private val fs = 48000.0
    private fun lvl(q: FloatArray, c: Int, from: Int): Double { var e = 0.0; var n = 0; for (i in from until q.size / 4) { e += q[4 * i + c].toDouble() * q[4 * i + c]; n++ }; return 10 * log10(e / n + 1e-30) }
    private fun eng(p: Params, hz: Double): DoubleArray { Out.quadActive = true
        val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, true); val n = 9600; val buf = FloatArray(n * 2) { (0.25 * Math.sin(2 * Math.PI * hz * (it / 2) / fs)).toFloat() }; val q = FloatArray(n * 4)
        pr.process(buf, n, q); Out.quadActive = false; return DoubleArray(4) { lvl(q, it, 4800) } }
    data class Chip(val name: String, val ak: Boolean, val kinds: Set<String>)
    private val chips = listOf(Chip("AK7604", true, setOf("lvl", "inv", "hp", "lp", "eq", "bb", "ld")),
        Chip("выученный, все каналы", false, setOf("hp", "lp", "lvl") + (0..3).flatMap { listOf("hp:$it", "lp:$it", "lvl:$it") }),
        Chip("выученный, только передние", false, setOf("hp", "lp", "hp:0", "hp:1", "lp:0", "lp:1")),
        Chip("выученный, только ФВЧ", false, setOf("hp", "hp:0", "hp:1", "hp:2", "hp:3")),
        Chip("Topway (EQ)", false, setOf("eq")), Chip("FYT (уровни)", false, setOf("lvl")), Chip("без чипа", false, emptySet()))

    @Test fun everyFilterOnce() {
        val a = org.robolectric.RuntimeEnvironment.getApplication(); Engine.init(a)
        val side = SessionFx::class.java.getDeclaredMethod("sideCurve", Params::class.java, Int::class.javaPrimitiveType).apply { isAccessible = true }
        val fails = ArrayList<String>(); var n = 0
        try {
            for (ch in chips) for (direct in listOf(false, true)) {
                Ak7604.on = ch.ak
                val p = Params().apply { comp.on = false; lim.on = false; preGain = 0.0; sceneOn = true; huDelay = ch.ak || ch.kinds.isNotEmpty(); huChip = ch.kinds; this.direct = direct; outCh = 4; matrix4 = false }
                for (i in 0..3) { p.corners[i].hp = 80.0; p.corners[i].hpSl = 24; p.corners[i].lp = if (i >= 2) 3000.0 else 0.0; p.corners[i].lpSl = 24 }
                val ref = Params().apply { comp.on = false; lim.on = false; preGain = 0.0; sceneOn = true; huDelay = p.huDelay; huChip = p.huChip; this.direct = direct; outCh = 4; matrix4 = false }   // те же настройки, но без фильтров
                val e40 = eng(p, 40.0); val r40 = eng(ref, 40.0); val e10 = eng(p, 10000.0); val r10 = eng(ref, 10000.0)
                for (i in 0..3) { n++
                    val tag = "${ch.name} · ${if (direct) "Прямое" else "движок"} · ${DspLearn.CH[i]}"
                    // движок: ФВЧ 80 Гц на 40 Гц — минус ~20 дБ (24 дБ/окт), если его не делает чип; иначе как без фильтра
                    val engHp = r40[i] - e40[i] > 10; val chipHp = p.chipDoes("hp", i)
                    if (engHp == chipHp) fails.add("$tag: ФВЧ ${if (chipHp) "и чип, и движок" else "никто"} (движок ${"%.1f".format(r40[i] - e40[i])} дБ)")
                    if (i >= 2) { val engLp = r10[i] - e10[i] > 10; val chipLp = p.chipDoes("lp", i)
                        if (engLp == chipLp) fails.add("$tag: ФНЧ ${if (chipLp) "и чип, и движок" else "никто"} (движок ${"%.1f".format(r10[i] - e10[i])} дБ)") }
                    // эффект Android (стороны ПЛ/ПП в 2 каналах): фильтр в кривой, только если его не делает чип
                    if (i < 2) { p.outCh = 2; val c = side.invoke(SessionFx, p, i) as DoubleArray; p.outCh = 4; val a40 = c[3]   // 40 Гц
                        if ((a40 < -6) == chipHp) fails.add("$tag: эффект Android ${if (chipHp) "повторяет ФВЧ чипа" else "не делает ФВЧ"} (${"%.1f".format(a40)} дБ)") } }
                // нужен ли движок: в 4 каналах фильтр, который не делает чип, без движка не сделает никто
                val needs = p.chanNeedsEngine(); val any = (0..3).any { !p.chipDoes("hp", it) || (it >= 2 && !p.chipDoes("lp", it)) }
                if (needs != any) fails.add("${ch.name} · ${if (direct) "Прямое" else "движок"}: «нужен движок» = $needs, а фильтры приложения: $any")
            }
        } finally { Ak7604.on = false; Out.quadActive = false }
        println("каналов проверено: $n"); fails.take(30).forEach { println("✘ $it") }
        assertTrue("нарушений: ${fails.size}", fails.isEmpty())
    }
}
