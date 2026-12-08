package app.carsound

import kotlin.math.*

// Главная обработка звука: вся цепочка от входа до выхода.

/**
 * Весь движок. Порядок: вход → общий уровень → EQ 31 → компрессор → сцена (4 угла с задержками или Л/П) → лимитер.
 * Буфер — interleaved stereo float.
 */
class Processor(val fs: Double, private val analysis: Boolean = false) {
    var ver = -1
    /** неудачные настройки подряд (см. Engine.refreshProcessor) */
    var cfgFails = 0
    /** В обработку попало «не число» (NaN/∞) — состояние фильтров испорчено навсегда: владелец петли создаёт обработку заново. */
    @Volatile var poisoned = false
    var allowTest = false          // тест «где играет» — только во встроенном плеере (иначе тон звучал бы дважды)
    // DDC (.vdc): каскад биквадов; кроссфид наушников (низы — в другое ухо, моно не меняется)
    private var ddc: DoubleArray? = null
    private var ddcSrc: DoubleArray? = null
    private var ddcZ = Array(2) { DoubleArray(0) }
    private var xfG = 0.0
    private var xfS = 0.0
    private val xfLp = Array(4) { Biquad() }
    private var xfInit = false
    // свёртка-коррекция (JamesDSP/ViPER Convolver): весь звук через импульс; сухой сигнал задержан так же, как свёртка (смесь без «гребёнки»)
    private var irConv: Convolver? = null
    private var irKernel: ConvKernel? = null
    private var roomKernel: ConvKernel? = null
    private var irG = 1.0
    private var irX = 0.0
    private var irMix = 1.0
    private var irDry: Delay? = null
    private var irDryR: Delay? = null
    private var irTmp = FloatArray(0)
    private fun irProc(buf: FloatArray, n: Int, cv: Convolver) {
        if (irTmp.size < n * 2) irTmp = FloatArray(n * 2)
        val dry = irMix < 0.999
        System.arraycopy(buf, 0, irTmp, 0, n * 2)
        cv.process(buf, n)
        val dl = irDry ?: Delay(cv.latency + 8).also {
            it.samples = cv.latency.toDouble()
            irDry = it
        }
        val dr = irDryR ?: Delay(cv.latency + 8).also {
            it.samples = cv.latency.toDouble()
            irDryR = it
        }
        var j = 0
        val m = irMix.toFloat()
        val g = irG.toFloat()
        val x = irX.toFloat()
        val k = 1f / (1f + x)
        while (j < n * 2) {
            var l = buf[j]
            var r = buf[j + 1]
            if (x > 0.001f) {
                val l2 = (l + x * r) * k
                r = (r + x * l) * k
                l = l2
            }
            val dL = dl.push(irTmp[j])
            val dR = dr.push(irTmp[j + 1])
            if (dry) {
                l = m * l + (1 - m) * dL
                r = m * r + (1 - m) * dR
            }
            buf[j] = l * g
            buf[j + 1] = r * g
            j += 2
        }
    }
    private fun ddcProc(buf: FloatArray, n: Int, c: DoubleArray) { val nb = c.size / 5
        for (ch in 0..1) {
            val z = ddcZ[ch]
            var i = ch
            while (i < n * 2) { var x = buf[i].toDouble()
                for (k in 0 until nb) {
                    val o = 5 * k
                    val q = 4 * k
                    val y = c[o] * x + c[o + 1] * z[q] + c[o + 2] * z[q + 1] + c[o + 3] * z[q + 2] + c[o + 4] * z[q + 3]
                    z[q + 1] = z[q]
                    z[q] = x
                    z[q + 3] = z[q + 2]
                    z[q + 2] = y
                    x = y
                }
                buf[i] = x.toFloat()
                i += 2
            }
        }
    }
    private fun xfeedProc(buf: FloatArray, n: Int) { var i = 0
        while (i < n * 2) {
            xfS += (xfG - xfS) * 0.002
            val l = buf[i].toDouble()
            val r = buf[i + 1].toDouble()
            val ll = xfLp[0].process(xfLp[1].process(l))
            val rl = xfLp[2].process(xfLp[3].process(r))
            buf[i] = (l + xfS * (rl - ll)).toFloat()
            buf[i + 1] = (r + xfS * (ll - rl)).toFloat()
            i += 2
        }
    }
    // «Пространство» и дополнения — только у обработки, которая играет звук (у фоновых замеров их нет: без лишнего мегабайта памяти)
    private val ex by lazy { Extras(fs) }
    /** Встроенный плеер: громкость трека уже замерена — «одинаковая громкость» сразу ставит нужный уровень. */
    fun presetNorm(lufs: Double, snap: Boolean = true) {
        ex.target = lastNormTarget
        ex.preset(lufs, snap)
    }
    private var lastNormTarget = -16.0
    private val eq = Eq31(fs)
    val space by lazy { SpaceProc(fs) }
    val comp = Compressor(fs)
    val lim = Limiter(fs)
    /** Лимитер выключен («совсем без сжатия»): страховка у самого потолка (−0,3 дБ) — без просмотра вперёд, то есть без задержки
     *  (с просмотром весь звук сдвигался на 5 мс, и задержки сцены выходили не те). Ниже потолка не трогает ни одного отсчёта (бит в бит);
     *  выше — усиление сразу убавляется ровно до потолка и плавно (60 мс) возвращается: пик убавляется целиком, а не скругляется
     *  (скругление на басу — хрип: Loudness на тихой поднимает бас «совсем без сжатия»). */
    private var safeG = 1.0; private val safeRel = Math.exp(-1.0 / (0.06 * fs)); private var safeOn = false
    private var sagCfg = false
    /** «Динамика от громкости» ([VolDyn]): включена, порог хрипа усилителя (дБ громкости), подъём входа сейчас (множитель). */
    private var vdOn = false; private var vdAmp = -12.0; private var vdG = 1.0
    private var safeC = 0.966; private var safeHold = 0; private val safeHoldN = (0.03 * fs).toInt()
    // удержание 30 мс (дольше периода баса 40 Гц): без него усиление между пиками одной волны баса успевало вернуться —
    // и качалось с частотой баса (искажения −57 дБ на «совсем без сжатия» на тихой с Loudness; с удержанием — ниже −60)
    private fun safeRide(out: FloatArray, n: Int, ch: Int) { val c = safeC; var hit = false
        for (i in 0 until n) { var m = 0f; val o = i * ch; for (k in 0 until ch) { val a = abs(out[o + k]); if (a > m) m = a }
            val need = if (m > c) { hit = true; c / m } else 1.0
            if (safeG < 1.0) { if (safeHold > 0) safeHold-- else { safeG = 1.0 - (1.0 - safeG) * safeRel; if (safeG > 0.999999) safeG = 1.0 } }
            if (need < safeG) { safeG = need; safeHold = safeHoldN } else if (need < 1.0 && need < safeG * 1.0001) safeHold = safeHoldN
            if (safeG < 1.0) { val g = safeG.toFloat(); for (k in 0 until ch) out[o + k] *= g } }
        if (hit) Procs.safeHits++ }   // для подсказки «упирается в потолок» (мягкое скругление ниже теперь почти не срабатывает)
    val blim = BassLimiter(fs)
    var blimOn = true
    private var blimCeil = 0.89
    private var blimDrive = 1.0
    // огибающая низа исходного звука — лимитер низа не убавляет бас ниже, чем он в самой записи (oK — масштаб обработки: громкость DSP, запас)
    private val oLp = Array(4) { Biquad().apply { pass(fs, 140.0, 0.7071, false) } }
    private var oEnv = 0.0
    private var oHold = 0
    private var oHoldN = (fs * 0.025).toInt()
    private val oRel = exp(-1.0 / (fs * 0.08))
    private var oBuf = DoubleArray(1024)
    private var oK = 1.0
    val bass = BassProc(fs)
    private var bassOwn = false
    private var bassLow = FloatArray(0)
    // плавная смена общего EQ: старый и новый EQ играют вместе 20 мс, потом остаётся новый
    // EQ с линейной фазой (по выбору): та же кривая, без фазовых сдвигов, задержка 91 мс
    /** Уровни каналов и полос для приборов и ореолов (ChanMeters): только меряет, звук не трогает. */
    private val mt = ChanMeters(fs)
    /** «Звук плоский?» (FlatWatch): насколько выход повторяет перепады громкости записи — только датчик. */
    private val fw = FlatWatch(fs)
    private val tone = Tone4(fs)
    private var toneUse = false
    private val dess = DeEsser(fs)
    private val fir = FirEq(fs)
    private var lin = false
    private var firLast: DoubleArray? = null
    private val eqOld = Eq31(fs)
    private var eqXf = 1f
    private val eqStep = 1f / (0.02f * fs.toFloat())
    private var eqLast: DoubleArray? = null
    private var eqPend: DoubleArray? = null
    private var eqTmp = FloatArray(0)
    // матрица «как DSP»: задержка на провод (Л = ПЛ, П = ПП), углы матрицы без своих задержек — ни одна копия не складывается сама с собой
    private val wDl = Array(2) { Delay((fs * 0.05).toInt()) }
    private var wire = false
    // бас вне сцены в матрице «как DSP»: добавляется после задержки провода (своя общая задержка), через ту же фазу 0°, что и перед
    private val hLow = Array(4) { Hilbert() }
    private val ha2 = DoubleArray(2)
    // смена режима (матрица/DSP/4 канала, бас вне сцены) — через короткое затухание ~10 мс, а не скачком
    private var stKey = ""
    private var swPhase = 0
    /** Компрессор делает Android (до петли): график компрессора — по уровню здесь и по его кривой (только показ). */
    private var compDisp = false
    private var dispIn = -120.0
    private var compAdapt = false; private var progE = 0.0; private val compCfg = Comp()
    /** Идёт смена режима (затухание, тишина, пока наполняются линии задержки, нарастание) — для встроенного плеера: включили DSP — дождаться. */
    val switching: Boolean get() = swPhase != 0
    private var swPos = 0
    private var swHold = 0
    private var swOn = false
    private var swRamp = 0
    private var swP: Params? = null
    private var swEq = true
    private var swG: DoubleArray? = null
    private var midS = 1f
    private var sideS = 1f
    private var volT = 1f
    private var volS = 1f
    private var preS = 1.0
    // «Тонкомпенсация как в Hi-Fi»: на тихой громкости ухо хуже слышит низ и верх (кривые равной громкости) — подъём по громкости магнитолы
    private val ldL = Array(2) { Biquad() }
    private val ldH = Array(2) { Biquad() }
    private var ldOn = false
    private var ldAmt = 1.0
    private var ldBass = 0.0
    private var ldTreb = 0.0
    private var ldVol = 99.0
    private var hdKeepDb = 0.0
    private var hdT = 1f
    private var hdS = 1f
    private var preBase = 1.0
    private var hdFix = 0.0
    private var hdAuto = false
    private var hdLift = 0.0
    private var huVis = false
    private val huG = DoubleArray(4) { 1.0 }
    private val bbF = Array(2) { Biquad() }
    private var bbDbNow = 0.0
    private var ldP: Params? = null
    // «Бас без саба»: из низа, который динамик не играет, делаются его гармоники (их ухо достраивает до баса) — как MaxxBass
    private var vb = 0.0
    private var vbS = 0.0
    private val vbLp = Array(2) { Biquad() }
    private val vbHp = Array(2) { Biquad() }
    private val vbLp2 = Biquad(); private val vbLp3 = Biquad()
    private var vbInit = false
    // «Громкость как у оригинала» (авто-усиление): обработка — EQ, фильтры каналов, матрица, AI — не делает песню тише (только возвращает потерянное, до +6 дБ; подъёмы не убирает)
    private var chT = 1.0
    // запас под подъёмы (авто-уровень EQ и «запас под динамику») снимается ПОСЛЕ обработки, перед лимитером: внутри цепочки он
    // бережёт компрессоры от перегруза, а громкость после смены пресета остаётся прежней (раньше пресет с подъёмом +10 дБ делал всё тише вдвое)
    private var bCeilW = 1.0   // насколько вычитать возврат запаса из потолка лимитера баса: 0 — потолок баса у общего, 1 — на 4+ дБ ниже
    private var headLin = 1.0
    private var mkT = 1.0
    // «Бас-бустер» (1.0.92): раздел LR4 на частоте «Баса», верх × bxG; включение и выключение — перекрёстно за 20 мс
    private val bxL = Array(4) { Biquad() }
    private val bxH = Array(4) { Biquad() }
    private var bxDb = 0.0
    private var bxT = 1.0
    private var bxG = 1.0
    private var bxMix = 0.0
    private var bxFc = 0.0
    private fun useEqBx(p: Params) = p.bstOn
    private var mkS = 1.0
    private var ampCut = -1.0
    // запас не возвращать: лимитер выключен (вернули бы прямо в защиту от клиппинга — хрип) или пресет «без сжатия» держит его
    // по задумке («место под подъём — запасом на входе, звук тише, громкость — ручкой магнитолы»). Запас под EQ чипа не возвращается никогда
    private var keepHead = false
    private var rideRaw = false
    private var hdNow = 0.0
    private var agOn = true
    private var agIn = 0.0
    private var agOut = 0.0
    private var agG = 1.0
    private var agSeed = false
    private var agLearn = 0L
    private var agSil = 0L
    private var agInF = 0.0
    private var agOutF = 0.0
    private var agBlk = 0.0
    private val rLd = Array(6) { Biquad() }
    private val ldL2 = Array(2) { Biquad() }
    private val ldSs = Array(2) { Biquad() }
    // «Пресет AI»: песня раскладывается на 4 стороны (см. Upmix), каждая сторона — отдельный сигнал со своей задержкой/EQ
    private var up: Upmix? = null
    private var ai = false
    private val u4 = FloatArray(4)
    // наушники: 4 виртуальных динамика → 2 уха (Binaural); автомобильные задержки/матрица/бас вне сцены не участвуют
    private var hp = false
    private var bin: Binaural? = null
    private val ho = DoubleArray(2)
    private var hr: HpRender? = null
    private val dl = Array(4) { Delay((fs * 0.05).toInt()) }            // до 50 мс
    private val hil = Array(4) { Hilbert() }
    private val chain = Array(4) { CornerChain(fs) }
    val dyn = Array(4) { ChanDyn(fs) }            // компрессор/лимитер каждого канала
    private var msOn = false
    private var midG = 1f
    private var sideG = 1f
    private var quadOut = false
    private var classic = false
    private var byCar = false
    // «4 динамика в двух проводах»: передняя и задняя копии стороны складываются в фазе, с одной задержкой
    private var virt = false
    private val vst = Virt.newState()
    private val h0 = DoubleArray(4)
    private val h1 = DoubleArray(4)
    private val kaL = DoubleArray(4)
    private val kbL = DoubleArray(4)
    private val kaR = DoubleArray(4)
    private val kbR = DoubleArray(4)
    /** Угол каждого динамика от головы, градусы: 0 — прямо, + влево, ±180 — сзади. */
    val azimuth = DoubleArray(4)
    private var pre = 1.0
    private var useEq = true
    private var useComp = true
    private var useLim = true
    private var scene = false
    private var m4 = true
    private var sep = 0.8
    private val cg = DoubleArray(4) { 1.0 }
    private val cgs = DoubleArray(4) { 1.0 }      // уровни каналов меняются плавно (~10 мс)
    // уровень баса «вне сцены»: как у передней пары, но БЕЗ фейдера — фейдер назад не должен гасить бас (саб)
    private val lg = DoubleArray(2) { 1.0 }
    private val lgs = DoubleArray(2) { 1.0 }
    @Volatile var testCorner = -1          // тест «где играет»: 0..3 — тон только из этого угла
    @Volatile var peakDb = -120.0
    private var tPh = 0.0
    private var tT = 0
    private val rnd = java.util.Random(7)
    private var nLo = 0.0
    private var nHi = 0.0
    private var nL = 0.0
    private var nH = 0.0
    private val ha = DoubleArray(2)
    private val inF = FloatArray(4)
    private val c = DoubleArray(4)
    // «бас вне сцены»: ниже частоты раздела бас идёт с ОДИНАКОВОЙ задержкой в оба канала и не попадает в тыл матрицы —
    // сумма Л+П (из неё питается саб магнитолы) не гасится, как бы ни стояла голова. Раздел — Линквиц-Райли 24 дБ/окт (сумма ровная)
    private var bassHz = 0.0
    // [Л1, Л2, П1, П2]
    private val xLP = Array(4) { Biquad() }
    private val xHP = Array(4) { Biquad() }
    private val lowDl = Array(2) { Delay((fs * 0.05).toInt()) }
    private val lowChain = Array(2) { CornerChain(fs) }
    private var lowBuf = FloatArray(0)

