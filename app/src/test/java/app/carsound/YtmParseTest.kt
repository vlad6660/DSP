package app.carsound

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * YouTube Music: разбор настоящих ответов (альбом, плейлист с продолжением, исполнитель, поиск, радио, хит-парады, подсказки),
 * подпись входа (SAPISIDHASH), обновление кук, размер обложек. Без сети — записанные ответы из test/resources/ytm.
 */
class YtmParseTest {
    private fun fx(n: String): JSONObject {
        val dirs = listOf(System.getProperty("ytm.fx"), "app/src/test/resources/ytm", "src/test/resources/ytm", "/home/claude/work/CarSound/app/src/test/resources/ytm")
        val f = dirs.filterNotNull().map { File(it, "$n.gz") }.first { it.exists() }
        return JSONObject(java.util.zip.GZIPInputStream(f.inputStream()).use { it.readBytes().toString(Charsets.UTF_8) })
    }

    @Test fun album() {
        val p = Ytm.parsePage(fx("yma_2026_05_get_album.json"), "album")
        assertEquals("17", p.title); assertTrue(p.sub.contains("XXXTENTACION"))
        assertEquals("на ▶ — плейлист альбома", "OLAK5uy_kW9hN-oBmekJ06jhhfStpwRd5pcRKIztY", p.playId)
        assertEquals(11, p.tracks.size)
        val t = p.tracks[1]; assertEquals("FAucVNRx_mU", t.id); assertEquals("Jocelyn Flores", t.title); assertEquals(120_000L, t.durMs)
        assertEquals("у треков альбома — его обложка и название", p.thumb, t.thumb); assertEquals("17", t.album)
        assertTrue("все играются", p.tracks.all { it.playable })
        assertTrue("другие релизы — полкой", p.shelves.any { it.items.any { i -> i.kind == "album" } })
    }

    @Test fun playlistWithContinuation() {
        val p = Ytm.parsePage(fx("yma_2024_03_get_playlist.json"), "playlist")
        assertEquals(100, p.tracks.size); assertNotNull("245 треков — дальше продолжением", p.cont)
        val t = p.tracks[0]; assertEquals("3_R4ulvg8OY", t.id); assertEquals("The Alchemist", t.artist); assertEquals("The Food Villain", t.album); assertTrue(t.durMs > 0)
        assertTrue(t.thumb.startsWith("https://"))
    }

    @Test fun artist() {
        val p = Ytm.parsePage(fx("yma_2026_05_get_artist1.json"), "artist")
        assertEquals("Hatsune Miku", p.title); assertTrue("радио исполнителя", p.radioId.startsWith("RDEM"))
        val top = p.shelves.first { it.list }; assertTrue(top.items.size >= 5); assertTrue(top.items.all { it.kind == "song" })
        assertTrue("«ещё» у популярных — плейлист", top.more?.id?.startsWith("VL") == true)
        assertTrue("альбомы — карточками", p.shelves.any { !it.list && it.items.all { i -> i.kind == "album" } && it.items.first().id.startsWith("MPREb") })
        assertTrue("похожие исполнители", p.shelves.any { it.items.any { i -> i.kind == "artist" } })
    }

    /** Исполнитель из Spotify: песни — полкой «Песни» его страницы (у страницы исполнителя своих треков нет — раньше импорт
     *  брал оттуда пусто и всегда падал на «Популярное» Spotify, 10 треков). «Показать все» не открылось — песни самой полки, только его. */
    @Test fun spotifyArtistSongs() {
        val p = Ytm.parsePage(fx("yma_2026_05_get_artist1.json"), "artist")
        assertTrue("у страницы исполнителя треков нет", p.tracks.isEmpty())
        val asked = ArrayList<String>()
        Ytm.fake = { _, b -> asked.add(b.optString("browseId")); throw java.io.IOException("нет сети") }
        try { val s = SpotifyImport.songsOf(p, "Hatsune Miku")
            assertTrue("«Показать все» — плейлист VL…", asked.any { it.startsWith("VL") })
            assertTrue(s.size >= 5); assertTrue(s.all { it.kind == "song" })
            assertTrue("чужой исполнитель — пусто", SpotifyImport.songsOf(p, "Король и Шут").isEmpty())
        } finally { Ytm.fake = null }
    }

