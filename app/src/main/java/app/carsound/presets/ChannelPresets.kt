package app.carsound

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong

// Пресеты канала (под динамик) и подбор EQ (AutoEq).

/** Готовые пресеты одного канала: фильтры, 10 полос EQ (31,5 Гц … 16 кГц), буст баса, уровень. Работают без сайта. */
object ChPresets {
    class P(val id: String, val title: String, val hp: Double, val hpSl: Int, val lp: Double, val lpSl: Int, val eq: DoubleArray, val bb: Double = 0.0, val bbHz: Double = 60.0, val lvl: Double = 0.0, val note: String = "")
    val all = listOf(
        P("flat", "Ровно", 0.0, 12, 0.0, 12, DoubleArray(10), note = "Без фильтров и EQ"),
        P("mid16", "Мидбас 16 см", 60.0, 24, 0.0, 12, doubleArrayOf(0.0, 2.0, 1.5, -1.0, -1.5, 0.0, 0.0, 0.5, 1.0, 1.0), note = "Двери 16–17 см: срез 60 Гц, плотный низ, без «бубнения» 250–500 Гц"),
        P("cmp13", "Компактный 13 см", 80.0, 24, 0.0, 12, doubleArrayOf(0.0, 0.0, 2.0, 0.5, -1.0, 0.0, 0.0, 1.0, 1.0, 0.0), bb = 2.0, bbHz = 110.0, note = "Двери 10–13 см: срез 80 Гц и мягкий подъём над ним"),
        P("oval69", "Овал 6×9", 50.0, 24, 0.0, 12, doubleArrayOf(0.0, 1.0, 0.0, -1.0, -1.5, 0.0, 1.0, 0.0, -1.0, -2.0), note = "Полка/тыл 6×9: много низа, приглушены резкие верха"),
        P("coax", "Коаксиал", 70.0, 24, 0.0, 12, doubleArrayOf(0.0, 0.0, 1.0, 0.0, -1.0, -1.0, 0.0, 1.0, 0.0, -1.0), note = "Двухполосный коаксиал: убран провал на стыке"),
        P("fill", "Тыл — заполнение", 120.0, 12, 7000.0, 12, doubleArrayOf(0.0, 0.0, 0.0, -1.0, 0.0, 0.0, 0.0, -1.0, -2.0, -3.0), lvl = -4.0, note = "Тыл тише и мягче — сцену не тянет назад"),
        P("tw", "Твитер", 3000.0, 24, 0.0, 12, doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, -1.0, 1.0), lvl = -2.0, note = "Отдельная пищалка: срез 3 кГц, бережёт от низа"),
        P("sub", "Саб", 25.0, 12, 80.0, 24, doubleArrayOf(2.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0), bb = 3.0, bbHz = 50.0, note = "Канал саба: ФНЧ 80 Гц, сабсоник 25 Гц"),
        P("voice", "Вокал", 100.0, 24, 0.0, 12, doubleArrayOf(0.0, 0.0, -1.0, -1.0, 0.0, 1.0, 2.0, 2.0, 0.0, -1.0), note = "Голос разборчивей: подрезан гул, подняты 1–4 кГц"),
        P("bass", "Больше баса", 45.0, 24, 0.0, 12, doubleArrayOf(1.0, 2.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0), bb = 4.0, bbHz = 80.0, note = "Подъём низа (лучше вместе с лимитером канала)"),
        P("nohum", "Меньше гула", 0.0, 12, 0.0, 12, doubleArrayOf(0.0, 0.0, -2.0, -2.0, -1.0, 0.0, 0.0, 0.0, 0.0, 0.0), note = "Убирает «бочку» 125–500 Гц")
    )
    fun apply(c: Corner, p: P) { c.hp = p.hp; c.hpSl = p.hpSl; c.lp = p.lp; c.lpSl = p.lpSl; for (k in 0 until 10) c.eq[k] = p.eq[k]; c.bb = p.bb; c.bbHz = p.bbHz; c.lvl = p.lvl; c.pre = if (p.id == "flat") "" else p.id }
    /** Тип динамика — один на канал; остальные пресеты (вокал, больше баса, меньше гула, тыл) — слои поверх. */
    val TYPES = setOf("mid16", "cmp13", "oval69", "coax", "tw", "sub")
    /** Сложить несколько пресетов: EQ — сумма; ФВЧ — самый защитный (выше), ФНЧ — самый низкий; бас-буст — сильнейший; уровни — сумма. */
    fun applySet(c: Corner, ids: List<String>) {
        val ps = ids.mapNotNull { id -> all.firstOrNull { it.id == id && it.id != "flat" } }
        if (ps.isEmpty()) { apply(c, all.first { it.id == "flat" }); return }
        val hpP = ps.maxByOrNull { it.hp }!!; c.hp = hpP.hp; c.hpSl = hpP.hpSl
        val lps = ps.filter { it.lp > 0 }; if (lps.isEmpty()) { c.lp = 0.0; c.lpSl = 12 } else { val l = lps.minByOrNull { it.lp }!!; c.lp = l.lp; c.lpSl = l.lpSl }
        for (k in 0 until 10) c.eq[k] = ps.sumOf { it.eq[k] }.coerceIn(-12.0, 12.0)
        val bbP = ps.maxByOrNull { it.bb }!!; c.bb = bbP.bb; c.bbHz = bbP.bbHz
        c.lvl = ps.sumOf { it.lvl }.coerceIn(-12.0, 6.0); c.pre = ps.joinToString(",") { it.id }
    }
    /** Нажатие на пресет: «Ровно» — сбросить; тип динамика — заменить прежний тип; слой — добавить/снять. */
    fun toggle(c: Corner, id: String) {
        if (id == "flat") { applySet(c, emptyList()); return }
        val cur = selected(c).toMutableList()
        if (id in cur) cur.remove(id) else { if (id in TYPES) cur.removeAll { it in TYPES }; cur.add(id) }
        applySet(c, cur)
    }
    /** Что сейчас выбрано (если канал потом правили вручную — ничего). */
    fun selected(c: Corner): List<String> {
        val ids = c.pre.split(',').filter { it.isNotEmpty() }
        if (ids.isEmpty()) return listOfNotNull(match(c)?.takeIf { it != "flat" })
        val t = Corner(); applySet(t, ids)
        return if (t.hp == c.hp && t.lp == c.lp && t.bb == c.bb && t.lvl == c.lvl && (0 until 10).all { kotlin.math.abs(t.eq[it] - c.eq[it]) < 1e-6 }) ids else emptyList()
    }
    /** Какой пресет сейчас стоит на канале (или null — своё). */
    fun match(c: Corner): String? = all.firstOrNull { p -> p.hp == c.hp && p.lp == c.lp && p.bb == c.bb && p.lvl == c.lvl && (0 until 10).all { kotlin.math.abs(p.eq[it] - c.eq[it]) < 1e-6 } }?.id
}