    val dynEq = DynEq(fs)
    private var dynUse = false
    // пауза входа, задержанная на D сэмплов (очередь блоков: флаг и длина) — без объектов на каждом блоке
    private val pqF = BooleanArray(512)
    private val pqN = IntArray(512)
    private var pqH = 0
    private var pqC = 0
    private var pqS = 0
    private var pqD = -1
    private var pqLast = true
    private fun pauseAt(pz: Boolean, n: Int, D: Int): Boolean {
        // новая задержка (включили/выключили линейную фазу — линия пустая): первые D сэмплов до динамики доходит тишина
        if (D != pqD) {
            pqD = D
            pqH = 0
            pqC = 0
            pqS = 0
            pqLast = pz
            if (D > 0) {
                pqF[0] = true
                pqN[0] = D
                pqC = 1
                pqS = D
            }
        }
        if (pqC == pqF.size) {
            pqLast = pqF[pqH]
            pqS -= pqN[pqH]
            pqH = (pqH + 1) % pqF.size
            pqC--
        }
        val t = (pqH + pqC) % pqF.size
        pqF[t] = pz
        pqN[t] = n
        pqC++
        pqS += n
        while (pqC > 0 && pqS - pqN[pqH] >= D) {
            pqLast = pqF[pqH]
            pqS -= pqN[pqH]
            pqH = (pqH + 1) % pqF.size
            pqC--
        }
        return if (pqC > 0) pqF[pqH] else pqLast
    }
    private var inSil = 0
    private val silMin = (0.02 * fs).toInt()
    private val rampN = (0.0025 * fs).toInt()
    private var inRamp = rampN
    fun configure(p: Params, eqOn: Boolean = true, gains: DoubleArray? = null) {
        // режим «DSP магнитолы»: то, что умеет чип (уровень, фаза, ФВЧ, ФНЧ каналов), делает чип — у себя это не повторяем
        // (только копии углов: остальные настройки — те же самые)
        val bMax = p.bass.on && p.bass.eqMode == "max"
        val cor = if ((p.huDelay && p.huChip.isNotEmpty()) || bMax) Array(4) {
            i -> Corner().also {
                c -> p.corners[i].copyTo(c)
            // по каждому каналу отдельно: выученный DSP может уметь фильтр только у передних — у задних его делает движок
            if (p.chipDoes("lvl", i)) c.db = 0.0
            if (p.chipDoes("inv", i)) c.inv = false
            if (p.chipDoes("hp", i)) c.hp = 0.0
            if (p.chipDoes("lp", i)) c.lp = 0.0
            // «Бас вместо EQ»: подъёмы EQ и баса канала в басу не складываются с вкладкой «Бас»
            if (bMax) {
                for (j in 0 until 10) if (c.eq[j] > 0) c.eq[j] -= minOf(c.eq[j], p.bass.addAt(OCT10[j]))
                if (c.bb > 0) c.bb -= minOf(c.bb, p.bass.addAt(60.0))
            }
        }
    } else p.corners
        bass.set(p.bass, p.bassEqLow(), p.capNow())
        // «Бас-бустер»: середина и верх (выше раздела «Баса», не ниже 100 Гц) тише на N дБ, низ — как был (у потолка). Раздел — Линквиц–Райли 4-го порядка,
        // как у бас-процессора (низ + верх в сумме ровно). Выключен — блок не работает вовсе (звук бит в бит прежний)
        bxDb = if (useEqBx(p)) p.boosterDb() else 0.0; Procs.bstDb = bxDb; bxT = Params.db2lin(-bxDb)
        // раздел — частота «Баса», но не ниже 100 Гц: у мягких пресетов раздел 60–70 Гц, и 55 Гц попадал в переход (низ проседал на 2–2,6 дБ)
        val bxF = maxOf(100.0, p.bass.fc.coerceIn(40.0, 250.0)); if (bxDb > 0.0 && bxF != bxFc) { bxFc = bxF; for (k in 0..3) { bxL[k].pass(fs, bxF, 0.7071, false); bxH[k].pass(fs, bxF, 0.7071, true) } }
        sagCfg = p.bass.on && p.bass.sag; vdOn = p.volDyn; vdAmp = p.ampVol
        val q0 = Out.quadActive
        val m40 = p.matrix4 && p.sceneOn
        val key = "${m40}|${p.matrixKind}|${p.matrixPos}|${p.matrixDelay}|$q0|${p.sceneOn}|${p.sceneOn && !q0 && p.bassHz > 0}|${p.ai && p.sceneOn && (m40 || q0)}|${p.hp()}|${p.eqLin && eqOn}|${p.lim.on}|${p.lim.on && p.lim.bassFirst}|${p.ddc}|${p.ir.active()}"
        if (!analysis && stKey.isNotEmpty() && key != stKey && swPhase != 2) {
            swP = p
            swEq = eqOn
            swG = gains
            swPhase = 1
            return
        }
        stKey = key
        if (swPhase == 2) {
            // новый режим начинается с чистого листа: в линиях задержки и фильтрах лежит звук старого режима — он бы «выстрелил» при нарастании
            swPhase = 3
            swPos = 0
            for (d in dl) d.clear()
            for (d in wDl) d.clear()
            for (d in lowDl) d.clear()
            for (b in xLP) b.reset()
            for (b in xHP) b.reset()
            for (h in hil) h.reset()
            for (h in hLow) h.reset()
            bassHz = -1.0
            fir.reset()
            pqD = -1
            eqLast = null
            bass.flush()
            lim.reset()
            blim.reset()
            swOn = false
            swRamp = 0
        }
        agLearn = (fs * 3).toLong()   // после смены настроек — подстроиться за ~1 с по 3 с звука, дальше громкость стоит
        // NaN.coerceIn — всё ещё NaN: одна ошибка глушила бы все следующие обработки до перезапуска
        if (!agSeed) {
            agSeed = true
            if (!analysis && agAllowed && p.autoGain) agG = if (agLast.isFinite()) agLast.coerceIn(1.0, 2.0) else 1.0
        }
        hdFix = p.dynHead.coerceIn(0.0, 12.0)
        hdAuto = p.dynAuto && eqOn && agAllowed && !analysis
        // подъём низа, который не зависит от громкости: тембр, «Бас», EQ ниже 200 Гц
        huVis = p.huDelay && !p.hp()
        run {
            val mx = p.corners.maxOf { it.db }
            for (k in 0..3) huG[k] = if (p.corners[k].mute || (p.solo in 0..3 && p.solo != k)) (if (Ak7604.on) 0.316 else Params.db2lin((p.corners[k].db - mx).coerceAtLeast(-30.0))) else Params.db2lin((p.corners[k].db - mx).coerceAtLeast(-30.0))
        }
        chT = if (eqOn) Params.db2lin(p.chipHeadDb()) else 1.0   // запас под EQ чипа «Громкость как у оригинала» обратно не возвращает
        agOn = p.autoGain && !analysis && agAllowed && !p.headKeep
        ldOn = (p.smartLoud || p.bbOn) && eqOn
        ldAmt = p.smartLoudAmt.coerceIn(0.0, 3.0)
        ldP = p
        ldVol = 99.0
        headUpd(if (ldOn) Procs.volDb else 0.0, p)
        vb = if (eqOn) p.vBass.coerceIn(0.0, 1.0) else 0.0
        if (!vbInit) {
            vbInit = true
            for (b in vbLp) b.pass(fs, 120.0, 0.7071, false)
            for (b in vbHp) b.pass(fs, 90.0, 0.7071, true)
            // гармоники «Баса без саба» — до ~450 Гц, круто (4-й порядок): 2-я…5-я гармоники (их и слышно как бас) те же, а «жужжание»
            // 0,5–2,8 кГц на 11 дБ тише (было 600 Гц 2-го порядка: выпрямленный бас пропускал гармоники до 2–3 кГц — призвук, хрип)
            vbLp2.pass(fs, 450.0, 0.7071, false); vbLp3.pass(fs, 450.0, 0.7071, false)
        }
        // запас «держать» статично — только с выключенным лимитером (нечем ловить пики); пресеты без сжатия — запас по песне (лимитер, ride)
        // без лимитера (пресеты «совсем без сжатия») — тоже по песне: старт с полного запаса, громкость поднимается сама, где место есть
        val rideRawNow = rideOn && !p.lim.on && p.headKeep && !analysis
        keepHead = (!p.lim.on && !rideRawNow) || (p.headKeep && !rideOn)
        lim.ride = (rideOn && p.lim.on && p.headKeep) || rideRawNow
        lim.rideCeil = if (rideRawNow) 0.99 * Params.db2lin(if (eqOn) p.chipHeadDb() else 0.0) else 0.0   // с «Запасом под EQ чипа» — ниже на него, как и потолок
        if (rideRawNow && !rideRaw) lim.rideStart(hdNow)
        rideRaw = rideRawNow
        lim.rideMax = if (rideRaw) max(hdNow, 6.0) else hdNow
        // общий выход Android уже делает громкость DSP — второй раз нельзя
        preBase = if (eqOn) Params.db2lin(p.preGain + p.headDb()) else 1.0
        headLin = if (eqOn) Params.db2lin(p.headDb() - p.chipHeadDb()) else 1.0
        pre = preBase * hdT
        mkT = 1.0 / (headLin * hdT) * Params.db2lin(-hdKeepDb)
        if (ver < 0 && eqLast == null) preS = pre
        volT = if (!eqOn && SessionFx.hasGlobal()) 1f else Params.db2lin(p.outGainDb.coerceIn(-24.0, 24.0)).toFloat()
        useEq = eqOn
        useComp = eqOn
        useLim = p.lim.on
        if (useLim) safeOn = false
        // импульсы: спектры общие (кэш), а свёртка — своя у этой обработки (у плеера и петли — разные, иначе они портили бы её друг другу)
        if (!analysis) {
            space.set(p.space)
            val rk = if (p.space.revOn && p.space.room.isNotEmpty()) RoomLib.kernelFor(p.space.room, fs) else null
            if (rk !== roomKernel) {
                roomKernel = rk
                space.conv = rk?.let { Convolver(it) }
            }
        }
        if (!analysis) {
            val nk = if (eqOn && p.ir.active()) Ir.kernelFor(p.ir, fs) else null
            if (nk !== irKernel) {
                irKernel = nk
                irConv = nk?.let { Convolver(it) }
                irDry = null
                irDryR = null
            }
            irG = Params.db2lin(p.ir.gain.coerceIn(-24.0, 12.0))
            irX = p.ir.cross.coerceIn(0.0, 1.0)
            irMix = p.ir.mix.coerceIn(0.0, 1.0)
        }
        ddc = if (eqOn && p.ddc.isNotEmpty()) Import.ddcCoefs(p.ddc, fs)?.let {
            c -> if (ddcSrc !== c) {
                ddcSrc = c
                ddcZ = Array(2) { DoubleArray(c.size / 5 * 4) }
            }
            c
        } else null
        xfG = if (p.hp() && eqOn) doubleArrayOf(0.0, 0.25, 0.4, 0.55)[p.xfeed.coerceIn(0, 3)] else 0.0
        if (!analysis) {
            ex.setWidth(if (eqOn) p.monoNow() else 0.0, if (eqOn) p.sideNow() else 0.0)
            ex.hfAmt = if (eqOn) p.hfrNow() else 0.0
            ex.rv.amtLow = if (eqOn) p.rvLoNow() else 0.0
            ex.rv.amtMid = if (eqOn) p.rvMidNow() else 0.0
            ex.rv.amtTop = if (eqOn) p.hfrNow() else 0.0
            ex.normOn = p.normOn && eqOn
            ex.target = p.normTarget
            ex.downOnly = p.normDown
            lastNormTarget = p.normTarget
            ex.setEar(p.hp() && p.earOn && eqOn, p.earL, p.earR)
        }
        if (xfG > 0 && !xfInit) {
            for (b in xfLp) b.pass(fs, 700.0, 0.6, false)
            xfInit = true
        }
        lin = p.eqLin && eqOn && !analysis
        fir.sync = syncComp
        tone.configure(p)
        toneUse = eqOn && !analysis
        // динамический EQ: поверх обычной кривой; полосы «curve» знают её подъём, датчик «ABS» — запас на входе
        dynUse = eqOn && !analysis   // движок делает EQ сам: тут и живёт динамический EQ (задержка 3 мс — только пока он включён)
        run {
            val dq = if (dynUse && p.eqDyn && (!p.direct || p.directSelf())) DynEqPresets.resolve(p.dynEqP) else null
            val curve = p.dynCurveX ?: p.engineCurve()
            // бас-процессор стоит раньше: насколько он поднял низ (объём + половина глубины) — защитные полосы низа это учитывают
            val lift = if (p.bass.on) (p.bass.boost + 0.5 * p.bass.sub) * 0.5 else 0.0
            dynEq.set(dq, p.dynEqAmt, { f -> Params.interpLog(ISO31, curve, f) }, p.dynSolo(), lift) }
        dess.amount = if (eqOn) p.deEss.coerceIn(0.0, 1.0) else 0.0
        dess.adapt = !p.hp()
        if (eqOn) {
            val g = gains ?: p.eqFit(fs)   // EQ в чипе — у себя только его остаток (подъёмы — до лимитера)
            if (lin && (firLast == null || !g.contentEquals(firLast!!) || !fir.ready)) {
                fir.setGains(g)
                firLast = g.copyOf()
            }
            val last = eqLast
            if (last == null || analysis) {
                eq.setGains(g)
                eqLast = g.copyOf()
            }
            else if (!g.contentEquals(last)) {
                if (eqXf < 1f) eqPend = g.copyOf() else {
                    eqOld.copyFrom(eq)
                    eq.setGains(g)
                    eqLast = g.copyOf()
                    eqXf = 0f
                }
            }
        }
        // пока работает компрессор баса — общий компрессор бас не трогает: мягкий бас остаётся мягким, сжатие не складывается
        bassOwn = p.bass.on && p.bass.cOn
        bCeilW = run {
            val bc = if (p.bass.ceil < -0.05) p.bass.ceil else -1.0
            val mc = if (p.lim.on) p.lim.ceil else 0.0
            ((mc - bc - 1.0) / 3.0).coerceIn(0.0, 1.0)
        }
        comp.set(p.comp, if (bassOwn) p.bass.fc.coerceIn(40.0, 250.0) else 0.0)
        compDisp = p.compByAndroid; compAdapt = p.compByAndroid && p.comp.adapt; compCfg.apply { p.comp.copyTo(this); on = true }
        lim.old = p.softCeil()
        blim.old = p.softCeil()
        // «Запас под EQ чипа»: подъёмы делает чип после нас — потолок ниже ровно на них, иначе свой «Бас», Loudness, тембр
        // подняли бы звук обратно к 0 дБ, и подъём чипа перелил бы его (страховка при выключенном лимитере — так же)
        val hc = if (eqOn) p.chipHeadDb() else 0.0
        val lc = if (hc < -0.05) Lim().also { p.lim.copyTo(it); it.ceil = (p.lim.ceil + hc).coerceAtLeast(-30.0) } else p.lim
        safeC = 0.966 * Params.db2lin(hc)
        lim.headLin = Params.db2lin(hc)
        lim.set(lc)
        blim.pri = p.lim.bassPri
        blimOn = p.lim.on && p.lim.bassFirst
        blimDrive = 10.0.pow(p.lim.drive.coerceIn(0.0, 12.0) / 20.0)
        blimCeil = 10.0.pow(lc.ceil / 20.0) / blimDrive
        oK = if (eqOn) Params.db2lin(p.preGain.coerceIn(-24.0, 24.0) + p.chipHeadDb()) * Params.db2lin(-hdKeepDb) else 1.0
        oHoldN = (fs * 0.025).toInt() + (if (lin) FirEq.LATENCY else 0)
        midG = if (p.vcOn) Params.db2lin(p.midDb.coerceIn(-12.0, 12.0)).toFloat() else 1f
        sideG = if (p.vcOn) p.width.coerceIn(0.0, 2.0).toFloat() else 1f
        msOn = abs(midG - 1f) > 1e-3 || abs(sideG - 1f) > 1e-3
        // обработка каналов (фильтры, EQ, буст, динамика) работает и когда задержки делает магнитола: тогда без задержек и матрицы
        val chanProc = cor.any { it.hp > 0 || it.lp > 0 || it.eq.any { e -> abs(e) > 0.01 } || abs(it.bb) > 0.01 || it.soft > 0.05 || it.cOn || it.lOn || abs(it.lvl) > 0.01 }
        scene = p.sceneOn || chanProc
        m4 = p.matrix4 && p.sceneOn
        sep = p.separation.coerceIn(0.0, 1.0)
        quadOut = Out.quadActive
        classic = p.matrixKind == "classic"
        hp = p.hp()
        if (hp) {
            scene = true
            m4 = false
            quadOut = false
            byCar = false
            (bin ?: Binaural(fs).also { bin = it }).let {
                it.set(p.hpAz())
                it.room = p.hpRoom.coerceIn(0.0, 1.0)
            }
            (hr ?: HpRender(fs).also { hr = it; it.sync = analysis || syncComp }).set(p)
        }
        wire = m4 && !quadOut && p.matrixDelay != "corner"
        // в смеси — одна задержка на провод, иначе гребёнка
        virt = Virt.`is`(p)
        if (virt) wire = true
        ai = p.ai && !hp && p.sceneOn && (m4 || quadOut)
        if (ai) {
            val u = up ?: Upmix(fs).also { up = it }
            u.depth = p.aiDepth.coerceIn(0.0, 1.0)
            // бас — во все углы: 4 канала — каждому динамику весь бас; смесь в проводе — поровну, в сумме ровно один бас; матрица с противофазой — только перед
            u.coherent = virt
            if (quadOut) {
                u.bassF = 0.7071
                u.bassR = 0.7071
            } else if (virt) {
                u.bassF = 0.5
                u.bassR = 0.5
            } else {
                u.bassF = 1.0
                u.bassR = 0.0
            }
        }
        byCar = p.matrixPos == "car" || p.matrixPos == "cal"
        if (p.matrixPos == "cal") {
            // подстроено по слуху: Л = cos θ, П = sin θ со сдвигом фазы φ (через пару Гильберта: cos φ·0° + sin φ·90°)
            for (k in 0..3) {
                val th = p.calPan[k].coerceIn(0.0, 1.0) * PI / 2
                val ph = Math.toRadians(p.calPh[k])
                kaL[k] = cos(th)
                kbL[k] = 0.0
                kaR[k] = sin(th) * cos(ph)
                kbR[k] = sin(th) * sin(ph)
                // «развязка» — громкость тыла
                if (k >= 2) {
                    val rs = 0.4 + 0.6 * p.separation.coerceIn(0.0, 1.0)
                    kaL[k] *= rs
                    kaR[k] *= rs
                    kbR[k] *= rs
                }
                azimuth[k] = Double.NaN
            }
        } else if (byCar) {
            // UHJ: W = 0,707·s, X = cos θ·s, Y = sin θ·s → S = 0,9397W + 0,1856X; D = j(−0,3420W + 0,5099X) + 0,6555Y; Л = (S+D)/2, П = (S−D)/2
            val ph = (p.separation.coerceIn(0.0, 1.0) * 1.25)   // «развязка» — сила фазовой (тыловой) части
            for (k in 0..3) {
                // направление — от места слушателя с сайта (не от перетаскиваемой головы): голова меняет только задержки, громкость/панораму — нет
                val dx = -(p.spk[k][0] - p.siteHead[0])
                val dz = -(p.spk[k][2] - p.siteHead[2])
                val th = atan2(dx, dz)
                azimuth[k] = Math.toDegrees(th)
                val w = 0.7071
                val x = cos(th)
                val y = sin(th)
                val sA = 0.9397 * w + 0.1856 * x
                val dJ = (-0.3420 * w + 0.5099 * x) * ph
                val dY = 0.6555 * y
                var aL = 0.5 * (sA + dY)
                var bL = 0.5 * dJ
                var aR = 0.5 * (sA - dY)
                var bR = -0.5 * dJ
                // каждый источник одинаково громкий, где бы ни стоял (мощность = 1/2, как у переднего угла)
                val pw = sqrt(aL * aL + bL * bL + aR * aR + bR * bR)
                val g = if (pw > 1e-6) 0.7071 / pw else 0.0
                aL *= g
                bL *= g
                aR *= g
                bR *= g
                kaL[k] = aL
                kbL[k] = bL
                kaR[k] = aR
                kbR[k] = bR
            }
        }
        // задержка угла в мс + добавка сцены ровно в сэмплах этой частоты
        val sAdj = p.sideAdjMs()
        // задержки делает чип — только если он их умеет (huDly): Topway (только EQ) и DSP с ещё не выученными задержками — движок
        val ems = if (p.huDly) DoubleArray(4) else DoubleArray(4) { (Math.round((cor[it].ms + (if (it < 2) sAdj[it] else 0.0)) * 1e-3 * fs) + p.sceneOff[it]) * 1000.0 / fs }   // задержки делает DSP магнитолы
        val base = (if ((p.matrix4 && !wire) || quadOut) ems.toList() else ems.take(2)).minOrNull() ?: 0.0
        // фейдер настоящий только при 4 выходах; в смеси он переводит звук между передней и задней копией без потери уровня; иначе не трогает звук
        val fd = Virt.fader(p, p.fader.coerceIn(-1.0, 1.0), vst)
        // фейдер: ослабляем дальнюю пару (на краю — тишина), ближнюю не трогаем — громкость не скачет вверх
        fun fadeDb(rear: Boolean): Double {
            val x = if (rear) fd else -fd
            return if (x > 0) 20 * log10(max(1e-3, 1 - x)) else 0.0
        }
        val nb = if (p.sceneOn && !quadOut && !hp && !virt) p.bassHz.coerceIn(0.0, 250.0) else 0.0
        if (nb != bassHz) {
            bassHz = nb
            if (nb > 0) for (k in 0..3) {
                xLP[k].pass(fs, nb, 0.7071, false)
                xHP[k].pass(fs, nb, 0.7071, true)
            }
        }
        // общая задержка баса — середина между передними (бас остаётся вместе со сценой, но Л и П совпадают)
        val lowMs = (ems[0] + ems[1]) / 2 - base
        // бас идёт мимо AI — ждёт столько же, сколько анализ (21 мс), чтобы сойтись с верхами
        for (k in 0..1) {
            lowDl[k].samples = lowMs * 1e-3 * fs + (if (ai) Upmix.LATENCY else 0)
            lowChain[k].set(cor[k])
        }
        val ad = p.autoLevelDb()
        // AI сохраняет мощность сам; матрица «как DSP» без гребёнки — замер в фоне тогда только зря грузит процессор
        if (!analysis && p.levelComp && p.sceneOn && !quadOut && !ai && !hp && (m4 || bassHz > 0) && !(wire && bassHz <= 0)) {
            // замер — в фоне (не в звуковом потоке: на слабой магнитоле это были бы щелчки); звук плавно подхватит результат
            val snap = p.copy()
            if (syncComp) computeComp(snap) else {
                pendingComp.set(snap)
                compPool.execute { pendingComp.getAndSet(null)?.let { computeComp(it) } }
            }
    } else {
        gcL = 1.0
        gcR = 1.0
    }
        for (k in 0..1) wDl[k].samples = if (wire) (ems[k] - base) * 1e-3 * fs else 0.0
        if (hp) {
            // наушники: свои 4 виртуальных канала, без задержек салона, автоуровней и фейдера
            for (i in 0..3) {
                val h = p.hpCorners[i]
                dl[i].samples = 0.0
                cg[i] = if (p.solo in 0..3 && p.solo != i) 0.0 else if (h.mute) 0.0 else Params.db2lin(h.db + h.lvl + p.hpDistDb(i)) * if (h.inv) -1.0 else 1.0
                chain[i].set(h)
                dyn[i].set(h)
            }
        } else {
        // соло заднего канала в 2 проводах (сцена без матрицы): тыл идёт по проводу своей стороны — играет сторона (Л для ЗЛ, П для ЗП),
        // остальные выходы глушит чип (у AK7604 — до −10 дБ, у FYT — совсем). Раньше соло тыла глушило оба провода — тишина везде
        val so = if (!m4 && !quadOut && p.solo in 2..3) p.solo - 2 else p.solo
        for (i in 0..3) {
            dl[i].samples = if (p.sceneOn && !wire) (ems[i] - base) * 1e-3 * fs else 0.0
            cg[i] = if (so in 0..3 && so != i) 0.0 else if (!p.sceneOn) Params.db2lin(cor[i].lvl) else if (cor[i].mute) 0.0 else Params.db2lin(cor[i].db + cor[i].lvl + ad[i] + fadeDb(i >= 2)) * if (cor[i].inv) -1.0 else 1.0
            chain[i].set(cor[i])
            dyn[i].set(cor[i])
        } }
        // без сцены (стерео: магнитола или DSP магнитолы раскладывает сама) и в 2 проводах без матрицы соло заднего канала — это его
        // сторона: Л для ЗЛ, П для ЗП. Раньше соло тыла глушило и Л, и П — тишина везде
        val soS = if ((!p.sceneOn || (!m4 && !quadOut && !hp)) && p.solo in 2..3) p.solo - 2 else p.solo
        for (i in 0..1) lg[i] = if (soS in 0..3 && soS != i) 0.0 else if (!p.sceneOn) Params.db2lin(cor[i].lvl) else if (cor[i].mute) 0.0 else Params.db2lin(cor[i].db + cor[i].lvl + ad[i]) * if (cor[i].inv) -1.0 else 1.0
        if (swPhase == 3 && swPos == 0) swHold = (dl.maxOf { it.samples } + wDl.maxOf { it.samples } + lowDl.maxOf { it.samples }).toInt() + (if (useLim) lim.latency + (if (blimOn) blim.latency else 0) else 0) + (if (lin) FirEq.LATENCY else 0) + (if (dynUse && dynEq.delayed) dynEq.latency else 0) + (if (bass.active) bass.latency else 0) + 4
    }

