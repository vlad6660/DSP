package app.carsound

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.*

/**
 * Библиотека комнат (импульсов для свёртки) — как база AutoEQ для наушников.
 *  • свои файлы: .wav / .irs (JamesDSP, ViPER4Android) и любые аудио, что умеет Android (flac, ogg…), — папка files/rooms;
 *  • наборы из интернета по ссылкам из списка (встроенный assets/rooms/index.json + свежий с сайта):
 *    качаются по нажатию прямо с сайтов авторов, на условиях авторов (условия показываются у набора).
 */
object RoomLib {
    const val INDEX_URL = "https://dsp-car.vercel.app/rooms/index.json"
    class Room(val key: String, val name: String, val pack: String, val file: File, val ch: Int = 0, val sec: Double = 0.0)
    class Pack(val id: String, val name: String, val about: String, val urls: List<String>, val license: String, val page: String, val skip: List<String>, val sizeMb: Double, val count: Int)
    @Volatile var packs: List<Pack> = emptyList(); private set
    @Volatile var rooms: List<Room> = emptyList(); private set
    @Volatile var error = ""
    private lateinit var app: Context
    fun dir(c: Context) = File(c.filesDir, "rooms").apply { mkdirs() }

    @Synchronized fun load(c: Context) {
        app = c.applicationContext
        val lst = ArrayList<Pack>()
        fun parse(t: String) = runCatching { val a = JSONObject(t).optJSONArray("packs") ?: JSONArray()
            for (i in 0 until a.length()) { val o = a.getJSONObject(i); if (lst.none { it.id == o.optString("id") }) lst.add(Pack(o.optString("id"), o.optString("name"), o.optString("about"),
                (o.optJSONArray("files") ?: JSONArray().put(o.optString("url"))).let { s -> List(s.length()) { s.optString(it) } }.filter { it.startsWith("https://") }, o.optString("license"), o.optString("page"),
                (o.optJSONArray("skip") ?: JSONArray()).let { s -> List(s.length()) { s.optString(it) } }, o.optDouble("mb", 0.0), o.optInt("count", 0))) } }
        runCatching { File(c.filesDir, "rooms_index.json").takeIf { it.exists() }?.readText()?.let { parse(it) } }
        runCatching { c.assets.open("rooms/index.json").bufferedReader().readText().let { parse(it) } }
        packs = lst
        rescan(c)
    }
    /** Все файлы комнат на устройстве: files/rooms/<набор>/<файл>. */
    fun rescan(c: Context) {
        val out = ArrayList<Room>()
        dir(c).listFiles()?.sortedBy { it.name.lowercase() }?.forEach { d ->
            if (d.isDirectory) d.listFiles()?.filter { it.isFile && isAudio(it.name) }?.sortedBy { it.name.lowercase() }?.forEach { f -> out.add(Room("${d.name}/${f.name}", pretty(f.nameWithoutExtension), d.name, f, wavCh(f), wavSec(f))) } }
        rooms = out
    }
    /** «h001_Bedroom_65txts» → «Bedroom»; подчёркивания — пробелы. */
    fun pretty(n: String) = n.replace(Regex("^h\\d{3}_"), "").replace(Regex("_\\d+txts$"), "").replace('_', ' ').trim().ifEmpty { n }
    fun isAudio(n: String) = n.substringAfterLast('.', "").lowercase() in setOf("wav", "irs", "flac", "ogg", "mp3", "m4a", "aif", "aiff")
    fun packName(id: String) = if (id == "user") L.t("Мои файлы") else packs.firstOrNull { it.id == id }?.name ?: id
    fun nameOf(key: String) = rooms.firstOrNull { it.key == key }?.name ?: key.substringAfterLast('/').substringBeforeLast('.')

