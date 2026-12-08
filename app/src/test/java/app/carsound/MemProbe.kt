package app.carsound

import android.view.View
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Утечки памяти: каждый экран открывается много раз подряд — память после сборки мусора не должна расти. Отчёт: /tmp/memprobe.txt */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi")
class MemProbe {
    @Test fun pages() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", "glass").putString("lang", "ru").putBoolean("simple", false).commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
        val fPage = cl.getDeclaredField("page").apply { isAccessible = true }; val fTab = cl.getDeclaredField("soundTab").apply { isAccessible = true }
        val show = cl.dm("show").apply { isAccessible = true }; val root = a.window.decorView
        @Suppress("UNCHECKED_CAST") val sub = cl.getDeclaredField("subSel").apply { isAccessible = true }.get(a) as HashMap<String, String>
        fun used(): Long { repeat(3) { System.gc(); Thread.sleep(30) }; val r = Runtime.getRuntime(); return (r.totalMemory() - r.freeMemory()) / (1 shl 20) }
        val sb = StringBuilder()
        val pages = listOf("dash" to "", "sound" to "comp", "sound" to "bass", "sound" to "space", "sound" to "scene", "sound" to "eq", "presets" to "", "player" to "", "set" to "")
        for ((pg, tb) in pages) for (s in listOf<String?>(null) + (if (pg == "sound" && tb == "scene") listOf("Задержки и каналы") else emptyList())) {
            fun open() { fPage.set(a, pg); if (tb.isNotEmpty()) fTab.set(a, tb); if (s != null) sub["scene"] = s; show.invoke(a); ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS)
                root.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1720, View.MeasureSpec.EXACTLY)); root.layout(0, 0, 800, 1720) }
            open(); val m0 = used(); repeat(40) { open() }; val m1 = used()
            val l = "$pg/$tb/${s ?: ""}: ${m0} → ${m1} МБ (+${m1 - m0} за 40 открытий)"; println(l); sb.append(l).append('\n') }
        java.io.File("/tmp/memprobe.txt").writeText(sb.toString())
    }
}
