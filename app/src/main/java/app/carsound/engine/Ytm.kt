package app.carsound

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * YouTube Music — встроенный, без плагинов: главная, поиск, подсказки, альбомы, плейлисты, исполнители, радио, медиатека аккаунта.
 * Тот же API, что у music.youtube.com в браузере (WEB_REMIX). Без Android-классов — проверяется на компьютере живыми ответами.
 * Звук — YtStream (свой клиент плеера, без видео). Вход — YtAuth (куки только на устройстве).
 */
object Ytm {
    // ---------------- модели ----------------
    /** kind: song / video / episode — играет сразу (id = videoId); album / playlist / artist / podcast — страница (id = browseId);
     *  radio — микс/радио (id = playlistId). */
    class Item(val kind: String, val id: String, val title: String, val sub: String = "", val thumb: String = "",
               val playlistId: String = "", val params: String = "", val durMs: Long = 0,
               val artist: String = "", val artistId: String = "", val album: String = "", val albumId: String = "") {
        val playable get() = kind == "song" || kind == "video" || kind == "episode"
        val round get() = kind == "artist"
        fun json(): JSONObject = JSONObject().put("k", kind).put("i", id).put("t", title).put("s", sub).put("th", thumb).put("p", playlistId)
            .put("pa", params).put("d", durMs).put("a", artist).put("ai", artistId).put("al", album).put("ali", albumId)
        companion object { fun of(o: JSONObject) = Item(o.optString("k"), o.optString("i"), o.optString("t"), o.optString("s"), o.optString("th"), o.optString("p"),
            o.optString("pa"), o.optLong("d"), o.optString("a"), o.optString("ai"), o.optString("al"), o.optString("ali")) }
    }
    /** list — строки (песни), иначе — карточки с обложками в ряд. */
    class Shelf(val title: String, val items: List<Item>, val list: Boolean, val more: Item? = null)
    /** Страница альбома / плейлиста / исполнителя. playId / radioId / shuffleId — что играть кнопками ▶ 📻 🔀. */
    class Page(val kind: String, val title: String, val sub: String, val thumb: String, val tracks: List<Item>, val shelves: List<Shelf>,
               val playId: String, val radioId: String, val shuffleId: String, val cont: String?, val desc: String = "", val second: String = "")
    class Search(val shelves: List<Shelf>, val filters: List<Pair<String, String>>, val cont: String?)
    class Feed(val shelves: List<Shelf>, val chips: List<Pair<String, String>>, val cont: String?)
    class Queue(val items: List<Item>, val cont: String?)

    // ---------------- запросы ----------------
    @Volatile var ver = "1.20261124.13.00"
    @Volatile var hl = "ru"
    @Volatile var gl = "UA"
    @Volatile var visitor = ""
    const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    const val ORIGIN = "https://music.youtube.com"
    /** Для тестов: подмена сети (ep, тело) → ответ. */
    @Volatile var fake: ((String, JSONObject) -> JSONObject)? = null

    fun ctx(): JSONObject = JSONObject().put("client", JSONObject().put("clientName", "WEB_REMIX").put("clientVersion", ver).put("hl", hl).put("gl", gl)
        .apply { if (visitor.isNotEmpty()) put("visitorData", visitor) }).put("user", JSONObject())

    fun post(ep: String, body: JSONObject, auth: Boolean = YtAuth.on): JSONObject {
        body.put("context", ctx())
        fake?.let { return it(ep, body) }
        val c = YtNet.open(URL("$ORIGIN/youtubei/v1/$ep?prettyPrint=false"))
        try {
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 12000; c.readTimeout = 20000
            c.setRequestProperty("Content-Type", "application/json"); c.setRequestProperty("User-Agent", UA)
            c.setRequestProperty("Origin", ORIGIN); c.setRequestProperty("Referer", "$ORIGIN/"); c.setRequestProperty("Accept-Encoding", "gzip")
            c.setRequestProperty("X-YouTube-Client-Name", "67"); c.setRequestProperty("X-YouTube-Client-Version", ver)
            if (visitor.isNotEmpty()) c.setRequestProperty("X-Goog-Visitor-Id", visitor)
            if (auth) YtAuth.headers(ORIGIN).forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            val raw = if (code in 200..299) c.inputStream else (c.errorStream ?: throw java.io.IOException("HTTP $code"))
            val ins = if (c.contentEncoding?.contains("gzip") == true) java.util.zip.GZIPInputStream(raw) else raw
            val txt = ins.use { it.readBytes().toString(Charsets.UTF_8) }
            if (code !in 200..299) throw java.io.IOException("HTTP $code")
            if (auth) c.headerFields["Set-Cookie"]?.let { YtAuth.merge(it) }   // Google обновляет куки входа — держим свежими
            val o = JSONObject(txt)
            o.optJSONObject("responseContext")?.optString("visitorData")?.takeIf { it.isNotEmpty() && visitor.isEmpty() }?.let { visitor = java.net.URLDecoder.decode(it, "UTF-8") }
            return o
        } catch (e: java.io.IOException) { YtNet.failed(e); throw e } finally { c.disconnect() }
    }

