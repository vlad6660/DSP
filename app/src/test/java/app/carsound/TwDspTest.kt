package app.carsound

import android.os.Handler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Эмулятор MCU Topway (то, что за TWUtil): регистровый файл как у штатного EQ, ответы 0x10a/0x101, проверка каждой записи. */
class FakeTw(val type: Int, val str: String, val zero: Int) {
    val regs = ByteArray(56); val coeff = arrayOfNulls<ByteArray>(17); var unknown = 0; var writes = 0; var h: Handler? = null; var opened = false
    var silentRegs = false   // прошивка, которая не присылает регистры
    init { regs[0] = 6; for (b in 1..16) { regs[b] = zero.toByte(); regs[b + 16] = 22 }; regs[33] = 1 }
    fun open(ids: ShortArray): Int { opened = ids.contains(0x101.toShort()) && ids.contains(0x10a.toShort()); return 0 }
    fun addHandler(tag: String, hh: Handler) { h = hh }
    fun start() {}
    // ответ — сразу в обработчик (в Robolectric фоновые Looper'ы стоят; настоящий TWUtil шлёт Message в тот же onMsg)
    private fun reply(what: Int, a1: Int, o: Any) { TwDsp.onMsg(what, a1, o) }
    fun write(what: Int, a1: Int): Int { when { what == 0x10a && a1 == 255 -> reply(0x10a, 0, str); what == 0x101 && a1 == 255 -> if (!silentRegs) reply(0x101, 0, regs.copyOf()); else -> unknown++ }; return 0 }
    fun write(what: Int, a1: Int, a2: Int): Int { writes++; if (what != 0x101) { unknown++; return 0 }
        when (a1) { 0 -> regs[0] = a2.toByte(); in 17..32 -> { if (a2 !in 5..200) unknown++; regs[a1] = a2.toByte() }; in 34..56 -> { regs[a1 - 1] = a2.toByte(); extra++ }; else -> unknown++ }; return 0 }
    var extra = 0
    fun write(what: Int, a1: Int, a2: Int, o: Any?): Int { writes++
        val len = if (type == TwDsp.AK7604) 30 else 20
        if (what != 0x101 || a1 !in 1..16 || o !is ByteArray || o.size != len || a2 !in 0..(if (type == TwDsp.AK7604) 240 else 2 * zero)) { unknown++; return 0 }
        regs[a1] = a2.toByte(); coeff[a1] = o; return 0 }
    /** Коэффициенты полосы из байтов (обратно тому, что шлёт штатный EQ): b0, b1, b2, na1, na2 (знаменатель 1 − na1·z⁻¹ − na2·z⁻²). */
    fun dec(b: Int): DoubleArray? { val o = coeff[b] ?: return null
        return if (type == TwDsp.AK7604) {
            fun s24(i: Int): Long { val v = ((o[i].toLong() and 255) shl 16) or ((o[i + 1].toLong() and 255) shl 8) or (o[i + 2].toLong() and 255); return if (v >= 0x800000) v - 0x1000000 else v }
            val v = DoubleArray(5) { k -> if (b > 8) s24(k * 3) / Math.pow(2.0, 22.0) else { val hi = s24(k * 6); val lo = ((o[k * 6 + 3].toLong() and 255) shl 16) or ((o[k * 6 + 4].toLong() and 255) shl 8) or (o[k * 6 + 5].toLong() and 255)
                (hi / 256.0) / Math.pow(2.0, 14.0) + lo / 8388608.0 / Math.pow(2.0, 14.0) } }
            doubleArrayOf(v[4], v[1], v[0], v[3], v[2])
        } else { val v = DoubleArray(5) { k -> var x = 0L; for (i in 0..3) x = (x shl 8) or (o[k * 4 + i].toLong() and 255); (if (x >= 0x80000000L) x - 0x100000000L else x) / 1.34217728E8 }; v } }
    fun respDb(f: Double, fs: Double = 48000.0): Double { var s = 0.0
        for (b in 1..16) { val c = dec(b) ?: continue; val w = 2 * Math.PI * f / fs
            val nr = c[0] + c[1] * Math.cos(w) + c[2] * Math.cos(2 * w); val ni = -(c[1] * Math.sin(w) + c[2] * Math.sin(2 * w))
            val dr = 1 - c[3] * Math.cos(w) - c[4] * Math.cos(2 * w); val di = c[3] * Math.sin(w) + c[4] * Math.sin(2 * w)
            s += 10 * Math.log10((nr * nr + ni * ni) / (dr * dr + di * di)) }
        return s }
}

