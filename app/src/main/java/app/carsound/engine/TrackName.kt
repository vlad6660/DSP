package app.carsound

/**
 * Правильное название трека для плеера: крупно — название, ниже — исполнитель.
 * Главное — теги самого файла: в них правильное название уже есть, их не переводим (только чиним «кракозябры» cp1251/UTF-8
 * и дополняем обрезанный тег ID3v1 из имени файла). Тегов нет — название и исполнитель из имени файла (без мусора сайтов
 * и номера дорожки). Имя или тег транслитом (korol_i_shut-kukla_kolduna) — обратно в кириллицу по словарю
 * частых слов (русский, украинский); английское (linkin_park-numb) не трогается.
 */
object TrackName {
    class Res(val title: String, val artist: String, val album: String)

    /** Откуда взять словари: "ru" | "uk" | "en" → поток .txt.gz (assets/names). Нет — транслит не переводится. */
    @Volatile var source: ((String) -> java.io.InputStream?)? = null

    // ---------------- словарь ----------------
    /** Слова языка по частоте — одной строкой (без отдельного объекта на слово) и таблица «ключ → номер слова»
     *  (открытая адресация, 32-битный хеш, совпадение проверяется по самому слову). ~14 МБ на три языка вместо 43 и только на время
     *  разбора названий (release() после поиска музыки). */
    private class Lex(private val all: String, private val st: IntArray, private val en: IntArray, private val keyOf: (String) -> Collection<String>) {
        val size get() = st.size
        fun word(i: Int): String = all.substring(st[i], en[i])
        private val cap = maxOf(17, st.size * 2 + 1); private val hk = IntArray(cap); private val ix = IntArray(cap) { -1 }
        private fun h(k: String): Int { var x = k.hashCode() * -0x61c88647; x = x xor (x ushr 15); return x }
        init { for (i in st.indices) for (k in keyOf(word(i))) put(k, i) }
        private fun put(k: String, i: Int) { val hv = h(k); var p = Math.floorMod(hv, cap)
            while (ix[p] >= 0) { if (hk[p] == hv && k in keyOf(word(ix[p]))) return; p = if (p + 1 == cap) 0 else p + 1 }
            hk[p] = hv; ix[p] = i }
        /** Номер слова (0 — самое частое) или −1. */
        fun find(k: String): Int { if (k.isEmpty()) return -1; val hv = h(k); var p = Math.floorMod(hv, cap)
            while (ix[p] >= 0) { if (hk[p] == hv && k in keyOf(word(ix[p]))) return ix[p]; p = if (p + 1 == cap) 0 else p + 1 }; return -1 }
        companion object {
            fun read(src: java.io.InputStream?, keyOf: (String) -> Collection<String>): Lex? {
                val txt = runCatching { src?.use { java.util.zip.GZIPInputStream(it, 65536).bufferedReader(Charsets.UTF_8).readText() } }.getOrNull() ?: return null
                val s0 = ArrayList<Int>(200000); val e0 = ArrayList<Int>(200000); var b = 0
                for (i in 0..txt.length) if (i == txt.length || txt[i] == '\n') { if (i > b) { s0.add(b); e0.add(i) }; b = i + 1 }
                return if (s0.isEmpty()) null else Lex(txt, s0.toIntArray(), e0.toIntArray(), keyOf)
            }
        }
    }
    private class Dict(val ru: Lex?, val uk: Lex?, val en: Lex?) { val enN = maxOf(1, en?.size ?: 0).toDouble(); val ruN = maxOf(1, ru?.size ?: 0).toDouble(); val ukN = maxOf(1, uk?.size ?: 0).toDouble() }
    @Volatile private var dict: Dict? = null
    @Volatile private var dictFailed = false
    private val lock = Any()
    private fun dict(): Dict? {
        dict?.let { return it }; if (dictFailed) return null
        synchronized(lock) {
            dict?.let { return it }
            val src = source ?: return null
            val r = Lex.read(runCatching { src("ru") }.getOrNull()) { keys(it, false) }
            val u = Lex.read(runCatching { src("uk") }.getOrNull()) { keys(it, true) }
            val e = Lex.read(runCatching { src("en") }.getOrNull()) { listOf(it) }
            if (r == null && u == null) { dictFailed = true; return null }
            val d = Dict(r, u, e); dict = d; return d
        }
    }
    /** Отпустить словари (≈14 МБ): после поиска музыки они не нужны; понадобятся — загрузятся снова. */
    fun release() { synchronized(lock) { dict = null } }
    /** Слово уже загружено словарём? (для проверок) */
    fun dictReady() = dict != null