    // ---------------- разбор JSON ----------------
    /** Путь по JSON: ключи и номера. Нет — null. */
    fun at(o: Any?, vararg p: Any): Any? { var x = o; for (k in p) { x = when { k is Int && x is JSONArray -> x.opt(k); k is String && x is JSONObject -> x.opt(k); else -> null }; if (x == null) return null }; return x }
    fun obj(o: Any?, vararg p: Any) = at(o, *p) as? JSONObject
    fun arr(o: Any?, vararg p: Any) = at(o, *p) as? JSONArray
    fun str(o: Any?, vararg p: Any) = (at(o, *p) as? String) ?: ""
    fun runs(t: Any?): String { val r = arr(t, "runs") ?: return (obj(t)?.optString("simpleText") ?: ""); val b = StringBuilder(); for (i in 0 until r.length()) b.append(r.optJSONObject(i)?.optString("text") ?: ""); return b.toString() }
    fun objs(a: JSONArray?): List<JSONObject> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    /** Все объекты под ключом name (в глубину, по порядку). */
    fun findAll(o: Any?, name: String, out: MutableList<JSONObject> = ArrayList(), stop: Set<String> = emptySet()): MutableList<JSONObject> {
        when (o) {
            is JSONObject -> { val it = o.keys(); while (it.hasNext()) { val k = it.next(); val v = o.opt(k); if (k == name && v is JSONObject) out.add(v) else if (k !in stop) findAll(v, name, out, stop) } }
            is JSONArray -> for (i in 0 until o.length()) findAll(o.opt(i), name, out, stop)
        }
        return out
    }
    fun find(o: Any?, name: String): JSONObject? = findAll(o, name).firstOrNull()

    /** Самая крупная картинка; у googleusercontent — сразу нужного размера (обложки 544 и больше чётче на магнитоле). */
    fun thumb(t: Any?): String {
        val a = arr(t, "thumbnails") ?: arr(t, "musicThumbnailRenderer", "thumbnail", "thumbnails") ?: arr(t, "thumbnail", "thumbnails")
            ?: arr(t, "croppedSquareThumbnailRenderer", "thumbnail", "thumbnails") ?: arr(t, "thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails") ?: return ""
        var best = ""; var bw = -1
        for (x in objs(a)) { val w = x.optInt("width", 0); if (w >= bw) { bw = w; best = x.optString("url") } }
        return if (best.startsWith("//")) "https:$best" else best
    }
    private val SIZE = Regex("=w\\d+-h\\d+[^/?#]*$")
    private val SIZE2 = Regex("=s\\d+[^/?#]*$")
    /** Обложка нужного размера в пикселях (у lh3/yt3 размер — в конце адреса). */
    fun sized(url: String, px: Int): String = when {
        url.isEmpty() -> url
        SIZE.containsMatchIn(url) -> SIZE.replace(url, "=w$px-h$px-l90-rj")
        SIZE2.containsMatchIn(url) && (url.contains("googleusercontent") || url.contains("ggpht")) -> SIZE2.replace(url, "=s$px-c-k-c0x00ffffff-no-rj")
        else -> url
    }

    private val DUR = Regex("^(\\d+):(\\d{2})(?::(\\d{2}))?$")
    fun durMs(s: String): Long { val m = DUR.find(s.trim()) ?: return 0
        val a = m.groupValues; return if (a[3].isNotEmpty()) ((a[1].toLong() * 60 + a[2].toLong()) * 60 + a[3].toLong()) * 1000 else (a[1].toLong() * 60 + a[2].toLong()) * 1000 }

