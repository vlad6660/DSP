package app.carsound

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper

/** «Пресеты» → «Несколько сразу»: выбор нескольких нажатиями на экране, как пальцем. */
@RunWith(RobolectricTestRunner::class)
class PresetMultiTest {
    @Test fun pickSeveral() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putString("lang", "ru").putBoolean("simple", false).commit(); app.getSharedPreferences("master", 0).edit().clear().commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java; ShadowLooper.idleMainLooper()
        cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "presets"); cl.dm("show").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper()
        fun all(v: View, out: MutableList<TextView>) { if (v is TextView) out.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), out) }
        fun tap(t: String) { val l = ArrayList<TextView>(); all(a.window.decorView, l)
            val v = l.firstOrNull { it.hasOnClickListeners() && it.text.toString().removePrefix("✓ ").trim() == t } ?: error("нет кнопки «$t»: " + l.map { it.text }.take(80))
            v.performClick(); ShadowLooper.idleMainLooper() }
        // окно «было → станет»: «Применить»
        fun ok() { val d = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog() ?: error("нет окна подтверждения"); assertTrue(d.isShowing)
            d.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick(); ShadowLooper.idleMainLooper() }
        val p = Engine.p
        tap("Несколько сразу"); assertTrue(MasterPresets.combine(a))
        tap("Объёмно"); ok(); tap("Рок"); ok(); tap("Город"); ok()
        assertEquals(listOf("full", "rock", "city"), MasterPresets.selected(a, p))
        val l = ArrayList<TextView>(); all(a.window.decorView, l); assertTrue(l.any { it.text.toString() == "✓ Рок" })
        tap("Рок"); ok(); assertEquals(listOf("full", "city"), MasterPresets.selected(a, p))
        tap("✖ Очистить набор"); ok(); assertTrue(MasterPresets.selected(a, p).isEmpty())
        tap("Один пресет"); tap("Рок"); assertTrue(MasterPresets.selected(a, p).isEmpty()); ok(); assertEquals(listOf("rock"), MasterPresets.selected(a, p))
    }
}
