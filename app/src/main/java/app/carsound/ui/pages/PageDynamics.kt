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

// Динамика: компрессор, лимитер, запас магнитолы, динамика канала.
// Функции экрана — расширения MainActivity (состояние экрана — в MainActivity.kt).

    /** «Сейчас сжимает»: одна и та же строка с самого начала (раньше сначала «—», потом длинный текст — строка меняла высоту
     *  и окно прыгало), и честная «тишина», когда звук через обработку не идёт (а не «0 дБ»). */
    fun MainActivity.quiet() = android.os.SystemClock.uptimeMillis() - Procs.peakAt > 700 || Procs.peak < -70
    fun MainActivity.compNow(full: Boolean = true, unit: Boolean = true): String { val cp = P.comp
        return when { !cp.on -> L.t("выкл"); !Engine.internalEq() -> L.t("считает Android (общий выход)"); quiet() -> L.t("нет звука — нечего сжимать")
            cp.mb && full -> String.format(L.t("низ") + " −%.1f · " + L.t("середина") + " −%.1f · " + L.t("верх") + " −%.1f " + L.t("дБ"), Procs.compBand[0], Procs.compBand[1], Procs.compBand[2]).replace('.', ',')
            else -> String.format("−%.1f", maxOf(Procs.compRed, 0.0)).replace('.', ',') + if (unit) " " + L.t("дБ") else "" } }
    /** Компрессор в темах по макету: график, который правят пальцем, и ручки сразу под ним (на широком экране — рядом). */
    fun MainActivity.compTabModern(): LinearLayout {
        val col = u.col(0, 12); val cp = P.comp; val wide = isWide()
        val eng = Caps.who(P, "comp") == "engine"
        val g = CompGraph(this).apply { comp = cp; spec = if (eng || Caps.engine(P)) SqueezeStrip("comp") else null; liveIn = { Procs.compIn }; liveRed = { Procs.compRed } }
        val card = paint(u.card(), "comp"); execRow(card, "comp"); card.addView(u.switch("Компрессор", cp.on, "Выравнивает громкость: тихое — слышнее, громкое — не режет уши") { cp.on = it; Engine.changed(); show() })
        val red = KvRow(this, u.dp(8)).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, u.dp(4), 0, u.dp(4)); addView(u.text(L.t("Сейчас сжимает"), 13.5, C.mut), u.lp(0, -2, 1f)); addView(u.text(compNow(), 13.5, C.text, true)) }
        val sl = u.col(0, 2)
        val upd: (Boolean) -> Unit = { fin -> cp.style = ""; cp.place = ""; g.invalidate(); eqApply(fin) }
        sl.addView(u.slider("Порог", -40.0, 0.0, 1.0, cp.thr, { "${it.toInt()} дБ" }, { cp.thr }) { v, f -> cp.thr = v; upd(f) })
        sl.addView(u.slider("Степень", 1.0, 10.0, 0.5, cp.ratio, { String.format("%.1f : 1", it) }, { cp.ratio }) { v, f -> cp.ratio = v; upd(f) })
        if (!cp.auto) sl.addView(u.slider("Громкость после сжатия", 0.0, 12.0, 0.5, cp.post, { String.format("+%.1f дБ", it) }, { cp.post }) { v, f -> cp.post = v; upd(f) })
        sl.addView(u.slider("Колено (мягкость)", 0.0, 20.0, 1.0, cp.knee, { "${it.toInt()} дБ" }) { v, f -> cp.knee = v; upd(f) })
        sl.addView(u.slider("Атака", 1.0, 100.0, 1.0, cp.atk, { "${it.toInt()} мс" }) { v, f -> cp.atk = v; upd(f) })
        sl.addView(u.slider("Восстановление", 20.0, 1000.0, 10.0, cp.rel, { "${it.toInt()} мс" }) { v, f -> cp.rel = v; upd(f) })
        g.onEdit = { fin -> eqApply(fin); if (fin) show() else u.syncSliders(g.rootView) }
        val hint = u.mut(if (cp.on) "График можно тянуть пальцем за кружочки: белая точка — порог, кружок справа — степень сжатия, слева — громкость. Мимо кружочков страница листается." else "Включи компрессор — и график можно будет править пальцем.")
        if (wide) { val r = u.row(14, false); val left = u.col(0, 4); left.addView(g, u.lp(-1, u.dp(250 + (if (eng) 100 else 0)))); left.addView(red); left.addView(hint); r.addView(left, u.lp(0, -2, 1f)); r.addView(sl, u.lp(0, -2, 1f)); card.addView(r) }
        else { card.addView(g, u.lp(-1, u.dp(240 + (if (eng) 100 else 0)))); card.addView(red); card.addView(hint); card.addView(sl) }
        col.addView(card)
        val pc = u.card(); pc.addView(u.h("Пресеты компрессора"))
        pc.addView(u.text("Музыка:", 13.5, C.mut))
        val mr = u.flow(6); for (m in CompPresets.music) mr.addView(u.chip(m.name, cp.on && cp.style == m.id) { if (cp.on && cp.style == m.id) cp.on = false else cp.preset(m.id, cp.place.ifEmpty { if (P.hp()) "hp" else "city" }); Engine.changed(); show() }); pc.addView(mr)
        pc.addView(u.text("Где слушаю:", 13.5, C.mut))
        val wr = u.flow(6); for (w in CompPresets.places) wr.addView(u.chip(HpLabels.name("place", w.id, w.name), cp.on && cp.place == w.id) { if (cp.on && cp.place == w.id) cp.on = false else cp.preset(cp.style.ifEmpty { "uni" }, w.id); Engine.changed(); show() }); pc.addView(wr)
        val ms = CompPresets.music.firstOrNull { it.id == cp.style }; val ws = CompPresets.places.firstOrNull { it.id == cp.place }
        if (cp.on && (ms != null || ws != null)) pc.addView(u.note(listOfNotNull(ms?.let { L.t(it.name) + ": " + L.t(it.about) }, ws?.let { L.t(HpLabels.name("place", it.id, it.name)) + ": " + L.t(HpLabels.about("place", it.id, it.about)) }).joinToString("\n"), 1))
        else pc.addView(u.mut("Нажми пресет музыки и места — параметры подберутся под них; потом можно подправить на графике."))
        col.addView(pc)
        val x = u.card(); x.addView(u.h("Тонкая настройка"))
        x.addView(u.switch("Компенсация громкости — авто", cp.auto, "Считается сама из порога и степени: сжатый звук не становится тише.") { cp.auto = it; if (!it) cp.post = cp.makeup(); cp.style = ""; cp.place = ""; Engine.changed(); show() })
        if (!cp.auto) x.addView(u.slider("Компенсация громкости", 0.0, 12.0, 0.5, cp.post, { String.format("+%.1f дБ", it) }, { cp.post }) { v, f -> cp.post = v; upd(f) })
        x.addView(u.switch("3 полосы: низ / середина / верх", cp.mb, "Каждая полоса сжимается отдельно (разделы 160 Гц и 2,5 кГц). Удар бочки не «проваливает» голос и тарелки — для баса, электроники, рэпа.") { cp.mb = it; cp.style = ""; cp.place = ""; Engine.changed(); show() })
        x.addView(u.switch("Порог по громкости песни (сжимать только пики)", cp.adapt, L.t("Порог сам ставится на столько дБ выше средней громкости песни (за несколько секунд): на громкой и на тихой записи сжимаются только пики, звук не плоский. «Порог» выше — нижняя граница (порог не опускается ниже него больше чем на 6 дБ). Выключено — один порог на все записи, как раньше.") +
            (if (cp.adapt && Procs.compThr > -900) "\n" + L.t("Порог сейчас:") + " " + String.format("%.0f", Procs.compThr) + " " + L.t("дБ") else "")) { v -> cp.adapt = v; upd(true); show() })
        if (cp.adapt) x.addView(u.slider("На сколько выше средней громкости", -3.0, 8.0, 0.5, cp.adaptOff, { String.format("%+.1f дБ", it) }) { v, f -> cp.adaptOff = v; upd(f) })
        x.addView(u.switch("Детектор по средней громкости (RMS)", cp.rms, "Реагирует на громкость, как ухо, а не на отдельные пики — звучит естественнее. Выкл — по пикам: жёстче ловит удары.") { cp.rms = it; cp.style = ""; cp.place = ""; Engine.changed() })
        if (!cp.mb) x.addView(u.slider("Бас не управляет сжатием (ниже)", 0.0, 300.0, 10.0, cp.scHp, { if (it < 5) "выкл" else "${it.toInt()} Гц" }) { v, f -> cp.scHp = v; upd(f) })
        x.addView(u.slider("Доля сжатого звука (параллельное сжатие)", 0.2, 1.0, 0.05, cp.mix, { "${(it * 100).roundToInt()} %" }) { v, f -> cp.mix = v; upd(f) })
        x.addView(cleanChip())
        x.addView(u.btn("↩ Как на сайте") { P.resetComp(); Engine.changed(); show() })
        col.addView(x)
        live = { (red.getChildAt(1) as TextView).text = compNow() }
        return col
    }
    fun MainActivity.compTab(): LinearLayout {
        if (Skin.modern) return compTabModern()
        val col = u.col(0, 12); val cp = P.comp
        val eng = Caps.who(P, "comp") == "engine"
        val g = CompGraph(this).apply { comp = cp; spec = if (eng || Caps.engine(P)) SqueezeStrip("comp") else null; liveIn = { Procs.compIn }; liveRed = { Procs.compRed } }
        val card = paint(u.card(), "comp"); execRow(card, "comp"); card.addView(u.switch("Компрессор", cp.on, "Выравнивает громкость: тихое — слышнее, громкое — не режет уши") { cp.on = it; Engine.changed(); g.invalidate() })
        // пресеты: характер — от музыки, глубина — от места
        card.addView(u.text("Музыка:", 13.5, C.mut))
        val mr = u.row(6); for (m in CompPresets.music) mr.addView(u.chip(m.name, cp.on && cp.style == m.id) { if (cp.on && cp.style == m.id) cp.on = false else cp.preset(m.id, cp.place.ifEmpty { if (P.hp()) "hp" else "city" }); Engine.changed(); show() })
        card.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(mr) })
        card.addView(u.text("Где слушаю:", 13.5, C.mut))
        val wr = u.row(6); for (w in CompPresets.places) wr.addView(u.chip(HpLabels.name("place", w.id, w.name), cp.on && cp.place == w.id) { if (cp.on && cp.place == w.id) cp.on = false else cp.preset(cp.style.ifEmpty { "uni" }, w.id); Engine.changed(); show() })
        card.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(wr) })
        val ms = CompPresets.music.firstOrNull { it.id == cp.style }; val ws = CompPresets.places.firstOrNull { it.id == cp.place }
        if (cp.on && (ms != null || ws != null)) card.addView(u.note(listOfNotNull(ms?.let { L.t(it.name) + ": " + L.t(it.about) }, ws?.let { L.t(HpLabels.name("place", it.id, it.name)) + ": " + L.t(HpLabels.about("place", it.id, it.about)) }).joinToString("\n"), 1))
        else if (cp.on) card.addView(u.mut("Своя настройка. Нажми пресет музыки и места — параметры подберутся под них; потом можно подправить ползунками."))
        g.onEdit = { fin -> eqApply(fin); if (fin) show() else u.syncSliders(g.rootView) }
        card.addView(g, u.lp(-1, u.dp(230 + (if (eng) 100 else 0))))
        val red = KvRow(this, u.dp(8)).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, u.dp(4), 0, u.dp(4)); addView(u.text(L.t("Сейчас сжимает"), 13.5, C.mut), u.lp(0, -2, 1f)); addView(u.text(compNow(), 13.5, C.text, true)) }; card.addView(red)
        col.addView(card)
        val s = u.card()
        val upd: (Boolean) -> Unit = { fin -> cp.style = ""; cp.place = ""; g.invalidate(); eqApply(fin) }
        s.addView(u.slider("Порог", -40.0, 0.0, 1.0, cp.thr, { "${it.toInt()} дБ" }, { cp.thr }) { v, f -> cp.thr = v; upd(f) })
        s.addView(u.slider("Степень", 1.0, 10.0, 0.5, cp.ratio, { String.format("%.1f : 1", it) }, { cp.ratio }) { v, f -> cp.ratio = v; upd(f) })
        s.addView(u.slider("Атака", 1.0, 100.0, 1.0, cp.atk, { "${it.toInt()} мс" }) { v, f -> cp.atk = v; upd(f) })
        s.addView(u.slider("Восстановление", 20.0, 1000.0, 10.0, cp.rel, { "${it.toInt()} мс" }) { v, f -> cp.rel = v; upd(f) })
        s.addView(u.slider("Колено (мягкость)", 0.0, 20.0, 1.0, cp.knee, { "${it.toInt()} дБ" }) { v, f -> cp.knee = v; upd(f) })
        s.addView(u.switch("Компенсация громкости — авто", cp.auto, "Считается сама из порога и степени: сжатый звук не становится тише.") { cp.auto = it; if (!it) cp.post = cp.makeup(); cp.style = ""; cp.place = ""; Engine.changed(); show() })
        if (!cp.auto) s.addView(u.slider("Компенсация громкости", 0.0, 12.0, 0.5, cp.post, { String.format("+%.1f дБ", it) }, { cp.post }) { v, f -> cp.post = v; upd(f) })
        col.addView(s)
        val x = u.card(); x.addView(u.h("Тонкая настройка"))
        x.addView(u.switch("3 полосы: низ / середина / верх", cp.mb, "Каждая полоса сжимается отдельно (разделы 160 Гц и 2,5 кГц). Удар бочки не «проваливает» голос и тарелки — для баса, электроники, рэпа.") { cp.mb = it; cp.style = ""; cp.place = ""; Engine.changed(); show() })
        x.addView(u.switch("Порог по громкости песни (сжимать только пики)", cp.adapt, L.t("Порог сам ставится на столько дБ выше средней громкости песни (за несколько секунд): на громкой и на тихой записи сжимаются только пики, звук не плоский. «Порог» выше — нижняя граница (порог не опускается ниже него больше чем на 6 дБ). Выключено — один порог на все записи, как раньше.") +
            (if (cp.adapt && Procs.compThr > -900) "\n" + L.t("Порог сейчас:") + " " + String.format("%.0f", Procs.compThr) + " " + L.t("дБ") else "")) { v -> cp.adapt = v; upd(true); show() })
        if (cp.adapt) x.addView(u.slider("На сколько выше средней громкости", -3.0, 8.0, 0.5, cp.adaptOff, { String.format("%+.1f дБ", it) }) { v, f -> cp.adaptOff = v; upd(f) })
        x.addView(u.switch("Детектор по средней громкости (RMS)", cp.rms, "Реагирует на громкость, как ухо, а не на отдельные пики — звучит естественнее. Выкл — по пикам: жёстче ловит удары.") { cp.rms = it; cp.style = ""; cp.place = ""; Engine.changed() })
        if (!cp.mb) x.addView(u.slider("Бас не управляет сжатием (ниже)", 0.0, 300.0, 10.0, cp.scHp, { if (it < 5) "выкл" else "${it.toInt()} Гц" }) { v, f -> cp.scHp = v; upd(f) })
        x.addView(u.slider("Доля сжатого звука (параллельное сжатие)", 0.2, 1.0, 0.05, cp.mix, { "${(it * 100).roundToInt()} %" }) { v, f -> cp.mix = v; upd(f) })
        x.addView(u.mut("Меньше 100 % — к сжатому подмешивается исходный звук: плотность есть, а удары барабанов остаются живыми."))
        x.addView(u.btn("↩ Как на сайте") { P.resetComp(); Engine.changed(); show() })
        col.addView(x)
        live = { (red.getChildAt(1) as TextView).text = compNow() }
        return col
    }

    /** Запас под динамику: приложение играет тише на N дБ, удары не упираются в лимитер — громкость добирается ручкой магнитолы. */
    fun MainActivity.dynHeadSlider(): View { val box = u.col(0, 4)
        box.addView(u.switch("Авто-запас под бас", P.dynAuto, "Обычно не нужен: пики от баса убирает «лимитер низа» (Лимитер), не трогая остальной звук. Вкл: на входе обработки звук опускается на подъём низа и перед компрессором возвращается — громкость та же, меняется только уровень, который видит «Бас».") { P.dynAuto = it; Engine.changed(); show() })
        val nowH = u.text("", 12.5, C.mut); box.addView(nowH)
        val prev = live; live = { prev?.invoke(); nowH.text = L.t("Сейчас запас:") + " " + String.format("%.1f", Procs.headDb) + " " + L.t("дБ") + " · " + L.t("лимитер срезал") + " " + String.format("%.1f", Procs.limCut) + " " + L.t("дБ") +
            (if (P.headKeep) " · " + L.t("по песне тише на") + " " + String.format("%.1f", Procs.guardDb.coerceAtLeast(0.0)) + " " + L.t("дБ") else "") }
        box.addView(u.slider(if (P.dynAuto) "Запас под динамику (не меньше)" else "Запас под динамику", 0.0, 12.0, 0.5, P.dynHead, { if (it < 0.05) L.t("нет") else String.format("%.1f " + L.t("дБ"), it) }) { v, f -> P.dynHead = v; P.headMan = v > 0.05; eqApply(f) })
        box.addView(u.mut("Для динамичной музыки (тяжёлый рок, живые барабаны): приложение оставляет столько дБ свободными, и бочка, бас, гроул бьют в полную силу, а не срезаются лимитером. Звук станет тише — добери ручкой громкости магнитолы. 4–6 дБ обычно хватает; если «Лимитер срезал» ниже всё время больше 2–3 дБ — прибавь запас."))
        return box }
    /** «⚠ Звук плоский» — вверху «Динамики»: живой датчик движка (перепады громкости записи на выходе и сколько режут лимитер,
     *  компрессор, «Бас»). Видно, только пока музыка идёт через движок и звук правда сплющен; пресеты по жанрам — те, что не сплющивают. */
    /** Предупреждение «Звук плоский» показывать (Настройки → Вид; выключается и крестиком на самой карточке). */
    fun MainActivity.flatWarn() = uiPrefs().getBoolean("flatWarn", true)
    fun MainActivity.flatCard(): View {
        val c = u.card(); c.visibility = View.GONE
        if (!flatWarn()) return c
        // свёрнута — одна строка (что и насколько сжато) и кнопки; развёрнута — причины и пресеты. Как оставил — так и в следующий раз
        // (раньше карточка всегда целиком — почти полэкрана)
        var fold = uiPrefs().getBoolean("flatFold", false)
        val head = u.row(8); val title = u.text(L.t("⚠ Звук плоский"), 15, C.text, true).apply { maxLines = 2 }; head.addView(title, u.lp(0, -2, 1f))
        val foldBtn = u.chip(if (fold) "Подробнее ▾" else "Свернуть ▴", false) { }; head.addView(foldBtn)
        head.addView(u.chip("✕", false) { uiPrefs().edit().putBoolean("flatWarn", false).apply(); c.visibility = View.GONE
            Tip.show(this, L.t("Предупреждение выключено. Вернуть — Настройки → Вид → «Предупреждение «Звук плоский»»")) })
        c.addView(head)
        val body = u.col(0, 6); val why = u.text("", 13.5, C.text); body.addView(why); val hint = u.mut(""); body.addView(hint)
        body.addView(u.text(L.t("Пресеты всей системы, которые не сплющивают (сначала покажут «было → станет»):"), 13, C.mut))
        val f = u.flow(6); for ((n, id) in FlatFix.GENRES) f.addView(u.chip(n, false) { tapAi(id) }); body.addView(f)
        c.addView(body)
        fun applyFold() { body.visibility = if (fold) View.GONE else View.VISIBLE; foldBtn.text = L.t(if (fold) "Подробнее ▾" else "Свернуть ▴") }
        foldBtn.setOnClickListener { fold = !fold; uiPrefs().edit().putBoolean("flatFold", fold).apply(); applyFold() }
        applyFold()
        var hold = 0
        val prev = live; live = { prev?.invoke()
            if (FlatFix.flat()) hold = 10 else if (hold > 0 && !FlatFix.live()) hold = 0 else if (hold > 0) hold--   // показалось — держится ~4 с, без мигания
            val vis = hold > 0 && flatWarn()
            if (vis) { val pct = (Procs.flatDb * 100).coerceIn(0.0, 100.0).toInt()
                val cs = FlatFix.causes(P)
                title.text = L.t("⚠ Звук плоский") + " · " + L.t("перепады сжаты до $pct %")
                why.text = L.t(String.format("Перепады громкости записи (удары, припевы, тихие места) сейчас сжаты до %d %%", pct)) + (if (cs.isNotEmpty()) ": " + cs.joinToString("; ") else "") + "."
                hint.text = L.t(if (FlatFix.intended(P)) "Сжатие задумано пресетом (ночь, трасса, город, речь) — плотность там нужна. Хочется живее — выбери пресет ниже."
                    else "Обычно так бывает, когда сжатие складывается из нескольких пресетов или подъёмы низа упираются в потолок. Пресет ниже меняет весь звук и не сплющивает.") }
            if ((c.visibility == View.VISIBLE) != vis) c.visibility = if (vis) View.VISIBLE else View.GONE }
        return c }
    fun MainActivity.limTab(): LinearLayout {
        val col = u.col(0, 12); val lm = P.lim
        if (!P.hp()) col.addView(ceilCard())
        val c = paint(u.card(), "lim"); execRow(c, "lim"); c.addView(u.switch(if (P.hp()) "Лимитер — защита от перегруза" else "Лимитер — защита магнитолы и динамиков", lm.on, "Не даёт сигналу превысить потолок, без щелчков") { lm.on = it; Engine.changed() })
        val limEng = Caps.who(P, "lim") == "engine"
        // в темах по макету «что поджимается» — внутри графика лимитера (ниже); в старых темах графика нет — отдельной полосой
        if (limEng && !Skin.modern) c.addView(SqueezeView(this, "lim"))
        val pr = u.row(6); for (q in LimPresets.list) pr.addView(u.chip(HpLabels.name("lim", q.id, q.name), lm.on && lm.preset == q.id) { if (lm.on && lm.preset == q.id) { lm.on = false; if (q.id == "safe") P.bass.limOn = false } else { lm.apply(q.id); if (q.id == "safe") P.bass.limOn = true }; Engine.changed(); show() })
        c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(pr) })
        LimPresets.list.firstOrNull { it.id == lm.preset }?.let { c.addView(u.note(L.t(HpLabels.name("lim", it.id, it.name)) + ": " + L.t(HpLabels.about("lim", it.id, it.about)), 1)) }
        c.addView(u.switch("Сначала — лимитер низа", lm.bassFirst, "Если пик получается из-за баса или бочки, убавляется только низ (ниже 140 Гц) — ровно настолько, чтобы влезть под потолок. Голос, гитары и тарелки на ударе не проседают и звук не «качается»; общий лимитер почти не работает. Уровень при этом не убавляется — запас не нужен.") { lm.bassFirst = it; lm.preset = ""; Engine.changed(); show() })
        c.addView(u.switch("🛡 Не упираться в потолок", lm.guard, "Если лимитер (или лимитер низа) начинает резать постоянно, а не только редкие пики, вход плавно убавляется — звук остаётся живым и объёмным, бас не съедается. Выключи, если хочешь сознательно упереться в потолок (плотно, «радийно»).") { lm.guard = it; Engine.changed(); show() })
        if (P.softCeil()) c.addView(u.mut("Сейчас включён «Режим мягкого звука» — «Не упираться в потолок» не действует, мягкость лимитера всегда включена."))
        if (lm.guard && lm.on) { val gt = u.mut(""); c.addView(gt); val pv = live; live = { pv?.invoke(); gt.text = if (Procs.guardDb < 0.05) L.t("Сейчас: лимитер ловит только пики") else L.t("Сейчас убавлено на входе:") + String.format(" %.1f ", Procs.guardDb).replace('.', ',') + L.t("дБ") } }
        if (!P.hp()) c.addView(u.mut("Лимитер и «Не упираться в потолок» берегут от цифрового перегруза, но не от перегруза усилителя магнитолы: если динамики хрипят рано — опусти «Громкость DSP» (вкладка «Громкость») на 3–6 дБ, а громкость добавь ручкой магнитолы."))
        if (Skin.modern) { val lgr = LimGraph(this).apply { lim = lm; spec = if (limEng || Caps.engine(P)) SqueezeStrip("lim") else null }
            lgr.onEdit = { fin -> eqApply(fin); if (fin) show() else u.syncSliders(lgr.rootView) }
            c.addView(lgr, u.lp(-1, u.dp((if (isWide()) 190 else 210) + (if (limEng) 100 else 0))))
            c.addView(u.mut(if (lm.on) "График можно тянуть пальцем: полка — потолок, наклонная линия — усиление на входе." else "Включи лимитер — и график можно будет править пальцем.")) }
        val own: (Boolean) -> Unit = { f -> lm.preset = ""; eqApply(f) }
        c.addView(u.slider("Потолок", -12.0, 0.0, 0.5, lm.ceil, { String.format("%.1f дБ", it) }, { lm.ceil }) { v, f -> lm.ceil = v; own(f) })
        c.addView(u.slider("Усиление на входе (громче)", 0.0, 12.0, 0.5, lm.drive, { if (it < 0.05) "выкл" else String.format("+%.1f дБ", it) }, { lm.drive }) { v, f -> lm.drive = v; own(f) })
        c.addView(u.mut("Поднимает всю песню, а лимитер не даёт пикам выйти за потолок — тихие записи становятся громче без хрипа. Больше +6 дБ — звук плотный, но плоский."))
        c.addView(u.switch("Мягкое ограничение пиков", lm.softOn, "Короткие пики (удар малого барабана) не давятся усилением, а плавно скругляются — громче и теплее, без «проседаний» звука. Выключи — пики срезаются строго по потолку.") { lm.softOn = it; Engine.changed(); show() })
        if (lm.softOn) c.addView(u.slider("Мягкость", 0.0, 1.0, 0.05, lm.soft, { if (it < 0.02) "выкл" else "${(it * 100).roundToInt()} %" }) { v, f -> lm.soft = v; own(f) })
        c.addView(u.slider("Отпускание", 10.0, 500.0, 5.0, lm.rel, { "${it.toInt()} мс" }) { v, f -> lm.rel = v; own(f) })
        c.addView(u.slider("Удержание", 0.0, 50.0, 1.0, lm.hold, { if (it < 0.5) "выкл" else "${it.toInt()} мс" }) { v, f -> lm.hold = v; own(f) })
        c.addView(u.mut("После пика усиление ждёт это время и только потом возвращается — на басу звук не «дрожит»."))
        c.addView(u.slider("Просмотр вперёд (без щелчков)", 1.0, 10.0, 0.5, lm.look, { String.format("%.1f мс", it) }) { v, f -> lm.look = v; own(f) })
        c.addView(u.switch("Пики между сэмплами (True Peak)", lm.tp, if (P.hp()) "Настоящая волна на выходе бывает выше, чем цифры в записи (до +3 дБ на верхах) — Bluetooth-кодек и наушники хрипят, хотя «по цифрам» всё чисто. Лимитер видит и такие пики." else "Настоящая волна на выходе бывает выше, чем цифры в записи (до +3 дБ на верхах) — усилитель магнитолы хрипит, хотя «по цифрам» всё чисто. Лимитер видит и такие пики.") { lm.tp = it; Engine.changed() })
        c.addView(u.btn("↩ Как на сайте") { P.resetLim(); Engine.changed(); show() })
        col.addView(c)
        val v = u.card(); v.addView(u.h("Перегрузка по громкости ТВОЕЙ магнитолы"))
        v.addView(u.mut("Шкала 0–${P.radioMax}, хрип с ${P.radioClip} (с сайта «Моя магнитола» или выстави сам ниже). Рабочая — до ${P.radioClip - 2}."))
        v.addView(u.slider("Шкала громкости магнитолы (максимум)", 15.0, 60.0, 1.0, P.radioMax.toDouble(), { it.toInt().toString() }) { x, f -> P.radioMax = x.toInt(); if (P.radioClip > P.radioMax) P.radioClip = P.radioMax; if (f) { Engine.changed(); show() } })
        v.addView(u.slider("Хрип начинается с деления", 5.0, P.radioMax.toDouble(), 1.0, P.radioClip.toDouble(), { it.toInt().toString() }) { x, f -> P.radioClip = x.toInt(); if (f) { Engine.changed(); show() } })
        v.addView(u.mut("Эти два числа ничего не режут в звуке — это подсказка по шкале громкости. Динамику съедает лимитер, когда в него упираются пики; против этого — «Запас под динамику» ниже."))
        v.addView(dynHeadSlider())
        run { val chipNow = P.eqChipNow() || P.chipFxNow(); val boost = P.chipBoostDb()
            v.addView(u.switch("Запас под эквалайзер чипа", P.chipHead, L.t("Выкл (обычно): чип только вырезает — все подъёмы эквалайзера и бас-буст делает приложение до лимитера: чип не перегружается (нет треска), громкость та же. Вкл: все подъёмы и бас-буст делает чип, а звук приходит в него тише ровно на самый большой подъём — прибавь громкость магнитолы.")) { x -> P.chipHead = x; Engine.changed(); show() })
            v.addView(u.mut(if (!chipNow) L.t("Сейчас эквалайзер и бас-буст делает не чип — запас не нужен и не работает.")
                else if (boost < 0.05) L.t("Подъёмов в чипе сейчас нет — запас 0 дБ.")
                else L.t("Самый большой подъём в чипе:") + String.format(" +%.1f ", boost) + L.t("дБ") + (if (P.chipHead) " → " + L.t("звук в чип") + String.format(" −%.1f ", boost) + L.t("дБ") else " · " + L.t("остальное — приложение до лимитера")), 12.5).apply { visibility = View.VISIBLE }) }
        val bar = VolumeBar(this).apply { max = P.radioMax; clip = P.radioClip }; v.addView(bar, u.lp(-1, u.dp(110)))
        val mx = P.sumMax() + P.preGain + P.headDb()
        v.addView(u.note("✔ На ${P.radioClip - 3}/${P.radioMax} с текущим EQ — чисто" + (if (mx > 0) ", но запас всего ${String.format("%.1f", -mx + 3)} дБ" else ""), 1))
        v.addView(u.note("⚠ На ${P.radioClip - 1}/${P.radioMax} лимитер будет работать постоянно — звук станет «плоским».", 2))
        v.addView(u.note("✖ На ${P.radioClip}/${P.radioMax} и выше — хрип магнитолы, даже с лимитером. Убавь бас или громкость.", 3))
        if (!P.hp()) col.addView(v)   // шкала и хрип магнитолы — только у машины
        val st = u.card(); val hits = u.kv("Срабатываний (наш движок)", "—"); st.addView(hits)
        // «где хрип» — по ступеням за последнюю минуту: сама запись, до лимитера, выход приложения, вход чипа магнитолы. Только замер
        val cw = u.mut(""); st.addView(u.text(L.t("Где хрип (за минуту)"), 13.5, C.text, true).apply { setPadding(0, u.dp(8), 0, 0) }); st.addView(cw)
        st.addView(u.mut(L.t("Перегруз «до лимитера» — норма: его ловит лимитер. Хрип — если «на выходе» не ноль или запас в чипе ниже нуля. Хрип при чистом выходе и запасе — это уже усилитель магнитолы на высокой громкости.")))
        st.addView(u.btn("↺ " + L.t("Считать заново")) { Clip.reset(); cw.text = "" })
        col.addView(st)
        fun clipText(): String { if (Clip.blocks == 0 || !Engine.internalEq()) return L.t("движок сейчас не обрабатывает звук — замера нет")
            val sb = StringBuilder()
            sb.append(L.t("запись уже на 0 дБ")).append(": ").append(if (Clip.inFull == 0) L.t("нет") else "${Clip.inFull} " + L.t("раз")).append('\n')
            sb.append(L.t("до лимитера выше 0 дБ")).append(": ").append(if (Clip.preOver == 0) L.t("нет") else "${Clip.preOver} " + L.t("раз") + String.format(", +%.1f ", Clip.preMaxDb) + L.t("дБ")).append('\n')
            sb.append(L.t("на выходе приложения")).append(": ").append(if (Clip.outOver == 0) "✔ " + L.t("чисто") else "✖ ${Clip.outOver} " + L.t("перегрузов")).append('\n')
            // EQ / бас-буст чипа после приложения: пик выхода + самый большой подъём в чипе — запас до потолка чипа (оценка)
            if (P.eqChipNow() || P.chipFxNow()) { val up = (P.chipCurve?.maxOrNull() ?: 0.0).coerceAtLeast(0.0) + (if (P.chipFxNow() && P.chipBbOn()) P.bbDb else 0.0)
                val head = -(Procs.peak + up); sb.append(L.t("запас в чипе магнитолы (оценка)")).append(": ").append(if (Procs.peak < -90) "—" else String.format("%+.1f ", head) + L.t("дБ") + (if (head < 0) " ⚠" else "")) }
            return sb.toString().trimEnd() }
        val pvC = live; live = { pvC?.invoke(); cw.text = clipText() }
        val pvL = live; live = { pvL?.invoke(); (hits.getChildAt(1) as TextView).text = if (Engine.internalEq()) "${Procs.limHits} · макс. −${String.format("%.1f", Procs.limCut)} дБ" + (if (P.lim.bassFirst) " · " + L.t("низ") + " −" + String.format("%.1f", Procs.bassLimCut) + " " + L.t("дБ") else "") else "считает Android (общий выход)" }
        return col
    }

    /** Компрессор и лимитер одного канала (угла) — и в машине, и в наушниках; пресеты под тип динамика. */
    fun MainActivity.dynCard(cr: Corner, refill: () -> Unit): View {
        val dc = u.card(); dc.addView(u.text("Компрессор и лимитер канала", 14, C.text, true))
        val pr = u.row(6); val cur = if (!cr.cOn && !cr.lOn) "off" else cr.dynP
        for (q in ChanDynPresets.list) pr.addView(u.chip(q.name, cur == q.id) { ChanDynPresets.apply(cr, if (cur == q.id && q.id != "off") "off" else q.id); Engine.changed(); refill() })
        dc.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(pr) })
        dc.addView(u.switch("Компрессор канала", cr.cOn, null) { cr.cOn = it; cr.dynP = ""; Engine.changed(); refill() })
        if (cr.cOn) {
            dc.addView(u.slider("Порог", -50.0, 0.0, 1.0, cr.cThr, { String.format("%.0f дБ", it) }) { v, f -> cr.cThr = v; cr.dynP = ""; eqApply(f) })
            dc.addView(u.slider("Степень", 1.0, 10.0, 0.5, cr.cRat, { String.format("%.1f:1", it) }) { v, f -> cr.cRat = v; cr.dynP = ""; eqApply(f) })
            dc.addView(u.slider("Атака", 1.0, 100.0, 1.0, cr.cAtt, { "${it.toInt()} мс" }) { v, f -> cr.cAtt = v; cr.dynP = ""; eqApply(f) })
            dc.addView(u.slider("Спад", 20.0, 1000.0, 10.0, cr.cRel, { "${it.toInt()} мс" }) { v, f -> cr.cRel = v; cr.dynP = ""; eqApply(f) })
            dc.addView(u.slider("Компенсация громкости", 0.0, 12.0, 0.5, cr.cPost, { String.format("+%.1f дБ", it) }) { v, f -> cr.cPost = v; cr.dynP = ""; eqApply(f) })
        }
        dc.addView(u.switch("Лимитер канала", cr.lOn, "Динамик этого канала не получит сигнал выше потолка") { cr.lOn = it; cr.dynP = ""; Engine.changed(); refill() })
        if (cr.lOn) {
            dc.addView(u.slider("Потолок", -12.0, 0.0, 0.5, cr.lCeil, { String.format("%.1f дБ", it) }) { v, f -> cr.lCeil = v; cr.dynP = ""; eqApply(f) })
            if (!P.hp()) dc.addView(u.slider("Отпускание", 10.0, 500.0, 5.0, cr.lRel, { "${it.toInt()} мс" }) { v, f -> cr.lRel = v; cr.dynP = ""; eqApply(f) })
        }
        return dc
    }

