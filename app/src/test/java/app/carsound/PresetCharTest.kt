package app.carsound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/**
 * Характер пресета — по названию (сборка 182): басовые не зажимают бас, яркие не теряют верх.
 *  - басовые обычные пресеты: общий компрессор 3 полос вдвое мягче, повторно не делится, у остальных — как был;
 *  - у басовых обычных компрессор 3 полос — с половиной компенсации (вручную), у остальных — авто, как была;
 *  - антишипение в машине — по песне: постоянная яркость не срезается, всплеск — срезается;
 *  - басовый пресет от ИИ поверх «Громко и чисто» его не меняет (полоса 40 Гц у потолка чище лимитера).
 * Сборка 184 (хрип и динамика, карта обработки PROCESSING_MAP.md):
 *  - басовые «Максимальные»: лимитер «Запас под бас» без усиления на входе, Loudness 100 % без добавки, тепло «Баса» ≤ 15 %;
 *  - пресеты каналов сайта не включают компрессор и лимитер канала (кроме «Своё»); поставленные пресетом — выключаются один раз;
 *  - с сабом «Бас без саба» (гармоники) пресет не ставит — кроме пресетов, у которых это в названии.
 */
class PresetCharTest {
    private fun car() = Params().also { it.setListen("car") }

    @Test fun bassPresetsSofterComp() {
        val want = mapOf("phonk" to 2.0, "bass" to 2.0, "edm" to 2.0, "rap" to 2.25, "heavyrap" to 2.25, "spl" to 2.3, "oldschool" to 1.875)
        for ((id, r) in want) { val p = car(); MasterPresets.apply(p, id)
            assertTrue(id, p.comp.on && p.comp.mb); assertEquals(id, r, p.comp.ratio, 0.01); assertTrue(id, p.lim.bassPri)
            // компенсация — половина авто от новой степени (середина не перерастает отделённый бас)
            val auto = (0.5 * (-p.comp.thr) * (1 - 1 / r)).coerceIn(0.0, 12.0)
            assertTrue(id, !p.comp.auto); assertEquals(id, auto * 0.5, p.comp.makeup(), 0.06)
            MasterPresets.bassPriority(p); assertEquals("$id: повторно не делится", r, p.comp.ratio, 0.01) }
        // не басовые — степень пресета компрессора как была
        for (id in listOf("rock", "heavy", "city", "pop", "vocal")) { val p = car(); MasterPresets.apply(p, id)
            if (!p.comp.on || p.comp.style.isEmpty()) continue
            val m = CompPresets.music.first { it.id == p.comp.style }; val w = CompPresets.places.first { it.id == p.comp.place }
            val base = (1 + (m.ratio - 1) * w.ratio).coerceIn(1.0, 10.0)
            if (id != "vocal") assertEquals(id, base, p.comp.ratio, 0.01); assertTrue(id, p.comp.auto) }
    }

    private fun bright(n: Int, fs: Double, t0: Int, burst: IntRange?): FloatArray { val b = FloatArray(n * 2); for (i in 0 until n) { val t = (t0 + i) / fs
        val hf = if (burst != null && (t0 + i) in burst) 8.0 else 1.0
        val x = 0.4 * sin(2 * PI * 120 * t) + 0.25 * sin(2 * PI * 800 * t) + 0.15 * hf * (sin(2 * PI * 6500 * t) + sin(2 * PI * 8200 * t)); b[2 * i] = x.toFloat(); b[2 * i + 1] = x.toFloat() }; return b }

    @Test fun deEsserBySong() {
        val fs = 48000.0; val n = 480
        fun steady(adapt: Boolean): Double { val d = DeEsser(fs); d.amount = 0.3; d.adapt = adapt; var cut = 0.0
            for (k in 0 until 400) { d.process(bright(n, fs, k * n, null), n); if (k >= 300) cut = maxOf(cut, d.lastCutDb) }; return cut }
        val old = steady(false); val now = steady(true)
        assertTrue("одним порогом постоянная яркость срезается ($old дБ)", old > 1.0)
        assertTrue("по песне постоянная яркость не срезается ($now дБ)", now < 0.2)
        // всплеск верха (+18 дБ, 150 мс) после 4 с ровной яркости — срезается и по песне
        val d = DeEsser(fs); d.amount = 0.3; d.adapt = true; var cut = 0.0; val burst = (200 * n)..(200 * n + 7200)
        for (k in 0 until 230) { d.process(bright(n, fs, k * n, burst), n); if (k in 200..215) cut = maxOf(cut, d.lastCutDb) }
        assertTrue("всплеск срезается ($cut дБ)", cut > 1.5)
    }

