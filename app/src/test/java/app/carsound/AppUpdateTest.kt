package app.carsound

import org.junit.Assert.*
import org.junit.Test

/** Проверка обновлений: сравнение версий, разбор version.json, «новее ли». */
class AppUpdateTest {
    @Test fun versions() {
        assertTrue(AppUpdate.cmpVer("1.0.87", "1.0.86") > 0)
        assertTrue(AppUpdate.cmpVer("1.0.86", "1.0.9") > 0)      // по числам, не по буквам
        assertTrue(AppUpdate.cmpVer("1.1", "1.0.99") > 0)
        assertEquals(0, AppUpdate.cmpVer("1.0.86", "1.0.86"))
        assertTrue(AppUpdate.cmpVer("1.0.85", "1.0.86") < 0)
    }
    @Test fun parseAndNewer() {
        val i = AppUpdate.parse("""{"name":"1.0.88","code":169,"apk":"DSP.apk?v=1.0.88","size":17450000,"sha256":"ABCDEF","notes":["Тема Premium","","Встроенный ADB"]}""")!!
        assertEquals("1.0.88", i.name); assertEquals(169L, i.code); assertEquals(17450000L, i.size); assertEquals("abcdef", i.sha)
        assertEquals(listOf("Тема Premium", "Встроенный ADB"), i.notes)   // пустые пункты выброшены
        assertTrue(AppUpdate.newer(i, 168, "1.0.87")); assertFalse(AppUpdate.newer(i, 169, "1.0.88")); assertFalse(AppUpdate.newer(i, 170, "1.0.89"))
        // без номера сборки — по версии
        val j = AppUpdate.parse("""{"name":"1.0.90"}""")!!
        assertEquals(0L, j.code); assertEquals("DSP.apk?v=1.0.90", j.apk); assertTrue(AppUpdate.newer(j, 999, "1.0.89")); assertFalse(AppUpdate.newer(j, 1, "1.0.90"))
        assertNull(AppUpdate.parse("not json")); assertNull(AppUpdate.parse("""{"code":5}"""))
    }
}
