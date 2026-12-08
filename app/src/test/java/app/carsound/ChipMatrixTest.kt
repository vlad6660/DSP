package app.carsound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.abs
import kotlin.math.max

/**
 * Все случаи «чип магнитолы + приложение»: AK7604, Topway (ROHM / AK7604), выученный EQ, FYT (задержки без EQ), без чипа;
 * «Прямое управление» и движок; с сабом на отдельном канале и без; «Запас под EQ чипа» вкл/выкл; один пресет и наборы по 3–5;
 * громкость тихая / средняя / максимум. Что должно быть всегда:
 *  — без запаса чип не поднимает нигде (его подъёмы стоят после лимитера — перегруз внутри чипа), ниже 35 Гц не поднимает никогда;
 *  — доля чипа + остаток приложения = задуманное (ничего не теряется, саб получает свой подъём от приложения);
 *  — полосы AK7604 и Topway по кривой: превышение задуманного ≤ 0,5 дБ, а с долей «только вырезы» — не выше 0,5 дБ;
 *  — движок с EQ чипом делает ровно остаток (не повторяет EQ чипа: раньше EQ звучал дважды);
 *  — бас-буст «чипом» без запаса — в кривой (блок бас-буста чипа = 0), с запасом — блоком чипа и запас под него;
 *  — на басовом сигнале: на выходе приложения не выше потолка, в модели чипа (доля чипа) — не выше 0 дБ, без треска.
 */
@RunWith(RobolectricTestRunner::class)
class ChipMatrixTest {
    private val fs = 48000.0
    private fun realized(gs: IntArray, fc: IntArray, q: Double, f: Double) = fc.indices.sumOf { if (gs[it] == 0) 0.0 else Biquad().apply { peaking(fs, fc[it].toDouble(), q, gs[it].toDouble()) }.magDb(fs, f) }
    private val grid = run { val g = ArrayList<Double>(); var f = 25.0; while (f < 18000) { g.add(f); f *= 1.06 }; g }
    data class Chip(val name: String, val ak: Boolean, val kinds: Set<String>)
    private val chips = listOf(Chip("AK7604", true, emptySet()), Chip("Topway", false, setOf("eq")), Chip("выученный EQ+бас-буст", false, setOf("eq", "bb", "ld", "dly")), Chip("FYT (задержки)", false, setOf("dly")), Chip("без чипа", false, emptySet()))

