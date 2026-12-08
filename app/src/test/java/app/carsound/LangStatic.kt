package app.carsound

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Все русские строки из исходников прогоняются через перевод: что осталось с кириллицей — в /tmp/lang/static_{en,uk}.txt. */
@RunWith(RobolectricTestRunner::class)
class LangStatic {
    private fun lits(): List<String> {
        val dir = listOf(File("src/main/java/app/carsound"), File("app/src/main/java/app/carsound")).first { it.exists() }
        val re = Regex("\"((?:[^\"\\\\\\n]|\\\\.)*)\"")
        val out = LinkedHashSet<String>()
        for (f in dir.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }) for (line in f.readLines()) {
            val code = line.substringBefore("//").let { if (line.trimStart().startsWith("*") || line.trimStart().startsWith("/*")) "" else it }
            for (m in re.findAll(code)) { val s = m.groupValues[1].replace("\\n", "\n").replace("\\\"", "\"")
                if (!Regex("[А-Яа-яЁёІіЇїЄєҐґ]").containsMatchIn(s)) continue
                // шаблоны: куски между ${…} / $имя — по отдельности
                for (p in s.split(Regex("\\$\\{[^}]*\\}|\\$[A-Za-z_][A-Za-z0-9_.]*"))) if (Regex("[А-Яа-яЁё]{2}").containsMatchIn(p)) out.add(p.trim()) } }
        return out.toList()
    }
    private fun run(lang: String, bad: Regex) {
        val app = org.robolectric.RuntimeEnvironment.getApplication(); L.set(app, lang)
        val left = lits().filter { bad.containsMatchIn(L.t(it)) }.map { it + "   →   " + L.t(it) }
        File("/tmp/lang").mkdirs(); File("/tmp/lang/static_$lang.txt").writeText(left.joinToString("\n")); println("$lang static untranslated: ${left.size}")
    }
    @Test @Config(sdk = [34]) fun en() = run("en", Regex("[А-Яа-яЁёІіЇїЄєҐґ]"))
    @Test @Config(sdk = [34]) fun uk() = run("uk", Regex("[ыэъёЫЭЪЁ]"))
}