    private fun pageType(nav: JSONObject?): String = str(nav, "browseEndpoint", "browseEndpointContextSupportedConfigs", "browseEndpointContextMusicConfig", "pageType")
    private fun videoType(nav: JSONObject?): String = str(nav, "watchEndpoint", "watchEndpointMusicSupportedConfigs", "watchEndpointMusicConfig", "musicVideoType")
    private fun kindOfPage(pt: String, id: String): String = when {
        pt.endsWith("ALBUM") || id.startsWith("MPREb") -> "album"
        pt.endsWith("ARTIST") || pt.endsWith("USER_CHANNEL") || pt.endsWith("LIBRARY_ARTIST") -> "artist"
        pt.contains("PODCAST") -> "podcast"
        pt.endsWith("PLAYLIST") || id.startsWith("VL") || id.startsWith("MPSP") -> "playlist"
        id.startsWith("UC") -> "artist"
        else -> "playlist"
    }
    private fun kindOfVideo(vt: String) = when { vt.endsWith("ATV") || vt.isEmpty() -> "song"; vt.contains("EPISODE") -> "episode"; else -> "video" }

    /** Исполнители и альбом из строк с переходами (Исполнитель • Альбом • 3:45). */
    private class Who(val artists: String, val artistId: String, val album: String, val albumId: String, val dur: Long, val plain: String)
    private fun who(vararg texts: Any?): Who {
        val names = ArrayList<String>(); var aid = ""; var alb = ""; var albId = ""; var dur = 0L; val all = ArrayList<String>()
        for (t in texts) for (r in objs(arr(t, "runs"))) {
            val tx = r.optString("text"); val nav = r.optJSONObject("navigationEndpoint"); val pt = pageType(nav); val bid = str(nav, "browseEndpoint", "browseId")
            if (tx.isNotBlank() && tx.trim() != "•" && tx.trim() != "&" && tx.trim() != ",") all.add(tx.trim())
            when {
                pt.endsWith("ARTIST") || pt.endsWith("USER_CHANNEL") -> { names.add(tx); if (aid.isEmpty()) aid = bid }
                pt.endsWith("ALBUM") -> { if (alb.isEmpty()) { alb = tx; albId = bid } }
                DUR.matches(tx.trim()) -> dur = durMs(tx)
            }
        }
        return Who(names.joinToString(", "), aid, alb, albId, dur, all.joinToString(" • "))
    }
    /** Подпись без слова-типа впереди («Песня • …», «Видео • …») и без длительности. */
    private val TYPES = setOf("песня", "song", "пісня", "видео", "video", "відео", "выпуск", "episode", "епізод", "випуск", "трек", "track")
    private fun cleanSub(s: String): String { val p = s.split(" • ").map { it.trim() }.filter { it.isNotEmpty() && !DUR.matches(it) }
        return (if (p.size > 1 && p[0].lowercase() in TYPES) p.drop(1) else p).joinToString(" • ") }

    /** Карточка (обложка + 2 строки): альбомы, плейлисты, миксы, исполнители, клипы. */
    fun twoRow(r: JSONObject): Item? {
        val title = runs(r.opt("title")); val nav = r.optJSONObject("navigationEndpoint") ?: obj(r, "title", "runs", 0, "navigationEndpoint")
        val th = thumb(obj(r, "thumbnailRenderer"))
        val overlay = obj(r, "thumbnailOverlay", "musicItemThumbnailOverlayRenderer", "content", "musicPlayButtonRenderer", "playNavigationEndpoint")
        val playPid = str(overlay, "watchPlaylistEndpoint", "playlistId").ifEmpty { str(overlay, "watchEndpoint", "playlistId") }
        val w = who(r.opt("subtitle")); val sub = cleanSub(runs(r.opt("subtitle")))
        nav?.optJSONObject("watchEndpoint")?.let { we -> val vid = we.optString("videoId"); if (vid.isEmpty()) return null
            return Item(kindOfVideo(videoType(nav)), vid, title, sub, th, we.optString("playlistId"), we.optString("params"), w.dur, w.artists, w.artistId, w.album, w.albumId) }
        nav?.optJSONObject("watchPlaylistEndpoint")?.let { wp -> return Item("radio", wp.optString("playlistId"), title, sub, th, wp.optString("playlistId"), wp.optString("params")) }
        nav?.optJSONObject("browseEndpoint")?.let { be -> val id = be.optString("browseId"); if (id.isEmpty()) return null
            val k = kindOfPage(pageType(nav), id); if (k == "podcast") return null
            return Item(k, id, title, sub, th, playPid, be.optString("params"), 0, w.artists, w.artistId) }
        return null
    }

