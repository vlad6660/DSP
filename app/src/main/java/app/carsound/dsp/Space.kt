package app.carsound

import org.json.JSONObject
import kotlin.math.*

/**
 * «Пространство»: реверберация и дилей. Настройки (сохраняются; у машины и наушников — свои, как весь звук).
 * Исходный (сухой) звук не трогается — добавляется только отражённый («мокрый»), его уровень — «Микс» в дБ.
 */
class Space {
    // ---- реверберация ----
    var revOn = false
    var mix = -18.0          // уровень отражений относительно звука, дБ (−40 … 0)
    var decay = 1.6          // время затухания RT60, с (0,2 … 12)
    var size = 0.5           // размер помещения 0…1 (длины линий, разнос отражений)
    var pre = 20.0           // предзадержка, мс (0 … 250)
    var er = 0.5             // ранние отражения 0…1
    var bright = 0.5         // яркость хвоста 0…1 (0 — тёмный, верха гаснут быстро)
    var diff = 0.7           // плотность (диффузия) 0…1
    var width = 1.0          // ширина отражений 0…1,5
    var lowCut = 150.0       // срез низа у отражений, Гц (бас без «гула»)
    var highCut = 9000.0     // срез верха у отражений, Гц
    var revPre = ""          // выбранный пресет («» — свой)
    var room = ""            // импульс комнаты (свёртка): ключ из библиотеки комнат; «» — алгоритм
    var duck = 0.3           // «не мешать голосу»: отражения тише, пока звук громкий, 0…1
    // ---- дилей ----
    var dlOn = false
    var dlMs = 350.0         // время, мс (10 … 2000)
    var dlRatio = 0.75       // правый канал = время × это (стерео)
    var dlMode = "stereo"    // mono | stereo | ping | haas
    var fb = 0.35            // повторы (обратная связь) 0 … 0,9
    var dlMix = -14.0        // уровень повторов, дБ
    var dlLow = 200.0; var dlHigh = 6000.0
    var dlPre = ""

    fun active() = revOn || dlOn
    fun toJson(): JSONObject = JSONObject().put("rOn", revOn).put("mix", mix).put("dec", decay).put("size", size).put("pre", pre).put("er", er).put("br", bright).put("dif", diff)
        .put("w", width).put("lc", lowCut).put("hc", highCut).put("rp", revPre).put("room", room).put("duck", duck)
        .put("dOn", dlOn).put("dms", dlMs).put("dr", dlRatio).put("dm", dlMode).put("fb", fb).put("dmix", dlMix).put("dl", dlLow).put("dh", dlHigh).put("dp", dlPre)
    fun fromJson(o: JSONObject) {
        revOn = o.optBoolean("rOn", false); mix = o.optDouble("mix", -18.0).c(-40.0, 0.0); decay = o.optDouble("dec", 1.6).c(0.2, 12.0); size = o.optDouble("size", 0.5).c(0.0, 1.0)
        pre = o.optDouble("pre", 20.0).c(0.0, 250.0); er = o.optDouble("er", 0.5).c(0.0, 1.0); bright = o.optDouble("br", 0.5).c(0.0, 1.0); diff = o.optDouble("dif", 0.7).c(0.0, 1.0)
        width = o.optDouble("w", 1.0).c(0.0, 1.5); lowCut = o.optDouble("lc", 150.0).c(20.0, 1000.0); highCut = o.optDouble("hc", 9000.0).c(1000.0, 20000.0)
        revPre = o.optString("rp", ""); room = o.optString("room", ""); duck = o.optDouble("duck", 0.3).c(0.0, 1.0)
        dlOn = o.optBoolean("dOn", false); dlMs = o.optDouble("dms", 350.0).c(10.0, 2000.0); dlRatio = o.optDouble("dr", 0.75).c(0.25, 2.0)
        dlMode = o.optString("dm", "stereo").takeIf { it in setOf("mono", "stereo", "ping", "haas") } ?: "stereo"
        fb = o.optDouble("fb", 0.35).c(0.0, 0.9); dlMix = o.optDouble("dmix", -14.0).c(-40.0, 0.0); dlLow = o.optDouble("dl", 200.0).c(20.0, 2000.0); dlHigh = o.optDouble("dh", 6000.0).c(1000.0, 20000.0)
        dlPre = o.optString("dp", "")
    }
    fun copyTo(o: Space) = o.fromJson(toJson())
    private fun Double.c(a: Double, b: Double) = if (isNaN()) a else coerceIn(a, b)

    fun applyRev(p: RevPreset) { revOn = true; mix = p.mix; decay = p.decay; size = p.size; pre = p.pre; er = p.er; bright = p.bright; diff = p.diff; width = p.width; lowCut = p.lowCut; highCut = p.highCut; revPre = p.id; room = "" }
    fun applyDl(p: DlPreset) { dlOn = true; dlMs = p.ms; dlRatio = p.ratio; dlMode = p.mode; fb = p.fb; dlMix = p.mix; dlLow = p.low; dlHigh = p.high; dlPre = p.id }
    fun revMatch(): String = RevPresets.list.firstOrNull { q -> revOn && room.isEmpty() && abs(mix - q.mix) < 0.05 && abs(decay - q.decay) < 0.01 && abs(size - q.size) < 0.01 && abs(pre - q.pre) < 0.5 && abs(er - q.er) < 0.01 && abs(bright - q.bright) < 0.01 && abs(lowCut - q.lowCut) < 1 && abs(highCut - q.highCut) < 1 }?.id ?: ""
    fun dlMatch(): String = DlPresets.list.firstOrNull { q -> dlOn && abs(dlMs - q.ms) < 0.5 && abs(fb - q.fb) < 0.01 && dlMode == q.mode && abs(dlMix - q.mix) < 0.05 && abs(dlRatio - q.ratio) < 0.01 }?.id ?: ""
}

