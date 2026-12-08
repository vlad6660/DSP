package app.carsound

import android.content.Context
import java.io.File
import kotlin.math.*

/**
 * Файлы JamesDSP и ViPER4Android:
 *  • .irs / .wav (импульсы свёртки) — в «Комнаты» (свои файлы);
 *  • .vdc (DDC — каскад биквадов для 44,1 и 48 кГц) — коррекция звука, включается кнопкой;
 *  • .tar (пресет JamesDSP: настройки dsp_*.xml) — эквалайзер, графический/параметрический EQ, бас, реверберация,
 *    кроссфид, ширина, лимитер и громкость переносятся в текущий звук (машины или наушников).
 */
object Import {
    class Item(val kind: String, val title: String, val file: File, val active: Boolean)
    fun ddcDir(c: Context) = File(c.filesDir, "ddc").apply { mkdirs() }
    private fun log(c: Context) = File(c.filesDir, "imported_presets.txt")

    fun list(c: Context): List<Item> {
        val out = ArrayList<Item>()
        ddcDir(c).listFiles()?.filter { it.name.endsWith(".vdc", true) }?.sortedBy { it.name.lowercase() }?.forEach { out.add(Item("vdc", "DDC · " + it.nameWithoutExtension, it, Engine.p.ddc == it.name)) }
        File(RoomLib.dir(c), "user").listFiles()?.filter { RoomLib.isAudio(it.name) }?.sortedBy { it.name.lowercase() }?.forEach { out.add(Item("irs", L.t("Комната") + " · " + it.nameWithoutExtension, it, Engine.p.space.room == "user/${it.name}")) }
        log(c).takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() }?.forEach { out.add(Item("preset", L.t("Пресет") + " · " + it, log(c), false)) }
        return out
    }
    fun delete(c: Context, it: Item) { when (it.kind) {
        "vdc" -> { if (Engine.p.ddc == it.file.name) Engine.p.ddc = ""; ddcCache.clear(); it.file.delete() }
        "irs" -> { val key = "user/${it.file.name}"; if (Engine.p.space.room == key) Engine.p.space.room = ""; RoomLib.delete(c, key) }
        "preset" -> { val l = log(c); l.writeText(l.readLines().filter { s -> L.t("Пресет") + " · " + s != it.title }.joinToString("\n")) } } }
    fun toggleVdc(c: Context, it: Item) { Engine.p.ddc = if (Engine.p.ddc == it.file.name) "" else it.file.name }

    /** Добавить файл; возвращает строку-отчёт для пользователя. */
    fun add(c: Context, name: String, b: ByteArray, p: Params): String {
        appCtx = c.applicationContext
        val ext = name.substringAfterLast('.', "").lowercase()
        return when {
            ext == "vdc" || String(b, 0, min(b.size, 16), Charsets.ISO_8859_1).startsWith("SR_") -> {
                val t = String(b); parseVdc(t, 48000.0) ?: return "✖ $name: " + L.t("не похоже на DDC")
                val f = File(ddcDir(c), name.replace(Regex("[\\\\/:*?\"<>|]"), "_")); f.writeText(t); p.ddc = f.name; ddcCache.clear()
                "✔ $name: " + L.t("коррекция DDC включена")
            }
            ext == "tar" || (b.size > 512 && String(b, 257, 5, Charsets.ISO_8859_1) == "ustar") -> preset(c, name, b, p)
            RoomLib.readWav(b) != null || RoomLib.isAudio(name) -> { val key = RoomLib.importFile(c, name, b); p.space.room = key; p.space.revOn = true; p.space.revPre = ""
                "✔ $name: " + L.t("комната добавлена и выбрана (Пространство → Комнаты)") }
            ext == "xml" -> "✖ $name: " + L.t("пресеты ViPER4Android не переносятся — переносятся их .irs и .vdc")
            ext == "eel" -> "✖ $name: " + L.t("скрипты Liveprog (EEL) приложение не исполняет")
            else -> "✖ $name: " + L.t("неизвестный формат")
        }
    }

    // ---------- DDC (.vdc) ----------
    /** Строки «SR_44100:b0,b1,b2,a1,a2,…» и «SR_48000:…» → коэффициенты для частоты движка (знак a — как в ViPER: y = … + a1·y1 + a2·y2). */
    fun parseVdc(t: String, fs: Double): DoubleArray? {
        val m = HashMap<Int, DoubleArray>()
        for (l in t.lines()) { val s = l.trim(); if (!s.startsWith("SR_")) continue
            val sr = s.substring(3).substringBefore(':').toIntOrNull() ?: continue
            val v = s.substringAfter(':').split(',').mapNotNull { it.trim().toDoubleOrNull() }
            if (v.size >= 5 && v.size % 5 == 0 && v.all { it.isFinite() }) m[sr] = v.toDoubleArray() }
        if (m.isEmpty()) return null
        return m.minByOrNull { abs(it.key - fs) }!!.value
    }
    private val ddcCache = HashMap<String, DoubleArray>()
    fun clearCache() = synchronized(ddcCache) { ddcCache.clear() }
    fun ddcCoefs(name: String, fs: Double): DoubleArray? { if (name.isEmpty() || !::appCtx.isInitialized) return null
        val k = "$name@${fs.toInt()}"; synchronized(ddcCache) { ddcCache[k]?.let { return it } }
        val f = File(ddcDir(appCtx), name); if (!f.exists()) return null
        val c = parseVdc(f.readText(), fs) ?: return null; synchronized(ddcCache) { ddcCache[k] = c }; return c }
    lateinit var appCtx: Context
    fun init(c: Context) { appCtx = c.applicationContext }

    // ---------- пресет JamesDSP (.tar) ----------
    private fun tarFiles(b: ByteArray): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>(); var p = 0
        while (p + 512 <= b.size) { val name = String(b, p, 100, Charsets.UTF_8).trimEnd('\u0000').trim(); if (name.isEmpty()) break
            val size = String(b, p + 124, 12, Charsets.ISO_8859_1).trim('\u0000', ' ').toLongOrNull(8) ?: 0L
            val type = b[p + 156].toInt().toChar()
            val st = p + 512; val en = min(b.size.toLong(), st + size).toInt()
            if (type == '0' || type == '\u0000') out[name.substringAfterLast('/')] = b.copyOfRange(st, en)
            p = st + (((size + 511) / 512) * 512).toInt() }
        return out
    }
    private fun prefs(xml: String): Map<String, String> {
        val m = HashMap<String, String>()
        Regex("""<string name="([^"]+)">([\s\S]*?)</string>""").findAll(xml).forEach { m[it.groupValues[1]] = it.groupValues[2].replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'") }
        Regex("""<(boolean|int|float|long) name="([^"]+)" value="([^"]*)"\s*/>""").findAll(xml).forEach { m[it.groupValues[2]] = it.groupValues[3] }
        return m
    }
    fun preset(c: Context, name: String, b: ByteArray, p: Params): String {
        val files = tarFiles(b).filter { it.key.startsWith("dsp_") && it.key.endsWith(".xml") }
        if (files.isEmpty()) return "✖ $name: " + L.t("в архиве нет настроек JamesDSP")
        val m = HashMap<String, String>(); files.values.forEach { m.putAll(prefs(String(it))) }
        val done = ArrayList<String>(); val skip = ArrayList<String>()
        fun on(k: String) = m[k] == "true"
        fun d(k: String) = m[k]?.toDoubleOrNull()
        // эквалайзер: 15 полос (частоты;усиления), графический (GraphicEQ), параметрический (PEQ) — складываются в одну кривую
        val curve = DoubleArray(31); var any = false
        if (on("eq_enable")) m["eq_bands"]?.split(';')?.mapNotNull { it.trim().toDoubleOrNull() }?.takeIf { it.size >= 30 }?.let { v ->
            val f = v.take(15).toDoubleArray(); val g = v.drop(15).take(15).toDoubleArray(); for (i in 0 until 31) curve[i] += Params.interpLog(f, g, ISO31[i]); any = true; done.add(L.t("эквалайзер 15 полос")) }
        if (on("geq_enable")) m["geq_nodes"]?.let { AutoEq.parse(it) }?.let { g -> for (i in 0 until 31) curve[i] += g[i]; any = true; done.add(L.t("графический EQ")) }
        if (on("peq_enable")) m["peq_bands"]?.let { s -> val fl = s.replace("PEQ:", "").split(';').mapNotNull { e -> val a = e.trim().split(Regex("\\s+")); val f = a.getOrNull(0)?.toDoubleOrNull(); val g = a.getOrNull(1)?.toDoubleOrNull(); val q = a.getOrNull(2)?.toDoubleOrNull()
                if (f == null || g == null || q == null) null else AutoEq.F(when (a.getOrNull(3)?.toIntOrNull()) { 1 -> 'L'; 2 -> 'H'; else -> 'P' }, f, g, q) }
            if (fl.isNotEmpty()) { val cv = AutoEq.curve(0.0, fl); for (i in 0 until 31) curve[i] += cv[i]; any = true; done.add(L.t("параметрический EQ")) } }
        if (any) { val fq = p.fN(); for (i in p.userN.indices) p.userN[i] = Params.interpLog(ISO31, curve, fq[i]).coerceIn(-12.0, 12.0); p.siteEqName = "" }
        if (on("bass_enable")) d("bass_max_gain")?.let { p.bbOn = true; p.bbDb = it.coerceIn(0.0, 12.0); done.add(L.t("бас-буст") + " +${it.roundToInt()} " + L.t("дБ")) }
        if (on("reverb_enable")) { val id = when (m["reverb_preset"]?.toIntOrNull() ?: 0) { 1 -> "club"; 2, 4 -> "hall"; 5 -> "bighall"; 7, 8 -> "room"; 9 -> "studio"; 11 -> "club"; 15, 16 -> "plate"; 17, 18 -> "church"; else -> "studio" }
            RevPresets.list.firstOrNull { it.id == id }?.let { p.space.applyRev(it); done.add(L.t("реверберация") + " «" + L.t(it.name) + "»") } }
        if (on("bs2b_crossfeed_enable")) { p.xfeed = ((m["bs2b_crossfeed_mode"]?.toIntOrNull() ?: 0) + 1).coerceIn(1, 3); done.add(L.t("кроссфид")) }
        if (on("stereowide_enable")) d("stereowide_mode")?.let { p.vcOn = true; p.width = (it / 50.0).coerceIn(0.0, 2.0); done.add(L.t("ширина") + " ${(p.width * 100).roundToInt()} %") }
        d("limiter_threshold")?.let { p.lim.on = true; p.lim.ceil = it.coerceIn(-12.0, -0.1); d("limiter_release")?.let { r -> p.lim.rel = r.coerceIn(5.0, 500.0) }; p.lim.preset = ""; done.add(L.t("лимитер") + " " + String.format("%.1f", p.lim.ceil)) }
        d("output_postgain")?.takeIf { abs(it) > 0.05 }?.let { p.outGainDb = it.coerceIn(-12.0, 12.0); done.add(L.t("громкость") + " " + String.format("%+.1f", it)) }
        if (on("convolver_enable")) m["convolver_file"]?.substringAfterLast('/')?.let { fn -> val r = RoomLib.rooms.firstOrNull { it.file.name.equals(fn, true) }
            if (r != null) { p.space.room = r.key; p.space.revOn = true; done.add(L.t("комната") + " «" + r.name + "»") } else skip.add(L.t("комната") + " «$fn» — " + L.t("загрузи этот файл отдельно")) }
        if (on("ddc_enable")) m["ddc_file"]?.substringAfterLast('/')?.let { fn -> if (File(ddcDir(c), fn).exists()) { p.ddc = fn; done.add("DDC «$fn»") } else skip.add("DDC «$fn» — " + L.t("загрузи этот файл отдельно")) }
        if (on("tube_enable")) skip.add(L.t("ламповое насыщение"))
        if (on("compander_enable")) skip.add(L.t("компандер"))
        if (on("liveprog_enable")) skip.add("Liveprog")
        runCatching { log(c).appendText(name.substringBeforeLast('.') + "\n") }
        return "✔ $name: " + (if (done.isEmpty()) L.t("включённых эффектов нет") else done.joinToString(", ")) + (if (skip.isNotEmpty()) "\n   " + L.t("не перенесено:") + " " + skip.joinToString(", ") else "")
    }
}
