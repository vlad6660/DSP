package app.carsound

import kotlin.math.*

// Динамика: компрессор, лимитер низа, лимитер, динамика канала.

/**
 * Компрессор: стерео-связанный, мягкое колено.
 *  - детектор по пикам или по средней громкости (RMS, окно 8 мс);
 *  - фильтр детектора: бас ниже scHp не управляет сжатием (песня не «качает» под бочку);
 *  - 3 полосы (160 Гц / 2,5 кГц, Линквиц-Райли 24 дБ/окт, сумма полос ровная): низ, середина и верх сжимаются отдельно;
 *  - параллельное сжатие (mix): сжатый звук подмешивается к исходному;
 *  - включение/выключение, смена режима и компенсации — плавно, без щелчков.
 */
class Compressor(private val fs: Double) {
    /** Поднимать ли отделённый бас вслед за компенсацией общего компрессора. Выключено (как задумано автором — бас и остальное
     *  раздельно): подъём (1.0.57–1.0.61) прибавлял басу 2,5–5 дБ, лимитер низа срезал это обратно — бас становился громче, но плоским
     *  (удар низа −4…−4,6 дБ к записи против −2,6…−3,9 в 1.0.56). С тех пор компрессор пресетов реально сжимает, и баланс держит сам. */
    companion object { @JvmStatic @Volatile var sideLift = false }
    private var thr = -18.0; private var ratio = 3.0; private var knee = 6.0; private var pg = 1.0
    private var aC = 0.0; private var rC = 0.0; private var gr = 0.0
    private var on = false; private var rms = false; private var mb = false; private var mixT = 1.0; private var scF = 0.0
    private val sc = Array(2) { Biquad() }
    private var msE = 0.0; private val msK = exp(-1.0 / (0.008 * fs))
    private var mixS = 0.0; private var mbS = 0.0; private var pgS = 1.0; private var gS = 1.0; private val gK = 1.0 / (1.5 * fs)
    // полосы: [канал][звено]
    private val lp1 = Array(2) { Array(2) { Biquad() } }; private val hp1 = Array(2) { Array(2) { Biquad() } }
    private val lp2 = Array(2) { Array(2) { Biquad() } }; private val hp2 = Array(2) { Array(2) { Biquad() } }
    private val apL = Array(2) { Array(2) { Biquad() } }; private val apH = Array(2) { Array(2) { Biquad() } }   // низ проходит тот же фазовый поворот, что середина+верх на 2,5 кГц
    private var xInit = false
    // «по громкости песни»: средняя громкость на входе детектора (растёт за ~3 с, спадает за ~12 с — тихий куплет после припева
    // не «подтягивается»), порог = она + смещение, в пределах базовый −6…+16 дБ; пауза — не считается
    private var adapt = false; private var aOff = 4.0; private var thrBase = -18.0; private var autoMk = false; private var mkPost = 0.0
    private var progE = 0.0; private var progOn = false
    // 3 полосы: низ (бас) сжимается как задумано пресетом — одним порогом (раньше так и было: 808 и бочка ровные, лимитер не забит),
    // «по песне» — середина и верх; их компенсация — от своего порога (множитель к общей)
    private var mkRel = 1.0; private var mkRelS = 1.0
    /** Порог сейчас, дБ (для графика и тестов). */
    val thrNow get() = thr
    private val grB = DoubleArray(3); private val msB = DoubleArray(3); private val aB = DoubleArray(3); private val rB = DoubleArray(3)
    private val bl = DoubleArray(3); private val br = DoubleArray(3)
    @Volatile var reduction = 0.0
    /** Насколько на самом деле прижато с учётом параллельного сжатия (смесь со звуком без сжатия), дБ: при смеси 0,6 и сжатии
     *  6 дБ громкие места тише всего на ~2,8 дБ — датчик «Звук плоский» раньше считал все 6. */
    fun effective(): Double { val r = reduction; if (r <= 0.0) return 0.0; val m = mixS.coerceIn(0.0, 1.0); return -20 * kotlin.math.log10((1 - m) + m * 10.0.pow(-r / 20)) }
    /** Для графика: уровень на датчике за блок, дБ (−120 — нет). */
    @Volatile var inDb = -120.0
    /** Пауза между треками: вход тише −60 дБ — сжатие не отпускается (держится, каким было). Иначе после «⏭» новый трек
     *  начинался без сжатия, но с полной компенсацией — первые доли секунды громче и «необработанно», потом проседал. */
    /** Пауза на входе обработки (ставит Processor по исходному звуку плеера — до EQ, где хвосты фильтров не мешают): сжатие держится. */
    @Volatile var pause = false
    /** Сжатие по полосам сейчас, дБ (низ, середина, верх) — для индикатора. */
    val bandRed = DoubleArray(3)
    val active get() = on || mixS > 1e-4
    private var lowOwned = false
    fun set(c: Comp, ownLow: Double = 0.0) {
        lowOwned = ownLow > 0
        on = c.on; thr = c.thr; ratio = max(1.0, c.ratio); knee = max(0.0, c.knee); pg = 10.0.pow(c.makeup() / 20.0)
        adapt = c.adapt; aOff = c.adaptOff; thrBase = c.thr; autoMk = c.auto; mkPost = c.post
        val at = max(0.1, c.atk); val rl = max(5.0, c.rel)
        aC = exp(-1.0 / (at * 1e-3 * fs)); rC = exp(-1.0 / (rl * 1e-3 * fs))
        // низ — медленнее (полпериода 40 Гц = 12 мс: быстрый компрессор искажал бы бас), верх — быстрее
        val ka = doubleArrayOf(2.0, 1.0, 0.5); val kr = doubleArrayOf(1.5, 1.0, 0.6)
        for (b in 0..2) { aB[b] = exp(-1.0 / (max(0.1, at * ka[b]) * 1e-3 * fs)); rB[b] = exp(-1.0 / (max(5.0, rl * kr[b]) * 1e-3 * fs)) }
        rms = c.rms; mixT = c.mix.coerceIn(0.0, 1.0)
        val f = max(c.scHp, ownLow).coerceIn(0.0, 400.0); if (f != scF) { scF = f; if (f > 0) for (b in sc) b.pass(fs, f, 0.7071, true) }
        if (c.mb && !mb && mbS < 1e-4) for (ch in 0..1) for (k in 0..1) { lp1[ch][k].reset(); hp1[ch][k].reset(); lp2[ch][k].reset(); hp2[ch][k].reset(); apL[ch][k].reset(); apH[ch][k].reset() }
        mb = c.mb
        if (adapt && progOn) setThr()   // после mb: компенсация полос зависит от режима (раньше считалась по старому — скачок на смене пресета)
        if (!xInit) { xInit = true; for (ch in 0..1) for (k in 0..1) { lp1[ch][k].pass(fs, 160.0, 0.7071, false); hp1[ch][k].pass(fs, 160.0, 0.7071, true)
            lp2[ch][k].pass(fs, 2500.0, 0.7071, false); hp2[ch][k].pass(fs, 2500.0, 0.7071, true); apL[ch][k].pass(fs, 2500.0, 0.7071, false); apH[ch][k].pass(fs, 2500.0, 0.7071, true) } }
    }
    /** Сколько сжала бы кривая на уровне x (дБ, ≥ 0) — для графика, когда сжимает Android (по уровню, который видит движок). */
    fun staticDb(x: Double): Double = if (x <= -119.0) 0.0 else -curve(x)
    /** То же при пороге t (компрессор Android «по песне»). */
    fun staticDbAt(x: Double, t: Double): Double = if (x <= -119.0) 0.0 else -curve(x, t)
    private fun curve(x: Double, t: Double = thr): Double {
        val d = x - t
        return when { 2 * d < -knee -> 0.0; 2 * abs(d) <= knee && knee > 0 -> (1 / ratio - 1) * (d + knee / 2).pow(2) / (2 * knee); else -> (1 / ratio - 1) * d }
    }
    private fun db(lv: Double) = if (lv < 1e-6) -120.0 else 20 * log10(lv)
    private fun mk(t: Double) = (0.5 * (-t) * (1 - 1 / ratio)).coerceIn(0.0, 12.0)
    private fun setThr() { val prog = 10 * log10(progE * 2 + 1e-12); thr = (prog + aOff).coerceIn(thrBase - 6.0, thrBase + 16.0)
        if (!autoMk) { mkRel = 1.0; return }
        if (mb) { pg = 10.0.pow(mk(thrBase) / 20.0); mkRel = 10.0.pow((mk(thr) - mk(thrBase)) / 20.0) } else { pg = 10.0.pow(mk(thr) / 20.0); mkRel = 1.0 } }
    /** side — бас, который сжимает свой компрессор «Баса» (раздельная работа): общий компрессор его не сжимает, но громкость
     *  (компенсацию и долю сжатого звука) даёт ему ту же, что и остальному звуку, — иначе баланс «бас / середина» уезжал
     *  на величину компенсации (до +12 дБ середине), и пресеты с басом звучали беднее басом, чем без пресета. */
    fun process(buf: FloatArray, n: Int, side: FloatArray? = null) {
        var mx = 0.0; var i = 0; var m0 = 0.0; var m1 = 0.0; var m2 = 0.0; var lMx = 0.0; var bE = 0.0
        while (i < n * 2) {
            mixS += ((if (on) mixT else 0.0) - mixS) * 0.002; val mkT = if (adapt && mb) mkRel else 1.0; if (mkRelS != mkT) { mkRelS += (mkT - mkRelS) * 0.002; if (abs(mkRelS - mkT) < 1e-9) mkRelS = mkT }; mbS += ((if (mb) 1.0 else 0.0) - mbS) * 0.001; pgS += (pg - pgS) * 0.002
            val l = buf[i].toDouble(); val r = buf[i + 1].toDouble(); val hold = pause
            var wl = 0.0; var wr = 0.0; var gNow = 0.0
            if (mbS < 0.9999) {
                // одна полоса
                val dl = if (scF > 0) sc[0].process(l) else l; val dr = if (scF > 0) sc[1].process(r) else r
                if (adapt) bE += 0.5 * (dl * dl + dr * dr)
                var lv = max(abs(dl), abs(dr))
                if (rms) { msE = msK * msE + (1 - msK) * 0.5 * (dl * dl + dr * dr); lv = sqrt(msE) * 1.4142 }
                if (lv > lMx) lMx = lv
                val tgt = curve(db(lv))
                gr = if (tgt < gr) aC * gr + (1 - aC) * tgt else if (hold) gr else rC * gr + (1 - rC) * tgt
                val g = 10.0.pow(gr / 20.0); val k = 1 - mbS
                wl += l * g * k; wr += r * g * k; gNow += g * k
                if (-gr > mx) mx = -gr
            }
            if (mbS > 1e-4) {
                if (adapt && mbS >= 0.9999) bE += 0.5 * (l * l + r * r)
                // три полосы: низ | середина | верх
                val lo = lp1[0][1].process(lp1[0][0].process(l)); val hi = hp1[0][1].process(hp1[0][0].process(l))
                val lo2 = lp1[1][1].process(lp1[1][0].process(r)); val hi2 = hp1[1][1].process(hp1[1][0].process(r))
                bl[0] = apL[0][1].process(apL[0][0].process(lo)) + apH[0][1].process(apH[0][0].process(lo))
                br[0] = apL[1][1].process(apL[1][0].process(lo2)) + apH[1][1].process(apH[1][0].process(lo2))
                bl[1] = lp2[0][1].process(lp2[0][0].process(hi)); bl[2] = hp2[0][1].process(hp2[0][0].process(hi))
                br[1] = lp2[1][1].process(lp2[1][0].process(hi2)); br[2] = hp2[1][1].process(hp2[1][0].process(hi2))
                var sl = 0.0; var sr = 0.0
                for (b in 0..2) {
                    var lv = max(abs(bl[b]), abs(br[b]))
                    if (rms) { msB[b] = msK * msB[b] + (1 - msK) * 0.5 * (bl[b] * bl[b] + br[b] * br[b]); lv = sqrt(msB[b]) * 1.4142 }
                    if (lv > lMx && !(b == 0 && lowOwned)) lMx = lv
                    val tgt = if (b == 0 && lowOwned) 0.0 else if (adapt && b == 0) curve(db(lv), thrBase) else curve(db(lv))
                    grB[b] = if (tgt < grB[b]) aB[b] * grB[b] + (1 - aB[b]) * tgt else if (hold) grB[b] else rB[b] * grB[b] + (1 - rB[b]) * tgt
                    var g = 10.0.pow(grB[b] / 20.0); if (b > 0 && mkRelS != 1.0) g *= mkRelS; sl += bl[b] * g; sr += br[b] * g
                    if (-grB[b] > mx) mx = -grB[b]
                }
                if (-grB[0] > m0) m0 = -grB[0]; if (-grB[1] > m1) m1 = -grB[1]; if (-grB[2] > m2) m2 = -grB[2]
                gNow += 10.0.pow(grB[1] / 20.0) * mbS
                wl += sl * mbS; wr += sr * mbS
            }
            buf[i] = (l * (1 - mixS) + wl * pgS * mixS).toFloat(); buf[i + 1] = (r * (1 - mixS) + wr * pgS * mixS).toFloat()
            // отделённый бас (свой компрессор у «Баса»): общий компрессор его не сжимает (раздельно), но если остальное после сжатия
            // и компенсации в среднем стало громче — бас поднимается на столько же (компенсация × среднее сжатие за ~1,5 с), чтобы баланс
            // остался задуманным. Ниже исходного не опускается: сжатие общего компрессора бас не касается и не «качает» его
            gS += (gNow - gS) * gK
            if (side != null && sideLift) { val k = ((1 - mixS) + mixS * max(1.0, pgS * gS)).toFloat(); side[i] *= k; side[i + 1] *= k }
            i += 2
        }
        reduction = if (on) mx else 0.0; bandRed[0] = m0; bandRed[1] = m1; bandRed[2] = m2; inDb = if (on) db(lMx) else -120.0
        if (adapt && n > 0 && !pause) { val e = bE / n
            if (10 * log10(e * 2 + 1e-12) > -45.0) {   // тишина и паузы средний уровень не трогают
                if (!progOn) { progE = e; progOn = true } else { val tau = if (e > progE) 3.0 else 12.0; val k = exp(-n / (tau * fs)); progE = k * progE + (1 - k) * e }
                setThr() } }
        else if (!adapt && thr != thrBase) thr = thrBase
    }
}

