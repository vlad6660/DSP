package app.carsound

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Предложения по машине: ФВЧ по размеру (с сабом / без), уровни по расстоянию; применяются только кнопкой и не сбрасывают свои уровни. */
@RunWith(RobolectricTestRunner::class)
class SuggestTest {
    private fun car(sub: Boolean): Params { val p = Params(); p.outCh = 2
        p.allSpk.add(Params.Spk("FL", "nch", "c16", -0.7, 0.3, -1.6)); p.allSpk.add(Params.Spk("FR", "nch", "c16", 0.7, 0.3, -1.6))
        p.allSpk.add(Params.Spk("FL", "tw", "tw25", -0.6, 0.8, -1.2)); if (sub) p.allSpk.add(Params.Spk("SB", "sub", "tube30", 0.0, 0.2, 1.2))
        p.spk[0][0] = -0.7; p.spk[0][1] = 0.3; p.spk[0][2] = -1.6; p.spk[1][0] = 0.7; p.spk[1][1] = 0.3; p.spk[1][2] = -1.6
        p.head[0] = -0.37; p.head[1] = 0.65; p.head[2] = -0.3; return p }
    @Test fun filters() {
        val a = Suggest.list(car(true)).first { it.title.startsWith("ФВЧ") }; val p = car(true); a.apply(p)
        assertEquals(70.0, p.corners[0].hp, 1e-9); assertEquals(70.0, p.corners[1].hp, 1e-9)
        val b = Suggest.list(car(false)).first { it.title.startsWith("ФВЧ") }; val q = car(false); b.apply(q); assertEquals(50.0, q.corners[0].hp, 1e-9)
        assertTrue(Suggest.list(p).first { it.title.startsWith("ФВЧ") }.done)
    }
    @Test fun levelsKeepOwnGain() {
        val p = car(true); p.corners[0].db = -3.0; p.corners[1].db = -3.0   // свои уровни ниже на 3 дБ (как у автора)
        val s = Suggest.list(p).first { it.title.startsWith("Уровни") }; println(s.data); s.apply(p)
        assertTrue("ближний (левый) тише", p.corners[0].db < p.corners[1].db); assertEquals(-3.0, p.corners[1].db, 1e-9)
    }
    @Test fun nothingWithoutSite() { assertTrue(Suggest.list(Params()).isEmpty()) }
}