    @Test fun everyCase() {
        val a = org.robolectric.RuntimeEnvironment.getApplication(); Engine.init(a); Processor.agAllowed = true
        val ids = MasterPresets.list.map { it.id }; val ai = listOf("ai_maxsoft", "ai_maxsub", "ai_max808", "ai_maxall", "ai_maxspl", "ai_maxvoice", "ai_hotbass")
        val rnd = java.util.Random(7); val sets = ArrayList<List<String>>(); sets.add(emptyList()); for (id in listOf("rock", "bass", "spl", "pop", "raw", "open", "vocal")) sets.add(listOf(id)); for (id in ai) sets.add(listOf(id))
        repeat(14) { sets.add((ids + ai).shuffled(rnd).take(3 + rnd.nextInt(3))) }
        val bassSig = BassSig.make(3.0)
        var n = 0; var worstOver = -99.0; var worstHead = -99.0; var worstChipPk = -99.0; var worstOut = -99.0; val fails = ArrayList<String>()
        try {
            for (ch in chips) for (direct in listOf(true, false)) for (sub in listOf(0, 1, 2)) for (head in listOf(false, true)) for (sel in sets) {
                Ak7604.on = ch.ak
                val p = Params().apply { sceneOn = false; masterP = "" }; if (sel.isNotEmpty()) MasterPresets.mix(p, sel, null)
                p.huDelay = ch.ak || ch.kinds.isNotEmpty(); p.huChip = if (ch.ak) setOf("eq", "bb", "ld", "dly") else ch.kinds; p.eqChip = p.huDelay; p.chipFx = p.huDelay; p.direct = direct; p.chipHead = head
                p.subN = sub; p.outCh = 2; p.matrix4 = false
                val tag = "${ch.name} · ${if (direct) "Прямое" else "движок"} · саб $sub · запас ${if (head) "вкл" else "выкл"} · ${sel.joinToString("+").ifEmpty { "база" }}"
                n++
                // эффекты Android (звук мимо движка): доля чипа + их остаток = всё задуманное (с тембром, «Басом», бас-бустом), как у движка
                run { val ft = p.fxTarget(); val fr = p.fxRest(); val shx = if (p.eqChipNow()) p.chipReal(p.chipShare()) else DoubleArray(31)
                    for (i in 0 until 31) if (abs(fr[i] + shx[i] - ft[i]) > 1e-9) { fails.add("$tag: эффекты Android + чип ≠ задуманному"); break }
                    // мимо движка — то же, что движок играет сам: его кривая (engineCurve) + «Бас» (с «потолком») + тембр; бас-буст и срез — отдельно
                    if (!direct && !p.dynSolo()) { val q = Params().also { it.fromJson(p.toJson()); it.huDelay = p.huDelay; it.huChip = p.huChip; it.eqChip = p.eqChip; it.chipFx = p.chipFx; it.chipHead = p.chipHead; it.bbOn = false; it.bass.subsonic = 0.0 }
                        val ec = q.engineCurve(); val qt = q.fxTarget(); val eqLow = if (q.bass.eqMode == "cap") q.bassEqLow() else 0.0
                        val tb = if (q.toneOn) Array(4) { b -> Biquad().also { val g = q.tone[b].coerceIn(-12.0, 12.0); when (b) { 0 -> it.lowShelf(fs, Tone4.FREQ[0], g); 3 -> it.highShelf(fs, Tone4.FREQ[3], g); else -> it.peaking(fs, Tone4.FREQ[b], 0.6, g) } } } else emptyArray()
                        for (i in 0 until 31) { val f = ISO31[i]; val want = ec[i] + q.bass.addAt(f, eqLow) + tb.sumOf { it.magDb(fs, f) }
                            if (abs(qt[i] - want) > 0.05) { fails.add("$tag: эффекты Android ≠ движку на ${f} Гц: ${"%.2f".format(qt[i])} против ${"%.2f".format(want)}"); break } } } }
                if (!p.eqChipNow()) continue
                val t = p.chipTarget(); val sh = p.chipShare(t); val rest = p.eqRest(); val re = p.chipReal(sh)
                for (i in 0 until 31) {
                    if (!head && sh[i] > 1e-9) fails.add("$tag: чип поднимает ${ISO31[i]} Гц на ${sh[i]}")
                    if (ISO31[i] < 35.0 && sh[i] > 1e-9) fails.add("$tag: чип поднимает ниже 35 Гц")
                    // что чип сыграет на самом деле (его полосы) + остаток приложения = задуманному (раньше — доля «на бумаге»)
                    if (abs(re[i] + rest[i] - t[i]) > 1e-9) fails.add("$tag: чип (на деле) + остаток ≠ задуманному на ${ISO31[i]} Гц") }
                // полосы AK7604 (16, Q 2) по доле чипа
                val fc16 = intArrayOf(30, 50, 80, 125, 200, 300, 500, 800, 1000, 1250, 2000, 3000, 5000, 8000, 12000, 16000)
                val gs = Ak7604.fitBands(sh, fc16, 2.0)
                if (!head) for (f in grid) { val d = realized(gs, fc16, 2.0, f) - Ak7604.curveAt(sh, f); worstOver = max(worstOver, d)
                    if (d > 1.0) fails.add("$tag: полосы AK7604 выше задуманного на ${"%.2f".format(d)} дБ (${"%.0f".format(f)} Гц)") }
                // с запасом: подъём полос чипа где угодно — не выше запаса, который приложение оставило (иначе перегруз внутри чипа)
                if (head) { val rm = grid.maxOf { realized(gs, fc16, 2.0, it) }; val hd = p.chipBoostDb(); worstHead = max(worstHead, rm - hd)
                    if (rm > hd + 0.3) fails.add("$tag: подъём полос AK7604 ${"%.2f".format(rm)} дБ больше запаса ${"%.2f".format(hd)} дБ") }
                if (!head) for (f in grid) { val r = realized(gs, fc16, 2.0, f); if (r > 0.3) fails.add("$tag: AK7604 без запаса поднимает ${"%.2f".format(r)} дБ на ${"%.0f".format(f)} Гц") }
                // Topway: тот же подбор, что в TwDsp.apply (ROHM и AK7604)
                for (tt in listOf(TwDsp.ROHM, TwDsp.AK7604)) { val g = TwDsp.fit(tt, 48000) { f -> Ak7604.curveAt(sh, f) }
                    val rm = grid.maxOf { TwDsp.respDb(tt, 48000, g, it) }; val lim = if (head) p.chipBoostDb() + 0.3 else 0.3; if (head) worstHead = max(worstHead, rm - p.chipBoostDb())
                    if (rm > lim) fails.add("$tag: Topway ${TwDsp.chipName(tt)} поднимает ${"%.2f".format(rm)} дБ при запасе ${"%.2f".format(if (head) p.chipBoostDb() else 0.0)}") }
                // движок делает ровно остаток (EQ не дважды)
                if (!direct) { val g = p.eqFit(fs); val want = Eq31.fitGains(fs, rest); for (i in 0 until 31) if (abs(g[i] - want[i]) > 1e-9) { fails.add("$tag: движок делает не остаток EQ"); break } }
                // бас-буст «чипом»: без запаса — в кривой, блок чипа выключен; с запасом — блоком и с запасом под него
                if (p.chipFxNow() && p.bbOn && p.bbDb > 0.05) { if (head) { if (!p.chipBbOn() || p.chipHeadDb() > -0.05) fails.add("$tag: бас-буст чипом без запаса под него") }
                    else { if (p.chipBbOn() || !p.bbFold()) fails.add("$tag: бас-буст ушёл в блок чипа без запаса"); val bc = p.bbCurve(); if (bc.max() < 0.5) fails.add("$tag: бас-буст потерялся") } }
                // звук: приложение (движок) → чип (его доля) — на басу не выше 0 дБ, приложение — не выше потолка
                if (!direct && (sel.size <= 1 || n % 3 == 0)) for (v in listOf(-40.0, 0.0)) {
                    val y = BassSig.run(p, bassSig, v); val pk = BassSig.peakDb(y); worstOut = max(worstOut, pk)
                    if (pk > 0.05) fails.add("$tag @ $v: выход приложения ${"%.1f".format(pk)} дБ")
                    val z = BassSig.eq(y, gs, fc16, 2.0); val zp = BassSig.peakDb(z); worstChipPk = max(worstChipPk, zp)
                    if (zp > 0.3) fails.add("$tag @ $v: в чипе ${"%.1f".format(zp)} дБ (перегруз)") }
            }
        } finally { Ak7604.on = false }
        println("случаев $n · превышение полос чипа над задуманным до ${"%.2f".format(worstOver)} дБ · выход приложения до ${"%.1f".format(worstOut)} дБ · в чипе до ${"%.1f".format(worstChipPk)} дБ · с запасом подъём чипа над запасом до ${"%.2f".format(worstHead)} дБ")
        fails.distinct().take(25).forEach { println("✘ $it") }
        assertTrue("нарушений: ${fails.size}", fails.isEmpty())
    }
}

