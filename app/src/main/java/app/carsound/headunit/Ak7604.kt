package app.carsound

import android.content.Context
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel

/**
 * Прямое управление чипом AKM AK7604 магнитол на MT8768 (alps A12, «carAudioDsp7604»).
 *
 * Чип висит на I²C-1, его держит системная служба магнитолы android.car.server (binder «car»,
 * интерфейс android.car.server.ICarService). Родное DSP-приложение (android.car.app.dspsetting.akm) — обычное
 * приложение: оно не пишет в чип само, а шлёт службе команды по имени. Мы шлём те же команды через Shizuku.
 *
 *  • request.dsp.set_gain_vol: position 0 ПЛ · 1 ПП · 2 ЗЛ · 3 ЗП · 4/5 саб; delay — сотые мс (0…1400 = 0…14 мс),
 *    delay_unit, invert 0/1, gain −10…0 дБ;
 *  • request.dsp.set_xover: position 0 перед ФНЧ · 1 перед ФВЧ · 2 тыл ФНЧ · 3 тыл ФВЧ · 4 саб ФНЧ · 5 саб ФВЧ;
 *    slope 0/6/12/24/36/48, hz;
 *  • значения читаются из хранилища службы: request.dm.get_value {key, type}.
 */
object Ak7604 {
    const val PKG = "android.car.app.dspsetting.akm"
    private const val DESC = "android.car.server.ICarService"
    private const val T_SYNC = 5; private const val T_ONEWAY = 6
    private const val TYPE_INT = 2; private const val TYPE_BUNDLE = 7
    val GAIN_KEYS = arrayOf("data.set.dsp.gain_front_left_vol", "data.set.dsp.gain_front_right_vol", "data.set.dsp.gain_rear_left_vol",
        "data.set.dsp.gain_rear_right_vol", "data.set.dsp.gain_sub_left_vol", "data.set.dsp.gain_sub_right_vol")
    val XOVER_KEYS = arrayOf("data.set.dsp.xover_front_lpf", "data.set.dsp.xover_front_hpf", "data.set.dsp.xover_rear_lpf",
        "data.set.dsp.xover_rear_hpf", "data.set.dsp.xover_sub_lpf", "data.set.dsp.xover_sub_hpf")
    val CH = arrayOf("ПЛ", "ПП", "ЗЛ", "ЗП", "Саб Л", "Саб П")
    /** Режим выходов родного DSP (data.set.dsp.eq_front_rear_control_model): 3 — 5.1 (перед, тыл, саб, центр; заводской), 1 — 2-Way
     *  (выходы 1/2 — пищалки, 3/4 — мидбасы), 2 — 3-Way. От него зависят ключи фильтров в хранилище службы (родное приложение:
     *  DspDefine.getXoverItemKeyMode) — без суффикса служба фильтры не отдаёт: раньше все 6 читались как «нет данных». */
    fun wayMode(): Int = runCatching { getInt("data.set.dsp.eq_front_rear_control_model", 3) }.getOrDefault(3).let { if (it in 1..3) it else 3 }
    fun xKey(i: Int, mode: Int) = XOVER_KEYS[i] + when (mode) { 1 -> "_2_mode"; 2 -> "_3_mode"; else -> "_5_1_mode" }
    /** Фильтр в чипе: ключ с режимом, на старых прошивках — без него. */
    fun getX(i: Int, mode: Int): Bundle? = runCatching { getBundle(xKey(i, mode)) }.getOrNull() ?: runCatching { getBundle(XOVER_KEYS[i]) }.getOrNull()
    fun wayName(mode: Int) = when (mode) { 1 -> "2-Way"; 2 -> "3-Way"; else -> "5.1" }
    /** Значение фильтра из «как было»: [крутизна, Гц]; [x, 0] — заглушка старых версий («не прочиталось») — не значение. */
    private fun stockX(a: org.json.JSONArray?): Pair<Int, Int>? { if (a == null || a.length() < 2) return null; val hz = a.optInt(1, 0); return if (hz <= 0) null else a.optInt(0) to hz }

    /** Похоже на магнитолу с AK7604: стоит его родное приложение. */
    @Volatile internal var presentC: Boolean? = null
    fun present(c: Context): Boolean = if (Remote.isClient()) Dev.hb("akP") else presentC ?: runCatching { c.packageManager.getPackageInfo(PKG, 0); true }.getOrDefault(false).also { presentC = it }
    /** Та же платформа (служба «car», родное DSP android.car.app.dspsetting…), но DSP-приложение под другим именем — у других
     *  магнитол на MT8768 оно может называться по другому чипу. Команды те же; включается только после пробы на слух. */
    @Volatile internal var familyC: Boolean? = null
    fun family(c: Context): Boolean = familyC ?: (!present(c) && runCatching { c.packageManager.getInstalledApplications(0).any { it.packageName.startsWith("android.car.app.dspsetting") } }.getOrDefault(false)).also { familyC = it }
    /** Чип этой платформы есть (своё имя или родня) — показать пробу; управлять — только после неё. */
    fun known(c: Context) = if (Remote.isClient()) Dev.hb("akK") else present(c) || family(c)

