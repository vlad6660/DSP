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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UiShots {
    private fun shoot(tag: String, lang: String? = null, theme: String? = null) {
        if (theme != null) org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("ui", 0).edit().putString("theme", theme).commit()
        if (lang != null) org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("ui", 0).edit().putString("lang", lang).commit()
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = c.get()
        val pages = listOf("site", "sound:eq", "sound:comp", "sound:lim", "sound:scene", "player", "web", "set", "compat")
        val fPage = MainActivity::class.java.getDeclaredField("page").apply { isAccessible = true }
        val fTab = MainActivity::class.java.getDeclaredField("soundTab").apply { isAccessible = true }
        val build = MainActivity::class.java.dm("build").apply { isAccessible = true }
        File("/tmp/app_shots").mkdirs()
        for (pg in pages) {
            val parts = pg.split(":"); fPage.set(a, if (pg == "sheet") "dash" else parts[0]); if (parts.size > 1) fTab.set(a, parts[1])
            build.invoke(a); ShadowLooper.idleMainLooper(); ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            if (pg == "sheet") runCatching { MainActivity::class.java.dm("chanSheet", Int::class.java).apply { isAccessible = true }.invoke(a, 0) }.onFailure { println("SHEET ERR " + (it.cause ?: it) + " @ " + (it.cause ?: it).stackTrace.take(4).joinToString(" < ")) }
            val root = a.window.decorView
            val w = root.width.takeIf { it > 0 } ?: 1280; val h = root.height.takeIf { it > 0 } ?: 800
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); root.draw(Canvas(bmp))
            FileOutputStream("/tmp/app_shots/${tag}_${pg.replace(':', '_')}.png").use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            println("shot $tag $pg ${w}x$h")
        }
    }
    private fun shootDash(tag: String, theme: String) {
        org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", theme).putString("lang", "ru").commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val fPage = MainActivity::class.java.getDeclaredField("page").apply { isAccessible = true }
        val fTab = MainActivity::class.java.getDeclaredField("soundTab").apply { isAccessible = true }
        val build = MainActivity::class.java.dm("build").apply { isAccessible = true }
        File("/tmp/app_shots").mkdirs()
        for (pg in listOf("dash", "sound:eq", "sound:comp", "sound:scene", "set", "sheet")) {
            val parts = pg.split(":"); fPage.set(a, if (pg == "sheet") "dash" else parts[0]); if (parts.size > 1) fTab.set(a, parts[1])
            build.invoke(a); ShadowLooper.idleMainLooper(); ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
            if (pg == "sheet") MainActivity::class.java.dm("chanSheet", Int::class.java).apply { isAccessible = true }.invoke(a, 0)
            val root = a.window.decorView; val w = root.width.takeIf { it > 0 } ?: 1280; val h = root.height.takeIf { it > 0 } ?: 800
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); root.draw(Canvas(bmp))
            if (pg == "sheet") { val sh = MainActivity::class.java.getDeclaredField("sheet").apply { isAccessible = true }.get(a) as? View
                println("SHEET view=" + sh + " parent=" + sh?.parent + " size=" + sh?.width + "x" + sh?.height)
                if (sh != null) { val sw = (w * 0.98f).toInt(); sh.measure(View.MeasureSpec.makeMeasureSpec(sw, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((h * 0.9f).toInt(), View.MeasureSpec.EXACTLY)); sh.layout(0, 0, sw, (h * 0.9f).toInt()); sh.alpha = 1f; sh.draw(Canvas(bmp)) } }
            FileOutputStream("/tmp/app_shots/${tag}_${pg.replace(':', '_')}.png").use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    /** Досмотр: каждая страница и каждая подвкладка + окно канала со всеми вкладками. */
    private fun shootAll(tag: String, theme: String) {
        org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", theme).putString("lang", "ru").commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
        fun fld(n: String) = cl.getDeclaredField(n).apply { isAccessible = true }
        val build = cl.dm("build").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") val sub = fld("subSel").get(a) as HashMap<String, String>
        File("/tmp/app_all").mkdirs(); var n = 0
        fun snap(name: String, sheet: Boolean = false) {
            val root = a.window.decorView; val w = root.width.takeIf { it > 0 } ?: 1280; val h = root.height.takeIf { it > 0 } ?: 800
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); root.draw(Canvas(bmp))
            FileOutputStream(String.format("/tmp/app_all/%s_%02d.png", tag, n++)).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        fun go(pg: String, tab: String?, key: String?, s: String?, name: String) { fld("page").set(a, pg); if (tab != null) fld("soundTab").set(a, tab); if (key != null && s != null) sub[key] = s
            build.invoke(a); ShadowLooper.idleMainLooper(); ShadowLooper.runUiThreadTasksIncludingDelayedTasks(); snap(name) }
        go("dash", null, null, null, "scena")
        for (t in listOf("Кривая", "Тембр", "Пресеты", "Настройки", "Ещё")) go("sound", "eq", "eq", t, "eq_$t")
        for (t in listOf("Компрессор", "Пресеты", "Тонко", "Лимитер", "Запас магнитолы", "Громкость")) go("sound", "comp", "dyn", t, "dyn_$t")
        for (t in listOf("Режим", "Задержки и каналы", "Громкость", "Проверка", "Ещё")) go("sound", "scene", "scene", t, "scene_$t")
        go("sound", "quad", null, null, "quad"); go("player", null, null, null, "player")
        for (t in listOf("Вид", "4 канала", "Подключение", "Движок и журнал")) go("set", null, "set", t, "set_$t")
        go("about", null, null, null, "about")
        for (t in listOf("main", "eq", "flt", "comp", "lim")) { fld("page").set(a, "dash"); build.invoke(a); ShadowLooper.idleMainLooper(); ShadowLooper.runUiThreadTasksIncludingDelayedTasks(); fld("chTab").set(a, t)
            cl.dm("chanSheet", Int::class.java).apply { isAccessible = true }.invoke(a, 0); snap("okno_$t") }
    }
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun allGlassPh() = shootAll("ph", "glass")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun allCockPh() = shootAll("cph", "cockpit")
    @Test @Config(sdk = [29], qualifiers = "w1024dp-h600dp-land-mdpi") fun allCockHu() = shootAll("chu", "cockpit")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun allStudPh() = shootAll("sph", "studio")
    @Test @Config(sdk = [29], qualifiers = "w1024dp-h600dp-land-mdpi") fun allStudHu() = shootAll("shu", "studio")
    @Test @Config(sdk = [29], qualifiers = "w1024dp-h600dp-land-mdpi") fun allGlassHu() = shootAll("hu", "glass")
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun allGlassHuLow() = shootAll("lo", "glass")
    @Test @Config(sdk = [29], qualifiers = "w1024dp-h600dp-land-mdpi") fun dGlassHu() = shootDash("d_glhu", "glass")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun dGlassPh() = shootDash("d_glph", "glass")
    @Test @Config(sdk = [29], qualifiers = "w1024dp-h600dp-land-mdpi") fun dCockHu() = shootDash("d_cphu", "cockpit")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun dCockPh() = shootDash("d_cpph", "cockpit")
    @Test @Config(sdk = [29], qualifiers = "w1024dp-h600dp-land-mdpi") fun dStudHu() = shootDash("d_sthu", "studio")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun dStudPh() = shootDash("d_stph", "studio")
    @Test @Config(sdk = [34], qualifiers = "w860dp-h400dp-land-xhdpi") fun dStudPhLand() = shootDash("d_stpl", "studio")
    @Test @Config(sdk = [29], qualifiers = "w1024dp-h600dp-land-mdpi") fun dAurHu() = shootDash("d_auhu", "aurora")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun dAurPh() = shootDash("d_auph", "aurora")
    @Test @Config(sdk = [29], qualifiers = "w1024dp-h600dp-land-mdpi") fun dCarHu() = shootDash("d_cbhu", "carbon")
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun dCarHuLow() = shootDash("d_cblo", "carbon")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun dCarPh() = shootDash("d_cbph", "carbon")
    private fun tipShot(tag: String) {
        org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", "glass").putString("lang", "ru").commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().windowFocusChanged(true).get()
        MainActivity::class.java.getDeclaredField("page").apply { isAccessible = true }.set(a, "dash"); MainActivity::class.java.dm("build").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper()
        println("TIP focus=" + a.hasWindowFocus())
        Tip.show(a, "У каждого угла своя задержка. Работает чисто, только если магнитола сама разводит провода на четыре динамика (декодер); без декодера передняя и задняя копии в одном проводе дадут гребёнку.", true)
        val root = a.window.decorView; val w = root.width; val h = root.height
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
        val content = a.findViewById<android.view.ViewGroup>(android.R.id.content); val tip = content.getChildAt(content.childCount - 1); tip.alpha = 1f
        println("TIP view=" + tip.javaClass.simpleName + " " + tip.width + "x" + tip.height + " lines=" + (tip as? android.widget.TextView)?.lineCount)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); root.draw(Canvas(bmp)); File("/tmp/app_shots").mkdirs()
        FileOutputStream("/tmp/app_shots/tip_$tag.png").use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        Tip.drop()
    }
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun tipPhone() = tipShot("ph")
    @Test @Config(sdk = [34], qualifiers = "w940dp-h420dp-land-xhdpi") fun tipPhoneLand() = tipShot("pl")
    @Test @Config(sdk = [34], qualifiers = "w940dp-h420dp-land-xhdpi") fun dGlassPhLandBig() { org.robolectric.RuntimeEnvironment.setFontScale(1.3f); shootDash("d_glplbig", "glass") }
    /** Только главный экран, все темы — на одном размере экрана. */
    private fun dashAll(tag: String) { for (th in listOf("glass", "aurora", "cockpit", "carbon", "studio", "garage")) {
        org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", th).putString("lang", "ru").commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        MainActivity::class.java.getDeclaredField("page").apply { isAccessible = true }.set(a, "dash"); MainActivity::class.java.dm("build").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper(); ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val root = a.window.decorView; val w = root.width; val h = root.height
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); root.draw(Canvas(bmp)); File("/tmp/app_dash").mkdirs()
        FileOutputStream("/tmp/app_dash/${tag}_$th.png").use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
    private fun chEq(tag: String, th: String) {
        org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", th).putString("lang", "ru").commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
        Engine.p.outCh = 4; Engine.p.corners[2].eq[1] = 4.0; Engine.p.corners[2].eq[2] = 2.5; Engine.p.corners[2].eq[6] = -3.0
        cl.getDeclaredField("page").apply { isAccessible = true }.set(a, "dash"); cl.getDeclaredField("dashCh").apply { isAccessible = true }.set(a, 2)
        cl.dm("build").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper()
        val root = a.window.decorView; val w = root.width; val h = root.height
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
        (cl.getDeclaredField("curScroll").apply { isAccessible = true }.get(a) as? android.widget.ScrollView)?.scrollTo(0, 1400)
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); root.draw(Canvas(bmp)); File("/tmp/app_shots").mkdirs()
        FileOutputStream("/tmp/app_shots/cheq_$tag.png").use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun chEqPh() = chEq("ph", "glass")
    @Test @Config(sdk = [29], qualifiers = "w1024dp-h600dp-land-mdpi") fun chEqHu() = chEq("hu", "glass")
    @Test @Config(sdk = [29], qualifiers = "w1024dp-h600dp-land-mdpi") fun chEqHuCock() = chEq("hucp", "cockpit")
    @Test @Config(sdk = [34], qualifiers = "w940dp-h420dp-land-xhdpi") fun dashAllPhLand() = dashAll("pl")
    @Test @Config(sdk = [29], qualifiers = "w1024dp-h600dp-land-mdpi") fun dashAllHu() = dashAll("hu")
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun dashAllHuLow() = dashAll("lo")
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun carbonSheetLo() = shootDash("d_cbsh", "carbon")
    // телефон боком (как у автора: ~2700×1220 при плотности 440) — низкий и очень широкий экран
    @Test @Config(sdk = [34], qualifiers = "w940dp-h420dp-land-xhdpi") fun dGlassPhLand() = shootDash("d_glpl", "glass")
    @Test @Config(sdk = [34], qualifiers = "w940dp-h420dp-land-xhdpi") fun allGlassPhLand() = shootAll("pl", "glass")
    @Test @Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-mdpi") fun tablet() = shoot("tab")
    @Test @Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-mdpi") fun sceneAlone() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val v = SceneView(a).apply { p = Engine.p; p.head[0] = 0.0; p.head[2] = 0.2; p.delaySrc = "head"; p.headDelays() }
        v.measure(View.MeasureSpec.makeMeasureSpec(560, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 560, 480)
        val bmp = Bitmap.createBitmap(560, 480, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); c.drawColor(0xFF151B30.toInt()); v.draw(c)
        FileOutputStream("/tmp/app_shots/scene_alone.png").use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("delays " + Engine.p.corners.joinToString { it.ms.toString() })
    }
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun phone() = shoot("ph")
    // магнитолы: 1024×600 с плотностью 240 (самые частые 7"), 1024×600 с плотностью 160, 1280×720 с плотностью 240
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun hu7() = shoot("hu7")
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun sceneNarrow() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        for ((w, h) in listOf(420 to 380, 300 to 420, 700 to 400)) {
            val v = SceneView(a).apply { p = Engine.p; p.matrix4 = true
                p.allSpk.clear()
                // как у автора: ЗЛ — динамик + овал, перёд — мид + пищалка, саб в багажнике
                p.allSpk.add(Params.Spk("FL", "nch", "c16", -0.72, 0.5, 0.75)); p.allSpk.add(Params.Spk("FL", "tw", "tw25", -0.6, 1.0, 0.3))
                p.allSpk.add(Params.Spk("FR", "nch", "c16", 0.72, 0.5, 0.75)); p.allSpk.add(Params.Spk("FR", "tw", "tw25", 0.6, 1.0, 0.3))
                p.allSpk.add(Params.Spk("RL", "nch", "c13", -0.7, 0.6, 2.0)); p.allSpk.add(Params.Spk("RL", "nch", "o69", -0.62, 0.9, 2.45))
                p.allSpk.add(Params.Spk("RR", "nch", "c13", 0.7, 0.6, 2.0)); p.allSpk.add(Params.Spk("SB", "sub", "tube25", 0.3, 0.4, 2.6)) }
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); c.drawColor(0xFF151B30.toInt()); v.draw(c)
            FileOutputStream("/tmp/app_shots/scene_${w}x$h.png").use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    /** Тема/кнопки на странице настроек: после перерисовки страница и лента тем остаются на месте. */
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun themeKeepsScroll() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val fPage = MainActivity::class.java.getDeclaredField("page").apply { isAccessible = true }
        val show = MainActivity::class.java.dm("show").apply { isAccessible = true }
        val theme = MainActivity::class.java.dm("applyTheme", String::class.java).apply { isAccessible = true }
        val cs = MainActivity::class.java.getDeclaredField("curScroll").apply { isAccessible = true }
        val cp = MainActivity::class.java.getDeclaredField("curPage").apply { isAccessible = true }
        fPage.set(a, "set"); show.invoke(a); ShadowLooper.idleMainLooper()
        fun hsAll(v: View?, out: ArrayList<android.widget.HorizontalScrollView> = ArrayList()): ArrayList<android.widget.HorizontalScrollView> { if (v is android.widget.HorizontalScrollView) out.add(v); if (v is android.view.ViewGroup) for (i in 0 until v.childCount) hsAll(v.getChildAt(i), out); return out }
        val sc = cs.get(a) as android.widget.ScrollView
        sc.scrollTo(0, 900); ShadowLooper.idleMainLooper()
        val y0 = sc.scrollY
        val hs0 = hsAll(cp.get(a) as View).filter { (it.getChildAt(0)?.width ?: 0) > it.width + 100 }
        val idx = hsAll(cp.get(a) as View).indexOf(hs0.first()); hs0.first().scrollTo(150, 0); val x0 = hs0.first().scrollX
        theme.invoke(a, "amoled"); ShadowLooper.idleMainLooper(); ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS)
        val sc2 = cs.get(a) as android.widget.ScrollView; val hs2 = hsAll(cp.get(a) as View)[idx]
        println("scroll y $y0 -> ${sc2.scrollY}, лента x $x0 -> ${hs2.scrollX}")
        org.junit.Assert.assertEquals(y0.toFloat(), sc2.scrollY.toFloat(), 3f)
        org.junit.Assert.assertEquals(x0.toFloat(), hs2.scrollX.toFloat(), 3f)
        theme.invoke(a, "dark")
    }
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun phoneHp() {
        org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("ui", 0).edit().putString("lang", "ru").commit(); L.set(org.robolectric.RuntimeEnvironment.getApplication(), "ru")
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); Engine.p.listen = "hp"
        val fPage = MainActivity::class.java.getDeclaredField("page").apply { isAccessible = true }; val fTab = MainActivity::class.java.getDeclaredField("soundTab").apply { isAccessible = true }
        fPage.set(a, "sound"); fTab.set(a, "scene"); MainActivity::class.java.dm("build").apply { isAccessible = true }.invoke(a); ShadowLooper.idleMainLooper()
        val root = a.window.decorView; val w = 800; val h = 1720
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); root.draw(Canvas(bmp)); File("/tmp/app_shots").mkdirs()
        FileOutputStream("/tmp/app_shots/ph_hp.png").use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        Engine.p.listen = "car"
    }
    @Test @Config(sdk = [29], qualifiers = "w1024dp-h600dp-land-mdpi") fun hu7m() = shoot("hu7m")
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun hu7en() = shoot("hu7en", "en")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun phoneUk() = shoot("phuk", "uk")
    @Test @Config(sdk = [29], qualifiers = "w683dp-h2000dp-hdpi") fun hu7tall() = shoot("hu7tall")
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun hu7hw() = shoot("hu7hw", "ru", "halloween")
    @Test @Config(sdk = [29], qualifiers = "w853dp-h480dp-land-hdpi") fun hu9() = shoot("hu9")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun glassPhone() = shoot("glph", "ru", "glass")
    @Test @Config(sdk = [29], qualifiers = "w1024dp-h600dp-land-mdpi") fun glassHu() = shoot("glhu", "ru", "glass")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun cockpitPhone() = shoot("cpph", "ru", "cockpit")
    @Test @Config(sdk = [29], qualifiers = "w1024dp-h600dp-land-mdpi") fun cockpitHu() = shoot("cphu", "ru", "cockpit")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun garagePhone() = shoot("gph", "ru", "garage")
    @Test @Config(sdk = [29], qualifiers = "w1024dp-h600dp-land-mdpi") fun garageHu() = shoot("ghu", "ru", "garage")
    // длинные страницы целиком, по-русски — чтобы видеть весь экран сверху донизу
    @Test @Config(sdk = [29], qualifiers = "w683dp-h2400dp-hdpi") fun hu7tallRu() = shoot("hu7tallru", "ru")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h2600dp-port-xhdpi") fun phTallRu() = shoot("phtallru", "ru")
}
