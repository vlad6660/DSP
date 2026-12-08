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

// Режим «DSP магнитолы», прямое управление DSP, режим вывода, громкость DSP.
// Функции экрана — расширения MainActivity (состояние экрана — в MainActivity.kt).

    /** Режим вывода — те же четыре кнопки во всех темах. */
    /** Режим «DSP магнитолы»: где делается каждая настройка канала i — в чипе или в приложении (по сторонам). */
    fun MainActivity.huRouteNote(i: Int): String {
        val ck = P.huChip; val dk = DspLearn.delayKnobs(this)[i] != null; val front = i < 2; val side = chShort[i % 2]
        fun w(kind: String, name: String) = name + ": " + when { kind in ck && DspLearn.kindKnobs(this, kind)[i] != null -> L.t("в чипе ✔"); front -> L.t("в приложении (вся сторона)"); else -> L.t("ждёт чипа") }
        val l = ArrayList<String>()
        l.add(L.t("Задержка") + ": " + if (dk) L.t("в чипе ✔") else L.t("не выучена"))
        l.add(w("lvl", L.t("Уровень"))); l.add(w("inv", L.t("Фаза"))); l.add(w("hp", L.t("ФВЧ"))); l.add(w("lp", L.t("ФНЧ")))
        l.add(L.t("Эквалайзер, компрессор, лимитер канала") + ": " + if (front) L.t("в приложении (вся сторона)") else L.t("ждёт разбора чипа"))
        return L.t("DSP магнитолы") + " · " + L.t(chShort[i]) + "\n" + l.joinToString("\n") + if (!front) "\n" + L.t("Пока чип не умеет — тыл звучит с настройками стороны") + " (" + L.t(side) + ")." else ""
    }
    /** Карточка режима «DSP магнитолы» на главной: что уже в чипе, что в приложении. */
    fun MainActivity.huCard(): View { val c = u.col(0, 4).apply { background = u.bgr(C.card, 12); setPadding(u.dp(12), u.dp(10), u.dp(12), u.dp(10)) }
        val dk = DspLearn.delayKnobs(this).count { it != null }; val ck = P.huChip
        // режим включён, а DSP на этом устройстве нет (например, настройки перенесены с магнитолы на телефон) — сказать прямо
        if (!dspFound()) { c.addView(u.note(L.t("⚠ DSP магнитолы на этом устройстве не найден — задержки и каналы сейчас не применяются."), 3))
            c.addView(u.btn(L.t("Выбрать «Как DSP · 2 канала»"), true) { if (Remote.isClient()) Remote.cmd(this, "out", "2m") else HuCtl.out(this, "2m", this); show() }); return c }
        c.addView(u.text(L.t("DSP магнитолы") + " · " + L.t("задержки в чипе") + ": $dk/4", 13, if (dk == 4) C.grn else C.yel, true))
        c.addView(u.text(ShizukuBridge.say(Caps.path(P).substringBefore(" · ")), 12.5, if (Caps.engine(P)) C.grn else C.yel))
        c.addView(u.text(L.t("В чипе") + ": " + (listOf("lvl" to "уровни", "inv" to "фаза", "hp" to "ФВЧ", "lp" to "ФНЧ").filter { it.first in ck }.joinToString { L.t(it.second) }.ifEmpty { L.t("пока только задержки") })
            + ". " + L.t("Общий эквалайзер, компрессор, лимитер и всё общее — в приложении. Нажми канал — увидишь, где делается каждая его настройка."), 12.5, C.mut))
        pendNoteTo(c)
        if (dk < 4) c.addView(u.btn("🎓 Научить приложение регуляторам магнитолы") { closeSheet(false); page = "set"; subSel["set"] = "Магнитола"; fillRail(); show() })
        if (dk > 0 || Ak7604.known(this) || (TwDsp.present() && TwDsp.eqChipOk(TwDsp.knownChip(this)))) c.addView(u.btn("⬇ Забрать настройки из DSP магнитолы") { importHu() })
        // что ещё отдать чипу — прямо здесь, на виду
        chipRowTo(c)
        return c }
    /** Строка «Чипом: [Эквалайзер] [Бас-буст и Loudness]» — в карточке «DSP магнитолы» и в «Сцена подробно → Режим». */
    fun MainActivity.chipRowTo(c: LinearLayout) {
        if (chipOk()) { val r = u.flow(6); r.addView(u.text(L.t("Чипом:"), 12.5, C.mut, true).apply { gravity = Gravity.CENTER_VERTICAL; minHeight = u.touch })
            r.addView(u.chip("Эквалайзер", P.eqChip) { P.eqChip = !P.eqChip; if (P.eqChip) P.eqLin = false; P.eqPick = if (P.eqChip) "chip" else if (P.eqLin) "lin" else "eng"; Engine.changed(); show() })
            r.addView(u.chip("Бас-буст и Loudness", P.chipFx) { P.chipFx = !P.chipFx; P.fxPick = if (P.chipFx) "chip" else "eng"; Engine.changed(); Tip.show(this, L.t(if (P.chipFx) "Бас-буст и Loudness делает чип магнитолы (после громкости). Настраиваются как обычно: Динамика → «Loudness и бас»." else "Бас-буст и Loudness снова делает приложение.")); show() })
            c.addView(r) }
        else if (Ak7604.known(this)) c.addView(u.mut("Эквалайзер, бас-буст и Loudness чипом — после пробы чипа: Настройки → Магнитола → «▶ Проба AK7604»."))
    }
    /** Ушли из режима «DSP магнитолы» — регуляторы магнитолы возвращаются как были. */
    /** Включить режим «DSP магнитолы»: каналы (задержки, уровни, фаза, ФВЧ/ФНЧ) делает чип, общее — приложение. */
    /** Есть ли на этом устройстве DSP магнитолы, которым можно управлять: чип AK7604, выученные регуляторы или DSP FYT. */
    fun MainActivity.dspFound() = if (Remote.isClient()) Dev.found(this) else runCatching { Ak7604.present(this) || Ak7604.active(this) }.getOrDefault(false) || DspLearn.delayKnobs(this).any { it != null } || runCatching { HeadUnit.Fyt.canUse() }.getOrDefault(false)
    /** Кнопка «DSP магнитолы»: DSP найден — режим включается (с чипом — и «Прямое управление DSP» в Настройках); не найден — предупреждение. */
    fun MainActivity.askHu() {
        if (dspFound()) { if (Remote.isClient()) Remote.cmd(this, "hu") else HuCtl.huOn(this, this); return }
        AppAlert(this).setTitle(L.t("DSP магнитолы не найден"))
            .setMessage(L.t("На этом устройстве нет DSP магнитолы, которым приложение умеет управлять (чип AK7604, DSP FYT или выученные регуляторы). В этом режиме задержки и настройки каналов делает DSP магнитолы — здесь они просто не применятся.\n\nНа телефоне выбери «Как DSP · 2 канала» или «Наушники»."))
            .setPositiveButton(L.t("Понятно"), null).setNeutralButton(L.t("Включить всё равно")) { _, _ -> enterHu() }.show() }
    fun MainActivity.enterHu() { if (Remote.isClient()) { Remote.cmd(this, "hu"); return }; HuCtl.enterHu(this, this) }
    /** Чип после смены режима иногда ещё занят возвратом заводских значений — через 1,5 с отправляем всё ещё раз. */
    fun MainActivity.hu2() = HuCtl.hu2()
    /** Ушли из режима «DSP магнитолы» — регуляторы магнитолы возвращаются как были (пульт: это делает магнитола). */
    fun MainActivity.leaveHu() { if (Remote.isClient()) { if (P.direct || P.huDelay) Remote.cmd(this, "huOff"); return }; HuCtl.leaveHu(this, this) }
    /** «Прямое управление DSP»: включить/выключить. Звук перестаёт идти через приложение — общее делают эффекты Android, каналы — чип. */
    fun MainActivity.setDirect(on: Boolean) {
        if (Remote.isClient()) { if (on != P.direct) Remote.cmd(this, "dir", on); return }
        if (!HuCtl.direct(this, on)) return
        show()
        Tip.show(this, L.t(HuCtl.directText(on)), true)
    }
    fun MainActivity.directCard(): View {
        val c = u.card(); c.addView(u.h("⚡ Прямое управление DSP"))
        c.addView(u.mut(ShizukuBridge.say("Без Shizuku и без перехвата звука. Музыка играет как обычно, приложение только управляет обработкой: эквалайзер, компрессор и лимитер — встроенными эффектами Android, задержки, уровни, фаза и фильтры каналов — чипом магнитолы. Включается сразу: без скачка и без задержки звука.")))
        c.addView(u.switch("Прямое управление DSP", P.direct, ShizukuBridge.say("Выключишь — снова заработает полный движок приложения (перехват или Shizuku).")) { setDirect(it) })
        if (P.direct) {
            val chip = when {
                Ak7604.active(this) -> L.t("AK7604") + " · " + ShizukuBridge.say(if (Ak7604.reachable()) (if (Ak7604.viaShizuku()) "отвечает (через Shizuku)" else "отвечает напрямую, без Shizuku") else "служба магнитолы не отвечает")
                DspLearn.delayKnobs(this).any { it != null } -> L.t("выученные регуляторы") + ": " + DspLearn.delayKnobs(this).count { it != null } + " " + L.t("из 4")
                else -> L.t("не найден — задержки не применяются")
            }
            c.addView(u.kv("Чип магнитолы", chip))
            // проверка фильтров: что именно ушло в ФНЧ/ФВЧ чипа (перед — по ПЛ, тыл — по ЗЛ)
            if (Ak7604.active(this)) c.addView(u.mut(L.t("Фильтры в чипе") + " — " + Ak7604.xoverInfo()))
            c.addView(u.kv("Эффекты Android", if (!P.androidFx) L.t("выключены") else if (Dev.hasGlobal()) L.t("на общем выходе — весь звук") else L.t("на плеерах") + ": " + Dev.sessions()))
            if (P.androidFx && !Dev.hasGlobal()) c.addView(u.note("Прошивка не дала эффект на общий выход. Эквалайзер, компрессор и лимитер работают на плеерах, которые сообщают свой звук системе; остальные играют без них.", 2))
            // что делает чип: эквалайзер (или эффекты Android), бас-буст и Loudness — переключаются здесь же
            chipRowTo(c)
            if (chipOk() && !P.chipFx) c.addView(u.mut("Бас-буст и Loudness выключены из чипа: в этом режиме их больше некому делать — чип играет со своими заводскими."))
            c.addView(u.mut("В этом режиме работают: эквалайзер (чипом или эффектами Android, общий и разный для Л/П), бас-буст и Loudness чипом, компрессор, лимитер, громкость, пресеты, сцена и задержки через чип, уровни, фаза и ФВЧ/ФНЧ каналов. Не работают — им нужен звук внутри приложения: 4 канала, матрица, наушники, «Бас», тембр, эквалайзер и компрессор отдельных каналов, линейная фаза."))
            c.addView(u.mut("Выключишь режим — чип магнитолы и настройки приложения вернутся к тем, что были до него."))
        }
        return c
    }
    /** Режим вывода: три выхода, матрица — переключателем внутри «2 каналов», «где слушаю» — отдельно.
     *  Движок тот же: «4 в 2 проводах» и «матрица для декодера» — одна матрица с разными настройками. */
    /** Цвет пути звука для кнопки режима. */
    fun MainActivity.modeCol(md: Mode) = when (md) { Mode.STEREO -> PathCol.android; Mode.HU -> PathCol.chip; else -> PathCol.engine }
    fun MainActivity.baseCol() = if (Caps.engine(P) || Caps.canEngine(P)) PathCol.engine else PathCol.android
    /** «Цвета по исполнителю»: кнопка режима цветом её пути — выбранная залита, остальные — цветной текст. */
    fun MainActivity.tint(v: View, col: Int, on: Boolean): View { if (!PathCol.on || v !is TextView) return v
        if (on) { v.setTextColor(Skin.onColor(col)); v.background = u.bgr(col, 99, col, 0) } else v.setTextColor(col); return v }
    fun MainActivity.modeRow(listen: Boolean = true, remote: Boolean = true): View { val col = u.col(0, 6); val hu = P.huDelay; val hp = P.hp()
        val modes = u.flow(6)
        // «DSP магнитолы»: каналы делает чип/обученный DSP; общее (EQ, компрессор, лимитер) — приложение
        modes.addView(tint(u.chip("DSP магнитолы", hu && !hp) { askHu() }, PathCol.chip, hu && !hp))
        modes.addView(tint(u.chip("2 канала", !hu && !hp && P.outCh != 4) { if (Remote.isClient()) Remote.cmd(this, "out", "2") else HuCtl.out(this, "2", this); show() }, baseCol(), !hu && !hp && P.outCh != 4))
        // пульт: проверенный способ 4 каналов — тот, что проверен на магнитоле
        val quadOk = if (Remote.isClient()) Dev.quadOkId()?.let { id -> Out.ways.firstOrNull { it.id == id } } else Out.ways.firstOrNull { P.quadRes.optString(it.id) == "ok" }
        modes.addView(tint(u.chip("4 выхода Android", !hu && !hp && P.outCh == 4) {
            if (Remote.isClient()) { if (quadOk != null) Remote.cmd(this, "out", "4") else { Remote.cmd(this, "quadTest"); Tip.show(this, L.t("Сначала проверь, какой способ 4 каналов работает на этой магнитоле."), true) }; return@chip }
            leaveHu(); if (P.hp()) P.setListen("car")
            if (quadOk != null) { quadUse(quadOk.id); show() } else { closeSheet(false); openQuad(); Tip.show(this, L.t("Сначала проверь, какой способ 4 каналов работает на этой магнитоле."), true) } }
            .apply { if (quadOk == null && P.outCh != 4) alpha = 0.5f }, baseCol(), !hu && !hp && P.outCh == 4))
        // «📱 Пульт» — рядом с режимами (страница «Сцена» во всех темах): уже на связи — его страница; магнитола привязана — включить
        // и подключиться сразу; не привязана — страница подключения (remoteOn). В шторке «Режим вывода» — свой переключатель ниже.
        val rc = if (remote) u.chip("📱 Пульт", Remote.role.isNotEmpty()) { if (Remote.role.isNotEmpty()) { closeSheet(false); page = "set"; subSel["set"] = "Пульт"; fillRail(); show() } else remoteOn() } else null
        if (rc != null) { if (hp) col.addView(u.flow(6).apply { addView(rc) }) else modes.addView(rc) }
        if (!hp) col.addView(modes)   // наушники: режимы вывода машины не показываем (выход — «Наушники», ниже выбор «где слушаю»)
        if (!hu && !hp && P.outCh != 4) {
            val mx = u.flow(6)
            mx.addView(u.chip(if (P.matrix4) "✓ Тыл через матрицу" else "Тыл через матрицу", P.matrix4) { P.matrix4 = !P.matrix4
                if (P.matrix4) { P.sceneOn = true; if (P.matrixKind != "classic" && P.matrixPos == "fixed") P.matrixKind = "soft" }
                Engine.changed(); Engine.restartOutputs(); show() })
            if (P.matrix4) {
                val dec = P.matrixKind == "classic" || P.matrixPos != "fixed"
                mx.addView(u.text(L.t("Сурраунд-декодер в магнитоле:"), 12.5, C.mut, true).apply { gravity = Gravity.CENTER_VERTICAL; minHeight = u.touch })
                mx.addView(u.chip("Есть", dec) { if (!dec) { P.matrixKind = "classic"; Engine.changed(); show() } })
                mx.addView(u.chip("Нет", !dec) { P.matrixKind = "soft"; P.matrixPos = "fixed"; Engine.changed(); show() }) }
            col.addView(mx) }
        if (listen) { val lr = u.flow(6); for (c in listenChips()) lr.addView(c); col.addView(lr) }
        return col }
    fun MainActivity.modeSheet() = openSheet(L.t("Режим вывода")) { u.col(0, 12).apply { val c = u.card(); c.addView(u.h("Куда и как играем")); c.addView(modeRow(remote = false))
        c.addView(remoteSwitch())
        c.addView(u.mut("DSP магнитолы — каналы разводит чип или обученный DSP магнитолы. 2 канала — стерео; тыл можно спрятать в те же провода матрицей («Есть», если у магнитолы есть сурраунд-декодер, который сам достаёт тыл). 4 выхода Android — каждый динамик отдельно, только если проверка «где играет» прошла. Наушники — отдельное место прослушивания."))
        c.addView(u.btn("Подробная настройка сцены") { closeSheet(false); page = "sound"; soundTab = "scene"; fillRail(); show() }); addView(c) } }
    fun MainActivity.volCard(): View {
        val c = u.card(color = C.card2)
        c.addView(u.text("🔊 Громкость", 14, C.text, true))
        c.addView(u.switch("Громкость как у оригинала", P.autoGain, "Обработка (EQ в минусе, фильтры каналов, матрица, AI) не делает песню тише: приложение сравнивает, что пришло и что уходит, и за ~полсекунды возвращает потерянное (до +6 дБ). Подъёмы не убирает — поднятая полоса остаётся громче, пики ловит лимитер. Тонкомпенсацию и твой ползунок громкости не трогает.") { P.autoGain = it; Engine.changed(); show() })
        if (P.autoGain) { val ag = u.mut(""); c.addView(ag); val pv = live; live = { pv?.invoke(); ag.text = L.t("Сейчас выравнивает на") + " " + String.format("%+.1f", Procs.agDb) + " " + L.t("дБ") } }
        c.addView(u.slider("Громкость DSP", -24.0, 24.0, 0.5, P.outGainDb, { if (kotlin.math.abs(it) < 0.05) "как есть" else String.format("%+.1f дБ", it) }) { v, f -> P.outGainDb = v; eqApply(f) })
        if (!P.hp()) headroomHint(c)
        c.addView(masterRow())
        val loop = P.loopy() || P.mode == Mode.MATRIX
        if (loop) {
            c.addView(u.text("Громкость в петле", 13.5, C.mut))
            val r = u.row(6)
            for ((k, t) in listOf("auto" to "Авто", "on" to "Добавлять", "off" to "Не добавлять")) r.addView(u.chip(t, P.loopVolMode == k) { P.loopVolMode = k; Engine.changed(); show() })
            c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(r) })
            val st = u.mut(""); c.addView(st)
            val prev = live; live = { prev?.invoke()
                st.text = if (Procs.chipVol) L.t(if (P.loopVolMode == "on") "⚠ Громкость делает чип магнитолы после приложения — звук в петлю приходит полным. «Добавлять» здесь возвращает то, чего ползунок не срезал: шаги громкости становятся неровными (скачок между делениями). Поставь «Авто» или «Не добавлять»."
                    else "Громкость делает чип магнитолы после приложения — звук в петлю приходит полным, ничего не добавляю (в «Авто» — тоже).") else (when (P.loopVolPost) { 1 -> "Определено: звук приходит в петлю уже убавленным громкостью — добавляю обратно +${String.format("%.1f", LoopVol.gainDb)} дБ (громкость сейчас ${String.format("%.1f", LoopVol.volDb)} дБ)."
                    0 -> "Определено: громкость в петле не убавляется дважды — ничего не добавляю."
                    else -> if (!Dev.loop && !Dev.capture) "Ещё не определено: звук сейчас не идёт через петлю — включи музыку через DSP." else "Ещё не определено: пока играет музыка, нажми громкость на 2–3 деления вниз, подожди 2 секунды, потом обратно вверх — приложение само поймёт." }) +
                    (if (LoopVol.note.isNotEmpty()) " Последний замер: " + LoopVol.note + "." else "") }
            c.addView(u.mut("Если со сценой звук намного тише, чем без неё, — это оно: звук убавляется ползунком громкости дважды. «Добавлять» возвращает ровно то, что срезал ползунок; лимитер не даст перегрузить."))
        }
        // свои варианты: громкость + режим петли + уровень до EQ + компрессор + лимитер
        c.addView(u.text("Мои варианты громкости и качества", 13.5, C.mut))
        val vr = u.row(6); val list = P.volPresets
        for (k in 0 until list.length()) { val o = list.optJSONObject(k) ?: continue
            val on = kotlin.math.abs(o.optDouble("g") - P.outGainDb) < 0.01 && o.optString("lvm") == P.loopVolMode && kotlin.math.abs(o.optDouble("pre") - P.preGain) < 0.01
            vr.addView(u.chip(o.optString("name") + " · " + String.format("%+.1f", o.optDouble("g")), on) {
                areaPreset("vol", "vol:" + o.optString("name"), o.optString("name"), null, on, { q -> q.loadVol(o) }, { q -> val d = Params(); q.outGainDb = d.outGainDb; q.loopVolMode = d.loopVolMode; q.preGain = d.preGain }, quick = true) }.apply {
                setOnLongClickListener { AppAlert(this@volCard).setTitle(L.t("Удалить «${o.optString("name")}»?")).setPositiveButton(L.t("Удалить")) { _, _ -> P.volPresets.remove(k); Engine.changed(); show() }.setNegativeButton(L.t("Отмена"), null).show(); true } }) }
        vr.addView(u.chip("💾 Сохранить как есть", false) {
            val ed = EditText(this).apply { setText(L.t("Мой") + " ${P.volPresets.length() + 1}"); setTextColor(C.text) }
            AppAlert(this).setTitle(L.t("Название")).setView(ed).setPositiveButton(L.t("Сохранить")) { _, _ -> P.saveVol(ed.text.toString().trim().ifEmpty { L.t("Мой") }); Engine.changed(); show() }.setNegativeButton(L.t("Отмена"), null).show() })
        c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(vr) })
        c.addView(u.mut("Сохраняется: громкость, режим петли, уровень до эквалайзера, компрессор и лимитер. Тап — включить вариант, долгое нажатие — удалить. Настройки и так запоминаются сами — варианты нужны, чтобы быстро сравнивать."))
        return c
    }