    @Test fun searchRadioChartsSuggest() {
        val s = Ytm.parseSearch(fx("live_s_all.json"))
        val top = s.shelves.first().items.first(); assertEquals("artist", top.kind); assertEquals("UCGGItzfUQlHDyQGiglHVahQ", top.id)
        assertTrue(s.shelves.flatMap { it.items }.count { it.playable } >= 5); assertTrue("фильтры", s.filters.size >= 4)
        val q = Ytm.parseNext(fx("live_next.json"))
        assertEquals(50, q.items.size); assertNotNull("радио продолжается", q.cont)
        assertEquals("znhskwQoUSY", q.items[0].id); assertEquals(217_000L, q.items[0].durMs); assertTrue(q.items.all { it.id.length == 11 })
        val ch = Ytm.shelves(Ytm.arr(fx("live_charts.json"), "contents", "singleColumnBrowseResultsRenderer", "tabs", 0, "tabRenderer", "content", "sectionListRenderer", "contents"))
        assertTrue(ch.any { it.items.any { i -> i.kind == "playlist" } }); assertTrue(ch.any { it.items.size >= 20 && it.items.all { i -> i.kind == "artist" } })
        val sg = Ytm.findAll(fx("live_sugg.json"), "searchSuggestionRenderer").map { Ytm.runs(it.opt("suggestion")) }
        assertTrue(sg.contains("король и шут"))
    }

