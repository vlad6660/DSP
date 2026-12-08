package app.carsound

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Машина и наушники — два отдельных набора звука: переключение туда-обратно возвращает машину ровно такой, какой была. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])
class HpProfileTest {
    private fun carSetup(): Params { val p = Params()
        for (i in p.userN.indices) p.userN[i] = (i % 5) - 2.0
        p.smartLoud = true; p.smartLoudAmt = 1.4; p.comp.on = true; p.comp.thr = -22.0; p.bbOn = true; p.bbDb = 5.0
        p.bass.on = true; p.eqChip = true; p.huDelay = true; p.outCh = 4; p.quadWay = "quad"; p.useDsp = true; p.siteDsp[3] = 2.5
        p.corners[0].ms = 1.7; p.width = 1.3; p.vcOn = true; p.lim.apply("safe")
        return Params().also { it.fromJson(p.toJson()) } }   // как в приложении: настройки всегда загружены из сохранения
    private fun strip(o: org.json.JSONObject) = org.json.JSONObject(o.toString()).apply { remove("profCar"); remove("profHp") }.toString()

    @Test fun roundTripKeepsCarExactly() {
        val p = carSetup(); val before = strip(p.toJson())
        p.setListen("hp")
        assertTrue(p.hp()); assertEquals(2, p.outCh); assertFalse(p.eqChip); assertFalse(p.huDelay); assertFalse(p.useDsp)
        // наушники — с нуля: ровный эквалайзер, без автомобильного компрессора и баса, «Бережно к ушам»
        assertEquals(0.0, p.userN.sumOf { kotlin.math.abs(it) }, 1e-9); assertFalse(p.comp.on); assertFalse(p.bbOn); assertTrue(p.lim.on); assertEquals("hp", p.lim.preset)
        assertEquals(1.7, p.corners[0].ms, 1e-9)   // каналы машины не тронуты
        // правим наушники
        p.userN[5] = 4.0; p.comp.on = true; p.width = 1.6
        p.setListen("car")
        assertFalse(p.hp()); assertEquals(before, strip(p.toJson()))
        // снова наушники — их правки на месте
        p.setListen("hp"); assertEquals(4.0, p.userN[5], 1e-9); assertTrue(p.comp.on); assertEquals(1.6, p.width, 1e-9)
        // и снова машина
        p.setListen("car"); assertEquals(before, strip(p.toJson()))
    }
    @Test fun savedAcrossRestart() {
        val p = carSetup(); p.setListen("hp"); p.userN[2] = 3.0
        val q = Params(); q.fromJson(p.toJson())
        assertTrue(q.hp()); assertEquals(3.0, q.userN[2], 1e-9)
        q.setListen("car"); assertEquals(4, q.outCh); assertTrue(q.eqChip); assertEquals(1.4, q.smartLoudAmt, 1e-9)
        assertEquals(strip(carSetup().apply { }.toJson()).length > 0, true)
    }
    /** Наушники: «Дребезг дверей» / «Резонанс салона» в динамическом EQ не остаются — ни от пресетов, ни от сохранённых настроек. */
    @Test fun noCarDynEqInHp() {
        val car = DynEqPresets.HP_HIDDEN
        for (q in AiPresets.list + AiPresets.hpList) { val p = Params(); p.setListen("hp"); val r = AiPresets.build(p, q.id, null) ?: continue
            assertTrue("${q.id}: ${r.dynEqP}", r.dynEqP.split("+").none { it in car }) }
        for (q in MasterPresets.list) { val p = Params(); p.setListen("hp"); MasterPresets.apply(p, q.id); assertTrue("${q.id}: ${p.dynEqP}", p.dynEqP.split("+").none { it in car }) }
        // сохранённое раньше в наушниках «dq_door+dq_mud» — при загрузке заменяется
        val p = Params(); p.setListen("hp"); p.dynEqP = "dq_door+dq_mud"; val q = Params(); q.fromJson(p.toJson()); assertEquals("dq_bass_safe+dq_mud", q.dynEqP)
        // в машине — как было
        val c = Params(); c.dynEqP = "dq_door"; val c2 = Params(); c2.fromJson(c.toJson()); assertEquals("dq_door", c2.dynEqP)
    }
    @Test fun noOpAndOldSaves() {
        val p = carSetup(); val b = strip(p.toJson()); p.setListen("car"); assertEquals(b, strip(p.toJson()))
        // старое сохранение (без профилей), уже в наушниках: выход в машину ничего не ломает
        val o = Params(); o.fromJson(org.json.JSONObject(carSetup().toJson().toString()).put("lis", "hp").apply { remove("profCar"); remove("profHp") })
        assertTrue(o.hp()); o.setListen("car"); assertFalse(o.hp()); assertEquals(1.4, o.smartLoudAmt, 1e-9)
    }
}
