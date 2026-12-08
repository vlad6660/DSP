package app.carsound

import android.content.Context
import org.json.JSONObject
import java.io.File
import kotlin.math.*

/**
 * Свёртка-коррекция — как Convolver в JamesDSP и ViPER4Android: ВЕСЬ звук проходит через импульс (.irs / .wav).
 * Так работают импульсы наушников, колонок, «звук как в …» — в отличие от «Комнат», где импульс даёт только отражения поверх звука.
 *  • нормализация по пику АЧХ — импульс ничего не поднимает выше 0 дБ, перегруза от него нет;
 *  • начало, длина, уровень, перекрёстный канал (как «Cross-channel» в ViPER), сухой/мокрый.
 */
class IrCfg {
    var on = false
    var key = ""            // файл из библиотеки (RoomLib.rooms.key)
    var gain = 0.0          // уровень после свёртки, дБ (−12 … +6)
    var len = 0.0           // длина, с (0 — весь импульс, не длиннее 4 с)
    var start = 0.0         // пропустить в начале, мс (после автоматического поиска начала)
    var cross = 0.0         // перекрёстный канал 0…1: часть свёртки другого канала (шире / ровнее в наушниках)
    var mix = 1.0           // доля свёртки: 1 — весь звук через импульс (как JamesDSP), меньше — смесь с исходным
    var norm = "peak"       // peak — по пику АЧХ (без перегруза), energy — по энергии (как «Комнаты»), off — как в файле
    fun active() = on && key.isNotEmpty()
    fun sig() = "$key|${"%.3f".format(java.util.Locale.US, len)}|${"%.1f".format(java.util.Locale.US, start)}|$norm"
    fun toJson(): JSONObject = JSONObject().put("on", on).put("key", key).put("gain", gain).put("len", len).put("start", start).put("cross", cross).put("mix", mix).put("norm", norm)
    fun fromJson(o: JSONObject?) { if (o == null) return; on = o.optBoolean("on", false); key = o.optString("key", ""); gain = o.optDouble("gain", 0.0); len = o.optDouble("len", 0.0)
        start = o.optDouble("start", 0.0); cross = o.optDouble("cross", 0.0); mix = o.optDouble("mix", 1.0); norm = o.optString("norm", "peak") }
    fun copyTo(c: IrCfg) { c.on = on; c.key = key; c.gain = gain; c.len = len; c.start = start; c.cross = cross; c.mix = mix; c.norm = norm }
}

object Ir {
    private val cache = HashMap<String, ConvKernel>(); private val loading = HashSet<String>()
    @Volatile var error = ""
    /** Готовые спектры импульса для настроек или null (грузится в фоне, обработка перестроится сама). Свёртку (состояние) каждая обработка заводит свою. */
    fun kernelFor(c: IrCfg, fs: Double): ConvKernel? {
        val ck = c.sig() + "@" + fs.toInt()
        synchronized(cache) { cache[ck]?.let { return it }; if (ck in loading) return null; loading.add(ck) }
        Thread {
            val r = runCatching { val f = RoomLib.rooms.firstOrNull { it.key == c.key }?.file ?: File(RoomLib.dir(Engine.app), c.key); ConvKernel(prepare(RoomLib.readAudio(f), fs, c)) }
            synchronized(cache) { loading.remove(ck); r.getOrNull()?.let { if (cache.size > 4) cache.clear(); cache[ck] = it } }
            r.exceptionOrNull()?.let { error = "${c.key}: ${it.message}"; Engine.note("Импульс ${c.key} не загрузился: ${it.message}") } ?: run { error = ""; Engine.ver++ }
        }.start()
        return null
    }
    fun forget(key: String) { synchronized(cache) { cache.keys.filter { it.startsWith("$key|") }.forEach { cache.remove(it) } } }

