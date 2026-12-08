package app.carsound

import android.content.Context
import android.content.pm.PackageManager
import java.io.BufferedReader
import java.io.InputStreamReader

/** Аудиосессия чужого приложения. */
data class AppSession(val session: Int, val uid: Int, val pkg: String, val active: Boolean, val usage: String = "")

/**
 * Поиск сессий всех приложений через `dumpsys audio` — работает, если приложению выдано разрешение DUMP
 * (через adb один раз или автоматически через root). Так делают RootlessJamesDSP и «принудительные» эквалайзеры.
 */
object Sessions {
    fun hasDump(ctx: Context) = ctx.checkSelfPermission("android.permission.DUMP") == PackageManager.PERMISSION_GRANTED

    private fun run(vararg cmd: String): String = try {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        val s = BufferedReader(InputStreamReader(p.inputStream)).use { it.readText() }
        p.waitFor(); s
    } catch (e: Throwable) { "" }

    fun scan(ctx: Context): List<AppSession> {
        if (!hasDump(ctx)) return emptyList()
        val txt = run("dumpsys", "audio")
        val out = LinkedHashMap<Int, AppSession>()
        val pm = ctx.packageManager
        val rxUid = Regex("""u/pid:(\d+)/(\d+)""")
        val rxSes = Regex("""session(?:Id)?[:=](\d+)""", RegexOption.IGNORE_CASE)
        val rxState = Regex("""state:(\w+)"""); val rxUse = Regex("""usage=(\w+)""")
        for (line in txt.lineSequence()) {
            if (!line.contains("AudioPlaybackConfiguration")) continue
            val u = rxUid.find(line) ?: continue
            val s = rxSes.find(line) ?: continue
            val uid = u.groupValues[1].toInt(); val ses = s.groupValues[1].toInt()
            if (ses <= 0 || uid == android.os.Process.myUid()) continue
            val pkg = pm.getPackagesForUid(uid)?.firstOrNull() ?: "uid $uid"
            val st = rxState.find(line)?.groupValues?.get(1) ?: ""
            out[ses] = AppSession(ses, uid, pkg, st.equals("started", true), rxUse.find(line)?.groupValues?.get(1) ?: "")
        }
        return out.values.toList()
    }

    /** Музыкальный поток (его можно глушить и перехватывать). Звонок, навигатор, уведомления, будильник, ассистент — никогда:
     *  их не глушим и не перехватываем, даже если они из того же приложения, что и музыка (раньше «братские» сессии глушились все). */
    fun capturable(usage: String) = usage.isEmpty() || usage == "USAGE_MEDIA" || usage == "USAGE_GAME" || usage == "USAGE_UNKNOWN" || usage == "1" || usage == "14" || usage == "0"
    private val capCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()   // читают главный поток и поток петли
    /** Разрешает ли приложение перехват своего звука: флаг ALLOW_AUDIO_PLAYBACK_CAPTURE из `dumpsys package` (нужен DUMP). null — не знаю. */
    fun captureAllowed(ctx: Context, pkg: String): Boolean? {
        capCache[pkg]?.let { return it }
        if (!hasDump(ctx)) return null
        val txt = run("dumpsys", "package", pkg)
        val line = txt.lineSequence().firstOrNull { it.contains("privateFlags=") } ?: return null
        val v = line.contains("ALLOW_AUDIO_PLAYBACK_CAPTURE"); capCache[pkg] = v; return v
    }
    /** Только уже известное (без запуска dumpsys) — для экрана: главный поток не ждёт процесс. */
    fun captureKnown(pkg: String): Boolean? = capCache[pkg]
    fun installed(ctx: Context, pkg: String) = runCatching { ctx.packageManager.getApplicationInfo(pkg, 0); true }.getOrDefault(false)

    fun uidOf(ctx: Context, pkg: String): Int = try { ctx.packageManager.getApplicationInfo(pkg, 0).uid } catch (e: Throwable) { -1 }
}

