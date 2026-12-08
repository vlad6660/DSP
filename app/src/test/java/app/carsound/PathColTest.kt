package app.carsound

import android.graphics.Color
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Цвета «кто исполняет» в каждой теме и палитре: три различимых цвета, читаются на карточке. */
@RunWith(RobolectricTestRunner::class)
class PathColTest {
    private fun lum(c: Int): Double { fun ch(v: Int) = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
        return 0.2126 * ch(Color.red(c)) + 0.7152 * ch(Color.green(c)) + 0.0722 * ch(Color.blue(c)) }
    private fun contrast(a: Int, b: Int) = (maxOf(lum(a), lum(b)) + 0.05) / (minOf(lum(a), lum(b)) + 0.05)
    private fun dist(a: Int, b: Int): Double { val dr = Color.red(a) - Color.red(b); val dg = Color.green(a) - Color.green(b); val db = Color.blue(a) - Color.blue(b); return Math.sqrt((dr * dr + dg * dg + db * db).toDouble()) }

    @Test @Config(sdk = [34]) fun allThemesAndPalettes() {
        val rep = StringBuilder(); var bad = 0
        for (t in Theme.all) {
            val pals = if (t.key in setOf("glass", "cockpit", "studio", "garage", "aurora", "carbon")) Skin.pals.map { it.id } else listOf("")
            for (pl in pals) {
                Theme.apply(t.key, pl)
                val cs = listOf(PathCol.engine, PathCol.android, PathCol.chip)
                val minD = listOf(dist(cs[0], cs[1]), dist(cs[0], cs[2]), dist(cs[1], cs[2])).minOrNull()!!
                val minC = cs.minOf { contrast(it, C.card) }
                val line = "${t.key}/${pl.ifEmpty { "-" }}: " + cs.joinToString(" ") { String.format("#%06X", it and 0xFFFFFF) } + "  разница ${minD.toInt()}  контраст ${String.format("%.1f", minC)}"
                rep.appendLine(line)
                if (minD < 60 || minC < 3.0) { bad++; rep.appendLine("   ^ ПЛОХО") }
            }
        }
        java.io.File("/tmp/pathcol.txt").writeText(rep.toString()); println(rep)
        assertEquals("палитры с неразличимыми или нечитаемыми цветами — см. /tmp/pathcol.txt", 0, bad)
    }
}
