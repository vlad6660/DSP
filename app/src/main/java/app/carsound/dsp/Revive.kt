package app.carsound

import kotlin.math.*

/**
 * Восстановление звука по группам частот — низ, середина, верх, у каждой свой выключатель и сила. Работает на любом звуке
 * через движок (свои файлы, стриминг, радио через петлю) — по ходу песни: раз в ~0,17 с спектр (БПФ 8192, энергия на октаву,
 * сглаживание ~2 с) сравнивается с тем, как звучат современные записи, и плавно (не быстрее ~1 дБ/с — без «дыхания»)
 * подводятся поправки:
 *  • НИЗ: баса в грудь меньше, чем у современных треков (40–80 Гц к 110–220 Гц) — подъём полкой 90 Гц;
 *    гул и рокот ниже 25 Гц (пластинки, плёнка) — срез, когда в записи нет настоящего низа;
 *  • СЕРЕДИНА: «каша» 200–450 Гц выше соседей — вырез на ~300 Гц; «нос» 0,8–1,6 кГц — вырез на ~1,1 кГц;
 *    глухо, «из-за стены» (2–5 кГц сильно ниже середины) — подъём разборчивости на ~3,2 кГц;
 *  • ВЕРХ: глухой верх (6–12 кГц сильно ниже 1,5–3 кГц) — подъём полкой 7 кГц; шипение плёнки в тихих местах — верх
 *    приглушается, пока звук у самого шумового пола (у цифровых записей шумового пола нет — не трогается). Срезанный
 *    MP3/Bluetooth верх достраивается гармониками отдельно ([Extras.hfr]) — тем же выключателем «Верх».
 * Запись и так как современная — поправки нулевые (всё в «мёртвых зонах»). Новый трек (пауза 1,5 с) — всё заново.
 */
class Revive(private val fs: Double) {
    /** Сила по группам 0…1 (0 — выкл): низ, середина, верх. */
    var amtLow = 0.0; var amtMid = 0.0; var amtTop = 0.0
    private val amt get() = maxOf(amtLow, amtMid, amtTop)
    // поправки сейчас (дБ) — для экрана
    @Volatile var low = 0.0; @Volatile var mud = 0.0; @Volatile var box = 0.0; @Volatile var pres = 0.0; @Volatile var top = 0.0; @Volatile var hiss = 0.0; @Volatile var rumble = false
    /** Звук анализировался (было что слушать). */
    @Volatile var seen = false

    private val N = 8192; private val acc = DoubleArray(N); private var accN = 0
    private val fb = DoubleArray(2 * N); private val win = DoubleArray(N) { 0.5 - 0.5 * cos(2 * PI * it / N) }
    private val spec = DoubleArray(N / 2); private var frames = 0
    // цели и текущие значения поправок
    private var tLow = 0.0; private var tMud = 0.0; private var tBox = 0.0; private var tPres = 0.0; private var tTop = 0.0; private var tRumble = false
    // срез гула 25 Гц — только когда он нужен (группа «Низ», в записи нет настоящего низа), вводится и снимается плавно (смесь hpMix).
    // Раньше срез стоял всегда (10 Гц «от постоянной составляющей»), даже когда включены только «Середина» или «Верх»: его фазовый
    // сдвиг на 40–60 Гц менял форму удара бочки, пики росли — и громкость на слух падала (замер: «Верх» на тихой записи −1,2 LU)
    private var hpMix = 0.0; private val hpIn = 1.0 / (2.0 * fs); private val hpOut = 1.0 / (0.3 * fs)
    private var cLow = 0.0; private var cMud = 0.0; private var cBox = 0.0; private var cPres = 0.0; private var cTop = 0.0; private var cHiss = 0.0
    private val fLow = Array(2) { Biquad() }; private val fMud = Array(2) { Biquad() }; private val fBox = Array(2) { Biquad() }; private val fPres = Array(2) { Biquad() }
    private val fTop = Array(2) { Biquad() }; private val fHp = Array(2) { Biquad().apply { pass(fs, 25.0, 0.6, true) } }; private val fHiss = Array(2) { Biquad() }
    private var aLow = Double.NaN; private var aMud = Double.NaN; private var aBox = Double.NaN; private var aPres = Double.NaN; private var aTop = Double.NaN; private var aHiss = 0.0
    // шипение: огибающая верха и «шумовой пол» (медленный минимум)
    private val hBand = arrayOf(Biquad().apply { pass(fs, 6500.0, 0.7071, true) }, Biquad().apply { pass(fs, 6500.0, 0.7071, true) })
    // шумовой пол — минимум огибающей за последние ~4 с (8 отрезков по 0,5 с); цифровая тишина не в счёт
    private val mBand = arrayOf(Biquad().apply { pass(fs, 300.0, 0.7071, true) }, Biquad().apply { pass(fs, 3000.0, 0.7071, false) }); private var mEnv = 1e-12
    private val mSegLo = DoubleArray(8); private val mSegHi = DoubleArray(8); private var mLo = 0.0; private var mHi = 0.0
    private var hEnv = 1e-12; private val seg = DoubleArray(8) { 0.0 }; private var segMin = 0.0; private var segN = 0; private var segI = 0; private val segLen = (0.5 * fs).toInt()
    init { for (f in fHiss) f.highShelf(fs, 6000.0, 0.0) }
    private val envA = exp(-1.0 / (0.010 * fs)); private val envR = exp(-1.0 / (0.120 * fs))
    // пауза между треками
    private var sil = 0; private val silMin = (1.5 * fs).toInt()
    // громкость — как в записи: поправки меняют баланс, а не громкость (подъём низа добавлял энергии — пики росли до +1,7 дБ)
    private var mkT = 0.0; private var mkS = 1.0; private var mkHi = 2.0
    // трек сведён «в потолок» (пики у 0 дБ — так звучат громкие мастера): подъём низа/верха поднял бы пики выше потолка — там
    // оставляем запас ровно под подъём. Пик входа — с удержанием ~3 с
    private var inPk = 0.0; private val pkRel = exp(-1.0 / (3.0 * fs / 512))
    private val allF by lazy { arrayOf(fLow, fMud, fBox, fPres, fTop, fHp, fHiss, hBand, mBand) }   // один раз, не в звуковом потоке при каждом включении
    private var idle = true; private var xf = 0.0; private val xfStep = 1.0 / (0.02 * fs)