/** Файлы AutoEQ (autoeq.app): «GraphicEQ: 20 -1.2; 21 -1.3; …» или ParametricEQ («Preamp: -6 dB», «Filter 1: ON PK Fc 105 Hz Gain 5.8 dB Q 0.70»).
 *  Итог — 31 полоса (ISO), с предусилением файла: кривая уходит «в минус», как её задумал AutoEQ (без перегруза). */
object AutoEq {
    fun parse(text: String): DoubleArray? {
        val t = text.replace(',', '.')
        Regex("""GraphicEQ:\s*(.+)""", RegexOption.IGNORE_CASE).find(t)?.let { m ->
            val pts = m.groupValues[1].split(';').mapNotNull { s -> val a = s.trim().split(Regex("\\s+")); if (a.size >= 2) a[0].toDoubleOrNull()?.let { f -> a[1].toDoubleOrNull()?.let { g -> f to g } } else null }.filter { it.first > 0 }.sortedBy { it.first }
            if (pts.size < 2) return null
            val fx = pts.map { it.first }.toDoubleArray(); val gy = pts.map { it.second }.toDoubleArray()
            return DoubleArray(31) { Params.interpLog(fx, gy, ISO31[it]).coerceIn(-24.0, 24.0) } }
        val (pre, fl) = parametric(t) ?: return null
        return curve(pre, fl)
    }
    /** Фильтр AutoEQ: тип (P пик, L полка низа, H полка верха), частота, усиление, добротность. */
    class F(val type: Char, val fc: Double, val g: Double, val q: Double)
    /** ParametricEQ.txt → предусиление и фильтры (null — не тот файл). */
    fun parametric(text: String): Pair<Double, List<F>>? {
        val t = text.replace(',', '.')
        val pre = Regex("""Preamp:\s*(-?[0-9.]+)""", RegexOption.IGNORE_CASE).find(t)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
        val fl = Regex("""Filter\s*\d*:\s*ON\s+(PK|PEQ|LSC|LS|HSC|HS)\s+Fc\s+([0-9.]+)\s*Hz\s+Gain\s+(-?[0-9.]+)\s*dB(?:\s+Q\s+([0-9.]+))?""", RegexOption.IGNORE_CASE).findAll(t)
            .map { m -> val ty = m.groupValues[1].uppercase(); F(if (ty.startsWith("L")) 'L' else if (ty.startsWith("H")) 'H' else 'P', m.groupValues[2].toDouble(), m.groupValues[3].toDouble(), m.groupValues[4].toDoubleOrNull() ?: 0.707) }.toList()
        return if (fl.isEmpty()) null else pre to fl
    }
    /** Компактная запись фильтров во встроенной базе: «P105:5.5:0.7;L…;H…». */
    fun unpack(s: String): List<F> = s.split(';').mapNotNull { p -> if (p.length < 2) null else p.substring(1).split(':').let { a -> if (a.size < 3) null else runCatching { F(p[0], a[0].toDouble(), a[1].toDouble(), a[2].toDouble()) }.getOrNull() } }
    fun pack(fl: List<F>) = fl.joinToString(";") { "${it.type}${it.fc}:${it.g}:${it.q}" }
    /** 31 полоса (ISO) с предусилением — как её задумал AutoEQ. */
    fun curve(pre: Double, fl: List<F>, fs: Double = 48000.0) = DoubleArray(31) { b -> var db = pre
        for (x in fl) db += biquadDb(when (x.type) { 'L' -> "LSC"; 'H' -> "HSC"; else -> "PK" }, x.fc, x.g, x.q, ISO31[b], fs)
        db.coerceIn(-24.0, 24.0) }
    /** АЧХ фильтра RBJ (пик / полки) на частоте f, дБ. */
    private fun biquadDb(type: String, f0: Double, g: Double, q: Double, f: Double, fs: Double): Double {
        val a = Math.pow(10.0, g / 40); val w0 = 2 * Math.PI * f0 / fs; val cw = Math.cos(w0); val sw = Math.sin(w0); val al = sw / (2 * q)
        val (b0, b1, b2, a0, a1, a2) = when (type) {
            "LSC", "LS" -> { val s = 2 * Math.sqrt(a) * al; listOf(a * ((a + 1) - (a - 1) * cw + s), 2 * a * ((a - 1) - (a + 1) * cw), a * ((a + 1) - (a - 1) * cw - s), (a + 1) + (a - 1) * cw + s, -2 * ((a - 1) + (a + 1) * cw), (a + 1) + (a - 1) * cw - s) }
            "HSC", "HS" -> { val s = 2 * Math.sqrt(a) * al; listOf(a * ((a + 1) + (a - 1) * cw + s), -2 * a * ((a - 1) + (a + 1) * cw), a * ((a + 1) + (a - 1) * cw - s), (a + 1) - (a - 1) * cw + s, 2 * ((a - 1) - (a + 1) * cw), (a + 1) - (a - 1) * cw - s) }
            else -> listOf(1 + al * a, -2 * cw, 1 - al * a, 1 + al / a, -2 * cw, 1 - al / a) }
        val w = 2 * Math.PI * f / fs
        fun mag2(c0: Double, c1: Double, c2: Double): Double { val re = c0 + c1 * Math.cos(w) + c2 * Math.cos(2 * w); val im = -c1 * Math.sin(w) - c2 * Math.sin(2 * w); return re * re + im * im }
        return 10 * Math.log10(mag2(b0, b1, b2) / mag2(a0, a1, a2))
    }
    private operator fun <T> List<T>.component6() = this[5]
}