/** Root: проверка su и автоматическая выдача прав.
 *  su ищется не только в PATH: у Magisk на магнитолах (Topway TS10/TS18, UIS8581A) он в /sbin/su — его нет в PATH приложения,
 *  и раньше выходило «нет root» при живом root. Есть su, которые не понимают «-c» (команды — через stdin), и su с запросом
 *  Magisk (ждём до 20 с, не вечно). «Нет» не запоминается навсегда: после отказа проверка повторяется (не чаще раза в 20 с,
 *  а по кнопке — сразу). Если su нет, но Shizuku сам работает от root (uid 0, запущен через Magisk) — root даёт он. */
object Root {
    @Volatile var known: Boolean? = null
    /** Путь su, который ответил uid=0, и как ему давать команды: «-c» или через stdin. */
    @Volatile var suPath = "su"; @Volatile var viaStdin = false
    @Volatile private var lastNo = 0L
    val PATHS = listOf("su", "/sbin/su", "/system/xbin/su", "/system/bin/su", "/su/bin/su", "/debug_ramdisk/su", "/data/adb/ksu/bin/su", "/system/sbin/su",
        "/vendor/bin/su", "/magisk/.core/bin/su", "/data/local/xbin/su", "/data/local/bin/su", "/system/sd/xbin/su", "/system/bin/failsafe/su")
    /** Shizuku запущен от root (uid 0) — права root есть и без su. */
    fun shizukuRoot(): Boolean = ShizukuBridge.granted() && runCatching { rikka.shizuku.Shizuku.getUid() == 0 }.getOrDefault(false)
    private fun out(p: Process, waitS: Long): String? {
        val sb = StringBuilder(); val t = Thread { runCatching { p.inputStream.bufferedReader().use { sb.append(it.readText()) } } }.apply { isDaemon = true; start() }
        val done = runCatching { p.waitFor(waitS, java.util.concurrent.TimeUnit.SECONDS) }.getOrDefault(false)
        if (!done) { runCatching { p.destroy() }; return null }
        t.join(1000); return sb.toString() }
    /** Ответ su на «id»: null — такого su нет (не запускается). */
    private fun ask(path: String, stdin: Boolean): String? = try {
        val p = if (stdin) ProcessBuilder(path).redirectErrorStream(true).start().also { pr -> runCatching { pr.outputStream.bufferedWriter().use { it.write("id\nexit\n") } } }
            else ProcessBuilder(path, "-c", "id").redirectErrorStream(true).start()
        out(p, 20) ?: "время вышло"
    } catch (e: java.io.IOException) { null } catch (e: Throwable) { "" }
    /** Настоящий файл su (ссылки раскрыты); «su» — первый su из PATH. */
    private fun canon(path: String): String = runCatching {
        val f = if (path == "su") (System.getenv("PATH") ?: "").split(':').map { java.io.File(it, "su") }.firstOrNull { it.exists() } ?: return "su" else java.io.File(path)
        f.canonicalPath }.getOrDefault(path)
    fun available(force: Boolean = false): Boolean {
        known?.let { if (it || (!force && System.currentTimeMillis() - lastNo < 20000)) return it }
        // путей много, а su обычно один (Magisk кладёт ссылки на себя): один и тот же файл спрашивается один раз (иначе запрос Magisk
        // всплывает на каждом пути); разные su (родной магнитолы без прав и Magisk в /sbin) — каждый. Запрос без ответа — дальше не ждать.
        // «-c» не понял — ещё раз через stdin
        val seen = HashSet<String>()
        for (path in PATHS) { if (!seen.add(canon(path))) continue
            val r = ask(path, false) ?: continue
            if (r.contains("uid=0")) { suPath = path; viaStdin = false; known = true; return true }
            if (Regex("(?i)usage|unknown|invalid|illegal|unrecognized").containsMatchIn(r) && ask(path, true)?.contains("uid=0") == true) { suPath = path; viaStdin = true; known = true; return true }
            if (r == "время вышло") break }
        lastNo = System.currentTimeMillis(); known = false; return false
    }
    /** Похоже, что su есть (файл на месте; без запуска и запроса Magisk). */
    fun maybe(): Boolean = known == true || runCatching { PATHS.any { p -> if (p == "su") canon("su") != "su" else java.io.File(p).exists() } }.getOrDefault(false)
    /** Root есть хоть как-то: su или Shizuku от root. */
    fun any(force: Boolean = false) = available(force) || shizukuRoot()
    /** Процесс от root: найденный su (с «-c» или командой в stdin). */
    fun process(cmd: String, errToOut: Boolean = false): Process {
        val b = if (viaStdin) ProcessBuilder(suPath) else ProcessBuilder(suPath, "-c", cmd)
        val p = b.redirectErrorStream(errToOut).start()
        if (viaStdin) { val w = p.outputStream.bufferedWriter(); w.write(cmd + "\n"); w.flush() }   // stdin не закрывать: в нём живёт команда
        return p }
    // одна открытая оболочка root на все команды: su на каждую команду — это запрос/всплывашка Magisk на каждую (при обучении их сотни)
    private var shP: Process? = null; private var shW: java.io.BufferedWriter? = null; private var shR: java.io.BufferedReader? = null; private var shN = 0
    private fun closeSh() { runCatching { shP?.destroy() }; shP = null; shW = null; shR = null }
    /** Команда в открытой оболочке root; null — оболочки нет. Ждёт до timeoutS (зависла — оболочка закрывается и откроется заново). */
    @Synchronized fun shell(cmd: String, timeoutS: Long = 30): String? {
        if (!available()) return null
        val alive = shP?.let { p -> runCatching { p.exitValue(); false }.getOrDefault(true) } ?: false
        if (!alive) { closeSh(); val p = runCatching { ProcessBuilder(suPath).redirectErrorStream(true).start() }.getOrNull() ?: return null
            shP = p; shW = p.outputStream.bufferedWriter(); shR = p.inputStream.bufferedReader() }
        val mark = "__DSP_END_${++shN}__"; val w = shW ?: return null; val r = shR ?: return null
        val sb = StringBuilder(); var ok = false
        val t = Thread { runCatching { while (true) { val l = r.readLine() ?: break; if (l.startsWith(mark)) { ok = true; break }; sb.append(l).append('\n') } } }.apply { isDaemon = true }
        runCatching { w.write("{ $cmd\n} </dev/null 2>&1; echo $mark\n"); w.flush() }.onFailure { closeSh(); return null }
        t.start(); t.join(timeoutS * 1000)
        if (!ok) { closeSh(); return if (sb.isEmpty()) null else sb.toString() }
        return sb.toString() }
    /** Команда от root: su, а если его нет — Shizuku от root. Итог — вывод (пусто — без ошибок). */
    fun exec(cmd: String): String? {
        if (available()) return shell(cmd) ?: runCatching { val p = process(cmd + (if (viaStdin) "; exit" else ""), true); out(p, 30) ?: "время вышло" }.getOrElse { it.message ?: "ошибка" }
        if (shizukuRoot()) return runCatching { val m = rikka.shizuku.Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java).apply { isAccessible = true }
            val p = m.invoke(null, arrayOf("sh", "-c", "$cmd 2>&1"), null, null) as Process; out(p, 30) ?: "время вышло" }.getOrElse { it.message ?: "ошибка" }
        return null }
    fun grantAll(pkg: String): String {
        val cmds = "pm grant $pkg android.permission.DUMP; appops set $pkg PROJECT_MEDIA allow; appops set $pkg SYSTEM_ALERT_WINDOW allow; dumpsys deviceidle whitelist +$pkg"
        val s = exec(cmds) ?: return "root не найден"
        return if (s.isBlank() || s.trim().startsWith("Added")) "ok" else s.take(300)
    }
}