    private val RU = mapOf('а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ё' to "e", 'ж' to "zh", 'з' to "z", 'и' to "i", 'й' to "y",
        'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'у' to "u", 'ф' to "f", 'х' to "kh", 'ц' to "ts",
        'ч' to "ch", 'ш' to "sh", 'щ' to "shch", 'ъ' to "", 'ы' to "y", 'ь' to "", 'э' to "e", 'ю' to "yu", 'я' to "ya")
    private val UK = RU + mapOf('г' to "h", 'ґ' to "g", 'є' to "ye", 'и' to "y", 'і' to "i", 'ї' to "yi", '\'' to "", 'ʼ' to "", '’' to "")
    private fun lat(w: String, uk: Boolean, yo: Boolean = false): String { val m = if (uk) UK else RU; val sb = StringBuilder()
        for (ch in w) sb.append(if (yo && ch == 'ё') "yo" else m[ch] ?: ""); return sb.toString() }
    /** Ключи слова словаря: его транслит в «скелете» (ё — и как «е», и как «йо»; украинское г — и как h, и как g). */
    private fun keys(w: String, uk: Boolean): Collection<String> {
        val out = LinkedHashSet<String>(4); out.add(norm(lat(w, uk)))
        if ('ё' in w) out.add(norm(lat(w, uk, true)))
        if (uk && 'г' in w) out.add(norm(lat(w.replace('г', 'ґ'), true)))
        return out
    }
    /** «Скелет» латиницы: все обычные способы транслита одного слова сходятся в одну строку (kh/h/x, ts/c, y/j/i, ii, двойные буквы). */
    fun norm(s: String): String {
        var t = s.lowercase().filter { it in 'a'..'z' }
        t = t.replace("shch", "S").replace("sch", "S").replace("shh", "S").replace("sh", "S").replace("zh", "Z").replace("ch", "C").replace("kh", "H").replace("h", "H")
            .replace("ts", "c").replace("tz", "c").replace("x", "ks").replace("w", "v").replace("q", "k").replace('j', 'i').replace('y', 'i')
        val sb = StringBuilder(); for (c in t) if (sb.isEmpty() || sb[sb.length - 1] != c) sb.append(c)
        var r = sb.toString(); if (r.startsWith("ie")) r = r.substring(1)
        return r
    }