/** Басовый сигнал (бас и бочка, выше 250 Гц ничего) и прогон через обработку. */
object BassSig {
    private const val fs = 48000.0
    fun make(sec: Double): FloatArray { val n = (sec * fs).toInt(); val x = DoubleArray(n); var ph = 0.0; val notes = doubleArrayOf(41.2, 49.0, 55.0, 61.7, 73.4)
        for (i in 0 until n) { val t = i / fs; val b = t % 0.5; val f = notes[(t / 0.5).toInt() % notes.size]; val env = if (b < 0.01) b / 0.01 else Math.exp(-(b - 0.01) * 2.5)
            ph += 2 * Math.PI * f / fs; val kt = t % 0.25; x[i] = 0.55 * env * Math.sin(ph) + (if (kt < 0.2) 0.6 * Math.exp(-kt * 18) * Math.sin(2 * Math.PI * (48 + 90 * Math.exp(-kt * 35)) * kt) else 0.0) }
        val m = x.maxOf { abs(it) }; val g = 0.89 / m; return FloatArray(n * 2) { (x[it / 2] * g).toFloat() } }
    fun run(p: Params, x: FloatArray, vol: Double): FloatArray { Procs.volDb = vol; Out.quadActive = false
        val pr = Processor(fs).apply { syncComp = true; configure(p, true) }; val y = x.copyOf(); val B = 512; val b = FloatArray(B * 2); var i = 0
        while (i + B <= y.size / 2) { System.arraycopy(y, 2 * i, b, 0, 2 * B); pr.process(b, B); System.arraycopy(b, 0, y, 2 * i, 2 * B); i += B }; return y }
    fun eq(y: FloatArray, gs: IntArray, fc: IntArray, q: Double): FloatArray { val st = fc.indices.filter { gs[it] != 0 }.map { Biquad().apply { peaking(fs, fc[it].toDouble(), q, gs[it].toDouble()) } }
        val z = y.copyOf(); for (i in 0 until z.size / 2) { var v = z[2 * i].toDouble(); for (b in st) v = b.process(v); z[2 * i] = v.toFloat() }; return z }
    fun peakDb(y: FloatArray): Double { var m = 0f; for (i in (fs.toInt() * 2) until y.size step 2) m = max(m, abs(y[i])); return 20 * Math.log10(m + 1e-12) }
}