    /** Строка списка: песни, клипы; в поиске — ещё альбомы, исполнители, плейлисты. */
    fun row(r: JSONObject, albumThumb: String = "", albumName: String = "", albumId: String = "", artistName: String = ""): Item? {
        val cols = objs(arr(r, "flexColumns")).map { obj(it, "musicResponsiveListItemFlexColumnRenderer", "text") }
        val c0 = cols.getOrNull(0); val title = runs(c0); if (title.isEmpty()) return null
        val nav0 = obj(c0, "runs", 0, "navigationEndpoint")
        val overlay = obj(r, "overlay", "musicItemThumbnailOverlayRenderer", "content", "musicPlayButtonRenderer", "playNavigationEndpoint")
        val vid = str(r, "playlistItemData", "videoId").ifEmpty { str(nav0, "watchEndpoint", "videoId") }.ifEmpty { str(overlay, "watchEndpoint", "videoId") }
        val fixed = objs(arr(r, "fixedColumns")).joinToString(" ") { runs(obj(it, "musicResponsiveListItemFixedColumnRenderer", "text")) }
        val rest = cols.drop(1).toTypedArray<Any?>(); val w = who(*rest); val subRaw = cols.drop(1).joinToString(" • ") { runs(it) }.trim(' ', '•')
        val th = thumb(obj(r, "thumbnail")).ifEmpty { albumThumb }
        if (vid.isNotEmpty()) {
            if (str(r, "musicItemRendererDisplayPolicy") == "MUSIC_ITEM_RENDERER_DISPLAY_POLICY_GREY_OUT") return null   // недоступно в стране
            val navW = if (nav0?.has("watchEndpoint") == true) nav0 else overlay
            val dur = durMs(fixed).takeIf { it > 0 } ?: w.dur
            val artists = w.artists.ifEmpty { artistName }
            val sub = if (artists.isNotEmpty()) artists else cleanSub(subRaw)
            return Item(kindOfVideo(videoType(navW)), vid, title, sub, th, str(navW, "watchEndpoint", "playlistId"), str(navW, "watchEndpoint", "params"), dur,
                artists, w.artistId, w.album.ifEmpty { albumName }, w.albumId.ifEmpty { albumId })
        }
        val nav = r.optJSONObject("navigationEndpoint") ?: return null
        nav.optJSONObject("browseEndpoint")?.let { be -> val id = be.optString("browseId"); if (id.isEmpty()) return null
            val k = kindOfPage(pageType(nav), id); if (k == "podcast") return null
            return Item(k, id, title, cleanSub(subRaw), th, str(overlay, "watchPlaylistEndpoint", "playlistId"), be.optString("params"), 0, w.artists, w.artistId) }
        nav.optJSONObject("watchPlaylistEndpoint")?.let { wp -> return Item("radio", wp.optString("playlistId"), title, cleanSub(subRaw), th, wp.optString("playlistId"), wp.optString("params")) }
        return null
    }

    /** Строка очереди «Далее» (радио, микс). */
    fun panel(r0: JSONObject): Item? {
        val r = obj(r0, "primaryRenderer", "playlistPanelVideoRenderer") ?: r0
        val vid = r.optString("videoId"); if (vid.isEmpty() || r.has("unplayableText")) return null
        val w = who(r.opt("longBylineText")); val nav = r.optJSONObject("navigationEndpoint")
        val artists = w.artists.ifEmpty { runs(r.opt("shortBylineText")) }
        return Item(kindOfVideo(videoType(nav)), vid, runs(r.opt("title")), artists.ifEmpty { cleanSub(w.plain) }, thumb(r.opt("thumbnail")),
            str(nav, "watchEndpoint", "playlistId"), str(nav, "watchEndpoint", "params"), durMs(runs(r.opt("lengthText"))), artists, w.artistId, w.album, w.albumId)
    }