    /** «Громко и чисто» у басовых от ИИ остаётся: его полоса 40 Гц у потолка чище лимитера (без неё на тонах 0 дБ бас качал середину). */
    @Test fun aiBassPresetKeepsLoudDq() {
        for (id in listOf("ai_phonk", "ai_floor", "ai_trap", "ai_ref")) { val r = AiPresets.build(car().also { it.eqDyn = true; it.dynEqP = "dq_loud" }, id, null, true)!!
            assertTrue(id, r.eqDyn); assertEquals(id, "dq_loud", r.dynEqP) }
    }

    @Test fun maxBassCleanLimiter() {
        for (id in listOf("ai_maxsoft", "ai_maxsub", "ai_max808", "ai_maxrock", "ai_maxall", "ai_maxspl")) { val r = AiPresets.build(car(), id, null, true)!!
            assertTrue(id, r.lim.on); assertEquals("$id: без усиления на входе", 0.0, r.lim.drive, 0.01); assertEquals(id, -1.5, r.lim.ceil, 0.01); assertEquals(id, 0.2, r.lim.soft, 0.01)
            assertEquals("$id: Loudness 100 %", 1.0, r.smartLoudAmt, 0.001); assertEquals(id, 0.0, r.ldBase, 0.001)
            assertTrue("$id: тепло ${r.bass.warm}", r.bass.warm <= 15.0 + 1e-9) }
    }

    @Test fun siteChannelPresetNoDyn() {
        val j = org.json.JSONObject().put("hp", 60).put("hpSl", 24).put("cOn", true).put("cThr", -16).put("cRat", 2).put("lOn", true).put("lCeil", -1)
        val p = car(); p.siteChPreset = "auto"; p.siteProc(p.corners[0], j)
        assertTrue("пресет: без компрессора канала", !p.corners[0].cOn); assertTrue("пресет: без лимитера канала", !p.corners[0].lOn); assertEquals(60.0, p.corners[0].hp, 0.0)
        p.siteChPreset = "own"; p.siteProc(p.corners[1], j)
        assertTrue("«Своё» — галочки руками остаются", p.corners[1].cOn && p.corners[1].lOn)
    }

    @Test fun channelDynMigration() {
        fun site(i: Int) = org.json.JSONObject().put("hp", 60).put("hpSl", 24).put("cOn", true).put("cThr", -16).put("cRat", 2).put("cAtt", 8).put("cRel", 180).put("lOn", true).put("lCeil", -1)
        val p0 = car(); p0.siteChPreset = "auto"
        for (i in 0..3) { p0.siteCh[i] = site(i); p0.corners[i].procFrom(site(i)) }
        p0.corners[3].lCeil = -3.0   // руками в приложении — не трогать
        val o = p0.toJson(); o.remove("chDynM")   // сохранение до сборки 184
        val p = Params(); p.fromJson(o)
        for (i in 0..2) assertTrue("канал $i: от пресета сайта — выключено", !p.corners[i].cOn && !p.corners[i].lOn)
        assertTrue("канал 3: поставлено руками — осталось", p.corners[3].cOn && p.corners[3].lOn)
        assertTrue(p.chDynMig)
        // после миграции включил руками те же значения — следующая загрузка не выключает
        p.corners[0].cOn = true; p.corners[0].lOn = true; val q = Params(); q.fromJson(p.toJson())
        assertTrue("включено руками после 184 — остаётся", q.corners[0].cOn && q.corners[0].lOn)
    }

    @Test fun subSystemNoVirtualBass() {
        val sub = SystemFit.Sys(true, 35.0, true, true, ""); val doors = SystemFit.Sys(false, 55.0, false, true, "")
        fun fitted(master: String, s: SystemFit.Sys) = car().also { it.vBass = 0.5; it.masterP = master; SystemFit.fit(it, s) }.vBass
        assertEquals("с сабом гармоники не нужны", 0.0, fitted("ai_hotbass", sub), 0.0)
        assertEquals("«Бас в грудь без саба» — как выбран", 0.5, fitted("ai_maxdoors", sub), 0.0)
        assertEquals("«Бас без саба» — как выбран", 0.5, fitted("ai_nosub", sub), 0.0)
        assertTrue("без саба — гармоники остаются", fitted("ai_hotbass", doors) >= 0.3)
    }
}