/**
 * Лимитер с просмотром вперёд: без щелчков, потолок в дБ.
 *  - drive: усиление на входе («максимайзер») — меняется плавно;
 *  - hold: удержание перед отпусканием — на басу усиление не дрожит в такт волне;
 *  - soft: мягкое ограничение — колено у потолка: пики плавно «подводятся» к потолку усилением (волна не скругляется — бас не хрипит).
 */
/**
 * Лимитер низа (перед общим): если пик получается из-за баса, убавляется ТОЛЬКО бас (ниже ~140 Гц) — ровно настолько,
 * чтобы пик встал под потолок. Голос, гитары, тарелки при ударе бочки не проседают («качели» общего лимитера уходят),
 * а общему лимитеру почти нечего делать. Просмотр вперёд 6 мс — бас убавляется заранее, плавно, без щелчка.
 */
class BassLimiter(private val fs: Double) {
    private val L = (fs * 0.006).toInt()
    // раздел Линквица–Райли 4-го порядка: низ и верх в сумме — ровная АЧХ (без провала и горба на 140 Гц)
    private var ch = 2; private var lp = Array(4) { Biquad() }; private var hp = Array(4) { Biquad() }
    private var hb = FloatArray(2 * (L + 1)); private var lb = FloatArray(2 * (L + 1)); private var w = 0
    private val qv = DoubleArray(L + 2); private val qIdx = LongArray(L + 2); private var qh = 0; private var qt = 0; private var t = 0L
    private var gs = 1.0; private val att = 1.0 / max(1.0, L / 3.0); private val rel get() = 1.0 / (fs * relMs / 1000.0)
    /** как до 1.0.40: убавлять низ при любом пике, даже если потолок пробивает верх (мягче, но «плоско») */
    var old = false
    @Volatile var maxCut = 0.0
    /** Текущее усиление низа (1 — не режет). */
    val gain get() = gs
    private fun init(c: Int) { ch = c
        lp = Array(2 * c) { Biquad().apply { pass(fs, 140.0, 0.7071, false) } }; hp = Array(2 * c) { Biquad().apply { pass(fs, 140.0, 0.7071, true) } }
        hb = FloatArray(c * (L + 1)); lb = FloatArray(c * (L + 1)); w = 0; qh = 0; qt = 0; gs = 1.0; cEnv = 0.0; cHold = 0 }
    init { init(2) }
    /** Чистый лист (после смены режима): в линиях не должно остаться старого звука. */
    fun reset() = init(ch)
    val latency get() = L
    // огибающая низа на выходе (как у оригинала: мгновенно вверх, держится 25 мс, вниз за ~80 мс) — для «не тише оригинала»
    private var cEnv = 0.0; private var cHold = 0; private val envHoldN = (fs * 0.025).toInt(); private val envRel = exp(-1.0 / (fs * 0.08))
    private val loA = DoubleArray(4); private val hiA = DoubleArray(4)
    /** ceilIn — потолок на входе общего лимитера (его потолок / его «усиление на входе»).
     *  ref — огибающая низа ИСХОДНОГО звука (на входе обработки) по сэмплам блока, refK — во сколько раз его масштабирует сама обработка
     *  (громкость DSP, ручной запас). Бас убавляется только до уровня баса оригинала, не ниже: остаток перегруза (он есть и в самой
     *  записи — громкие мастера идут до −0,5 дБ) берёт общий лимитер, коротко и на доли дБ. Раньше на громких записях лимитер низа
     *  срезал бас на 3–5 дБ НИЖЕ оригинала (резал бас за весь пик, в том числе за чужой) — «бас уступает верху», «плоский». */
    fun process(b: FloatArray, n: Int, chans: Int, ceilIn: Double, ref: DoubleArray? = null, refK: Double = 1.0) {
        if (chans != ch) init(chans)
        val N = L + 1; val Q = L + 2; var i = 0; var gSum = 0.0; var s = 0
        while (i < n * ch) {
            var need = 1.0; var loMax = 0.0
            for (k in 0 until ch) { val x = b[i + k].toDouble()
                val lo = lp[2 * k + 1].process(lp[2 * k].process(x)); val hi = hp[2 * k + 1].process(hp[2 * k].process(x))
                hb[w * ch + k] = hi.toFloat(); lb[w * ch + k] = lo.toFloat(); loA[k] = lo; hiA[k] = hi; if (abs(lo) > loMax) loMax = abs(lo) }
            if (loMax >= cEnv) { cEnv = loMax; cHold = envHoldN } else if (cHold > 0) cHold -= 1 else cEnv *= envRel
            val floor = if (ref != null && !old && cEnv > 1e-9) (refK * (if (pri) floorPriK else floorK) * ref[min(s, ref.size - 1)] / cEnv).coerceIn(0.0, 1.0) else 0.0
            for (k in 0 until ch) { val lo = loA[k]; val hi = hiA[k]; val y = hi + lo
                // пик из-за баса — убавить бас ровно настолько; если и без баса (голос, гитары) выше потолка — это работа общего лимитера:
                // бас тогда не трогаем (раньше он резался на все −12 дБ, и на громких записях баса становилось меньше)
                if (abs(y) > ceilIn && lo * y > 0 && abs(lo) > 1e-9 && (old || abs(hi) < ceilIn * 0.98)) {
                    // «как раньше»: бас уступает и пикам верха, но не больше чем на 4 дБ (раньше — сразу −12 дБ: на громких записях бас пропадал)
                    val nb = if (abs(hi) < ceilIn * 0.98) ((sign(y) * ceilIn - hi) / lo).coerceIn(0.25, 1.0) else 0.63
                    // «как раньше»: пик чуть выше потолка, а баса в нём мало — срезать бас пришлось бы в разы сильнее, чем сам перегруз,
                    // и он «нырял» бы на 150 мс после удара (808 качало). Такой пик берёт общий лимитер — на доли дБ, бас не трогается
                    val over = abs(y) / ceilIn
                    // доля: бас убавляется не больше чем на share × перегруз (в дБ), остальное — общему лимитеру (0 — без предела)
                    val nb2 = max(if (share > 0) max(nb, over.pow(-share)) else nb, floor)
                    if (!(old && nb < 0.7 && nb < 1.0 / (over * over * over))) need = min(need, nb2) } }
            while (qt > qh && qv[(qt - 1) % Q] >= need) qt--
            qv[qt % Q] = need; qIdx[qt % Q] = t; qt++
            while (qIdx[qh % Q] <= t - N) qh++
            val target = qv[qh % Q]
            // индексы очереди растут на каждый сэмпл: Int через ~12 ч на 48 кГц ушёл бы в минус (остаток < 0 → сбой блока,
            // обработка пересоздавалась). Сдвиг обоих на Q не меняет ни одной ячейки — звук бит в бит тот же
            if (qh >= Q) { val k = qh / Q * Q; qh -= k; qt -= k }
            gs += if (target < gs) (target - gs) * att else (target - gs) * rel
            val r = (w + 1) % N
            if (gs < 0.999) { val cut = -20 * log10(gs); if (cut > maxCut) maxCut = cut }
            for (k in 0 until ch) b[i + k] = hb[r * ch + k] + gs.toFloat() * lb[r * ch + k]
            gSum += gs; w = r; t++; i += ch; s++
        }
        lastAvgDb = if (n > 0) -20 * log10(max(1e-6, gSum / n)) else 0.0
    }
    /** Насколько в среднем убавлен бас за последний блок, дБ. */
    var lastAvgDb = 0.0; private set
    companion object { @JvmStatic @Volatile var share = 0.0; @JvmStatic @Volatile var relMs = 150.0; @JvmStatic @Volatile var floorK = 0.708; @JvmStatic @Volatile var floorPriK = 1.413 }
    /** «Бас главный»: пол выше */
    var pri = false
}

