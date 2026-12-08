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

/** Скриншоты для темы на 4PDA: /tmp/forum/NN_имя.png — в том порядке, в котором их добавлять в шапку. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ForumShots {
    private lateinit var a: MainActivity
    private val cl = MainActivity::class.java
    private fun fld(n: String) = cl.getDeclaredField(n).apply { isAccessible = true }
    private fun idle() { ShadowLooper.idleMainLooper(); ShadowLooper.runUiThreadTasksIncludingDelayedTasks() }
    private fun go(page: String, tab: String? = null, key: String? = null, sub: String? = null) {
        fld("page").set(a, page); if (tab != null) fld("soundTab").set(a, tab)
        @Suppress("UNCHECKED_CAST") val m = fld("subSel").get(a) as HashMap<String, String>; if (key != null && sub != null) m[key] = sub
        cl.dm("build").apply { isAccessible = true }.invoke(a); idle() }
    private fun live() { ShizukuBridge.looping = true; Procs.volDb = -18.0; for (i in 0..3) { Procs.chLev[i] = -14.0 - 3 * i; Procs.hpLev[i] = -12.0 - 4 * i }
        Procs.compRed = 2.5; Procs.limCut = 0.4; Procs.peak = -1.2; Procs.peakAt = System.currentTimeMillis() }
    private fun snap(name: String, scroll: Int = 0) { live(); (fld("curScroll").get(a) as? android.widget.ScrollView)?.scrollTo(0, scroll)
        val r = a.window.decorView; val w = r.width.takeIf { it > 0 } ?: 1080; val h = r.height.takeIf { it > 0 } ?: 2340
        r.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); r.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); r.draw(Canvas(bmp))
        File("/tmp/forum").mkdirs(); FileOutputStream(File("/tmp/forum/$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun dialog(name: String) { val d = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog() ?: return; val v = d.window!!.decorView
        val w = 1080; v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.AT_MOST)); v.layout(0, 0, w, v.measuredHeight)
        val bmp = Bitmap.createBitmap(w, v.measuredHeight.coerceAtLeast(10), Bitmap.Config.ARGB_8888); val c = Canvas(bmp); c.drawColor(0xFF1B1F27.toInt()); v.draw(c)
        FileOutputStream(File("/tmp/forum/$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }; d.dismiss(); idle() }
    private fun start(theme: String) { val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", theme).putString("lang", "ru").putBoolean("hints", true).commit(); L.set(app, "ru")
        a = Robolectric.buildActivity(MainActivity::class.java).setup().windowFocusChanged(true).get(); idle()
        val p = Engine.p; p.allSpk.clear()
        p.allSpk.add(Params.Spk("FL", "nch", "c16", -0.7, 0.3, -1.6)); p.allSpk.add(Params.Spk("FR", "nch", "c16", 0.7, 0.3, -1.6))
        p.allSpk.add(Params.Spk("RL", "nch", "o69", -0.6, 0.4, 1.0)); p.allSpk.add(Params.Spk("RR", "nch", "o69", 0.6, 0.4, 1.0))
        p.allSpk.add(Params.Spk("SB", "sub", "c30", 0.0, 0.2, 1.6))
        // живая картинка: поправленная кривая EQ, тембр и «Бас»
        AiPresets.applyEq(p, "aieq_v"); p.toneOn = true; p.tone[0] = 3.0; p.tone[1] = -1.0; p.tone[2] = 1.0; p.tone[3] = 1.5
        BassPresets.apply(p.bass, "ai_clean"); p.deEss = 0.5; Engine.changed(); idle() }
    private fun phoneSet() {
        go("dash"); snap("01_scena")
        go("sound", "eq", "eq", "Кривая"); snap("02_ekvalaizer")
        go("sound", "eq", "eq", "Тембр"); snap("03_tembr")
        go("presets"); snap("04_presety")
        cl.dm("tapMaster", String::class.java).apply { isAccessible = true }.invoke(a, "phonk"); idle(); dialog("05_presety_okno")
        go("sound", "bass", "bass", "Бас"); snap("06_bas")
        go("sound", "comp", "dyn", "Лимитер"); snap("07_limiter")
        go("sound", "space", "space", "Реверберация"); snap("08_prostranstvo")
        go("sound", "scene", "scene", "Задержки и каналы"); snap("09_kanaly")
        go("set", null, "set", "Пульт"); snap("10_pult")
        Engine.p.setListen("hp"); go("sound", "scene", "scene", "Режим"); snap("11_naushniki", 1500); Engine.p.setListen("car")
    }
    @Test @Config(sdk = [34], qualifiers = "w360dp-h780dp-port-xxhdpi") fun phone() { start("glass"); phoneSet() }
    @Test @Config(sdk = [33], qualifiers = "w1024dp-h600dp-land-mdpi") fun headUnit() { start("studio")
        go("dash"); snap("12_magnitola_scena"); go("sound", "eq", "eq", "Кривая"); snap("13_magnitola_eq"); go("presets"); snap("14_magnitola_presety"); go("sound", "bass", "bass", "Бас"); snap("15_magnitola_bas") }
    @Test @Config(sdk = [34], qualifiers = "w800dp-h1280dp-port-mdpi") fun tablet() { start("aurora"); go("dash"); snap("16_planshet") }
}
