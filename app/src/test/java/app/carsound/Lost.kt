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
import java.io.File

/** «Что пропало»: все надписи классической темы сравниваются с надписями новых тем (все страницы, подвкладки, окна канала). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Lost {
    private fun all(v: View?, acc: ArrayList<View> = ArrayList()): ArrayList<View> { if (v == null) return acc; acc.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), acc); return acc }
    private fun norm(s: String) = s.replace(Regex("[−+-]?\\d+([.,]\\d+)?"), "#").replace(Regex("\\s+"), " ").trim()
    private fun texts(theme: String): LinkedHashMap<String, String> {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putString("lang", "ru").putBoolean("glassDef", true).putString("theme", theme).commit(); L.set(app, "ru")
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cls = MainActivity::class.java
        val fPage = cls.getDeclaredField("page").apply { isAccessible = true }; val fTab = cls.getDeclaredField("soundTab").apply { isAccessible = true }
        val show = cls.dm("show").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") val sub = cls.getDeclaredField("subSel").apply { isAccessible = true }.get(a) as HashMap<String, String>
        val fChTab = cls.getDeclaredField("chTab").apply { isAccessible = true }
        val chanSheet = cls.dm("chanSheet", Int::class.java).apply { isAccessible = true }; val closeSheet = cls.dm("closeSheet", Boolean::class.java).apply { isAccessible = true }
        val root = a.window.decorView
        fun layout() { ShadowLooper.idleMainLooper(); root.measure(View.MeasureSpec.makeMeasureSpec(1024, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY)); root.layout(0, 0, 1024, 600); ShadowLooper.idleMainLooper() }
        val res = LinkedHashMap<String, String>()
        fun grab(where: String) { layout(); for (v in all(root)) if (v is TextView && v.text.isNotBlank()) res.putIfAbsent(norm(v.text.toString()), where) }
        val subs = mapOf("eq" to listOf("Кривая", "Тембр", "Пресеты", "Настройки", "Ещё"), "dyn" to listOf("Компрессор", "Пресеты", "Тонко", "Лимитер", "Запас магнитолы", "Громкость"),
            "scene" to listOf("Режим", "Задержки и каналы", "Громкость", "Проверка", "Ещё"), "set" to listOf("Вид", "4 канала", "Подключение", "Движок и журнал"))
        val p = Engine.p
        for (cfg in listOf("m4", "st", "q4", "hp")) {
            p.listen = if (cfg == "hp") "hp" else "car"; p.matrix4 = cfg == "m4"; p.outCh = if (cfg == "q4") 4 else 2
            for ((pg, tab, key) in listOf(Triple("dash", "", ""), Triple("sound", "eq", "eq"), Triple("sound", "comp", "dyn"), Triple("sound", "lim", "dyn"), Triple("sound", "scene", "scene"), Triple("sound", "quad", ""), Triple("player", "", ""), Triple("set", "", "set"), Triple("about", "", ""), Triple("compat", "", ""))) {
                for (sv in (subs[key] ?: listOf(""))) {
                    runCatching { closeSheet.invoke(a, false) }; fPage.set(a, pg); if (tab.isNotEmpty()) fTab.set(a, tab); if (key.isNotEmpty()) sub[key] = sv
                    runCatching { show.invoke(a) }; grab("$cfg $pg:$tab $sv")
                    if (theme == "dark") break
                }
            }
            for (t in listOf("main", "eq", "flt", "comp", "lim")) { fChTab.set(a, t); runCatching { chanSheet.invoke(a, 0) }; grab("$cfg sheet $t") }
            runCatching { closeSheet.invoke(a, false) }
        }
        return res
    }
    @Test @Config(sdk = [29], qualifiers = "w1024dp-h600dp-land-mdpi") fun lost() {
        val old = texts("dark"); val sb = StringBuilder()
        for (th in listOf("glass", "cockpit", "studio")) { val nw = texts(th); val miss = old.filter { it.key !in nw.keys }
            sb.append("== $th: в классике ${old.size} надписей, в теме ${nw.size}, нет в теме ${miss.size}\n"); for ((k, w) in miss) sb.append("  [$w] ${k.take(110)}\n") }
        File("/tmp/lost.txt").writeText(sb.toString())
    }
}
