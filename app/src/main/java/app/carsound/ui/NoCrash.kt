package app.carsound

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.LinearLayout

/**
 * Приложение не закрывается из-за ошибки в интерфейсе. Три ступени:
 *  1) кнопка/ползунок/переключатель с ошибкой — действие не выполнилось, подсказка внизу, экран живой;
 *  2) экран или окно не собрались — вместо них карточка «Этот раздел не открылся» (на главный, копировать отчёт);
 *  3) любая другая ошибка в главном потоке — ловится, экран пересобирается заново (повторилась — переход на главный).
 * Каждая пойманная ошибка пишется в отчёт: при следующем запуске можно скопировать и прислать автору.
 * Не ловится (честное падение с отчётом): нехватка памяти, ошибки запуска самого окна Android и ошибки, что повторяются без конца.
 */
object NoCrash {
    @Volatile var act: MainActivity? = null
    private var installed = false
    private val hits = ArrayDeque<Long>()

    /** Записать пойманную ошибку (приложение продолжает работать). */
    /** пойманные ошибки этого запуска (тесты проверяют, что их нет) */
    val caught = java.util.concurrent.CopyOnWriteArrayList<String>()
    fun soft(where: String, e: Throwable) {
        if (caught.size < 200) caught.add("$where: ${e.javaClass.simpleName}: ${e.message?.take(140)} @ " + e.stackTrace.filter { it.className.startsWith("app.carsound") }.take(4).joinToString(" < ") { "${it.fileName}:${it.lineNumber}" })
        Crash.note("поймана ошибка ($where): ${e.javaClass.simpleName}: ${e.message?.take(160)}")
        Crash.soft(where, e)
    }
    /** Выполнить действие интерфейса; ошибка — подсказка и отчёт, без падения. */
    fun act(where: String, f: () -> Unit) {
        try { f() } catch (e: Throwable) {
            if (e is OutOfMemoryError) throw e
            soft(where, e); act?.let { a -> runCatching { Tip.show(a, L.t("Не получилось — ошибка записана в отчёт") + ": " + (e.message ?: e.javaClass.simpleName).take(80)) } }
        }
    }
    /** Собрать экран; не собрался — карточка с ошибкой вместо него. */
    fun page(a: MainActivity, where: String, mk: () -> View): View = try { mk() } catch (e: Throwable) {
        if (e is OutOfMemoryError) throw e
        soft(where, e); errorCard(a, e)
    }
    fun errorCard(a: MainActivity, e: Throwable): View {
        val u = a.u; val col = u.col(0, 12); col.setPadding(u.dp(16), u.dp(24), u.dp(16), u.dp(24))
        val c = u.card(); c.addView(u.h("⚠ Этот раздел не открылся"))
        c.addView(u.mut(L.t("Приложение работает дальше, обработка звука не прервана. Ошибка записана — скопируй отчёт и пришли автору.")))
        c.addView(u.mut((e.javaClass.simpleName + ": " + (e.message ?: "")).take(200)))
        val r = u.flow(8)
        r.addView(u.btn("🏠 На главный экран") { act("на главный") { runCatching { a.closeSheet(false) }; a.page = "dash"; a.show() } })
        r.addView(u.btn("📋 Копировать отчёт") { act("копировать отчёт") { a.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("crash", Crash.short(Crash.peekSoft(a) ?: Crash.text(e))))
            Tip.show(a, L.t("Скопировано")) } })
        c.addView(r); col.addView(c); return col
    }

    /** Сетка безопасности главного потока. В тестах (Robolectric) не ставится: там свой цикл сообщений. */
    fun install(a: MainActivity) {
        act = a
        if (installed || android.os.Build.FINGERPRINT == "robolectric") return
        installed = true
        Handler(Looper.getMainLooper()).post {
            while (true) {
                try { Looper.loop() }
                catch (e: Throwable) {
                    if (!recoverable(e)) throw e
                    soft("главный поток", e)
                    val again = hits.size > 1
                    act?.let { m -> Handler(Looper.getMainLooper()).post { runCatching { m.recover(again) } } }
                }
            }
        }
    }
    private fun recoverable(e: Throwable): Boolean {
        if (e is OutOfMemoryError) return false
        // ошибка при запуске/возврате самого окна Android — продолжать нельзя (окно в полуготовом состоянии)
        val st = e.stackTrace.joinToString(" ") { it.className + "." + it.methodName }
        if (st.contains("android.app.servertransaction") || st.contains("ActivityThread.handleLaunchActivity") || st.contains("ActivityThread.performLaunchActivity")
            || st.contains("ActivityThread.handleResumeActivity") || st.contains("ActivityThread.handleBindApplication") || st.contains("Instrumentation.callActivityOnCreate")) return false
        val now = SystemClock.uptimeMillis(); hits.addLast(now); while (hits.isNotEmpty() && now - hits.first() > 6000) hits.removeFirst()
        return hits.size <= 4   // ошибка повторяется без конца — честно закрыться с отчётом, а не зависнуть
    }
}

/** Пересобрать интерфейс после пойманной ошибки. Повторная — сразу на главный экран, окна закрыть. */
fun MainActivity.recover(again: Boolean) {
    inShow = false; showAgain = false; showWait = false; fingerDown = false
    if (again) { runCatching { closeSheet(false) }; page = "dash" }
    build()
    Tip.show(this, L.t(if (again) "Ошибка повторилась — открыл главный экран. Отчёт сохранён" else "Была ошибка — экран обновлён, отчёт сохранён"))
}
