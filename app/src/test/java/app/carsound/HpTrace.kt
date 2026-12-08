package app.carsound

import android.view.View
import android.view.ViewGroup
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Наушники — без следов машины: обходит все страницы и подвкладки в режиме наушников и выписывает тексты со «следами» машины в /tmp/hptrace.txt. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi")
class HpTrace {
    private fun all(v: View?, acc: ArrayList<View> = ArrayList()): ArrayList<View> { if (v == null) return acc; acc.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), acc); return acc }
    @Test fun trace() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", "glass").putString("lang", "ru").putBoolean("hints", true).commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
        Engine.p.setListen("hp")
        val fPage = cl.getDeclaredField("page").apply { isAccessible = true }; val fTab = cl.getDeclaredField("soundTab").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") val sub = cl.getDeclaredField("subSel").apply { isAccessible = true }.get(a) as HashMap<String, String>
        val show = cl.dm("show").apply { isAccessible = true }
        val root = a.window.decorView
        for (n in listOf("eqPanelOpen", "dqPanelOpen")) runCatching { Class.forName("app.carsound.PageEqKt").getDeclaredField(n).apply { isAccessible = true }.setBoolean(null, true) }
        runCatching { for (c in listOf("app.carsound.PageEqKt", "app.carsound.PageDynEqKt")) for (fl in Class.forName(c).declaredFields) if (fl.type == Boolean::class.javaPrimitiveType && fl.name.endsWith("Open")) { fl.isAccessible = true; fl.setBoolean(null, true) } }
        Engine.p.eqDyn = true
        fun lay() { root.measure(View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2600, View.MeasureSpec.EXACTLY)); root.layout(0, 0, 1200, 2600) }
        val bad = Regex("дребез|обнима|гуд[яиеу]|гул |резонанс кабин|кабин|стоек|стойк|потолк|лобов|торпед|стекл|стёкл|магнитол|салон|машин|автомоб|дорог|трасс|стоянк|двер|сабвуф|\\bсаб\\b|пищалк|багаж|пассаж|водител|кузов|динамик", RegexOption.IGNORE_CASE)
        val hits = LinkedHashMap<String, String>()
        val tabNames = listOf("Кривая", "Тембр", "Пресеты", "Настройки", "Ещё", "Компрессор", "Тонко", "Лимитер", "Запас магнитолы", "Loudness и бас-буст", "Бас", "Мягкость", "Компрессор баса", "Лимитер баса", "Защита", "Режим", "Задержки и каналы", "Громкость", "Проверка", "Вид", "4 канала", "Магнитола", "Подключение", "Обучение", "Реверберация", "Дилей", "Комнаты", "Ширина", "Файлы")
        val pages = listOf("dash" to "", "sound" to "comp", "sound" to "bass", "sound" to "space", "sound" to "scene", "sound" to "eq", "presets" to "", "player" to "", "set" to "", "about" to "")
        for ((pg, tb) in pages) {
            fun open(s: String?) { fPage.set(a, pg); if (tb.isNotEmpty()) fTab.set(a, tb); val key = when { pg == "sound" && tb == "comp" -> "dyn"; pg == "sound" -> tb; else -> pg }
                if (s != null) sub[key] = s; show.invoke(a); ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS); lay() }
            runCatching { open(null) }
            val names = all(root).filterIsInstance<android.widget.TextView>().map { it.text.toString() }.toSet()
            for (s in listOf<String?>(null) + tabNames.filter { it in names }) { runCatching { open(s) }
                for (v in all(root)) { if (v !is android.widget.TextView || !v.isShown) continue; val t = v.text.toString(); if (t.isBlank() || !bad.containsMatchIn(t)) continue
                    hits.putIfAbsent(t.take(160), "$pg/$tb/${s ?: ""}") } }
        }
        val sb = StringBuilder(); for ((t, w) in hits) sb.append(w).append("  →  ").append(t.replace('\n', ' ')).append('\n')
        java.io.File("/tmp/hptrace.txt").writeText(sb.toString()); println(sb)
    }
}
