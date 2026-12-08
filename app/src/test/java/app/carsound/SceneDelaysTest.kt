package app.carsound

import org.junit.Assert.assertEquals
import org.junit.Test

/** Главный экран «Сцены»: цифры задержек — как на сайте и в окне канала, в любом выходе (2 канала, матрица «на провод Л/П»,
 *  4 канала, чип). Раньше в 2 каналах и в матрице там был «итог на проводе»: сайт ПЛ 3,28 · ПП 2,00 · ЗЛ 2,24 · ЗП 0 → 1,27 · 0 · 1,27 · 0. */
class SceneDelaysTest {
    @Test fun siteNumbersEverywhere() {
        val site = doubleArrayOf(3.28, 2.0, 2.24, 0.0)
        for (cfg in listOf("2ch", "m4wire", "m4corner", "4ch")) {
            val p = Params(); p.outCh = if (cfg == "4ch") 4 else 2; p.matrix4 = cfg.startsWith("m4"); p.matrixDelay = if (cfg == "m4corner") "corner" else "wire"
            p.sideRef = "front"; for (i in 0..3) p.corners[i].ms = site[i]
            val d = p.shownDelays()
            for (i in 0..3) assertEquals("$cfg канал $i", site[i], d[i], 1e-9)
        }
    }
    @Test fun fromEarliestOfFour() {
        val p = Params(); for ((i, v) in listOf(5.0, 4.0, 3.5, 2.0).withIndex()) p.corners[i].ms = v
        val d = p.shownDelays()
        assertEquals(0.0, d[3], 1e-9); assertEquals(3.0, d[0], 1e-9); assertEquals(1.5, d[2], 1e-9)
    }
    /** Перемещение слушателя: у тыла — свои цифры в любом выходе (раньше в 2 каналах, матрице «на провод Л/П» и «DSP магнитолы»
     *  без задержек чипом тыл ставился в 0), и они те же, что при 4 каналах. Перед: разница Л−П та же, что раньше (звук не меняется). */
    @Test fun headMovesRear() {
        for ((hx, hz) in listOf(-0.37 to 1.18, 0.0 to 1.4, 0.3 to 0.9, -0.2 to 2.0)) {
            val q4 = Params(); q4.outCh = 4; q4.head[0] = hx; q4.head[2] = hz; q4.headDelays()
            for (cfg in listOf("2ch", "m4wire", "dsp")) {
                val p = Params(); p.outCh = 2; p.matrix4 = cfg == "m4wire"; p.matrixDelay = "wire"; p.huDelay = cfg == "dsp"
                p.head[0] = hx; p.head[2] = hz; p.headDelays()
                assertEquals(false, p.rearDelays())
                for (i in 0..3) assertEquals("$cfg ($hx,$hz) канал $i", q4.corners[i].ms, p.corners[i].ms, 1e-9)
                // раньше: перед от дальнего из передних; разница передних — в пределах округления 0,01 мс
                val c = p.sound(); val farF = maxOf(p.dist(0), p.dist(1))
                val old = DoubleArray(2) { Math.round((farF - p.dist(it)) / c * 1000.0 * 100) / 100.0 }
                assertEquals("$cfg разница Л−П", old[0] - old[1], p.corners[0].ms - p.corners[1].ms, 0.0101)
                val sh = p.shownDelays(); assertEquals(0.0, sh.min(), 1e-9)
                assert(sh[2] > 0.0 || sh[3] > 0.0 || p.corners[2].ms == p.corners[3].ms) { "$cfg тыл без цифр" }
            }
        }
    }
}
