package app.carsound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.*

/** «Оживить старые записи» и новый «Буст к EQ»: современный звук не трогается, старый — подтягивается, ничего не ломается. */
class ReviveTest {
    private val fs = 48000.0
    /** Розовый шум (фильтр Келлета): энергия на октаву одинаковая — как в среднем у современной записи. */
    private class Pink(seed: Long) { val r = java.util.Random(seed); var b0 = 0.0; var b1 = 0.0; var b2 = 0.0; var b3 = 0.0; var b4 = 0.0; var b5 = 0.0; var b6 = 0.0
        fun next(): Double { val w = r.nextGaussian() * 0.05; b0 = 0.99886 * b0 + w * 0.0555179; b1 = 0.99332 * b1 + w * 0.0750759; b2 = 0.96900 * b2 + w * 0.1538520
            b3 = 0.86650 * b3 + w * 0.3104856; b4 = 0.55000 * b4 + w * 0.5329522; b5 = -0.7616 * b5 - w * 0.0168980; val o = b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362; b6 = w * 0.115926; return o * 0.25 } }
    private fun run(rv: Revive, sec: Double, src: (Int) -> Double): Pair<Double, Double> { val n = 512; val buf = FloatArray(n * 2); var t = 0; var eIn = 0.0; var eOut = 0.0; var pk = 0.0
        val total = (sec * fs).toInt()
        while (t < total) { for (i in 0 until n) { val x = src(t + i).toFloat(); buf[2 * i] = x; buf[2 * i + 1] = x; eIn += x * x.toDouble() }
            rv.process(buf, n); for (i in 0 until n * 2) { val y = buf[i].toDouble(); assertTrue("NaN/∞", y.isFinite()); eOut += y * y / 2; pk = max(pk, abs(y)) }; t += n }
        return 10 * log10(eOut / eIn) to pk }

