package app.carsound

import android.os.Binder
import android.os.Bundle
import android.os.Parcel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Разбор посылки — точно как в android.car.server.ICarService.Stub (из прошивки магнитолы): хранилище + set_gain_vol. */
@RunWith(RobolectricTestRunner::class)
class Ak7604Test {
    class FakeCar : Binder() {
        val store = HashMap<String, Bundle>(); val log = ArrayList<String>(); val eq = HashMap<Int, Pair<Int, Int>>(); var bb = "" ; var loud: Boolean? = null; var eqReset = 0; val bbH = ArrayList<String>()
        init { for (k in Ak7604.GAIN_KEYS) store[k] = Bundle().apply { putInt("delay", 120); putInt("delay_unit", 0); putInt("invert", 0); putInt("gain", -2) } }
        override fun onTransact(code: Int, p: Parcel, r: Parcel?, flags: Int): Boolean {
            p.enforceInterface("android.car.server.ICarService")
            val key = p.readString()!!; p.readInt(); p.readInt(); p.readString()
            val b = if (p.readInt() != 0) Bundle.CREATOR.createFromParcel(p) else null; p.readInt()
            val (res, out) = call(code, key, b)
            if (code == 5) { r!!.writeNoException(); r.writeInt(res); if (out != null) { r.writeInt(1); out.writeToParcel(r, 1) } else r.writeInt(0) }
            return true
        }
        /** Та же служба без Parcel (для запуска без Android: [Ak7604.testCall]). */
        fun call(code: Int, key: String, b: Bundle?): Pair<Int, Bundle?> {
            log.add("$code $key"); var res = 0
            when (code) {
                5 -> { if (key == "request.dm.get_value" && b != null) { store[b.getString("key")]?.let { b.putBundle("value", it); res = 1 } } }
                6 -> if (key == "request.dsp.set_xover" && b != null) { store[Ak7604.XOVER_KEYS[b.getInt("position")]] = Bundle().apply { putInt("slope", b.getInt("slope")); putInt("hz", b.getInt("hz")) } }
                else if (key == "request.dsp.set_bass_boost" && b != null) { bb = "${b.getInt("bass_range")}/${b.getInt("gain")}"; bbH.add(bb); store["data.set.dsp.bass_boost_front"] = Bundle().apply { putInt("bass_range", b.getInt("bass_range")); putInt("gain", b.getInt("gain")) } }
                else if (key == "request.dsp.set_loudness_on" && b != null) { loud = b.getBoolean("arg_boolean") }
                else if (key == "request.dsp.set_eq_band_item" && b != null) { eq[b.getInt("band_index")] = b.getInt("hz") to b.getInt("gain") }
                else if (key == "request.dsp.reset_eq_user_mode") { eq.clear(); eqReset++ }
                else if (key == "request.dsp.set_gain_vol" && b != null) {
                    val pos = b.getInt("position"); store[Ak7604.GAIN_KEYS[pos]] = Bundle().apply { for (k in listOf("delay", "delay_unit", "invert", "gain")) putInt(k, b.getInt(k)) } }
            }
            return res to b
        }
    }
    @Test @Config(sdk = [33]) fun pushAndRestore() {
        val f = FakeCar(); Ak7604.testBinder = f; Ak7604.testCall = { c, k, b -> f.call(c, k, b) }; Ak7604.presentC = true
        val app = org.robolectric.RuntimeEnvironment.getApplication(); Engine.app = app
        app.getSharedPreferences("learn", 0).edit().clear().putBoolean("ak7604ok", true).commit()
        try {
            val p = Params(); p.huDelay = true
            p.corners[0].ms = 1.5; p.corners[1].ms = 0.0; p.corners[2].ms = 3.0; p.corners[3].ms = 2.0
            p.corners[0].db = 2.0; p.corners[1].db = -3.0; p.corners[3].inv = true
            p.corners[0].hp = 80.0; p.corners[0].hpSl = 24; p.corners[1].hp = 80.0; p.corners[1].hpSl = 24
            assertTrue(DspLearn.chipKinds(app).containsAll(listOf("lvl", "inv", "hp", "lp")))
            DspLearn.pushAll(app, p); Thread.sleep(600)
            val ms = p.finalMs4()
            for (i in 0..3) assertEquals("delay $i", Math.round(ms[i] * 100).toInt(), Ak7604.readCh(i)!!.delay)
            assertEquals(0, Ak7604.readCh(0)!!.gain); assertEquals(-5, Ak7604.readCh(1)!!.gain); assertEquals(1, Ak7604.readCh(3)!!.invert)
            assertEquals(24, f.store["data.set.dsp.xover_front_hpf"]!!.getInt("slope")); assertEquals(80, f.store["data.set.dsp.xover_front_hpf"]!!.getInt("hz"))
            assertEquals(0, f.store["data.set.dsp.xover_rear_hpf"]!!.getInt("slope"))
            println("PUSH ${Ak7604.lastPush}")
            DspLearn.restoreAll(app, true); Thread.sleep(600)
            for (i in 0..3) { val c = Ak7604.readCh(i)!!; assertEquals(120, c.delay); assertEquals(-2, c.gain); assertEquals(0, c.invert) }
        } finally { Ak7604.testCall = null; Ak7604.testBinder = null; Ak7604.presentC = null }
    }
    /** Эквалайзер, бас-буст и Loudness — в чип; выключил — у чипа всё как было. */
    @Test @Config(sdk = [33]) fun chipEqAndFx() {
        val f = FakeCar(); Ak7604.testBinder = f; Ak7604.testCall = { c, k, b -> f.call(c, k, b) }; Ak7604.presentC = true
        f.store["data.set.dsp.bass_boost_front"] = Bundle().apply { putInt("bass_range", 86); putInt("gain", 3) }
        val app = org.robolectric.RuntimeEnvironment.getApplication(); Engine.app = app
        app.getSharedPreferences("learn", 0).edit().clear().putBoolean("ak7604ok", true).commit()
        try {
            assertTrue(Ak7604.active(app))
            val p = Params(); p.huDelay = true; p.eqChip = true; p.chipFx = true
            p.bbOn = true; p.bbHz = 60.0; p.bbDb = 6.0; p.smartLoud = true
            for (i in 0 until p.userN.size) p.userN[i] = 0.0
            val i125 = ISO31.indexOfFirst { Math.abs(it - 125.0) < 1 }
            // кривая: +5 дБ на 125 Гц (через userAt)
            p.nBands = 31; p.userN[i125] = 5.0
            assertTrue(p.eqChipNow() && p.chipFxNow()); assertEquals(0.0, p.bbNowDb(-20.0), 1e-9); assertEquals(0.0, p.loudBassDb(-20.0), 1e-9)
            // без «Запаса под EQ чипа»: чип стоит после лимитера — сам не поднимает ничего (перегруз внутри чипа = треск);
            // подъёмы (+5 на 125 Гц и бас-буст 60 Гц +6) делает приложение до лимитера, блок бас-буста чипа выключен
            p.chipHead = false; DspLearn.pushAll(app, p); Thread.sleep(700)
            assertEquals("0/0", f.bb); assertEquals(true, f.loud)
            assertEquals(16, f.eq.size); println("EQ в чипе без запаса: ${f.eq.toSortedMap()}")
            assertTrue("чип без запаса не поднимает: ${f.eq.values}", f.eq.values.all { it.second <= 0 })
            val r125 = p.eqRest()[i125]; val r63 = p.eqRest()[ISO31.indexOfFirst { Math.abs(it - 63.0) < 1 }]
            assertTrue("подъём 125 Гц — в приложении: $r125", r125 > 4.5); assertTrue("бас-буст — в приложении: $r63", r63 > 4.0)
            // с запасом: чип делает всё сам, приложение оставляет под него запас
            p.chipHead = true; DspLearn.pushAll(app, p); Thread.sleep(700)
            assertEquals("54/6", f.bb); assertTrue(p.chipHeadDb() <= -5.0)
            val b125 = f.eq.values.first { it.first == 125 }; println("EQ в чипе с запасом: ${f.eq.toSortedMap()}")
            assertTrue("125 Гц ≈ +5: ${b125.second}", b125.second in 4..5)
            // сверка после сна: в чипе то, что послали, — расхождений нет; магнитола вернула свой бас-буст — заметить и дослать
            f.store["data.set.dsp.bass_boost_front"] = Bundle().apply { putInt("bass_range", 54); putInt("gain", 6) }
            assertEquals(0, Ak7604.verify())
            f.store["data.set.dsp.bass_boost_front"] = Bundle().apply { putInt("bass_range", 86); putInt("gain", 3) }; f.bb = ""
            assertTrue(Ak7604.verify() >= 1); DspLearn.pushAll(app, p); Thread.sleep(700); assertEquals("54/6", f.bb)
            // «DSP магнитолы», петля играет: бас-буст, Loudness и EQ — движком; в чипе ровно (сборка 184: раньше возвращались заводские —
            // второй слой поверх движка, Loudness чипа после лимитера приложения)
            p.chipFx = false; p.eqChip = false; ShizukuBridge.looping = true
            try { DspLearn.pushAll(app, p); Thread.sleep(700) } finally { ShizukuBridge.looping = false }
            assertEquals("0/0", f.bb); assertEquals(false, f.loud); assertTrue("EQ чипа ровно: ${f.eq.values}", f.eq.values.all { it.second == 0 })
            // петли нет (движок не играет) — у чипа родное, как в прошлых версиях
            DspLearn.pushAll(app, p); Thread.sleep(700)
            assertEquals("86/3", f.bb); assertEquals(1, f.eqReset)
        } finally { Ak7604.testCall = null; Ak7604.testBinder = null; Ak7604.presentC = null; Ak7604.on = false }
    }
    /** Режим движка: родной DSP чипа «ровно» (EQ 0, бас-буст и Loudness выкл, задержки и фаза 0; уровни и фильтры — родные);
     *  обработку выключили / «ровно» выключили — родное назад; «DSP магнитолы» снова — значения приложения. */
    @Test @Config(sdk = [33]) fun flatWhileEngine() {
        val f = FakeCar(); Ak7604.testBinder = f; Ak7604.testCall = { c, k, b -> f.call(c, k, b) }; Ak7604.presentC = true
        f.store["data.set.dsp.bass_boost_front"] = Bundle().apply { putInt("bass_range", 86); putInt("gain", 3) }
        f.store["data.set.dsp.xover_front_hpf"] = Bundle().apply { putInt("slope", 24); putInt("hz", 80) }
        f.store[Ak7604.GAIN_KEYS[3]] = Bundle().apply { putInt("delay", 250); putInt("delay_unit", 0); putInt("invert", 1); putInt("gain", -4) }
        val app = org.robolectric.RuntimeEnvironment.getApplication(); Engine.app = app
        app.getSharedPreferences("learn", 0).edit().clear().putBoolean("ak7604ok", true).commit(); app.getSharedPreferences("hu_learn", 0).edit().clear().commit()
        Ak7604.resend()
        try {
            assertTrue(Ak7604.active(app)); assertTrue(DspLearn.flatWanted(app))
            val p = Params(); p.enabled = true; p.huDelay = false
            DspLearn.pushFlat(app, p); Thread.sleep(2600)
            for (i in 0..3) { val c = Ak7604.readCh(i)!!; assertEquals("задержка $i", 0, c.delay); assertEquals("фаза $i", 0, c.invert) }
            assertEquals(0, Ak7604.readCh(0)!!.gain); assertEquals(0, Ak7604.readCh(3)!!.gain)   // уровни 0 — без перепада громкости
            assertEquals("0/0", f.bb); assertEquals(false, f.loud); assertEquals(16, f.eq.size); assertTrue(f.eq.values.all { it.second == 0 })
            assertEquals(24, f.store["data.set.dsp.xover_front_hpf"]!!.getInt("slope")); assertEquals(80, f.store["data.set.dsp.xover_front_hpf"]!!.getInt("hz"))   // фильтры не трогаем
            assertTrue(Ak7604.isFlat(app))
            // повтор — ни одной записи
            val w0 = f.log.count { it.startsWith("6 ") }; DspLearn.pushFlat(app, p); Thread.sleep(300); assertEquals(w0, f.log.count { it.startsWith("6 ") })
            // обработку выключили — родное назад
            p.enabled = false; DspLearn.pushFlat(app, p); Thread.sleep(800)
            assertEquals(120, Ak7604.readCh(0)!!.delay); assertEquals(250, Ak7604.readCh(3)!!.delay); assertEquals(1, Ak7604.readCh(3)!!.invert)
            assertEquals("86/3", f.bb); assertTrue(f.eqReset >= 1); assertTrue(!Ak7604.isFlat(app))
            // снова движок — ровно; приложение закрыли (возврат без кнопки) — родное назад
            p.enabled = true; DspLearn.pushFlat(app, p); Thread.sleep(2600); assertEquals(0, Ak7604.readCh(3)!!.delay)
            DspLearn.restoreAll(app, false); Thread.sleep(800); assertEquals(250, Ak7604.readCh(3)!!.delay); assertTrue(!Ak7604.isFlat(app))
            // «ровно» выключено — родное не трогается
            DspLearn.setFlat(app, false); DspLearn.pushFlat(app, p); Thread.sleep(800); assertEquals(250, Ak7604.readCh(3)!!.delay); DspLearn.setFlat(app, true)
            // «DSP магнитолы»: значения приложения, чип больше не «ровно»
            DspLearn.pushFlat(app, p); Thread.sleep(2600); p.huDelay = true; p.corners[0].ms = 1.0; DspLearn.pushAll(app, p); Thread.sleep(800)
            assertTrue(!Ak7604.isFlat(app)); assertEquals(Math.round(p.finalMs4()[0] * 100).toInt(), Ak7604.readCh(0)!!.delay)
            // из «DSP магнитолы» в движок — прямо в «ровно»: родное (задержка 250, бас-буст 86/3, сброс EQ) в промежутке не звучит
            p.chipFx = true; p.bbOn = true; p.bbDb = 6.0; p.chipHead = true; p.eqChip = true; p.userN[ISO31.indexOfFirst { Math.abs(it - 125.0) < 1 }] = 4.0; DspLearn.pushAll(app, p); Thread.sleep(800)
            p.corners[0].hp = 100.0; p.corners[0].hpSl = 12; DspLearn.pushAll(app, p); Thread.sleep(800); assertEquals(100, f.store["data.set.dsp.xover_front_hpf"]!!.getInt("hz"))
            val bbN = f.bbH.size; val rst = f.eqReset; val d3 = ArrayList<Int>()
            p.huDelay = false; DspLearn.leaveToEngine(app, p); Thread.sleep(2600)
            assertTrue("родной бас-буст в промежутке: ${f.bbH.drop(bbN)}", f.bbH.drop(bbN).none { it == "86/3" }); assertEquals(rst, f.eqReset)
            assertEquals(0, Ak7604.readCh(3)!!.delay); assertEquals("0/0", f.bb); assertTrue(f.eq.values.all { it.second == 0 })
            assertEquals(24, f.store["data.set.dsp.xover_front_hpf"]!!.getInt("slope")); assertEquals(80, f.store["data.set.dsp.xover_front_hpf"]!!.getInt("hz"))   // фильтр — родной
            assertTrue(Ak7604.isFlat(app))
            DspLearn.restoreAll(app, true); Thread.sleep(800); assertEquals(250, Ak7604.readCh(3)!!.delay); assertEquals("86/3", f.bb)
        } finally { Ak7604.testCall = null; Ak7604.testBinder = null; Ak7604.presentC = null; Ak7604.on = false }
    }
    @Test @Config(sdk = [33]) fun roundTrip() {
        val f = FakeCar(); Ak7604.testBinder = f; Ak7604.testCall = { c, k, b -> f.call(c, k, b) }
        try {
            val ch = Ak7604.readCh(2)!!; assertEquals(120, ch.delay); assertEquals(-2, ch.gain)
            Ak7604.setCh(ch.copy(delay = 333, invert = 1, gain = -5))
            val c2 = Ak7604.readCh(2)!!; assertEquals(333, c2.delay); assertEquals(1, c2.invert); assertEquals(-5, c2.gain)
            val t = Ak7604.probe { }
            println("PROBE\n$t"); assertTrue(t.contains("✔")); assertEquals(-2, Ak7604.readCh(0)!!.gain)
            println(Ak7604.readAll())
        } finally { Ak7604.testCall = null; Ak7604.testBinder = null }
    }
}
