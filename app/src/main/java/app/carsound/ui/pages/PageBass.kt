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

// Звук: страница «Звук» (старые темы), бас (мягкость, компрессор баса, защита), чип: бас-буст/Loudness, тембр.
// Функции экрана — расширения MainActivity (состояние экрана — в MainActivity.kt).

    // ---------------- 2. Звук: EQ / компрессор / лимитер / задержки и сцена ----------------
    fun MainActivity.soundPage(): View {
        if (Skin.modern) return modernSound()
        val c = u.col(0, 0); c.addView(topBar("Звук"))
        val tabs = u.row(6); tabs.setPadding(u.dp(14), u.dp(10), u.dp(14), 0)
        for ((k, t) in listOf("eq" to "Эквалайзер", "comp" to "Компрессор", "lim" to "Лимитер", "bass" to "Бас", "space" to "Пространство", "scene" to "Задержки и сцена")) {
            tabs.addView(u.chip(t, soundTab == k) { soundTab = k; show() })
        }
        // «Чистый звук» — компактно, в ряду вкладок: подсвечен, только когда звук уже чистый; иначе пишет, что именно уберёт
        tabs.addView(cleanChip())
        if (lowScreen() && soundTab == "scene") { tabs.addView(View(this).apply { setBackgroundColor(C.line) }, LinearLayout.LayoutParams(u.dp(1), u.dp(22))); for (ch in listenChips()) tabs.addView(ch) }
        c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tabs) })
        val body = when (soundTab) { "comp" -> compTab().also { it.addView(qualityCard()); it.addView(flatCard(), 0) }; "lim" -> limTab().also { it.addView(flatCard(), 0) }; "bass" -> bassTab(); "space" -> spaceTab(); "scene" -> sceneTab(); "quad" -> quadTab(); else -> eqTab().also { it.addView(listenHead(), 0) } }
        c.addView(u.scroll(body.apply { setPadding(u.dp(14), u.dp(12), u.dp(14), u.dp(20)) }).also { curScroll = it }, u.lp(-1, 0, 1f)); return c
    }

    /** «Чистый звук»: подсвечен, только когда звук уже чистый; иначе пишет, что именно уберёт. */
    fun MainActivity.cleanChip(): View { val dirty = P.dirtyList()
        return u.chip(if (dirty.isEmpty()) "✔ Чистый звук" else L.t("🎯 Чистый звук: убрать") + " " + dirty.joinToString(", ") { L.t(it) }, dirty.isEmpty()) {
            if (dirty.isEmpty()) { Tip.show(this, L.t("Уже чисто: компрессор и динамика каналов выключены")); return@chip }
            P.cleanSound(); Engine.changed(); Tip.show(this, L.t("Готово: ") + dirty.joinToString(", ") { L.t(it) }, true); show() } }
    /** Что значит крутизна — коротко, по-человечески (без «Баттерворт / Линквиц-Райли»). */
    fun MainActivity.slopeTip(sl: Int) = Tip.show(this, L.t(when (sl) { 12 -> "12 дБ/окт — мягкий срез: за октаву от частоты среза звук тише в 4 раза."
        24 -> "24 дБ/окт — крутой срез: за октаву тише в 16 раз. На самой частоте среза −3 дБ."
        else -> if (P.hp()) "24 дБ/окт · стык — такой же крутой, но на частоте среза −6 дБ: ФВЧ и ФНЧ на одной частоте в сумме дают ровный звук, без горба." else "24 дБ/окт · стык — такой же крутой, но на частоте среза −6 дБ: ФВЧ одного динамика и ФНЧ другого на одной частоте (мид + саб, мид + твитер) в сумме дают ровный звук, без горба." }))
    /** Улучшения, которых нет в магнитолах: тонкомпенсация по громкости и «бас без саба». */
    /** Вкладка «Бас»: пресеты и глубокие настройки баса — мощный, но мягкий, без гула. */
    /** АЧХ «Баса» с точками под палец (объём, гул, мягкость, срез инфранизких). */
    fun MainActivity.bassGraph(b: BassFx): View {
        val box = u.col(0, 4)
        val g = BassCurve(this).apply { this.b = b; live = Caps.who(P, "bass") == "engine" }
        // тянешь точку — ползунки под графиком едут следом; отпустил — страница обновляется (пресеты, подписи)
        g.onEdit = { fin -> eqApply(fin); if (fin) show() else u.syncSliders(g.rootView) }
        box.addView(g, u.lp(-1, u.dp(if (isWide()) 190 else 210)))
        box.addView(u.text(L.t(if (b.on) "Тяни точки пальцем: объём — вверх-вниз, гул — по частоте и вниз, мягкость и срез — по частоте." else "Включи бас-процессор — точки на графике можно будет тянуть пальцем."), 12, C.mut))
        return box
    }
    fun MainActivity.bassTab(): LinearLayout {
        val col = u.col(0, 12); val b = P.bass
        fun ch(f: Boolean) { b.preset = ""; eqApply(f) }
        val c1 = u.card(); c1.addView(u.h("🔊 Бас")); execRow(c1, "bass")
        if (P.direct && Caps.extras(P) && !P.bassEng) c1.addView(u.note(ShizukuBridge.say("«Прямое управление DSP»: подъём «Баса» делает эквалайзер DSP магнитолы, а мягкость, «против гула», компрессор и лимитер баса — движок приложения поверх него (через Shizuku). При первом включении звук на долю секунды плавно переходит в обработку."), 1))
        c1.addView(u.switch("Бас-процессор", b.on, "Свой компрессор баса и инструменты: объём, глубина, без гула, мягкость, тепло, защита динамиков. Работает до общего компрессора — бас больше не «качает» всю песню.") { b.on = it; Engine.changed(); show() })
        val now = u.text("", 13, C.mut); c1.addView(now)
        c1.addView(u.text(L.t("Пресеты"), 13.5, C.mut))
        val pr = u.flow(6); for (q in BassPresets.list) pr.addView(u.chip(q.name, b.on && b.preset == q.id) { if (b.on && b.preset == q.id) b.on = false else { BassPresets.apply(b, q.id); P.bassStack(set = "") }; Engine.changed(); show() }); c1.addView(pr)
        c1.addView(bassGraph(b))
        bassAiRow(c1, b)
        (BassPresets.byId(b.preset) ?: SystemFit.of(P)?.takeIf { b.preset == BassPresets.SYS }?.let { BassPresets.sysPreset(it) })?.let { c1.addView(u.note(L.t(HpLabels.about("bass", it.id, it.about)), 1)) } ?: c1.addView(u.text(L.t("Нажми пресет — потом можно подправить ползунками ниже."), 12.5, C.mut))
        var capInfo: (() -> Unit)? = null   // строка «Эквалайзеры уже поднимают… → процессор добавит…» (режим «Поверх, с пределом»)
        c1.addView(u.slider("Объём баса", -6.0, 12.0, 0.5, b.boost, { String.format("%+.1f дБ", it) }, { b.boost }) { v, f -> b.boost = v; ch(f); capInfo?.invoke() })
        c1.addView(u.slider("Глубина (саб, 45 Гц)", 0.0, 10.0, 0.5, b.sub, { if (it < 0.05) "выкл" else String.format("+%.1f дБ", it) }) { v, f -> b.sub = v; ch(f); capInfo?.invoke() })
        // как сочетаться с эквалайзерами: по умолчанию «вместо» — подъёмы не складываются, мягкость остаётся мягкостью
        val eqLow = P.eqBassDb(b.fc); val (be, se) = b.eff(P.bassEqLow(), P.capNow())
        c1.addView(u.text(L.t("Как сочетать с эквалайзерами"), 13.5, C.mut))
        val mr = u.flow(6)
        for ((k, t) in listOf("max" to "Вместо EQ (не складывать)", "cap" to "Поверх, с пределом", "add" to "Поверх")) mr.addView(u.chip(t, b.eqMode == k) { b.eqMode = k; b.eqAware = k == "cap"; Engine.changed(); show() })
        c1.addView(mr)
        when (b.eqMode) {
            "max", "add" -> if (P.bstOn) c1.addView(u.note("«Бас-бустер» работает только в «Поверх, с пределом».", 2))
        }
        when (b.eqMode) {
            "max" -> c1.addView(u.text(L.t("В басу берётся большее — эквалайзер или «Бас», а не сумма: где «Бас» поднимает сильнее, эквалайзер уступает ему; вырезы эквалайзера (против резонансов) остаются. Твои значения эквалайзера не меняются — выключишь «Бас», и всё как было."), 12.5, C.mut))
            "cap" -> { val info = u.text("", 12.5, C.mut)
                // пересчёт на ходу: раньше строка менялась только после ухода со страницы и возврата
                capInfo = { val eqLow = P.eqBassDb(b.fc); val (be, se) = b.eff(P.bassEqLow(), P.capNow()); val cut = maxOf(0.0, be) + se < maxOf(0.0, b.boost) + b.sub - 0.05
                    info.text = L.t("Эквалайзеры уже поднимают бас на") + String.format(" +%.1f ", eqLow).replace('.', ',') + L.t("дБ") + " → " + L.t("процессор добавит") + String.format(" +%.1f ", maxOf(0.0, be) + se).replace('.', ',') + L.t("из") + String.format(" +%.1f ", maxOf(0.0, b.boost) + b.sub).replace('.', ',') + L.t("дБ") + (if (cut) " (" + L.t("урезано, чтобы не было пика") + ")" else ""); info.setTextColor(if (cut) C.yel else C.mut) }
                // предел — фактический: выше того, что реально дают эквалайзеры и «Бас» (их фильтры упираются в +12…+15), ползунок не ведёт —
                // там он ничего не менял (было до +30 всегда). Дальше, до +30, — только с «Бас-бустером» (тумблер ниже)
                val capBox = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL }; var capHi = -1.0
                fun capTop() = if (P.bstOn) 30.0 else maxOf(7.0, kotlin.math.ceil(P.bassNatural() - 1e-9))
                fun capSlider() { capHi = capTop(); capBox.removeAllViews()
                    val cur = if (P.bstOn) P.bstCap else minOf(b.cap, capHi)
                    capBox.addView(u.slider("Предел подъёма баса (всего)", 6.0, capHi, 1.0, cur, { "+${it.toInt()} дБ" }) { v, f -> if (P.bstOn) P.bstCap = v else b.cap = v; eqApply(f); capInfo?.invoke() }) }
                capSlider(); c1.addView(capBox)
                val pvCap = capInfo; capInfo = { pvCap?.invoke(); if (capTop() != capHi) capSlider() }
                capInfo?.invoke(); c1.addView(info)
                c1.addView(u.switch("Бас-бустер: предел до +30 дБ", P.bstOn, "Сверх того, что дают эквалайзеры и «Бас», бас поднимается как отдельным бас-бустером: середина и верх тише на эту разницу, низ остаётся у потолка. Громче 0 дБ выход не бывает — цифра не хрипит. Добери ту же разницу ручкой магнитолы — бас станет громче на столько же. Усилитель получит больше баса: на громкости следи за хрипом («Защита»).") {
                    // включили — предел тот, что действует сейчас: звук не меняется, пока не двинешь ползунок
                    P.bstOn = it; if (it) P.bstCap = minOf(b.cap, P.bassNatural()).coerceIn(6.0, 30.0); Engine.changed(); show() })
                if (P.bstOn) { val bt = u.text("", 13.0, C.text); c1.addView(bt); var limAvg = 0.0; var hot = 0
                    fun btText() { val nb = P.boosterDb(); val run = System.nanoTime() - Procs.loadAt < 1_000_000_000L
                        if (run) { limAvg = limAvg * 0.8 + Procs.limNow * 0.2; hot = if (limAvg > 3.0) hot + 1 else 0 }
                        bt.text = if (nb < 0.05) L.t("Сейчас бустер не добавляет: эквалайзеры и «Бас» уже дают этот предел.")
                            else L.t("Сейчас середина тише на") + String.format(" %.1f ", nb).replace('.', ',') + L.t("дБ") + " — " + L.t("добери ручкой магнитолы.") +
                                (if (run) " " + L.t("Лимитер срезал") + String.format(" %.1f ", limAvg).replace('.', ',') + L.t("дБ") + "." else "") +
                                (if (hot >= 8) " " + L.t("Низ уже у потолка, дальше только площе — убавь предел или объём «Баса».") else "")
                        bt.setTextColor(if (hot >= 8) C.yel else C.text) }
                    btText(); val pvBt = live; live = { pvBt?.invoke(); btText() } }
                c1.addView(u.text(L.t("Пресеты ставят предел сами — у каждого свой: подъём пресета и запас под твой эквалайзер (у голоса и SQ — меньше, у баса и SPL — больше). Предел считается на каждой частоте: подъём EQ выше 100 Гц не отнимает саб. Ползунок — не выше того, что реально дают эквалайзеры и «Бас»; дальше, до +30 дБ, — только с «Бас-бустером»."), 12.0, C.mut)) }
            else -> c1.addView(u.text(L.t("Подъёмы складываются: эквалайзер") + String.format(" +%.1f ", eqLow).replace('.', ',') + "+ " + L.t("«Бас»") + String.format(" +%.1f ", maxOf(0.0, b.boost) + b.sub).replace('.', ',') + L.t("дБ") + ". " + L.t("Пики ловят компрессор баса, потолок и лимитер."), 12.5, if (eqLow + b.boost + b.sub > 15) C.yel else C.mut))
        }
        c1.addView(u.slider("Раздел: что считается басом", 50.0, 200.0, 5.0, b.fc, { "${it.toInt()} Гц" }) { v, f -> b.fc = v; ch(f) })
        c1.addView(u.switch("Бас в моно", b.mono, if (P.hp()) "Ниже раздела — одинаково в оба уха: плотнее, бас по центру головы, без гула от противофазы." else "Ниже раздела — одинаково в оба канала: плотнее, не «гуляет» по салону, меньше гула от противофазы.") { b.mono = it; b.preset = ""; Engine.changed(); show() })
        c1.addView(u.btn("↩ Бас выключить и сбросить") { val n = BassFx(); n.copyTo(b); Engine.changed(); show() })
        col.addView(gate(c1, "bass"))
        val c2 = u.card(); c2.addView(u.h("☁️ Мягкость и без гула")); bassOffNote(c2, b)
        c2.addView(u.text(L.t("Мощный, но мягкий и обволакивающий бас — это: глубина есть, гула нет, «зубов» нет. Эти ручки за это отвечают."), 12.5, C.mut))
        c2.addView(u.text(L.t("Пресеты мягкости"), 13.5, C.mut))
        val sp = u.flow(6); val sNow = BassSoftPresets.match(b, P)
        // пресет мягкости ставит только эти ручки (объём, глубина, компрессор и лимитер баса — как были); бас-процессор выключен — включается без своего компрессора
        for (q in BassSoftPresets.list) sp.addView(u.chip(HpLabels.name("bsoft", q.id, q.name), b.on && sNow == q.id) { if (!b.on) { b.on = true; b.cOn = false; b.preset = ""
                // «Бас» был выключен и объёма нет: мягкости нечего смягчать (замер: «Бархат» менял звук на 0,6 дБ) — немного баса, как в «Мягком»
                if (b.boost == 0.0 && b.sub == 0.0) { b.boost = 3.0; b.sub = 2.0 } }
            BassSoftPresets.apply(b, P, q.id); b.preset = ""; Engine.changed(); show() })
        c2.addView(sp)
        BassSoftPresets.byId(sNow)?.takeIf { b.on }?.let { c2.addView(u.note(L.t(HpLabels.about("bsoft", it.id, it.about)), 1)) }
        c2.addView(bassGraph(b))
        c2.addView(u.slider("Против гула", -12.0, 0.0, 0.5, b.boomCut, { if (it > -0.05) "выкл" else String.format("%.1f дБ", it) }, { b.boomCut }) { v, f -> b.boomCut = v; ch(f) })
        c2.addView(u.slider("Где гудит", 70.0, 220.0, 5.0, b.boomF, { "${it.toInt()} Гц" }, { b.boomF }) { v, f -> b.boomF = v; ch(f) })
        c2.addView(u.slider("Ширина вырезки гула", 0.5, 3.0, 0.1, b.boomQ, { String.format("Q %.1f", it) }) { v, f -> b.boomQ = v; ch(f) })
        c2.addView(u.slider("Мягкость (без «зубов»)", 0.0, 100.0, 5.0, b.smooth, { "${it.toInt()} %" }, { b.smooth }) { v, f -> b.smooth = v; ch(f) })
        c2.addView(u.slider("Тепло (мягкая сатурация)", 0.0, 100.0, 5.0, b.warm, { if (it < 1) "выкл" else "${it.toInt()} %" }) { v, f -> b.warm = v; ch(f) })
        c2.addView(u.slider("Бас без саба (гармоники)", 0.0, 1.0, 0.05, P.vBass, { if (it < 0.02) "выкл" else "${(it * 100).roundToInt()} %" }) { v, f -> P.vBass = v; eqApply(f) })
        // с сабом гармоники не нужны (сборка 184, замер на трубе 30 см: хрип на тоне 47 Гц −24 → −44 дБ при «выкл») — подсказка; ползунок сам не трогаем
        if (!P.hp() && P.vBass > 0.02 && runCatching { SystemFit.of(P)?.sub }.getOrNull() == true) c2.addView(u.note("С сабом гармоники не нужны: низ играет саб, а гармоники выше 0,5 кГц звучат жужжанием — хрип на басу. Лучше «выкл».", 2))
        c2.addView(u.text(L.t("Тепло — бас становится слышнее и круглее на небольших динамиках. Бас без саба — ухо достраивает низ по его гармоникам (как MaxxBass), когда саба нет. Гудит на одной ноте — найди её ползунком «Где гудит» и убавь «Против гула»."), 12.5, C.mut))
        col.addView(gate(c2, "bassfx"))
        val c3 = u.card(); c3.addView(u.h("🗜 Компрессор баса")); bassOffNote(c3, b)
        c3.addView(u.switch("Компрессор баса", b.cOn, "Держит бас ровным: громкие удары не перегружают, тихие ноты не пропадают. Медленная атака — удар бочки остаётся живым.") { b.cOn = it; if (it) b.on = true; b.preset = ""; Engine.changed(); show() })
        // пресеты компрессора баса (как у мягкости и лимитера): нажал — включился с этими настройками, нажал ещё раз — выключился
        c3.addView(u.text(L.t("Пресеты компрессора"), 13.5, C.mut))
        val cpr = u.flow(6); val cNow = BassCompPresets.match(b)
        for (q in BassCompPresets.list) cpr.addView(u.chip(HpLabels.name("bcomp", q.id, q.name), b.on && cNow == q.id) { if (b.on && cNow == q.id) b.cOn = false else { if (!b.on) b.on = true; BassCompPresets.apply(b, q.id) }; b.preset = ""; Engine.changed(); show() })
        c3.addView(cpr)
        BassCompPresets.byId(cNow)?.takeIf { b.on }?.let { c3.addView(u.note(L.t(HpLabels.about("bcomp", it.id, it.about)), 1)) }
        if (b.cOn) {
            // кривая сжатия баса — как у общего компрессора: точку порога и края тянут пальцем
            val cp = Comp().apply { on = true; thr = b.thr; ratio = b.ratio; knee = b.knee; auto = b.auto; post = b.post }
            // спектр — когда сжатие и лимитер «Баса» делает движок (в «Прямом» с петлёй подъём «Баса» в кривой, а динамика — движок)
            val eng = Caps.who(P, "bassdyn") == "engine"
            val cg = CompGraph(this).apply { comp = cp; spec = if (eng) SqueezeStrip("bassc") else null
                // график рисует копию настроек «Баса» — перед каждым кадром берёт свежие (ползунки двигают точки сразу)
                pull = { cp.thr = b.thr; cp.ratio = b.ratio; cp.knee = b.knee; cp.auto = b.auto; cp.post = b.post }
                liveIn = { if (b.on) Procs.bassIn else null }; liveRed = { Procs.bassRed } }
            cg.onEdit = { fin -> b.thr = cp.thr; b.ratio = cp.ratio; b.auto = cp.auto; b.post = cp.post; ch(fin); if (fin) show() else u.syncSliders(cg.rootView) }
            c3.addView(cg, u.lp(-1, u.dp((if (isWide()) 200 else 220) + (if (eng) 100 else 0))))
            c3.addView(u.text(L.t("Тяни кружочки пальцем: белая точка — порог, справа — степень сжатия, слева — громкость. Мимо кружочков страница листается."), 12, C.mut))
            c3.addView(u.slider("Порог", -40.0, 0.0, 1.0, b.thr, { "${it.toInt()} дБ" }, { b.thr }) { v, f -> b.thr = v; ch(f) })
            c3.addView(u.slider("Степень", 1.0, 10.0, 0.5, b.ratio, { String.format("%.1f : 1", it) }, { b.ratio }) { v, f -> b.ratio = v; ch(f) })
            c3.addView(u.slider("Атака", 1.0, 100.0, 1.0, b.atk, { "${it.toInt()} мс" }) { v, f -> b.atk = v; ch(f) })
            c3.addView(u.slider("Восстановление", 40.0, 1000.0, 10.0, b.rel, { "${it.toInt()} мс" }) { v, f -> b.rel = v; ch(f) })
            c3.addView(u.slider("Колено (мягкость сжатия)", 0.0, 20.0, 1.0, b.knee, { "${it.toInt()} дБ" }) { v, f -> b.knee = v; ch(f) })
            c3.addView(u.switch("Компенсация громкости — авто", b.auto, "Сжатый бас не становится тише.") { b.auto = it; if (!it) b.post = b.makeup(); b.preset = ""; Engine.changed(); show() })
            if (!b.auto) c3.addView(u.slider("Компенсация громкости", 0.0, 9.0, 0.5, b.post, { String.format("+%.1f дБ", it) }, { b.post }) { v, f -> b.post = v; ch(f) })
        }
        if (b.cOn) c3.addView(u.note(L.t("Пока работает компрессор баса, общий компрессор бас не трогает (ниже раздела ${b.fc.toInt()} Гц) — бас и остальное сжимаются раздельно, каждый своим компрессором: сжатия не складываются, мягкий бас остаётся мягким."), 1))
        col.addView(gate(c3, "bassdyn"))
        val c4 = u.card(); c4.addView(u.h("🛡 Защита")); bassOffNote(c4, b)
        if (b.on) c4.addView(bassGraph(b))
        c4.addView(u.slider("Срез инфранизких", 0.0, 45.0, 1.0, b.subsonic, { if (it < 10) "выкл" else "${it.toInt()} Гц" }, { b.subsonic }) { v, f -> b.subsonic = v; ch(f) })
        c4.addView(u.text(L.t("То, что ниже, динамики не играют — только греются и болтаются. Срез делает бас чище и громче без хрипа."), 12.5, C.mut))
        // пресеты среза — по самому низкому динамику в машине
        val ssr = u.flow(6); val sNow0 = SubsonicPresets.match(b.subsonic)
        // в наушниках саба и дверей нет — пресеты среза только для машины
        if (!P.hp()) for (q in SubsonicPresets.list) ssr.addView(u.chip(q.name, sNow0 == q.id) { b.subsonic = if (sNow0 == q.id) 0.0 else q.hz; if (b.subsonic > 0) b.on = true; b.preset = ""; Engine.changed(); show() })
        if (!P.hp()) c4.addView(ssr)
        SubsonicPresets.list.firstOrNull { it.id == sNow0 && !P.hp() }?.let { c4.addView(u.note(L.t(it.about), 1)) }
        // защита от просадки питания и хрип усилителя на громкости — здесь, во вкладке «Защита» (сборка 183; раньше просадка была в «Лимитере
        // баса», а порог хрипа — только в настройках): в машине (в наушниках питания хватает), от лимитера низа не зависят
        if (!P.hp()) { c4.addView(u.switch("Защита от просадки питания (резкие удары)", b.sag, L.t("Слабое питание магнитолы или усилителя на резком ударе баса (бочка, начало 808) проседает — динамики хрипят, а длинный ровный бас играет чисто. Защита срезает только всплеск удара: он не выше среднего баса больше заданного. Работает на большой громкости (с −18 дБ, полностью — с −6 дБ), ровный бас не трогает.")) { v -> b.sag = v; Engine.changed(); show() })
            if (b.sag) c4.addView(u.slider("Удар выше среднего баса — не больше", 3.0, 12.0, 0.5, b.sagDb, { String.format("%.1f дБ", it) }, { b.sagDb }) { v, f -> b.sagDb = v; eqApply(f) })
            // хрип усилителя на громкости — здесь же (его ищут во вкладке «Бас», когда хрипит на басу): «Динамика от громкости»,
            // порог — тот же, что в Настройки → «Громкость и динамика»
            c4.addView(u.text("Хрип усилителя на громкости", 15, C.text, true).apply { setPadding(0, u.dp(14), 0, u.dp(2)) })
            volDynBlock(c4) }
        col.addView(c4)
        // лимитер баса — отдельный блок, как компрессор баса: свой выключатель, пресеты и настройки
        val c5 = u.card(); c5.addView(u.h("🧱 Лимитер баса")); bassOffNote(c5, b)
        fun lch(f: Boolean) { b.limP = ""; b.preset = ""; eqApply(f) }
        c5.addView(u.switch("Лимитер баса", b.limOn, if (P.hp()) "Бас не поднимется выше потолка, как бы ни крутили объём — наушники не хрипят. Работает отдельно от компрессора баса." else "Бас не поднимется выше потолка, как бы ни крутили объём — динамики и усилитель не хрипят. Работает отдельно от компрессора баса.") { b.limOn = it; if (it) b.on = true; if (it && b.ceil > -0.05) b.ceil = -1.0; b.limP = BassLimPresets.match(b); b.preset = ""; Engine.changed(); show() })
        c5.addView(u.text(L.t("Пресеты лимитера"), 13.5, C.mut))
        val lp = u.flow(6); val lNow = BassLimPresets.match(b)
        for (q in BassLimPresets.list) lp.addView(u.chip(HpLabels.name("blim", q.id, q.name), lNow == q.id) { if (lNow == q.id) b.limOn = false else { BassLimPresets.apply(b, q.id); b.on = true }; b.preset = ""; Engine.changed(); show() })
        c5.addView(lp)
        BassLimPresets.byId(lNow)?.let { c5.addView(u.note(L.t(HpLabels.about("blim", it.id, it.about)), 1)) }
        if (b.limOn) {
            // спектр — когда сжатие и лимитер «Баса» делает движок (в «Прямом» с петлёй подъём «Баса» в кривой, а динамика — движок)
            val eng = Caps.who(P, "bassdyn") == "engine"
            val lg = BassLimGraph(this).apply { this.b = b; spec = if (eng) SqueezeStrip("bassl") else null }
            lg.onEdit = { fin -> eqApply(fin); if (fin) show() else u.syncSliders(lg.rootView) }
            c5.addView(lg, u.lp(-1, u.dp((if (isWide()) 290 else 320) + (if (eng) 100 else 0))))
            c5.addView(u.mut("Тяни кружочки пальцем: потолок, колено — мягкость (левее — поджимает раньше и мягче). Внизу — удар баса во времени: атака, удержание, отпускание. Шарик — где бас сейчас. Мимо кружочков страница листается."))
            c5.addView(u.slider("Потолок баса", -12.0, -0.5, 0.5, if (b.ceil < -0.05) b.ceil else -1.0, { String.format("%.1f дБ", it) }, { if (b.ceil < -0.05) b.ceil else -1.0 }) { v, f -> b.ceil = v; lch(f) })
            c5.addView(u.slider("Атака", 0.5, 30.0, 0.5, b.limAtk, { String.format("%.1f мс", it) }, { b.limAtk }) { v, f -> b.limAtk = v; lch(f) })
            c5.addView(u.mut("Как быстро лимитер поджимает. Быстрее — бас точно не выше потолка; медленнее — удар бочки проходит целиком (редкий выброс поймает общий лимитер)."))
            c5.addView(u.slider("Удержание", 0.0, 100.0, 5.0, b.limHold, { if (it < 0.5) "нет" else "${it.toInt()} мс" }, { b.limHold }) { v, f -> b.limHold = v; lch(f) })
            c5.addView(u.mut("Сколько держит сжатие после пика. 30–35 мс — период самого низа (30 Гц): волна баса не «рвётся», без хрипа. Короче — бас быстрее, но может трещать на 808."))
            c5.addView(u.slider("Отпускание", 20.0, 500.0, 10.0, b.limRel, { "${it.toInt()} мс" }, { b.limRel }) { v, f -> b.limRel = v; lch(f) })
            c5.addView(u.mut("Короче — бас быстрее возвращается после пика (плотнее, но может «дышать»); длиннее — ровнее и мягче."))
            c5.addView(u.slider("Мягкость (колено)", 0.0, 100.0, 5.0, b.limSoft, { if (it < 1) "жёстко" else "${it.toInt()} %" }, { b.limSoft }) { v, f -> b.limSoft = v; lch(f) })
            c5.addView(u.mut("0 % — бас нетронут до самого потолка, потом срез. Больше — начинает поджимать заранее (до 12 дБ до потолка) и плавно: лимитера не слышно, бас круглее."))
            c5.addView(u.text(L.t("Что слушает лимитер"), 13.5, C.mut))
            val dm = u.flow(6)
            dm.addView(u.chip("По пикам", !b.limRms) { b.limRms = false; b.limP = BassLimPresets.match(b); b.preset = ""; Engine.changed(); show() })
            dm.addView(u.chip("По средней громкости", b.limRms) { b.limRms = true; b.limP = BassLimPresets.match(b); b.preset = ""; Engine.changed(); show() })
            c5.addView(dm)
            c5.addView(u.mut(if (b.limRms) "По средней громкости (за 10 мс): короткие щелчки пропускает, длинные басовые ноты держит ровно — мягче, без «дыхания»." else "По пикам: ни один пик баса не выше потолка — надёжнее всего для саба и усилителя."))
            c5.addView(u.btn("↩ Лимитер баса — как по умолчанию") { val on = b.limOn; b.limReset(); b.limOn = on; b.preset = ""; Engine.changed(); show() })
        } else c5.addView(u.mut(if (P.hp()) "Выключен: бас сжимает только компрессор баса (если включён). Включается сам с пресетом лимитера «Бережно»." else "Выключен: бас сжимает только компрессор баса (если включён). Включается сам с пресетом «Защита динамиков»."))
        col.addView(gate(c5, "bassdyn"))
        val pvL = live
        live = { pvL?.invoke(); now.text = if (!b.on) L.t("выключен") else if (quiet()) L.t("нет звука") else L.t("Сжатие баса") + String.format(" −%.1f ", Procs.bassRed).replace('.', ',') + L.t("дБ") + (if (b.limOn) " · " + L.t("лимитер") + String.format(" −%.1f ", Procs.bassCut).replace('.', ',') + L.t("дБ") else "") }
        return col
    }
    /** Чип магнитолы: эквалайзер / бас-буст / Loudness делает сам чип (после громкости, как родная обработка). */
    fun MainActivity.chipFxCard(): View? {
        if (!Ak7604.present(this) || P.hp()) return null
        val c = u.card(); c.addView(u.h("🎛 Чип магнитолы"))
        if (!chipOk()) {
            c.addView(u.mut("Бас-буст, Loudness и эквалайзер может делать сам чип магнитолы — после громкости, как родное приложение, звучит глубже. Работает в режиме «DSP магнитолы» с каналами через чип."))
            c.addView(u.btn("Включить режим чипа…") { page = "set"; subSel["set"] = "Магнитола"; fillRail(); show() }); return c }
        c.addView(u.switch("Бас-буст и Loudness — чипом", P.chipFx, "Бас-буст (54–214 Гц, до +8 дБ) и Loudness делает сам чип — после громкости, как в родном приложении. Настраиваются ниже, как обычно, и полными пресетами.") { P.chipFx = it; P.fxPick = if (it) "chip" else "eng"; Engine.changed(); show() })
        c.addView(u.switch("Эквалайзер — чипом", P.eqChip, "Кривая общего эквалайзера приложения уходит в эквалайзер чипа (шаг 1 дБ). Звучит после громкости, как родная обработка.") { P.eqChip = it; if (it) P.eqLin = false; P.eqPick = if (it) "chip" else if (P.eqLin) "lin" else "eng"; Engine.changed(); show() })
        return c
    }
    fun MainActivity.enhanceCard(): View {
        val c = u.card(); c.addView(u.h("✨ Улучшения звука"))
        execRow(c, "loud"); stackWarn(c)
        // Loudness — кнопка вкл/выкл, как на магнитоле, но умнее: низ и верх по кривым равной громкости (ISO 226),
        // часть — постоянно, часть — растёт на тихой; инфранизкие срезаются, запас под подъём держится сам
        c.addView(u.switch("Loudness", P.smartLoud, if (P.hp()) "Тонкомпенсация, только по-честному: на тихой громкости ухо хуже слышит низ и верх — их подъём растёт по кривым равной громкости (до +15 дБ низа и +6 дБ верха), на громкой остаётся только постоянная часть. Подъём плавный, без «бубнения»; ниже 22 Гц срезается, чтобы не тратить запас на гул." else "Как кнопка Loudness на магнитоле, только по-честному: на тихой громкости ухо хуже слышит низ и верх — их подъём растёт по кривым равной громкости (до +15 дБ низа и +6 дБ верха), на громкой остаётся только постоянная часть. Подъём плавный, без «бубнения»; ниже 22 Гц срезается, чтобы не тратить запас на гул.") { P.smartLoud = it; Engine.changed(); show() })
        val ldNow = u.text("", 12.5, C.mut); val bbNowT = u.text("", 12.5, C.mut)
        if (P.smartLoud && P.ldChipNow()) c.addView(u.note(L.t("Loudness делает чип магнитолы — его собственная кривая, после громкости, как в родном приложении."), 1))
        else if (P.smartLoud) {
            val lc = u.flow(6)
            fun mode(name: String, amt: Double, base: Double) = lc.addView(u.chip(name, kotlin.math.abs(P.smartLoudAmt - amt) < 0.05 && kotlin.math.abs(P.ldBase - base) < 0.05) { if (kotlin.math.abs(P.smartLoudAmt - amt) < 0.05 && kotlin.math.abs(P.ldBase - base) < 0.05) P.smartLoud = false else { P.smartLoudAmt = amt; P.ldBase = base }; Engine.changed(); show() })
            mode("Мягко", 0.7, 1.0); mode("Hi-Fi", 1.0, 2.0); mode("Постоянный", 0.0, 6.0); mode("Мощно", 1.4, 4.0)
            c.addView(lc)
            c.addView(u.slider("Сколько добавлять на тихой", 0.0, 3.0, 0.1, P.smartLoudAmt, { "${(it * 100).roundToInt()} %" }) { v, f -> P.smartLoudAmt = v; eqApply(f) })
            c.addView(u.slider("Постоянно (на любой громкости)", 0.0, 8.0, 0.5, P.ldBase, { if (it < 0.05) L.t("нет") else String.format("+%.1f " + L.t("дБ"), it) }) { v, f -> P.ldBase = v; eqApply(f) })
            c.addView(ldNow)
        }
        c.addView(u.switch("🔊 Бас-буст приложения", P.bbOn, if (P.hp()) "Подъём низа на выбранной частоте — частота, сила и ширина свои, а «умный» режим на большой громкости сам убавляет подъём, чтобы звук не хрипел." else "Подъём низа на выбранной частоте — как Bass Boost магнитолы, но частота, сила и ширина свои, а «умный» режим на большой громкости сам убавляет подъём, чтобы динамики не хрипели.") { P.bbOn = it; Engine.changed(); show() })
        if (P.bbOn) {
            val chipBb = P.chipFxNow()
            if (chipBb) c.addView(u.note(L.t("Бас-буст делает чип магнитолы (после громкости): частоты чипа, до +8 дБ."), 1))
            val hz = u.flow(6); for (f in (if (chipBb) Ak7604.BB_HZ else intArrayOf(40, 54, 60, 68, 86, 108, 134))) hz.addView(u.chip("$f " + L.t("Гц"), kotlin.math.abs(P.bbHz - f) < 0.5) { P.bbHz = f.toDouble(); Engine.changed(); show() }); c.addView(hz)
            c.addView(u.slider("Сила бас-буста", 0.0, if (chipBb) 8.0 else 12.0, if (chipBb) 1.0 else 0.5, P.bbDb, { String.format("+%.1f " + L.t("дБ"), it) }) { v, f -> P.bbDb = v; eqApply(f) })
            val w = u.flow(6); for ((k, t) in listOf(0 to "Узко (точечно)", 1 to "Обычно", 2 to "Широко (мягко)")) w.addView(u.chip(t, P.bbW == k) { P.bbW = k; Engine.changed(); show() }); c.addView(w)
            c.addView(u.switch("Умный: на большой громкости убавляется", P.bbSmart, "До −12 дБ громкости — полный подъём, к максимуму — половина: на тихой бас плотный, на громкой динамики не хрипят.") { P.bbSmart = it; Engine.changed(); show() })
            c.addView(bbNowT)
        }
        gate(c, "loud")
        val prev = live
        live = { prev?.invoke(); val v = Procs.volDb
            ldNow.text = L.t("Сейчас громкость") + " " + String.format("%.0f", v) + " " + L.t("дБ") + " → " + L.t("низ") + " " + String.format("+%.1f", P.loudBassDb(v)) + " · " + L.t("верх") + " " + String.format("+%.1f", P.loudTrebDb(v)) + " " + L.t("дБ")
            bbNowT.text = L.t("Сейчас бас-буст:") + " " + String.format("+%.1f", P.bbNowDb(v)) + " " + L.t("дБ") + " · " + P.bbHz.roundToInt() + " " + L.t("Гц") }
        return c
    }

    /** «Тембр»: 4 широкие ручки поверх эквалайзера — быстро сделать звук плотнее/ярче, не трогая 31 полосу. */
    fun MainActivity.toneCard(): View {
        val c = u.card(); val names = arrayOf("Бас (до 100 Гц)", "Тело (около 300 Гц)", "Голос (около 3 кГц)", "Верх (от 8 кГц)")
        c.addView(u.switch("🎛 Тембр — 4 ручки", P.toneOn, "Быстрая настройка характера звука поверх эквалайзера: бас, тело, голос, верх.") { P.toneOn = it; Engine.changed(); show() })
        execRow(c, "tone")
        if (!P.toneOn && !Skin.modern) return gate(c, "tone")
        val pr = u.row(6); for ((n, g) in TonePresets.list) pr.addView(u.chip(n, P.toneOn && (0..3).all { kotlin.math.abs(P.tone[it] - g[it]) < 0.01 }) { if (P.toneOn && (0..3).all { kotlin.math.abs(P.tone[it] - g[it]) < 0.01 }) P.toneOn = false else { for (i in 0..3) P.tone[i] = g[i]; P.toneOn = true }; Engine.changed(); show() })
        c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(pr) })
        toneAiRow(c)
        for (i in 0..3) c.addView(u.slider(names[i], -12.0, 12.0, 0.5, P.tone[i], { if (kotlin.math.abs(it) < 0.05) "0" else String.format("%+.1f дБ", it) }) { v, f -> P.tone[i] = v; if (!P.toneOn) { P.toneOn = true; if (f) { Engine.changed(); show() } else eqApply(f) } else eqApply(f) })
        val nowT = u.text("", 12.5, C.mut); c.addView(nowT)
        c.addView(u.switch("Мягкость добавки", P.toneSoftOn, "Выключена — добавка тембра всегда целиком, ничего сама не убавляет.") { P.toneSoftOn = it; Engine.changed(); show() })
        if (P.toneSoftOn) c.addView(u.slider("Сколько мягкости", 0.05, 1.0, 0.05, P.toneSoft.coerceAtLeast(0.05), { "${(it * 100).roundToInt()} %" }) { v, f -> P.toneSoft = v; eqApply(f) })
        c.addView(u.mut("Мягко — добавка сама убавляется там, где эта полоса в песне и так громкая: бас плотный, но не бубнит и не забивает лимитер. Жёстко — добавка всегда полная."))
        deEssRows(c)
        c.addView(u.slider("Тонкомпенсация тембра", 0.0, 1.0, 0.05, P.toneLoud, { if (it < 0.03) "выкл" else "${(it * 100).roundToInt()} %" }) { v, f -> P.toneLoud = v; eqApply(f) })
        c.addView(u.mut("Чем тише громкость, тем больше добавляется бас и немного верх — на тихой громкости звук не становится «плоским»."))
        val prev = live
        live = { prev?.invoke(); nowT.text = if (Engine.internalEq()) L.t("Сейчас добавлено:") + " " + (0..3).joinToString("  ") { String.format("%+.1f", Procs.tone[it]) } + " " + L.t("дБ") else "" }
        return gate(c, "tone")
    }


