package app.carsound

import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

// Плеер: вкладки «Музыка / Папки / Онлайн», папки целиком (из памяти и любая папка через проводник), строка «играет список».

/** Состояние вкладок плеера (между перерисовками экрана). */
object PlUi {
    @Volatile var tab = "lib"
    /** Открытая папка во вкладке «Папки» (путь как в MediaStore: Music/Король и Шут), null — список папок. */
    @Volatile var folder: String? = null
    /** Список треков открытой папки — подсветка «играет» обновляется при смене трека (⏭, следующий сам). */
    var refresh: (() -> Unit)? = null
}

/** Вкладки над списком плеера. */
fun MainActivity.plTabs(): View {
    val r = u.row(6); r.setPadding(0, 0, 0, u.dp(2))
    for ((id, t) in listOf("lib" to "🎵 Музыка", "folders" to "📂 Папки", "online" to "🌐 Онлайн"))
        r.addView(u.chip(t, PlUi.tab == id) { if (PlUi.tab != id) { PlUi.tab = id; plFirst = 0; plTop = 0; show() } })
    return android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(r) }
}

/** Играет список (папка, альбом, плейлист, радио) — строка с названием и «✕ Вся музыка». */
fun MainActivity.listBanner(pl: Player): View? {
    if (!pl.listOn) return null
    val r = u.row(8); r.setPadding(u.dp(10), u.dp(6), u.dp(6), u.dp(6)); r.background = u.plate(C.card2, 12, C.line)
    r.addView(u.text("", 13, C.acc, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        Glyph.lead(this, if (pl.playing) "play" else "pause", ""); text = android.text.SpannableString(pl.listName + " · " + pl.order.size) }, u.lp(0, -2, 1f))
    r.addView(u.btn("✕ " + L.t("Вся музыка")) { pl.clearList(); show() })
    return r
}

/** Играет (или на паузе) список этой папки. */
fun folderOn(pl: Player, path: String) = pl.listOn && pl.listName == "📂 " + path.substringAfterLast('/')
/** Папки из памяти (по MediaStore) — путь → треки в порядке имён файлов. */
fun libFolders(pl: Player): List<Pair<String, List<Track>>> =
    pl.queue.filter { it.test == null && it.yt == null && it.folder.isNotEmpty() }.groupBy { it.folder }.toList()
        .sortedWith(compareBy(TrackSort.collator()) { it.first.substringAfterLast('/').lowercase() }).map { (k, v) -> k to v.sortedWith(compareBy(TrackSort.collator()) { it.file.lowercase() }) }

/** Вкладка «Папки»: список папок, внутри — треки и «▶ Играть папку». Возвращает панель на всю высоту. */
fun MainActivity.folderBox(pl: Player, modern: Boolean): View {
    val box = u.col(0, 6)
    val folders = libFolders(pl)
    val open = PlUi.folder?.let { f -> folders.firstOrNull { it.first == f } }
    val head = u.row(8)
    if (open == null) {
        head.addView(u.text(L.t("Папок:") + " ${folders.size}", 13, C.mut), u.lp(0, -2, 1f))
        head.addView(u.btn("📂 " + L.t("Другая папка…")) { pickTree() })
        box.addView(head)
        if (folders.isEmpty()) { box.addView(u.mut(if (!pl.libLoaded) L.t("Ищу музыку…") else L.t("В памяти нет музыки по папкам. «📂 Другая папка…» — выбрать любую (флешка, карта памяти).")), u.lp(-1, -2)); return box }
        val ad = object : BaseAdapter() {
            override fun getCount() = folders.size
            override fun getItem(i: Int) = folders[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, cv: View?, parent: ViewGroup): View {
                val r = (cv as? LinearLayout) ?: LinearLayout(this@folderBox).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(u.dp(10), u.dp(8), u.dp(8), u.dp(8))
                    addView(u.text("📂", 22).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(u.dp(40), -2))
                    val c = u.col(0, 1); c.addView(u.text("", 15, C.text, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }); c.addView(u.text("", 12, C.mut).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE })
                    addView(c, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = u.dp(8) })
                    addView(u.text("", 18, C.acc).apply { gravity = Gravity.CENTER; Glyph.set(this, "play", u.dp(20).toFloat()) }, LinearLayout.LayoutParams(u.dp(48), u.dp(44))) }
                val (path, ts) = folders[i]; val c = r.getChildAt(1) as LinearLayout
                // играет эта папка — видно (раньше у всех папок был одинаковый ▶): ♫, цвет темы, ❚❚ — пауза / продолжить
                val on = folderOn(pl, path)
                (r.getChildAt(0) as TextView).text = if (on) "♫" else "📂"; (r.getChildAt(0) as TextView).setTextColor(C.acc)
                (c.getChildAt(0) as TextView).apply { text = android.text.SpannableString(path.substringAfterLast('/')); setTextColor(if (on) C.acc else C.text) }
                (c.getChildAt(1) as TextView).text = android.text.SpannableString((if (on) (if (pl.playing) L.t("♫ Играет") else "❚❚ " + L.t("На паузе")) + " · " else "") + L.t("треков:") + " ${ts.size} · " + path)
                r.background = if (on) u.bgr((C.acc and 0x00FFFFFF) or 0x26000000, 12) else null
                Glyph.set(r.getChildAt(2) as TextView, if (on && pl.playing) "pause" else "play", 0f)
                // ▶ справа — сразу играть папку (а если она уже играет — пауза / продолжить), тап по строке — открыть
                r.getChildAt(2).setOnClickListener { if (folderOn(pl, path)) { pl.pause(); notifyDataSetChanged() } else { pl.playList(ts, 0, "📂 " + path.substringAfterLast('/')); PlUi.tab = "lib"; show() } }
                return r
            }
        }
        val lv = ListView(this).apply { adapter = ad; divider = if (modern) null else android.graphics.drawable.ColorDrawable(C.line); dividerHeight = if (modern) u.dp(2) else 1
            selector = android.graphics.drawable.ColorDrawable(0); setOnItemClickListener { _, _, i, _ -> PlUi.folder = folders[i].first; plFirst = 0; plTop = 0; show() } }
        PlUi.refresh = { if (lv.isAttachedToWindow) ad.notifyDataSetChanged() }
        box.addView(lv, u.lp(-1, 0, 1f)); return box
    }
    val (path, ts) = open
    head.addView(u.btn("←") { PlUi.folder = null; show() })
    head.addView(u.text(android.text.SpannableString("📂 " + path.substringAfterLast('/')), 15, C.text, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, u.lp(0, -2, 1f))
    box.addView(head)
    val acts = u.row(8)
    // папка уже играет — первая кнопка: пауза / продолжить (а не заново с первого трека)
    acts.addView(u.btn("", true) { if (folderOn(pl, path)) pl.pause() else pl.playList(ts, 0, "📂 " + path.substringAfterLast('/')); show() }.also { b ->
        if (folderOn(pl, path)) Glyph.lead(b, if (pl.playing) "pause" else "play", L.t(if (pl.playing) "Пауза" else "Продолжить")) else Glyph.lead(b, "play", L.t("Играть папку")) })
    acts.addView(u.btn("🔀 " + L.t("Перемешать")) { pl.playList(ts, 0, "📂 " + path.substringAfterLast('/'), shuffleIt = true); show() })
    box.addView(acts)
    val ad = object : BaseAdapter() {
        override fun getCount() = ts.size
        override fun getItem(i: Int) = ts[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, cv: View?, parent: ViewGroup): View {
            val r = (cv as? LinearLayout) ?: trackRow(40).apply { setPadding(u.dp(10), u.dp(6), u.dp(12), u.dp(6)) }
            val qi = pl.queue.indexOf(ts[i]); if (qi >= 0) fillRow(r, pl, qi, 40, modern); return r
        }
    }
    val lv = ListView(this).apply { adapter = ad; divider = if (modern) null else android.graphics.drawable.ColorDrawable(C.line); dividerHeight = if (modern) u.dp(2) else 1
        selector = android.graphics.drawable.ColorDrawable(0); setOnItemClickListener { _, _, i, _ -> pl.playList(ts, i, "📂 " + path.substringAfterLast('/')); ad.notifyDataSetChanged() } }
    PlUi.refresh = { if (lv.isAttachedToWindow) ad.notifyDataSetChanged() }
    box.addView(lv, u.lp(-1, 0, 1f))
    return box
}

