package app.carsound

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.*

/** Файлы JamesDSP/ViPER (пресет .tar, DDC .vdc, импульс .wav) и резервная копия настроек. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])
class ImportTest {
    private fun tar(files: Map<String, String>): ByteArray { val o = java.io.ByteArrayOutputStream()
        for ((n, t) in files) { val b = t.toByteArray(); val h = ByteArray(512); n.toByteArray().copyInto(h, 0); String.format("%011o", b.size).toByteArray().copyInto(h, 124); h[156] = '0'.code.toByte(); "ustar".toByteArray().copyInto(h, 257)
            o.write(h); o.write(b); o.write(ByteArray((512 - b.size % 512) % 512)) }; o.write(ByteArray(1024)); return o.toByteArray() }
    @Test fun jamesDspPreset() {
        val app = org.robolectric.RuntimeEnvironment.getApplication(); Engine.init(app); val p = Params(); p.fromJson(p.toJson())
        RoomLib.load(app); RoomLib.importFile(app, "MyHall.wav", ByteArray(0))   // «файл комнаты» с тем же именем, что в пресете
        val xml = """<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map>
            <boolean name="eq_enable" value="true" /><string name="eq_bands">25.0;40.0;63.0;100.0;160.0;250.0;400.0;630.0;1000.0;1600.0;2500.0;4000.0;6300.0;10000.0;16000.0;6.0;5.0;4.0;3.0;2.0;1.0;0.0;0.0;0.0;0.0;0.0;0.0;0.0;0.0;-3.0</string>
            <boolean name="bass_enable" value="true" /><float name="bass_max_gain" value="7.0" />
            <boolean name="reverb_enable" value="true" /><string name="reverb_preset">5</string>
            <boolean name="bs2b_crossfeed_enable" value="true" /><string name="bs2b_crossfeed_mode">1</string>
            <boolean name="stereowide_enable" value="true" /><float name="stereowide_mode" value="65.0" />
            <float name="limiter_threshold" value="-1.5" /><float name="limiter_release" value="80.0" />
            <boolean name="convolver_enable" value="true" /><string name="convolver_file">/storage/emulated/0/JamesDSP/Convolver/MyHall.wav</string>
            <boolean name="ddc_enable" value="true" /><string name="ddc_file">Missing.vdc</string>
            <boolean name="liveprog_enable" value="true" /></map>"""
        val r = Import.add(app, "Мой пресет.tar", tar(mapOf("dsp_all.xml" to xml)), p); println(r)
        assertEquals(6.0, p.userN[0], 0.6); assertTrue(p.userN.last() < -1.5)
        assertTrue(p.bbOn); assertEquals(7.0, p.bbDb, 1e-9); assertTrue(p.space.revOn); assertEquals("bighall", p.space.revPre); assertEquals(2, p.xfeed)
        assertEquals(1.3, p.width, 1e-9); assertEquals(-1.5, p.lim.ceil, 1e-9); assertEquals("user/MyHall.wav", p.space.room)
        assertTrue(r.contains("Missing.vdc") && r.contains("Liveprog"))
        java.io.File("/tmp/import.txt").writeText(r)
    }
    @Test fun ddc() {
        val app = org.robolectric.RuntimeEnvironment.getApplication(); Engine.init(app); val p = Params(); p.fromJson(p.toJson())
        val f = java.io.File("/tmp/jdsp/r/app/src/main/assets/DDC/FrontRearContrast.vdc"); if (!f.exists()) return
        val r = Import.add(app, f.name, f.readBytes(), p); assertEquals("FrontRearContrast.vdc", p.ddc)
        val c = Import.ddcCoefs(p.ddc, 48000.0)!!; assertTrue(c.size % 5 == 0)
        // движок с DDC: сигнал проходит, без NaN, громкость в пределах
        val pr = Processor(48000.0).apply { syncComp = true; configure(p, true) }; val b = FloatArray(4096) { (0.2 * sin(it * 0.05)).toFloat() }
        repeat(20) { pr.process(b, 2048) }; assertTrue(b.none { it.isNaN() } && b.maxOf { abs(it) } < 1.01f)
        println(r)
    }
    @Test fun backupRoundTrip() {
        val app = org.robolectric.RuntimeEnvironment.getApplication(); Engine.init(app)
        Engine.p.userN[3] = 4.5; Engine.p.space.applyRev(RevPresets.list[3]); Params.save(app, Engine.p)
        app.getSharedPreferences("ui", 0).edit().putString("theme", "cockpit").putBoolean("simple", true).commit()
        val txt = Backup.export(app); assertNull(Backup.check(txt))
        Engine.p.userN[3] = 0.0; Engine.p.space.revOn = false; Params.save(app, Engine.p); app.getSharedPreferences("ui", 0).edit().clear().commit()
        Backup.import(app, txt)
        assertEquals(4.5, Engine.p.userN[3], 1e-9); assertTrue(Engine.p.space.revOn); assertEquals("cockpit", app.getSharedPreferences("ui", 0).getString("theme", ""))
        assertNotNull(Backup.check("{}")); assertNotNull(Backup.check("мусор"))
    }
}
