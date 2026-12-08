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

/** Снимки простого режима (новая установка): телефон целиком и магнитола 7". */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SimpleShot {
    private fun run(tag: String, w: Int, h: Int, hp: Boolean = false) {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", "glass").putString("lang", "ru").commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); ShadowLooper.idleMainLooper()
        Engine.p.bbOn = true; Engine.p.bbDb = 4.0; if (hp) Engine.p.setListen("hp"); Engine.changed()
        MainActivity::class.java.dm("build").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper()
        val root = a.window.decorView
        repeat(2) { root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
            root.viewTreeObserver.dispatchOnPreDraw(); ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS) }
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); root.draw(Canvas(b)); File("/tmp/simple").mkdirs()
        FileOutputStream("/tmp/simple/$tag.png").use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test @Config(sdk = [34], qualifiers = "w400dp-h1400dp-port-xhdpi") fun phone() = run("phone", 800, 2800)
    @Test @Config(sdk = [34], qualifiers = "w400dp-h1400dp-port-xhdpi") fun phoneHp() = run("phone_hp", 800, 2800, true)
    @Test @Config(sdk = [33], qualifiers = "w1024dp-h600dp-land-mdpi") fun hu() = run("hu", 1024, 600)
}
