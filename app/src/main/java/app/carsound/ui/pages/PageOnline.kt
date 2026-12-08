package app.carsound

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

// Онлайн-плеер (YouTube Music) — в стиле приложения: полки с обложками, поиск, альбомы, плейлисты, исполнители, радио, вход.
// Сеть — в фоне (On.load), экран перерисовывается, когда пришло.

object On {
    class V(val kind: String, val title: String, val arg: String = "", val params: String = "", val item: Ytm.Item? = null) {
        @Volatile var data: Any? = null; @Volatile var err: String? = null; @Volatile var loading = false
        var scrollY = 0; val open = HashSet<Int>(); var filter = ""
    }
    class Home(val chips: List<Pair<String, String>>, val shelves: List<Ytm.Shelf>)
    class Page(val page: Ytm.Page, val tracks: MutableList<Ytm.Item>, @Volatile var cont: String?)
    class Lib(val name: String, val photo: String, val shelves: List<Ytm.Shelf>)
    val stack = ArrayList<V>()
    fun top(): V { if (stack.isEmpty()) stack.add(V("home", "")); return stack.last() }
    @Volatile var query = ""
    /** Шторка с заголовком и режимами открыта (держим и после перерисовки). Сначала — закрыта: больше места под музыку. */
    @Volatile var shadeOpen = false
    class RowRef(val id: String, val r: View, val t: TextView)
    /** Избранное — набор id на одну постройку страницы (раньше каждая строка заново читала и разбирала весь список). */
    @Volatile var likedIds: Set<String> = emptySet()
    /** Постройка страницы по частям: первые полки — сразу, остальные — следующими кадрами (вкладка открывается без задержки). */
    @Volatile var gen = 0
    val todo = ArrayDeque<() -> Unit>()
    /** Строки треков на экране — подсветка «играет» меняется на месте. */
    val rows = ArrayList<RowRef>()
    /** Карточки на экране — «играет / на паузе» меняется на месте (обновить — вызвать). */
    val cards = ArrayList<() -> Unit>()
    /** Шторка на экране — «Назад» сначала закрывает её. */
    var shadeRef: Shade? = null
    /** Набирается в поиске (страница перерисовалась — текст и курсор на месте). */
    @Volatile var typed: String? = null
    /** Фильтры поиска (Песни, Альбомы…) — у отфильтрованного ответа их нет, берём от прошлого. */
    @Volatile var lastFilters: List<Pair<String, String>> = emptyList()
}

private fun sp(s: String): CharSequence = android.text.SpannableString(s)   // текст из YouTube — не переводить
private fun mmss(ms: Long) = if (ms <= 0) "" else "${ms / 60000}:${String.format("%02d", (ms / 1000) % 60)}"

fun MainActivity.onlineBack(): Boolean { if (On.stack.size > 1) { On.stack.removeAt(On.stack.size - 1); show(); return true }; return false }
fun MainActivity.onPush(v: On.V) { On.top().scrollY = curOnlineY; On.stack.add(v); show() }
private var curOnlineY = 0

/** Загрузка в фоне; пришло — экран перерисуется (если всё ещё открыт этот вид). */
fun MainActivity.onLoad(v: On.V, f: () -> Any) {
    if (v.loading) return; v.loading = true; v.err = null
    Thread {
        val r = runCatching(f); Online.keep(); YtAuth.persist(this)
        runOnUiThread { v.loading = false; r.onSuccess { v.data = it }.onFailure { v.err = it.message ?: it.javaClass.simpleName }
            if (page == "player" && PlUi.tab == "online" && On.stack.lastOrNull() === v) show() }
    }.start()
}

private fun homeData(params: String): On.Home {
    val sh = ArrayList<Ytm.Shelf>(); var chips: List<Pair<String, String>> = emptyList()
    if (params.isEmpty()) {
        val hist = Online.history()
        if (hist.isNotEmpty()) {
            sh.add(Ytm.Shelf(L.t("Недавно слушали"), hist.take(16), false))
            sh.add(Ytm.Shelf(L.t("Радио для вас"), hist.distinctBy { it.artist.ifEmpty { it.id } }.take(10).map { Ytm.Item("radio", "RDAMVM" + it.id, L.t("Радио:") + " " + it.title, it.artist, it.thumb, "RDAMVM" + it.id) }, false))
        }
        Online.likes().takeIf { it.isNotEmpty() }?.let { sh.add(Ytm.Shelf("♥ " + L.t("Избранное"), it.take(5), true, Ytm.Item("likes", "likes", L.t("Все")))) }
        (Online.locals().map { it.card } + Online.saved()).takeIf { it.isNotEmpty() }?.let { sh.add(Ytm.Shelf(L.t("Сохранённые"), it, false)) }
    }
    var err: Throwable? = null
    runCatching { val f = Ytm.home(params); chips = f.chips; sh.addAll(f.shelves); var c = f.cont; var n = 0
        while (c != null && n++ < 4) { val m = Ytm.homeMore(c); sh.addAll(m.shelves); c = m.cont } }.onFailure { err = it }
    if (params.isEmpty()) runCatching { sh.addAll(Ytm.charts()) }.onFailure { if (err == null) err = it }
    if (sh.isEmpty()) throw java.io.IOException(L.t("Нет связи с YouTube Music") + (err?.message?.let { " ($it)" } ?: ""))
    return On.Home(chips, sh)
}

/** Тап по карточке/строке. ctx — соседи (полка, список), из них играет очередь. */
fun MainActivity.openItem(i: Ytm.Item, ctx: List<Ytm.Item>? = null, name: String = "") {
    when (i.kind) {
        "song", "video", "episode" -> { Online.play(ctx ?: listOf(i), (ctx ?: listOf(i)).indexOf(i).coerceAtLeast(0), name.ifEmpty { i.title }) }
        "radio" -> { Online.playRadio(if (i.id.startsWith("RDAMVM")) i.id.removePrefix("RDAMVM") else "", i.playlistId.ifEmpty { i.id }, null, i.title.removePrefix(L.t("Радио:") + " "), src = listOf(i.id, i.playlistId)); Tip.show(this, L.t("Радио загружается…")) }
        "album", "playlist", "artist" -> onPush(On.V("page", i.title, i.id, i.params, i))
        "more" -> onPush(if (i.id.startsWith("VL") || i.id.startsWith("MPRE")) On.V("page", name, i.id, i.params, i) else On.V("more", name, i.id, i.params))
        "search" -> { On.query = i.id; onPush(On.V("search", i.id, i.id, i.params).also { it.filter = i.params }) }
        "likes" -> onPush(On.V("likes", "♥ " + L.t("Избранное")))
        "local" -> onPush(On.V("local", i.title, i.id))
    }
}
/** Обложка ▶ у альбома/плейлиста: играть сразу, не открывая. */
fun MainActivity.playCollection(i: Ytm.Item) {
    if (i.kind == "radio") { openItem(i); return }
    if (i.kind == "local") { Online.local(i.id)?.let { Online.play(it.items, 0, "🎧 " + it.name, src = listOf(i.id)) }; return }
    Tip.show(this, L.t("Загружаю…"))
    Thread { val r = runCatching { val p = Ytm.page(i.id, i.kind, i.params); p to Ytm.allTracks(p, 300) }
        val src = listOf(i.id, i.playlistId)
        runOnUiThread { r.onSuccess { (p, ts) -> if (ts.isEmpty()) { if (p.shuffleId.isNotEmpty() || p.radioId.isNotEmpty()) Online.playRadio("", p.shuffleId.ifEmpty { p.radioId }, null, i.title, src = src) else Tip.show(this, L.t("Здесь нечего играть")) }
            else Online.play(ts, 0, i.title, src = src + p.playId) }.onFailure { Tip.show(this, L.t("Нет связи с YouTube Music")) } } }.start()
}

