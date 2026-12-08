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

// Карточки: качество и громкость треков, ширина по частотам, резервная копия, файлы JamesDSP/ViPER.
// Функции экрана — расширения MainActivity (состояние экрана — в MainActivity.kt).

    // ---------------- качество и громкость треков ----------------
    fun MainActivity.qualityCard(): View { val c = u.card(); c.addView(u.h("🎚 Качество и громкость треков"))
        // восстановление звука — по группам частот, у каждой свой выключатель и сила; на любом звуке, по ходу песни
        c.addView(u.text(L.t("Восстановление звука"), 14, C.text, true))
        c.addView(u.mut(L.t("Для любых записей — старых, «грязных», сжатых (MP3, Bluetooth): приложение по ходу песни сравнивает звук с тем, как звучат современные записи, и плавно подправляет только то, чего не хватает. Современные треки не трогаются.")))
        c.addView(u.switch("Низ — бас в грудь, без гула", P.rvLoOn, L.t("Где баса меньше, чем у современных треков, — он подтягивается; гул ниже 25 Гц (пластинки, плёнка) срезается.")) { v -> P.rvLoOn = v; Engine.changed(); show() })
        if (P.rvLoOn) c.addView(u.slider("Сила низа", 0.0, 1.0, 0.05, P.rvLo, { if (it < 0.01) L.t("выкл") else pct(it) }) { v, f -> P.rvLo = v; eqApply(f) })
        val ls = u.text("", 12.5, C.mut); c.addView(ls)
        c.addView(u.switch("Середина — без «каши» и «носа», разборчиво", P.rvMidOn, L.t("«Каша» 200–450 Гц и «нос» около 1 кГц вырезаются, глухая середина становится разборчивой.")) { v -> P.rvMidOn = v; Engine.changed(); show() })
        if (P.rvMidOn) c.addView(u.slider("Сила середины", 0.0, 1.0, 0.05, P.rvMid, { if (it < 0.01) L.t("выкл") else pct(it) }) { v, f -> P.rvMid = v; eqApply(f) })
        val ms = u.text("", 12.5, C.mut); c.addView(ms)
        c.addView(u.switch("Верх — воздух и яркость", P.hfrOn, L.t("Срезанный верх (MP3, Bluetooth — обычно выше 15–16 кГц) достраивается гармониками; глухой верх старых записей поднимается; шипение плёнки в тихих местах приглушается.")) { v -> P.hfrOn = v; Engine.changed(); show() })
        if (P.hfrOn) c.addView(u.slider("Сила верха", 0.0, 1.0, 0.05, P.hfr, { if (it < 0.01) L.t("выкл") else pct(it) }) { v, f -> P.hfr = v; eqApply(f) })
        val hs = u.text("", 12.5, C.mut); c.addView(hs)
        c.addView(u.switch("Одинаковая громкость треков", P.normOn, L.t("Громкость каждого трека меряется в первые 3 с и плавно подводится к одной — не нужно крутить ручку от песни к песне. Новый трек узнаётся по паузе.")) { v -> P.normOn = v; Engine.changed(); show() })
        val ns = u.text("", 12.5, C.mut)
        if (P.normOn) { c.addView(u.slider("Цель", -24.0, -8.0, 0.5, P.normTarget, { spDb(it) }) { v, f -> P.normTarget = v; eqApply(f) }); c.addView(ns)
            c.addView(u.switch("Только громкие — тише", P.normDown, L.t("Треки громче цели (сведённые «в ноль», с тяжёлым басом — трэп, 808, Miyagi) убавляются до неё, тихие не поднимаются. Подъём баса ложится в запас, а не в потолок: бас качает, а не упирается в лимитер и не хрипит.")) { v -> P.normDown = v; Engine.changed(); show() }) }
        val l0 = live; live = { l0?.invoke()
            fun line(on: Boolean, parts: List<String>, ok: String) = if (!on) "" else if (!Procs.rvSeen) L.t("Жду звук…") else if (parts.isEmpty()) L.t(ok) else L.t("Сейчас:") + " " + parts.joinToString(" · ")
            ls.text = line(P.rvLoOn && P.rvLo > 0.01, listOfNotNull(if (Procs.rvLow > 0.25) L.t("низ") + " " + spDb(Procs.rvLow) else null, if (Procs.rvRumble) L.t("гул срезан") else null), "Низ в порядке — поправлять нечего")
            ms.text = line(P.rvMidOn && P.rvMid > 0.01, listOfNotNull(if (Procs.rvMud < -0.25) L.t("«каша»") + " " + spDb(Procs.rvMud) else null, if (Procs.rvBox < -0.25) L.t("«нос»") + " " + spDb(Procs.rvBox) else null,
                if (Procs.rvPres > 0.25) L.t("разборчивость") + " " + spDb(Procs.rvPres) else null), "Середина в порядке — поправлять нечего")
            hs.text = line(P.hfrOn && P.hfr > 0.01, listOfNotNull(if (Procs.hfCut > 0) L.t("срез") + " " + fmtHz(Procs.hfCut) + " — " + L.t("достраивается") else null, if (Procs.rvTop > 0.25) L.t("яркость") + " " + spDb(Procs.rvTop) else null,
                if (Procs.rvHiss < -0.5) L.t("шипение") + " " + spDb(Procs.rvHiss) else null), "Верх в порядке — поправлять нечего")
            ns.text = if (Procs.trackDb < -90) L.t("Жду звук…") else L.t("Трек:") + " " + spDb(Procs.trackDb) + " · " + L.t("поправка") + " " + spDb(Procs.normDb) }
        return gate(c, "space") }

    // ---------------- ширина по частотам ----------------
    fun MainActivity.widthCard(): View { val c = u.card(); c.addView(u.h("↔ Ширина по частотам"))
        c.addView(u.switch("Включить", P.widthOn, L.t("Выключатель сохраняет положения ползунков.")) { v -> P.widthOn = v; Engine.changed(); show() })
        run { val pr = u.flow(6); val now = WidthPresets.match(P)
            for (q in WidthPresets.list.filter { !(P.hp() && it.id == "cabin") }) pr.addView(u.chip(q.name, now == q.id) { if (now == q.id) P.widthOn = false else { P.widthOn = true; P.monoHz = q.mono; P.sideHi = q.hi }; Engine.changed(); show() })
            c.addView(pr); WidthPresets.list.firstOrNull { it.id == now }?.let { c.addView(u.note(L.t(it.about), 1)) } }
        c.addView(u.slider("Бас в центр (моно ниже)", 0.0, 250.0, 5.0, P.monoHz, { if (it < 1) L.t("выкл") else "${it.roundToInt()} " + L.t("Гц") }) { v, f -> P.monoHz = v; eqApply(f) })
        c.addView(u.slider("Верхи шире", -6.0, 9.0, 0.5, P.sideHi, { if (kotlin.math.abs(it) < 0.05) L.t("как есть") else spDb(it) }) { v, f -> P.sideHi = v; eqApply(f) })
        c.addView(u.mut(L.t(if (P.hp()) "«Бас в центр» собирает низ в середину — плотнее и одинаково в обоих ушах. «Верхи шире» раздвигает только верх: сцена шире, голос и бас остаются на месте." else "«Бас в центр» собирает низ в середину — плотнее и одинаково у обоих ушей/дверей. «Верхи шире» раздвигает только верх: сцена шире, голос и бас остаются на месте.")))
        return gate(c, "space") }
    // ---------------- резервная копия и файлы JamesDSP / ViPER ----------------
    fun MainActivity.backupCard(): LinearLayout { val c = u.card(); c.addView(u.h("💾 Резервная копия настроек"))
        c.addView(u.mut(L.t("Все настройки в один файл: звук машины и наушников, вид, пресеты, обученные регуляторы магнитолы, свои профили AutoEQ и свои комнаты. Пригодится при переустановке и переносе на другую магнитолу.")))
        val r = u.flow(6)
        r.addView(u.btn("💾 Сохранить в файл", true) { runCatching { startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
            .putExtra(Intent.EXTRA_TITLE, "DSP-настройки-" + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) + ".json"), RQ_BK_SAVE) } })
        r.addView(u.btn("📂 Загрузить из файла") { runCatching { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), RQ_BK_LOAD) } })
        c.addView(r); return c }
    fun MainActivity.importCard(): LinearLayout { val c = u.card(); c.addView(u.h("📥 Файлы JamesDSP и ViPER4Android"))
        c.addView(u.mut(L.t("Импульсы .irs / .wav — в «Комнаты»; кривые DDC .vdc — коррекция звука; пресеты JamesDSP (.tar) — эквалайзер, бас, реверберация, кроссфид, ширина и лимитер переносятся в приложение.")))
        c.addView(u.btn("📥 Загрузить файлы…", true) { runCatching { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), RQ_IMPORT) } })
        // кривые DDC — включаются здесь; список, удаление (по одному, выбранные, всё) — в менеджере файлов
        Import.list(this).filter { it.kind == "vdc" }.let { l -> if (l.isNotEmpty()) { c.addView(u.text(L.t("Коррекция DDC"), 13.5, C.text, true))
            for (f in l) { val row = u.row(6); row.addView(u.text(f.title, 13, if (f.active) C.acc else C.text, f.active), u.lp(0, -2, 1f))
                row.addView(u.chip(if (f.active) "Вкл" else "Выкл", f.active) { Import.toggleVdc(this, f); Engine.changed(); show() })
                c.addView(row) } } }
        val all = FileLib.all(P)
        c.addView(u.btn("📁 " + L.t("Все файлы") + " (${all.size} · ${FileLib.kb(FileLib.size(all))}) — " + L.t("удалить, переименовать")) { filesSheet() })
        return c }

    // ---------------- «Пространство»: реверберация, дилей, комнаты ----------------
    fun MainActivity.spDb(v: Double) = String.format("%+.1f", v).replace('.', ',') + " " + L.t("дБ")
    fun MainActivity.fmtS(v: Double) = (if (v < 10) String.format("%.1f", v) else String.format("%.0f", v)).replace('.', ',') + " " + L.t("с")
    fun MainActivity.fmtHz(v: Double) = if (v >= 1000) String.format("%.1f", v / 1000).replace('.', ',').removeSuffix(",0") + " " + L.t("кГц") else "${v.roundToInt()} " + L.t("Гц")
    fun MainActivity.pct(v: Double) = "${(v * 100).roundToInt()} %"
