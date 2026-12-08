package app.carsound

import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Отчёт для разработчика: собирается без Shizuku и без падений (каждый раздел сам по себе), вход YouTube в него не попадает. */
@RunWith(RobolectricTestRunner::class)
class DevReportTest {
    @Test fun builds() {
        val app = org.robolectric.RuntimeEnvironment.getApplication(); Engine.init(app)
        YtAuth.set("SAPISID=secret123; SID=zzz")
        val t = DevReport.text(app)
        for (h in listOf("Магнитола", "Выходы звука", "Звуковые эффекты", "Настройки системы", "Обучение", "Звуковые пакеты")) assertTrue("раздел «$h»", t.contains(h))
        assertTrue("куки входа не в отчёте", !t.contains("secret123"))
        YtAuth.set("")
        // те же названия чипов, что в deep.sh
        val sh = app.assets.open("deep.sh").readBytes().toString(Charsets.UTF_8)
        assertTrue(sh.contains("CH='" + DevReport.CHIPS + "'"))
        assertTrue(Regex(DevReport.CHIPS, RegexOption.IGNORE_CASE).containsMatchIn("vendor/lib/libtef6686_hal.so"))
    }
}