/** Меню трека: следующим, в очередь, радио, избранное, исполнитель, альбом. */
fun MainActivity.trackMenu(i: Ytm.Item, ctx: List<Ytm.Item>?, name: String) {
    val pl = Engine.player ?: return
    val acts = ArrayList<Pair<String, () -> Unit>>()
    acts.add(L.t("▶ Играть") to { openItem(i, ctx, name) })
    acts.add(L.t("⏭ Играть следующим") to { pl.playNext(Online.track(i)); Tip.show(this, L.t("Будет следующим")) })
    acts.add(L.t("➕ В конец очереди") to { pl.enqueue(Online.track(i)); Tip.show(this, L.t("Добавлено в очередь")) })
    acts.add(L.t("📻 Радио по треку") to { Online.playRadio(i.id, "", i) })
    acts.add((if (Online.liked(i.id)) L.t("💔 Убрать из избранного") else L.t("♥ В избранное")) to { Tip.show(this, if (Online.like(i)) L.t("В избранном") else L.t("Убрано из избранного")) })
    // подписано, что это: раньше в меню было просто имя («👤 Якщо Ти») — непонятно, что за кнопка
    if (i.artistId.isNotEmpty()) acts.add(L.t("👤 Исполнитель:") + " " + i.artist.substringBefore(',') to { onPush(On.V("page", i.artist.substringBefore(','), i.artistId, "", Ytm.Item("artist", i.artistId, i.artist.substringBefore(',')))) })
    if (i.albumId.isNotEmpty()) acts.add(L.t("💿 Альбом:") + " " + i.album to { onPush(On.V("page", i.album, i.albumId, "", Ytm.Item("album", i.albumId, i.album))) })
    AppAlert(this).setTitle(sp(i.title)).setItems(acts.map { sp(it.first) }.toTypedArray()) { _, w -> acts[w].second() }.show()
}

/** Обложка с закруглением (у исполнителей — круг), под ней заглушка ♪. */
fun MainActivity.netCover(sizeDp: Int, url: String, round: Boolean, px: Int = u.dp(sizeDp)): FrameLayout {
    val f = FrameLayout(this); val r = if (round) u.dp(sizeDp) / 2f else u.dp(if (sizeDp > 80) 12 else 6).toFloat()
    f.background = android.graphics.drawable.GradientDrawable().apply { setColor(C.card2); cornerRadius = r }
    f.addView(u.text("♪", (sizeDp / 3).coerceIn(12, 40), C.mut).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(-1, -1))
    val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
        outlineProvider = object : android.view.ViewOutlineProvider() { override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, r) } } }
    f.addView(iv, FrameLayout.LayoutParams(-1, -1))
    if (url.isNotEmpty()) Img.into(iv, Ytm.sized(url, maxOf(px, 120)), px)
    f.layoutParams = LinearLayout.LayoutParams(u.dp(sizeDp), u.dp(sizeDp)); return f
}

/** Состояние карточки: 0 — не играет, 1 — играет, 2 — в плеере, на паузе. Трек — по текущему треку, альбом/плейлист/радио — по списку
 *  в плеере ([Online.srcState]). */
private fun cardState(i: Ytm.Item): Int { val pl = Engine.player ?: return 0
    if (i.playable) return if (pl.current()?.yt != i.id) 0 else if (pl.playing) 1 else 2
    return Online.srcState(i.id, i.playlistId) }
private fun MainActivity.card(i: Ytm.Item, ctx: List<Ytm.Item>, name: String, w: Int): View {
    val c = u.col(0, 3); c.layoutParams = LinearLayout.LayoutParams(u.dp(w), -2)
    val cov = netCover(w, i.thumb, i.round)
    // рамка «играет» поверх обложки (у исполнителя — круг). Раньше на всех карточках был одинаковый ▶ — не видно, что играет
    val ring = View(this).apply { visibility = View.GONE
        background = android.graphics.drawable.GradientDrawable().apply { if (i.round) shape = android.graphics.drawable.GradientDrawable.OVAL else cornerRadius = u.dp(if (w > 80) 12 else 6).toFloat()
            setStroke(u.dp(3), C.acc); setColor(0x22000000) } }
    cov.addView(ring, FrameLayout.LayoutParams(-1, -1))
    var pb: TextView? = null
    if (i.kind == "album" || i.kind == "playlist" || i.kind == "radio" || i.kind == "local" || i.playable) {
        pb = u.text("", 15, Color.WHITE).apply { gravity = Gravity.CENTER; includeFontPadding = false
            background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(0xCC000000.toInt()); setStroke(u.dp(1), 0x55FFFFFF) }
            Glyph.set(this, "play", u.dp(17).toFloat())
            // этот список уже в плеере — кнопка ставит на паузу / продолжает, а не начинает его заново с первого трека
            setOnClickListener { val pl = Engine.player
                if (cardState(i) != 0 && pl != null) { pl.pause(); markRows() } else if (i.playable || i.kind == "radio") openItem(i, ctx, name) else playCollection(i) } }
        cov.addView(pb, FrameLayout.LayoutParams(u.dp(38), u.dp(38), Gravity.END or Gravity.BOTTOM).apply { setMargins(0, 0, u.dp(7), u.dp(7)) })
    }
    c.addView(cov)
    val tt = u.text(sp(i.title), 14, C.text, true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; if (i.round) gravity = Gravity.CENTER_HORIZONTAL }
    c.addView(tt)
    val st = u.text("", 12, C.acc, true).apply { maxLines = 1; visibility = View.GONE; if (i.round) gravity = Gravity.CENTER_HORIZONTAL }
    c.addView(st)
    if (i.sub.isNotEmpty()) c.addView(u.text(sp(i.sub), 12, C.mut).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; if (i.round) gravity = Gravity.CENTER_HORIZONTAL })
    val upd = { val k = cardState(i)
        ring.visibility = if (k != 0) View.VISIBLE else View.GONE
        tt.setTextColor(if (k != 0) C.acc else C.text)
        st.visibility = if (k != 0) View.VISIBLE else View.GONE; st.text = if (k == 1) L.t("♫ Играет") else "❚❚ " + L.t("На паузе")
        // «❚❚» — текстом: значок ⏸ на кнопке цвета темы рисовался цветной эмодзи-плашкой
        // кнопка одного вида на всех карточках (тёмный круг, белый знак): играет — знак паузы; что играет — видно по рамке и подписи
        pb?.let { b -> Glyph.set(b, if (k == 1) "pause" else "play", 0f) }
        Unit }
    upd(); if (pb != null) On.cards.add(upd)
    c.isClickable = true; c.setOnClickListener { openItem(i, ctx, name) }
    c.setOnLongClickListener { if (i.playable) trackMenu(i, ctx, name); true }
    return c
}

