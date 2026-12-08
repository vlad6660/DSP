package app.carsound

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Плейлист / альбом / трек Spotify по ссылке — без входа и без ключей: названия треков берутся с открытой страницы
 * встраиваемого плеера Spotify, звук каждого — тот же трек в YouTube Music (поиск по «название + исполнитель»).
 * Плейлист сохраняется в приложении (на устройстве) и играет как обычный онлайн-список.
 */
object SpotifyImport {
    class Src(val kind: String, val id: String)
    class Entry(val title: String, val artist: String, val durMs: Long)
    class List0(val name: String, val sub: String, val entries: List<Entry>)

    // исполнитель — тоже (раньше ссылка на исполнителя давала «Это не ссылка Spotify»)
    private val LINK = Regex("(?:open\\.spotify\\.com/(?:intl-[a-z]{2}/)?(?:embed/)?|spotify:)(playlist|album|track|artist)[/:]([A-Za-z0-9]{10,40})")
    /** «Любимые треки» (open.spotify.com/collection/tracks, spotify:collection) — личные: без входа их никто не прочитает. */
    private val LIKED = Regex("(?:open\\.spotify\\.com/(?:intl-[a-z]{2}/)?collection|spotify:(?:user:[^:\\s]+:)?collection)", RegexOption.IGNORE_CASE)
    /** Короткие ссылки из «Поделиться» на телефоне (spotify.link/…, spoti.fi/…) — раскрываются по сети. */
    private val SHORT = Regex("https?://(?:spotify\\.link|spoti\\.fi|spotify\\.app\\.link)/[A-Za-z0-9_\\-]+", RegexOption.IGNORE_CASE)
    fun parse(s: String): Src? = LINK.find(s)?.let { Src(it.groupValues[1], it.groupValues[2]) }
    fun isLiked(s: String) = LIKED.containsMatchIn(s)
    fun isShort(s: String) = SHORT.containsMatchIn(s)
    fun isLink(s: String) = parse(s) != null || isLiked(s) || isShort(s)
    /** Короткая ссылка → обычная: перенаправление (Location) или ссылка open.spotify.com внутри страницы. */
    fun expand(s: String): String { val u0 = SHORT.find(s)?.value ?: return s
        fakePage?.let { return it(u0) }
        var url = u0
        repeat(5) { val c = URL(url).openConnection() as HttpURLConnection
            try { c.instanceFollowRedirects = false; c.connectTimeout = 10000; c.readTimeout = 12000; c.setRequestProperty("User-Agent", Ytm.UA)
                val loc = c.getHeaderField("Location")
                if (loc != null) { if (parse(loc) != null || isLiked(loc)) return loc; url = URL(URL(url), loc).toString(); return@repeat }
                val body = runCatching { c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrDefault("")
                LINK.find(body)?.let { return it.value }; return s } finally { c.disconnect() } }
        return s }

    /** Для тестов: подмена страницы. */
    @Volatile var fakePage: ((String) -> String)? = null
    fun page(src: Src): String = get("https://open.spotify.com/embed/${src.kind}/${src.id}")
    fun ogTitle(html: String): String = Regex("<meta[^>]+property=\"og:title\"[^>]+content=\"([^\"]*)\"").find(html)?.groupValues?.get(1)?.let { unent(it) } ?: ""
    /** HTML-сущности в атрибуте (&amp; &quot; &#39; &#x27; …) — без Html.fromHtml: тот обрезает пробелы и в тестах без Android пуст. */
    fun unent(s: String): String = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|amp|quot|apos|lt|gt|nbsp);").replace(s) { m -> val g = m.groupValues[1]
        when { g.startsWith("#x") -> g.substring(2).toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: m.value
            g.startsWith("#") -> g.substring(1).toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value
            else -> when (g) { "amp" -> "&"; "quot" -> "\""; "apos" -> "'"; "lt" -> "<"; "gt" -> ">"; else -> " " } } }.trim()
    private fun get(url: String): String {
        fakePage?.let { return it(url) }
        val c = URL(url).openConnection() as HttpURLConnection
        try { c.connectTimeout = 12000; c.readTimeout = 20000; c.setRequestProperty("User-Agent", Ytm.UA); c.setRequestProperty("Accept-Language", "ru,en;q=0.8")
            if (c.responseCode !in 200..299) throw java.io.IOException("Spotify: HTTP ${c.responseCode}")
            return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) } } finally { c.disconnect() }
    }
    fun parsePage(html: String, kind: String): List0 {
        val m = Regex("<script id=\"__NEXT_DATA__\" type=\"application/json\">(.*?)</script>", RegexOption.DOT_MATCHES_ALL).find(html) ?: throw java.io.IOException("Spotify: страница не та")
        val ent = Ytm.obj(JSONObject(m.groupValues[1]), "props", "pageProps", "state", "data", "entity") ?: throw java.io.IOException("Spotify: нет списка")
        val name = ent.optString("name").ifEmpty { ent.optString("title") }
        val sub = ent.optString("subtitle")
        val tl = ent.optJSONArray("trackList")
        val es = if (tl != null) Ytm.objs(tl).map { Entry(it.optString("title"), it.optString("subtitle"), it.optLong("duration")) }
            else if (kind == "track") listOf(Entry(name, sub.ifEmpty { Ytm.objs(ent.optJSONArray("artists")).joinToString(", ") { it.optString("name") } }, ent.optLong("duration")))
            else emptyList()
        return List0(name, sub, es.filter { it.title.isNotBlank() })
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("[(\\[].*?[)\\]]"), " ").replace(Regex("(?i)feat\\.?|ft\\.|remaster(ed)?|\\d{4}"), " ")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
    private fun words(s: String) = norm(s).split(' ').filter { it.length > 1 }.toSet()
    /** Насколько найденное похоже на нужный трек: название, исполнитель, длительность, «песня» лучше клипа. */
    fun score(e: Entry, i: Ytm.Item): Double {
        val tw = words(e.title); val iw = words(i.title)
        val t = if (tw.isEmpty()) 0.0 else tw.count { it in iw }.toDouble() / tw.size
        val aw = words(e.artist); val ia = words(i.artist + " " + i.sub + " " + i.title)
        val a = if (aw.isEmpty()) 0.5 else aw.count { it in ia }.toDouble() / aw.size
        val d = if (e.durMs > 0 && i.durMs > 0) (1.0 - minOf(1.0, Math.abs(e.durMs - i.durMs) / 30000.0)) else 0.5
        // каверы, караоке, ремиксы, «живые», ускоренные — только если их и просили; «текст песни» — чуть хуже оригинала
        val et = e.title.lowercase(); val it0 = i.title.lowercase()
        val pen = BAD.sumOf { (w, p) -> if (it0.contains(w) && !et.contains(w)) p else 0.0 }
        return t * 2 + a * 1.5 + d * 0.7 + (if (i.kind == "song") 0.4 else 0.0) - pen
    }
    private val BAD = listOf("cover" to 0.8, "кавер" to 0.8, "karaoke" to 1.0, "караоке" to 1.0, "remix" to 0.6, "ремикс" to 0.6, "live" to 0.5, "концерт" to 0.5,
        "sped up" to 0.8, "speed up" to 0.8, "slowed" to 0.8, "nightcore" to 0.9, "8d" to 0.6, "instrumental" to 0.7, "минус" to 0.7, "lyrics" to 0.15, "текст" to 0.15, "letra" to 0.15)
    fun match(e: Entry): Ytm.Item? {
        val r = Ytm.search("${e.title} ${e.artist.substringBefore(',')}")
        val cands = r.shelves.flatMap { it.items }.filter { it.playable }.take(10)
        return cands.maxByOrNull { score(e, it) }
    }
    /** Исполнитель: имя — со страницы Spotify, песни — с его страницы в YouTube Music (там их больше, чем «Популярное» Spotify — 10).
     *  Не нашёлся в YouTube Music — «Популярное» Spotify, каждый трек отдельно. */
    private fun artist(src: Src, progress: (Int, Int) -> Unit): Online.Local {
        val l = runCatching { parsePage(page(src), "artist") }.getOrNull() ?: List0("", "", emptyList())
        // плеер-вставка не открылась — имя с обычной страницы исполнителя (<meta property="og:title">)
        val name = l.name.takeIf { it.isNotBlank() } ?: runCatching { ogTitle(get("https://open.spotify.com/artist/${src.id}")) }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: throw java.io.IOException("Spotify: исполнитель не открылся")
        val yt = runCatching { Ytm.search(name).shelves.flatMap { it.items }.firstOrNull { it.kind == "artist" && norm(it.title) == norm(name) } }.getOrNull()
        val items = yt?.let { a -> runCatching { songsOf(Ytm.page(a.id, "artist", a.params), name) }.getOrNull() }.orEmpty()
        // песен YouTube Music меньше, чем «Популярного» Spotify (бывает: в стране нет полки «Песни») — берём Spotify
        if (items.size >= maxOf(5, l.entries.size)) { progress(items.size, items.size)
            val loc = Online.Local("sp:${src.id}", "👤 $name", "Spotify · ${items.size}", yt?.thumb?.ifEmpty { null } ?: items.first().thumb, items.distinctBy { it.id })
            Online.saveLocal(loc); return loc }
        if (l.entries.isEmpty()) throw java.io.IOException("Исполнитель «$name» не нашёлся в YouTube Music")
        return importList(src, List0("👤 $name", l.sub, l.entries), progress)
    }
    /** Песни исполнителя в YouTube Music: полка-список «Песни» (у страницы исполнителя треков нет — только полки) → её «Показать все»
     *  (плейлист VL…) целиком, до 100. Только его песни (исполнитель в строке трека), без чужих подборок. */
    fun songsOf(p: Ytm.Page, name: String): List<Ytm.Item> {
        val sh = p.shelves.firstOrNull { it.list && it.items.any { i -> i.playable } } ?: return emptyList()
        val all = sh.more?.takeIf { it.kind == "more" && it.id.isNotEmpty() }?.let { m -> runCatching { Ytm.allTracks(Ytm.page(m.id, "", m.params), 100) }.getOrNull() }
            ?.takeIf { it.isNotEmpty() } ?: sh.items
        val nm = norm(name)
        return all.filter { it.playable && (nm.isEmpty() || norm(it.artist + " " + it.sub).contains(nm)) }.distinctBy { it.id }
    }
    /** Ссылка → плейлист в приложении. progress(сделано, всего) — из фонового потока. */
    fun import(link: String, progress: (Int, Int) -> Unit = { _, _ -> }): Online.Local {
        val full = if (isShort(link)) expand(link) else link
        if (isLiked(full)) throw java.io.IOException("«Любимые треки» Spotify — личные: без входа в Spotify их не прочитать. Выдели их в Spotify (на компьютере — Ctrl+A), «Добавить в плейлист» → новый плейлист, и дай ссылку на него")
        val src = parse(full) ?: throw java.io.IOException("Это не ссылка Spotify")
        if (src.kind == "artist") return artist(src, progress)
        val l = parsePage(page(src), src.kind)
        if (l.entries.isEmpty()) throw java.io.IOException("Spotify: список пуст")
        return importList(src, l, progress)
    }
    private fun importList(src: Src, l: List0, progress: (Int, Int) -> Unit): Online.Local {
        val es = l.entries.take(200); val out = arrayOfNulls<Ytm.Item>(es.size); val done = java.util.concurrent.atomic.AtomicInteger()
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        try { es.indices.map { k -> pool.submit { out[k] = runCatching { match(es[k]) }.getOrNull(); progress(done.incrementAndGet(), es.size) } }.forEach { runCatching { it.get() } } }
        finally { pool.shutdownNow() }
        val items = out.filterNotNull().distinctBy { it.id }
        if (items.isEmpty()) throw java.io.IOException("Ни один трек не нашёлся в YouTube Music")
        val loc = Online.Local("sp:${src.id}", l.name.ifEmpty { "Spotify" }, (l.sub.ifEmpty { "Spotify" }) + " · ${items.size}/${es.size}", items.first().thumb, items)
        Online.saveLocal(loc); return loc
    }
}
