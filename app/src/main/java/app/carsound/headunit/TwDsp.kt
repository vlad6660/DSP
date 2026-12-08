package app.carsound

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Message
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Topway TS (TS7/TS10/TS18 — UIS7862, UIS8581, ums512): эквалайзер чипа — так же, как штатный «EQ» (com.tw.eq), через класс
 * прошивки android.tw.john.TWUtil. Он лежит в самой прошивке и говорит с MCU через /dev/tw — файл открыт всем приложениям
 * (crw-rw-rw-), поэтому ни Shizuku, ни root, ни обучения не нужно. Команды и формат взяты из кода штатного EQ двух поколений
 * (TS10 «TW-ALL.20230614» и TS18 «1.0», разобраны из отчётов владельцев):
 *  • подписка open(short[]{0x101, 0x10a}) + start(); ответы — Message(what = контекст);
 *  • 0x10a, 255 — тип чипа: строка «…-…-…-xxxN», N (hex) — 3 PT2313, 6 ROHM, 7 AK7602, 8 AK7604, 9 SI47925, иначе ASP3702/обычный;
 *  • 0x101, 255 — регистры звука (byte[]): [0] режим EQ, [1…16] усиление полос, [17…32] Q×10, [33] частота (0 — 44,1 кГц);
 *  • 0x101, полоса 1…16, усиление, коэффициенты biquad — полоса EQ; 0x101, полоса+16, Q×10 — её добротность; 0x101, 0, режим.
 * Чипу нужны готовые коэффициенты фильтра: у ROHM — 5 чисел по 32 бита (×2²⁷), у AK7604 — 24-битные (полосы 1…8 — двойной
 * точности, 30 байт; 9…16 — 15 байт). Формулы — один в один из штатного EQ (там это видно по коду), полосы — его 16 частот.
 * Пишется только это и только для ROHM и AK7604 (их формат подтверждён в обоих поколениях); у остальных чипов (PT2313,
 * AK7602, ASP3702, SI47925) регистры другие — туда ничего не пишем, работает обучение. Задержек каналов у этих чипов нет
 * («зона» — не задержки): их делает движок.
 * До первой записи запоминаются регистры как были (режим, полосы, Q) — при выключении, закрытии приложения и по кнопке
 * всё возвращается. Режим EQ: пресет магнитолы (6 и выше) на время работы переключается на «свой» (1), потом — обратно.
 */
object TwDsp {
    const val PT2313 = 3; const val ROHM = 6; const val AK7602 = 7; const val AK7604 = 8; const val SI47925 = 9
    const val CMD = 0x101; const val TYPE = 0x10a
    /** 16 частот полос — средние из тройки на полосу штатного EQ (он сам шлёт их при выборе «своего» режима). */
    val FC = intArrayOf(30, 60, 95, 150, 235, 375, 600, 860, 1100, 1500, 2400, 3800, 6000, 9500, 14000, 17000)
    /** Q×10 полос приложения. У штатного EQ по умолчанию 2,2 (22) — узко для 16 полос через 2/3 октавы: между частотами полос
     *  сумма проваливается на 2–3 дБ. 1,4 — соседние полосы смыкаются, кривая ложится ровно (Q — такой же регистр, как у штатного). */
    @Volatile var Q10 = 14

    /** Для тестов: эмулятор MCU вместо TWUtil прошивки (тот же набор методов). */
    @Volatile var testTw: Any? = null
    @Volatile var chip = -1; @Volatile var chipStr = ""; @Volatile var regs: ByteArray? = null
    @Volatile private var tw: Any? = null
    private var th: HandlerThread? = null
    @Volatile private var typeLatch: CountDownLatch? = null; @Volatile private var regLatch: CountDownLatch? = null

