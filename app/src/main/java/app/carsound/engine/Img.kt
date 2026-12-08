package app.carsound

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.ImageView
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Обложки из сети (онлайн-плеер): в памяти и на диске (кэш до ~80 МБ), загрузка в фоне по 4 сразу. Квадрат — обрезка по центру (у клипов 16:9). */
object Img {
    // память под обложки — по размеру кучи (1/6, не больше 64 МБ): раньше 28 МБ хватало на ~38 крупных обложек, и при каждом
    // открытии вкладки они заново читались с диска (пустые квадраты, потом проявлялись)
    private val mem = object : android.util.LruCache<String, Bitmap>(minOf(64L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 6).toInt().coerceAtLeast(16 * 1024 * 1024)) { override fun sizeOf(k: String, b: Bitmap) = b.byteCount }
    private val pool = java.util.concurrent.Executors.newFixedThreadPool(4) { r -> Thread(r, "cs-img").apply { priority = Thread.MIN_PRIORITY; isDaemon = true } }
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val wait = HashMap<String, MutableList<(Bitmap?) -> Unit>>()
    private val bad = java.util.Collections.synchronizedSet(HashSet<String>())
    @Volatile var dir: File? = null
    private fun key(url: String, px: Int, sq: Boolean) = "$px|$sq|$url"
    private fun file(url: String): File? { val d = dir ?: return null
        val h = java.security.MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }; return File(d, h) }

    /** Есть в памяти — сразу; нет — null, загрузка в фоне и cb в главном потоке. */
    fun get(url: String, px: Int, square: Boolean = true, cb: ((Bitmap?) -> Unit)? = null): Bitmap? {
        if (url.isEmpty()) return null
        val k = key(url, px, square); mem.get(k)?.let { return it }; if (bad.contains(k)) return null
        synchronized(wait) { val l = wait[k]; if (l != null) { if (cb != null) l.add(cb); return null }; wait[k] = if (cb != null) mutableListOf(cb) else mutableListOf() }
        pool.execute {
            val b = runCatching { load(url, px, square) }.getOrNull()
            if (b != null) mem.put(k, b) else bad.add(k)
            val cbs = synchronized(wait) { wait.remove(k) } ?: mutableListOf()
            if (cbs.isNotEmpty()) main.post { cbs.forEach { runCatching { it(b) } } }
        }
        return null
    }
    /** В ImageView: пока грузится — пусто (под ним заглушка), пришло — плавно. Прокрутка списка не путает картинки (по tag). */
    fun into(iv: ImageView, url: String, px: Int, square: Boolean = true) {
        iv.tag = url
        val b = get(url, px, square) { bm -> if (iv.tag == url && bm != null) { iv.setImageBitmap(bm); iv.alpha = 0f; iv.animate().alpha(1f).setDuration(160).start() } }
        if (b != null) { iv.setImageBitmap(b); iv.alpha = 1f } else iv.setImageDrawable(null)
    }
    private fun bytes(url: String): ByteArray {
        file(url)?.takeIf { it.exists() && it.length() > 0 }?.let { it.setLastModified(System.currentTimeMillis()); return it.readBytes() }
        val c = YtNet.open(URL(url))
        try { c.connectTimeout = 10000; c.readTimeout = 15000; c.setRequestProperty("User-Agent", Ytm.UA)
            if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}")
            val b = c.inputStream.use { it.readBytes() }
            file(url)?.let { f -> runCatching { f.parentFile?.mkdirs(); f.writeBytes(b); trim() } }
            return b } finally { c.disconnect() }
    }
    private var trimAt = 0L
    private fun trim() { val now = System.currentTimeMillis(); if (now - trimAt < 60_000) return; trimAt = now
        val fs = dir?.listFiles()?.sortedBy { it.lastModified() } ?: return; var total = fs.sumOf { it.length() }
        for (f in fs) { if (total < 80L * 1_048_576) break; total -= f.length(); f.delete() } }
    private fun load(url: String, px: Int, square: Boolean): Bitmap? {
        val b = bytes(url)
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(b, 0, b.size, o)
        var sm = 1; while (o.outWidth / (sm * 2) >= px && o.outHeight / (sm * 2) >= px) sm *= 2
        // обложки непрозрачные — 16 бит на точку (вдвое меньше памяти, на глаз то же)
        var bm = BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = sm; inPreferredConfig = Bitmap.Config.RGB_565 }) ?: return null
        if (square && bm.width != bm.height) { val s = minOf(bm.width, bm.height); bm = Bitmap.createBitmap(bm, (bm.width - s) / 2, (bm.height - s) / 2, s, s) }
        val k = px.toFloat() / maxOf(bm.width, bm.height)
        return if (k < 0.9f) Bitmap.createScaledBitmap(bm, maxOf(1, (bm.width * k).toInt()), maxOf(1, (bm.height * k).toInt()), true) else bm
    }
    fun clear() { mem.evictAll(); dir?.listFiles()?.forEach { it.delete() } }
}
