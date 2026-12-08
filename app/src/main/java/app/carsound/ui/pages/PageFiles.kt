package app.carsound

import android.app.AlertDialog
import android.content.Intent
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import app.carsound.MainActivity.Companion.RQ_IMPORT
import app.carsound.MainActivity.Companion.RQ_IR
import java.io.File
import kotlin.math.roundToInt

// Файлы JamesDSP / ViPER4Android: менеджер (все импульсы, DDC, пресеты — выбрать несколько, удалить выбранные или всё, переименовать)
// и свёртка-коррекция (весь звук через импульс, как Convolver в JamesDSP / ViPER).

/** Один файл библиотеки: импульс (комната / коррекция), кривая DDC или запись о перенесённом пресете. */
class LibFile(val kind: String, val title: String, val file: File, val key: String, val pack: String, val used: String)

object FileLib {
    private val presetLog get() = File(Engine.app.filesDir, "imported_presets.txt")
    fun all(p: Params): List<LibFile> { val out = ArrayList<LibFile>()
        for (r in RoomLib.rooms) out.add(LibFile("ir", r.name, r.file, r.key, r.pack, listOfNotNull(if (p.space.room == r.key) L.t("комната") else null, if (p.ir.key == r.key) L.t("коррекция") else null).joinToString(", ")))
        Import.ddcDir(Engine.app).listFiles()?.filter { it.name.endsWith(".vdc", true) }?.sortedBy { it.name.lowercase() }?.forEach { out.add(LibFile("ddc", it.nameWithoutExtension, it, it.name, "ddc", if (p.ddc == it.name) "DDC" else "")) }
        presetLog.takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() }?.forEach { out.add(LibFile("preset", it, presetLog, it, "preset", "")) }
        return out }
    fun size(l: List<LibFile>) = l.filter { it.kind != "preset" }.sumOf { it.file.length() }
    /** Удалить файлы; то, что ими пользовалось (комната, коррекция, DDC), выключается. */
    fun delete(p: Params, l: List<LibFile>): Int { var n = 0; val ctx = Engine.app
        for (f in l) when (f.kind) {
            "ir" -> { if (p.space.room == f.key) p.space.room = ""; if (p.ir.key == f.key) { p.ir.key = ""; p.ir.on = false }; Ir.forget(f.key); RoomLib.forget(f.key); if (f.file.delete()) n++ }
            "ddc" -> { if (p.ddc == f.key) p.ddc = ""; if (f.file.delete()) n++ }
            "preset" -> { val lf = presetLog; lf.writeText(lf.readLines().filter { it != f.key }.joinToString("\n")); n++ } }
        // пустые папки наборов — тоже долой
        RoomLib.dir(ctx).listFiles()?.filter { it.isDirectory && (it.listFiles()?.none { f -> RoomLib.isAudio(f.name) } ?: true) }?.forEach { it.deleteRecursively() }
        RoomLib.rescan(ctx); Import.clearCache(); return n }
    /** Переименовать импульс или DDC; ссылки на него в настройках переезжают. */
    fun rename(p: Params, f: LibFile, name: String): Boolean {
        val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim(); if (safe.isEmpty()) return false
        val ext = f.file.extension; val nf = File(f.file.parentFile, if (safe.endsWith(".$ext", true)) safe else "$safe.$ext"); if (nf.exists() || !f.file.renameTo(nf)) return false
        when (f.kind) {
            "ir" -> { val nk = "${f.pack}/${nf.name}"; if (p.space.room == f.key) p.space.room = nk; if (p.ir.key == f.key) p.ir.key = nk; Ir.forget(f.key); RoomLib.forget(f.key); RoomLib.rescan(Engine.app) }
            "ddc" -> { if (p.ddc == f.key) p.ddc = nf.name; Import.clearCache() } }
        return true }
    fun kb(b: Long) = if (b >= 1_048_576) String.format("%.1f ", b / 1_048_576.0).replace('.', ',') + L.t("МБ") else "${(b / 1024.0).roundToInt()} " + L.t("КБ")
    fun details(f: LibFile): String = when (f.kind) {
        "ir" -> { val i = Ir.info(f.file); listOfNotNull(RoomLib.packName(f.pack), i?.takeIf { it.ch > 0 }?.let { "${it.ch} " + L.t("кан.") }, i?.takeIf { it.sr > 0 }?.let { String.format("%.1f ", it.sr / 1000.0).replace(",0 ", " ").replace(".0 ", " ").replace('.', ',') + L.t("кГц") },
            i?.takeIf { it.sec > 0 }?.let { String.format(if (it.sec < 1) "%.0f " else "%.1f ", if (it.sec < 1) it.sec * 1000 else it.sec).replace('.', ',') + L.t(if (it.sec < 1) "мс" else "с") }, kb(f.file.length())).joinToString(" · ") }
        "ddc" -> "DDC · " + kb(f.file.length())
        else -> L.t("перенесённый пресет JamesDSP") }
}