/** Строка «играет» — подсветка и цвет названия. Меняется на месте при смене трека (страница не перестраивается). */
private fun MainActivity.markRow(r: View, t: TextView, on: Boolean) {
    r.background = if (on) android.graphics.drawable.GradientDrawable().apply { setColor((C.acc and 0x00FFFFFF) or 0x33000000); cornerRadius = u.dp(10).toFloat() } else null
    t.setTextColor(if (on) C.acc else C.text); t.typeface = if (on) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
}
/** Трек сменился (тап по другому, ⏭, радио) — подсветка переезжает на него. Раньше строка считалась один раз при постройке страницы:
 *  подсвеченным оставался первый выбранный трек. */
fun MainActivity.markRows() { val cur = Engine.player?.current()?.yt; for (x in On.rows) if (x.r.isAttachedToWindow) markRow(x.r, x.t, x.id == cur)
    for (f in On.cards) runCatching { f() } }
private fun MainActivity.row(i: Ytm.Item, ctx: List<Ytm.Item>, name: String, num: Int = 0): View {
    val pl = Engine.player; val on = pl?.current()?.yt == i.id
    val r = u.row(10); r.setPadding(u.dp(6), u.dp(5), u.dp(2), u.dp(5))
    if (num > 0) r.addView(u.text("$num", 13, C.mut).apply { gravity = Gravity.CENTER; minWidth = u.dp(22) })
    else r.addView(netCover(48, i.thumb, i.round))
    val t = u.col(0, 1)
    val tt = u.text(sp(i.title), 14.5, C.text).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
    t.addView(tt); markRow(r, tt, on); if (i.playable) On.rows.add(On.RowRef(i.id, r, tt))
    val sub = listOf(i.sub, mmss(i.durMs)).filter { it.isNotEmpty() }.joinToString(" · ")
    if (sub.isNotEmpty()) t.addView(u.text(sp(sub), 12, C.mut).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
    r.addView(t, u.lp(0, -2, 1f))
    if (i.id in On.likedIds) r.addView(u.text("♥", 13, C.acc))
    if (i.playable) r.addView(u.text("⋮", 20, C.mut).apply { gravity = Gravity.CENTER; setPadding(u.dp(12), u.dp(6), u.dp(10), u.dp(6)); setOnClickListener { trackMenu(i, ctx, name) } })
    r.isClickable = true; r.setOnClickListener { openItem(i, ctx, name) }
    r.setOnLongClickListener { if (i.playable) trackMenu(i, ctx, name); true }
    return r
}

private fun MainActivity.shelf(s: Ytm.Shelf, n: Int, v: On.V, into: LinearLayout) {
    if (s.items.isEmpty()) return
    val head = u.row(8); head.setPadding(u.dp(2), u.dp(10), 0, u.dp(2))
    if (s.title.isNotEmpty()) head.addView(u.text(sp(s.title), 18, C.text, true).apply { maxLines = 2 }, u.lp(0, -2, 1f)) else head.addView(View(this), u.lp(0, 1, 1f))
    s.more?.let { m -> head.addView(u.text(L.t("Ещё ›"), 13, C.acc).apply { setPadding(u.dp(10), u.dp(6), u.dp(4), u.dp(6)); setOnClickListener { openItem(m, null, s.title) } }) }
    if (s.title.isNotEmpty() || s.more != null) into.addView(head)
    if (!s.list) {
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }; val r = u.row(12, false)
        val w = if (resources.configuration.screenWidthDp / Ui.k > 700) 168 else 144
        for (i in s.items) r.addView(card(i, s.items, s.title, w))
        hs.addView(r); into.addView(hs); return
    }
    val all = v.open.contains(n) || v.kind == "search" && v.filter.isNotEmpty() || v.kind == "likes" || v.kind == "local"
    val shown = if (all) s.items else s.items.take(5)
    for (i in shown) into.addView(row(i, s.items, s.title))
    if (!all && s.items.size > 5) into.addView(u.text(L.t("Показать все") + " (${s.items.size})", 13, C.acc).apply { setPadding(u.dp(8), u.dp(8), u.dp(8), u.dp(8)); setOnClickListener { v.open.add(n); show() } })
}

