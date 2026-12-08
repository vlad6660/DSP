package app.carsound

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Тянем каждый ползунок в окне канала (все вкладки) пальцем — как на телефоне, с раскладкой между кадрами. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DragTest {
    private fun all(v: View?, acc: ArrayList<View> = ArrayList()): ArrayList<View> { if (v == null) return acc; acc.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), acc); return acc }
    private fun run(theme: String) {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", theme).putString("lang", "ru").commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().windowFocusChanged(true).get(); val cl = MainActivity::class.java
        for (c in Engine.p.corners) { c.cOn = true; c.lOn = true }
        val root = a.window.decorView
        fun layout() { val w = root.width.takeIf { it > 0 } ?: 1080; val h = root.height.takeIf { it > 0 } ?: 2340
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
            root.viewTreeObserver.dispatchOnGlobalLayout(); root.viewTreeObserver.dispatchOnPreDraw(); ShadowLooper.idleMainLooper(16, java.util.concurrent.TimeUnit.MILLISECONDS) }
        cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "dash"); cl.dm("build").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper(); layout()
        var drags = 0
        for (tab in listOf("main", "flt", "comp", "lim")) for (ch in 0..3) {
            cl.getDeclaredField("chTab").apply { isAccessible = true }.set(a, tab); cl.dm("chanSheet", Int::class.java).apply { isAccessible = true }.invoke(a, ch); ShadowLooper.idleMainLooper(); layout()
            val sheet = cl.getDeclaredField("sheet").apply { isAccessible = true }.get(a) as View
            val bars = all(sheet).filterIsInstance<SeekBar>()
            for (b in bars) {
                val loc = IntArray(2); b.getLocationInWindow(loc); if (b.width <= 0) continue
                val y = loc[1] + b.height / 2f; val t0 = SystemClock.uptimeMillis()
                fun ev(act: Int, x: Float) = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), act, x, y, 0).also { root.dispatchTouchEvent(it); it.recycle() }
                ev(MotionEvent.ACTION_DOWN, loc[0] + b.width * 0.2f)
                for (k in 1..12) { ev(MotionEvent.ACTION_MOVE, loc[0] + b.width * (0.2f + k * 0.05f)); ShadowLooper.idleMainLooper(30, java.util.concurrent.TimeUnit.MILLISECONDS); layout() }
                ev(MotionEvent.ACTION_UP, loc[0] + b.width * 0.8f); ShadowLooper.idleMainLooper(500, java.util.concurrent.TimeUnit.MILLISECONDS); layout(); drags++
            }
        }
        // пальцем жмём переключатели внутри окна (компрессор/лимитер вкл-выкл) — именно на этом падало test53
        var taps = 0
        for (tab in listOf("main", "flt", "comp", "lim")) for (ch in 0..3) for (rep in 0..1) {
            cl.getDeclaredField("chTab").apply { isAccessible = true }.set(a, tab); cl.dm("chanSheet", Int::class.java).apply { isAccessible = true }.invoke(a, ch); ShadowLooper.idleMainLooper(); layout()
            val sheet = cl.getDeclaredField("sheet").apply { isAccessible = true }.get(a) as? View ?: continue
            val sw = all(sheet).filterIsInstance<android.widget.CompoundButton>().filter { it.width > 0 && it.isShown }
            for (b in sw.take(3)) {
                val loc = IntArray(2); b.getLocationInWindow(loc); val x = loc[0] + b.width / 2f; val y = loc[1] + b.height / 2f; val t0 = SystemClock.uptimeMillis()
                fun ev(act: Int) = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), act, x, y, 0).also { root.dispatchTouchEvent(it); it.recycle() }
                ev(MotionEvent.ACTION_DOWN); layout(); ev(MotionEvent.ACTION_UP); layout(); ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS); layout(); taps++
            }
        }
        println("DRAG $theme ok, drags=$drags taps=$taps")
    }
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun phoneGlass() = run("glass")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun phoneCockpit() = run("cockpit")
}