    @Test fun modernUntouched() {
        // как у настоящей записи — без инфранизов ниже 20 Гц (их приложение и так срезает: на слух их нет)
        val rv = Revive(fs); rv.amtLow = 1.0; rv.amtMid = 1.0; rv.amtTop = 1.0; val p = Pink(1); val sub = arrayOf(Biquad().apply { pass(fs, 20.0, 0.7071, true) }, Biquad().apply { pass(fs, 20.0, 0.7071, true) })
        val (gain, _) = run(rv, 20.0) { sub[1].process(sub[0].process(p.next())) }
        println("розовый шум: низ ${rv.low} каша ${rv.mud} нос ${rv.box} разборчивость ${rv.pres} шипение ${rv.hiss} гул ${rv.rumble} · громкость ${"%.2f".format(gain)} дБ")
        assertTrue(abs(rv.low) < 0.3 && abs(rv.mud) < 0.3 && abs(rv.box) < 0.3 && abs(rv.pres) < 0.3 && abs(rv.hiss) < 0.3 && !rv.rumble)
        assertTrue("громкость не меняется", abs(gain) < 0.5)
    }
    @Test fun oldRecordRevived() {
        // «старая запись»: низа нет (ФВЧ 150 Гц), горб 300 Гц +6 дБ, «нос» 1,1 кГц +5 дБ, глухой верх (ФНЧ 2,5 кГц), шипение плёнки
        val hp = arrayOf(Biquad().apply { pass(fs, 150.0, 0.7071, true) }, Biquad().apply { pass(fs, 150.0, 0.7071, true) })
        val bump = Biquad().apply { peaking(fs, 300.0, 1.2, 6.0) }; val nose = Biquad().apply { peaking(fs, 1100.0, 1.3, 5.0) }
        val lp = arrayOf(Biquad().apply { pass(fs, 2500.0, 0.7071, false) }, Biquad().apply { pass(fs, 2500.0, 0.7071, false) })
        val p = Pink(2); val hiss = java.util.Random(3)
        val rv = Revive(fs); rv.amtLow = 1.0; rv.amtMid = 1.0; rv.amtTop = 1.0
        val (gain, pk) = run(rv, 25.0) { t -> val env = if ((t / 24000) % 4 == 3) 0.02 else 1.0   // каждые 2 с — полсекунды тихо (видно шипение)
            lp[1].process(lp[0].process(nose.process(bump.process(hp[1].process(hp[0].process(p.next())))))) * env + hiss.nextGaussian() * 0.0015 }
        println("старая запись: низ ${"%.1f".format(rv.low)} каша ${"%.1f".format(rv.mud)} нос ${"%.1f".format(rv.box)} разборчивость ${"%.1f".format(rv.pres)} шипение ${"%.1f".format(rv.hiss)} гул ${rv.rumble} · громкость ${"%.2f".format(gain)} дБ, пик ${"%.2f".format(pk)}")
        assertTrue("низ подтянут", rv.low > 2.0); assertTrue("каша вырезана", rv.mud < -1.0); assertTrue("нос вырезан", rv.box < -1.0); assertTrue("середина разборчивее", rv.pres > 1.0)
        assertTrue("гул срезан", rv.rumble); assertTrue("глухой верх поднят", rv.top > 1.0); assertTrue("громкость в пределах", abs(gain) < 4.0)
        assertTrue("шипение плёнки в тихих местах приглушено: ${rv.hiss}", rv.hiss < -2.0)
    }
    /** Группы — каждая своим выключателем: включена только середина — низ и верх не трогаются; выключил середину — она уходит к нулю. */
    @Test fun groupsIndependent() {
        val hp = arrayOf(Biquad().apply { pass(fs, 150.0, 0.7071, true) }, Biquad().apply { pass(fs, 150.0, 0.7071, true) })
        val bump = Biquad().apply { peaking(fs, 300.0, 1.2, 6.0) }; val lp = arrayOf(Biquad().apply { pass(fs, 2500.0, 0.7071, false) }, Biquad().apply { pass(fs, 2500.0, 0.7071, false) })
        val p = Pink(7); val src = { _: Int -> lp[1].process(lp[0].process(bump.process(hp[1].process(hp[0].process(p.next()))))) }
        val rv = Revive(fs); rv.amtMid = 1.0
        run(rv, 15.0, src)
        println("только середина: низ ${rv.low} каша ${"%.1f".format(rv.mud)} верх ${rv.top} гул ${rv.rumble}")
        assertEquals(0.0, rv.low, 1e-9); assertEquals(0.0, rv.top, 1e-9); assertTrue(!rv.rumble); assertTrue(rv.mud < -1.0)
        rv.amtLow = 1.0; val m0 = rv.mud; run(rv, 1.0, src); assertTrue("включили низ — середина не прыгает", abs(rv.mud - m0) < 1.2)
        rv.amtMid = 0.0; run(rv, 1.0, src); assertEquals("выключили середину — к нулю", 0.0, rv.mud, 1e-9); assertTrue("низ идёт своим темпом (не быстрее ~1 дБ/с): ${rv.low}", rv.low in 0.1..2.3)
    }
    /** Магнитолы и файлы бывают на 44,1 и 96 кГц: анализ привязан к частоте — современная запись так же не трогается, старая так же оживает. */
    @Test fun otherRates() {
        for (r in doubleArrayOf(44100.0, 96000.0)) {
            fun go(rv: Revive, sec: Double, src: (Int) -> Double): Double { val n = 512; val buf = FloatArray(n * 2); var t = 0; var eIn = 0.0; var eOut = 0.0
                while (t < (sec * r).toInt()) { for (i in 0 until n) { val x = src(t + i).toFloat(); buf[2 * i] = x; buf[2 * i + 1] = x; eIn += x * x.toDouble() }
                    rv.process(buf, n); for (i in 0 until n * 2) { val y = buf[i].toDouble(); assertTrue("NaN/∞ на $r", y.isFinite()); eOut += y * y / 2 }; t += n }
                return 10 * log10(eOut / eIn) }
            val m = Revive(r); m.amtLow = 1.0; m.amtMid = 1.0; m.amtTop = 1.0; val p = Pink(11); val sub = arrayOf(Biquad().apply { pass(r, 20.0, 0.7071, true) }, Biquad().apply { pass(r, 20.0, 0.7071, true) })
            val g = go(m, 20.0) { sub[1].process(sub[0].process(p.next())) }
            println("$r Гц, розовый шум: низ ${"%.2f".format(m.low)} каша ${"%.2f".format(m.mud)} нос ${"%.2f".format(m.box)} разб ${"%.2f".format(m.pres)} верх ${"%.2f".format(m.top)} гул ${m.rumble} · громкость ${"%.2f".format(g)}")
            assertTrue("$r: современная не трогается", abs(m.low) < 0.3 && abs(m.mud) < 0.3 && abs(m.box) < 0.3 && abs(m.pres) < 0.3 && abs(m.top) < 0.3 && !m.rumble && abs(g) < 0.5)
            val hp = arrayOf(Biquad().apply { pass(r, 150.0, 0.7071, true) }, Biquad().apply { pass(r, 150.0, 0.7071, true) })
            val bump = Biquad().apply { peaking(r, 300.0, 1.2, 6.0) }; val nose = Biquad().apply { peaking(r, 1100.0, 1.3, 5.0) }
            val lp = arrayOf(Biquad().apply { pass(r, 2500.0, 0.7071, false) }, Biquad().apply { pass(r, 2500.0, 0.7071, false) }); val q = Pink(12)
            val o = Revive(r); o.amtLow = 1.0; o.amtMid = 1.0; o.amtTop = 1.0
            go(o, 25.0) { lp[1].process(lp[0].process(nose.process(bump.process(hp[1].process(hp[0].process(q.next())))))) }
            println("$r Гц, старая запись: низ ${"%.1f".format(o.low)} каша ${"%.1f".format(o.mud)} нос ${"%.1f".format(o.box)} разб ${"%.1f".format(o.pres)} верх ${"%.1f".format(o.top)} гул ${o.rumble}")
            assertTrue("$r: старая оживает", o.low > 2.0 && o.mud < -1.0 && o.box < -1.0 && o.pres > 1.0 && o.top > 1.0 && o.rumble)
        }
    }
    /** Вступление без баса (низ подтянут, гул срезан) → «дроп» с настоящим низом: лишний подъём и срез гула уходят быстро (~1,5 с), не мешая дропу. */
    @Test fun dropReleasesFast() {
        val rv = Revive(fs); rv.amtLow = 1.0; rv.amtMid = 1.0; rv.amtTop = 1.0; val p = Pink(21)
        val hp = arrayOf(Biquad().apply { pass(fs, 250.0, 0.7071, true) }, Biquad().apply { pass(fs, 250.0, 0.7071, true) })
        run(rv, 12.0) { hp[1].process(hp[0].process(p.next())) }
        val lowIntro = rv.low; assertTrue("во вступлении низ подтянут: $lowIntro", lowIntro > 1.5 && rv.rumble)
        run(rv, 1.5) { p.next() }
        println("вступление: низ ${"%.1f".format(lowIntro)} → через 1,5 с дропа ${"%.1f".format(rv.low)}, гул ${rv.rumble}")
        assertTrue("через 1,5 с дропа подъёма почти нет: ${rv.low}", rv.low < 0.4); assertTrue("срез гула снят", !rv.rumble)
    }
    /** Ровный плотный звук, тихо сведённый (стена гитар, синтезаторы): «пол» верха ровный, но это музыка, а не шипение —
     *  верх не приглушается (в 1.0.76 приглушался на 5–8 дБ: на тихой записи «Верх» делал звук тише на 1,2 LU). */
    @Test fun quietDenseNotHiss() {
        for (lvl in doubleArrayOf(0.25, 0.06, 0.015)) { val rv = Revive(fs); rv.amtTop = 1.0; val p = Pink(31)
            val sub = arrayOf(Biquad().apply { pass(fs, 20.0, 0.7071, true) }, Biquad().apply { pass(fs, 20.0, 0.7071, true) })   // без неслышных инфранизов (как у записи)
            val (g, _) = run(rv, 20.0) { t -> sub[1].process(sub[0].process(p.next())) * lvl * (0.75 + 0.25 * sin(2 * PI * 0.31 * t / fs)) }
            println("ровный звук ×$lvl: шипение ${"%.1f".format(rv.hiss)}, верх ${"%.1f".format(rv.top)}, громкость ${"%.2f".format(g)}")
            assertTrue("×$lvl: ровная музыка — не шипение: ${rv.hiss}", rv.hiss > -0.5); assertTrue("громкость та же", abs(g) < 0.3) }
    }
    @Test fun offIsBitExact() {
        val rv = Revive(fs); rv.amtLow = 0.0; rv.amtMid = 0.0; rv.amtTop = 0.0; val p = Pink(4); val buf = FloatArray(1024); for (i in buf.indices) buf[i] = p.next().toFloat(); val c = buf.copyOf()
        rv.process(buf, 512); assertTrue("выключено — звук как был", buf.contentEquals(c))
    }
    @Test fun silenceResets() {
        val rv = Revive(fs); rv.amtLow = 1.0; rv.amtMid = 1.0; rv.amtTop = 1.0; val hp = Biquad().apply { pass(fs, 200.0, 0.7071, true) }; val p = Pink(5)
        run(rv, 15.0) { hp.process(p.next()) }; assertTrue(rv.low > 1.0)
        run(rv, 2.0) { 0.0 }; assertEquals(0.0, rv.low, 1e-9)
    }
    @Test fun boostCurve() {
        val p = Params(); val pristine = p.boostCurve().copyOf()
        println("буст, ничего не настроено: " + pristine.joinToString(" ") { "%.1f".format(it) } + " · в среднем ${"%.2f".format(p.boostMean())}")
        assertTrue(pristine.all { it in 0.0..4.0 }); assertTrue(p.boostMean() in 0.7..2.0)
        val i60 = ISO31.indexOfFirst { abs(it - 63.0) < 2 }; val i3k = ISO31.indexOfFirst { abs(it - 3150.0) < 10 }; val i315 = ISO31.indexOfFirst { abs(it - 315.0) < 2 }
        assertTrue("каша не поднимается", pristine[i315] < pristine[i60] && pristine[i315] < pristine[i3k])
        p.masterP = "bass"; val bass = p.boostCurve().copyOf(); p.masterP = "vocal"; val voc = p.boostCurve().copyOf()
        assertTrue("бас-пресет — упор в низ", bass[i60] > voc[i60]); assertTrue("«Голос» — упор в середину", voc[i3k] >= bass[i3k])
        p.masterP = "rawbass"; val raw = p.boostCurve().copyOf(); assertTrue("без лимитера — слабее", raw.average() < bass.average())
        // EQ: свой подъём на 63 Гц — буст там меньше; свой вырез на 3 кГц — почти не трогаем
        p.masterP = ""; p.nBands = 31; p.userN.fill(0.0); p.userN[i60] = 6.0; p.userN[i3k] = -4.0; val eq = p.boostCurve()
        assertTrue("где поднял сам — меньше", eq[i60] < pristine[i60]); assertTrue("где вырезал — почти не трогаем", eq[i3k] < pristine[i3k] * 0.6)
        p.usePv = true; assertEquals(p.userIso(i60) + eq[i60], p.sum(i60), 1e-9)
    }
}
