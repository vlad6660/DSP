package app.carsound

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Горизонтально: эквалайзер (вкладка «Настройки» с рядами-сегментами) и окно эквалайзера с главного экрана не падают — на разных экранах и шрифтах. */
@RunWith(RobolectricTestRunner::class)
class LandEqCrash {
    private fun run() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
        @Suppress("UNCHECKED_CAST") val sub = cl.getDeclaredField("subSel").apply { isAccessible = true }.get(a) as HashMap<String, String>
        val show = cl.dm("show").apply { isAccessible = true }
        for (lis in listOf("car", "hp")) { Engine.p.setListen(lis)
            cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "sound"); cl.getDeclaredField("soundTab").apply { isAccessible = true }.set(a, "eq")
            for (s in listOf("Кривая", "Настройки", "Пресеты")) { sub["eq"] = s; show.invoke(a); ShadowLooper.idleMainLooper() }
            // окно эквалайзера, как с главного экрана / «Сцены»
            val f = Class.forName("app.carsound.UiPagesKt").declaredMethods.first { it.name == "eqBody" }; f.isAccessible = true
            val args = arrayOfNulls<Any>(f.parameterCount); args[0] = a; if (f.parameterCount > 1) args[1] = "eqS"
            for (k in 2 until f.parameterCount) args[k] = if (f.parameterTypes[k] == Int::class.javaPrimitiveType) 0 else null
            runCatching { f.invoke(null, *args) }.exceptionOrNull()?.let { throw (it.cause ?: it) } }
    }
    @Test @Config(sdk = [34], qualifiers = "w800dp-h360dp-land-mdpi") fun land() = run()
    @Test @Config(sdk = [34], qualifiers = "w1024dp-h600dp-land-mdpi") fun huLand() = run()
    @Test @Config(sdk = [34], qualifiers = "w740dp-h360dp-land-xxhdpi") fun phoneLand() = run()
    @Test @Config(sdk = [34], qualifiers = "w640dp-h360dp-land-xhdpi") fun smallLand() = run()
}