@RunWith(RobolectricTestRunner::class)
class TwDspTest {
    private val app get() = org.robolectric.RuntimeEnvironment.getApplication()
    private fun setup(t: Int, str: String, zero: Int): FakeTw { Engine.app = app; app.getSharedPreferences("twdsp", 0).edit().clear().commit()
        val f = FakeTw(t, str, zero); TwDsp.testTw = f; TwDsp.chip = -1; TwDsp.regs = null; TwDsp.resend()
        runCatching { val fl = TwDsp::class.java.getDeclaredField("tw"); fl.isAccessible = true; fl.set(TwDsp, null) }
        return f }
    private fun curve(): DoubleArray = DoubleArray(31) { i -> val f = ISO31[i]; 6.0 * Math.exp(-Math.pow(Math.log(f / 60.0) / 0.9, 2.0)) - 4.0 * Math.exp(-Math.pow(Math.log(f / 400.0) / 0.7, 2.0)) + 3.0 * Math.exp(-Math.pow(Math.log(f / 8000.0) / 1.0, 2.0)) }
    private fun params(cc: DoubleArray) = Params().also { it.enabled = true; it.eqChip = true; it.huDelay = true; it.chipCurve = cc }
    private fun check(t: Int, str: String, zero: Int, tol: Double) {
        val f = setup(t, str, zero)
        assertTrue(TwDsp.probe(app)); assertEquals(t, TwDsp.chip); assertTrue(f.opened); assertEquals(56, TwDsp.regs?.size)
        TwDsp.setOn(app, true); TwDsp.drain()
        val cc = curve(); TwDsp.pushNow(app, params(cc))
        assertEquals(0, f.unknown); assertEquals(1, f.regs[0].toInt())   // пресет магнитолы → «свой» режим
        var worst = 0.0
        for (k in 0..60) { val hz = 40.0 * Math.pow(2.0, k / 7.0); if (hz > 14000) break
            val e = Math.abs(f.respDb(hz) - Ak7604.curveAt(cc, hz)); if (e > worst) worst = e }
        assertTrue("АЧХ чипа отличается от кривой на ${String.format("%.2f", worst)} дБ", worst < tol)
        // повтор той же кривой — ни одной записи
        val n = f.writes; TwDsp.pushNow(app, params(cc)); assertEquals(n, f.writes)
        // вернуть: полосы, Q и режим — как были, АЧХ ровная
        TwDsp.restoreNow(app); assertEquals(6, f.regs[0].toInt()); for (b in 1..16) { assertEquals(zero, f.regs[b].toInt() and 255); assertEquals(22, f.regs[b + 16].toInt()) }   // Q — как было (22), не наш 14
        for (hz in listOf(50.0, 500.0, 5000.0)) assertTrue(Math.abs(f.respDb(hz)) < 0.05)
        assertEquals(0, f.unknown) }
    @Test fun rohm() = check(TwDsp.ROHM, "TW-TS10-MCU-V2.6", 14, 1.6)
    @Test fun ak7604() = check(TwDsp.AK7604, "TW-TS18-MCU-ABC8x", 120, 1.2)
    /** Чипы с другими командами (AK7602, PT2313, ASP3702, SI47925): только чтение, ни одной записи. */
    @Test fun othersReadOnly() { for ((t, s) in listOf(7 to "a-b-c-xyz7", 3 to "a-b-c-xyz3", 1 to "a-b-c-xyz1", 9 to "a-b-c-xyz9")) {
        val f = setup(t, s, 14); assertTrue(TwDsp.probe(app)); TwDsp.setOn(app, true); TwDsp.drain(); TwDsp.pushNow(app, params(curve()))
        assertEquals(0, f.writes); assertEquals(0, f.unknown); assertTrue(!TwDsp.on(app)) } }
    @Test fun parse() { assertEquals(8, TwDsp.parseType("TW-TS18-2.2-ABC8")); assertEquals(6, TwDsp.parseType("x-y-z-0006")); assertEquals(-1, TwDsp.parseType("bad")) }
    /** Выключили «EQ чипом» в приложении — чип вернулся сам (через push). */
    /** Прошивка Topway сама переписала EQ чипа (смена источника, навигатор, звонок): MCU прислал регистры — сверка видит и досылает. */
    @Test fun firmwareOverwriteHealed() { val f = setup(TwDsp.AK7604, "a-b-c-xyz8", 120); TwDsp.probe(app); TwDsp.setOn(app, true); TwDsp.drain()
        val p = params(curve()); TwDsp.pushNow(app, p); val mine = f.regs.copyOf(); assertEquals(1, mine[0].toInt())
        assertEquals(false, TwDsp.differs()); assertTrue(!TwDsp.heal(app, p))   // всё на месте — ничего не пишется
        // прошивка вернула свой пресет и ровные полосы и сама прислала регистры
        f.regs[0] = 6; for (b in 1..16) f.regs[b] = 120.toByte()
        TwDsp.askedAt -= 10_000; TwDsp.onMsg(0x101, 0, f.regs.copyOf()); assertTrue(TwDsp.drift)   // не в ответ на наш запрос
        assertTrue(TwDsp.heal(app, p)); assertTrue(!TwDsp.drift)
        assertEquals(1, f.regs[0].toInt()); for (b in 1..16) assertEquals(mine[b], f.regs[b])
        // человек крутит родной EQ (allow = false) — не спорим
        f.regs[3] = 120.toByte(); assertTrue(!TwDsp.heal(app, p) { false }); assertEquals(120, f.regs[3].toInt() and 255)
        assertEquals(0, f.unknown) }
    /** Эквалайзер делает движок (не «DSP магнитолы»): родной EQ — ровно (16 полос по 0 дБ, «свой» режим), обработка выкл — родной как был. */
    @Test fun flatWhileEngine() { val f = setup(TwDsp.ROHM, "a-b-c-xyz6", 14); for (b in 1..16) f.regs[b] = (14 + (b % 5) - 2).toByte()   // родной EQ не ровный
        val stock = f.regs.copyOf(); TwDsp.probe(app)
        val p = Params().also { it.enabled = true; it.huDelay = false; it.eqChip = false }
        assertEquals(1, TwDsp.mode(app, p)); TwDsp.pushNow(app, p)
        assertEquals(1, f.regs[0].toInt()); for (b in 1..16) assertEquals(14, f.regs[b].toInt() and 255)
        for (hz in listOf(50.0, 500.0, 5000.0)) assertTrue(Math.abs(f.respDb(hz)) < 0.05)
        // родной EQ сам по себе — не трогать
        TwDsp.setFlat(app, false); assertEquals(0, TwDsp.mode(app, p)); TwDsp.pushNow(app, p)
        assertEquals(stock[0], f.regs[0]); for (b in 1..16) assertEquals(stock[b], f.regs[b])
        TwDsp.setFlat(app, true); TwDsp.pushNow(app, p); assertEquals(14, f.regs[5].toInt() and 255)
        // обработка выкл — родной как был
        p.enabled = false; TwDsp.pushNow(app, p); assertEquals(stock[0], f.regs[0]); for (b in 1..16) assertEquals(stock[b], f.regs[b])
        // «Забрать из DSP магнитолы»: родной EQ (режим «Свой») → кривая приложения
        f.regs[0] = 1; val q = Params(); assertEquals("эквалайзер", TwDsp.importTo(app, q))
        for (b in listOf(2, 5, 8, 12)) { val want = ((b % 5) - 2).toDouble(); val got = Ak7604.curveAt(q.curve(), TwDsp.FC[b - 1].toDouble())
            assertTrue("полоса $b: $got против $want", Math.abs(got - want) < 1.0) }
        assertEquals(0, f.unknown) }
    @Test fun offRestores() { val f = setup(TwDsp.AK7604, "a-b-c-xyz8", 120); TwDsp.probe(app); TwDsp.setOn(app, true); TwDsp.drain()
        TwDsp.pushNow(app, params(curve())); assertEquals(1, f.regs[0].toInt())
        // «DSP магнитолы», EQ не чипом — родной EQ как был (как в прошлых версиях; «ровно» — только в режиме движка)
        TwDsp.pushNow(app, params(curve()).also { it.eqChip = false }); assertEquals(6, f.regs[0].toInt()); for (b in 1..16) assertEquals(120, f.regs[b].toInt() and 255) }
    /** Обучение на Topway: родной EQ поменял регистр (бас-буст) — снимок «до/после» его видит (tw/…), запись идёт в тот же регистр. */
    @Test fun learnRegister() { val f = setup(TwDsp.ROHM, "a-b-c-xyz6", 14); TwDsp.probe(app)
        DspLearn.testSh = { "" }
        try { DspLearn.start(app); f.regs[35] = 9   // «пользователь подвинул бас-буст в родном EQ» (регистр 36 — байт 35)
            val r = DspLearn.finish(app); val ch = r.changes.firstOrNull { it.key == "tw/35" }
            assertTrue("изменение регистра не найдено: " + r.changes.map { it.key }, ch != null); assertEquals("0", ch!!.old); assertEquals("9", ch.new)
            assertTrue(r.changes.none { it.key.startsWith("tw/") && (it.key.removePrefix("tw/").toInt() in 1..32) })   // полосы EQ не учатся
            assertTrue(DspLearn.write(app, "tw/35", "4")); assertEquals(4, f.regs[35].toInt()); assertEquals(0, f.unknown)
            assertEquals("4", DspLearn.readMany(app, listOf("tw/35"))["tw/35"])
            assertTrue(!DspLearn.write(app, "tw/5", "3"))   // полоса EQ ROHM — только через push, с коэффициентами
        } finally { DspLearn.testSh = null } }
    /** MCU не прислал регистры — ничего не пишется, «EQ чипом» выключается сам (EQ снова делает приложение), причина видна. */
    @Test fun silentMcuFallsBack() { val f = setup(TwDsp.AK7604, "a-b-c-xyz8", 120); f.silentRegs = true
        TwDsp.probe(app, 100); TwDsp.setOn(app, true); TwDsp.drain(); assertTrue(TwDsp.on(app))
        TwDsp.pushNow(app, params(curve())); assertEquals(0, f.writes); assertTrue(!TwDsp.on(app)); assertTrue(TwDsp.badWhy(app) != null)
        TwDsp.setOn(app, true); assertTrue(TwDsp.badWhy(app) == null) }
    /** Выкл → вкл: «как было» берётся заново из MCU, а не из старого снимка (там могли остаться значения приложения). */
    @Test fun stockFreshAfterRestore() { val f = setup(TwDsp.ROHM, "a-b-c-xyz6", 14); TwDsp.probe(app); TwDsp.setOn(app, true); TwDsp.drain()
        TwDsp.pushNow(app, params(curve())); TwDsp.restoreNow(app)
        f.regs[3] = 17   // пользователь поменял полосу в родном EQ
        TwDsp.resend(); TwDsp.pushNow(app, params(curve())); TwDsp.restoreNow(app); assertEquals(17, f.regs[3].toInt()); assertEquals(6, f.regs[0].toInt()) }
}