/**
 * «Хрипит рано»: приложение держит пики под потолком (лимитер, «Не упираться в потолок»), но если сигнал всё время у самого
 * 0 дБ, на большой громкости перегружается уже усилитель магнитолы — динамики хрипят, хотя цифровой перегрузки нет.
 * Пояснение + живой «запас до потолка» (по пикам выхода за ~2 с).
 */
fun MainActivity.headroomHint(c: android.widget.LinearLayout, full: Boolean = true) {
    if (full) c.addView(u.note(L.t("Динамики хрипят рано, хотя перегруза в приложении нет? Сигнал уходит в магнитолу у самого потолка (0 дБ), и на большой громкости перегружается уже её усилитель. Опусти «Громкость DSP» на 3–6 дБ: появится запас, удары станут живее (больше динамики), а громкость добавишь ручкой магнитолы — до хрипа её хватит дольше."), 1))
    val t = u.mut(""); c.addView(t); var mx = -120.0
    val pv = live; live = { pv?.invoke()
        val fresh = android.os.SystemClock.uptimeMillis() - Procs.peakAt < 1500
        mx = if (!fresh) -120.0 else if (Procs.peak > mx) Procs.peak else mx - 0.15
        t.text = if (!fresh || mx < -60) "" else { val hr = String.format("%.1f", -mx).replace('.', ',')
            when { mx > -1.0 -> "⚠ " + L.t("Пики у самого потолка (запас") + " " + hr + " " + L.t("дБ") + ") — " + L.t("опусти «Громкость DSP», иначе на большой громкости захрипит магнитола.")
                mx > -3.0 -> L.t("Запас до потолка:") + " " + hr + " " + L.t("дБ") + " — " + L.t("на большой громкости магнитола может хрипеть.")
                else -> L.t("Запас до потолка:") + " " + hr + " " + L.t("дБ") + " — " + L.t("хорошо, динамика живая.") } }
        t.setTextColor(if (fresh && mx > -1.0) C.yel else C.mut) }
}
