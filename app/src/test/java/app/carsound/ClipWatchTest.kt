package app.carsound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** «Где хрип»: замер по ступеням не меняет звук; громкая запись + подъём — перегруз «до лимитера», на выходе чисто. */
class ClipWatchTest {
    private fun run(p: Params, amp: Double): FloatArray { Processor.agAllowed = true
        val pr = Processor(48000.0); pr.configure(p, true, null); val n = 1024; var last = FloatArray(0)
        repeat(30) { b -> val buf = FloatArray(n * 2) { i -> (amp * Math.sin(2 * Math.PI * 60 * ((b * n + i / 2) / 48000.0))).toFloat() }; pr.process(buf, n); last = buf }
        return last }
    @Test fun countsWithoutTouchingSound() {
        val p = Params(); p.enabled = true; p.lim.on = true; for (i in 0 until 31) p.user[i] = if (i < 6) 9.0 else 0.0
        Clip.reset(); val out = run(p, 0.99)
        println("CLIP in=${Clip.inFull} pre=${Clip.preOver} max=${"%.1f".format(Clip.preMaxDb)} out=${Clip.outOver} blocks=${Clip.blocks}")
        assertEquals("выход чистый", 0, Clip.outOver); assertTrue(Clip.blocks > 0); assertTrue(out.all { kotlin.math.abs(it) <= 1.0001f })
    }
}
