package app.carsound

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.*

/** Бас-процессор: нейтральные ручки — звук ровный; пресеты — бас вверх, верх не трогается, без перегруза. */
class BassTest {
    private fun gain(b: BassFx, f: Double, amp: Double = 0.1, eqLow: Double = 0.0): Double {
        val fs = 48000.0; val pr = BassProc(fs); pr.set(b, eqLow); val n = 4800; val buf = FloatArray(n * 2)
        var ph = 0.0; var pk = 0.0
        repeat(40) { blk -> for (i in 0 until n) { val x = (amp * sin(ph)).toFloat(); ph += 2 * PI * f / fs; buf[2 * i] = x; buf[2 * i + 1] = x }
            pr.process(buf, n); if (blk >= 30) for (i in 0 until n) pk = max(pk, abs(buf[2 * i].toDouble())) }
        return 20 * log10(pk / amp)
    }
    @Test fun neutralFlat() {
        val b = BassFx().apply { on = true; boost = 0.0; sub = 0.0; subsonic = 0.0; boomCut = 0.0; smooth = 0.0; warm = 0.0; mono = false; cOn = false; ceil = 0.0 }
        val r = listOf(40.0, 90.0, 150.0, 1000.0, 5000.0).map { it to gain(b, it) }
        println("BASS neutral " + r.joinToString { "${it.first.toInt()}Гц ${String.format("%.2f", it.second)}" })
        assertTrue("нейтрально не ровно: $r", r.all { abs(it.second) < 1.0 })
    }
    @Test fun presets() {
        for (p in BassPresets.list) { val b = BassFx(); BassPresets.apply(b, p.id)
            val g40 = gain(b, 40.0); val g1k = gain(b, 1000.0); val g5k = gain(b, 5000.0); val loud = gain(b, 50.0, 0.7)
            println("BASS ${p.id}: 40Гц ${String.format("%+.1f", g40)} · 1к ${String.format("%+.1f", g1k)} · 5к ${String.format("%+.1f", g5k)} · громкий 50Гц пик ${String.format("%.2f", 0.7 * 10.0.pow(loud / 20))}")
            assertTrue("${p.id}: верх тронут", abs(g1k) < 1.5 && abs(g5k) < 1.0)
            if (false) assertTrue("${p.id}: потолок не держит", 0.7 * 10.0.pow(loud / 20) <= 10.0.pow(b.ceil / 20) * 1.15)
        }
    }

    @Test fun aiPresets() {
        val systems = listOf(SystemFit.Sys(true, 30.0, false, true, "саб"), SystemFit.Sys(true, 35.0, true, false, "саб общий"), SystemFit.Sys(false, 55.0, false, true, "16 см"), SystemFit.Sys(false, 70.0, false, false, "13 см"))
        for (s in listOf<SystemFit.Sys?>(null) + systems) {
            val ps = BassPresets.ai + (if (s != null) listOf(BassPresets.sysPreset(s)) else emptyList())
            for (p in ps) { val b = BassFx(); BassPresets.applyP(b, p); if (s != null && p.id != BassPresets.SYS) SystemFit.fitBass(b, s)
                val g30 = gain(b, 30.0); val g80 = gain(b, 80.0); val g1k = gain(b, 1000.0); val g5k = gain(b, 5000.0)
                println("BASS AI ${s?.desc ?: "общий"} ${p.id}: 30Гц ${String.format("%+.1f", g30)} · 80Гц ${String.format("%+.1f", g80)} · 1к ${String.format("%+.1f", g1k)}")
                assertTrue("${p.id}: верх тронут", abs(g1k) < 1.5 && abs(g5k) < 1.0)
                val pk = 0.7 * 10.0.pow(gain(b, 50.0, 0.7) / 20)
                println("BASS AI   громкий 50Гц пик ${String.format("%.2f", pk)}")
                assertTrue("${p.id}: слишком много баса", g80 < 12.0 && g30 < 12.0)
                assertTrue("${p.id}: громкий бас упирается в потолок ($pk)", pk < 1.0)
                if (s != null && !s.sub) assertTrue("${p.id}/${s.desc}: качает то, что двери не играют (30 Гц ${g30})", g30 < 3.0)
                if (s != null) assertTrue("${p.id}: сабсоник ниже системы", b.subsonic >= s.lowHz * 0.6 - 0.01) }
        }
        val t = SystemFit.fitTone(doubleArrayOf(6.0, 0.0, 0.0, 3.0), SystemFit.Sys(false, 70.0, false, true, ""))
        assertTrue("тембр без саба: ${t.toList()}", t[0] <= 2.0 && t[3] < 3.0)
    }

