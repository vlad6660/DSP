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

/** Снимки «Цвета по исполнителю» в двух темах: магнитола, вкладка «Бас» (движок и Android) и «Вид» с легендой. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PathShot {
    private fun run(theme: String, pal: String) {
        val app = org.robolectric.RuntimeEnvironment.getApplication(); val w = 1024; val h = 1500
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", theme).putString("pal_$theme", pal).putString("lang", "ru").putBoolean("simple", true).putBoolean("pathCol", true).commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java; ShadowLooper.idleMainLooper()
        val p = Engine.p; p.enabled = true; p.mode = Mode.STEREO; p.androidFx = true; p.huDelay = false; p.comp.on = true; Engine.changed()
        val root = a.window.decorView
        fun shot(n: String) { repeat(2) { root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h); root.viewTreeObserver.dispatchOnPreDraw(); ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS) }
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); root.draw(Canvas(b)); File("/tmp/pathshot").mkdirs(); FileOutputStream("/tmp/pathshot/$n.png").use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        cl.dm("build").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper(); shot("${theme}_${pal}_simple")
        cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "set"); cl.dm("show").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper(); shot("${theme}_${pal}_set")
    }
    @Test @Config(sdk = [33], qualifiers = "w1024dp-h1500dp-land-mdpi") fun glass() = run("glass", "violet")
    @Test @Config(sdk = [33], qualifiers = "w1024dp-h1500dp-land-mdpi") fun cockpit() = run("cockpit", "amber")
}