    /**
     * buf — стерео-вход (и выход, если quad == null). quad — выход на 4 настоящих канала FL FR RL RR (магнитола с 4-канальным выходом):
     * тогда каждый угол — свой динамик со своей задержкой, как в DSP; матрица не нужна.
     */
    fun process(buf: FloatArray, n: Int, quad: FloatArray? = null) {
        // пустой блок (у декодера бывает буфер нулевой длины — конец файла, смена формата): раньше энергия блока считалась
        // как 0/0 = «не число» и портила авто-громкость и датчики — звук пропадал до пересоздания обработки
        if (n <= 0) return
        val tc = if (!allowTest) -1 else if (Procs.test >= 0) Procs.test else testCorner
        // «звук плоский?»: пик и энергия входа (до всей обработки) — сравниваются с выходом в конце блока
        if (tc < 0 && !analysis) fw.input(buf, n)
        // «где хрип»: запись уже на 0 дБ? (только счёт — звук не меняется)
        if (tc < 0 && !analysis) { var f = 0; var j = 0; val m = n * 2; while (j < m) { if (abs(buf[j]) >= 0.9995f) f++; j++ }; Clip.input(f) }
        if (tc >= 0) { testFill(buf, n) }
        // пауза между треками («⏭», пауза плеера): по ИСХОДНОМУ звуку (до EQ — хвосты фильтров не мешают).
        // В паузе компрессоры держат сжатие, каким оно было: новый трек не стартует «без обработки» громче, чем надо.
        // Звук после паузы — с подводкой 2,5 мс: если плеер обрезал начало без плавности, щелчка нет
        run {
            var pk = 0f
            var j = 0
            while (j < n * 2) {
                val a = abs(buf[j])
                if (a > pk) pk = a
                j++
            }
            if (pk < 1e-4f) inSil += n else {
                if (inSil >= silMin) inRamp = 0
                inSil = 0
            }
            // тишина: хвосты фильтров, ревербератора и огибающих сходят в «денормали» (числа меньше 1e-308) — на них процессор считает
            // в 10–100 раз медленнее (замер: блок тишины 5–18 мс против 0,3 мс с музыкой — при блоке 10,7 мс это пропуски звука и
            // разряд батареи в паузах). Неслышимая «пыль» ±1e-18 (−360 дБ) держит всё в обычных числах
            if (pk < 1e-12f) {
                j = 0
                while (j < n * 2) {
                    val dd = if ((j shr 1) and 1 == 0) 1e-18f else -1e-18f
                    buf[j] += dd
                    buf[j + 1] += dd
                    j += 2
                }
            }
            // пауза для динамики (компрессоры, «Бас», динамический EQ держат состояние) — с той же задержкой, с какой до них идёт звук:
            // с линейной фазой (0,09 с) пауза по входу начиналась, пока к компрессорам ещё шёл конец трека, и кончалась на 0,09 с раньше
            // нового трека — компрессоры «отпускали» на тишине и предзвоне фильтра, первый удар проходил несжатым
            val pz = pauseAt(inSil >= silMin, n, if (lin) FirEq.LATENCY else 0)
            comp.pause = pz
            bass.pause = pz
            dynEq.pause = pz
            for (d in dyn) d.pause = pz
            dynEq.preLat = if (bass.active) bass.latency else 0
            if (inRamp < rampN) {
                j = 0
                while (j < n && inRamp < rampN) {
                    val x = (inRamp + 1f) / rampN
                    val g = x * x * (3 - 2 * x)
                    buf[2 * j] *= g
                    buf[2 * j + 1] *= g
                    inRamp++
                    j++
                }
            }
        }
        // одинаковая громкость треков — до всего (и до замера «громкость как у оригинала»); восстановление верхов — до эквалайзера
        if (tc < 0 && !analysis) {
            var pk = 0f
            var j = 0
            while (j < n * 2) {
                val a = kotlin.math.abs(buf[j])
                if (a > pk) pk = a
                j++
            }
            ex.norm(buf, n)
            ex.rv.process(buf, n)
            ex.hfr(buf, n)
            // показания пишет тот, в ком звучит музыка: петля Shizuku в тишине (пока играет встроенный плеер) их не затирает
            if (pk > 1e-4f) {
                Procs.hfCut = ex.cutHz
                Procs.trackDb = ex.trackDb
                Procs.normDb = ex.normGainDb
                Procs.rvLow = ex.rv.low
                Procs.rvMud = ex.rv.mud
                Procs.rvBox = ex.rv.box
                Procs.rvPres = ex.rv.pres
                Procs.rvTop = ex.rv.top
                Procs.rvHiss = ex.rv.hiss
                Procs.rvRumble = ex.rv.rumble
                Procs.rvSeen = ex.rv.seen
            }
        }
        // низ исходного звука (после выравнивания громкости треков — она и есть «оригинал» для слуха) — для лимитера низа
        if (tc < 0 && useLim && blimOn && floorOn) {
            if (oBuf.size < n) oBuf = DoubleArray(n)
            var j = 0
            while (j < n) {
                val a = abs(oLp[1].process(oLp[0].process(buf[2 * j].toDouble())))
                val b = abs(oLp[3].process(oLp[2].process(buf[2 * j + 1].toDouble())))
                val m = max(a, b)
                if (m >= oEnv) {
                    oEnv = m
                    oHold = oHoldN
                } else if (oHold > 0) oHold -= 1 else oEnv *= oRel
                if (!oEnv.isFinite()) {
                    oEnv = 0.0
                    for (f in oLp) f.reset()
                }
                oBuf[j] = oEnv
                j++
            }
        }
        // «громкость как у оригинала»: запоминаем энергию входа (с той же тонкомпенсацией, что ниже — её подъём не съедаем)
        if (agOn && tc < 0) {
            var e = 0.0
            var j = 0
            while (j < n * 2) {
                val a = rLd[4].process(rLd[1].process(rLd[0].process(buf[j].toDouble())))
                val b = rLd[5].process(rLd[3].process(rLd[2].process(buf[j + 1].toDouble())))
                e += a * a + b * b
                j += 2
            }
            // «не число» в фильтрах замера громкости — сбросить, иначе авто-громкость сломана навсегда
            if (!e.isFinite()) {
                e = 0.0
                for (f in rLd) f.reset()
            }
            val k = exp(-n / (fs * 20.0))
            agIn = k * agIn + (1 - k) * e / n
            val kf = exp(-n / fs)
            agInF = kf * agInF + (1 - kf) * e / n
            agBlk = e / n
        }
        var i = 0
        // уровень перед EQ (авто-уровень меняется вместе с EQ) — плавно, иначе ступенька = щелчок
        if (pre != 1.0 || preS != 1.0) {
            while (i < n * 2) {
                preS += (pre - preS) * 0.0003
                buf[i] = (buf[i] * preS).toFloat()
                buf[i + 1] = (buf[i + 1] * preS).toFloat()
                i += 2
            }
            if (abs(preS - pre) < 1e-6) preS = pre
        }
        // громкость DSP (ползунок): плавно, до лимитера — перегрузить не даст
        if (volT != 1f || volS != 1f) {
            var j = 0
            while (j < n * 2) {
                volS += (volT - volS) * 0.002f
                buf[j] *= volS
                buf[j + 1] *= volS
                j += 2
            }
            if (abs(volS - volT) < 1e-5f) volS = volT
        }
        if (useEq && tc < 0 && lin) fir.process(buf, n)
        else if (useEq && tc < 0) {
            if (eqXf < 1f) {
                if (eqTmp.size < n * 2) eqTmp = FloatArray(n * 2)
                System.arraycopy(buf, 0, eqTmp, 0, n * 2)
                eqOld.process(eqTmp, n)
                eq.process(buf, n)
                var j = 0
                while (j < n * 2) {
                    val f = eqXf
                    buf[j] = eqTmp[j] * (1 - f) + buf[j] * f
                    buf[j + 1] = eqTmp[j + 1] * (1 - f) + buf[j + 1] * f
                    eqXf = minOf(1f, eqXf + eqStep)
                    j += 2
                }
                if (eqXf >= 1f) eqPend?.let {
                    g -> eqPend = null
                    eqOld.copyFrom(eq)
                    eq.setGains(g)
                    eqLast = g
                    eqXf = 0f
                }
            } else eq.process(buf, n)
        }
        if (tc < 0) ddc?.let { ddcProc(buf, n, it) }
        if (tc < 0) irConv?.let { irProc(buf, n, it) }
        if (tc < 0 && toneUse && tone.active) {
            tone.process(buf, n, Procs.volDb)
            for (b in 0..3) Procs.tone[b] = tone.now[b]
        }
        if (tc < 0) loudness(buf, n)
        if (tc < 0 && (vb > 0 || vbS > 1e-4)) virtualBass(buf, n)
        // бас-процессор: до общего компрессора (общий тогда не «качается» от баса)
        // компрессор баса включён — бас и остальное сжимаются раздельно: общий компрессор получает звук без баса, бас — только свой
        val split = useComp && tc < 0 && bass.active && bassOwn && comp.active
        // потолок лимитера баса — на выходе: возврат запаса после «Баса» (если он возвращается) вычитается из потолка
        // Только если потолок баса заметно ниже общего: потолок баса у общего (−1 против −1,5) — выход и так не выше общего потолка,
        // а вычет запаса делал бас тише на 0,5–1,5 дБ без пользы (замер: «Бас», «Дабстеп», «SPL», «Фонк» и др.)
        if (useComp && tc < 0 && bass.active) bass.ceilAdjDb = if (keepHead) 0.0 else -20 * log10(mkT.coerceAtLeast(1e-6)).coerceAtLeast(0.0) * bCeilW
        if (useComp && tc < 0 && bass.active) {
            // защита от просадки питания — от громкости: с −18 дБ начинает, к −6 дБ — полностью (на тихой питания хватает)
            bass.sagAmt = if (sagCfg) ((Procs.volDb + 18.0) / 12.0).coerceIn(0.0, 1.0) else 0.0
            if (split) {
                if (bassLow.size < n * 2) bassLow = FloatArray(n * 2)
                bass.process(buf, n, bassLow)
            } else bass.process(buf, n)
        }
        // запас снимается после «Баса», ПЕРЕД компрессором: компрессор, динамический EQ и антишипение видят звук в его настоящей громкости.
        // Раньше запас (7–16 дБ у пресетов с басом) возвращался только перед лимитером — компрессоры пресетов не доходили до порога
        // (замер: 0 дБ сжатия у «Город», «Бас», «Рэп», «Тяжёлый рок»…), а их работу делали лимитер (до 9 дБ) и лимитер низа (до 12 дБ).
        // «Бас» остаётся до возврата: его пороги подобраны под звук с запасом (иначе он сжимает бас на 7–8 дБ и пресеты с басом теряют низ).
        // Пресеты «без сжатия» и выключенный лимитер — после динамики запас снова убирается (он у них и есть запас, громкость — ручкой магнитолы)
        if (tc < 0 && (mkT != 1.0 || mkS != 1.0)) {
            val sp = split
            var s0 = 0
            while (s0 < n) {
                mkS += (mkT - mkS) * 0.0003
                val g = mkS.toFloat()
                buf[2 * s0] *= g
                buf[2 * s0 + 1] *= g
                if (sp) {
                    bassLow[2 * s0] *= g
                    bassLow[2 * s0 + 1] *= g
                }
                s0++
            }
            if (abs(mkS - mkT) < 1e-6) mkS = mkT
        }
        if (useComp && tc < 0 && comp.active) comp.process(buf, n, if (split) bassLow else null)
        else if (compDisp && tc < 0) {
            // компрессор делает Android до петли: для графика — уровень там, где стоял бы компрессор движка (звук не меняется)
            var pk = 0f; var e = 0.0
            var j = 0
            while (j < n * 2) { val a = abs(buf[j]); if (a > pk) pk = a; e += buf[j].toDouble() * buf[j]; j++ }
            dispIn = if (pk < 1e-6f) -120.0 else 20 * log10(pk.toDouble())
            // средняя громкость песни — для компрессора Android «по песне» (как у движка: растёт за ~3 с, спадает за ~12 с, тишина не в счёт)
            if (compAdapt && n > 0) { val b = e / (2 * n); if (10 * log10(b * 2 + 1e-12) > -45.0) {
                if (progE <= 0.0) progE = b else { val k = exp(-n / ((if (b > progE) 3.0 else 12.0) * fs)); progE = k * progE + (1 - k) * b }
                Procs.progDb = 10 * log10(progE * 2 + 1e-12); Procs.progT = System.currentTimeMillis() } }
        }
        if (split) {
            var j = 0
            while (j < n * 2) {
                buf[j] += bassLow[j]
                j++
            }
        }
        // динамический EQ — после «Баса» и компрессора: видит тот бас, что реально пойдёт дальше (с подъёмом бас-процессора),
        // и ловит то, что они пропустили. С бас-процессором работают вместе, а не дважды: компрессор баса выравнивает бас, поэтому
        // полосы «к своей норме» срабатывают реже сами собой, а «Бас без хрипа» (по уровню) ловит удары у потолка уже после его подъёма
        // задержка 3 мс — только пока он включён
        if (tc < 0 && dynUse) {
            dynEq.process(buf, n)
            for (k in 0 until 8) Procs.dynEq[k] = dynEq.curDb[k]
        }
        // антишипение — после всех подъёмов (EQ, тембр, Loudness, компрессор): ловит то, что они вытолкнули наверх
        if (tc < 0 && dess.active) {
            dess.process(buf, n)
            Procs.dessDb = dess.lastCutDb
        } else Procs.dessDb = 0.0
        if (tc < 0 && keepHead && mkS != 1.0) {
            val g = (1.0 / mkS).toFloat()
            var j = 0
            while (j < n * 2) {
                buf[j] *= g
                j++
            }
        }
        // середина/бока: «Голос (центр)» и «Ширина» — до сцены, значит работают во всех режимах
        if ((msOn || midS != 1f || sideS != 1f) && tc < 0) {
            var j = 0
            while (j < n * 2) {
            midS += (midG - midS) * 0.002f
            sideS += (sideG - sideS) * 0.002f
            if (!msOn && abs(midS - 1f) < 1e-4f && abs(sideS - 1f) < 1e-4f) {
                midS = 1f
                sideS = 1f
            }
            val l = buf[j]
            val r = buf[j + 1]
            val m = 0.5f * (l + r) * midS
            val s = 0.5f * (l - r) * sideS
            buf[j] = m + s
            buf[j + 1] = m - s
            j += 2
        }
    }
        // «Бас-бустер»: после всей динамики (компрессоры и лимитер «Баса» работают как без него), до сцены и общего лимитера.
        // Низ остаётся у потолка, середина и верх тише на N — громкость добирается ручкой магнитолы; выход не выше 0 дБFS
        if (tc < 0 && (bxDb > 0.0 || bxMix > 0.0)) bxProc(buf, n)
        // пространство: отражения добавляются к стерео до сцены — сцена, матрица, 4 канала и наушники сами разводят их по сторонам и назад
        if (tc < 0 && !analysis) ex.width(buf, n)
        if (tc < 0 && !analysis && space.active) space.process(buf, n)
        if (tc < 0 && !analysis) Rta.push(buf, n)   // спектр для графиков (только пока график на экране)
        val out: FloatArray
        val ch: Int
        if (quad != null) {
            quadProc(buf, quad, n, tc)
            out = quad
            ch = 4
        }
        else if (hp) {
            hpProc(buf, n, tc)
            if (tc < 0 && (xfG > 0 || xfS > 1e-4)) xfeedProc(buf, n)
            if (tc < 0 && !analysis) ex.ear(buf, n)
            out = buf
            ch = 2
        }
        else {
            if (scene || tc >= 0) sceneProc(buf, n, tc)
            out = buf
            ch = 2
        }
        if (agOn && tc < 0) {
            var e = 0.0
            var j = 0
            while (j < n * ch) {
                e += out[j] * out[j]
                j++
            }
            // «Бас-бустер»: середина тише нарочно (добирается ручкой) — авто-громкость считает звук как без него: не возвращает
            // эту тишину (иначе подняла бы и низ в лимитер) и не теряет своё обычное выравнивание (иначе низ проседал на 1,5–2 дБ)
            if (bxMix > 0.0 && bxR > 1e-6 && bxR < 1.0) e /= bxR
            if (!e.isFinite()) e = 0.0
            if (!agOut.isFinite() || !agOutF.isFinite()) {
                agOut = 0.0
                agOutF = 0.0
            }
            val k = exp(-n / (fs * 20.0))
            agOut = k * agOut + (1 - k) * e / n * 2.0 / ch
            val kf = exp(-n / fs)
            agOutF = kf * agOutF + (1 - kf) * e / n * 2.0 / ch
            // цель: выход не тише входа × громкость DSP (только поднимает). Никакого «дыхания» посреди песни:
            //  • после смены настроек — подстройка за ~1 с (по 3 с звука), дальше громкость СТОИТ;
            //  • поправка по долгому среднему — только в паузе между треками (в тишине её не слышно).
            // запас уже возвращён выше (mkS); ручной «Запас под динамику» — нет, и авто-громкость его тоже не возвращает (иначе подняла бы обратно)
            val kpT = Params.db2lin(-hdKeepDb)
            fun ratio(i: Double, o: Double) = if (i < 1e-7 || o < 1e-9) agG else sqrt(i * volT * volT * chT * chT * kpT * kpT / o).coerceIn(1.0, 2.0)
            val silent = agBlk < 1e-8
            if (silent) agSil += n else agSil = 0
            var want = agG
            var rate = 0.0
            if (silent && agSil > fs * 0.4) {
                want = ratio(agIn, agOut)
                rate = 1.0 / (fs * 0.05)
            }
            else if (!silent && agLearn > 0) {
                want = ratio(agInF, agOutF)
                rate = 1.0 / (fs * 0.4)
                agLearn -= n
            }
            // лимитер уже жмёт (>1 дБ) — не поднимать: иначе звук становится «тише, но плотнее»
            if (useLim && lim.lastG < 0.708 && want > agG) want = agG
            // лимитер баса уже жмёт сильно (> 3 дБ) — тоже не поднимать: иначе авто-громкость возвращала то, что срезал его потолок
            // (замер: «Ночь» −8 дБ → бас на выходе −6,7 дБ)
            if (bass.active && bass.cut > 3.0 && want > agG) want = agG
            var s = 0
            while (s < n) {
                if (rate > 0) agG += (want - agG) * rate
                val g = agG.toFloat()
                for (c in 0 until ch) out[s * ch + c] *= g
                s++
            }
            if (!agG.isFinite()) agG = 1.0
            Procs.agDb = 20 * log10(agG)
            if (!analysis) agLast = agG
        }
        // громкость магнитолы у верха — потолок плавно ниже (до −3,5 дБ на максимуме): её усилитель не хрипит; на средней и тихой — весь запас для громкости
        // «Динамика от громкости» (выключатель): выше порога хрипа усилителя потолок ниже на столько же дБ, на сколько громкость выше
        // порога (пики в усилитель не растут, звук плотнее); без выключателя — прежний запас до −3,5 дБ у самого верха
        val vd = vdOn && !hp && useLim
        val ac = if (hp || !useLim) 0.0 else if (vd) VolDyn.cut(Procs.volDb, vdAmp) else if (!AmpGuard.on) 0.0 else ((Procs.volDb + 14.0) / 14.0 * 3.5).coerceIn(0.0, 3.5)
        if (abs(ac - ampCut) > 0.05) {
            ampCut = ac
            lim.setAmp(ac)
        }
        // она же на тихой: вход лимитера чуть выше (до +3 дБ к −40 дБ) — тихие места не тонут в шуме; плавно внутри блока
        val vdT = if (vd) Params.db2lin(VolDyn.dense(Procs.volDb)) else 1.0
        if (vdT != 1.0 || vdG != 1.0) { val g0 = vdG; var s = 0
            while (s < n) { val g = (g0 + (vdT - g0) * (s + 1) / n).toFloat(); for (c in 0 until ch) out[s * ch + c] *= g; s++ }
            vdG = if (abs(vdT - 1.0) < 1e-9) 1.0 else vdT }
        // «где хрип»: перед лимитером выше 0 дБ? (замер, звук не трогается)
        if (tc < 0 && !analysis) { var pk = 0f; var j = 0; val m = n * ch; while (j < m) { val a = abs(out[j]); if (a > pk) pk = a; j++ }; Clip.pre(pk) }
        if (useLim) lim.guardIn(out, n, ch)
        if (useLim && blimOn) blim.process(out, n, ch, lim.ampCeil(blimCeil * blimDrive) / blimDrive, if (floorOn && tc < 0 && oBuf.size >= n) oBuf else null, oK * volS)
        if (useLim) {
            lim.process(out, n, ch)
            lim.guardUpdate(n, if (blimOn) blim.lastAvgDb else 0.0)
        }
        // лимитер выключен: защита от клиппинга — ниже −0,3 дБ без изменений, выше мягко скругляется (раньше микшер резал «квадратом»)
        else {
            if (rideRaw && tc < 0) {
                lim.guardIn(out, n, ch)
                lim.guardUpdate(n, 0.0, true)
            }
            if (!safeOn) { safeOn = true; safeG = 1.0 }
            safeRide(out, n, ch)
            var j = 0
            val kn = 0.966f
            val top = 0.999f
            while (j < n * ch) {
                val a = abs(out[j])
                if (a > kn) {
                    out[j] = (if (out[j] < 0f) -1f else 1f) * (kn + (top - kn) * tanh(((a - kn) / (top - kn)).toDouble()).toFloat())
                    if (a > 1f) Procs.safeHits++
                }
                j++
            }
        }
        // «где хрип»: на выходе всё ещё выше 0 дБ? (после лимитера/защиты — не должно быть)
        if (tc < 0 && !analysis) { var o = 0; var j = 0; val m = n * ch; while (j < m) { if (abs(out[j]) > 1.0001f) o++; j++ }; Clip.out(o) }
        // смена режима: этот блок затухает, затем новый режим, следующий блок — нарастает
        if (swPhase == 1) {
            var k = 0
            while (k < n) {
                val x = 1f - (k + 1f) / n
                val g = x * x * (3 - 2 * x)
                for (c in 0 until ch) out[k * ch + c] *= g
                k++
            }
            swPhase = 2
            swP?.let { configure(it, swEq, swG) }
            swP = null
        }
        else if (swPhase == 3) {
            // тишина, пока очищенные линии задержки не наполнятся (иначе задержанный канал «включится» ступенькой посреди нарастания), затем плавное нарастание 20 мс
            // нарастание начинается, когда из обработки реально пошёл звук (у сцены наушников и лимитера своя задержка), не позже 0,1 с; форма — S-кривая
            var k = 0
            while (k < n) {
                if (!swOn && swPos >= swHold) {
                    var a = 0f
                    for (c in 0 until ch) a = max(a, abs(out[k * ch + c]))
                    if (a > 1e-5f || swPos > swHold + 4800) swOn = true
                }
                val x = if (swOn) (swRamp / 960f).coerceIn(0f, 1f) else 0f
                val g = x * x * (3 - 2 * x)
                for (c in 0 until ch) out[k * ch + c] *= g
                k++
                swPos++
                if (swOn) swRamp++
            }
            if (swOn && swRamp >= 960) swPhase = 0
        }
        publish(out, n, ch, tc, quad)
    }

