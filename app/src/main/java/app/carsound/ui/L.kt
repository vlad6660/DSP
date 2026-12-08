package app.carsound

import android.content.Context
import org.json.JSONObject

/**
 * Языки приложения (RU / UK / EN). Приложение написано по-русски; строки переводятся при показе — по словарю
 * (assets/i18n/app_<lang>.json): точное совпадение (числа как {}), шаблоны с подстановками, затем по кускам предложений.
 * Тот же язык получает и встроенный сайт.
 */
object L {
    @Volatile var lang = "ru"; private set
    private var exact: Map<String, String> = emptyMap()
    private var pats: List<Pair<Regex, String>> = emptyList()
    private val cache = HashMap<String, String>()
    private val CYR = Regex("[А-Яа-яЁё]")
    private val NUM = Regex("\\d+(?:[.,]\\d+)?")
    val names = linkedMapOf("ru" to "Русский", "uk" to "Українська", "en" to "English")

    fun init(c: Context) {
        val l = c.getSharedPreferences("ui", 0).getString("lang", null) ?: run {
            // первый запуск — по языку системы
            when (java.util.Locale.getDefault().language) { "uk" -> "uk"; "ru", "be", "kk" -> "ru"; else -> "en" }
        }
        load(c, l)
    }
    fun set(c: Context, l: String) { c.getSharedPreferences("ui", 0).edit().putString("lang", l).apply(); load(c, l) }

    private fun load(c: Context, l: String) {
        lang = l; synchronized(cache) { cache.clear() }
        if (l == "ru") { exact = emptyMap(); pats = emptyList(); return }
        runCatching {
            val j = JSONObject(c.assets.open("i18n/app_$l.json").bufferedReader().readText())
            val e = HashMap<String, String>(); j.optJSONObject("exact")?.let { o -> o.keys().forEach { k -> e[k] = o.getString(k) } }
            // сайтовый словарь тоже годится (общие слова), но свой важнее
            runCatching { val s = JSONObject(c.assets.open("site/lang/$l.json").bufferedReader().readText()).optJSONObject("exact"); s?.keys()?.forEach { k -> if (!e.containsKey(k)) e[k] = s.getString(k) } }
            exact = e
            val p = ArrayList<Pair<Regex, String>>(); j.optJSONArray("pat")?.let { a -> for (i in 0 until a.length()) { val x = a.getJSONArray(i); runCatching { p.add(Regex(x.getString(0)) to x.getString(1)) } } }
            pats = p
        }.onFailure { exact = emptyMap(); pats = emptyList() }
    }

    /** Перевести строку (если язык русский или перевода нет — вернёт как есть). */
    fun t(s: CharSequence?): String {
        val src = s?.toString() ?: return ""
        if (lang == "ru" || exact.isEmpty() || !CYR.containsMatchIn(src)) return src
        synchronized(cache) { cache[src]?.let { return it } }
        val out = src.split('\n').joinToString("\n") { line ->
            val lead = line.takeWhile { it == ' ' }; val core = line.trim().replace(Regex("\\s+"), " ")
            if (core.isEmpty() || !CYR.containsMatchIn(core)) line else lead + (one(core) ?: sentences(core) ?: pieces(core) ?: core)
        }
        synchronized(cache) { if (cache.size > 5000) cache.clear(); cache[src] = out }
        return out
    }
    private fun fill(t: String, v: List<String>) = Regex("\\{(\\d+)\\}").replace(t) { m -> v.getOrNull(m.groupValues[1].toInt()) ?: "" }
    private val EDGE = Regex("^([^А-Яа-яЁёA-Za-z0-9{]*)(.*?)([^А-Яа-яЁёA-Za-z0-9}»\")]*)$", RegexOption.DOT_MATCHES_ALL)
    private fun one(core: String): String? {
        one0(core)?.let { return it }
        // стрелки, эмодзи, значки по краям — отдельно
        val m = EDGE.matchEntire(core) ?: return null
        val (a, mid, b) = m.destructured
        if ((a.isEmpty() && b.isEmpty()) || mid.isEmpty()) return null
        return one0(mid)?.let { a + it + b }
    }
    private fun one0(core: String): String? {
        val nums = ArrayList<String>(); val k = NUM.replace(core) { nums.add(it.value); "{}" }
        exact[k]?.let { return fill(it, nums) }
        for ((re, tpl) in pats) { val m = re.matchEntire(core) ?: continue; return fill(tpl, m.groupValues.drop(1).map { v -> if (CYR.containsMatchIn(v)) (one(v) ?: v) else v }) }
        return null
    }
    /** Текст из нескольких предложений, склеенный в коде: ищем перевод самым длинным куском подряд идущих предложений, остальное — по частям. */
    private val SENT = Regex("(?<=[.!?…])\\s+(?=\\S)")
    private fun sentences(core: String): String? {
        val ss = core.split(SENT); if (ss.size < 2) return null
        var any = false; val sb = StringBuilder(); var i = 0
        while (i < ss.size) {
            var hit: String? = null; var j = ss.size
            while (j > i) { if (!(i == 0 && j == ss.size)) { val cand = ss.subList(i, j).joinToString(" "); hit = if (CYR.containsMatchIn(cand)) one(cand) else null; if (hit != null) break }; j-- }
            if (sb.isNotEmpty()) sb.append(' ')
            if (hit != null) { sb.append(hit); any = true; i = j } else { val p = if (CYR.containsMatchIn(ss[i])) pieces(ss[i]) else null; if (p != null) any = true; sb.append(p ?: ss[i]); i++ }
        }
        return if (any) sb.toString() else null
    }
    private val SPLIT = Regex("(\\s*[.!?:;—–·•|()«»]\\s*)")
    private fun pieces(core: String): String? {
        var any = false; val sb = StringBuilder(); var last = 0
        for (m in SPLIT.findAll(core)) {
            val p = core.substring(last, m.range.first); sb.append(piece(p) { any = true }); sb.append(m.value); last = m.range.last + 1
        }
        sb.append(piece(core.substring(last)) { any = true })
        return if (any) sb.toString() else null
    }
    private inline fun piece(p: String, hit: () -> Unit): String {
        if (p.isBlank() || !CYR.containsMatchIn(p)) return p
        val lead = p.takeWhile { it == ' ' }; val tail = p.takeLastWhile { it == ' ' }
        val r = one(p.trim()) ?: return p
        hit(); return lead + r + tail
    }
}
