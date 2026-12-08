package app.carsound

import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

/**
 * Звук YouTube Music: только дорожка звука (без видео), лучшая из доступных — Opus ~160 кбит/с, 48 кГц (itag 251), иначе AAC 128 (140).
 * Ссылку даёт свой «клиент плеера» (несколько на выбор — если YouTube закроет один, берётся следующий; удачный запоминается).
 * Файл качается кусками (как браузер) и сразу пишется на диск: трек играет с первых ~256 КБ, перемотка — с нужного места,
 * а целиком скачанный трек лежит в кэше — второй раз и следующий по очереди играют без сети (в машине связь пропадает).
 */
object YtStream {
    class Client(val id: String, val name: String, val ver: String, val ua: String, val num: Int, val extra: Map<String, Any> = emptyMap())
    /** Клиенты по порядку. Без «JS-плеера» и PO-токенов: прямые ссылки. */
    val clients = listOf(
        Client("vision", "VISIONOS", "1.02", "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15", 101,
            mapOf("deviceMake" to "Apple", "deviceModel" to "RealityDevice17,1", "osName" to "visionOS", "osVersion" to "26.5.23O471")),
        Client("vr", "ANDROID_VR", "1.43.32", "com.google.android.apps.youtube.vr.oculus/1.43.32 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip", 28,
            mapOf("deviceMake" to "Oculus", "deviceModel" to "Quest 3", "androidSdkVersion" to 32, "osName" to "Android", "osVersion" to "12L")),
        Client("vr65", "ANDROID_VR", "1.65.10", "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip", 28,
            mapOf("deviceMake" to "Oculus", "deviceModel" to "Quest 3", "androidSdkVersion" to 32, "osName" to "Android", "osVersion" to "12L")))
    @Volatile var good = ""   // клиент, который сработал последним, — первым

    class Info(val id: String, @Volatile var url: String, val itag: Int, val mime: String, val size: Long, val durMs: Long, val loud: Double?, val ua: String, val client: String) {
        val ext get() = if (mime.contains("webm")) "webm" else "m4a"
    }
    /** Громкость треков (LKFS от YouTube) — для «Одинаковой громкости»; живёт и для кэшированных. */
    val loud = java.util.concurrent.ConcurrentHashMap<String, Double>()
    @Volatile var lastErr = ""
    /** Для тестов: подмена ответа player. */
    @Volatile var fakePlayer: ((Client, String) -> JSONObject)? = null

    fun player(c: Client, id: String): JSONObject {
        val cl = JSONObject().put("clientName", c.name).put("clientVersion", c.ver).put("hl", Ytm.hl).put("gl", Ytm.gl).put("userAgent", c.ua)
        for ((k, v) in c.extra) cl.put(k, v)
        if (Ytm.visitor.isNotEmpty()) cl.put("visitorData", Ytm.visitor)
        val body = JSONObject().put("context", JSONObject().put("client", cl)).put("videoId", id).put("contentCheckOk", true).put("racyCheckOk", true)
        fakePlayer?.let { return it(c, id) }
        val h = YtNet.open(URL("https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false"))
        try {
            h.requestMethod = "POST"; h.doOutput = true; h.connectTimeout = 12000; h.readTimeout = 15000
            h.setRequestProperty("Content-Type", "application/json"); h.setRequestProperty("User-Agent", c.ua)
            h.setRequestProperty("X-YouTube-Client-Name", c.num.toString()); h.setRequestProperty("X-YouTube-Client-Version", c.ver)
            if (Ytm.visitor.isNotEmpty()) h.setRequestProperty("X-Goog-Visitor-Id", Ytm.visitor)
            h.outputStream.use { it.write(body.toString().toByteArray()) }
            if (h.responseCode !in 200..299) throw java.io.IOException("player HTTP ${h.responseCode}")
            return JSONObject(h.inputStream.use { it.readBytes().toString(Charsets.UTF_8) })
        } finally { h.disconnect() }
    }

