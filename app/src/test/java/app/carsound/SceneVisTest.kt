package app.carsound

import android.view.View
import android.view.ViewGroup
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** «Сцена подробно»: схема салона с головой (SceneView) видна в каждой теме и режиме (машина / «DSP магнитолы»). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SceneVisTest {
    private fun all(v: View?, acc: ArrayList<View> = ArrayList()): ArrayList<View> { if (v == null) return acc; acc.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), acc); return acc }
    @Suppress("UNCHECKED_CAST")
    private fun run() {
        val bad = ArrayList<String>()
        for (th in listOf("glass", "studio", "aurora", "carbon", "cockpit")) for (hu in listOf(false, true)) {
            val app = org.robolectric.RuntimeEnvironment.getApplication()
            app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", th).commit()
            val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
            Engine.p.listen = "car"; Engine.p.huDelay = hu; Engine.p.outCh = 2
            cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "sound"); cl.getDeclaredField("soundTab").apply { isAccessible = true }.set(a, "scene")
            val sub = cl.getDeclaredField("subSel").apply { isAccessible = true }.get(a) as HashMap<String, String>
            var found = 0; val where = ArrayList<String>()
            for (s in listOf("Режим", "Задержки и каналы", "Сцена", "Ещё", "")) { sub["scene"] = s
                cl.dm("show").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper()
                val sv = all(a.window.decorView).filter { it is SceneView && it.isShown && it.height > 60 }
                if (sv.isNotEmpty()) { found++; where.add("$s:${sv[0].height}") }
                if (s == "Режим") { val ch = all(a.window.decorView).filter { it is android.widget.TextView && it.isShown && it.text.toString() == L.t("DSP магнитолы") }
                    val cr = all(a.window.decorView).count { it is android.widget.TextView && it.isShown && it.text.toString() == L.t("Чипом:") }
                    println("MODE $th hu=$hu кнопка DSP магнитолы=${ch.size} чипом=$cr"); if (ch.isEmpty()) bad.add("$th hu=$hu: нет «DSP магнитолы» в Режиме") } }
            println("SCENE $th hu=$hu найдено на: $where")
            if (found == 0) bad.add("$th hu=$hu")
        }
        Engine.p.huDelay = false
        assertTrue("нет схемы с головой: $bad", bad.isEmpty())
    }
    /** Главная: машина с головой (CarView) видна и не сплющена. */
    private fun dash() { val bad = ArrayList<String>()
        for (th in listOf("glass", "studio", "aurora", "carbon", "cockpit", "garage")) for (hu in listOf(false, true)) {
            val app = org.robolectric.RuntimeEnvironment.getApplication()
            app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", th).commit()
            val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
            Engine.p.listen = "car"; Engine.p.huDelay = hu; Engine.p.outCh = 2
            cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "dash")
            cl.dm("show").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper()
            val cv = all(a.window.decorView).filter { (it is CarView || it is SceneView) && it.isShown }
            println("DASH $th hu=$hu car=" + cv.joinToString { it.javaClass.simpleName + ":" + it.width + "x" + it.height })
            if (cv.none { it.height > 80 }) bad.add("$th hu=$hu") }
        Engine.p.huDelay = false
        assertTrue("на главной нет машины с головой: $bad", bad.isEmpty()) }
    @Test @Config(sdk = [33], qualifiers = "w1024dp-h600dp-land-mdpi") fun dashHu() = dash()
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun dashPhone() = dash()
    @Test @Config(sdk = [33], qualifiers = "w1024dp-h600dp-land-mdpi") fun hu() = run()
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun phone() = run()
}
