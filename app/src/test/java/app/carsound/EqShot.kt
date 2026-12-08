package app.carsound

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Снимки вкладки «Эквалайзер» с играющей музыкой: спектр фоном, режим «Динамический», живая кривая. → папка /tmp/eqshot */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-port-xxhdpi")
class EqShot {
    private val cl = MainActivity::class.java
    private fun all(v: View?, acc: ArrayList<View> = ArrayList()): ArrayList<View> { if (v == null) return acc; acc.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), acc); return acc }
    @Test fun shots() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        for ((theme, tab) in listOf("glass" to "Кривая", "glass" to "Настройки")) { eqPanelOpen = tab == "Кривая"; dqPanelOpen = tab == "Кривая"
            app.getSharedPreferences("ui", 0).edit().putString("theme", theme).putBoolean("glassDef", theme == "glass").putString("lang", "ru").putBoolean("hints", true).commit()
            val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); ShadowLooper.idleMainLooper()
            val p = Engine.p; p.setListen("car"); MasterPresets.mix(p, listOf("phonk")); p.eqDyn = true; p.dynEqP = "dq_loud"
            val fld = { n: String -> cl.getDeclaredField(n).apply { isAccessible = true } }
            val build = cl.dm("build").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST") val sub = fld("subSel").get(a) as HashMap<String, String>
            fld("page").set(a, "sound"); fld("soundTab").set(a, "eq"); sub["eq"] = tab; build.invoke(a); ShadowLooper.idleMainLooper()
            val r = a.window.decorView; r.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); r.layout(0, 0, 1080, 2340)
            // музыка играет: кусок трека через обработку (спектр копится в кольце, полосы динамического EQ двигаются)
            val f = File("/home/claude/vid/audio/music.f32"); val fs = 48000
            val fb = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
            val pr = Processor(fs.toDouble()).apply { syncComp = true }; pr.configure(p, true)
            val from = 182 * fs; var i = 0; while (i < fs * 3) { val c = FloatArray(960); for (k in 0 until 480) { c[2 * k] = fb.get(2 * (from + i + k)); c[2 * k + 1] = fb.get(2 * (from + i + k) + 1) }; pr.process(c, 480); i += 480 }
            Thread.sleep(60)
            val sv = all(a.window.decorView).filterIsInstance<android.widget.ScrollView>().maxByOrNull { it.height }!!
            val v = sv.getChildAt(0)
            v.measure(View.MeasureSpec.makeMeasureSpec(sv.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); v.layout(0, 0, v.measuredWidth, v.measuredHeight)
            val h = v.measuredHeight.coerceIn(10, 9000); val bmp = Bitmap.createBitmap(v.measuredWidth, h, Bitmap.Config.ARGB_8888); val cv = Canvas(bmp); cv.drawColor(0xFF1E2230.toInt()); v.draw(cv)
            File("/tmp/eqshot").mkdirs(); FileOutputStream(File("/tmp/eqshot/eq_" + (if (tab == "Кривая") "curve" else "set") + ".jpg")).use { Bitmap.createScaledBitmap(bmp, bmp.width / 2, h / 2, true).compress(Bitmap.CompressFormat.JPEG, 85, it) }
        }
    }
}
