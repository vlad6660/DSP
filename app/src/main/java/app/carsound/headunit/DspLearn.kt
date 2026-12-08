package app.carsound

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Обучение DSP любой магнитолы — без знания её чипа заранее.
 *
 * Встроенное DSP-приложение магнитолы где-то хранит то, что ты в нём крутишь, и как-то передаёт это в чип.
 * Приложение фотографирует систему до и после того, как ты меняешь ОДНУ настройку в родном DSP, и находит, что изменилось:
 *  • настройки Android (settings system/global/secure),
 *  • системные свойства (getprop),
 *  • файлы самого DSP-приложения (shared_prefs, базы) — их видно, если Shizuku работает с правами root,
 *  • журнал (logcat) за это время: команды в MCU/чип, setParameters звуковому HAL.
 * Найденные ключи можно сразу проверить: приложение само меняет значение туда-обратно, ты слушаешь, меняется ли звук.
 * Что подтвердилось — запоминается («выученные регуляторы») и потом управляется из приложения; исходные значения
 * сохраняются, чтобы вернуть магнитолу как было.
 */
object DspLearn {
    /** Где копятся отчёты и APK — Download/CarSound_DSP (оттуда их можно переслать). */
    const val DIR = "/sdcard/Download/CarSound_DSP"
    /** Для тестов: своя «оболочка» вместо Shizuku. */
    @Volatile var testSh: ((String) -> String)? = null
    private fun sh(cmd: String): String = testSh?.invoke(cmd) ?: ShizukuBridge.exec(cmd)
    fun ready(): Boolean = if (Remote.isClient()) Dev.hb("ready") else ShizukuBridge.shellOk() || Root.known == true || TwDsp.present()   // Topway: регистры MCU видны и без прав
    fun isRoot(): Boolean = sh("id -u").trim().startsWith("0")
    private fun stamp() = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    /** Пакеты, похожие на звук/DSP магнитолы (кроме нашего и плееров). */
    /** Только настоящие DSP-приложения магнитолы. Раньше хватало подстроки в имени («amp», «sound», «hct»…) — на телефоне так
     *  находилась, например, игра. Теперь: известные платформы магнитол по началу имени, либо СИСТЕМНОЕ приложение,
     *  у которого целое слово имени — dsp/akm/eq/amp/audio_setting… (игры и обычные приложения не системные). */
    private val VENDOR = listOf("android.car.app.", "com.syu.", "com.microntek.", "android.microntek.", "com.tw.", "com.hct.", "com.lsec.", "com.fyt.", "com.ts.", "com.autochips.",
        // ещё платформы китайских магнитол и экранов: Hzbhd (MTK 8227/8259), Wits/KSW и Choiceway (экраны BMW/Audi/Benz), Roadrover, Zhonghong,
        // ATOTO, NWD, Teyes, Allwinner T3/T507
        "com.hzbhd.", "com.wits.", "com.szchoiceway.", "com.roadrover.", "com.zhonghong.", "com.atoto.", "com.nwd.", "com.teyes.", "com.softwinner.", "com.allwinnertech.")
    private val WORD = Regex("^(dsp\\w*|\\w*dsp|akm\\w*|eq|equalizer|amp|amplifier|audio_?settings?|sound_?settings?|soundeffects?|carsound\\w*)$", RegexOption.IGNORE_CASE)
    /** Подпись приложения в лаунчере: на магнитолах Qualcomm/MTK/Unisoc пакет называется как угодно, а в меню — «DSP», «Эквалайзер», «音效».
     *  Только целые слова и только системные приложения (игры и обычные приложения сюда не попадают). */
    private val LABEL = Regex("(^|[^\\p{L}])(dsp|eq|equali[sz]er|эквалайзер|еквалайзер|аудиопроцессор|усилитель|amplifier|audio settings|sound settings|настройки звука|音效|均衡器|音场)($|[^\\p{L}])", RegexOption.IGNORE_CASE)
    private fun labelDsp(c: Context, ai: android.content.pm.ApplicationInfo): Boolean = runCatching {
        val l = c.packageManager.getApplicationLabel(ai).toString(); l != ai.packageName && LABEL.containsMatchIn(l) }.getOrDefault(false)
    /** Список читается один раз за запуск (раздел «Магнитола» перерисовывается часто — каждый раз опрашивать Android незачем). */
    @Volatile private var pkCache: List<String>? = null
    fun dspPackages(c: Context): List<String> = pkCache ?: scanPackages(c).also { pkCache = it }
    private fun scanPackages(c: Context): List<String> = runCatching { c.packageManager.getInstalledApplications(0) }.getOrDefault(emptyList())
        .filter { ai -> val n = ai.packageName; if (n == c.packageName) return@filter false
            val sys = ai.flags and (android.content.pm.ApplicationInfo.FLAG_SYSTEM or android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            val words = n.split('.')
            val vendor = VENDOR.any { n.startsWith(it) } && (n.contains("dsp", true) || n.contains("audio", true) || n.contains("sound", true) || n.contains("eq", true) || n.contains("amp", true) || n.startsWith("com.syu.ms"))
            vendor || (sys && (words.drop(1).any { WORD.matches(it) } || labelDsp(c, ai))) }
        .map { it.packageName }
        .filterNot { n -> listOf("soundpicker", "soundrecorder", "maxmpz", "spotify", "youtube", "google").any { n.contains(it, true) } }
        .sorted()

    /** Сохранить APK DSP-приложений и сведения о них (активности, службы, провайдеры, права) — для разбора. */
    fun extract(c: Context): String {
        val out = StringBuilder(); sh("mkdir -p $DIR")
        for (p in dspPackages(c)) {
            val paths = sh("pm path $p").lines().mapNotNull { it.trim().removePrefix("package:").takeIf { s -> s.endsWith(".apk") } }
            paths.forEachIndexed { i, ap -> val dst = "$DIR/$p" + (if (paths.size > 1) "_$i" else "") + ".apk"; sh("cp '$ap' '$dst' && chmod 666 '$dst'"); out.append("✔ ").append(dst.substringAfterLast('/')).append('\n') }
            sh("dumpsys package $p > '$DIR/$p.dumpsys.txt' 2>&1; chmod 666 '$DIR/$p.dumpsys.txt'")
        }
        if (out.isEmpty()) out.append("DSP-приложений магнитолы не нашёл.\n")
        out.append("\nПапка: Download/CarSound_DSP"); return out.toString()
    }

    /** Глубокая проверка (только чтение): какой чип, через что DSP-приложение им управляет, его настройки и файлы программы чипа.
     *  Всё складывается в Download/CarSound_DSP/CarSound_DSP_<дата>.zip — этот архив и надо прислать. */
    /** Признаки магнитолы — на случай, если её DSP-приложение называется необычно. Считается один раз за запуск, быстро:
     *  нет телефонной связи; «аккумулятор» всегда на зарядке и 100 % (или его нет); экран от природы горизонтальный;
     *  в свойствах прошивки есть MCU/CAN-шина; Android Automotive. */
    class HuGuess(val yes: Boolean, val signs: List<String>)
    @Volatile private var huCache: HuGuess? = null
    fun headUnit(c: Context): HuGuess = huCache ?: guessHu(c).also { huCache = it }
    private fun guessHu(c: Context): HuGuess {
        val pm = c.packageManager; val s = ArrayList<String>()
        if (dspPackages(c).isNotEmpty()) s.add("DSP-приложение магнитолы")
        val auto = runCatching { pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_AUTOMOTIVE) }.getOrDefault(false); if (auto) s.add("Android Automotive")
        if (!runCatching { pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TELEPHONY) }.getOrDefault(true)) s.add("нет телефонной связи")
        runCatching { val b = c.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
            if (b != null) { val present = b.getBooleanExtra(android.os.BatteryManager.EXTRA_PRESENT, true); val plugged = b.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0)
                val lvl = b.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1); val sc = b.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100)
                if (!present || (plugged != 0 && lvl * 100 >= sc * 100)) s.add("питание от сети, «батарея» всегда 100 %") } }
        runCatching { val dm = c.resources.displayMetrics; val rot = (c.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.rotation
            val natLand = if (rot == android.view.Surface.ROTATION_0 || rot == android.view.Surface.ROTATION_180) dm.widthPixels > dm.heightPixels else dm.heightPixels > dm.widthPixels
            if (natLand) s.add("экран от природы горизонтальный") }
        runCatching { val pr = ProcessBuilder("getprop").redirectErrorStream(true).start(); val out = pr.inputStream.bufferedReader().readText(); pr.waitFor()
            if (Regex("\\[[^\\]]*(mcu|canbus|can_type|carsetting|car_model|sys\\.fyt|ro\\.fyt|syu)[^\\]]*\\]", RegexOption.IGNORE_CASE).containsMatchIn(out)) s.add("в прошивке есть MCU/CAN-шина") }
        val yes = auto || s.contains("DSP-приложение магнитолы") || s.size >= 2
        return HuGuess(yes, s)
    }

    /** То, что приложение видит само, без прав: устройство, Android, выходы звука, признаки магнитолы, DSP-приложения. */
    fun appInfo(c: Context, pk: List<String>): String {
        val b = StringBuilder()
        b.append("=== CarSound: сведения о магнитоле ===\n").append(java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date()))
        b.append("\nПриложение: ").append(runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrDefault("?"))
        b.append("\nУстройство: ").append(android.os.Build.MANUFACTURER).append(' ').append(android.os.Build.MODEL).append(" · ").append(android.os.Build.DEVICE).append(" · плата ").append(android.os.Build.BOARD).append(" · железо ").append(android.os.Build.HARDWARE)
        if (android.os.Build.VERSION.SDK_INT >= 31) b.append(" · SoC ").append(android.os.Build.SOC_MANUFACTURER).append(' ').append(android.os.Build.SOC_MODEL)
        b.append("\nAndroid: ").append(android.os.Build.VERSION.RELEASE).append(" (SDK ").append(android.os.Build.VERSION.SDK_INT).append(") · ").append(android.os.Build.DISPLAY)
        val hu = headUnit(c); b.append("\nПохоже на магнитолу: ").append(if (hu.yes) "да" else "нет").append(" — ").append(hu.signs.joinToString().ifEmpty { "признаков нет" })
        b.append("\nОболочка (" + ShizukuBridge.shellName() + "): ").append(if (ShizukuBridge.shellOk()) (if (isRoot()) "root" else "оболочка") else "нет")
        b.append("\nПлатформа: ").append(HeadUnit.platform(c))
        if (HeadUnit.Fyt.state.ok) b.append("\nFYT: ").append(FytDsp.describe())
        // Topway: тип чипа и регистры звука — прямо из MCU (TWUtil), без записей; ro.tw.version — поколение прошивки
        if (TwDsp.present()) { runCatching { if (TwDsp.chip < 0 || TwDsp.regs == null) TwDsp.probe(c) }
            b.append("\n").append(TwDsp.describe(c)).append("\nro.tw.version: ").append(runCatching { sh("getprop ro.tw.version").trim() }.getOrDefault(""))
            TwDsp.regs?.let { r -> b.append("\nрегистры: ").append(r.joinToString(",") { (it.toInt() and 255).toString() }) } }
        b.append("\n\n=== DSP-приложения ===")
        for (p in pk) { val v = runCatching { c.packageManager.getPackageInfo(p, 0) }.getOrNull(); b.append("\n").append(p).append("  ").append(v?.versionName ?: "?").append(" (").append(if (android.os.Build.VERSION.SDK_INT >= 28) v?.longVersionCode ?: 0 else 0).append(")") }
        if (pk.isEmpty()) b.append("\nне найдены")
        b.append("\n\n=== Выходы звука (как их видит Android) ===")
        runCatching { val am = c.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            b.append("\nЧастота по умолчанию: ").append(am.getProperty(android.media.AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)).append(" Гц, буфер ").append(am.getProperty(android.media.AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER))
            for (d in am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)) b.append("\n• тип ").append(d.type).append(" «").append(d.productName).append("» каналы ").append(d.channelCounts.joinToString().ifEmpty { "любые" }).append(" · маски ").append(d.channelMasks.joinToString { Integer.toHexString(it) }).append(" · Гц ").append(d.sampleRates.joinToString().ifEmpty { "любые" }) }
        b.append("\n"); return b.toString()
    }

    /** Последний ZIP для отправки (content:// из «Загрузок» — его видят Диск, мессенджеры и любые приложения). */
    fun lastZip(c: Context): android.net.Uri? = c.getSharedPreferences("learn", 0).getString("zip", null)?.let { android.net.Uri.parse(it) }
    fun hasDeep(): Boolean = sh("[ -d $DIR/deep ] && echo y").trim() == "y"

    /** Упаковать собранное (папка deep + сводка) в обычный ZIP от имени самого приложения.
     *  Архив, который создал root/оболочка (deep.tgz), другие приложения часто не видят и не могут прочитать — Google Диск,
     *  Gemini, мессенджеры его не берут. ZIP, записанный приложением в «Загрузки» через MediaStore, — обычный файл для всех. */
    fun packZip(c: Context): String {
        val own = c.getExternalFilesDir(null) ?: return "Нет папки приложения"
        val tmp = File(own, "deep_pack"); val tp = tmp.absolutePath
        // root/оболочка копирует в папку приложения (её приложение читает без разрешений), дальше пакуем сами
        sh("rm -rf '$tp'; mkdir -p '$tp'; cp -r $DIR/deep '$tp/' 2>/dev/null; cp $DIR/CarSound_DSP_report.txt '$tp/' 2>/dev/null; chmod -R 777 '$tp' 2>/dev/null; echo ok")
        val appTxt = File(own, "CarSound_DSP_report.txt")
        val name = "CarSound_DSP_${stamp()}.zip"
        val zf = File(own, "CarSound_DSP.zip"); var files = 0
        runCatching {
            java.util.zip.ZipOutputStream(java.io.BufferedOutputStream(java.io.FileOutputStream(zf))).use { z ->
                fun add(f: File, path: String) {
                    if (f.isDirectory) { f.listFiles()?.sortedBy { it.name }?.forEach { add(it, "$path/${it.name}") }; return }
                    if (!f.canRead() || f.length() > 64L * 1024 * 1024) return
                    runCatching { f.inputStream().use { i -> z.putNextEntry(java.util.zip.ZipEntry(path.trimStart('/'))); i.copyTo(z); z.closeEntry(); files++ } }
                }
                tmp.listFiles()?.forEach { add(it, it.name) }
                if (files == 0 && appTxt.canRead()) add(appTxt, appTxt.name)
            }
        }.onFailure { return "ZIP не получился: ${it.message}" }
        sh("rm -rf '$tp'")
        if (files == 0) { zf.delete(); return "Нечего паковать — сначала запусти глубокую проверку" }
        // в «Загрузки» от имени приложения
        val uri = runCatching {
            val cv = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name); put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/zip")
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/CarSound_DSP") }
            val u = c.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)!!
            c.contentResolver.openOutputStream(u)!!.use { o -> zf.inputStream().use { it.copyTo(o) } }; u
        }.getOrNull()
        val kb = maxOf(1, zf.length() / 1024)
        if (uri != null) { c.getSharedPreferences("learn", 0).edit().putString("zip", uri.toString()).apply(); zf.delete() }
        else c.getSharedPreferences("learn", 0).edit().remove("zip").apply()   // file:// отдавать другим приложениям Android не даёт — только путь
        return if (uri != null) "✔ ZIP: Download/CarSound_DSP/$name ($kb КБ, файлов: $files)" else "✔ ZIP: ${zf.absolutePath} ($kb КБ)"
    }

    @Volatile var deepStop = false
    /** Запускает сценарий отдельно (не держит приложение), каждые 2 с читает шаг и отдаёт его в onStep. Не дольше 6 минут —
     *  потом останавливает и пакует то, что успело собраться. */
    fun deep(c: Context, onStep: (String) -> Unit = {}): String {
        val script = runCatching { c.assets.open("deep.sh").readBytes() }.getOrNull() ?: return "Нет сценария проверки"
        val pk = (dspPackages(c) + runCatching { c.packageManager.getInstalledPackages(0).map { it.packageName }.filter { it.startsWith("android.car.app") } }.getOrDefault(emptyList()))
            .distinct().filter { it != c.packageName }
        val b64 = android.util.Base64.encodeToString(script, android.util.Base64.NO_WRAP)
        val D = "$DIR/deep"; deepStop = false
        // прошлый запуск — по номеру процесса (не pkill -f по имени: он убивал и саму команду запуска, в которой это имя есть)
        val kill = "P=\$(cat /data/local/tmp/cs_deep.pid 2>/dev/null); [ -n \"\$P\" ] && { pkill -P \$P 2>/dev/null; kill \$P 2>/dev/null; }; rm -f /data/local/tmp/cs_deep.pid"
        // сведения, которые видит само приложение (без root): модель, Android, выходы звука, признаки магнитолы — в начало сводки
        val app64 = android.util.Base64.encodeToString(appInfo(c, pk).toByteArray(), android.util.Base64.NO_WRAP)
        sh("echo '$app64' | base64 -d > /data/local/tmp/cs_deep_app.txt")
        sh("$kill; rm -rf $D; echo '$b64' | base64 -d > /data/local/tmp/cs_deep.sh && (nohup sh /data/local/tmp/cs_deep.sh --full '${pk.joinToString(" ")}' < /dev/null > /data/local/tmp/cs_deep.log 2>&1 & echo \$! > /data/local/tmp/cs_deep.pid) ; echo started")
        val t0 = System.currentTimeMillis(); var last = ""; var stopped = false
        while (true) {
            Thread.sleep(2000)
            val st = sh("cat $D/.step 2>/dev/null; echo; cat $D/.done 2>/dev/null").trim()
            if (st.endsWith("done")) break
            val step = st.lines().firstOrNull()?.trim().orEmpty()
            val sec = (System.currentTimeMillis() - t0) / 1000
            if (step.isEmpty() || step == "ok") { val s0 = "Глубокая проверка: запускаю… (${sec} с)"; if (sec >= 20) { val lg = sh("tail -n 3 /data/local/tmp/cs_deep.log 2>/dev/null").trim(); if (lg.isNotEmpty() && lg != "ok") onStep("$s0\n$lg") else onStep(s0) } else onStep(s0) }
            if (step.isNotEmpty() && step != "ok") { val s2 = "Глубокая проверка: $step (${sec} с)"; if (s2 != last) { last = s2; onStep(s2) } }
            if (deepStop || sec > 360) { stopped = true
                sh("$kill; sh /data/local/tmp/cs_deep.sh --report '${pk.joinToString(" ")}'; rm -f $DIR/deep.tgz; { echo SIZE 0; echo TXT \$(stat -c %s $DIR/CarSound_DSP_report.txt); } > $D/.result"); break }
        }
        val r = sh("cat $D/.result 2>/dev/null")
        val size = Regex("SIZE (\\d+)").find(r)?.groupValues?.get(1)?.toLongOrNull() ?: 0
        val chips = Regex("CHIP\\s+(\\d+)\\s+(\\S+)").findAll(r).map { "${it.groupValues[2]} (${it.groupValues[1]} упоминаний)" }.toList()
        val akm = Regex("AKM_FILES (\\d+)").find(r)?.groupValues?.get(1) ?: "?"
        val sb = StringBuilder()
        if (stopped) sb.append(if (deepStop) "Остановлено. " else "Шло дольше 6 минут — остановил. ").append("Упаковал то, что успело собраться.\n\n")
        var txt = Regex("TXT (\\d+)").find(r)?.groupValues?.get(1)?.toLongOrNull() ?: 0
        if (txt <= 0) { // сводки нет (сценарий не дошёл) — собрать хотя бы её
            sh("sh /data/local/tmp/cs_deep.sh --report '${pk.joinToString(" ")}'"); txt = sh("stat -c %s $DIR/CarSound_DSP_report.txt 2>/dev/null").trim().toLongOrNull() ?: 0 }
        if (txt <= 0) runCatching { // совсем закрытая система: хотя бы то, что видит приложение, — в его собственную папку
            val f = java.io.File(c.getExternalFilesDir(null), "CarSound_DSP_report.txt"); f.writeText(appInfo(c, pk)); sb.append("✔ Сводка (только то, что видно приложению): ").append(f.absolutePath).append("\n") }
        if (txt > 0) sb.append("✔ Сводка текстом: Download/CarSound_DSP/CarSound_DSP_report.txt (").append(maxOf(1, txt / 1024)).append(" КБ)\n")
        val zipMsg = packZip(c)
        if (zipMsg.startsWith("✔")) sb.append(zipMsg).append("\n").append("Этот ZIP можно отправить куда угодно — кнопка «📤 Отправить архив».").append("\n\n")
        else sb.append("Архив не получился — система его не дала. Сводки текстом хватит для начала.\n\n")
        sb.append("DSP-приложения: ").append(pk.joinToString().ifEmpty { "не найдены (это телефон? проверку делай на магнитоле)" }).append('\n')
        if (!stopped) { sb.append("Файлы прошивки с упоминанием AKM: ").append(akm).append('\n')
            sb.append(if (chips.isEmpty()) "Модель чипа в файлах не названа — её видно по архиву." else "Похоже на чип: " + chips.joinToString()) }
        sb.append("\n\nАрхив лежит в Download/CarSound_DSP. Чтобы приложение научилось управлять этим DSP напрямую, отправь сводку и архив автору — Instagram в «О программе».")
        return sb.toString()
    }

    // ---------- проверка: какой DSP/чип и какими способами им можно управлять ----------
    class Way(val ok: Boolean, val title: String, val detail: String)
    @Volatile var ways: List<Way>? = null
    /** Проверка магнитолы — один раз: результат хранится, при следующих запусках виден сразу (↻ — проверить заново). */
    fun waysSaved(c: Context): List<Way>? { ways?.let { return it }
        return runCatching { val a = org.json.JSONArray(prefs(c).getString("ways", null) ?: return null)
            (0 until a.length()).map { val o = a.getJSONObject(it); Way(o.optBoolean("ok"), o.optString("t"), o.optString("d")) } }.getOrNull()?.also { ways = it } }
    /** Известные звуковые процессоры и усилители (имя драйвера на шине I²C → что это). */
    private val CHIPS = linkedMapOf(
        "ak7738" to "AKM AK7738 — DSP", "ak7739" to "AKM AK7739 — DSP", "ak7604" to "AKM AK7604 — DSP", "ak7601" to "AKM AK7601 — DSP", "ak4" to "AKM — кодек",
        "tef668" to "NXP TEF668x — тюнер с DSP", "saf77" to "NXP SAF775x — DSP", "tda7419" to "ST TDA7419 — звуковой процессор", "tda7719" to "ST TDA7719 — звуковой процессор",
        "tda7729" to "ST TDA7729 — звуковой процессор", "tda7388" to "ST TDA7388 — усилитель 4×41 Вт (без DSP)", "tda7850" to "ST TDA7850 — усилитель (без DSP)", "fda" to "ST FDA — цифровой усилитель",
        "adau" to "Analog Devices ADAU — DSP", "bd37" to "ROHM BD37xxx — звуковой процессор", "bd34" to "ROHM BD34xxx — звуковой процессор", "pt231" to "PTC PT231x — звуковой процессор",
        "tas" to "TI TAS — цифровой усилитель/DSP", "tfa98" to "NXP TFA98xx — умный усилитель", "aw88" to "Awinic — умный усилитель", "speaker_amp" to "усилитель динамика", "nau88" to "Nuvoton NAU88 — кодек", "es8" to "Everest ES8xxx — кодек")
    private fun has(c: Context, p: String) = runCatching { c.packageManager.getPackageInfo(p, 0); true }.getOrDefault(false)
    fun detect(c: Context): List<Way> {
        val w = ArrayList<Way>()
        val root = isRoot()
        w.add(Way(ShizukuBridge.shellOk(), if (ShizukuBridge.granted()) "Shizuku" else if (AdbLocal.ready()) "Встроенный ADB" else "Shizuku или встроенный ADB", if (root) "работает с правами root — видно всё, вплоть до файлов DSP-приложения" else "права оболочки — настройки системы, свойства, журнал"))
        w.add(Way(has(c, "com.syu.ms"), "FYT (com.syu.ms)", "прямое управление DSP по протоколу FYT — без обучения"))
        if (has(c, "com.tw.service") || runCatching { Class.forName("android.tw.john.TWUtil"); true }.getOrDefault(false)) w.add(Way(true, "Topway TS", if (TwDsp.eqChipOk(TwDsp.knownChip(c))) "эквалайзер чипа " + TwDsp.chipName(TwDsp.knownChip(c)) + " — напрямую через TWUtil, без обучения; остальное — обучение" else "платформа найдена (TWUtil) — управление через обучение"))
        if (has(c, "android.microntek.service") || has(c, "com.microntek.controlsettings")) w.add(Way(true, "Microntek MTCD/MTCE", "платформа найдена — управление через обучение"))
        if (has(c, "com.hct.service") || has(c, "com.hct.carsettings")) w.add(Way(true, "HCT", "платформа найдена — управление через обучение"))
        // остальные известные платформы (Teyes, Hzbhd, Wits/KSW, Choiceway, Roadrover, ATOTO, Allwinner…) — по признакам прошивки
        val pl = HeadUnit.platform(c)
        if (pl !in setOf("FYT (com.syu.ms)", "Topway TS (TWUtil)", "Microntek MTCD/MTCE", "HCT", "неизвестная") && !pl.startsWith("MTK")) w.add(Way(true, pl, "платформа найдена — управление через обучение"))
        // FYT: какой чип назвала сама служба и можно ли задержки чипом (эксперимент — в карточке «🎛 DSP магнитолы»)
        if (HeadUnit.Fyt.state.ok) w.add(Way(FytDsp.canDelay(), "Каналы чипа FYT", FytDsp.describe()))
        // MT8768 и родня: служба «car» и родное DSP под другим именем — те же команды, что у AK7604, после пробы на слух
        if (Ak7604.present(c)) w.add(Way(true, "Служба car (MTK)", "чип AKM AK7604 — прямое управление после пробы"))
        else if (Ak7604.family(c)) w.add(Way(true, "Служба car (MTK)", "родное DSP той же платформы, что у AK7604, — нажми «▶ Проба AK7604»: если левый передний стихнет, управление работает"))
        val pk = dspPackages(c)
        w.add(Way(pk.isNotEmpty(), "DSP-приложение магнитолы", pk.joinToString().ifEmpty { "не найдено" } + if (pk.any { it.contains("akm", true) }) " · чип AKM" else ""))
        // чипы на шине I²C
        val i2c = sh("for d in /sys/bus/i2c/devices/*; do n=$(cat \$d/name 2>/dev/null); [ -n \"\$n\" ] && echo \"\$(basename \$d)=\$n\"; done").lines().filter { it.contains('=') }
        val found = i2c.mapNotNull { l -> val n = l.substringAfter('=').lowercase(); CHIPS.entries.firstOrNull { n.contains(it.key) }?.let { "${it.value} (${l.substringBefore('=')})" } }
        w.add(Way(found.isNotEmpty(), "Звуковые чипы на шине I²C", found.joinToString("; ").ifEmpty { "не видны — у бюджетных магнитол DSP обычно за MCU, тогда работает обучение" }))
        // ALSA-микшер: у многих магнитол EQ/задержки/громкость каналов — это регуляторы кодека
        val mix = sh("(command -v tinymix || ls /system/bin/tinymix /vendor/bin/tinymix) 2>/dev/null").trim()
        if (mix.isNotEmpty()) { val ctl = mixer(); val dspCtl = ctl.keys.filter { Regex("eq|delay|bass|treble|fade|balance|loud|gain|vol|dsp|filter|bypass", RegexOption.IGNORE_CASE).containsMatchIn(it) }
            w.add(Way(ctl.isNotEmpty(), "ALSA-микшер (tinymix)", "${ctl.size} регуляторов, похожих на звук: ${dspCtl.size}" + if (dspCtl.isNotEmpty()) " (" + dspCtl.take(6).joinToString() + "…)" else "")) }
        else w.add(Way(false, "ALSA-микшер (tinymix)", "нет tinymix в прошивке"))
        w.add(Way(true, "Обучение", "работает с любым чипом: меняешь настройку в родном DSP — приложение находит, где она живёт"))
        ways = w; runCatching { val a = org.json.JSONArray(); for (x in w) a.put(org.json.JSONObject().put("ok", x.ok).put("t", x.title).put("d", x.detail))
            prefs(c).edit().putString("ways", a.toString()).putLong("waysAt", System.currentTimeMillis()).apply() }; return w
    }
    /** Регуляторы ALSA-микшера: имя → значение. */
    fun mixer(): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        for (l in sh("tinymix 2>/dev/null").lines()) { val p = l.split('\t'); if (p.size >= 5 && p[0].trim().toIntOrNull() != null) m[p[3].trim()] = p.drop(4).joinToString(" ").trim() }
        return m
    }

    // ---------- снимок «до» и «после» ----------
    class Snap(val lines: Map<String, String>)
    @Volatile var before: Snap? = null; @Volatile var beforeAt = 0L

    private fun kv(prefix: String, text: String, sep: Char = '='): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        for (l in text.lines()) { val i = l.indexOf(sep); if (i <= 0) continue; m["$prefix${l.substring(0, i).trim()}"] = l.substring(i + 1).trim() }
        return m
    }
    fun snapshot(c: Context): Snap {
        val m = LinkedHashMap<String, String>()
        for (ns in listOf("system", "global", "secure")) m.putAll(kv("settings/$ns/", sh("settings list $ns")))
        // getprop: [ключ]: [значение]
        for (l in sh("getprop").lines()) { val r = Regex("""\[(.+?)]: \[(.*)]""").find(l) ?: continue; m["prop/${r.groupValues[1]}"] = r.groupValues[2] }
        // файлы DSP-приложений: с root читаем их настройки напрямую
        if (isRoot()) for (p in dspPackages(c)) {
            for (f in sh("ls /data/data/$p/shared_prefs/ 2>/dev/null").lines().map { it.trim() }.filter { it.endsWith(".xml") }) {
                val xml = sh("cat '/data/data/$p/shared_prefs/$f'")
                for (r in Regex("""<(\w+) name="([^"]+)"(?: value="([^"]*)")?\s*/?>([^<]*)""").findAll(xml)) m["prefs/$p/$f/${r.groupValues[2]}"] = (r.groupValues[3].ifEmpty { r.groupValues[4] }).trim()
            }
            // базы: размер и контрольная сумма — видно, какая меняется
            for (f in sh("ls /data/data/$p/databases/ 2>/dev/null").lines().map { it.trim() }.filter { it.isNotEmpty() && !it.endsWith("-journal") })
                m["db/$p/$f"] = sh("md5sum '/data/data/$p/databases/$f' 2>/dev/null").substringBefore(' ').trim()
        }
        for ((k, v) in mixer()) m["mix/$k"] = v
        // Topway: регистры звука прямо из MCU (TWUtil) — родной EQ пишет туда, а не в настройки и файлы: раньше обучение было слепым
        if (TwDsp.present()) TwDsp.readRegs()?.forEachIndexed { i, b -> if (TwDsp.learnOk(i)) m["tw/$i"] = (b.toInt() and 255).toString() }
        // файлы системы, куда прошивки пишут звук
        for (path in listOf("/data/misc/audio", "/mnt/vendor/persist/audio", "/persist/audio", "/data/vendor/audio")) {
            for (f in sh("ls $path 2>/dev/null").lines().map { it.trim() }.filter { it.isNotEmpty() }) m["file$path/$f"] = sh("md5sum '$path/$f' 2>/dev/null").substringBefore(' ').trim()
        }
        return Snap(m)
    }
    fun start(c: Context) { sh("logcat -c"); before = snapshot(c); beforeAt = System.currentTimeMillis() }

    class Change(val key: String, val old: String?, val new: String?)
    class Result(val changes: List<Change>, val log: List<String>, val file: String)

    /** Что изменилось после того, как пользователь подвинул настройку в родном DSP. */
    fun finish(c: Context): Result {
        val a = before ?: Snap(emptyMap()); val b = snapshot(c)
        val keys = (a.lines.keys + b.lines.keys).toSortedSet()
        // шумные ключи, которые меняются сами по себе
        val noise = Regex("""(time|uptime|boot|battery|wifi|bluetooth|location|screen_off|last_|_timestamp|ntp|net\.|gsm\.|ril\.|sys\.usb|vold|dalvik|init\.svc|debug\.tracing|heapprofd|ro\.boottime|persist\.sys\.dalvik|service\.bootanim|sys\.sysctl|logd)""", RegexOption.IGNORE_CASE)
        val ch = ArrayList(keys.mapNotNull { k -> val o = a.lines[k]; val n = b.lines[k]; if (o != n && !noise.containsMatchIn(k)) Change(k, o, n) else null })
        val logKeys = Regex("""dsp|eq|akm|delay|fader|balance|bass|treble|loud|reverb|echo|surround|field|setparam|set_param|mcu|serial|tty|i2c|spi|sound|audio_?hal|gain|volume|phase|filter|crossover""", RegexOption.IGNORE_CASE)
        val log = sh("logcat -d -v brief").lines().filter { logKeys.containsMatchIn(it) && !it.contains("app.carsound") }.takeLast(400)
        ch.addAll(params(c, log))
        val sb = StringBuilder("Обучение DSP магнитолы · ${Date()}\n").append(HeadUnit.platform(c)).append('\n')
            .append("Пакеты DSP: ").append(dspPackages(c).joinToString()).append('\n').append("root через " + ShizukuBridge.shellName() + ": ").append(isRoot()).append("\n\n— Изменилось (${ch.size}) —\n")
        for (x in ch) sb.append(x.key).append(": ").append(x.old ?: "∅").append(" → ").append(x.new ?: "∅").append('\n')
        sb.append("\n— Журнал за это время (${log.size} строк) —\n"); log.forEach { sb.append(it).append('\n') }
        sh("mkdir -p $DIR"); val f = "$DIR/learn_${stamp()}.txt"
        runCatching { File(c.cacheDir, "learn.txt").writeText(sb.toString()); sh("cp '${File(c.cacheDir, "learn.txt").absolutePath}' '$f' && chmod 666 '$f'") }
        last = Result(ch, log, f); return last!!
    }
    @Volatile var last: Result? = null

    /** Многие прошивки (MTK, Qualcomm, Unisoc) шлют DSP в звуковой драйвер командой setParameters("ключ=значение") — снимок её не видит,
     *  а журнал видит. Берём такие пары из журнала: «param/ключ», управлять ими можно тем же setParameters. */
    private val PARAM_SKIP = Regex("^(routing|screen|rotation|bt_|bt|a2dp|hfp|sco|g_call|card|device|input_source|connect|disconnect|pid|uid|tid|io|calling|format|channels|sampling_rate|frame_count|stream|usb|hdmi|fm_|tty_mode|mode|reconfig|suspend|offload|vr_|hotword|wfd|mic|voice|call)", RegexOption.IGNORE_CASE)
    fun params(c: Context, log: List<String>): List<Change> {
        val seen = LinkedHashMap<String, String>()
        for (l in log) { if (!Regex("set_?param", RegexOption.IGNORE_CASE).containsMatchIn(l)) continue
            for (m in Regex("""([A-Za-z_][A-Za-z0-9_.\-]{2,40})=([^\s;,"')\]]{1,40})""").findAll(l.substringAfter("aram", l))) {
                val k = m.groupValues[1]; if (PARAM_SKIP.containsMatchIn(k)) continue; seen[k] = m.groupValues[2] } }
        return seen.entries.take(30).map { (k, v) -> Change("param/$k", readParam(c, k), v) }.filter { it.old != it.new }
    }
    private fun am(c: Context) = c.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
    private fun readParam(c: Context, k: String): String? = runCatching { am(c).getParameters(k) }.getOrNull()
        ?.split(';')?.map { it.trim() }?.firstOrNull { it.startsWith("$k=") }?.substringAfter('=')?.takeIf { it.isNotEmpty() }

    // ---------- проверка и запоминание найденных регуляторов ----------
    /** Ответ оболочки — команда прошла? Раньше любой ответ считался успехом: Shizuku не запущен («ERR …»), нет прав,
     *  исключение Android — а приложение помнило значение как отправленное и больше его не слало. Теперь: код выхода
     *  (метка «@rc=») и явные ошибки. */
    fun okOut(r: String): Boolean {
        if (r.startsWith("ERR")) return false
        val rc = Regex("@rc=(\\d+)").findAll(r).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()
        if (rc != null) return rc == 0
        return !Regex("Exception|Permission denied|not permitted|Failed to|can't read|Invalid mixer|Error:", RegexOption.IGNORE_CASE).containsMatchIn(r)
    }
    /** Записать значение туда, откуда оно пришло (settings / prop / prefs). Возвращает, принято ли.
     *  stop — сюда собираются пакеты, которые надо перезапустить (ручки в файлах родного DSP): один перезапуск на пачку, а не на каждую ручку. */
    fun write(c: Context, key: String, v: String?, stop: MutableSet<String>? = null): Boolean { if (Remote.isClient()) return false
        // значения и имена приходят из прошивки (снимки настроек) — в команду оболочки без кавычек и спецсимволов
        val q = (v ?: "").replace("'", ""); val qs = q.replace(Regex("[;&|`$<>\\\n\"#]"), "")
        return when {
            key.startsWith("settings/") -> { val (ns0, k0) = key.removePrefix("settings/").split('/', limit = 2); val ns = ns0.filter { it.isLetter() }; val k = k0.replace("'", ""); okOut(if (v == null) sh("settings delete $ns '$k'; echo @rc=\$?") else sh("settings put $ns '$k' '$q'; echo @rc=\$?")) }
            key.startsWith("prop/") -> okOut(sh("setprop '${key.removePrefix("prop/").replace("'", "")}' '$q'; echo @rc=\$?"))
            key.startsWith("prefs/") -> { val parts = key.removePrefix("prefs/").split('/', limit = 3); if (parts.size < 3 || !isRoot()) return false
                val (p, f, k) = parts; val path = "/data/data/$p/shared_prefs/$f"
                val ok = okOut(sh("sed -i 's#\\(name=\"$k\" value=\"\\)[^\"]*\"#\\1$qs\"#; s#\\(name=\"$k\">\\)[^<]*<#\\1$qs<#' '$path'; echo @rc=\$?"))
                if (ok) { if (stop != null) stop.add(p) else sh("am force-stop $p") }; ok }
            key.startsWith("mix/") -> { val n = key.removePrefix("mix/").replace("'", ""); okOut(sh("tinymix '$n' $qs >/dev/null 2>&1 || tinymix set '$n' $qs >/dev/null 2>&1; echo @rc=\$?")) }
            key.startsWith("param/") -> { if (v == null) return false; runCatching { am(c).setParameters(key.removePrefix("param/") + "=" + v.replace(";", "")) }.isSuccess }
            key.startsWith("tw/") -> { val i = key.removePrefix("tw/").toIntOrNull() ?: return false; val x = v?.trim()?.toIntOrNull() ?: return false; TwDsp.writeReg(i, x) }
            else -> false
        }
    }
    // ручки в файлах родного DSP применяются перезапуском его приложения — не чаще раза в 3 с, пачкой (меньше щелчков)
    private val stopPool = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "cs-learn-stop").apply { isDaemon = true } }
    private val stopPk = java.util.concurrent.ConcurrentHashMap.newKeySet<String>(); @Volatile private var stopAt = 0L; @Volatile private var stopQueued = false
    private fun stopLater(pk: Set<String>) {
        stopPk.addAll(pk); if (stopQueued) return; stopQueued = true
        val wait = maxOf(300L, stopAt + 3000 - System.currentTimeMillis())
        stopPool.schedule({ stopQueued = false; stopAt = System.currentTimeMillis(); val l = stopPk.toList(); stopPk.removeAll(l.toSet())
            for (p in l) sh("am force-stop ${p.filter { it.isLetterOrDigit() || it == '.' || it == '_' }}") }, wait, java.util.concurrent.TimeUnit.MILLISECONDS)
    }
    /** Покачать значение: старое → новое → старое → новое, чтобы на слух понять, управляет ли оно звуком. */
    fun wiggle(c: Context, ch: Change, done: () -> Unit) {
        Thread { repeat(2) { write(c, ch.key, ch.old); Thread.sleep(1200); write(c, ch.key, ch.new); Thread.sleep(1200) }; android.os.Handler(android.os.Looper.getMainLooper()).post(done) }.start()
    }

    // ---------- обучение в фоне: пока открыто родное DSP, приложение само смотрит, что меняется ----------
    fun bgOn(c: Context) = prefs(c).getBoolean("bg", false)
    fun setBg(c: Context, on: Boolean) { prefs(c).edit().putBoolean("bg", on).apply(); bgPrev = null }
    @Volatile private var bgPrev: Snap? = null; @Volatile private var bgBusy = false
    private val bgPool = java.util.concurrent.Executors.newSingleThreadExecutor()
    /** Какое приложение сейчас на экране. */
    fun foreground(): String = Regex("""([a-zA-Z0-9_.]+)/[a-zA-Z0-9_.$]+""").find(sh("dumpsys window | grep -m1 -E 'mCurrentFocus|mFocusedApp'"))?.groupValues?.get(1) ?: ""
    /** Вызывается раз в несколько секунд (служба движка). Дорогое — только пока открыто родное DSP. */
    fun bgTick(c: Context) {
        if (bgBusy || !bgOn(c) || !ShizukuBridge.shellOk()) return
        bgBusy = true
        bgPool.execute { try {
            val fg = foreground(); val dsp = dspPackages(c)
            if (fg !in dsp) { bgPrev = null; return@execute }
            val now = snapshot(c); val prev = bgPrev; bgPrev = now
            if (prev == null) return@execute
            val noise = Regex("""(time|uptime|boot|battery|wifi|bluetooth|location|screen|last_|stamp|ntp|net\.|gsm\.|ril\.|usb|vold|dalvik|init\.svc|tracing|heapprofd|bootanim|sysctl|logd|brightness|volume_music|audio\.safemedia)""", RegexOption.IGNORE_CASE)
            val cand = candidates(c).associateBy { it.key }.toMutableMap()
            for (k in (prev.lines.keys + now.lines.keys)) { val o = prev.lines[k]; val n = now.lines[k]; if (o == n || noise.containsMatchIn(k)) continue
                val was = cand[k]; cand[k] = Change(k, was?.old ?: o, n) }
            saveCand(c, cand.values.toList())
        } catch (_: Throwable) {} finally { bgBusy = false } }
    }
    fun candidates(c: Context): List<Change> = runCatching { val a = org.json.JSONArray(prefs(c).getString("cand", "[]")); (0 until a.length()).map { val o = a.getJSONObject(it); Change(o.getString("k"), o.optString("o").takeIf { _ -> o.has("o") }, o.optString("n").takeIf { _ -> o.has("n") }) } }.getOrDefault(emptyList())
    private fun saveCand(c: Context, l: List<Change>) { val a = org.json.JSONArray(); for (x in l.takeLast(60)) { val o = org.json.JSONObject().put("k", x.key); if (x.old != null) o.put("o", x.old); if (x.new != null) o.put("n", x.new); a.put(o) }; prefs(c).edit().putString("cand", a.toString()).apply() }
    fun dropCand(c: Context, key: String) = saveCand(c, candidates(c).filter { it.key != key })
    fun clearCand(c: Context) = prefs(c).edit().remove("cand").apply()
    /** Догадка по ключу и значениям: то же, что guess, но точнее для разных чипов — регулятор канала с каналом в имени
     *  (gain_fl → «Громкость канала ПЛ», hpf_rr → «ФВЧ ЗП», phase_fl → «Фаза ПЛ»), а «loud» с 0/1 — переключатель Loudness,
     *  который чип умеет (с другими числами — сила тонкомпенсации). Имена — из того же списка, что понимает приложение. */
    fun guessCh(ch: Change): String? {
        val k = ch.key.lowercase(); val g = guess(ch.key)
        val c = Regex("""(ПЛ|ПП|ЗЛ|ЗП)$""").find(guessChan(k) ?: "")?.value
        fun sw(v: String?) = v?.trim()?.lowercase() in setOf("0", "1", "true", "false", "on", "off")
        return when {
            g?.startsWith("Задержка") == true -> g
            k.contains("loud") -> if (sw(ch.old) && sw(ch.new)) "Loudness" else "Тонкомпенсация"
            c != null && Regex("phase|polar|invert|inv(_|$)").containsMatchIn(k) -> "Фаза $c"
            c != null && Regex("hpf|high_?pass|hp_?(freq|fc)|hpfreq").containsMatchIn(k) -> "ФВЧ $c"
            c != null && Regex("lpf|low_?pass|lp_?(freq|fc)|lpfreq").containsMatchIn(k) -> "ФНЧ $c"
            // фильтр без канала, но с зоной (xover_front_hpf, rear_lpf…) — на пару, как в родном меню; раньше любой «front» становился ПЛ
            c == null && Regex("front|rear|back").containsMatchIn(k) && Regex("hpf|high_?pass|lpf|low_?pass").containsMatchIn(k) ->
                (if (Regex("hpf|high_?pass").containsMatchIn(k)) "ФВЧ" else "ФНЧ") + (if (k.contains("front")) " перед (пара)" else " тыл (пара)")
            c != null && Regex("gain|vol|level|lvl|att").containsMatchIn(k) && !Regex("eq|band").containsMatchIn(k) -> "Громкость канала $c"
            Regex("bass_?boost|bassboost|bbe|bb_?(gain|level)").containsMatchIn(k) -> "Бас-буст (сила)"
            else -> g }
    }
    /** Канал по имени ключа (как в guess): «Задержка ПЛ» → ПЛ; null — канала в имени нет. */
    private fun guessChan(k: String): String? = when { Regex("""(^|[^a-z])(fl|lf|front_?l|frontleft|left_?front)([^a-z]|$)|_0$""").containsMatchIn(k) -> "ПЛ"
        Regex("""(^|[^a-z])(fr|rf|front_?r|frontright|right_?front)([^a-z]|$)|_1$""").containsMatchIn(k) -> "ПП"
        Regex("""(^|[^a-z])(rl|lr|rear_?l|rearleft|left_?rear)([^a-z]|$)|_2$""").containsMatchIn(k) -> "ЗЛ"
        Regex("""(^|[^a-z])(rr|rear_?r|rearright|right_?rear)([^a-z]|$)|_3$""").containsMatchIn(k) -> "ЗП"; else -> null }
    /** «Что изменилось» — сначала похожее на DSP (есть догадка, слово про звук в имени, оба значения — числа), потом прочее:
     *  раньше список шёл по алфавиту, и на магнитолах с сотнями настроек нужная строка не попадала в первые 14. */
    fun rank(l: List<Change>): List<Change> { val w = Regex("dsp|eq|delay|fader|balance|bass|treble|loud|gain|vol|phase|filter|hpf|lpf|cross|sound|audio|amp|sub", RegexOption.IGNORE_CASE)
        fun num(v: String?) = v?.trim()?.toDoubleOrNull() != null
        // способ записи тоже важен: регистр MCU (tw/), настройка и свойство пишутся сразу; файл родного DSP (prefs/) — только
        // перезапуском его приложения (щелчок, пауза) — при равных он ниже
        fun how(k: String) = when { k.startsWith("tw/") -> 2; k.startsWith("prefs/") || k.startsWith("db/") || k.startsWith("file") -> -2; else -> 0 }
        return l.withIndex().sortedWith(compareByDescending<IndexedValue<Change>> { (if (guessCh(it.value) != null) 4 else 0) + (if (w.containsMatchIn(it.value.key)) 2 else 0) + (if (num(it.value.old) && num(it.value.new)) 1 else 0) + how(it.value.key) }.thenBy { it.index }).map { it.value } }
    /** Догадка по имени ключа: что это за регулятор (для подсказки, выбор всё равно за тобой). */
    fun guess(key: String): String? {
        val k = key.lowercase(); val ch = when { Regex("""(^|[^a-z])(fl|lf|front_?l|frontleft|left_?front)([^a-z]|$)|_0$""").containsMatchIn(k) -> "ПЛ"; Regex("""(^|[^a-z])(fr|rf|front_?r|frontright|right_?front)([^a-z]|$)|_1$""").containsMatchIn(k) -> "ПП"
            Regex("""(^|[^a-z])(rl|lr|rear_?l|rearleft|left_?rear)([^a-z]|$)|_2$""").containsMatchIn(k) -> "ЗЛ"; Regex("""(^|[^a-z])(rr|rear_?r|rearright|right_?rear)([^a-z]|$)|_3$""").containsMatchIn(k) -> "ЗП"; else -> null }
        return when { Regex("delay|dly|time_?align|distance|dist").containsMatchIn(k) && ch != null -> "Задержка $ch"; k.contains("fade") -> "Фейдер"; k.contains("balance") || Regex("(^|[^a-z])bal").containsMatchIn(k) -> "Баланс"
            k.contains("loud") -> "Тонкомпенсация"; Regex("reverb|rvb|hall|room").containsMatchIn(k) -> "Реверберация магнитолы"; k.contains("echo") -> "Эхо магнитолы"; Regex("surround|sound_?field|stage|3d|space|virtuali").containsMatchIn(k) -> "Звуковое поле магнитолы"; k.contains("sub") -> "Сабвуфер"; k.contains("bass") -> "Бас"; k.contains("phase") -> "Фаза"; Regex("eq|band|gain").containsMatchIn(k) -> "Эквалайзер"; else -> null }
    }

    // выученные регуляторы: имя → ключ, мин/макс и исходное значение (чтобы вернуть магнитолу как было)
    private fun prefs(c: Context) = c.getSharedPreferences("hu_learn", 0)
    class Knob(val name: String, val key: String, val stock: String?, val unit: String = "", val scale: Double = 0.0, val on: String? = null, val off: Double = 0.0) {
        /** Значение (мс, дБ, Гц) → «сырое» число родного DSP и обратно: raw = off + scale·value. */
        fun raw(v: Double) = Math.round(off + scale * v).toString()
        fun value(raw: String?): Double? { val r = raw?.trim()?.toDoubleOrNull() ?: return null; return if (scale == 0.0) null else (r - off) / scale } }
    /** Пульт: регулятор магнитолы — только «есть / нет» (писать в него телефон не может и не пробует: записи на пульте выключены). */
    private val hostKnob = Knob("пульт", "", null)
    private fun hostHas(k: String): Array<Knob?> { val a = Dev.h()?.optJSONArray(k); return Array(4) { if (a?.optBoolean(it) == true) hostKnob else null } }
    fun knobs(c: Context): List<Knob> = if (Remote.isClient()) Dev.h()?.optJSONArray("kn")?.let { a -> (0 until a.length()).map { Knob(a.optString(it), "", null) } } ?: emptyList() else runCatching { val a = org.json.JSONArray(prefs(c).getString("knobs", "[]")); (0 until a.length()).map { val o = a.getJSONObject(it); Knob(o.getString("n"), o.getString("k"), o.optString("s").takeIf { s -> o.has("s") }, o.optString("u"), o.optDouble("sc", 0.0), o.optString("on").takeIf { s -> o.has("on") }, o.optDouble("of", 0.0)) } }.getOrDefault(emptyList())
    /** Задержка: сколько «сырых» единиц DSP приходится на 1 мс (или см/шаг) — по тому, что показало родное DSP. */
    fun remember(c: Context, name: String, ch: Change, unit: String, shown: Double) {
        val raw = ch.new?.trim()?.toDoubleOrNull() ?: return remember(c, name, ch)
        val ms = when (unit) { "cm" -> shown / 34.3; "ms", "db", "hz" -> shown; else -> 0.0 }
        val sc = if (unit == "raw" || (unit != "db" && ms <= 0) || ms == 0.0) 0.0 else raw / ms
        val a = org.json.JSONArray(prefs(c).getString("knobs", "[]")); for (nm in names(name)) { val o = org.json.JSONObject().put("n", nm).put("k", ch.key).put("u", unit).put("sc", sc); if (ch.old != null) o.put("s", ch.old); a.put(o) }
        saveKnobs(c, a.toString()); kindCache = null
    }
    /** Регулятор со сдвигом (полоса EQ, бас-буст): два показания родного DSP «было/стало» → raw = off + scale·value. */
    fun remember2(c: Context, name: String, ch: Change, unit: String, was: Double, now: Double): Boolean {
        val r1 = ch.old?.trim()?.toDoubleOrNull() ?: return false; val r2 = ch.new?.trim()?.toDoubleOrNull() ?: return false
        if (Math.abs(now - was) < 1e-9 || r1 == r2) return false
        val sc = (r2 - r1) / (now - was); val off = r2 - sc * now
        val a = org.json.JSONArray(prefs(c).getString("knobs", "[]")); for (nm in names(name)) a.put(org.json.JSONObject().put("n", nm).put("k", ch.key).put("u", unit).put("sc", sc).put("of", off).put("s", ch.old))
        saveKnobs(c, a.toString()); kindCache = null; return true
    }
    /** Переключатель (фаза): «включено» — значение после, «выключено» — исходное. */
    fun rememberSwitch(c: Context, name: String, ch: Change) {
        val a = org.json.JSONArray(prefs(c).getString("knobs", "[]")); val o = org.json.JSONObject().put("n", name).put("k", ch.key).put("u", "sw"); if (ch.old != null) o.put("s", ch.old); if (ch.new != null) o.put("on", ch.new); a.put(o)
        saveKnobs(c, a.toString()); kindCache = null
    }
    fun remember(c: Context, name: String, ch: Change) {
        val a = org.json.JSONArray(prefs(c).getString("knobs", "[]"))
        for (nm in names(name)) { val o = org.json.JSONObject().put("n", nm).put("k", ch.key); if (ch.old != null) o.put("s", ch.old)
            if (ch.new != null) o.put("on", ch.new)   // значение «включено» — каким его поставило родное приложение (реверб, эхо, звуковое поле)
            a.put(o) }
        saveKnobs(c, a.toString()); kindCache = null
    }
    // ---------- профиль выученных ручек — файлом ----------
    // Выученное раньше жило только в настройках приложения: переустановка или новая магнитола — учить заново, поделиться нельзя.
    // Профиль — тот же набор ручек в JSON. Чужой применяется только после «да» человека; свои выученные ручки важнее файла.
    /** Отпечаток магнитолы: производитель, модель, плата, железо (без пользовательских настроек). */
    fun fingerprint(): String = listOf(android.os.Build.MANUFACTURER, android.os.Build.MODEL, android.os.Build.BOARD, android.os.Build.HARDWARE).joinToString("|") { (it ?: "").trim() }
    /** Вид ручки по имени — тот же набор, что понимают chipKinds / eqKnobs / delayKnobs ("" — прочее: выключатели эффектов магнитолы). */
    fun kindOf(n: String): String = when { n.startsWith("Задержка ") -> "dly"; n.startsWith(KINDS["lvl"]!!) -> "lvl"; n.startsWith(KINDS["inv"]!!) -> "inv"; n.startsWith(KINDS["hp"]!!) -> "hp"
        n.startsWith(KINDS["lp"]!!) -> "lp"; n.startsWith("EQ ") -> "eq"; n == "Бас-буст (сила)" -> "bb"; n == "Loudness" -> "ld"; else -> "" }
    // ключи и значения из файла попадают в команды записи — только простые символы, без кавычек и спецзнаков оболочки
    private val KEY_OK = Regex("""^(settings/(system|secure|global)/[A-Za-z0-9_.:\-]{1,80}|prop/[A-Za-z0-9_.\-]{1,90}|prefs/[A-Za-z0-9_.]{1,80}/[A-Za-z0-9_.\-]{1,80}\.xml/[A-Za-z0-9_.:\-]{1,80}|mix/[A-Za-z0-9 _.:\-()]{1,80}|param/[A-Za-z0-9_.:\-]{1,80})$""")
    private val VAL_OK = Regex("""^[A-Za-z0-9_.,:+\- ]{0,64}$""")
    private val UNITS = setOf("", "ms", "cm", "db", "hz", "sw", "raw")
    /** Профиль этой магнитолы (что выучено) — JSON для файла. */
    fun profileJson(c: Context, app: String): String {
        val o = org.json.JSONObject().put("id", fingerprint()).put("platform", if (HeadUnit.Fyt.active) "FYT" else "unknown").put("confidence", "learned").put("source", "выучено на аппарате").put("app", app)
        val a = org.json.JSONArray()
        for (k in knobs(c)) { if (k.key == "ak7604") continue
            val j = org.json.JSONObject().put("name", k.name).put("kind", kindOf(k.name)).put("key", k.key).put("unit", k.unit).put("scale", k.scale).put("off", k.off)
            k.stock?.let { j.put("stock", it) }; k.on?.let { j.put("on", it) }; a.put(j) }
        return o.put("knobs", a).toString(1) }
    class Profile(val id: String, val source: String, val knobs: List<Knob>, val skipped: List<String>, val error: String?) { val sameUnit get() = id.isNotEmpty() && id == fingerprint() }
    /** Разобрать файл профиля. Битые и подозрительные ручки отбрасываются (с причиной), ничего не записывается. */
    fun parseProfile(txt: String): Profile {
        val o = runCatching { org.json.JSONObject(txt) }.getOrNull() ?: return Profile("", "", emptyList(), emptyList(), "Файл не похож на профиль DSP")
        val arr = o.optJSONArray("knobs") ?: return Profile("", "", emptyList(), emptyList(), "В файле нет ручек DSP")
        val ok = ArrayList<Knob>(); val bad = ArrayList<String>()
        for (i in 0 until arr.length()) { val j = arr.optJSONObject(i); if (j == null) { bad.add("#${i + 1}: не объект"); continue }
            val n = j.optString("name").trim(); val key = j.optString("key").trim(); val unit = j.optString("unit").trim()
            val sc = j.optDouble("scale", 0.0); val off = j.optDouble("off", 0.0)
            val stock = if (j.has("stock") && !j.isNull("stock")) j.optString("stock") else null; val on = if (j.has("on") && !j.isNull("on")) j.optString("on") else null
            val why = when {
                n.isEmpty() || n.length > 60 || n.any { it < ' ' } -> "нет имени"
                !KEY_OK.matches(key) -> "ключ записи не разрешён"
                unit !in UNITS -> "неизвестная единица «$unit»"
                !sc.isFinite() || !off.isFinite() || kotlin.math.abs(sc) > 1e6 || kotlin.math.abs(off) > 1e6 -> "число вне пределов"
                (stock != null && !VAL_OK.matches(stock)) || (on != null && !VAL_OK.matches(on)) -> "значение с недопустимыми символами"
                else -> when (kindOf(n)) {
                    "dly", "lvl", "hp", "lp", "eq", "bb" -> if (unit == "sw" || sc == 0.0) "нет масштаба (единица → число DSP)" else null
                    "inv", "ld" -> if (unit != "sw" || on == null) "переключателю нужно значение «вкл»" else null
                    else -> if (unit != "" && unit != "sw") "неизвестная ручка с единицей" else null } }
            if (why != null) bad.add("$n: $why") else ok.add(Knob(n, key, stock, unit, sc, on, off)) }
        return Profile(o.optString("id"), o.optString("source"), ok, bad, if (ok.isEmpty()) "В профиле нет годных ручек" else null) }
    /** Добавить ручки профиля к выученным: ручка с тем же именем, выученная на этой магнитоле, остаётся (она важнее файла). */
    fun mergeKnobs(have: org.json.JSONArray, add: List<Knob>): Pair<org.json.JSONArray, Int> {
        val names = HashSet<String>(); for (i in 0 until have.length()) have.optJSONObject(i)?.optString("n")?.let { names.add(it) }
        val out = org.json.JSONArray(have.toString()); var n = 0
        for (k in add) { if (k.name in names) continue
            val o = org.json.JSONObject().put("n", k.name).put("k", k.key).put("u", k.unit).put("sc", k.scale); if (k.off != 0.0) o.put("of", k.off); k.stock?.let { o.put("s", it) }; k.on?.let { o.put("on", it) }
            out.put(o); names.add(k.name); n++ }
        return out to n }
    fun applyProfile(c: Context, p: Profile): Int { val (a, n) = mergeKnobs(runCatching { org.json.JSONArray(prefs(c).getString("knobs", "[]")) }.getOrDefault(org.json.JSONArray()), p.knobs)
        if (n > 0) { saveKnobs(c, a.toString()); kindCache = null }; return n }

    /** Настройки каналов, которые чип может делать сам: вид → имя регулятора в обучении. */
    val KINDS = linkedMapOf("lvl" to "Громкость канала", "inv" to "Фаза", "hp" to "ФВЧ", "lp" to "ФНЧ")
    val CH = arrayOf("ПЛ", "ПП", "ЗЛ", "ЗП")
    /** Фильтр на пару (зону), как в родных меню: «ФВЧ перед» — один регулятор на оба передних. Выучивается двумя записями с одним
     *  ключом (ПЛ и ПП): приложение пишет в него одно значение, а пара в приложении держится одинаковой (Params.fltPaired). */
    val PAIR_NAMES = linkedMapOf("ФВЧ перед (пара)" to listOf("ФВЧ ПЛ", "ФВЧ ПП"), "ФНЧ перед (пара)" to listOf("ФНЧ ПЛ", "ФНЧ ПП"),
        "ФВЧ тыл (пара)" to listOf("ФВЧ ЗЛ", "ФВЧ ЗП"), "ФНЧ тыл (пара)" to listOf("ФНЧ ЗЛ", "ФНЧ ЗП"))
    private fun names(n: String) = PAIR_NAMES[n] ?: listOf(n)
    private val akKnob = Knob("AK7604", "ak7604", null, "ms", 100.0, "1")   // чип AK7604: прямые команды, выучивать не нужно
    private val fytKnob = Knob("FYT", "fyt", null, "ms", 12.5, "1")   // чип за службой FYT (эксперимент): прямые команды, выучивать не нужно
    fun kindKnobs(c: Context, kind: String): Array<Knob?> { if (Remote.isClient()) { val a = Dev.ho("kk").optJSONArray(kind); return Array(4) { if (a?.optBoolean(it) == true) hostKnob else null } }; if (Ak7604.active(c)) return Array(4) { akKnob }
        if (kind == "lvl" && FytDsp.lvlOn(c)) return Array(4) { fytKnob }
        return learnedKind(c, kind) }
    private fun learnedKind(c: Context, kind: String): Array<Knob?> { val nm = KINDS[kind] ?: return arrayOfNulls(4); val k = knobs(c)
        return Array(4) { i -> k.lastOrNull { it.name == nm + " " + CH[i] && (it.unit == "sw" || it.scale > 0) } } }
    @Volatile private var kindCache: Set<String>? = null
    /** Что из каналов чип делает сам: регулятор выучен хотя бы для обоих передних (ПЛ, ПП). */
    fun chipKinds(c: Context): Set<String> = if (Remote.isClient()) Remote.hostKinds else if (Ak7604.active(c)) KINDS.keys.toSet() + setOf("eq", "bb", "ld")
        else (kindCache ?: (KINDS.keys.filter { k -> val a = learnedKind(c, k); a[0] != null && a[1] != null }.flatMap { k -> val a = learnedKind(c, k); listOf(k) + a.indices.filter { a[it] != null }.map { "$k:$it" } }.toSet() + extras(c) + pairMark(c)).also { kindCache = it }) +
            (if (FytDsp.lvlOn(c)) setOf("lvl") else emptySet()) + (if (TwDsp.on(c)) setOf("eq") else emptySet())
    /** «pair»: фильтр выучен на пару (у ПЛ и ПП или у ЗЛ и ЗП — один и тот же регулятор): пара в приложении держится одинаковой. */
    private fun pairMark(c: Context): Set<String> { for (k in listOf("hp", "lp")) { val a = learnedKind(c, k)
            if ((a[0] != null && a[0]?.key == a[1]?.key) || (a[2] != null && a[2]?.key == a[3]?.key)) return setOf("pair") }; return emptySet() }
    /** Общие регуляторы родного DSP: «eq» — выучена хоть одна полоса, «bb» — бас-буст, «ld» — Loudness. */
    private fun extras(c: Context): Set<String> { val k = knobs(c); val s = HashSet<String>()
        if (k.any { it.name.startsWith("EQ ") && it.scale != 0.0 }) s.add("eq"); if (k.any { it.name == "Бас-буст (сила)" && it.scale != 0.0 }) s.add("bb"); if (k.any { it.name == "Loudness" && it.unit == "sw" }) s.add("ld"); return s }
    /** Полосы EQ, выученные у родного DSP: частота → регулятор. */
    fun eqKnobs(c: Context): List<Pair<Double, Knob>> = knobs(c).filter { it.name.startsWith("EQ ") && it.scale != 0.0 }.mapNotNull { k -> Regex("""EQ ([0-9.]+)""").find(k.name)?.groupValues?.get(1)?.toDoubleOrNull()?.let { it to k } }
        .groupBy { it.first }.map { it.value.last() }.sortedBy { it.first }
    private val allPend = java.util.concurrent.atomic.AtomicReference<Params?>(null)
    /** Что уже лежит в регуляторах родного DSP (ключ → «сырое» значение). Пишется только после подтверждённой записи. */
    private val sentK = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** Какие-то значения не дошли (Shizuku не запущен, нет прав): отправить, как только станет можно. */
    @Volatile var pending = false
    /** Что сказать человеку, пока значения не дошли (пусто — всё дошло): 1 — Shizuku не запущен, 2 — магнитола не приняла (pendingNames). */
    @Volatile var pendingMsg = ""; @Volatile var pendingWhy = 0; @Volatile var pendingNames = ""
    @Volatile private var noteAt = 0L

    /** Что приложение хочет видеть в выученных регуляторах родного DSP сейчас: ключ → «сырое» значение
     *  (задержки, всё, что чип умеет по каналам, общее — бас-буст, Loudness, полосы EQ). */
    fun desired(c: Context, q: Params): LinkedHashMap<String, String> {
        val m = LinkedHashMap<String, String>()
        if (!FytDsp.on(c)) { val ms = q.finalMs4(); val dk = delayKnobs(c)
            for (i in 0..3) { val k = dk[i] ?: continue; if (k.key == "ak7604" || k.key == "fyt") continue; m[k.key] = Math.round(ms[i] * k.scale).toString() } }
        if (chipKinds(c).isEmpty()) return m
        for (kind in KINDS.keys) { val kn = kindKnobs(c, kind)
            for (i in 0..3) { val k = kn[i] ?: continue; if (k.key == "fyt" || k.key == "ak7604") continue; val cr = q.corners[i]
                val raw = when (kind) { "lvl" -> Math.round(cr.db * k.scale).toString(); "inv" -> (if (cr.inv) k.on else k.stock) ?: continue
                    "hp" -> if (cr.hp > 0) Math.round(cr.hp * k.scale).toString() else k.stock ?: continue
                    "lp" -> if (cr.lp > 0 && cr.lp < 20000) Math.round(cr.lp * k.scale).toString() else k.stock ?: continue; else -> continue }
                m[k.key] = raw } }
        // общее: бас-буст и Loudness (если «чипом»), полосы EQ (если «эквалайзер чипом») — выученные регуляторы
        val kn = knobs(c); fun put(k: Knob, raw: String?) { if (raw != null) m[k.key] = raw }
        kn.lastOrNull { it.name == "Бас-буст (сила)" && it.scale != 0.0 }?.let { k -> put(k, if (q.chipFx) (if (q.chipBbOn()) k.raw(q.bbDb) else k.raw(0.0)) else k.stock) }
        kn.lastOrNull { it.name == "Loudness" && it.unit == "sw" }?.let { k -> put(k, if (q.chipFx) (if (q.smartLoud && !(q.ldEng && app.carsound.ShizukuBridge.looping)) k.on else k.stock) else k.stock) }
        val cc = q.chipCurve; for ((hz, k) in eqKnobs(c)) put(k, if (q.eqChip && cc != null) k.raw(Ak7604.curveAt(cc, hz)) else if (q.eqLin) k.raw(0.0) else k.stock)
        return m
    }
    /** «Родной DSP — ровно, пока звук делает приложение» (вкл по умолчанию): в режиме движка (не «DSP магнитолы») родной эквалайзер,
     *  бас-буст и Loudness магнитолы не складываются с обработкой приложения (у AK7604 ещё задержки и фаза — Ak7604.pushFlat; у Topway —
     *  16 полос EQ). Выключил обработку, закрыл приложение — родное возвращается, как было. */
    fun flatWanted(c: Context) = if (Remote.isClient()) Dev.h()?.optBoolean("flat", true) ?: true else prefs(c).getBoolean("flat", true)
    fun setFlat(c: Context, v: Boolean) { if (Remote.isClient()) return; prefs(c).edit().putBoolean("flat", v).apply(); TwDsp.resend() }
    private val flatPendK = java.util.concurrent.atomic.AtomicReference<Map<String, String>?>(null)
    /** Выученные регуляторы «ровно»: полосы EQ — 0 дБ, бас-буст — 0, Loudness — выкл (если заводское — выкл). Задержки, уровни, фаза — нет. */
    private fun flatMap(c: Context): Map<String, String> { val m = LinkedHashMap<String, String>(); val kn = knobs(c)
        kn.lastOrNull { it.name == "Бас-буст (сила)" && it.scale != 0.0 }?.let { m[it.key] = it.raw(0.0) }
        kn.lastOrNull { it.name == "Loudness" && it.unit == "sw" }?.let { k -> val s = k.stock; if (s != null && s.trim() != k.on?.trim()) m[k.key] = s }
        for ((_, k) in eqKnobs(c)) m[k.key] = k.raw(0.0)
        return m }
    /** Из «DSP магнитолы» (или «Прямого») — в движок. С «ровно» — одним переходом прямо в «ровно», без промежуточного возврата
     *  заводских: раньше чип сначала возвращался к родному (задержки, EQ, бас-буст — скачком), а через долю секунды ставился в ноль —
     *  два скачка подряд, и на миг было слышно родное. Без «ровно» (или обработка выключена) — как раньше: родное назад. */
    fun leaveToEngine(c: Context, p: Params) { if (Remote.isClient()) return
        if (!(p.enabled && flatWanted(c))) { restoreAll(c, true); return }
        sentK.clear(); pending = false; pendingMsg = ""; pendingWhy = 0
        runCatching { FytDsp.restore(c) }
        // выученные регуляторы: к заводским — всё, кроме того, что «ровно» и так поставит (без двойного скачка)
        val keep = runCatching { flatMap(c).keys }.getOrDefault(emptySet()); allPend.set(null)
        if (touched(c)) pushPool.execute { runCatching { val stop = LinkedHashSet<String>(); for (k in knobs(c)) if (k.key !in keep) write(c, k.key, k.stock, stop); if (stop.isNotEmpty()) stopLater(stop) }; sentK.clear() }
        pushFlat(c, p) }
    /** Режим движка: родной DSP — ровно (или вернуть, если «ровно» выключили / обработку выключили). Зовёт Engine.changed вне «DSP магнитолы». */
    fun pushFlat(c: Context, p: Params) { if (Remote.isClient()) return
        TwDsp.push(c, p)
        val flat = p.enabled && !p.huDelay && flatWanted(c)
        if (Ak7604.active(c)) { if (flat) Ak7604.pushFlat(c) else if (Ak7604.isFlat(c)) Ak7604.restore(c); return }
        val fm = if (flat) flatMap(c) else emptyMap()
        if (fm.isNotEmpty()) { if (flatPendK.getAndSet(fm) == null) pushPool.execute { Thread.sleep(60); flatPendK.getAndSet(null)?.let { runCatching { send(c, it) } } } }
        else if (!flat && touched(c) && !p.huDelay) restoreAll(c, false) }
    /** Режим «DSP магнитолы»: задержки + всё, что чип умеет по каналам, — в чип. Пачки склеиваются. */
    fun pushAll(c: Context, p: Params) { if (Remote.isClient()) return; 
        if (Ak7604.active(c)) { Ak7604.push(c, p); return }
        if (FytDsp.on(c)) FytDsp.push(c, p)
        TwDsp.push(c, p)   // Topway: EQ чипом через TWUtil или «ровно» (выкл — вернёт своё)
        if (knobs(c).isEmpty() && !pending) return
        if (allPend.getAndSet(p.copy()) != null) return
        pushPool.execute { Thread.sleep(60); val q = allPend.getAndSet(null) ?: return@execute; runCatching { send(c, desired(c, q)) } }
    }
    /** Отправить то, чего ещё нет в регуляторах. Запомнить — только то, что точно дошло. */
    private fun send(c: Context, want: Map<String, String>) {
        var any = false; val bad = ArrayList<String>(); val stop = LinkedHashSet<String>()
        val names = knobs(c).associate { it.key to it.name }
        for ((k, raw) in want) { if (sentK[k] == raw) continue
            if (write(c, k, raw, stop)) { sentK[k] = raw; any = true } else bad.add(names[k] ?: k) }
        if (stop.isNotEmpty()) stopLater(stop)
        pending = bad.isNotEmpty()
        pendingWhy = when { bad.isEmpty() -> 0; !ShizukuBridge.shellOk() && testSh == null -> 1; else -> 2 }
        pendingNames = bad.distinct().take(4).joinToString(", ") + (if (bad.distinct().size > 4) "…" else "")
        pendingMsg = when { bad.isEmpty() -> ""
            !ShizukuBridge.shellOk() && testSh == null -> "Shizuku или встроенный ADB не подключён — настройки DSP магнитолы не дошли. Как только права оболочки появятся, приложение отправит их само."
            else -> "Магнитола не приняла: " + bad.distinct().take(4).joinToString(", ") + (if (bad.size > 4) "…" else "") + ". Попробую ещё раз сам." }
        if (bad.isNotEmpty() && System.currentTimeMillis() - noteAt > 60_000) { noteAt = System.currentTimeMillis(); Engine.note("DSP магнитолы: $pendingMsg") }
        if (any) touch(c)
    }
    /** Какие каналы можно задерживать через DSP магнитолы: ПЛ ПП ЗЛ ЗП → регулятор (есть и пересчёт в его единицы). */
    fun delayKnobs(c: Context): Array<Knob?> { if (Remote.isClient()) return hostHas("dk"); if (Ak7604.active(c)) return Array(4) { akKnob }; if (FytDsp.on(c)) return Array(4) { fytKnob }
        val k = knobs(c); return Array(4) { i -> k.lastOrNull { it.name == "Задержка " + arrayOf("ПЛ", "ПП", "ЗЛ", "ЗП")[i] && it.scale > 0 } } }
    private val pushPool = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "cs-learn-push").apply { isDaemon = true } }
    /** Дождаться, пока поток отправки разберёт очередь (для тестов). */
    internal fun drain() { runCatching { pushPool.submit {}.get(5, java.util.concurrent.TimeUnit.SECONDS) } }

    // ---------- сверка: после сна магнитолы, переподключения Shizuku и раз в минуту ----------
    // Магнитола может сама вернуть своё (выключили зажигание, сменили источник) — приложение этого не видело и считало,
    // что в чипе его значения. Теперь сверяет: читает регуляторы и досылает только расходящееся.
    @Volatile private var lastTick = 0L; @Volatile private var nextPer = 0L; @Volatile private var checking = false; @Volatile private var retryAt = 0L; @Volatile private var retries = 0
    private val due = java.util.concurrent.ConcurrentSkipListSet<Long>()
    /** Shizuku запустился (или служба FYT подключилась): сверить и дослать — через 1,5 с, когда всё поднимется. */
    fun onShizuku() { due.add(android.os.SystemClock.elapsedRealtime() + 1500) }
    /** Экран включился (зажигание): на многих магнитолах (Topway, часть FYT) процессор не засыпает, а звуковой сервис прошивки
     *  на включении возвращает свой EQ и уровни — сверить через 2 и 10 с (таймер службы не стоял, по разрыву тиков этого не видно). */
    fun onWake() { val t = android.os.SystemClock.elapsedRealtime(); due.add(t + 2000); due.add(t + 10_000) }
    /** Раз в 2,5 с из службы движка (дёшево: само решает, пора ли). */
    @Volatile private var twNext = 0L; @Volatile private var akFlatRetry = 0L
    fun tick(c: Context, p: Params) {
        val t = android.os.SystemClock.elapsedRealtime()
        // Topway, эквалайзер делает движок (не «DSP магнитолы»): родной EQ держится ровным — прошивка могла вернуть своё, сверить раз в
        // минуту и сразу по сообщению MCU (в «DSP магнитолы» это делает обычная сверка ниже)
        if (p.enabled && !p.huDelay && !Remote.isClient() && (TwDsp.drift || t >= twNext) && TwDsp.engaged(c)) { twNext = t + 60_000; val q = p.copy()
            pushPool.execute { runCatching { TwDsp.heal(c, q) { runCatching { foreground() !in dspPackages(c) }.getOrDefault(true) && !flap("tw") } } } }
        // режим движка, родной DSP «ровно»: после сна и включения зажигания магнитола могла вернуть своё — сверить и дослать
        if (p.enabled && !p.huDelay && !Remote.isClient()) { val evE = due.headSet(t, true).let { h -> val any = h.isNotEmpty(); h.clear(); any }
            // чип ещё не отвечал (запуск, Shizuku не поднялся) — «ровно» ещё раз через 30 с
            val akRetry = !evE && flatWanted(c) && Ak7604.failed() && t >= akFlatRetry && runCatching { Ak7604.active(c) }.getOrDefault(false)
            if (akRetry) akFlatRetry = t + 30_000
            if ((evE || akRetry) && flatWanted(c)) { val q = p.copy(); pushPool.execute { runCatching {
                if (Ak7604.active(c)) { if (!Ak7604.isFlat(c) || Ak7604.failed() || Ak7604.verify() > 0) Ak7604.pushFlat(c) }
                else { sentK.clear(); pushFlat(c, q) } } } } }
        // магнитола спала (зажигание выключали): таймер стоял — проверить через 3 с и ещё раз через 15 с
        if (lastTick != 0L && t - lastTick > 20_000) { due.add(t + 3000); due.add(t + 15_000) }
        lastTick = t
        if (!p.enabled || !p.huDelay || before != null || checking || Remote.isClient()) return
        val ev = due.headSet(t, true).let { h -> val any = h.isNotEmpty(); h.clear(); any }
        val per0 = t >= nextPer; if (per0) nextPer = t + 60_000
        val per = per0 || TwDsp.drift   // Topway: MCU сам прислал регистры — сверить сразу
        val fail = pending || FytDsp.pending || Ak7604.failed(); if (!fail) retries = 0
        val retry = fail && t >= retryAt
        if (!ev && !per && !retry) return
        // не дошло — ещё раз через 15 с; не выходит долго — реже (раз в 2 минуты), чтобы не забивать журнал
        if (retry) { retries++; retryAt = t + if (retries > 4) 120_000 else 15_000 }
        checking = true; val q = p.copy()
        pushPool.execute { try { check(c, q, ev || retry) } catch (_: Throwable) {} finally { checking = false } }
    }
    /** full — после событий (сон, Shizuku, сбой): ещё и чип AK7604 / FYT; иначе — только выученные регуляторы. */
    fun check(c: Context, q: Params, full: Boolean): Int { if (Remote.isClient()) return 0
        var n = 0
        if (Ak7604.active(c)) { if (full) { n = runCatching { Ak7604.verify() }.getOrDefault(0); if (n > 0 || Ak7604.failed()) Ak7604.push(c, q) }; return n }
        if (FytDsp.on(c) && full) { FytDsp.pending = false; FytDsp.pushNow(c, q) }
        // Topway: после сна MCU мог вернуть свой EQ — дослать всё заново
        // (досылается только разошедшееся — каждая запись полосы на ходу — возможный щелчок; MCU не ответил — всё заново, как раньше)
        if (full && TwDsp.engaged(c)) { if (TwDsp.differs() == null) { TwDsp.resend(); TwDsp.pushNow(c, q) } else TwDsp.heal(c, q) }
        // Topway: родной сервис переписывает EQ чипа и без сна (смена источника, навигатор, звонок, задний ход) — раз в минуту и сразу,
        // когда MCU сам прислал регистры, сверить и дослать. Человек крутит родной EQ — не спорить; не больше 3 раз за 10 минут
        else if (TwDsp.engaged(c) && (TwDsp.drift || !full)) {
            if (TwDsp.heal(c, q) { runCatching { foreground() !in dspPackages(c) }.getOrDefault(true) && !flap("tw") }) n++ }
        val want = desired(c, q); if (want.isEmpty()) return 0
        val act = readMany(c, want.keys)
        val off = want.filter { (k, raw) -> act[k]?.let { !same(it, raw) } == true }.keys
        // родное DSP сейчас на экране — человек крутит его сам: не спорить
        if (off.isNotEmpty() && runCatching { foreground() in dspPackages(c) }.getOrDefault(false)) return 0
        for (k in off) { if (flap(k)) continue; sentK.remove(k); n++ }
        if (n > 0) Engine.note("DSP магнитолы: сверка — разошлось $n, досылаю")
        if (n > 0 || pending) send(c, want)
        return n
    }
    private fun same(a: String, b: String): Boolean { val x = a.trim(); val y = b.trim(); if (x == y) return true
        val dx = x.toDoubleOrNull(); val dy = y.toDoubleOrNull(); return dx != null && dy != null && Math.abs(dx - dy) < 1e-6 }
    // магнитола раз за разом возвращает своё — не спорить с ней бесконечно: не больше 3 досылок за 10 минут на ручку
    private val flaps = java.util.concurrent.ConcurrentHashMap<String, MutableList<Long>>()
    private fun flap(k: String): Boolean { val t = System.currentTimeMillis(); val l = flaps.getOrPut(k) { java.util.Collections.synchronizedList(ArrayList()) }
        synchronized(l) { l.removeAll { t - it > 600_000 }; if (l.size >= 3) return true; l.add(t) }; return false }
    /** Прочитать сразу много регуляторов: настройки и свойства — одной командой оболочки, микшер — одним списком. */
    fun readMany(c: Context, keys: Collection<String>): Map<String, String?> {
        val out = HashMap<String, String?>(); val sk = keys.filter { it.startsWith("settings/") || it.startsWith("prop/") }
        if (sk.isNotEmpty()) { val cmd = StringBuilder()
            sk.forEachIndexed { i, k -> cmd.append("echo @@$i; ")
                if (k.startsWith("settings/")) { val (ns, kk) = k.removePrefix("settings/").split('/', limit = 2); cmd.append("settings get ${ns.filter { it.isLetter() }} '${kk.replace("'", "")}'; ") }
                else cmd.append("getprop '${k.removePrefix("prop/").replace("'", "")}'; ") }
            val r = sh(cmd.toString())
            if (!r.startsWith("ERR")) { var cur = -1; val buf = StringBuilder()
                fun flush() { if (cur in sk.indices) out[sk[cur]] = buf.toString().trim().takeIf { it.isNotEmpty() && it != "null" } }
                for (l in r.lines()) { val m = Regex("^@@(\\d+)$").find(l.trim()); if (m != null) { flush(); cur = m.groupValues[1].toInt(); buf.setLength(0) } else if (cur >= 0) buf.append(l).append('\n') }
                flush() } }
        if (keys.any { it.startsWith("tw/") }) { val r = TwDsp.readRegs(); for (k in keys) if (k.startsWith("tw/")) out[k] = k.removePrefix("tw/").toIntOrNull()?.let { r?.getOrNull(it) }?.let { (it.toInt() and 255).toString() } }
        if (keys.any { it.startsWith("mix/") }) { val mx = mixer(); for (k in keys) if (k.startsWith("mix/")) out[k] = mx[k.removePrefix("mix/")] }
        for (k in keys) if (k.startsWith("param/")) out[k] = readParam(c, k.removePrefix("param/"))
        return out
    }
    fun forget(c: Context) { prefs(c).edit().remove("knobs").apply(); kindCache = null }

    // ---------- ход обучения: проценты, шаги назад (до нуля), «завершить» ----------
    /** Записать выученное, а прежний набор — в историю: «шаг назад» снимает последние изменения по одному, вплоть до нуля. */
    private fun saveKnobs(c: Context, json: String) {
        val p = prefs(c); val cur = p.getString("knobs", "[]") ?: "[]"
        if (cur != json) { val h = hist(c); h.put(cur); while (h.length() > 100) h.remove(0); p.edit().putString("knobs", json).putString("hist", h.toString()).apply(); if (touched(c)) guardSoon(c) }
        kindCache = null }
    private fun hist(c: Context): org.json.JSONArray = runCatching { org.json.JSONArray(prefs(c).getString("hist", "[]")) }.getOrDefault(org.json.JSONArray())
    /** Сколько шагов назад можно сделать. */
    fun undoSteps(c: Context): Int = hist(c).length()
    /** Шаг назад: вернуть выученное, каким оно было до последнего изменения. Регуляторы, которые больше не выучены, — к заводскому
     *  значению (если приложение их меняло), иначе магнитола осталась бы с последним значением приложения и без хозяина.
     *  Возвращает имена снятых регуляторов (пусто — снимать было нечего, например вернули сброс). */
    fun stepBack(c: Context): List<String> {
        val h = hist(c); if (h.length() == 0) return emptyList()
        val prev = h.getString(h.length() - 1); h.remove(h.length() - 1)
        val before = knobs(c); prefs(c).edit().putString("knobs", prev).putString("hist", h.toString()).apply(); kindCache = null; if (touched(c)) guardSoon(c)
        val after = knobs(c); val gone = before.filter { b -> after.none { it.key == b.key } }
        if (gone.isNotEmpty() && prefs(c).getBoolean("touched", false)) pushPool.execute { runCatching { val stop = LinkedHashSet<String>()
            for (k in gone) { write(c, k.key, k.stock, stop); sentK.remove(k.key) }; if (stop.isNotEmpty()) stopLater(stop) } }
        sentK.clear(); return gone.map { it.name }.distinct() }
    /** Сбросить обучение (можно вернуть «шагом назад»): выученные регуляторы — к заводским значениям, выученное — пусто.
     *  Чип AK7604 и DSP FYT не трогаем: им обучение не нужно, у них свои кнопки «Как было». */
    fun resetLearning(c: Context) {
        val ks = knobs(c)
        if (ks.isNotEmpty() && prefs(c).getBoolean("touched", false)) pushPool.execute { runCatching { val stop = LinkedHashSet<String>()
            for (k in ks) write(c, k.key, k.stock, stop); if (stop.isNotEmpty()) stopLater(stop) }; sentK.clear() }
        saveKnobs(c, "[]"); prefs(c).edit().putBoolean("done", false).remove("skip").apply(); clearCand(c); last = null; before = null; stepName = null }
    /** Человек нажал «Завершить обучение»: окно обучения больше не показывается (выученное работает). Заново — из настроек. */
    fun isDone(c: Context) = prefs(c).getBoolean("done", false)
    fun setDone(c: Context, v: Boolean) = prefs(c).edit().putBoolean("done", v).apply()
    class Prog(val done: Int, val total: Int, val missing: List<String>, val skipped: List<String> = emptyList()) { val pct get() = if (total == 0) 0 else Math.round(done * 100.0 / total).toInt() }
    /** Шаги, которых нет в родном DSP этой магнитолы («⤼ Пропустить»): в проценты не входят, следующим шагом не предлагаются. */
    fun skipped(c: Context): Set<String> = prefs(c).getStringSet("skip", emptySet())?.toSet() ?: emptySet()
    fun skip(c: Context, name: String) = prefs(c).edit().putStringSet("skip", skipped(c) + name).apply()
    fun unskipAll(c: Context) = prefs(c).edit().remove("skip").apply()
    /** Шаг, который сейчас выучивается (подсказка «✔ Это «…»» в списке изменений). */
    @Volatile var stepName: String? = null
    /** Следующий шаг обучения — то, чего ещё нет и что не пропущено. */
    fun nextStep(c: Context): String? = progress(c).missing.firstOrNull()
    /** Что сделать в родном DSP для шага. */
    fun stepHow(n: String): String = when {
        n.startsWith("Задержка ") -> "В родном DSP сдвинь задержку канала ${n.removePrefix("Задержка ")} сильно (лучше до упора) — и больше ничего."
        n.startsWith("Громкость канала ") -> "В родном DSP убавь уровень канала ${n.removePrefix("Громкость канала ")} на несколько делений."
        n.startsWith("Фаза ") -> "В родном DSP переключи фазу канала ${n.removePrefix("Фаза ")} (0° ↔ 180°)."
        n == "ФВЧ" -> "В родном DSP включи или сдвинь ФВЧ (срез низа) одной группы: перед, тыл или одного канала. Потом выбери, чей это фильтр."
        n == "ФНЧ" -> "В родном DSP включи или сдвинь ФНЧ (срез верха) одной группы: перед, тыл или одного канала. Потом выбери, чей это фильтр."
        n == "Эквалайзер" -> "В родном DSP сдвинь одну полосу эквалайзера (например, 125 Гц) на несколько дБ."
        n.startsWith("Бас-буст") -> "В родном DSP измени силу бас-буста (усиление НЧ) на несколько дБ."
        n == "Loudness" -> "В родном DSP включи или выключи Loudness (тонкомпенсацию)."
        else -> "В родном DSP измени эту настройку: $n." }
    /** Имена, которыми можно назвать найденное на шаге (у фильтров — пара или один канал, у EQ — полоса). */
    fun stepNames(n: String): List<String> = when (n) {
        "ФВЧ" -> listOf("ФВЧ перед (пара)", "ФВЧ тыл (пара)", "ФВЧ ПЛ", "ФВЧ ПП", "ФВЧ ЗЛ", "ФВЧ ЗП")
        "ФНЧ" -> listOf("ФНЧ перед (пара)", "ФНЧ тыл (пара)", "ФНЧ ПЛ", "ФНЧ ПП", "ФНЧ ЗЛ", "ФНЧ ЗП")
        "Эквалайзер" -> listOf("Эквалайзер — полоса…"); else -> listOf(n) }
    /** Сколько выучено из того, чем приложение умеет управлять: задержки и громкость, фаза каждого канала, ФВЧ, ФНЧ, эквалайзер,
     *  бас-буст, Loudness. Что чип делает напрямую (AK7604, FYT), считается сделанным. */
    fun progress(c: Context): Prog {
        val miss = ArrayList<String>(); var ok = 0
        fun one(have: Boolean, name: String) { if (have) ok++ else miss.add(name) }
        val dk = delayKnobs(c); for (i in 0..3) one(dk[i] != null, "Задержка " + CH[i])
        val lv = kindKnobs(c, "lvl"); for (i in 0..3) one(lv[i] != null, "Громкость канала " + CH[i])
        val ph = kindKnobs(c, "inv"); for (i in 0..3) one(ph[i] != null, "Фаза " + CH[i])
        one(kindKnobs(c, "hp").any { it != null }, "ФВЧ"); one(kindKnobs(c, "lp").any { it != null }, "ФНЧ")
        val ck = chipKinds(c); one("eq" in ck, "Эквалайзер"); one("bb" in ck, "Бас-буст (сила)"); one("ld" in ck, "Loudness")
        val sk = skipped(c); val skp = miss.filter { it in sk }; val left = miss.filter { it !in sk }
        return Prog(ok, ok + left.size, left, skp) }
    /** «⬇ Забрать из DSP магнитолы»: текущие значения родного DSP → в приложение (задержки, уровни, фаза, ФВЧ/ФНЧ, бас-буст, Loudness, EQ).
     *  Возвращает, что забрали. Чип AK7604 читается напрямую, остальные — по выученным регуляторам. */
    fun importTo(c: Context, p: Params): String { if (Remote.isClient()) return "Забрать настройки — на магнитоле"
        if (Ak7604.known(c)) return Ak7604.importTo(c, p)
        val got = ArrayList<String>(); val kn = knobs(c)
        // Topway: родной EQ (как был до приложения) — прямо из регистров MCU
        TwDsp.importTo(c, p)?.let { r -> if (r == "эквалайзер") { got.add(r); if (TwDsp.wanted(c)) p.eqChip = true } else if (kn.isEmpty()) return r }
        if (FytDsp.on(c) && FytDsp.importTo(p)) got.add("задержки")
        for (i in 0..3) { val cr = p.corners[i]
            kn.lastOrNull { it.name == "Задержка " + CH[i] && it.scale > 0 }?.let { k -> k.value(read(c, k.key))?.let { cr.ms = it.coerceIn(0.0, 20.0); got.add("задержки") } }
            kn.lastOrNull { it.name == "Громкость канала " + CH[i] && it.scale != 0.0 }?.let { k -> k.value(read(c, k.key))?.let { cr.db = it.coerceIn(-24.0, 12.0); got.add("уровни") } }
            kn.lastOrNull { it.name == "Фаза " + CH[i] && it.unit == "sw" }?.let { k -> read(c, k.key)?.let { r -> cr.inv = r.trim() == k.on?.trim(); got.add("фаза") } }
            kn.lastOrNull { it.name == "ФВЧ " + CH[i] && it.scale > 0 }?.let { k -> k.value(read(c, k.key))?.let { cr.hp = it.coerceIn(0.0, 500.0); got.add("ФВЧ") } }
            kn.lastOrNull { it.name == "ФНЧ " + CH[i] && it.scale > 0 }?.let { k -> k.value(read(c, k.key))?.let { cr.lp = it.coerceIn(0.0, 20000.0); got.add("ФНЧ") } }
        }
        if ("задержки" in got) p.delaySrc = "manual"
        kn.lastOrNull { it.name == "Бас-буст (сила)" && it.scale != 0.0 }?.let { k -> k.value(read(c, k.key))?.let { p.bbDb = it.coerceIn(0.0, 12.0); p.bbOn = it >= 0.5; if (p.fxPick != "eng") p.chipFx = true; got.add("бас-буст") } }
        kn.lastOrNull { it.name == "Loudness" && it.unit == "sw" }?.let { k -> read(c, k.key)?.let { r -> p.smartLoud = r.trim() == k.on?.trim(); if (p.fxPick != "eng") p.chipFx = true; got.add("Loudness") } }
        val eq = eqKnobs(c).mapNotNull { (hz, k) -> k.value(read(c, k.key))?.let { hz to it } }
        if (eq.isNotEmpty()) { p.setEqTarget(eq); if (p.eqPick != "eng" && p.eqPick != "lin") p.eqChip = true; got.add("эквалайзер") }
        return if (got.isEmpty()) "Нечего забирать: регуляторы родного DSP ещё не выучены." else "Забрал из DSP магнитолы: " + got.distinct().joinToString(", ") { L.t(it) } + "."
    }
    /** Отправить в DSP магнитолы всё заново (не только изменения). */
    fun resync() { sentK.clear(); Ak7604.resend(); FytDsp.resend(); TwDsp.resend() }
    /** Вернуть все выученные регуляторы к исходным значениям (при выключении управления). */
    /** Пометка: приложение само меняло регуляторы. Возвращаем только тогда — то, что ты крутил в родном DSP, не трогаем. */
    fun touch(c: Context) { val was = prefs(c).getBoolean("touched", false); prefs(c).edit().putBoolean("touched", true).apply(); if (!was) guardSoon(c) }
    /** Команды оболочки, которые вернут выученные регуляторы к заводским (как restoreAll) — их выполнит сторож, если приложение удалят
     *  (удалённое приложение само ничего вернуть не может). Только то, что делается из оболочки: настройки, свойства, микшер, файлы DSP. */
    fun restoreCmds(c: Context): String { val sb = StringBuilder(); val stop = LinkedHashSet<String>()
        for (kn in knobs(c)) { val key = kn.key; val v = kn.stock; val q = (v ?: "").replace("'", ""); val qs = q.replace(Regex("[;&|`$<>\\\n\"#]"), "")
            when {
                key.startsWith("settings/") -> { val (ns0, k0) = key.removePrefix("settings/").split('/', limit = 2); val ns = ns0.filter { it.isLetter() }; val k = k0.replace("'", "")
                    sb.append(if (v == null) "settings delete $ns '$k'\n" else "settings put $ns '$k' '$q'\n") }
                key.startsWith("prop/") -> sb.append("setprop '${key.removePrefix("prop/").replace("'", "")}' '$q'\n")
                key.startsWith("mix/") -> { val n = key.removePrefix("mix/").replace("'", ""); sb.append("tinymix '$n' $qs >/dev/null 2>&1 || tinymix set '$n' $qs >/dev/null 2>&1\n") }
                key.startsWith("prefs/") -> { val parts = key.removePrefix("prefs/").split('/', limit = 3); if (parts.size == 3) { val (p, f, k) = parts
                    sb.append("sed -i 's#\\(name=\"$k\" value=\"\\)[^\"]*\"#\\1$qs\"#; s#\\(name=\"$k\">\\)[^<]*<#\\1$qs<#' '/data/data/$p/shared_prefs/$f' 2>/dev/null\n"); stop.add(p) } }
            } }
        for (p in stop) sb.append("am force-stop ${p.filter { it.isLetterOrDigit() || it == '.' || it == '_' }}\n")
        return sb.toString() }
    const val GUARD = "/data/local/tmp/dsp_restore.sh"
    fun touched(c: Context) = prefs(c).getBoolean("touched", false)
    /** Записать (или убрать) файл возврата для сторожа — в фоне. */
    fun guardSoon(c: Context) { val touched = prefs(c).getBoolean("touched", false); pushPool.execute { runCatching {
        val cmds = if (touched) restoreCmds(c) else ""
        if (cmds.isBlank()) sh("rm -f $GUARD") else sh("cat > $GUARD <<'DSPEOF'\n$cmds\nDSPEOF\nchmod 644 $GUARD"); WakeWatch.kick() } } }
    /** keepFlat — приложение смахнули из недавних, а служба обработки работает дальше (режим движка): «ровно» остаётся — иначе
     *  родной DSP зазвучал бы вместе с обработкой приложения. Вернётся, когда обработку выключат или служба остановится. */
    fun restoreAll(c: Context, force: Boolean = false, keepFlat: Boolean = false) { if (Remote.isClient()) return
        if (keepFlat && !force) return
        sentK.clear(); pending = false; pendingMsg = ""; pendingWhy = 0
        // чип AK7604 и чип за службой FYT хранят настройки сами и играют с ними даже без приложения (радио, Bluetooth) —
        // возвращаем заводские только по кнопке/выключению режима
        if (force) runCatching { FytDsp.restore(c) }
        // Topway: EQ чипа — как было (при выключении обработки и закрытии тоже: MCU хранит, что ему прислали)
        runCatching { TwDsp.restore(c) }
        // AK7604 «ровно» (режим движка) — родное назад и без кнопки: обработка выкл, приложение закрыто
        if (!force && runCatching { Ak7604.isFlat(c) }.getOrDefault(false)) runCatching { Ak7604.restore(c) }
        if (!force && !prefs(c).getBoolean("touched", false)) return
        prefs(c).edit().putBoolean("touched", false).apply(); guardSoon(c)
        if (force && Ak7604.known(c)) Ak7604.restore(c)
        // ручки в файлах родного DSP — один перезапуск его приложения на все, а не на каждую.
        // В том же потоке, что и отправка: отправка, уже идущая (или ждущая 60 мс), заканчивается раньше возврата — раньше возврат
        // шёл отдельным потоком, и запоздавшая отправка могла записать значения приложения поверх заводских; «отправлено» — забыть после
        allPend.set(null)
        pushPool.execute { runCatching { val stop = LinkedHashSet<String>(); for (k in knobs(c)) write(c, k.key, k.stock, stop); if (stop.isNotEmpty()) stopLater(stop) }; sentK.clear() } }
    fun read(c: Context, key: String): String? = when {
        key.startsWith("settings/") -> { val (ns, k) = key.removePrefix("settings/").split('/', limit = 2); sh("settings get $ns '$k'").trim().takeIf { it != "null" } }
        key.startsWith("prop/") -> sh("getprop '${key.removePrefix("prop/")}'").trim()
        key.startsWith("mix/") -> mixer()[key.removePrefix("mix/")]
        key.startsWith("param/") -> readParam(c, key.removePrefix("param/"))
        else -> null
    }
}