/** Менеджер файлов: всё, что загружено и скачано, — с выбором нескольких и удалением. */
fun MainActivity.filesSheet() = openSheet(L.t("📁 Импульсы и файлы")) { val col = u.col(0, 10); RoomLib.load(this)
    val all = FileLib.all(P); fileSel.retainAll(all.map { it.file.absolutePath + "|" + it.key }.toSet())
    val c = u.card(); c.addView(u.h("📁 Импульсы, DDC и пресеты"))
    c.addView(u.mut(L.t("Всё, что загружено с телефона и скачано наборами: импульсы .irs / .wav (комнаты и коррекция), кривые DDC .vdc, перенесённые пресеты JamesDSP. Отметь нужные — удали выбранные или всё сразу.")))
    c.addView(u.kv(L.t("Всего"), "${all.size} · " + FileLib.kb(FileLib.size(all))))
    val fr = u.flow(6)
    for ((k, t) in listOf("all" to "Все", "ir" to "Импульсы", "ddc" to "DDC", "preset" to "Пресеты")) { val n = if (k == "all") all.size else all.count { it.kind == k }
        fr.addView(segBtn(L.t(t) + " · $n", fileFilter == k) { fileFilter = k; sheetFill() }) }
    c.addView(fr)
    val shown = all.filter { fileFilter == "all" || it.kind == fileFilter }
    fun id(f: LibFile) = f.file.absolutePath + "|" + f.key
    val sel = shown.filter { id(it) in fileSel }
    val ar = u.flow(6)
    ar.addView(u.btn(if (sel.size == shown.size && shown.isNotEmpty()) "☐ " + L.t("Снять выбор") else "☑ " + L.t("Выбрать все") + " (${shown.size})") {
        if (sel.size == shown.size) shown.forEach { fileSel.remove(id(it)) } else shown.forEach { fileSel.add(id(it)) }; sheetFill() })
    if (sel.isNotEmpty()) ar.addView(u.btn("🗑 " + L.t("Удалить выбранные") + " (${sel.size})", true) {
        AppAlert(this).setTitle(L.t("Удалить выбранные?")).setMessage(L.t("Файлов:") + " ${sel.size} · " + FileLib.kb(FileLib.size(sel)) + "\n" + L.t("То, что ими пользовалось (комната, коррекция, DDC), выключится."))
            .setPositiveButton(L.t("Удалить")) { _, _ -> val n = FileLib.delete(P, sel); sel.forEach { fileSel.remove(id(it)) }; Engine.changed(); Tip.show(this, L.t("Удалено:") + " $n"); sheetFill(); show() }.setNegativeButton(L.t("Отмена"), null).show() })
    if (shown.isNotEmpty()) ar.addView(u.btn("🗑 " + L.t("Удалить всё") + (if (fileFilter != "all") " · " + L.t(mapOf("ir" to "импульсы", "ddc" to "DDC", "preset" to "пресеты")[fileFilter] ?: "") else "")) {
        AppAlert(this).setTitle(L.t("Удалить всё?")).setMessage(L.t("Файлов:") + " ${shown.size} · " + FileLib.kb(FileLib.size(shown)) + "\n" + L.t("Скачанные наборы можно будет скачать снова."))
            .setPositiveButton(L.t("Удалить всё")) { _, _ -> val n = FileLib.delete(P, shown); fileSel.clear(); Engine.changed(); Tip.show(this, L.t("Удалено:") + " $n"); sheetFill(); show() }.setNegativeButton(L.t("Отмена"), null).show() })
    ar.addView(u.btn("📥 " + L.t("Добавить файлы")) { runCatching { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), RQ_IMPORT) } })
    c.addView(ar); col.addView(c)
    val lc = u.card()
    if (shown.isEmpty()) lc.addView(u.mut(L.t("Здесь пока пусто.")))
    for (f in shown.take(400)) { val on = id(f) in fileSel
        val row = u.row(8)
        row.addView(u.chip(if (on) "☑" else "☐", on) { if (on) fileSel.remove(id(f)) else fileSel.add(id(f)); sheetFill() })
        val tx = u.col(0, 0); tx.addView(u.text(f.title, 13.5, if (f.used.isNotEmpty()) C.acc else C.text, f.used.isNotEmpty())); tx.addView(u.text(FileLib.details(f) + (if (f.used.isNotEmpty()) " · " + L.t("сейчас:") + " " + f.used else ""), 11.5, C.mut))
        row.addView(tx, u.lp(0, -2, 1f))
        if (f.kind != "preset") row.addView(u.btn("✎") { val ed = EditText(this).apply { setText(f.file.nameWithoutExtension); setTextColor(C.text); setSelectAllOnFocus(true) }
            AppAlert(this).setTitle(L.t("Новое имя")).setView(ed).setPositiveButton(L.t("Сохранить")) { _, _ -> if (FileLib.rename(P, f, ed.text.toString())) { Engine.changed(); sheetFill(); show() } else Tip.show(this, L.t("Не вышло: такое имя уже есть?"), true) }.setNegativeButton(L.t("Отмена"), null).show() })
        lc.addView(row) }
    if (shown.size > 400) lc.addView(u.mut(L.t("Показаны первые 400 — выбери «Импульсы» / «DDC» или удали лишнее.")))
    col.addView(lc); col }