    /** Лучшая дорожка звука с прямой ссылкой. Opus 251 — лучше AAC 140 при той же скорости (полоса до 20 кГц, 48 кГц как у магнитол). */
    fun pick(d: JSONObject, id: String, c: Client): Info? {
        val fs = Ytm.objs(Ytm.arr(d, "streamingData", "adaptiveFormats")).filter { it.optString("mimeType").startsWith("audio/") && it.optString("url").isNotEmpty() }
        if (fs.isEmpty()) return null
        val rank = listOf(251, 140, 250, 249, 139)
        val f = fs.minByOrNull { f -> val i = rank.indexOf(f.optInt("itag")); if (i < 0) 100 - f.optInt("bitrate") / 100000 else i } ?: return null
        val dur = Ytm.str(d, "videoDetails", "lengthSeconds").toLongOrNull()?.times(1000) ?: f.optString("approxDurationMs").toLongOrNull() ?: 0L
        val ac = Ytm.obj(d, "playerConfig", "audioConfig")
        val lk = ac?.optDouble("trackAbsoluteLoudnessLkfs", Double.NaN)?.takeIf { !it.isNaN() } ?: ac?.optDouble("perceptualLoudnessDb", Double.NaN)?.takeIf { !it.isNaN() }
        val size = f.optString("contentLength").toLongOrNull() ?: 0L
        return Info(id, f.getString("url"), f.optInt("itag"), f.optString("mimeType"), size, dur, lk, c.ua, c.id)
    }