private fun MainActivity.pageView(v: On.V, d: On.Page, into: LinearLayout) {
    val p = d.page; val it0 = v.item
    val title = p.title.ifEmpty { v.title }; val thumb = p.thumb.ifEmpty { it0?.thumb ?: "" }
    val artist = p.kind == "artist" || it0?.kind == "artist"
    val head = if (isWide()) u.row(16, false) else u.col(0, 10)
    val cov = netCover(if (artist) 140 else 170, thumb, artist, u.dp(if (artist) 140 else 170).coerceAtLeast(400))
    if (!isWide()) (cov.layoutParams as LinearLayout.LayoutParams).gravity = Gravity.CENTER_HORIZONTAL
    head.addView(cov)
    val info = u.col(0, 4)
    info.addView(u.text(sp(title), 22, C.text, true).apply { maxLines = 3; if (!isWide()) gravity = Gravity.CENTER_HORIZONTAL })
    listOf(p.sub, p.second).filter { it.isNotBlank() }.forEach { info.addView(u.text(sp(it), 13, C.mut).apply { maxLines = 2; if (!isWide()) gravity = Gravity.CENTER_HORIZONTAL }) }
    val btns = u.flow(8)
    val ts = d.tracks
    val name = (if (artist) "👤 " else "💿 ") + title
    if (ts.isNotEmpty()) {
        val src = listOf(v.arg, it0?.playlistId ?: "", p.playId)
        // этот альбом/плейлист уже в плеере — первая кнопка ставит на паузу / продолжает (раньше «Играть» начинал его заново с 1-го трека)
        fun lbl(t: TextView) = when (Online.srcState(*src.toTypedArray())) { 1 -> Glyph.lead(t, "pause", L.t("Пауза")); 2 -> Glyph.lead(t, "play", L.t("Продолжить")); else -> Glyph.lead(t, "play", L.t("Играть")) }
        val b0 = u.btn("", true) { val pl = Engine.player; if (Online.srcState(*src.toTypedArray()) != 0 && pl != null) { pl.pause(); markRows() } else playAll(d, name, false, src) }
        lbl(b0); btns.addView(b0); On.cards.add { lbl(b0) }
        btns.addView(u.btn("🔀 " + L.t("Перемешать")) { playAll(d, name, true, src) })
    } else if (p.shuffleId.isNotEmpty()) btns.addView(u.btn("▶ " + L.t("Играть"), true) { Online.playRadio("", p.shuffleId, null, title, src = listOf(v.arg, it0?.playlistId ?: "")) })
    val radio = p.radioId.ifEmpty { p.playId.takeIf { it.isNotEmpty() }?.let { "RDAMPL$it" } ?: "" }
    if (radio.isNotEmpty()) btns.addView(u.btn("📻 " + L.t("Радио")) { Online.playRadio("", radio, null, title); Tip.show(this, L.t("Радио загружается…")) })
    if (it0 != null && !artist) { val s = Online.isSaved(it0.id); btns.addView(u.btn(if (s) "♥" else "♡") { Online.save(Ytm.Item(it0.kind, it0.id, title, p.sub, thumb, it0.playlistId)); show() }) }
    info.addView(btns)
    head.addView(info, if (isWide()) u.lp(0, -2, 1f) else u.lp(-1, -2))
    into.addView(head)
    // описание: свёрнуто — 4 строки, развёрнуто — ВЕСЬ текст (раньше и развёрнутое обрезалось на 300 знаках). Разворачивается на месте, без перестройки страницы
    if (p.desc.isNotEmpty()) {
        val open0 = v.open.contains(-1)
        val dt = u.text(sp(p.desc.trim()), 12.5, C.mut).apply { maxLines = if (open0) Int.MAX_VALUE else 4; ellipsize = if (open0) null else android.text.TextUtils.TruncateAt.END }
        val more = u.text(L.t(if (open0) "Свернуть ▴" else "Читать полностью ▾"), 12.5, C.acc).apply { setPadding(0, u.dp(2), u.dp(12), u.dp(6)) }
        val toggle = { val o = !v.open.contains(-1); if (o) v.open.add(-1) else v.open.remove(-1)
            dt.maxLines = if (o) Int.MAX_VALUE else 4; dt.ellipsize = if (o) null else android.text.TextUtils.TruncateAt.END; more.text = L.t(if (o) "Свернуть ▴" else "Читать полностью ▾") }
        dt.setOnClickListener { toggle() }; more.setOnClickListener { toggle() }
        into.addView(dt)
        // «Читать полностью» — только если текст правда длиннее 4 строк
        dt.post { val l = dt.layout ?: return@post; if (!v.open.contains(-1) && l.lineCount <= 4 && l.getEllipsisCount((l.lineCount - 1).coerceAtLeast(0)) == 0) more.visibility = View.GONE }
        into.addView(more)
    }
    val album = p.kind == "album" || it0?.kind == "album"
    val shownN = if (v.open.contains(-2)) ts.size else minOf(ts.size, 100)
    // первые 30 — сразу, остальные пачками по 20 следующими кадрами; место под них занято заранее, чтобы полки ниже не прыгали
    val slot = u.col(0, 0); into.addView(slot)
    ts.take(minOf(shownN, 30)).forEachIndexed { k, t -> slot.addView(row(t, ts, name, if (album) k + 1 else 0)) }
    val batches = ArrayList<() -> Unit>(); var k0 = 30
    while (k0 < shownN) { val a = k0; val b = minOf(shownN, k0 + 20); batches.add { for (k in a until b) slot.addView(row(ts[k], ts, name, if (album) k + 1 else 0)) }; k0 = b }
    for (f in batches.asReversed()) On.todo.addFirst(f)   // треки — раньше полок ниже, по порядку
    if (shownN < ts.size || d.cont != null) into.addView(u.btn(L.t("Показать ещё")) { v.open.add(-2); if (d.cont != null) moreTracks(v, d) else show() })
    shelvesLazy(p.shelves, 100, v, into, 0)
}
private fun MainActivity.moreTracks(v: On.V, d: On.Page) { val c = d.cont ?: return; d.cont = null
    Thread { val q = runCatching { Ytm.pageMore(c) }.getOrNull(); runOnUiThread { if (q != null) { d.tracks.addAll(q.items.filter { it.playable }); d.cont = q.cont }; if (On.stack.lastOrNull() === v) show() } }.start() }
/** ▶ / 🔀 на странице: играет загруженное сразу, остальное (длинный плейлист) догружается в очередь. */
private fun MainActivity.playAll(d: On.Page, name: String, shuffle: Boolean, src: List<String> = emptyList()) {
    Online.play(d.tracks.toList(), 0, name, shuffle, src)
    val c = d.cont ?: return
    Thread { val rest = ArrayList<Ytm.Item>(); var cc: String? = c; var n = 0
        while (cc != null && n++ < 15 && rest.size < 500) { val q = runCatching { Ytm.pageMore(cc!!) }.getOrNull() ?: break; rest.addAll(q.items.filter { it.playable }); cc = q.cont }
        runOnUiThread { val pl = Engine.player ?: return@runOnUiThread; if (pl.listName == name && rest.isNotEmpty()) pl.appendList(rest.map { Online.track(it) }) } }.start()
}