/** «✨ От ИИ» в бас-процессоре: с подтверждением (видно, что поменяется) и с подгонкой под систему с сайта. */
fun MainActivity.bassAiRow(c1: LinearLayout, b: BassFx) {
    val sys = SystemFit.of(P); val fit = SystemFit.active(this, P)
    c1.addView(u.text(L.t("✨ От ИИ") + if (fit != null) " · " + L.t("под твою систему") else "", 13.5, C.mut))
    areaResetBtn("bass", "tone")?.let { c1.addView(it) }
    val pr = u.flow(6)
    val items = (if (sys != null) listOf(BassPresets.sysPreset(sys)) else emptyList()) + BassPresets.ai.filter { HpLabels.shown("bass", it.id) }
    for (q in items) pr.addView(u.chip(q.name, b.on && b.preset == q.id) {
        areaPreset("bass", q.id, q.name, HpLabels.about("bass", q.id, q.about), b.on && b.preset == q.id, { p -> BassPresets.applyP(p.bass, q); if (fit != null && q.id != BassPresets.SYS) SystemFit.fitBass(p.bass, fit); p.bassStack(set = "") },
            { p -> p.bass.on = false }, "✨ Пресет от ИИ: бас добавлен умеренно, с запасом до потолка.", fit != null || q.id == BassPresets.SYS) })
    c1.addView(pr)
}

