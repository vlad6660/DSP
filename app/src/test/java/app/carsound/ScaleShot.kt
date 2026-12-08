package app.carsound

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream

/** Снимки экранов при заданном масштабе: надписи, которые не влезли, обведены красным. /tmp/scale/<тема>_<масштаб>_<страница>.png */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScaleShot {
    private fun all(v: View?, acc: ArrayList<View> = ArrayList()): ArrayList<View> { if (v == null) return acc; acc.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), acc); return acc }
    private fun shoot(lang: String, w: Int, h: Int) {
        val list = (System.getenv("SHOTS") ?: File("/tmp/scale_list.txt").readText()).trim().lines()   // тема масштаб страница[:вкладка]
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        for (line in list) { val (th, sc, pg) = line.trim().split(" ")
            app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", th).putString("lang", lang).putFloat("scale", sc.toFloat() / 100f).commit(); L.set(app, lang)
            val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
            val parts = pg.split(":"); cl.getDeclaredField("page").apply { isAccessible = true }.set(a, parts[0]); if (parts.size > 1) cl.getDeclaredField("soundTab").apply { isAccessible = true }.set(a, parts[1])
            cl.dm("show").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper()
            val root = a.window.decorView
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h); ShadowLooper.idleMainLooper()
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); root.draw(c)
            val pn = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 3f; color = 0xFFFF2020.toInt() }; val loc = IntArray(2)
            for (v in all(root)) { if (v !is TextView || !v.isShown || v.width <= 0) continue; val l = v.layout ?: continue
                var bad = false; for (i in 0 until l.lineCount) if (l.getEllipsisCount(i) > 0) bad = true
                if (l.height > v.height - v.totalPaddingTop - v.totalPaddingBottom + 2) bad = true
                if (bad) { v.getLocationInWindow(loc); c.drawRect(loc[0].toFloat(), loc[1].toFloat(), (loc[0] + v.width).toFloat(), (loc[1] + v.height).toFloat(), pn) } }
            File("/tmp/scale").mkdirs(); FileOutputStream("/tmp/scale/${lang}_${th}_${sc}_${pg.replace(':', '-')}.png").use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun low() = shoot(System.getenv("SLANG") ?: "ru", 1024, 600)
}