    // ---------- свёртка: кэш готовых импульсов ----------
    private val cache = HashMap<String, ConvKernel>(); private val loading = HashSet<String>()
    /** Готовая свёртка или null (тогда она грузится в фоне и обработка перестроится сама). */
    /** Спектры импульса комнаты (общие); свёртку со своим состоянием каждая обработка заводит сама. */
    fun kernelFor(key: String, fs: Double = 48000.0): ConvKernel? {
        val ck = "$key@${fs.toInt()}"
        synchronized(cache) { cache[ck]?.let { return it }; if (ck in loading || !::app.isInitialized) return null; loading.add(ck) }
        Thread {
            val r = runCatching { val f = rooms.firstOrNull { it.key == key }?.file ?: File(dir(app), key); ConvKernel(prepare(readAudio(f), fs)) }
            synchronized(cache) { loading.remove(ck); r.getOrNull()?.let { if (cache.size > 6) cache.clear(); cache[ck] = it } }
            r.exceptionOrNull()?.let { error = "${key}: ${it.message}"; Engine.note("Комната $key не загрузилась: ${it.message}") } ?: run { Engine.ver++ }
        }.start()
        return null
    }
    fun forget(key: String) { synchronized(cache) { cache.keys.filter { it.startsWith("$key@") }.forEach { cache.remove(it) } } }

    /** Импульс → к частоте движка, без тишины в начале, не длиннее 4 с, энергия каждого выхода = 1 (уровень задаёт «Микс»). */
    fun prepare(a: Pair<Array<FloatArray>, Int>, fs: Double, maxSec: Double = 4.0): Array<FloatArray> {
        var (ch, sr) = a
        if (ch.size == 3 || ch.size > 4) ch = arrayOf(ch[0], ch[1])
        var x = ch.map { resample(it, sr.toDouble(), fs) }.toTypedArray()
        // начало — первый сэмпл выше −40 дБ от пика (минус 1 мс)
        val pk = x.maxOf { c -> c.maxOfOrNull { abs(it) } ?: 0f }.coerceAtLeast(1e-9f)
        var st = x.minOf { c -> c.indexOfFirst { abs(it) > pk * 0.01f }.let { if (it < 0) c.size else it } }; st = max(0, st - (fs * 0.001).toInt())
        val end = min(x[0].size, st + (maxSec * fs).toInt())
        x = x.map { it.copyOfRange(st, end) }.toTypedArray()
        // хвост гаснет плавно в последние 10 % — без обрыва
        val fade = (x[0].size * 0.1).toInt().coerceAtLeast(1); for (c in x) for (k in 0 until fade) c[c.size - 1 - k] *= (k.toFloat() / fade)
        // энергия: на каждый выход (моно/стерео — канал; истинное стерео — пара ЛЛ+ПЛ / ЛП+ПП) = 1
        fun en(c: FloatArray) = c.sumOf { it.toDouble() * it }
        if (x.size == 4) { val gL = 1.0 / sqrt(max(1e-12, en(x[0]) + en(x[2]))); val gR = 1.0 / sqrt(max(1e-12, en(x[1]) + en(x[3])))
            for (k in x[0].indices) { x[0][k] *= gL.toFloat(); x[2][k] *= gL.toFloat(); x[1][k] *= gR.toFloat(); x[3][k] *= gR.toFloat() } }
        else for (c in x) { val g = (1.0 / sqrt(max(1e-12, en(c)))).toFloat(); for (k in c.indices) c[k] *= g }
        return x
    }
    /** Передискретизация (окно Кайзера ±16 отсчётов) — без «зеркал» и с честным верхом. */
    fun resample(x: FloatArray, from: Double, to: Double): FloatArray {
        if (abs(from - to) < 1) return x
        val r = to / from; val n = (x.size * r).toInt(); val y = FloatArray(n); val cut = min(1.0, r) * 0.95; val W = 16
        for (i in 0 until n) { val t = i / r; val c = floor(t).toInt(); var s = 0.0
            for (k in c - W + 1..c + W) { if (k < 0 || k >= x.size) continue; val d = t - k; val sinc = if (abs(d) < 1e-9) 1.0 else sin(PI * d * cut) / (PI * d * cut)
                val w = 0.42 + 0.5 * cos(PI * d / W) + 0.08 * cos(2 * PI * d / W); s += x[k] * cut * sinc * w }
            y[i] = s.toFloat() }
        return y
    }

