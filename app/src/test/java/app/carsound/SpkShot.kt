package app.carsound

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** Снимки схемы со всеми динамиками сайта (по 3 на канал, как у автора): главный экран и «Задержки и каналы». /tmp/spk_*.png */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi")
class SpkShot {
    @Test fun shots() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", "glass").putString("lang", "ru").putBoolean("simple", false).putBoolean("hints", true).commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
        Engine.p.setListen("car"); Engine.p.applySite(JSONObject(File("/tmp/site_ford.json").readText())); Engine.p.subN = 2; Engine.changed()
        val fPage = cl.getDeclaredField("page").apply { isAccessible = true }; val fTab = cl.getDeclaredField("soundTab").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") val sub = cl.getDeclaredField("subSel").apply { isAccessible = true }.get(a) as HashMap<String, String>
        val show = cl.dm("show").apply { isAccessible = true }; val root = a.window.decorView
        fun shot(name: String) { ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS)
            root.measure(View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2580, View.MeasureSpec.EXACTLY)); root.layout(0, 0, 1200, 2580)
            val b = Bitmap.createBitmap(1200, 2580, Bitmap.Config.ARGB_8888); root.draw(Canvas(b)); File("/tmp/spk_$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) } }
        fPage.set(a, "dash"); show.invoke(a); shot("dash")
        fPage.set(a, "sound"); fTab.set(a, "scene"); sub["scene"] = "Задержки и каналы"; show.invoke(a); shot("scene")
        // каналы — карточка ниже
        (cl.getDeclaredField("curScroll").apply { isAccessible = true }.get(a) as? android.widget.ScrollView)?.scrollTo(0, 1400); shot("scene2")
        for (y in listOf(2600, 3700)) { (cl.getDeclaredField("curScroll").apply { isAccessible = true }.get(a) as? android.widget.ScrollView)?.scrollTo(0, y); shot("scene$y") }
    }
}