class RevPreset(val id: String, val name: String, val about: String, val mix: Double, val decay: Double, val size: Double, val pre: Double, val er: Double, val bright: Double,
                val diff: Double = 0.7, val width: Double = 1.0, val lowCut: Double = 150.0, val highCut: Double = 9000.0)
object RevPresets {
    val list = listOf(
        RevPreset("room", "Комната", "Небольшая жилая комната: коротко и близко", -20.0, 0.6, 0.3, 6.0, 0.7, 0.45, lowCut = 200.0, highCut = 8000.0),
        RevPreset("studio", "Студия", "Живая студия: воздух вокруг без «хвоста»", -21.0, 0.9, 0.42, 12.0, 0.55, 0.55),
        RevPreset("club", "Клуб", "Клуб с низким потолком: плотно и тепло", -18.0, 1.3, 0.55, 16.0, 0.5, 0.4, lowCut = 180.0, highCut = 7000.0),
        RevPreset("hall", "Зал", "Концертный зал средней величины", -17.0, 2.2, 0.8, 26.0, 0.35, 0.5),
        RevPreset("bighall", "Большой зал", "Филармония: широкий и долгий хвост", -16.0, 2.9, 0.95, 34.0, 0.3, 0.5, width = 1.2),
        RevPreset("church", "Собор", "Каменный собор: очень долгий, тёмный", -15.0, 5.5, 1.0, 45.0, 0.2, 0.32, width = 1.2, highCut = 7000.0),
        RevPreset("plate", "Пластина", "Студийная «пластина»: яркий, гладкий, без отражений стен", -18.0, 1.8, 0.6, 0.0, 0.0, 0.8, diff = 0.9, lowCut = 250.0, highCut = 12000.0),
        RevPreset("arena", "Стадион", "Огромное пространство с поздним эхом", -17.0, 3.6, 1.0, 70.0, 0.25, 0.45, width = 1.3),
        RevPreset("cabin", "Салон шире", "Машина: салон «раздвигается», бас не трогается", -22.0, 0.45, 0.25, 3.0, 0.8, 0.5, lowCut = 280.0, highCut = 9000.0),
        RevPreset("vocal", "Вокал", "Мягкий хвост под голос, не мажет слова", -20.0, 1.4, 0.5, 40.0, 0.25, 0.6, lowCut = 300.0, highCut = 10000.0)
    )
}
class DlPreset(val id: String, val name: String, val about: String, val ms: Double, val ratio: Double, val mode: String, val fb: Double, val mix: Double, val low: Double = 200.0, val high: Double = 6000.0)
object DlPresets {
    val list = listOf(
        DlPreset("slap", "Слэпбэк", "Одно короткое отражение — как рок-н-ролл 50-х", 110.0, 1.0, "mono", 0.1, -16.0),
        DlPreset("echo", "Эхо", "Классическое эхо, повторы расходятся в стороны", 350.0, 0.75, "stereo", 0.35, -15.0),
        DlPreset("ping", "Пинг-понг", "Повторы прыгают слева направо", 300.0, 1.0, "ping", 0.4, -15.0),
        DlPreset("dub", "Даб", "Длинные тёмные повторы", 450.0, 1.0, "ping", 0.6, -14.0, 150.0, 2500.0),
        DlPreset("voc", "Под голос", "Мягкие повторы, слова остаются чистыми", 250.0, 0.8, "stereo", 0.25, -19.0, 300.0, 5000.0),
        DlPreset("haas", "Шире (Хаас)", "Без слышимых повторов: звук шире на 10–20 мс разницы", 14.0, 1.0, "haas", 0.0, -9.0, 150.0, 12000.0)
    )
}

/** Обработка «Пространства» (один экземпляр на поток звука). process — стерео на месте: сухой + мокрый. */
class SpaceProc(private val fs: Double) {
    private val N = 8
    // длины линий FDN (взаимно простые), для 48 кГц при size = 0,5
    private val baseLen = intArrayOf(1687, 1601, 2053, 1931, 2251, 1777, 2399, 2111)
    private val maxLen = (2600 * 1.7 * fs / 48000).toInt() + 64
    private val line = Array(N) { FloatArray(maxLen) }; private val pos = IntArray(N); private val len = IntArray(N)
    private val gFb = DoubleArray(N); private val lpZ = DoubleArray(N); private var lpA = 0.5
    private val preBuf = Array(2) { FloatArray((fs * 0.32).toInt() + 8) }; private var preW = 0; private var preN = 0
    private val erT = IntArray(12); private val erG = DoubleArray(12); private val erSide = IntArray(12)
    // диффузия входа: 4 всепропускающих на канал
    private val apLen = intArrayOf(149, 113, 383, 281); private val ap = Array(2) { Array(4) { FloatArray(400 + 8) } }; private val apP = Array(2) { IntArray(4) }; private var apG = 0.6
    private val wetHp = Array(2) { Biquad() }; private val wetLp = Array(2) { Biquad() }
    private var mixT = 0.0; private var mixS = 0.0; private var erT0 = 0.0; private var widthT = 1.0
    // вход в эффект открывается/закрывается плавно (~20 мс): включение без «ступеньки», выключение — хвост доигрывает сам
    private var rSend = 0.0; private var rSendT = 0.0; private var dSend = 0.0; private var dSendT = 0.0; private val sendK = 1.0 / (0.02 * fs)
    private var rTail = 0; private var dTail = 0; private var norm = 1.0; private var rTailMax = 0; private var dTailMax = 0
    private var revOn = false; private var lfo = 0.0; private val lfoK = 2 * PI * 0.37 / fs
    private var duck = 0.0; private var env = 0.0; private val envA = exp(-1.0 / (0.005 * fs)); private val envR = exp(-1.0 / (0.25 * fs))
    // дилей
    private val dMax = (fs * 2.05).toInt(); private val dl = Array(2) { FloatArray(dMax) }; private var dW = 0
    private var dT = doubleArrayOf(0.0, 0.0); private var dCur = doubleArrayOf(0.0, 0.0); private var dOld = doubleArrayOf(0.0, 0.0); private var dXf = 1.0
    private var fbT = 0.0; private var dMixT = 0.0; private var dMixS = 0.0; private var dMode = "stereo"; private var dOn = false
    private val dHp = Array(2) { Biquad() }; private val dLp = Array(2) { Biquad() }
    // свёртка (комната-импульс) — подключается снаружи
    @Volatile var conv: Convolver? = null
    var calib = false   // тест: без нормировки громкости хвоста
    private var convBuf = FloatArray(0)
    val active get() = revOn || dOn || rTail > 0 || dTail > 0

