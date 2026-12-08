package app.carsound

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Перевод готовых (собранных во время работы) строк: /tmp/probe.txt → /tmp/probe_out.txt; «!» — остался русский. */
@RunWith(RobolectricTestRunner::class)
class LangProbe {
    @Test @Config(sdk = [34]) fun probe() {
        val app = org.robolectric.RuntimeEnvironment.getApplication(); val src = File("/tmp/probe.txt").readLines().filter { it.isNotBlank() }; val sb = StringBuilder()
        for ((lang, bad) in listOf("en" to Regex("[А-Яа-яЁёІіЇїЄєҐґ]"), "uk" to Regex("[ыэъёЫЭЪЁ]"))) { L.set(app, lang)
            for (s in src) { val t = L.t(s.replace("\\n", "\n")); sb.append(if (bad.containsMatchIn(t)) "! " else "  ").append(lang).append(": ").append(t.replace("\n", "\\n")).append('\n') } }
        File("/tmp/probe_out.txt").writeText(sb.toString())
    }
}