/** Вход / медиатека аккаунта / кэш. */
private fun MainActivity.libView(v: On.V, into: LinearLayout) {
    val card = u.card()
    if (!YtAuth.on) {
        card.addView(u.text(L.t("Вход через YouTube"), 17, C.text, true))
        card.addView(u.mut(L.t("Подтянутся ваши плейлисты, понравившиеся треки и личная главная YouTube Music. Пароль вводится на странице самого Google; приложению остаются только куки входа — на этом устройстве (не в резервной копии, не на пульте, не на сайте). «Выйти» их стирает.")).apply { visibility = View.VISIBLE })
        card.addView(u.btn("🔑 " + L.t("Войти через YouTube"), true) { ytLogin() })
    } else {
        val r = u.row(10)
        r.addView(netCover(44, YtAuth.photo, true))
        r.addView(u.text(sp(YtAuth.name.ifEmpty { L.t("Вход выполнен") }), 16, C.text, true), u.lp(0, -2, 1f))
        r.addView(u.btn(L.t("Выйти")) { ytLogout(); show() })
        card.addView(r)
    }
    into.addView(card)
    // Spotify — по ссылке, без входа: треки находятся в YouTube Music и сохраняются плейлистом здесь
    val sp0 = u.card(); sp0.addView(u.text(L.t("Импорт из Spotify"), 16, C.text, true))
    sp0.addView(u.mut(L.t("Вставь ссылку на плейлист, альбом, исполнителя или трек Spotify (Поделиться → Копировать ссылку). Названия возьмутся из Spotify, звук — те же треки из YouTube Music. Можно вставить и в поиск.")).apply { visibility = View.VISIBLE })
    val et = EditText(this).apply { hint = "https://open.spotify.com/playlist/…"; setHintTextColor(C.mut); setTextColor(C.text); textSize = 13f * Ui.k; setSingleLine(); background = u.plate(C.card2, 12, C.line); setPadding(u.dp(12), u.dp(8), u.dp(12), u.dp(8)) }
    val r2 = u.row(8); r2.addView(et, u.lp(0, -2, 1f))
    r2.addView(u.btn("📋") { val cb = getSystemService(android.content.ClipboardManager::class.java); cb?.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.let { et.setText(it) } })
    r2.addView(u.btn(L.t("Импорт"), true) { spotifyImport(et.text.toString()) }); sp0.addView(r2)
    Online.locals().takeIf { it.isNotEmpty() }?.let { sp0.addView(u.mut(L.t("Уже импортировано:") + " ${it.size}").apply { visibility = View.VISIBLE }) }
    into.addView(sp0)
    when {
        v.loading && v.data == null -> into.addView(u.mut(L.t("Загружаю…")))
        v.err != null -> { into.addView(u.note(L.t(v.err!!), 2)); into.addView(u.btn(L.t("Повторить")) { v.err = null; v.data = null; show() }) }
        else -> (v.data as? On.Lib)?.shelves?.let { shelvesLazy(it, 0, v, into, 2) }
    }
    // избранное и сохранённое — на устройстве, без входа
    Online.likes().takeIf { it.isNotEmpty() }?.let { shelf(Ytm.Shelf("♥ " + L.t("Избранное (на устройстве)"), it, true, Ytm.Item("likes", "likes", L.t("Все"))), 900, v, into) }
    (Online.locals().map { it.card } + Online.saved()).takeIf { it.isNotEmpty() }?.let { shelf(Ytm.Shelf(L.t("Сохранённые"), it, false), 901, v, into) }
    // кэш: сыгранные треки лежат на устройстве — второй раз без сети
    val cc = u.card(); cc.addView(u.text(L.t("Кэш треков (играют без сети)"), 15, C.text, true))
    cc.addView(u.mut(L.t("Занято:") + " ${YtStream.cacheMb()} " + L.t("МБ") + " / ${YtStream.limitMb} " + L.t("МБ")).apply { visibility = View.VISIBLE })
    val fr = u.flow(6); for (mb in listOf(300, 600, 1000, 2000, 4000)) fr.addView(u.chip(if (mb >= 1000) "${mb / 1000} " + L.t("ГБ") else "$mb " + L.t("МБ"), YtStream.limitMb == mb) { Online.setCacheMb(mb); show() })
    cc.addView(fr); cc.addView(u.btn("🗑 " + L.t("Очистить кэш")) { Thread { YtStream.clearCache(); Img.clear(); runOnUiThread { Tip.show(this, L.t("Кэш очищен")); show() } }.start() })
    cc.addView(u.mut(L.t("Звук: Opus ~160 кбит/с, 48 кГц (лучшее, что отдаёт YouTube без Premium), иначе AAC 128. Идёт через весь движок DSP — эквалайзер, бас, сцена и задержки работают так же, как с файлами.")).apply { visibility = View.VISIBLE })
    into.addView(cc)
    // связь с YouTube: где провайдер замедляет YouTube, начало соединения уходит разрезанным (фильтр не видит имя сайта)
    val nc = u.card(); nc.addView(u.text(L.t("Связь с YouTube"), 15, C.text, true))
    nc.addView(u.mut(L.t("Обход замедления: если провайдер тормозит YouTube, начало защищённого соединения отправляется по частям — звук и обложки грузятся нормально. Шифрование и проверка сайта — как обычно. «Авто» включает сам, если в твоей стране YouTube замедляют или связь с ним обрывалась.")).apply { visibility = View.VISIBLE })
    val nr = u.flow(6)
    for ((m, t) in listOf(0 to "Авто", 1 to "Всегда", 2 to "Выкл")) nr.addView(u.chip(L.t(t), YtNet.mode == m) { Online.setNet(m); show() })
    nc.addView(nr)
    nc.addView(u.mut(L.t("Сейчас:") + " " + L.t(if (YtNet.on()) "обход включён" else "обычное соединение") + (if (YtNet.splits > 0) " · ${YtNet.splits}" else "")).apply { visibility = View.VISIBLE })
    into.addView(nc)
}