    fun set(s: Space) {
        val k = 0.4 + 1.2 * s.size
        for (i in 0 until N) { len[i] = (baseLen[i] * k * fs / 48000).toInt().coerceIn(64, maxLen - 8)
            gFb[i] = 10.0.pow(-3.0 * len[i] / (fs * s.decay * 1.12)) }   // 1,12 — поправка на затухание верхов в петле (замер RT60)
        // громкость хвоста растёт с длиной затухания — нормируем, чтобы «Микс» значил одно и то же при любом времени
        norm = if (calib) 1.0 else Params.db2lin(-rawDb(s.size, s.decay))
        // яркость: чем темнее, тем сильнее ФНЧ в петле (верха гаснут раньше)
        val fc = 2000.0 + 14000.0 * s.bright * s.bright; lpA = exp(-2 * PI * fc / fs)
        preN = (s.pre * 1e-3 * fs).toInt().coerceIn(0, preBuf[0].size - 2)
        // ранние отражения: 12 отводов 4…(10 + 70·size) мс, затухание и разнос по сторонам
        val r = java.util.Random(11)
        for (j in 0 until 12) { val t = (4.0 + (10.0 + 70.0 * s.size) * (j + r.nextDouble()) / 12.0) * 1e-3; erT[j] = (t * fs).toInt().coerceAtMost(preBuf[0].size - 2); erG[j] = 0.55 * exp(-j / 4.5) * (if (j % 3 == 2) -1.0 else 1.0); erSide[j] = j % 2 }
        erT0 = s.er; apG = 0.45 + 0.3 * s.diff; widthT = s.width
        for (c in 0..1) { wetHp[c].pass(fs, s.lowCut, 0.7071, true); wetLp[c].pass(fs, s.highCut.coerceAtMost(fs * 0.45), 0.7071, false) }
        val was = revOn; revOn = s.revOn; mixT = Params.db2lin(s.mix); rSendT = if (s.revOn) 1.0 else 0.0
        if (revOn && !was && rTail == 0) { clearRev(); mixS = mixT }
        rTailMax = (fs * (s.decay * 1.5 + 0.4)).toInt(); if (revOn) rTail = rTailMax
        duck = s.duck
        // дилей
        dMode = s.dlMode
        val tl = s.dlMs * 1e-3 * fs; val tr = when (s.dlMode) { "stereo" -> tl * s.dlRatio; "haas" -> tl; else -> tl }
        val nt = doubleArrayOf(if (s.dlMode == "haas") 0.0 else tl, tr).map { it.coerceIn(1.0, dMax - 4.0) }.toDoubleArray()
        if (abs(nt[0] - dT[0]) > 0.5 || abs(nt[1] - dT[1]) > 0.5) { if (dCur[0] == 0.0 && dCur[1] == 0.0) { dCur = nt.copyOf(); dOld = nt.copyOf(); dXf = 1.0 } else { dOld = dCur.copyOf(); dCur = nt.copyOf(); dXf = 0.0 } }
        dT = nt; fbT = if (s.dlMode == "haas") 0.0 else s.fb
        for (c in 0..1) { dHp[c].pass(fs, s.dlLow, 0.7071, true); dLp[c].pass(fs, s.dlHigh.coerceAtMost(fs * 0.45), 0.7071, false) }
        val dWas = dOn; dOn = s.dlOn; dMixT = Params.db2lin(s.dlMix); dSendT = if (s.dlOn) 1.0 else 0.0
        if (dOn && !dWas && dTail == 0) { for (b in dl) b.fill(0f); for (b in dHp) b.reset(); for (b in dLp) b.reset(); dMixS = dMixT }
        dTailMax = (fs * (s.dlMs * 1e-3 * (1 + 8 * s.fb) + 0.3)).toInt(); if (dOn) dTail = dTailMax
    }
    /** Защита петли дилея: до −1 дБ — без изменений, выше — мягко (повторы не разгоняются). */
    private fun sat(x: Double): Double { val a = abs(x); return if (a < 0.89) x else sign(x) * (0.89 + 0.11 * tanh((a - 0.89) / 0.11)) }
    private fun rd(c: Int, t: Double): Double { var p = dW - t; while (p < 0) p += dMax; val ip = p.toInt(); val fr = p - ip; return dl[c][ip % dMax] * (1 - fr) + dl[c][(ip + 1) % dMax] * fr }
    // громкость хвоста без нормировки (замер шумом, дБ к звуку): размер 0,3 / 0,6 / 1,0 × время 0,3 … 6 с
    private val calSz = doubleArrayOf(0.3, 0.6, 1.0); private val calDc = doubleArrayOf(0.3, 0.5, 1.0, 1.5, 3.0, 6.0)
    private val calDb = arrayOf(doubleArrayOf(-12.61, -9.76, -6.99, -5.70, -3.81, -2.22), doubleArrayOf(-15.54, -11.81, -8.37, -6.86, -4.75, -3.06), doubleArrayOf(-19.11, -14.23, -9.94, -8.15, -5.76, -3.91))
    private fun rawDb(sz: Double, dc: Double): Double {
        fun row(r: DoubleArray): Double { val x = ln(dc.coerceIn(0.2, 12.0)); val xs = calDc.map { ln(it) }
            if (x <= xs[0]) return r[0] + (r[1] - r[0]) / (xs[1] - xs[0]) * (x - xs[0])
            if (x >= xs.last()) return r.last() + (r[5] - r[4]) / (xs[5] - xs[4]) * (x - xs.last())
            val i = xs.indexOfLast { it <= x }; val t = (x - xs[i]) / (xs[i + 1] - xs[i]); return r[i] + (r[i + 1] - r[i]) * t }
        val z = sz.coerceIn(0.0, 1.0)
        return if (z <= 0.6) { val t = ((z - 0.3) / 0.3); row(calDb[0]) + (row(calDb[1]) - row(calDb[0])) * t } else { val t = (z - 0.6) / 0.4; row(calDb[1]) + (row(calDb[2]) - row(calDb[1])) * t }
    }
    private fun clearRev() { for (l in line) l.fill(0f); lpZ.fill(0.0); for (b in preBuf) b.fill(0f); for (a in ap) for (b in a) b.fill(0f); for (b in wetHp) b.reset(); for (b in wetLp) b.reset() }

