package app.carsound

import org.junit.Assert.assertTrue
import org.junit.Test

/** Соло заднего канала в 2 проводах (сцена, без матрицы): играет провод его стороны (ЗЛ — левый), другой молчит.
 *  Раньше соло тыла глушило оба провода — тишина. Соло переднего — как было. */
class SoloRearTest {
    private fun run(p: Params): Pair<Double, Double> {
        val pr = Processor(48000.0); pr.configure(p, true, null)
        val n = 1024; var eL = 0.0; var eR = 0.0
        repeat(40) { b -> val buf = FloatArray(n * 2) { i -> (0.3 * Math.sin(2 * Math.PI * 440 * ((b * n + i / 2) / 48000.0))).toFloat() }
            pr.process(buf, n); if (b > 10) for (i in 0 until n) { eL += buf[2 * i] * buf[2 * i]; eR += buf[2 * i + 1] * buf[2 * i + 1] } }
        return eL to eR
    }
    @Test fun soloRearPlaysItsSide() {
        for ((solo, left) in listOf(2 to true, 3 to false, 0 to true, 1 to false)) {
            val p = Params(); p.enabled = true; p.sceneOn = true; p.matrix4 = false; p.outCh = 2; p.solo = solo
            val (l, r) = run(p); println("SOLO $solo  L=${"%.3g".format(l)} R=${"%.3g".format(r)}")
            if (left) { assertTrue("соло $solo: левый провод играет", l > 1.0); assertTrue("соло $solo: правый молчит", r < 1e-6) }
            else { assertTrue("соло $solo: правый играет", r > 1.0); assertTrue("соло $solo: левый молчит", l < 1e-6) }
        }
    }
}
