package app.carsound

import android.view.View
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Утечка памяти: сколько остаётся занятым после каждой перерисовки экрана (после сборки мусора). */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi")
class LeakTest {
    private fun used(): Long { repeat(4) { System.gc(); System.runFinalization(); Thread.sleep(60) }; val r = Runtime.getRuntime(); return r.totalMemory() - r.freeMemory() }
    private fun histo(): Map<String, Long> { val ph = Class.forName("java.lang.ProcessHandle"); val pid = ph.getMethod("pid").invoke(ph.getMethod("current").invoke(null)) as Long
        val pr = ProcessBuilder("jmap", "-histo:live", pid.toString()).redirectErrorStream(true).start(); val out = pr.inputStream.bufferedReader().readText(); pr.waitFor()
        val m = HashMap<String, Long>(); for (l in out.lines()) { val a = l.trim().split(Regex("\\s+")); if (a.size >= 4 && a[0].endsWith(":")) m[a[3]] = a[1].toLong() }; return m }
    @Test fun whatGrows() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", "glass").putString("lang", "ru").putBoolean("simple", false).commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
        val fPage = cl.getDeclaredField("page").apply { isAccessible = true }; val show = cl.dm("show").apply { isAccessible = true }
        val content = cl.getDeclaredField("content").apply { isAccessible = true }.get(a) as android.view.ViewGroup
        val fTab = cl.getDeclaredField("soundTab").apply { isAccessible = true }
        fun tick() { ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS) }   // время идёт, как на устройстве
        val sb = StringBuilder()
        for ((pg, tb) in listOf("dash" to "", "sound" to "space", "sound" to "scene", "sound" to "eq", "sound" to "comp", "set" to "", "dash" to "hp", "sound" to "space", "sound" to "scene", "sound" to "eq", "simple" to "hp")) {
            if (tb == "hp" || pg == "simple") { Engine.p.setListen("hp") }
            fPage.set(a, pg); if (tb.isNotEmpty() && tb != "hp") fTab.set(a, tb)
            repeat(30) { show.invoke(a); tick() }
            val h0 = histo(); var maxKids = 0; repeat(150) { show.invoke(a); Engine.changed(); tick(); maxKids = maxOf(maxKids, content.childCount) }; val h1 = histo()
            // только объекты приложения и Android (внутренности Robolectric — не в счёт)
            val d = h1.map { (k, v) -> k to (v - (h0[k] ?: 0)) }.filter { it.second > 100 && (it.first.startsWith("app.carsound") || it.first.startsWith("android.")) }.sortedByDescending { it.second }.take(6)
            sb.append("$pg $tb: страниц в окне макс. $maxKids; растёт: ").append(if (d.isEmpty()) "ничего" else d.joinToString { "${it.first} +${it.second / 200.0}" }).append('\n') }
        java.io.File("/tmp/leak_grow.txt").writeText(sb.toString())
    }
    @Test fun perShow() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", System.getProperty("leak.theme") ?: "glass").putString("lang", "ru").putBoolean("simple", false).commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
        val fPage = cl.getDeclaredField("page").apply { isAccessible = true }; val fTab = cl.getDeclaredField("soundTab").apply { isAccessible = true }
        val show = cl.dm("show").apply { isAccessible = true }
        val root = a.window.decorView
        val sb = StringBuilder()
        for ((pg, tb) in listOf("dash" to "", "sound" to "comp", "sound" to "bass", "sound" to "scene", "sound" to "eq", "presets" to "", "player" to "", "set" to "")) {
            fPage.set(a, pg); if (tb.isNotEmpty()) fTab.set(a, tb)
            repeat(20) { show.invoke(a); ShadowLooper.idleMainLooper() }
            val m0 = used()
            repeat(150) { show.invoke(a); ShadowLooper.idleMainLooper(); root.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1720, View.MeasureSpec.EXACTLY)); root.layout(0, 0, 800, 1720) }
            val m1 = used()
            sb.append(String.format("%-14s +%6.1f КБ на перерисовку (всего %d МБ)\n", "$pg $tb", (m1 - m0) / 150.0 / 1024, m1 / 1048576))
        }
        java.io.File("/tmp/leak.txt").writeText(sb.toString()); println(sb)
    }
}