    private fun items(a: JSONArray?, albumThumb: String = "", albumName: String = "", albumId: String = "", artistName: String = ""): List<Item> = objs(a).mapNotNull { x ->
        when {
            x.has("musicTwoRowItemRenderer") -> twoRow(x.getJSONObject("musicTwoRowItemRenderer"))
            x.has("musicResponsiveListItemRenderer") -> row(x.getJSONObject("musicResponsiveListItemRenderer"), albumThumb, albumName, albumId, artistName)
            x.has("playlistPanelVideoRenderer") -> panel(x.getJSONObject("playlistPanelVideoRenderer"))
            x.has("playlistPanelVideoWrapperRenderer") -> panel(x.getJSONObject("playlistPanelVideoWrapperRenderer"))
            else -> null
        }
    }
    private fun moreOf(h: JSONObject?): Item? {
        val be = obj(h, "moreContentButton", "buttonRenderer", "navigationEndpoint", "browseEndpoint") ?: obj(h, "title", "runs", 0, "navigationEndpoint", "browseEndpoint") ?: return null
        val id = be.optString("browseId"); if (id.isEmpty()) return null
        return Item("more", id, runs(obj(h, "moreContentButton", "buttonRenderer", "text")), "", "", "", be.optString("params"))
    }
    private fun contToken(o: Any?): String? {
        str(o, "continuations", 0, "nextContinuationData", "continuation").takeIf { it.isNotEmpty() }?.let { return it }
        str(o, "continuations", 0, "nextRadioContinuationData", "continuation").takeIf { it.isNotEmpty() }?.let { return it }
        val last = objs(arr(o, "contents")).lastOrNull() ?: objs(arr(o, "items")).lastOrNull()
        return str(last, "continuationItemRenderer", "continuationEndpoint", "continuationCommand", "token").takeIf { it.isNotEmpty() }
    }

    /** Полки страницы (sectionList): карусели, списки, сетки, лучший результат поиска. */
    fun shelves(sections: JSONArray?, artistName: String = ""): List<Shelf> {
        val out = ArrayList<Shelf>(); val loose = ArrayList<Item>()
        fun flush() { if (loose.isNotEmpty()) { out.add(Shelf("", ArrayList(loose), true)); loose.clear() } }
        for (s in objs(sections)) {
            val car = s.optJSONObject("musicCarouselShelfRenderer") ?: s.optJSONObject("musicImmersiveCarouselShelfRenderer")
            when {
                car != null -> { flush(); val h = obj(car, "header", "musicCarouselShelfBasicHeaderRenderer") ?: obj(car, "header", "musicImmersiveCarouselShelfBasicHeaderRenderer")
                    val its = items(car.optJSONArray("contents"), artistName = artistName); if (its.isEmpty()) continue
                    val list = objs(car.optJSONArray("contents")).firstOrNull()?.has("musicResponsiveListItemRenderer") == true
                    out.add(Shelf(runs(h?.opt("title")), its, list, moreOf(h))) }
                s.has("musicShelfRenderer") -> { flush(); val sh = s.getJSONObject("musicShelfRenderer"); val its = items(sh.optJSONArray("contents"), artistName = artistName); if (its.isEmpty()) continue
                    val more = obj(sh, "bottomEndpoint", "browseEndpoint")?.let { Item("more", it.optString("browseId"), runs(sh.opt("bottomText")), "", "", "", it.optString("params")) }
                        ?: obj(sh, "bottomEndpoint", "searchEndpoint")?.let { Item("search", it.optString("query"), runs(sh.opt("bottomText")), "", "", "", it.optString("params")) }
                    out.add(Shelf(runs(sh.opt("title")), its, true, more)) }
                s.has("gridRenderer") -> { flush(); val g = s.getJSONObject("gridRenderer"); val its = items(g.optJSONArray("items")); if (its.isEmpty()) continue
                    out.add(Shelf(runs(obj(g, "header", "gridHeaderRenderer", "title")), its, false)) }
                s.has("musicCardShelfRenderer") -> { flush(); val c = s.getJSONObject("musicCardShelfRenderer")
                    val top = twoRowLike(c); val rest = items(c.optJSONArray("contents"))
                    val its = listOfNotNull(top) + rest; if (its.isNotEmpty()) out.add(Shelf(runs(obj(c, "header", "musicCardShelfHeaderBasicRenderer", "title")), its, true)) }
                s.has("itemSectionRenderer") -> { val inner = s.getJSONObject("itemSectionRenderer").optJSONArray("contents")
                    val direct = items(inner); if (direct.isNotEmpty()) loose.addAll(direct) else { flush(); out.addAll(shelves(inner, artistName)) } }
                s.has("musicPlaylistShelfRenderer") -> { flush(); val its = items(s.getJSONObject("musicPlaylistShelfRenderer").optJSONArray("contents")); if (its.isNotEmpty()) out.add(Shelf("", its, true)) }
            }
        }
        flush(); return out
    }
    /** Лучший результат поиска (большая карточка). */
    private fun twoRowLike(c: JSONObject): Item? {
        val title = runs(c.opt("title")); val nav = obj(c, "title", "runs", 0, "navigationEndpoint") ?: c.optJSONObject("onTap") ?: return null
        val th = thumb(obj(c, "thumbnail")); val w = who(c.opt("subtitle")); val sub = cleanSub(runs(c.opt("subtitle")))
        nav.optJSONObject("watchEndpoint")?.let { we -> return Item(kindOfVideo(videoType(nav)), we.optString("videoId"), title, w.artists.ifEmpty { sub }, th, we.optString("playlistId"), we.optString("params"), w.dur, w.artists, w.artistId, w.album, w.albumId) }
        nav.optJSONObject("browseEndpoint")?.let { be -> val id = be.optString("browseId"); val k = kindOfPage(pageType(nav), id); if (k == "podcast") return null
            return Item(k, id, title, sub, th, "", be.optString("params"), 0, w.artists, w.artistId) }
        return null
    }
    private fun chips(h: Any?): List<Pair<String, String>> = objs(arr(h, "chipCloudRenderer", "chips")).mapNotNull { c ->
        val r = c.optJSONObject("chipCloudChipRenderer") ?: return@mapNotNull null
        val p = str(r, "navigationEndpoint", "browseEndpoint", "params").ifEmpty { str(r, "navigationEndpoint", "searchEndpoint", "params") }
        if (p.isEmpty()) null else runs(r.opt("text")) to p }