/** «📁»: файлы по одному (как раньше) или папку целиком (любую — флешка, карта памяти, «Загрузки»). */
fun MainActivity.addDialog() {
    AppAlert(this).setTitle(L.t("Добавить музыку")).setItems(arrayOf(L.t("🎵 Файлы…"), L.t("📂 Папку целиком…"))) { _, w ->
        if (w == 0) startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), MainActivity.RQ_FILES)
        else pickTree() }.show()
}
fun MainActivity.pickTree() { runCatching { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), MainActivity.RQ_TREE) }.onFailure { Tip.show(this, L.t("Проводник не открылся")) } }

private val AUDIO_EXT = setOf("mp3", "flac", "m4a", "aac", "ogg", "opus", "wav", "wma", "ape", "alac", "aiff", "aif", "mka", "webm", "3gp", "amr", "mp4", "dsf", "wv")
/** Папка из проводника: все звуковые файлы внутри (и во вложенных папках) — по пути и имени, играют списком. */
fun MainActivity.addTree(tree: Uri) {
    val pl = Engine.player ?: return
    runCatching { contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    Tip.show(this, L.t("Читаю папку…"))
    Thread {
        val out = ArrayList<Triple<Uri, String, String>>()   // файл, имя, папка
        fun walk(docId: String, path: String, depth: Int) {
            if (depth > 6 || out.size >= 3000) return
            val ch = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            val kids = ArrayList<Triple<String, String, String>>()
            runCatching { contentResolver.query(ch, arrayOf(android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID, android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)?.use { c -> while (c.moveToNext()) kids.add(Triple(c.getString(0) ?: "", c.getString(1) ?: "", c.getString(2) ?: "")) } }
            for ((id, name, mime) in kids.sortedWith(compareBy(TrackSort.collator()) { it.second.lowercase() })) {
                if (mime == android.provider.DocumentsContract.Document.MIME_TYPE_DIR) walk(id, "$path/$name", depth + 1)
                else if (mime.startsWith("audio/") || name.substringAfterLast('.', "").lowercase() in AUDIO_EXT) out.add(Triple(android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, id), name, path))
            }
        }
        val root = runCatching { android.provider.DocumentsContract.getTreeDocumentId(tree) }.getOrNull()
        val rootName = root?.substringAfterLast(':')?.substringAfterLast('/')?.ifEmpty { root.substringBefore(':') } ?: "Папка"
        if (root != null) walk(root, rootName, 0)
        // файлы — по порядку: сначала сама папка, потом вложенные (как в проводнике)
        val ts = out.map { (u0, n, f) -> Library.one(this, u0, n, f) }; TrackName.release(); runCatching { TrackSort.prep(ts) }
        runOnUiThread {
            if (ts.isEmpty()) { Tip.show(this, L.t("В папке нет музыки")); return@runOnUiThread }
            pl.playList(ts, 0, "📂 $rootName"); PlUi.tab = "lib"; Tip.show(this, L.t("Играет папка:") + " $rootName · ${ts.size}"); show() }
    }.start()
}