    private fun allpass(c: Int, k: Int, x: Double): Double { val b = ap[c][k]; val L = apLen[k]; val p = apP[c][k]; val d = b[p].toDouble(); val v = x + apG * d; b[p] = v.toFloat(); apP[c][k] = (p + 1) % L; return d - apG * v }
    private fun preTap(c: Int, back: Int): Float { val b = preBuf[c]; var i = preW - back; if (i < 0) i += b.size; return b[i] }

    private val fo = DoubleArray(N); private val fi = DoubleArray(N)
    /** buf — стерео (чередование Л/П), n — кадров. */
    fun process(buf: FloatArray, n: Int) {
        val convNow = conv
        if (convNow != null && convBuf.size < n * 2) convBuf = FloatArray(n * 2)
        if (convNow != null && (revOn || mixS > 1e-6)) { System.arraycopy(buf, 0, convBuf, 0, n * 2); convNow.process(convBuf, n) }
        var i = 0
        while (i < n * 2) {
            val l = buf[i].toDouble(); val r = buf[i + 1].toDouble()
            mixS += (mixT - mixS) * 0.0015; dMixS += (dMixT - dMixS) * 0.0015
            rSend += (rSendT - rSend).coerceIn(-sendK, sendK); dSend += (dSendT - dSend).coerceIn(-sendK, sendK)
            val rl = l * rSend; val rr = r * rSend
            // огибающая сухого звука — для «не мешать голосу»
            val a = max(abs(l), abs(r)); env = if (a > env) envA * env + (1 - envA) * a else envR * env + (1 - envR) * a
            val dk = if (duck > 0.01) 1.0 / (1.0 + duck * 4.0 * min(1.0, env * 4.0)) else 1.0
            var wl = 0.0; var wr = 0.0
            if (rTail > 0) {
                if (convNow != null) { wl = convBuf[i].toDouble(); wr = convBuf[i + 1].toDouble() }
                else {
                    // предзадержка
                    preBuf[0][preW] = rl.toFloat(); preBuf[1][preW] = rr.toFloat()
                    val pl = preTap(0, preN).toDouble(); val pr = preTap(1, preN).toDouble()
                    // ранние отражения (от входа предзадержки — им предзадержка своя, короткая)
                    var el = 0.0; var eR = 0.0
                    if (erT0 > 0.01) for (j in 0 until 12) { val v = (preTap(erSide[j], erT[j] + preN / 3) * erG[j]); if (erSide[j] == 0) el += v else eR += v }
                    // диффузия
                    var xl = pl; var xr = pr; for (k in 0..3) { xl = allpass(0, k, xl); xr = allpass(1, k, xr) }
                    // FDN: чтение, затухание по частоте, Хаусхолдер, запись
                    lfo += lfoK; if (lfo > 2 * PI) lfo -= 2 * PI
                    var sum = 0.0
                    for (k in 0 until N) {
                        val L = len[k]; var rd: Double
                        if (k < 2) { val m = (if (k == 0) sin(lfo) else cos(lfo)) * 6.0; val fpos = pos[k] - L + m; var ip = floor(fpos).toInt(); val fr = fpos - ip; while (ip < 0) ip += maxLen; val i2 = (ip + 1) % maxLen
                            rd = line[k][ip % maxLen] * (1 - fr) + line[k][i2] * fr }
                        else { var ip = pos[k] - L; if (ip < 0) ip += maxLen; rd = line[k][ip].toDouble() }
                        lpZ[k] = (1 - lpA) * rd + lpA * lpZ[k]; fo[k] = lpZ[k] * gFb[k]; sum += fo[k] }
                    val hh = sum * 2.0 / N
                    for (k in 0 until N) { fi[k] = fo[k] - hh + (if (k % 2 == 0) xl else xr) * 0.35; line[k][pos[k]] = (fi[k] + 1e-20).toFloat(); pos[k] = (pos[k] + 1) % maxLen }
                    wl = (fo[0] - fo[2] + fo[4] - fo[6] + fo[1] * 0.5) * norm + el * erT0
                    wr = (fo[1] - fo[3] + fo[5] - fo[7] + fo[0] * 0.5) * norm + eR * erT0
                    preW = (preW + 1) % preBuf[0].size
                }
                // фильтры и ширина отражений
                wl = wetLp[0].process(wetHp[0].process(wl)); wr = wetLp[1].process(wetHp[1].process(wr))
                val m = 0.5 * (wl + wr); val s = 0.5 * (wl - wr) * widthT; wl = (m + s) * mixS * dk; wr = (m - s) * mixS * dk
                if (revOn) rTail = rTailMax else rTail--
            }
            // дилей
            var ol = 0.0; var orr = 0.0
            if (dTail > 0) { if (dOn) dTail = dTailMax else dTail--
                if (dXf < 1.0) dXf = min(1.0, dXf + 1.0 / (0.03 * fs))
                val yl = rd(0, dCur[0]) * dXf + (if (dXf < 1.0) rd(0, dOld[0]) * (1 - dXf) else 0.0)
                val yr = rd(1, dCur[1]) * dXf + (if (dXf < 1.0) rd(1, dOld[1]) * (1 - dXf) else 0.0)
                val fl = dLp[0].process(dHp[0].process(yl)) * fbT; val fr2 = dLp[1].process(dHp[1].process(yr)) * fbT
                val inL: Double; val inR: Double
                val sl = l * dSend; val sr = r * dSend
                when (dMode) { "mono" -> { val m = 0.5 * (sl + sr); inL = m + fl; inR = m + fr2 }
                    "ping" -> { val m = 0.5 * (sl + sr); inL = m + fr2; inR = fl }
                    "haas" -> { inL = 0.0; inR = sr }
                    else -> { inL = sl + fl; inR = sr + fr2 } }
                dl[0][dW] = sat(inL).toFloat(); dl[1][dW] = sat(inR).toFloat(); dW = (dW + 1) % dMax
                ol = yl * dMixS * dk; orr = yr * dMixS * dk
                if (dMode == "haas") { ol = 0.0; orr = yr * dMixS }
            }
            buf[i] = (l + wl + ol).toFloat(); buf[i + 1] = (r + wr + orr).toFloat(); i += 2
        }
        // хвост доиграл после выключения — линии чистые к следующему включению
        if (!revOn && rTail <= 0 && rSend != 0.0) { rSend = 0.0; rTail = 0; clearRev() }
        if (!dOn && dTail <= 0 && dSend != 0.0) { dSend = 0.0; dTail = 0; for (b in dl) b.fill(0f) }
    }
}