    // ---------------- главная, поиск ----------------
    fun parseFeed(d: JSONObject): Feed {
        val sl = obj(d, "contents", "singleColumnBrowseResultsRenderer", "tabs", 0, "tabRenderer", "content", "sectionListRenderer")
            ?: obj(d, "continuationContents", "sectionListContinuation") ?: return Feed(emptyList(), emptyList(), null)
        return Feed(shelves(sl.optJSONArray("contents")), chips(sl.opt("header")), contToken(sl))
    }
    fun home(params: String = ""): Feed = parseFeed(post("browse", JSONObject().put("browseId", "FEmusic_home").apply { if (params.isNotEmpty()) put("params", params) }))
    fun homeMore(cont: String): Feed = parseFeed(post("browse", JSONObject().put("continuation", cont)))
    /** Хит-парады страны (по умолчанию — страна телефона). */
    fun charts(country: String = gl): List<Shelf> {
        val d = post("browse", JSONObject().put("browseId", "FEmusic_charts").put("formData", JSONObject().put("selectedValues", JSONArray().put(country))))
        return shelves(arr(d, "contents", "singleColumnBrowseResultsRenderer", "tabs", 0, "tabRenderer", "content", "sectionListRenderer", "contents"))
    }

    fun parseSearch(d: JSONObject): Search {
        val sl = obj(d, "contents", "tabbedSearchResultsRenderer", "tabs", 0, "tabRenderer", "content", "sectionListRenderer")
        if (sl == null) { // продолжение отфильтрованного поиска
            val sc = obj(d, "continuationContents", "musicShelfContinuation") ?: return Search(emptyList(), emptyList(), null)
            return Search(listOf(Shelf("", items(sc.optJSONArray("contents")), true)), emptyList(), contToken(sc)) }
        val sh = shelves(sl.optJSONArray("contents"))
        val ms = objs(sl.optJSONArray("contents")).lastOrNull { it.has("musicShelfRenderer") }?.getJSONObject("musicShelfRenderer")
        return Search(sh, chips(sl.opt("header")), ms?.let { contToken(it) })
    }
    fun search(q: String, params: String = ""): Search = parseSearch(post("search", JSONObject().put("query", q).apply { if (params.isNotEmpty()) put("params", params) }))
    fun searchMore(cont: String): Search = parseSearch(post("search", JSONObject().put("continuation", cont)))
    fun suggest(q: String): List<String> {
        val d = post("music/get_search_suggestions", JSONObject().put("input", q))
        return findAll(d, "searchSuggestionRenderer").map { runs(it.opt("suggestion")) }.filter { it.isNotBlank() }.distinct().take(8)
    }

