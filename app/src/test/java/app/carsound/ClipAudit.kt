package app.carsound

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Нигде нет обрезанных «по полбуквы» надписей: текст в одну строку шире, чем место под него. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClipAudit {
    private fun all(v: View?, acc: ArrayList<View> = ArrayList()): ArrayList<View> { if (v == null) return acc; acc.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), acc); return acc }
    @Suppress("UNCHECKED_CAST")
    private fun run(w: Int, h: Int) {
        val bad = LinkedHashSet<String>()
        for (th in listOf("glass", "studio", "garage", "cockpit")) {
            val app = org.robolectric.RuntimeEnvironment.getApplication()
            app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", th).putString("lang", "ru").commit()
            val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
            val fPage = cl.getDeclaredField("page").apply { isAccessible = true }; val fTab = cl.getDeclaredField("soundTab").apply { isAccessible = true }
            val sub = cl.getDeclaredField("subSel").apply { isAccessible = true }.get(a) as HashMap<String, String>
            val show = cl.dm("show").apply { isAccessible = true }
            val subs = mapOf("dyn" to listOf("Компрессор", "Пресеты", "Тонко", "Лимитер", "Запас магнитолы", "Громкость"), "bass" to listOf("Бас", "Мягкость", "Компрессор баса", "Защита"), "set" to listOf("Вид", "4 канала", "Магнитола", "Подключение"))
            for (pg in listOf("dash", "sound:eq", "sound:comp", "sound:bass", "sound:scene", "set")) {
                val parts = pg.split(":"); fPage.set(a, parts[0]); if (parts.size > 1) fTab.set(a, parts[1])
                val key = when (pg) { "sound:comp" -> "dyn"; "sound:bass" -> "bass"; "set" -> "set"; else -> "" }
                for (s in (subs[key] ?: listOf(""))) { if (s.isNotEmpty()) sub[key] = s
                    show.invoke(a); ShadowLooper.idleMainLooper()
                    val root = a.window.decorView; root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
                    for (v in all(root)) { if (v !is TextView || !v.isShown || v.width <= 0) continue; val l = v.layout ?: continue; val t = v.text?.toString() ?: continue
                        if (t.isBlank() || l.lineCount != 1 || v.ellipsize != null) continue
                        val avail = v.width - v.totalPaddingLeft - v.totalPaddingRight
                        val need = android.text.Layout.getDesiredWidth(v.text, v.paint)
                        if (need > avail + 1.5f) bad.add("$th $pg/$s: «$t» нужно ${need.toInt()} px, есть $avail") }
                }
            }
        }
        println("CLIP ${bad.size}"); bad.forEach { println("CLIP $it") }
    }
    @Test @Config(sdk = [33], qualifiers = "w1024dp-h600dp-land-mdpi") fun hu() = run(1024, 600)
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun phone() = run(800, 1720)
}
