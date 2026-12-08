package app.carsound

import kotlin.math.*

/**
 * «Звук плоский?»: насколько выход повторяет перепады громкости записи. Каждый блок (~10 мс) — уровень входа и выхода;
 * за окно 2 с — наклон «выход от входа» (1 — динамика как в записи, 0,5 — перепады вдвое меньше: удары, припевы и тихие
 * места сплющены). Так видно и компрессор, и лимитер, и «качели» от баса; эквалайзер наклон почти не меняет.
 * Сглажено ~8 с; только пока играет музыка. Только датчик (Procs.flat*): звук не трогает. Вынесено из Processor.
 */
class FlatWatch(private val fs: Double) {
    private var inE = 0.0
    private var inN = 0
    private var sx = 0.0
    private var sy = 0.0
    private var sxx = 0.0
    private var sxy = 0.0
    private var cnt = 0
    private var limSum = 0.0
    private var compSum = 0.0
    private var bassSum = 0.0
    private var blk = 0
    private var first = true

    /** Энергия входа до всей обработки (стерео, n кадров). */
    fun input(buf: FloatArray, n: Int) {
        var e = 0.0
        var j = 0
        while (j < n * 2) {
            val x = buf[j]
            e += x * x.toDouble()
            j++
        }
        inE += e
        inN += n * 2
    }

    /** Конец блока: энергия выхода oe (ch каналов, n кадров) и сколько сейчас режут лимитер, компрессор, «Бас» (дБ). */
    fun output(oe: Double, n: Int, ch: Int, limDb: Double, compDb: Double, bassDb: Double) {
        val inMs = inE / max(1, inN)
        val outMs = oe / max(1, n * ch)
        inE = 0.0
        inN = 0
        val x = 10 * log10(inMs + 1e-20)
        val y = 10 * log10(outMs * 2.0 / ch + 1e-20)
        if (x > -50 && y > -90 && x.isFinite() && y.isFinite()) {
            sx += x
            sy += y
            sxx += x * x
            sxy += x * y
            cnt++
        }
        limSum += limDb * n
        compSum += compDb * n
        bassSum += bassDb * n
        blk += n
        if (blk < (fs * 2.0).toInt()) return
        val c = cnt.toDouble()
        val vx = sxx - sx * sx / max(1.0, c)
        // во входе есть перепады (> 1 дБ разброса) — есть что сжимать
        if (cnt >= 60 && vx / c > 1.0) {
            val slope = ((sxy - sx * sy / c) / vx).coerceIn(0.0, 1.5)
            val k = if (first) 1.0 else 0.25
            first = false
            Procs.flatDb += (slope - Procs.flatDb) * k
            // ~20 с: свойство записи, а не места в песне
            Procs.flatIn += (sqrt(vx / c) - Procs.flatIn) * (if (k >= 1.0) 1.0 else 0.1)
            // «лимитер режет в среднем» в датчик не идёт: с 1.0.77 строка была в комментарии, и пороги «Звук плоский» (FlatFix)
            // подбирались уже без лимитера. Вернуть её — предупреждение горело на 34 пресетах из 110 вместо 14 («Рэп», «EDM»,
            // «House» — больше половины времени), и казалось, что пережимает компрессор (замер FlatWarn). Свой показатель у лимитера — «срезал».
            Procs.flatComp += (compSum / blk - Procs.flatComp) * k
            Procs.flatBass += (bassSum / blk - Procs.flatBass) * k
            Procs.flatAt = android.os.SystemClock.uptimeMillis()
        }
        sx = 0.0; sy = 0.0; sxx = 0.0; sxy = 0.0; cnt = 0; limSum = 0.0; compSum = 0.0; bassSum = 0.0; blk = 0
    }
}
