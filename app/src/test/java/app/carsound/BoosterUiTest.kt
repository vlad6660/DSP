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
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowLooper

/** 1.0.92: «Бас» → предел подъёма фактический (не выше того, что дают эквалайзеры и «Бас»), «Бас-бустер» до +30 и его строка вживую;
 *  «Настройки» → «Громкость»: деление и дБ меняются сразу, без выхода со вкладки (раньше «вживую» журнала затирало громкость). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class BoosterUiTest {
    private fun all(v: View?, acc: ArrayList<View> = ArrayList()): ArrayList<View> { if (v == null) return acc; acc.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), acc); return acc }
    @Suppress("UNCHECKED_CAST")
    @Test @Config(sdk = [34], manifest = Config.NONE, qualifiers = "w853dp-h480dp-land-hdpi") fun bassAndVolume() {
        val app = org.robolectric.RuntimeEnvironment.getApplication(); app.getSharedPreferences("ui", 0).edit().putString("lang", "ru").putBoolean("volSeen", true).commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
        val show = cl.dm("show").apply { isAccessible = true }
        fun texts() = all(a.window.decorView).filter { it is TextView && it.isShown }.map { (it as TextView).text.toString() }
        fun has(t: String) = texts().any { it.contains(t) }
        val p = Engine.p; p.listen = "car"; p.bass.on = true; p.bass.boost = 8.0; p.bass.sub = 4.0; p.bass.eqMode = "cap"; p.bass.cap = 30.0; p.bstOn = false
        for (i in p.userN.indices) p.userN[i] = 0.0
        val nat = p.bassNatural(); val top = kotlin.math.ceil(nat - 1e-9).toInt()
        cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "sound"); cl.getDeclaredField("soundTab").apply { isAccessible = true }.set(a, "bass")
        (cl.getDeclaredField("subSel").apply { isAccessible = true }.get(a) as HashMap<String, String>)["bass"] = "Бас"; show.invoke(a); ShadowLooper.idleMainLooper()
        println("предел: сумма ${"%.1f".format(nat)}, на экране: " + texts().filter { it.endsWith("дБ") && it.startsWith("+") }.joinToString())
        assertTrue("предел подъёма на месте", has("Предел подъёма баса (всего)"))
        assertTrue("предел фактический: +$top, а не +30", texts().any { it == "+$top дБ" } && texts().none { it == "+30 дБ" })
        assertTrue("тумблер бустера рядом", has("Бас-бустер: предел до +30 дБ"))
        p.bstOn = true; p.bstCap = 24.0; show.invoke(a); ShadowLooper.idleMainLooper()
        assertTrue("с бустером — до +30, стоит +24", texts().any { it == "+24 дБ" })
        assertTrue("строка бустера: ${texts().filter { it.startsWith("Сейчас") }}", has("Сейчас середина тише на"))
        // «Настройки» → «Громкость»: деление меняется вживую
        VolWatch.poll(app, 8, 15)
        cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "set")
        (cl.getDeclaredField("subSel").apply { isAccessible = true }.get(a) as HashMap<String, String>)["set"] = "Громкость"; show.invoke(a); ShadowLooper.idleMainLooper()
        assertTrue("громкость: ${texts().filter { it.startsWith("Громкость") }}", has("Громкость: 8 из 15"))
        VolWatch.poll(app, 9, 15)
        (cl.getDeclaredField("live").apply { isAccessible = true }.get(a) as (() -> Unit)?)?.invoke()
        assertTrue("громкость сменилась без выхода со вкладки: ${texts().filter { it.startsWith("Громкость") }}", has("Громкость: 9 из 15"))
    }
}
