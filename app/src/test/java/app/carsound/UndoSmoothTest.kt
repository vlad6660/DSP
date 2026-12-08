package app.carsound

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Любой пресет снимается (возвращается «как было»); «Сгладить наложение» реально убавляет сумму подъёмов низа. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])
class UndoSmoothTest {
    @Test fun undoEq() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val p = Params(); for (i in p.userN.indices) p.userN[i] = if (i == 3) 2.5 else 0.0; p.toneOn = true; p.tone[0] = 1.0
        val was = p.userN.copyOf()
        PresetUndo.apply(ctx, "eq", "aieq_warm", p) { AiPresets.applyEq(it, "aieq_warm") }
        assertEquals("aieq_warm", PresetUndo.current(ctx, "eq", p))
        PresetUndo.apply(ctx, "eq", "aieq_v", p) { AiPresets.applyEq(it, "aieq_v") }   // переключили пресет — «как было» остаётся первым
        assertEquals("aieq_v", PresetUndo.current(ctx, "eq", p))
        assertTrue(PresetUndo.undo(ctx, "eq", p))
        assertArrayEquals(was, p.userN, 1e-9); assertEquals(1.0, p.tone[0], 1e-9)
        assertNull(PresetUndo.current(ctx, "eq", p))
        // правили руками после пресета — пресет уже не «стоит»
        PresetUndo.apply(ctx, "tone", "t", p) { it.tone[0] = 4.0 }; p.tone[0] = 3.0; assertNull(PresetUndo.current(ctx, "tone", p))
    }
    @Test fun smooth() {
        val p = Params(); p.toneOn = true; p.tone[0] = 6.0; p.bbOn = true; p.bbHz = 60.0; p.bbDb = 8.0; p.smartLoud = true; p.smartLoudAmt = 1.4; p.ldBase = 4.0
        BassPresets.apply(p.bass, "pump"); p.bass.eqMode = "add"
        val (t0, _) = p.stackLow(); val ch = p.smoothStack(); val (t1, parts) = p.stackLow()
        println("SMOOTH $t0 → $t1 · $ch · $parts")
        assertTrue("не сгладило: $t0 → $t1", t1 <= 11.01 && t1 < t0 - 3)
        assertTrue(ch.isNotEmpty()); assertEquals("max", p.bass.eqMode); assertTrue(p.bbSmart)
    }

    @Test fun mixNoSum() {
        val p = Params(); MasterPresets.mix(p, listOf("phonk", "quiet"))
        val ph = MasterPresets.list.first { it.id == "phonk" }.tone!!; val qu = MasterPresets.list.first { it.id == "quiet" }.tone!!
        println("MIX phonk+quiet tone=${p.tone.toList()} comp=${p.comp.style}/${p.comp.place} lim=${p.lim.preset} bass=${p.bass.preset} ld=${p.smartLoudAmt}/${p.ldBase} bb=${p.bbOn} ${p.bbHz} ${p.bbDb}")
        for (i in 0..3) assertTrue("полоса $i сложилась: ${p.tone[i]}", p.tone[i] <= maxOf(ph[i], qu[i]) + 1e-9)
        assertEquals("quiet", p.comp.place)
        val h = Params(); h.setListen("hp"); MasterPresets.mix(h, listOf("phonk", "edm", "trap"))
        println("MIX hp tone=${h.tone.toList()} dess=${h.deEss} comp=${h.comp.place}")
        assertTrue(h.tone[3] <= 2.5 && h.deEss >= 0.4 && h.comp.place == "hp")
    }
    @Test fun deEss() {
        val fs = 48000.0
        fun run(amount: Double, sig: (Int) -> Double): Pair<Double, Double> { val d = DeEsser(fs).apply { this.amount = amount }; val n = 4800; val b = FloatArray(n * 2); var maxDiff = 0.0; var hiIn = 0.0; var hiOut = 0.0
            var t = 0; repeat(20) { for (i in 0 until n) { val x = sig(t + i); b[2 * i] = x.toFloat(); b[2 * i + 1] = x.toFloat() }
                val inp = b.copyOf(); d.process(b, n); for (i in 0 until n * 2) maxDiff = maxOf(maxDiff, kotlin.math.abs((b[i] - inp[i]).toDouble())); t += n }
            return maxDiff to d.lastCutDb }
        // обычная музыка (бас + голос) — звук бит-в-бит
        val (d1, _) = run(0.5) { i -> 0.3 * kotlin.math.sin(2 * Math.PI * 100 * i / fs) + 0.1 * kotlin.math.sin(2 * Math.PI * 1000 * i / fs) + 0.01 * kotlin.math.sin(2 * Math.PI * 7000 * i / fs) }
        // шипящая (громкий 7 кГц над тихой подложкой) — убавляется
        val (d2, cut) = run(0.5) { i -> 0.02 * kotlin.math.sin(2 * Math.PI * 200 * i / fs) + 0.3 * kotlin.math.sin(2 * Math.PI * 7000 * i / fs) }
        println("DESS обычное diff=$d1 · шипящая diff=$d2 cut=$cut дБ")
        assertTrue("обычный звук тронут: $d1", d1 < 1e-4)   // −80 дБ
        assertTrue("шипящая не убавлена: $cut", cut > 3.0)
    }

    @Test fun hpMove() {
        val p = Params(); p.setListen("hp")
        val a0 = p.hpAz().toList(); assertFalse(p.hpMoved()); assertEquals(0.0, p.hpDistDb(0), 1e-12)
        p.hpOff[0] = 60.0; p.hpDist[2] = 0.5
        assertTrue(p.hpMoved()); assertEquals(a0[0] + 60.0, p.hpAz()[0], 1e-9); assertEquals(6.02, p.hpDistDb(2), 0.01)
        val q = Params(); q.fromJson(p.toJson()); assertEquals(60.0, q.hpOff[0], 1e-9); assertEquals(0.5, q.hpDist[2], 1e-9)
        val c = p.copy(); assertEquals(60.0, c.hpOff[0], 1e-9)
        p.setListen("car"); assertFalse("сдвиги наушников протекли в машину", p.hpMoved()); p.setListen("hp"); assertEquals(60.0, p.hpOff[0], 1e-9)
        p.hpReset(); assertEquals(a0, p.hpAz().toList())
    }

    @Test fun ceilModes() {
        val p = Params(); MasterPresets.mix(p, listOf("phonk"))
        // 1.0.56: запас под усилитель магнитолы делает лимитер сам по громкости магнитолы — пресет оставляет потолок своего пресета лимитера
        assertTrue("обычный режим: потолок пресета лимитера (${p.lim.ceil})", !p.lim.on || p.lim.ceil <= -0.49)
        val q = Params(); CeilMode.soft = true; MasterPresets.mix(q, listOf("phonk"))
        val o = Params(); MasterPresets.apply(o, "phonk"); assertEquals("мягкий режим: пресет как в 1.0.39 (без бюджета)", o.tone[0], q.tone[0], 1e-9)
        val c2 = Params(); MasterPresets.mix(c2, listOf("phonk", "quiet")); val o2 = Params(); MasterPresets.apply(o2, "phonk"); MasterPresets.add(o2, "quiet")
        assertEquals("мягкий режим: сочетание как в 1.0.39", o2.tone[3], c2.tone[3], 1e-9)
        assertTrue("мягкий режим: пресет до самого потолка (${q.lim.ceil})", !q.lim.on || q.lim.ceil > MasterPresets.HEADROOM_CEIL)
        val h = Params(); h.setListen("hp"); MasterPresets.mix(h, listOf("phonk")); assertTrue("наушники без запаса", !h.lim.on || h.lim.ceil > MasterPresets.HEADROOM_CEIL)
        val r = Params(); r.fromJson(q.toJson()); assertTrue("режим — не часть снимка", r.softCeil()); CeilMode.soft = false
    }
}