    /** Энергия на октаву в полосе [f0, f1] (дБ) — у розового шума одинаковая во всех полосах. */
    private fun band(f0: Double, f1: Double, sp: DoubleArray = spec): Double { val bin = fs / N; val a = max(1, (f0 / bin).roundToInt()); val b = min(N / 2 - 1, max(a, (f1 / bin).roundToInt()))
        var s = 0.0; for (k in a..b) s += sp[k]; return 10 * log10(s / ln(f1 / f0) * ln(2.0) + 1e-30) }
    /** Баланс записи (низ, «каша», «нос», разборчивость, верх) по спектру sp. */
    private fun shape(sp: DoubleArray, o: DoubleArray) { fun b(a: Double, c: Double) = band(a, c, sp)
        o[0] = b(40.0, 80.0) - b(110.0, 220.0); o[1] = b(200.0, 450.0) - 0.5 * (b(90.0, 180.0) + b(700.0, 1400.0)); o[2] = b(800.0, 1600.0) - 0.5 * (b(400.0, 700.0) + b(2000.0, 3500.0))
        o[3] = b(2000.0, 5000.0) - b(400.0, 1000.0); o[4] = b(6000.0, 12000.0) - b(1500.0, 3000.0) }
    // смена трека без паузы (⏭ подряд, сборник без пауз) или резкая смена звучания внутри песни: баланс текущего звука
    // ~0,5 с подряд сильно не такой, как сглаженный, — спектр догоняет быстро (как в начале трека). Поправки всё равно идут
    // не быстрее ~1 дБ/с; быстрее только понимание «что сейчас играет» — и поправка громкости не отстаёт (замер: старая запись
    // сразу после современной первые 4 с была тише на 0,4 LU)
    private val frm = DoubleArray(N / 2); private val shS = DoubleArray(5); private val shF = DoubleArray(5); private var jump = 0; private var fastN = 0

