package app.carsound

import org.junit.Assert.assertEquals
import org.junit.Test

/** Выбор «кто делает EQ» человека не теряется: режим «DSP магнитолы» и «Прямое управление» раньше всегда ставили EQ чипом. */
class EqPickTest {
    @Test fun autoKeepsPick() {
        val p = Params()
        p.eqPick = "lin"; p.eqChip = false; p.eqLin = true; p.chipEqAuto(); assertEquals(false, p.eqChip); assertEquals(true, p.eqLin)
        p.eqPick = "eng"; p.eqLin = true; p.chipEqAuto(); assertEquals(false, p.eqChip); assertEquals(false, p.eqLin)
        p.eqPick = ""; p.chipEqAuto(); assertEquals(true, p.eqChip)
        p.eqPick = "chip"; p.eqChip = false; p.chipEqAuto(); assertEquals(true, p.eqChip)
    }
    @Test fun directOnlyLinWhenPossible() {
        val p = Params(); p.direct = true
        p.eqPick = "eng"; p.eqChip = false; p.chipEqDirect(); assertEquals("движку в «Прямом» обычного EQ нет — чип", true, p.eqChip)
    }
    @Test fun fxPick() {
        val p = Params(); p.fxPick = "eng"; p.chipFx = false; p.chipFxAuto(); assertEquals(false, p.chipFx)
        p.fxPick = ""; p.chipFxAuto(); assertEquals(true, p.chipFx)
        p.direct = true; p.fxPick = "eng"; p.chipFx = true; p.chipFxDirect(); assertEquals("без Shizuku/ADB в «Прямом» движку негде — чип", true, p.chipFx)
        val q = Params(); p.fxPick = "eng"; q.fromJson(p.toJson()); assertEquals("eng", q.fxPick)
    }
    @Test fun pickSurvivesJson() {
        val p = Params(); p.eqPick = "lin"; val q = Params(); q.fromJson(p.toJson()); assertEquals("lin", q.eqPick)
    }
}
