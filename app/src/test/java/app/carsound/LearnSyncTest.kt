package app.carsound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Выученные регуляторы: запись считается сделанной, только если дошла; сверка досылает то, что магнитола вернула сама;
 *  ручки в файлах родного DSP — один перезапуск на пачку. Оболочка — своя («магнитола» с настройками и свойствами). */
@RunWith(RobolectricTestRunner::class)
class LearnSyncTest {
    class Shell {
        val settings = HashMap<String, String>(); val props = HashMap<String, String>(); val log = ArrayList<String>()
        var down = false; var root = false
        private fun q(x: String) = x.trim().removeSurrounding("'")
        fun run(script: String): String {
            if (down) return "ERR нет службы"
            if (script.startsWith("sed -i")) { log.add("sed -i"); return "@rc=0\n" }   // правка файла настроек родного DSP (в кавычках — свои «; »)
            val out = StringBuilder(); var rc = 0
            for (raw in script.split("; ")) { val c = raw.trim().removeSuffix(";"); if (c.isEmpty()) continue; log.add(c)
                val w = Regex("""'[^']*'|\S+""").findAll(c).map { it.value }.toList()
                when {
                    c == "id -u" -> out.append(if (root) "0\n" else "2000\n")
                    w[0] == "echo" -> out.append(c.removePrefix("echo ").replace("\$?", rc.toString())).append('\n')
                    w[0] == "settings" && w[1] == "put" -> { settings["${w[2]}/${q(w[3])}"] = q(w[4]); rc = 0 }
                    w[0] == "settings" && w[1] == "get" -> out.append(settings["${w[2]}/${q(w[3])}"] ?: "null").append('\n')
                    w[0] == "setprop" -> { props[q(w[1])] = q(w[2]); rc = 0 }
                    w[0] == "getprop" -> out.append(props[q(w[1])] ?: "").append('\n')
                    w[0] == "sed" -> rc = 0
                    w[0] == "am" -> rc = 0
                    else -> rc = 127 } }
            return out.toString()
        }
    }
    private fun knob(n: String, k: String, sc: Double) = org.json.JSONObject().put("n", n).put("k", k).put("u", "ms").put("sc", sc).put("s", "0")
    private fun setup(sh: Shell, vararg kn: org.json.JSONObject): android.content.Context {
        val app = org.robolectric.RuntimeEnvironment.getApplication(); Engine.app = app
        app.getSharedPreferences("hu_learn", 0).edit().clear().putString("knobs", org.json.JSONArray(kn.toList()).toString()).commit()
        app.getSharedPreferences("fytdsp", 0).edit().clear().commit()
        DspLearn.testSh = { sh.run(it) }; DspLearn.restoreAll(app, false); DspLearn.drain(); DspLearn.resync(); DspLearn.pending = false
        return app
    }
    private val four = arrayOf(knob("Задержка ПЛ", "settings/system/dsp_dly_fl", 100.0), knob("Задержка ПП", "settings/system/dsp_dly_fr", 100.0),
        knob("Задержка ЗЛ", "prop/persist.dsp.dly_rl", 100.0), knob("Задержка ЗП", "prop/persist.dsp.dly_rr", 100.0))
    private fun params() = Params().also { p -> p.huDelay = true; p.corners[0].ms = 1.5; p.corners[1].ms = 0.0; p.corners[2].ms = 3.0; p.corners[3].ms = 2.0 }