/** Спектры импульса (неизменяемые, считаются один раз в фоне): их делят все обработки, которым нужен этот импульс. */
class ConvKernel(irIn: Array<FloatArray>, val B: Int = 1024) {
    val F = 2 * B
    val ch = irIn.size     // 1, 2 или 4
    val P: Int = max(1, (irIn[0].size + B - 1) / B)
    val H = Array(ch) { Array(P) { DoubleArray(2 * F) } }    // спектры частей IR (re, im чередуются)
    init {
        for (c in 0 until ch) for (p in 0 until P) { val h = H[c][p]; for (k in 0 until B) { val idx = p * B + k; if (idx < irIn[c].size) h[2 * k] = irIn[c][idx].toDouble() }; Convolver.fft(h, false) }
    }
}

/** Свёртка с импульсом комнаты (равномерные блоки, БПФ). IR — моно или стерео (Л→Л, П→П) или «истинное стерео» (4 канала: ЛЛ ЛП ПЛ ПП).
 *  Состояние (история входа, очередь выхода) — своё у каждой обработки; спектры импульса — общие (ConvKernel).
 *  Раньше одна свёртка на всех: встроенный плеер и петля писали в неё одновременно — треск и выход за край массива. */
class Convolver(val kernel: ConvKernel) {
    constructor(irIn: Array<FloatArray>, B: Int = 1024) : this(ConvKernel(irIn, B))
    private val B = kernel.B
    private val F = kernel.F
    private val ch = kernel.ch
    private val P: Int = kernel.P
    private val H = kernel.H
    private val X = Array(2) { Array(P) { DoubleArray(2 * F) } }     // история спектров входа
    private var xi = 0
    private val inB = Array(2) { DoubleArray(F) }; private val outB = Array(2) { DoubleArray(B) }
    private var fill = 0; private val outQ = Array(2) { DoubleArray(B) }
    private val tmp = DoubleArray(2 * F); private val acc = Array(2) { DoubleArray(2 * F) }
    // какие вход и импульс дают выход Л/П: моно — один IR на оба; стерео — Л→Л, П→П; истинное стерео — ЛЛ+ПЛ, ЛП+ПП
    private val nPair = if (ch == 4) 2 else 1
    private val srcOf = Array(2) { o -> IntArray(nPair) { k -> if (ch == 4) k else o } }
    private val irOf = Array(2) { o -> IntArray(nPair) { k -> when (ch) { 1 -> 0; 2 -> o; else -> if (k == 0) (if (o == 0) 0 else 1) else (if (o == 0) 2 else 3) } } }
    val latency get() = B
    fun process(buf: FloatArray, n: Int) {
        var i = 0
        while (i < n) {
            for (c in 0..1) { inB[c][B + fill] = buf[2 * i + c].toDouble() }
            buf[2 * i] = outQ[0][fill].toFloat(); buf[2 * i + 1] = outQ[1][fill].toFloat()
            fill++; i++
            if (fill == B) { block(); fill = 0 }
        }
    }
    private fun block() {
        xi = (xi + 1) % P
        for (c in 0..1) { val x = X[c][xi]; java.util.Arrays.fill(x, 0.0); for (k in 0 until F) x[2 * k] = inB[c][k]; fft(x, false)
            System.arraycopy(inB[c], B, inB[c], 0, B) }
        for (o in 0..1) java.util.Arrays.fill(acc[o], 0.0)
        for (p in 0 until P) { val xs = (xi - p + P) % P
            for (o in 0..1) {
                // какой вход и какой IR дают выход o
                for (q in 0 until nPair) { val x = X[srcOf[o][q]][xs]; val h = H[irOf[o][q]][p]; val a = acc[o]; var k = 0
                    while (k < 2 * F) { val xr = x[k]; val xim = x[k + 1]; val hr = h[k]; val him = h[k + 1]; a[k] += xr * hr - xim * him; a[k + 1] += xr * him + xim * hr; k += 2 } } } }
        for (o in 0..1) { System.arraycopy(acc[o], 0, tmp, 0, 2 * F); fft(tmp, true); for (k in 0 until B) outQ[o][k] = tmp[2 * (B + k)] / F }
    }
    companion object {
        /** БПФ на месте (re, im чередуются), размер — степень двойки. */
        fun fft(a: DoubleArray, inv: Boolean) {
            val n = a.size / 2; var j = 0
            for (i in 1 until n) { var bit = n shr 1; while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }; j = j xor bit
                if (i < j) { var t = a[2 * i]; a[2 * i] = a[2 * j]; a[2 * j] = t; t = a[2 * i + 1]; a[2 * i + 1] = a[2 * j + 1]; a[2 * j + 1] = t } }
            var len = 2
            while (len <= n) { val ang = 2 * PI / len * (if (inv) 1 else -1); val wr = cos(ang); val wi = sin(ang)
                var i = 0
                while (i < n) { var cr = 1.0; var ci = 0.0
                    for (k in 0 until len / 2) { val u = i + k; val v = u + len / 2
                        val xr = a[2 * v] * cr - a[2 * v + 1] * ci; val xi2 = a[2 * v] * ci + a[2 * v + 1] * cr
                        a[2 * v] = a[2 * u] - xr; a[2 * v + 1] = a[2 * u + 1] - xi2; a[2 * u] += xr; a[2 * u + 1] += xi2
                        val t = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = t }
                    i += len }
                len = len shl 1 }
        }
    }
}