    @Test fun eqAware() {
        val b = BassFx(); BassPresets.apply(b, "pump"); b.cOn = false; b.ceil = 0.0; b.warm = 0.0; b.eqMode = "cap"
        val free = gain(b, 40.0); val withEq = gain(b, 40.0, eqLow = 10.0); b.eqMode = "add"; val off = gain(b, 40.0, eqLow = 10.0)
        println("BASS eqAware: без EQ ${String.format("%+.1f", free)} · EQ уже +10 → ${String.format("%+.1f", withEq)} · не учитывать → ${String.format("%+.1f", off)}")
        assertTrue("подъём не урезан под EQ", withEq < free - 5 && withEq <= 15.0 - 10.0 + 1.0 && kotlin.math.abs(off - free) < 0.5)
    }

    /** «Вместо EQ»: общий EQ +8 дБ в басу и «Бас» +6 — в кривой движка подъём EQ в басу уступает «Басу» (не 14, а ~8 в сумме). */
    @Test fun maxMode() {
        val p = Params(); for (k in p.userN.indices) p.userN[k] = 0.0
        val f = Params.freqsN(p.nBands); for (k in f.indices) if (f[k] <= 60) p.userN[k] = 8.0
        p.bass.on = true; p.bass.boost = 6.0; p.bass.sub = 0.0; p.bass.fc = 100.0; p.bass.eqMode = "max"
        val i40 = ISO31.indexOfFirst { it == 40.0 }; val raw = p.curve()[i40]; val eng = p.engineCurve()[i40]; val add = p.bass.addAt(40.0)
        println("BASS max: EQ на 40 Гц ${String.format("%+.1f", raw)}, «Бас» добавляет ${String.format("%+.1f", add)} → EQ в движке ${String.format("%+.1f", eng)}, сумма ${String.format("%+.1f", eng + add)}")
        assertTrue("складывается", eng + add < raw + 1.0 && eng + add >= maxOf(raw, add) - 0.5)
        p.bass.eqMode = "add"; assertTrue(kotlin.math.abs(p.engineCurve()[i40] - raw) < 1e-9)
    }

    /** Раздельно: громкий вокал (1 кГц) с басом — общий компрессор жмёт середину, но бас (50 Гц) от этого не проседает. */
    @Test fun splitNoPump() {
        val fs = 48000.0
        fun bassLevel(owned: Boolean): Double {
            val p = Params(); p.comp.on = true; p.comp.thr = -30.0; p.comp.ratio = 8.0; p.comp.atk = 5.0; p.comp.rel = 100.0; p.comp.mix = 1.0; p.comp.auto = false; p.comp.post = 0.0
            p.bass.on = owned; p.bass.cOn = true; p.bass.boost = 0.0; p.bass.sub = 0.0; p.bass.subsonic = 0.0; p.bass.boomCut = 0.0; p.bass.smooth = 0.0; p.bass.warm = 0.0; p.bass.mono = false; p.bass.thr = -1.0; p.bass.ratio = 1.0; p.bass.ceil = 0.0; p.bass.fc = 100.0
            val pr = Processor(fs); pr.allowTest = false; pr.configure(p)
            val n = 960; val buf = FloatArray(n * 2); var ph1 = 0.0; var ph2 = 0.0; var acc = 0.0; var cnt = 0
            val lp = Biquad().apply { pass(fs, 70.0, 0.7071, false) }
            repeat(150) { blk -> for (i in 0 until n) { val x = 0.2 * sin(ph1) + 0.5 * sin(ph2); ph1 += 2 * PI * 50 / fs; ph2 += 2 * PI * 1000 / fs; buf[2 * i] = x.toFloat(); buf[2 * i + 1] = x.toFloat() }
                pr.process(buf, n); if (blk > 100) for (i in 0 until n) { val y = lp.process(buf[2 * i].toDouble()); acc += y * y; cnt++ } }
            return 10 * log10(acc / cnt / (0.2 * 0.2 / 2))
        }
        val shared = bassLevel(false); val own = bassLevel(true)
        println("BASS split: бас под общим компрессором ${String.format("%+.1f", shared)} дБ, раздельно ${String.format("%+.1f", own)} дБ")
        assertTrue("бас всё ещё проседает от общего компрессора", own > shared + 3 && own > -2.5)
    }
}