    /** binder службы «car»: через Shizuku (права оболочки/root), иначе — напрямую. */
    @Volatile var testBinder: IBinder? = null   // для тестов
    /** Для тестов без Android (там нет Parcel): служба car — функцией (код 5 — запрос с ответом, 6 — команда). */
    @Volatile var testCall: ((Int, String, Bundle?) -> Pair<Int, Bundle?>)? = null
    private fun car(): IBinder? {
        testBinder?.let { return it }
        if (ShizukuBridge.granted()) runCatching {
            val b = rikka.shizuku.SystemServiceHelper.getSystemService("car")
            if (b != null) return rikka.shizuku.ShizukuBinderWrapper(b)
        }
        return runCatching { Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "car") as IBinder? }.getOrNull()
    }

    /** Служба car напрямую не пустила (нет службы / отказ в правах), а встроенный ADB есть — дальше через него (от имени оболочки,
     *  как через Shizuku). Пока напрямую работает — как было, ADB не трогается. */
    @Volatile var viaAdb = false
    private fun adbOk() = testBinder == null && testCall == null && !ShizukuBridge.granted() && AdbLocal.srv
    private fun adbTx(code: Int, d: Parcel, r: Parcel?, flags: Int) {
        val out = AdbLocal.binder("car", code, d.marshall(), flags)
        if (r != null) { r.unmarshall(out, 0, out.size); r.setDataPosition(0) } }

    private fun Parcel.head(key: String, b: Bundle?) {
        writeInterfaceToken(DESC); writeString(key); writeInt(0); writeInt(0); writeString(null)
        if (b != null) { writeInt(1); b.writeToParcel(this, 0) } else writeInt(0)
        writeInt(0)
    }

    /** Синхронный запрос: результат и вернувшийся Bundle (служба кладёт в него ответ). */
    fun sync(key: String, b: Bundle?): Pair<Int, Bundle?> {
        testCall?.let { return it(T_SYNC, key, b) }
        fun once(adb: Boolean): Pair<Int, Bundle?> { val d = Parcel.obtain(); val r = Parcel.obtain()
            try {
                d.head(key, b)
                if (adb) adbTx(T_SYNC, d, r, 0) else (car() ?: throw IllegalStateException("служба car недоступна")).transact(T_SYNC, d, r, 0)
                r.readException()
                val res = r.readInt(); val out = if (r.readInt() != 0) Bundle.CREATOR.createFromParcel(r) else null
                return res to out
            } finally { d.recycle(); r.recycle() } }
        if (viaAdb && adbOk()) runCatching { return once(true) }
        return try { once(false) } catch (e: Exception) {
            // напрямую не вышло — встроенный ADB (права оболочки, как у Shizuku); и он не смог — ошибка как была
            if (!viaAdb && adbOk()) runCatching { once(true) }.getOrNull()?.let { viaAdb = true; Engine.note("AK7604: служба car — через встроенный ADB (напрямую: ${e.message})"); return it }
            throw e }
    }

    fun oneway(key: String, b: Bundle?) { if (Remote.isClient()) return   // пульт: чип — на магнитоле, не здесь

        testCall?.let { it(T_ONEWAY, key, b); return }
        val d = Parcel.obtain()
        try { d.head(key, b)
            if (viaAdb && adbOk() && runCatching { adbTx(T_ONEWAY, d, null, IBinder.FLAG_ONEWAY) }.isSuccess) return
            val bin = car() ?: if (adbOk()) { adbTx(T_ONEWAY, d, null, IBinder.FLAG_ONEWAY); viaAdb = true; return } else throw IllegalStateException("служба car недоступна")
            bin.transact(T_ONEWAY, d, null, IBinder.FLAG_ONEWAY) } finally { d.recycle() }
    }

    fun getBundle(key: String): Bundle? = sync("request.dm.get_value", Bundle().apply { putString("key", key); putInt("type", TYPE_BUNDLE) }).second?.getBundle("value")
    fun getInt(key: String, def: Int = Int.MIN_VALUE): Int = sync("request.dm.get_value", Bundle().apply { putString("key", key); putInt("type", TYPE_INT) }).second?.getInt("value", def) ?: def

    data class Ch(val pos: Int, val delay: Int, val unit: Int, val invert: Int, val gain: Int) {
        fun text() = "${CH[pos]}: задержка ${"%.2f".format(delay / 100.0)} мс · уровень $gain дБ · фаза ${if (invert != 0) "180°" else "0°"}"
    }
    fun readCh(pos: Int): Ch? = getBundle(GAIN_KEYS[pos])?.let { Ch(pos, it.getInt("delay"), it.getInt("delay_unit"), it.getInt("invert"), it.getInt("gain")) }

    fun setCh(c: Ch) = oneway("request.dsp.set_gain_vol", Bundle().apply {
        putInt("position", c.pos); putInt("delay_unit", c.unit); putInt("invert", c.invert)
        putInt("delay", c.delay.coerceIn(0, 1400)); putInt("gain", c.gain.coerceIn(-10, 0)) })

    /** Всё, что видно о чипе, — текстом (для отчёта и проверки). */
    fun readAll(): String {
        val sb = StringBuilder()
        val ver = runCatching { sync("request.main.get_version", null).first }.getOrNull()
        sb.append("Служба car: ").append(if (car() != null || viaAdb) "есть" else "нет").append(if (ShizukuBridge.granted()) " (через Shizuku)" else if (viaAdb && AdbLocal.srv) " (через встроенный ADB)" else " (напрямую)")
        if (ver != null) sb.append(", версия ").append(ver)
        sb.append('\n')
        for (i in GAIN_KEYS.indices) sb.append(runCatching { readCh(i)?.text() ?: "${CH[i]}: нет данных" }.getOrElse { "${CH[i]}: ошибка ${it.message}" }).append('\n')
        val md = wayMode(); sb.append("Режим выходов родного DSP: ").append(wayName(md)).append('\n')
        for (i in XOVER_KEYS.indices) runCatching { val b = getX(i, md); sb.append(xKey(i, md).removePrefix("data.set.dsp.")).append(": ").append(b?.let { "slope ${it.getInt("slope")}, ${it.getInt("hz")} Гц" } ?: "—").append('\n') }
        runCatching { sb.append("EQ: тип ").append(getInt("data.set.dsp.eq_type", -1)).append(", раздельно перед/тыл ").append(getInt("data.set.dsp.eq_split_type", -1)).append('\n') }
        return sb.toString().trimEnd()
    }

    // ── отчёт TXT: всё по чипу копится в один файл в «Загрузках» (его видят Диск/мессенджеры) ──
    private fun local(c: Context) = java.io.File(c.filesDir, "CarSound_AK7604.txt")
    fun reportUri(c: Context): android.net.Uri? = c.getSharedPreferences("learn", 0).getString("akTxt", null)?.let { android.net.Uri.parse(it) }
    /** Дописать раздел в отчёт и обновить файл Download/CarSound_DSP/CarSound_AK7604.txt. Возвращает путь для показа. */
    fun log(c: Context, title: String, body: String): String {
        val f = local(c)
        if (!f.exists()) f.writeText("=== CarSound: чип AK7604 ===\nПриложение: ${runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrDefault("?")}\n" +
            "Устройство: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE}\n")
        val time = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        f.appendText("\n--- $time · $title · оболочка: ${if (ShizukuBridge.shellOk()) ShizukuBridge.shellName() else "нет"} ---\n$body\n")
        val pref = c.getSharedPreferences("learn", 0)
        var uri = reportUri(c)
        fun write(u: android.net.Uri) = c.contentResolver.openOutputStream(u, "wt")!!.use { o -> f.inputStream().use { it.copyTo(o) } }
        val ok = uri != null && runCatching { write(uri!!) }.isSuccess
        if (!ok) uri = runCatching {
            val cv = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "CarSound_AK7604.txt"); put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/CarSound_DSP") }
            val u = c.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)!!; write(u); u
        }.getOrNull()
        if (uri != null) pref.edit().putString("akTxt", uri.toString()).apply() else pref.edit().remove("akTxt").apply()
        return if (uri != null) "Download/CarSound_DSP/CarSound_AK7604.txt" else f.absolutePath
    }
    fun clearLog(c: Context) { local(c).delete() }

    /** Один лёгкий ZIP для отправки: отчёт TXT + программа службы магнитолы (без всей глубокой проверки). */
    fun packReport(c: Context): android.net.Uri? {
        val own = c.getExternalFilesDir(null) ?: return null
        val tmp = java.io.File(own, "ak_pack"); val tp = tmp.absolutePath
        if (ShizukuBridge.shellOk()) ShizukuBridge.exec("rm -rf '$tp'; mkdir -p '$tp'; cp -r ${DspLearn.DIR}/deep/car_server '$tp/' 2>/dev/null; chmod -R 777 '$tp' 2>/dev/null; echo ok")
        val zf = java.io.File(own, "CarSound_AK7604.zip")
        runCatching {
            java.util.zip.ZipOutputStream(java.io.BufferedOutputStream(java.io.FileOutputStream(zf))).use { z ->
                fun add(f: java.io.File, path: String) {
                    if (f.isDirectory) { f.listFiles()?.forEach { add(it, "$path/${it.name}") }; return }
                    if (!f.canRead()) return
                    runCatching { f.inputStream().use { i -> z.putNextEntry(java.util.zip.ZipEntry(path.trimStart('/'))); i.copyTo(z); z.closeEntry() } }
                }
                local(c).takeIf { it.exists() }?.let { add(it, it.name) }
                tmp.listFiles()?.forEach { add(it, it.name) }
            }
        }.onFailure { return null }
        if (ShizukuBridge.shellOk()) ShizukuBridge.exec("rm -rf '$tp'")
        val name = "CarSound_AK7604_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date()) + ".zip"
        return runCatching {
            val cv = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name); put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/zip")
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/CarSound_DSP") }
            val u = c.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)!!
            c.contentResolver.openOutputStream(u)!!.use { o -> zf.inputStream().use { it.copyTo(o) } }; zf.delete(); u
        }.getOrNull()
    }

    /** Служба магнитолы (android.car.server): откуда она запущена — нужна для разбора поканального EQ. */
    fun serverInfo(): String {
        if (!ShizukuBridge.shellOk()) return "служба: без Shizuku или встроенного ADB не видно"
        return ShizukuBridge.exec("P=\$(pidof android.car.server); echo pid \$P; cat /proc/\$P/cmdline | tr '\\0' ' '; echo; " +
            "grep -E '\\.apk|\\.jar|\\.odex|\\.so' /proc/\$P/maps 2>/dev/null | awk '{print \$6}' | sort -u | grep -viE 'framework|/apex/|libc\\+\\+|/system/lib64/lib(c|m|dl|log|utils|binder|cutils)\\.so' | head -40; " +
            "pm list packages -f 2>/dev/null | grep -iE 'car\\.server|carservice|car_service' ; getprop | grep -iE 'dsp|akm|7604' | head -20; " +
            // программа службы — в папку глубокой проверки, чтобы «🗜 Упаковать собранное в ZIP» взял её с собой
            "D=${DspLearn.DIR}/deep/car_server; mkdir -p \$D; for a in \$(grep -oE '/[^ ]+\\.(apk|jar)' /proc/\$P/maps 2>/dev/null | sort -u | grep -viE '/framework/|/apex/'); do cp \$a \$D/ 2>/dev/null && echo saved \$a; done; chmod -R 777 \$D 2>/dev/null").trim()
    }

    // ── режим «DSP магнитолы»: приложение считает, чип делает ──
    /** Управление чипом включено: стоит его родное приложение и проба на слух прошла. */
    /** Чип управляется: проба на слух пройдена — или включено «Прямое управление DSP», и проба не отвечала «нет». */
    fun active(c: Context): Boolean { if (Remote.isClient()) return Remote.hostAk.also { on = it }   // пульт: как у магнитолы
        val pr = c.getSharedPreferences("learn", 0)
        return ((present(c) && (pr.getBoolean("ak7604ok", false) || (Engine.p.direct && !pr.contains("ak7604ok")))) || (family(c) && pr.getBoolean("ak7604ok", false))).also { on = it } }
    /** Служба магнитолы отвечает (с Shizuku или без) — для подсказки в «Прямом управлении DSP». */
    fun reachable(): Boolean = if (Remote.isClient()) Dev.hb("akR") else runCatching { car()?.pingBinder() == true }.getOrDefault(false) || (viaAdb && adbOk())
    fun viaShizuku(): Boolean = if (Remote.isClient()) Dev.hb("akV") else ShizukuBridge.granted() || (viaAdb && adbOk())
    /** Последнее известное «чип управляется» — для обработки звука (без контекста). */
    @Volatile var on = false
    private val pool = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val pend = java.util.concurrent.atomic.AtomicReference<Params?>(null)
    private val sentCh = arrayOfNulls<Ch>(6); private val sentX = arrayOfNulls<String>(6)
    /** Что чип отдаёт по фильтрам после записи («крутизна/Гц», null — не прочиталось) и режим его выходов — для экрана:
     *  видно не «что послали», а что стоит в чипе у переда и у тыла. */
    private val chipX = arrayOfNulls<String>(6); @Volatile var chipWay = 3
    /** Что ушло в фильтры чипа (для проверки на экране): у чипа ФВЧ/ФНЧ — по парам: перед (по ПЛ) и тыл (по ЗЛ). Фильтр ПЛ
     *  действует на оба передних, ЗЛ — на оба задних; тыл берёт только свои значения — передний ФВЧ на тыл не попадает. */
    fun xoverInfo(): String { if (Remote.isClient()) return Dev.hs("xo").ifEmpty { "—" }; fun one(pos: Int): String { val k = chipX[pos] ?: sentX[pos] ?: return "—"; val sl = k.substringBefore('/').toIntOrNull() ?: 0; val hz = k.substringAfter('/').toIntOrNull() ?: 0
            return if (sl == 0) L.t("выкл") else "$hz " + L.t("Гц") + (if (chipX[pos] == null) "" else " · $sl " + L.t("дБ/окт")) }
        // режим 2-Way / 3-Way родного DSP: выходы 3/4 — мидбасы переда, а не тыл (подписи родного приложения: «FL/FR Tweeter», «FL/FR Mid»)
        val (a, b) = when (chipWay) { 1 -> L.t("пищалки") to L.t("мидбасы (выходы 3/4)"); 2 -> L.t("пищалки") to L.t("мид (выходы 3/4)"); else -> L.t("перед") to L.t("тыл") }
        return a + ": " + L.t("ФНЧ") + " " + one(0) + ", " + L.t("ФВЧ") + " " + one(1) + " · " + b + ": " + L.t("ФНЧ") + " " + one(2) + ", " + L.t("ФВЧ") + " " + one(3) +
            (if (chipWay != 3) " · " + L.t("родной DSP в режиме") + " " + wayName(chipWay) else "") }
    /** Каналы саба (позиции 4/5): заводские значения — отдельно и один раз, перед первой нашей командой на них (старые версии их не трогали). */
    private fun saveStockSub(c: Context) {
        val pr = c.getSharedPreferences("learn", 0); if (pr.contains("akStockSub")) return
        val o = org.json.JSONObject(); for (i in 4..5) readCh(i)?.let { o.put("ch$i", org.json.JSONArray(listOf(it.delay, it.unit, it.invert, it.gain))) }
        val md = wayMode(); for (i in 4..5) getX(i, md)?.let { o.put("x$i", org.json.JSONArray(listOf(it.getInt("slope"), it.getInt("hz")))) }
        if (o.has("ch4")) pr.edit().putString("akStockSub", o.toString()).apply()
    }
    /** Каналы саба убрали — выходы саба к заводским. */
    private fun restoreSub(c: Context) {
        val s = c.getSharedPreferences("learn", 0).getString("akStockSub", null) ?: return
        runCatching { val o = org.json.JSONObject(s)
            for (i in 4..5) o.optJSONArray("ch$i")?.let { setCh(Ch(i, it.getInt(0), it.getInt(1), it.getInt(2), it.getInt(3))) }
            for (i in 4..5) stockX(o.optJSONArray("x$i"))?.let { (sl, hz) -> setXover(i, sl, if (sl == 0) (if (i % 2 == 0) 20000 else 20) else hz) } }
        c.getSharedPreferences("learn", 0).edit().remove("akStockSub").apply()
    }
    @Volatile var lastPush = ""
    /** Крутизна приложения → ближайшая, что понимает чип (0 — выкл). */
    /** Крутизна приложения → та, что есть у чипа (родное приложение: xoverSlopeInts = {0, 6, 12, 24, 36, 48}; 18 у чипа нет —
     *  раньше уходило 18). Посередине — круче: 18 → 24 (пищалки и двери берегутся сильнее). */
    private fun slope(hz: Double, sl: Int) = if (hz <= 0) 0 else intArrayOf(48, 36, 24, 12, 6).minByOrNull { Math.abs(it - sl) }!!
    /** Заводские значения чипа — один раз, до первой нашей команды («↩ Как было» вернёт их). */
    private fun saveStock(c: Context) {
        val pr = c.getSharedPreferences("learn", 0); if (pr.contains("akStock")) return
        val o = org.json.JSONObject()
        for (i in 0..3) readCh(i)?.let { o.put("ch$i", org.json.JSONArray(listOf(it.delay, it.unit, it.invert, it.gain))) }
        // фильтры: только прочитанные. Раньше непрочитанный писался как [0, 0], и «↩ Как было» выключало родной фильтр
        val md = wayMode(); o.put("way", md)
        for (i in XOVER_KEYS.indices) getX(i, md)?.let { o.put("x$i", org.json.JSONArray(listOf(it.getInt("slope"), it.getInt("hz")))) }
        getBundle("data.set.dsp.bass_boost_front")?.let { o.put("bb", org.json.JSONArray(listOf(it.getInt("bass_range", 0), it.getInt("gain", 0)))) }
        o.put("ld", getInt("data.set.dsp.eq_loudness_on", -1)); o.put("eqT", getInt("data.set.dsp.eq_type", -1))
        if (o.has("ch0")) pr.edit().putString("akStock", o.toString()).apply()
    }
    /** Громкость магнитолы — её делает сам чип ПОСЛЕ приложения: деление 0…40 → дБ по таблице службы магнитолы (39 = 0 дБ). */
    private val VOL_TABLE = intArrayOf(-144, -83, -73, -71, -59, -54, -48, -44, -41, -39, -38, -36, -34, -32, -30, -28, -26, -24, -23, -22, -21, -20, -18, -17, -16, -15, -14, -13, -11, -10, -9, -8, -7, -6, -5, -4, -3, -2, -1, 0, 1)
    fun volDb(idx: Int, max: Int): Double { val i = if (max == 40) idx else Math.round(idx * 40.0 / maxOf(1, max)).toInt(); return VOL_TABLE[i.coerceIn(0, 40)].toDouble().coerceIn(-60.0, 0.0) }
    // ── эквалайзер, бас-буст и Loudness чипа (через его же службу, без root) ──
    val BB_HZ = intArrayOf(54, 68, 86, 108, 134, 172, 214)
    private val EQ16 = intArrayOf(30, 50, 80, 125, 200, 300, 500, 800, 1000, 1250, 2000, 3000, 5000, 8000, 12000, 16000)
    private val EQ40 = intArrayOf(20, 30, 40, 50, 60, 70, 80, 90, 100, 125, 200, 300, 400, 500, 600, 700, 800, 900, 1000, 1100, 1250, 1500, 1800, 2000, 3000, 4000, 5000, 8000, 9000, 10000, 11000, 12000, 13000, 14000, 15000, 16000, 17000, 18000, 19000, 20000)
    @Volatile private var eqFc: IntArray? = null
    /** Полосы эквалайзера чипа: 16 (заводская настройка 0) или 40. */
    fun eqBands(): IntArray = eqFc ?: (if (getInt("data.factory.audio.akm_7604_eq_band_number", 0) == 0) EQ16 else EQ40).also { eqFc = it }
    /** Что чип сыграет на самом деле по доле sh (31 полоса ISO): те же полосы и подбор, что уходят в чип (push), — их АЧХ на частотах
     *  ISO. Полосы чипа (16 через 2/3 октавы или 40) не повторяют узкие места кривой (особенно при 32 ползунках): это недоделанное
     *  (или задетое у соседей) приложение досчитывает само (Params.chipReal). Служба не ответила, сколько полос, — 16 (заводское). */
    fun realDb(sh: DoubleArray): DoubleArray { val fc = runCatching { eqBands() }.getOrDefault(EQ16); val q = if (fc.size > 20) 5.0 else 2.0
        val g = fitBands(sh, fc, q); val fs = 48000.0
        val bells = fc.indices.filter { g[it] != 0 }.map { j -> Biquad().apply { peaking(fs, fc[j].toDouble(), q, g[j].toDouble()) } }
        return DoubleArray(31) { i -> bells.sumOf { it.magDb(fs, ISO31[i]) } } }
    /** Бас-буст чипа — как в родном приложении: одна команда, позиция 1 (requestSetBass(1, …)). Раньше слали ещё и позицию 2 —
     *  родное её не трогает; при выключении она обнуляется (вдруг её успела записать старая версия). */
    fun setBassBoost(hz: Int, gain: Int) { val g = gain.coerceIn(0, 8); val h = if (g == 0) 0 else hz
        oneway("request.dsp.set_bass_boost", Bundle().apply { putInt("loudspeaker_position", 1); putInt("bass_range", h); putInt("gain", g) })
        if (g == 0) oneway("request.dsp.set_bass_boost", Bundle().apply { putInt("loudspeaker_position", 2); putInt("bass_range", 0); putInt("gain", 0) }) }
    fun setLoudness(on: Boolean) = oneway("request.dsp.set_loudness_on", Bundle().apply { putBoolean("arg_boolean", on) })
    fun setEqBand(i: Int, fc: Int, q: Float, gain: Int) = oneway("request.dsp.set_eq_band_item", Bundle().apply { putInt("band_index", i); putInt("hz", fc); putFloat("band_q", q); putInt("gain", gain) })
    /** Кривая приложения (31 полоса ISO) на частоте f — по логарифму частоты. */
    /** Полосы чипа по кривой. Соседние колокола (Q 2 на 16 полосах) складываются: раньше в полосу шло значение кривой на её частоте,
     *  и в чипе выходило больше задуманного («Поп»: +12,8 → +14,4 дБ). Теперь — подбор: отклик всех полос вместе ≈ кривой
     *  (шаг 1 дБ, ±12), задуманный подъём не превышается — чип не перегружается тем, чего не просили. */
    fun fitBands(cc: DoubleArray, fc: IntArray, q: Double): IntArray {
        val n = fc.size; val fs = 48000.0
        val grid = ArrayList<Double>(); var f = 20.0; while (f <= 20000.0) { grid.add(f); f *= Math.pow(2.0, 1.0 / 6) }
        val t = DoubleArray(grid.size) { curveAt(cc, grid[it]) }
        val near = IntArray(n) { j -> grid.indices.minByOrNull { Math.abs(Math.log(grid[it] / fc[j])) }!! }
        fun resp(g: DoubleArray): DoubleArray { val r = DoubleArray(grid.size)
            for (j in 0 until n) if (g[j] != 0.0) { val b = Biquad().apply { peaking(fs, fc[j].toDouble(), q, g[j]) }; for (k in grid.indices) r[k] += b.magDb(fs, grid[k]) }; return r }
        val g = DoubleArray(n) { curveAt(cc, fc[it].toDouble()).coerceIn(-12.0, 12.0) }
        repeat(25) { val r = resp(g); for (j in 0 until n) g[j] = (g[j] + 0.6 * (t[near[j]] - r[near[j]])).coerceIn(-12.0, 12.0) }
        val gi = IntArray(n) { Math.round(g[it]).toInt() }
        // ошибка: квадраты отклонений, а превышение задуманного — вчетверо дороже (лишний подъём — перегруз)
        fun err(x: IntArray): Double { val r = resp(DoubleArray(n) { x[it].toDouble() }); var e = 0.0
            for (k in grid.indices) { val d = r[k] - t[k]; e += d * d + (if (d > 0.5) 4 * d * d else 0.0) }; return e }
        var best = err(gi)
        repeat(3) { for (j in 0 until n) for (d in intArrayOf(-1, 1)) { val v = gi[j] + d; if (v !in -12..12) continue; gi[j] = v; val e = err(gi); if (e < best) best = e else gi[j] -= d } }
        capBands(gi, fc, q, cc)
        return gi }
    /** Жёсткий предел после подбора: шаг 1 дБ и соседние колокола давали местами на 0,5–1,7 дБ выше самого высокого подъёма
     *  кривой (между точками подбора и у крутых спадов) — с «Запасом под EQ чипа» это перегруз внутри чипа (запас = самый высокий
     *  подъём кривой), без запаса — подъём там, где чип должен только вырезать. Теперь отклик всех полос нигде не выше самого
     *  высокого подъёма кривой (без подъёмов — нуля) больше чем на 0,2 дБ: лишнее снимается с полосы, что сильнее всех влияет в этой точке. */
    private fun capBands(gi: IntArray, fc: IntArray, q: Double, cc: DoubleArray) {
        val fs = 48000.0; val pts = ArrayList<Double>(); var f = 20.0; while (f <= 20000.0) { pts.add(f); f *= Math.pow(2.0, 1.0 / 24) }
        val t = DoubleArray(pts.size) { curveAt(cc, pts[it]) }; val top = Math.max(0.0, t.max())
        val shape = Array(fc.size) { j -> val b = Biquad().apply { peaking(fs, fc[j].toDouble(), q, 6.0) }; DoubleArray(pts.size) { b.magDb(fs, pts[it]) } }
        // вклад каждой полосы и сумма — считаются один раз, дальше пересчитывается только изменённая полоса (у 40-полосного чипа
        // полный пересчёт на каждом шаге — до 1,5 млн откликов, на процессоре магнитолы это секунды)
        fun bandArr(j: Int) = if (gi[j] == 0) DoubleArray(pts.size) else { val b = Biquad().apply { peaking(fs, fc[j].toDouble(), q, gi[j].toDouble()) }; DoubleArray(pts.size) { b.magDb(fs, pts[it]) } }
        val con = Array(fc.size) { bandArr(it) }; val r = DoubleArray(pts.size) { k -> var s = 0.0; for (j in fc.indices) s += con[j][k]; s }
        for (it in 0 until 4 * fc.size) {
            var wk = -1; var we = 0.0
            for (k in pts.indices) { val e = r[k] - top - 0.2; if (e > we + 1e-9) { we = e; wk = k } }
            if (wk < 0) return
            // полоса, что сильнее всех влияет в этой точке (по форме колокола): подъём — меньше, вырез — глубже
            val j = fc.indices.maxByOrNull { shape[it][wk] } ?: return; if (gi[j] <= -12) return
            gi[j] -= 1; val nb = bandArr(j); for (k in pts.indices) r[k] += nb[k] - con[j][k]; con[j] = nb } }
    fun curveAt(c: DoubleArray, f: Double): Double { val x = Math.log(f); val iso = ISO31
        if (f <= iso[0]) return c[0]; if (f >= iso[30]) return c[30]
        val k = (0 until 30).first { f < iso[it + 1] }; val t = (x - Math.log(iso[k])) / (Math.log(iso[k + 1]) - Math.log(iso[k])); return c[k] + (c[k + 1] - c[k]) * t }
    // из потока отправки, сверки (поток DspLearn) и экрана — отсюда не обычная HashMap
    private val sentEq = java.util.concurrent.ConcurrentHashMap<Int, Int>(); @Volatile private var sentFx: String? = null; @Volatile private var fxMiss = 0
    fun setXover(pos: Int, slope: Int, hz: Int) = oneway("request.dsp.set_xover", Bundle().apply { putInt("position", pos); putInt("slope", slope); putInt("hz", hz.coerceIn(20, 20000)) })

    /** Всё, что чип умеет по каналам, — в чип: задержки, уровни, фаза каждого угла; ФВЧ/ФНЧ — по парам (перед, тыл).
     *  Пачки склеиваются: пока пишем — копится только последнее. */
    fun push(c: Context, p: Params) { if (Remote.isClient()) return; 
        if (pend.getAndSet(p.copy()) != null) return
        pool.execute { Thread.sleep(60); val q = pend.getAndSet(null) ?: return@execute
            try {
                saveStock(c)
                // задержки всех выходов вместе (с каналами саба — общий ноль у самого позднего из шести)
                val ms = q.finalMs6(); val subOn = q.subN > 0
                val off = maxOf(0.0, (q.corners.map { it.db } + (if (subOn) q.subs.take(q.subN).map { it.db } else emptyList())).max())   // чип умеет только −10…0 дБ: самый громкий канал — 0
                val unit = c.getSharedPreferences("learn", 0).getString("akStock", null)?.let { runCatching { org.json.JSONObject(it).getJSONArray("ch0").getInt(1) }.getOrNull() } ?: 0
                var n = 0; var nx = 0
                for (i in 0..3) { val cr = q.corners[i]
                    // «Канал выключен» и «Соло» — чипом: он умеет только −10 дБ (тише не даёт), раньше выключенный канал в чипе играл как ни в чём не бывало
                    val quiet = cr.mute || (q.solo in 0..3 && q.solo != i)
                    val ch = Ch(i, Math.round(ms[i] * 100).toInt().coerceIn(0, 1400), unit, if (cr.inv) 1 else 0, if (quiet) -10 else Math.round(cr.db - off).toInt().coerceIn(-10, 0))
                    if (sentCh[i] != ch) { setCh(ch); sentCh[i] = ch; n++ } }
                // каналы саба: задержка, уровень, фаза; ФНЧ/ФВЧ саба — общие (позиции 4 и 5)
                if (subOn) { saveStockSub(c)
                    for (i in 4..5) { val sc = q.subs[if (q.subN == 1) 0 else i - 4]
                        val ch = Ch(i, Math.round(ms[i] * 100).toInt().coerceIn(0, 1400), unit, if (sc.inv) 1 else 0, if (sc.mute) -10 else Math.round(sc.db - off).toInt().coerceIn(-10, 0))
                        if (sentCh[i] != ch) { setCh(ch); sentCh[i] = ch; n++ } }
                    val s0 = q.subs[0]
                    for ((pos, lp) in listOf(4 to true, 5 to false)) { val hz = if (lp) (if (s0.lp in 1.0..19999.0) s0.lp else 0.0) else s0.hp
                        val sl = slope(hz, if (lp) s0.lpSl else s0.hpSl); val k = "$sl/${hz.toInt()}"
                        if (sentX[pos] != k) { setXover(pos, sl, if (sl == 0) (if (lp) 20000 else 20) else hz.toInt()); sentX[pos] = k; n++ } }
                } else if (sentCh[4] != null || sentCh[5] != null) { restoreSub(c); sentCh[4] = null; sentCh[5] = null; sentX[4] = null; sentX[5] = null; n++ }
                // пары: 0 перед ФНЧ · 1 перед ФВЧ · 2 тыл ФНЧ · 3 тыл ФВЧ (у левого и правого в паре — одно значение, берём левый)
                for ((pos, ci, lp) in listOf(Triple(0, 0, true), Triple(1, 0, false), Triple(2, 2, true), Triple(3, 2, false))) {
                    val cr = q.corners[ci]; val hz = if (lp) (if (cr.lp in 1.0..19999.0) cr.lp else 0.0) else cr.hp
                    val sl = slope(hz, if (lp) cr.lpSl else cr.hpSl); val hzS = hz
                    val k = "$sl/${hzS.toInt()}"
                    if (sentX[pos] != k) { setXover(pos, sl, if (sl == 0) (if (lp) 20000 else 20) else hzS.toInt()); sentX[pos] = k; nx++; n++ } }
                // что встало в чип (после записи — чтение тех же ключей, с режимом выходов): на экране — правда чипа, а не «что послали»
                if (nx > 0 || chipX[0] == null) runCatching { Thread.sleep(120); val md = wayMode(); chipWay = md; for (pos in 0..3) chipX[pos] = getX(pos, md)?.let { "${it.getInt("slope")}/${it.getInt("hz")}" } }
                // бас-буст и Loudness — чипом (после громкости, как родная обработка)
                val stock = c.getSharedPreferences("learn", 0).getString("akStock", null)?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
                if (q.chipFx) {
                    // бас-буст блоком чипа — только с запасом; без него он уже в кривой EQ (полосы чипа + приложение), блок — 0
                    val hz = if (q.chipBbOn() && q.bbDb >= 0.5) BB_HZ.minByOrNull { Math.abs(it - q.bbHz) }!! else 0
                    val g = if (hz == 0) 0 else Math.round(q.bbDb.coerceIn(0.0, 8.0)).toInt(); val ld = q.smartLoud && !(q.ldEng && app.carsound.ShizukuBridge.looping); val k = "$hz/$g/$ld"   // «DSP + движок»: Loudness — движок, у чипа выкл
                    if (sentFx != k) { setBassBoost(hz, g); setLoudness(ld); sentFx = k; n++ }
                } else if (q.enabled && app.carsound.ShizukuBridge.looping && DspLearn.flatWanted(c)) {
                    // бас-буст и Loudness — не чипом, а движком (петля играет): в чипе — выкл, как в режиме движка с «ровно». Раньше чипу
                    // возвращались заводские: его Loudness стоит после лимитера приложения и сильнее всего на тихой — второй слой низа поверх
                    // движка (хрип, который ручка громкости не лечит). Петли нет (движок не играет) или «ровно» выключено — родное, как было (ветка ниже)
                    val k = "0/0/false"; if (sentFx != k) { setBassBoost(0, 0); setLoudness(false); sentFx = k; n++ }
                } else if (sentFx != null) {   // выключили — вернуть, как было у чипа
                    stock?.optJSONArray("bb")?.let { setBassBoost(it.getInt(0), it.getInt(1)) } ?: setBassBoost(0, 0)
                    stock?.optInt("ld", -1)?.let { if (it >= 0) setLoudness(it == 1) }; sentFx = null; n++ }
                // эквалайзер — чипом: кривая приложения в его полосы (шаг 1 дБ, ±12)
                val cc = q.chipCurve
                if (q.eqChip && cc != null) { val fc = eqBands(); val qq = if (fc.size > 20) 5f else 2f; val gs = fitBands(cc, fc, qq.toDouble())
                    for (i in fc.indices) { val g = gs[i]
                        if (sentEq[i] != g) { setEqBand(i, fc[i], qq, g); sentEq[i] = g; n++ } } }
                // линейная фаза в движке или EQ движком (не чипом, петля играет) — чип ровно; раньше при EQ движком чипу возвращался заводской тип EQ
                // (второй EQ поверх движка). «Ровно» выключено — заводской тип, как было (ветка ниже)
                else if (q.eqLin || (!q.eqChip && q.enabled && app.carsound.ShizukuBridge.looping && DspLearn.flatWanted(c))) { val fc = eqBands(); val qq = if (fc.size > 20) 5f else 2f
                    for (i in fc.indices) if (sentEq[i] != 0) { setEqBand(i, fc[i], qq, 0); sentEq[i] = 0; n++ } }
                else if (sentEq.isNotEmpty()) { sentEq.clear(); oneway("request.dsp.reset_eq_user_mode", Bundle())
                    stock?.optInt("eqT", -1)?.let { if (it >= 0) oneway("request.dsp.set_eq_type", Bundle().apply { putInt("arg_int", it) }) }; n++ }
                if (n > 0) { c.getSharedPreferences("hu_learn", 0).edit().putBoolean("touched", true).apply() }
                if (isFlat(c)) c.getSharedPreferences("learn", 0).edit().putBoolean("akFlat", false).apply()
                lastPush = "✔ в чипе: " + (0..3).joinToString(" · ") { "${CH[it]} ${"%.2f".format(ms[it])} мс" }
            } catch (t: Throwable) { lastPush = "✖ чип не принял: ${t.message}"; Engine.note("AK7604: $lastPush") }
        }
    }
    /** Чип сейчас «ровно» (режим движка): обработку выключили или приложение закрыли — вернуть родное (DspLearn.restoreAll). */
    fun isFlat(c: Context) = c.getSharedPreferences("learn", 0).getBoolean("akFlat", false)
    private val flatPend = java.util.concurrent.atomic.AtomicBoolean(false)
    /** Режим движка (не «DSP магнитолы»): звук делает приложение — родной DSP чипа ровно по тому, что делает движок:
     *  эквалайзер 0, бас-буст и Loudness выкл, задержки 0, фаза 0, уровни 0 дБ — иначе всё это звучало бы дважды (фаза дважды —
     *  обратно), а родные уровни давали бы перепад громкости при смене режима. ФВЧ/ФНЧ — родные (берегут пищалки и двери; если
     *  в «DSP магнитолы» в них стояли значения приложения — прямо к родным), каналы саба — родные.
     *  Один переход из любого состояния (из «DSP магнитолы» — без промежуточного возврата заводских): пишется только то, что
     *  отличается, — каждая запись в чип на ходу — возможный щелчок, лишних нет. */
    fun pushFlat(c: Context) { if (Remote.isClient() || flatPend.getAndSet(true)) return
        pool.execute { Thread.sleep(60); flatPend.set(false)
            try { val first = !isFlat(c); var n = flatOnce(c)
                c.getSharedPreferences("learn", 0).edit().putBoolean("akFlat", true).apply()
                // чип после смены режима бывает ещё занят — через 1,5 с сверить (только чтение) и дослать лишь разошедшееся
                if (first) { Thread.sleep(1500); if (verify() > 0) n += flatOnce(c) }
                if (n > 0) { c.getSharedPreferences("hu_learn", 0).edit().putBoolean("touched", true).apply(); lastPush = "✔ родной DSP — ровно (звук делает приложение)"; Engine.note("AK7604: родной DSP — ровно, звук делает приложение ($n)") }
            } catch (t: Throwable) { lastPush = "✖ чип не принял: ${t.message}"; Engine.note("AK7604: ровно не вышло: ${t.message}") } } }
    private fun flatOnce(c: Context): Int { var n = 0
        saveStock(c)
        val st = c.getSharedPreferences("learn", 0).getString("akStock", null)?.let { runCatching { org.json.JSONObject(it) }.getOrNull() } ?: return 0
        val unit = st.optJSONArray("ch0")?.optInt(1) ?: 0
        for (i in 0..3) { val ch = Ch(i, 0, st.optJSONArray("ch$i")?.optInt(1) ?: unit, 0, 0); if (sentCh[i] != ch) { setCh(ch); sentCh[i] = ch; n++ } }
        // каналы саба писало приложение («DSP магнитолы» с сабом) — к родным
        if (sentCh[4] != null || sentCh[5] != null) { restoreSub(c); sentCh[4] = null; sentCh[5] = null; sentX[4] = null; sentX[5] = null; n++ }
        // фильтры: в чипе значения приложения — к родным (неизвестно, что в чипе, — значит, родные: не трогаем)
        for (pos in 0..3) { val cur = sentX[pos] ?: continue; val (sl, hz) = stockX(st.optJSONArray("x$pos")) ?: continue; val k = "$sl/$hz"
            if (cur != k) { setXover(pos, sl, if (sl == 0) (if (pos % 2 == 0) 20000 else 20) else hz); sentX[pos] = k; n++ } }
        val k = "0/0/false"; if (sentFx != k) { setBassBoost(0, 0); setLoudness(false); sentFx = k; n++ }
        val fc = eqBands(); val qq = if (fc.size > 20) 5f else 2f
        for (i in fc.indices) if (sentEq[i] != 0) { setEqBand(i, fc[i], qq, 0); sentEq[i] = 0; n++ }
        return n }
    /** Различия левого и правого в паре, которые чип не умеет (ФВЧ/ФНЧ у него на пару). */
    fun pairWarn(p: Params): String? {
        fun d(a: Corner, b: Corner) = Math.abs(a.hp - b.hp) > 1 || Math.abs(a.lp - b.lp) > 1 || a.hpSl != b.hpSl || a.lpSl != b.lpSl
        val bad = listOfNotNull(if (d(p.corners[0], p.corners[1])) "перед" else null, if (d(p.corners[2], p.corners[3])) "тыл" else null)
        return if (bad.isEmpty()) null else "ФВЧ/ФНЧ чип делает на пару (" + bad.joinToString(", ") + "): у правого берутся значения левого."
    }
    /** «⬇ Забрать из DSP магнитолы»: что сейчас стоит в чипе — в приложение (задержки, уровни, фаза, ФВЧ/ФНЧ, бас-буст, Loudness). */
    fun importTo(c: Context, p: Params): String { val got = ArrayList<String>()
        for (i in 0..3) runCatching { readCh(i) }.getOrNull()?.let { ch -> val cr = p.corners[i]; cr.ms = ch.delay / 100.0; cr.db = ch.gain.toDouble(); cr.inv = ch.invert != 0; got.add(CH[i]) }
        if (p.subN > 0) for (k in 0 until p.subN) runCatching { readCh(4 + k) }.getOrNull()?.let { ch -> val sc = p.subs[k]; sc.ms = ch.delay / 100.0; sc.db = ch.gain.toDouble(); sc.inv = ch.invert != 0; got.add(CH[4 + k]) }
        if (got.isNotEmpty()) p.delaySrc = "manual"
        // пары: 0 перед ФНЧ · 1 перед ФВЧ · 2 тыл ФНЧ · 3 тыл ФВЧ
        val md = wayMode(); for (pos in 0..3) getX(pos, md)?.let { b -> val sl = b.getInt("slope"); val hz = b.getInt("hz").toDouble(); val lp = pos % 2 == 0
            for (ci in (if (pos < 2) 0..1 else 2..3)) { val cr = p.corners[ci]
                if (lp) { cr.lp = if (sl == 0) 0.0 else hz; if (sl > 0) cr.lpSl = sl } else { cr.hp = if (sl == 0) 0.0 else hz; if (sl > 0) cr.hpSl = sl } }
            if (pos == 3) got.add("фильтры") }
        runCatching { getBundle("data.set.dsp.bass_boost_front") }.getOrNull()?.let { b -> val hz = b.getInt("bass_range", 0); val g = b.getInt("gain", 0)
            p.bbOn = hz > 0 && g > 0; if (hz > 0) p.bbHz = hz.toDouble(); p.bbDb = g.toDouble(); if (p.fxPick != "eng") p.chipFx = true; got.add("бас-буст") }
        runCatching { getInt("data.set.dsp.eq_loudness_on", -1) }.getOrNull()?.let { if (it >= 0) { p.smartLoud = it == 1; if (p.fxPick != "eng") p.chipFx = true; got.add("Loudness") } }
        return if (got.isEmpty()) "✖ Чип не отдал настройки (нужен Shizuku или встроенный ADB, или служба магнитолы не ответила)." else "Забрал из чипа: задержки, уровни и фаза (" + got.filter { it.length == 2 }.joinToString(" ") { L.t(it) } + ")" +
            got.filter { it.length > 2 }.joinToString("") { ", " + L.t(it) } + ". Эквалайзер чипа приложение пока прочитать не умеет — его кривую задаёт приложение."
    }
    /** Сверка (только чтение): то, что приложение уже отправило, всё ещё стоит в чипе? Разошлось (магнитола после сна вернула своё) —
     *  забыть это, следующая отправка пошлёт только расходящееся. Возвращает, сколько разошлось. */
    fun verify(): Int { var n = 0
        for (i in 0..5) { val s = sentCh[i] ?: continue; val r = runCatching { readCh(i) }.getOrNull() ?: continue
            if (r.delay != s.delay.coerceIn(0, 1400) || r.invert != s.invert || r.gain != s.gain.coerceIn(-10, 0)) { sentCh[i] = null; n++ } }
        val md = wayMode(); for (pos in XOVER_KEYS.indices) { val s = sentX[pos] ?: continue; val b = getX(pos, md) ?: continue
            val sl = s.substringBefore('/').toIntOrNull() ?: continue; val hz = s.substringAfter('/').toIntOrNull() ?: continue
            // частоту служба может округлить до своей сетки — расхождение меньше 3 % не считаем
            val want = hz.coerceIn(20, 20000)
            if (b.getInt("slope") != sl || (sl != 0 && Math.abs(b.getInt("hz") - want) > maxOf(2, want * 3 / 100))) { sentX[pos] = null; n++ } }
        // бас-буст и Loudness чипа: служба их отдаёт (как при запоминании заводских) — после сна магнитола могла вернуть свои.
        // Если чип отдаёт их не в той шкале, в какой принимает (без живой магнитолы не проверить), — сверка не спорит бесконечно:
        // три расхождения подряд сразу после досылки — бас-буст и Loudness больше не сверяются до перезапуска
        sentFx?.let { k -> if (fxMiss < 3) runCatching { val p = k.split('/'); val hz = p[0].toInt(); val g = p[1].toInt(); val ld = p[2].toBoolean()
            val b = getBundle("data.set.dsp.bass_boost_front"); val l = getInt("data.set.dsp.eq_loudness_on", -1)
            val bbOk = b == null || (if (g == 0) b.getInt("gain", 0) == 0 else b.getInt("bass_range", -1) == hz && b.getInt("gain", -1) == g)
            val ldOk = l < 0 || (l == 1) == ld
            if (!bbOk || !ldOk) { sentFx = null; fxMiss++; n++ } else fxMiss = 0 } }
        if (n > 0) Engine.note("AK7604: сверка — в чипе разошлось $n, досылаю")
        return n }
    /** Последняя отправка не прошла (служба магнитолы не ответила) — досылаем, когда станет можно. */
    fun failed() = lastPush.startsWith("✖")
    /** Забыть, что уже отправлено, — следующая отправка пойдёт целиком (после смены режима, перезапуска службы магнитолы). */
    fun resend() { sentCh.fill(null); sentX.fill(null); sentEq.clear() }
    /** Вернуть заводские значения чипа. */
    fun restore(c: Context) { if (Remote.isClient()) return; 
        sentCh.fill(null); sentX.fill(null); val hadEq = sentEq.isNotEmpty(); sentEq.clear(); sentFx = null
        val s = c.getSharedPreferences("learn", 0).getString("akStock", null) ?: return
        pool.execute { runCatching { val o = org.json.JSONObject(s)
            for (i in 0..3) o.optJSONArray("ch$i")?.let { setCh(Ch(i, it.getInt(0), it.getInt(1), it.getInt(2), it.getInt(3))) }
            restoreSub(c)
            // фильтр, который не прочитался при запоминании, не трогаем (раньше вместо него уходило «выкл»)
            for (i in XOVER_KEYS.indices) stockX(o.optJSONArray("x$i"))?.let { (sl, hz) -> setXover(i, sl, if (sl == 0) (if (i % 2 == 0) 20000 else 20) else hz) }
            o.optJSONArray("bb")?.let { setBassBoost(it.getInt(0), it.getInt(1)) }
            o.optInt("ld", -1).let { if (it >= 0) setLoudness(it == 1) }
            if (hadEq) { oneway("request.dsp.reset_eq_user_mode", Bundle()); o.optInt("eqT", -1).let { if (it >= 0) oneway("request.dsp.set_eq_type", Bundle().apply { putInt("arg_int", it) }) } }
            c.getSharedPreferences("learn", 0).edit().remove("akStock").remove("akFlat").apply()
            // отправка, стоявшая в очереди перед возвратом, успела записать «отправлено» — после возврата в чипе заводское:
            // забыть, иначе при следующем включении эти значения не ушли бы (приложение считало бы, что они уже в чипе)
            sentCh.fill(null); sentX.fill(null); sentEq.clear(); sentFx = null; chipX.fill(null)
            Engine.note("AK7604: заводские значения возвращены")
        }.onFailure { Engine.note("AK7604: вернуть не вышло: ${it.message}") } }
    }

    /** Проба: ПЛ дважды приглушается до −10 дБ на 2 с и возвращается. Слышно, как звук уходит вправо, — управление работает.
     *  Исходное значение возвращается в любом случае. */
    fun probe(onStep: (String) -> Unit): String {
        val sb = StringBuilder()
        val orig = runCatching { readCh(0) }.getOrElse { return "✖ Служба магнитолы не ответила: ${it.message}\nНужен Shizuku или встроенный ADB (на этой магнитоле — с root)." }
            ?: return "✖ Служба ответила, но настроек ПЛ не отдала. Пришли этот текст автору.\n\n" + runCatching { readAll() }.getOrDefault("")
        sb.append("Было: ").append(orig.text()).append('\n')
        val low = if (orig.gain > -6) -10 else 0
        var seen = false
        try {
            repeat(2) { n ->
                onStep("Проба AK7604: ПЛ → $low дБ (${n + 1}/2) — слушай левый передний")
                setCh(orig.copy(gain = low)); Thread.sleep(400)
                val now = runCatching { readCh(0) }.getOrNull()
                if (now?.gain == low) seen = true
                Thread.sleep(1800)
                onStep("Проба AK7604: ПЛ вернул (${n + 1}/2)")
                setCh(orig); Thread.sleep(1200)
            }
        } catch (t: Throwable) { sb.append("Ошибка: ").append(t.message).append('\n') }
        finally { runCatching { setCh(orig) } }
        val back = runCatching { readCh(0) }.getOrNull()
        sb.append("Стало: ").append(back?.text() ?: "—").append('\n')
        sb.append(if (seen) "✔ Служба приняла команду: значение в чипе менялось на $low дБ и вернулось.\n" else "⚠ Значение в хранилище не поменялось — служба могла не принять команду.\n")
        sb.append("Если левый передний дважды стихал — управление чипом работает.")
        Engine.note("AK7604 проба: seen=$seen")
        return sb.toString()
    }
}

