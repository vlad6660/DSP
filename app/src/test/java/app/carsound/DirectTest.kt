package app.carsound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** «Прямое управление DSP»: сохраняется, а при выходе всё возвращается к тому, что было до него. */
@RunWith(RobolectricTestRunner::class)
class DirectTest {
    @Test fun snapshot() {
        val p = Params(); p.huDelay = false; p.eqChip = false; p.chipFx = false; p.eqLin = true; p.outCh = 4; p.matrix4 = true; p.listen = "hp"
        p.directSave(); p.direct = true
        // режим меняет всё под себя
        p.huDelay = true; p.eqChip = true; p.chipFx = true; p.eqLin = false; p.outCh = 2; p.matrix4 = false; p.listen = "car"
        // сохранение/загрузка — режим и снимок переживают перезапуск
        val q = Params(); q.fromJson(p.toJson()); assertTrue(q.direct); assertTrue(q.directSnap.isNotEmpty())
        assertTrue(q.directRestore())
        assertFalse(q.huDelay); assertFalse(q.eqChip); assertFalse(q.chipFx); assertTrue(q.eqLin); assertEquals(4, q.outCh); assertTrue(q.matrix4); assertEquals("hp", q.listen)
        assertEquals("", q.directSnap); assertFalse(q.directRestore())
    }
    /** Тембр и «Бас» в прямом режиме переходят в общую кривую (её делает чип или эффекты Android). */
    @Test fun presetsFold() {
        val p = Params(); p.direct = true; val flat = p.directCurve()
        p.toneOn = true; p.tone[0] = 6.0; p.tone[3] = -4.0
        val c = p.directCurve(); val lo = ISO31.indexOfFirst { it >= 31.0 }; val hi = ISO31.indexOfFirst { it >= 16000.0 }
        assertTrue("низ тембра +6 → кривая на 31 Гц ${c[lo]}", c[lo] - flat[lo] > 4.5)
        assertTrue("верх тембра −4 → кривая на 16 кГц ${c[hi]}", c[hi] - flat[hi] < -3.0)
        val mid = ISO31.indexOfFirst { it >= 1000.0 }; assertTrue("середина почти не трогается ${c[mid]}", kotlin.math.abs(c[mid] - flat[mid]) < 1.0)
        // полный пресет «Бас» целиком: тембр, «Бас» — в кривую (чип получает её же)
        MasterPresets.apply(p, "bass"); val b = p.directCurve(); assertTrue("пресет «Бас» поднимает низ: ${b[lo]}", b[lo] > 2.0)
        // чип получает свою долю (без «Запаса» — только вырезы, ниже 35 Гц не поднимает), подъём — приложение до лимитера: вместе = кривая
        p.eqChip = true; val q = p.copy(); val sh = p.chipShare(); val t = p.chipTarget(); val r = p.eqRest()
        assertTrue(q.chipCurve != null && (0 until 31).all { kotlin.math.abs(q.chipCurve!![it] - sh[it]) < 1e-9 && kotlin.math.abs(sh[it] + r[it] - t[it]) < 1e-9 })
        assertTrue("низ пресета «Бас» — в приложении: ${r[lo]}", sh[lo] <= 0.0 && r[lo] > 2.0)
    }
}
