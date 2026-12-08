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

/** Снимки тем со своими фишками: главная, эквалайзер, бас, настройки, плеер. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FxShots {
    private fun run(tag: String, themes: List<String>) {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        for (th in themes) {
            app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", th).putString("lang", "ru").commit()
            val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
            val fP = cl.getDeclaredField("page").apply { isAccessible = true }; val fT = cl.getDeclaredField("soundTab").apply { isAccessible = true }; val build = cl.dm("build").apply { isAccessible = true }
            for (pg in listOf("dash", "sound:eq", "sound:bass", "set", "player")) {
                val parts = pg.split(":"); fP.set(a, parts[0]); if (parts.size > 1) fT.set(a, parts[1]); build.invoke(a); ShadowLooper.idleMainLooper()
                val root = a.window.decorView; val w = root.width.takeIf { it > 0 } ?: 800; val h = root.height.takeIf { it > 0 } ?: 1720
                root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
                val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); root.draw(Canvas(b)); File("/tmp/fx").mkdirs()
                FileOutputStream("/tmp/fx/${tag}_${th}_${pg.replace(':', '_')}.png").use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
            }
        }
    }
    private val all = listOf("halloween", "newyear", "forest", "ocean", "neon", "amoled", "dark")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun phone() = run("ph", all)
    @Test @Config(sdk = [29], qualifiers = "w1024dp-h600dp-land-mdpi") fun hu() = run("hu", all)
}