/** Свёртка-коррекция: весь звук через импульс (JamesDSP / ViPER Convolver). */
fun MainActivity.irCard(): LinearLayout { val c = u.card(); val ir = P.ir
    c.addView(u.h("🧩 Свёртка-коррекция (JamesDSP / ViPER)"))
    c.addView(u.mut(L.t("Весь звук проходит через импульс — как Convolver в JamesDSP и ViPER4Android: импульсы наушников и колонок, «звук как в…», коррекция АЧХ. «Комнаты» выше — другое: там импульс добавляет только отражения поверх звука.")))
    c.addView(u.switch("Включить свёртку", ir.on, L.t("Задержка звука +21 мс (свёртка работает блоками).")) { v -> if (v && ir.key.isEmpty()) { Tip.show(this, L.t("Сначала выбери или добавь импульс ниже"), true); show(); return@switch }; ir.on = v; Engine.changed(); show() })
    c.addView(u.kv(L.t("Импульс"), if (ir.key.isEmpty()) L.t("не выбран") else RoomLib.nameOf(ir.key) + (RoomLib.rooms.firstOrNull { it.key == ir.key }?.let { r -> " · " + FileLib.details(LibFile("ir", r.name, r.file, r.key, r.pack, "")) } ?: ""), if (ir.active()) C.acc else C.mut))
    if (irMsg.isNotEmpty()) c.addView(u.note(irMsg, 1))
    if (Ir.error.isNotEmpty() && ir.active()) c.addView(u.note(L.t("Не загрузился:") + " " + Ir.error, 3))
    val br = u.flow(6)
    br.addView(u.btn("📂 " + L.t("Добавить .irs / .wav"), true) { runCatching { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), RQ_IR) } })
    br.addView(u.btn("📁 " + L.t("Все файлы…")) { filesSheet() })
    c.addView(br)
    // свои файлы — сразу кнопками; скачанные наборы — в «Все файлы…» (их бывают сотни)
    val mine = RoomLib.rooms.filter { it.pack == "user" }
    if (mine.isNotEmpty()) { c.addView(u.text(L.t("Мои импульсы"), 13.5, C.mut)); val fl = u.flow(6)
        for (r in mine) fl.addView(u.chip(r.name, ir.key == r.key) { if (ir.key == r.key) ir.on = !ir.on else { ir.key = r.key; ir.on = true }; Engine.changed(); show() })
        c.addView(fl) }
    if (ir.key.isNotEmpty()) {
        c.addView(u.slider("Уровень после свёртки", -12.0, 6.0, 0.5, ir.gain, { String.format("%+.1f дБ", it) }) { v, f -> ir.gain = v; if (f) Engine.changed() })
        c.addView(u.slider("Через импульс (сухой / мокрый)", 0.0, 1.0, 0.05, ir.mix, { if (it > 0.995) L.t("весь звук") else "${(it * 100).roundToInt()} %" }) { v, f -> ir.mix = v; if (f) Engine.changed() })
        c.addView(u.slider("Перекрёстный канал (как в ViPER)", 0.0, 1.0, 0.05, ir.cross, { if (it < 0.01) L.t("выкл") else "${(it * 100).roundToInt()} %" }) { v, f -> ir.cross = v; if (f) Engine.changed() })
        c.addView(u.slider("Пропустить в начале", 0.0, 200.0, 1.0, ir.start, { if (it < 0.5) L.t("авто") else "${it.roundToInt()} " + L.t("мс") }) { v, f -> ir.start = v; if (f) Engine.changed() })
        c.addView(u.slider("Длина импульса", 0.0, 4.0, 0.05, ir.len, { if (it < 0.01) L.t("весь (до 4 с)") else String.format(if (it < 1) "%.0f мс" else "%.2f с", if (it < 1) it * 1000 else it).replace('.', ',') }) { v, f -> ir.len = v; if (f) Engine.changed() })
        val nr = u.flow(6); nr.addView(u.text(L.t("Уровень импульса:"), 12.5, C.mut))
        for ((k, t) in listOf("peak" to "По пику АЧХ (без перегруза)", "energy" to "По энергии", "off" to "Как в файле"))
            nr.addView(segBtn(L.t(t), ir.norm == k) { ir.norm = k; Engine.changed(); show() })
        c.addView(nr)
    }
    return gate(c, "space")
}