class Limiter(private val fs: Double) {
    private var ceil = 0.89; private var ceilS = 0.89; private var rel = 0.0; private var look = 240; private var ch = 2; private var buf = FloatArray(2 * 241); private var w = 0; private var g = 1.0; private var att = 0.0
    private var drive = 1.0; private var driveS = 1.0; private var holdN = 0; private var hc = 0; private var soft = 0.0; private var softS = 0.0
    // смена «просмотра вперёд» меняет длину линии задержки: звук затухает за 2 мс, линия меняется, звук возвращается — без щелчка
    private var lookT = 240; private var fade = 1f; private var mute = 0; private var first = true
    @Volatile var hits = 0; @Volatile var maxCut = 0.0; @Volatile var lastG = 1.0
    /** Для графика: пик на входе за блок (до усиления на входе), дБ. */
    @Volatile var inDb = -120.0; private var pkMx = 0.0
    // «Не упираться в потолок»: средняя работа лимитера за ~1 с; если он режет постоянно — вход плавно убавляется (до −12 дБ),
    // когда снова только редкие пики — плавно возвращается. Медленно (дБ в секунду) — без «качелей».
    private var guard = true; private var qT = 0.0; private var gTrimDb = 0.0; private var gTrimS = 1.0; private var grE = 0.0
    /** Насколько «анти-потолок» сейчас убавил вход, дБ (0 — не убавлял). */
    @Volatile var guardDb = 0.0
    /** Средняя работа лимитера за последний блок, дБ. */
    var lastAvgDb = 0.0; private set
    /** «Бас главный»: работа лимитера низа считается в «Не упираться в потолок» (весь звук чуть уступает басу) */
    var bassPri = false
    /** вес работы лимитера низа в «Не упираться в потолок». Замер: при 0 (лимитер низа трогает только бас) громкость на громких
     *  записях выше, но бас относительно середины падал на 2–5 дБ («плоский») — на тихих и средних записях поднятая середина
     *  упиралась, а убавлялся только бас. 0,8 — бас к середине как в 1.0.62, громкость не ниже 1.0.62 */
    companion object { @JvmStatic @Volatile var SOFT_MK = 0.9; @JvmStatic @Volatile var gBassW = 0.8; @JvmStatic @Volatile var gBassPri = 0.8; @JvmStatic @Volatile var gOn = 4.0 }
    private var inPk = 0.0
    /** «Анти-потолок», шаг 1 — до лимитера низа и лимитера: вход убавлен на столько, сколько решено (плавно). */
    /** «Держать запас по песне» (пресеты без сжатия): вход убавляется ровно под пики ЭТОЙ песни — быстро вниз, после 3 с без
     *  перегруза медленно вверх, не больше rideMax дБ. Раньше запас стоял постоянный «на худший случай» (весь подъём EQ, баса,
     *  Loudness) — пресеты без сжатия были на 4–9 дБ тише оригинала даже на тихих записях, где места хватало с избытком. */
    var ride = false; var rideMax = 0.0; private var rideHold = 0
    /** потолок для «запаса по песне» без лимитера (0 — потолок лимитера) */
    var rideCeil = 0.0
    /** начать «по песне» с полного запаса (без лимитера — ловить первые пики нечем): дальше громкость сама поднимется, если место есть */
    fun rideStart(db: Double) { gTrimDb = -db.coerceIn(0.0, 12.0); gTrimS = 10.0.pow(gTrimDb / 20.0); rideHold = (3 * fs).toInt(); guardDb = -gTrimDb }
    fun guardIn(b: FloatArray, n: Int, chans: Int) { inPk = 0.0; if (!guard && !ride && gTrimS >= 0.9999) return
        val gT = 10.0.pow(gTrimDb / 20.0); var i = 0
        while (i < n * chans) { gTrimS += (gT - gTrimS) * 0.001; for (k in 0 until chans) { val a = abs(b[i + k]).toDouble(); if (a > inPk) inPk = a; if (gTrimS < 0.9999) b[i + k] = (b[i + k] * gTrimS).toFloat() }; i += chans } }
    /** Шаг 2 — после: сколько резали лимитер и лимитер низа (бас), в среднем за ~1 с. Режут постоянно — вход медленно вниз; снова только пики — вверх. */
    fun guardUpdate(n: Int, bassCutDb: Double, rideOnly: Boolean = false) { if ((!guard && !ride) || n <= 0) return
        val dt = n / fs
        if (guard && !rideOnly) { val grB = max(lastAvgDb, (if (bassPri) gBassPri else gBassW) * bassCutDb); grE += (grB - grE) * min(1.0, dt / 1.0)
            // мягко: срабатывает, только если лимитер режет ПОСТОЯННО больше 4 дБ (раньше — уже от 1,2 дБ и до −12 дБ: посреди песни звук «проседал»)
            // громкое место кончилось, пошло тихое (пик на входе на 8 дБ ниже потолка: даже с полным возвратом лимитеру нечего резать) —
            // вход возвращается быстро, ~6 дБ/с: раньше 1 дБ/с, и тихое место после припева/дропа 3–6 с звучало на 5–7 дБ тише,
            // чем то же место до него, а потом «вылезало» (замер на нарезке тихих и громких мест песен: «Тяжёлый рок» −6,3 дБ)
            // пик с удержанием ~0,1 с: короткие провалы между ударами в плотном мастере — не «тихое место»
            qT = max(inPk, qT * exp(-dt / 0.1))
            val quietNow = inPk > 0.003 && qT < 0.4 * ceilS / max(1e-6, driveS) && lastAvgDb < 0.5
            if (!ride && quietNow && gTrimDb < 0.0) { gTrimDb = min(0.0, gTrimDb + 6.0 * dt); grE = min(grE, gOn) }
            else if (grE > gOn) gTrimDb = max(-6.0, gTrimDb - 1.0 * dt)
            else if (!ride && grE < 2.0 && inPk > 0.01) gTrimDb = min(0.0, gTrimDb + 1.0 * dt) }
        if (ride) { val cIn = if (rideCeil > 0) rideCeil else ceilS / max(1e-6, driveS); val pk = inPk * gTrimS
            if (pk > cIn * 0.97) { gTrimDb = max(-rideMax.coerceIn(0.0, 12.0), gTrimDb - min(20 * log10(pk / (cIn * 0.97)), 40.0 * dt)); rideHold = (3 * fs).toInt() }
            else if (rideHold > 0) rideHold -= n
            else if (pk < cIn * 0.6 && inPk > 0.01) gTrimDb = min(0.0, gTrimDb + 1.5 * dt)
            else if (pk < cIn * 0.8 && inPk > 0.01) gTrimDb = min(0.0, gTrimDb + 0.5 * dt) }
        guardDb = -gTrimDb }
    val latency get() = look
    /** Чистый лист: при включении в линии «просмотра вперёд» не должно быть звука, оставшегося с прошлого раза. */
    fun reset() { buf.fill(0f); w = 0; g = 1.0; hc = 0; fade = 1f; mute = 0; for (h in tpH) h.fill(0.0); lastG = 1.0; gainInit(look) }
    // Контроль пиков МЕЖДУ сэмплами (True Peak): настоящая волна на выходе ЦАП бывает выше, чем любой из сэмплов (до +3 дБ на верхах).
    // Детектор восстанавливает её в 4 точках между сэмплами (оконный sinc, 12 отводов) и ограничивает по ним.
    private var tp = true
    private val tpK = Array(3) { ph -> DoubleArray(12) { j -> val t = j - 5 - (ph + 1) / 4.0; val x = PI * t; (if (abs(t) < 1e-9) 1.0 else sin(x) / x) * (0.5 + 0.5 * cos(PI * t / 6.5)) } }
    private var tpH = Array(4) { DoubleArray(12) }
    /** режим потолка «как раньше»: без «Не упираться в потолок», мягкость всегда */
    var old = false
    fun set(l: Lim) {
        tp = l.tp; bassPri = l.bassPri; guard = l.guard && !old; if (!guard && !ride) { gTrimDb = 0.0; guardDb = 0.0 }
        ceil = 10.0.pow(l.ceil / 20.0); rel = exp(-1.0 / (max(5.0, l.rel) * 1e-3 * fs))
        soft = if (l.softOn || old) l.soft.coerceIn(0.0, 1.0) else 0.0
        // мягкость больше не скругляет волну (та давала до +2 дБ «бесплатной» громкости ценой хрипа) — взамен чуть больше усиления
        // на входе: 0,9 дБ × мягкость («Тёплый» +0,6, «Запас под бас» +0,3). Громкость в среднем как была, на плотном роке −0,7 дБ
        drive = 10.0.pow((l.drive.coerceIn(0.0, 12.0) + SOFT_MK * soft) / 20.0); holdN = (l.hold.coerceIn(0.0, 50.0) * 1e-3 * fs).toInt()
        lookT = (l.look * 1e-3 * fs).toInt().coerceIn(1, 4000)
        if (first) { first = false; look = lookT; buf = FloatArray(ch * (look + 1)); w = 0; ceilS = ceil; softS = soft; driveS = drive }
        att = exp(-1.0 / max(1.0, lookT / 3.0))
    }
    // ── усиление: «минимум за окно просмотра» → «среднее за окно» → медленное отпускание ──
    // Пик, который придёт через D сэмплов, учтён заранее, усиление сходит к нужному плавно (линейно за D сэмплов) —
    // ни ступенек, ни жёсткого среза. Отпускание — по программе: короткий удар отпускается быстро (rel), если лимитер
    // работает подряд (бас, плотный припев) — втрое медленнее: бас не «дрожит» в такт волне и не хрипит.
    private var mq = DoubleArray(1); private var mi = LongArray(1); private var mh = 0; private var mt = 0; private var tN = 0L
    private var box = DoubleArray(1); private var boxSum = 0.0; private var boxW = 0; private var boxN = 1
    private var rg = 1.0; private var grAvg = 0.0
    // запас под усилитель магнитолы: на большой громкости потолок ниже (её усилитель не хрипит), на средней и тихой — полный
    private var ampLin = 1.0
    fun setAmp(cutDb: Double) { ampLin = 10.0.pow(-cutDb.coerceIn(0.0, 9.0) / 20.0) }   // до 9 дБ — «Динамика от громкости»; обычный запас — до 3,5
    /** Потолок с запасом под усилитель магнитолы. Запас — от обычного потолка −1 дБ, а не СВЕРХ потолка пресета: «Защита динамиков»
     *  (−3 дБ) и «Ночь» (−6 дБ) уже ниже, второй раз убавлять незачем (раньше на большой громкости выходило −6,5 и −9,5 дБ). */
    /** «Запас под EQ чипа»: потолок ниже на запас (headLin) — запас под усилитель считается от потолка без него (иначе не работал бы вовсе). */
    var headLin = 1.0
    fun ampCeil(c: Double) = min(c, max(c / headLin, 0.891) * ampLin * headLin)
    private fun gainInit(d: Int) { mq = DoubleArray(d + 3); mi = LongArray(d + 3); mh = 0; mt = 0; tN = 0; boxN = max(1, d); box = DoubleArray(boxN) { 1.0 }; boxSum = boxN.toDouble(); boxW = 0; rg = 1.0 }
    /** ch — 2 (стерео) или 4 (FL FR RL RR): все каналы связаны одним усилением, баланс не плывёт. */
    fun process(b: FloatArray, n: Int, chans: Int = 2) {
        if (chans != ch || buf.size != chans * (look + 1)) { ch = chans; buf = FloatArray(ch * (look + 1)); w = 0; gainInit(look) }
        if (box.size != max(1, look)) gainInit(look)
        var L = look + 1; var i = 0; var gSum = 0.0
        // Q и окно — переменные: смена «просмотра вперёд» посреди блока пересоздаёт очередь (gainInit) другой длины —
        // со старыми Q/окном индекс выходил за край массива (вылет звукового потока при уменьшении «просмотра» на ходу)
        var Q = mq.size; var win = look + 1
        val relFast = rel; val relSlow = rel.pow(1.0 / 3.0)   // втрое длиннее
        while (i < n * ch) {
            driveS += (drive - driveS) * 0.001; ceilS += (ampCeil(ceil) - ceilS) * 0.001; softS += (soft - softS) * 0.001
            // мягкость — только для коротких пиков (скругляются, громкость рядом не «ныряет»). Если лимитер работает подряд (громкий бас,
            // плотный припев) — мягкость уходит, работает чистое усиление: длинное скругление волны и было тем самым хрипом
            // колено — уже (от −0,5 дБ при мягкости 0,3): громкость та же, что со скруглением волны (замер на трёх треках — в пределах 0,3 дБ)
            val softE = softS / (1.0 + 2.0 * grAvg); val kn = ceilS * (1 - 0.2 * softE)
            var pk = 0.0; for (k in 0 until ch) { val a = abs(b[i + k]) * driveS; if (a > pk) pk = a }
            if (pk > pkMx) pkMx = pk
            if (tp) for (k in 0 until ch) {
                val h = tpH[k]; System.arraycopy(h, 1, h, 0, 11); h[11] = b[i + k].toDouble()
                for (ph in 0..2) { val kk = tpK[ph]; var v = 0.0; for (j in 0..11) v += h[j] * kk[j]; val a = abs(v) * driveS; if (a > pk) pk = a }
            }
            // мягкость — колено в самом усилении (пик плавно «подводится» к потолку), а не скругление волны: ничего не хрипит
            // Раньше пики между коленом и потолком скруглялись прямо на волне (tanh отсчётов) — на ровном громком басе это работало на
            // каждой его волне, и середина «качалась» с частотой баса: боковые 1 кГц ± 47 Гц всего на 13 дБ ниже самого тона (замер:
            // «Запас под бас», бас −6 дБ; на тихой громкости с Loudness — на 18 дБ). Это и был хрип/треск на басу «не на большой громкости».
            // Теперь то же колено — в усилении (просмотр вперёд, плавно): модуляция ниже на 30 дБ, громкость прежняя
            val tgt = if (softE > 0.01 && pk > kn) kn + (ceilS - kn) * tanh((pk - kn) / (ceilS - kn)) else min(pk, ceilS)
            val need = if (pk > tgt) tgt / pk * 0.999 else 1.0
            // минимум за окно (монотонная очередь)
            while (mt > mh && mq[(mt - 1) % Q] >= need) mt--
            mq[mt % Q] = need; mi[mt % Q] = tN; mt++
            while (mi[mh % Q] <= tN - win) mh++
            val m = mq[mh % Q]; tN++
            if (mh >= Q) { val k = mh / Q * Q; mh -= k; mt -= k }   // без переполнения Int за ~12 ч (ячейки те же — звук не меняется)
            // среднее за окно — плавный спуск ровно к моменту пика
            boxSum += m - box[boxW]; box[boxW] = m; boxW = (boxW + 1) % boxN
            val bg = min(1.0, boxSum / boxN)
            if (bg < rg) { rg = bg; hc = holdN }
            else if (hc > 0) hc -= 1
            else { val r = if (grAvg > 1.5) relSlow else relFast; rg = r * rg + (1 - r) * bg }
            g = rg
            val grDb = if (g < 0.9999) -20 * log10(g) else 0.0; grAvg += (grDb - grAvg) * 0.0001   // ~0,2 с
            if (lookT != look && mute == 0) { fade -= 1f / 96f; if (fade <= 0f) { fade = 0f; look = lookT; L = look + 1; buf = FloatArray(ch * L); w = 0; mute = L; gainInit(look); Q = mq.size; win = look + 1 } }
            else if (mute > 0) mute -= 1
            else if (fade < 1f) fade = min(1f, fade + 1f / 96f)
            for (k in 0 until ch) buf[ch * w + k] = (b[i + k] * driveS).toFloat()
            val r = (w + 1) % L
            for (k in 0 until ch) {
                var o = buf[ch * r + k] * g; val a = abs(o)
                if (a > ceilS) { o = sign(o) * ceilS; hits++ }   // страховка: при просмотре вперёд сюда почти не доходит
                b[i + k] = (o * fade).toFloat()
            }
            if (g < 0.999) { val c = -20 * log10(g); if (c > maxCut) maxCut = c }
            gSum += g; w = r; i += ch
        }
        lastG = g; lastAvgDb = if (n > 0) -20 * log10(max(1e-6, gSum / n)) else 0.0
        inDb = if (pkMx > 1e-6) 20 * log10(pkMx / max(1e-6, driveS)) else -120.0; pkMx = 0.0
    }
}

