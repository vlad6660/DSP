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

/** Снимки новых экранов 1.0.40 для просмотра глазами: /tmp/review/<имя>.jpg (телефон) и /tmp/review/hu_<имя>.jpg (магнитола). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReviewShots {
    private lateinit var a: MainActivity
    private val cl = MainActivity::class.java
    private fun fld(n: String) = cl.getDeclaredField(n).apply { isAccessible = true }
    private fun idle() { ShadowLooper.idleMainLooper(); ShadowLooper.runUiThreadTasksIncludingDelayedTasks() }
    private fun go(page: String, tab: String? = null, key: String? = null, sub: String? = null) {
        fld("page").set(a, page); if (tab != null) fld("soundTab").set(a, tab)
        @Suppress("UNCHECKED_CAST") val m = fld("subSel").get(a) as HashMap<String, String>; if (key != null && sub != null) m[key] = sub
        cl.dm("build").apply { isAccessible = true }.invoke(a); idle() }
    private fun snap(name: String, scroll: Int = 0) { (fld("curScroll").get(a) as? android.widget.ScrollView)?.scrollTo(0, scroll)
        val r = a.window.decorView; val w = r.width.takeIf { it > 0 } ?: 1080; val h = r.height.takeIf { it > 0 } ?: 2340
        r.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); r.layout(0, 0, w, h)
        (fld("sheet").get(a) as? View)?.let { it.alpha = 1f; (it as? android.view.ViewGroup)?.getChildAt(0)?.translationY = 0f }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); r.draw(Canvas(bmp))
        File("/tmp/review").mkdirs(); FileOutputStream(File("/tmp/review/$name.jpg")).use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) } }
    private fun dialog(name: String) { val d = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog() ?: return; val v = d.window!!.decorView
        val w = 1000; v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2200, View.MeasureSpec.AT_MOST)); v.layout(0, 0, w, v.measuredHeight)
        val bmp = Bitmap.createBitmap(w, v.measuredHeight.coerceAtLeast(10), Bitmap.Config.ARGB_8888); val c = Canvas(bmp); c.drawColor(0xFF202530.toInt()); v.draw(c)
        FileOutputStream(File("/tmp/review/$name.jpg")).use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }; d.dismiss(); idle() }
    private fun start(theme: String = "glass") { val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", theme).putString("lang", "ru").putBoolean("hints", true).commit(); L.set(app, "ru")
        a = Robolectric.buildActivity(MainActivity::class.java).setup().windowFocusChanged(true).get(); idle()
        Engine.p.allSpk.clear(); Engine.p.allSpk.add(Params.Spk("FL", "nch", "c16", -0.7, 0.3, -1.6)); Engine.p.allSpk.add(Params.Spk("FR", "nch", "c16", 0.7, 0.3, -1.6))
        Engine.p.allSpk.add(Params.Spk("RL", "sub", "tube30", -0.5, 0.2, 1.2)); Engine.p.allSpk.add(Params.Spk("RL", "tw", "tw25", -0.6, 0.6, 1.0)) }
    private fun find(v: View, t: String): View? { if (v is android.widget.TextView && v.text.toString() == t) return v
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), t)?.let { return it }; return null }
    private fun click(t: String) { find(a.window.decorView, t)?.performClick() ?: println("REVIEW нет кнопки: $t"); idle() }
    private fun all() {
        go("sound", "bass", "bass", "Бас"); snap("bass"); snap("bass2", 900); click("✨ Упругий удар"); dialog("confirm_bassai"); click("✨ Под мою систему"); dialog("confirm_basssys")
        go("sound", "eq", "eq", "Тембр"); snap("tone"); click("✨ Для трассы"); dialog("confirm_tone")
        go("presets"); snap("presets"); snap("presets2", 1600)
        cl.dm("tapAi", String::class.java).apply { isAccessible = true }.invoke(a, "ai_deep"); idle(); dialog("confirm_ai")
        cl.dm("tapMaster", String::class.java).apply { isAccessible = true }.invoke(a, "bass"); idle(); dialog("confirm_bass")
        go("sound", "comp", "dyn", "Лимитер"); snap("limiter"); snap("limiter2", 1400)
        go("sound", "space", "space", "Импульс"); snap("impulse")
        cl.dm("filesSheet").apply { isAccessible = true }.invoke(a); idle(); snap("files"); cl.dm("closeSheet", Boolean::class.java).apply { isAccessible = true }.invoke(a, false); idle()
        go("set", null, "set", "Пульт"); snap("remote")
        go("sound", "eq", "eq", "Пресеты"); snap("eqpresets")
        Engine.p.setListen("hp"); go("presets"); snap("hp_presets"); go("sound", "scene", "scene", "Режим"); snap("hp_scene"); go("set", null, "set", "Магнитола"); snap("hp_settings"); Engine.p.setListen("car")
    }
    @Test @Config(sdk = [34], qualifiers = "w360dp-h780dp-port-xxhdpi") fun phone() { start(); all() }
    @Test @Config(sdk = [33], qualifiers = "w1024dp-h600dp-land-mdpi") fun hu() { start("studio"); go("presets"); snap("hu_presets"); go("sound", "comp", "dyn", "Лимитер"); snap("hu_limiter"); go("sound", "space", "space", "Импульс"); snap("hu_impulse") }
}