    // ---------------- страницы ----------------
    fun parsePage(d: JSONObject, kind0: String = ""): Page {
        val two = obj(d, "contents", "twoColumnBrowseResultsRenderer")
        val single = obj(d, "contents", "singleColumnBrowseResultsRenderer")
        val tab = obj(two ?: single, "tabs", 0, "tabRenderer", "content", "sectionListRenderer")
        // шапка: новая (musicResponsiveHeaderRenderer в первой вкладке) или старые (в header)
        val hdrHolder = obj(d, "header")
        val h = find(tab?.optJSONArray("contents"), "musicResponsiveHeaderRenderer")
            ?: obj(hdrHolder, "musicImmersiveHeaderRenderer") ?: obj(hdrHolder, "musicVisualHeaderRenderer") ?: obj(hdrHolder, "musicDetailHeaderRenderer")
            ?: obj(hdrHolder, "musicEditablePlaylistDetailHeaderRenderer", "header", "musicDetailHeaderRenderer") ?: obj(hdrHolder, "musicEditablePlaylistDetailHeaderRenderer", "header", "musicResponsiveHeaderRenderer")
            ?: find(hdrHolder, "musicResponsiveHeaderRenderer") ?: obj(hdrHolder, "musicHeaderRenderer")
        val title = runs(h?.opt("title"))
        val strap = runs(h?.opt("straplineTextOne"))
        val sub = listOf(strap, runs(h?.opt("subtitle"))).filter { it.isNotBlank() }.joinToString(" • ")
        val second = runs(h?.opt("secondSubtitle")).ifEmpty { runs(h?.opt("subscriptionButton")?.let { obj(it, "subscribeButtonRenderer", "subscriberCountText") }) }
        val th = thumb(obj(h, "thumbnail")).ifEmpty { thumb(obj(h, "foregroundThumbnail")) }
        val desc = runs(obj(h, "description", "musicDescriptionShelfRenderer", "description")).ifEmpty { runs(h?.opt("description")) }
        // кнопки: ▶ (musicPlayButtonRenderer), 🔀 (playButton у исполнителя), 📻 (startRadioButton / пункт меню «Радио»)
        var playId = ""; var radioId = ""; var shuffleId = ""
        for (b in findAll(h, "musicPlayButtonRenderer")) { val e = b.optJSONObject("playNavigationEndpoint")
            playId = playId.ifEmpty { str(e, "watchEndpoint", "playlistId").ifEmpty { str(e, "watchPlaylistEndpoint", "playlistId") } } }
        str(h, "startRadioButton", "buttonRenderer", "navigationEndpoint", "watchPlaylistEndpoint", "playlistId").takeIf { it.isNotEmpty() }?.let { radioId = it }
        str(h, "playButton", "buttonRenderer", "navigationEndpoint", "watchPlaylistEndpoint", "playlistId").takeIf { it.isNotEmpty() }?.let { shuffleId = it }
        for (m in findAll(obj(h, "menu") ?: obj(h, "buttons"), "menuNavigationItemRenderer")) {
            val wp = str(m, "navigationEndpoint", "watchPlaylistEndpoint", "playlistId"); val ic = str(m, "icon", "iconType")
            if (wp.isNotEmpty() && ic.contains("MIX")) radioId = radioId.ifEmpty { wp }
            if (wp.isNotEmpty() && ic.contains("SHUFFLE")) shuffleId = shuffleId.ifEmpty { wp } }
        val kind = kind0.ifEmpty { if (obj(hdrHolder, "musicImmersiveHeaderRenderer") != null || obj(hdrHolder, "musicVisualHeaderRenderer") != null) "artist" else "playlist" }
        val albumName = if (kind == "album") title else ""; val artistName = if (kind == "album") strap.ifEmpty { runs(h?.opt("subtitle")).split(" • ").getOrNull(1) ?: "" } else if (kind == "artist") title else ""
        // треки: вторая колонка (альбом, плейлист) или первая полка исполнителя
        val sec = obj(two, "secondaryContents", "sectionListRenderer")
        val tracks = ArrayList<Item>(); var cont: String? = null; val shelves = ArrayList<Shelf>()
        if (sec != null) {
            for (s in objs(sec.optJSONArray("contents"))) {
                val sh = s.optJSONObject("musicShelfRenderer") ?: s.optJSONObject("musicPlaylistShelfRenderer")
                if (sh != null) { tracks.addAll(items(sh.optJSONArray("contents"), th, albumName, "", artistName)); cont = cont ?: contToken(sh) }
                else shelves.addAll(shelves(JSONArray().put(s), artistName))
            }
            cont = cont ?: contToken(sec)
        } else {
            val all = shelves(tab?.optJSONArray("contents"), artistName)
            val first = all.firstOrNull { it.list && it.items.any { i -> i.playable } }
            if (kind != "artist" && first != null) { tracks.addAll(first.items); shelves.addAll(all - first) } else shelves.addAll(all)
            if (kind != "artist") cont = objs(tab?.optJSONArray("contents")).firstNotNullOfOrNull { s -> (s.optJSONObject("musicShelfRenderer") ?: s.optJSONObject("musicPlaylistShelfRenderer"))?.let { contToken(it) } }
        }
        // у альбома на кнопке ▶ — плейлист альбома (OLAK…); у плейлиста — его id без VL
        return Page(kind, title, sub, th, tracks.distinctBy { it.id }, shelves, playId, radioId, shuffleId, cont, desc, second)
    }
    fun page(id: String, kind: String = "", params: String = ""): Page =
        parsePage(post("browse", JSONObject().put("browseId", id).apply { if (params.isNotEmpty()) put("params", params) }), kind)
    /** Продолжение длинного плейлиста. */
    fun pageMore(cont: String): Queue {
        val d = post("browse", JSONObject().put("continuation", cont))
        val acts = objs(arr(d, "onResponseReceivedActions")).firstNotNullOfOrNull { obj(it, "appendContinuationItemsAction") }
        if (acts != null) { val a = acts.optJSONArray("continuationItems"); return Queue(items(a), contToken(JSONObject().put("contents", a ?: JSONArray()))) }
        val pc = obj(d, "continuationContents", "musicPlaylistShelfContinuation") ?: obj(d, "continuationContents", "musicShelfContinuation") ?: return Queue(emptyList(), null)
        return Queue(items(pc.optJSONArray("contents")), contToken(pc))
    }
    /** Все треки страницы (с продолжениями, до max). */
    fun allTracks(p: Page, max: Int = 500): List<Item> { val out = ArrayList(p.tracks); var c = p.cont; var n = 0
        while (c != null && out.size < max && n++ < 20) { val q = runCatching { pageMore(c!!) }.getOrNull() ?: break; out.addAll(q.items.filter { it.playable }); c = q.cont }
        return out.distinctBy { it.id } }

