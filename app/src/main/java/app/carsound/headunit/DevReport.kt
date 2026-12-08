package app.carsound

import android.content.Context
import java.io.File

/**
 * «📦 Отчёт для разработчика» — всё про магнитолу в одном ZIP (Download/CarSound_DSP), чтобы прислать автору:
 * сводка (работает и без Shizuku), выходы звука и их форматы, звуковые эффекты прошивки (часто это и есть её DSP),
 * системные настройки про звук, что нашло обучение, профиль DSP, журналы AK7604, сбой приложения, собранное глубокой проверкой.
 * Только чтение: ничего на магнитоле не меняет. Пароли и вход YouTube в отчёт не попадают.
 */
object DevReport {
    /** Семейства DSP/звуковых чипов магнитол — для поиска в прошивке и сводки (тот же список — в deep.sh). */
    const val CHIPS = "AK77[0-9][0-9]|AK76[0-9][0-9]|AK75[0-9][0-9]|AK4[0-9][0-9][0-9]|TEF66[0-9][0-9]|SAF77[0-9][0-9]|SAF36[0-9][0-9]|DIRANA|TDA74[0-9][0-9]|TDA77[0-9][0-9]|" +
        "TDA75[0-9][0-9]|FDA80[0-9]|BD37[0-9][0-9][0-9]|BD34[0-9][0-9][0-9]|BU321[0-9][0-9]|ADAU1[0-9][0-9][0-9]|SIGMADSP|CS4[78]L[0-9][0-9]|CS48[0-9][0-9]|TAS[35][0-9][0-9][0-9]|" +
        "PT231[0-9]|PT232[0-9]|NJW11[0-9][0-9]|ASP37[0-9][0-9]|SI479[0-9][0-9]|HIFI4|TENSILICA|R2A1[0-9][0-9][0-9][0-9]"

