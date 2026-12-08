package app.carsound

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ListView
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Список плеера: пролистал вниз — после отпускания пальца и любой перерисовки страницы он стоит там же, а не прыгает вверх. */
@RunWith(RobolectricTestRunner::class)
class PlayerScrollTest {
    private fun lists(v: View?, acc: ArrayList<ListView> = ArrayList()): ArrayList<ListView> { if (v is ListView) acc.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) lists(v.getChildAt(i), acc); return acc }
    private fun run(theme: String) {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", theme).putString("lang", "ru").commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().windowFocusChanged(true).get(); val cl = MainActivity::class.java
        val root = a.window.decorView
        fun frame() { root.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1720, View.MeasureSpec.EXACTLY)); root.layout(0, 0, 800, 1720)
            root.viewTreeObserver.dispatchOnGlobalLayout(); root.viewTreeObserver.dispatchOnPreDraw(); ShadowLooper.idleMainLooper(16, java.util.concurrent.TimeUnit.MILLISECONDS) }
        Engine.player!!.loadLibrary((1..300).map { Track(android.net.Uri.parse("content://media/x/$it"), "Трек $it", artist = "Исполнитель", dur = 180000) })
        cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "player"); cl.dm("build").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper(); frame()
        fun lv() = lists(root).last { it.isShown }
        val l0 = lv(); val loc = IntArray(2); l0.getLocationInWindow(loc)
        val t0 = SystemClock.uptimeMillis()
        fun ev(act: Int, y: Float) = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), act, loc[0] + l0.width / 2f, y, 0).also { root.dispatchTouchEvent(it); it.recycle() }
        val yb = loc[1] + l0.height * 0.85f; val yt = loc[1] + l0.height * 0.1f
        ev(MotionEvent.ACTION_DOWN, yb); var y = yb
        repeat(20) { y -= (yb - yt) / 20; ev(MotionEvent.ACTION_MOVE, y); frame() }
        l0.setSelectionFromTop(120, 0); frame()             // «долистали» до 120-го (как после броска)
        ev(MotionEvent.ACTION_UP, y)
        val seen = ArrayList<Int>(); repeat(40) { frame(); seen.add(lv().firstVisiblePosition) }
        val pf = cl.getDeclaredField("plFirst").apply { isAccessible = true }
        println("PLSCROLL before show plFirst=${pf.get(a)}")
        cl.dm("show").apply { isAccessible = true }.invoke(a); println("PLSCROLL after show plFirst=${pf.get(a)} lists=${lists(root).size}"); repeat(10) { frame() }; seen.add(lv().firstVisiblePosition)
        println("PLSCROLL end plFirst=${pf.get(a)} lists=${lists(root).map { it.firstVisiblePosition to it.count }}")
        println("PLSCROLL $theme seen=$seen")
        assertTrue("$theme: список прыгнул вверх: $seen", seen.all { it >= 110 })
    }
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun glass() = run("glass")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun halloween() = run("halloween")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun studio() = run("studio")
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun hu() = run("glass")
        }
