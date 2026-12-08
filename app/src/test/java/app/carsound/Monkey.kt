package app.carsound

import android.view.View
import android.view.ViewGroup
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** «Обезьяна»: на каждом экране и подвкладке нажимается каждая кнопка (заново открыв экран), затем — каждая кнопка в открывшемся окне.
 *  Любое исключение (в том числе в фоновых потоках) — в отчёт /tmp/monkey_<режим>.txt. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi")
class Monkey {
    private fun all(v: View?, acc: ArrayList<View> = ArrayList()): ArrayList<View> { if (v == null) return acc; acc.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), acc); return acc }
    private fun clickables(root: View) = all(root).filter { it.isShown && it.isClickable && it.isEnabled && it.hasOnClickListeners() }
    private fun txt(v: View): String { if (v is android.widget.TextView) return v.text.toString().take(40); if (v is ViewGroup) for (i in 0 until v.childCount) { val t = txt(v.getChildAt(i)); if (t.isNotBlank()) return t }; return v.javaClass.simpleName }

    @Suppress("UNCHECKED_CAST")
    private fun run(tag: String, simple: Boolean, hp: Boolean, theme: String) {
        val errs = LinkedHashMap<String, String>(); var clicks = 0; val t0 = System.currentTimeMillis()
        Thread.setDefaultUncaughtExceptionHandler { th, e -> synchronized(errs) { errs.getOrPut("ПОТОК ${th.name}: ${e.javaClass.simpleName}: ${e.message?.take(120)}") { e.stackTrace.take(6).joinToString(" < ") } } }
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", theme).putString("lang", "ru").putBoolean("simple", simple).putBoolean("pathCol", true).putBoolean("uiExt", true).commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
        if (hp) Engine.p.setListen("hp") else Engine.p.setListen("car")
        val fPage = cl.getDeclaredField("page").apply { isAccessible = true }; val fTab = cl.getDeclaredField("soundTab").apply { isAccessible = true }
        val sub = cl.getDeclaredField("subSel").apply { isAccessible = true }.get(a) as HashMap<String, String>
        val show = cl.dm("show").apply { isAccessible = true }
        val closeSheet = cl.dm("closeSheet", Boolean::class.java).apply { isAccessible = true }
        val root = a.window.decorView
        // время идёт, как на устройстве: старая страница убирается через 250 мс после новой
        fun tick() = ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS)
        val dmw = a.resources.displayMetrics.widthPixels; val dmh = a.resources.displayMetrics.heightPixels
        fun lay() { root.measure(View.MeasureSpec.makeMeasureSpec(dmw, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(dmh, View.MeasureSpec.EXACTLY)); root.layout(0, 0, dmw, dmh) }
        NoCrash.caught.clear()
        fun err(where: String, e: Throwable) { val c = (e as? java.lang.reflect.InvocationTargetException)?.cause ?: e
            errs.getOrPut("$where: ${c.javaClass.simpleName}: ${c.message?.take(140)}") { c.stackTrace.filter { it.className.startsWith("app.carsound") }.take(5).joinToString(" < ") { "${it.fileName}:${it.lineNumber}" } } }
        val pages = if (simple) listOf("simple" to "", "player" to "", "set" to "") else
            listOf("dash" to "", "sound" to "comp", "sound" to "bass", "sound" to "space", "sound" to "scene", "sound" to "eq", "sound" to "quad", "presets" to "", "player" to "", "set" to "", "about" to "")
        fun open(pg: String, tb: String, s: Pair<String, String>?) { runCatching { closeSheet.invoke(a, false) }; Engine.p.enabled = true; if (hp && !Engine.p.hp()) Engine.p.setListen("hp"); if (!hp && Engine.p.hp()) Engine.p.setListen("car")
            fPage.set(a, pg); if (tb.isNotEmpty()) fTab.set(a, tb); if (s != null) sub[s.first] = s.second; show.invoke(a); tick(); lay() }
        for ((pg, tb) in pages) {
            // подвкладки этой страницы — по чипам первой строки после открытия
            runCatching { open(pg, tb, null) }.onFailure { err("открыть $pg/$tb", it) }
            val key = when { pg == "sound" && tb == "comp" -> "dyn"; pg == "sound" -> tb; else -> pg }
            val names = HashSet<String>(); all(root).filterIsInstance<android.widget.TextView>().forEach { names.add(it.text.toString()) }
            val tabNames = listOf("Кривая", "Тембр", "Пресеты", "Настройки", "Ещё", "Компрессор", "Тонко", "Лимитер", "Запас магнитолы", "Loudness и бас-буст", "Бас", "Мягкость", "Компрессор баса", "Лимитер баса", "Защита", "Режим", "Задержки и каналы", "Громкость", "Проверка", "Вид", "4 канала", "Магнитола", "Подключение", "Обучение", "Реверберация", "Дилей", "Комнаты", "Ширина", "Файлы")
            val mine = (listOf<String?>(null) + tabNames.filter { it in names }).distinct()
            for (s in mine) {
                if (System.currentTimeMillis() - t0 > 470_000) break
                val sp = if (s == null) null else key to s
                runCatching { open(pg, tb, sp) }.onFailure { err("открыть $pg/$tb/$s", it) }
                val n = clickables(root).size
                for (k in 0 until n) {
                    if (System.currentTimeMillis() - t0 > 470_000) break
                    if (runCatching { open(pg, tb, sp) }.onFailure { err("открыть $pg/$tb/$s", it) }.isFailure) continue
                    val cs = clickables(root); if (k >= cs.size) break; val v = cs[k]; val nm = txt(v)
                    if (nm.contains("Удалить") || nm.contains("Сбросить всё") || nm.contains("Скачать") || nm.contains("Обновить список") || nm.contains("Начать тест")) continue
                    clicks++
                    runCatching { v.performClick(); tick(); lay() }.onFailure { err("$pg/$tb/${s ?: ""} → «$nm»", it) }
                    // открылось окно — нажать и его кнопки (по одному уровню)
                    val inner = clickables(root).filter { it !in cs }
                    for (w in inner.take(25)) { clicks++; val wn = txt(w); if (wn.contains("Удалить")) continue
                        runCatching { if (w.isAttachedToWindow) { w.performClick(); ShadowLooper.idleMainLooper(); lay() } }.onFailure { err("$pg/$tb/${s ?: ""} → «$nm» → «$wn»", it) } }
                    // окна (подтверждение пресета и т. п.) — закрыть, как закрыл бы человек; Robolectric иначе держит их все в памяти
                    runCatching { org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()?.let { if (it.isShowing) it.dismiss() }; org.robolectric.shadows.ShadowDialog.reset(); ShadowLooper.idleMainLooper() }
                }
            }
        }
        ShadowLooper.idleMainLooper(2, java.util.concurrent.TimeUnit.SECONDS)
        // ошибки, которые в приложении пойманы сеткой безопасности (без падения), — тоже ошибки: их надо чинить
        for (c in NoCrash.caught) errs.getOrPut("ПОЙМАНО: $c") { "" }
        val rep = StringBuilder("[$tag] нажатий: $clicks, ошибок: ${errs.size}, ${(System.currentTimeMillis() - t0) / 1000} с\n")
        for ((k, v) in errs) rep.append("• ").append(k).append("\n    ").append(v).append('\n')
        File("/tmp/monkey_$tag.txt").writeText(rep.toString()); println(rep)
    }
    @Test fun proCar() = run("proCar", false, false, "glass")
    @Test fun proHp() = run("proHp", false, true, "cockpit")
    @Test fun simpleCar() = run("simpleCar", true, false, "glass")
    @Test fun simpleHp() = run("simpleHp", true, true, "studio")
    // горизонтально: телефон лёжа и магнитолы
    @Test @Config(sdk = [34], qualifiers = "w860dp-h400dp-land-xhdpi") fun landCar() = run("landCar", false, false, "glass")
    @Test @Config(sdk = [34], qualifiers = "w860dp-h400dp-land-xhdpi") fun landHp() = run("landHp", false, true, "glass")
    @Test @Config(sdk = [34], qualifiers = "w1024dp-h600dp-land-mdpi") fun huCar() = run("huCar", false, false, "cockpit")
    @Test @Config(sdk = [34], qualifiers = "w683dp-h400dp-land-hdpi") fun hu7() = run("hu7", false, false, "glass")
    @Test fun garageCar() = run("garageCar", false, false, "garage")
    // тема владельца — Premium: телефон и магнитола 1280×720 (240 dpi)
    @Test fun premiumCar() = run("premiumCar", false, false, "premium")
    @Test @Config(sdk = [34], qualifiers = "w853dp-h480dp-land-hdpi") fun premiumHu() = run("premiumHu", false, false, "premium")
    @Test @Config(sdk = [34], qualifiers = "w1024dp-h600dp-land-mdpi") fun carbonHu() = run("carbonHu", false, true, "carbon")
}
