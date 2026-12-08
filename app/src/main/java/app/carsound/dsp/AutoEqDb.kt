package app.carsound

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * База эквалайзеров наушников. Встроенная: OPRA (github.com/opra-project/OPRA, данные CC BY-SA 4.0, выпуск 2026-07-01:
 * профили AutoEQ и oratory1990) плюс то, чего нет в OPRA, из AutoEQ (github.com/jaakkopasanen/AutoEq, MIT).
 * Обновление из интернета: свежая база OPRA целиком (database_v1.jsonl, сохраняется у себя) и список AutoEQ INDEX.md
 * (модели с 🌐 качаются по нажатию). В профилях есть только эквалайзер и предусиление — компрессоров и лимитеров там нет.
 */
object AutoEqDb {
    const val RAW = "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results/"
    const val OPRA = "https://raw.githubusercontent.com/opra-project/OPRA/main/dist/database_v1.jsonl"
    class E(val name: String, val src: String, val type: Char, val pre: Double, val f: String, val path: String = "") {
        val online get() = f.isEmpty()
        val key get() = "$name|$src"
        @Volatile private var c: DoubleArray? = null
        val filters: List<AutoEq.F> get() = AutoEq.unpack(f)
        fun curve(): DoubleArray? = if (online) null else c ?: AutoEq.curve(pre, filters).also { c = it }
    }
    @Volatile var list: List<E> = emptyList(); private set
    @Volatile var loaded = false; private set
    @Volatile var version = ""; private set
    @Volatile var onlineCount = 0; private set
    @Volatile var error = ""; private set
    private fun userFile(c: Context) = File(c.filesDir, "autoeq_user.txt")
    private fun opraFile(c: Context) = File(c.filesDir, "opra.txt")
    private fun line(l: String): E? { val a = l.split('|'); if (a.size < 5) return null
        return E(a[0], a[1], a[2].firstOrNull() ?: '?', a[3].toDoubleOrNull() ?: 0.0, a[4]) }

    @Synchronized fun load(c: Context) {
        if (loaded) return
        val out = ArrayList<E>(12000)
        runCatching { version = c.assets.open("autoeq/version.txt").bufferedReader().readText().trim() }
        runCatching { c.assets.open("autoeq/autoeq.dat").use { GZIPInputStream(it).bufferedReader().forEachLine { l -> line(l)?.let(out::add) } } }.onFailure { error = it.toString() }
        // свежая OPRA из интернета (если обновляли) — заменяет встроенные профили с тем же названием и источником
        runCatching { opraFile(c).takeIf { it.exists() }?.let { f ->
            val fresh = HashMap<String, E>(); f.forEachLine { l -> if (l.startsWith("#")) runCatching { version = l.substring(1).trim() } else line(l)?.let { fresh[it.key] = it } }
            if (fresh.size > 1000) { val idx = out.withIndex().associate { it.value.key to it.index }
                for ((k, e) in fresh) { val i = idx[k]; if (i != null) out[i] = e else out.add(e) } } } }
        val have = out.mapTo(HashSet()) { it.key }
        runCatching { userFile(c).takeIf { it.exists() }?.forEachLine { l -> line(l)?.takeIf { it.key !in have }?.let { out.add(it); have.add(it.key) } } }
        list = out.sortedBy { it.name.lowercase() }; loaded = true
    }

    /** Поиск: все слова запроса в названии (без регистра); тип: 'o' полноразмерные, 'i' внутриканальные, 'e' вкладыши, null — все. */
    fun search(q: String, type: Char? = null, max: Int = 80): List<E> {
        val words = q.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val ql = q.trim().lowercase()
        return list.asSequence().filter { e -> (type == null || e.type == type) && words.all { w -> e.name.lowercase().contains(w) } }
            .sortedWith(compareBy<E>({ if (it.name.lowercase().startsWith(ql)) 0 else 1 }, { it.online }, { it.name.lowercase() }, { it.src }))
            .take(max).toList()
    }

    private fun get(url: String, limit: Int = 4_000_000): String {
        val cn = URL(url).openConnection() as HttpURLConnection
        cn.connectTimeout = 10000; cn.readTimeout = 20000; cn.setRequestProperty("User-Agent", "DSP-app")
        try { if (cn.responseCode != 200) error("HTTP ${cn.responseCode}"); return cn.inputStream.use { s ->   // readNBytes есть только с Android 13 — читаем сами
            val o = java.io.ByteArrayOutputStream(); val b = ByteArray(16384); var t = 0
            while (t < limit) { val r = s.read(b, 0, minOf(b.size, limit - t)); if (r < 0) break; o.write(b, 0, r); t += r }
            String(o.toByteArray(), Charsets.UTF_8) } } finally { cn.disconnect() }
    }

