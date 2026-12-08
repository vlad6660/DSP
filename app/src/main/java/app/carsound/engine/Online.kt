package app.carsound

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/**
 * Онлайн-плеер (YouTube Music) — то, что живёт без экрана: настройки, история, избранное, радио, предзагрузка.
 * Звук идёт тем же путём, что у файлов: декодер → полный движок DSP → выход (эквалайзер, бас, сцена, задержки — всё работает).
 */
object Online {
    @Volatile private var app: Context? = null
    private fun pr() = app!!.getSharedPreferences("ytm", 0)
    fun init(c: Context) {
        val a = c.applicationContext; app = a
        YtStream.dir = java.io.File(a.cacheDir, "ytm").apply { mkdirs() }
        Img.dir = java.io.File(a.cacheDir, "img").apply { mkdirs() }
        YtAuth.load(a)
        val p = pr(); Ytm.visitor = p.getString("vis", "") ?: ""; YtStream.good = p.getString("good", "") ?: ""; YtStream.limitMb = p.getInt("cacheMb", 600)
        Ytm.hl = when (L.lang) { "uk" -> "uk"; "en" -> "en"; else -> "ru" }; Ytm.gl = country(a)
        // обход замедления YouTube: сам — в стране, где его замедляют, или если связь с YouTube уже обрывалась
        YtNet.mode = p.getInt("net", 0); YtNet.auto = Ytm.gl in YtNet.SLOW || p.getBoolean("netAuto", false)
        YtNet.onAuto = { pr().edit().putBoolean("netAuto", true).apply() }
        Engine.player?.let { pl -> pl.onNearEnd = { moreRadio() }; pl.onAhead = { t -> t.yt?.let { YtStream.prefetch(it) } } }
    }
    /** Страна для хит-парадов и поиска: по сети/SIM, иначе по языку телефона. */
    fun country(c: Context): String = runCatching { val tm = c.getSystemService(android.telephony.TelephonyManager::class.java)
        (tm?.networkCountryIso?.takeIf { it.length == 2 } ?: tm?.simCountryIso?.takeIf { it.length == 2 })?.uppercase() }.getOrNull()
        ?: java.util.Locale.getDefault().country.takeIf { it.length == 2 } ?: "UA"
    /** Удачный клиент и метка посетителя — между запусками (YouTube реже спрашивает «вы не робот?»). */
    fun keep() { val a = app ?: return; pr().edit().putString("vis", Ytm.visitor).putString("good", YtStream.good).apply() }
    fun setNet(m: Int) { YtNet.mode = m; if (m == 0) { YtNet.auto = Ytm.gl in YtNet.SLOW; pr().edit().remove("netAuto").apply() }; pr().edit().putInt("net", m).apply() }
    fun setCacheMb(mb: Int) { YtStream.limitMb = mb; pr().edit().putInt("cacheMb", mb).apply(); Thread { YtStream.trim() }.start() }

    fun track(i: Ytm.Item): Track = Track(Uri.parse("ytm:" + i.id), i.title, null, i.artist.ifEmpty { i.sub }, i.durMs, i.album, System.currentTimeMillis() / 1000, "", "", i.thumb)
    fun item(t: Track): Ytm.Item = Ytm.Item("song", t.yt ?: "", t.title, t.artist, t.art, durMs = t.dur, artist = t.artist, album = t.album)

