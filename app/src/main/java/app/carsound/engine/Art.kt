package app.carsound

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri

/** Обложки альбомов из самих файлов (картинка в тегах; у MediaStore — его готовая миниатюра). В фоне, с кэшем в памяти;
 *  нет обложки — запоминается, второй раз файл не открывается. */
object Art {
    private val mem = object : android.util.LruCache<String, Bitmap>(16 * 1024 * 1024) { override fun sizeOf(k: String, b: Bitmap) = b.byteCount }
    private val none = java.util.Collections.synchronizedSet(HashSet<String>())
    private val pool = java.util.concurrent.Executors.newFixedThreadPool(2) { r -> Thread(r, "cs-art").apply { priority = Thread.MIN_PRIORITY; isDaemon = true } }
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val wait = HashMap<String, MutableList<(Bitmap?) -> Unit>>()
    fun key(u: Uri, px: Int) = "$u|$px"
    /** Уже загружена — сразу; нет — null и загрузка в фоне, потом cb (в главном потоке). У файла без обложки cb(null). */
    fun get(ctx: Context, t: Track?, px: Int, cb: ((Bitmap?) -> Unit)? = null): Bitmap? {
        // онлайн-трек: обложка из сети (YouTube Music), квадратная, крупнее для шторки/магнитолы
        t?.yt?.let { return if (t.art.isEmpty()) null else Img.get(Ytm.sized(t.art, maxOf(px, 226)), px, true, cb) }
        val u = t?.uri ?: return null; val k = key(u, px)
        mem.get(k)?.let { return it }; if (none.contains(k)) return null
        synchronized(wait) { val l = wait[k]; if (l != null) { if (cb != null) l.add(cb); return null }; wait[k] = if (cb != null) mutableListOf(cb) else mutableListOf() }
        val app = ctx.applicationContext
        pool.execute {
            val b = runCatching { load(app, u, px) }.getOrNull()
            if (b != null) mem.put(k, b) else none.add(k)
            val cbs = synchronized(wait) { wait.remove(k) } ?: mutableListOf()
            if (cbs.isNotEmpty()) main.post { cbs.forEach { runCatching { it(b) } } }
        }
        return null
    }
    fun known(t: Track?, px: Int): Boolean { if (t?.yt != null) return false; val u = t?.uri ?: return true; val k = key(u, px); return mem.get(k) != null || none.contains(k) }
    private fun load(ctx: Context, u: Uri, px: Int): Bitmap? {
        if (u.authority == "media") runCatching { return ctx.contentResolver.loadThumbnail(u, android.util.Size(px, px), null) }
        val r = android.media.MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, u); val pic = r.embeddedPicture ?: return null
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(pic, 0, pic.size, o)
            var sm = 1; while (o.outWidth / (sm * 2) >= px && o.outHeight / (sm * 2) >= px) sm *= 2
            val b = BitmapFactory.decodeByteArray(pic, 0, pic.size, BitmapFactory.Options().apply { inSampleSize = sm }) ?: return null
            val k = px.toFloat() / maxOf(b.width, b.height)
            return if (k < 0.9f) Bitmap.createScaledBitmap(b, maxOf(1, (b.width * k).toInt()), maxOf(1, (b.height * k).toInt()), true) else b
        } catch (e: Throwable) { return null } finally { runCatching { r.release() } }
    }
}
