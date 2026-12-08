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

/** Снимки: окно «Режим вывода» (2 канала + матрица) и раздел наушников без Shizuku. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ModeShot {
    @Test @Config(sdk = [34], qualifiers = "w400dp-h1500dp-port-xhdpi") fun shots() {
        val app = org.robolectric.RuntimeEnvironment.getApplication(); val w = 800; val h = 3000
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", "glass").putString("lang", "ru").putBoolean("simple", false).commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java; ShadowLooper.idleMainLooper()
        val root = a.window.decorView
        fun shot(n: String) { repeat(2) { root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h); root.viewTreeObserver.dispatchOnPreDraw(); ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS) }
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); root.draw(Canvas(b)); File("/tmp/modes").mkdirs(); FileOutputStream("/tmp/modes/$n.png").use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val p = Engine.p; p.enabled = true; p.mode = Mode.STEREO; p.huDelay = false; p.outCh = 2; p.matrix4 = true; p.matrixKind = "soft"; p.matrixPos = "fixed"; Engine.changed()
        cl.dm("modeSheet").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper(); shot("mode")
        cl.dm("closeSheet", Boolean::class.java).apply { isAccessible = true }.invoke(a, false)
        p.listen = "hp"; Engine.changed()
        cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "sound"); cl.getDeclaredField("soundTab").apply { isAccessible = true }.set(a, "scene")
        cl.dm("show").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper(); shot("hp")
    }
}
