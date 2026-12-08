package app.carsound

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.*

@RunWith(RobolectricTestRunner::class)
class ChipHeadTest {
    private fun base() = Params().also { it.fromJson(it.toJson()) }
    private fun rms(y: FloatArray, from: Int): Double { var e = 0.0; for (i in from until y.size) e += y[i] * y[i].toDouble(); return 10 * log10(e / (y.size - from)) }
    private fun run(p: Params, x: FloatArray, pre: Double? = null): FloatArray { Processor.agAllowed = true; Out.quadActive = false
        val pr = Processor(48000.0).apply { syncComp = true; configure(p, true, null) }; pre?.let { pr.presetNorm(it) }
        val y = x.copyOf(); val b = FloatArray(512); var i = 0; while (i < y.size / 2) { val m = min(256, y.size / 2 - i); System.arraycopy(y, 2 * i, b, 0, 2 * m); pr.process(b, m); System.arraycopy(b, 0, y, 2 * i, 2 * m); i += m }; return y }

    /** Запас под EQ чипа: выкл — 0; вкл — ровно самый большой подъём; без чипа — не работает. */
    @Test fun chipHeadroom() {
        val p = base(); p.userN[10] = 6.0
        assertEquals(0.0, p.chipHeadDb(), 1e-9)                          // чипа нет
        p.eqChip = true; p.huDelay = true; p.huChip = setOf("eq")
        assertEquals(0.0, p.chipHeadDb(), 1e-9)                          // выключатель выкл — звук не тише
        p.chipHead = true
        val b = p.chipBoostDb(); println("подъём в чипе $b дБ"); assertTrue(b > 5.0 && b < 7.0); assertEquals(-b, p.headDb(), 1e-9)
        p.chipFx = true; p.huChip = setOf("eq", "bb"); p.bbOn = true; p.bbDb = 6.0; assertTrue(p.chipBoostDb() > b + 3)
        // сохранение
        val q = base(); q.fromJson(p.toJson()); assertTrue(q.chipHead)
        // в движке: звук в чип тише ровно на подъём (EQ движок не повторяет)
        p.bbOn = false; p.huChip = setOf("eq"); p.smartLoud = false; p.lim.on = false; p.comp.on = false
        val x = FloatArray(48000 * 2) { (0.1 * sin(2 * PI * 1000 * (it / 2) / 48000.0)).toFloat() }
        p.chipHead = false; val y0 = run(p, x); p.chipHead = true; val y1 = run(p, x)
        val d = rms(y1, 48000) - rms(y0, 48000); println("в чип: $d дБ"); assertEquals(-p.chipBoostDb(), d, 0.3)
    }

    /** Встроенный плеер: громкость трека известна — с первой секунды нужный уровень, без подводки. */
    @Test fun presetNormFromStart() {
        val p = base(); p.normOn = true; p.normTarget = -16.0; p.lim.on = false; p.comp.on = false; p.smartLoud = false; p.bbOn = false
        val a = 0.03; val x = FloatArray(48000 * 2 * 2) { (a * sin(2 * PI * 1000 * (it / 2) / 48000.0)).toFloat() }
        val y = run(p, x, pre = 20 * log10(a / sqrt(2.0)) + 3.0 - 0.69 + 0.69)   // уровень этого синуса по той же мере (≈)
        val first = rms(y.copyOfRange(0, 48000), 0); val inDb = rms(x, 0); println("вход $inDb дБ, первые 0,5 с ${first} дБ")
        assertTrue("с первой секунды должно быть громче (тихий трек подтянут)", first - inDb > 6)
        val y2 = run(p, x); val f2 = rms(y2.copyOfRange(0, 48000), 0); assertTrue("без замера заранее — первые секунды как есть", abs(f2 - inDb) < 0.5)
    }
}