    /** После обработки блока: пик и «звук плоский?», уровни каналов и полос для приборов и ореолов, показания сжатия.
     *  Приборы пишет только поток, в котором есть звук (Procs.meterOwn) — звук этот код не меняет. */
    private fun publish(out: FloatArray, n: Int, ch: Int, tc: Int, quad: FloatArray?) {
        var pk = 0f
        var oe = 0.0
        var i = 0
        while (i < n * ch) {
            val a = abs(out[i])
            if (a > pk) pk = a
            oe += out[i] * out[i].toDouble()
            i++
        }
        peakDb = if (pk < 1e-6f) -120.0 else 20 * log10(pk.toDouble())
        if (tc < 0 && !analysis) {
            val limDb = if (useLim) -20 * log10(lim.lastG.coerceIn(1e-6, 1.0)) else 0.0
            fw.output(oe, n, ch, limDb, comp.effective(), max(bass.cut, bass.red))
        }
        val own = analysis || Procs.meterOwn(this, pk > 1e-5f)
        if (!hp) {
            // без сцены и 4 каналов на выходе просто Л и П
            if (!scene && quad == null) mt.lr(out, n)
            when {
                // «DSP магнитолы»: стерео уходит в чип, он сам раскладывает на 4 угла (свои уровни/выкл) — приборы показывают все четыре
                huVis -> mt.huMap(huG)
                // 2 канала: магнитола сама отдаёт Л и П и на перёд, и на зад — задние динамики (и саб на заднем канале) играют то же.
                // Раньше задние уровни оставались −120 дБ: ореолы зада и саба на «Сцене» не светились вовсе
                quad == null && !m4 && tc < 0 -> mt.mirrorRear()
            }
            mt.levels(own)
            if (!analysis) {
                mt.flush(n, own)
                if (own) {
                    Procs.bandT = System.nanoTime()
                    Procs.bandSnap()
                }
            }
        } else if (own) {
            for (k in 0..3) {
                Procs.chLev[k] = Procs.hpLev[k] + 28.9
                for (b in 0..2) Procs.chBand[k][b] = Procs.chLev[k]
            }
            if (!analysis) {
                Procs.bandT = System.nanoTime()
                Procs.bandSnap()
            }
        }
        // недавний максимум среза — только для приборов
        if (!own) {
            lim.maxCut = 0.0
            blim.maxCut = 0.0
            return
        }
        Procs.aiRear = if (ai) up?.rearShare ?: 0.0 else -1.0
        Procs.peak = peakDb
        Procs.peakAt = android.os.SystemClock.uptimeMillis()
        Procs.compRed = comp.reduction
        Procs.bassRed = bass.red
        Procs.bassCut = bass.cut
        Procs.compIn = comp.inDb
        // компрессор у Android: бегунок и «сейчас сжимает» — по уровню, который видит движок, и кривой компрессора (приблизительно)
        if (compDisp) { Procs.compIn = dispIn; Procs.compRed = if (compAdapt) comp.staticDbAt(dispIn, compCfg.thrNow()) else comp.staticDb(dispIn) }
        Procs.compThr = if (compAdapt) compCfg.thrNow() else comp.thrNow
        Procs.bassIn = bass.inDb
        Procs.bassLimIn = bass.limInDb
        for (b in 0..2) Procs.compBand[b] = comp.bandRed[b]
        Procs.limHits = lim.hits
        Procs.guardDb = lim.guardDb
        // компрессор и лимитер каждого канала — для приборов в окне канала (максимум за блок; на звук не влияет)
        for (k in 0..3) { Procs.chRed[k] = dyn[k].redB; dyn[k].redB = 0.0; Procs.chLim[k] = dyn[k].lCutB; dyn[k].lCutB = 0.0 }
        // «лимитер срезал» — недавний максимум (спадает ~6 дБ/с): раньше это был максимум с запуска обработки — один удар, и число стояло навсегда
        if (!analysis) {
            val dec = n / fs * 6.0
            Procs.limCut = max(lim.maxCut, Procs.limCut - dec)
            lim.maxCut = 0.0
            Procs.bassLimCut = max(blim.maxCut, Procs.bassLimCut - dec)
            blim.maxCut = 0.0
            Procs.limNow = if (useLim) -20 * log10(lim.lastG.coerceIn(1e-6, 1.0)) else 0.0
            Procs.limIn = if (useLim) lim.inDb else -120.0
            Procs.bLimNow = if (useLim && blimOn) -20 * log10(blim.gain.coerceIn(1e-6, 1.0)) else 0.0
        }
    }

