package app.carsound

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class DspTest {
    init { Processor.agAllowed = false }
    private val fs = 48000.0

    @Test fun eqFitMatchesTarget() {
        val p = Params(); val t = doubleArrayOf(-6.0,-5.0,-3.0,-1.0,0.0,1.0,2.0,4.0,3.0,0.0,-1.0,-2.0,-2.0,-1.0,-1.0,-1.0,0.0,0.0,0.0,1.0,1.0,1.0,2.0,2.0,2.0,1.0,1.0,2.0,2.0,1.0,0.0)
        for (i in 0 until 31) p.userN[i] = t[i]
        // меряем АЧХ синусами через движок (без компрессора/лимитера)
        p.comp.on = false; p.lim.on = false; p.preGain = 0.0; p.autoHead = false
        var worst = 0.0
        for (i in 2 until 29) {
            val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, true)
            val n = 48000; val buf = FloatArray(n * 2); val f = ISO31[i]
            for (k in 0 until n) { val s = (0.1 * sin(2 * PI * f * k / fs)).toFloat(); buf[2 * k] = s; buf[2 * k + 1] = s }
            pr.process(buf, n)
            var e = 0.0; for (k in n / 2 until n) e += buf[2 * k].toDouble().pow(2)
            val db = 10 * log10(e / (n / 2) / (0.1 * 0.1 / 2))
            if (abs(db - t[i]) > 0.5) println("band $i f=$f got $db want ${t[i]}"); worst = max(worst, abs(db - t[i]))
        }
        println("EQ worst error dB: $worst")
        assertTrue("EQ error $worst", worst < 0.8)
    }

    @Test fun delaysExactLR() {
        val p = Params(); p.comp.on = false; p.lim.on = false; p.preGain = 0.0; p.sceneOn = true; p.matrix4 = false
        p.corners[0].ms = 1.0; p.corners[1].ms = 3.5
        val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, false)
        val n = 1024; val buf = FloatArray(n * 2); buf[0] = 1f; buf[1] = 1f
        pr.process(buf, n)
        val iL = (0 until n).maxByOrNull { abs(buf[2 * it]) }!!; val iR = (0 until n).maxByOrNull { abs(buf[2 * it + 1]) }!!
        println("L peak at $iL, R peak at $iR (ожидание 0 и 120 сэмплов: 2,5 мс)")
        assertEquals(0, iL); assertEquals(120, iR)
    }

    @Test fun limiterNeverExceedsCeiling() {
        val p = Params(); p.comp.on = false; p.lim.on = true; p.lim.ceil = -1.0; p.preGain = 6.0
        for (i in 0 until 31) p.userN[i] = 6.0
        val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, true)
        val n = 48000; val buf = FloatArray(n * 2)
        val r = java.util.Random(1)
        for (k in 0 until n) { val s = (r.nextGaussian() * 0.5).toFloat(); buf[2 * k] = s; buf[2 * k + 1] = -s }
        pr.process(buf, n)
        val ceil = 10.0.pow(-1.0 / 20).toFloat()
        var mx = 0f; for (x in buf) { assertFalse(x.isNaN()); mx = max(mx, abs(x)) }
        println("limiter max $mx (потолок $ceil)")
        assertTrue(mx <= ceil + 1e-5f)
    }

    @Test fun matrixRearIsAntiphase() {
        val p = Params(); p.comp.on = false; p.lim.on = false; p.preGain = 0.0; p.sceneOn = true; p.matrix4 = true; p.matrixKind = "classic"; p.separation = 1.0
        val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, false)
        fun corr(c: Int): Double {
            pr.allowTest = true; pr.testCorner = c
            val n = 24000; val buf = FloatArray(n * 2); pr.process(buf, n)
            var lr = 0.0; var ll = 0.0; var rr = 0.0
            for (k in 4000 until n) { val l = buf[2 * k].toDouble(); val r = buf[2 * k + 1].toDouble(); lr += l * r; ll += l * l; rr += r * r }
            return lr / sqrt(ll * rr + 1e-12)
        }
        val fl = corr(0); val rl = corr(2)
        println("corr L/R: ПЛ=$fl ЗЛ=$rl")
        assertTrue("тыл должен быть противофазным", rl < -0.3)
    }

    @Test fun cornerFilters() {
        val p = Params(); p.comp.on = false; p.lim.on = false; p.preGain = 0.0; p.sceneOn = true; p.matrix4 = false
        p.corners[0].hp = 200.0; p.corners[0].hpSl = 24
        val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, false)
        val n = 48000; val buf = FloatArray(n * 2)
        for (k in 0 until n) { val s = (0.2 * sin(2 * PI * 50 * k / fs)).toFloat(); buf[2 * k] = s; buf[2 * k + 1] = s }
        pr.process(buf, n)
        var mL = 0f; var mR = 0f; for (k in n / 2 until n) { mL = max(mL, abs(buf[2 * k])); mR = max(mR, abs(buf[2 * k + 1])) }
        val att = 20 * log10(mL / mR)
        println("ФВЧ 200 Гц 24 дБ/окт на 50 Гц: $att дБ")
        assertTrue(att < -20)
    }

    @Test fun speed() {
        val p = Params(); for (i in 0 until 31) p.userN[i] = if (i % 2 == 0) 3.0 else -2.0; p.sceneOn = true; p.matrix4 = true
        for (c in p.corners) { c.hp = 80.0; c.eq[3] = 2.0 }
        val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, true)
        val n = 512; val buf = FloatArray(n * 2); val t0 = System.nanoTime(); var blocks = 0
        while (blocks < 940) { for (k in buf.indices) buf[k] = ((k % 97) / 97f - 0.5f) * 0.3f; pr.process(buf, n); blocks++ }
        val sec = (System.nanoTime() - t0) / 1e9
        println("10 с звука обработано за $sec с")
        assertTrue(sec < 5)
    }

    /** Ровная АЧХ моно-сигнала (центр, голос) по левому выходу: разброс уровня синусов 100 Гц…10 кГц. */
    private fun centerRipple(p: Params): Double {
        var lo = 99.0; var hi = -99.0
        var f = 100.0
        while (f < 10000) {
            val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, false)
            val n = 9600; val buf = FloatArray(n * 2)
            for (k in 0 until n) { val s = (0.1 * sin(2 * PI * f * k / fs)).toFloat(); buf[2 * k] = s; buf[2 * k + 1] = s }
            pr.process(buf, n)
            var e = 0.0; for (k in n / 2 until n) e += buf[2 * k].toDouble().pow(2)
            val db = 10 * log10(e / (n / 2) / (0.1 * 0.1 / 2)); lo = min(lo, db); hi = max(hi, db); f *= 1.09
        }
        return hi - lo
    }

    @Test fun softMatrixNoCombOnVoice() {
        fun mk(kind: String) = Params().apply { comp.on = false; lim.on = false; preGain = 0.0; sceneOn = true; matrix4 = true; matrixKind = kind; separation = 0.8
            corners[0].ms = 0.0; corners[1].ms = 0.0; corners[2].ms = 2.0; corners[3].ms = 2.0; bassHz = 0.0 }
        val soft = centerRipple(mk("soft")); val classic = centerRipple(mk("classic"))
        println("center ripple: soft=$soft dB classic=$classic dB")
        assertTrue("мягкая матрица — голос без гребёнки ($soft дБ)", soft < 0.5)
        assertTrue("классическая с задержками на провод — тоже без гребёнки ($classic дБ)", classic < 0.5)
        val old = centerRipple(mk("classic").apply { matrixDelay = "corner" })
        assertTrue("классическая со своими задержками углов — как было, гребёнка есть ($old дБ)", old > 3)
    }

    @Test fun dspModeIsPureDelayNoEcho() {
        val p = Params(); p.comp.on = false; p.lim.on = false; p.preGain = 0.0; p.sceneOn = true; p.matrix4 = false; p.bassHz = 0.0
        p.corners[0].ms = 3.0; p.corners[1].ms = 0.0; p.corners[2].ms = 9.0; p.corners[3].ms = 7.0
        assertTrue("DSP: АЧХ ровная", centerRipple(p) < 0.2)
        p.bassHz = 100.0; val wb = centerRipple(p); println("DSP + бас вне сцены: ripple $wb dB"); assertTrue("с басом вне сцены — только лёгкая волна у раздела ($wb)", wb < 1.5)
        p.bassHz = 0.0
        // импульс: на выходе ровно один отклик на канал (эха нет)
        val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, false)
        val n = 4800; val buf = FloatArray(n * 2); buf[0] = 1f; buf[1] = 1f
        pr.process(buf, n)
        val hitsL = (0 until n).count { abs(buf[2 * it]) > 0.05 }; val hitsR = (0 until n).count { abs(buf[2 * it + 1]) > 0.05 }
        val atL = (0 until n).maxByOrNull { abs(buf[2 * it]) }!!; val atR = (0 until n).maxByOrNull { abs(buf[2 * it + 1]) }!!
        println("DSP impulse L at $atL (${hitsL} hits), R at $atR ($hitsR hits)")
        assertEquals(144, atL); assertEquals(0, atR); assertTrue(hitsL <= 2 && hitsR <= 2)
    }

    @Test fun quadKeepsCornersSeparate() {
        val p = Params(); p.comp.on = false; p.lim.on = false; p.preGain = 0.0; p.sceneOn = true
        p.corners[0].ms = 0.0; p.corners[1].ms = 1.0; p.corners[2].ms = 2.0; p.corners[3].ms = 3.0
        Out.quadActive = true
        val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, false)
        val n = 4800; val buf = FloatArray(n * 2); buf[0] = 1f; buf[1] = 1f; val q = FloatArray(n * 4)
        pr.process(buf, n, q)
        Out.quadActive = false
        val at = IntArray(4) { c -> (0 until n).maxByOrNull { abs(q[4 * it + c]) }!! }
        val hits = IntArray(4) { c -> (0 until n).count { abs(q[4 * it + c]) > 0.05 } }
        println("quad impulse at ${at.toList()} hits ${hits.toList()}")
        assertEquals(listOf(0, 48, 96, 144), at.toList()); assertTrue(hits.all { it <= 2 })
    }

    @Test fun faderAttenuatesFarPair() {
        val p = Params(); p.comp.on = false; p.lim.on = false; p.preGain = 0.0; p.sceneOn = true; p.fader = 0.5
        Out.quadActive = true
        val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, false)
        val n = 48000; val buf = FloatArray(n * 2); for (k in 0 until n) { val s = (0.1 * sin(2 * PI * 1000 * k / fs)).toFloat(); buf[2 * k] = s; buf[2 * k + 1] = s }
        val q = FloatArray(n * 4); pr.process(buf, n, q); Out.quadActive = false
        fun db(c: Int): Double { var e = 0.0; for (k in n / 2 until n) e += q[4 * k + c].toDouble().pow(2); return 10 * log10(e / (n / 2) / 0.005) }
        println("fader +50%: FL ${db(0)} RL ${db(2)}")
        assertEquals(0.0, db(0), 0.2); assertEquals(-6.0, db(2), 0.3)
    }

    @Test fun matrixByCarFollowsSpeakers() {
        val p = Params(); p.comp.on = false; p.lim.on = false; p.preGain = 0.0; p.sceneOn = true; p.matrix4 = true; p.matrixKind = "classic"; p.matrixPos = "car"; p.separation = 0.8
        val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, false)
        fun lr(c: Int): DoubleArray {
            pr.allowTest = true; pr.testCorner = c
            val n = 24000; val buf = FloatArray(n * 2); pr.process(buf, n)
            var lrs = 0.0; var ll = 0.0; var rr = 0.0
            for (k in 4000 until n) { val l = buf[2 * k].toDouble(); val r = buf[2 * k + 1].toDouble(); lrs += l * r; ll += l * l; rr += r * r }
            return doubleArrayOf(10 * log10(ll / rr), lrs / sqrt(ll * rr + 1e-12))
        }
        val fl = lr(0); val fr = lr(1); val rl = lr(2)
        println("by car az=${pr.azimuth.toList()} FL L/R ${fl[0]} dB corr ${fl[1]}; FR ${fr[0]} dB; RL corr ${rl[1]}")
        assertTrue("ПЛ громче слева", fl[0] > 2); assertTrue("ПП громче справа", fr[0] < -2); assertTrue("тыл — с фазовым сдвигом (меньше корреляция)", rl[1] < fl[1])
    }

    /** Сумма Л+П (так питается саб магнитолы) в диапазоне 30–90 Гц при сильно разных задержках Л и П. */
    private fun subRipple(p: Params): Double {
        var lo = 99.0; var hi = -99.0; var f = 25.0
        while (f < 60) {
            val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, false)
            val n = 48000; val buf = FloatArray(n * 2)
            for (k in 0 until n) { val s = (0.1 * sin(2 * PI * f * k / fs)).toFloat(); buf[2 * k] = s; buf[2 * k + 1] = s }
            pr.process(buf, n)
            var e = 0.0; for (k in n / 2 until n) e += (buf[2 * k] + buf[2 * k + 1]).toDouble().pow(2)
            val db = 10 * log10(e / (n / 2) / (0.2 * 0.2 / 2)); lo = min(lo, db); hi = max(hi, db); f *= 1.12
        }
        return hi - lo
    }

    @Test fun bassOutsideSceneKeepsSub() {
        fun mk(b: Double, m4: Boolean) = Params().apply { comp.on = false; lim.on = false; preGain = 0.0; sceneOn = true; matrix4 = m4; matrixKind = "classic"; bassHz = b
            corners[0].ms = 0.0; corners[1].ms = 4.0; corners[2].ms = 1.0; corners[3].ms = 6.0 }
        val off = subRipple(mk(0.0, false)); val on = subRipple(mk(100.0, false)); val offM = subRipple(mk(0.0, true)); val onM = subRipple(mk(100.0, true))
        println("sub L+R ripple 25-60 Hz: DSP off=$off on=$on; classic matrix off=$offM on=$onM")
        assertTrue("бас вне сцены: саб ровный ($on)", on < 1.5); assertTrue("в матрице тоже ($onM)", onM < 1.5)
    }

    @Test fun autoLevelCloserIsQuieter() {
        val p = Params(); p.autoLevel = true; p.delaySrc = "head"; p.head[0] = -0.5; p.head[2] = 1.0
        val a = p.autoLevelDb(); println("auto level ${a.toList()} dist ${(0..1).map { p.dist(it) }}")
        assertTrue(a[0] < a[1]); assertEquals(0.0, a[1], 1e-9)
    }

    // ---- обработка каждого канала: работает во всех режимах ----
    private fun modes(): List<Pair<String, (Params) -> Unit>> = listOf(
        "DSP" to { p -> p.sceneOn = true; p.matrix4 = false },
        "матрица мягкая" to { p -> p.sceneOn = true; p.matrix4 = true; p.matrixKind = "soft" },
        "матрица классическая" to { p -> p.sceneOn = true; p.matrix4 = true; p.matrixKind = "classic" },
        "матрица по машине" to { p -> p.sceneOn = true; p.matrix4 = true; p.matrixKind = "classic"; p.matrixPos = "car" },
        "4 канала" to { p -> p.sceneOn = true },
        "задержки у магнитолы" to { p -> p.sceneOn = false }
    )
    /** Уровень синуса f (амплитуда a) на выходе: левый канал (или FL при 4 каналах). */
    private fun outDb(p: Params, f: Double, a: Double, quad: Boolean): Double {
        Out.quadActive = quad
        val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, false)
        val n = 48000; val buf = FloatArray(n * 2)
        for (k in 0 until n) { val s = (a * sin(2 * PI * f * k / fs)).toFloat(); buf[2 * k] = s; buf[2 * k + 1] = s }
        val q = if (quad) FloatArray(n * 4) else null
        pr.process(buf, n, q); Out.quadActive = false
        var e = 0.0; var pk = 0.0
        for (k in n / 2 until n) { val v = if (q != null) q[4 * k].toDouble() else buf[2 * k].toDouble(); e += v * v; pk = max(pk, abs(v)) }
        lastPeak = pk
        return 10 * log10(e / (n / 2) / (a * a / 2))
    }
    private var lastPeak = 0.0
    // меряем один канал (ПЛ): остальные заглушены, чтобы в матрице по машине (где в левый выход по геометрии попадает и ПП) мерился именно он
    private fun base() = Params().apply { comp.on = false; lim.on = false; preGain = 0.0; bassHz = 0.0; separation = 0.0; for (k in 1..3) corners[k].mute = true }

    @Test fun channelBassBoostAllModes() {
        for ((name, set) in modes()) {
            val p0 = base(); set(p0); val ref = outDb(p0, 40.0, 0.05, name == "4 канала")
            val p = base(); set(p); p.corners[0].bb = 6.0; p.corners[0].bbHz = 80.0
            val g = outDb(p, 40.0, 0.05, name == "4 канала") - ref
            println("буст баса [$name]: +${"%.2f".format(g)} дБ на 40 Гц")
            assertEquals("буст баса в режиме $name", 6.0, g, 0.8)
        }
    }

    @Test fun channelCompressorAllModes() {
        for ((name, set) in modes()) {
            val p0 = base(); set(p0); val ref = outDb(p0, 1000.0, 0.5, name == "4 канала")
            val p = base(); set(p); p.corners[0].cOn = true; p.corners[0].cThr = -20.0; p.corners[0].cRat = 4.0
            val g = outDb(p, 1000.0, 0.5, name == "4 канала") - ref
            println("компрессор канала [$name]: ${"%.2f".format(g)} дБ")
            assertTrue("компрессор сжимает в режиме $name ($g)", g < -6)
        }
    }

    @Test fun channelLimiterAllModes() {
        for ((name, set) in modes()) {
            val p = base(); set(p); p.corners[0].lOn = true; p.corners[0].lCeil = -6.0
            if (name.startsWith("матрица")) continue   // в матрице угол смешивается с другими — потолок держит угол, а не выход; проверяем ниже отдельно
            outDb(p, 1000.0, 0.9, name == "4 канала")
            println("лимитер канала [$name]: пик ${"%.3f".format(lastPeak)} (потолок 0,501)")
            assertTrue("лимитер держит потолок в режиме $name", lastPeak <= 0.502)
        }
        // в матрице: угол ПЛ один (тест-угол) — его сигнал не выше потолка
        val p = base(); p.sceneOn = true; p.matrix4 = true; p.corners[0].lOn = true; p.corners[0].lCeil = -12.0
        val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, false); pr.allowTest = true; pr.testCorner = 0
        val n = 24000; val buf = FloatArray(n * 2); pr.process(buf, n)
        assertTrue("лимитер угла в матрице сработал", pr.dyn[0].lCut > 0.5)
    }

    @Test fun channelFiltersWithoutAppDelays() {
        val p = base(); p.sceneOn = false; p.corners[0].hp = 200.0; p.corners[0].hpSl = 24
        val lo = outDb(p, 50.0, 0.1, false); val mid = outDb(p, 2000.0, 0.1, false)
        println("ФВЧ 200 без задержек: 50 Гц ${"%.1f".format(lo)} дБ, 2 кГц ${"%.1f".format(mid)} дБ")
        assertTrue(lo < -30); assertEquals(0.0, mid, 0.3)
    }

    /** Перетаскивание головы меняет ТОЛЬКО задержки: громкость каждого выхода (широкополосный шум) остаётся той же. */
    @Test fun headMovesOnlyDelays() {
        fun level(p: Params): DoubleArray {
            val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, false)
            val n = 96000; val buf = FloatArray(n * 2); val r = java.util.Random(3)
            for (k in 0 until n) { val s = (r.nextGaussian() * 0.05).toFloat(); buf[2 * k] = s; buf[2 * k + 1] = (r.nextGaussian() * 0.05).toFloat() }
            pr.process(buf, n)
            var l = 0.0; var rr = 0.0; for (k in n / 4 until n) { l += buf[2 * k].toDouble().pow(2); rr += buf[2 * k + 1].toDouble().pow(2) }
            return doubleArrayOf(10 * log10(l), 10 * log10(rr))
        }
        for ((name, set) in modes().filter { it.first != "4 канала" && it.first != "задержки у магнитолы" }) {
            val a = Params().apply { comp.on = false; lim.on = false; preGain = 0.0; set(this); delaySrc = "head"; head[0] = -0.4; head[2] = 1.2; headDelays() }
            val b = Params().apply { comp.on = false; lim.on = false; preGain = 0.0; set(this); delaySrc = "head"; head[0] = 0.5; head[2] = 1.9; headDelays() }
            val la = level(a); val lb = level(b)
            val a0 = Params().apply { comp.on = false; lim.on = false; preGain = 0.0; set(this); bassHz = 0.0; delaySrc = "head"; head[0] = -0.4; head[2] = 1.2; headDelays() }
            val b0 = Params().apply { comp.on = false; lim.on = false; preGain = 0.0; set(this); bassHz = 0.0; delaySrc = "head"; head[0] = 0.5; head[2] = 1.9; headDelays() }
            println("  без баса вне сцены: R ${"%.2f".format(level(b0)[1] - level(a0)[1])}, a.cornersDb=${a.corners.map { it.db }} b=${b.corners.map { it.db }}")
            println("голова [$name]: L ${"%.2f".format(lb[0] - la[0])} дБ, R ${"%.2f".format(lb[1] - la[1])} дБ; задержки ${a.corners.map { it.ms }} → ${b.corners.map { it.ms }}")
            val tol = if (name == "матрица классическая" || name == "матрица по машине") 1.2 else 0.5
            assertEquals("громкость L не зависит от головы [$name]", 0.0, lb[0] - la[0], tol); assertEquals("громкость R [$name]", 0.0, lb[1] - la[1], tol)
        }
    }

    /** То же, но музыка «по центру» (Л = П, как голос и бас): громкость выхода и акустической суммы Л+П (телефон, саб). */
    @Test fun headCorrelatedLevel() {
        fun level(p: Params): DoubleArray {
            val pr = Processor(fs).apply { syncComp = true }; pr.configure(p, false)
            val n = 96000; val buf = FloatArray(n * 2); val r = java.util.Random(3)
            // розовый-ish: сумма шума с ФНЧ — больше низа, как в музыке
            var lp = 0.0
            for (k in 0 until n) { val w = r.nextGaussian() * 0.05; lp = 0.97 * lp + 0.03 * w * 6; val s = (w * 0.5 + lp).toFloat(); buf[2 * k] = s; buf[2 * k + 1] = s }
            pr.process(buf, n)
            var l = 0.0; var rr = 0.0; var sum = 0.0; for (k in n / 4 until n) { val a = buf[2 * k].toDouble(); val b = buf[2 * k + 1].toDouble(); l += a * a; rr += b * b; sum += (a + b) * (a + b) }
            return doubleArrayOf(10 * log10(l), 10 * log10(rr), 10 * log10(sum))
        }
        for ((name, set) in modes().filter { it.first != "4 канала" && it.first != "задержки у магнитолы" }) {
            val res = ArrayList<String>()
            val ref = level(Params().apply { comp.on = false; lim.on = false; preGain = 0.0; set(this); delaySrc = "head"; head[0] = -0.37; head[2] = 1.18; headDelays() })
            for ((hx, hz) in listOf(-0.6 to 0.9, 0.5 to 1.0, -0.3 to 2.0, 0.0 to 1.5)) {
                val l = level(Params().apply { comp.on = false; lim.on = false; preGain = 0.0; set(this); delaySrc = "head"; head[0] = hx; head[2] = hz; headDelays() })
                res.add("(${hx},${hz}): L ${"%+.2f".format(l[0] - ref[0])} R ${"%+.2f".format(l[1] - ref[1])} L+R ${"%+.2f".format(l[2] - ref[2])}")
            }
            println("коррелированный [$name]: " + res.joinToString("; "))
        }
    }

    @Test fun sceneArrows() {
        val p = Params(); p.matrix4 = false; p.sceneStep = 1
        // «→»: каждое нажатие — левому +1 сэмпл (звук уходит вправо); правый не трогается
        assertTrue(p.arrow(1, 0).startsWith("ПЛ +1 сэмпл")); assertTrue(p.arrow(1, 0).startsWith("ПЛ +1 сэмпл"))
        p.arrow(1, 0); p.arrow(1, 0)
        assertEquals(4, p.sceneOff[0]); assertEquals(0, p.sceneOff[1])
        // «←» ровно отменяет: тот же левый −1; дальше влево — задержка уже правому
        assertTrue(p.arrow(-1, 0).startsWith("ПЛ −1 сэмпл")); for (k in 0 until 3) p.arrow(-1, 0)
        assertEquals(0, p.sceneOff[0]); assertEquals(0, p.sceneOff[1])
        assertTrue(p.arrow(-1, 0).startsWith("ПП +1 сэмпл")); assertEquals(-1, p.scenePos()[0])
        assertEquals("", p.arrow(0, 1))   // вперёд в «Как DSP» некуда
        p.sceneReset(); p.matrix4 = true
        assertEquals("", p.arrow(0, 1))   // матрица «как DSP»: задержки только на провода Л/П — вперёд/назад некуда
        p.sceneReset(); p.matrixDelay = "corner"
        // по диагонали «↖»: дальний угол (ЗП) +2, соседние +1, ближний (ПЛ) не трогается
        p.arrow(-1, 1); assertEquals(listOf(0, 1, 1, 2), p.sceneOff.toList())
        p.arrow(1, -1); assertEquals(listOf(0, 0, 0, 0), p.sceneOff.toList())
        // «↓» (назад): передним +1; «↑» отменяет; ещё «↑» — задним +1
        assertTrue(p.arrow(0, -1).startsWith("ПЛ, ПП +1")); assertTrue(p.arrow(0, 1).startsWith("ПЛ, ПП −1")); assertTrue(p.arrow(0, 1).startsWith("ЗЛ, ЗП +1"))
        // любые нажатия: добавки не отрицательные, у ближнего угла 0; круг по всем сторонам возвращает в центр
        p.sceneReset(); p.sceneStep = 2
        for ((dx, dz) in listOf(1 to 0, 1 to 1, 0 to 1, -1 to 1, -1 to 0, -1 to -1, 0 to -1, 1 to -1)) { p.arrow(dx, dz); assertTrue(p.sceneOff.all { it >= 0 }); assertEquals(0, p.sceneOff.min()) }
        assertEquals(listOf(0, 0, 0, 0), p.sceneOff.toList())
        p.sceneStep = 1
        // в звуке: каждое нажатие — ровно сэмпл, ни одно не теряется (и при задержке угла с долями сэмпла)
        for (presses in 1..12) {
            val q = Params(); q.matrix4 = false; q.comp.on = false; q.lim.on = false; q.preGain = 0.0; q.bassHz = 0.0; q.levelComp = false
            q.corners[0].ms = 0.3137; q.corners[1].ms = 0.0
            for (k in 0 until presses) q.arrow(1, 0)
            val pr = Processor(fs).apply { syncComp = true }; pr.configure(q, false)
            val n = 2400; val buf = FloatArray(n * 2); buf[0] = 1f; buf[1] = 1f; pr.process(buf, n)
            val atL = (0 until n).maxByOrNull { abs(buf[2 * it]) }!!; val atR = (0 until n).maxByOrNull { abs(buf[2 * it + 1]) }!!
            val want = Math.round(0.3137e-3 * fs).toInt() + q.sceneOff[0] - q.sceneOff[1]
            assertEquals("нажатий $presses", want, atL - atR)
        }
    }
}