/** Значения тембра «от ИИ» с учётом системы (если включено «Под мою систему»). */
fun MainActivity.toneAiValues(): List<Triple<String, String, DoubleArray>> {
    val sys = SystemFit.of(P); val fit = SystemFit.active(this, P)
    val l = ArrayList<Triple<String, String, DoubleArray>>()
    if (sys != null) l.add(Triple("✨ Под мою систему", TonePresets.sysAbout(sys), TonePresets.sysTone(sys)))
    for (a in TonePresets.ai) l.add(Triple(HpLabels.name("tone", a.id, a.name), HpLabels.about("tone", a.id, a.about), if (fit != null) SystemFit.fitTone(a.g, fit) else a.g))
    return l
}

fun MainActivity.toneAiRow(c: LinearLayout) {
    val fit = SystemFit.active(this, P)
    c.addView(u.text(L.t("✨ От ИИ") + if (fit != null) " · " + L.t("под твою систему") else "", 13.0, C.mut))
    val pr = u.row(6)
    fun same(g: DoubleArray) = P.toneOn && (0..3).all { kotlin.math.abs(P.tone[it] - g[it]) < 0.01 }
    for ((n, about, g) in toneAiValues()) pr.addView(u.chip(n, same(g)) {
        areaPreset("tone", n, n, about, same(g), { p -> for (i in 0..3) p.tone[i] = g[i]; p.toneOn = true }, { p -> p.toneOn = false },
            "✨ Тембр от ИИ: небольшие сдвиги, запаса до потолка хватает.", fit != null || n == "✨ Под мою систему") })
    c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(pr) })
}

