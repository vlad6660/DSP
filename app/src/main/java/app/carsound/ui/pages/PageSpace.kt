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

// «Пространство»: реверберация, дилей, комнаты (импульсы), эффекты DSP магнитолы.
// Функции экрана — расширения MainActivity (состояние экрана — в MainActivity.kt).

    fun MainActivity.spaceWhere(): String = ShizukuBridge.say(when {
        P.direct -> "«Прямое управление DSP»: эквалайзер и динамику делает DSP магнитолы, а пространство — движок приложения поверх него (через Shizuku). При первом включении звук на долю секунды плавно переходит в обработку, дальше — без переходов."
        P.hp() -> "В наушниках отражения расходятся вокруг головы — через виртуальные динамики сцены."
        P.outCh == 4 -> "4 выхода: отражения уходят и в тыл — салон звучит как помещение."
        P.matrix4 -> "Матрица: отражения уходят в тыл, звук спереди остаётся чистым."
        else -> "Отражения расходятся по сторонам стерео; сам звук не меняется — добавляется только «воздух» вокруг." })
    fun MainActivity.spaceTab(): LinearLayout {
        val col = u.col(0, 12); val sp = P.space
        // --- реверберация ---
        run { val c = u.card(); c.addView(u.h("🌌 Реверберация"))
            c.addView(u.switch("Включить", sp.revOn, L.t("Отражения помещения добавляются к звуку: исходный звук не меняется.")) { v -> sp.revOn = v; if (v && sp.revPre.isEmpty() && sp.room.isEmpty()) sp.applyRev(RevPresets.list[1]); Engine.changed(); show() })
            c.addView(SpaceMini(this, sp, C.acc), u.lp(-1, u.dp(64)))
            val pr = u.flow(6); val cur = sp.revMatch()
            for (q in RevPresets.list.filter { HpLabels.shown("rev", it.id) }) pr.addView(u.chip(q.name, cur == q.id) { if (cur == q.id) sp.revOn = false else sp.applyRev(q); Engine.changed(); show() })
            c.addView(pr)
            RevPresets.list.firstOrNull { it.id == cur }?.let { c.addView(u.mut(L.t(it.about))) }
            c.addView(u.text(L.t("Комната:") + " " + (if (sp.room.isEmpty()) L.t("алгоритм (настраивается ниже)") else RoomLib.nameOf(sp.room)), 13.5, C.text, true))
            val rr = u.flow(6)
            rr.addView(u.btn("🏛 Выбрать комнату…") { subSel["space"] = "Комнаты"; show() })
            if (sp.room.isNotEmpty()) rr.addView(u.btn("Без комнаты (алгоритм)") { sp.room = ""; Engine.changed(); show() })
            c.addView(rr)
            c.addView(u.slider("Уровень отражений (микс)", -40.0, 0.0, 0.5, sp.mix, { spDb(it) }) { v, f -> sp.mix = v; sp.revPre = sp.revMatch(); eqApply(f) })
            if (sp.room.isEmpty()) {
                c.addView(u.slider("Время затухания", 0.2, 12.0, 0.1, sp.decay, { fmtS(it) }) { v, f -> sp.decay = v; sp.revPre = sp.revMatch(); eqApply(f); if (f) show() })
                c.addView(u.slider("Размер помещения", 0.0, 1.0, 0.01, sp.size, { pct(it) }) { v, f -> sp.size = v; sp.revPre = sp.revMatch(); eqApply(f) })
                c.addView(u.slider("Предзадержка", 0.0, 250.0, 1.0, sp.pre, { "${it.roundToInt()} " + L.t("мс") }) { v, f -> sp.pre = v; sp.revPre = sp.revMatch(); eqApply(f); if (f) show() })
                c.addView(u.slider("Ранние отражения", 0.0, 1.0, 0.01, sp.er, { pct(it) }) { v, f -> sp.er = v; sp.revPre = sp.revMatch(); eqApply(f) })
                c.addView(u.slider("Яркость хвоста", 0.0, 1.0, 0.01, sp.bright, { pct(it) }) { v, f -> sp.bright = v; sp.revPre = sp.revMatch(); eqApply(f) })
                c.addView(u.slider("Плотность", 0.0, 1.0, 0.01, sp.diff, { pct(it) }) { v, f -> sp.diff = v; eqApply(f) })
            }
            c.addView(u.slider("Ширина отражений", 0.0, 1.5, 0.01, sp.width, { pct(it) }) { v, f -> sp.width = v; eqApply(f) })
            c.addView(u.slider("Срез низа у отражений", 20.0, 1000.0, 5.0, sp.lowCut, { fmtHz(it) }) { v, f -> sp.lowCut = v; sp.revPre = sp.revMatch(); eqApply(f) })
            c.addView(u.slider("Срез верха у отражений", 1000.0, 20000.0, 100.0, sp.highCut, { fmtHz(it) }) { v, f -> sp.highCut = v; sp.revPre = sp.revMatch(); eqApply(f) })
            c.addView(u.slider("Не мешать голосу", 0.0, 1.0, 0.01, sp.duck, { if (it < 0.01) L.t("выкл") else pct(it) }) { v, f -> sp.duck = v; eqApply(f) })
            c.addView(u.mut(spaceWhere() + " " + L.t("«Срез низа» держит бас чистым, «Не мешать голосу» приглушает отражения, пока звучит громкое — слова и удары не размываются.")))
            col.addView(gate(c, "space")) }
        // --- дилей ---
        run { val c = u.card(); c.addView(u.h("🔁 Дилей (эхо)"))
            c.addView(u.switch("Включить", sp.dlOn, L.t("Повторы звука через заданное время.")) { v -> sp.dlOn = v; if (v && sp.dlPre.isEmpty()) sp.applyDl(DlPresets.list[1]); Engine.changed(); show() })
            val pr = u.flow(6); val cur = sp.dlMatch()
            for (q in DlPresets.list) pr.addView(u.chip(q.name, cur == q.id) { if (cur == q.id) sp.dlOn = false else sp.applyDl(q); Engine.changed(); show() })
            c.addView(pr); DlPresets.list.firstOrNull { it.id == cur }?.let { c.addView(u.mut(L.t(it.about))) }
            val mr = u.flow(6); mr.addView(u.text(L.t("Повторы:"), 13.5, C.mut))
            for ((k, t) in listOf("mono" to "Моно", "stereo" to "Стерео", "ping" to "Пинг-понг", "haas" to "Хаас (шире)")) mr.addView(u.chip(t, sp.dlMode == k) { sp.dlMode = k; sp.dlPre = sp.dlMatch(); Engine.changed(); show() })
            c.addView(mr)
            c.addView(u.slider("Время", 10.0, 2000.0, 1.0, sp.dlMs, { "${it.roundToInt()} " + L.t("мс") }) { v, f -> sp.dlMs = v; sp.dlPre = sp.dlMatch(); eqApply(f); if (f) show() })
            if (sp.dlMode == "stereo") c.addView(u.slider("Правый канал", 0.25, 2.0, 0.01, sp.dlRatio, { pct(it) + " " + L.t("от левого") }) { v, f -> sp.dlRatio = v; sp.dlPre = sp.dlMatch(); eqApply(f) })
            if (sp.dlMode != "haas") c.addView(u.slider("Повторы (обратная связь)", 0.0, 0.9, 0.01, sp.fb, { pct(it) }) { v, f -> sp.fb = v; sp.dlPre = sp.dlMatch(); eqApply(f); if (f) show() })
            c.addView(u.slider("Уровень повторов", -40.0, 0.0, 0.5, sp.dlMix, { spDb(it) }) { v, f -> sp.dlMix = v; sp.dlPre = sp.dlMatch(); eqApply(f) })
            c.addView(u.slider("Срез низа у повторов", 20.0, 2000.0, 5.0, sp.dlLow, { fmtHz(it) }) { v, f -> sp.dlLow = v; eqApply(f) })
            c.addView(u.slider("Срез верха у повторов", 1000.0, 20000.0, 100.0, sp.dlHigh, { fmtHz(it) }) { v, f -> sp.dlHigh = v; eqApply(f) })
            c.addView(u.mut(L.t("Каждый повтор тише предыдущего на «Повторы»; фильтры работают в петле — повторы с каждым разом темнее, как у настоящего эха. «Хаас» — без слышимых повторов: правый канал позже на 10–20 мс, звук шире.")))
            col.addView(gate(c, "space")) }
        col.addView(widthCard())
        // --- реверб/эхо/звуковое поле самой магнитолы (если родное приложение их умеет и регулятор выучен) ---
        hwSpaceCard()?.let { col.addView(it) }
        // --- комнаты ---
        col.addView(roomsCard()); col.addView(irCard())
        return col
    }

    /** Реверберация, эхо и «звуковое поле» самой магнитолы — выученные регуляторы родного приложения: вкл (как поставило оно) / заводское. */
    fun MainActivity.hwSpaceCard(): LinearLayout? { if (P.hp()) return null
        val ks = DspLearn.knobs(this).filter { it.name in HuCtl.HW }
        val c = u.card(); c.addView(u.h("🎛 Эффекты DSP магнитолы"))
        if (ks.isEmpty()) { c.addView(u.mut(L.t("Если в родном приложении магнитолы есть реверберация, эхо или «звуковое поле» — включи «Обучение» (Настройки → Магнитола), подвигай их там, и они появятся здесь: магнитола будет делать их сама, без движка приложения.")))
            c.addView(u.btn("🎓 Обучение") { page = "set"; subSel["set"] = "Магнитола"; fillRail(); show() }); return if (DspLearn.knobs(this).isEmpty() && !Ak7604.present(this)) null else c }
        val st = uiPrefs()
        for (k in ks) { val on = if (Remote.isClient()) Dev.ho("hw").optBoolean(k.name) else st.getBoolean("hw_${k.key}", false)
            c.addView(u.switch(L.t(k.name), on, L.t("Делает сама магнитола: «вкл» — как его поставило родное приложение, «выкл» — заводское значение.")) { v ->
                if (Remote.isClient()) { Remote.cmd(this, "hw", org.json.JSONObject().put("n", k.name).put("v", v)); return@switch }
                Thread { DspLearn.write(this, k.key, if (v) k.on ?: return@Thread else k.stock ?: return@Thread) }.start(); st.edit().putBoolean("hw_${k.key}", v).apply(); show() }) }
        c.addView(u.mut(L.t("Эффекты магнитолы и «Пространство» приложения складываются — обычно достаточно одного из них.")))
        return c
    }
    /** Комнаты: свои файлы и наборы из интернета — как база AutoEQ для наушников. */
    fun MainActivity.roomsCard(): LinearLayout { RoomLib.load(this)
        val c = u.card(); val sp = P.space; c.addView(u.h("🏛 Комнаты (импульсы)"))
        c.addView(u.mut(L.t("Настоящее помещение, записанное импульсом: звук получает его отражения один в один (свёртка). Свои файлы .wav и .irs (JamesDSP, ViPER4Android) и наборы из интернета.")))
        c.addView(u.text(L.t("Сейчас:") + " " + (if (sp.room.isEmpty()) L.t("алгоритм") else RoomLib.nameOf(sp.room)), 13.5, C.text, true))
        if (roomMsg.isNotEmpty()) c.addView(u.note(roomMsg, 1))
        val top = u.flow(6)
        top.addView(u.btn("📂 Свой файл (.wav / .irs …)", true) { runCatching { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), RQ_ROOM) } })
        top.addView(u.btn("🌐 Обновить список") { roomMsg = L.t("Проверяю…"); show(); RoomLib.refresh(this) { n -> runOnUiThread { roomMsg = if (n == null) L.t("Не удалось — нет интернета?") else L.t("Наборов в списке:") + " $n"; show() } } })
        if (sp.room.isNotEmpty()) top.addView(u.btn("Без комнаты") { sp.room = ""; Engine.changed(); show() })
        c.addView(top)
        // установленные — по наборам
        val byPack = RoomLib.rooms.groupBy { it.pack }
        for ((pk, list) in byPack) {
            val hr = u.row(6); hr.addView(u.text(RoomLib.packName(pk) + " · " + list.size, 14, C.text, true), u.lp(0, -2, 1f))
            hr.addView(u.btn("🗑") { AppAlert(this).setTitle(RoomLib.packName(pk)).setMessage(L.t("Удалить все комнаты этого набора с телефона?"))
                .setPositiveButton(L.t("Удалить")) { _, _ -> if (list.any { it.key == sp.room }) sp.room = ""; RoomLib.deletePack(this, pk); Engine.changed(); show() }.setNegativeButton(L.t("Отмена"), null).show() })
            c.addView(hr)
            val fl = u.flow(6)
            for (r in list.take(if (pk == "mit" && roomAll != pk) 40 else 400)) fl.addView(u.chip(r.name + (if (r.ch == 4) " · 4ch" else ""), sp.room == r.key) {
                if (sp.room == r.key) sp.room = "" else { sp.room = r.key; sp.revOn = true; sp.revPre = "" }; Engine.changed(); show() }.apply {
                if (pk == "user") setOnLongClickListener { AppAlert(this@roomsCard).setTitle(r.name).setMessage(L.t("Удалить этот файл?")).setPositiveButton(L.t("Удалить")) { _, _ -> if (sp.room == r.key) sp.room = ""; RoomLib.delete(this@roomsCard, r.key); Engine.changed(); show() }.setNegativeButton(L.t("Отмена"), null).show(); true } })
            c.addView(fl)
            if (pk == "mit" && list.size > 40 && roomAll != pk) c.addView(u.btn(L.t("Показать все") + " (${list.size})") { roomAll = pk; show() })
        }
        if (byPack.isNotEmpty()) c.addView(u.btn("📁 " + L.t("Все файлы: выбрать и удалить…")) { filesSheet() })
        // наборы для скачивания
        val avail = RoomLib.packs.filter { !RoomLib.installed(it.id) }
        if (avail.isNotEmpty()) { c.addView(u.text(L.t("Скачать наборы"), 14, C.text, true))
            for (pk in avail) { val b = u.col(0, 4).apply { background = u.plate(C.card2, 12, C.line); setPadding(u.dp(12), u.dp(10), u.dp(12), u.dp(10)) }
                b.addView(u.text(pk.name + (if (pk.count > 0) " · ${pk.count}" else ""), 14, C.text, true)); b.addView(u.mut(L.t(pk.about), 12.5)); b.addView(u.text(L.t("Условия:") + " " + L.t(pk.license), 11.5, C.mut))
                val br = u.flow(6)
                br.addView(u.btn("⬇ " + L.t("Скачать") + (if (pk.sizeMb > 0) " (${pk.sizeMb.roundToInt()} " + L.t("МБ") + ")" else ""), true) {
                    roomMsg = L.t("Качаю…") + " " + pk.name; show()
                    RoomLib.download(this, pk, { m -> runOnUiThread { roomMsg = m + " · " + pk.name } }) { n -> runOnUiThread { roomMsg = if (n == null) L.t("Не скачалось:") + " " + RoomLib.error else pk.name + ": " + L.t("комнат") + " $n"; show() } } })
                if (pk.page.isNotEmpty()) br.addView(u.btn("🔗 " + L.t("Источник")) { runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(pk.page))) } })
                b.addView(br); c.addView(b) } }
        return gate(c, "space")
    }
    fun MainActivity.fileName(uri: Uri): String = runCatching { contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"

