package app.carsound

import android.view.MotionEvent
import android.widget.FrameLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Схема сцены не мешает прокрутке страницы, если палец не взял то, что тащится. */
@RunWith(RobolectricTestRunner::class)
class SceneScrollTest {
    class Rec(c: android.content.Context) : FrameLayout(c) { var last: Boolean? = null
        override fun requestDisallowInterceptTouchEvent(d: Boolean) { last = d; super.requestDisallowInterceptTouchEvent(d) } }
    private fun down(x: Float, y: Float) = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0)
    @Test fun hpEmptyAreaScrolls() {
        val c = org.robolectric.RuntimeEnvironment.getApplication(); val p = Params()
        val car = CarView(c); val hp = HpView(c).apply { this.p = p }; car.hpInner = hp
        val r = Rec(c); r.addView(car, FrameLayout.LayoutParams(600, 400)); r.measure(600, 400); r.layout(0, 0, 600, 400); car.layout(0, 0, 600, 400); hp.layout(0, 0, 600, 400)
        car.onTouchEvent(down(5f, 5f)); assertEquals(false, r.last)             // угол — мимо динамиков: прокрутка разрешена
        car.onTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, 5f, 5f, 0))
        // точка динамика: ищем касанием по сетке — хоть одна точка должна «взять» динамик
        var grabbed = false; for (x in 0..600 step 10) for (y in 0..400 step 10) { r.last = null; car.onTouchEvent(down(x.toFloat(), y.toFloat())); if (r.last == true) grabbed = true; car.onTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)) }
        assertTrue("динамик наушников должен браться пальцем", grabbed)
    }
}