    /** Запас под динамику: ручной или авто (≈60 % подъёма низа, до 9 дБ) — удары баса проходят под потолком лимитера, а не сжимаются им. */
    private var hdKeep = 0.0
    private var bxR = 1.0   // доля энергии, что осталась после бустера (для авто-громкости)
    private fun bxProc(b: FloatArray, n: Int) {
        if (bxMix <= 0.0) { for (f in bxL) f.reset(); for (f in bxH) f.reset(); bxG = bxT }   // включился: фильтры с нуля, усиление сразу
        val mT = if (bxDb > 0.0) 1.0 else 0.0; val mStep = 1.0 / (fs * 0.02)
        var eI = 0.0; var eO = 0.0
        var j = 0
        while (j < n * 2) {
            bxG += (bxT - bxG) * 0.0005
            bxMix = if (mT > bxMix) minOf(1.0, bxMix + mStep) else if (mT < bxMix) maxOf(0.0, bxMix - mStep) else bxMix
            for (c in 0..1) { val x = b[j + c].toDouble()
                val lo = bxL[2 * c + 1].process(bxL[2 * c].process(x)); val hi = bxH[2 * c + 1].process(bxH[2 * c].process(x))
                val y = lo + bxG * hi
                val z = x + (y - x) * bxMix; eI += x * x; eO += z * z
                b[j + c] = z.toFloat() }
            j += 2
        }
        if (eI > 1e-12 && eO.isFinite()) bxR = (eO / eI).coerceIn(1e-6, 1.0)
        if (!bxG.isFinite() || bxMix.isNaN()) { bxG = bxT; bxMix = 0.0; for (f in bxL) f.reset(); for (f in bxH) f.reset() }
    }
    private fun headUpd(v: Double, p: Params) {
        hdKeep = Procs.keepDb
        // постоянный — не зависит от громкости (иначе тихие деления проваливались); если громкость делает чип ПОСЛЕ нас
        // (петля «возврат» не нужен, hdKeep = 0) — ещё немного (40 %) под рост Loudness на тихой, чтобы лимитер его не съедал
        val volPart = if (hdAuto && hdKeep <= 0.0 && ldOn && p.smartLoud && !p.ldChipNow()) 0.4 * max(0.0, p.loudBassDb(v) - p.ldBase.coerceIn(0.0, 8.0)) else 0.0
        val hd = (if (hdAuto) p.headStaticDb() else hdFix) + volPart
        // ручной «Запас под динамику» остаётся запасом и на выходе (как обещает его подпись: «звук станет тише — добери ручкой громкости,
        // удары не срезаются лимитером»); с 1.0.56 он возвращался вместе с авто-запасом и ничего не давал. Авто-запас под подъёмы — возвращается
        hdKeepDb = if (p.headMan) minOf(hd, hdFix) else 0.0
        // без лимитера ловить пики нечем: «по песне» можно убавить и больше запаса пресета (до 6 дБ) — иначе на громких записях мягкое скругление
        hdNow = hd
        lim.rideMax = if (rideRaw) max(hd, 6.0) else hd
        // запас — на ВХОДЕ: место под все подъёмы (EQ, тембр, «Бас», Loudness)
        hdT = Params.db2lin(-hd).toFloat()
        Procs.headDb = hd
        pre = preBase * hdT
        mkT = 1.0 / (headLin * hdT) * Params.db2lin(-hdKeepDb)
    }
    /** Тонкомпенсация по громкости: каждые ~0,5 дБ громкости пересчитываются полки (шаг маленький — без щелчков). */
    // смена Loudness/бас-буста: старые фильтры доигрывают параллельно, переход перекрёстный за 10 мс — без ступеньки посреди волны
    private val oL = Array(2) { Biquad() }
    private val oL2 = Array(2) { Biquad() }
    private val oH = Array(2) { Biquad() }
    private val oSs = Array(2) { Biquad() }
    private val oBb = Array(2) { Biquad() }
    private var xfN = 0
    private var oLd = false
    private var oBbOn = false
    private var lastLd = false
    private var lastBb = false
    private fun ldSnap() {
        if (!lastLd && !lastBb) {
            oLd = false
            oBbOn = false
            xfN = 480
            return
        }
        for (k in 0..1) {
            oL[k].copyFrom(ldL[k])
            oL2[k].copyFrom(ldL2[k])
            oH[k].copyFrom(ldH[k])
            oSs[k].copyFrom(ldSs[k])
            oBb[k].copyFrom(bbF[k])
        }
        oLd = lastLd
        oBbOn = lastBb
        xfN = 480
    }
    private fun loudness(buf: FloatArray, n: Int) {
        val v = Procs.volDb
        val p = ldP
        if (!ldOn || p == null) {
            if (ldBass != 0.0 || ldTreb != 0.0 || bbDbNow != 0.0) {
                ldSnap()
                ldBass = 0.0
                ldTreb = 0.0
                bbDbNow = 0.0
                ldVol = 99.0
                for (r in rLd) {
                    r.b0 = 1.0
                    r.b1 = 0.0
                    r.b2 = 0.0
                    r.a1 = 0.0
                    r.a2 = 0.0
                }
            }
            lastLd = false
            lastBb = false
            if (xfN > 0) ldMix(buf, n, false, false)
            return
        }
        if (abs(v - ldVol) >= 0.5 || ldVol > 90) {
            ldSnap()
            ldVol = v
            // по ISO 226: на −30 дБ громкости низ слышен на ~8 дБ хуже, верх — на ~2–3 дБ; плюс постоянная добавка
            ldBass = if (p.smartLoud) p.loudBassDb(v) else 0.0
            ldTreb = if (p.smartLoud) p.loudTrebDb(v) else 0.0
            // форма как у кривых равной громкости (ISO 226): не одна «ступенька», а плавный наклон — две полки (90 и 200 Гц): на 40–60 Гц почти весь подъём, на 125 Гц — меньше половины, середина не бубнит,
            // верх — полка 10 кГц; при подъёме низа больше 3 дБ ниже 22 Гц срезается (там только гул и ход диффузора, а запас съедает)
            // так на 50 Гц подъём ≈ ldBass (как в строке «низ +X»)
            for (b in ldL) b.lowShelf(fs, 90.0, ldBass * 0.86)
            for (b in ldL2) b.lowShelf(fs, 200.0, ldBass * 0.36)
            for (b in ldH) b.highShelf(fs, 10000.0, ldTreb)
            for (b in ldSs) if (ldBass > 3.0) b.pass(fs, 22.0, 0.6, true) else {
                b.b0 = 1.0
                b.b1 = 0.0
                b.b2 = 0.0
                b.a1 = 0.0
                b.a2 = 0.0
            }
            rLd[0].coefFrom(ldL[0])
            rLd[2].coefFrom(ldL[1])
            rLd[1].coefFrom(ldH[0])
            rLd[3].coefFrom(ldH[1])
            rLd[4].coefFrom(ldL2[0])
            rLd[5].coefFrom(ldL2[1])
            bbDbNow = p.bbNowDb(v)
            for (b in bbF) b.peaking(fs, p.bbHz.coerceIn(30.0, 160.0), p.bbQ(), bbDbNow)
            headUpd(v, p)
        }
        val ld = ldBass >= 0.05 || ldTreb >= 0.05
        val bb = bbDbNow >= 0.05
        // фильтр включается заново — без звука, оставшегося в нём с прошлого раза
        if (ld && !lastLd) {
            for (k in 0..1) {
                ldL[k].reset()
                ldL2[k].reset()
                ldH[k].reset()
                ldSs[k].reset()
            }
        }
        if (bb && !lastBb) for (k in 0..1) bbF[k].reset()
        lastLd = ld
        lastBb = bb
        if (!ld && !bb && xfN <= 0) return
        ldMix(buf, n, ld, bb)
    }
    private fun ldMix(buf: FloatArray, n: Int, ld: Boolean, bb: Boolean) {
        var i = 0
        while (i < n * 2) {
            val x0 = buf[i].toDouble()
            val x1 = buf[i + 1].toDouble()
            var a = x0
            var b = x1
            if (ld) {
                a = ldSs[0].process(ldH[0].process(ldL2[0].process(ldL[0].process(a))))
                b = ldSs[1].process(ldH[1].process(ldL2[1].process(ldL[1].process(b))))
            }
            if (bb) {
                a = bbF[0].process(a)
                b = bbF[1].process(b)
            }
            if (xfN > 0) {
                var oa = x0
                var ob = x1
                if (oLd) {
                    oa = oSs[0].process(oH[0].process(oL2[0].process(oL[0].process(oa))))
                    ob = oSs[1].process(oH[1].process(oL2[1].process(oL[1].process(ob))))
                }
                if (oBbOn) {
                    oa = oBb[0].process(oa)
                    ob = oBb[1].process(ob)
                }
                val t = 1.0 - xfN / 480.0
                val w = t * t * (3 - 2 * t)
                a = oa + (a - oa) * w
                b = ob + (b - ob) * w
                xfN--
            }
            buf[i] = a.toFloat()
            buf[i + 1] = b.toFloat()
            i += 2
        }
    }
    /** Бас без саба: низ (< 120 Гц) → выпрямление (рождает 2-ю, 4-ю гармоники) → полоса 90–600 Гц → в оба канала. */
    private fun virtualBass(buf: FloatArray, n: Int) {
        var i = 0
        while (i < n * 2) {
            vbS += (vb - vbS) * 0.001
            val m = 0.5 * (buf[i] + buf[i + 1])
            val lo = vbLp[1].process(vbLp[0].process(m))
            val h = vbLp3.process(vbLp2.process(vbHp[1].process(vbHp[0].process(abs(lo)))))
            val add = (h * 2.4 * vbS).toFloat()
            buf[i] += add
            buf[i + 1] += add
            i += 2
        }
    }