    private fun num(x: Double): String { val r = Math.round(x * 100) / 100.0; return if (r == Math.floor(r)) r.toLong().toString() else r.toString() }
    /** Строка нашего формата из записи OPRA «eq» (null — фильтры, которых у нас нет). */
    fun opraLine(eq: org.json.JSONObject, vend: Map<String, String>, prod: Map<String, org.json.JSONObject>): String? {
        val p = prod[eq.optString("product_id")] ?: return null
        val prm = eq.optJSONObject("parameters") ?: return null; val bands = prm.optJSONArray("bands") ?: return null
        if (bands.length() == 0) return null
        val sb = StringBuilder()
        for (i in 0 until bands.length()) { val b = bands.getJSONObject(i)
            val t = when (b.optString("type")) { "peak_dip" -> 'P'; "low_shelf" -> 'L'; "high_shelf" -> 'H'; else -> return null }
            if (i > 0) sb.append(';'); sb.append(t).append(num(b.optDouble("frequency"))).append(':').append(num(b.optDouble("gain_db"))).append(':').append(num(b.optDouble("q", 0.707))) }
        val name = ((vend[p.optString("vendor_id")] ?: "") + " " + p.optString("name")).trim().replace('|', '/')
        val a = eq.optString("author"); val det = eq.optString("details").trim()
        var src = when { det.startsWith("Measured by ") -> det.substring(12); a == "oratory1990" -> "oratory1990 · " + det.ifEmpty { "preset" }; det.isNotEmpty() -> a.substringBefore('/') + " · " + det; else -> a }
        if (a.startsWith("Rtings") && !src.startsWith("Rtings")) src = "Rtings · $src"
        src = src.replace('|', '/').replace('_', ' ')
        val type = when (p.optString("subtype")) { "in_ear" -> 'i'; "over_the_ear", "on_ear" -> 'o'; "earbuds" -> 'e'; else -> '?' }
        return "$name|$src|$type|${num(prm.optDouble("gain_db", 0.0))}|$sb"
    }

    /** Свежая база OPRA целиком (≈13 МБ, читается построчно), сохраняется у себя. Возвращает число профилей или null. */
    private fun fetchOpra(c: Context): Int? = runCatching {
        val cn = URL(OPRA).openConnection() as HttpURLConnection
        cn.connectTimeout = 10000; cn.readTimeout = 30000; cn.setRequestProperty("User-Agent", "DSP-app")
        val vend = HashMap<String, String>(); val prod = HashMap<String, org.json.JSONObject>(); val eqs = ArrayList<org.json.JSONObject>(14000)
        try { if (cn.responseCode != 200) error("HTTP ${cn.responseCode}")
            cn.inputStream.bufferedReader().useLines { seq -> seq.forEach { l -> if (l.isBlank()) return@forEach
                val o = org.json.JSONObject(l); val d = o.optJSONObject("data") ?: return@forEach
                when (o.optString("type")) { "vendor" -> vend[o.optString("id")] = d.optString("name"); "product" -> prod[o.optString("id")] = d
                    "eq" -> eqs.add(d) } } }
        } finally { cn.disconnect() }
        val lines = eqs.mapNotNull { opraLine(it, vend, prod) }
        if (lines.size < 1000) error("мало профилей: ${lines.size}")
        val tmp = File(c.filesDir, "opra.tmp")
        tmp.bufferedWriter().use { w -> w.write("#OPRA " + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) + " · AutoEQ\n"); lines.forEach { w.write(it); w.write("\n") } }
        tmp.renameTo(opraFile(c)); lines.size }.getOrNull()

    /** Свежий список AutoEQ: модели, которых нет во встроенной базе, появляются в поиске с пометкой 🌐 (качаются по нажатию). */
    fun fetchIndex(c: Context, done: (Int?) -> Unit) = Thread {
        val opra = fetchOpra(c)
        if (opra != null) synchronized(this) { loaded = false; load(c) }
        val r = runCatching {
            load(c)
            val txt = get(RAW + "INDEX.md")
            val have = list.mapTo(HashSet()) { it.key }; val add = ArrayList<E>()
            for (m in Regex("""^- \[(.+?)]\(\./(.+?)\)""", RegexOption.MULTILINE).findAll(txt)) {
                val name = m.groupValues[1].replace("\\[", "[").replace("\\]", "]"); val path = m.groupValues[2]
                val seg = java.net.URLDecoder.decode(path.replace("+", "%2B"), "UTF-8").split('/')
                val src = if (seg.size > 3) seg[0] + " · " + seg[1] else seg[0]
                val type = when { seg.any { it.contains("in-ear") } -> 'i'; seg.any { it.contains("earbud") } -> 'e'; seg.any { it.contains("over-ear") } -> 'o'; else -> '?' }
                if ("$name|$src" !in have) { add.add(E(name, src, type, 0.0, "", path)); have.add("$name|$src") } }
            synchronized(this) { list = (list.filter { !it.online } + add).sortedBy { it.name.lowercase() }; onlineCount = add.size }
            add.size }.getOrNull()
        lastOpra = opra
        done(if (r == null && opra == null) null else r ?: 0)
    }.start()
    @Volatile var lastOpra: Int? = null; private set

    /** Скачать профиль модели из списка «🌐» и запомнить его у себя (дальше — без интернета). */
    fun download(c: Context, e: E, done: (E?) -> Unit) = Thread {
        val r = runCatching {
            val file = java.net.URLEncoder.encode(e.name + " ParametricEQ.txt", "UTF-8").replace("+", "%20")
            val (pre, fl) = AutoEq.parametric(get(RAW + e.path + "/" + file, 200_000)) ?: error("нет фильтров")
            val ne = E(e.name, e.src, e.type, pre, AutoEq.pack(fl))
            userFile(c).appendText("${ne.name}|${ne.src}|${ne.type}|${ne.pre}|${ne.f}\n")
            synchronized(this) { list = list.map { if (it.key == e.key) ne else it } }
            ne }.getOrNull()
        done(r)
    }.start()

    fun typeName(t: Char) = when (t) { 'o' -> "полноразмерные"; 'i' -> "внутриканальные"; 'e' -> "вкладыши"; else -> "" }
}