@android.annotation.SuppressLint("SetJavaScriptEnabled")
fun MainActivity.ytLogin() {
    val d = android.app.Dialog(this, android.R.style.Theme_DeviceDefault_NoActionBar)
    val col = u.col(0, 0); col.setBackgroundColor(C.bg)
    val bar = u.row(8); bar.setPadding(u.dp(10), u.dp(8), u.dp(10), u.dp(8))
    bar.addView(u.btn("✕") { d.dismiss() }); bar.addView(u.text(L.t("Вход в YouTube"), 16, C.text, true), u.lp(0, -2, 1f))
    col.addView(bar)
    val wv = android.webkit.WebView(this)
    val cm = android.webkit.CookieManager.getInstance(); cm.setAcceptCookie(true); cm.setAcceptThirdPartyCookies(wv, true)
    wv.settings.javaScriptEnabled = true; wv.settings.domStorageEnabled = true
    // встроенное окно без пометки «wv» — иначе Google может не пустить («небезопасный браузер»)
    wv.settings.userAgentString = wv.settings.userAgentString.replace("; wv", "").replace(Regex("Version/[\\d.]+ "), "")
    var done = false
    wv.webViewClient = object : android.webkit.WebViewClient() {
        override fun onPageFinished(v: android.webkit.WebView, url: String?) {
            if (done || url == null || !url.startsWith("https://music.youtube.com")) return
            val ck = cm.getCookie("https://music.youtube.com")
            if (!YtAuth.good(ck)) return
            done = true; cm.flush(); YtAuth.save(this@ytLogin, ck!!); d.dismiss()
            Tip.show(this@ytLogin, L.t("Вход выполнен"))
            Thread { Ytm.account()?.let { (n, ph) -> YtAuth.saveName(this@ytLogin, n, ph) }; runOnUiThread { On.stack.forEach { it.data = null; it.err = null }; show() } }.start()
        }
    }
    col.addView(wv, u.lp(-1, 0, 1f))
    d.setContentView(col); d.setOnDismissListener { runCatching { wv.stopLoading(); wv.destroy() } }; d.show()
    d.window?.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
    wv.loadUrl("https://accounts.google.com/ServiceLogin?ltmpl=music&service=youtube&passive=true&continue=" +
        java.net.URLEncoder.encode("https://www.youtube.com/signin?action_handle_signin=true&next=https%3A%2F%2Fmusic.youtube.com%2F", "UTF-8"))
}
/** Выйти: куки — из приложения и из встроенного окна (только YouTube/Google). */
fun MainActivity.ytLogout() {
    YtAuth.clear(this)
    val cm = android.webkit.CookieManager.getInstance()
    for (u0 in listOf("https://music.youtube.com", "https://www.youtube.com", "https://youtube.com", "https://accounts.google.com", "https://www.google.com", "https://google.com")) {
        val host = java.net.URL(u0).host; val dom = "." + host.split('.').takeLast(2).joinToString(".")
        cm.getCookie(u0)?.split(';')?.map { it.substringBefore('=').trim() }?.filter { it.isNotEmpty() }?.forEach { n ->
            cm.setCookie(u0, "$n=; Max-Age=0; Path=/"); cm.setCookie(u0, "$n=; Max-Age=0; Path=/; Domain=$dom") } }
    cm.flush(); On.stack.forEach { it.data = null; it.err = null }; Tip.show(this, L.t("Вы вышли из YouTube"))
}

/** Полки: первые 3 — сразу (видно при открытии), остальные — в очередь (дорисуются следующими кадрами). */
private fun MainActivity.shelvesLazy(list: List<Ytm.Shelf>, base: Int, v: On.V, into: LinearLayout, first: Int = 3) {
    // своя колонка на этом месте: дорисованное позже встаёт сюда, а не после кнопок ниже («Показать ещё», кэш)
    val box = u.col(0, 6); into.addView(box)
    list.forEachIndexed { k, s -> if (k < first) shelf(s, base + k, v, box) else On.todo.add { shelf(s, base + k, v, box) } }
}
/** Очередь постройки: по ~10 мс за кадр, пока не кончится (или пока страницу не перестроили). В конце — onDone (прокрутка на место). */
private fun MainActivity.runTodo(gen: Int, onDone: () -> Unit) {
    if (gen != On.gen) return
    val t0 = android.os.SystemClock.uptimeMillis()
    while (On.todo.isNotEmpty() && android.os.SystemClock.uptimeMillis() - t0 < 10) { val f = On.todo.removeFirst(); runCatching { f() } }
    if (On.todo.isNotEmpty()) h.post { runTodo(gen, onDone) } else onDone()
}

