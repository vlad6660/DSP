package app.carsound

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Наушники: из нижнего меню доступны Эквалайзер и Динамика → Лимитер. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-port-xxhdpi")
class NavHpTest {
    private fun all(v: View, out: MutableList<View>) { out.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), out) }
    private fun texts(a: MainActivity): List<String> { val l = mutableListOf<View>(); all(a.window.decorView, l); return l.filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() } }
    private fun idle() { ShadowLooper.idleMainLooper(); ShadowLooper.runUiThreadTasksIncludingDelayedTasks() }
    private fun click(a: MainActivity, t: String) { val l = mutableListOf<View>(); all(a.window.decorView, l); var v: View? = l.filterIsInstance<TextView>().first { it.isShown && it.text.toString() == t }
        while (v != null && !v.isClickable) v = v.parent as? View; v!!.performClick(); idle() }
    @Test fun hpNav() {
        val app = org.robolectric.RuntimeEnvironment.getApplication(); app.getSharedPreferences("ui", 0).edit().putString("lang", "ru").putBoolean("hints", false).commit(); L.set(app, "ru")
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        Engine.p.setListen("hp"); MainActivity::class.java.dm("build").apply { isAccessible = true }.invoke(a); idle()
        val l0 = mutableListOf<View>(); all(a.window.decorView, l0); (MainActivity::class.java.getDeclaredField("curScroll").apply { isAccessible = true }.get(a) as? android.widget.ScrollView)?.let { sv -> for (y in 0..20000 step 1500) { sv.scrollTo(0, y); idle() } }
        val ls = mutableListOf<View>(); all(a.window.decorView, ls); println("SIMPLE hp ALL: " + ls.filterIsInstance<TextView>().map { it.text.toString() }.filter { it.isNotBlank() }.joinToString(" | ").take(6000))
        // наушники — те же вкладки, что в машине: «Сцена» — главный экран (схема наушников вместо салона), эквалайзер на нём
        click(a, "Pro"); val t = texts(a); println("NAV hp: " + t.take(40))
        assertTrue("нет схемы наушников", t.any { it.contains("Наушники · 4 виртуальных канала") })
        assertTrue("на главном нет эквалайзера", t.any { it == "Эквалайзер" || it.contains("Весь эквалайзер") })
        assertTrue("в наушниках видны режимы вывода машины", t.none { it == "4 выхода Android" || it == "DSP магнитолы" })
        click(a, "🎚 Весь эквалайзер"); val t2 = texts(a); println("EQ page: " + t2.take(30)); assertTrue(t2.any { it.contains("31 полоса") || it == "Кривая" })
        click(a, "Динамика"); click(a, "Лимитер"); val t3 = texts(a); println("LIM: " + t3.take(40)); assertTrue(t3.any { it.startsWith("Лимитер —") })
        val navHp = listOf("Сцена", "Динамика", "Бас", "Плеер").filter { n -> texts(a).contains(n) }
        Engine.p.setListen("car"); MainActivity::class.java.dm("build").apply { isAccessible = true }.invoke(a); idle()
        val navCar = listOf("Сцена", "Динамика", "Бас", "Плеер").filter { n -> texts(a).contains(n) }
        println("NAV car: " + texts(a).take(40)); assertEquals("нижнее меню наушников и машины — одинаковое", navCar, navHp)
    }
}
