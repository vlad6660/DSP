package app.carsound

import android.os.Bundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Служба магнитолы так, как с ней работает РОДНОЕ приложение AK7604 (carAudioDsp7604-feiyindsp-master.apk, разбор кода):
 *  • фильтры хранятся под ключом с режимом выходов: data.set.dsp.xover_front_hpf + «_5_1_mode» / «_2_mode» / «_3_mode»
 *    (DspDefine.getXoverItemKeyMode по data.set.dsp.eq_front_rear_control_model: 1 → _2_mode, 2 → _3_mode, иначе _5_1_mode);
 *    без суффикса служба ничего не отдаёт;
 *  • set_xover: position 0 перед ФНЧ · 1 перед ФВЧ · 2 тыл ФНЧ · 3 тыл ФВЧ · 4 саб ФНЧ · 5 саб ФВЧ (FRONT_LPF_POSTION = 0 … SUB_HPF_POSTION = 5);
 *    slope — дБ/окт из {0, 6, 12, 24, 36, 48} (xoverSlopeInts), hz — герцы;
 *  • бас-буст: requestSetBass(1, gain 0…12, bass_range) — только позиция 1.
 */
@RunWith(RobolectricTestRunner::class)
class Ak7604NativeTest {
    class RealCar(var mode: Int = 3) {
        val store = HashMap<String, Bundle>(); val xov = ArrayList<String>(); val bbPos = ArrayList<Int>()
        fun sfx() = when (mode) { 1 -> "_2_mode"; 2 -> "_3_mode"; else -> "_5_1_mode" }
        init { for (k in Ak7604.GAIN_KEYS) store[k] = Bundle().apply { putInt("delay", 120); putInt("delay_unit", 0); putInt("invert", 0); putInt("gain", -2) }
            store["data.set.dsp.eq_front_rear_control_model"] = Bundle()   // getInt читает через тип INT — отдельная ветка ниже
            // заводские фильтры (5.1): перед ФВЧ 60 Гц / 12, тыл ФВЧ 80 Гц / 24, ФНЧ выкл
            for ((i, v) in listOf(0 to (0 to 20000), 1 to (12 to 60), 2 to (0 to 20000), 3 to (24 to 80), 4 to (24 to 80), 5 to (0 to 20)))
                store[Ak7604.XOVER_KEYS[i] + sfx()] = Bundle().apply { putInt("slope", v.first); putInt("hz", v.second) } }
        fun call(code: Int, key: String, b: Bundle?): Pair<Int, Bundle?> {
            var res = 0
            if (code == 5 && key == "request.dm.get_value" && b != null) { val k = b.getString("key")!!
                if (k == "data.set.dsp.eq_front_rear_control_model") { b.putInt("value", mode); res = 1 }
                else store[k]?.let { b.putBundle("value", it); res = 1 } }
            if (code == 6 && b != null) when (key) {
                "request.dsp.set_xover" -> { val pos = b.getInt("position"); xov.add("$pos:${b.getInt("slope")}/${b.getInt("hz")}")
                    assertTrue("крутизна ${b.getInt("slope")} — у чипа нет такой", b.getInt("slope") in intArrayOf(0, 6, 12, 24, 36, 48))
                    store[Ak7604.XOVER_KEYS[pos] + sfx()] = Bundle().apply { putInt("slope", b.getInt("slope")); putInt("hz", b.getInt("hz")) } }
                "request.dsp.set_bass_boost" -> bbPos.add(b.getInt("loudspeaker_position"))
                "request.dsp.set_gain_vol" -> { val pos = b.getInt("position"); store[Ak7604.GAIN_KEYS[pos]] = Bundle().apply { for (k in listOf("delay", "delay_unit", "invert", "gain")) putInt(k, b.getInt(k)) } }
            }
            return res to b
        }
        fun x(i: Int) = store[Ak7604.XOVER_KEYS[i] + sfx()]!!.let { "${it.getInt("slope")}/${it.getInt("hz")}" }
    }
    private fun <T> with(f: RealCar, body: (android.content.Context) -> T): T {
        Ak7604.testCall = { c, k, b -> f.call(c, k, b) }; Ak7604.presentC = true
        val app = org.robolectric.RuntimeEnvironment.getApplication(); Engine.app = app
        app.getSharedPreferences("learn", 0).edit().clear().putBoolean("ak7604ok", true).commit()
        try { return body(app) } finally { Ak7604.testCall = null; Ak7604.presentC = null; Ak7604.resend() }
    }