    private fun testFill(buf: FloatArray, n: Int) {
        // пачки полосового шума 200 Гц…6 кГц: 0,4 с звук / 0,2 с пауза — шум в машине слышно «откуда», чистый тон — нет
        var i = 0
        if (nLo == 0.0) {
            nLo = exp(-2 * PI * 200 / fs)
            nHi = exp(-2 * PI * 6000 / fs)
        }
        while (i < n * 2) {
            val on = (tT % (fs * 0.6).toInt()) < fs * 0.4
            val w = rnd.nextDouble() * 2 - 1   // nextDouble(a, b) есть только с Android 15 — на старых магнитолах был бы вылет
            nH = nHi * nH + (1 - nHi) * w            // срез верха 6 кГц
            nL = nLo * nL + (1 - nLo) * nH           // низ, который вычтем → срез низа 200 Гц
            val s = if (on) (0.5 * (nH - nL)).toFloat() else 0f
            tT++
            buf[i] = s
            buf[i + 1] = s
            i += 2
        }
    }

    /** 4 настоящих канала: каждый угол получает ОДНУ копию сигнала своей стороны — со своей задержкой, уровнем, фазой, фильтрами. Ничего не смешивается — эха и гребёнки нет. */
    private fun quadProc(buf: FloatArray, q: FloatArray, n: Int, tc: Int) {
        var i = 0
        while (i < n) {
            val l = buf[2 * i]
            val r = buf[2 * i + 1]
            if (tc >= 0) {
                inF[0] = if (tc == 0) l else 0f
                inF[1] = if (tc == 1) r else 0f
                inF[2] = if (tc == 2) l else 0f
                inF[3] = if (tc == 3) r else 0f
            }
            else if (ai) {
                up!!.process(l, r, u4)
                for (k in 0..3) inF[k] = u4[k]
            }
            else {
                inF[0] = l
                inF[1] = r
                inF[2] = l
                inF[3] = r
            }
            for (k in 0..3) {
                var y = if (scene || tc >= 0) {
                    cgs[k] += (cg[k] - cgs[k]) * 0.002
                    chain[k].process(dl[k].push(inF[k]).toDouble()) * cgs[k]
                } else inF[k].toDouble()
                if (dyn[k].active) y = dyn[k].process(y)
                mt.acc(k, y)
                q[4 * i + k] = y.toFloat()
            }
            i++
        }
    }

