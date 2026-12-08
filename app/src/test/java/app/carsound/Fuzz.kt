package app.carsound

import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.*

/** Случайные настройки и сигналы: движок не падает, не выдаёт NaN/∞, не превышает 0 дБ; повреждённое сохранение не роняет загрузку;
 *  машина ↔ наушники в случайном порядке — машина всегда возвращается такой же. Отчёт — /tmp/fuzz.txt. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])
class Fuzz {
    private val rep = StringBuilder(); private val fails = ArrayList<String>()
    private fun randParams(r: java.util.Random): Params { val p = Params(); p.fromJson(p.toJson())
        fun d(a: Double, b: Double) = a + (b - a) * r.nextDouble()
        for (i in p.userN.indices) p.userN[i] = d(-12.0, 12.0) * (if (r.nextInt(3) == 0) 1.0 else 0.3)
        p.toneOn = r.nextBoolean(); for (i in 0..3) p.tone[i] = d(-8.0, 8.0)
        p.smartLoud = r.nextBoolean(); p.smartLoudAmt = d(0.0, 3.0); p.bbOn = r.nextBoolean(); p.bbDb = d(0.0, 12.0); p.bbHz = d(30.0, 160.0); p.vBass = d(0.0, 1.0) * (if (r.nextBoolean()) 1.0 else 0.0)
        p.bass.on = r.nextBoolean(); p.bass.boost = d(0.0, 12.0); p.bass.sub = d(0.0, 10.0); p.bass.warm = d(0.0, 100.0); p.bass.smooth = d(0.0, 100.0); p.bass.limOn = r.nextBoolean(); p.bass.cOn = r.nextBoolean()
        p.comp.on = r.nextBoolean(); p.comp.thr = d(-50.0, 0.0); p.comp.ratio = d(1.0, 20.0); p.comp.atk = d(0.1, 200.0); p.comp.rel = d(5.0, 2000.0); p.comp.post = d(0.0, 12.0)
        p.lim.on = r.nextInt(4) != 0; p.lim.ceil = d(-12.0, 0.0); p.lim.rel = d(1.0, 500.0); p.lim.look = d(0.0, 20.0)
        p.eqLin = r.nextInt(4) == 0; p.matrix4 = r.nextBoolean(); p.sceneOn = r.nextInt(5) != 0; p.huDelay = r.nextInt(5) == 0; p.ai = r.nextInt(6) == 0
        p.width = d(0.0, 2.0); p.vcOn = r.nextBoolean(); p.midDb = d(-12.0, 12.0); p.preGain = d(-12.0, 12.0); p.outGainDb = d(-24.0, 24.0); p.dynHead = d(0.0, 12.0)
        for (c in p.corners + p.hpCorners) { c.ms = d(0.0, 15.0); c.db = d(-24.0, 6.0); c.inv = r.nextBoolean(); c.mute = r.nextInt(8) == 0; c.hp = if (r.nextBoolean()) d(20.0, 300.0) else 0.0; c.lp = if (r.nextBoolean()) d(2000.0, 20000.0) else 0.0
            for (k in 0 until 10) c.eq[k] = d(-12.0, 12.0) * 0.5; c.bb = d(0.0, 10.0); c.cOn = r.nextBoolean(); c.lOn = r.nextBoolean(); c.lvl = d(-10.0, 6.0) }
        if (r.nextInt(4) == 0) p.listen = "hp"; p.hpRoom = d(0.0, 1.0); p.hpFront = d(10.0, 80.0); p.hpRear = d(95.0, 170.0)
        // «Пространство» и дополнения
        p.space.revOn = r.nextBoolean(); p.space.mix = d(-40.0, 0.0); p.space.decay = d(0.2, 12.0); p.space.size = d(0.0, 1.0); p.space.pre = d(0.0, 250.0); p.space.er = d(0.0, 1.0); p.space.bright = d(0.0, 1.0); p.space.width = d(0.0, 1.5); p.space.duck = d(0.0, 1.0)
        p.space.dlOn = r.nextBoolean(); p.space.dlMs = d(10.0, 2000.0); p.space.fb = d(0.0, 0.9); p.space.dlMix = d(-40.0, 0.0); p.space.dlMode = listOf("mono", "stereo", "ping", "haas")[r.nextInt(4)]; p.space.dlRatio = d(0.25, 2.0)
        p.xfeed = r.nextInt(4); p.monoHz = if (r.nextBoolean()) d(20.0, 300.0) else 0.0; p.sideHi = d(-6.0, 9.0); p.hfr = d(0.0, 1.0); p.hfrOn = r.nextBoolean(); p.widthOn = r.nextBoolean(); p.normOn = r.nextBoolean(); p.normTarget = d(-24.0, -8.0)
        p.earOn = r.nextBoolean(); for (k in 0 until 10) { p.earL[k] = d(-12.0, 12.0); p.earR[k] = d(-12.0, 12.0) }
        return p }
    private fun signal(r: java.util.Random, kind: Int, n: Int): FloatArray = FloatArray(n * 2) { i -> val t = (i / 2) / 48000.0
        when (kind) { 0 -> (sin(2 * PI * 55 * t) * 1.0).toFloat()                                  // бас на полную
            1 -> if (sin(2 * PI * 100 * t) > 0) 1f else -1f                                       // меандр 0 дБ
            2 -> 0f                                                                               // тишина
            3 -> (r.nextGaussian() * 0.5).toFloat().coerceIn(-1f, 1f)                              // шум
            4 -> 1e-30f                                                                            // почти ноль (денормалы)
            else -> (if (i % 2 == 0) 1f else -1f) * (if ((i / 4800) % 2 == 0) 1f else 0f) } }    // пачки, противофаза
    @Test fun engine() {
        val r = java.util.Random(2026); var worstPk = 0.0; var worstCfg = ""; var maxMs = 0.0; var runs = 0
        for (it in 0 until 200) {
            val p = randParams(r); val quad = r.nextInt(5) == 0; Out.quadActive = quad; if (quad) p.outCh = 4
            Procs.volDb = -60.0 + 60 * r.nextDouble(); Processor.agAllowed = r.nextBoolean()
            try {
                val pr = Processor(48000.0).apply { syncComp = true; configure(p, true) }
                val ch = if (quad) 4 else 2; val blk = listOf(128, 256, 512, 1024)[r.nextInt(4)]
                val x = signal(r, r.nextInt(6), 48000); val b = FloatArray(blk * 2); val q = FloatArray(blk * 4)
                var pos = 0; var pk = 0.0; var nan = false; val t0 = System.nanoTime()
                while (pos < 48000) { val m = min(blk, 48000 - pos); System.arraycopy(x, pos * 2, b, 0, m * 2)
                    if (r.nextInt(40) == 0) { val p2 = randParams(r); if (quad) p2.outCh = 4; pr.configure(p2, r.nextInt(5) != 0) }   // смена на ходу
                    if (quad) pr.process(b, m, q) else pr.process(b, m)
                    val o = if (quad) q else b; for (k in 0 until m * ch) { val v = o[k]; if (v.isNaN() || v.isInfinite()) nan = true else pk = max(pk, abs(v.toDouble())) }
                    pos += m }
                val ms = (System.nanoTime() - t0) / 1e6; maxMs = max(maxMs, ms); runs++
                if (nan) fails.add("NaN/∞ на выходе: прогон $it")
                if (pk > worstPk) { worstPk = pk; worstCfg = "прогон $it, лимитер ${p.lim.on}" }
                if (pk > 1.0001) fails.add("выход выше 0 дБ: ${String.format("%.3f", pk)} (прогон $it, лимитер ${p.lim.on}, наушники ${p.hp()}, 4 выхода $quad)")
            } catch (e: Throwable) { fails.add("ПАДЕНИЕ прогон $it: $e @ ${e.stackTrace.filter { s -> s.className.startsWith("app.carsound") }.take(4).joinToString(" < ") { s -> "${s.fileName}:${s.lineNumber}" }}") }
        }
        rep.append("движок: прогонов $runs, худший пик ${String.format("%.4f", worstPk)} ($worstCfg), самая медленная 1 с звука — ${String.format("%.0f", maxMs)} мс\n")
    }
    @Test fun brokenSave() {
        val r = java.util.Random(5); var bad = 0
        val good = Params().toJson()
        for (it in 0 until 300) { val o = org.json.JSONObject(good.toString()); val keys = o.keys().asSequence().toList()
            repeat(1 + r.nextInt(6)) { val k = keys[r.nextInt(keys.size)]
                when (r.nextInt(5)) { 0 -> o.remove(k); 1 -> o.put(k, "мусор"); 2 -> o.put(k, -1e9); 3 -> o.put(k, org.json.JSONArray()); else -> o.put(k, org.json.JSONObject()) } }
            try { val p = Params(); p.fromJson(o); p.toJson(); p.setListen("hp"); p.setListen("car")
                val pr = Processor(48000.0); pr.configure(p, true); val b = FloatArray(512) { 0.3f }; pr.process(b, 256); if (b.any { v -> v.isNaN() }) bad++
            } catch (e: Throwable) { bad++; if (bad <= 5) fails.add("сохранение: ${e.javaClass.simpleName} ${e.message?.take(80)} @ ${e.stackTrace.firstOrNull { s -> s.className.startsWith("app.carsound") }}") } }
        rep.append("повреждённых сохранений: 300, исключений/NaN: $bad\n")
    }
    @Test fun profiles() {
        val r = java.util.Random(9); var mism = 0
        for (it in 0 until 60) { val p = randParams(r); p.listen = "car"; val q = Params(); q.fromJson(p.toJson()); val car = q.toJson().apply { remove("profCar"); remove("profHp") }.toString()
            repeat(1 + r.nextInt(5)) { q.setListen("hp"); q.userN[r.nextInt(q.userN.size)] = r.nextDouble() * 6; q.comp.on = r.nextBoolean(); q.setListen("car") }
            if (q.toJson().apply { remove("profCar"); remove("profHp") }.toString() != car) mism++ }
        rep.append("машина ↔ наушники, 60 случайных машин: не вернулось как было — $mism\n"); if (mism > 0) fails.add("профили: $mism")
    }
    @org.junit.After fun out() { java.io.File("/tmp/fuzz.txt").appendText(rep.toString() + fails.joinToString("\n") { "✘ $it" } + (if (fails.isEmpty()) "" else "\n")); assertTrue(fails.joinToString("\n"), fails.isEmpty()) }
}