    /** Заводские фильтры читаются (ключ с режимом), «↩ Как было» возвращает именно их — не «выкл». */
    @Test @Config(sdk = [33]) fun stockFiltersReadAndRestored() { val f = RealCar(3); with(f) { app ->
        val p = Params(); p.huDelay = true
        p.corners[0].hp = 100.0; p.corners[0].hpSl = 18; p.corners[1].hp = 100.0; p.corners[1].hpSl = 18
        DspLearn.pushAll(app, p); Thread.sleep(700)
        assertEquals("перед ФВЧ: 18 дБ/окт у чипа нет — уходит 24", "24/100", f.x(1))
        assertEquals("тыл ФВЧ выкл (у ЗЛ фильтра нет)", "0/20", f.x(3))
        val st = org.json.JSONObject(app.getSharedPreferences("learn", 0).getString("akStock", null)!!)
        assertEquals(3, st.getInt("way")); for (i in 0..5) assertTrue("заводской фильтр $i прочитан", st.has("x$i"))
        assertTrue(Ak7604.xoverInfo().contains("100"))
        Ak7604.restore(app); Thread.sleep(700)
        assertEquals("0/20000", f.x(0)); assertEquals("12/60", f.x(1)); assertEquals("0/20000", f.x(2)); assertEquals("24/80", f.x(3))
    } }

    /** Фильтр не прочитался (старая прошивка/ошибка) — при возврате его не трогаем. Старая заглушка [0, 0] — тоже не значение. */
    @Test @Config(sdk = [33]) fun unknownStockNotTouched() { val f = RealCar(3); with(f) { app ->
        f.store.remove(Ak7604.XOVER_KEYS[3] + "_5_1_mode")
        val p = Params(); p.huDelay = true; p.corners[2].hp = 90.0; p.corners[2].hpSl = 24; p.corners[3].hp = 90.0; p.corners[3].hpSl = 24
        DspLearn.pushAll(app, p); Thread.sleep(700)
        val st = org.json.JSONObject(app.getSharedPreferences("learn", 0).getString("akStock", null)!!)
        assertFalse("непрочитанный фильтр не запоминается как «выкл»", st.has("x3"))
        f.xov.clear(); Ak7604.restore(app); Thread.sleep(700)
        assertFalse("тыл ФВЧ (не прочитан) при возврате не трогается: ${f.xov}", f.xov.any { it.startsWith("3:") })
        // «как было» старой версии: [0, 0] на месте непрочитанного
        val old = org.json.JSONObject(); for (i in 0..3) old.put("ch$i", org.json.JSONArray(listOf(120, 0, 0, -2))); for (i in 0..5) old.put("x$i", org.json.JSONArray(listOf(0, 0)))
        app.getSharedPreferences("learn", 0).edit().putString("akStock", old.toString()).commit()
        f.xov.clear(); Ak7604.restore(app); Thread.sleep(700)
        assertTrue("заглушки [0, 0] не уходят в чип как «выкл»: ${f.xov}", f.xov.isEmpty())
    } }

    /** Режим 2-Way: те же позиции, ключи «_2_mode»; на экране — пищалки и мидбасы, а не перед/тыл. */
    @Test @Config(sdk = [33]) fun twoWayKeys() { val f = RealCar(1); with(f) { app ->
        val p = Params(); p.huDelay = true; p.corners[0].hp = 3000.0; p.corners[0].hpSl = 12; p.corners[1].hp = 3000.0; p.corners[1].hpSl = 12
        DspLearn.pushAll(app, p); Thread.sleep(700)
        assertEquals("12/3000", f.x(1))
        val info = Ak7604.xoverInfo(); println("XOVER $info"); assertTrue(info.contains("2-Way"))
    } }

    /** Бас-буст — позиция 1, как у родного; выключение обнуляет и позицию 2 (её писали старые версии). */
    @Test @Config(sdk = [33]) fun bassBoostPosition() { val f = RealCar(3); with(f) { _ ->
        Ak7604.setBassBoost(86, 5); assertEquals(listOf(1), f.bbPos)
        f.bbPos.clear(); Ak7604.setBassBoost(86, 0); assertEquals(listOf(1, 2), f.bbPos)
    } }
}
