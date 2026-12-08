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

/** Кадры посреди переключения DSP вкл/выкл в «Карбоне» — видно, что рисуется во время смены страницы. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SwapShot {
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun carbonToggle() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", "carbon").putString("pal", "red").putString("lang", "ru").commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().windowFocusChanged(true).get(); val cl = MainActivity::class.java
        val root = a.window.decorView
        fun shot(n: String) { root.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1720, View.MeasureSpec.EXACTLY)); root.layout(0, 0, 800, 1720)
            val b = Bitmap.createBitmap(800, 1720, Bitmap.Config.ARGB_8888); root.draw(Canvas(b)); File("/tmp/swap").mkdirs(); FileOutputStream("/tmp/swap/$n.png").use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "dash"); cl.dm("build").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper(); shot("0_on")
        val tp = cl.dm("togglePower").apply { isAccessible = true }
        tp.invoke(a); shot("1_mid"); ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS); shot("2_off")
        tp.invoke(a); shot("3_mid"); ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS); shot("4_on")
        val content = cl.getDeclaredField("content").apply { isAccessible = true }.get(a) as android.view.ViewGroup
        tp.invoke(a)
        for (i in 0 until content.childCount) { val c = content.getChildAt(i); val b = Bitmap.createBitmap(800, 1720, Bitmap.Config.ARGB_8888); c.draw(Canvas(b))
            println("CHILD $i alpha(10,500)=" + (b.getPixel(10, 500) ushr 24) + " alpha(400,30)=" + (b.getPixel(400, 30) ushr 24) + " sz=${c.width}x${c.height} vis=${c.visibility}") }
        println("MID children=" + content.childCount + " " + (0 until content.childCount).joinToString { val c = content.getChildAt(it); c.javaClass.simpleName + " a=" + c.alpha + " bg=" + c.background?.javaClass?.simpleName + " op=" + c.background?.opacity })
    }
}
