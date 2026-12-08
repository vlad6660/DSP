package app.carsound

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.*

/** «Пространство»: время затухания, уровень, дилей, свёртка как эталон, чтение файлов JamesDSP, плавность, скорость. Отчёт — /tmp/space.txt. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])
class SpaceTest {
    private val fs = 48000.0; private val rep = StringBuilder()
    private fun run(sp: SpaceProc, x: FloatArray): FloatArray { val y = x.copyOf(); var p = 0; val b = FloatArray(512); while (p < y.size / 2) { val m = min(256, y.size / 2 - p); System.arraycopy(y, p * 2, b, 0, m * 2); sp.process(b, m); System.arraycopy(b, 0, y, p * 2, m * 2); p += m }; return y }
    @Test fun reverbDecay() {
        for (rt in listOf(0.6, 1.5, 3.0)) {
            val s = Space().apply { revOn = true; mix = 0.0; decay = rt; size = 0.6; pre = 0.0; er = 0.0; lowCut = 20.0; highCut = 20000.0; bright = 1.0; duck = 0.0 }
            val sp = SpaceProc(fs); sp.set(s); repeat(2) { run(sp, FloatArray(4096)) }   // микс дошёл до цели
            val n = (fs * (rt * 1.6 + 0.5)).toInt(); val x = FloatArray(n * 2); x[0] = 1f; x[1] = 1f
            val y = run(sp, x); for (k in 0 until 2) y[k] = 0f
            // энергия хвоста окнами 20 мс → наклон по −5…−35 дБ (как T30)
            val w = (0.02 * fs).toInt(); val e = (0 until n / w).map { b -> 10 * log10((b * w until (b + 1) * w).sumOf { y[2 * it].toDouble().pow(2) + y[2 * it + 1].toDouble().pow(2) } + 1e-30) }
            // Шрёдер: обратное интегрирование
            val sch = DoubleArray(e.size); var acc = 0.0; for (b in e.indices.reversed()) { acc += 10.0.pow(e[b] / 10); sch[b] = 10 * log10(acc) }
            val top = sch[0]; val i5 = sch.indexOfFirst { it < top - 5 }; val i35 = sch.indexOfFirst { it < top - 35 }
            val t60 = if (i5 >= 0 && i35 > i5) (i35 - i5) * 0.02 * 2.0 else Double.NaN
            rep.append(String.format("реверб RT60 задано %.1f с → измерено %.2f с\n", rt, t60))
            assertTrue("RT60 $rt → $t60", abs(t60 - rt) / rt < 0.3)
            assertTrue(y.none { it.isNaN() })
        }
    }
    @Test fun levels() {
        val s = Space().apply { revOn = true; mix = -18.0; decay = 1.5; lowCut = 20.0; highCut = 20000.0; duck = 0.0 }
        val sp = SpaceProc(fs); sp.set(s); val r = java.util.Random(3); val n = 96000
        val x = FloatArray(n * 2) { (r.nextGaussian() * 0.1).toFloat() }; val y = run(sp, x)
        var ed = 0.0; var ew = 0.0; for (i in 48000 * 2 until n * 2) { ed += x[i] * x[i].toDouble(); val w = y[i] - x[i]; ew += w * w.toDouble() }
        val db = 10 * log10(ew / ed); rep.append(String.format("микс −18 дБ, хвост 1,5 с → отражения %.1f дБ к звуку\n", db)); assertTrue(abs(db + 18) < 2.5)
        for (dc in listOf(0.3, 0.5, 4.0, 8.0)) { val s2 = Space().apply { revOn = true; mix = -18.0; decay = dc; lowCut = 20.0; highCut = 20000.0; duck = 0.0 }; val sp2 = SpaceProc(fs); sp2.set(s2); val y2 = run(sp2, x)
            var w2 = 0.0; for (i in 48000 * 2 until n * 2) { val w = y2[i] - x[i]; w2 += w * w.toDouble() }; val d2 = 10 * log10(w2 / ed)
            rep.append(String.format("   хвост %.1f с → %.1f дБ\n", dc, d2)); assertTrue(abs(d2 + 18) < 2.5) }
    }
    @Test fun calibrate() {
        val r = java.util.Random(3); val n = 96000; val x = FloatArray(n * 2) { (r.nextGaussian() * 0.1).toFloat() }
        var ed = 0.0; for (i in 48000 * 2 until n * 2) ed += x[i] * x[i].toDouble()
        for (sz in listOf(0.3, 0.6, 1.0)) for (dc in listOf(0.3, 0.5, 1.0, 1.5, 3.0, 6.0)) { val s2 = Space().apply { revOn = true; mix = 0.0; decay = dc; size = sz; er = 0.0; lowCut = 20.0; highCut = 20000.0; duck = 0.0 }
            val sp2 = SpaceProc(fs); sp2.calib = true; sp2.set(s2); val y2 = run(sp2, x); var w2 = 0.0; for (i in 48000 * 2 until n * 2) { val w = y2[i] - x[i]; w2 += w * w.toDouble() }
            rep.append(String.format(java.util.Locale.US, "CAL %.1f %.1f %.2f\n", sz, dc, 10 * log10(w2 / ed))) }
    }
    @Test fun delayExact() {
        val s = Space().apply { dlOn = true; dlMs = 250.0; dlMode = "mono"; fb = 0.5; dlMix = 0.0; dlLow = 20.0; dlHigh = 20000.0; duck = 0.0 }
        val sp = SpaceProc(fs); sp.set(s); run(sp, FloatArray(8192))
        val n = 48000; val x = FloatArray(n * 2); x[0] = 1f; x[1] = 1f; val y = run(sp, x)
        val d = (0.25 * fs).toInt()
        fun pk(c: Int): Double = sqrt((c - 300..c + 300).sumOf { y[2 * it].toDouble().pow(2) })
        val e1 = pk(d).toFloat(); val e2 = pk(2 * d).toFloat()
        rep.append(String.format("дилей 250 мс: первый повтор %.3f на %d-м сэмпле, второй %.3f (повторы 0,5)\n", e1, d, e2))
        assertTrue(abs(e1 - 1f) < 0.05f && abs(e2 / e1 - 0.5f) < 0.06f)
    }
    @Test fun convolverExact() {
        val r = java.util.Random(4); val ir = arrayOf(FloatArray(3000) { (r.nextGaussian() * exp(-it / 600.0)).toFloat() }, FloatArray(3000) { (r.nextGaussian() * exp(-it / 600.0)).toFloat() })
        val cv = Convolver(ir, 256); val n = 6000; val x = FloatArray(n * 2) { (r.nextGaussian() * 0.3).toFloat() }; val y = x.copyOf(); cv.process(y, n)
        var err = 0.0; var ref = 0.0
        for (i in 4000 until n) for (c in 0..1) { var s = 0.0; for (k in 0 until 3000) { val j = i - 256 - k; if (j >= 0) s += x[2 * j + c] * ir[c][k] }; err += (s - y[2 * i + c]).pow(2); ref += s * s }
        val snr = 10 * log10(ref / err); rep.append(String.format("свёртка против прямого расчёта: точность %.0f дБ\n", snr)); assertTrue(snr > 90)
    }
    @Test fun jamesDspFile() {
        val f = java.io.File("/tmp/jdsp/r/app/src/main/assets/Convolver/CorredHRTF_Surround1.wav"); if (!f.exists()) return
        val (ch, sr) = RoomLib.readWav(f.readBytes())!!; rep.append("файл JamesDSP: каналов ${ch.size}, ${sr} Гц, ${ch[0].size} отсчётов\n"); assertEquals(4, ch.size)
        val ir = RoomLib.prepare(ch to sr, 44100.0); assertEquals(4, ir.size); Convolver(ir)
        val v = java.io.File("/tmp/irdl/vox.zip"); if (v.exists()) { val z = java.util.zip.ZipFile(v); val b = z.getInputStream(z.getEntry("Musikvereinsaal.wav")).readBytes(); val w = RoomLib.readWav(b)!!; rep.append("Voxengo: ${w.first.size} кан., ${w.second} Гц\n"); RoomLib.prepare(w, 48000.0) }
        val m = java.io.File("/tmp/irdl/mit.zip"); if (m.exists()) { val z = java.util.zip.ZipFile(m); val e = z.entries().toList().first { it.name.endsWith(".wav") && !it.name.contains("MACOSX") }; val w = RoomLib.readWav(z.getInputStream(e).readBytes())!!; rep.append("MIT: ${w.first.size} кан., ${w.second} Гц, 24 бит; имя «${RoomLib.pretty(e.name.substringAfterLast('/').substringBeforeLast('.'))}»\n") }
    }
    @Test fun smoothAndFast() {
        // включение/выключение реверба и дилея на ходу: без щелчков (синус 200 Гц)
        val sp = SpaceProc(fs); val s = Space(); sp.set(s); var ph = 0.0; var worst = 0.0; var base = 0.0
        val all = FloatArray(48000 * 2 * 4); var p = 0
        for (blk in 0 until 750) { if (blk == 200) { s.revOn = true; s.dlOn = true; sp.set(s) }; if (blk == 500) { s.revOn = false; s.dlOn = false; sp.set(s) }
            val b = FloatArray(512); for (i in 0 until 256) { ph += 2 * PI * 200 / fs; val v = (0.25 * sin(ph)).toFloat(); b[2 * i] = v; b[2 * i + 1] = v }
            sp.process(b, 256); System.arraycopy(b, 0, all, p, 512); p += 512 }
        for (i in 2 until p / 2) { val d2 = abs(all[2 * i] - 2.0 * all[2 * i - 2] + all[2 * i - 4]); if (i < 200 * 256) base = max(base, d2) else worst = max(worst, d2) }
        rep.append(String.format("включение/выключение на ходу: скачок ×%.1f к ровному синусу\n", worst / base))
        // скорость: реверб + дилей, 10 с звука
        s.revOn = true; s.dlOn = true; sp.set(s); val x = FloatArray(512); val t0 = System.nanoTime(); repeat((10 * fs / 256).toInt()) { sp.process(x, 256) }
        val ms = (System.nanoTime() - t0) / 1e6; rep.append(String.format("скорость: 10 с звука за %.0f мс (×%.0f быстрее реального)\n", ms, 10000 / ms))
    }
    @org.junit.After fun out() { java.io.File("/tmp/space.txt").appendText(rep.toString()) }
}