    fun text(c: Context): String {
        val sb = StringBuilder()
        fun h(t: String) { sb.append("\n=== ").append(t).append(" ===\n") }
        val ver = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).let { "${it.versionName} (${it.longVersionCode})" } }.getOrDefault("?")
        sb.append("CarSound DSP — отчёт для разработчика\nПриложение: $ver · ").append(java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date()))
            .append(" · оболочка: ").append(if (ShizukuBridge.shellOk()) ShizukuBridge.shellName() else "нет").append('\n')
        h("Магнитола"); sb.append(runCatching { HeadUnit.report(c) }.getOrElse { "ошибка: ${it.message}" }).append('\n')
        runCatching { val hu = DspLearn.headUnit(c); sb.append("Похоже на магнитолу: ").append(if (hu.yes) "да" else "нет").append(" (").append(hu.signs.joinToString(", ")).append(")\n") }
        sb.append("DSP-приложения: ").append(runCatching { DspLearn.dspPackages(c).joinToString(", ") }.getOrDefault("?").ifEmpty { "не найдено" }).append('\n')
        h("Режим приложения")
        runCatching { val p = Engine.p; sb.append("режим ${p.mode}, DSP магнитолы ${p.huDelay}, прямое ${p.direct}, EQ чипом ${p.eqChip}, выход ${p.outCh} кан., слушаю ${p.listen}\n") }
        runCatching { sb.append("AK7604: известна ${Ak7604.known(c)}, есть ${Ak7604.present(c)}, управляется ${Ak7604.active(c)}\n") }
        // AK7604: режим выходов родного DSP и фильтры, как их отдаёт служба (ключи с режимом), — без них карту фильтров не проверить
        runCatching { if (Ak7604.known(c) && Ak7604.reachable()) { val md = Ak7604.wayMode(); sb.append("AK7604: режим выходов ${Ak7604.wayName(md)}\n")
            for (i in 0..5) sb.append("  ${Ak7604.xKey(i, md).removePrefix("data.set.dsp.")}: ").append(Ak7604.getX(i, md)?.let { "${it.getInt("slope")} дБ/окт, ${it.getInt("hz")} Гц" } ?: "нет данных").append('\n')
            sb.append("  в окне канала: ${Ak7604.xoverInfo()}\n") } }
        runCatching { sb.append("Topway: ${TwDsp.present()} · FYT: ${HeadUnit.Fyt.state.status}\n") }
        h("Выходы звука")
        runCatching {
            val am = c.getSystemService(android.media.AudioManager::class.java)
            sb.append("частота ${am.getProperty(android.media.AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)} Гц, буфер ${am.getProperty(android.media.AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)} кадров\n")
            for (d in am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)) sb.append("• тип ${d.type} «${d.productName}» адрес «${d.address}» частоты ${d.sampleRates.joinToString(",").ifEmpty { "любые" }}")
                .append(" каналы ${d.channelCounts.joinToString(",").ifEmpty { "любые" }} маски ${d.channelMasks.joinToString(",")} форматы ${d.encodings.joinToString(",")}\n")
        }.onFailure { sb.append("нет: ${it.message}\n") }
        h("Звуковые эффекты прошивки (AudioEffect)")
        runCatching { for (e in android.media.audiofx.AudioEffect.queryEffects()) sb.append("• «${e.name}» от «${e.implementor}» тип ${e.type} uuid ${e.uuid} режим ${e.connectMode}\n") }.onFailure { sb.append("нет: ${it.message}\n") }
        h("Настройки системы про звук (имя = значение)")
        val rx = Regex("(?i)eq|dsp|audio|sound|bass|treble|loud|balance|fader|delay|speaker|amp|mcu|volume|mute|subwoofer|field|surround|akm|tw_|fyt|syu")
        for ((nm, uri) in listOf("system" to android.provider.Settings.System.CONTENT_URI, "global" to android.provider.Settings.Global.CONTENT_URI, "secure" to android.provider.Settings.Secure.CONTENT_URI))
            runCatching { c.contentResolver.query(uri, arrayOf("name", "value"), null, null, null)?.use { cur -> var n = 0
                while (cur.moveToNext() && n < 400) { val k = cur.getString(0) ?: continue; if (rx.containsMatchIn(k)) { sb.append("$nm/$k = ${cur.getString(1)?.take(200)}\n"); n++ } } } }
                .onFailure { sb.append("$nm: нет доступа\n") }
        h("Обучение (что нашлось)")
        runCatching { DspLearn.waysSaved(c)?.forEach { w -> sb.append(if (w.ok) "✔ " else "✖ ").append(w.title).append(" — ").append(w.detail).append('\n') } ?: sb.append("проверка магнитолы не запускалась\n") }
        runCatching { DspLearn.knobs(c).forEach { k -> sb.append("регулятор ${k.name}: ${k.key}\n") } }
        runCatching { val pg = DspLearn.progress(c); sb.append("обучение ${pg.pct} %, не выучено: ${pg.missing.joinToString(", ")}; пропущено (нет в родном DSP): ${pg.skipped.joinToString(", ").ifEmpty { "—" }}\n") }
        runCatching { DspLearn.candidates(c).takeLast(40).forEach { ch -> sb.append("находка ${ch.key}: ${ch.old} → ${ch.new}\n") } }
        h("Звуковые пакеты (все, с версиями)")
        runCatching { c.packageManager.getInstalledPackages(0).filter { p -> Regex("(?i)audio|sound|dsp|eq|music|car|mcu|syu|fyt|tw|topway|teyes|hct|microntek|lsec|amp|radio|bt").containsMatchIn(p.packageName) }
            .sortedBy { it.packageName }.forEach { p -> sb.append("${p.packageName} ${p.versionName} ${if ((p.applicationInfo?.flags ?: 0) and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0) "[система]" else ""}\n") } }
        return sb.toString()
    }

    /** Всё — в один ZIP в «Загрузки». Возвращает content:// (его берут мессенджеры и Диск) или null. */
    fun pack(c: Context): android.net.Uri? {
        val own = c.getExternalFilesDir(null) ?: c.cacheDir
        val tmp = File(own, "dev_pack"); tmp.deleteRecursively(); tmp.mkdirs()
        File(tmp, "report.txt").writeText(text(c))
        runCatching { File(tmp, "dsp_profile.json").writeText(DspLearn.profileJson(c, runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrDefault("?") ?: "?")) }
        File(c.filesDir, "CarSound_AK7604.txt").takeIf { it.exists() }?.copyTo(File(tmp, "CarSound_AK7604.txt"), true)
        File(c.filesDir, "crash.txt").takeIf { it.exists() }?.copyTo(File(tmp, "crash.txt"), true)
        // с Shizuku/root — собранное глубокой проверкой и программы DSP (оболочка копирует в папку приложения, пакуем сами)
        if (ShizukuBridge.shellOk()) runCatching { val tp = tmp.absolutePath
            ShizukuBridge.exec("cp -r ${DspLearn.DIR}/deep '$tp/' 2>/dev/null; cp ${DspLearn.DIR}/CarSound_DSP_report.txt '$tp/' 2>/dev/null; chmod -R 777 '$tp' 2>/dev/null; echo ok") }
        val name = "CarSound_report_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date()) + ".zip"
        val zf = File(own, "dev_report.zip")
        runCatching {
            java.util.zip.ZipOutputStream(java.io.BufferedOutputStream(java.io.FileOutputStream(zf))).use { z ->
                fun add(f: File, path: String) {
                    if (f.isDirectory) { f.listFiles()?.sortedBy { it.name }?.forEach { add(it, "$path/${it.name}") }; return }
                    if (!f.canRead() || f.length() > 64L * 1024 * 1024) return
                    runCatching { f.inputStream().use { i -> z.putNextEntry(java.util.zip.ZipEntry(path.trimStart('/'))); i.copyTo(z); z.closeEntry() } }
                }
                tmp.listFiles()?.sortedBy { it.name }?.forEach { add(it, it.name) }
            }
        }.onFailure { tmp.deleteRecursively(); return null }
        if (ShizukuBridge.shellOk()) runCatching { ShizukuBridge.exec("rm -rf '${tmp.absolutePath}'") }
        tmp.deleteRecursively()
        val uri = runCatching {
            val cv = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name); put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/zip")
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/CarSound_DSP") }
            val u = c.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)!!
            c.contentResolver.openOutputStream(u)!!.use { o -> zf.inputStream().use { it.copyTo(o) } }; u
        }.getOrNull()
        if (uri != null) { zf.delete(); c.getSharedPreferences("learn", 0).edit().putString("zip", uri.toString()).apply() }
        return uri
    }
}
