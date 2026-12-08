package app.carsound

import android.os.SystemClock
import android.view.MotionEvent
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

/** Тянем фейдер уровня канала и правый край графика компрессора: страница не должна дёргаться, степень — скакать. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class JitterTest {
    private fun all(v: View?, acc: ArrayList<View> = ArrayList()): ArrayList<View> { if (v == null) return acc; acc.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), acc); return acc }
    private fun run(theme: String) {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", theme).putString("lang", "ru").commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().windowFocusChanged(true).get(); val cl = MainActivity::class.java
        val root = a.window.decorView
        fun layout() { val w = root.width.takeIf { it > 0 } ?: 1080; val h = root.height.takeIf { it > 0 } ?: 2340
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
            ShadowLooper.idleMainLooper(16, java.util.concurrent.TimeUnit.MILLISECONDS) }
        cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "dash"); cl.dm("build").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper(); layout()
        fun drag(v: View, x0: Float, y0: Float, x1: Float, y1: Float, probe: () -> String): Set<String> {
            val loc = IntArray(2); v.getLocationInWindow(loc); val t0 = SystemClock.uptimeMillis(); val seen = LinkedHashSet<String>()
            fun ev(act: Int, fx: Float, fy: Float) = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), act, loc[0] + v.width * fx, loc[1] + v.height * fy, 0).also { root.dispatchTouchEvent(it); it.recycle() }
            ev(MotionEvent.ACTION_DOWN, x0, y0)
            for (k in 1..30) { val f = k / 30f; ev(MotionEvent.ACTION_MOVE, x0 + (x1 - x0) * f, y0 + (y1 - y0) * f); layout(); seen.add(probe()) }
            ev(MotionEvent.ACTION_UP, x1, y1); ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS); layout(); return seen
        }
        // 1) фейдеры уровня: положение всех строк страницы не меняется, пока тянешь
        val faders = all(root).filter { it.javaClass.simpleName == "FaderView" && it.isShown }
        var jumps = 0
        for (fv in faders) { val seen = drag(fv, 0.5f, 0.15f, 0.5f, 0.95f) { all(root).filterIsInstance<KvRow>().joinToString { val l = IntArray(2); it.getLocationInWindow(l); "${l[1]}:${it.height}:${it.orientation}" } }
            if (seen.size > 1) jumps++ }
        println("JITTER $theme faders=${faders.size} jumps=$jumps")
        assertTrue("строки прыгают при движении фейдера ($theme)", jumps == 0)
    }
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun phoneStudio() = run("studio")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun phoneGlass() = run("glass")

    /** Страница перестраивается, пока палец держит фейдер (как в test54) — не должно быть бесконечной перестройки/переполнения стека. */
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun rebuildMidDrag() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", "studio").putString("lang", "ru").commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().windowFocusChanged(true).get(); val cl = MainActivity::class.java
        val root = a.window.decorView
        fun layout() { root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); root.layout(0, 0, 1080, 2340)
            root.viewTreeObserver.dispatchOnPreDraw(); ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS) }
        cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "dash"); cl.dm("build").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper(); layout()
        val show = cl.dm("show").apply { isAccessible = true }
        for (round in 0..3) {
            val fv = all(root).first { it.javaClass.simpleName == "FaderView" && it.isShown }
            val loc = IntArray(2); fv.getLocationInWindow(loc); val t0 = SystemClock.uptimeMillis()
            fun ev(act: Int, fy: Float) = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), act, loc[0] + fv.width / 2f, loc[1] + fv.height * fy, 0).also { root.dispatchTouchEvent(it); it.recycle() }
            ev(MotionEvent.ACTION_DOWN, 0.3f); ev(MotionEvent.ACTION_MOVE, 0.4f)
            show.invoke(a); layout(); show.invoke(a); layout()     // перестройка посреди жеста
            ev(MotionEvent.ACTION_MOVE, 0.6f); ev(MotionEvent.ACTION_UP, 0.7f); layout()
        }
        println("REBUILD ok")
    }

    /** Окно канала, вкладка «Компрессор»: прокрутили вниз, потянули график и отпустили — окно не должно прыгать наверх. */
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun sheetNoJump() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", "glass").putString("lang", "ru").commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().windowFocusChanged(true).get(); val cl = MainActivity::class.java
        for (c in Engine.p.corners) { c.cOn = true }
        val root = a.window.decorView
        fun frame() { root.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1720, View.MeasureSpec.EXACTLY)); root.layout(0, 0, 800, 1720)
            root.viewTreeObserver.dispatchOnGlobalLayout(); root.viewTreeObserver.dispatchOnPreDraw(); ShadowLooper.idleMainLooper(16, java.util.concurrent.TimeUnit.MILLISECONDS) }
        cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "dash"); cl.dm("build").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper(); frame()
        val compTab = cl.dm("compTab").apply { isAccessible = true }
        Engine.p.comp.on = true
        cl.dm("openSheet", String::class.java, Function0::class.java).apply { isAccessible = true }.invoke(a, "Компрессор", { compTab.invoke(a) as View })
        repeat(4) { frame() }
        val hold = cl.getDeclaredField("sheetHold").apply { isAccessible = true }.get(a) as android.widget.FrameLayout
        fun top() = hold.getChildAt(hold.childCount - 1) as android.widget.ScrollView
        top().scrollTo(0, 120); frame(); val y = top().scrollY
        val g = all(hold).first { it is CompGraph && it.isShown }
        val loc = IntArray(2); g.getLocationInWindow(loc); val t0 = SystemClock.uptimeMillis()
        fun ev(act: Int, fx: Float, fy: Float) = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), act, loc[0] + g.width * fx, loc[1] + g.height * fy, 0).also { root.dispatchTouchEvent(it); it.recycle() }
        ev(MotionEvent.ACTION_DOWN, 0.6f, 0.4f); for (k in 1..5) { ev(MotionEvent.ACTION_MOVE, 0.6f + k * 0.03f, 0.4f); frame() }
        ev(MotionEvent.ACTION_UP, 0.75f, 0.4f)
        val seen = ArrayList<Int>(); repeat(12) { frame(); seen.add(top().scrollY) }
        println("SHEET y=$y seen=$seen")
        assertTrue("окно прыгает после отпускания: $seen", y > 0 && seen.all { kotlin.math.abs(it - y) <= 2 })
    }

    /** Динамик на схеме тащат пальцем: расстановка и задержки меняются; «Цифры с сайта» возвращают динамики. */
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun spkDrag() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", "glass").putString("lang", "ru").commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().windowFocusChanged(true).get(); val cl = MainActivity::class.java
        val P = Engine.p; P.outCh = 4; for (i in 0..3) P.spkOk[i] = true; P.delaySrc = "head"; P.headDelays()
        val root = a.window.decorView
        fun frame() { root.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1720, View.MeasureSpec.EXACTLY)); root.layout(0, 0, 800, 1720); ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS) }
        cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "dash"); cl.dm("build").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper(); frame()
        val car = all(root).first { it is CarView && it.isShown } as CarView
        val x0 = P.spk[3][0]; val z0 = P.spk[3][2]; val ms0 = (0..3).map { P.corners[it].ms }
        // где на экране правый задний динамик
        val b = car.javaClass.dm("box").apply { isAccessible = true }.invoke(car) as android.graphics.RectF
        val px = car.javaClass.dm("px", android.graphics.RectF::class.java, Double::class.java).apply { isAccessible = true }
        val pz = car.javaClass.dm("pz", android.graphics.RectF::class.java, Double::class.java).apply { isAccessible = true }
        val sx = px.invoke(car, b, car.spk[3][0]) as Float; val sy = pz.invoke(car, b, car.spk[3][1]) as Float
        val loc = IntArray(2); car.getLocationInWindow(loc); val t0 = SystemClock.uptimeMillis()
        fun ev(act: Int, x: Float, y: Float) = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), act, loc[0] + x, loc[1] + y, 0).also { root.dispatchTouchEvent(it); it.recycle() }
        ev(MotionEvent.ACTION_DOWN, sx, sy); for (k in 1..10) { ev(MotionEvent.ACTION_MOVE, sx - k * 4f, sy - k * 6f); frame() }; ev(MotionEvent.ACTION_UP, sx - 40f, sy - 60f); frame()
        val ms1 = (0..3).map { P.corners[it].ms }
        println("SPK moved=${P.spkMoved} x $x0→${P.spk[3][0]} z $z0→${P.spk[3][2]} ms $ms0 → $ms1")
        assertTrue("динамик не сдвинулся", P.spkMoved && kotlin.math.abs(P.spk[3][2] - z0) > 0.1)
        assertTrue("задержки не пересчитались", ms0 != ms1)
        P.useSiteDelays()
        assertTrue("«Цифры с сайта» не вернули динамик", !P.spkMoved && P.spk[3][2] == P.siteSpk[3][2])
    }

    /** Сразу после перестройки страницы резко листаем — страницу не должно тянуть обратно. */
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun noPullBack() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", "glass").putString("lang", "ru").commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().windowFocusChanged(true).get(); val cl = MainActivity::class.java
        val root = a.window.decorView
        fun frame() { root.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1720, View.MeasureSpec.EXACTLY)); root.layout(0, 0, 800, 1720)
            root.viewTreeObserver.dispatchOnGlobalLayout(); root.viewTreeObserver.dispatchOnPreDraw(); ShadowLooper.idleMainLooper(16, java.util.concurrent.TimeUnit.MILLISECONDS) }
        cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "dash"); cl.dm("build").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper(); frame()
        val cur = cl.getDeclaredField("curScroll").apply { isAccessible = true }
        val s0 = cur.get(a) as android.widget.ScrollView; val mx = s0.getChildAt(0).height - s0.height; println("PULL max=$mx")
        s0.scrollTo(0, mx / 3); frame()
        cl.dm("show").apply { isAccessible = true }.invoke(a); frame()          // перестройка (как после кнопки)
        val sc = cur.get(a) as android.widget.ScrollView
        // резкий свайп: палец вниз-вверх, и страница уехала в другое место
        val t0 = SystemClock.uptimeMillis()
        fun ev(act: Int, y: Float) = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), act, 400f, y, 0).also { root.dispatchTouchEvent(it); it.recycle() }
        ev(MotionEvent.ACTION_DOWN, 1200f); sc.scrollTo(0, mx * 2 / 3); ev(MotionEvent.ACTION_UP, 600f)
        val seen = ArrayList<Int>(); repeat(30) { frame(); seen.add(sc.scrollY) }
        println("PULL seen=$seen")
        assertTrue("страницу тянет назад: $seen", mx > 300 && seen.all { it >= mx * 2 / 3 - 5 })
    }

    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun compRatio() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val g = CompGraph(app).apply { comp = Comp().apply { on = true; thr = -24.0; ratio = 4.0; auto = true }; onEdit = { } }
        g.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)); g.layout(0, 0, 800, 480)
        val t0 = SystemClock.uptimeMillis(); val rs = ArrayList<Double>()
        fun ev(act: Int, y: Float) = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), act, 780f, y, 0).also { g.onTouchEvent(it); it.recycle() }
        ev(MotionEvent.ACTION_DOWN, 60f); for (k in 0..40) { ev(MotionEvent.ACTION_MOVE, 60f + k * 4f); rs.add(g.comp.ratio) }; ev(MotionEvent.ACTION_UP, 220f)
        val flips = rs.zipWithNext().count { (p, q) -> q < p }
        println("RATIO ${rs.joinToString()}")
        assertTrue("степень скачет назад при движении пальца вниз: $flips", flips == 0)
    }
}
