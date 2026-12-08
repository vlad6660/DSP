package app.carsound

import android.content.Context
import android.widget.FrameLayout

/**
 * FrameLayout, который не роняет приложение, если во время замера в нём на мгновение не оказалось ребёнка
 * (Android: NullPointerException в FrameLayout.onMeasure → getVisibility() у null). Такой кадр просто
 * перемеряется на следующем проходе — пользователь ничего не замечает.
 */
class SafeFrame(ctx: Context) : FrameLayout(ctx) {
    override fun onMeasure(w: Int, h: Int) {
        try { super.onMeasure(w, h) }
        catch (e: NullPointerException) {
            Crash.note("SafeFrame: " + e.message)
            setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h)); post { requestLayout() }
        }
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        try { super.onLayout(changed, l, t, r, b) }
        catch (e: NullPointerException) { Crash.note("SafeFrame layout: " + e.message); post { requestLayout() } }
    }
}

/** Падения: сохраняем стек в файл, при следующем запуске показываем — можно скопировать и прислать. */
object Crash {
    private var file: java.io.File? = null
    private val notes = java.util.ArrayDeque<String>()
    fun note(s: String) { synchronized(notes) { notes.addLast(java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date()) + " " + s); while (notes.size > 30) notes.removeFirst() } }
    fun install(c: Context) {
        file = java.io.File(c.filesDir, "crash.txt"); ctx = c
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                val sw = java.io.StringWriter(); e.printStackTrace(java.io.PrintWriter(sw))
                // переполнение стека даёт отчёт в мегабайты — оставляем начало и конец, середина одинаковая
                val ln = sw.toString().lines(); val st = if (ln.size > 160) (ln.take(110) + "\t… пропущено ${ln.size - 150} строк …" + ln.takeLast(40)).joinToString("\n") else sw.toString()
                val last = synchronized(notes) { notes.joinToString("\n") }
                file?.writeText("Версия: " + runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrDefault("?") + "\nПоток: ${t.name}\n\n$st\n— Последние действия —\n$last")
            }
            // фоновый поток (проверки, загрузки, Shizuku): поток завершается, приложение и звук продолжают работать
            if (t !== android.os.Looper.getMainLooper().thread && e !is OutOfMemoryError) { runCatching { java.io.File(c.filesDir, "crash.txt").renameTo(java.io.File(c.filesDir, "crash_soft.txt")) }; return@setDefaultUncaughtExceptionHandler }
            prev?.uncaughtException(t, e)
        }
    }
    /** Пойманная ошибка (приложение не закрылось) — тот же отчёт, отдельным файлом; при следующем запуске можно скопировать. */
    fun soft(where: String, e: Throwable) { val c = ctx ?: return
        runCatching { val last = synchronized(notes) { notes.joinToString("\n") }
            java.io.File(c.filesDir, "crash_soft.txt").writeText("Версия: " + runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrDefault("?") + "\nГде: $where (приложение не закрылось)\n\n" + text(e) + "\n— Последние действия —\n$last") } }
    fun text(e: Throwable): String { val sw = java.io.StringWriter(); e.printStackTrace(java.io.PrintWriter(sw)); val ln = sw.toString().lines(); return if (ln.size > 160) (ln.take(110) + "\t…" + ln.takeLast(40)).joinToString("\n") else sw.toString() }
    fun peekSoft(c: Context): String? = runCatching { java.io.File(c.filesDir, "crash_soft.txt").readText() }.getOrNull()
    fun takeSoft(c: Context): String? { val f = java.io.File(c.filesDir, "crash_soft.txt"); if (!f.exists()) return null; val s = runCatching { f.readText() }.getOrDefault(""); f.delete(); return short(s).ifBlank { null } }
    private var ctx: Context? = null
    /** Отчёт о прошлом падении (один раз), или null. */
    fun take(c: Context): String? { val f = java.io.File(c.filesDir, "crash.txt"); if (!f.exists()) return null; val s = runCatching { f.readText() }.getOrDefault(""); f.delete(); return short(s).ifBlank { null } }
    /** Не больше ~40 КБ: буфер обмена Android не принимает мегабайты (TransactionTooLargeException). */
    fun short(s: String): String { if (s.length <= 40000) return s; val ln = s.lines(); val r = (ln.take(120) + "… пропущено …" + ln.takeLast(60)).joinToString("\n"); return if (r.length <= 40000) r else r.take(25000) + "\n…\n" + r.takeLast(14000) }
}