    /** Класс прошивки Topway есть (ответ запоминается: экран настроек спрашивает часто, а исключение «нет класса» не бесплатное). */
    @Volatile private var presentC: Boolean? = null
    fun present(): Boolean = if (Remote.isClient()) Dev.ho("tw").optBoolean("p") else testTw != null || (presentC ?: runCatching { Class.forName("android.tw.john.TWUtil"); true }.getOrDefault(false).also { presentC = it })
    fun chipName(t: Int = chip) = when (t) { ROHM -> "ROHM"; AK7604 -> "AK7604"; AK7602 -> "AK7602"; PT2313 -> "PT2313"; SI47925 -> "SI47925"; -1 -> "?"; else -> "ASP3702 / обычный ($t)" }
    /** Тип чипа из строки ответа 0x10a: поле 4, символ 4 (hex) — как у штатного EQ. */
    fun parseType(s: String): Int = runCatching { s.split("-")[3].substring(3, 4).toInt(16) }.getOrDefault(-1)
    fun eqChipOk(t: Int = chip) = t == ROHM || t == AK7604

    @Synchronized private fun open(): Any? {
        tw?.let { return it }
        val t = testTw ?: runCatching { Class.forName("android.tw.john.TWUtil").getConstructor().newInstance() }.getOrNull() ?: return null
        val ht = th ?: HandlerThread("cs-tw").also { it.start(); th = it }
        val h = object : Handler(ht.looper) { override fun handleMessage(m: Message) { runCatching { onMsg(m.what, m.arg1, m.obj) } } }
        val ok = runCatching { (t.javaClass.getMethod("open", ShortArray::class.java).invoke(t, shortArrayOf(CMD.toShort(), TYPE.toShort())) as Int) == 0 }.getOrDefault(false)
        if (!ok) { Engine.note("Topway: TWUtil не открылся"); return null }
        runCatching { t.javaClass.getMethod("addHandler", String::class.java, Handler::class.java).invoke(t, "cs-dsp", h) }
        runCatching { t.javaClass.getMethod("start").invoke(t) }
        tw = t; return t }
    private fun w(vararg a: Any?): Boolean { val t = open() ?: return false
        return runCatching { val m = when (a.size) {
                2 -> t.javaClass.getMethod("write", Int::class.java, Int::class.java)
                3 -> t.javaClass.getMethod("write", Int::class.java, Int::class.java, Int::class.java)
                else -> t.javaClass.getMethod("write", Int::class.java, Int::class.java, Int::class.java, Any::class.java) }
            m.invoke(t, *a); true }.getOrDefault(false) }
    /** Ответ MCU (из обработчика TWUtil). */
    fun onMsg(what: Int, arg1: Int, obj: Any?) {
        when (what) {
            TYPE -> if (arg1 == 0 && obj is String) { chipStr = obj; chip = parseType(obj); typeLatch?.countDown() }
            CMD -> (obj as? ByteArray)?.let { if (it.isNotEmpty()) { regs = it.copyOf(); regLatch?.countDown()
                // MCU прислал регистры сам (не в ответ на наш запрос) — их, скорее всего, только что переписала прошивка
                if (android.os.SystemClock.elapsedRealtime() - askedAt > 3000 && sent.any { s -> s != Int.MIN_VALUE }) drift = true } }
        }
    }
    /** Узнать чип и прочитать регистры (то же, что штатный EQ делает при каждом открытии — безопасно). */
    fun probe(c: Context? = null, waitMs: Long = 1500): Boolean {
        if (!present()) return false
        val l1 = CountDownLatch(1); typeLatch = l1; if (!w(TYPE, 255)) return false; l1.await(waitMs, TimeUnit.MILLISECONDS)
        readRegs(waitMs)
        if (chip >= 0) c?.let { pr(it).edit().putInt("chip", chip).putString("str", chipStr).apply() }
        return chip >= 0 }
    /** Регистры прямо сейчас; null — MCU не ответил (старый снимок не подсовывается: по нему запоминались бы «заводские»). */
    fun readRegs(waitMs: Long = 1500): ByteArray? { val l = CountDownLatch(1); regLatch = l; askedAt = android.os.SystemClock.elapsedRealtime(); if (!w(CMD, 255)) return null
        return if (l.await(waitMs, TimeUnit.MILLISECONDS)) regs else null }