    /** Импульс для коррекции: к частоте движка, начало — по первому заметному сэмплу (+ «начало»), длина, плавный хвост, нормализация. */
    fun prepare(a: Pair<Array<FloatArray>, Int>, fs: Double, c: IrCfg): Array<FloatArray> {
        var (ch, sr) = a
        if (ch.size == 3 || ch.size > 4) ch = arrayOf(ch[0], ch[1])
        var x = ch.map { RoomLib.resample(it, sr.toDouble(), fs) }.toTypedArray()
        val pk = x.maxOf { s -> s.maxOfOrNull { abs(it) } ?: 0f }.coerceAtLeast(1e-9f)
        var st = x.minOf { s -> s.indexOfFirst { abs(it) > pk * 0.001f }.let { if (it < 0) s.size else it } }
        st = (max(0, st - (fs * 0.0005).toInt()) + (c.start.coerceIn(0.0, 500.0) * 1e-3 * fs).toInt()).coerceAtMost(x[0].size - 1)
        val maxN = ((if (c.len > 0.001) c.len.coerceIn(0.005, 4.0) else 4.0) * fs).toInt()
        val end = min(x[0].size, st + maxN)
        x = x.map { it.copyOfRange(st, end) }.toTypedArray()
        if (c.len > 0.001 || end - st >= maxN) { val fade = (x[0].size * 0.05).toInt().coerceAtLeast(1); for (s in x) for (k in 0 until min(fade, s.size)) s[s.size - 1 - k] *= (k.toFloat() / fade) }
        when (c.norm) {
            "energy" -> { fun en(s: FloatArray) = s.sumOf { it.toDouble() * it }
                for (s in x) { val g = (1.0 / sqrt(max(1e-12, en(s)))).toFloat(); for (k in s.indices) s[k] *= g } }
            "off" -> {}
            else -> { val m = maxMag(x); if (m > 1e-9) { val g = (1.0 / m).toFloat(); for (s in x) for (k in s.indices) s[k] *= g } }
        }
        return x
    }
    /** Самый высокий подъём АЧХ среди выходов (для истинного стерео — сумма пары на выход), линейно. */
    fun maxMag(x: Array<FloatArray>): Double {
        val n0 = x[0].size; var nf = 1; while (nf < n0 * 2) nf = nf shl 1; nf = nf.coerceAtMost(1 shl 18)
        fun spec(s: FloatArray): DoubleArray { val a = DoubleArray(2 * nf); for (k in 0 until min(s.size, nf)) a[2 * k] = s[k].toDouble(); fft(a, nf); return a }
        val outs: List<List<FloatArray>> = when (x.size) { 4 -> listOf(listOf(x[0], x[2]), listOf(x[1], x[3])); else -> x.map { listOf(it) } }
        var m = 0.0
        for (pair in outs) { val sp = pair.map { spec(it) }
            for (k in 0 until nf / 2) { var re = 0.0; var im = 0.0; for (s in sp) { re += s[2 * k]; im += s[2 * k + 1] }; m = max(m, sqrt(re * re + im * im)) } }
        return m
    }
    private fun fft(a: DoubleArray, n: Int) {
        var j = 0; for (i in 1 until n) { var bit = n shr 1; while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }; j = j xor bit
            if (i < j) { var t = a[2 * i]; a[2 * i] = a[2 * j]; a[2 * j] = t; t = a[2 * i + 1]; a[2 * i + 1] = a[2 * j + 1]; a[2 * j + 1] = t } }
        var len = 2; while (len <= n) { val ang = -2 * PI / len; val wr = cos(ang); val wi = sin(ang)
            var i = 0; while (i < n) { var cr = 1.0; var ci = 0.0
                for (k in 0 until len / 2) { val ur = a[2 * (i + k)]; val ui = a[2 * (i + k) + 1]; val vr0 = a[2 * (i + k + len / 2)]; val vi0 = a[2 * (i + k + len / 2) + 1]
                    val vr = vr0 * cr - vi0 * ci; val vi = vr0 * ci + vi0 * cr
                    a[2 * (i + k)] = ur + vr; a[2 * (i + k) + 1] = ui + vi; a[2 * (i + k + len / 2)] = ur - vr; a[2 * (i + k + len / 2) + 1] = ui - vi
                    val nr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = nr }
                i += len }
            len = len shl 1 } }

    /** Сведения о файле: каналы, частота, длина, размер. */
    class Info(val ch: Int, val sr: Int, val sec: Double, val bytes: Long)
    private val infoCache = HashMap<String, Info>()
    fun info(f: File): Info? { val k = f.absolutePath + "@" + f.length() + "@" + f.lastModified()
        synchronized(infoCache) { infoCache[k]?.let { return it } }
        val r = runCatching { f.inputStream().use { s -> val h = ByteArray(4096); val n = s.read(h); if (n < 44 || String(h, 0, 4, Charsets.ISO_8859_1) != "RIFF") return@runCatching null
            fun u16(o: Int) = (h[o].toInt() and 255) or ((h[o + 1].toInt() and 255) shl 8)
            fun u32(o: Int) = u16(o).toLong() or (u16(o + 2).toLong() shl 16)
            var p = 12; var ch = 0; var sr = 0; var bits = 0; var dlen = 0L
            while (p + 8 <= n) { val id = String(h, p, 4, Charsets.ISO_8859_1); val sz = u32(p + 4)
                if (id == "fmt ") { ch = u16(p + 10); sr = u32(p + 12).toInt(); bits = u16(p + 22) }
                if (id == "data") { dlen = min(sz, f.length() - p - 8); break }
                p += 8 + sz.toInt() + (sz.toInt() and 1) }
            if (ch == 0 || sr == 0 || bits == 0) null else Info(ch, sr, dlen.toDouble() / (ch * bits / 8) / sr, f.length()) } }.getOrNull()
        val out = r ?: Info(0, 0, 0.0, f.length())
        synchronized(infoCache) { infoCache[k] = out }; return out }
}
