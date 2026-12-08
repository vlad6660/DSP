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
class GarageShot {
    private fun run(tag: String, themes: List<String>) {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        for (th in themes) {
            app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", th).putString("lang", "ru").putBoolean("simple", false).commit()
            val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
            val fP = cl.getDeclaredField("page").apply { isAccessible = true }; val fT = cl.getDeclaredField("soundTab").apply { isAccessible = true }; val build = cl.dm("build").apply { isAccessible = true }
            for (pg in listOf("dash")) {
                val parts = pg.split(":"); fP.set(a, parts[0]); if (parts.size > 1) fT.set(a, parts[1]); build.invoke(a); ShadowLooper.idleMainLooper()
                val root = a.window.decorView; val w = root.width.takeIf { it > 0 } ?: 800; val h = root.height.takeIf { it > 0 } ?: 1720
                root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
                val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); root.draw(Canvas(b)); File("/tmp/gar").mkdirs()
                FileOutputStream("/tmp/gar/${tag}_${th}_${pg.replace(':', '_')}.png").use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
                val sc = cl.getDeclaredField("curScroll").apply { isAccessible = true }.get(a) as? android.widget.ScrollView
                val ch = sc?.getChildAt(0); if (ch != null) { ch.measure(View.MeasureSpec.makeMeasureSpec(sc.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); ch.layout(0, 0, ch.measuredWidth, ch.measuredHeight)
                    val fb = Bitmap.createBitmap(ch.measuredWidth.coerceAtLeast(1), ch.measuredHeight.coerceIn(1, 6000), Bitmap.Config.ARGB_8888); val cv = Canvas(fb); cv.drawColor(android.graphics.Color.BLACK); ch.draw(cv)
                    FileOutputStream("/tmp/gar/full_${tag}_${th}.png").use { fb.compress(Bitmap.CompressFormat.PNG, 90, it) } }
            }
        }
    }
    private val all = listOf("garage", "cockpit", "carbon", "studio", "aurora")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun phone() = run("ph", all)
    @Test @Config(sdk = [29], qualifiers = "w1024dp-h600dp-land-mdpi") fun hu() = run("hu", all)
}
