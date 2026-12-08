package app.carsound

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream

/** Кадры для промо-видео: телефон 1080×2340, последовательности действий в приложении. Пишет в /home/claude/video/frames/app/<имя>/NNNN.jpg */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-port-xxhdpi")
class VideoShots {
    private val root = File("/home/claude/video/frames/app")
    private lateinit var a: MainActivity
    private val cl = MainActivity::class.java
    private fun fld(n: String) = cl.getDeclaredField(n).apply { isAccessible = true }
    private val P get() = Engine.p

    private fun start(theme: String = "glass") {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", theme).putString("lang", "ru").putBoolean("hints", false).commit()
        L.set(app, "ru")
        a = Robolectric.buildActivity(MainActivity::class.java).setup().windowFocusChanged(true).get()
        stage()
    }
    /** Как у автора: задержки и EQ пришли с сайта, 4 канала. */
    private fun stage() {
        val ms = doubleArrayOf(3.28, 2.02, 2.24, 0.0)
        for (i in 0..3) { P.siteMs[i] = ms[i]; P.corners[i].ms = ms[i] }
        P.delaySrc = "site"; P.siteEqName = "Пресет создателя"; P.useDsp = true
        val eq = doubleArrayOf(2.0, 3.0, 4.0, 4.5, 4.5, 4.0, 3.0, 2.0, 1.0, 0.0, -1.0, -2.0, -2.5, -2.0, -1.0, 0.0, 0.0, 0.5, 1.0, 1.0, 0.5, 0.0, 0.5, 1.0, 1.5, 2.0, 2.0, 1.5, 1.0, 0.5, 0.0)
        for (i in 0 until 31) P.siteDsp[i] = eq[i]
        P.outCh = 4; Out.quadActive = true; P.matrix4 = false; P.listen = "car"
        P.comp.on = true; P.lim.on = true; P.enabled = true
    }
    private fun go(page: String, tab: String? = null, key: String? = null, sub: String? = null) {
        fld("page").set(a, page); if (tab != null) fld("soundTab").set(a, tab)
        @Suppress("UNCHECKED_CAST") val m = fld("subSel").get(a) as HashMap<String, String>; if (key != null && sub != null) m[key] = sub
        cl.dm("build").apply { isAccessible = true }.invoke(a); idle()
    }
    private fun idle() { ShadowLooper.idleMainLooper(); ShadowLooper.runUiThreadTasksIncludingDelayedTasks() }
    private fun scrollTo(y: Int) { (fld("curScroll").get(a) as? android.widget.ScrollView)?.scrollTo(0, y) }
    private fun snap(name: String, i: Int) {
        val r = a.window.decorView; val w = r.width.takeIf { it > 0 } ?: 1080; val h = r.height.takeIf { it > 0 } ?: 2340
        r.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); r.layout(0, 0, w, h)
        (fld("sheet").get(a) as? View)?.let { it.alpha = 1f; (it as? android.view.ViewGroup)?.getChildAt(0)?.translationY = 0f }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); r.draw(Canvas(bmp))
        val d = File(root, name); d.mkdirs()
        FileOutputStream(File(d, String.format("%04d.jpg", i))).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
    }
    private fun ease(t: Double) = t * t * (3 - 2 * t)

    @Test fun dashDrag() { start()
        go("dash"); snap("dash_site", 0)
        // слушатель: водитель → центр → пассажир → обратно к водителю
        val pts = listOf(-0.37 to 1.18, 0.0 to 1.30, 0.37 to 1.18, 0.10 to 1.9, -0.37 to 1.18)
        var n = 0
        for (s in 0 until pts.size - 1) for (k in 0 until 16) { val t = ease(k / 16.0)
            P.head[0] = pts[s].first + (pts[s + 1].first - pts[s].first) * t; P.head[2] = pts[s].second + (pts[s + 1].second - pts[s].second) * t
            P.delaySrc = "head"; P.headDelays(); go("dash"); snap("dash_drag", n++) }
    }
    @Test fun modes() { start()
        fun m(i: Int, f: () -> Unit) { stage(); f(); go("dash"); snap("modes", i) }
        m(0) { P.outCh = 4; Out.quadActive = true; P.matrix4 = false }
        m(1) { P.outCh = 2; Out.quadActive = false; P.matrix4 = true; P.matrixKind = "soft"; P.matrixPos = "fixed" }
        m(2) { P.outCh = 2; Out.quadActive = false; P.matrix4 = true; P.matrixKind = "classic" }
        m(3) { P.outCh = 2; Out.quadActive = false; P.matrix4 = false }
        m(4) { P.outCh = 2; Out.quadActive = false; P.matrix4 = false; P.listen = "hp" }
        P.listen = "car"
    }
    @Test fun eqMorph() { start()
        val target = DoubleArray(31) { i -> val x = i / 30.0; 5.0 * Math.exp(-((x - 0.12) * (x - 0.12)) / 0.006) - 3.0 * Math.exp(-((x - 0.45) * (x - 0.45)) / 0.01) + 3.5 * Math.exp(-((x - 0.85) * (x - 0.85)) / 0.012) }
        for (k in 0 until 30) { val t = ease(k / 29.0); for (i in 0 until 31) P.userN[i] = target[i] * t; go("sound", "eq", "eq", "Кривая"); snap("eq", k) }
        for (i in 0 until 31) P.userN[i] = 0.0
    }
    @Test fun dyn() { start()
        for (k in 0 until 24) { val t = ease(k / 23.0); P.comp.on = true; P.comp.thr = -30.0 + 18.0 * t; P.comp.ratio = 2.0 + 2.0 * t; go("sound", "comp", "dyn", "Компрессор"); snap("comp", k) }
        go("sound", "comp", "dyn", "Пресеты"); snap("comppre", 0)
        go("sound", "comp", "dyn", "Лимитер"); snap("lim", 0)
    }
    @Test fun sheet() { start()
        P.corners[2].eq[0] = 4.0; P.corners[2].eq[1] = 3.0; P.corners[2].eq[6] = -2.0; P.corners[2].hp = 0.0; P.corners[2].cOn = true
        var n = 0
        for (t in listOf("main", "eq", "flt", "comp", "lim")) { go("dash"); fld("chTab").set(a, t); cl.dm("chanSheet", Int::class.java).apply { isAccessible = true }.invoke(a, 2); idle(); snap("sheet", n++) }
        cl.dm("closeSheet", Boolean::class.java).apply { isAccessible = true }.invoke(a, false)
    }
    @Test fun arrows() { start()
        P.sceneReset(); var n = 0
        go("sound", "scene", "scene", "Задержки и каналы"); snap("arrows", n++)
        for ((dx, dz) in listOf(1 to 0, 1 to 0, 1 to 0, 0 to 1, 0 to 1, -1 to 0, -1 to 0, -1 to 1, 0 to -1, 0 to -1)) { P.arrow(dx, dz); go("sound", "scene", "scene", "Задержки и каналы"); snap("arrows", n++) }
        P.sceneReset()
    }
    @Test fun misc() { start()
        go("player"); snap("player", 0)
        go("set", null, "set", "Подключение"); snap("connect", 0)
        go("sound", "scene", "scene", "Режим"); snap("scenemode", 0)
        go("sound", "quad"); snap("quad", 0)
        P.listen = "hp"; go("dash"); snap("hp", 0); go("sound", "scene", "scene", "Режим"); snap("hpscene", 0); P.listen = "car"
        go("set", null, "set", "Вид"); snap("view", 0)
    }
    @Test fun themes() {
        var n = 0
        for (th in listOf("glass", "aurora", "cockpit", "carbon", "studio", "garage")) { start(th); go("dash"); snap("themes", n++) }
    }
}
