package app.carsound

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream

/** Снимки Pro с «цветами по исполнителю»: только эффекты Android и свой движок (root), две темы. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProShot {
    private fun run(theme: String, pal: String, ext: Boolean) {
        val app = org.robolectric.RuntimeEnvironment.getApplication(); val w = 800; val h = 2600
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", theme).putString("pal_$theme", pal).putString("lang", "ru").putBoolean("simple", false).putBoolean("pathCol", true).putBoolean("uiExt", ext).commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java; ShadowLooper.idleMainLooper()
        val root = a.window.decorView
        val fPage = cl.getDeclaredField("page").apply { isAccessible = true }; val fTab = cl.getDeclaredField("soundTab").apply { isAccessible = true }
        val show = cl.dm("show").apply { isAccessible = true }
        fun shot(n: String) { repeat(2) { root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h); root.viewTreeObserver.dispatchOnPreDraw(); ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS) }
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); root.draw(Canvas(b)); File("/tmp/pro").mkdirs(); FileOutputStream("/tmp/pro/${theme}_$n.png").use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        fun pg(p: String, t: String = "") { fPage.set(a, p); if (t.isNotEmpty()) fTab.set(a, t); show.invoke(a); ShadowLooper.idleMainLooper() }
        val p = Engine.p; p.enabled = true; p.androidFx = true; p.huDelay = false; p.comp.on = true; p.lim.on = true; p.bass.on = true
        for ((st, md) in listOf("android" to Mode.STEREO, "engine" to Mode.ROOT)) {
            p.mode = md; p.listen = "car"; Engine.changed()
            pg("dash"); shot("${st}_dash"); pg("sound", "bass"); shot("${st}_bass"); pg("sound", "comp"); shot("${st}_dyn"); pg("sound", "eq"); shot("${st}_eq"); pg("sound", "scene"); shot("${st}_scene")
        }
        // наушники с профилем AutoEQ (без движка — сцена серая)
        p.mode = Mode.STEREO; p.listen = "hp"; AutoEqDb.load(app)
        val e = AutoEqDb.search("hd 650").first { it.src == "oratory1990" }
        e.curve()!!.copyInto(p.hpEq); p.hpEqName = "${e.name} · ${e.src}"; p.hpEqF = "${e.pre}|${e.f}"; Engine.changed()
        pg("sound", "scene"); shot("hp"); pg("sound", "eq"); shot("hp_eq"); pg("dash"); shot("hp_dash")
        cl.getDeclaredField("aeqQ").apply { isAccessible = true }.set(a, "hd 6")
        cl.dm("autoEqSheet").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper(500, java.util.concurrent.TimeUnit.MILLISECONDS); shot("autoeq")
        cl.dm("closeSheet", Boolean::class.java).apply { isAccessible = true }.invoke(a, false)
        p.listen = "car"; p.mode = Mode.STEREO; Engine.changed()
        @Suppress("UNCHECKED_CAST") val sb = cl.getDeclaredField("subSel").apply { isAccessible = true }.get(a) as HashMap<String, String>
        p.space.applyRev(RevPresets.list[3]); p.space.applyDl(DlPresets.list[1]); Engine.changed()
        for (t in listOf("Реверберация", "Дилей", "Комнаты", "Ширина")) { sb["space"] = t; pg("sound", "space"); shot("space_" + t) }
        sb["set"] = "Файлы"; pg("set"); shot("files")
        p.space.revOn = false; p.space.dlOn = false; Engine.changed(); pg("set"); shot("set")
        // весь эквалайзер окном (с главной) при расширенном виде: кривая — на первой подвкладке
        @Suppress("UNCHECKED_CAST") val ss = cl.getDeclaredField("subSel").apply { isAccessible = true }.get(a) as HashMap<String, String>; ss.remove("eqS")
        cl.dm("openSheet", String::class.java, kotlin.jvm.functions.Function0::class.java).apply { isAccessible = true }.invoke(a, "Эквалайзер", { cl.dm("withListen", View::class.java).apply { isAccessible = true }.invoke(a, cl.dm("eqBody", String::class.java).apply { isAccessible = true }.invoke(a, "eqS")) as View })
        ShadowLooper.idleMainLooper(); shot("eq_sheet"); cl.dm("closeSheet", Boolean::class.java).apply { isAccessible = true }.invoke(a, false)
        @Suppress("UNCHECKED_CAST") val sub = cl.getDeclaredField("subSel").apply { isAccessible = true }.get(a) as HashMap<String, String>
        sub["set"] = "Подключение"; pg("set"); shot("conn")
        cl.dm("modeSheet").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper(); shot("modes")
    }
    @Test @Config(sdk = [34], qualifiers = "w400dp-h1300dp-port-xhdpi") fun glass() = run("glass", "violet", false)
    @Test @Config(sdk = [34], qualifiers = "w400dp-h1300dp-port-xhdpi") fun cockpit() = run("cockpit", "amber", true)
}
