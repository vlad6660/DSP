package app.carsound

import kotlin.math.*

/**
 * «Тембр»: 4 широкие полосы (бас, низ середины, верх середины, верх) — как ручки Bass/Treble, только тоньше.
 *  - мягкость: подъём полосы сам убавляется, когда эта полоса в песне уже громкая (встроенное сжатие по полосам) —
 *    на тихих местах добавка полная, на громких — меньше: звук плотнее, а лимитер не забивается;
 *  - своя тонкомпенсация: чем тише громкость, тем больше добавка баса и верха.
 * Усиления меняются плавно, раз в блок — без щелчков.
 */
class Tone4(private val fs: Double) {
    companion object { val FREQ = doubleArrayOf(80.0, 300.0, 3000.0, 9000.0) }
    private val fl = Array(4) { Biquad() }; private val fr = Array(4) { Biquad() }
    private val det = Array(4) { Array(2) { Biquad() } }; private val env = DoubleArray(4)
    private val user = DoubleArray(4); private val cur = DoubleArray(4); private val set = DoubleArray(4)
    private var on = false; private var soft = 0.5; private var loud = 0.0; private var init = false; private var bassComp = false
    /** Сколько дБ сейчас реально добавлено в каждой полосе (для индикатора). */
    val now = DoubleArray(4)
    val active get() = on || cur.any { it != 0.0 } || set.any { it != 0.0 }
    fun configure(p: Params) {
        on = p.toneOn; soft = if (p.toneSoftOn) p.toneSoft.coerceIn(0.0, 1.0) else 0.0; loud = p.toneLoud.coerceIn(0.0, 1.0)
        bassComp = p.bass.on && p.bass.cOn   // бас сжимает ТОЛЬКО компрессор баса — низ тембра сам себя не поджимает
        for (b in 0..3) user[b] = if (on) p.tone[b].coerceIn(-12.0, 12.0) else 0.0
        if (!init) { init = true
            det[0][0].pass(fs, 120.0, 0.7071, false); det[0][1].pass(fs, 120.0, 0.7071, false)
            det[1][0].pass(fs, 150.0, 0.7071, true); det[1][1].pass(fs, 600.0, 0.7071, false)
            det[2][0].pass(fs, 1500.0, 0.7071, true); det[2][1].pass(fs, 6000.0, 0.7071, false)
            det[3][0].pass(fs, 6000.0, 0.7071, true); det[3][1].pass(fs, 6000.0, 0.7071, true) }
    }
    private fun coef(b: Int, g: Double) {
        when (b) { 0 -> { fl[0].lowShelf(fs, FREQ[0], g); fr[0].lowShelf(fs, FREQ[0], g) }
            3 -> { fl[3].highShelf(fs, FREQ[3], g); fr[3].highShelf(fs, FREQ[3], g) }
            else -> { fl[b].peaking(fs, FREQ[b], 0.6, g); fr[b].peaking(fs, FREQ[b], 0.6, g) } }
        set[b] = g
    }
    fun process(buf: FloatArray, n: Int, volDb: Double) {
        val k = exp(-1.0 / (0.15 * fs)); val q = (-volDb).coerceIn(0.0, 40.0)
        var pos = 0
        // кусками по 8 сэмплов: усиление полосы подходит к цели маленькими шагами (≈20 мс) — коэффициенты фильтра не «прыгают»
        while (pos < n) {
            val m = min(8, n - pos); var i = pos * 2; val e = (pos + m) * 2
            // 1) громкость каждой полосы (по сумме каналов) — медленная огибающая ~150 мс
            while (i < e) { val x = 0.5 * (buf[i] + buf[i + 1]); for (b in 0..3) { val y = det[b][1].process(det[b][0].process(x)); env[b] = k * env[b] + (1 - k) * y * y }; i += 2 }
            // 2) цель: добавка пользователя, смягчённая на громких местах, плюс тонкомпенсация
            for (b in 0..3) {
                var g = user[b]
                if (g > 0 && soft > 0 && !(b == 0 && bassComp)) { val lv = 10 * log10(env[b] + 1e-12) + 3; g *= 1 - soft * 0.75 * ((lv + 30) / 20).coerceIn(0.0, 1.0) }
                if (on && loud > 0) g += loud * q * (if (b == 0) 0.22 else if (b == 3) 0.08 else 0.0)
                g = g.coerceIn(-12.0, 15.0)
                cur[b] += (g - cur[b]) * 0.008; if (abs(cur[b]) < 0.005 && abs(g) < 0.005) cur[b] = 0.0
                if (abs(cur[b] - set[b]) > 0.004 || (cur[b] == 0.0 && set[b] != 0.0)) coef(b, cur[b]); now[b] = cur[b]
            }
            // 3) сами фильтры
            for (b in 0..3) { if (set[b] == 0.0) continue; val l = fl[b]; val r = fr[b]; i = pos * 2
                while (i < e) { buf[i] = l.process(buf[i].toDouble()).toFloat(); buf[i + 1] = r.process(buf[i + 1].toDouble()).toFloat(); i += 2 } }
            pos += m
        }
    }
}
object TonePresets {
    val list = listOf("Ровно" to doubleArrayOf(0.0, 0.0, 0.0, 0.0), "Драйв" to doubleArrayOf(5.0, -1.0, 1.5, 3.0), "Бас" to doubleArrayOf(7.0, 0.0, 0.0, 1.0), "Тёплый" to doubleArrayOf(3.0, 1.5, -1.0, -1.5),
        "Яркий" to doubleArrayOf(0.0, -1.0, 2.0, 4.5), "Голос" to doubleArrayOf(-1.5, -1.0, 3.5, 1.0), "Тихо ночью" to doubleArrayOf(4.0, 0.0, 1.0, 3.0))
    class A(val id: String, val name: String, val about: String, val g: DoubleArray)
    /** Тембры от ИИ (✨): небольшие сдвиги — характер меняется, а запаса до потолка хватает. */
    val ai = listOf(
        A("t_dense", "✨ Плотно и чисто", "Бас плотнее, «каша» около 300 Гц убрана, голос и верх чуть яснее.", doubleArrayOf(3.0, -1.0, 1.0, 1.5)),
        A("t_soft", "✨ Мягкий верх", "Убирает резкость и шипение пищалок, звук теплее и не утомляет в долгой дороге.", doubleArrayOf(1.0, 0.5, 0.0, -2.5)),
        A("t_voice", "✨ Голос вперёд", "Вокал и речь ближе и разборчивее, бас и «бубнёж» не мешают.", doubleArrayOf(-1.0, -1.5, 2.5, 0.5)),
        A("t_noboom", "✨ Без бубнения", "Салон гудит на нижней середине — тут она прибрана, бас и верх остаются.", doubleArrayOf(2.0, -3.0, 0.5, 1.0)),
        A("t_road", "✨ Для трассы", "Шум дороги съедает низ и разборчивость — тут они чуть подняты, без крика.", doubleArrayOf(3.0, -0.5, 2.0, 1.5)),
        A("t_deep", "✨ Глубина без каши", "Низ глубже, нижняя середина чище — бас отдельно, голос отдельно.", doubleArrayOf(4.0, -2.0, 0.0, 1.0)))
    const val SYS = "t_sys"
    /** «✨ Под мою систему»: по составу системы. */
    fun sysTone(s: SystemFit.Sys): DoubleArray = doubleArrayOf(
        when { s.sub && !s.subShared -> 3.0; s.sub -> 2.0; s.lowHz >= 70 -> 1.0; else -> 1.5 },
        if (s.sub) -1.5 else -1.0,
        1.0,
        if (s.tw) 0.0 else 1.5)
    fun sysAbout(s: SystemFit.Sys) = L.t(when { s.sub && !s.subShared -> "Есть саб: низ плотнее, нижняя середина чище."; s.sub -> "Саб на общем канале: низ чуть плотнее, без перегруза канала."
        else -> "Саба нет: низ поднят чуть-чуть — двери не перегружаются." }) + " " + L.t(if (s.tw) "Пищалки уже яркие — верх не поднимаю." else "Отдельных пищалок нет — верх чуть ярче.")
}

/** Примерная АЧХ 4-полосного тембра (дБ на частоте f): полка низа 80 Гц, колокола 300 Гц и 3 кГц, полка верха 9 кГц.
 *  Для расчётов без фильтров (упор пресета в «Бусте к EQ»). */
object ToneShape {
    fun at(t: DoubleArray, f: Double): Double { if (t.size < 4 || f <= 0) return 0.0; val fr = Tone4.FREQ
        fun pk(g: Double, f0: Double): Double { val o = kotlin.math.ln(f / f0) / kotlin.math.ln(2.0); return g * kotlin.math.exp(-o * o / (2 * 0.75 * 0.75)) }
        return t[0] / (1 + (f / fr[0]) * (f / fr[0])) + pk(t[1], fr[1]) + pk(t[2], fr[2]) + t[3] / (1 + (fr[3] / f) * (fr[3] / f)) }
}