    private fun sceneProc(buf: FloatArray, n: Int, tc: Int) {
        val bass = bassHz > 0 && tc < 0
        if (bass) {
            if (lowBuf.size < n * 2) lowBuf = FloatArray(n * 2)
            var j = 0
            while (j < n * 2) {
                for (ch in 0..1) {
                    val x = buf[j + ch].toDouble()
                    val lo = xLP[2 * ch + 1].process(xLP[2 * ch].process(x))
                    val hi = xHP[2 * ch + 1].process(xHP[2 * ch].process(x))
                    buf[j + ch] = hi.toFloat()
                    // бас: та же «полярность и уровень» передней пары, её фильтры/EQ, но общая задержка
                    lgs[ch] += (lg[ch] - lgs[ch]) * 0.002
                    lowBuf[j + ch] = (lowChain[ch].process(lowDl[ch].push(lo.toFloat()).toDouble()) * lgs[ch]).toFloat()
                }
                j += 2
            }
        }
        withLow = bass
        sceneCore(buf, n, tc)
        if (tc < 0 && (gcL != 1.0 || gcR != 1.0 || gcsL != 1.0 || gcsR != 1.0)) {
            var j = 0
            while (j < n * 2) {
                gcsL += (gcL - gcsL) * 0.0005
                gcsR += (gcR - gcsR) * 0.0005
                buf[j] = (buf[j] * gcsL).toFloat()
                buf[j + 1] = (buf[j + 1] * gcsR).toFloat()
                j += 2
            }
        }
    }
    private var withLow = false
    // компенсация громкости сцены: уровни Л/П с текущими задержками против тех же настроек без разницы задержек
    @Volatile private var gcL = 1.0; @Volatile private var gcR = 1.0; private var gcsL = 1.0; private var gcsR = 1.0
    var syncComp = false                       // тесты: считать сразу
    private val pendingComp = java.util.concurrent.atomic.AtomicReference<Params?>(null)
    /** Та же сцена, но без разницы задержек — эталон громкости; компенсация не больше ±6 дБ. */
    private fun computeComp(p: Params) {
        val ref = p.copy().also {
            q -> for (c in q.corners) c.ms = 0.0
            q.sceneShift = 0.0
            q.sceneDepth = 0.0
            q.sceneOff.fill(0)
            q.sideRef = "front"
        }
        val a = probe(p)
        val b = probe(ref)
        gcL = sqrt(b[0] / max(1e-12, a[0])).coerceIn(0.5, 2.0)
        gcR = sqrt(b[1] / max(1e-12, a[1])).coerceIn(0.5, 2.0)
    }
    // тесты точной АЧХ выключают авто-усиление
    companion object {
        /** лимитер низа не убавляет бас ниже оригинала */ @JvmStatic @Volatile var floorOn = true
        /** запас пресетов без сжатия — по песне */ @JvmStatic @Volatile var rideOn = true
        @JvmStatic var agAllowed = true
        /** Последнее авто-усиление: новый движок (старт петли, смена выхода) начинает с него, а не с единицы — громкость не «подпрыгивает» в первые полсекунды. */
        @JvmStatic @Volatile var agLast = 1.0
        private val compPool = java.util.concurrent.Executors.newSingleThreadExecutor {
            r -> Thread(r, "cs-levelcomp").apply {
                isDaemon = true
                priority = Thread.MIN_PRIORITY
            }
        }
    }
    /** Измерить мощность Л и П сцены на музыкоподобном сигнале (70 % общего, 30 % раздельного, больше низа). */
    private fun probe(p: Params): DoubleArray {
        val pr = Processor(fs, true)
        pr.configure(p, false)
        val n = 6000
        val buf = FloatArray(n * 2)
        val r = java.util.Random(11)
        var lp = 0.0
        var lp2 = 0.0
        for (k in 0 until n) {
            val w = r.nextGaussian()
            lp = 0.97 * lp + 0.03 * w * 5
            val c = 0.7 * (0.5 * w + lp)
            val u1 = r.nextGaussian()
            lp2 = 0.97 * lp2 + 0.03 * u1 * 5
            buf[2 * k] = (0.05 * (c + 0.3 * (0.5 * u1 + lp2))).toFloat()
            buf[2 * k + 1] = (0.05 * (c - 0.3 * (0.5 * u1 + lp2))).toFloat()
        }
        pr.process(buf, n)
        var l = 0.0
        var rr = 0.0
        for (k in n / 3 until n) {
            l += buf[2 * k].toDouble().pow(2)
            rr += buf[2 * k + 1].toDouble().pow(2)
        }
        return doubleArrayOf(l, rr)
    }