    // ---------- чтение аудио ----------
    /** WAV/IRS (PCM 8/16/24/32, float 32/64; любые каналы) — сами; остальное — через декодер Android. */
    fun readAudio(f: File): Pair<Array<FloatArray>, Int> = readWav(f.readBytes()) ?: decodeAndroid(f) ?: error(L.t("формат не поддерживается"))
    fun readWav(b: ByteArray): Pair<Array<FloatArray>, Int>? {
        if (b.size < 44 || String(b, 0, 4, Charsets.ISO_8859_1) != "RIFF" || String(b, 8, 4, Charsets.ISO_8859_1) != "WAVE") return null
        fun u16(o: Int) = (b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8)
        fun u32(o: Int) = u16(o).toLong() or (u16(o + 2).toLong() shl 16)
        var p = 12; var fmt = 1; var ch = 1; var sr = 48000; var bits = 16; var data = -1; var dlen = 0
        while (p + 8 <= b.size) { val id = String(b, p, 4, Charsets.ISO_8859_1); val sz = u32(p + 4).toInt().let { if (it < 0) b.size - p - 8 else it }
            if (id == "fmt ") { fmt = u16(p + 8); ch = u16(p + 10); sr = u32(p + 12).toInt(); bits = u16(p + 22); if (fmt == 0xFFFE && sz >= 40) fmt = u16(p + 32) }
            if (id == "data") { data = p + 8; dlen = min(sz, b.size - data); break }
            p += 8 + sz + (sz and 1) }
        if (data < 0 || ch < 1 || ch > 16 || sr < 4000) return null
        val bps = bits / 8; val frames = dlen / (bps * ch); if (frames <= 0) return null
        val out = Array(ch) { FloatArray(frames) }
        for (i in 0 until frames) for (c in 0 until ch) { val o = data + (i * ch + c) * bps
            out[c][i] = when {
                fmt == 3 && bits == 32 -> java.lang.Float.intBitsToFloat(u32(o).toInt())
                fmt == 3 && bits == 64 -> java.lang.Double.longBitsToDouble(u32(o) or (u32(o + 4) shl 32)).toFloat()
                bits == 8 -> ((b[o].toInt() and 255) - 128) / 128f
                bits == 16 -> u16(o).toShort() / 32768f
                bits == 24 -> (((b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8) or (b[o + 2].toInt() shl 16))) / 8388608f
                bits == 32 -> u32(o).toInt() / 2147483648f
                else -> 0f } }
        return out to sr
    }
    private fun decodeAndroid(f: File): Pair<Array<FloatArray>, Int>? = runCatching {
        val ex = android.media.MediaExtractor(); ex.setDataSource(f.absolutePath)
        val ti = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        ex.selectTrack(ti); val fmt = ex.getTrackFormat(ti); val mime = fmt.getString(android.media.MediaFormat.KEY_MIME)!!
        val dec = android.media.MediaCodec.createDecoderByType(mime); dec.configure(fmt, null, null, 0); dec.start()
        var ch = fmt.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT); var sr = fmt.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE)
        val pcm = java.io.ByteArrayOutputStream(); val info = android.media.MediaCodec.BufferInfo(); var eosIn = false; var eosOut = false; var guard = 0
        while (!eosOut && guard++ < 200000) {
            if (!eosIn) { val ii = dec.dequeueInputBuffer(5000); if (ii >= 0) { val bb = dec.getInputBuffer(ii)!!; val n = ex.readSampleData(bb, 0); if (n < 0) { dec.queueInputBuffer(ii, 0, 0, 0, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM); eosIn = true } else { dec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0); ex.advance() } } }
            val oi = dec.dequeueOutputBuffer(info, 5000)
            if (oi >= 0) { val ob = dec.getOutputBuffer(oi)!!; val tmp = ByteArray(info.size); ob.get(tmp); pcm.write(tmp); dec.releaseOutputBuffer(oi, false); if (info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) eosOut = true; if (pcm.size() > 60_000_000) break }
            else if (oi == android.media.MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { dec.outputFormat.let { ch = it.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT); sr = it.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE) } } }
        dec.stop(); dec.release(); ex.release()
        val by = pcm.toByteArray(); val fr = by.size / 2 / ch; val out = Array(ch) { FloatArray(fr) }
        for (i in 0 until fr) for (c in 0 until ch) { val o = (i * ch + c) * 2; out[c][i] = ((by[o].toInt() and 255) or (by[o + 1].toInt() shl 8)).toShort() / 32768f }
        out to sr }.getOrNull()
    private fun wavCh(f: File) = runCatching { f.inputStream().use { s -> val h = ByteArray(64); s.read(h); if (String(h, 0, 4, Charsets.ISO_8859_1) == "RIFF") (h[22].toInt() and 255) else 0 } }.getOrDefault(0)
    private fun wavSec(f: File) = runCatching { f.inputStream().use { s -> val h = ByteArray(64); s.read(h); if (String(h, 0, 4, Charsets.ISO_8859_1) != "RIFF") 0.0 else { val ch = h[22].toInt() and 255; val sr = (h[24].toInt() and 255) or ((h[25].toInt() and 255) shl 8) or ((h[26].toInt() and 255) shl 16); val bits = h[34].toInt() and 255
        if (ch == 0 || sr == 0 || bits == 0) 0.0 else (f.length() - 44).toDouble() / (ch * bits / 8) / sr } } }.getOrDefault(0.0)

    // ---------- свои файлы и наборы ----------
    /** Добавить свой файл (из «Открыть…»): копия в files/rooms/<набор>/. */
    fun importFile(c: Context, name: String, bytes: ByteArray, pack: String = "user"): String {
        val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifEmpty { "room.wav" }
        val d = File(dir(c), pack).apply { mkdirs() }; val f = File(d, safe); f.writeBytes(bytes); rescan(c); return "$pack/$safe"
    }
    fun delete(c: Context, key: String): Boolean { forget(key); val ok = File(dir(c), key).delete(); rescan(c); return ok }
    fun deletePack(c: Context, id: String): Boolean { rooms.filter { it.pack == id }.forEach { forget(it.key) }; val ok = File(dir(c), id).deleteRecursively(); rescan(c); return ok }
    fun installed(id: String) = rooms.any { it.pack == id }

    private fun get(url: String, limit: Int): ByteArray {
        var u = url; var hops = 0
        while (true) { val cn = URL(u).openConnection() as HttpURLConnection
            cn.connectTimeout = 15000; cn.readTimeout = 30000; cn.instanceFollowRedirects = false; cn.setRequestProperty("User-Agent", "DSP-app")
            try { val code = cn.responseCode
                if (code in 300..399 && hops++ < 5) { u = URL(URL(u), cn.getHeaderField("Location")).toString(); continue }
                if (code != 200) error("HTTP $code")
                return cn.inputStream.use { s -> val o = java.io.ByteArrayOutputStream(); val b = ByteArray(65536); var t = 0
                    while (t < limit) { val r = s.read(b, 0, min(b.size, limit - t)); if (r < 0) break; o.write(b, 0, r); t += r }; o.toByteArray() }
            } finally { cn.disconnect() } }
    }
    /** Свежий список наборов с сайта (появляются новые — без обновления приложения). */
    fun refresh(c: Context, done: (Int?) -> Unit) = Thread { val r = runCatching { val t = String(get(INDEX_URL, 1_000_000)); JSONObject(t); File(c.filesDir, "rooms_index.json").writeText(t); load(c); packs.size }.getOrNull(); done(r) }.start()
    /** Скачать набор с сайта автора и разложить файлы (zip или одиночный файл). */
    fun download(c: Context, p: Pack, progress: (String) -> Unit, done: (Int?) -> Unit) = Thread {
        val r = runCatching {
            progress(L.t("Качаю…") + " ${p.sizeMb.let { if (it > 0) String.format("%.0f", it) + " МБ" else "" }}")
            val d = File(dir(c), p.id).apply { mkdirs() }; var n = 0
            for ((ui, url) in p.urls.withIndex()) { if (p.urls.size > 1) progress(L.t("Качаю…") + " ${ui + 1}/${p.urls.size}")
            val data = get(url, 200_000_000)
            if (url.endsWith(".zip", true) || (data.size > 4 && data[0] == 'P'.code.toByte() && data[1] == 'K'.code.toByte())) {
                java.util.zip.ZipInputStream(data.inputStream()).use { z -> var e = z.nextEntry
                    while (e != null) { val nm = e.name.substringAfterLast('/')
                        if (!e.isDirectory && isAudio(nm) && p.skip.none { nm.contains(it, true) }) { File(d, nm).writeBytes(z.readBytes()); n++ }
                        if (!e.isDirectory && nm.lowercase().startsWith("license")) File(d, "LICENSE.txt").writeBytes(z.readBytes())
                        e = z.nextEntry } } }
            else { File(d, java.net.URLDecoder.decode(url.substringAfterLast('/').substringBefore('?'), "UTF-8")).writeBytes(data); n++ } }
            File(d, "SOURCE.txt").writeText("${p.name}\n${p.page}\n${p.license}\n")
            rescan(c); n }.onFailure { error = it.message ?: "" }.getOrNull()
        done(r)
    }.start()
}
