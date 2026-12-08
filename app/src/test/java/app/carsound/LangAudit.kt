package app.carsound

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** Какие строки интерфейса остались без перевода: en — любая кириллица, uk — буквы, которых нет в украинском. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LangAudit {
    private fun all(v: View?, acc: ArrayList<View> = ArrayList()): ArrayList<View> { if (v == null) return acc; acc.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), acc); return acc }
    private val subs = mapOf("dyn" to listOf("Компрессор", "Пресеты", "Тонко", "Лимитер", "Запас магнитолы", "Loudness и бас", "Громкость"), "scene" to listOf("Режим", "Задержки и каналы", "Громкость", "Проверка", "Ещё"),
        "bass" to listOf("Бас", "Мягкость", "Компрессор баса", "Защита"), "eq" to listOf("Кривая", "Тембр", "Пресеты", "Настройки", "Ещё"), "set" to listOf("Вид", "Магнитола", "Подключение", "Движок и журнал"))
    @Suppress("UNCHECKED_CAST") private fun subSel(a: MainActivity) = MainActivity::class.java.getDeclaredField("subSel").apply { isAccessible = true }.get(a) as HashMap<String, String>
    private fun scan(lang: String, bad: Regex): Set<String> {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putString("lang", lang).putBoolean("hints", true).commit(); L.set(app, lang)
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); Ui.hints = true
        val cls = MainActivity::class.java
        val fPage = cls.getDeclaredField("page").apply { isAccessible = true }; val fTab = cls.getDeclaredField("soundTab").apply { isAccessible = true }
        val show = cls.dm("show").apply { isAccessible = true }
        val out = LinkedHashSet<String>(); val seen = LinkedHashSet<String>()
        val states: List<() -> Unit> = listOf(
            { Engine.p.listen = "car"; Engine.p.mode = Mode.STEREO; Engine.p.matrix4 = false; Engine.p.outCh = 2 },
            { Engine.p.matrix4 = true; Engine.p.matrixKind = "soft"; Engine.p.matrixPos = "fixed" },
            { Engine.p.matrixKind = "classic"; Engine.p.matrixDelay = "corner" },
            { Engine.p.matrixKind = "soft"; Engine.p.matrixPos = "cal" },
            { Engine.p.matrixPos = "car"; Engine.p.mode = Mode.SHIZUKU },
            { Engine.p.listen = "car"; Engine.p.matrixPos = "fixed"; Engine.p.mode = Mode.STEREO; Engine.p.huDelay = true; Engine.p.outCh = 2; Engine.p.matrix4 = false; Engine.p.bass.on = true; Engine.p.bass.cOn = true },
            { Engine.p.huDelay = false; Engine.p.bass.eqMode = "cap" },
            { Engine.p.listen = "hp" })
        for (st in states) { st()
            for (pg in listOf("dash", "sound:eq", "sound:comp", "sound:lim", "sound:scene", "sound:bass", "sound:quad", "presets", "player", "set", "compat", "about")) {
                val parts = pg.split(":"); fPage.set(a, parts[0]); if (parts.size > 1) fTab.set(a, parts[1])
                // все подвкладки страницы (Вид / Магнитола / …), а не только первая
                val key = when (pg) { "sound:eq" -> "eq"; "sound:comp", "sound:lim" -> "dyn"; "sound:scene" -> "scene"; "sound:bass" -> "bass"; "set" -> "set"; else -> "" }
                for (sub in (subs[key] ?: listOf(""))) { if (sub.isNotEmpty()) subSel(a)[key] = sub
                    show.invoke(a); ShadowLooper.idleMainLooper()
                    for (v in all(a.window.decorView)) if (v is TextView) { val t = v.text?.toString() ?: continue; if (bad.containsMatchIn(t)) out.add(t); seen.add(t) } }
            } }
        Engine.p.listen = "car"; Engine.p.mode = Mode.STEREO; Engine.p.matrix4 = false; Engine.p.matrixPos = "fixed"; Engine.p.matrixKind = "soft"; Engine.p.matrixDelay = "wire"; Engine.p.bass.on = false; Engine.p.bass.eqMode = "max"; Engine.p.huDelay = false
        File("/tmp/lang_all_$lang.txt").writeText(seen.joinToString("\n"))
        return out
    }
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun en() {
        val s = scan("en", Regex("[А-Яа-яЁёІіЇїЄєҐґ]")); File("/tmp/lang_en.txt").writeText(s.joinToString("\n----\n")); println("en untranslated: ${s.size}")
    }
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun uk() {
        val s = scan("uk", Regex("[ыэъёЫЭЪЁ]")); File("/tmp/lang_uk.txt").writeText(s.joinToString("\n----\n")); println("uk untranslated: ${s.size}")
    }
}