    // ---------------- играть ----------------
    /** Радио, которое сейчас играет: его продолжение подгружается само, когда список подходит к концу. */
    @Volatile private var radio: Triple<String, String?, String>? = null   // playlistId, продолжение, имя списка
    @Volatile private var radioBusy = false
    /** Список треков (полка, альбом, плейлист) с трека start. one — один трек: дальше играет радио по нему (как в YouTube Music). */
    /** Какой список сейчас играет: ид источников (альбом, плейлист, радио, сохранённый, «Избранное») и имя очереди.
     *  По ним карточка альбома/плейлиста показывает «играет» — раньше на всех карточках был одинаковый ▶. */
    @Volatile var srcIds: Set<String> = emptySet(); @Volatile var srcName = ""
    private fun setSrc(name: String, ids: Collection<String>) { srcIds = ids.filter { it.isNotEmpty() }.toSet(); srcName = name }
    /** 0 — этот список не играет; 1 — играет; 2 — он в плеере, но на паузе. Плеер переключили на другое — 0. */
    fun srcState(vararg ids: String): Int { val pl = Engine.player ?: return 0
        if (srcIds.isEmpty() || pl.listName != srcName || ids.none { it.isNotEmpty() && it in srcIds }) return 0
        return if (pl.playing) 1 else 2 }
    fun play(items: List<Ytm.Item>, start: Int, name: String, shuffle: Boolean = false, src: Collection<String> = emptyList()) {
        val pl = Engine.player ?: return; val ps = items.filter { it.playable }; if (ps.isEmpty()) return
        val s = items.getOrNull(start)?.let { ps.indexOf(it) }?.takeIf { it >= 0 } ?: 0
        if (ps.size == 1) { playRadio(ps[0].id, "", ps[0], src = src); return }
        radio = null; pl.playList(ps.map { track(it) }, s, name, shuffle); setSrc(pl.listName, src); remember(ps[s])
    }
    /** Радио по треку (videoId) или микс/радио плейлиста (playlistId). Первый трек играет сразу, остальное подгружается. */
    fun playRadio(videoId: String, playlistId: String, first: Ytm.Item? = null, title: String = "", src: Collection<String> = emptyList()) {
        val pl = Engine.player ?: return
        val name = "📻 " + (title.ifEmpty { first?.title ?: L.t("Радио") })
        val pid = playlistId.ifEmpty { "RDAMVM$videoId" }
        radio = Triple(pid, null, name); setSrc(name, src + pid)
        if (first != null) { pl.playList(listOf(track(first)), 0, name); remember(first) }
        Thread {
            val q = runCatching { Ytm.next(videoId, pid) }.getOrNull(); keep()
            if (q == null || q.items.isEmpty()) { if (first == null) toast(L.t("Радио не загрузилось — нет связи?")); return@Thread }
            radio = Triple(pid, q.cont, name)
            main.post { if (first == null) { pl.playList(q.items.map { track(it) }, 0, name); remember(q.items[0]) } else if (pl.listName == name) pl.appendList(q.items.map { track(it) }) }
        }.start()
    }
    /** Радио: осталось ≤ 3 трека — догрузить ещё. */
    private fun moreRadio() {
        val r = radio ?: return; val pl = Engine.player ?: return; if (pl.listName != r.third || radioBusy) return
        val c = r.second ?: return; radioBusy = true
        Thread { try { val q = runCatching { Ytm.nextMore(c, r.first) }.getOrNull() ?: return@Thread
            radio = Triple(r.first, q.cont, r.third); main.post { pl.appendList(q.items.map { track(it) }) } } finally { radioBusy = false } }.start()
    }
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private fun toast(s: String) { val a = app ?: return; main.post { runCatching { android.widget.Toast.makeText(a, s, android.widget.Toast.LENGTH_SHORT).show() } } }

    // ---------------- история и избранное (на устройстве; без входа) ----------------
    private fun list(k: String): MutableList<Ytm.Item> = runCatching { val a = JSONArray(pr().getString(k, "[]")); (0 until a.length()).map { Ytm.Item.of(a.getJSONObject(it)) }.toMutableList() }.getOrDefault(ArrayList())
    private fun save(k: String, l: List<Ytm.Item>) { pr().edit().putString(k, JSONArray().apply { l.forEach { put(it.json()) } }.toString()).apply() }
    fun history(): List<Ytm.Item> = if (app == null) emptyList() else list("hist")
    fun remember(i: Ytm.Item) { if (app == null || !i.playable) return; val l = list("hist"); l.removeAll { it.id == i.id }; l.add(0, i); save("hist", l.take(40)) }
    fun likes(): List<Ytm.Item> = if (app == null) emptyList() else list("likes")
    fun liked(id: String) = likes().any { it.id == id }
    fun like(i: Ytm.Item): Boolean { val l = list("likes"); val was = l.removeAll { it.id == i.id }; if (!was) l.add(0, i); save("likes", l.take(1000)); return !was }
    /** Свой плейлист в приложении (импорт из Spotify): треки YouTube Music, хранится на устройстве. */
    class Local(val id: String, val name: String, val sub: String, val thumb: String, val items: List<Ytm.Item>) {
        fun json(): JSONObject = JSONObject().put("id", id).put("n", name).put("s", sub).put("th", thumb).put("it", JSONArray().apply { items.forEach { put(it.json()) } })
        val card get() = Ytm.Item("local", id, name, sub, thumb)
        companion object { fun of(o: JSONObject) = Local(o.optString("id"), o.optString("n"), o.optString("s"), o.optString("th"),
            o.optJSONArray("it")?.let { a -> (0 until a.length()).map { Ytm.Item.of(a.getJSONObject(it)) } } ?: emptyList()) }
    }
    fun locals(): List<Local> = if (app == null) emptyList() else runCatching { val a = JSONArray(pr().getString("loc", "[]")); (0 until a.length()).map { Local.of(a.getJSONObject(it)) } }.getOrDefault(emptyList())
    fun local(id: String) = locals().firstOrNull { it.id == id }
    fun saveLocal(l: Local) { val all = locals().filter { it.id != l.id }.toMutableList(); all.add(0, l); pr().edit().putString("loc", JSONArray().apply { all.take(60).forEach { put(it.json()) } }.toString()).apply() }
    fun dropLocal(id: String) { pr().edit().putString("loc", JSONArray().apply { locals().filter { it.id != id }.forEach { put(it.json()) } }.toString()).apply() }
    /** Сохранённые плейлисты/альбомы (♥ на странице). */
    fun saved(): List<Ytm.Item> = if (app == null) emptyList() else list("saved")
    fun isSaved(id: String) = saved().any { it.id == id }
    fun save(i: Ytm.Item): Boolean { val l = list("saved"); val was = l.removeAll { it.id == i.id }; if (!was) l.add(0, i); save("saved", l.take(300)); return !was }
}
