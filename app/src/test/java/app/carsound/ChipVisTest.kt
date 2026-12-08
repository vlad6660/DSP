package app.carsound

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Режим чипа: кнопки «Эквалайзер / Бас-буст и Loudness — чипом» видны на главной (карточка DSP магнитолы) и в Динамике. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChipVisTest {
    private fun all(v: View?, acc: ArrayList<View> = ArrayList()): ArrayList<View> { if (v == null) return acc; acc.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), acc); return acc }
    @Suppress("UNCHECKED_CAST")
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun hu() { val res = ArrayList<String>()
        Ak7604.presentC = true
        try { for (th in listOf("studio", "glass", "aurora")) {
            val app = org.robolectric.RuntimeEnvironment.getApplication(); app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", th).putString("lang", "ru").commit(); L.set(app, "ru")
            app.getSharedPreferences("learn", 0).edit().putBoolean("ak7604ok", true).commit()
            val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
            Engine.p.huDelay = true; Engine.p.outCh = 2; Engine.p.listen = "car"
            val show = cl.dm("show").apply { isAccessible = true }
            fun has(t: String) = all(a.window.decorView).any { it is TextView && it.isShown && it.text.toString().startsWith(t) }
            cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "dash"); show.invoke(a); ShadowLooper.idleMainLooper()
            val dash = has("Бас-буст и Loudness")
            cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "sound"); cl.getDeclaredField("soundTab").apply { isAccessible = true }.set(a, "comp")
            (cl.getDeclaredField("subSel").apply { isAccessible = true }.get(a) as HashMap<String, String>)["dyn"] = "Loudness и бас"; show.invoke(a); ShadowLooper.idleMainLooper()
            val dyn = has("Бас-буст и Loudness — чипом")
            cl.getDeclaredField("soundTab").apply { isAccessible = true }.set(a, "scene")
            (cl.getDeclaredField("subSel").apply { isAccessible = true }.get(a) as HashMap<String, String>)["scene"] = "Режим"; show.invoke(a); ShadowLooper.idleMainLooper()
            val sc = has("Чипом:") && has("DSP магнитолы")
            println("CHIP $th главная=$dash динамика=$dyn сцена=$sc"); res.add("$th $dash $dyn $sc") }
        } finally { Ak7604.presentC = null; Engine.p.huDelay = false }
        assertTrue(res.joinToString(), res.all { !it.contains("false") })
    }
}
