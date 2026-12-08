package app.carsound

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Нагрузка: сколько мс уходит на 10 с звука (48 кГц, блок 256) в разных наборах. Отчёт — /tmp/perf.txt. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])
class PerfTest {
    @Test fun perf() {
        val sb = StringBuilder(); Processor.agAllowed = true
        fun base() = Params().also { it.fromJson(it.toJson()) }
        val r = java.util.Random(1); val ir = arrayOf(FloatArray(96000) { (r.nextGaussian() * Math.exp(-it / 20000.0)).toFloat() }, FloatArray(96000) { (r.nextGaussian() * Math.exp(-it / 20000.0)).toFloat() })
        val cases = listOf<Pair<String, (Params) -> Unit>>(
            "по умолчанию" to {}, "линейная фаза" to { it.eqLin = true }, "наушники (сцена)" to { it.listen = "hp" }, "AI-сцена" to { it.ai = true; it.matrix4 = true },
            "реверберация" to { it.space.revOn = true }, "дилей" to { it.dlOnSet() }, "восстановление верхов" to { it.hfr = 1.0 }, "громкость треков" to { it.normOn = true },
            "кроссфид + уши" to { it.listen = "hp"; it.xfeed = 2; it.earOn = true; it.earL[5] = 3.0 },
            "всё сразу" to { it.eqLin = true; it.listen = "hp"; it.space.revOn = true; it.space.dlOn = true; it.hfr = 1.0; it.normOn = true; it.xfeed = 2; it.bass.on = true; it.comp.on = true; it.monoHz = 120.0 })
        val x = FloatArray(512) { ((it % 37) / 37.0 - 0.5).toFloat() * 0.3f }
        for ((name, set) in cases) { val p = base(); set(p); val pr = Processor(48000.0).apply { syncComp = true; configure(p, true) }
            repeat(400) { pr.process(x.copyOf(), 256) }   // прогрев JIT
            val t0 = System.nanoTime(); repeat((10 * 48000) / 256) { val b = x.copyOf(); pr.process(b, 256) }; val ms = (System.nanoTime() - t0) / 1e6
            sb.append(String.format("%-24s %6.0f мс на 10 с  (×%.0f быстрее реального)\n", name, ms, 10000 / ms)) }
        // свёртка 2 с стерео
        run { val p = base(); p.space.revOn = true; val pr = Processor(48000.0).apply { syncComp = true; configure(p, true) }; pr.space.conv = Convolver(ir)
            repeat(400) { pr.process(x.copyOf(), 256) }; val t0 = System.nanoTime(); repeat((10 * 48000) / 256) { pr.process(x.copyOf(), 256) }; val ms = (System.nanoTime() - t0) / 1e6
            sb.append(String.format("%-24s %6.0f мс на 10 с  (×%.0f быстрее реального)\n", "комната 2 с (свёртка)", ms, 10000 / ms)) }
        java.io.File("/tmp/perf.txt").writeText(sb.toString())
    }
    private fun Params.dlOnSet() { space.dlOn = true }
}
