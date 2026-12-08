package app.carsound

import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Предложения по машине с сайта: сайт знает тип, размер и место каждого динамика — отсюда
 *  • ФВЧ каждого канала по размеру динамика (с сабом — выше, разгружает дверь; без саба — ниже, только защита),
 *  • уровни по расстоянию до слушателя (ближний — тише, сцена не тянет в его сторону).
 * Ничего не меняется само: только кнопкой «Применить».
 */
object Suggest {
    class S(val title: String, val data: String, val why: String, val done: Boolean, val apply: (Params) -> Unit)
    private val CH = arrayOf("FL", "FR", "RL", "RR")
    private val SIZE = mapOf("c10" to "10 см", "c13" to "13 см", "c16" to "16 см", "c20" to "20 см", "o57" to "5×7\"", "o69" to "6×9\"")
    /** ФВЧ по размеру: с сабом / без саба (только защита от низа, который динамик не играет). */
    fun hpFor(size: String, sub: Boolean): Double = when (size) {
        "c10" -> if (sub) 120.0 else 100.0; "c13" -> if (sub) 90.0 else 70.0; "c16", "o57" -> if (sub) 70.0 else 50.0
        "c20", "o69" -> if (sub) 55.0 else 40.0; else -> 0.0 }

    fun list(p: Params): List<S> {
        val all = p.allSpk.ifEmpty { p.siteAll }; if (all.isEmpty() || p.hp()) return emptyList()
        val out = ArrayList<S>()
        val sub = all.any { it.type == "sub" || it.ch == "SB" }
        val rear = p.rearDelays() || p.outCh == 4 || p.matrix4 || p.huDly
        val n = if (rear) 4 else 2
        // 1. фильтры по размеру динамиков
        val hp = DoubleArray(4); val why = ArrayList<String>()
        for (i in 0 until n) { val s = all.filter { it.ch == CH[i] && it.type == "nch" && hpFor(it.size, sub) > 0 }.minByOrNull { hpFor(it.size, sub) } ?: continue
            hp[i] = hpFor(s.size, sub); if (hp[i] > 0) why.add(arrayOf("ПЛ", "ПП", "ЗЛ", "ЗП")[i] + " " + hp[i].roundToInt() + " Гц (" + (SIZE[s.size] ?: s.size) + ")") }
        if (why.isNotEmpty()) {
            val done = (0 until n).all { hp[it] <= 0 || kotlin.math.abs(p.corners[it].hp - hp[it]) < 3 }
            out.add(S(if (sub) "ФВЧ по размеру динамиков (есть саб)" else "ФВЧ по размеру динамиков (саба нет)", why.joinToString(" · "),
                if (sub) "С сабом низ ниже среза играет он — двери не перегружаются и не хрипят." else "Без саба срез низкий — только защита от низа, который динамик всё равно не сыграет.", done) { q ->
                for (i in 0 until n) if (hp[i] > 0) { q.corners[i].hp = hp[i]; q.corners[i].hpSl = 12 } })
        }
        // 2. уровни по расстоянию до слушателя (как в DSP: ближний динамик тише)
        val d = DoubleArray(n) { i -> val s = p.spk[i]; sqrt((s[0] - p.head[0]) * (s[0] - p.head[0]) + (s[1] - p.head[1]) * (s[1] - p.head[1]) + (s[2] - p.head[2]) * (s[2] - p.head[2])) }
        if (d.isNotEmpty() && d.all { it > 0.05 }) {
            val dm = d.max(); val tr = DoubleArray(n) { i -> (20 * log10(d[i] / dm)).coerceIn(-6.0, 0.0).let { (it * 2).roundToInt() / 2.0 } }
            if (tr.any { it <= -0.5 }) {
                val base = (0 until n).maxOf { p.corners[it].db }   // твои уровни не сбрасываем: поправка — от самого громкого канала
                val done = (0 until n).all { kotlin.math.abs((p.corners[it].db - base) - tr[it]) < 0.3 }
                out.add(S("Уровни по расстоянию до тебя", (0 until n).joinToString(" · ") { arrayOf("ПЛ", "ПП", "ЗЛ", "ЗП")[it] + " " + String.format("%+.1f", tr[it]).replace('.', ',') + " дБ" },
                    "Ближний динамик звучит громче — его чуть убавить, тогда сцена встаёт по центру, а не тянет в сторону. Отсчёт — от твоего самого громкого канала.", done) { q ->
                    for (i in 0 until n) q.corners[i].db = base + tr[i] })
            }
        }
        return out
    }
}