    // ---------------- радио, микс, очередь ----------------
    fun parseNext(d: JSONObject): Queue {
        val pp = find(d, "playlistPanelRenderer") ?: obj(d, "continuationContents", "playlistPanelContinuation") ?: return Queue(emptyList(), null)
        return Queue(items(pp.optJSONArray("contents")), contToken(pp))
    }
    /** Радио по треку (videoId) или микс/плейлист (playlistId). */
    fun next(videoId: String = "", playlistId: String = "", params: String = ""): Queue {
        val b = JSONObject().put("isAudioOnly", true).put("enablePersistentPlaylistPanel", true).put("tunerSettingValue", "AUTOMIX_SETTING_NORMAL")
        if (videoId.isNotEmpty()) b.put("videoId", videoId)
        b.put("playlistId", playlistId.ifEmpty { "RDAMVM$videoId" })
        b.put("params", params.ifEmpty { "wAEB" })
        return parseNext(post("next", b))
    }
    fun nextMore(cont: String, playlistId: String): Queue = parseNext(post("next", JSONObject().put("continuation", cont).put("playlistId", playlistId)
        .put("isAudioOnly", true).put("enablePersistentPlaylistPanel", true)))

    // ---------------- медиатека (после входа) ----------------
    fun library(id: String, params: String = ""): List<Shelf> { val d = post("browse", JSONObject().put("browseId", id).apply { if (params.isNotEmpty()) put("params", params) })
        return shelves(arr(d, "contents", "singleColumnBrowseResultsRenderer", "tabs", 0, "tabRenderer", "content", "sectionListRenderer", "contents")) }
    /** Имя и картинка аккаунта (пусто — не вошли / куки протухли). */
    fun account(): Pair<String, String>? = runCatching {
        val d = post("account/account_menu", JSONObject(), true)
        val h = find(d, "activeAccountHeaderRenderer") ?: return null
        runs(h.opt("accountName")) to thumb(h.optJSONObject("accountPhoto"))
    }.getOrNull()
}
