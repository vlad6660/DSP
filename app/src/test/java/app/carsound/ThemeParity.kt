package app.carsound

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** Все темы — одни и те же функции: на каждой странице и подвкладке те же подписи и кнопки, что в «Стекле»; схема — со всеми динамиками сайта. Отчёт /tmp/theme_parity.txt */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi")
class ThemeParity {
    private fun texts(v: View, out: MutableSet<String>) { if (!v.isShown) return
        if (v is TextView) { val t = v.text?.toString()?.trim().orEmpty(); if (t.length in 2..80 && !Regex("^[\\d\\s,.:+−\\-%дБмсГцкЧ]+$").matches(t)) out.add(t.replace(Regex("[\\d]+([,.]\\d+)?"), "#")) }
        if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out) }
    private fun views(v: View, out: MutableList<View>) { out.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) views(v.getChildAt(i), out) }
    @Test fun parity() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val keys = Theme.all.map { it.key }
        val pages = listOf("dash" to null, "sound/eq/Кривая" to "eq", "sound/eq/Тембр" to "eq", "sound/eq/Пресеты" to "eq", "sound/eq/Настройки" to "eq",
            "sound/scene/Режим" to "scene", "sound/scene/Задержки и каналы" to "scene", "sound/bass/Бас" to "bass", "sound/comp/Компрессор" to "dyn", "sound/space/Реверберация" to "space", "presets" to null, "player" to null)
        val res = HashMap<String, HashMap<String, Set<String>>>(); val spk = HashMap<String, String>()
        for (k in keys) for (lis in listOf("car", "hp")) {
            app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", k).putString("lang", "ru").putBoolean("simple", false).commit()
            runCatching { Engine.p.setListen(lis); Params.save(app, Engine.p) }
            val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
            Engine.p.setListen(lis); runCatching { Engine.p.applySite(JSONObject(File("/home/claude/vid/app/site_ford.json").readText())) }; Engine.changed()
            val fPage = cl.getDeclaredField("page").apply { isAccessible = true }; val fTab = cl.getDeclaredField("soundTab").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST") val sub = cl.getDeclaredField("subSel").apply { isAccessible = true }.get(a) as HashMap<String, String>
            val show = cl.dm("show").apply { isAccessible = true }; val root = a.window.decorView
            val m = res.getOrPut("$k/$lis") { HashMap() }
            for ((pg, sk) in pages) { val parts = pg.split("/")
                fPage.set(a, parts[0]); if (parts.size > 1) fTab.set(a, parts[1]); if (parts.size > 2 && sk != null) sub[sk] = parts[2]
                runCatching { show.invoke(a) }; ShadowLooper.idleMainLooper(200, java.util.concurrent.TimeUnit.MILLISECONDS)
                root.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(20000, View.MeasureSpec.AT_MOST)); root.layout(0, 0, 800, root.measuredHeight)
                val s = HashSet<String>(); texts(root, s); m[pg] = s
                if (pg == "dash") { val vs = ArrayList<View>(); views(root, vs); val cv = vs.filterIsInstance<CarView>().firstOrNull { it.isShown }
                    spk["$k/$lis"] = "hp=${Engine.p.hp()} " + if (cv == null) "нет схемы" else "схема: динамиков ${cv.all.size}, тянуть ${cv.onOneMove != null}" } }
            a.finish() }
        val sb = StringBuilder()
        for (k in keys) for (lis in listOf("car", "hp")) { sb.append("== $k / $lis — ${spk["$k/$lis"]}\n")
            val ref = res["glass/$lis"]!!; val cur = res["$k/$lis"]!!
            for ((pg, _) in pages) { val miss = (ref[pg] ?: emptySet()) - (cur[pg] ?: emptySet()); val extra = (cur[pg] ?: emptySet()) - (ref[pg] ?: emptySet())
                if (miss.isNotEmpty()) sb.append("  $pg НЕТ: ${miss.take(25)}\n"); if (extra.isNotEmpty() && k != "glass") sb.append("  $pg ЛИШНЕЕ: ${extra.take(12)}\n") } }
        File("/tmp/theme_parity.txt").writeText(sb.toString()); println(sb)
    }
}
