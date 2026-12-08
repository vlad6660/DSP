package app.carsound

import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.TextView
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

/**
 * Обрезка текста при любом масштабе интерфейса (70…125 %), во всех темах и на всех языках:
 *  • строка шире своего места (буквы срезаны), • «…» вместо конца надписи, • строки не влезли по высоте, • надпись за краем экрана.
 * Проходит все вкладки, подвкладки, окно канала (все вкладки) и окна «Режим»/«Ещё». Итог — /tmp/clip/<экран>_<язык>.txt
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClipScale {
    private fun all(v: View?, acc: ArrayList<View> = ArrayList()): ArrayList<View> { if (v == null) return acc; acc.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), acc); return acc }
    private fun inHScroll(v: View): Boolean { var p = v.parent; while (p is View) { if (p is HorizontalScrollView) return true; p = p.parent }; return false }
    private val SUBS = mapOf("space" to listOf("Реверберация", "Дилей", "Комнаты", "Ширина"), "eq" to listOf("Кривая", "Тембр", "Пресеты", "Настройки", "Ещё"), "dyn" to listOf("Компрессор", "Пресеты", "Тонко", "Лимитер", "Запас магнитолы", "Loudness и бас", "Громкость"),
        "bass" to listOf("Бас", "Мягкость", "Компрессор баса", "Лимитер баса", "Защита"), "scene" to listOf("Режим", "Задержки и каналы", "Громкость", "Проверка", "Ещё"), "set" to listOf("Вид", "4 канала", "Магнитола", "Подключение", "Движок и журнал"))
    private val THEMES = (System.getProperty("clip.themes") ?: "glass,cockpit,studio,aurora,carbon,garage,dark").split(",")
    private val SCALES = floatArrayOf(0.7f, 0.8f, 0.9f, 1.0f, 1.1f, 1.25f)

    @Suppress("UNCHECKED_CAST")
    private fun run(tag: String, lang: String, w: Int, h: Int) {
        val found = LinkedHashMap<String, LinkedHashSet<String>>()   // проблема → где (тема/масштаб/экран)
        fun bad(kind: String, text: String, where: String) { found.getOrPut("$kind «${text.replace('\n', ' ').take(90)}»") { LinkedHashSet() }.add(where) }
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        var renders = 0
        for (th in THEMES) for (sc in SCALES) {
            app.getSharedPreferences("ui", 0).edit().putBoolean("glassDef", true).putString("theme", th).putString("lang", lang).putFloat("scale", sc).putBoolean("simple", false).putBoolean("pathCol", true).putBoolean("uiExt", true).commit(); L.set(app, lang)
            val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val cl = MainActivity::class.java
            // машина с сайта: динамики с размерами — чтобы проверялась и карточка «Предложения по твоей машине»
            Engine.p.allSpk.clear(); Engine.p.allSpk.add(Params.Spk("FL", "nch", "c16", -0.7, 0.3, -1.6)); Engine.p.allSpk.add(Params.Spk("FR", "nch", "c16", 0.7, 0.3, -1.6)); Engine.p.allSpk.add(Params.Spk("SB", "sub", "tube30", 0.0, 0.2, 1.2))
            Engine.p.spk[0][0] = -0.7; Engine.p.spk[0][2] = -1.6; Engine.p.spk[1][0] = 0.7; Engine.p.spk[1][2] = -1.6; Engine.p.head[0] = -0.37; Engine.p.head[2] = -0.3
            val fPage = cl.getDeclaredField("page").apply { isAccessible = true }; val fTab = cl.getDeclaredField("soundTab").apply { isAccessible = true }
            val sub = cl.getDeclaredField("subSel").apply { isAccessible = true }.get(a) as HashMap<String, String>
            val show = cl.dm("show").apply { isAccessible = true }
            val fCh = cl.getDeclaredField("chTab").apply { isAccessible = true }
            val chanSheet = cl.dm("chanSheet", Int::class.java).apply { isAccessible = true }
            val closeSheet = cl.dm("closeSheet", Boolean::class.java).apply { isAccessible = true }
            val modeSheet = cl.dm("modeSheet").apply { isAccessible = true }; val moreSheet = cl.dm("moreSheet").apply { isAccessible = true }
            val root = a.window.decorView
            fun check(where: String) {
                ShadowLooper.idleMainLooper(); root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h); ShadowLooper.idleMainLooper(); renders++
                val loc = IntArray(2); val wh = "$th ${(sc * 100).toInt()}% $where"
                for (v in all(root)) { if (v !is TextView || !v.isShown || v.width <= 0 || v.height <= 0) continue; val l = v.layout ?: continue; val t = v.text?.toString() ?: continue; if (t.isBlank()) continue
                    if (v.autoSizeTextType != TextView.AUTO_SIZE_TEXT_TYPE_NONE) continue   // сам ужимается
                    val availW = v.width - v.totalPaddingLeft - v.totalPaddingRight; val availH = v.height - v.totalPaddingTop - v.totalPaddingBottom
                    var ell = false; for (i in 0 until l.lineCount) if (l.getEllipsisCount(i) > 0) ell = true
                    if (ell) bad("…", t, wh)
                    else if (l.lineCount == 1 && v.ellipsize == null && android.text.Layout.getDesiredWidth(v.text, v.paint) > availW + 1.5f) bad("срезано справа", t, wh)
                    else if (l.height > availH + 2 && v !is android.widget.EditText) bad("не влезло по высоте", t, wh)
                    if (!inHScroll(v)) { v.getLocationInWindow(loc); if (loc[0] + v.width > w + 1 || loc[0] < -1) bad("за краем экрана", t, wh) } }
            }
            for (pg in listOf("dash", "sound:eq", "sound:comp", "sound:bass", "sound:space", "sound:scene", "presets", "player", "set", "about")) {
                val parts = pg.split(":"); fPage.set(a, parts[0]); if (parts.size > 1) fTab.set(a, parts[1])
                val key = when (pg) { "sound:eq" -> "eq"; "sound:comp" -> "dyn"; "sound:bass" -> "bass"; "sound:space" -> "space"; "sound:scene" -> "scene"; "set" -> "set"; else -> "" }
                for (s in (SUBS[key] ?: listOf(""))) { if (s.isNotEmpty()) sub[key] = s
                    runCatching { show.invoke(a) }.onFailure { bad("ПАДЕНИЕ " + (it.cause ?: it).toString().take(80), pg, "$th $sc") }
                    check(pg + (if (s.isNotEmpty()) "/$s" else "")) }
            }
            fPage.set(a, "dash"); runCatching { show.invoke(a) }
            for (t in listOf("main", "flt", "comp", "lim")) { fCh.set(a, t); runCatching { chanSheet.invoke(a, 0) }; check("окно канала/$t") }
            runCatching { closeSheet.invoke(a, false) }; runCatching { modeSheet.invoke(a) }; check("окно «Режим»"); runCatching { closeSheet.invoke(a, false) }
            runCatching { moreSheet.invoke(a) }; check("окно «Ещё»"); runCatching { closeSheet.invoke(a, false) }
            // наушники: раздел целиком (без движка — серые карточки с кнопкой Shizuku)
            Engine.p.listen = "hp"; fPage.set(a, "sound"); fTab.set(a, "scene"); runCatching { show.invoke(a) }.onFailure { bad("ПАДЕНИЕ " + (it.cause ?: it).toString().take(80), "hp", "$th $sc") }; check("наушники")
            fTab.set(a, "eq"); runCatching { show.invoke(a) }.onFailure { bad("ПАДЕНИЕ " + (it.cause ?: it).toString().take(80), "hp eq", "$th $sc") }; check("наушники/эквалайзер"); Engine.p.listen = "car"
            // поиск AutoEQ (окно с мини-кривыми)
            runCatching { AutoEqDb.load(app); cl.getDeclaredField("aeqQ").apply { isAccessible = true }.set(a, "sennheiser hd 6"); cl.dm("autoEqSheet").apply { isAccessible = true }.invoke(a) }
                .onFailure { bad("ПАДЕНИЕ " + (it.cause ?: it).toString().take(80), "autoeq", "$th $sc") }
            check("AutoEQ"); runCatching { closeSheet.invoke(a, false) }
            // простой режим: свой экран, своё меню и шапка
            runCatching { cl.dm("setSimple", Boolean::class.java).apply { isAccessible = true }.invoke(a, true) }.onFailure { bad("ПАДЕНИЕ " + (it.cause ?: it).toString().take(80), "simple", "$th $sc") }
            check("простой режим")
            Engine.p.setListen("hp"); runCatching { show.invoke(a) }.onFailure { bad("ПАДЕНИЕ " + (it.cause ?: it).toString().take(80), "simple hp", "$th $sc") }; check("простой режим/наушники"); Engine.p.setListen("car")
            runCatching { cl.dm("setSimple", Boolean::class.java).apply { isAccessible = true }.invoke(a, false) }
        }
        File("/tmp/clip").mkdirs()
        val sb = StringBuilder("[$tag/$lang] проверок экрана: $renders, проблем: ${found.size}\n")
        for ((k, ws) in found) sb.append(k).append("  —  ").append(ws.size).append(" раз; напр.: ").append(ws.take(3).joinToString(" | ")).append('\n')
        File("/tmp/clip/${tag}_$lang.txt").writeText(sb.toString()); println(sb.lines().first())
    }
    @Test @Config(sdk = [33], qualifiers = "w1024dp-h600dp-land-mdpi") fun huRu() = run("hu1024", "ru", 1024, 600)
    @Test @Config(sdk = [33], qualifiers = "w1024dp-h600dp-land-mdpi") fun huEn() = run("hu1024", "en", 1024, 600)
    @Test @Config(sdk = [33], qualifiers = "w1024dp-h600dp-land-mdpi") fun huUk() = run("hu1024", "uk", 1024, 600)
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun lowRu() = run("hu683", "ru", 1024, 600)
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun lowEn() = run("hu683", "en", 1024, 600)
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun lowUk() = run("hu683", "uk", 1024, 600)
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun phoneRu() = run("phone", "ru", 800, 1720)
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun phoneEn() = run("phone", "en", 800, 1720)
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun phoneUk() = run("phone", "uk", 800, 1720)
    // ещё размеры: маленький телефон, телефон лёжа, планшет стоя и лёжа
    @Test @Config(sdk = [34], qualifiers = "w360dp-h640dp-port-xhdpi") fun smallRu() = run("small", "ru", 720, 1280)
    @Test @Config(sdk = [34], qualifiers = "w360dp-h640dp-port-xhdpi") fun smallEn() = run("small", "en", 720, 1280)
    @Test @Config(sdk = [34], qualifiers = "w860dp-h400dp-land-xhdpi") fun phoneLandRu() = run("phoneLand", "ru", 1720, 800)
    @Test @Config(sdk = [34], qualifiers = "w860dp-h400dp-land-xhdpi") fun phoneLandEn() = run("phoneLand", "en", 1720, 800)
    @Test @Config(sdk = [33], qualifiers = "w800dp-h1280dp-port-mdpi") fun tabRu() = run("tab", "ru", 800, 1280)
    @Test @Config(sdk = [33], qualifiers = "w1280dp-h800dp-land-mdpi") fun tabLandRu() = run("tabLand", "ru", 1280, 800)
}