/**
 * Дополнения движка:
 *  • ширина по частотам: «Бас в центр» (бока ниже частоты — в моно) и «Верхи шире» (бока выше ~3 кГц громче);
 *  • восстановление верхов, срезанных сжатием (MP3, Bluetooth): срез ищется по спектру, выше него — гармоники полосы под срезом;
 *  • одинаковая громкость треков: громкость нового трека (после паузы) меряется 3 с и плавно подводится к цели;
 *  • коррекция слуха: свой 10-полосный эквалайзер на каждое ухо (наушники).
 */
class Extras(private val fs: Double) {
    /** «Оживить старые записи»: низ и середина как у современных треков, грязь — прочь (см. [Revive]). */
    val rv = Revive(fs)
    // ---- ширина по частотам ----
    private var monoHz = 0.0; private var sideDb = 0.0; private val sHp = Array(2) { Biquad() }; private val sSh = Biquad(); private var wOn = false; private var wS = 0.0
    fun setWidth(mono: Double, side: Double) { val ch = abs(mono - monoHz) > 0.5 || abs(side - sideDb) > 0.05
        monoHz = mono; sideDb = side; wOn = mono > 1 || abs(side) > 0.05
        if (ch) { if (mono > 1) for (b in sHp) b.pass(fs, mono, 0.7071, true) else for (b in sHp) { b.b0 = 1.0; b.b1 = 0.0; b.b2 = 0.0; b.a1 = 0.0; b.a2 = 0.0 }
            sSh.highShelf(fs, 3000.0, side) } }
    fun width(buf: FloatArray, n: Int) { if (!wOn && wS < 1e-4) return; var i = 0
        while (i < n * 2) { wS += ((if (wOn) 1.0 else 0.0) - wS) * 0.002
            val l = buf[i].toDouble(); val r = buf[i + 1].toDouble(); val m = 0.5 * (l + r); val s = 0.5 * (l - r)
            val s2 = sSh.process(sHp[1].process(sHp[0].process(s))); val so = s + (s2 - s) * wS
            buf[i] = (m + so).toFloat(); buf[i + 1] = (m - so).toFloat(); i += 2 } }

