package app.carsound

import android.view.View
import android.view.ViewGroup
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** На главной каждой темы кривая эквалайзера видна (не сжата кнопками до нуля). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EqVisTest {
    private fun all(v: View?, acc: ArrayList<View> = ArrayList()): ArrayList<View> { if (v == null) return acc; acc.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), acc); return acc }
    private fun run(w: Int, h: Int) {
        val bad = ArrayList<String>()
        for (th in listOf("glass", "aurora", "cockpit", "carbon", "studio")) {   // у «Гаража» и простых тем на главной своей кривой EQ нет
            val app = org.robolectric.RuntimeEnvironment.getApplication()
            app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", th).putString("lang", "ru").commit()
            val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
            cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "dash"); cl.dm("build").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper()
            val root = a.window.decorView; root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
            val cv = all(root).filter { it.javaClass.simpleName == "CurveView" && it.visibility == View.VISIBLE }
            val maxH = cv.maxOfOrNull { it.height } ?: 0
            println("EQ $th curves=${cv.size} maxH=$maxH")
            if (maxH < 60) bad.add("$th ($maxH)")
        }
        assertTrue("кривая EQ не видна: $bad", bad.isEmpty())
    }
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun phone() = run(800, 1720)
    @Test @Config(sdk = [29], qualifiers = "w1024dp-h600dp-land-mdpi") fun hu() = run(1024, 600)
}
