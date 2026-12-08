package app.carsound

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream

/** Телефон лёжа: подписи меню целиком в своих кнопках (все темы). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w800dp-h360dp-land-xxhdpi")
class LandShot {
    @Test fun rails() {
        val app = org.robolectric.RuntimeEnvironment.getApplication(); val bad = StringBuilder()
        for ((qual, fsc) in listOf("w640dp-h300dp-land-xxhdpi" to 1.0f, "w720dp-h340dp-land-xxhdpi" to 1.3f, "w800dp-h360dp-land-xxhdpi" to 1.15f))
        for (theme in listOf("glass", "cockpit", "carbon", "aurora", "studio", "garage")) {
            org.robolectric.RuntimeEnvironment.setQualifiers(qual); org.robolectric.RuntimeEnvironment.setFontScale(fsc)
            val cfg = app.resources.configuration; val dens = app.resources.displayMetrics.density
            app.getSharedPreferences("ui", 0).edit().clear().putBoolean("glassDef", true).putString("theme", theme).putString("lang", "ru").putBoolean("simple", false).commit()
            val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); ShadowLooper.idleMainLooper()
            val root = a.window.decorView; val w = (cfg.screenWidthDp * dens).toInt(); val h = (cfg.screenHeightDp * dens).toInt()
            repeat(3) { root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h); ShadowLooper.idleMainLooper() }
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); root.draw(Canvas(b)); File("/tmp/land").mkdirs(); FileOutputStream("/tmp/land/${theme}_${cfg.screenWidthDp}_$fsc.png").use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
            fun scan(v: View) { if (v is TextView && v.visibility == View.VISIBLE && v.width > 0 && v.text.isNotEmpty() && v.maxLines == 1) { val need = v.paint.measureText(v.text.toString()) + v.totalPaddingLeft + v.totalPaddingRight
                    if (need > v.width + 1 && v.text.toString() in setOf("Пространство", "О программе", "Настройки", "Динамика", "Пресеты", "Браузер", "Сцена", "Плеер", "Сайт", "Бас", "Инфо", "Настр."))
                        bad.append("$theme ${cfg.screenWidthDp}dp шрифт $fsc: «${v.text}» нужно ${need.toInt()} px, есть ${v.width}\n") }
                if (v is ViewGroup) for (i in 0 until v.childCount) scan(v.getChildAt(i)) }
            scan(root)
            a.finish()
        }
        println("ОБРЕЗАНО:\n$bad")
    }
}
