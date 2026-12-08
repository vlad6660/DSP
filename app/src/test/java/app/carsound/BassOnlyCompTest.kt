package app.carsound

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.*

/** Бас сжимает только компрессор баса: потолок «Баса» и смягчение низа тембра при нём не поджимают бас второй раз. */
class BassOnlyCompTest {
    private fun sine(n: Int, f: Double, db: Double) = FloatArray(n * 2).also { val a = 10.0.pow(db / 20); for (i in 0 until n) { val v = (a * sin(2 * PI * f * i / 48000.0)).toFloat(); it[2 * i] = v; it[2 * i + 1] = v } }
    private fun rms(b: FloatArray, from: Int) = sqrt((from until b.size).sumOf { b[it].toDouble().pow(2) } / (b.size - from))
    private fun bassOut(ceil: Double, cOn: Boolean, protect: Boolean = false): Double {
        val b = BassFx().apply { on = true; boost = 9.0; sub = 0.0; this.ceil = ceil; this.cOn = cOn; thr = -20.0; ratio = 3.0; auto = true; limOn = protect }
        val pr = BassProc(48000.0); pr.set(b, 0.0); val x = sine(48000, 60.0, -4.0); pr.process(x, 48000); return 20 * log10(rms(x, 48000))
    }
    @Test fun ceilingIdleWithBassComp() {
        val with = bassOut(-2.0, true); val without = bassOut(0.0, true)
        assertTrue("с компрессором баса потолок не жмёт: $with vs $without", abs(with - without) < 0.05)
        assertTrue("лимитер баса выключен — потолок не жмёт, хоть с компрессором, хоть без", abs(bassOut(-2.0, false) - bassOut(0.0, false)) < 0.05)
        val prot = bassOut(-2.0, false, true); val free = bassOut(-2.0, false)
        assertTrue("лимитер баса включён (отдельно, без компрессора) — держит потолок: $prot < $free", prot < free - 1.0)
    }
    @Test fun toneLowNotSoftenedWithBassComp() {
        fun applied(bassOn: Boolean): Double { val p = Params(); p.toneOn = true; p.tone[0] = 6.0; p.toneSoft = 1.0; p.toneSoftOn = true; p.bass.on = bassOn; p.bass.cOn = true
            val t = Tone4(48000.0); t.configure(p); val x = sine(1024, 60.0, -3.0); repeat(200) { t.process(x.copyOf(), 1024, 0.0) }; return t.now[0] }
        assertTrue("с компрессором баса низ тембра — полные +6: ${applied(true)}", applied(true) > 5.8)
        assertTrue("без «Баса» мягкость тембра работает как раньше: ${applied(false)}", applied(false) < 5.0)
    }
    /** Пресеты «Без сжатия»: компрессор и «Бас» выключены, тембр не смягчается, полный запас. Следующий обычный пресет всё возвращает. */
    @Test fun openPresets() {
        val p = Params(); val open = MasterPresets.list.filter { it.open }; assertTrue(open.size >= 12)
        for (q in open) { MasterPresets.apply(p, q.id)
            assertTrue(q.id, !p.comp.on && !p.bass.on && !p.toneSoftOn && !p.lim.bassFirst && !p.bass.limOn && p.dynHead == q.head)
            if (q.lim == "off") assertTrue("${q.id}: совсем без сжатия — лимитер выкл", !p.lim.on) else assertTrue(q.id, p.lim.on && p.lim.preset == "clean")
            assertTrue("${q.id}: пресет узнаётся", MasterPresets.match(p) == q.id) }
        MasterPresets.apply(p, "rock"); assertTrue(!p.toneSoftOn && p.lim.bassFirst && !p.bass.limOn)
        // «совсем без сжатия» в сочетании не выключает лимитер другого пресета
        MasterPresets.apply(p, "rock"); MasterPresets.add(p, "rawbass"); assertTrue(p.lim.on)
        MasterPresets.apply(p, "heavy"); assertTrue("пресет с «Защитой динамиков» включает лимитер баса", p.bass.limOn)
        // мягкость — только кнопкой: пресеты её не включают
        p.toneSoftOn = true; p.toneSoft = 0.3; MasterPresets.apply(p, "bass"); assertTrue(p.toneSoftOn && p.toneSoft == 0.3)
    }
}
