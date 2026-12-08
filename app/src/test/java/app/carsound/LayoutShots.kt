package app.carsound

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream

/** Проверка раскладки: каждая страница и подвкладка целиком (вся прокрутка) → /tmp/layout/<режим>_<страница>_<вкладка>.jpg */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-port-xxhdpi")
class LayoutShots {
    private lateinit var a: MainActivity; private val cl = MainActivity::class.java
    private fun fld(n: String) = cl.getDeclaredField(n).apply { isAccessible = true }
    private fun all(v: View?, acc: ArrayList<View> = ArrayList()): ArrayList<View> { if (v == null) return acc; acc.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), acc); return acc }
    private fun idle() { ShadowLooper.idleMainLooper() }
    private fun lay() { val r = a.window.decorView; r.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); r.layout(0, 0, 1080, 2340) }
    private val dump = StringBuilder()
    /** Текстовый «скелет» экрана: карточки по порядку, в каждой — заголовок и элементы управления. */
    private fun outline(name: String) { lay()
        val sv = all(a.window.decorView).filterIsInstance<android.widget.ScrollView>().maxByOrNull { it.height } ?: return
        dump.append("\n=== ").append(name).append(" ===\n")
        fun walk(v: View, depth: Int) {
            if (v.visibility != View.VISIBLE) return
            val cls = v.javaClass.simpleName
            when {
                v is android.widget.TextView && v !is android.widget.Button && v.text.isNotBlank() && v.parent !is android.widget.HorizontalScrollView -> {
                    val t = v.text.toString().replace('\n', ' '); val big = v.textSize >= 15 * a.resources.displayMetrics.scaledDensity
                    val clickable = v.isClickable
                    dump.append("  ".repeat(depth)).append(if (clickable) "[кн] " else if (big) "# " else "· ").append(t.take(if (clickable || big) 90 else 70)).append('\n') }
                v is android.widget.SeekBar -> dump.append("  ".repeat(depth)).append("[ползунок]\n")
                v is android.widget.CompoundButton -> dump.append("  ".repeat(depth)).append("[выкл] ").append(v.text.toString().take(80)).append('\n')
            }
            if (v is ViewGroup) { val card = v.background != null && v is android.widget.LinearLayout && v.childCount > 1 && depth < 6
                if (card) dump.append("  ".repeat(depth)).append("┌ карточка\n")
                for (i in 0 until v.childCount) walk(v.getChildAt(i), if (card) depth + 1 else depth) }
        }
        walk(sv.getChildAt(0), 0) }
    private fun shot(name: String) { outline(name); lay()
        val sv = all(a.window.decorView).filterIsInstance<android.widget.ScrollView>().maxByOrNull { it.height } ?: return
        val v = sv.getChildAt(0) ?: return
        v.measure(View.MeasureSpec.makeMeasureSpec(sv.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        val h = v.measuredHeight.coerceIn(10, 14000); val bmp = Bitmap.createBitmap(v.measuredWidth, h, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); c.drawColor(0xFF1E2230.toInt()); v.draw(c)
        val sm = Bitmap.createScaledBitmap(bmp, bmp.width / 2, h / 2, true)
        File("/tmp/layout").mkdirs(); FileOutputStream(File("/tmp/layout/$name.jpg")).use { sm.compress(Bitmap.CompressFormat.JPEG, 80, it) } }
    private val tabs = listOf("Каналы", "Кривая", "Тембр", "Пресеты", "Настройки", "Ещё", "Компрессор", "Тонко", "Лимитер", "Запас магнитолы", "Loudness и бас", "Loudness и бас-буст", "Бас", "Мягкость", "Компрессор баса", "Лимитер баса", "Защита",
        "Режим", "Задержки и каналы", "Громкость", "Проверка", "Вид", "4 канала", "Магнитола", "Подключение", "Пульт", "Файлы", "Движок и журнал", "Обучение", "Реверберация", "Дилей", "Комнаты", "Импульс", "Ширина")
    private fun run(mode: String) {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", "glass").putString("lang", "ru").putBoolean("hints", true).commit()
        a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); idle()
        Engine.p.setListen(if (mode == "hp") "hp" else "car")
        @Suppress("UNCHECKED_CAST") val sub = fld("subSel").get(a) as HashMap<String, String>
        val build = cl.dm("build").apply { isAccessible = true }
        val pages = listOf("simple" to "", "dash" to "", "sound" to "eq", "sound" to "comp", "sound" to "bass", "sound" to "scene", "sound" to "space", "presets" to "", "set" to "")
        for ((pg, tb) in pages) {
            val key = when { pg == "sound" && tb == "comp" -> "dyn"; pg == "sound" -> tb; else -> pg }
            fun open(s: String?) { fld("page").set(a, pg); if (tb.isNotEmpty()) fld("soundTab").set(a, tb); if (s != null) sub[key] = s; build.invoke(a); idle(); lay() }
            runCatching { open(null) }
            // названия подвкладок — только из полосы вкладок (горизонтальная прокрутка), не из нижнего меню
            val loc = IntArray(2)
            val names = all(a.window.decorView).filterIsInstance<android.widget.TextView>().filter { it.isShown && it.isClickable && run { it.getLocationInWindow(loc); loc[1] in 1..900 } }.map { it.text.toString() }.toSet()
            val here = tabs.filter { it in names }
            if (here.isEmpty()) runCatching { shot("${mode}_${pg}_$tb") }
            for (s in here) runCatching { open(s); shot("${mode}_${pg}${if (tb.isEmpty()) "" else "-$tb"}_$s") }.onFailure { println("LAYOUT fail $pg/$s: $it") }
        }
        File("/tmp/layout_$mode.txt").writeText(dump.toString())
    }
    @Test fun car() = run("car")
    @Test fun hp() = run("hp")
}
