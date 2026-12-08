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

/** Режим «DSP магнитолы»: главная и окно заднего канала. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HuShot {
    private fun run(tag: String, theme: String, w: Int, h: Int) {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", theme).putString("lang", "ru").commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
        Engine.p.huDelay = true; Engine.p.outCh = 2; Engine.p.matrix4 = false; Engine.changed()
        val root = a.window.decorView
        fun shot(n: String) { root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
            root.viewTreeObserver.dispatchOnPreDraw(); ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS); root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); root.draw(Canvas(b)); File("/tmp/hu").mkdirs(); FileOutputStream("/tmp/hu/${tag}_$n.png").use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "dash"); cl.dm("build").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper(); shot("dash")
        cl.getDeclaredField("chTab").apply { isAccessible = true }.set(a, "main"); cl.dm("chanSheet", Int::class.java).apply { isAccessible = true }.invoke(a, 2); shot("ch2")
    }
    private fun bass(tag: String, theme: String, w: Int, h: Int) {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", theme).putString("lang", "ru").commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
        BassPresets.apply(Engine.p.bass, "soft"); Engine.changed()
        cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "sound"); cl.getDeclaredField("soundTab").apply { isAccessible = true }.set(a, "bass"); cl.dm("build").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper()
        val root = a.window.decorView; root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); root.draw(Canvas(b)); File("/tmp/hu").mkdirs(); FileOutputStream("/tmp/hu/bass_$tag.png").use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun eqBass(mode: String) {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", "glass").putString("lang", "ru").commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
        val P = Engine.p; val f = Params.freqsN(P.nBands); for (k in f.indices) P.userN[k] = if (f[k] <= 80) 8.0 else if (f[k] < 200) 3.0 else 0.0
        BassPresets.apply(P.bass, "pump"); P.bass.eqMode = mode; Engine.changed()
        for ((pg, tab) in listOf("dash" to "", "sound" to "eq")) {
            cl.getDeclaredField("page").apply { isAccessible = true }.set(a, pg); cl.getDeclaredField("soundTab").apply { isAccessible = true }.set(a, tab.ifEmpty { "eq" }); cl.dm("build").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper()
            val root = a.window.decorView; root.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1720, View.MeasureSpec.EXACTLY)); root.layout(0, 0, 800, 1720)
            (cl.getDeclaredField("curScroll").apply { isAccessible = true }.get(a) as? android.widget.ScrollView)?.scrollTo(0, if (pg == "dash") 700 else 0); root.layout(0, 0, 800, 1720)
            val b = Bitmap.createBitmap(800, 1720, Bitmap.Config.ARGB_8888); root.draw(Canvas(b)); File("/tmp/hu").mkdirs(); FileOutputStream("/tmp/hu/eqb_${mode}_$pg.png").use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun eqBassPh() = eqBass("max")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun eqBassCapPh() = eqBass("cap")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun bassPh() = bass("ph", "glass", 800, 1720)
    @Test @Config(sdk = [29], qualifiers = "w1024dp-h600dp-land-mdpi") fun bassHu() = bass("hu", "studio", 1024, 600)
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun glassPh() = run("glph", "glass", 800, 1720)
    @Test @Config(sdk = [29], qualifiers = "w1024dp-h600dp-land-mdpi") fun studioHu() = run("sthu", "studio", 1024, 600)
}