    // ---------------- кодировка, мусор ----------------
    private fun cyr(c: Char) = c in 'Ѐ'..'ӿ'
    fun hasCyr(s: String) = s.any { cyr(it) }
    private fun hasLat(s: String) = s.any { it in 'a'..'z' || it in 'A'..'Z' }
    private fun strictDecode(b: ByteArray, cs: String): String? = runCatching {
        java.nio.charset.Charset.forName(cs).newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(b)).toString() }.getOrNull()
    /** «Кракозябры» в тегах: cp1251, прочитанный как Latin-1 (Êîðîëü è Øóò), и UTF-8, прочитанный как cp1251 (РљРѕСЂРѕР»СЊ) или Latin-1 (ÐšÐ¾). */
    fun fixEnc(s0: String?): String {
        val s = s0 ?: return ""
        if (s.isEmpty()) return s
        // UTF-8, прочитанный как cp1251: «Р»/«С» + знак из верхней половины cp1251
        if (Regex("[РС][Ђ-Џђ-џ -¿‐-›№ҐґЁё]").findAll(s).count() >= 2) {
            val b = runCatching { s.toByteArray(charset("windows-1251")) }.getOrNull()
            if (b != null) strictDecode(b, "UTF-8")?.let { r -> if (r.count { cyr(it) } >= 2) return r }
        }
        if (s.all { it.code < 256 }) {
            val b = s.toByteArray(Charsets.ISO_8859_1)
            // UTF-8, прочитанный как Latin-1
            if (Regex("[ÐÑ][\u0080-¿]").containsMatchIn(s)) strictDecode(b, "UTF-8")?.let { r -> if (r.count { cyr(it) } >= 2) return r }
            // cp1251, прочитанный как Latin-1
            val hi = s.count { it in 'À'..'ÿ' }; val letters = s.count { it.isLetter() }
            if (hi >= 2 && hi * 2 >= letters) { val r = String(b, charset("windows-1251")); if (r.count { cyr(it) } >= hi) return r }
        }
        return s
    }
    private val SITE = "(?:net|com|ru|ua|org|info|me|fm|cc|biz|su|tv|pro|club|xyz|io|top|online|site|by|kz|cx|to|in|live|music)"
    private val junkBr = Regex("\\s*[\\[(【{][^\\])】}]*(?:\\.$SITE\\b|mp3|kbps|кбит|zaycev|zaitsev|muzofon|mp3party|skachat|скачать|download|бесплатно|free\\b|vk\\.com|官方)[^\\])】}]*[\\])】}]", RegexOption.IGNORE_CASE)
    private val junkUrl = Regex("(?:https?://)?(?:www\\.)?[a-z0-9][a-z0-9-]*\\.$SITE(?:/\\S*)?\\b", RegexOption.IGNORE_CASE)
    private val generic = Regex("^(?:track|трек|дорожка|доріжка|audio|аудио|аудіо|unknown|неизвестен|невідомий|невідомо|без названия|без назви|untitled|new recording|запись|запис|<unknown>|unknown artist|various artists|сборник|збірка)\\s*#?\\s*\\d*$", RegexOption.IGNORE_CASE)
    fun clean(s0: String?): String {
        var s = s0 ?: return ""
        s = s.replace('_', ' ').replace("%20", " ").replace(' ', ' ')
        s = junkBr.replace(s, " "); s = junkUrl.replace(s, " ")
        s = s.replace(Regex("\\s+"), " ").trim().trim('-', '–', '—', '.', ',', '·', '|', ' ', '~', '+')
        return s
    }
    private fun ok(s: String) = s.isNotBlank() && !generic.matches(s.trim()) && s.any { it.isLetterOrDigit() }

    /** Номер дорожки впереди: «01. », «01 - », «1) », «07_», «03 » (голое число — только с ведущим нулём, чтобы «99 Luftballons»
     *  и «7 Rings» остались как есть) — если дальше есть буквы. Бывает и в имени файла, и прямо в теге названия («01 Бензин»). */
    private val num = Regex("^(?:\\d{1,3}\\s*[.)\\-–—]\\s*|0\\d\\s+)(?=.*\\p{L})")
    fun noNum(s: String) = s.replace(num, "").trim()
    /** Имя файла без расширения. */
    fun base(name: String?): String {
        val n = name?.substringAfterLast('/')?.trim() ?: return ""
        val dot = n.lastIndexOf('.')
        return (if (dot > 0 && n.length - dot <= 6) n.substring(0, dot) else n).trim()
    }
    /** Имя файла → (исполнитель, название). «Исполнитель - Название», «исполнитель-название», номер дорожки впереди — убирается. */
    fun parseFile(name: String?): Pair<String, String> {
        val raw = base(name); val us = raw.contains('_')
        var s = clean(raw)
        // номер дорожки: «01. », «01 - », «1) », «07_», «03 » (только с ведущим нулём) — если дальше есть буквы
        s = noNum(s)
        val seps = listOf(" - ", " – ", " — ", " -- ", " _ ")
        for (sp in seps) { val i = s.indexOf(sp); if (i > 0) return fin(s.substring(0, i), s.substring(i + sp.length)) }
        // без пробелов вокруг: korol_i_shut-kukla_kolduna (подчёркивания — пробелы) или «Исполнитель-Название» с одним дефисом
        // дефис между цифрой и буквой — часть имени («bi-2-polkovniku» → «Bi-2» / «Polkovniku…»), не разделитель
        val h = s.indices.firstOrNull { i -> s[i] == '-' && i > 0 && i < s.length - 1 && !s[i + 1].isDigit() } ?: -1; val many = s.count { it == '-' }
        if (h > 0 && h < s.length - 1 && (us || many == 1) && s.substring(0, h).any { it.isLetter() } && s.substring(h + 1).any { it.isLetter() }) return fin(s.substring(0, h), s.substring(h + 1))
        return "" to s
    }
    private fun fin(a: String, t: String): Pair<String, String> {
        var tt = t.trim().trim('-', '–', '—', ' ')
        // «Исполнитель - 03 - Название»
        tt = tt.replace(Regex("^\\d{1,3}\\s*[.\\-–—]\\s*(?=.*\\p{L})"), "").trim()
        val aa = a.trim().trim('-', '–', '—', ' ')
        return if (tt.isEmpty()) "" to aa else aa to tt
    }

    // ---------------- транслит → кириллица ----------------
    private val words = Regex("[\\p{L}'’]+|[^\\p{L}'’]+")
    /** ru/uk/en — доводы за язык (слово, которое есть только в одном языке, — 1, частое — 1, редкое — 0,5; слово, которое есть
     *  и по-русски, и по-английски, — 0,5 тому языку, где оно относительно чаще: pit — «пить», shut — английское);
     *  strong — доводы только от однозначных слов; common — есть слово из 50 тыс. самых частых; long — довод от слова от 5 букв. */
    private class Ev(val ru: Double, val uk: Double, val en: Double, val strong: Double, val hit: Int, val n: Int, val long: Boolean, val common: Boolean)
    private val vowels = Regex("[aeiouy]")
    /** Окончания и сочетания, которых нет в английском: -ый/-ий, -ая, -ое, -ого, -ых, -ться, щ, ж */
    private val ruStrong = Regex("(?:yy|iy|yj|ij|aya|yaya|oye|yye|iye|ogo|ykh|ikh|ymi|tsya)$|shch|zh")
    private val ruWeak = Regex("kh|ya|yu|yo|ts")
    private fun wt(i: Int) = if (i < 0) 0.0 else if (i < 50000) 1.0 else 0.5
    private fun evidence(d: Dict, s: String): Ev {
        var ru = 0.0; var uk = 0.0; var en = 0.0; var strong = 0.0; var hit = 0; var n = 0; var long = false; var common = false
        // слова короче 3 букв (i, v, ya, bi) — не довод: «Bi-2» не «Бы-2»; переводятся только вместе с длинными
        for (m in words.findAll(s)) { val w = m.value; if (!w[0].isLetter() || w.any { cyr(it) }) continue
            val lw = w.lowercase().filter { it in 'a'..'z' }; if (lw.length < 3 || !vowels.containsMatchIn(lw)) continue
            val k = norm(lw); val ri = d.ru?.find(k) ?: -1; val ui = d.uk?.find(k) ?: -1; val er = d.en?.find(lw) ?: -1
            val mo = if (ruStrong.containsMatchIn(lw)) 1.0 else if (ruWeak.containsMatchIn(lw)) 0.5 else 0.0
            n++; if (ri >= 0 || ui >= 0 || mo > 0 && er < 0) hit++
            if (ri in 0 until 50000 || ui in 0 until 50000) common = true
            if (er >= 0) {
                if (ri < 0 && ui < 0) { en += 1.0; continue }
                // есть в обоих: относительная частота (место в списке / длина списка)
                val rel = minOf(if (ri >= 0) ri / d.ruN else 9.0, if (ui >= 0) ui / d.ukN else 9.0)
                if (rel <= er.toDouble() / d.enN) { if (ri >= 0) ru += 0.5; if (ui >= 0) uk += 0.5; if (lw.length >= 5) long = true } else en += 0.5
                continue }
            val r1 = wt(ri) + if (ri >= 0 || ui < 0) mo else 0.0; val u1 = wt(ui) + if (ui >= 0 || ri < 0) mo else 0.0
            ru += r1; uk += u1; strong += maxOf(r1, u1); if ((r1 > 0 || u1 > 0) && lw.length >= 5) long = true }
        return Ev(ru, uk, en, strong, hit, n, long, common)
    }
    /** 0 — не транслит (английский, имена, бренды); 1 — русский транслит; 2 — украинский.
     *  otherEn — другая часть (исполнитель/название) явно английская: тогда нужны однозначные русские слова («Massive Attack — Angel» не переводим). */
    private fun lang(e: Ev, otherEn: Boolean): Int {
        val best = maxOf(e.ru, e.uk)
        if (otherEn && e.strong < 1.0) return 0
        // редкое слово одно — довод, только если оно длинное: «Lesnik» — да, «Kish» — нет
        if (best < 0.5 || best < 1.0 && !e.long || best <= e.en || e.hit * 10 < e.n * 6) return 0
        return if (e.uk > e.ru) 2 else 1
    }
    private fun english(e: Ev) = e.en >= 1.0 && e.ru == 0.0 && e.uk == 0.0
    private val SMALL = setOf("и", "в", "во", "с", "со", "на", "у", "о", "об", "а", "к", "ко", "из", "за", "по", "до", "от", "не", "ни", "да", "но", "же", "ли", "бы", "для", "при", "про", "без", "под", "над",
        "і", "й", "та", "з", "із", "зі", "що", "чи")
    private val EN_SMALL = setOf("a", "an", "the", "and", "or", "of", "to", "in", "on", "at", "by", "for", "with", "from", "as", "vs", "feat", "ft", "x")
    /** Слово транслитом → кириллица: словарь (самое частое слово с таким «скелетом»), иначе — по буквам. */
    private fun word(d: Dict, w: String, l: Int): String {
        val lw = w.lowercase().filter { it in 'a'..'z' }; val k = norm(lw)
        if (lw.length > 1 && !vowels.containsMatchIn(lw)) return w   // DDT, BMW, MC — сокращение, не транслит
        val ri = d.ru?.find(k) ?: -1; val ui = d.uk?.find(k) ?: -1
        val c = (if (l == 2) (if (ui >= 0) d.uk?.word(ui) else if (ri >= 0) d.ru?.word(ri) else null) else (if (ri >= 0) d.ru?.word(ri) else if (ui >= 0) d.uk?.word(ui) else null)) ?: letters(lw, l == 2)
        return when { w.length > 1 && w.all { !it.isLetter() || it.isUpperCase() } -> c.uppercase(); w[0].isUpperCase() -> c.replaceFirstChar { it.uppercase() }; else -> c }
    }
    private val R_MULTI = listOf("shch" to "щ", "sch" to "щ", "zh" to "ж", "kh" to "х", "ts" to "ц", "ch" to "ч", "sh" to "ш", "yo" to "ё", "jo" to "ё", "yu" to "ю", "ju" to "ю", "ya" to "я", "ja" to "я")
    private val U_MULTI = listOf("shch" to "щ", "zh" to "ж", "kh" to "х", "ts" to "ц", "ch" to "ч", "sh" to "ш", "yi" to "ї", "ye" to "є", "yu" to "ю", "ju" to "ю", "ya" to "я", "ja" to "я")
    private val R_ONE = mapOf('a' to "а", 'b' to "б", 'v' to "в", 'g' to "г", 'd' to "д", 'e' to "е", 'z' to "з", 'i' to "и", 'k' to "к", 'l' to "л", 'm' to "м", 'n' to "н", 'o' to "о",
        'p' to "п", 'r' to "р", 's' to "с", 't' to "т", 'u' to "у", 'f' to "ф", 'h' to "х", 'c' to "ц", 'x' to "кс", 'w' to "в", 'q' to "к", 'j' to "й")
    private val U_ONE = R_ONE + mapOf('h' to "г", 'i' to "і", 'y' to "и", 'g' to "г")
    private fun vowel(c: Char) = c in "aeiouy"
    private fun letters(w: String, uk: Boolean): String {
        val sb = StringBuilder(); var i = 0; val multi = if (uk) U_MULTI else R_MULTI; val one = if (uk) U_ONE else R_ONE
        while (i < w.length) {
            val end = w.length - i
            if (!uk && end == 2 && (w.startsWith("iy", i) || w.startsWith("ij", i))) { sb.append("ий"); break }
            if (!uk && end == 2 && (w.startsWith("yy", i) || w.startsWith("yj", i))) { sb.append("ый"); break }
            val m = multi.firstOrNull { w.startsWith(it.first, i) }
            if (m != null) { sb.append(m.second); i += m.first.length; continue }
            val c = w[i]
            if (c == 'y' && !uk) { sb.append(if (i > 0 && !vowel(w[i - 1])) "ы" else "й"); i++; continue }
            if (c == 'y' && uk && (i == 0 || vowel(w[i - 1])) && (i + 1 >= w.length || !vowel(w[i + 1]))) { sb.append("й"); i++; continue }
            sb.append(one[c] ?: ""); i++
        }
        return sb.toString()
    }
    private fun convert(d: Dict, s: String, l: Int): String {
        val sb = StringBuilder()
        for (m in words.findAll(s)) { val w = m.value; sb.append(if (w[0].isLetter() && !w.any { cyr(it) } && w.any { it in 'a'..'z' || it in 'A'..'Z' }) word(d, w, l) else w) }
        return sb.toString()
    }
    /** Вся часть одним регистром (имя файла почти всегда в нижнем) — привести: название как предложение, исполнитель — каждое слово с заглавной. */
    private fun caseFix(s: String, artist: Boolean, force: Boolean = false): String {
        val up = s.count { it.isUpperCase() }; val lo = s.count { it.isLowerCase() }
        // регистр задан автором (смешанный или ВСЁ ЗАГЛАВНЫМИ) — не трогаем; переведённое из транслита «Каждое Слово С Заглавной» — по-русски
        val allCaps = words.findAll(s).filter { it.value[0].isLetter() }.all { it.value[0].isUpperCase() }
        if (up > 0 && !(force && allCaps && lo > 0)) return s
        val cyr = hasCyr(s); var first = true; val sb = StringBuilder()
        val ws = words.findAll(s).map { it.value }.filter { it[0].isLetter() }.toList()
        if (artist && !cyr && ws.size >= 2 && ws.all { it.length <= 2 } && s.none { it.isDigit() }) return s.uppercase()   // ac dc → AC DC
        for (m in words.findAll(s.lowercase())) { val w = m.value
            if (!w[0].isLetter()) { sb.append(w); continue }
            if (!cyr && w.length in 2..4 && !vowels.containsMatchIn(w)) { sb.append(w.uppercase()); first = false; continue }   // ddt → DDT
            val small = if (cyr) w in SMALL else w in EN_SMALL
            val cap = first || (artist && !small) || (!cyr && !artist && !small)
            sb.append(if (cap) w.replaceFirstChar { it.uppercase() } else w); first = false }
        return sb.toString()
    }

    /**
     * fileName — имя файла (с расширением или без), tag* — теги (MediaStore/MediaMetadataRetriever), null — нет.
     * MediaStore без тега подставляет в название имя файла — такое название тегом не считается.
     */
    fun resolve(fileName: String?, tagTitle: String?, tagArtist: String?, tagAlbum: String? = null): Res {
        val fb = clean(base(fileName))
        val tt = clean(fixEnc(tagTitle)).takeIf { ok(it) && !it.equals(fb, true) && !it.equals(base(fileName), true) }?.let { noNum(it) }?.takeIf { ok(it) }
        val ta = clean(fixEnc(tagArtist)).takeIf { ok(it) }
        val al = clean(fixEnc(tagAlbum)).takeIf { ok(it) && !it.equals(fb, true) } ?: ""
        val (fa0, ft0) = parseFile(fileName); val fa = fa0.takeIf { ok(it) }; val ft = ft0.ifBlank { fb }
        var title: String; var artist: String; var fromTag: Boolean
        if (tt != null) {
            title = tt; fromTag = true
            // ID3v1 хранит 30 знаков: тег обрезан, а в имени файла название целиком
            if (tt.length in 28..31 && ft.length > tt.length && ft.startsWith(tt.trim(), true)) { title = ft; fromTag = false }
            // теги латиницей, а имя файла по-русски/по-украински — название на языке оригинала (кириллицей)
            else if (!hasCyr(tt) && hasCyr(ft) && !hasCyr(ta ?: "")) { title = ft; fromTag = false }
            artist = ta ?: fa ?: ""
            if (ta != null && !hasCyr(ta) && fa != null && hasCyr(fa)) artist = fa
        } else { title = ft; artist = ta ?: fa ?: ""; fromTag = false }
        if (title.isBlank()) title = base(fileName).ifBlank { "Трек" }
        // транслит → кириллица (и для тегов транслитом — Kukla kolduna; английские и кириллические — как есть)
        var lt = 0; var la = 0
        if (hasLat(title) && !hasCyr(title) || hasLat(artist) && !hasCyr(artist)) dict()?.let { d ->
            val et = evidence(d, title); val ea = evidence(d, artist)
            lt = if (!hasCyr(title)) lang(et, english(ea)) else 0; la = if (!hasCyr(artist)) lang(ea, english(et)) else 0
            // одна часть — транслит, другая без английских доводов и из частых слов, которые есть и по-русски
            // («Kino — Gruppa krovi», «Aria — Bespechnyy angel»): переводим обе. «Kish — Lesnik» — Kish редкое, остаётся
            fun follows(e: Ev) = e.n > 0 && e.en == 0.0 && e.common && e.hit * 10 >= e.n * 6
            if (lt == 0 && la != 0 && follows(et) && !hasCyr(title)) lt = la
            if (la == 0 && lt != 0 && follows(ea) && !hasCyr(artist)) la = lt
            // «Океан Ельзи — Обійми»: исполнитель одинаково похож на русский и украинский — язык как у другой части
            if (la != 0 && lt != 0 && la != lt) {
                if (la == 1 && ea.uk >= ea.ru) la = 2 else if (la == 2 && ea.ru >= ea.uk) la = 1
                else if (lt == 1 && et.uk >= et.ru) lt = 2 else if (lt == 2 && et.ru >= et.uk) lt = 1 }
            if (lt != 0) title = convert(d, title, lt)
            if (la != 0) artist = convert(d, artist, la)
        }
        // регистр: только у названия не из тега (тег автор написал сам) или переведённого
        if (!fromTag || lt != 0) title = caseFix(title, false, lt != 0)
        if (artist.isNotEmpty() && (ta == null || la != 0 || artist != ta)) artist = caseFix(artist, true, la != 0)
        return Res(title, artist, al)
    }
}