    // ---- восстановление верхов ----
    var hfAmt = 0.0; @Volatile var cutHz = 0.0; private val N = 4096; private val acc = DoubleArray(N); private var accN = 0; private val spec = DoubleArray(N / 2); private var specN = 0
    private val sdb = DoubleArray(N / 2); private val tailMax = DoubleArray(N / 2)
    private val fb = DoubleArray(2 * N); private val win = DoubleArray(N) { 0.5 - 0.5 * cos(2 * PI * it / N) }
    private var useCut = 0.0; private val bHp = Array(2) { Biquad() }; private val bLp = Array(2) { Biquad() }; private val oHp = Array(4) { Biquad() }
    private var eB = 1e-9; private var eH = 1e-9; private var hG = 0.0; private var hS = 0.0; private var miss = 0
    private fun detect() {
        for (k in 0 until N) { fb[2 * k] = acc[k] * win[k]; fb[2 * k + 1] = 0.0 }; Convolver.fft(fb, false)
        for (k in 0 until N / 2) spec[k] = spec[k] * 0.8 + 0.2 * (fb[2 * k] * fb[2 * k] + fb[2 * k + 1] * fb[2 * k + 1]); specN++
        if (specN < 6) return
        val bin = fs / N
        // уровни по полосам — один раз, без временных списков (звуковой поток не мусорит)
        for (k in 0 until N / 2) sdb[k] = 10 * log10(spec[k] + 1e-20)
        var ref = 0.0; val r0 = (2000 / bin).toInt(); val r1 = (8000 / bin).toInt(); for (k in r0..r1) ref += sdb[k]; ref /= (r1 - r0 + 1)
        if (ref < -90) return   // тишина — не решаем
        // срез: выше 11 кГц энергия падает на 30+ дБ за 1,5 кГц и дальше не возвращается
        var cut = 0.0; var k = (11000 / bin).toInt(); val w = (1500 / bin).toInt(); val top = min(N / 2 - 1, (20500 / bin).toInt())
        // максимум «хвоста» справа для каждого k — заранее
        var mx = -200.0; for (j in top - 1 downTo 0) { if (j < top) mx = max(mx, sdb[j]); tailMax[j] = mx }
        while (k + w < top) { var below = 0.0; var above = 0.0; for (j in k - w until k) below += sdb[j]; for (j in k until k + w) above += sdb[j]; below /= w; above /= w
            val rest = tailMax[k + w]
            if (below - above > 30 && rest < below - 25 && below > ref - 45) { cut = k * bin; break }; k += max(1, w / 6) }
        if (cut > 0 && abs(cut - useCut) > 400) { useCut = cut
            for (b in bHp) b.pass(fs, cut * 0.5, 0.7071, true); for (b in bLp) b.pass(fs, cut * 0.98, 0.7071, false); for (b in oHp) b.pass(fs, cut, 0.7071, true) }
        // срез на миг не нашёлся (тихое место, редкий кадр) — держим найденный ~2 с, иначе достройка верха включалась и выключалась
        if (cut == 0.0) { if (++miss > 24) useCut = 0.0 } else miss = 0
        cutHz = useCut
    }
    fun hfr(buf: FloatArray, n: Int) {
        if (hfAmt <= 0.001 && hS < 1e-4) return
        var i = 0
        while (i < n * 2) { acc[accN++] = 0.5 * (buf[i] + buf[i + 1]); if (accN == N) { accN = 0; detect() }; i += 2 }
        hG = if (useCut > 0 && hfAmt > 0.001) hfAmt else 0.0
        if (useCut <= 0 && hS < 1e-4) return
        i = 0
        while (i < n * 2) { hS += (hG - hS) * 0.0005
            for (c in 0..1) { val x = buf[i + c].toDouble(); val band = bLp[c].process(bHp[c].process(x))
                // чётные и нечётные гармоники полосы под срезом → выше среза, уровень — по энергии полосы
                val nl = band * abs(band) * 3.0 + band * band * band * 2.0
                val h = oHp[2 * c + 1].process(oHp[2 * c].process(nl))
                eB = eB * 0.9995 + band * band * 0.0005; eH = eH * 0.9995 + h * h * 0.0005
                val g = sqrt(eB / (eH + 1e-12)).coerceAtMost(20.0) * 0.18   // новые верха ≈ на 15 дБ тише полосы под срезом
                buf[i + c] = (x + h * g * hS).toFloat() }
            i += 2 }
    }