/** Карточка работает только внутри «Баса»: он выключен — сказать об этом и дать включить (подвкладки «Мягкость», «Компрессор баса»,
 *  «Защита», «Лимитер баса» не видят главного выключателя — раньше ручки и пресеты там молча ничего не делали). */
fun MainActivity.bassOffNote(c: LinearLayout, b: BassFx) {
    if (b.on) return
    c.addView(u.note(L.t("«Бас» выключен — эти настройки работают внутри него. Пресеты и выключатели ниже включат его сами."), 2))
    c.addView(u.btn("🔊 " + L.t("Включить «Бас»")) { b.on = true; Engine.changed(); show() })
}
/** Пресеты «Виртуального центра» / «Голоса и ширины» (машина и наушники): нажал — включился с этими значениями, ещё раз — выключился. */
fun MainActivity.vcPresets(c: LinearLayout) {
    val pr = u.flow(6); val now = VcPresets.match(P)
    for (q in VcPresets.list) pr.addView(u.chip(q.name, now == q.id) { if (now == q.id) P.vcOn = false else { P.vcOn = true; P.midDb = q.mid; P.width = q.width }; Engine.changed(); show() })
    c.addView(pr); VcPresets.list.firstOrNull { it.id == now }?.let { c.addView(u.note(L.t(it.about), 1)) }
}
/** «Антишипение»: выключатель и сила. Показывается в «Тембре» и в карточке Bluetooth наушников. */
fun MainActivity.deEssRows(c: LinearLayout) {
    c.addView(u.switch("🐍 Антишипение (шипящие и тарелки)", P.deEss > 0.001, "Убавляет верх только в те моменты, когда шипящие «с/ш/ц» и тарелки выпирают — остальное время звук не меняется. В Bluetooth-наушниках убирает «шуршание» кодека на ярком верхе.") {
        P.deEss = if (it) 0.5 else 0.0; Engine.changed(); show() })
    if (P.deEss > 0.001) c.addView(u.slider("Сила антишипения", 0.1, 1.0, 0.05, P.deEss, { "${(it * 100).roundToInt()} %" }) { v, f -> P.deEss = v; eqApply(f) })
}