    /** Ссылка на звук трека: клиенты по очереди, каждая проверяется первым куском (403 — следующий клиент). */
    fun resolve(id: String): Info {
        val order = clients.sortedBy { if (it.id == good) 0 else 1 }
        val errs = ArrayList<String>()
        for (c in order) {
            val d = runCatching { player(c, id) }.getOrElse { errs.add("${c.id}: ${it.message}"); null } ?: continue
            val st = Ytm.str(d, "playabilityStatus", "status")
            if (st != "OK") { errs.add("${c.id}: $st ${Ytm.str(d, "playabilityStatus", "reason")}"); continue }
            Ytm.str(d, "streamingData", "hlsManifestUrl").takeIf { it.isNotEmpty() }?.let { hls[id] = it to c.ua }
            val inf = pick(d, id, c) ?: run { errs.add("${c.id}: нет звука"); null } ?: continue
            if (fakePlayer == null) { val ok = runCatching { probe(inf) }.getOrElse { errs.add("${c.id}: ${it.message}"); false }; if (!ok) continue }
            good = c.id; inf.loud?.let { loud[id] = it }; return inf
        }
        lastErr = errs.joinToString("; ")
        throw java.io.IOException(if (errs.any { it.contains("LOGIN_REQUIRED") || it.contains("UNPLAYABLE") }) "YouTube не отдаёт этот трек" else "Нет ссылки на звук")
    }
    /** Запасной путь: звук из HLS (AAC 128, кусками по ~5 с) — у него свои правила доступа. Качается целиком в файл .ts. */
    private val hls = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String>>()
    fun get(url: String, ua: String): InputStream { var u = URL(url); var n = 0
        while (true) { val h = YtNet.open(u)
            h.instanceFollowRedirects = false; h.connectTimeout = 12000; h.readTimeout = 20000; h.setRequestProperty("User-Agent", ua)
            val code = h.responseCode
            if (code in 300..399 && n++ < 5) { val loc = h.getHeaderField("Location"); h.disconnect(); if (loc == null) throw java.io.IOException("redirect"); u = URL(u, loc); continue }
            if (code !in 200..299) { h.disconnect(); throw java.io.IOException("HTTP $code") }
            return object : java.io.FilterInputStream(h.inputStream) { override fun close() { runCatching { super.close() }; h.disconnect() } } } }
    fun hlsFile(id: String, stop: () -> Boolean = { false }): File {
        val (master, ua) = hls[id] ?: throw java.io.IOException("нет HLS")
        val m = get(master, ua).use { it.readBytes().toString(Charsets.UTF_8) }
        // дорожки звука: itag 234 (AAC 128) лучше 233 (48)
        val aud = m.lines().filter { it.startsWith("#EXT-X-MEDIA") && it.contains("TYPE=AUDIO") }.mapNotNull { Regex("URI=\"([^\"]+)\"").find(it)?.groupValues?.get(1) }
        val pl = aud.maxByOrNull { Regex("itag/(\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull() ?: 0 } ?: throw java.io.IOException("в HLS нет звука")
        val segs = get(pl, ua).use { it.readBytes().toString(Charsets.UTF_8) }.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        if (segs.isEmpty()) throw java.io.IOException("пустой HLS")
        val d = dir ?: throw java.io.IOException("нет кэша"); val part = File(d, "$id.234.aac.part")
        // куски — по 4 сразу (по одному ~13 с на трек, так ~3 с); у каждого впереди метка ID3 — убираем, остаётся чистый AAC (ADTS)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        try {
            val jobs = segs.map { sg -> pool.submit(java.util.concurrent.Callable {
                var e: Throwable? = null
                for (t in 1..3) { if (stop()) throw java.io.IOException("остановлено"); try { return@Callable get(URL(URL(pl), sg).toString(), ua).use { it.readBytes() } } catch (x: Throwable) { e = x; Thread.sleep(300L * t) } }
                throw java.io.IOException("HLS: ${e?.message}") }) }
            part.outputStream().use { o -> for (j in jobs) { val b = j.get(60, java.util.concurrent.TimeUnit.SECONDS); val skip = id3Len(b); o.write(b, skip, b.size - skip) } }
        } catch (e: Throwable) { part.delete(); throw if (e is java.util.concurrent.ExecutionException) (e.cause ?: e) else e } finally { pool.shutdownNow() }
        val f = File(d, "$id.234.aac"); part.renameTo(f); trim(); return f
    }
    /** Длина метки ID3v2 в начале куска (10 байт + размер), иначе 0. */
    fun id3Len(b: ByteArray): Int { if (b.size < 10 || b[0] != 'I'.code.toByte() || b[1] != 'D'.code.toByte() || b[2] != '3'.code.toByte()) return 0
        val sz = ((b[6].toInt() and 0x7f) shl 21) or ((b[7].toInt() and 0x7f) shl 14) or ((b[8].toInt() and 0x7f) shl 7) or (b[9].toInt() and 0x7f)
        return minOf(b.size, 10 + sz + (if (b[5].toInt() and 0x10 != 0) 10 else 0)) }
    private fun probe(inf: Info): Boolean { open(inf, 0, 1023).use { it.read() }; return true }
    /** Кусок файла a..b (включительно): так YouTube отдаёт быстро и без ограничения скорости. */
    fun open(inf: Info, a: Long, b: Long): InputStream {
        var u = URL(inf.url + "&range=$a-$b"); var n = 0
        while (true) {
            val h = YtNet.open(u)
            h.instanceFollowRedirects = false; h.connectTimeout = 12000; h.readTimeout = 20000; h.setRequestProperty("User-Agent", inf.ua)
            val code = try { h.responseCode } catch (e: java.io.IOException) { YtNet.failed(e); throw e }
            if (code in 300..399 && n++ < 5) { val loc = h.getHeaderField("Location"); h.disconnect(); if (loc == null) throw java.io.IOException("redirect"); u = URL(u, loc); continue }
            if (code == 403 || code == 410) { h.disconnect(); throw Forbidden(code) }
            if (code !in 200..299) { h.disconnect(); throw java.io.IOException("HTTP $code") }
            return object : java.io.FilterInputStream(h.inputStream) { override fun close() { runCatching { super.close() }; h.disconnect() } }
        }
    }
    class Forbidden(code: Int) : java.io.IOException("HTTP $code")

    // ---------------- кэш ----------------
    @Volatile var dir: File? = null
    @Volatile var limitMb = 600
    fun cached(id: String): File? = dir?.listFiles()?.firstOrNull { it.name.startsWith("$id.") && !it.name.endsWith(".part") && it.length() > 0 }
    fun cacheMb(): Long = (dir?.listFiles()?.sumOf { it.length() } ?: 0L) / 1_048_576
    fun clearCache() { dir?.listFiles()?.forEach { if (!busy.containsKey(it.name.substringBefore('.'))) it.delete() } }
    /** Старые треки — вон, пока кэш больше лимита (последние сыгранные остаются). */
    fun trim() { val d = dir ?: return; val fs = d.listFiles()?.filter { !it.name.endsWith(".part") }?.sortedBy { it.lastModified() } ?: return
        var total = fs.sumOf { it.length() }; val lim = limitMb * 1_048_576L
        for (f in fs) { if (total <= lim) break; if (busy.containsKey(f.name.substringBefore('.'))) continue; total -= f.length(); f.delete() } }
    private val busy = java.util.concurrent.ConcurrentHashMap<String, Chunked>()

    /** Источник для плеера: из кэша (файл) или качается кусками. */
    fun source(id: String): Any {
        cached(id)?.let { it.setLastModified(System.currentTimeMillis()); return it }
        busy[id]?.takeIf { !it.failed }?.let { it.users.incrementAndGet(); return it }
        val inf = try { resolve(id) } catch (e: java.io.IOException) { if (hls.containsKey(id)) return hlsFile(id) else throw e }
        val d = dir ?: throw java.io.IOException("нет кэша")
        if (inf.size <= 0) throw java.io.IOException("размер неизвестен")
        val part = File(d, "$id.${inf.itag}.${inf.ext}.part")
        val ch = Chunked(part, inf.size, { a, b -> try { open(inf, a, b) } catch (e: Forbidden) { val n = resolve(id); inf.url = n.url; open(inf, a, b) } }) { c ->
            busy.remove(id); if (c.complete) { part.renameTo(File(d, "$id.${inf.itag}.${inf.ext}")); trim(); next?.let { n -> next = null; prefetch(n) } } else part.delete() }
        busy[id] = ch; ch.start(); return ch
    }
    /** После того как текущий докачается — заранее скачать следующий трек очереди. */
    @Volatile var next: String? = null
    fun prefetch(id: String) {
        if (cached(id) != null || busy.containsKey(id)) return
        if (busy.isNotEmpty()) { next = id; return }
        Thread({ runCatching { val s = source(id); if (s is Chunked) { s.background = true; s.release() } } }, "cs-ytpre").start()
    }

    /**
     * Файл, который качается кусками в фоне. readAt ждёт нужный кусок (перемотка переводит закачку туда), остальное
     * докачивается по порядку. Никаких Android-классов — проверяется на компьютере.
     */
    class Chunked(val file: File, val size: Long, val fetch: (Long, Long) -> InputStream, val done: (Chunked) -> Unit) {
        companion object { const val CH = 256 * 1024 }
        private val n = ((size + CH - 1) / CH).toInt()
        private val have = BooleanArray(n)
        private val raf = RandomAccessFile(file, "rw").apply { setLength(size) }
        private val lock = Object()
        @Volatile private var want = 0
        @Volatile var failed = false; private set
        @Volatile var complete = false; private set
        @Volatile var closed = false; private set
        /** Закрыли, но докачать до конца (предзагрузка / почти докачанный). */
        @Volatile var background = false
        val users = java.util.concurrent.atomic.AtomicInteger(1)
        @Volatile var got = 0; private set
        @Volatile var err = ""
        private var th: Thread? = null
        fun start() { th = Thread({ run() }, "cs-ytdl").apply { isDaemon = true; start() } }
        private fun nextMissing(): Int { synchronized(lock) {
            for (i in want until n) if (!have[i]) return i
            for (i in 0 until want) if (!have[i]) return i
            return -1 } }
        private fun run() {
            var first = true; var fails = 0
            try {
                while (!closed || background) {
                    val c = nextMissing(); if (c < 0) break
                    // сначала маленький кусок (быстрый старт), потом по 1 МБ
                    var k = 1; if (!first) synchronized(lock) { while (k < 4 && c + k < n && !have[c + k]) k++ }
                    val a = c.toLong() * CH; val b = minOf(size, (c + k).toLong() * CH) - 1
                    try {
                        fetch(a, b).use { ins ->
                            val buf = ByteArray(64 * 1024); var pos = a; var i = c
                            while (pos <= b) {
                                val r = ins.read(buf, 0, minOf(buf.size.toLong(), b - pos + 1).toInt()); if (r < 0) throw java.io.EOFException("оборвалось")
                                synchronized(lock) { raf.seek(pos); raf.write(buf, 0, r) }; pos += r
                                // кусок записан целиком — его можно читать (не ждём весь мегабайт)
                                while (i < c + k && pos >= minOf(size, (i + 1).toLong() * CH)) { synchronized(lock) { if (!have[i]) { have[i] = true; got++ }; lock.notifyAll() }; i++ }
                                if (closed && !background) return
                            }
                        }
                        first = false; fails = 0
                    } catch (e: Throwable) {
                        if (closed && !background) return
                        err = e.message ?: e.javaClass.simpleName
                        if (++fails > 4) { failed = true; synchronized(lock) { lock.notifyAll() }; return }
                        Thread.sleep(400L * fails)
                    }
                }
                complete = got >= n
            } finally {
                synchronized(lock) { lock.notifyAll() }
                runCatching { synchronized(lock) { raf.close() } }
                done(this)
            }
        }
        /** Как MediaDataSource.readAt: ждёт кусок, отдаёт сколько есть подряд. */
        fun readAt(pos: Long, buf: ByteArray, off: Int, len: Int, cancel: () -> Boolean = { false }): Int {
            if (pos >= size) return -1; if (len == 0) return 0
            val c = (pos / CH).toInt()
            synchronized(lock) {
                if (!have[c]) { want = c; val t0 = System.currentTimeMillis()
                    while (!have[c]) { if (failed) throw java.io.IOException("нет связи: $err"); if (closed && !background || cancel()) return -1
                        if (System.currentTimeMillis() - t0 > 30_000) throw java.io.IOException("нет связи (30 с)"); lock.wait(200) } }
                var end = (c + 1).toLong() * CH; var j = c + 1; while (j < n && have[j] && end - pos < len) { end = (j + 1).toLong() * CH; j++ }
                val m = minOf(len.toLong(), minOf(end, size) - pos).toInt()
                if (raf.channel.isOpen) { raf.seek(pos); raf.readFully(buf, off, m) } else RandomAccessFile(finalOrPart(), "r").use { it.seek(pos); it.readFully(buf, off, m) }
                return m
            }
        }
        private fun finalOrPart(): File = if (file.exists()) file else File(file.path.removeSuffix(".part"))
        /** Плеер закрыл трек. Докачан хотя бы на четверть (пауза, дослушали) — докачать в фоне в кэш; иначе (пролистали) — остановить. */
        fun release() { if (users.decrementAndGet() > 0) return; if (!complete && got >= n * 0.25) background = true; closed = true; synchronized(lock) { lock.notifyAll() } }
        fun progress(): Float = if (n == 0) 1f else got.toFloat() / n
    }
}

/** Для MediaExtractor: файл качается кусками (YtStream.Chunked). */
class YtSource(private val ch: YtStream.Chunked) : android.media.MediaDataSource() {
    /** Плеер остановили — ожидание сети прерывается сразу (а не через 30 с). */
    @Volatile var cancel = false
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int = ch.readAt(position, buffer, offset, size) { cancel }
    override fun getSize(): Long = ch.size
    override fun close() { ch.release() }
}
