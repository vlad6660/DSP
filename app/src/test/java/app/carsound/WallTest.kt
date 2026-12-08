package app.carsound

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.*

/**
 * Стена между «Автомобилем» и «Наушниками»: любая настройка, поменянная в одном режиме, не меняет звук другого.
 * Каждый ключ настроек по очереди меняется в машине → переход в наушники → звук сравнивается с эталоном (и наоборот).
 * Итог — /tmp/wall.txt (список утечек).
 */
@RunWith(RobolectricTestRunner::class)
class WallTest {
    private val fs = 48000.0
    private fun sig(): FloatArray { val n = (fs * 1.5).toInt(); val r = java.util.Random(3); val b = FloatArray(n * 2)
        for (k in 0 until n) { val t = k / fs; val v = 0.15 * sin(2 * PI * 60 * t) + 0.1 * sin(2 * PI * 1000 * t) + 0.05 * r.nextGaussian(); b[2 * k] = v.toFloat(); b[2 * k + 1] = (0.8 * v + 0.03 * r.nextGaussian()).toFloat() }
        return b }
    private val input = sig()
    private fun render(p: Params): FloatArray { Processor.agAllowed = false; Procs.volDb = -15.0
        val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, true); val b = input.copyOf(); val n = b.size / 2
        var i = 0; while (i < n) { val m = minOf(480, n - i); val c = b.copyOfRange(2 * i, 2 * (i + m)); pr.process(c, m); System.arraycopy(c, 0, b, 2 * i, 2 * m); i += m }; return b }
    private fun diffDb(a: FloatArray, b: FloatArray): Double { var e = 0.0; var s = 0.0; for (k in a.size / 2 until a.size) { val d = (a[k] - b[k]).toDouble(); e += d * d; s += a[k].toDouble() * a[k] }; return 10 * log10((e + 1e-30) / (s + 1e-30)) }
    /** Изменённое значение ключа (другого типа — не трогаем). */
    private fun bump(v: Any?): Any? = when (v) {
        is Boolean -> !v
        is Int -> v + 1
        is Double -> if (v == 0.0) 0.37 else v * 0.63 + 0.11
        is Number -> v.toDouble() * 0.63 + 0.11
        is String -> if (v.isEmpty()) "x" else ""
        is JSONArray -> JSONArray().also { a -> for (i in 0 until v.length()) a.put(bump(v.opt(i)) ?: v.opt(i)) }
        is JSONObject -> JSONObject().also { o -> val ks = v.keys(); while (ks.hasNext()) { val k = ks.next(); o.put(k, bump(v.opt(k)) ?: v.opt(k)) } }
        else -> null }
    private fun leaks(from: String, to: String): List<String> {
        fun fresh(): Params { val p = Params(); p.setListen("hp"); p.setListen("car"); if (from == "hp") p.setListen("hp"); return p }
        val ref = fresh().also { it.setListen(to) }; val refOut = render(ref)
        // в наушниках каналы машины (corners) не правятся — правятся свои (hpC); остальное — любое
        val keys = fresh().toJson().keys().asSequence().toList().filter { it !in setOf("lis", "profCar", "profHp", "mode", "enabled") && !(from == "hp" && it == "corners") }
        val bad = ArrayList<String>()
        for (k in keys) { val p = fresh(); val o = p.toJson(); val nv = bump(o.opt(k)) ?: continue; o.put(k, nv)
            runCatching { p.fromJson(o) }.onFailure { return@onFailure }
            p.setListen(to); val d = diffDb(refOut, render(p))
            if (d > -50) bad.add(String.format("%s → %s: «%s» меняет звук (%.0f дБ)", from, to, k, d)) }
        return bad }
    @Test fun wall() {
        val ag = Processor.agAllowed; val vd = Procs.volDb
        val all = leaks("car", "hp") + leaks("hp", "car"); Processor.agAllowed = ag; Procs.volDb = vd
        java.io.File("/tmp/wall.txt").writeText(all.joinToString("\n")); all.forEach { println(it) }; println("Утечек: ${all.size}")
        assertTrue("Утечки между режимами: $all", all.isEmpty())
    }
}