/** Вкладка «Онлайн» плеера. */
fun MainActivity.onlinePage(pl: Player): View {
    val outer = u.col(0, 0); On.rows.clear(); On.cards.clear(); On.todo.clear(); val myGen = ++On.gen
    On.likedIds = Online.likes().mapTo(HashSet()) { it.id }
    // шапка (заголовок «Плеер», DSP, режимы) — шторкой, как на «Сцене»: едет поверх страницы (страница под ней не двигается и не
    // перестраивается), тянется пальцем, тап по «ручке» — открыть/закрыть, потянуть вниз у верха списка — открыть.
    // Кнопки управления (вкладки, поиск, медиатека) остаются всегда; лёжа — в одну строку.
    val land = resources.configuration.screenHeightDp / Ui.k < 520 || resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val shade = onlineShade(if (Skin.modern) modernTop("Плеер", slim = resources.configuration.screenHeightDp / Ui.k < 600) else topBar("Плеер"))
    val under = u.col(0, 0)
    under.addView(View(this), u.lp(-1, shade.peek))
    val body = u.col(0, 6); body.setPadding(u.dp(14), u.dp(2), u.dp(14), u.dp(4))
    val hdrIn = u.col(0, 6); body.addView(hdrIn)
    if (!land) hdrIn.addView(plTabs())
    val v = On.top()
    // --- поиск ---
    val sr = u.row(8)
    if (On.stack.size > 1) sr.addView(u.btn("←") { onlineBack() })
    val search = EditText(this).apply { hint = L.t("Поиск: трек, исполнитель, альбом"); setText(On.typed ?: if (v.kind == "search") On.query else ""); setHintTextColor(C.mut); setTextColor(C.text); textSize = 14f * Ui.k; setSingleLine()
        background = u.plate(C.card2, 99, C.line); setPadding(u.dp(16), u.dp(9), u.dp(16), u.dp(9)); imeOptions = EditorInfo.IME_ACTION_SEARCH }
    sr.addView(search, u.lp(0, -2, 1f))
    sr.addView(u.btn(if (YtAuth.on) "👤" else "🔑") { if (v.kind != "lib") onPush(On.V("lib", L.t("Медиатека"))) })
    if (land) { val one = u.row(10); one.addView(plTabs()); one.addView(sr, u.lp(0, -2, 1f)); hdrIn.addView(one) } else hdrIn.addView(sr)
    val sugg = u.col(0, 0)
    body.addView(sugg)
    if (On.typed != null) search.post { search.requestFocus(); search.setSelection(search.text.length) }
    fun go(q: String) { val t = q.trim(); if (t.isEmpty()) return; On.typed = null; hideKeys(search)
        if (SpotifyImport.isLink(t)) { spotifyImport(t); return }
        On.query = t
        if (v.kind == "search") { On.stack[On.stack.size - 1] = On.V("search", t, t); show() } else onPush(On.V("search", t, t)) }
    search.setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_SEARCH || a == EditorInfo.IME_ACTION_DONE) { go(search.text.toString()); true } else false }
    // подсказки — по мере набора (без перерисовки всей страницы)
    var gen = 0
    search.addTextChangedListener(object : android.text.TextWatcher {
        override fun afterTextChanged(e: android.text.Editable?) { val q = e?.toString()?.trim() ?: ""; val my = ++gen; On.typed = if (search.hasFocus()) e?.toString() else null
            if (q.length < 2 || !search.hasFocus()) { sugg.removeAllViews(); return }
            h.postDelayed({ if (my != gen) return@postDelayed
                Thread { val l = runCatching { Ytm.suggest(q) }.getOrDefault(emptyList()); runOnUiThread { if (my != gen || !search.hasFocus()) return@runOnUiThread
                    sugg.removeAllViews(); for (s in l.take(6)) sugg.addView(u.text(sp("🔎  $s"), 14, C.text).apply { setPadding(u.dp(14), u.dp(9), u.dp(10), u.dp(9)); setOnClickListener { go(s) } }) } }.start() }, 280) }
        override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}; override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {} })
    // --- содержимое ---
    // список — как страница «Сцены»: потянули вниз у самого верха — выезжает шторка; прокрутка шапку не трогает (раньше шапка
    // пряталась/появлялась по прокрутке и меняла высоту списка — он сам дёргался вверх-вниз)
    val sv = PullScroll(this, u.d).apply { isFillViewport = true; isVerticalScrollBarEnabled = false }
    sv.shade = shade
    val col = u.col(0, 6); col.setPadding(0, u.dp(4), 0, u.dp(16)); sv.addView(col)
    sv.setOnScrollChangeListener { _, _, y, _, _ -> curOnlineY = y; v.scrollY = y }
    when (v.kind) {
        "home" -> {
            val d = v.data as? On.Home
            if (d == null) onLoad(v) { homeData(v.params) }
            if (d != null && d.chips.isNotEmpty()) { val r = u.row(6); r.addView(u.chip(L.t("Всё"), v.params.isEmpty()) { if (v.params.isNotEmpty()) { On.stack[On.stack.size - 1] = On.V("home", "", ""); show() } })
                for ((t, p) in d.chips) r.addView(u.chip(t, v.params == p) { On.stack[On.stack.size - 1] = On.V("home", t, "", p); show() })
                col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(r) }) }
            if (d != null) shelvesLazy(d.shelves, 0, v, col)
        }
        "search" -> {
            val d = v.data as? Ytm.Search
            if (d == null) onLoad(v) { Ytm.search(v.arg, v.filter) }
            if (d != null) {
                val r = u.row(6); r.addView(u.chip(L.t("Всё"), v.filter.isEmpty()) { if (v.filter.isNotEmpty()) { v.filter = ""; v.data = null; show() } })
                val fl = d.filters.ifEmpty { On.lastFilters }; if (d.filters.isNotEmpty()) On.lastFilters = d.filters
                for ((t, p) in fl) r.addView(u.chip(t, v.filter == p) { v.filter = p; v.data = null; v.open.clear(); show() })
                col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(r) })
                if (d.shelves.isEmpty()) col.addView(u.mut(L.t("Ничего не нашлось")))
                shelvesLazy(d.shelves, 0, v, col)
                d.cont?.let { c -> col.addView(u.btn(L.t("Показать ещё")) { Thread { val m = runCatching { Ytm.searchMore(c) }.getOrNull()
                    runOnUiThread { if (m != null) v.data = Ytm.Search(d.shelves.dropLast(1) + listOf(Ytm.Shelf(d.shelves.lastOrNull()?.title ?: "", (d.shelves.lastOrNull()?.items ?: emptyList()) + m.shelves.flatMap { it.items }, true)), d.filters, m.cont); show() } }.start() }) }
            }
        }
        "page" -> {
            val d = v.data as? On.Page
            if (d == null) onLoad(v) { val p = Ytm.page(v.arg, v.item?.kind ?: "", v.params); On.Page(p, p.tracks.filter { it.playable }.toMutableList(), p.cont) }
            if (d != null) pageView(v, d, col)
        }
        "more" -> {
            val d = v.data as? List<*>
            if (d == null) onLoad(v) { Ytm.library(v.arg, v.params) }
            col.addView(u.text(sp(v.title), 20, C.text, true))
            @Suppress("UNCHECKED_CAST") (d as? List<Ytm.Shelf>)?.let { shelvesLazy(it, 0, v, col) }
        }
        "local" -> { val lo = Online.local(v.arg)
            if (lo == null) col.addView(u.mut(L.t("Плейлист удалён"))) else {
                val head = u.row(14); head.addView(netCover(110, lo.thumb, false, 400)); val inf = u.col(0, 4)
                inf.addView(u.text(sp(lo.name), 20, C.text, true).apply { maxLines = 3 }); inf.addView(u.text(sp(lo.sub), 13, C.mut))
                val b = u.flow(8); b.addView(u.btn("▶ " + L.t("Играть"), true) { Online.play(lo.items, 0, "🎧 " + lo.name, src = listOf(lo.id)) }); b.addView(u.btn("🔀 " + L.t("Перемешать")) { Online.play(lo.items, 0, "🎧 " + lo.name, true, listOf(lo.id)) })
                b.addView(u.btn("🗑") { AppAlert(this).setMessage(L.t("Удалить плейлист из приложения?")).setPositiveButton(L.t("Удалить")) { _, _ -> Online.dropLocal(lo.id); onlineBack() }.setNegativeButton(L.t("Отмена"), null).show() })
                inf.addView(b); head.addView(inf, u.lp(0, -2, 1f)); col.addView(head)
                shelf(Ytm.Shelf("", lo.items, true), 0, v, col) } }
        "likes" -> { col.addView(u.text(v.title, 20, C.text, true)); val l = Online.likes()
            if (l.isEmpty()) col.addView(u.mut(L.t("Пока пусто: ⋮ у трека → «♥ В избранное»"))) else {
                val b = u.row(8); b.addView(u.btn("▶ " + L.t("Играть"), true) { Online.play(l, 0, v.title, src = listOf("likes")) }); b.addView(u.btn("🔀 " + L.t("Перемешать")) { Online.play(l, 0, v.title, true, listOf("likes")) }); col.addView(b)
                shelf(Ytm.Shelf("", l, true), 0, v, col) } }
        "lib" -> {
            if (YtAuth.on && v.data == null && v.err == null) onLoad(v) {
                val acc = Ytm.account() ?: throw java.io.IOException("Вход устарел — войдите снова")
                YtAuth.saveName(this, acc.first, acc.second)
                val sh = ArrayList<Ytm.Shelf>()
                sh.add(Ytm.Shelf(L.t("Понравившиеся"), listOf(Ytm.Item("playlist", "VLLM", L.t("Понравившиеся"), L.t("Ваши лайки в YouTube Music"))), false))
                runCatching { sh.addAll(Ytm.library("FEmusic_liked_playlists").map { Ytm.Shelf(it.title.ifEmpty { L.t("Плейлисты") }, it.items.filter { i -> i.kind != "more" }, false) }) }
                runCatching { sh.addAll(Ytm.library("FEmusic_liked_albums").map { Ytm.Shelf(it.title.ifEmpty { L.t("Альбомы") }, it.items, false) }) }
                runCatching { sh.addAll(Ytm.library("FEmusic_history").take(2)) }
                On.Lib(acc.first, acc.second, sh) }
            libView(v, col)
        }
    }
    if (v.loading && v.data == null && v.kind != "lib") col.addView(u.mut(L.t("Загружаю…")).apply { visibility = View.VISIBLE; gravity = Gravity.CENTER; setPadding(0, u.dp(30), 0, 0) })
    v.err?.let { e -> if (v.kind != "lib") { col.addView(u.note(L.t("Нет связи с YouTube Music") + "\n" + e, 2)); col.addView(u.btn(L.t("Повторить")) { v.err = null; v.data = null; show() }) } }
    body.addView(sv, u.lp(-1, 0, 1f))
    sv.post { sv.scrollTo(0, v.scrollY) }
    if (On.todo.isNotEmpty()) sv.post { runTodo(myGen) { if (v.scrollY > sv.scrollY) sv.post { sv.scrollTo(0, v.scrollY) } } }
    under.addView(body, u.lp(-1, 0, 1f))
    val frame = FrameLayout(this); frame.addView(under, FrameLayout.LayoutParams(-1, -1)); frame.addView(shade, FrameLayout.LayoutParams(-1, -1))
    outer.addView(frame, u.lp(-1, 0, 1f))
    outer.addView(miniBar(pl))
    return outer
}

