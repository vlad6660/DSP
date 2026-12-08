package app.carsound
import org.junit.Test
import org.junit.Assert.*
/** «Буст к EQ» (1.0.75): больше не кривая Precise Volume с сайта, а свой подъём частот под пресет и эквалайзер. */
class PvTest {
    init { Processor.agAllowed = false }
    @Test fun boostToggleMoves() {
        val p = Params(); val off = DoubleArray(31) { p.sum(it) }
        p.usePv = true; val on = DoubleArray(31) { p.sum(it) }
        println("буст: " + on.joinToString { String.format("%.1f", it) })
        assertTrue("кнопка поднимает кривую", on.average() > off.average() + 0.7)
        assertTrue("в пределах", on.all { it in 0.0..4.0 })
        // кривая с сайта и её нормировка на буст больше не влияют
        for (i in 0 until 31) p.sitePv[i] = -8.0 + i * 0.3
        p.pvNorm = false; val a = DoubleArray(31) { p.sum(it) }; p.pvNorm = true; val b = DoubleArray(31) { p.sum(it) }
        assertArrayEquals(on, a, 1e-9); assertArrayEquals(on, b, 1e-9)
    }
}