    private val eo = DoubleArray(2)
    private val lo0 = DoubleArray(4)
    private val lo1 = DoubleArray(4)
    private val lc = DoubleArray(4)
    private val leo = DoubleArray(2)
    /** Кодирование 4 углов в 2 провода: f0 — углы с фазой 0°, f1 — те же с 90°. */
    private fun enc(f0: DoubleArray, f1: DoubleArray, tc: Int, o: DoubleArray) {
        if (virt) {
            Virt.enc(f0, tc, vst, o)
            return
        }
        if (byCar) {
            // источники стоят там, где реальные динамики в машине (угол от головы слушателя): кодирование по углу, как UHJ
            var oL = 0.0
            var oR = 0.0
            for (k in 0..3) {
                oL += kaL[k] * f0[k] + kbL[k] * f1[k]
                oR += kaR[k] * f0[k] + kbR[k] * f1[k]
            }
            o[0] = oL
            o[1] = oR
            return
        }
        val fl = f0[0]
        val fr = f0[1]
        val rl = f1[2]
        val rr = f1[3]
        val s = sep
        if (classic) {
            val fsc = 1.0 - 0.25 * s
            val rs = if (tc >= 0) 1.0 else 0.7 * s
            o[0] = fsc * fl - rs * (0.8718 * rl + 0.4899 * rr)
            o[1] = fsc * fr + rs * (0.4899 * rl + 0.8718 * rr)
            return
        }
        val fsc = 1.0 - 0.15 * s
        val rs = if (tc >= 0) 1.0 else 0.9 * s
        // нормализация: громкость сторон не прыгает при смене «развязки» (мощность переда + тыла ≈ 1)
        val nm = if (tc >= 0) 1.0 else 1.0 / sqrt(fsc * fsc + 0.5 * rs * rs)
        o[0] = nm * (fsc * fl - rs * (0.8718 * rl + 0.4899 * rr))
        o[1] = nm * (fsc * fr + rs * (0.4899 * rl + 0.8718 * rr))
    }
    /** Наушники: 4 виртуальных канала (как в матрице: перед — Л/П, тыл — «пространство» или раскладка AI) → модель головы → 2 уха. */
    private val hx = DoubleArray(4)
    private val hpE = DoubleArray(4)
    private fun hpProc(buf: FloatArray, n: Int, tc: Int) {
        val b = bin ?: return
        var i = 0
        while (i < n * 2) {
            val l = buf[i]
            val r = buf[i + 1]
            if (tc < 0) {
                // музыка: частотная схема — каждая частота в одном месте, без гребёнки; потом «комната»
                hr!!.process(l, r, ho)
                b.applyRoom(ho)
                buf[i] = ho[0].toFloat()
                buf[i + 1] = ho[1].toFloat()
                i += 2
                continue
            }
            for (k in 0..3) inF[k] = 0f
            inF[tc] = if (tc % 2 == 0) l else r
            for (k in 0..3) {
                cgs[k] += (cg[k] - cgs[k]) * 0.002
                var y = chain[k].process(inF[k].toDouble()) * cgs[k]
                if (dyn[k].active) y = dyn[k].process(y)
                hx[k] = y
                hpE[k] += y * y
            }
            b.process(hx, ho)
            buf[i] = ho[0].toFloat()
            buf[i + 1] = ho[1].toFloat()
            i += 2
        }
        // уровни виртуальных каналов — для картинки в приложении
        if (tc < 0) hr?.let { h -> for (k in 0..3) Procs.hpLev[k] = h.lev[k] }
        else for (k in 0..3) {
            Procs.hpLev[k] = 10 * log10(max(1e-12, hpE[k] / n))
            hpE[k] = 0.0
        }
    }
    /** Выход матрицы в провода Л/П; в режиме «как DSP» — с задержкой провода, бас вне сцены (своя общая задержка) — через тот же кодер. */
    private fun put(buf: FloatArray, i: Int, l: Double, r: Double) {
        if (!wire) {
            buf[i] = l.toFloat()
            buf[i + 1] = r.toFloat()
            return
        }
        var a = wDl[0].push(l.toFloat()).toDouble()
        var b = wDl[1].push(r.toFloat()).toDouble()
        if (withLow) {
            val bl = lowBuf[i].toDouble()
            val br = lowBuf[i + 1].toDouble()
            lc[0] = bl
            lc[1] = br
            // тыл баса — как у верхов этого режима (уровень/фаза тыла), но без задержки: на стыке полос всё сходится
            val rL = if (abs(lgs[0]) > 1e-6) bl / lgs[0] else 0.0
            val rR = if (abs(lgs[1]) > 1e-6) br / lgs[1] else 0.0
            // классика: бас в тыл НЕ кодируем — иначе он уходит в провода в противофазе (−87°) и в машине без декодера гаснет
            if (classic) {
                lc[2] = 0.0
                lc[3] = 0.0
            } else {
                val sd = 0.5 * (rL - rR)
                lc[2] = sd * cgs[2]
                lc[3] = -sd * cgs[3]
            }
            for (k in 0..3) {
                hLow[k].process(lc[k], ha2)
                lo0[k] = ha2[0]
                lo1[k] = ha2[1]
            }
            enc(lo0, lo1, -1, leo)
            a += leo[0]
            b += leo[1]
        }
        if (!virt) {
            if (dyn[0].active) a = dyn[0].process(a)
            if (dyn[1].active) b = dyn[1].process(b)
        }
        buf[i] = a.toFloat()
        buf[i + 1] = b.toFloat()
    }
    private fun sceneCore(buf: FloatArray, n: Int, tc: Int) {
        var i = 0
        while (i < n * 2) {
            val l = buf[i]
            val r = buf[i + 1]
            // источники углов: перед/зад получают тот же Л/П, но со своей задержкой, уровнем и фазой
            if (tc >= 0) {
                inF[0] = if (tc == 0) l else 0f
                inF[1] = if (tc == 1) r else 0f
                inF[2] = if (tc == 2) l else 0f
                inF[3] = if (tc == 3) r else 0f
            }
            else if (m4 && ai) {
                up!!.process(l, r, u4)
                inF[0] = u4[0]
                inF[1] = u4[1]
                inF[2] = u4[2]
                inF[3] = u4[3]
            }
            // классическая матрица (как было): тыл — полный сигнал своей стороны
            else if (m4 && (classic || virt)) {
                inF[0] = l
                inF[1] = r
                inF[2] = l
                inF[3] = r
            }
            else if (m4) {
                // мягкая матрица: в тыл идёт только «пространство» (разность Л−П). Голос и всё, что по центру, в тыл не попадают —
                // значит, не складываются сами с собой с другой задержкой: нет гребёнки, голос не глухой
                val sd = 0.5f * (l - r)
                inF[0] = l
                inF[1] = r
                inF[2] = sd
                inF[3] = -sd
        } else {
            inF[0] = l
            inF[1] = r
            inF[2] = 0f
            inF[3] = 0f
        }
            // тыл в режиме «Как DSP» не считается вовсе (его каналов нет) — экономия и никакой подмешанной копии
            val nk = if (m4 || tc >= 0) 3 else 1
            for (k in 0..nk) {
                cgs[k] += (cg[k] - cgs[k]) * 0.002
                c[k] = chain[k].process(dl[k].push(inF[k]).toDouble()) * cgs[k]
            }
            // бас вне сцены возвращается в свой передний канал ДО динамики канала: лимитер/компрессор канала видят весь его сигнал
            if (withLow && !(m4 && wire)) {
                c[0] += lowBuf[i]
                c[1] += lowBuf[i + 1]
            }
            // в матрице «как DSP» динамика переда работает на проводе (там весь его сигнал, включая бас) — см. put()
            // «4 динамика в 2 проводах»: у каждой из 4 копий своя динамика (как у 4 отдельных каналов), на провод ничего общего не вешается
            for (k in 0..nk) if (dyn[k].active && !(m4 && wire && k < 2 && !virt)) c[k] = dyn[k].process(c[k])
            for (k in 0..nk) mt.acc(k, c[k])
            if (!m4) {
                buf[i] = c[0].toFloat()
                buf[i + 1] = c[1].toFloat()
            }
            else {
                // фаза 0° для переда, 90° для тыла; тыл — противофазная составляющая, как в матрицах Pro Logic/3D
                for (k in 0..3) {
                    hil[k].process(c[k], ha)
                    h0[k] = ha[0]
                    h1[k] = ha[1]
                }
                enc(h0, h1, tc, eo)
                put(buf, i, eo[0], eo[1])
            }
            i += 2
        }
    }
}