    /** Режим движка: выученные EQ, бас-буст и Loudness родного DSP — «ровно» (EQ 0, бас-буст 0, Loudness выкл); задержки не трогаются;
     *  обработку выключили — родное назад; «DSP магнитолы» — снова значения приложения. */
    @Test fun flatWhileEngine() {
        val sh = Shell(); sh.settings["system/dsp_eq_60"] = "17"; sh.settings["system/dsp_bb"] = "5"; sh.settings["system/dsp_loud"] = "0"
        fun k(n: String, key: String, u: String, sc: Double, st: String, of: Double = 0.0, on: String? = null) = org.json.JSONObject().put("n", n).put("k", key).put("u", u).put("sc", sc).put("s", st).put("of", of).also { if (on != null) it.put("on", on) }
        val app = setup(sh, *four, k("EQ 60", "settings/system/dsp_eq_60", "db", 1.0, "17", 12.0), k("Бас-буст (сила)", "settings/system/dsp_bb", "db", 1.0, "5"),
            k("Loudness", "settings/system/dsp_loud", "sw", 0.0, "0", on = "1"))
        sh.settings["system/dsp_dly_fl"] = "77"
        assertTrue(DspLearn.flatWanted(app))
        val p = params().also { it.huDelay = false; it.enabled = true }
        DspLearn.pushFlat(app, p); Thread.sleep(400); DspLearn.drain()
        assertEquals("12", sh.settings["system/dsp_eq_60"]); assertEquals("0", sh.settings["system/dsp_bb"]); assertEquals("0", sh.settings["system/dsp_loud"])
        assertEquals("77", sh.settings["system/dsp_dly_fl"])   // задержки — не трогаются
        // обработку выключили — родное назад
        p.enabled = false; DspLearn.restoreAll(app, false); DspLearn.drain(); Thread.sleep(200)
        assertEquals("17", sh.settings["system/dsp_eq_60"]); assertEquals("5", sh.settings["system/dsp_bb"])
        // «ровно» выключено — родное не трогается
        p.enabled = true; DspLearn.setFlat(app, false); DspLearn.pushFlat(app, p); Thread.sleep(400); DspLearn.drain()
        assertEquals("17", sh.settings["system/dsp_eq_60"]); DspLearn.setFlat(app, true)
    }
    @Test fun okOutParsing() {
        assertTrue(DspLearn.okOut("@rc=0")); assertFalse(DspLearn.okOut("@rc=255")); assertFalse(DspLearn.okOut("ERR нет службы"))
        assertTrue(DspLearn.okOut("")); assertFalse(DspLearn.okOut("java.lang.SecurityException: nope"))
        assertTrue(DspLearn.okOut("Error: x\n@rc=0"))
    }
    @Test fun shizukuDownThenUp() {
        val sh = Shell(); val app = setup(sh, *four); val p = params(); val want = DspLearn.desired(app, p)
        assertEquals(4, want.size)
        sh.down = true; DspLearn.pushAll(app, p); Thread.sleep(400)
        assertTrue("не дошло — помнит, что надо дослать", DspLearn.pending); assertTrue(sh.settings.isEmpty())
        // Shizuku поднялся: сверка (как после onShizuku) досылает всё
        sh.down = false; DspLearn.check(app, p, true)
        assertFalse(DspLearn.pending)
        val ms = p.finalMs4()
        assertEquals(Math.round(ms[0] * 100).toString(), sh.settings["system/dsp_dly_fl"]); assertEquals(Math.round(ms[2] * 100).toString(), sh.props["persist.dsp.dly_rl"])
    }
    @Test fun unitResetIsResentAndNoFight() {
        val sh = Shell(); val app = setup(sh, *four); val p = params()
        DspLearn.pushAll(app, p); Thread.sleep(400); val good = sh.settings["system/dsp_dly_fl"]
        val n0 = sh.log.count { it.startsWith("settings put") }
        assertEquals("всё совпадает — ничего не шлёт", 0, DspLearn.check(app, p, false)); assertEquals(n0, sh.log.count { it.startsWith("settings put") })
        // магнитола после сна вернула своё
        sh.settings["system/dsp_dly_fl"] = "0"
        assertEquals(1, DspLearn.check(app, p, false)); assertEquals(good, sh.settings["system/dsp_dly_fl"])
        // возвращает раз за разом — после 3 досылок за 10 минут перестаёт спорить
        repeat(4) { sh.settings["system/dsp_dly_fl"] = "0"; DspLearn.check(app, p, false) }
        assertEquals("0", sh.settings["system/dsp_dly_fl"])
    }
    @Test fun prefsOneRestartPerBatch() {
        val sh = Shell(); sh.root = true
        val kn = (0..3).map { i -> knob("Задержка " + DspLearn.CH[i], "prefs/com.x.dsp/dsp.xml/dly$i", 100.0) }.toTypedArray()
        val app = setup(sh, *kn); val p = params()
        DspLearn.pushAll(app, p); Thread.sleep(1200)
        assertEquals(4, sh.log.count { it.startsWith("sed -i") })
        assertEquals("один перезапуск родного DSP на всю пачку", 1, sh.log.count { it.startsWith("am force-stop") })
    }
}
