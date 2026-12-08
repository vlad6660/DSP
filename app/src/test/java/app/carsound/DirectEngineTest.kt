package app.carsound

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import kotlin.math.*

/** «Прямое управление DSP»: движок поверх DSP делает только то, чего нет в чипе/Android; наушники выходят из него и возвращают его. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])
class DirectEngineTest {
    private fun base() = Params().also { it.fromJson(it.toJson()) }
    private fun run(p: Params, x: FloatArray): FloatArray { Processor.agAllowed = true; Out.quadActive = false; val pr = Processor(48000.0).apply { syncComp = true; configure(p, true, null) }
        val y = x.copyOf(); val b = FloatArray(512); var i = 0; while (i < y.size / 2) { val m = min(256, y.size / 2 - i); System.arraycopy(y, 2 * i, b, 0, 2 * m); pr.process(b, m); System.arraycopy(b, 0, y, 2 * i, 2 * m); i += m }; return y }
    @Test fun whatEngineDoes() {
        val p = base(); p.direct = true; p.smartLoud = false; p.bbOn = false; p.bass.on = false
        assertFalse(p.directEngine())                                   // ничего «своего» — петли нет, как раньше
        p.space.applyRev(RevPresets.list[3]); assertTrue(p.directEngine())
        p.space.revOn = false; p.bass.on = true; p.bass.boost = 6.0; p.bass.cOn = true; assertTrue(p.directEngine())
        val q = p.extrasOnly()
        assertEquals(0.0, q.bass.boost, 0.0); assertTrue(q.bass.cOn)     // подъём «Баса» — в эквалайзере DSP, здесь только динамика
        assertTrue(q.userN.all { it == 0.0 }); assertFalse(q.comp.on); assertFalse(q.sceneOn); assertFalse(q.toneOn)
        // Loudness: чипа нет — делает движок (раньше в «Прямом управлении» он просто не работал)
        p.bass.on = false; p.smartLoud = true; assertFalse(p.chipFxNow()); assertTrue(p.directEngine()); assertTrue(p.extrasOnly().smartLoud)
    }
    @Test fun transparentAndWorks() {
        val r = java.util.Random(3); val x = FloatArray(48000 * 2) { (r.nextGaussian() * 0.1).toFloat() }
        val p = base(); p.direct = true; p.smartLoud = false; p.bbOn = false; p.bass.on = false; p.userN[5] = 6.0; p.comp.on = true
        val y = run(p.extrasOnly(), x); var d = 0.0; for (i in x.indices) d = max(d, abs((y[i] - x[i]).toDouble()))
        println("без добавок: отличие $d"); assertTrue("движок в «Прямом управлении» без добавок должен быть прозрачным, отличие $d", d < 1e-4)
        // реверберация: сравнение с тем же движком без неё (защитный лимитер сдвигает звук на 5 мс — одинаково в обоих)
        p.space.applyRev(RevPresets.list[3]); val z = run(p.extrasOnly(), x)
        val dry = p.extrasOnly().also { it.space.revOn = false; it.lim.on = true }; val zd = run(dry, x)
        var w = 0.0; var e = 0.0; for (i in 48000 until x.size) { w += (z[i] - zd[i]).toDouble().pow(2); e += zd[i].toDouble().pow(2) }
        val db = 10 * log10(w / e); println("реверберация: отражения $db дБ"); assertTrue(db > -25 && db < -10)
    }
    /** Телефон (у DSP нет эквалайзера): в «Прямом управлении» движок делает всё сам — бит-в-бит как обычный режим, без перегруза. */
    @Test fun phoneDirectSameAsShizuku() {
        val r = java.util.Random(5); val x = FloatArray(96000 * 2) { i -> val t = i / 2 / 48000.0; ((sin(2 * PI * 50 * t) * 0.6 + sin(2 * PI * 1000 * t) * 0.3 + r.nextGaussian() * 0.05) * 0.95).toFloat() }
        val p = base(); MasterPresets.apply(p, "full"); p.userN[2] = 6.0; p.smartLoud = true; p.bbOn = true; p.bbDb = 6.0; p.normOn = true
        val n = base().also { it.fromJson(p.toJson()) }
        p.direct = true
        assertTrue("телефон: всё делает движок", p.directSelf()); assertTrue(p.directEngine())
        Procs.volDb = -12.0
        val yn0 = run(n, x); val yn = run(n, x); val yd = run(p, x); var dn = 0.0; for (i in x.indices) dn = max(dn, abs((yn0[i] - yn[i]).toDouble())); println("Shizuku дважды подряд: отличие $dn")
        var d = 0.0; var pk = 0.0; for (i in x.indices) { d = max(d, abs((yd[i] - yn[i]).toDouble())); pk = max(pk, abs(yd[i].toDouble())) }
        println("прямое на телефоне vs Shizuku: отличие $d, пик ${20 * log10(pk)} дБ")
        assertTrue("должно совпадать с обычным режимом, отличие $d", d <= dn + 1e-6); assertTrue("пик выше 0 дБ: ${20 * log10(pk)}", pk <= 1.0)
        // магнитола с обученным EQ — как раньше: движку только добавки
        p.eqChip = true; p.huDelay = true; p.huChip = setOf("eq"); assertFalse(p.directSelf())
    }
    @Test fun headphonesLeaveDirect() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("lang", "ru").putBoolean("simple", false).commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java; ShadowLooper.idleMainLooper()
        Engine.p.setListen("car"); cl.dm("setDirect", Boolean::class.java).apply { isAccessible = true }.invoke(a, true); assertTrue(Engine.p.direct)
        val go = cl.dm("goListen", String::class.java).apply { isAccessible = true }
        go.invoke(a, "hp"); assertTrue(Engine.p.hp()); assertFalse("в наушниках «Прямого управления» быть не должно", Engine.p.direct)
        go.invoke(a, "car"); assertFalse(Engine.p.hp()); assertTrue("вернулись в машину — «Прямое управление» снова включено", Engine.p.direct)
    }
}
