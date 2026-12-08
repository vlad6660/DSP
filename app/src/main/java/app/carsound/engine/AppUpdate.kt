package app.carsound

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Проверка обновлений приложения. Сайт (dsp-car.vercel.app) хранит version.json: номер сборки, версию, ссылку на APK, его размер
 * и SHA-256, коротко — что нового. Приложение спрашивает его раз в сутки (при запуске) и кнопкой в «О программе».
 * Есть новее — окно «Вышла DSP X»: скачать и поставить, позже или не напоминать об этой версии.
 *
 * Скачанный файл проверяется до установки: SHA-256 как в version.json, пакет тот же (app.carsound), подпись та же, что у
 * стоящего приложения, версия новее. Не сошлось хоть что-то — не ставится.
 * Ставит: с root — сам, тихо (pm install); иначе — установщиком Android (он спросит «Обновить?»; один раз попросит разрешить
 * установку из DSP); не вышло — откроет ссылку на APK в браузере.
 */
object AppUpdate {
    const val JSON = SiteSync.BASE + "version.json"
    const val ACTION = "app.carsound.UPDATE_STATUS"
    class Info(val name: String, val code: Long, val apk: String, val size: Long, val sha: String, val notes: List<String>)
    @Volatile var busy = false; @Volatile var last = ""
    /** Скачано процентов (−1 — не качаем). */
    @Volatile var progress = -1
    @Volatile private var latest: Info? = null
    private fun prefs(c: Context) = c.getSharedPreferences("upd", 0)
    fun auto(c: Context) = prefs(c).getBoolean("auto", true)
    fun setAuto(c: Context, v: Boolean) = prefs(c).edit().putBoolean("auto", v).apply()
    fun checkedTime(c: Context) = prefs(c).getLong("checked", 0L)
    fun myCode(c: Context): Long = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).longVersionCode }.getOrDefault(0L)
    fun myName(c: Context): String = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull() ?: "?"
    /** «1.0.86» > «1.0.9»: сравнение по числам. */
    fun cmpVer(a: String, b: String): Int { val x = a.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }; val y = b.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) { val d = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 }); if (d != 0) return d }; return 0 }
    fun newer(i: Info, myCode: Long, myName: String) = if (i.code > 0) i.code > myCode else cmpVer(i.name, myName) > 0
    fun parse(js: String): Info? = runCatching { val o = JSONObject(js); val n = o.optString("name", "")
        if (n.isEmpty()) return null
        val notes = o.optJSONArray("notes")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } } ?: emptyList()
        Info(n, o.optLong("code", 0L), o.optString("apk", "DSP.apk?v=$n"), o.optLong("size", 0L), o.optString("sha256", "").lowercase(), notes) }.getOrNull()
    fun cached(c: Context): Info? = latest ?: prefs(c).getString("json", null)?.let { parse(it) }?.also { latest = it }
    /** Новая версия, о которой уже знаем (null — нет или стоит последняя). */
    fun available(c: Context): Info? = cached(c)?.takeIf { newer(it, myCode(c), myName(c)) }
    fun skipped(c: Context, i: Info) = prefs(c).getString("skip", "") == i.name
    fun skip(c: Context, i: Info) = prefs(c).edit().putString("skip", i.name).apply()
    private fun url(i: Info) = if (i.apk.startsWith("http")) i.apk else SiteSync.BASE + i.apk.removePrefix("/")

    private fun get(url: String): ByteArray? = runCatching {
        val c = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 8000; readTimeout = 15000; instanceFollowRedirects = true; setRequestProperty("Cache-Control", "no-cache") }
        try { if (c.responseCode != 200) null else c.inputStream.use { it.readBytes() } } finally { c.disconnect() }
    }.getOrNull()

    /** Спросить сайт. Не force — не чаще раза в 20 часов и только если проверка включена. onDone(новая версия или null, что сказать). */
    fun check(c: Context, force: Boolean = false, onDone: (Info?, String) -> Unit = { _, _ -> }) {
        if (busy) return
        if (!force && (!auto(c) || System.currentTimeMillis() - checkedTime(c) < 20 * 3600_000L)) return
        val app = c.applicationContext; busy = true
        Thread {
            try {
                val b = get(JSON + "?cs=" + System.currentTimeMillis() / 60000)
                if (b == null) { last = "Нет связи с сайтом — проверю позже"; return@Thread }
                prefs(app).edit().putLong("checked", System.currentTimeMillis()).apply()
                val s = String(b, Charsets.UTF_8); val i = parse(s)
                if (i == null) { last = "Сайт не ответил, какая версия последняя"; return@Thread }
                latest = i; prefs(app).edit().putString("json", s).apply()
                last = if (newer(i, myCode(app), myName(app))) L.t("Вышла новая версия") + " " + i.name else L.t("Стоит последняя версия") + " (" + myName(app) + ")"
            } catch (e: Throwable) { last = "Проверка не вышла: ${e.message}" }
            finally { busy = false; Engine.note("обновление: $last"); onDone(available(app), last) }
        }.start()
    }

    /** SHA-256 подписей пакета (стоящего или файла). */
    private fun signers(pi: android.content.pm.PackageInfo?): Set<String> = runCatching {
        val si = pi?.signingInfo ?: return emptySet()
        (if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory).map { s -> MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet() }.getOrDefault(emptySet())
    private fun sha256(f: File): String { val md = MessageDigest.getInstance("SHA-256"); f.inputStream().use { ins -> val buf = ByteArray(65536); while (true) { val n = ins.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) } }
    /** Проверка скачанного файла: null — всё сходится, иначе — что не так. */
    fun verify(c: Context, f: File, i: Info): String? {
        if (i.size > 0 && f.length() != i.size) return "размер не тот (${f.length()} вместо ${i.size})"
        if (i.sha.isNotEmpty() && sha256(f) != i.sha) return "контрольная сумма не совпала — файл испорчен"
        val pm = c.packageManager
        val pi = runCatching { pm.getPackageArchiveInfo(f.path, PackageManager.GET_SIGNING_CERTIFICATES) }.getOrNull() ?: return "это не APK"
        if (pi.packageName != c.packageName) return "чужое приложение (${pi.packageName})"
        if (pi.longVersionCode <= myCode(c)) return "версия не новее стоящей"
        val mine = signers(runCatching { pm.getPackageInfo(c.packageName, PackageManager.GET_SIGNING_CERTIFICATES) }.getOrNull())
        val theirs = signers(pi)
        if (mine.isNotEmpty() && theirs.isNotEmpty() && mine.intersect(theirs).isEmpty()) return "подпись другая — это не сборка автора"
        return null
    }

    /** Скачать, проверить и поставить. msg — что сказать (вызывается не из главного потока). */
    fun install(a: Activity, i: Info, msg: (String) -> Unit) {
        if (busy) return; busy = true; progress = 0
        Thread {
            try {
                val dir = File(a.cacheDir, "upd").apply { deleteRecursively(); mkdirs() }; val f = File(dir, "DSP_" + i.name.filter { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' }.take(24) + ".apk")   // имя из version.json — только безопасные символы: путь идёт в «pm install» через root
                val c = (URL(url(i)).openConnection() as HttpURLConnection).apply { connectTimeout = 10000; readTimeout = 30000; instanceFollowRedirects = true }
                try {
                    if (c.responseCode != 200) { msg(L.t("Не скачалось: сайт ответил") + " ${c.responseCode}"); return@Thread }
                    val total = if (i.size > 0) i.size else c.contentLengthLong
                    c.inputStream.use { ins -> f.outputStream().use { out -> val buf = ByteArray(65536); var done = 0L
                        while (true) { val n = ins.read(buf); if (n < 0) break; out.write(buf, 0, n); done += n; if (total > 0) progress = (done * 100 / total).toInt().coerceIn(0, 100) } } }
                } finally { c.disconnect() }
                verify(a, f, i)?.let { msg(L.t("Обновление не поставлено:") + " " + L.t(it)); f.delete(); return@Thread }
                progress = 100
                // root: тихо, сам (магнитолы часто без установщика или с запретом на сторонние файлы)
                if (Root.known == true || (Root.maybe() && Root.available())) {
                    val out = Root.shell("pm install -r \"${f.absolutePath}\"", 180) ?: ""
                    if (out.contains("Success")) { msg(L.t("Обновлено до") + " " + i.name); return@Thread }
                    Engine.note("обновление через root: ${out.take(200)}")
                }
                if (!a.packageManager.canRequestPackageInstalls()) {
                    msg(L.t("Разреши DSP ставить приложения (откроется настройка) и нажми «Обновить» ещё раз"))
                    a.runOnUiThread { runCatching { a.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.packageName))) } }
                    return@Thread }
                val pi = a.packageManager.packageInstaller
                val sp = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(a.packageName); setSize(f.length()) }
                val id = pi.createSession(sp)
                pi.openSession(id).use { s ->
                    s.openWrite("base.apk", 0, f.length()).use { out -> f.inputStream().use { it.copyTo(out) }; s.fsync(out) }
                    val back = Intent(a, MainActivity::class.java).setAction(ACTION).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    val pend = PendingIntent.getActivity(a, id, back, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
                    s.commit(pend.intentSender) }
                msg(L.t("Установщик Android спросит «Обновить?» — нажми «Обновить»"))
            } catch (e: Throwable) {
                Engine.note("обновление: ${e.message}")
                msg(L.t("Не вышло поставить само — открываю ссылку на APK"))
                a.runOnUiThread { runCatching { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url(i)))) } }
            } finally { busy = false; progress = -1 }
        }.start()
    }

    /** Ответ установщика (MainActivity.onNewIntent): нужно подтверждение — показать окно установщика; ошибка — сказать. */
    fun onStatus(a: Activity, it: Intent): String? {
        val st = it.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION") val conf = it.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            conf?.let { x -> runCatching { a.startActivity(x.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }; return null }
        if (st == PackageInstaller.STATUS_SUCCESS) return L.t("Обновлено")
        val why = it.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""
        Engine.note("обновление: установщик ответил $st $why")
        return if (st == PackageInstaller.STATUS_FAILURE_ABORTED) L.t("Обновление отменено") else L.t("Установщик не поставил обновление:") + " " + why
    }
}
