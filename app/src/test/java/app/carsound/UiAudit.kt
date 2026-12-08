package app.carsound

import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ScrollView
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
 * «Поклацать всё»: на каждом экране обходим все страницы и нажимаем каждую кнопку/чип/переключатель.
 * Ловим: падения, обрезанный текст, вылезание за экран (кроме горизонтальных лент), прыжки страницы после нажатия.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UiAudit {
    private val out = StringBuilder()
    private fun say(s: String) { println(s); out.append(s).append('\n') }

    private fun all(v: View?, acc: ArrayList<View> = ArrayList()): ArrayList<View> { if (v == null) return acc; acc.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), acc); return acc }
    private fun inHs(v: View): Boolean { var p = v.parent; while (p is View) { if (p is HorizontalScrollView) return true; p = p.parent }; return false }
    private fun shown(v: View): Boolean { var x: View? = v; while (x != null) { if (x.visibility != View.VISIBLE) return false; x = x.parent as? View }; return true }
    private fun label(v: View): String = (v as? TextView)?.text?.toString()?.take(40) ?: (all(v).firstNotNullOfOrNull { (it as? TextView)?.text?.toString()?.takeIf { s -> s.isNotBlank() } }?.take(40) ?: v.javaClass.simpleName)

    private fun audit(tag0: String, lang: String = "ru", theme: String = "glass") { val tag = if (theme == "glass") tag0 else "$tag0 · $theme"
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("ui", 0).edit().putString("lang", lang).putBoolean("glassDef", true).putString("theme", theme).commit(); L.set(app, lang)
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val cls = MainActivity::class.java
        val fPage = cls.getDeclaredField("page").apply { isAccessible = true }; val fTab = cls.getDeclaredField("soundTab").apply { isAccessible = true }
        val show = cls.dm("show").apply { isAccessible = true }
        val fCur = cls.getDeclaredField("curPage").apply { isAccessible = true }; val fScroll = cls.getDeclaredField("curScroll").apply { isAccessible = true }
        val root = a.window.decorView
        fun layout() { ShadowLooper.idleMainLooper(); val w = root.width.takeIf { it > 0 } ?: 1024; val h = root.height.takeIf { it > 0 } ?: 600
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
            // как на устройстве: после раскладки — слушатели раскладки и «перед кадром», затем отложенные задачи
            repeat(3) { root.viewTreeObserver.dispatchOnGlobalLayout(); root.viewTreeObserver.dispatchOnPreDraw(); ShadowLooper.idleMainLooper(150, java.util.concurrent.TimeUnit.MILLISECONDS)
                root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h) } }
        val sw = a.resources.displayMetrics.widthPixels
        var crashes = 0; var clicks = 0; var jumps = 0; val clipped = LinkedHashSet<String>(); val over = LinkedHashSet<String>(); val small = LinkedHashSet<String>(); val cut = LinkedHashSet<String>()
        // каждая страница, каждая подвкладка и окно канала со всеми вкладками (запись: страница:вкладка[:hp][|ключ=подвкладка][|sheet=вкладка окна])
        @Suppress("UNCHECKED_CAST") val sub = cls.getDeclaredField("subSel").apply { isAccessible = true }.get(a) as HashMap<String, String>
        val fSheet = cls.getDeclaredField("sheet").apply { isAccessible = true }; val fChTab = cls.getDeclaredField("chTab").apply { isAccessible = true }
        val chanSheet = cls.dm("chanSheet", Int::class.java).apply { isAccessible = true }; val closeSheet = cls.dm("closeSheet", Boolean::class.java).apply { isAccessible = true }
        val pages = listOf("dash") + listOf("Кривая", "Тембр", "Пресеты", "Настройки", "Ещё").map { "sound:eq|eq=$it" } + listOf("Компрессор", "Пресеты", "Тонко", "Лимитер", "Запас магнитолы", "Громкость").map { "sound:comp|dyn=$it" } +
            listOf("Режим", "Задержки и каналы", "Громкость", "Проверка", "Ещё").map { "sound:scene|scene=$it" } + listOf("sound:scene:hp", "sound:quad", "player") + listOf("Вид", "4 канала", "Подключение", "Движок и журнал").map { "set|set=$it" } +
            listOf("about", "compat") + listOf("main", "eq", "flt", "comp", "lim").map { "dash|sheet=$it" }
        for (pg in pages) {
            val opt = pg.substringAfter('|', ""); val parts = pg.substringBefore('|').split(":")
            val subKey = opt.substringBefore('=', "").takeIf { it.isNotEmpty() && it != "sheet" }; val subVal = if (subKey != null) L.t(opt.substringAfter('=')) else null; val sheetTab = if (opt.startsWith("sheet=")) opt.substringAfter('=') else null
            fun open() { runCatching { closeSheet.invoke(a, false) }; Engine.p.listen = if (parts.size > 2) "hp" else "car"; fPage.set(a, parts[0]); if (parts.size > 1) fTab.set(a, parts[1]); if (subKey != null) sub[subKey] = subVal!!
                show.invoke(a); layout(); if (sheetTab != null) { fChTab.set(a, sheetTab); chanSheet.invoke(a, 0); layout() } }
            fun top(): View = (fSheet.get(a) as? View) ?: (fCur.get(a) as View)
            open()
            fun checkLayout() {
                val loc = IntArray(2)
                for (v in all(top())) {
                    if (!shown(v) || v.width <= 0) continue
                    if (v is TextView && v.text.isNotBlank()) {
                        val lay = v.layout
                        val ell = lay != null && (0 until lay.lineCount).any { lay.getEllipsisCount(it) > 0 }
                        val wide = v.maxLines == 1 && v.paint.measureText(v.text.toString()) > v.width - v.totalPaddingLeft - v.totalPaddingRight + 2 && v.textSize > 0 && !(v.ellipsize != null)
                        if (ell || (wide && v.width < sw)) clipped.add("$pg: «${v.text.toString().take(50)}»")
                    }
                    // слово разорвано посреди (узкое поле: «Зад/ерж/ка») или значок-стрелка уехал на свою строку
                    if (v is TextView && v.text.isNotBlank() && v.layout != null && v.layout.lineCount > 1) { val t = v.text; val lay = v.layout
                        for (ln in 0 until lay.lineCount - 1) { val e = lay.getLineEnd(ln); if (e in 1 until t.length && t[e - 1].isLetter() && t[e].isLetter()) { cut.add("$pg: слово разорвано «${t.toString().take(40)}» (ширина ${v.width}, строк ${lay.lineCount}, x=${IntArray(2).also { v.getLocationInWindow(it) }[0]}, родитель ${(v.parent as? View)?.width})"); break } }
                        val last = t.substring(lay.getLineStart(lay.lineCount - 1)).trim(); if (last.length in 1..2 && !last[0].isLetterOrDigit()) cut.add("$pg: значок на отдельной строке «${t.toString().take(40)}»") }
                    // по высоте: текст выше своего поля (строки срезаны) или вид срезан рамкой родителя (не прокруткой)
                    if (v is TextView && v.text.isNotBlank() && v.layout != null && v.height > 0) {
                        val need = v.layout.height + v.totalPaddingTop + v.totalPaddingBottom
                        if (need > v.height + 3) cut.add("$pg: текст выше поля «${v.text.toString().take(40)}» (нужно $need, есть ${v.height}, ширина ${v.width}, строк ${v.layout.lineCount}, в ${(v.parent as? View)?.javaClass?.simpleName}/${((v.parent as? View)?.parent as? View)?.javaClass?.simpleName} ${((v.parent as? View)?.parent as? View)?.width})")
                    }
                    if ((v is TextView && v.text.isNotBlank()) || v is android.widget.SeekBar || (v !is ViewGroup && v.hasOnClickListeners())) {
                        v.getLocationInWindow(loc); val top0 = loc[1]; val bot0 = loc[1] + v.height; var vt = top0; var vb = bot0; var pr = v.parent; val pl = IntArray(2); var scrolls = false
                        while (pr is View) { if (pr is ScrollView || pr is android.widget.AbsListView) { scrolls = true; break }; pr.getLocationInWindow(pl); vt = maxOf(vt, pl[1]); vb = minOf(vb, pl[1] + pr.height); pr = pr.parent }
                        if (!scrolls && v.height > 0 && (vb - vt) < v.height - 3) cut.add("$pg: срезано рамкой ${label(v)} (видно ${maxOf(0, vb - vt)} из ${v.height})")
                    }
                    v.getLocationInWindow(loc)
                    if (!inHs(v) && v.width > 4 && loc[0] + v.width > sw + 2 && v !is ScrollView) over.add("$pg: ${label(v)} (${loc[0] + v.width - sw}px)")
                    if (v.hasOnClickListeners() && v.height in 1 until (32 * a.resources.displayMetrics.density).toInt()) small.add("$pg: ${label(v)} (${(v.height / a.resources.displayMetrics.density).toInt()} dp)")
                }
            }
            checkLayout()
            var i = 0; var guard = 0
            while (guard++ < 400) {
                val clickables = all(top()).filter { it.hasOnClickListeners() && shown(it) && it.isEnabled }
                if (i >= clickables.size) break
                val v = clickables[i]; val name = label(v); i++
                if (name.contains("Наушники") || name.contains("Автомобиль") || name.contains("Headphones") || name.contains("Навушники") || name.contains("Car") && name.contains("🚗") || name.contains("Сброс всего") || name.contains("Проверить сейчас") || name.contains("Instagram") || pg == "set|set=4 канала") continue   // «4 канала» прокликиваются на sound:quad (теперь та же страница) — второй раз гонять звук незачем
                val sc = fScroll.get(a) as? ScrollView
                sc?.scrollTo(0, (sc.getChildAt(0)?.height ?: 0) / 3); layout(); val y0 = sc?.scrollY ?: 0
                try { v.performClick(); clicks++; layout(); checkLayout() } catch (e: Throwable) { crashes++; say("  ✘ ПАДЕНИЕ $pg «$name»: ${e.javaClass.simpleName}: ${e.message?.take(120)}") }
                // ушли на другую страницу (кнопка-переход) — возвращаемся
                if (fPage.get(a) != parts[0] || (parts.size > 1 && fTab.get(a) != parts[1]) || (subKey != null && sub[subKey] != subVal) || (sheetTab != null && (fSheet.get(a) == null || fChTab.get(a) != sheetTab)) || (sheetTab == null && fSheet.get(a) != null)) { open(); continue }
                val sc2 = fScroll.get(a) as? ScrollView
                if (sc2 != null && y0 > 0 && kotlin.math.abs(sc2.scrollY - y0) > 3 && (sc2.getChildAt(0)?.height ?: 0) > sc2.height + y0) { jumps++; say("  ⚠ прыжок $pg «$name»: $y0 → ${sc2.scrollY}") }
                runCatching { (a.window.decorView.rootView) }
            }
            checkLayout()
        }
        say("[$tag/$lang] нажатий $clicks, падений $crashes, прыжков $jumps, обрезанного текста ${clipped.size}, вылезает за экран ${over.size}, срезано по высоте ${cut.size}, мелких кнопок ${small.size}")
        cut.take(40).forEach { say("   по высоте: $it") }
        clipped.take(25).forEach { say("   обрезано: $it") }; over.take(25).forEach { say("   за экраном: $it") }; small.take(15).forEach { say("   мелкая: $it") }
        File("/tmp/ui_audit.txt").appendText(out.toString()); out.clear()
        app.getSharedPreferences("ui", 0).edit().putString("lang", "ru").putString("theme", "glass").commit()
    }

    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun hu7() = audit("магнитола 1024×600 @240")
    @Test @Config(sdk = [29], qualifiers = "w1024dp-h600dp-land-mdpi") fun hu7m() = audit("магнитола 1024×600 @160")
    @Test @Config(sdk = [29], qualifiers = "w800dp-h480dp-land-mdpi") fun hu800() = audit("магнитола 800×480")
    @Test @Config(sdk = [31], qualifiers = "w853dp-h480dp-land-hdpi") fun hu1280() = audit("магнитола 1280×720")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun phone() = audit("телефон")
    @Test @Config(sdk = [34], qualifiers = "w860dp-h400dp-land-xhdpi") fun phoneLand() = audit("телефон лёжа")
    @Test @Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-mdpi") fun tablet() = audit("планшет")
    // телефон боком, как у автора (≈2700×1220 @440): все темы
    @Test @Config(sdk = [34], qualifiers = "w940dp-h420dp-land-xhdpi") fun plGlass() = audit("телефон боком 940×420")
    @Test @Config(sdk = [34], qualifiers = "w940dp-h420dp-land-xhdpi") fun plAurora() = audit("телефон боком 940×420", "ru", "aurora")
    @Test @Config(sdk = [34], qualifiers = "w940dp-h420dp-land-xhdpi") fun plCarbon() = audit("телефон боком 940×420", "ru", "carbon")
    @Test @Config(sdk = [34], qualifiers = "w940dp-h420dp-land-xhdpi") fun plCockpit() = audit("телефон боком 940×420", "ru", "cockpit")
    @Test @Config(sdk = [34], qualifiers = "w940dp-h420dp-land-xhdpi") fun plStudio() = audit("телефон боком 940×420", "ru", "studio")
    @Test @Config(sdk = [34], qualifiers = "w940dp-h420dp-land-xhdpi") fun plGarage() = audit("телефон боком 940×420", "ru", "garage")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun phoneStudio() = audit("телефон", "ru", "studio")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun phoneGarage() = audit("телефон", "ru", "garage")
    // крупный системный шрифт (×1,3) — текст не должен срезаться, страница просто листается
    @Test @Config(sdk = [34], qualifiers = "w940dp-h420dp-land-xhdpi") fun plBigFont() { org.robolectric.RuntimeEnvironment.setFontScale(1.3f); audit("телефон боком 940×420, шрифт ×1,3") }
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun phoneBigFont() { org.robolectric.RuntimeEnvironment.setFontScale(1.3f); audit("телефон, шрифт ×1,3") }
    @Test @Config(sdk = [34], qualifiers = "w800dp-h360dp-land-xhdpi") fun plStudioBig() { org.robolectric.RuntimeEnvironment.setFontScale(1.3f); audit("телефон боком 800×360, крупный шрифт", "ru", "studio") }
    @Test @Config(sdk = [34], qualifiers = "w800dp-h360dp-land-xhdpi") fun plSmall() = audit("телефон боком 800×360")
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun hu7en() = audit("магнитола 1024×600 @240", "en")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun ph_halloween() = audit("телефон", "ru", "halloween")
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun hu_halloween() = audit("магнитола 1024×600 @240", "ru", "halloween")
    @Test @Config(sdk = [34], qualifiers = "w940dp-h420dp-land-xhdpi") fun pl_halloween() = audit("телефон боком 940×420", "ru", "halloween")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun ph_newyear() = audit("телефон", "ru", "newyear")
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun hu_newyear() = audit("магнитола 1024×600 @240", "ru", "newyear")
    @Test @Config(sdk = [34], qualifiers = "w940dp-h420dp-land-xhdpi") fun pl_newyear() = audit("телефон боком 940×420", "ru", "newyear")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun ph_forest() = audit("телефон", "ru", "forest")
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun hu_forest() = audit("магнитола 1024×600 @240", "ru", "forest")
    @Test @Config(sdk = [34], qualifiers = "w940dp-h420dp-land-xhdpi") fun pl_forest() = audit("телефон боком 940×420", "ru", "forest")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun ph_ocean() = audit("телефон", "ru", "ocean")
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun hu_ocean() = audit("магнитола 1024×600 @240", "ru", "ocean")
    @Test @Config(sdk = [34], qualifiers = "w940dp-h420dp-land-xhdpi") fun pl_ocean() = audit("телефон боком 940×420", "ru", "ocean")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun ph_neon() = audit("телефон", "ru", "neon")
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun hu_neon() = audit("магнитола 1024×600 @240", "ru", "neon")
    @Test @Config(sdk = [34], qualifiers = "w940dp-h420dp-land-xhdpi") fun pl_neon() = audit("телефон боком 940×420", "ru", "neon")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun ph_amoled() = audit("телефон", "ru", "amoled")
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun hu_amoled() = audit("магнитола 1024×600 @240", "ru", "amoled")
    @Test @Config(sdk = [34], qualifiers = "w940dp-h420dp-land-xhdpi") fun pl_amoled() = audit("телефон боком 940×420", "ru", "amoled")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun ph_dark() = audit("телефон", "ru", "dark")
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun hu_dark() = audit("магнитола 1024×600 @240", "ru", "dark")
    @Test @Config(sdk = [34], qualifiers = "w940dp-h420dp-land-xhdpi") fun pl_dark() = audit("телефон боком 940×420", "ru", "dark")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun phoneUk() = audit("телефон", "uk")
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun hu7Aurora() = audit("магнитола 1024×600 @240", "ru", "aurora")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun phoneAurora() = audit("телефон", "ru", "aurora")
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun hu7Carbon() = audit("магнитола 1024×600 @240", "ru", "carbon")
    @Test @Config(sdk = [29], qualifiers = "w800dp-h480dp-land-mdpi") fun hu800Carbon() = audit("магнитола 800×480", "ru", "carbon")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun phoneCarbon() = audit("телефон", "ru", "carbon")
    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-port-xhdpi") fun phoneCockpit() = audit("телефон", "ru", "cockpit")
    @Test @Config(sdk = [29], qualifiers = "w683dp-h400dp-land-hdpi") fun hu7Studio() = audit("магнитола 1024×600 @240", "ru", "studio")
}