/**
 * Динамика канала: компрессор (мягкое колено 6 дБ) + лимитер (мгновенная атака, жёсткий потолок).
 * Работает на сигнале одного угла/выхода — в любом режиме (DSP, матрица, 4 канала).
 */
class ChanDyn(private val fs: Double) {
    private var cOn = false; private var thr = -18.0; private var rat = 2.0; private var aA = 0.0; private var aR = 0.0
    private var lOn = false; private var ceil = 0.89; private var lRel = 0.0
    private var env = 0.0; private var gdb = 0.0; private var lg = 1.0; private var hold = 0; private val holdN = (0.012 * fs).toInt()
    private val gS = 1 - exp(-1.0 / (0.002 * fs)); private var wasOn = false
    private var post = 1.0; private var postS = 1.0     // компенсация громкости компрессора канала — плавно
    @Volatile var red = 0.0; @Volatile var lCut = 0.0
    /** То же за последний блок (для шкалы в окне канала; обнуляет Processor после блока). */
    @JvmField var redB = 0.0; @JvmField var lCutB = 0.0
    /** Пауза на входе обработки — огибающая держится (ставит Processor). */
    @Volatile var pause = false
    fun set(c: Corner) {
        cOn = c.cOn; thr = c.cThr; rat = max(1.0, c.cRat)
        aA = exp(-1.0 / (max(0.5, c.cAtt) * 1e-3 * fs)); aR = exp(-1.0 / (max(5.0, c.cRel) * 1e-3 * fs))
        lOn = c.lOn; ceil = 10.0.pow(c.lCeil.coerceIn(-24.0, 0.0) / 20.0); lRel = exp(-1.0 / (c.lRel.coerceIn(10.0, 500.0) * 1e-3 * fs))
        post = if (c.cOn) 10.0.pow(c.cPost.coerceIn(0.0, 12.0) / 20.0) else 1.0
    }
    // включение/выключение — плавно: усиление уходит/возвращается за ~2 мс (компрессор) или по отпусканию (лимитер), без ступеньки
    val active get() = cOn || lOn || gdb < -1e-4 || lg < 0.9999 || abs(postS - 1.0) > 1e-4
    fun process(x0: Double): Double {
        var x = x0
        if (cOn || gdb < -1e-4) {
            val a = abs(x); if (cOn && !wasOn) env = a
            // пауза между треками — огибающая не отпускается: новый трек не стартует без сжатия
            env = if (a > env) aA * env + (1 - aA) * a else if (pause && cOn) env else aR * env + (1 - aR) * a
            val want = if (!cOn) 0.0 else { val lvl = if (env < 1e-9) -180.0 else 20 * log10(env); val over = lvl - thr; val k = 3.0
                when { over <= -k -> 0.0; over >= k -> -over * (1 - 1 / rat); else -> -(1 - 1 / rat) * (over + k) * (over + k) / (4 * k) } }
            gdb += (want - gdb) * gS; if (-gdb > red) red = -gdb; if (-gdb > redB) redB = -gdb
            x *= 10.0.pow(gdb / 20.0)
        }
        if (post != 1.0 || postS != 1.0) { postS += (post - postS) * gS; if (abs(postS - post) < 1e-5) postS = post; x *= postS }
        wasOn = cOn
        if (lOn || lg < 0.9999) {
            // мгновенная атака, удержание 12 мс (целый полупериод баса — меньше искажений), затем отпускание 60 мс
            val a = abs(x); val need = if (lOn && a > ceil) ceil / a else 1.0
            if (need < lg) { lg = need; hold = holdN } else if (hold > 0) hold -= 1 else lg = lRel * lg + (1 - lRel)
            if (lg > 1.0) lg = 1.0
            x *= lg; if (lOn) { if (x > ceil) x = ceil else if (x < -ceil) x = -ceil }
            if (lg < 0.999) { val cdb = -20 * log10(lg); if (cdb > lCut) lCut = cdb; if (cdb > lCutB) lCutB = cdb }
        }
        return x
    }
}