    private fun analyse() {
        for (k in 0 until N) { fb[2 * k] = acc[k] * win[k]; fb[2 * k + 1] = 0.0 }; Convolver.fft(fb, false)
        val ref = run { var s = 0.0; for (k in 0 until N / 2) { val p = fb[2 * k] * fb[2 * k] + fb[2 * k + 1] * fb[2 * k + 1]; s += p }; 10 * log10(s + 1e-30) }
        if (ref < 0.0) return   // тише ≈ −70 дБ — ничего не решаем (держим как есть)
        for (k in 0 until N / 2) frm[k] = fb[2 * k] * fb[2 * k] + fb[2 * k + 1] * fb[2 * k + 1]
        if (frames >= 6 && fastN == 0) { shape(spec, shS); shape(frm, shF); var d = 0; for (j in 0..4) if (abs(shF[j] - shS[j]) > 6.0) d++
            if (d >= 2) { if (++jump >= 3) { fastN = 6; jump = 0 } } else jump = 0 }
        val k0 = if (frames < 6 || fastN > 0) 0.5 else 0.12   // начало трека и смена звучания — быстрее, дальше ~2 с сглаживание
        if (fastN > 0) fastN--
        for (k in 0 until N / 2) { val p = frm[k]; spec[k] = if (frames == 0) p else spec[k] * (1 - k0) + p * k0 }
        frames++; seen = true
        if (frames < 4) return
        val e40 = band(40.0, 80.0); val e110 = band(110.0, 220.0); val e90 = band(90.0, 180.0); val e200 = band(200.0, 450.0); val e400 = band(400.0, 700.0)
        val e700 = band(700.0, 1400.0); val e800 = band(800.0, 1600.0); val e2k = band(2000.0, 3500.0); val eMid = band(400.0, 1000.0); val ePres = band(2000.0, 5000.0)
        val eHi = band(6000.0, 12000.0); val eUp = band(1500.0, 3000.0)
        val L = e40 - e110; val M = e200 - 0.5 * (e90 + e700); val B = e800 - 0.5 * (e400 + e2k); val P = ePres - eMid; val T = eHi - eUp
        // мёртвые зоны — как у современных записей (замер: у рок- и поп-треков 2010-х L ≈ −2…−3, у нынешних мастеров ≈ +1…+4);
        // ровный розовый шум (L = 0, M = 0, P = 0, T = 0) не трогается ничем
        var lo = ((1.0 - L - 1.5) * 0.5).coerceIn(0.0, 5.0)
        if (L < -24) lo = min(lo, 2.5)   // низа в записи нет совсем (телефонная полоса) — сильно не тянуть: поднимется только шум
        tLow = lo * amtLow
        tRumble = L < -4 && amtLow > 0.001
        tMud = -((M - 0.5) * 0.8).coerceIn(0.0, 5.0) * amtMid
        tBox = -((B - 2.0) * 0.8).coerceIn(0.0, 4.0) * amtMid
        tPres = ((-7.0 - P) * 0.45).coerceIn(0.0, 4.0) * amtMid
        // глухой верх: у современных записей 6–12 кГц ниже 1,5–3 кГц на 4–7 дБ (замер на треках), у старых — на 12 и больше
        tTop = ((-9.0 - T) * 0.5).coerceIn(0.0, 6.0) * amtTop
        val hot = 20 * log10(inPk + 1e-12) > -1.5; mkHi = if (hot) 0.5 else 2.0   // громкий мастер: после вырезов громкость возвращается лишь чуть-чуть — пики и так у потолка
        mkT = -gainNow() - (if (hot) 0.8 * max(0.0, cLow) + 0.4 * max(0.0, cTop) + 0.3 * max(0.0, cPres) else 0.0)
    }
    /** На сколько поправки сейчас меняют громкость этого трека, дБ (по его спектру; полки и колокола — по форме их АЧХ). */
    //  формы АЧХ поправок на 1 дБ по отсчётам БПФ — считаются один раз (было: 3 exp + 3 ln + pow на отсчёт, 2048 отсчётов
    //  раз в 0,17 с — на слабых магнитолах это лишняя миллисекунда в одном блоке звука)
    private val shL = DoubleArray(N / 2); private val shM = DoubleArray(N / 2); private val shB = DoubleArray(N / 2); private val shP = DoubleArray(N / 2); private val shT = DoubleArray(N / 2)
    // громкость — как слышит ухо (K-взвешивание BS.1770, как у LUFS): раньше поправка считалась по энергии, а в ней главный —
    // бас: подъём низа «съедал» громкость середины и верха, и на слух трек становился тише (замер: запись с телефона −0,23 LU)
    private val kW = DoubleArray(N / 2)
    init { val bin = fs / N
        val dL = Biquad().apply { lowShelf(fs, 90.0, 3.0) }; val dM = Biquad().apply { peaking(fs, 300.0, 1.1, 3.0) }; val dB = Biquad().apply { peaking(fs, 1100.0, 1.2, 3.0) }
        val dP = Biquad().apply { peaking(fs, 3200.0, 0.8, 3.0) }; val dT = Biquad().apply { highShelf(fs, 7000.0, 3.0) }
        for (k in 1 until N / 2) { val f = k * bin
        // формы — по настоящим фильтрам (на 1 дБ; при поправках до ±6 дБ форма почти не меняется). Раньше — приближение, у полки 90 Гц
        // оно давало на 200–450 Гц втрое больше, чем на деле: у записей, где вся энергия там (телефон), громкость убавлялась лишний раз
        val w1 = 2 * PI * f / fs; val c1 = cos(w1); val s1 = sin(w1); val c2 = cos(2 * w1); val s2 = sin(2 * w1)
        fun sh(b: Biquad) = 10 * log10(b.mag2(c1, s1, c2, s2)) / 3.0
        shL[k] = sh(dL); shM[k] = sh(dM); shB[k] = sh(dB); shP[k] = sh(dP); shT[k] = sh(dT)
        // K-взвешивание (аналоговые прототипы фильтров BS.1770): полка +4 дБ выше ~1,7 кГц и срез ниже ~38 Гц
        val A = 10.0.pow(4.0 / 40); val w = f / 1681.97; val q = 0.7071; val sa = sqrt(A) / q
        val nr = A * (1 - A * w * w); val ni = A * sa * w; val dr = A - w * w; val di = sa * w   // A·(A·s² + √A/Q·s + 1)/(s² + √A/Q·s + A), s = jw: 0 дБ внизу, +4 дБ вверху
        val shelf = (nr * nr + ni * ni) / (dr * dr + di * di)
        val u = f / 38.135; val hp = u.pow(4) / ((1 - u * u).pow(2) + (u / 0.5).pow(2))
        kW[k] = shelf * hp } }
    private fun gainNow(): Double { var a = 0.0; var b = 0.0; var k = 2; val c = ln(10.0) / 10
        while (k < N / 2) { val p = spec[k] * kW[k]
            val g = cLow * shL[k] + cMud * shM[k] + cBox * shB[k] + cPres * shP[k] + cTop * shT[k]
            a += p * exp(g * c); b += p; k += 2 }
        return if (b > 0) 10 * log10(a / b) else 0.0 }
    private fun approach(c: Double, t: Double, step: Double) = if (abs(t - c) <= step) t else c + sign(t - c) * step

