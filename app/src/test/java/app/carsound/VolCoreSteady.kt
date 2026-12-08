package app.carsound

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.*

/** Возврат громкости в петле: посреди песни не прыгает — ни от громкого пика, ни от одиночного щелчка/уведомления на полной громкости. */
class VolCoreSteady {
    @Test fun steady() {
        val c = VolCore(); c.reset(false); val fs = 48000.0; val n = 480; val vol = -20.0
        val att = 10.0.pow(vol / 20)
        var t = 0L; val gains = ArrayList<Double>(); var after = 0.0
        for (b in 0 until 3000) {   // 30 с
            val buf = FloatArray(n * 2) { i -> val s = (b * n + i / 2) / fs; (att * (0.6 * sin(2 * PI * 60 * s) + 0.3 * sin(2 * PI * 440 * s)) * (if (b % 200 < 3) 1.1 else 1.0)).toFloat() }
            if (b == 1500) for (i in 0 until n * 2) buf[i] = (0.9 * sin(i * 0.3)).toFloat()   // одиночный щелчок/уведомление на полной громкости
            c.step(buf, n, fs, "auto", vol, t); t += 10; if (b > 600 && b !in 1500..1750) gains.add(c.gainDb); if (b == 1760) after = c.gainDb
        }
        val mn = gains.minOrNull()!!; val mx = gains.maxOrNull()!!
        println("возврат: ${"%.1f".format(mn)}…${"%.1f".format(mx)} дБ, veto=${c.veto}, post=${c.post}")
        assertTrue("не запретилось из-за одного щелчка", !c.veto)
        assertTrue("возврат держится ровно (разброс ${mx - mn})", mx - mn < 3.0 && mn > 15.0)
        assertTrue("после щелчка возврат вернулся за 2,5 с ($after)", after > mx - 1.5)
    }
}
