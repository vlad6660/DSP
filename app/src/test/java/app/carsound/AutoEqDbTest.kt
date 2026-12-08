package app.carsound

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Встроенная база AutoEQ: загружается, ищет, кривые совпадают с файлом AutoEQ. */
@RunWith(RobolectricTestRunner::class)
class AutoEqDbTest {
    @Test @Config(sdk = [34]) fun builtIn() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val t0 = System.currentTimeMillis(); AutoEqDb.load(app); val ms = System.currentTimeMillis() - t0
        println("AEQ ${AutoEqDb.list.size} профилей за $ms мс, версия ${AutoEqDb.version} ош ${AutoEqDb.error}"); java.io.File("/tmp/aeqtest.txt").writeText("AEQ ${AutoEqDb.list.size} $ms ${AutoEqDb.version} ${AutoEqDb.error}")
        assertTrue(AutoEqDb.list.size >= 9500)
        assertTrue(AutoEqDb.version.startsWith("OPRA 2026"))
        // модели 2025–2026 года из OPRA
        assertTrue(AutoEqDb.search("hd 505").any { it.name == "Sennheiser HD 505" })
        assertTrue(AutoEqDb.search("arya organic").isNotEmpty())
        val r = AutoEqDb.search("hd 650"); println("HD650: " + r.joinToString { it.name + " / " + it.src })
        val e = r.first { it.name == "Sennheiser HD 650" && it.src == "oratory1990" }
        assertEquals(-6.1, e.pre, 1e-9); assertEquals(10, e.filters.size)
        // та же кривая, что из исходного файла AutoEQ
        val file = "Preamp: -6.1 dB\nFilter 1: ON LSC Fc 105 Hz Gain 6.4 dB Q 0.70\nFilter 2: ON PK Fc 8800 Hz Gain 5.1 dB Q 1.42\nFilter 3: ON PK Fc 118 Hz Gain -3.1 dB Q 0.50\nFilter 4: ON PK Fc 37 Hz Gain 0.7 dB Q 3.96\nFilter 5: ON PK Fc 3169 Hz Gain -1.7 dB Q 3.89\nFilter 6: ON HSC Fc 10000 Hz Gain -2.1 dB Q 0.70\nFilter 7: ON PK Fc 1227 Hz Gain -1.2 dB Q 2.53\nFilter 8: ON PK Fc 2055 Hz Gain 1.2 dB Q 3.23\nFilter 9: ON PK Fc 587 Hz Gain 0.4 dB Q 1.19\nFilter 10: ON PK Fc 5332 Hz Gain -1.1 dB Q 5.75"
        val a = AutoEq.parse(file)!!; val b = e.curve()!!
        for (i in 0 until 31) assertEquals(a[i], b[i], 1e-6)
        // типы и фильтр по типу
        assertTrue(AutoEqDb.search("airpods", 'i').isNotEmpty() || AutoEqDb.search("airpods", 'e').isNotEmpty())
        assertTrue(AutoEqDb.search("hd 650", 'i').none { it.name == "Sennheiser HD 650" })
        // запись/чтение фильтров без потерь
        val fl = AutoEq.parametric(file)!!.second; assertEquals(AutoEq.pack(fl), AutoEq.pack(AutoEq.unpack(AutoEq.pack(fl))))
    }

    /** Перевод записи OPRA в наш формат: тот же результат, что у сборщика встроенной базы. */
    @Test @Config(sdk = [34]) fun opraConvert() {
        val eq = org.json.JSONObject("""{"author":"AutoEQ","details":"Measured by oratory1990","type":"parametric_eq","parameters":{"gain_db":-6.3,"bands":[{"type":"low_shelf","frequency":105,"gain_db":7,"q":0.7},{"type":"peak_dip","frequency":9030,"gain_db":3.9,"q":2.25},{"type":"high_shelf","frequency":10000,"gain_db":-2.5,"q":0.7}]},"product_id":"sennheiser::hd_505"}""")
        val prod = mapOf("sennheiser::hd_505" to org.json.JSONObject("""{"name":"HD 505","type":"headphones","subtype":"over_the_ear","vendor_id":"sennheiser"}"""))
        val v = mapOf("sennheiser" to "Sennheiser")
        assertEquals("Sennheiser HD 505|oratory1990|o|-6.3|L105:7:0.7;P9030:3.9:2.25;H10000:-2.5:0.7", AutoEqDb.opraLine(eq, v, prod))
        val own = org.json.JSONObject(eq.toString()).put("author", "oratory1990").put("details", "Harman Target")
        assertEquals("oratory1990 · Harman Target", AutoEqDb.opraLine(own, v, prod)!!.split('|')[1])
        val lp = org.json.JSONObject(eq.toString()); lp.getJSONObject("parameters").getJSONArray("bands").put(org.json.JSONObject("""{"type":"low_pass","frequency":20000,"gain_db":0,"q":0.7}"""))
        assertNull(AutoEqDb.opraLine(lp, v, prod))
    }
}
