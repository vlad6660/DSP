package app.carsound

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.log10

/** «Только громкие — тише»: громкий трек (бас после тихого вступления) убавляется до цели, тихий не поднимается,
 *  внутри трека громкость не качается вверх-вниз, следующий (обычный) трек после паузы — без убавления прошлого. */
class NormDownTest {
    private val fs = 48000.0
    private fun tone(sec: Double, amp: Double, hz: Double): FloatArray { val n = (sec * fs).toInt(); return FloatArray(n * 2) { (amp * Math.sin(2 * Math.PI * hz * (it / 2) / fs)).toFloat() } }
    @Test fun loudOnlyDown() {
        val ex = Extras(fs).apply { normOn = true; downOnly = true; target = -16.0 }
        val parts = listOf(tone(4.0, 0.02, 220.0) to "вступление", tone(12.0, 0.7, 330.0) to "громкий бас-трек", FloatArray((2.0 * fs).toInt() * 2) to "пауза", tone(8.0, 0.08, 440.0) to "обычный трек")
        val gains = ArrayList<Pair<String, Double>>(); var maxG = -99.0; var prev = 0.0; var ups = 0
        for ((buf, name) in parts) { var i = 0; val B = 480
            while (i + B <= buf.size / 2) { val b = buf.copyOfRange(2 * i, 2 * (i + B)); ex.norm(b, B); val g = ex.normGainDb; maxG = maxOf(maxG, g)
                if (name == "громкий бас-трек" && i > (3 * fs).toInt() && g > prev + 0.05) ups++; prev = g; i += B }
            gains.add(name to ex.normGainDb) }
        gains.forEach { println("${it.first}: ${"%.1f".format(it.second)} дБ") }
        val loud = gains[1].second; val normal = gains[3].second
        assertTrue("не поднимает: $maxG", maxG <= 0.01)
        assertTrue("громкий убавлен до цели: $loud", loud < -6.0)
        assertTrue("внутри громкого трека не качается вверх: $ups", ups == 0)
        assertTrue("обычный трек после паузы — без убавления прошлого: $normal", normal > -1.5)
    }
    /** Смена трека без паузы (Spotify, «без пауз»): тихий после громкого за ~15–20 с возвращается к своей громкости. */
    @Test fun gaplessRecovers() {
        val ex = Extras(fs).apply { normOn = true; downOnly = true; target = -16.0 }
        fun run(b: FloatArray) { var i = 0; val B = 480; while (i + B <= b.size / 2) { val x = b.copyOfRange(2 * i, 2 * (i + B)); ex.norm(x, B); i += B } }
        run(tone(10.0, 0.7, 330.0)); val loud = ex.normGainDb; run(tone(22.0, 0.05, 440.0)); val quiet = ex.normGainDb
        println("без паузы: громкий ${"%.1f".format(loud)} дБ → тихий ${"%.1f".format(quiet)} дБ")
        assertTrue("громкий убавлен: $loud", loud < -6.0); assertTrue("тихий вернулся: $quiet", quiet > -1.5)
    }
}
