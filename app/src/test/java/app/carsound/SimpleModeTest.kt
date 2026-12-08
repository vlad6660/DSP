package app.carsound

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Простой режим: только у новой установки, те же настройки, что в Pro; обучение — любые магнитолы. */
@RunWith(RobolectricTestRunner::class)
class SimpleModeTest {
    private val app get() = org.robolectric.RuntimeEnvironment.getApplication()
    private fun page(a: MainActivity) = MainActivity::class.java.getDeclaredField("page").apply { isAccessible = true }.get(a) as String

    @Test @Config(sdk = [34]) fun freshInstallOpensSimple() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); ShadowLooper.idleMainLooper()
        assertTrue(app.getSharedPreferences("ui", 0).getBoolean("simple", false)); assertEquals("simple", page(a))
    }

    @Test @Config(sdk = [34]) fun existingSettingsOpenPro() {
        app.getSharedPreferences("cs", 0).edit().putString("params_v1", Params().toJson().toString()).commit()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); ShadowLooper.idleMainLooper()
        assertFalse(app.getSharedPreferences("ui", 0).getBoolean("simple", true)); assertNotEquals("simple", page(a))
    }

    @Test @Config(sdk = [34]) fun switchKeepsValues() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); ShadowLooper.idleMainLooper()
        val p = Engine.p; p.bbOn = true; p.bbDb = 5.0; p.smartLoud = false; p.userN[3] = 2.5
        val before = p.toJson().toString()
        val set = MainActivity::class.java.dm("setSimple", Boolean::class.java).apply { isAccessible = true }
        set.invoke(a, false); ShadowLooper.idleMainLooper(); set.invoke(a, true); ShadowLooper.idleMainLooper()
        assertEquals("переключение «Простой ⇄ Pro» не меняет настроек", before, Engine.p.toJson().toString())
    }

    @Test @Config(sdk = [34]) fun denseOnOffRestores() {
        Robolectric.buildActivity(MainActivity::class.java).setup().get(); ShadowLooper.idleMainLooper()
        val p = Engine.p; p.comp.on = false; p.lim.apply("clean")
        val c0 = Params().also { p.comp.copyTo(it.comp); p.lim.copyTo(it.lim) }
        // включение = те же числа каталога, что у пресета «Объёмно»
        app.getSharedPreferences("ui", 0).edit().putString("denseBak", p.toJson().toString()).commit(); denseOn(p)
        val ref = Params(); MasterPresets.apply(ref, "full")
        assertEquals(ref.comp.thr, p.comp.thr, 1e-9); assertEquals(ref.lim.ceil, p.lim.ceil, 1e-9); assertEquals(ref.lim.drive, p.lim.drive, 1e-9)
        // выключение — как было
        val q = Params(); q.fromJson(org.json.JSONObject(app.getSharedPreferences("ui", 0).getString("denseBak", null)!!)); q.comp.copyTo(p.comp); q.lim.copyTo(p.lim)
        assertEquals(c0.comp.on, p.comp.on); assertEquals(c0.lim.preset, p.lim.preset); assertEquals(c0.lim.ceil, p.lim.ceil, 1e-9)
    }

    @Test @Config(sdk = [34]) fun learnFindsDspByLabelAndParams() {
        val spm = shadowOf(app.packageManager)
        fun add(n: String, sys: Boolean, label: String) = spm.installPackage(PackageInfo().apply { packageName = n; applicationInfo = ApplicationInfo().apply { packageName = n; nonLocalizedLabel = label; flags = if (sys) ApplicationInfo.FLAG_SYSTEM else 0 } })
        add("com.qline.carsetting", true, "DSP"); add("com.vendor.x7", true, "Эквалайзер"); add("com.game.eqhero", false, "EQ Hero"); add("com.android.camera2", true, "Camera"); add("com.miui.misound", true, "Mi Sound")
        val r = DspLearn.dspPackages(app); println("PKG $r")
        assertTrue("com.qline.carsetting" in r); assertTrue("com.vendor.x7" in r)
        assertFalse("com.game.eqhero" in r); assertFalse("com.android.camera2" in r); assertFalse("com.miui.misound" in r)
        val log = listOf("D/audio_hw_primary( 412): adev_set_parameters: enter: kvpairs: dsp_eq_band3=6;routing=2",
            "I/AudioFlinger( 300): setParameters(): io 13, keyvalue AUDIO_DSP_LOUD=1, calling pid 2210", "D/Other: nothing here x=1")
        val ch = DspLearn.params(app, log).associate { it.key to it.new }; println("PARAM $ch")
        assertEquals("6", ch["param/dsp_eq_band3"]); assertEquals("1", ch["param/AUDIO_DSP_LOUD"]); assertFalse(ch.containsKey("param/routing")); assertFalse(ch.containsKey("param/x"))
    }
}
