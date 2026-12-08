package app.carsound

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import android.widget.*
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.roundToInt
import app.carsound.MainActivity.Companion.RQ_PROJ
import app.carsound.MainActivity.Companion.RQ_FILES
import app.carsound.MainActivity.Companion.RQ_WEBFILE
import app.carsound.MainActivity.Companion.RQ_AUTOEQ
import app.carsound.MainActivity.Companion.RQ_ROOM
import app.carsound.MainActivity.Companion.RQ_IMPORT
import app.carsound.MainActivity.Companion.RQ_BK_SAVE
import app.carsound.MainActivity.Companion.RQ_BK_LOAD
import app.carsound.MainActivity.Companion.SITE

// Встроенный плеер и браузер.
// Функции экрана — расширения MainActivity (состояние экрана — в MainActivity.kt).

    fun MainActivity.keepListPos(lv: ListView) {
        // старый список ещё на экране (новая страница собирается под ним) — берём, где он стоит прямо сейчас
        plList?.takeIf { it !== lv && it.childCount > 0 }?.let { o -> plFirst = o.firstVisiblePosition; plTop = o.getChildAt(0).top - o.paddingTop }
        plList = lv; plFling = false
        val f0 = plFirst; val t0 = plTop; var restoring = f0 > 0 || t0 != 0
        fun put() { val n = lv.adapter?.count ?: 0; if (n > 0) lv.setSelectionFromTop(f0.coerceAtMost(n - 1), t0) }
        if (restoring) {
            put()
            // первая раскладка ListView сбрасывает выбор в начало — ставим ещё раз сразу после неё (старая страница пока закрывает новую)
            lv.viewTreeObserver.addOnGlobalLayoutListener(object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    if (lv.childCount == 0) return
                    runCatching { lv.viewTreeObserver.removeOnGlobalLayoutListener(this) }
                    if (lv.firstVisiblePosition != f0.coerceAtMost(maxOf(0, (lv.adapter?.count ?: 1) - 1))) put()
                    restoring = false
                }
            })
        }
        lv.setOnScrollListener(object : android.widget.AbsListView.OnScrollListener {
            // пока список летит после броска — перерисовку страницы откладываем (иначе бросок обрывается), догоняем, когда он встал
            override fun onScrollStateChanged(v: android.widget.AbsListView?, st: Int) {
                plFling = st != android.widget.AbsListView.OnScrollListener.SCROLL_STATE_IDLE
                if (!plFling && showWait && !fingerDown) { showWait = false; h.post { show() } }
            }
            override fun onScroll(v: android.widget.AbsListView, first: Int, vis: Int, total: Int) {
                if (v.childCount == 0 || restoring) return
                plFirst = first; plTop = v.getChildAt(0).top - v.paddingTop
            }
        })
    }
    fun MainActivity.scanLibrary(force: Boolean = false) {
        val pl = Engine.player ?: return
        if (checkSelfPermission(Library.perm()) != PackageManager.PERMISSION_GRANTED) { requestPermissions(arrayOf(Library.perm()), 2); return }
        if (pl.libLoaded && !force) return
        Thread { val l = Library.scan(this); runOnUiThread { pl.loadLibrary(l); if (page == "player") show(); Tip.show(this, L.t("Музыка из памяти: ${l.size}")) } }.start()
    }

    // ---------- общие части плеера: обложка, кнопки «случайно/повтор», сортировка, таймер сна, строка списка ----------
    /** Обложка: картинка из файла; нет — заглушка ♪ (у тест-сигналов ∿). */
    fun MainActivity.coverView(sizeDp: Int): FrameLayout {
        val f = FrameLayout(this); val rad = u.dp(if (Skin.glass) 14 else 10).toFloat()
        val ph = TextView(this).apply { text = "♪"; gravity = Gravity.CENTER; setTextColor(C.mut); textSize = sizeDp * 0.36f * Ui.k; includeFontPadding = false
            background = android.graphics.drawable.GradientDrawable().apply { setColor(if (Skin.glass) 0x22FFFFFF else C.card2); cornerRadius = rad } }
        val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; visibility = View.GONE; clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() { override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, rad) } } }
        f.addView(ph, FrameLayout.LayoutParams(-1, -1)); f.addView(iv, FrameLayout.LayoutParams(-1, -1))
        f.layoutParams = LinearLayout.LayoutParams(u.dp(sizeDp), u.dp(sizeDp)); return f
    }
    /** Подсказка поиска: целиком, если влезает (магнитола, планшет); в узком поле (телефон: рядом четыре кнопки) — коротко,
     *  а не обрезанное «Поиск: исполни». Подбирается по ширине поля при каждой раскладке — и в любом языке. */
    fun MainActivity.fitHint(e: EditText, full: String, short: String) {
        e.addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ ->
            val w = r - l - e.compoundPaddingLeft - e.compoundPaddingRight
            val want = if (w > 0 && e.paint.measureText(full) > w) short else full
            if (e.hint?.toString() != want) e.post { if (e.hint?.toString() != want) e.hint = want } } }
    fun MainActivity.showCover(f: FrameLayout, t: Track?, sizeDp: Int) {
        val ph = f.getChildAt(0) as TextView; val iv = f.getChildAt(1) as ImageView
        ph.text = if (t?.test != null) "∿" else "♪"
        val key = t?.uri?.toString(); iv.tag = key; val px = u.dp(sizeDp).coerceIn(48, 512)
        val b = Art.get(this, t, px) { bm -> if (iv.tag == key && bm != null) { iv.setImageBitmap(bm); iv.visibility = View.VISIBLE } }
        if (b != null) { iv.setImageBitmap(b); iv.visibility = View.VISIBLE } else { iv.setImageDrawable(null); iv.visibility = View.GONE }
    }
    private val SORTS = listOf(Triple("title", true, "Название: А → Я"), Triple("title", false, "Название: Я → А"), Triple("artist", true, "Исполнитель: А → Я"), Triple("artist", false, "Исполнитель: Я → А"),
        Triple("added", false, "Сначала новые"), Triple("added", true, "Сначала старые"), Triple("dur", true, "Сначала короткие"), Triple("dur", false, "Сначала длинные"), Triple("file", true, "Имя файла: А → Я"), Triple("file", false, "Имя файла: Я → А"))
    fun sortName(pl: Player) = L.t(SORTS.firstOrNull { it.first == pl.sortBy && it.second == pl.sortAsc }?.third ?: "Название: А → Я")
    fun MainActivity.sortDialog(pl: Player) {
        val items = SORTS.map { (if (it.first == pl.sortBy && it.second == pl.sortAsc) "✓ " else "") + L.t(it.third) }.toTypedArray()
        AppAlert(this).setTitle(L.t("Сортировка")).setItems(items) { _, i -> val o = SORTS[i]; plFirst = 0; plTop = 0; pl.setSort(o.first, o.second); show() }.setNegativeButton(L.t("Отмена"), null).show()
    }
    fun sleepLeft(pl: Player): String = when { pl.sleepEnd -> L.t("после трека"); pl.sleepAt > 0 -> { val m = ((pl.sleepAt - android.os.SystemClock.elapsedRealtime()) / 60000 + 1).coerceAtLeast(1); "$m " + L.t("мин") }; else -> "" }
    fun MainActivity.sleepDialog(pl: Player) {
        val mins = listOf(0, 15, 30, 45, 60, 90, 120, -1)
        val items = mins.map { m -> when (m) { 0 -> L.t("Выключить"); -1 -> L.t("После этого трека"); else -> L.t("Через") + " $m " + L.t("мин") } }.toTypedArray()
        AppAlert(this).setTitle(L.t("Таймер сна") + (sleepLeft(pl).takeIf { it.isNotEmpty() }?.let { " · $it" } ?: "")).setItems(items) { _, i -> pl.sleep(mins[i]); show() }.setNegativeButton(L.t("Отмена"), null).show()
    }
    /** Кнопка-кружок: включена — цвет акцента. */
    /** Круглая кнопка-переключатель плеера (перемешать, повтор): рисованный знак ([Glyph]) — не эмодзи 🔀 🔁. */
    fun MainActivity.toggleCircle(kind: String, size: Int, on: Boolean, f: () -> Unit) = TT(this).apply { textSize = 16f * Ui.k; gravity = Gravity.CENTER; includeFontPadding = false
        setTextColor(if (on) C.acc else C.mut); alpha = if (on) 1f else 0.75f; Glyph.set(this, kind, u.dp(size * 0.5f).toFloat())
        background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(if (on) (C.acc and 0x00FFFFFF) or 0x2E000000 else 0); setStroke(u.dp(1), if (on) C.acc else C.line) }
        layoutParams = LinearLayout.LayoutParams(u.dp(size), u.dp(size)); setOnClickListener { f() } }
    fun repeatTxt(pl: Player) = if (pl.repeat == 2) "repeat1" else "repeat"
    /** Кнопка плеера в ряду (⏮ ▶/❚❚ ⏭): рисованный знак, ширина как у кнопки с текстом. */
    fun MainActivity.glyphBtn(kind: String, primary: Boolean, f: () -> Unit): TT = u.btn("", primary) { f() }.apply { minWidth = u.dp(52); Glyph.set(this, kind, u.dp(20).toFloat()) }
    fun modesLine(pl: Player): String = listOfNotNull(if (pl.shuffle) L.t("случайно") else null, when (pl.repeat) { 1 -> L.t("повтор всех"); 2 -> L.t("повтор трека"); else -> null },
        sleepLeft(pl).takeIf { it.isNotEmpty() }?.let { L.t("сон") + " " + it }).joinToString(" · ")
    /** Тест-сигналы сверху (как раньше), дальше музыка в порядке сортировки; поиск — по названию, исполнителю, альбому и имени файла. */
    fun plShown(pl: Player, f: String): List<Int> {
        // играет список (папка, альбом, радио) — только он, без тест-сигналов
        val base = if (pl.listOn) pl.order.toList() else pl.queue.indices.filter { pl.queue[it].test != null } + pl.order.toList()
        if (f.isEmpty()) return base
        return base.filter { val t = pl.queue[it]; t.title.lowercase().contains(f) || t.sub.lowercase().contains(f) || t.album.lowercase().contains(f) || t.file.lowercase().contains(f) }
    }
    fun MainActivity.trackRow(cover: Int): LinearLayout { val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        r.addView(coverView(cover)); val c = u.col(0, 1); c.addView(u.text("", 14.5)); c.addView(u.text("", 12, C.mut))
        r.addView(c, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = u.dp(10) }); return r }
    fun MainActivity.fillRow(r: LinearLayout, pl: Player, idx: Int, cover: Int, modern: Boolean) {
        val t = pl.queue[idx]; val on = idx == pl.index
        showCover(r.getChildAt(0) as FrameLayout, t, cover)
        val c = r.getChildAt(1) as LinearLayout
        // названия треков — как в файле/тегах: не переводятся (SpannableString — L.t не трогает)
        (c.getChildAt(0) as TextView).apply { text = if (t.test != null) L.t(t.title) else android.text.SpannableString(t.title); maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(if (modern) (if (on || t.test == null) C.text else C.mut) else if (on) C.acc else if (t.test != null) C.yel else C.text); typeface = if (on) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT }
        (c.getChildAt(1) as TextView).apply { val s2 = listOf(if (on) L.t("играет") else "", t.sub, if (t.dur > 0) "${t.dur / 60000}:${String.format("%02d", (t.dur / 1000) % 60)}" else "").filter { it.isNotEmpty() }.joinToString(" · ")
            text = android.text.SpannableString(s2); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setTextColor(if (on) C.acc else C.mut); visibility = if (s2.isEmpty()) View.GONE else View.VISIBLE }
    }

    /** Плеер в темах по макету: карточка «сейчас играет» с обложкой и крупными круглыми кнопками, поиск и список в стеклянной панели; на широком экране — в две колонки. */
    fun MainActivity.playerModern(pl: Player): View {
        val wide = isWide(); val outer = u.col(0, 0); outer.addView(modernTop("Плеер", slim = resources.configuration.screenHeightDp / Ui.k < 600))
        fun raw(t: Track?, s: String?): CharSequence = if (t == null || s == null) "—" else if (t.test != null) L.t(s) else android.text.SpannableString(s)
        // крупные кнопки плеера — рисованные знаки одного вида ([Glyph]): раньше «⏸» был эмодзи-плашкой, «▶» — простым знаком
        fun circle(kind: String, size: Int, main: Boolean, f: () -> Unit) = TT(this).apply { textSize = (if (main) 24f else 18f) * Ui.k; gravity = Gravity.CENTER; setTextColor(if (main) Skin.onColor(C.acc) else C.text); includeFontPadding = false
            Glyph.set(this, kind, u.dp(size * (if (main) 0.46f else 0.42f)).toFloat())
            background = if (main && Skin.glass) android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(C.acc, C.acc2)).apply { shape = android.graphics.drawable.GradientDrawable.OVAL }
                else android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(if (main) C.acc else if (Skin.glass) 0x22FFFFFF else C.card2); setStroke(u.dp(1), if (main) C.acc else if (Skin.glass) 0x33FFFFFF else C.line) }
            layoutParams = LinearLayout.LayoutParams(u.dp(size), u.dp(size)); setOnClickListener { f() } }
        // --- сейчас играет: обложка, название крупно, исполнитель и альбом мельче ---
        val now = u.col(0, 6).apply { background = u.plate(C.card, 22, C.line); setPadding(u.dp(18), u.dp(14), u.dp(18), u.dp(14)) }
        now.addView(capLabel("Сейчас играет", C.mut, 11.5))
        val cvSize = if (wide) 96 else 76
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val cover = coverView(cvSize); head.addView(cover)
        val names = u.col(0, 2)
        val title = u.text(raw(pl.current(), pl.current()?.title), if (wide) 19 else 20, C.text, true).apply { maxLines = if (wide) 3 else 2; ellipsize = android.text.TextUtils.TruncateAt.END }
        val sub = u.text("", 14, C.mut).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        val alb = u.text("", 12, C.mut).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; alpha = 0.8f }
        names.addView(title); names.addView(sub); names.addView(alb); head.addView(names, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = u.dp(14) })
        now.addView(head)
        fun showNow() { val t = pl.current(); showCover(cover, t, cvSize); title.text = raw(t, t?.title); sub.text = raw(t, t?.sub ?: ""); sub.visibility = if (t?.sub.isNullOrEmpty()) View.GONE else View.VISIBLE
            alb.text = android.text.SpannableString(t?.album ?: ""); alb.visibility = if (t?.album.isNullOrEmpty()) View.GONE else View.VISIBLE }
        showNow()
        val seek = SeekBar(this).apply { max = 1000; progressTintList = android.content.res.ColorStateList.valueOf(C.acc); thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE); progressBackgroundTintList = android.content.res.ColorStateList.valueOf(C.line)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener { override fun onProgressChanged(s: SeekBar?, v: Int, f: Boolean) {}; override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) { if (pl.durMs > 0) pl.seek(pl.durMs * (s?.progress ?: 0) / 1000) } }) }
        now.addView(seek)
        val tm = u.row(6); val posL = u.text("0:00", 12, C.mut); val posR = u.text("", 12, C.mut); tm.addView(posL, u.lp(0, -2, 1f)); tm.addView(posR); now.addView(tm)
        val ctl = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, u.dp(4), 0, u.dp(2)) }
        // ряд кнопок — по ширине карточки: на магнитоле лёжа карточка «сейчас играет» — 40 % ширины, и кнопка повтора обрезалась справа
        val cw = resources.configuration.screenWidthDp / Ui.k; val room = if (wide) (cw - 130f) * 0.40f - 30f else cw - 64f
        val f = (room / 306f).coerceIn(0.62f, 1f); fun z(x: Int) = (x * f).toInt()
        val pp = circle(if (pl.playing) "pause" else "play", z(if (wide) 62 else 66), true) { pl.pause() }
        val shufB = toggleCircle("shuffle", z(40), pl.shuffle) { pl.setShuffle(!pl.shuffle); show() }
        val repB = toggleCircle(repeatTxt(pl), z(40), pl.repeat != 0) { pl.cycleRepeat(); show() }
        fun gap(w: Int) = View(this).also { it.layoutParams = LinearLayout.LayoutParams(u.dp(z(w)), 1) }
        ctl.addView(shufB); ctl.addView(gap(14)); ctl.addView(circle("prev", z(50), false) { pl.prev() }); ctl.addView(gap(18)); ctl.addView(pp); ctl.addView(gap(18)); ctl.addView(circle("next", z(50), false) { pl.next() }); ctl.addView(gap(14)); ctl.addView(repB)
        now.addView(ctl)
        val modes = u.text(modesLine(pl), 11.5, C.acc).apply { gravity = Gravity.CENTER; visibility = if (text.isEmpty()) View.GONE else View.VISIBLE }
        now.addView(modes)
        val meters = MeterView(this); val info = u.text("", 11.5, C.mut)
        if (wide) { now.addView(View(this), u.lp(-1, 0, 1f)); now.addView(capLabel("Уровни каналов", C.mut, 11)); now.addView(meters, u.lp(-1, u.dp(54))) }
        now.addView(info)
        // --- поиск, сортировка, таймер сна и список ---
        val tools = u.row(8)
        val search = EditText(this).apply { hint = L.t("Поиск: исполнитель, трек"); setText(filter); setHintTextColor(C.mut); setTextColor(C.text); textSize = 14f * Ui.k; setSingleLine(); background = u.plate(C.card2, 99, C.line); setPadding(u.dp(16), u.dp(9), u.dp(16), u.dp(9)) }
        tools.addView(search, u.lp(0, -2, 1f)); fitHint(search, L.t("Поиск: исполнитель, трек"), L.t("Поиск")); tools.addView(u.btn("⇅") { sortDialog(pl) }); tools.addView(u.btn(if (pl.sleepAt > 0 || pl.sleepEnd) "🌙 " + sleepLeft(pl) else "🌙") { sleepDialog(pl) })
        tools.addView(u.btn("⟳") { scanLibrary(true) })
        tools.addView(u.btn("📁") { addDialog() })
        val cnt = u.text("", 12, C.mut).apply { maxLines = 2; val mx = textSize.toInt().coerceAtLeast(8); setAutoSizeTextTypeUniformWithConfiguration(maxOf(6, (mx * 0.6f).toInt()), mx, 1, android.util.TypedValue.COMPLEX_UNIT_PX) }
        var shown = plShown(pl, "")
        val ad = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(i: Int) = pl.queue[shown[i]]
            override fun getItemId(i: Int) = shown[i].toLong()
            override fun getView(i: Int, cv: View?, parent: ViewGroup): View {
                val r = (cv as? LinearLayout) ?: trackRow(44).apply { setPadding(u.dp(10), u.dp(7), u.dp(12), u.dp(7)) }
                val idx = shown[i]; val on = idx == pl.index
                r.background = if (on) android.graphics.drawable.GradientDrawable().apply { setColor((C.acc and 0x00FFFFFF) or 0x33000000); cornerRadius = u.dp(if (Skin.glass) 14 else 8).toFloat() } else null
                fillRow(r, pl, idx, 44, true); return r
            }
        }
        val lv = ListView(this).apply { adapter = ad; divider = null; dividerHeight = u.dp(2); isVerticalScrollBarEnabled = false; selector = android.graphics.drawable.ColorDrawable(0); cacheColorHint = 0
            setOnItemClickListener { _, _, i, _ -> pl.pick(shown[i]); ad.notifyDataSetChanged() } }
        fun refilter() { val f = filter.trim().lowercase(); shown = plShown(pl, f)
            cnt.text = if (!pl.libLoaded && checkSelfPermission(Library.perm()) != PackageManager.PERMISSION_GRANTED) L.t("Разреши доступ к музыке — загружу всё из памяти сам") else L.t("Треков:") + " ${pl.order.size}" + (if (f.isNotEmpty()) " · " + L.t("найдено") + " ${shown.size}" else "") + " · " + sortName(pl)
            ad.notifyDataSetChanged() }
        search.addTextChangedListener(object : android.text.TextWatcher { override fun afterTextChanged(e: android.text.Editable?) { val nf = e?.toString() ?: ""; if (nf != filter) { plFirst = 0; plTop = 0 }; filter = nf; refilter() }; override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}; override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {} })
        refilter(); keepListPos(lv)
        val listBox = u.col(0, 6).apply { background = u.plate(C.card, 22, C.line); setPadding(u.dp(10), u.dp(10), u.dp(10), u.dp(8)) }
        listBox.addView(plTabs())
        if (PlUi.tab == "folders") listBox.addView(folderBox(pl, true), u.lp(-1, 0, 1f))
        else { listBanner(pl)?.let { listBox.addView(it) }; listBox.addView(tools); listBox.addView(cnt.apply { setPadding(u.dp(6), 0, 0, 0) }); listBox.addView(lv, u.lp(-1, 0, 1f)) }
        if (wide) { val body = u.row(12, false); body.setPadding(u.dp(16), u.dp(6), u.dp(16), u.dp(12)); body.addView(now, u.lp(0, -1, 0.40f)); body.addView(listBox, u.lp(0, -1, 0.60f)); outer.addView(body, u.lp(-1, 0, 1f)) }
        else { val body = u.col(0, 10); body.setPadding(u.dp(16), u.dp(6), u.dp(16), u.dp(8)); body.addView(now); body.addView(listBox, u.lp(-1, 0, 1f)); outer.addView(body, u.lp(-1, 0, 1f)) }
        fun mmss(ms: Long) = "${ms / 60000}:${String.format("%02d", (ms / 1000) % 60)}"
        pl.onChange = { runOnUiThread { showNow(); Glyph.set(pp, if (pl.playing) "pause" else "play", 0f); modes.text = modesLine(pl); modes.visibility = if (modes.text.isEmpty()) View.GONE else View.VISIBLE; refilter(); PlUi.refresh?.invoke() } }
        live = { posL.text = mmss(pl.posMs); posR.text = if (pl.durMs > 0) mmss(pl.durMs) else ""
            info.text = L.t("пик") + String.format(" %.1f ", Procs.peak) + L.t("дБ") + " · " + (Out.realOutput(this)?.productName?.toString() ?: "")
            if (pl.sleepAt > 0) { modes.text = modesLine(pl) }
            if (wide) { meters.levels = Procs.chLev; meters.invalidate() }
            if (pl.durMs > 0) seek.progress = (pl.posMs * 1000 / pl.durMs).toInt().coerceIn(0, 1000) }
        return outer
    }
    fun MainActivity.playerPage(): View {
        val pl = Engine.player!!
        if (!pl.libLoaded) scanLibrary()
        if (PlUi.tab == "online") return onlinePage(pl)
        if (Skin.modern) return playerModern(pl)
        val outer = u.col(0, 0); outer.addView(topBar("Плеер"))
        val col = u.col(0, 8); col.setPadding(u.dp(14), u.dp(10), u.dp(14), u.dp(6))
        // панель управления закреплена внизу (над нижними кнопками на телефоне), список листается отдельно
        val now = u.col(0, 4); now.setBackgroundColor(C.bg2); now.setPadding(u.dp(14), u.dp(8), u.dp(14), u.dp(8))
        // названия треков — как в тегах/файле: не переводятся и не обрезаются
        fun raw(t: Track?, s: String?): CharSequence = if (t == null || s == null) "—" else if (t.test != null) s else android.text.SpannableString(s)
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val cover = coverView(56); head.addView(cover)
        val names = u.col(0, 1)
        val title = u.text(raw(pl.current(), pl.current()?.title), 16, C.text, true).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END }
        val sub = u.mut("").apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }; val pos = u.mut("", 11.5)
        names.addView(title); names.addView(sub); head.addView(names, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = u.dp(12) })
        now.addView(head)
        fun showNow() { val t = pl.current(); showCover(cover, t, 56); title.text = raw(t, t?.title)
            sub.text = raw(t, listOf(t?.sub ?: "", t?.album ?: "").filter { it.isNotEmpty() }.joinToString(" · ")) }
        showNow()
        val seek = SeekBar(this).apply { max = 1000; progressTintList = android.content.res.ColorStateList.valueOf(C.acc); thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener { override fun onProgressChanged(s: SeekBar?, v: Int, f: Boolean) {}; override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) { if (pl.durMs > 0) pl.seek(pl.durMs * (s?.progress ?: 0) / 1000) } }) }
        now.addView(seek); now.addView(pos)
        val ctl = u.row(10); ctl.gravity = Gravity.CENTER
        ctl.addView(toggleCircle("shuffle", 38, pl.shuffle) { pl.setShuffle(!pl.shuffle); show() })
        ctl.addView(glyphBtn("prev", false) { pl.prev() }); val pp = glyphBtn(if (pl.playing) "pause" else "play", true) { pl.pause() }; ctl.addView(pp); ctl.addView(glyphBtn("next", false) { pl.next() })
        ctl.addView(toggleCircle(repeatTxt(pl), 38, pl.repeat != 0) { pl.cycleRepeat(); show() })
        now.addView(ctl)
        val tools = u.row(8)
        val search = EditText(this).apply { hint = L.t("Поиск: исполнитель, трек"); setText(filter); setHintTextColor(C.mut); setTextColor(C.text); textSize = 14f * Ui.k; setSingleLine(); background = u.bgr(C.card, 10); setPadding(u.dp(12), u.dp(8), u.dp(12), u.dp(8)) }
        tools.addView(search, u.lp(0, -2, 1f)); fitHint(search, L.t("Поиск: исполнитель, трек"), L.t("Поиск"))
        tools.addView(u.btn("⇅") { sortDialog(pl) }); tools.addView(u.btn(if (pl.sleepAt > 0 || pl.sleepEnd) "🌙 " + sleepLeft(pl) else "🌙") { sleepDialog(pl) })
        tools.addView(u.btn("⟳") { scanLibrary(true) })
        tools.addView(u.btn("📁") { addDialog() })
        col.addView(plTabs())
        val folders = PlUi.tab == "folders"
        if (!folders) { listBanner(pl)?.let { col.addView(it) }; col.addView(tools) }
        val cnt = u.mut(""); if (!folders) col.addView(cnt)
        outer.addView(col)
        // список — ListView: тысячи треков без тормозов
        var shown = plShown(pl, "")
        val ad = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(i: Int) = pl.queue[shown[i]]
            override fun getItemId(i: Int) = shown[i].toLong()
            override fun getView(i: Int, cv: View?, parent: ViewGroup): View {
                val r = (cv as? LinearLayout) ?: trackRow(40).apply { setPadding(u.dp(14), u.dp(7), u.dp(14), u.dp(7)) }
                fillRow(r, pl, shown[i], 40, false); return r
            }
        }
        val lv = ListView(this).apply { adapter = ad; divider = android.graphics.drawable.ColorDrawable(C.line); dividerHeight = 1; setOnItemClickListener { _, _, i, _ -> pl.pick(shown[i]); ad.notifyDataSetChanged() } }
        fun refilter() { val f = filter.trim().lowercase(); shown = plShown(pl, f)
            cnt.text = if (!pl.libLoaded && checkSelfPermission(Library.perm()) != PackageManager.PERMISSION_GRANTED) "Разреши доступ к музыке — загружу всё из памяти сам" else "Треков: ${pl.order.size} · ${sortName(pl)}" + modesLine(pl).let { if (it.isEmpty()) "" else " · $it" } + " · тест-сигналы сверху · звук всегда через полный движок (EQ, компрессор, лимитер${if (P.sceneOn) ", матрица" else ""})"
            ad.notifyDataSetChanged() }
        search.addTextChangedListener(object : android.text.TextWatcher { override fun afterTextChanged(e: android.text.Editable?) { val nf = e?.toString() ?: ""; if (nf != filter) { plFirst = 0; plTop = 0 }; filter = nf; refilter() }; override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}; override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {} })
        refilter(); keepListPos(lv)
        if (folders) outer.addView(folderBox(pl, false).apply { setPadding(u.dp(14), 0, u.dp(14), u.dp(4)) }, u.lp(-1, 0, 1f)) else outer.addView(lv, u.lp(-1, 0, 1f))
        outer.addView(View(this).apply { setBackgroundColor(C.line) }, u.lp(-1, u.dp(1)))
        outer.addView(now)
        pl.onChange = { runOnUiThread { showNow(); Glyph.set(pp, if (pl.playing) "pause" else "play", 0f); refilter(); PlUi.refresh?.invoke() } }
        live = { pos.text = "${pl.posMs / 60000}:${String.format("%02d", (pl.posMs / 1000) % 60)}" + (if (pl.durMs > 0) " / ${pl.durMs / 60000}:${String.format("%02d", (pl.durMs / 1000) % 60)}" else "") + " · пик ${String.format("%.1f", Procs.peak)} дБ · ${outName()}" + (if (pl.status.isNotEmpty()) " · ${pl.status}" else "")
            if (pl.durMs > 0) seek.progress = (pl.posMs * 1000 / pl.durMs).toInt().coerceIn(0, 1000) }
        return outer
    }

    fun MainActivity.addFiles(list: List<Uri>) {
        val pl = Engine.player ?: return
        val named = list.map { uri ->
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            uri to (runCatching { contentResolver.query(uri, null, null, null, null)?.use { c -> val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME); if (c.moveToFirst() && i >= 0) c.getString(i) else null } }.getOrNull() ?: uri.lastPathSegment ?: "Трек") }
        // теги файлов читаются в фоне (по файлу — доли секунды, а выбрать можно сразу десятки)
        Thread { val ts = named.map { (u0, n) -> Library.one(this, u0, n) }; TrackName.release(); runCatching { TrackSort.prep(ts) }; runOnUiThread { pl.add(ts); if (page == "player") show() } }.start()
    }

    // ---------------- 4. Браузер ----------------
    /** Шапка браузера — шторкой поверх страницы (как на «Сцене» и в онлайн-плеере): место — сайту. Строится заново при каждом
     *  показе браузера и при смене DSP вкл/выкл — кнопка DSP и значки всегда настоящие. */
    fun MainActivity.webShade(): View { val head = u.col(0, 4); head.addView(topBar("Браузер"))
        head.addView(u.mut(if (SessionFx.hasGlobal()) "Звук сайтов идёт через EQ/компрессор/лимитер (общий выход)." else "Звук сайтов: EQ работает в режиме «Общий выход»; на этой прошивке он недоступен — используй встроенный плеер.").apply { setPadding(u.dp(14), 0, u.dp(14), 0) })
        return topShade(head, WebHead.open) { WebHead.open = it } }
    @SuppressLint("SetJavaScriptEnabled")
    fun MainActivity.webPage(): View {
        val c = u.col(0, 0); c.addView(View(this), u.lp(-1, u.dp(18)))   // под «ручкой» шторки
        val bar = u.row(8); bar.setBackgroundColor(C.bg2); bar.setPadding(u.dp(10), u.dp(6), u.dp(10), u.dp(8))
        val w = web ?: BgWebView(this).also { wv ->
            wv.settings.javaScriptEnabled = true; wv.settings.domStorageEnabled = true; wv.settings.mediaPlaybackRequiresUserGesture = false
            // сайты (YouTube) ставят видео на паузу, когда страница «скрыта» — говорим им, что она всегда на экране
            if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT))
                runCatching { androidx.webkit.WebViewCompat.addDocumentStartJavaScript(wv, KEEP_PLAYING_JS, setOf("*")) }
            wv.webViewClient = object : WebViewClient() { override fun onPageFinished(v: WebView, url: String?) { v.evaluateJavascript(KEEP_PLAYING_JS, null) } }
            wv.webChromeClient = chrome(); downloads(wv); wv.loadUrl(WEB_HOME); web = wv }
        (w.parent as? ViewGroup)?.removeView(w)
        val url = EditText(this).apply { setText(w.url ?: ""); setSingleLine(); setTextColor(C.text); textSize = 14f * Ui.k; background = u.bgr(C.card, 10); setPadding(u.dp(12), u.dp(8), u.dp(12), u.dp(8))
            setOnEditorActionListener { v, _, _ -> var s = v.text.toString().trim(); if (!s.contains("://")) s = if (s.contains('.') && !s.contains(' ')) "https://$s" else "https://www.google.com/search?q=" + Uri.encode(s); w.loadUrl(s); false } }
        bar.addView(u.btn("◀") { if (w.canGoBack()) w.goBack() }); bar.addView(u.btn("⌂") { w.loadUrl(WEB_HOME) }); bar.addView(u.btn("⟳") { w.reload() }); bar.addView(url, u.lp(0, -2, 1f))
        c.addView(bar)
        c.addView(w, u.lp(-1, 0, 1f))
        // страница + шторка поверх (дети: 0 — страница, 1 — шторка; шторку show() меняет на свежую)
        return FrameLayout(this).apply { addView(c, FrameLayout.LayoutParams(-1, -1)); addView(webShade(), FrameLayout.LayoutParams(-1, -1)) }
    }

/** Шторка шапки браузера: открыта или нет (между показами браузера). */
object WebHead { @Volatile var open = false }
/** Домашняя страница браузера (при первом открытии и по кнопке ⌂). */
const val WEB_HOME = "https://www.google.com"
