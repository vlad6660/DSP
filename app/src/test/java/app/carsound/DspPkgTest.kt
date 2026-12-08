package app.carsound

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** На телефоне «родным DSP» не должна считаться игра или обычное приложение. */
@RunWith(RobolectricTestRunner::class)
class DspPkgTest {
    @Test @Config(sdk = [34]) fun onlyHeadUnitApps() {
        val app = org.robolectric.RuntimeEnvironment.getApplication(); val spm = shadowOf(app.packageManager)
        fun add(n: String, sys: Boolean) = spm.installPackage(PackageInfo().apply { packageName = n; applicationInfo = ApplicationInfo().apply { packageName = n; flags = if (sys) ApplicationInfo.FLAG_SYSTEM else 0 } })
        listOf("com.supercell.champions" to false, "com.games.soundpuzzle" to false, "com.hctgames.racer" to false, "com.dsp.camp" to false, "com.miui.misound" to true,
            "android.car.app.dspsetting" to true, "android.car.app.dspsetting.akm" to true, "android.car.app.audio_setting" to true, "com.syu.ms" to true, "com.vendor.dsp" to true).forEach { add(it.first, it.second) }
        val r = DspLearn.dspPackages(app); println("PKG $r")
        assertEquals(listOf("android.car.app.audio_setting", "android.car.app.dspsetting", "android.car.app.dspsetting.akm", "com.syu.ms", "com.vendor.dsp"), r)
    }
}