    @Test fun helpers() {
        assertEquals(225_000L, Ytm.durMs("3:45")); assertEquals(3_725_000L, Ytm.durMs("1:02:05")); assertEquals(0L, Ytm.durMs("3 мин"))
        assertEquals("https://lh3.googleusercontent.com/abc=w544-h544-l90-rj", Ytm.sized("https://lh3.googleusercontent.com/abc=w120-h120-l90-rj", 544))
        assertEquals("у ytimg размер не трогаем", "https://i.ytimg.com/vi/x/hqdefault.jpg", Ytm.sized("https://i.ytimg.com/vi/x/hqdefault.jpg", 544))
        // подпись как у браузера: SHA-1 от «время SAPISID origin»
        assertEquals("1b70c4bfe3efb1e5f9bb5bf9ea54c79ee1d4d3d4".length, YtAuth.hash(1700000000, "abc", "https://music.youtube.com").length)
        YtAuth.set("SID=1; SAPISID=sid123; __Secure-3PSIDTS=old"); assertTrue(YtAuth.on)
        val h = YtAuth.headers("https://music.youtube.com").toMap(); assertTrue(h["Authorization"]!!.startsWith("SAPISIDHASH ")); assertEquals("0", h["X-Goog-AuthUser"])
        YtAuth.merge(listOf("__Secure-3PSIDTS=new; Path=/; Secure", "SID=; Max-Age=0", "NEW=1"))
        assertTrue("обновили", YtAuth.cookie.contains("__Secure-3PSIDTS=new")); assertTrue("стирание не принимаем", YtAuth.cookie.contains("SID=1"))
        assertFalse("чужие куки не добавляем", YtAuth.cookie.contains("NEW=1"))
        YtAuth.set(""); assertFalse(YtAuth.on)
        // ID3 в начале куска HLS
        val b = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 4, 0, 0, 0, 0, 0, 5, 1, 2, 3, 4, 5, 0x7f)
        assertEquals(15, YtStream.id3Len(b)); assertEquals(0, YtStream.id3Len(byteArrayOf(0xFF.toByte(), 0xF1.toByte(), 0, 0, 0, 0, 0, 0, 0, 0)))
    }

    /** Spotify по ссылке: ссылки всех видов, список с открытой страницы плеера, выбор того же трека (оригинал лучше кавера и караоке). */
    @Test fun spotify() {
        for (l in listOf("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=x", "spotify:playlist:37i9dQZF1DXcBWIGoYBM5M", "https://open.spotify.com/intl-de/playlist/37i9dQZF1DXcBWIGoYBM5M"))
            assertEquals(l, "37i9dQZF1DXcBWIGoYBM5M", SpotifyImport.parse(l)?.id)
        assertEquals("album", SpotifyImport.parse("https://open.spotify.com/album/4aawyAB9vmqN3uQ7FjRGTy")?.kind); assertFalse(SpotifyImport.isLink("Король и Шут"))
        // исполнитель (раньше — «Это не ссылка Spotify»), короткая ссылка с телефона, «Любимые треки» (личные — своё объяснение)
        val ar = SpotifyImport.parse("https://open.spotify.com/artist/3TOqt5oJwL9BE2NG9MEwDa?si=rLhi0O5ATvKG6jJ73ZS2zg&utm_source=copy-link&sci=spotify%3Acard-config%3A46qRBoOe0CAkgmewuLuXLs")
        assertEquals("artist", ar?.kind); assertEquals("3TOqt5oJwL9BE2NG9MEwDa", ar?.id); assertEquals("artist", SpotifyImport.parse("spotify:artist:3TOqt5oJwL9BE2NG9MEwDa")?.kind)
        assertTrue(SpotifyImport.isLink("https://spotify.link/AbC123xyz")); assertTrue(SpotifyImport.isShort("https://spoti.fi/3xYz"))
        assertTrue(SpotifyImport.isLiked("https://open.spotify.com/collection/tracks")); assertTrue(SpotifyImport.isLink("https://open.spotify.com/collection/tracks"))
        assertTrue(SpotifyImport.isLiked("spotify:user:vlad:collection")); assertFalse(SpotifyImport.isLiked("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"))
        assertEquals("Disturbed", SpotifyImport.ogTitle("<meta property=\"og:title\" content=\"Disturbed\"/>"))
        assertEquals("Guns N' Roses", SpotifyImport.ogTitle("<meta property=\"og:title\" content=\"Guns N&#39; Roses\"/>"))
        assertEquals("Simon & Garfunkel", SpotifyImport.unent("Simon &amp; Garfunkel")); assertEquals("Король и Шут", SpotifyImport.unent("&#x41a;ороль и Шут"))
        val dirs = listOf(System.getProperty("ytm.fx"), "app/src/test/resources/ytm", "src/test/resources/ytm", "/home/claude/work/CarSound/app/src/test/resources/ytm")
        val f = dirs.filterNotNull().map { File(it, "live_spotify_embed.html.gz") }.first { it.exists() }
        val l = SpotifyImport.parsePage(java.util.zip.GZIPInputStream(f.inputStream()).use { it.readBytes().toString(Charsets.UTF_8) }, "playlist")
        assertEquals("Today’s Top Hits", l.name); assertEquals(50, l.entries.size); assertEquals("Babydoll", l.entries[0].title); assertEquals("Jamie Miller", l.entries[0].artist); assertTrue(l.entries[0].durMs > 170_000)
        val e = SpotifyImport.Entry("Кукла колдуна", "Король и Шут", 203_000)
        val orig = Ytm.Item("song", "a", "Кукла колдуна", "Король и Шут", artist = "Король и Шут", durMs = 204_000)
        val cover = Ytm.Item("video", "b", "Кукла колдуна (cover)", "Вася", artist = "Вася", durMs = 203_000)
        val kar = Ytm.Item("video", "c", "Король и Шут - Кукла колдуна (караоке)", "Karaoke", durMs = 203_000)
        val other = Ytm.Item("song", "d", "Лесник", "Король и Шут", artist = "Король и Шут", durMs = 180_000)
        val best = listOf(cover, kar, other, orig).maxByOrNull { SpotifyImport.score(e, it) }; assertEquals("оригинал", "a", best?.id)
    }

    /** Обход замедления: настоящий ClientHello режется на две TLS-записи посреди имени сайта, содержимое — то же; не TLS — не трогается. */
    @Test fun netSplit() {
        val ss = java.net.ServerSocket(0); var cap = ByteArray(0)
        val t = Thread { runCatching { val c = ss.accept(); val buf = ByteArray(8192); val n = c.getInputStream().read(buf); cap = buf.copyOf(maxOf(0, n)); c.close() } }; t.start()
        runCatching { val raw = java.net.Socket("127.0.0.1", ss.localPort)
            val s = (javax.net.ssl.SSLSocketFactory.getDefault() as javax.net.ssl.SSLSocketFactory).createSocket(raw, "rr1---sn-test.googlevideo.com", 443, true) as javax.net.ssl.SSLSocket
            s.soTimeout = 1500; s.startHandshake() }
        t.join(3000); ss.close()
        assertTrue("ClientHello снят", cap.size > 100 && cap[0].toInt() == 0x16)
        val mid = YtNet.findSni(cap, 5, cap.size - 5); assertNotNull(mid)
        val host = "rr1---sn-test.googlevideo.com".toByteArray(); val at = String(cap, Charsets.ISO_8859_1).indexOf(String(host, Charsets.ISO_8859_1))
        assertTrue("разрез — внутри имени", mid!! > at && mid < at + host.size)
        val (a, b) = YtNet.split(cap, 0, cap.size)!!
        assertEquals(0x16, a[0].toInt()); assertEquals(0x16, b[0].toInt())
        assertFalse("в первой записи имени целиком нет", String(a, Charsets.ISO_8859_1).contains("googlevideo.com"))
        assertTrue("содержимое то же", (a.copyOfRange(5, a.size) + b.copyOfRange(5, b.size)).contentEquals(cap.copyOfRange(5, cap.size)))
        assertNull("не TLS — как есть", YtNet.split(ByteArray(100) { 0x47 }, 0, 100))
        assertTrue(YtNet.isYt("rr5---sn-abc.googlevideo.com")); assertTrue(YtNet.isYt("music.youtube.com")); assertFalse(YtNet.isYt("open.spotify.com"))
    }

    /** Докачка кусками: что прочитано — совпадает с файлом; перемотка в конец не ждёт весь файл; отмена — сразу; обрыв связи — ошибка, а не зависание. */
    @Test fun chunked() {
        val data = ByteArray(3_000_000) { (it * 31 + it / 7).toByte() }
        val dir = File(System.getProperty("java.io.tmpdir"), "ytchunk").apply { deleteRecursively(); mkdirs() }
        var reqs = 0; var done: YtStream.Chunked? = null
        val ch = YtStream.Chunked(File(dir, "x.251.webm.part"), data.size.toLong(), { a, b -> reqs++; Thread.sleep(15); java.io.ByteArrayInputStream(data, a.toInt(), (b - a + 1).toInt()) }) { done = it }
        ch.start()
        val buf = ByteArray(5000)
        for (pos in listOf(0L, data.size - 5000L, 1_234_567L, 262_143L, 2_999_999L)) {
            val n = ch.readAt(pos, buf, 0, 5000); assertTrue(n > 0)
            for (k in 0 until n) assertEquals("байт ${pos + k}", data[(pos + k).toInt()], buf[k])
        }
        assertEquals(-1, ch.readAt(data.size.toLong(), buf, 0, 10))
        val t0 = System.currentTimeMillis(); while (!ch.complete && System.currentTimeMillis() - t0 < 10_000) Thread.sleep(20)
        assertTrue("докачался", ch.complete); Thread.sleep(50); assertTrue(done === ch)
        assertTrue("кусками по 256 КБ–1 МБ, а не по байту", reqs in 3..15)
        assertTrue(File(dir, "x.251.webm.part").readBytes().contentEquals(data))
        // отмена ожидания: связь висит — readAt возвращается сразу, а не через 30 с
        val hang = YtStream.Chunked(File(dir, "y.part"), 1_000_000, { _, _ -> Thread.sleep(5000); throw java.io.IOException("нет") }) { }
        hang.start(); var cancel = false; Thread { Thread.sleep(200); cancel = true }.start()
        val t1 = System.currentTimeMillis(); assertEquals(-1, hang.readAt(0, buf, 0, 100) { cancel }); assertTrue(System.currentTimeMillis() - t1 < 2000); hang.release()
        // обрыв: после повторов — ошибка
        val bad = YtStream.Chunked(File(dir, "z.part"), 600_000, { _, _ -> throw java.io.IOException("403") }) { }
        bad.start(); val e = runCatching { bad.readAt(0, buf, 0, 100) }.exceptionOrNull(); assertNotNull("ошибка, а не зависание", e); assertTrue(bad.failed)
        dir.deleteRecursively()
    }
}