    // ---------- настройки и состояние ----------
    private fun pr(c: Context) = c.getSharedPreferences("twdsp", 0)
    /** Чип, который магнитола назвала в прошлый раз (без ответа — −1). */
    fun knownChip(c: Context) = if (Remote.isClient()) Dev.ho("tw").optInt("t", -1) else if (chip >= 0) chip else pr(c).getInt("chip", -1)
    fun wanted(c: Context) = if (Remote.isClient()) Dev.ho("tw").optBoolean("w") else pr(c).getBoolean("on", false)
    /** EQ чипом Topway включён, чип подходит и не было сбоя. */
    fun on(c: Context) = if (Remote.isClient()) Dev.ho("tw").optBoolean("on") else wanted(c) && present() && eqChipOk(knownChip(c)) && !pr(c).getBoolean("bad", false)
    /** «Родной EQ — ровно, пока эквалайзер делает приложение»: в режиме движка (не «DSP магнитолы» или EQ не чипом) полосы чипа — 0 дБ,
     *  чтобы родной EQ магнитолы не складывался с эквалайзером приложения. Выключил обработку, закрыл приложение — родной EQ как был. */
    fun flatWanted(c: Context) = DspLearn.flatWanted(c)   // один переключатель на все магнитолы
    fun setFlat(c: Context, v: Boolean) { DspLearn.setFlat(c, v); sent.fill(Int.MIN_VALUE) }
    private fun usable(c: Context) = present() && eqChipOk(knownChip(c)) && !pr(c).getBoolean("bad", false)
    /** Что приложение держит в чипе: 2 — свой эквалайзер, 1 — ровно (эквалайзер делает движок), 0 — ничего (родной «как был»). */
    fun mode(c: Context, q: Params): Int = when { Remote.isClient() || !q.enabled || !usable(c) -> 0
        wanted(c) && q.huDelay && q.eqChip && q.chipCurve != null -> 2; !q.huDelay && flatWanted(c) -> 1; else -> 0 }   // «ровно» — только в режиме движка; в «DSP магнитолы» — как раньше
    /** Приложение сейчас что-то держит в чипе (записывало и не вернуло). */
    fun engaged(c: Context) = !Remote.isClient() && usable(c) && pr(c).getBoolean("t", false)
    fun setOn(c: Context, on: Boolean) { pr(c).edit().putBoolean("on", on).remove("bad").apply(); sent.fill(Int.MIN_VALUE)
        if (!on) restore(c) else pool.execute { runCatching { if (knownChip(c) < 0 || regs == null) probe(c) } } }
    /** Узнать чип в фоне (экран «Магнитола», отчёт): ответ сохранится — дальше известен и без связи. */
    fun probeAsync(c: Context, done: (() -> Unit)? = null) { if (Remote.isClient() || !present()) return; pool.execute { runCatching { probe(c) }; done?.invoke() } }
    /** ROHM на TS10S/T100 («день/ночь»): шкала 0…24 (12 — 0 дБ), иначе 0…28 (14 — 0 дБ). */
    private fun rohmZero(): Int { val v = prop("persist.sys.eqtype.rohm"); if (v.isNotEmpty()) return if (v == "rohm_daynight") 12 else 14
        val s = prop("ro.systemtw.version").ifEmpty { prop("ro.tw.version") }; return if (s.startsWith("TS10S") || s.contains("V13")) 12 else 14 }
    private fun prop(k: String): String = runCatching { Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, k) as String }.getOrDefault("")
    /** Предел полосы, дБ. */
    fun maxDb(t: Int = chip) = if (Remote.isClient()) Dev.ho("tw").optDouble("max", 12.0) else if (t == AK7604) 12.0 else (if (rohmZero() == 12) 12.0 else 14.0)

    // ---------- коэффициенты (как в штатном EQ) ----------
    /** AK7604: RBJ peaking, порядок [b2, b1, −a2, −a1, b0]; 24 бита (полосы 9…16) или 48 бит «высокая/низкая часть» (1…8). */
    fun akCoeffs(fs: Int, gainDb: Double, q: Double, fc: Int, band: Int): ByteArray {
        val w0 = 2 * Math.PI * fc / fs; val sn = Math.sin(w0); val cs = Math.cos(w0); val al = sn / (q * 2); val A = Math.pow(10.0, gainDb / 40)
        val p0 = al / A + 1; val b2 = (1 - al * A) / p0; val b1 = -2 * cs / p0; val na2 = -(1 - al / A) / p0; val na1 = 2 * cs / p0; val b0 = (al * A + 1) / p0
        val v = doubleArrayOf(b2, b1, na2, na1, b0); val out = ByteArray(30)
        fun put3(i: Int, x: Long) { out[i] = (x shr 16).toByte(); out[i + 1] = (x shr 8).toByte(); out[i + 2] = x.toByte() }
        if (band > 8) for (k in 0..4) put3(k * 3, fix24(v[k], 1))
        else for (k in 0..4) { put3(k * 6, fix24H(v[k], 1)); put3(k * 6 + 3, fix24L(v[k], 1)) }
        return out }
    private fun fix24(x: Double, sh: Int): Long { var y = Math.max(-8388608.0, Math.min(8388607.0, x * Math.pow(2.0, (23 - sh).toDouble()))); if (y < 0) y += 16777216.0
        return Math.max(Math.min(0.5 + y, 16777215.0), 0.0).toInt().toLong() }
    private fun fix24H(x: Double, sh: Int): Long { var y = Math.max(-32768.0, Math.min(32767.99998474, x * Math.pow(2.0, (15 - sh).toDouble()))); if (y < 0) y += 65536.0
        return Math.max(Math.min(y, 65535.0), 0.0).toInt().toLong() * 256 }
    private fun fix24L(x: Double, sh: Int): Long { var y = Math.max(-32768.0, Math.min(32767.99998474, x * Math.pow(2.0, (15 - sh).toDouble()))); if (y < 0) y += 65536.0
        val d = y.toLong().toDouble(); return Math.max(Math.min(0.5 + (y - d) * 8388608.0, 8388607.0), 0.0).toLong() }
    /** ROHM: [b0, b1, b2, −a1, −a2] / a0, ×2²⁷, 32 бита; α у них — с |A| (как в штатном EQ). */
    fun rohmCoeffs(fs: Int, gainDb: Double, q: Double, fc: Int): ByteArray {
        val A = Math.pow(10.0, gainDb / 40); val A2 = Math.pow(10.0, Math.abs(gainDb) / 40); val om = 2 * 3.14159265358 * fc / fs
        val fcos = Math.cos(om); val al = Math.sin(om) / ((q * 2) / A2)
        val a0 = al / A + 1; val v = doubleArrayOf((al * A + 1) / a0, -2 * fcos / a0, (1 - al * A) / a0, 2 * fcos / a0, -(1 - al / A) / a0)
        val out = ByteArray(20); for (k in 0..4) { val x = (v[k] * 1.34217728E8).toLong(); for (b in 0..3) out[k * 4 + b] = ((x shr (24 - 8 * b)) and 255).toByte() }
        return out }

    /** АЧХ одной полосы (дБ на частоте f) — по тем же формулам (для подбора усилений). */
    private fun bandDb(t: Int, fs: Int, g: Double, fc: Int, f: Double): Double {
        val q = Q10 / 10.0; val A = Math.pow(10.0, g / 40); val w0 = 2 * Math.PI * fc / fs; val al = Math.sin(w0) / (2 * q) * (if (t == ROHM) Math.pow(10.0, Math.abs(g) / 40) else 1.0)
        val b0 = 1 + al * A; val b1 = -2 * Math.cos(w0); val b2 = 1 - al * A; val a0 = 1 + al / A; val a1 = -2 * Math.cos(w0); val a2 = 1 - al / A
        val w = 2 * Math.PI * f / fs; val c1 = Math.cos(w); val s1 = Math.sin(w); val c2 = Math.cos(2 * w); val s2 = Math.sin(2 * w)
        val nr = b0 + b1 * c1 + b2 * c2; val ni = -(b1 * s1 + b2 * s2); val dr = a0 + a1 * c1 + a2 * c2; val di = -(a1 * s1 + a2 * s2)
        return 10 * Math.log10((nr * nr + ni * ni) / (dr * dr + di * di)) }
    /** Усиления 16 полос под кривую (дБ по частоте): полосы перекрываются — подбор в несколько шагов, чтобы сумма легла на кривую. */
    fun fit(t: Int, fs: Int, target: (Double) -> Double): DoubleArray {
        // наименьшие квадраты по 48 точкам 25 Гц…18 кГц (не только на частотах полос — между ними тоже), несколько уточнений
        val mx = maxDb(t); val np = 48; val pts = DoubleArray(np) { 25.0 * Math.pow(18000.0 / 25.0, it / (np - 1.0)) }
        val tg = DoubleArray(np) { target(pts[it]).coerceIn(-mx, mx) }
        val sh = Array(np) { i -> DoubleArray(16) { j -> bandDb(t, fs, 1.0, FC[j], pts[i]) } }
        val g = DoubleArray(16)
        repeat(6) { val r = DoubleArray(np) { i -> tg[i] - (0 until 16).sumOf { j -> bandDb(t, fs, g[j], FC[j], pts[i]) } }
            val dg = lsq(sh, r, 0.02); for (j in 0 until 16) g[j] = (g[j] + dg[j]).coerceIn(-mx, mx) }
        return capFit(t, fs, g, target) }
    /** Жёсткий предел после подбора (с тем шагом, что запишется в регистр: у ROHM 1 дБ): отклик нигде не выше самого высокого
     *  подъёма кривой (без подъёмов — нуля) больше чем на 0,2 дБ — иначе перегруз внутри чипа. Лишнее снимается с полосы,
     *  что сильнее всех влияет в этой точке. */
    private fun capFit(t: Int, fs: Int, g0: DoubleArray, target: (Double) -> Double): DoubleArray {
        val mx = maxDb(t); val np = 200; val pts = DoubleArray(np) { 22.0 * Math.pow(19000.0 / 22.0, it / (np - 1.0)) }
        val tg = DoubleArray(np) { target(pts[it]).coerceIn(-mx, mx) }; val top = Math.max(0.0, tg.max())
        val g = DoubleArray(16) { regDb(t, gainReg(t, g0[it])) }; val step = if (t == AK7604) 0.1 else 1.0; val z = rohmZero()
        fun reg(db: Double) = if (t == AK7604) (120 + Math.round(db * 10)).toInt().coerceIn(0, 240) else (z + Math.round(db).toInt()).coerceIn(0, 2 * z)
        fun rdb(v: Int) = if (t == AK7604) (v - 120) / 10.0 else (v - z).toDouble()
        // вклад каждой полосы считается один раз, дальше — только изменённой (раньше полный пересчёт 16 × 200 точек на каждом шаге)
        val con = Array(16) { j -> DoubleArray(np) { bandDb(t, fs, g[j], FC[j], pts[it]) } }; val r = DoubleArray(np) { i -> (0 until 16).sumOf { con[it][i] } }
        val shape = Array(16) { j -> DoubleArray(np) { bandDb(t, fs, 6.0, FC[j], pts[it]) } }
        for (it in 0 until 200) {
            var wi = -1; var we = 0.0
            for (i in 0 until np) { val e = r[i] - top - 0.2; if (e > we + 1e-9) { we = e; wi = i } }
            if (wi < 0) break
            // полоса, что сильнее всех влияет в этой точке (по форме колокола): подъём — меньше, вырез — глубже
            val j = (0 until 16).maxByOrNull { shape[it][wi] } ?: break; if (g[j] <= -mx + 1e-9) break
            g[j] = rdb(reg(g[j] - Math.max(step, if (t == AK7604) Math.ceil(we * 10) / 10 else 1.0)))
            val nb = DoubleArray(np) { bandDb(t, fs, g[j], FC[j], pts[it]) }; for (i in 0 until np) r[i] += nb[i] - con[j][i]; con[j] = nb }
        return g }
    /** (SᵀS + λI)·x = Sᵀr — 16×16, метод Гаусса. */
    private fun lsq(s: Array<DoubleArray>, r: DoubleArray, lam: Double): DoubleArray {
        val n = 16; val a = Array(n) { DoubleArray(n + 1) }
        for (i in 0 until n) { for (j in 0 until n) a[i][j] = s.indices.sumOf { k -> s[k][i] * s[k][j] } + (if (i == j) lam else 0.0); a[i][n] = s.indices.sumOf { k -> s[k][i] * r[k] } }
        for (col in 0 until n) { var piv = col; for (rr in col + 1 until n) if (Math.abs(a[rr][col]) > Math.abs(a[piv][col])) piv = rr
            val tmp = a[col]; a[col] = a[piv]; a[piv] = tmp; val d = a[col][col]; if (Math.abs(d) < 1e-12) continue
            for (rr in 0 until n) if (rr != col) { val f = a[rr][col] / d; if (f != 0.0) for (cc in col..n) a[rr][cc] -= f * a[col][cc] } }
        return DoubleArray(n) { i -> if (Math.abs(a[i][i]) < 1e-12) 0.0 else a[i][n] / a[i][i] } }
    /** Что чип Topway сыграет на самом деле по доле sh (31 полоса ISO) — тот же подбор, что уходит в MCU (apply). null — чип неизвестен. */
    fun realDb(sh: DoubleArray): DoubleArray? { val t = chip; if (!eqChipOk(t)) return null; val fs = 48000
        val g = fit(t, fs) { f -> Ak7604.curveAt(sh, f) }; return DoubleArray(31) { i -> respDb(t, fs, g, ISO31[i]) } }
    /** Сколько выйдет на частоте f при этих усилениях (для проверки и тестов). */
    fun respDb(t: Int, fs: Int, g: DoubleArray, f: Double) = (0 until 16).sumOf { j -> bandDb(t, fs, g[j], FC[j], f) }

    // ---------- запись ----------
    private val sent = IntArray(17) { Int.MIN_VALUE }   // [0] режим, [1…16] усиление (в единицах регистра)
    fun resend() { sent.fill(Int.MIN_VALUE) }
    @Volatile internal var askedAt = 0L
    /** MCU сам прислал регистры, пока EQ чипом работает: прошивка могла переписать полосы (DspLearn.tick сверит сразу). */
    @Volatile var drift = false
    /** Полосы и режим в MCU — те, что отправлены? null — MCU не ответил (не знаем). */
    fun differs(): Boolean? = stale()?.isNotEmpty()
    /** Что в MCU не так, как отправлено: 0 — режим, 1…16 — полосы (усиление или Q). null — MCU не ответил. */
    private fun stale(): List<Int>? { val r = readRegs() ?: return null; val out = ArrayList<Int>()
        fun reg(i: Int) = r.getOrElse(i) { 0 }.toInt() and 255
        if (sent[0] == 1 && reg(0) != 1) out.add(0)
        for (b in 1..16) { val s = sent[b]; if (s != Int.MIN_VALUE && (reg(b) != s || reg(b + 16) != Q10)) out.add(b) }
        return out }
    /** Родной звуковой сервис Topway (com.tw.*) сам переписывает EQ чипа — на смене источника, подсказке навигатора, звонке,
     *  задней передаче, после сна. Сверить с отправленным и, если разошлось, дослать всё заново. true — досылал. */
    fun heal(c: Context, q: Params, allow: () -> Boolean = { true }): Boolean { if (!engaged(c) || mode(c, q) == 0) return false; drift = false
        val st = stale() ?: return false; if (st.isEmpty() || !allow()) return false
        // дослать только разошедшееся: каждая запись коэффициентов на ходу — возможный щелчок, лишних не делаем
        for (i in st) sent[i] = Int.MIN_VALUE; runCatching { apply(c, q) }; Engine.note("Topway: EQ чипа переписала прошивка — дослал своё"); return true }
    private val pool = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "cs-tw-push").apply { isDaemon = true } }
    private val pend = java.util.concurrent.atomic.AtomicReference<Params?>(null)
    fun push(c: Context, p: Params) { if (Remote.isClient() || !(wanted(c) || flatWanted(c) || pr(c).getBoolean("t", false)) || !present() || pr(c).getBoolean("bad", false)) return; if (pend.getAndSet(p.copy().also { it.enabled = p.enabled }) != null) return
        pool.execute { Thread.sleep(80); val q = pend.getAndSet(null) ?: return@execute; runCatching { apply(c, q) } } }
    fun pushNow(c: Context, p: Params) = apply(c, p)
    fun drain() { runCatching { pool.submit {}.get(5, TimeUnit.SECONDS) } }
    /** Частота для коэффициентов: AK7604 — всегда 48 кГц (так считает штатный EQ; байт 33 у него — другой регистр),
     *  ROHM — по байту 33 (0 — 44,1 кГц). */
    private fun fsOf(t: Int, r: ByteArray?) = if (t == ROHM && r != null && r.size > 33 && r[33].toInt() == 0) 44100 else 48000
    /** Регистр усиления ← дБ. */
    fun gainReg(t: Int, db: Double): Int = if (t == AK7604) (120 + Math.round(db * 10)).toInt().coerceIn(0, 240) else { val z = rohmZero(); (z + Math.round(db).toInt()).coerceIn(0, 2 * z) }
    fun regDb(t: Int, v: Int): Double = if (t == AK7604) (v - 120) / 10.0 else (v - rohmZero()).toDouble()
    @Synchronized private fun apply(c: Context, q: Params) {
        if (chip < 0 && !probe(c)) return
        val t = chip; if (!eqChipOk(t)) return
        // обработка выкл, ни «EQ чипом», ни «ровно» — вернуть, как было; «ровно» — те же 16 полос, только 0 дБ (родной EQ не звучит)
        val m = mode(c, q)
        if (m == 0) { if (pr(c).getBoolean("t", false)) restoreNow(c); return }
        val cc = if (m == 2) q.chipCurve!! else DoubleArray(31)
        // «как было» — только по свежему ответу MCU прямо перед первой записью (не по старому снимку: после выкл/вкл в нём могли
        // остаться значения приложения, и они запомнились бы как заводские); нет ответа — не пишем ничего
        val fresh = if (!pr(c).contains("stock")) readRegs() ?: run { fail(c, "MCU не прислал регистры звука"); return } else null
        val cur = fresh ?: regs ?: readRegs() ?: return
        if (fresh != null) saveStock(c, fresh)
        val fs = fsOf(t, cur); val want = fit(t, fs) { f -> Ak7604.curveAt(cc, f) }; var n = 0
        // пресет магнитолы — переключить на «свой» режим (полосы звучат только в нём)
        if ((cur[0].toInt() and 255) >= 6 && sent[0] != 1) { if (w(CMD, 0, 1)) { sent[0] = 1; n++ } }
        for (b in 1..16) { val reg = gainReg(t, want[b - 1]); if (sent[b] == reg) continue
            val exact = regDb(t, reg)
            val co = if (t == AK7604) akCoeffs(fs, exact, Q10 / 10.0, FC[b - 1], b) else rohmCoeffs(fs, exact, Q10 / 10.0, FC[b - 1])
            if (w(CMD, b, reg, co)) { w(CMD, b + 16, Q10); sent[b] = reg; n++ } else { fail(c, "MCU не принял полосу EQ"); return } }
        if (n > 0) { pr(c).edit().putBoolean("t", true).apply(); Engine.note("Topway ${chipName(t)}: " + (if (m == 1) "родной EQ — ровно" else "отправлено") + " ($n)") }
    }
    /** Не вышло (TWUtil не открылся, MCU не ответил, не принял) — EQ снова делает приложение (иначе его не делал бы никто),
     *  то, что успели записать, возвращается; включить снова — переключателем. */
    private fun fail(c: Context, why: String) { pr(c).edit().putBoolean("bad", true).putString("why", why).apply(); Engine.note("Topway: EQ чипом выключен — $why")
        if (pr(c).getBoolean("t", false)) runCatching { restoreNow(c) }
        runCatching { android.os.Handler(android.os.Looper.getMainLooper()).post { runCatching { Engine.changed(false) } } } }
    fun badWhy(c: Context): String? = if (Remote.isClient()) Dev.ho("tw").optString("bad").takeIf { it.isNotEmpty() } else if (pr(c).getBoolean("bad", false)) pr(c).getString("why", "") else null
    // заводское — до первой записи: режим и 16 полос (как были в регистрах)
    private fun saveStock(c: Context, r: ByteArray) { if (pr(c).contains("stock")) return
        pr(c).edit().putString("stock", r.joinToString(",") { (it.toInt() and 255).toString() }).apply() }
    private fun stock(c: Context): ByteArray? = pr(c).getString("stock", null)?.let { s -> runCatching { s.split(',').map { it.trim().toInt().toByte() }.toByteArray() }.getOrNull()?.takeIf { it.size > 16 } }
    /** Вернуть, как было до приложения: полосы, Q и режим EQ. */
    fun restore(c: Context) { if (Remote.isClient() || !pr(c).getBoolean("t", false)) return; pool.execute { runCatching { restoreNow(c) } } }
    @Synchronized fun restoreNow(c: Context) {
        val s = stock(c) ?: return; val t = knownChip(c); if (!eqChipOk(t)) return; val fs = fsOf(t, s)
        for (b in 1..16) { val reg = s.getOrElse(b) { 0 }.toInt() and 255; val q = (s.getOrElse(b + 16) { Q10.toByte() }.toInt() and 255).let { if (it in 5..200) it else Q10 }
            val co = if (t == AK7604) akCoeffs(fs, regDb(t, reg), q / 10.0, FC[b - 1], b) else rohmCoeffs(fs, regDb(t, reg), q / 10.0, FC[b - 1])
            w(CMD, b, reg, co); w(CMD, b + 16, q) }
        w(CMD, 0, s[0].toInt() and 255)
        regs = s.copyOf()   // в MCU теперь заводское — и в памяти тоже
        pr(c).edit().remove("t").remove("stock").apply(); sent.fill(Int.MIN_VALUE); Engine.note("Topway: EQ чипа — как было") }
    /** «⬇ Забрать из DSP магнитолы»: родной EQ Topway (как был до приложения) → кривая эквалайзера приложения. null — нечего брать. */
    fun importTo(c: Context, p: Params): String? { if (Remote.isClient() || !present()) return null
        if (chip < 0 && !probe(c)) return null; val t = chip; if (!eqChipOk(t)) return null
        val r = stock(c) ?: readRegs() ?: return "Topway: MCU не прислал регистры звука"
        if ((r[0].toInt() and 255) >= 6) return "Родной EQ Topway стоит на пресете магнитолы — его полосы не прочитать (только режим «Свой»)"
        val pts = (1..16).map { b -> FC[b - 1].toDouble() to regDb(t, r.getOrElse(b) { 0 }.toInt() and 255) }
        p.setEqTarget(pts); return "эквалайзер" }
    // ---------- обучение: регистры MCU как обычные регуляторы ----------
    /** Номер регистра по номеру байта в ответе 0x101: 0…32 — тот же; дальше +1 (33 — команда, в ответе её нет). */
    fun regOf(byteIdx: Int) = if (byteIdx <= 32) byteIdx else byteIdx + 1
    /** Можно ли учить этот байт: полосы EQ ROHM/AK7604 (1…32) — без коэффициентов чип их не примет, их делает [push]. */
    fun learnOk(byteIdx: Int, t: Int = chip) = !(eqChipOk(t) && byteIdx in 1..32)
    fun writeReg(byteIdx: Int, v: Int): Boolean = learnOk(byteIdx) && v in 0..255 && w(CMD, regOf(byteIdx), v)
    /** Для отчёта и экрана «Магнитола». */
    fun describe(c: Context): String { if (Remote.isClient()) return Dev.ho("tw").optString("d"); val t = knownChip(c)
        return "Topway TS: " + (if (t < 0) L.t("чип не ответил") else L.t("чип") + " " + chipName(t)) + (if (chipStr.isNotEmpty()) " («$chipStr»)" else "") +
            (regs?.let { " · " + L.t("регистров") + " " + it.size } ?: "") + " · " + L.t(if (eqChipOk(t)) "EQ чипом — можно" else "EQ чипом — нет (обучение)") }
}
