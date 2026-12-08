package app.carsound

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream

/**
 * Промо-видео: НАСТОЯЩИЕ касания в приложении (MotionEvent → те же обработчики, что у пальца).
 * Каждый шаг — кадр экрана + где палец + полные настройки (Params JSON) в этот момент:
 * по ним тот же движок приложения (Processor) потом обрабатывает трек — звук видео меняется ровно так, как на экране.
 * Выход: /home/claude/vid/app/<сцена>/NNNN.jpg, NNNN.json (настройки), touch.json
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1024dp-h600dp-land-hdpi")
class VideoTouchHu {
    private val root = File("/home/claude/vid/app_hu")
    private lateinit var a: MainActivity
    private val cl = MainActivity::class.java
    private fun fld(n: String) = cl.getDeclaredField(n).apply { isAccessible = true }
    private val P get() = Engine.p
    private var seq = ""; private var n = 0; private val touches = JSONArray()
    private var finger: Triple<Float, Float, String>? = null

    private fun start() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", "glass").putString("lang", "ru").putBoolean("hints", false).commit()
        L.set(app, "ru")
        a = Robolectric.buildActivity(MainActivity::class.java).setup().windowFocusChanged(true).get()
        // как у автора: задержки и EQ с сайта, 4 канала, машина
        val ms = doubleArrayOf(3.28, 2.02, 2.24, 0.0)
        for (i in 0..3) { P.siteMs[i] = ms[i]; P.corners[i].ms = ms[i] }
        P.delaySrc = "site"; P.siteEqName = "Пресет создателя"; P.useDsp = true
        val eq = doubleArrayOf(2.0, 3.0, 4.0, 4.5, 4.5, 4.0, 3.0, 2.0, 1.0, 0.0, -1.0, -2.0, -2.5, -2.0, -1.0, 0.0, 0.0, 0.5, 1.0, 1.0, 0.5, 0.0, 0.5, 1.0, 1.5, 2.0, 2.0, 1.5, 1.0, 0.5, 0.0)
        for (i in 0 until 31) P.siteDsp[i] = eq[i]
        P.outCh = 2; Out.quadActive = false; P.matrix4 = false; P.listen = "car"; P.enabled = true
        // расстановка автора с сайта: по 3 динамика на канал (мидбас, коаксиал/овал, пищалка, саб на тылу)
        runCatching { P.applySite(JSONObject(File("/home/claude/vid/app/site_ford.json").readText())) }
        live()
    }
    /** Живой звук под кадры: перед каждым кадром — 1/30 с трека с момента t0 (как в видео) через движок с текущими настройками.
     *  Спектр, уровни каналов и полосы динамического EQ на экране двигаются по настоящей музыке. */
    private fun liveFeed(name: String) {
        val t0 = JSONObject(File("/home/claude/vid/app/apps_v5.json").readText()).getJSONObject("apps").getJSONObject(name).getDouble("t0") + 0.35; val fs = 48000.0
        val raw = File("/home/claude/vid/audio/music.f32").readBytes(); val fb = java.nio.ByteBuffer.wrap(raw).order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val x = FloatArray(fb.remaining()); fb.get(x)
        Processor.agAllowed = true; val pr = Processor(fs).apply { syncComp = true }; var key = ""
        fun cfg() { val j = P.toJson().toString(); if (j != key) { key = j; val q = Params(); q.fromJson(JSONObject(j)); q.outCh = 2; q.matrix4 = false; q.enabled = true; pr.configure(q, true) } }
        var pos = ((t0 - 3.0) * fs).toInt()
        fun run(until: Int) { while (pos < until) { val m = minOf(480, until - pos); val c = FloatArray(2 * m); System.arraycopy(x, 2 * pos, c, 0, 2 * m); Procs.volDb = -8.0; pr.process(c, m); pos += m } }
        cfg(); run((t0 * fs).toInt())
        feed = { cfg(); run(((t0 + (n + 1) / 30.0) * fs).toInt().coerceAtMost(x.size / 2)) }
    }
    private fun live() { ShizukuBridge.looping = true; Procs.volDb = -8.0; Procs.peakAt = SystemClock.uptimeMillis(); if (feed == null) { Procs.peak = -12.0; for (i in 0..3) { Procs.chLev[i] = -14.0 - 3 * i; Procs.hpLev[i] = -12.0 - 4 * i } } }
    private fun idle() { ShadowLooper.idleMainLooper(); ShadowLooper.runUiThreadTasksIncludingDelayedTasks() }
    private fun go(page: String, tab: String? = null, key: String? = null, sub: String? = null) {
        live(); fld("page").set(a, page); if (tab != null) fld("soundTab").set(a, tab)
        @Suppress("UNCHECKED_CAST") val m = fld("subSel").get(a) as HashMap<String, String>; if (key != null && sub != null) m[key] = sub
        cl.dm("build").apply { isAccessible = true }.invoke(a); idle(); layout()
    }
    private val W = 1536; private val H = 900
    private fun layout() { val r = a.window.decorView; r.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY)); r.layout(0, 0, W, H) }
    private fun dialog(): AlertDialog? = ShadowAlertDialog.getLatestAlertDialog()?.takeIf { it.isShowing }
    private var dlgOff = intArrayOf(0, 0)
    /** живой звук под кадр: перед каждым кадром — 1/30 с трека через движок (динамический EQ, спектр фоном двигаются по музыке) */
    private var feed: (() -> Unit)? = null
    private fun snap(k: Int = 1) {
        if (feed != null && k > 1) { repeat(k) { snap(1) }; return }
        feed?.invoke()
        live(); @Suppress("UNCHECKED_CAST") (runCatching { fld("live").get(a) }.getOrNull() as? (() -> Unit))?.invoke(); layout(); val r = a.window.decorView
        (fld("sheet").get(a) as? View)?.let { it.alpha = 1f; (it as? ViewGroup)?.getChildAt(0)?.translationY = 0f }
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888); val cv = Canvas(bmp); r.draw(cv)
        dialog()?.let { d -> val dv = d.window!!.decorView; val dw = (W * 0.9).toInt()
            dv.measure(View.MeasureSpec.makeMeasureSpec(dw, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((H * 0.86).toInt(), View.MeasureSpec.AT_MOST)); dv.layout(0, 0, dw, dv.measuredHeight)
            cv.drawColor(Color.argb(150, 0, 0, 0)); dlgOff = intArrayOf((W - dw) / 2, (H - dv.measuredHeight) / 2); cv.save(); cv.translate(dlgOff[0].toFloat(), dlgOff[1].toFloat()); dv.draw(cv); cv.restore() }
        val d = File(root, seq); d.mkdirs()
        val pj = P.toJson().toString()
        repeat(k) {
            FileOutputStream(File(d, String.format("%04d.jpg", n))).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            File(d, String.format("%04d.json", n)).writeText(pj)
            touches.put(JSONObject().put("f", n).apply { finger?.let { put("x", it.first.toDouble()).put("y", it.second.toDouble()).put("s", it.third) } }); n++ }
    }
    private fun begin(name: String) { seq = name; n = 0; while (touches.length() > 0) touches.remove(0); File(root, name).deleteRecursively(); finger = null }
    private fun end() { feed = null; File(root, seq).mkdirs(); File(File(root, seq), "touch.json").writeText(touches.toString()); finger = null }

    // ── поиск элементов по тексту на экране ──
    private fun all(v: View, out: MutableList<View>) { out.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), out) }
    private fun rect(v: View): IntArray { val p = IntArray(2); v.getLocationInWindow(p); return intArrayOf(p[0], p[1], p[0] + v.width, p[1] + v.height) }
    private fun clickable(v: View): View { var x: View? = v; while (x != null) { if (x.isClickable) return x; x = x.parent as? View }; return v }
    private fun find(text: String, root0: View = a.window.decorView): View {
        layout(); val l = mutableListOf<View>(); all(root0, l)
        val tv = l.filterIsInstance<TextView>().filter { it.isShown && it.text.toString().contains(text) }.sortedBy { it.text.length }
        check(tv.isNotEmpty()) { "нет «$text» на экране $seq" }; return clickable(tv.first())
    }
    private fun reveal(v: View) {   // прокрутить, чтобы элемент оказался в середине экрана
        val sc = fld("curScroll").get(a) as? android.widget.ScrollView ?: return; val r = rect(v)
        if (r[1] < 300 || r[3] > H - 420) { val dy = (r[1] + r[3]) / 2 - H / 2; val y0 = sc.scrollY; val y1 = (y0 + dy).coerceAtLeast(0)
            for (k in 1..8) { sc.scrollTo(0, y0 + (y1 - y0) * k / 8); snap() } }
    }
    private var downT = 0L
    private fun ev(act: Int, x: Float, y: Float) { val now = SystemClock.uptimeMillis(); if (act == MotionEvent.ACTION_DOWN) downT = now
        val e = MotionEvent.obtain(downT, now, act, x, y, 0); a.window.decorView.dispatchTouchEvent(e); e.recycle(); idle() }
    /** настоящее нажатие пальцем по центру элемента */
    private fun tap(text: String, hold: Int = 3, after: Int = 8) {
        var v = find(text); reveal(v); v = find(text); val r = rect(v); val x = (r[0] + r[2]) / 2f; val y = (r[1] + r[3]) / 2f
        finger = Triple(x, y, "hover"); snap(4); finger = Triple(x, y, "down"); ev(MotionEvent.ACTION_DOWN, x, y); snap(hold)
        ev(MotionEvent.ACTION_UP, x, y); SystemClock.sleep(5); idle(); layout(); finger = Triple(x, y, "up"); snap(3); finger = null; snap(after)
    }
    /** нажатие кнопки окна подтверждения (окно рисуется поверх кадра) */
    private fun tapDialog(which: Int = AlertDialog.BUTTON_POSITIVE, wait: Int = 18) {
        val d = dialog() ?: return; snap(wait); val b = d.getButton(which); val p = IntArray(2); b.getLocationInWindow(p)
        val x = dlgOff[0] + p[0] + b.width / 2f; val y = dlgOff[1] + p[1] + b.height / 2f
        finger = Triple(x, y, "hover"); snap(4); finger = Triple(x, y, "down"); snap(3); b.performClick(); idle(); finger = Triple(x, y, "up"); snap(2); finger = null; layout(); snap(10)
    }
    /** пункт списка в окне (AlertDialog.setItems) */
    private fun tapItem(idx: Int, wait: Int = 14) {
        val d = dialog() ?: return; snap(wait); val lv = d.listView; val ch = lv.getChildAt(idx); val p = IntArray(2); ch.getLocationInWindow(p)
        val x = dlgOff[0] + p[0] + ch.width / 2f; val y = dlgOff[1] + p[1] + ch.height / 2f
        finger = Triple(x, y, "hover"); snap(4); finger = Triple(x, y, "down"); snap(3); lv.performItemClick(ch, idx, lv.getItemIdAtPosition(idx)); idle(); finger = Triple(x, y, "up"); snap(2); finger = null; layout(); snap(8)
    }
    /** схема салона/наушников на экране: где она и как метры переводятся в пиксели (те же формулы, что у CarView) */
    private fun carView(): CarView { layout(); val l = mutableListOf<View>(); all(a.window.decorView, l); return l.filterIsInstance<CarView>().first { it.isShown } }
    private fun carPx(cv: CarView, x: Double, z: Double): Pair<Float, Float> { val r = rect(cv); val w = cv.width.toFloat(); val h = cv.height.toFloat()
        val bw = minOf(w * 0.88f, h * 0.62f); val bh = minOf(h * 0.96f, bw / 0.56f); val top = (h - bh) / 2
        val px = w / 2 + ((x / (cv.carW / 2)).coerceIn(-1.0, 1.0) * bw * 0.5 * 0.80).toFloat(); val pz = top + (0.10 + 0.84 * (z / cv.zMax).coerceIn(0.0, 1.0)).toFloat() * bh
        return (r[0] + px) to (r[1] + pz) }
    /** настоящий свайп пальцем: от (x0,y0) к (x1,y1) за steps кадров */
    private fun drag(x0: Float, y0: Float, x1: Float, y1: Float, steps: Int = 18) {
        finger = Triple(x0, y0, "hover"); snap(3); ev(MotionEvent.ACTION_DOWN, x0, y0); finger = Triple(x0, y0, "down"); snap(2)
        for (k in 1..steps) { val t = k / steps.toDouble(); val e = t * t * (3 - 2 * t); val x = (x0 + (x1 - x0) * e).toFloat(); val y = (y0 + (y1 - y0) * e).toFloat(); ev(MotionEvent.ACTION_MOVE, x, y); finger = Triple(x, y, "down"); snap() }
        ev(MotionEvent.ACTION_UP, x1, y1); finger = Triple(x1, y1, "up"); snap(2); finger = null; layout(); snap(8)
    }
    /** ползунок под подписью: тянем бегунок до доли frac (0…1) */
    private fun slide(label: String, frac: Double, steps: Int = 18) {
        var v = find(label); reveal(v); v = find(label)
        val ly = rect(v)[1]; val l0 = mutableListOf<View>(); all(a.window.decorView, l0)
        val sb = l0.filterIsInstance<android.widget.SeekBar>().filter { it.isShown && rect(it)[1] > ly }.minByOrNull { rect(it)[1] }
        val s = sb ?: error("нет ползунка у «$label»"); val r = rect(s); val pad = s.paddingLeft; val w = r[2] - r[0] - pad - s.paddingRight
        val x0 = r[0] + pad + w * s.progress / s.max.toFloat(); val y = (r[1] + r[3]) / 2f; drag(x0, y, (r[0] + pad + w * frac).toFloat(), y, steps)
    }

    @Test fun bass() { start(); begin("bass"); go("sound", "bass", "bass", "Бас"); liveFeed("bass"); snap(8)
        tap("Глубокий саб"); tapDialog(wait = 12)
        tap("Качалово"); tapDialog(wait = 12); snap(6); end() }
    @Test fun tone() { start(); begin("tone"); go("sound", "eq", "eq", "Тембр"); snap(10)
        tap("Плотно и чисто"); tapDialog()
        slide("Бас (до 100 Гц)", 0.8); slide("Голос (около 3 кГц)", 0.7, 14); snap(6); end() }
    @Test fun eq() { start(); begin("eq"); go("sound", "eq", "eq", "Настройки"); liveFeed("eq"); snap(6)
        tap("32", 3, 6); go("sound", "eq", "eq", "Кривая"); snap(6)
        // полосы тянутся по одной (вверх-вниз), спектр музыки идёт фоном
        val moves = listOf(1 to 4.0, 3 to 3.0, 7 to -3.0, 12 to 2.5)
        for ((b, g) in moves) { val g0 = P.userN[b]
            for (k in 1..12) { val t = k / 12.0; val e = t * t * (3 - 2 * t); P.userN[b] = g0 + (g - g0) * e; Engine.changed(); go("sound", "eq", "eq", "Кривая"); snap() }
            snap(4) }
        snap(10); end() }
    @Test fun presets() { start(); begin("presets"); go("presets"); liveFeed("presets"); snap(10)
        tap("Фонк"); tapDialog(wait = 40); snap(10); end() }
    @Test fun lim() { start(); begin("lim"); go("sound", "comp", "dyn", "Лимитер"); liveFeed("lim"); snap(10)
        tap("Защита динамиков"); tapDialog(); tap("Очень громко"); tapDialog(); snap(10); end() }
    /** Сцена на главном экране: все динамики сайта (по 3 на канал). Тянем один динамик, потом голову, потом «Цифры с сайта». */
    @Test fun scene() { start(); begin("scene"); go("dash"); liveFeed("scene"); snap(10)
        var cv = carView(); val s = P.allSpk.first { it.ch == "RL" }
        val (x0, y0) = carPx(cv, s.x, s.z); val (x1, y1) = carPx(cv, s.x + 0.25, s.z - 0.30); drag(x0, y0, x1, y1, 22); snap(6)
        // голова гуляет по салону (центр → назад → справа спереди) и в итоге встаёт на место водителя — звук идёт следом
        cv = carView(); val way = listOf(P.head[0] to P.head[2], 0.0 to P.head[2] + 0.1, 0.0 to P.head[2] + 0.7, -0.35 to P.head[2] + 0.3, -0.3 to P.head[2] - 0.15, P.siteHead[0] to P.siteHead[2])
        val (sx, sy) = carPx(cv, way[0].first, way[0].second); finger = Triple(sx, sy, "hover"); snap(3); ev(MotionEvent.ACTION_DOWN, sx, sy); finger = Triple(sx, sy, "down"); snap(2)
        for (k in 1 until way.size) { val (ax, az) = way[k - 1]; val (bx, bz) = way[k]
            for (j in 1..16) { val t = j / 16.0; val e = t * t * (3 - 2 * t); val (x, y) = carPx(cv, ax + (bx - ax) * e, az + (bz - az) * e); ev(MotionEvent.ACTION_MOVE, x, y); finger = Triple(x, y, "down"); snap() } }
        val (ex, ey) = carPx(cv, way.last().first, way.last().second); ev(MotionEvent.ACTION_UP, ex, ey); finger = Triple(ex, ey, "up"); snap(2); finger = null; idle(); layout(); snap(6)
        tap("Водитель", 3, 14); end() }
    /** Наушники: сцену крутят пальцем по кольцу — звук обходит голову (режим наушников приложения). */
    @Test fun hp8d() { start(); P.setListen("hp"); begin("hp8d"); go("dash"); liveFeed("hp8d"); snap(8)
        val cv = carView(); val r = rect(cv); val cx = r[0] + cv.width / 2f; val cy = r[1] + cv.height / 2f; val R = minOf(cv.width, cv.height) * 0.36f * HpView.RING
        fun at(a: Double) = (cx - R * Math.sin(Math.toRadians(a)).toFloat()) to (cy - R * Math.cos(Math.toRadians(a)).toFloat())
        val (sx, sy) = at(0.0); finger = Triple(sx, sy, "hover"); snap(3); ev(MotionEvent.ACTION_DOWN, sx, sy); finger = Triple(sx, sy, "down"); snap(2)
        // полный круг за ~4 с, потом обратно к «прямо»
        for (k in 1..120) { val (x, y) = at(k * 3.0); ev(MotionEvent.ACTION_MOVE, x, y); finger = Triple(x, y, "down"); snap() }
        for (k in 1..24) { val (x, y) = at(360.0 + k * 0.5); ev(MotionEvent.ACTION_MOVE, x, y); finger = Triple(x, y, "down"); snap() }
        ev(MotionEvent.ACTION_UP, at(372.0).first, at(372.0).second); finger = null; snap(6); P.setListen("car"); end() }
    /** Каналы (магнитола с DSP-чипом): по сайту саб на своём канале → «＋ Добавить канал» → «Саб — один канал» → открыть «Саб». */
    @Test fun channels() { start(); Ak7604.presentC = true; P.huDelay = true; begin("channels"); go("sound", "scene", "scene", "Задержки и каналы"); liveFeed("channels"); snap(14)
        try { tap("Добавить канал", 3, 4); tapItem(0); snap(14); tap("Саб", 3, 24); snap(16) } finally { Ak7604.presentC = null }
        end() }
    @Test fun space() { start(); begin("space"); go("sound", "space", "space", "Реверберация"); liveFeed("space"); snap(10)
        tap("Клуб"); tapDialog(); slide("Уровень отражений", 0.85, 14); snap(6); end() }
    /** Телефон как пульт: «Это телефон — подключиться» → код магнитолы → связь по Wi-Fi → главный экран магнитолы на телефоне. */
    @Test fun pult() { start(); begin("pult"); go("set", null, "set", "Пульт"); liveFeed("pult"); snap(8)
        tap("Это телефон — подключиться", 3, 4); snap(14); dialog()?.dismiss(); idle()
        Remote.role = "client"; Remote.code = "482915"; Remote.link = "wifi"; Remote.status = ""; go("set", null, "set", "Пульт"); snap(24)
        go("dash"); snap(40); Remote.role = ""; Remote.link = ""; end() }
    /** Телефон: та же расстановка, что на сайте (13 динамиков, по 3 на канал), живые уровни; тап по каналу. */
    @Test fun phone() { start(); begin("phone"); go("dash"); liveFeed("phone"); snap(30)
        val cv = carView(); val s = P.allSpk.first { it.ch == "FL" && it.type == "nch" }; val (x, y) = carPx(cv, s.x, s.z)
        finger = Triple(x, y, "hover"); snap(3); ev(MotionEvent.ACTION_DOWN, x, y); finger = Triple(x, y, "down"); snap(3); ev(MotionEvent.ACTION_UP, x, y); finger = null; idle(); layout(); snap(60); end() }
    /** Встроенный плеер: в библиотеке треки с телефона, играет «Final Impact» (позиция идёт вместе с кадрами), уровни живые. */
    @Test fun player() { start(); begin("player")
        val pl = Engine.player!!; pl.loadLibrary(listOf(Track(android.net.Uri.parse("content://media/1"), "Final Impact", artist = "Epic Trailer · 3:35", dur = 215748L),
            Track(android.net.Uri.parse("content://media/2"), "Night Drive", artist = "Synthwave · 4:12", dur = 252000L), Track(android.net.Uri.parse("content://media/3"), "Bass Test 808", artist = "Bass · 2:47", dur = 167000L),
            Track(android.net.Uri.parse("content://media/4"), "Stage Check", artist = "Rock · 3:58", dur = 238000L)))
        pl.index = pl.queue.indexOfFirst { it.title == "Final Impact" }.coerceAtLeast(0); pl.playing = true; pl.durMs = 215748L
        val t0 = JSONObject(File("/home/claude/vid/app/apps_v5.json").readText()).getJSONObject("apps").getJSONObject("player").getDouble("t0") + 0.35
        go("player"); liveFeed("player"); val f0 = feed
        feed = { f0?.invoke(); pl.posMs = ((t0 + n / 30.0) * 1000).toLong() }
        snap(150); pl.playing = false; end() }
    /** Динамический EQ: «Режим EQ → Динамический», карточка под кривой, «Несколько сразу» + «Рок без каши». Кадры идут под тот же кусок трека,
     *  что звучит в видео в этот момент (t0 — из comp.py): полосы и спектр двигаются по настоящей музыке через движок приложения. */
    @Test fun dyneq() { start(); begin("dyneq")
        go("sound", "eq", "eq", "Настройки"); liveFeed("dyneq")
        snap(6); tap("Динамический", 3, 4); tap("Кривая", 3, 4)
        reveal(find("🎚 Динамический эквалайзер")); snap(12)
        tap("✨ Пресеты динамического EQ", 3, 5); tap("Несколько сразу", 3, 4); tap("Рок без каши", 3, 6)
        // панель пресетов — обратно вверх: снова видно график, теперь полосы двух пресетов сразу
        tap("✨ Пресеты динамического EQ", 3, 2); reveal(find("🎚 Динамический эквалайзер")); snap(24)
        feed = null; end() }
}