    fun process(buf: FloatArray, n: Int) {
        val on = amt > 0.001
        val rest = !on && abs(cLow) + abs(cMud) + abs(cBox) + abs(cPres) + abs(cTop) + abs(cHiss) < 0.01 && hpMix < 1e-4 && abs(mkS - 1.0) < 1e-4
        if (rest && idle) { mkS = 1.0; mkT = 0.0; low = 0.0; mud = 0.0; box = 0.0; pres = 0.0; top = 0.0; hiss = 0.0; rumble = false; return }
        // фильтры стояли (все группы были выключены) — их память осталась от звука минутной давности: с ней первый же отсчёт
        // после включения прыгал (замер на песне: щелчок ×17 к фону). С нулевой памятью полка 0 дБ прозрачна с первого отсчёта.
        // Вход и выход из обхода — переходом 20 мс: срез инфранизких (10 Гц) не прозрачен, и резкий обход на записи с постоянной
        // составляющей (телефон) давал ступеньку — щелчок ×15 к фону при выключении последней группы
        if (idle) { idle = false; xf = 0.0; for (g in allF) for (f in g) f.reset() }
        val xfT = if (rest) 0.0 else 1.0
        var i = 0; var bp = 0.0; var j0 = 0; while (j0 < n * 2) { val a0 = abs(buf[j0]).toDouble(); if (a0 > bp) bp = a0; j0++ }
        inPk = if (bp > inPk) bp else inPk * pkRel
        while (i < n * 2) { val l = buf[i]; val r = buf[i + 1]
            if (on) { acc[accN++] = 0.5 * (l + r); if (accN == N) { accN = 0; analyse(); step() } }
            if (abs(l) < 3e-4f && abs(r) < 3e-4f) { sil++; if (sil == silMin) newTrack() } else sil = 0
            i += 2 }
        // выключили группу — только её поправки уходят к нулю (быстро, по 0,18 дБ на блок); остальные идут своим темпом (~1 дБ/с)
        if (amtLow <= 0.001) { tLow = 0.0; tRumble = false; cLow = approach(cLow, 0.0, 0.18) }
        if (amtMid <= 0.001) { tMud = 0.0; tBox = 0.0; tPres = 0.0; cMud = approach(cMud, 0.0, 0.18); cBox = approach(cBox, 0.0, 0.18); cPres = approach(cPres, 0.0, 0.18) }
        if (amtTop <= 0.001) { tTop = 0.0; cTop = approach(cTop, 0.0, 0.18) }
        if (!on) mkT = 0.0
        coef()
        // шипение: блоками по 64 отсчёта — огибающая верха против шумового пола
        i = 0; val B = 64
        while (i < n * 2) {
            var e = 0.0; var j = 0
            while (j < B && i + 2 * j < n * 2) { val m = 0.5 * (buf[i + 2 * j] + buf[i + 2 * j + 1]); val h = hBand[1].process(hBand[0].process(m.toDouble())); val x = h * h
                hEnv = if (x > hEnv) envA * hEnv + (1 - envA) * x else envR * hEnv + (1 - envR) * x; e += x
                val md = mBand[1].process(mBand[0].process(m.toDouble())); val y = md * md; mEnv = if (y > mEnv) envA * mEnv + (1 - envA) * y else envR * mEnv + (1 - envR) * y; j++ }
            val eDb = 10 * log10(hEnv + 1e-20)
            // середина (300 Гц…3 кГц) — сама музыка: её размах за ~4 с (громкие места против тихих)
            val mDb = 10 * log10(mEnv + 1e-20); if (mDb > -100) { if (mLo == 0.0 || mDb < mLo) mLo = mDb; if (mHi == 0.0 || mDb > mHi) mHi = mDb }
            // пол: минимум огибающей за ~4 с — уровень шума между нотами (цифровая тишина ниже −100 дБ — не шум, пропускаем)
            if (eDb > -100) { if (segMin == 0.0 || eDb < segMin) segMin = eDb }
            segN += j; if (segN >= segLen) { segN = 0; seg[segI] = segMin; mSegLo[segI] = mLo; mSegHi[segI] = mHi; segI = (segI + 1) % seg.size; segMin = 0.0; mLo = 0.0; mHi = 0.0 }
            var floorDb = 0.0; var segMax = -999.0; var full = true
            for (v in seg) { if (v == 0.0) { full = false; continue }; if (floorDb == 0.0 || v < floorDb) floorDb = v; if (v > segMax) segMax = v }
            var mMin = 0.0; var mMax = -999.0; for (k in mSegLo.indices) { if (mSegLo[k] != 0.0 && (mMin == 0.0 || mSegLo[k] < mMin)) mMin = mSegLo[k]; if (mSegHi[k] != 0.0 && mSegHi[k] > mMax) mMax = mSegHi[k] }
            // шум плёнки — ровный: минимумы всех отрезков почти одинаковые (у музыки без шума тихие места — то глубже, то выше);
            // у цифры шума нет совсем (ниже −82), выше −40 — это уже музыка, а не шум
            //  и при этом сама музыка (середина) за эти ~4 с то громкая, то тихая — на 15 дБ и больше: пол верха стоит, а музыка
            //  ходит — значит, на верху шум, а не музыка. Ровный плотный звук (стена гитар, синтезаторы, тихо сведённый трек) тоже даёт
            //  «ровный пол» верха, но середина у него ровная — раньше такой верх приглушался на 5–8 дБ (замер: «Верх» на тихой записи −1,2 LU)
            val noisy = full && floorDb > -82 && floorDb < -40 && segMax - floorDb < 4.0 && mMax - mMin > 15.0
            val want = if (amtTop > 0.001 && noisy) -((10.0 - (eDb - floorDb)) * 0.9).coerceIn(0.0, 8.0) * amtTop else 0.0
            // приглушить — плавно (150 мс), открыть — быстро (10 мс): начало ноты не съедается
            //  (выключили «Верх» — открываем тоже плавно: в тихом месте быстрое открытие на 8 дБ было слышно щелчком, замер ×15 к фону)
            cHiss += (want - cHiss) * (if (want > cHiss && amtTop > 0.001) 0.35 else 0.03)
            if (abs(cHiss - aHiss) > 0.1 || (cHiss == 0.0 && aHiss != 0.0 && abs(aHiss) < 0.1)) { for (f in fHiss) f.highShelf(fs, 6000.0, cHiss); aHiss = cHiss }
            for (k in 0 until j) { val a = i + 2 * k
                val d0 = buf[a].toDouble(); val d1 = buf[a + 1].toDouble()
                // срез гула: 0 — нет (звук прямо), 1 — полностью; ввод за ~2 с, снятие за ~0,3 с
                if (tRumble) { if (hpMix < 1.0) hpMix = min(1.0, hpMix + hpIn) } else if (hpMix > 0.0) hpMix = max(0.0, hpMix - hpOut)
                val h0 = fHp[0].process(d0); val h1 = fHp[1].process(d1); val u0 = d0 + (h0 - d0) * hpMix; val u1 = d1 + (h1 - d1) * hpMix
                var x0 = fTop[0].process(fPres[0].process(fBox[0].process(fMud[0].process(fLow[0].process(u0)))))
                var x1 = fTop[1].process(fPres[1].process(fBox[1].process(fMud[1].process(fLow[1].process(u1)))))
                x0 = fHiss[0].process(x0); x1 = fHiss[1].process(x1)   // всегда (при 0 дБ — прозрачно): включение на ходу не щёлкает
                if (xf != xfT) xf = if (xfT > xf) min(xfT, xf + xfStep) else max(xfT, xf - xfStep)
                if (xf < 1.0) { x0 = d0 + (x0 - d0) * xf; x1 = d1 + (x1 - d1) * xf }
                buf[a] = x0.toFloat(); buf[a + 1] = x1.toFloat() }
            i += 2 * j }
        // поправка громкости — плавно (сглаживание ~0,1 с поверх поправок, которые сами идут не быстрее ~1 дБ/с), не глубже −6 дБ и не выше +2 дБ (вырезы «каши» и «носа» на слух убавляли громкость — возвращаем)
        val mk = 10.0.pow(mkT.coerceIn(-6.0, mkHi) / 20); i = 0
        while (i < n * 2) { mkS += (mk - mkS) * 0.0002; buf[i] = (buf[i] * mkS).toFloat(); buf[i + 1] = (buf[i + 1] * mkS).toFloat(); i += 2 }
        low = cLow; mud = cMud; box = cBox; pres = cPres; top = cTop; hiss = cHiss; rumble = hpMix > 0.5
        if (rest && xf <= 0.0) idle = true
    }
    /** Поправки — к целям, не быстрее ~1 дБ/с (раз в ~0,17 с по 0,18 дБ). */
    private fun step() { val s0 = 0.18
        // поправки, которые больше не нужны (звучание сменилось — см. fastN, или нужна заметно меньшая: вступление без баса кончилось
        // и пошёл «дроп»), уходят вдвое быстрее (~2 дБ/с); новые и мелкие колебания — как всегда (~1 дБ/с, без «дыхания»)
        fun s(c: Double, t: Double) = if (abs(t) < abs(c) && (fastN > 0 || abs(c) - abs(t) > 1.0)) 2 * s0 else s0
        cLow = approach(cLow, tLow, s(cLow, tLow)); cMud = approach(cMud, tMud, s(cMud, tMud)); cBox = approach(cBox, tBox, s(cBox, tBox)); cPres = approach(cPres, tPres, s(cPres, tPres)); cTop = approach(cTop, tTop, s(cTop, tTop))
    }
    private fun coef() {
        if (aLow.isNaN() || abs(cLow - aLow) > 0.02) { for (f in fLow) f.lowShelf(fs, 90.0, cLow); aLow = cLow }
        if (aMud.isNaN() || abs(cMud - aMud) > 0.02) { for (f in fMud) f.peaking(fs, 300.0, 1.1, cMud); aMud = cMud }
        if (aBox.isNaN() || abs(cBox - aBox) > 0.02) { for (f in fBox) f.peaking(fs, 1100.0, 1.2, cBox); aBox = cBox }
        if (aPres.isNaN() || abs(cPres - aPres) > 0.02) { for (f in fPres) f.peaking(fs, 3200.0, 0.8, cPres); aPres = cPres }
        if (aTop.isNaN() || abs(cTop - aTop) > 0.02) { for (f in fTop) f.highShelf(fs, 7000.0, cTop); aTop = cTop }
    }
    /** Новый трек: поправки быстро к нулю, спектр — заново. */
    private fun newTrack() { frames = 0; jump = 0; fastN = 0; tLow = 0.0; tMud = 0.0; tBox = 0.0; tPres = 0.0; tTop = 0.0; tRumble = false
        cLow = 0.0; cMud = 0.0; cBox = 0.0; cPres = 0.0; cTop = 0.0; cHiss = 0.0; mkT = 0.0; mkS = 1.0; inPk = 0.0; seg.fill(0.0); segMin = 0.0; segN = 0; accN = 0 ; mSegLo.fill(0.0); mSegHi.fill(0.0); mLo = 0.0; mHi = 0.0 }
}