/**
 * «Антишипение» (де-эссер). Детектор смотрит, какая доля звука сейчас в полосе 5–10 кГц (шипящие «с/ш/ц», тарелки).
 * Пока доля обычная — звук бит-в-бит. Когда верх выпирает (поднятые тембром/EQ/Loudness шипящие, жёсткие тарелки) —
 * на миг убавляется только верх от ~4,5 кГц. Особенно помогает в Bluetooth-наушниках: кодек (SBC/AAC) на перегруженном
 * верхе «шуршит» и шипит, а здесь верх до кодека не выпирает.
 */
class DeEsser(private val fs: Double) {
    var amount = 0.0
    // срез верха — как полка: g·x + (1 − g)·ФНЧ(x). Раньше из звука вычиталась доля ФВЧ, а у ФВЧ на 5–8 кГц фаза сдвинута на 40–60°:
    // вычитание выходило неполным — при «срезе 10 дБ» шипящие на 6,3 кГц тише всего на 1 дБ, на 8 кГц — на 3 дБ
    private val lp = Array(2) { Biquad().apply { pass(fs, 4500.0, 0.7071, false) } }
    private val dHp = Biquad().apply { pass(fs, 5000.0, 0.7071, true) }; private val dLp = Biquad().apply { pass(fs, 10000.0, 0.7071, false) }
    private var eS = 0.0; private var eF = 0.0; private var g = 1.0
    private val aE = exp(-1.0 / (fs * 0.0008)); private val rE = exp(-1.0 / (fs * 0.06))
    private val aG = exp(-1.0 / (fs * 0.001)); private val rG = exp(-1.0 / (fs * 0.07))
    @Volatile var lastCutDb = 0.0
    /** По песне (машина): порог — не ниже средней доли верха самой песни + 4,5 дБ. Убираются всплески («с», «ш», удар тарелки), а не
     *  постоянная яркость, которую задал пресет или EQ. Раньше порог был одним числом: на роке (тарелки весь трек) антишипение
     *  срезало верх всё время — «Яркий поп», «Максимум чёткости», «Максимум голоса» на КиШ теряли 1,7–2 дБ верха 6–12 кГц, ровно
     *  свой подъём. Наушники — как было (одним порогом): там постоянный перегруженный верх «шуршит» в Bluetooth. */
    var adapt = false
    /** На сколько дБ выше средней доли верха песни начинается срез (по песне). */
    companion object { @JvmStatic @Volatile var margin = 4.5 }
    private var fAvg = -20.0; private var fOn = false; private val fK = 1.0 / (fs * 2.0)
    val active get() = amount > 0.001 || g < 0.9999
    fun process(buf: FloatArray, n: Int) {
        val thrDb = -10.0 - 6.0 * amount; val maxCut = 3.0 + 9.0 * amount; var worst = 1.0
        var i = 0
        while (i < n * 2) {
            val l = buf[i].toDouble(); val r = buf[i + 1].toDouble(); val m = 0.5 * (l + r)
            val sb = dLp.process(dHp.process(m)); val ps = sb * sb; val pf = m * m
            eS = if (ps > eS) aE * eS + (1 - aE) * ps else rE * eS + (1 - rE) * ps
            eF = if (pf > eF) aE * eF + (1 - aE) * pf else rE * eF + (1 - rE) * pf
            var want = 1.0
            if (amount > 0.001 && eS > 1e-7 && eF > 1e-9) { val fr = 10 * log10(eS / eF)
                // средняя доля верха (за ~2 с) — только по звуку (тишина и хвосты не в счёт); первый звук — сразу
                if (adapt && eF > 1e-6) { if (!fOn) { fAvg = fr; fOn = true } else fAvg += (fr - fAvg) * fK }
                val over = fr - (if (adapt && fOn) max(thrDb, fAvg + margin) else thrDb)
                // ×0,8: полка «g + (1 − g)·ФНЧ» на 8–10 кГц режет на ~25 % глубже g — итоговый срез шипящих = задуманному (3…12 дБ)
                if (over > 0) want = 10.0.pow(-min(maxCut, over * 0.8) * 0.8 / 20) }
            g = if (want < g) aG * g + (1 - aG) * want else rG * g + (1 - rG) * want
            if (g < worst) worst = g
            val ll = lp[0].process(l); val lr = lp[1].process(r)
            if (g < 0.9999) { val k = 1 - g; buf[i] = (g * l + k * ll).toFloat(); buf[i + 1] = (g * r + k * lr).toFloat() }
            i += 2 }
        lastCutDb = -20 * log10(worst)
    }
}
