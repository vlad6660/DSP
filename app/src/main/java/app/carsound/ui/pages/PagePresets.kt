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

// Пресеты на всю систему (вкладка «Пресеты»), свои пресеты.
// Функции экрана — расширения MainActivity (состояние экрана — в MainActivity.kt).

    /** Имя пресета по id: полный, от ИИ. */
    fun presetName(id: String): String = L.t(if (MasterPresets.list.any { it.id == id }) MasterPresets.title(id, Engine.listenHp()) else AiPresets.title(id, Engine.listenHp()))

    /** Нажали полный пресет: окно «было → станет», по «Применить» — поставить. */
    fun MainActivity.tapMaster(id: String) { val q = MasterPresets.list.firstOrNull { it.id == id }; if (q == null && !MasterPresets.isAi(id)) return
        val was = MasterPresets.selected(this, P); val (after, sel) = MasterPresets.preview(this, P, id)
        val comb = MasterPresets.combine(this)
        val title = if (comb && id in was) L.t("Убрать из набора:") + " " + presetName(id) else if (sel.isEmpty()) L.t("Снять пресет") + " " + presetName(id) else presetName(id)
        confirmPreset(title, if (id in sel) MasterPresets.aboutAny(id, P.hp()) else null, after, was, sel, if (q?.open == true) "Без сжатия: компрессор и «Бас» выключены, место под подъёмы — запасом по песне: тише только громкие записи и ровно настолько, насколько нужно." else AiPresets.byId(id)?.takeIf { id in sel }?.let { aiNote(it, true) }, true) {
            MasterPresets.tap(this, P, id); Engine.changed(); Engine.restartOutputs(); show() } }
    /** Пометка под пресетом от ИИ в окне «было → станет». inSet — в наборе «Несколько сразу»: там «меняет весь звук» не так (берётся
     *  только отличительное), поэтому — лишь пометки «⚡» и «наушники». */
    private fun MainActivity.aiNote(q: AiPresets.Full, inSet: Boolean): String? = when {
        q.cat == AiPresets.CAT_HP -> "🎧 Пресет для наушников: меняет весь звук наушников, машину не трогает."
        q.free -> "⚡ В обход ограничителей: без компрессора, мягкости и лимитера низа; запас под подъём — по песне (клипа нет): тише только громкие записи, тихие — громче оригинала. Лимитер — только страховка."
        inSet -> null
        P.hp() -> "✨ Полный пресет, подготовленный под наушники: меняет весь звук наушников."
        else -> "✨ Полный пресет: меняет весь звук, кроме каналов (задержки, уровни, фаза, фильтры, сцена)." }
    /** Нажали пресет от ИИ (полный — меняет всё, кроме каналов). */
    fun MainActivity.tapAi(id: String) { val q = AiPresets.byId(id) ?: return
        // «Несколько сразу»: пресеты от ИИ сочетаются с любыми другими (и между собой) — от каждого берётся его отличительное
        if (MasterPresets.combine(this)) { tapMaster(id); return }
        if (id in MasterPresets.selected(this, P) && MasterPresets.hasUndo(this)) { askUndo(); return }   // включённый — снять
        val after = AiPresets.build(P, id) ?: return
        confirmPreset(L.t(AiPresets.title(id, P.hp())), AiPresets.about(id, P.hp()), after, MasterPresets.selected(this, P), listOf(id), aiNote(q, false), true) {
            MasterPresets.applyFull(this, P, after, id); Engine.changed(); Engine.restartOutputs(); show() } }
    /** «↩ Как было до пресета» — тоже через окно: видно, что вернётся. */
    fun MainActivity.askUndo() { val before = MasterPresets.undoPreview(this) ?: return
        confirmPreset(L.t("Вернуть, как было до пресета?"), null, before, MasterPresets.selected(this, P), emptyList()) {
            if (MasterPresets.undo(this, P)) { Engine.changed(); Engine.restartOutputs(); Tip.show(this, L.t("Вернул все настройки, как были до пресета")) } else Tip.show(this, L.t("Вернуть не вышло"), true); show() } }

    fun MainActivity.presetsPage(): View {
        val col = u.col(0, 12)
        val comb = MasterPresets.combine(this); val selNow = MasterPresets.selected(this, P)
        val top = u.card(); top.addView(u.h("🎚 Пресеты на всю систему"))
        top.addView(u.mut("Нажми пресет — откроется окно: что изменится (было → станет) и какие пресеты снимутся. Применяется только по «Применить». Каналы (задержки, уровни, фаза, фильтры) пресеты не трогают."))
        top.addView(u.kv("Сейчас", masterName(), if (selNow.isEmpty()) C.mut else C.acc))
        // пресеты дают плотный, громкий звук у самого потолка — на большой громкости это перегружает усилитель магнитолы
        if (!P.hp()) top.addView(u.mut(if (P.softCeil()) "Включён «Режим мягкого звука»: пресеты громче, до самого потолка (запас — только под подъём низа, чтобы бас не съедался). Магнитола хрипит рано — опусти «Громкость DSP» на 3–6 дБ, возьми «Громко без хрипа» или выключи режим мягкого звука (Настройки)." else "Пресеты оставляют запас 3,5 дБ до потолка — громкость добавляй ручкой магнитолы. Хрипит всё равно — опусти «Громкость DSP»."))
        // порядок обработки: Spotify → приложение → DSP магнитолы → усилитель. Loudness/бас-буст магнитолы стоят ПОСЛЕ пресета и поднимают низ второй раз
        if (!P.hp() && !P.chipFxNow()) top.addView(u.mut("Loudness и бас-буст в самой магнитоле лучше выключить: пресеты делают свою тонкомпенсацию, а магнитола стоит после приложения — низ поднимется дважды, и она захрипит раньше."))
        val md = u.flow(6)
        md.addView(segBtn("Один пресет", !comb) { if (comb) { MasterPresets.setCombine(this, false); show() } })
        md.addView(segBtn("Несколько сразу", comb) { if (!comb) { MasterPresets.setCombine(this, true); show() } })
        top.addView(md)
        SystemFit.of(P)?.let { sys -> val fit = SystemFit.on(this); val fr = u.flow(6)
            fr.addView(segBtn("🚗 " + L.t("Под мою систему"), fit) { if (!fit) { SystemFit.setOn(this, true); show() } })
            fr.addView(segBtn("🌐 " + L.t("Общие"), !fit) { if (fit) { SystemFit.setOn(this, false); show() } })
            top.addView(fr)
            top.addView(u.mut(if (fit) L.t("Пресеты считаются под твою машину с сайта:") + " " + sys.desc + ". " + L.t("Низ, который система не играет, не поднимается — без хрипа и пустой траты мощности.") else L.t("Общие пресеты — усреднённые, для любых систем."))) }
        if (comb) top.addView(u.mut("Пресеты сочетаются по-умному: от каждого — лучшее, без сложения подъёмов (тембр и бас — среднее, подтянутое к самому выраженному; компрессор — характер первого и место самого бережного; лимитер — самый бережный). Повторное нажатие убирает пресет из набора. Пресеты от ИИ — полные, они заменяют набор."))
        if (MasterPresets.hasUndo(this)) top.addView(u.btn("✖ Сбросить все пресеты", true) { askUndo() })   // снять всё, что применено на этой вкладке, — как было до пресетов
        col.addView(top)
        col.addView(u.card().apply { addView(u.h("⭐ Мои")); addView(mineRow()) })
        if (P.hp()) { val c = u.card(); c.addView(u.h(AiPresets.CAT_HP))
            c.addView(u.mut("Свои пресеты наушников — поверх коррекции под модель (AutoEQ)."))
            val f = u.flow(6); for (q in AiPresets.hpList) f.addView(u.chip(q.name, q.id in selNow) { tapAi(q.id) }); c.addView(f); col.addView(c)
            // жанровые пресеты — и в наушниках (только звук: тембр, сжатие, бас, Loudness); под наушники: верх скромнее, антишипение, сжатие «Наушники»
            c.addView(u.mut("Все пресеты ниже подготовлены под наушники: лимитер бережный к Bluetooth, верх без лишних подъёмов, антишипение, мягкий кроссфид."))
            for (cat in AiPresets.cats) { val qs = AiPresets.list.filter { it.cat == cat && it.id !in AiPresets.HP_HIDDEN }; if (qs.isEmpty()) continue
                val ca = u.card(); ca.addView(u.h(AiPresets.catTitle(cat, true)))
                if (cat == AiPresets.CAT_FREE) ca.addView(u.mut("В обход ограничителей приложения — с умом: без компрессора, мягкости и лимитера низа, место под подъём — запасом по песне, клипа нет. Тише становятся только громкие записи и ровно настолько, насколько нужно подъёму."))
                val fa = u.flow(6); for (q in qs) fa.addView(u.chip(AiPresets.title(q.id, true), q.id in selNow) { tapAi(q.id) }); ca.addView(fa); col.addView(ca) }
            for (cat in MasterPresets.cats) { val c2 = u.card(); c2.addView(u.h(MasterPresets.catTitle(cat, true))); val f2 = u.flow(6)
                for (q in MasterPresets.list.filter { it.cat == cat && it.id !in MasterPresets.HP_HIDDEN }) { val nm = MasterPresets.title(q.id, true)
                    f2.addView(u.chip(if (comb && q.id in selNow) "✓ " + L.t(nm) else nm, q.id in selNow) { tapMaster(q.id) }) }
                c2.addView(f2); col.addView(c2) }
            return if (Skin.modern) modernPage("Пресеты", col) else page("Пресеты", col) }
        for (cat in AiPresets.cats) { val c = u.card(); c.addView(u.h(cat)); val f = u.flow(6)
            if (cat == AiPresets.CAT_FREE) c.addView(u.mut("В обход ограничителей приложения — с умом: без компрессора, мягкости и лимитера низа, место под подъём — запасом по песне, клипа нет. Тише становятся только громкие записи и ровно настолько, насколько нужно подъёму."))
            for (q in AiPresets.list.filter { it.cat == cat }) f.addView(u.chip(q.name, q.id in selNow) { tapAi(q.id) })
            c.addView(f); col.addView(c) }
        for (cat in MasterPresets.cats) { val c = u.card(); c.addView(u.h(cat)); val f = u.flow(6)
            for (q in MasterPresets.list.filter { it.cat == cat }) f.addView(u.chip(if (comb && q.id in selNow) "✓ " + L.t(q.name) else q.name, q.id in selNow) { tapMaster(q.id) })
            c.addView(f); col.addView(c) }
        return if (Skin.modern) modernPage("Пресеты", col) else page("Пресеты", col)
    }
    /** «⭐ Мои» — свои пресеты: тап — окно «было → станет», долгое нажатие — удалить, «💾» — сохранить всё как сейчас. */
    fun MainActivity.mineRow(): View { val f = u.flow(6); val a = MasterPresets.mine(this)
        for (i in 0 until a.length()) { val name = a.optJSONObject(i)?.optString("name") ?: continue
            f.addView(u.chip("⭐ $name", MasterPresets.isMine(this, P, i)) { if (MasterPresets.isMine(this, P, i) && MasterPresets.hasUndo(this)) { askUndo(); return@chip }
                val after = MasterPresets.minePreview(this, P, i) ?: return@chip
                confirmPreset("⭐ $name", null, after, MasterPresets.selected(this, P), emptyList()) { MasterPresets.applyMine(this, P, i); Engine.changed(); Engine.restartOutputs(); Tip.show(this, L.t("Включён свой пресет:") + " " + name); show() } }.apply {
                setOnLongClickListener { AppAlert(this@mineRow).setTitle(L.t("Удалить «$name»?")).setPositiveButton(L.t("Удалить")) { _, _ -> MasterPresets.delMine(this@mineRow, i); show() }.setNegativeButton(L.t("Отмена"), null).show(); true } }) }
        f.addView(u.chip("💾 Сохранить как свой", false) {
            val sel = MasterPresets.selected(this, P)
            val ed = EditText(this).apply { setText(if (sel.isNotEmpty()) L.t("Мой") + " · " + sel.joinToString(" + ") { presetName(it) } else L.t("Мой") + " ${MasterPresets.mine(this@mineRow).length() + 1}"); setTextColor(C.text); setSelectAllOnFocus(true) }
            AppAlert(this).setTitle(L.t("Название пресета")).setMessage(L.t("Сохранится всё звучание как сейчас: эквалайзер приложения, тембр, компрессор, лимитер, «Бас» с компрессором и лимитером баса, Loudness, бас-буст, запас, динамический EQ, антишипение, верха, голос и ширина, пространство. Сцена (задержки и уровни каналов) — нет. То же имя — перезапишет."))
                .setView(ed).setPositiveButton(L.t("Сохранить")) { _, _ -> MasterPresets.saveMine(this, P, ed.text.toString().trim().ifEmpty { L.t("Мой") }); show() }.setNegativeButton(L.t("Отмена"), null).show() })
        return f }
    fun MainActivity.masterName(): String { val sel = MasterPresets.selected(this, P)
        if (sel.isEmpty()) { val a = MasterPresets.mine(this); for (i in 0 until a.length()) if (MasterPresets.isMine(this, P, i)) return "⭐ " + (a.optJSONObject(i)?.optString("name") ?: "") }
        return if (sel.isEmpty()) L.t("свой") else sel.joinToString(" + ") { presetName(it) } }
    /** На других страницах — только что стоит и переход к пресетам (сами пресеты — в одном месте, на вкладке «Пресеты»). */
    fun MainActivity.masterRow(): View { val r = u.flow(6)
        r.addView(u.btn("🎚 " + L.t("Пресеты:") + " " + masterName() + "\u00A0\u00A0›") { go("presets") })
        if (MasterPresets.hasUndo(this)) r.addView(u.btn("↩ Как было") { askUndo() })
        return r }
