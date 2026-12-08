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

// Показ страниц: плитки задержек, шторки (openSheet/closeSheet), перерисовка show(), подвкладки, шапки страниц Звук.
// Функции экрана — расширения MainActivity (состояние экрана — в MainActivity.kt).

    /** Итоговые задержки, как их получит звук: задержка канала + добавка сцены (целые сэмплы), отсчёт от самого раннего (= 0). */
    fun MainActivity.finalDelays(): DoubleArray {
        val q = P.rearDelays(); val used = if (q) 0..3 else 0..1
        val adj = P.sideAdjMs()
        val s = DoubleArray(4) { (Math.round((P.corners[it].ms + (if (it < 2) adj[it] else 0.0)) * 48.0) + P.sceneOff[it]).toDouble() }
        val base = used.minOf { s[it] }
        // своих задержек у тыла нет (2 канала, матрица «на провод Л/П») — он на том же проводе, что перед своей стороны: та же задержка
        // (раньше тыл считался от переда и показывал отрицательные числа, например «−2,02 мс»)
        return DoubleArray(4) { if (!q && it >= 2) (s[it - 2] - base) / 48.0 else (s[it] - base) / 48.0 }
    }
    /** Цифры задержек на главном экране «Сцены» — те же, что на сайте и в окне канала: у каждого из 4 каналов своя, от самого
     *  раннего из четырёх. Раньше здесь был «итог на проводе» (finalDelays): в 2 каналах и в матрице «на провод Л/П» тыл без своей
     *  задержки — и вместо цифр сайта (ПЛ 3,28 · ПП 2,00 · ЗЛ 2,24 · ЗП 0) на плитках было 1,27 · 0 · 1,27 · 0, хотя в окне канала —
     *  цифры сайта. Что реально получает провод, показывает окно канала («сейчас итог …»). */
    fun MainActivity.shownDelays(): DoubleArray = P.shownDelays()
    fun MainActivity.updateTiles() {
        fillTiles()
        for (f in delayHooks.toList()) runCatching { f() }
    }
    private fun MainActivity.fillTiles() {
        val d = shownDelays(); val mxD = maxOf(1.0, d.max())
        for ((i, a) in scnArcs.withIndex()) { a.value = (d[i] / mxD).toFloat(); a.invalidateSelf() }
        for ((i, p) in scnTiles.withIndex()) {
            p.first.text = String.format("%.2f", d[i]).replace('.', ',')
            p.second.visibility = View.GONE   // сэмплы не показываем — итоговая задержка уже в мс
        }
    }
    /** Карточки итоговых задержек над крестовиной — как плашки на сайте, только меньше. */
    fun MainActivity.delayTiles(): View {
        val q = P.rearDelays() || P.matrix4 || P.outCh == 4
        val names = arrayOf("Перед Л", "Перед П", "Зад Л", "Зад П")
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        scnTiles.clear(); scnArcs.clear()
        for (i in 0..3) {
            if (!q && i >= 2) break
            val arc = if (Skin.cockpit) Skin.Arc(C.corner[i], u.d).also { scnArcs.add(it) } else null
            val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; background = arc ?: u.bgr(C.bg2); if (arc != null) { minimumHeight = u.dp(104); setPadding(u.dp(6), u.dp(22), u.dp(6), u.dp(22)) } else setPadding(u.dp(6), u.dp(5), u.dp(6), u.dp(5)) }
            t.addView(u.text(names[i], 11.5, C.corner[i], true).apply { gravity = Gravity.CENTER })
            // узкие плитки (телефон с боковым меню темы): «мс» — строкой ниже, а не рваным переносом
            val slim = !isWide() && Fx.on && Fx.left
            val vr = LinearLayout(this).apply { orientation = if (slim) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL; gravity = Gravity.CENTER or Gravity.BOTTOM }
            val v = u.text("0,00", if (slim) 16 else 18, C.text, true).apply { maxLines = 1; gravity = Gravity.CENTER }; vr.addView(v); vr.addView(u.text((if (slim) "" else " ") + L.t("мс"), 11, C.mut).apply { maxLines = 1; gravity = Gravity.CENTER })
            t.addView(vr)
            val off = u.text("", 10.5, C.acc).apply { gravity = Gravity.CENTER }; t.addView(off)
            scnTiles.add(v to off)
            row.addView(t, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(u.dp(3), 0, u.dp(3), 0) })
        }
        fillTiles()
        return row
    }
    /** Где сейчас сцена — словами: «вправо 3 сэмпл (0,063 мс) · вперёд 1 сэмпл (0,021 мс)». */
    fun MainActivity.scenePosText(): String {
        val pos = P.scenePos()
        if (P.sceneOff.all { it == 0 } || (pos[0] == 0 && pos[1] == 0)) return L.t("Сцена по центру — добавок нет")
        fun part(n: Int, plus: String, minus: String) = L.t(if (n > 0) plus else minus) + " " + kotlin.math.abs(n) + " " + L.t("сэмпл") + " (" + String.format("%.3f", P.sampMs(kotlin.math.abs(n))).replace('.', ',') + " " + L.t("мс") + ")"
        return L.t("Сцена сдвинута:") + " " + listOfNotNull(if (pos[0] != 0) part(pos[0], "вправо", "влево") else null, if (pos[1] != 0) part(pos[1], "вперёд", "назад") else null).joinToString(" · ")
    }
    /** Все горизонтальные ленты страницы по порядку (темы, пресеты, кнопки) — чтобы после перерисовки они стояли там же. */
    fun MainActivity.hsList(v: View?, out: ArrayList<HorizontalScrollView> = ArrayList()): ArrayList<HorizontalScrollView> {
        if (v is HorizontalScrollView) out.add(v)
        if (v is ViewGroup && v !== webLayer) for (i in 0 until v.childCount) hsList(v.getChildAt(i), out)
        return out
    }
    fun MainActivity.holdHs(v: View, xs: List<Int>) {
        if (xs.none { it > 0 }) return
        val t0 = android.os.SystemClock.uptimeMillis()
        val l = object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val hs = hsList(v)
                if (hs.size == xs.size) for ((i, h) in hs.withIndex()) if (xs[i] > 0 && !h.isPressed && h.scrollX != xs[i] && h.tag != "touched") h.scrollTo(xs[i], 0)
                if (android.os.SystemClock.uptimeMillis() - t0 > 900) runCatching { v.viewTreeObserver.removeOnPreDrawListener(this) }
                return true
            }
        }
        v.viewTreeObserver.addOnPreDrawListener(l)
        for (h in hsList(v)) h.setOnTouchListener { hv, _ -> hv.tag = "touched"; false }
    }
    /** Страница открылась: каждый ряд чипов прокручивается так, чтобы выбранный был виден. */
    fun MainActivity.revealSelected(v: View) {
        fun firstSel(x: View): View? { if (x !is ViewGroup) return if (x.isSelected && x is TextView) x else null; for (i in 0 until x.childCount) firstSel(x.getChildAt(i))?.let { return it }; return null }
        v.post { for (hs in hsList(v)) { val sel = firstSel(hs) ?: continue; if (hs.width <= 0) continue
            val r = android.graphics.Rect(); sel.getDrawingRect(r); if (runCatching { hs.offsetDescendantRectToMyCoords(sel, r) }.isFailure) continue
            val left = r.left + hs.scrollX; val right = r.right + hs.scrollX
            if (right > hs.scrollX + hs.width || left < hs.scrollX) hs.scrollTo(maxOf(0, left - u.dp(12)), 0) } }
    }
    fun MainActivity.sheetFill() { if (sheetPend) return; sheetPend = true; h.post { sheetPend = false; sheetFillNow() } }
    fun MainActivity.sheetFillNow() { val hold = sheetHold ?: return; val mk = sheetMake ?: return
        val y = (hold.getChildAt(0) as? ScrollView)?.scrollY ?: 0
        val sc = u.scroll(NoCrash.page(this, "окно") { mk() }.apply { setPadding(u.dp(14), u.dp(6), u.dp(14), u.dp(18)); if (Skin.modern) unscroll(this) })
        // новое кладём ПОД старое: старое остаётся на экране, пока новое не разложится и не встанет на ту же прокрутку,
        // потом старое убирается за один кадр (как у страниц) — иначе после отпускания ползунка окно на миг прыгало наверх
        while (hold.childCount > 1) hold.removeViewAt(0)
        val old = hold.getChildAt(0)
        hold.addView(sc, 0, FrameLayout.LayoutParams(-1, -1))
        if (y > 0) holdScroll(sc, y, false)
        if (old != null) swapOut(old, sc, sc, y, emptyList()) }
    fun MainActivity.openSheet(title: String, make: () -> View) {
        closeSheet(false)
        // затемнение — на весь экран (и меню сбоку), мягче; на Android 12+ экран под окном ещё и размыт — как в современных системах.
        // Раньше темнела только страница (на 85 %), а меню рядом оставалось ярким — выглядело неестественно
        val blur = android.os.Build.VERSION.SDK_INT >= 31 && android.os.Build.FINGERPRINT != "robolectric"
        val dim = SafeFrame(this).apply { setBackgroundColor(if (blur) 0x66000000 else 0x99000000.toInt()); isClickable = true; setOnClickListener { closeSheet() } }
        val dm = resources.displayMetrics; val wide = isWide()
        val host = window?.decorView?.findViewById<ViewGroup>(android.R.id.content) as? FrameLayout
        // на магнитоле (широкий экран) окно — карточка по центру всего экрана: фон затемнён и размыт целиком, поэтому
        // привязка к области страницы (правее меню) смотрелась перекошенной. На телефоне — как было: лист снизу во всю ширину
        val mid = wide && host != null
        val rr = u.dp(24).toFloat(); val bot = if (mid) rr else 0f
        val box = u.col(0, 0).apply { background = android.graphics.drawable.GradientDrawable().apply { setColor(if (Prem.on) Prem.SHEET else if (Dsp.on) 0xFF0D1B29.toInt() else if (Skin.glass) 0xFF171A2B.toInt() else C.card); cornerRadii = floatArrayOf(rr, rr, rr, rr, bot, bot, bot, bot); setStroke(u.dp(1), if (Skin.real) C.acc else C.line) }; isClickable = true }
        val hd = u.row(10); hd.setPadding(u.dp(18), u.dp(12), u.dp(12), u.dp(6)); hd.addView(u.text(title, 17, C.text, true), u.lp(0, -2, 1f)); hd.addView(u.btn("✕  Закрыть") { closeSheet() }); box.addView(hd)
        val hold = SafeFrame(this); box.addView(hold, u.lp(-1, 0, 1f))
        // окно по центру (магнитола) скруглено и снизу: прокрутка заканчивается над скруглением и рамкой — раньше при листании
        // содержимое заезжало на нижнюю кромку карточки
        if (mid) { box.setPadding(box.paddingLeft, box.paddingTop, box.paddingRight, u.dp(16)); hold.clipToPadding = true; hold.clipChildren = true }
        val bw = if (wide) minOf(((content.width.takeIf { it > 0 } ?: dm.widthPixels) * 0.94f).toInt(), u.dp(980)) else -1
        val hh = (content.height.takeIf { it > 0 } ?: dm.heightPixels).let { (it * 0.9f).toInt() }
        val lp = FrameLayout.LayoutParams(bw, hh, if (mid) Gravity.CENTER else Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        dim.addView(box, lp)
        (host ?: content).addView(dim, FrameLayout.LayoutParams(-1, -1)); sheet = dim; sheetHold = hold; sheetMake = make; live = null; sheetFill()
        if (blur && host != null) runCatching { root.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(u.dp(14).toFloat(), u.dp(14).toFloat(), android.graphics.Shader.TileMode.CLAMP)) }
        if (android.os.Build.FINGERPRINT == "robolectric") return   // тесты: без анимации
        dim.alpha = 0f; dim.animate().alpha(1f).setDuration(180).start()
        if (mid) { box.translationY = dm.heightPixels * 0.06f; box.scaleX = 0.96f; box.scaleY = 0.96f
            box.animate().translationY(0f).scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(android.view.animation.DecelerateInterpolator(1.8f)).start() }
        else { box.translationY = dm.heightPixels * 0.35f; box.animate().translationY(0f).setDuration(260).setInterpolator(android.view.animation.DecelerateInterpolator(1.8f)).start() }
    }
    fun MainActivity.closeSheet(refresh: Boolean = true) {
        val sh = sheet ?: return; sheet = null; sheetHold = null; sheetMake = null
        if (android.os.Build.VERSION.SDK_INT >= 31) runCatching { root.setRenderEffect(null) }
        sh.animate().alpha(0f).setDuration(140).withEndAction { (sh.parent as? ViewGroup)?.removeView(sh) }.start()
        if (refresh) show()
    }
    /** Убрать старую страницу, когда новая (она под ней) готова: разложена, прокрутка и ленты кнопок стоят как были. Не дольше 0,25 с. */
    fun MainActivity.swapOut(old: View, v: View, sc: ScrollView?, y: Int, xs: List<Int>) {
        var done = false; var frames = 0; val my = ++SwapState.gen; SwapState.top = old
        if (Skin.glass) v.alpha = 0f
        // перестроили ещё раз, пока шла эта замена (кнопка + обновление статуса): заменой займётся новая — эта старую страницу не убирает
        fun fin() { if (done) return; done = true; if (my != SwapState.gen) return; (old.parent as? ViewGroup)?.removeView(old); v.alpha = 1f; SwapState.top = null }
        val l = object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                frames++
                val okY = sc == null || kotlin.math.abs(sc.scrollY - y) <= 2
                val hs = hsList(v); val okX = hs.size != xs.size || hs.withIndex().all { (i, h) -> xs[i] <= 0 || kotlin.math.abs(h.scrollX - xs[i]) <= 2 || h.getChildAt(0)?.let { c -> c.width - h.width < xs[i] } ?: true }
                if (done || (frames >= 2 && okY && okX)) { runCatching { v.viewTreeObserver.removeOnPreDrawListener(this) }; v.post { fin() } }
                return true
            }
        }
        v.viewTreeObserver.addOnPreDrawListener(l)
        v.postDelayed({ fin(); runCatching { v.viewTreeObserver.removeOnPreDrawListener(l) } }, 250)
    }
    fun MainActivity.show() {
        Crash.note("show $page/$soundTab sheet=${sheet != null} ch=$dashCh tab=$chTab")
        // перерисовка — только в главном потоке и не посреди раскладки: из фоновых потоков (Shizuku, плеер, проверки) — откладываем
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) { h.post { show() }; return }
        if (init_content && content.isInLayout) { h.post { show() }; return }
        // уже перестраиваемся (удаление старой страницы шлёт ACTION_CANCEL нажатой кнопке/ползунку, а тот снова зовёт show) — повторим после
        if (inShow) { if (!showAgain) { showAgain = true; h.post { showAgain = false; show() } }; return }
        if (fingerDown && init_content && content.childCount > 0) { showWait = true; return }
        if (plFling && page == "player" && plList?.isAttachedToWindow == true) { showWait = true; return }
        inShow = true; try { showNow() } finally { inShow = false }
    }
    fun MainActivity.showNow() {
        // открыто плавающее окно — перерисовываем его содержимое, страница под ним не трогается
        if (sheet != null && sheetMake != null) { live = null; sheetFill(); return }
        val key = page + ":" + soundTab
        // страница перерисовывается второй раз до первого кадра (кнопка + обновление статуса) — держим ту же цель, а не 0
        val keepY = if (key != scrollKey) 0 else if (holdUntil > android.os.SystemClock.uptimeMillis()) holdY else curScroll?.scrollY ?: 0
        val keepX = if (key == scrollKey) hsList(curPage).map { it.scrollX } else emptyList()
        val prevKey = scrollKey
        scrollKey = key; curScroll = null
        live = null; ticker?.let { h.removeCallbacks(it) }; delayHooks.clear(); pillsAt = ""
        // браузер — постоянный слой: не отцепляется при смене вкладки (иначе YouTube встаёт на паузу), просто закрыт страницей сверху
        // та же страница перерисовывается (нажали кнопку): старая остаётся на экране, пока новая под ней не разложится и не встанет
        // на ту же прокрутку — тогда меняем их за один кадр. Иначе на долю секунды видно пустую/сдвинутую страницу — «прыжок»
        // замена ещё идёт (на экране — прежняя страница, новая под ней не готова): держим ту, что ВИДНО, а недостроенную — вон.
        // Раньше вторая перестройка подряд (вкл/выкл DSP: кнопка + уведомление) убирала видимую страницу — экран мигал
        val old = if (key == prevKey && page != "web" && page != "site") (SwapState.top?.takeIf { it.parent === content } ?: curPage?.takeIf { it.parent === content }) else null
        for (k in content.childCount - 1 downTo 0) { val ch = content.getChildAt(k); if (ch !== webLayer && ch !== old && ch !== sheet) content.removeViewAt(k) }
        immersive(fullOn() || siteFull())
        if (page == "web") {
            webLayer?.visibility = View.VISIBLE
            val wl = webLayer ?: webPage().also { webLayer = it }
            if (wl.parent == null) content.addView(wl, 0, FrameLayout.LayoutParams(-1, -1))
            // браузер — постоянный слой, а шапка в нём (кнопка DSP, режим, значки) — каждый раз своя, свежая: раньше она оставалась
            // от первого открытия («DSP выкл» навсегда), и нажатие выключало включённый DSP, а надпись не менялась
            (wl as? ViewGroup)?.takeIf { it.childCount > 1 }?.let { g -> runCatching { g.removeViewAt(1); g.addView(webShade(), FrameLayout.LayoutParams(-1, -1)) } }
            return
        }
        val v = NoCrash.page(this, "экран $page/$soundTab") { when (page) { "dash" -> dashPage(); "about" -> modernPage("О программе", u.col(0, 12).apply { addView(aboutCard()) }); "site" -> sitePage(); "simple" -> simplePage(); "sound" -> soundPage(); "presets" -> presetsPage(); "player" -> playerPage(); "compat" -> compatPage(); else -> setPage() } }
        if (Skin.modern) v.setBackgroundColor(if (Skin.glass) 0x00000000 else C.bg).also { if (Skin.cockpit || Skin.garage) Skin.pageBg(resources)?.let { v.background = it } } else Skin.pageBg(resources)?.let { v.background = it } ?: v.setBackgroundColor(C.bg)
        if (Skin.glass) { webLayer?.visibility = View.INVISIBLE }; v.isClickable = true
        if (old != null) content.addView(v, content.indexOfChild(old), FrameLayout.LayoutParams(-1, -1)) else content.addView(v, FrameLayout.LayoutParams(-1, -1))
        curPage = v
        if (keepY > 0) curScroll?.let { sc -> holdScroll(sc, keepY) }
        if (old != null) swapOut(old, v, curScroll, keepY, keepX)
        else if (key != prevKey && prevKey.isNotEmpty()) {
            // смена страницы или вкладки: новая плавно проявляется и чуть поднимается (в темах с поверхностями — заметнее)
            v.alpha = 0f; v.translationY = u.dp(if (Skin.real) 18 else 8).toFloat()
            v.animate().alpha(1f).translationY(0f).setDuration(if (Skin.real) 240L else 140L).setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
        }
        holdHs(v, keepX)
        if (keepX.isEmpty()) revealSelected(v)
        // шапка со значками пути звука: состояние поменялось — перерисовать (проверка раз в ~1,2 с, сама перерисовка — редко)
        var tk = 0
        ticker = object : Runnable { override fun run() { live?.invoke(); if (++tk % 3 == 0 && pillsAt.isNotEmpty() && sheet == null && pillSig() != pillsAt) show(); h.postDelayed(this, 400) } }.also { h.postDelayed(it, 400) }
    }

    // ---------- страницы тем по макету: своя шапка, подвкладки, на экране — только выбранный раздел ----------
    /** Заголовок карточки для подвкладок: метки исполнителя («● …») и пояснения («⚠ …») сверху не считаются. */
    fun MainActivity.headText(v: View): String { if (v.tag === ExecTag) return ""; if (v is TextView) return v.text.toString().takeUnless { it.startsWith("● ") || it.startsWith("⚠") } ?: ""
        if (v is ViewGroup) for (i in 0 until v.childCount) { val t = headText(v.getChildAt(i)); if (t.isNotEmpty()) return t }; return "" }
    fun MainActivity.firstText(v: View): String { if (v is TextView && v.text.isNotEmpty()) return v.text.toString(); if (v is ViewGroup) for (i in 0 until v.childCount) { val t = firstText(v.getChildAt(i)); if (t.isNotEmpty()) return t }; return "" }
    /** В темах по макету ряды кнопок не уезжают за край: боковая прокрутка заменяется переносом на следующую строку. */
    fun MainActivity.unscroll(v: View) {
        if (v !is ViewGroup) return
        for (i in 0 until v.childCount) {
            val ch = v.getChildAt(i)
            if (ch is HorizontalScrollView && ch.childCount == 1) { val row = ch.getChildAt(0)
                if (row is LinearLayout && row.orientation == LinearLayout.HORIZONTAL && row.childCount in 1..40 && (0 until row.childCount).all { k -> row.getChildAt(k).let { it is TextView || it.layoutParams.width != -1 } && row.getChildAt(k) !is HorizontalScrollView }) {
                    val fl = u.flow(6); fl.setPadding(row.paddingLeft, row.paddingTop, row.paddingRight, row.paddingBottom)
                    while (row.childCount > 0) { val c = row.getChildAt(0); row.removeViewAt(0); fl.addView(c, ViewGroup.LayoutParams(-2, -2)) }
                    val lp = ch.layoutParams; v.removeViewAt(i); v.addView(fl, i, lp); continue } }
            unscroll(ch)
        }
    }
    /** Оставить в колонке только блоки выбранной подвкладки. groups: название подвкладки → с каких слов начинаются заголовки её блоков; rest — куда идёт всё остальное. */
    fun MainActivity.subPaged(key: String, col: LinearLayout, groups: List<Pair<String, List<String>>>, rest: String): View {
        val by = LinkedHashMap<String, ArrayList<View>>(); for ((g, _) in groups) by[g] = ArrayList(); if (rest !in by) by[rest] = ArrayList()
        for (i in 0 until col.childCount) { val ch = col.getChildAt(i); val h = headText(ch); val g = groups.firstOrNull { (_, keys) -> keys.any { k -> h.contains(L.t(k)) || h.contains(k) } }?.first ?: rest; by[g]!!.add(ch) }
        val names = by.filter { it.value.isNotEmpty() }.keys.toList(); val cur = subSel[key]?.takeIf { it in names } ?: names.firstOrNull() ?: rest
        col.removeAllViews()
        if (names.size > 1) { val tabs = u.flow(6); for (n in names) tabs.addView(u.chip(n, n == cur) { subSel[key] = n; curScroll?.scrollTo(0, 0); scrollKey = ""; show() }); col.addView(tabs) }
        for (v in by[cur] ?: emptyList<View>()) col.addView(v)
        unscroll(col); return col
    }
    /** «Слушаю: Автомобиль / Наушники» — видно на эквалайзере в любой ориентации; в наушниках сразу под ним карточка наушников. */
    fun MainActivity.listenHead(): View { val c = u.col(0, 10); val r = u.flow(6); r.addView(u.text(L.t("Слушаю:"), 13.5, C.mut)); for (ch in listenChips()) r.addView(ch); c.addView(r)
        // в наушниках: что стоит под модель — строкой; сама карточка «Под твои наушники» — во вкладке наушников
        if (P.hp()) { if (Skin.modern) c.addView(u.btn("🎧 " + L.t("Под модель:") + " " + (P.hpEqName.ifEmpty { L.t("нет") }) + "\u00A0\u00A0›") { navGo("sound:scene") }) else c.addView(hpCard()) }; return c }
    fun MainActivity.withListen(body: View): View = u.col(0, 12).apply { addView(listenHead()); addView(body) }
    fun MainActivity.eqBody(key: String = "eq") = subPaged(key, eqTab(), listOf("Кривая" to listOf("Эквалайзер", "🎚"), "Тембр" to listOf("🎛"), "Пресеты" to listOf("Пресеты"), "Настройки" to listOf("Настройки эквалайзера"), "Ещё" to listOf("Запас", "✨")), "Ещё")
    fun MainActivity.modernTop(title: String, slim: Boolean = false): View { val top = u.row(8); top.setPadding(u.dp(16), u.dp(12), u.dp(16), u.dp(4))
        if (Dsp.on) top.addView(dspTitle(title), u.lp(0, -2, 1f))
        else top.addView(u.text(title, if (isWide()) 23 else 26, if (Fx.on && Fx.k == "halloween") C.acc else C.text, true).apply { Fx.title()?.takeIf { Fx.on }?.let { typeface = it }; if (Fx.on) letterSpacing = Fx.titleSpacing(); maxLines = 1; setAutoSizeTextTypeUniformWithConfiguration(14, if (isWide()) 23 else 26, 1, android.util.TypedValue.COMPLEX_UNIT_SP) }, u.lp(0, u.dp(if (isWide()) 34 else 40), 1f))
        // режим вывода — всегда виден: на широком экране в той же строке, на телефоне стоя — второй строкой под заголовком
        // тот же размер, что у «Простой / Pro» рядом
        val modeChip = u.pill(L.t(modeName()) + " ▾").apply { setTextColor(C.text); maxLines = 1; setOnClickListener { modeSheet() } }
        if (isWide()) { top.addView(modeSwitch()); top.addView(modeChip) }
        if (Dsp.on) top.addView(dspBadge()) else
        top.addView(u.text(if (P.enabled) "DSP" else "DSP выкл", 12.5, if (P.enabled) (if (Skin.glass) 0xFF04221B.toInt() else C.grn) else C.red, true).apply {
            val ic = Skin.ChipIcon(if (!P.enabled) C.red else if (Fx.on) Fx.onAcc() else if (Skin.glass) 0xFF04221B.toInt() else C.grn, P.enabled, u.d).apply { setBounds(0, 0, u.dp(17), u.dp(17)) }; setCompoundDrawables(ic, null, null, null); compoundDrawablePadding = u.dp(7); setPadding(u.dp(13), u.dp(8), u.dp(15), u.dp(8)); minHeight = u.touch; gravity = Gravity.CENTER_VERTICAL
            if (Fx.on) setTextColor(if (P.enabled) Fx.onAcc() else C.red)
            background = if (Fx.on) Skin.Glass(u.dp(99).toFloat(), u.d, P.enabled, false) else if (P.enabled && Skin.glass) android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF34E3A1.toInt(), 0xFF1FB6FF.toInt())).apply { cornerRadius = u.dp(99).toFloat() } else u.plate(C.card, 99, if (P.enabled) C.grn else C.red)
            setOnClickListener { togglePower() } })
        // беда с путём звука (мимо DSP, нет Shizuku/ADB, петля на паузе) — строкой под заголовком, только когда она есть
        val al = alertStrip()?.let { v -> u.row(0).apply { setPadding(u.dp(16), u.dp(2), u.dp(16), u.dp(4)); addView(v) } }
        if (isWide() || slim) return if (al == null) top else u.col(0, 0).apply { addView(top); addView(al) }
        val r2 = u.flow(8); r2.setPadding(u.dp(16), u.dp(2), u.dp(16), u.dp(4)); r2.addView(modeSwitch()); r2.addView(modeChip)
        return u.col(0, 0).apply { addView(top); addView(r2); if (al != null) addView(al) } }
    /** Тема «DSP»: заголовок обычной толщины и рядом — мелкая подпись-назначение заглавными (как на экране калибровки).
     *  Узкий экран — подпись под заголовком. */
    fun MainActivity.dspTitle(title: String): View { val wide = isWide(); val sub = Dsp.subtitle(title)
        val t = u.text(title, if (wide) 25 else 27, C.text).apply { typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL); maxLines = 1; letterSpacing = 0.01f }
        if (sub == null) return t
        val s = u.text(sub, if (wide) 11.5 else 10, C.mut).apply { letterSpacing = 0.08f; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.NORMAL) }
        return if (wide) u.row(12).apply { gravity = Gravity.BOTTOM; addView(t); addView(s.apply { setPadding(0, 0, 0, u.dp(5)) }, u.lp(0, -2, 1f)) } else u.col(0, 0).apply { addView(t); addView(s) } }
    /** Тема «DSP»: «DSP» и значок процессора в светящейся рамке; нажатие — вкл/выкл обработку. */
    fun MainActivity.dspBadge(): View = u.text(if (P.enabled) "DSP" else "DSP выкл", 15, if (P.enabled) C.text else C.red).apply {
        val ic = Dsp.ChipBadge(P.enabled, u.d).apply { setBounds(0, 0, u.dp(30), u.dp(30)) }; setCompoundDrawables(null, null, ic, null); compoundDrawablePadding = u.dp(9)
        letterSpacing = 0.06f; gravity = Gravity.CENTER_VERTICAL; minHeight = u.touch; setPadding(u.dp(6), u.dp(4), u.dp(2), u.dp(4)); setOnClickListener { togglePower() } }
    fun MainActivity.modernPage(title: String, body: View): View { val c = u.col(0, 0); c.addView(modernTop(title)); remoteBanner()?.let { c.addView(it, u.lp(-1, -2).apply { setMargins(u.dp(12), u.dp(4), u.dp(12), 0) }) }
        (body as? ViewGroup)?.setPadding(u.dp(16), u.dp(8), u.dp(16), u.dp(20)); unscroll(body); c.addView(u.scroll(body).also { curScroll = it }, u.lp(-1, 0, 1f)); return c }
    /** Звук в темах по макету: «Эквалайзер», «Динамика» (компрессор + лимитер + громкость), «Сцена подробно», «4 канала» — каждая с подвкладками. */
    // «Динамика»: пресеты компрессора — на той же подвкладке, что и сам компрессор, сразу под ним (как в карточке компрессора на «Сцене»).
    // Раньше они жили на отдельной подвкладке «Пресеты» — их не находили
    fun MainActivity.modernSound(): View = when (soundTab) {
        "comp", "lim" -> { val col = u.col(0, 12); val a = compTab(); val l1 = live; val b = limTab(); val l2 = live; live = { l1?.invoke(); l2?.invoke() }
            for (src in listOf(a, b)) while (src.childCount > 0) { val v = src.getChildAt(0); src.removeViewAt(0); col.addView(v) }
            col.addView(volCard()); chipFxCard()?.let { col.addView(it) }; enhanceCard()?.let { col.addView(it) }; col.addView(qualityCard())
            val fc = flatCard()
            modernPage("Динамика", subPaged("dyn", col, listOf("Компрессор" to listOf("Компрессор", "Пресеты компрессора"), "Тонко" to listOf("Тонкая настройка"), "Лимитер" to listOf("🔊 Режим мягкого звука", "Лимитер")) + (if (P.hp()) emptyList() else listOf("Запас магнитолы" to listOf("Перегрузка", "Срабатываний"))) + listOf("Loudness и бас" to listOf("🎛 Чип", "✨"), "Громкость" to listOf("🔊 Громкость", "Громкость", "🎚")), "Loudness и бас").also { (it as? LinearLayout)?.addView(fc, 0) }) }
        "scene" -> { val col = if (P.hp()) hpTab() else sceneTab()
            // строка «Эквалайзер — окном» здесь лишняя: эквалайзер — свой пункт меню
            for (i in col.childCount - 1 downTo 0) if (firstText(col.getChildAt(i)).startsWith("🎚")) col.removeViewAt(i)
            // в наушниках «Сцена» — главная страница: то, что в машине было на главном экране (эквалайзер, громкость, компрессор, лимитер, пресет)
            if (P.hp()) col.addView(u.card().apply { addView(u.h("🎛 Главное"))
                val f = u.flow(6)
                f.addView(u.btn("🎚 Эквалайзер ›") { navGo("sound:eq") })
                f.addView(u.btn("🔊 Громкость ›") { openSheet(L.t("Громкость")) { u.col(0, 10).apply { addView(volCard()) } } })
                f.addView(u.btn("🗜 Компрессор ›") { subSel["dyn"] = "Компрессор"; navGo("sound:comp") })
                f.addView(u.btn("🧱 Лимитер ›") { subSel["dyn"] = "Лимитер"; navGo("sound:comp") })
                f.addView(u.btn("📦 Пресеты ›") { navGo("presets") })
                addView(f) }, 0)
            modernPage(if (P.hp()) "Сцена" else "Сцена подробно", subPaged("scene", col, listOf("Режим" to listOf("🚗", "Режим", "Задержки делает", "🎧 Сцена"), (if (P.hp()) "Каналы" else "Задержки и каналы") to listOf("🔌", "Откуда задержки", "Перед левый", "Перед правый", "Зад левый", "Зад правый", "🎤"), "Громкость" to listOf("🔊 Громкость"), "Проверка" to listOf("Тест"), "Ещё" to listOf("Буфер")), "Режим")) }
        "quad" -> { page = "set"; subSel["set"] = "4 канала"; setPage() }
        "space" -> modernPage("Пространство", subPaged("space", spaceTab(), listOf("Реверберация" to listOf("🌌"), "Дилей" to listOf("🔁"), "Комнаты" to listOf("🏛"), "Импульс" to listOf("🧩"), "Ширина" to listOf("↔", "🎛")), "Реверберация"))
        "bass" -> modernPage("Бас", subPaged("bass", bassTab(), listOf("Бас" to listOf("🔊 Бас"), "Мягкость" to listOf("☁️"), "Компрессор баса" to listOf("🗜"), "Лимитер баса" to listOf("🧱"), "Защита" to listOf("🛡")), "Бас"))
        else -> modernPage("Эквалайзер", withListen(subPaged("eq", eqTab(), listOf("Кривая" to listOf("Эквалайзер", "🎚"), "Тембр" to listOf("🎛"), "Пресеты" to listOf("Пресеты"), "Настройки" to listOf("Настройки эквалайзера"), "Ещё" to listOf("Запас", "✨")), "Ещё")))
    }

    fun MainActivity.page(title: String, body: View, scroll: Boolean = true): View {
        val c = u.col(0, 0); c.addView(topBar(title)); remoteBanner()?.let { c.addView(it, u.lp(-1, -2).apply { setMargins(u.dp(12), u.dp(4), u.dp(12), 0) }) }
        val inner = if (scroll) u.scroll(body).also { curScroll = it } else body
        c.addView(inner, u.lp(-1, 0, 1f)); return c
    }


/** Замена страницы без мигания: какая страница сейчас на экране, пока новая под ней раскладывается, и номер замены. */
object SwapState { @JvmStatic var top: View? = null; @JvmStatic var gen = 0 }
