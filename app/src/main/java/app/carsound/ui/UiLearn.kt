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

// Обучение регуляторам DSP магнитолы.
// Функции экрана — расширения MainActivity (состояние экрана — в MainActivity.kt).

    /** Вернуть DSP магнитолы к исходным значениям: выученные регуляторы и FYT. force — даже если приложение их не трогало. */
    fun MainActivity.restoreHeadUnit(force: Boolean) { if (Remote.isClient()) { Remote.cmd(this, "restore"); return }; if (force) DspLearn.setFlat(this, false); runCatching { DspLearn.restoreAll(this, force) }; runCatching { if (HeadUnit.Fyt.active) HeadUnit.Fyt.use(false) } }
    /** Для задержки: что показывает родное DSP сейчас (число и единицы) — чтобы переводить наши мс в его шаги. */
    /** Запомнить регулятор: задержка — в мс/см; уровень канала — в дБ; ФВЧ/ФНЧ — в Гц; фаза — переключатель. */
    fun MainActivity.learnKnob(nm: String, ch: DspLearn.Change) {
        when {
            nm.startsWith("Задержка") -> askDelayUnit(nm, ch)
            nm.startsWith("Громкость канала ") -> askUnit(nm, ch, "db", "Сколько дБ показывает родное DSP на этом канале сейчас?", "например -3 (не 0)")
            nm.startsWith("ФВЧ ") || nm.startsWith("ФНЧ ") -> askUnit(nm, ch, "hz", "Какую частоту (Гц) показывает родное DSP на этом канале сейчас?", "например 80")
            nm.startsWith("Фаза ") || nm == "Loudness" -> { DspLearn.rememberSwitch(this, nm, ch); Tip.show(this, L.t("Запомнил: ") + L.t(nm)); Engine.changed(); show() }
            nm == "Бас-буст (сила)" -> askTwo(nm, ch, "Бас-буст: сколько дБ показывало родное DSP до и после?")
            nm == "Эквалайзер — полоса…" -> { val ed = android.widget.EditText(this).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL; hint = L.t("например 125") }
                AppAlert(this).setTitle(L.t("Какая это полоса (частота, Гц)?")).setView(ed).setPositiveButton("OK") { _, _ -> val hz = ed.text.toString().replace(',', '.').toDoubleOrNull()
                    if (hz == null || hz < 10 || hz > 22000) Tip.show(this, L.t("Введи частоту полосы, например 125")) else askTwo("EQ ${if (hz >= 1000) String.format(java.util.Locale.US, "%.0f", hz) else hz.roundToInt().toString()} " + "Гц", ch, "Полоса EQ: сколько дБ показывало родное DSP до и после?") }.setNegativeButton(L.t("Отмена"), null).show() }
            else -> { DspLearn.remember(this, nm, ch); Tip.show(this, L.t("Запомнил: ") + L.t(nm)); show() } }
    }
    /** Полоса EQ, бас-буст: у таких регуляторов «0 дБ» — не ноль в цифрах DSP, поэтому нужны два показания: было и стало. */
    fun MainActivity.askTwo(nm: String, ch: DspLearn.Change, q: String) {
        val box = u.col(0, 6); fun ed(h: String) = android.widget.EditText(this).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED; hint = L.t(h); setTextColor(C.text) }
        val a = ed("было, дБ (например 0)"); val b = ed("стало, дБ (например 3)"); box.addView(a); box.addView(b); box.setPadding(u.dp(20), 0, u.dp(20), 0)
        AppAlert(this).setTitle(L.t(q)).setMessage(L.t("Цифры DSP: было ") + (ch.old ?: "?") + L.t(", стало ") + (ch.new ?: "?")).setView(box)
            .setPositiveButton("OK") { _, _ -> val x = a.text.toString().replace(',', '.').toDoubleOrNull(); val y = b.text.toString().replace(',', '.').toDoubleOrNull()
                if (x == null || y == null || !DspLearn.remember2(this, nm, ch, "db", x, y)) Tip.show(this, L.t("Нужны два разных числа: было и стало"))
                else { Tip.show(this, L.t("Запомнил: ") + L.t(nm)); Engine.changed(); show() } }.setNegativeButton(L.t("Отмена"), null).show()
    }
    /** «⬇ Забрать из DSP магнитолы» — что сейчас стоит в родном DSP, переносится в приложение. */
    fun MainActivity.importHu() = if (Remote.isClient()) { Remote.cmd(this, "import"); Tip.show(this, L.t("Забираю настройки из DSP магнитолы…")) } else learnBg("Забираю настройки из DSP магнитолы…") { val t = DspLearn.importTo(this, P)
        runOnUiThread { Engine.changed(); AppAlert(this).setTitle(L.t("Забрать из DSP магнитолы")).setMessage(L.t(t)).setPositiveButton("OK", null).show() } }
    fun MainActivity.askUnit(nm: String, ch: DspLearn.Change, unit: String, q: String, hint0: String) {
        val ed = android.widget.EditText(this).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED; hint = L.t(hint0) }
        AppAlert(this).setTitle(L.t(q)).setMessage(L.t("Значение «после» из списка: ") + (ch.new ?: "?")).setView(ed)
            .setPositiveButton(L.t("Запомнить")) { _, _ -> val v = ed.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0
                if (v == 0.0) { Tip.show(this, L.t("Нужно число не 0 — поставь в родном DSP другое значение и выучи снова")); return@setPositiveButton }
                DspLearn.remember(this, nm, ch, unit, v); Tip.show(this, L.t("Запомнил: ") + L.t(nm)); Engine.changed(); show() }
            .setNegativeButton(L.t("не знаю")) { _, _ -> DspLearn.remember(this, nm, ch); Tip.show(this, L.t("Запомнил без единиц — менять его приложение не сможет, только вернуть как было")); show() }.show()
    }
    fun MainActivity.askDelayUnit(nm: String, ch: DspLearn.Change) {
        val ed = android.widget.EditText(this).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL; hint = L.t("например 1.25") }
        fun done(unit: String) { val v = ed.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0
            if (unit != "raw" && v <= 0) { Tip.show(this, L.t("Введи число больше нуля — сколько показывает родное DSP")); return }
            DspLearn.remember(this, nm, ch, unit, v); Tip.show(this, L.t("Запомнил: ") + L.t(nm)); show() }
        AppAlert(this).setTitle(L.t("Сколько показывает родное DSP на этой задержке сейчас?")).setMessage(L.t("Значение «после» из списка: ") + (ch.new ?: "?") + L.t(". Введи число с экрана родного DSP и выбери единицы."))
            .setView(ed).setPositiveButton(L.t("мс")) { _, _ -> done("ms") }.setNeutralButton(L.t("см")) { _, _ -> done("cm") }.setNegativeButton(L.t("не знаю")) { _, _ -> done("raw") }.show()
    }
    fun MainActivity.copyText(t: String) { runCatching { getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("CarSound", t)); Tip.show(this, L.t("Скопировано")) } }
    fun MainActivity.shareZip() {
        val uri = DspLearn.lastZip(this) ?: return
        runCatching { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, "CarSound DSP").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), L.t("Отправить архив"))) }
            .onFailure { Tip.show(this, L.t("Не открылось — файл лежит в Download/CarSound_DSP")) }
    }
    fun MainActivity.learnBg(what: String, work: () -> Unit) { learnBusy = what; show(); Thread { runCatching { work() }.onFailure { Engine.note("DSP: ${it.message}") }; runOnUiThread { learnBusy = ""; show() } }.start() }
    /** Профиль DSP из файла: показать, что в нём, и применить только после «да». Свои выученные ручки остаются. */
    fun MainActivity.dspProfileAsk(txt: String) {
        val p = DspLearn.parseProfile(txt)
        if (p.error != null) { Tip.show(this, L.t(p.error) + (if (p.skipped.isNotEmpty()) ": " + p.skipped.take(3).joinToString("; ") { r -> r.substringBefore(": ") + ": " + L.t(r.substringAfter(": ")) } else ""), true); return }
        val kinds = p.knobs.groupingBy { DspLearn.kindOf(it.name) }.eachCount()
        val names = mapOf("dly" to "задержки", "lvl" to "уровни каналов", "inv" to "фаза", "hp" to "ФВЧ", "lp" to "ФНЧ", "eq" to "полосы EQ", "bb" to "бас-буст", "ld" to "Loudness", "" to "прочие ручки")
        val have = DspLearn.knobs(this).map { it.name }.toSet(); val fresh = p.knobs.count { it.name !in have }
        val msg = L.t(if (p.sameUnit) "Профиль с этой же магнитолы." else "Профиль с другой магнитолы:") + (if (!p.sameUnit && p.id.isNotEmpty()) " " + p.id else "") + "\n\n" +
            L.t("В файле:") + " " + kinds.entries.joinToString(", ") { L.t(names[it.key] ?: it.key) + " ×" + it.value } + "\n" +
            (if (p.skipped.isNotEmpty()) L.t("Отброшено (битые или подозрительные):") + " " + p.skipped.size + "\n" else "") +
            L.t("Добавится новых:") + " " + fresh + ". " + L.t("Ручки, уже выученные на этой магнитоле, остаются — они важнее файла.") + "\n\n" +
            L.t("После загрузки включи «DSP магнитолы» и проверь на слух: если звук не тот — «↩ Вернуть магнитолу как было до приложения».")
        AppAlert(this).setTitle(L.t("Загрузить профиль DSP?")).setMessage(msg)
            .setPositiveButton(L.t("Да, загрузить")) { _, _ -> val n = DspLearn.applyProfile(this, p); Tip.show(this, L.t("Добавлено ручек:") + " " + n, n == 0); show() }
            .setNegativeButton(L.t("Отмена"), null).show() }
    /** Значения не дошли до DSP магнитолы — сказать прямо (и что приложение дошлёт само). */
    fun MainActivity.pendNoteTo(c: LinearLayout) { when (Dev.pendWhy()) {
        1 -> c.addView(u.note(L.t("Shizuku или встроенный ADB не подключён — настройки DSP магнитолы не дошли. Как только права оболочки появятся, приложение отправит их само."), 2))
        2 -> c.addView(u.note(L.t("Магнитола не приняла:") + " " + Dev.pendNames().split(", ").joinToString(", ") { L.t(it) } + ". " + L.t("Попробую ещё раз сам."), 2)) } }
    /** «▶ Проба AK7604»: левый передний дважды стихает, ответ — на слух. Пульт присылает команду — проба идёт на экране магнитолы. */
    fun MainActivity.akProbeAsk() { if (Remote.isClient()) { Remote.cmd(this, "akProbe"); Tip.show(this, L.t("Проба — на магнитоле: слушай левый передний, ответ — на её экране."), true); return }
        learnBg("Проба AK7604…") { val t = Ak7604.probe { st -> runOnUiThread { if (learnBusy.isNotEmpty() && learnBusy != st) { learnBusy = st; show() } } }
                val chip = runCatching { Ak7604.readAll() }.getOrElse { "✖ " + it.message }
                val path = Ak7604.log(this, "проба", t + "\n\nНастройки чипа:\n" + chip + "\n\nСлужба магнитолы:\n" + runCatching { Ak7604.serverInfo() }.getOrElse { "✖ " + it.message })
                fun answer(yes: Boolean) { getSharedPreferences("learn", 0).edit().putBoolean("ak7604ok", yes).apply(); Engine.note("AK7604: проба на слух — " + (if (yes) "да" else "нет"))
                    Thread { Ak7604.log(this, "ответ", "Левый передний стихал: " + (if (yes) "ДА" else "НЕТ")); runOnUiThread { Tip.show(this, L.t("Записал в") + " $path"); show() } }.start() }
                runOnUiThread { AppAlert(this).setTitle(L.t("Проба AK7604")).setMessage(L.t(t) + "\n\n" + L.t("Всё записано в") + " " + path + "\n\n" + L.t("Левый передний дважды стихал?"))
                    .setCancelable(false)
                    .setPositiveButton(L.t("Да, стихал")) { _, _ -> answer(true) }
                    .setNegativeButton(L.t("Нет")) { _, _ -> answer(false) }.show() } }  }
    fun MainActivity.learnCard(): View {
        if (Remote.isClient()) return learnRemote()
        val c = u.card(); c.addView(u.h("🎓 DSP магнитолы — обучение"))
        c.addView(u.mut("Приложение учится управлять встроенным DSP твоей магнитолы — любого производителя и чипа. Ты меняешь одну настройку в родном DSP, приложение смотрит, что поменялось в системе, проверяет это на слух вместе с тобой и запоминает. Исходные значения сохраняются — «↩ Как было» возвращает магнитолу в заводское состояние."))
        if (!DspLearn.ready()) { c.addView(u.note("Нужен Shizuku или встроенный ADB (Shizuku на магнитоле с root видит больше всего).", 2)); c.addView(u.btn("Подключить встроенный ADB", true) { openSheet(L.t("Встроенный ADB")) { adbCard() } }); c.addView(u.btn("Подключить Shizuku") { shizukuFlow() }); return c }
        val done = DspLearn.isDone(this)
        learnProgress(c, done)
        if (learnBusy.isNotEmpty()) { c.addView(u.note("⏳ $learnBusy", 2))
            if (learnBusy.startsWith("Глубокая")) c.addView(u.btn("⏹ Остановить и упаковать собранное") { DspLearn.deepStop = true; Tip.show(this, L.t("Останавливаю…")) })
            return c }
        // главная кнопка: вернуть процессор магнитолы как было до приложения (то же делается само при закрытии приложения и при «DSP выкл»)
        if (DspLearn.knobs(this).isNotEmpty() || Ak7604.known(this) || (TwDsp.present() && TwDsp.eqChipOk(TwDsp.knownChip(this)))) c.addView(u.btn("⬇ Забрать настройки из DSP магнитолы", true) { importHu() })
        // профиль выученного — файлом: себе на будущее (переустановка, новая магнитола) или владельцу такой же магнитолы
        val pr = u.flow(8)
        if (DspLearn.knobs(this).isNotEmpty()) pr.addView(u.btn("📤 Сохранить профиль DSP в файл") { runCatching { startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
            .putExtra(Intent.EXTRA_TITLE, "CarSound_DSP_" + android.os.Build.MODEL.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json"), MainActivity.RQ_DSP_SAVE) } })
        pr.addView(u.btn("📥 Загрузить профиль DSP из файла") { runCatching { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), MainActivity.RQ_DSP_LOAD) } })
        c.addView(pr)
        if (DspLearn.knobs(this).isNotEmpty() || HeadUnit.Fyt.active) c.addView(u.btn("↩ Вернуть магнитолу как было до приложения", true) { restoreHeadUnit(true); Tip.show(this, L.t("Возвращаю настройки DSP магнитолы к исходным")); h.postDelayed({ show() }, 900) })
        // обучение завершено (кнопкой): инструменты обучения не показываем — только то, чем управлять
        if (!done) learnTools(c) { return c }
        learnOps(c)
        return c
    }

    /** Пульт: учится приложение на самой магнитоле (смотрит, что меняется в её родном DSP) — здесь то, что выучено, и управление им. */
    fun MainActivity.learnRemote(): View {
        val c = u.card(); c.addView(u.h("🎓 DSP магнитолы — обучение"))
        val kn = DspLearn.knobs(this)
        c.addView(u.mut(L.t("Обучение идёт на самой магнитоле: меняешь настройку в её родном DSP — приложение там смотрит, что поменялось. Отсюда — всё, что уже выучено, и управление чипом.")))
        c.addView(u.kv(L.t("Выучено регуляторов"), if (kn.isEmpty()) "—" else "${kn.size}", if (kn.isEmpty()) C.mut else C.acc))
        if (kn.isNotEmpty()) c.addView(u.mut(kn.joinToString(", ") { L.t(it.name) }))
        if (kn.isNotEmpty() || Ak7604.known(this) || (TwDsp.present() && TwDsp.eqChipOk(TwDsp.knownChip(this)))) c.addView(u.btn("⬇ Забрать настройки из DSP магнитолы", true) { importHu() })
        if (kn.isNotEmpty() || Dev.ho("fyt").optBoolean("act")) c.addView(u.btn("↩ Вернуть магнитолу как было до приложения", true) { restoreHeadUnit(true); Tip.show(this, L.t("Возвращаю настройки DSP магнитолы к исходным")) })
        if (Ak7604.known(this)) {
            c.addView(if (Ak7604.present(this)) u.note("🎛 Найден чип AKM AK7604 — им можно управлять напрямую (задержки, уровни, фаза, кроссоверы каждого выхода), без обучения. Сначала — проба.", 1)
                else u.note("🎛 Родное DSP той же платформы, что у магнитол с чипом AK7604 (служба car). Если проба на слух пройдёт — управление напрямую, как у AK7604.", 2))
            if (!Ak7604.active(this)) c.addView(u.btn("▶ Проба AK7604", true) { akProbeAsk() }) }
        learnOps(c)
        return c }

    /** Инструменты обучения (проверка магнитолы, фон, находки, AK7604, глубокая проверка, шаги 1–3). stop — карточка дальше не строится (как раньше). */
    private inline fun MainActivity.learnTools(c: LinearLayout, stop: () -> Unit) {
        // всё про магнитолу — одним файлом для автора (работает и без Shizuku; с ним — и собранное глубокой проверкой)
        c.addView(u.btn("📦 Отчёт для разработчика (всё в один ZIP)") { learnBg("Собираю отчёт…") { val uri = DevReport.pack(this)
            runOnUiThread { if (uri == null) Tip.show(this, L.t("ZIP не получился")) else { Tip.show(this, L.t("Сохранено: Download/CarSound_DSP")); shareZip() } } } })
        c.addView(u.mut("Сводка о магнитоле: чип, выходы звука, эффекты прошивки, настройки звука, что нашло обучение. С Shizuku или встроенным ADB — ещё и собранное глубокой проверкой. Пришли этот файл автору."))
        // шаг 0: проверка — какой DSP, какие чипы и какими способами можно управлять
        val ways = DspLearn.waysSaved(this)
        if (ways == null) { c.addView(u.btn("🔎 Проверить магнитолу: чипы и способы управления", true) { learnBg("Проверяю чипы, DSP-приложения, микшер и права…") { DspLearn.detect(this) } }); stop(); return }
        c.addView(u.text("Что нашлось", 14, C.text, true))
        for (w in ways) c.addView(u.text(android.text.SpannableString((if (w.ok) "✔ " else "✖ ") + L.t(w.title) + " — " + w.detail), 12.5, if (w.ok) C.text else C.mut))
        c.addView(u.btn("↻ Проверить заново") { learnBg("Проверяю…") { DspLearn.detect(this) } })
        // запасной способ без возни: учиться в фоне, пока ты пользуешься родным DSP
        c.addView(u.switch("Учиться в фоне", DspLearn.bgOn(this), "Пока открыто родное DSP магнитолы, приложение само смотрит, что меняется, и складывает находки сюда. Ничего не меняет — только смотрит. Каждую настройку достаточно подвинуть один раз.") { on -> DspLearn.setBg(this, on); show() })
        val cand = DspLearn.candidates(this).filter { cd -> DspLearn.knobs(this).none { it.key == cd.key } }
        if (cand.isNotEmpty()) {
            c.addView(u.h("Найдено в фоне: ${cand.size}").apply { setPadding(0, u.dp(8), 0, u.dp(4)) })
            for (ch in cand.takeLast(12).reversed()) { val g = DspLearn.guessCh(ch)
                val row = u.col(0, 4).apply { background = u.bgr(C.card2, 12); setPadding(u.dp(10), u.dp(8), u.dp(10), u.dp(8)) }
                row.addView(u.text(android.text.SpannableString((if (g != null) "$g · " else "") + ch.key), 12.5, C.text, true))
                row.addView(u.text(android.text.SpannableString("${ch.old ?: "∅"}  →  ${ch.new ?: "∅"}"), 12, C.mut))
                val br = u.flow(6)
                br.addView(u.btn("▶ Проверить") { DspLearn.wiggle(this, ch) { Tip.show(this, L.t("Звук менялся? Тогда подтверди")) } })
                // раньше «✔ Это …» запоминало без единиц (кроме задержки) — громкость, ФВЧ, бас-буст приложение потом не могло двигать
                if (g != null) br.addView(u.btn("✔ Это «" + L.t(g) + "»", true) { learnKnob(g, ch) })
                br.addView(u.btn(if (g != null) "Другое…" else "✔ Это работает") { AppAlert(this).setTitle(L.t("Что это за настройка?")).setItems(KNOB_NAMES.map { L.t(it) }.toTypedArray()) { _, i -> val nm = KNOB_NAMES[i]; learnKnob(nm, ch) }.show() })
                br.addView(u.btn("✕") { DspLearn.dropCand(this, ch.key); show() })
                row.addView(br); c.addView(row) }
            c.addView(u.btn("Очистить находки") { DspLearn.clearCand(this); show() })
        }
        val pk = DspLearn.dspPackages(this)
        // AK7604 (alps A12 / MT8768): чипом управляет служба магнитолы — прямые команды, без обучения
        if (Ak7604.known(this)) {
            c.addView(if (Ak7604.present(this)) u.note("🎛 Найден чип AKM AK7604 — им можно управлять напрямую (задержки, уровни, фаза, кроссоверы каждого выхода), без обучения. Сначала — проба.", 1)
                else u.note("🎛 Родное DSP той же платформы, что у магнитол с чипом AK7604 (служба car). Если проба на слух пройдёт — управление напрямую, как у AK7604.", 2))
            val ra = u.flow(8)
            // всё пишется в один TXT (Download/CarSound_DSP/CarSound_AK7604.txt): проба, ответ «стихал/нет», настройки чипа, служба
            ra.addView(u.btn("▶ Проба AK7604", true) { akProbeAsk() })
            ra.addView(u.btn("📋 Настройки чипа") { learnBg("Читаю настройки чипа…") { val t = runCatching { Ak7604.readAll() }.getOrElse { "✖ " + it.message }
                val path = Ak7604.log(this, "настройки чипа", t)
                runOnUiThread { AppAlert(this).setTitle("AK7604").setMessage(L.t(t) + "\n\n" + L.t("Записано в") + " " + path).setPositiveButton("OK", null).show() } } })
            // один архив: отчёт TXT + программа службы магнитолы
            if (Ak7604.reportUri(this) != null) ra.addView(u.btn("📤 Отправить отчёт (ZIP)") { learnBg("Пакую в ZIP…") { val uri = Ak7604.packReport(this)
                runOnUiThread { if (uri == null) Tip.show(this, L.t("ZIP не получился:") + " Download/CarSound_DSP/CarSound_AK7604.txt")
                    else runCatching { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), L.t("Отправить отчёт"))) } } } })
            c.addView(ra)
            when (getSharedPreferences("learn", 0).let { if (it.contains("ak7604ok")) it.getBoolean("ak7604ok", false) else null }) {
                true -> c.addView(u.mut("✔ Проба прошла: управление чипом работает. Включи «Каналы — через чип AK7604» ниже."))
                false -> c.addView(u.mut("✖ На слух не сработало — скопируй текст пробы и пришли автору."))
                null -> {}
            }
        }
        c.addView(u.text(L.t("DSP магнитолы:") + " " + (pk.joinToString(", ").ifEmpty { L.t("не найдено") }), 12.5, C.mut))
        val r0 = u.flow(8)
        val runDeep = { learnBg("Глубокая проверка: запускаю…") { val t = DspLearn.deep(this) { st -> runOnUiThread { if (learnBusy.isNotEmpty() && learnBusy != st) { learnBusy = st; show() } } }
            runOnUiThread { AppAlert(this).setTitle(L.t("Глубокая проверка")).setMessage(L.t(t)).setPositiveButton("OK", null).apply { if (DspLearn.lastZip(this@learnTools) != null) setNeutralButton(L.t("📤 Отправить")) { _, _ -> shareZip() } }.show() } } }
        val hu = DspLearn.headUnit(this)
        if (hu.yes) { c.addView(u.btn("🔬 Глубокая проверка чипа (для разбора)", true) { runDeep() })
            if (DspLearn.dspPackages(this).isEmpty()) c.addView(u.mut(L.t("Похоже на магнитолу") + " (" + hu.signs.joinToString(", ") { L.t(it) } + "), " + L.t("но её DSP-приложение не нашлось — проверка соберёт всё остальное."))) }
        else { c.addView(u.mut(L.t("🔬 Глубокая проверка чипа нужна на магнитоле — здесь не похоже на магнитолу") + (if (hu.signs.isNotEmpty()) " (" + L.t("есть только:") + " " + hu.signs.joinToString(", ") { L.t(it) } + ")" else "") + ". " + L.t("Если это всё-таки магнитола — проверь вручную.")))
            c.addView(u.btn("Это магнитола — всё равно проверить") { runDeep() }) }
        r0.addView(u.btn("📦 Сохранить DSP-приложения") { learnBg("Сохраняю APK и сведения в Download/CarSound_DSP…") { val t = DspLearn.extract(this); runOnUiThread { AppAlert(this).setTitle(L.t("Готово")).setMessage(t).setPositiveButton("OK", null).show() } } })
        val launch = pk.firstNotNullOfOrNull { packageManager.getLaunchIntentForPackage(it) }
        if (launch != null) r0.addView(u.btn("🎛 Открыть родной DSP") { runCatching { startActivity(launch) } })
        // собранное глубокой проверкой — в обычный ZIP (deep.tgz от root другие приложения не берут) и отправить куда угодно
        r0.addView(u.btn("🗜 Упаковать собранное в ZIP") { learnBg("Пакую в ZIP…") { val t = DspLearn.packZip(this)
            runOnUiThread { AppAlert(this).setTitle(L.t("Архив")).setMessage(L.t(t)).setPositiveButton("OK", null).apply { if (DspLearn.lastZip(this@learnTools) != null) setNeutralButton(L.t("📤 Отправить")) { _, _ -> shareZip() } }.show() } } })
        if (DspLearn.lastZip(this) != null) r0.addView(u.btn("📤 Отправить архив", true) { shareZip() })
        c.addView(r0)
        learnPlan(c)
        val learning = DspLearn.before != null
        if (!learning) {
            // ведёт обучение само: следующий шаг — что сделать в родном DSP; чего нет в магнитоле — пропустить
            val st = DspLearn.nextStep(this)
            if (st != null) { c.addView(u.note("➡ " + L.t("Следующий шаг") + ": " + L.t(st) + "\n" + L.t(DspLearn.stepHow(st)), 2))
                val sr = u.flow(8)
                sr.addView(u.btn("1 · Запомнить как сейчас", true) { DspLearn.stepName = st; learnBg("Фотографирую настройки системы…") { DspLearn.start(this) } })
                sr.addView(u.btn("⤼ " + L.t("Пропустить — этого нет в родном DSP")) { DspLearn.skip(this, st); DspLearn.stepName = null; show() })
                c.addView(sr) }
            else c.addView(u.btn("1 · Запомнить как сейчас", true) { DspLearn.stepName = null; learnBg("Фотографирую настройки системы…") { DspLearn.start(this) } })
            c.addView(u.mut("Потом: открой родной DSP, поменяй ОДНУ настройку сильно (например, задержку ПЛ до упора или фейдер назад), вернись и нажми «Что изменилось»."))
        } else {
            c.addView(u.note("2 · Теперь в родном DSP поменяй одну настройку и вернись сюда.", 2))
            val r = u.flow(8)
            r.addView(u.btn("3 · Что изменилось", true) { learnBg("Сравниваю до и после…") { DspLearn.finish(this); DspLearn.before = null } })
            r.addView(u.btn("Отмена") { DspLearn.before = null; show() }); c.addView(r)
        }
        DspLearn.last?.let { res ->
            c.addView(u.h("Найдено: ${res.changes.size} изменений · ${res.log.size} строк журнала").apply { setPadding(0, u.dp(10), 0, u.dp(4)) })
            if (res.changes.isEmpty()) c.addView(u.note("Настройки и файлы не поменялись — значит, DSP шлёт значения прямо в чип. Тогда нужен разбор его приложения: нажми «🔬 Глубокая проверка чипа» и отправь архив из Download/CarSound_DSP автору (Instagram в «О программе»).", 2))
            for (ch in DspLearn.rank(res.changes).take(14)) { val g = DspLearn.guessCh(ch)
                val row = u.col(0, 4).apply { background = u.bgr(C.card2, 12); setPadding(u.dp(10), u.dp(8), u.dp(10), u.dp(8)) }
                row.addView(u.text(android.text.SpannableString(ch.key), 12.5, C.text, true))
                row.addView(u.text(android.text.SpannableString("${ch.old ?: "∅"}  →  ${ch.new ?: "∅"}"), 12, C.mut))
                val br = u.flow(6)
                br.addView(u.btn("▶ Проверить на слух") { Tip.show(this, L.t("Слушай: значение 2 раза переключится туда-обратно")); DspLearn.wiggle(this, ch) { Tip.show(this, L.t("Готово. Звук менялся? Тогда «✔ Это работает»")) } })
                // шаг обучения: то, что просили поменять, — одним нажатием (у фильтров — выбор: пара или один канал)
                DspLearn.stepName?.let { st -> val nms = DspLearn.stepNames(st).filter { it != g }
                    if (nms.size == 1) br.addView(u.btn("✔ " + L.t("Это") + " «" + L.t(nms[0]) + "»", g == null) { learnKnob(nms[0], ch) })
                    else if (nms.size > 1) br.addView(u.btn("✔ " + L.t("Это") + " " + L.t(st) + "…", g == null) { AppAlert(this).setTitle(L.t("Чей это фильтр?")).setItems(nms.map { L.t(it) }.toTypedArray()) { _, i -> learnKnob(nms[i], ch) }.show() }) }
                if (g != null) br.addView(u.btn("✔ Это «" + L.t(g) + "»", true) { learnKnob(g, ch) })
                br.addView(u.btn(if (g != null) "Другое…" else "✔ Это работает") { AppAlert(this).setTitle(L.t("Что это за настройка?")).setItems(KNOB_NAMES.map { L.t(it) }.toTypedArray()) { _, i -> val nm = KNOB_NAMES[i]
                    learnKnob(nm, ch) }.show() })
                row.addView(br); c.addView(row)
            }
            c.addView(u.btn("📋 Скопировать отчёт для автора") { val t = runCatching { java.io.File(cacheDir, "learn.txt").readText() }.getOrDefault(""); getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("DSP", t.take(60000))); Tip.show(this, L.t("Скопировано. Полный отчёт — в Download/CarSound_DSP")) })
        }
    }

    /** Что приложение сможет на этой магнитоле: напрямую (известный чип), обучением (если есть в родном DSP), что пропущено и чего не сможет. */
    private fun MainActivity.learnPlan(c: LinearLayout) {
        val direct = ArrayList<String>(); val cant = ArrayList<String>()
        if (Ak7604.known(this)) { direct += listOf("задержки и уровни каждого выхода", "фаза", "ФВЧ/ФНЧ парами: перед, тыл, саб", "эквалайзер чипа", "бас-буст", "Loudness")
            cant += "полную тишину одного динамика — чип опускает канал только до −10 дБ" }
        if (runCatching { FytDsp.on(this) }.getOrDefault(false)) { direct += "задержки (до 8 мс)"; if (runCatching { FytDsp.lvlOn(this) }.getOrDefault(false)) direct += "уровни каналов" }
        if (runCatching { TwDsp.on(this) }.getOrDefault(false)) direct += "эквалайзер чипа (через MCU)"
        val pg = DspLearn.progress(this)
        c.addView(u.text(L.t("Чему научится приложение на этой магнитоле"), 14, C.text, true).apply { setPadding(0, u.dp(8), 0, 0) })
        if (direct.isNotEmpty()) c.addView(u.mut("✔ " + L.t("Напрямую, без обучения:") + " " + direct.joinToString(", ") { L.t(it) } + "."))
        if (pg.missing.isNotEmpty()) c.addView(u.mut("🎓 " + L.t("Обучением, если это есть в родном DSP:") + " " + pg.missing.joinToString(", ") { L.t(it) } + "."))
        if (pg.skipped.isNotEmpty()) { c.addView(u.mut("⤼ " + L.t("Пропущено — нет в родном DSP:") + " " + pg.skipped.joinToString(", ") { L.t(it) } + "."))
            c.addView(u.btn("↺ " + L.t("Вернуть пропущенное")) { DspLearn.unskipAll(this); show() }) }
        if (cant.isNotEmpty()) c.addView(u.mut("✖ " + L.t("Не сможет:") + " " + cant.joinToString(", ") { L.t(it) } + "."))
        c.addView(u.mut(L.t("Чего нет в чипе, делает движок приложения: эквалайзер, фильтры и задержки на проводах, сцена, бас, динамика.")))
    }

    /** Чем управлять: каналы через AK7604 / задержки через DSP магнитолы, выученные регуляторы. Видно и после «Завершить обучение». */
    private fun MainActivity.learnOps(c: LinearLayout) {
        val knobs = DspLearn.knobs(this)
        // задержки: считает приложение (сайт, голова, стрелки, квадратики), делает DSP магнитолы
        val dk = DspLearn.delayKnobs(this); val nDk = dk.count { it != null }
        if (Ak7604.active(this)) {
            // чип AK7604: всё по каналам — прямыми командами, выучивать ничего не нужно
            c.addView(u.switch("Каналы — через чип AK7604", P.huDelay, L.t("Задержки (шаг 0,01 мс), уровни и фаза каждого угла и ФВЧ/ФНЧ переда и тыла делает чип магнитолы — на любом звуке, даже радио и Bluetooth.") + " " +
                L.t("Эквалайзер, тембр, компрессор, «Бас» и лимитер — в приложении. Эквалайзер, тонкомпенсацию и бас-буст родного DSP приложение не трогает: хочешь — выставь их ровными там.")) { on ->
                P.huDelay = on; if (on) { P.outCh = 2; Out.quadActive = false; P.matrix4 = false } else DspLearn.leaveToEngine(this, P); Engine.changed(); show() })
            if (P.huDelay) {
                Ak7604.pairWarn(P)?.let { c.addView(u.note(it, 2)) }
                if (P.corners.any { it.db > 0.5 }) c.addView(u.mut("Чип умеет только убавлять канал (−10…0 дБ): самый громкий канал становится 0 дБ, остальные — относительно него."))
                val akLast = if (Remote.isClient()) Dev.hs("akLast") else Ak7604.lastPush; if (akLast.isNotEmpty()) c.addView(u.mut(akLast))
                // фаза 180° каждого канала — кнопками, как в родном приложении (переворачивает сам чип)
                val ph = u.flow(6); ph.addView(u.text(L.t("Фаза 180°:"), 12.5, C.mut, true).apply { gravity = Gravity.CENTER_VERTICAL; minHeight = u.touch })
                for (i in 0..3) { val cr = P.corners[i]; ph.addView(u.chip(chShort[i], cr.inv) { cr.inv = !cr.inv; Engine.changed(); Tip.show(this, L.t(chFull[i]) + ": " + L.t(if (cr.inv) "фаза перевёрнута (180°)" else "фаза прямая (0°)")); show() }) }
                c.addView(ph)
                c.addView(u.switch("Эквалайзер — чипом", P.eqChip, "Вырезы общего эквалайзера делает чип (шаг 1 дБ), подъёмы — приложение до лимитера (чип стоит после него: его подъёмы переливали бы звук — треск). С «Запасом под эквалайзер чипа» чип делает всю кривую.") { P.eqChip = it; if (it) P.eqLin = false; P.eqPick = if (it) "chip" else if (P.eqLin) "lin" else "eng"; Engine.changed(); show() })
                c.addView(u.switch("Бас-буст и Loudness — чипом", P.chipFx, "Loudness делает сам чип — после громкости, как в родном приложении. Бас-буст (54–214 Гц, до +8 дБ) — блоком чипа с «Запасом под эквалайзер чипа», без него — той же частотой и силой в кривой приложения до лимитера (без треска). Включаются и настраиваются как обычно: Звук → Улучшения и полные пресеты.") { P.chipFx = it; P.fxPick = if (it) "chip" else "eng"; Engine.changed(); show() })
            }
            c.addView(u.btn("↩ Как было (заводские)") { if (Remote.isClient()) Remote.cmd(this, "restore") else { DspLearn.setFlat(this, false); DspLearn.restoreAll(this, true) }; if (P.huDelay) { P.huDelay = false; Engine.changed() }; Tip.show(this, L.t("Возвращаю исходные значения")); h.postDelayed({ show() }, 800) })
        } else if (FytDsp.on(this)) {
            c.addView(u.mut("Задержки каналов сейчас ставит чип магнитолы через службу FYT (эксперимент) — переключатель в карточке «🎛 DSP магнитолы» выше."))
        } else if (nDk > 0) {
            c.addView(u.switch("Задержки — через DSP магнитолы", P.huDelay, L.t("Каналов выучено:") + " $nDk " + L.t("из 4") + " (" + (0..3).filter { dk[it] != null }.joinToString(", ") { L.t(chShort[it]) } + "). " + L.t("Задержки настраиваешь как обычно — в приложении, а выставляет их чип магнитолы. Эквалайзер, компрессор, лимитер и остальное делает приложение. Звук из приложения идёт стерео (2 канала), перед и зад разводит магнитола.")) { on ->
                P.huDelay = on; if (on) { P.outCh = 2; Out.quadActive = false; P.matrix4 = false } else DspLearn.leaveToEngine(this, P); Engine.changed(); show() })
            if (nDk < 4) c.addView(u.note("Не хватает задержки: " + (0..3).filter { dk[it] == null }.joinToString(", ") { chShort[it] } + " — выучи её так же (поменяй в родном DSP, «Что изменилось», «✔ Это работает»).", 2))
        } else if (P.huDelay) c.addView(u.note("Режим «DSP магнитолы» включён, но задержки чипа ещё не выучены — пока их делает приложение. Выучи «Задержка ПЛ…ЗП» ниже, и их возьмёт чип.", 2))
        // режим движка: родной DSP не складывается с обработкой приложения
        if (Ak7604.active(this) || DspLearn.knobs(this).any { it.name.startsWith("EQ ") || it.name.startsWith("Бас-буст") || it.name == "Loudness" })
            c.addView(u.switch("Родной DSP — ровно, пока звук делает приложение", DspLearn.flatWanted(this), L.t("Когда режим «DSP магнитолы» выключен и звук делает движок приложения, родной эквалайзер, бас-буст и Loudness магнитолы — в ноль (у AK7604 ещё задержки, фаза и уровни каналов), иначе они звучали бы вместе с обработкой приложения. ФВЧ/ФНЧ родного DSP остаются: фильтры берегут динамики. Переход — одним шагом, без промежуточного возврата родного. В «DSP магнитолы» всё как раньше. Выключишь обработку — родное вернётся, как было.")) { v ->
                if (Remote.isClient()) Remote.cmd(this, "huFlat", v) else { DspLearn.setFlat(this, v); Engine.changed() }; show() })
        if (P.huDelay) pendNoteTo(c)
        if (knobs.isNotEmpty()) {
            c.addView(u.h("Выученные регуляторы").apply { setPadding(0, u.dp(10), 0, u.dp(4)) })
            if (knobs.any { it.key.startsWith("prefs/") }) c.addView(u.mut("Регуляторы из файлов родного DSP (с root) применяются перезапуском его приложения — пачкой и не чаще раза в 3 с. В этот момент возможен короткий щелчок."))
            if (Remote.isClient()) c.addView(u.mut(knobs.joinToString(", ") { L.t(it.name) }))
            else for (k in knobs) { val v = DspLearn.read(this, k.key); val r = u.row(8)
                r.addView(u.text(L.t(k.name) + "  ·  " + (v ?: "?"), 14, C.text), u.lp(0, -2, 1f))
                val n = v?.toDoubleOrNull()
                if (n != null) { fun step(d: Int) { learnBg(L.t(k.name) + "…") { DspLearn.touch(this); DspLearn.write(this, k.key, (if (n % 1.0 == 0.0) (n.toLong() + d).toString() else String.format(java.util.Locale.US, "%.2f", n + d * 0.1))) } }
                  r.addView(u.btn("−") { step(-1) }); r.addView(u.btn("+") { step(1) }) }
                c.addView(r) }
            val rr = u.flow(8)
            rr.addView(u.btn("↩ Как было (заводские)") { if (Remote.isClient()) Remote.cmd(this, "restore") else { DspLearn.setFlat(this, false); DspLearn.restoreAll(this, true) }; Tip.show(this, L.t("Возвращаю исходные значения")); h.postDelayed({ show() }, 800) })
            rr.addView(u.btn("Забыть выученное") { if (Remote.isClient()) { Remote.cmd(this, "forget"); return@btn }; DspLearn.restoreAll(this, true); DspLearn.resetLearning(this); Engine.changed(); show() })
            c.addView(rr)
        }
    }

    /** Ход обучения: проценты, полоска, чего не хватает; «Шаг назад» (по одному, до нуля), «Завершить», «Сбросить». */
    fun MainActivity.learnProgress(c: LinearLayout, done: Boolean) {
        val pg = DspLearn.progress(this); val steps = DspLearn.undoSteps(this)
        c.addView(u.text(L.t("Обучение") + ": " + pg.pct + " %  ·  " + L.t("выучено") + " " + pg.done + " " + L.t("из") + " " + pg.total + (if (done) "  ·  " + L.t("завершено") else ""), 15, if (pg.pct >= 100) C.acc else C.text, true))
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; background = u.bgr(C.card2, 99); clipToOutline = true }
        bar.addView(View(this).apply { background = u.bgr(C.acc, 99) }, LinearLayout.LayoutParams(0, -1, pg.done.toFloat()))
        bar.addView(View(this), LinearLayout.LayoutParams(0, -1, (pg.total - pg.done).toFloat()))
        c.addView(bar, LinearLayout.LayoutParams(-1, u.dp(8)).apply { topMargin = u.dp(4); bottomMargin = u.dp(6) })
        if (!done && pg.missing.isNotEmpty()) c.addView(u.mut(L.t("Ещё не выучено:") + " " + pg.missing.joinToString(", ") { L.t(it) } + ". " + L.t("Не всё есть в каждой магнитоле — заверши, когда выучено то, что тебе нужно.")))
        val r = u.flow(8)
        if (steps > 0) r.addView(u.btn("↶ " + L.t("Шаг назад") + " (" + steps + ")") { val gone = DspLearn.stepBack(this); Engine.changed()
            Tip.show(this, if (gone.isEmpty()) L.t("Вернул обучение, как было до последнего изменения") else L.t("Снял:") + " " + gone.joinToString(", ") { L.t(it) }); show() })
        if (!done) {
            r.addView(u.btn("✔ " + L.t("Завершить обучение"), true) { AppAlert(this).setTitle(L.t("Завершить обучение?"))
                .setMessage(L.t("Выучено") + " " + pg.pct + " %. " + L.t("Выученное остаётся и работает. Окно обучения закроется и больше не будет мешать. Продолжить или обучить заново — здесь же: Настройки → Магнитола."))
                .setPositiveButton(L.t("Завершить")) { _, _ -> DspLearn.setDone(this, true); DspLearn.setBg(this, false); DspLearn.before = null; show() }.setNegativeButton(L.t("Отмена"), null).show() })
            if (DspLearn.knobs(this).isNotEmpty()) r.addView(u.btn("🔄 " + L.t("Сбросить обучение")) { askRelearn() })
        } else {
            r.addView(u.btn("🎓 " + L.t("Продолжить обучение")) { DspLearn.setDone(this, false); show() })
            r.addView(u.btn("🔄 " + L.t("Обучить заново")) { askRelearn() })
        }
        if (r.childCount > 0) c.addView(r)
    }
    /** Сбросить выученное и начать с 0 % (окно обучения снова открыто). «Шаг назад» вернёт выученное. */
    fun MainActivity.askRelearn() = AppAlert(this).setTitle(L.t("Сбросить обучение?"))
        .setMessage(L.t("Выученные регуляторы вернутся к заводским значениям, обучение начнётся с 0 %. Передумаешь — «Шаг назад» вернёт выученное."))
        .setPositiveButton(L.t("Сбросить и начать")) { _, _ -> DspLearn.resetLearning(this); Engine.changed(); show() }.setNegativeButton(L.t("Отмена"), null).show()

