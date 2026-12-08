package app.carsound

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Полные пресеты (Рок, Объёмно, …) видны: в «Динамика → Громкость» и в окне «Пресеты мастера» с главной. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PresetVisTest {
    private fun all(v: View?, acc: ArrayList<View> = ArrayList()): ArrayList<View> { if (v == null) return acc; acc.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), acc); return acc }
    @Suppress("UNCHECKED_CAST")
    private fun run() { val res = ArrayList<String>()
        for (th in listOf("glass", "studio", "aurora", "carbon", "cockpit", "garage")) {
            val app = org.robolectric.RuntimeEnvironment.getApplication(); app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", th).putString("lang", "ru").commit(); L.set(app, "ru")
            val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
            Engine.p.huDelay = true; Engine.p.outCh = 2
            val sub = cl.getDeclaredField("subSel").apply { isAccessible = true }.get(a) as HashMap<String, String>
            val show = cl.dm("show").apply { isAccessible = true }
            cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "sound"); cl.getDeclaredField("soundTab").apply { isAccessible = true }.set(a, "comp")
            var where = ""
            for (s in listOf("Громкость", "Пресеты", "Компрессор")) { sub["dyn"] = s; show.invoke(a); ShadowLooper.idleMainLooper()
                if (all(a.window.decorView).any { it is TextView && it.isShown && it.text.toString() == "Тяжёлый рок" }) where += " dyn/$s" }
            // главная (или «Динамика → Громкость»): кнопка/строка «Пресет» — ведёт на вкладку «Пресеты»
            cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "dash"); show.invoke(a); ShadowLooper.idleMainLooper()
            var btn = all(a.window.decorView).firstOrNull { it is TextView && it.isShown && it.height > 0 && it.text.toString().startsWith("Пресет") }
            if (btn == null) { cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "sound"); sub["dyn"] = "Громкость"; show.invoke(a); ShadowLooper.idleMainLooper()
                btn = all(a.window.decorView).firstOrNull { it is TextView && it.isShown && it.text.toString().startsWith("🎚 Пресеты") } }
            var sheet = false
            if (btn != null) { var v: View? = btn; while (v != null && !v.hasOnClickListeners()) v = v.parent as? View; v?.performClick(); ShadowLooper.idleMainLooper()
                sheet = all(a.window.decorView).any { it is TextView && it.text.toString() == "Тяжёлый рок" } || a.window.decorView.rootView.let { r -> all(r).any { it is TextView && it.text.toString() == "Тяжёлый рок" } } }
            println("PRESETS ${a.resources.configuration.screenWidthDp} $th:$where · кнопка на главной ${btn != null} · окно ${sheet}")
            res.add("$th $where $sheet")
        }
        assertTrue(res.joinToString(), res.all { it.contains("dyn/") || it.endsWith("true") })
    }
    @Test @Config(sdk = [33], qualifiers = "w1024dp-h600dp-land-mdpi") fun hu() = run()
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun hu7() = run()
}