private fun MainActivity.hideKeys(e: EditText) { runCatching { getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(e.windowToken, 0) }; e.clearFocus() }

/** Сейчас играет — полоса внизу: обложка, название, ⏮ ⏯ ⏭; тап — во вкладку «Музыка» (большой плеер и очередь). */
fun MainActivity.miniBar(pl: Player): View {
    val bar = u.row(10); bar.setPadding(u.dp(12), u.dp(8), u.dp(10), u.dp(8)); bar.background = u.plate(C.card, 18, C.line)
    val cov = coverView(46); bar.addView(cov)
    val names = u.col(0, 1); val t1 = u.text("", 14, C.text, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    val t2 = u.text("", 12, C.mut).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    names.addView(t1); names.addView(t2); bar.addView(names, u.lp(0, -2, 1f))
    val prog = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000; progressTintList = android.content.res.ColorStateList.valueOf(C.acc); progressBackgroundTintList = android.content.res.ColorStateList.valueOf(C.line) }
    names.addView(prog, u.lp(-1, u.dp(3)))
    bar.addView(glyphBtn("prev", false) { pl.prev() }); val pp = glyphBtn(if (pl.playing) "pause" else "play", true) { pl.pause() }; bar.addView(pp); bar.addView(glyphBtn("next", false) { pl.next() })
    fun fill() { val t = pl.current(); showCover(cov, t, 46); markRows()
        t1.text = if (t == null) "—" else if (t.test != null) L.t(t.title) else sp(t.title)
        t2.text = sp(listOf(pl.status.takeIf { it.isNotEmpty() } ?: t?.sub ?: "", pl.listName).filter { it.isNotEmpty() }.joinToString(" · "))
        Glyph.set(pp, if (pl.playing) "pause" else "play", 0f) }
    fill()
    names.isClickable = true; names.setOnClickListener { PlUi.tab = "lib"; show() }; cov.setOnClickListener { PlUi.tab = "lib"; show() }
    pl.onChange = { runOnUiThread { fill() } }
    live = { if (pl.durMs > 0) prog.progress = (pl.posMs * 1000 / pl.durMs).toInt().coerceIn(0, 1000); if (pl.status.isNotEmpty()) fill() }
    return LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(u.dp(10), u.dp(4), u.dp(10), u.dp(8)); addView(bar) }
}

/** Импорт из Spotify по ссылке — в фоне, с ходом в подсказке; готово — открывается плейлист. */
fun MainActivity.spotifyImport(link: String) {
    if (!SpotifyImport.isLink(link)) { Tip.show(this, L.t("Это не ссылка Spotify")); return }
    Tip.show(this, L.t("Импорт из Spotify…"))
    var last = 0L
    Thread { val r = runCatching { SpotifyImport.import(link) { d, n -> val t = System.currentTimeMillis(); if (t - last > 1500 || d == n) { last = t; runOnUiThread { Tip.show(this, L.t("Ищу треки в YouTube Music:") + " $d/$n") } } } }
        Online.keep()
        runOnUiThread { r.onSuccess { lo -> Tip.show(this, L.t("Готово:") + " ${lo.name} · ${lo.items.size}"); PlUi.tab = "online"; onPush(On.V("local", lo.name, lo.id)) }
            .onFailure { Tip.show(this, L.t("Импорт не получился:") + " " + L.t(it.message ?: ""), true) } } }.start()
}

/** Шторка «Онлайн»: заголовок «Плеер», DSP и режимы — поверх страницы, как на «Сцене» (тот же Shade: тянуть пальцем, тап по «ручке»). */
private fun MainActivity.onlineShade(top: View): Shade = topShade(top, On.shadeOpen) { On.shadeOpen = it }.also { On.shadeRef = it }
/** Шторка с шапкой страницы (заголовок, DSP, режимы) поверх страницы — как на «Сцене»: тянуть пальцем, тап по «ручке» — открыть/закрыть.
 *  Онлайн-плеер и браузер. open — как была открыта, onState — запомнить. */
fun MainActivity.topShade(top: View, open: Boolean, onState: (Boolean) -> Unit): Shade {
    val head = u.col(0, 6); head.setPadding(0, u.dp(2), 0, u.dp(10)); head.addView(top, LinearLayout.LayoutParams(-1, -2))
    val card = ScrollView(this).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER
        background = ShadeFace(resources, u.d, u.dp(22).toFloat()); clipToOutline = true; addView(head, FrameLayout.LayoutParams(-1, -2)) }
    val peek = u.dp(18)
    val pill = View(this).apply { background = u.bgr((C.mut and 0x00FFFFFF) or 0x99000000.toInt(), 99, 0, 0) }
    val grab = FrameLayout(this).apply { isClickable = true; contentDescription = L.t("Показать или спрятать кнопки сверху")
        addView(pill, FrameLayout.LayoutParams(u.dp(40), u.dp(4), Gravity.CENTER)) }
    val panel = FrameLayout(this).apply { clipChildren = false
        addView(card, FrameLayout.LayoutParams(-1, -2).apply { bottomMargin = peek }); addView(grab, FrameLayout.LayoutParams(-1, peek, Gravity.BOTTOM)) }
    val shade = Shade(this, u.d, peek, panel, card)
    grab.setOnClickListener { shade.settle(!shade.open) }
    shade.setOpenNow(open); shade.onState = onState
    return shade
}