    // ---- одинаковая громкость треков ----
    var normOn = false; var target = -16.0; @Volatile var trackDb = -99.0; @Volatile var normGainDb = 0.0
    /** только убавлять (громкие треки — до цели, тихие как есть) */
    var downOnly = false; private var hotN = 0; private var recE = 0.0; private var recN = 0
    private val kHs = Array(2) { Biquad().apply { highShelf(fs, 1500.0, 4.0) } }; private val kHp = Array(2) { Biquad().apply { pass(fs, 38.0, 0.5, true) } }
    private var blkE = 0.0; private var blkN = 0; private val blk = (0.4 * fs).toInt(); private var silBlk = 0; private var tE = 0.0; private var tN = 0; private var gT = 1.0; private var gS = 1.0; private var measured = false
    // пауза между треками — от 1,5 с тишины (короткий стоп посреди песни громкость не сбрасывает); без паузы — см. «только громкие» ниже
    private var silN = 0; private val silMin = (1.5 * fs).toInt()   // пауза между треками — от 1,5 с тишины (короткий стоп посреди песни громкость не сбрасывает)
    // быстрая страховка (окна 100 мс): если с текущим подъёмом новый громкий трек вышел заметно выше цели — подъём вниз сразу, за ~50 мс
    private var fE = 0.0; private var fN = 0; private val fBlk = (0.1 * fs).toInt(); private var fast = false
    /** Громкость трека известна заранее (встроенный плеер замерил файл целиком): трек сразу звучит с нужной громкостью — без замера и подводки. */
    private var fixed = false
    fun preset(lufs: Double, snap: Boolean = true) { if (lufs.isNaN() || lufs < -70) return; trackDb = lufs; fixed = true
        gT = 10.0.pow((target - lufs).coerceIn(-12.0, if (downOnly) 0.0 else 9.0) / 20); if (snap) gS = gT; measured = true; tE = 0.0; tN = 51; silBlk = 0; blkE = 0.0; blkN = 0; hotN = 0; recE = 0.0; recN = 0 }
    fun norm(buf: FloatArray, n: Int) {
        if (!normOn && abs(gS - 1.0) < 1e-4) { gS = 1.0; return }
        var i = 0
        while (i < n * 2) {
            if (normOn) { val a = kHs[0].process(kHp[0].process(buf[i].toDouble())); val b = kHs[1].process(kHp[1].process(buf[i + 1].toDouble())); blkE += a * a + b * b; blkN++
                if (abs(buf[i]) < 3e-4f && abs(buf[i + 1]) < 3e-4f) { silN++; if (silN == silMin && !fixed) { tE = 0.0; tN = 0; measured = false; gT = if (downOnly) 1.0 else minOf(gT, 1.0); fast = false; hotN = 0; recE = 0.0; recN = 0 } } else silN = 0
                fE += a * a + b * b; fN++
                if (fN >= fBlk) { val fl = 10 * log10(fE / fN + 1e-20) - 0.69; fE = 0.0; fN = 0
                    // новый трек ещё не замерен — не громче исходника; уже с подъёмом и вышел выше цели на 4 дБ — подъём вниз сразу
                    //  (только пока трек не замерен или звук вдруг на 12 дБ громче замеренного — это «⏭» без паузы; припев так не прыгает)
                    if (fl > -50 && gT > 1.0 && fl + 20 * log10(gS) > target + 4 && (!measured || fl > trackDb + 12)) {
                        gT = maxOf(1.0, 10.0.pow((target + 2 - fl) / 20)); fast = true; if (measured && !fixed) { tE = 0.0; tN = 0; measured = false } } }
                if (blkN >= blk) { val ms = blkE / blkN; blkE = 0.0; blkN = 0; val ldb = 10 * log10(ms + 1e-20) - 0.69
                    if (ldb < -70) { silBlk++; if (silBlk >= 6 && !fixed) { tE = 0.0; tN = 0; measured = false; gT = 1.0 } }      // пауза ≥ 2,4 с почти полной тишины — дальше новый трек (тихое место посреди песни больше не сбрасывает громкость)
                    else { silBlk = 0; if (ldb > -50) { tE += ms; tN++ }
                        // «только громкие — тише»: трек вдруг громче цели (дроп 808 после тихого вступления — замер шёл по вступлению) —
                        // убавить сразу за 0,3 с, не дожидаясь замера (иначе бас до конца замера упирается в потолок)
                        // (по окну 0,4 с громкость и у обычной песни бывает на 3–5 дБ выше средней — сторож только на 6 дБ выше цели
                        // и только если так держится 1,2 с подряд: один громкий удар тихой живой записи её не убавляет)
                        // (трек замерен заранее встроенным плеером — сторож не нужен: громкость известна точно)
                        if (downOnly && !fixed && ldb > -50 && ldb + 20 * log10(gT) > target + 6) { hotN++; if (hotN >= 3) gT = minOf(gT, 10.0.pow((target + 4.5 - ldb).coerceIn(-12.0, 0.0) / 20)) } else hotN = 0
                        // смена трека без паузы (Spotify, «без пауз», переход): 10 с подряд на 10 дБ тише замеренного — это уже другой трек,
                        // замер заново (иначе тихий трек после громкого так и играл бы убавленным: громкость здесь только убавляется)
                        if (downOnly && !fixed && measured && ldb > -50) { recE += ms; recN++
                            if (recN >= 25) { val lr = 10 * log10(recE / recN + 1e-20) - 0.69; recE = 0.0; recN = 0
                                if (lr < trackDb - 10) { tE = 0.0; tN = 0; measured = false; gT = 1.0; hotN = 0 } } }
                        // первые 3 с трека — замер и подводка; дальше до 20 с — только мелкие поправки (без «дыхания»)
                        if (tN >= 8 && (!measured || tN <= 50)) { val L = 10 * log10(tE / tN + 1e-20) - 0.69; trackDb = L
                            val want = (target - L).coerceIn(-12.0, if (downOnly) 0.0 else 9.0); val g1 = if (!measured) 10.0.pow(want / 20) else 10.0.pow((20 * log10(gT) + (want - 20 * log10(gT)).coerceIn(-0.3, 0.3)) / 20)
                            // «только громкие»: внутри трека громкость только убавляется (иначе замер и сторож громких мест качали бы её туда-сюда)
                            gT = if (downOnly) minOf(gT, g1) else g1; measured = true } } } }
            else gT = 1.0
            // подводка 2 с; в паузе между треками и при выключении — быстро (в тишине её не слышно)
            gS += (gT - gS) * (if (!normOn || silBlk >= 6 || silN >= silMin) 1.0 / (0.3 * fs) else if (fast && gT < gS) 1.0 / (0.05 * fs) else if (downOnly && gT < gS) 1.0 / (0.3 * fs) else 1.0 / (2.0 * fs))
            if (fast && abs(gS - gT) < 1e-3) fast = false
            buf[i] = (buf[i] * gS).toFloat(); buf[i + 1] = (buf[i + 1] * gS).toFloat(); i += 2 }
        normGainDb = 20 * log10(gS)
    }

    // ---- коррекция слуха (по уху) ----
    private val ear = Array(2) { Array(10) { Biquad() } }; private var earOn = false
    fun setEar(on: Boolean, l: DoubleArray, r: DoubleArray) { earOn = on && (l.any { abs(it) > 0.05 } || r.any { abs(it) > 0.05 })
        for (k in 0 until 10) { ear[0][k].peaking(fs, OCT10[k], 1.2, l[k]); ear[1][k].peaking(fs, OCT10[k], 1.2, r[k]) } }
    fun ear(buf: FloatArray, n: Int) { if (!earOn) return; var i = 0
        while (i < n * 2) { var a = buf[i].toDouble(); var b = buf[i + 1].toDouble(); for (k in 0 until 10) { a = ear[0][k].process(a); b = ear[1][k].process(b) }; buf[i] = a.toFloat(); buf[i + 1] = b.toFloat(); i += 2 } }
}
