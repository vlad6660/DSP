package app.carsound

import android.app.AlertDialog
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlin.math.abs

// Окно подтверждения пресета: что изменится «было → станет», какие пресеты снимутся и какие добавятся.
// Одно на всё приложение: полные пресеты, «Мои», пресеты ИИ, стили EQ, «↩ Как было».

object PresetDiff {
    class Row(val name: String, val was: String, val now: String) { val changed get() = was != now }

    private fun t(s: String) = L.t(s)
    private fun f1(v: Double) = String.format("%+.1f", v).replace('.', ',')
    private fun db(v: Double) = f1(v) + " " + t("дБ")
    private fun off() = t("выкл")

    fun tone(q: Params) = if (!q.toneOn || q.tone.all { abs(it) < 0.05 }) off() else q.tone.joinToString(" / ") { f1(it) } + if (q.toneSoftOn) " · " + t("мягко") else ""
    fun comp(q: Params) = if (!q.comp.on) off() else (CompPresets.music.firstOrNull { it.id == q.comp.style }?.name?.let { t(it) } ?: t("свой")) +
        String.format(" · %.0f %s · 1:%.1f", q.comp.thr, t("дБ"), q.comp.ratio).replace('.', ',')
    fun lim(q: Params) = if (!q.lim.on) off() else (LimPresets.list.firstOrNull { it.id == q.lim.preset }?.name?.let { t(it) } ?: t("свой")) +
        " · " + t("потолок") + " " + db(q.lim.ceil) + (if (q.lim.drive > 0.05) " · " + t("вход") + " " + db(q.lim.drive) else "") +
        (if (q.lim.guard) " · 🛡" else "") + (if (q.lim.soft > 0.02) " · " + t("мягко") else "")
    fun bass(q: Params) = if (!q.bass.on) off() else (BassPresets.byId(q.bass.preset)?.name?.let { t(it) } ?: if (q.bass.preset == BassPresets.SYS) t("✨ Под мою систему") else t("свой")) +
        " · " + t("объём") + " " + f1(q.bass.boost) + " · " + t("глубина") + " " + f1(q.bass.sub) + String.format(" · %s %.0f ", t("от"), q.bass.subsonic) + t("Гц")
    fun loud(q: Params) = if (!q.smartLoud) off() else String.format("%d %% · +%.1f ", (q.smartLoudAmt * 100).toInt(), q.ldBase).replace('.', ',') + t("дБ")
    fun bb(q: Params) = if (!q.bbOn) off() else String.format("%.0f ", q.bbHz) + t("Гц") + " " + db(q.bbDb)
    fun vb(q: Params) = if (q.vBass < 0.01) off() else "${(q.vBass * 100).toInt()} %"
    fun head(q: Params) = String.format("%.1f ", q.headStaticDb()).replace('.', ',') + t("дБ")
    fun eq(q: Params) = run { val c = q.engineCurve(); val mx = c.maxOrNull() ?: 0.0; val mn = c.minOrNull() ?: 0.0
        if (mx < 0.1 && mn > -0.1) t("ровно") else t("от") + " " + f1(mn) + " " + t("до") + " " + f1(mx) + " " + t("дБ") } +
        (AiPresets.eqNow(q)?.let { " · ✨ «" + t(it.name) + "»" } ?: "")
    fun space(q: Params) = when { !q.space.revOn -> off(); q.space.room.isNotEmpty() -> t("комната") + " «" + RoomLib.nameOf(q.space.room) + "»"; else -> (RevPresets.list.firstOrNull { it.id == q.space.revPre }?.name?.let { t(it) } ?: t("своя")) + " · " + db(q.space.mix) }
    fun delay(q: Params) = if (!q.space.dlOn) off() else String.format("%.0f ", q.space.dlMs) + t("мс") + " · " + db(q.space.dlMix)
    fun stage(q: Params) = if (!q.vcOn) off() else t("голос") + " " + db(q.midDb) + " · " + t("ширина") + " ${(q.width * 100).toInt()} %"
    fun wband(q: Params) = if (!q.widthOn) off() else t("низ в моно до") + String.format(" %.0f ", q.monoHz) + t("Гц") + " · " + t("верх") + " " + db(q.sideHi)
    fun hfr(q: Params) = if (!q.hfrOn) off() else "${(q.hfr * 100).toInt()} %"
    fun norm(q: Params) = if (!q.normOn) off() else String.format("%.0f LUFS", q.normTarget) + (if (q.normDown) " · " + L.t("только громкие — тише") else "")
    fun outGain(q: Params) = db(q.outGainDb)
    fun dyneq(q: Params) = if (!q.eqDyn) off() else (DynEqPresets.list.firstOrNull { it.id == q.dynEqP }?.name?.let { t(it) } ?: t("свой")) + " · " + (if (q.dynEqOver) t("поверх") else t("сам по себе"))
    /** Кто делает компрессор и лимитер в «Прямом управлении». */
    fun dynExec(q: Params) = if (!q.direct) "—" else t(if (q.dynEng) "Движок" else if (q.dynPart) "Android + движок" else "Android")
    fun onOff(b: Boolean) = if (b) t("вкл") else off()

    /** Все строки сравнения, по порядку цепочки звука. */
    fun rows(a: Params, b: Params): List<Row> = listOf(
        Row(t("Эквалайзер"), eq(a), eq(b)),
        Row(t("Тембр (низ / низ-середина / середина / верх)"), tone(a), tone(b)),
        Row(t("Loudness"), loud(a), loud(b)),
        Row(t("Бас-буст"), bb(a), bb(b)),
        Row(t("Бас без саба"), vb(a), vb(b)),
        Row(t("«Бас»"), bass(a), bass(b)),
        Row(t("Динамический EQ"), dyneq(a), dyneq(b)),
        Row(t("Компрессор"), comp(a), comp(b)),
        Row(t("Запас под динамику"), head(a), head(b)),
        Row(t("Лимитер"), lim(a), lim(b)),
        Row(t("Реверберация / комната"), space(a), space(b)),
        Row(t("Дилей"), delay(a), delay(b)),
        Row(t("Голос и ширина"), stage(a), stage(b)),
        Row(t("Ширина по частотам"), wband(a), wband(b)),
        Row(t("Восстановление верха"), hfr(a), hfr(b)),
        Row(t("Антишипение"), if (a.deEss < 0.001) off() else "${(a.deEss * 100).toInt()} %", if (b.deEss < 0.001) off() else "${(b.deEss * 100).toInt()} %"),
        Row(t("Одинаковая громкость треков"), norm(a), norm(b)),
        Row(t("Громкость как у оригинала"), onOff(a.autoGain), onOff(b.autoGain)),
        Row(t("Громкость DSP"), outGain(a), outGain(b))) +
        (if (a.direct || b.direct) listOf(Row(t("Компрессор и лимитер делает"), dynExec(a), dynExec(b))) else emptyList())

    /** Сколько ещё настроек звука изменится помимо строк выше (тонкие параметры). */
    fun otherChanges(a: Params, b: Params): Int { val ja = a.toJson(); val jb = b.toJson(); var n = 0
        for (k in AiPresets.SOUND_KEYS) if (ja.opt(k)?.toString() != jb.opt(k)?.toString()) n++
        val shown = rows(a, b).count { it.changed }; return (n - shown).coerceAtLeast(0) }
}

/**
 * Окно «Применить пресет?»: кривая «сейчас → после», список изменений, какие пресеты снимутся и добавятся.
 * [apply] вызывается только по «Применить».
 */
fun MainActivity.confirmPreset(title: String, about: String?, after: Params, selWas: List<String> = emptyList(), selNow: List<String> = emptyList(), badge: String? = null, fit: Boolean = false, apply: () -> Unit) {
    val col = u.col(0, 8).apply { setPadding(u.dp(18), u.dp(8), u.dp(18), u.dp(4)) }
    if (badge != null) col.addView(u.note(L.t(badge), 2))
    if (!about.isNullOrEmpty()) col.addView(u.mut(L.t(about)))
    if (fit) SystemFit.active(this, P)?.let { col.addView(u.kv("🚗 " + L.t("Под твою систему"), it.desc, C.acc)) }
    fun names(ids: List<String>) = ids.joinToString(", ") { id -> L.t(if (MasterPresets.list.any { it.id == id }) MasterPresets.title(id, P.hp()) else AiPresets.byId(id)?.name ?: id) }
    val gone = selWas.filter { it !in selNow }; val added = selNow.filter { it !in selWas }
    if (gone.isNotEmpty()) col.addView(u.kv(L.t("Снимется"), names(gone), C.yel))
    if (added.isNotEmpty()) col.addView(u.kv(L.t("Добавится"), names(added), C.acc))
    val keep = selNow.filter { it in selWas }; if (keep.isNotEmpty()) col.addView(u.kv(L.t("Останется"), names(keep), C.mut))
    col.addView(PresetCurve(this).apply { a = P; b = after; vol = Procs.volDb }, u.lp(-1, u.dp(150)))
    col.addView(u.text(L.t("серым — сейчас, цветом — после (на текущей громкости)"), 11.5, C.mut))
    val rows = PresetDiff.rows(P, after); val ch = rows.filter { it.changed }
    if (ch.isEmpty()) col.addView(u.mut(L.t("Звук не изменится — всё уже так.")))
    for (r in ch) col.addView(u.kv(r.name, r.was + "  →  " + r.now, C.acc))
    val other = PresetDiff.otherChanges(P, after); if (other > 0) col.addView(u.mut(L.t("И ещё тонких настроек:") + " $other"))
    presetExecNote(after)?.let { col.addView(it) }
    val same = rows.filter { !it.changed }.joinToString(", ") { it.name }
    if (same.isNotEmpty()) col.addView(u.text(L.t("Без изменений:") + " " + same, 11.5, C.mut))
    AppAlert(this).setTitle(L.t(title)).setView(ScrollView(this).apply { addView(col) })
        .setPositiveButton(L.t("Применить")) { _, _ -> apply() }.setNegativeButton(L.t("Отмена"), null).show()
}

/**
 * «Снять пресет» для любых пресетов (EQ, тембр, «Бас», сцена наушников…): перед применением запоминается, какими были
 * ровно те настройки, что пресет меняет. Повторное нажатие на включённый пресет возвращает их. Переключение между пресетами
 * одной области (area) хранит самое первое «как было». У машины и у наушников — своё (стена между режимами).
 */
object PresetUndo {
    private fun pr(ctx: android.content.Context) = ctx.getSharedPreferences(if (Engine.listenHp()) "pundo_hp" else "pundo", 0)
    // через текст — числа в том же виде, что и в сохранённом (−20.0 и −20 одно и то же; раньше пресет с целым числом сразу «гас»)
    private fun j(p: Params) = org.json.JSONObject(p.toJson().apply { remove("mP") }.toString())
    private fun same(a: Any?, b: Any?) = a?.toString() == b?.toString()
    private fun rec(ctx: android.content.Context, area: String) = pr(ctx).getString(area, null)?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
    private fun holds(o: org.json.JSONObject, cur: org.json.JSONObject): Boolean { val a = o.optJSONObject("a") ?: return false
        if (a.length() == 0) return false; for (k in a.keys()) if (!same(a.opt(k), cur.opt(k))) return false; return true }
    /** Применить пресет области к p, запомнив «как было». */
    fun apply(ctx: android.content.Context, area: String, id: String, p: Params, f: (Params) -> Unit) {
        val bj = j(p); val old = rec(ctx, area)?.takeIf { holds(it, bj) }; f(p); val aj = j(p)
        val keys = LinkedHashSet<String>(); for (k in aj.keys()) if (!same(aj.opt(k), bj.opt(k))) keys.add(k)
        val ob = old?.optJSONObject("b"); if (ob != null) for (k in ob.keys()) keys.add(k)
        val b = org.json.JSONObject(); val a = org.json.JSONObject()
        for (k in keys) { val v = if (ob != null && ob.has(k)) ob.get(k) else bj.opt(k); if (v != null) b.put(k, v); aj.opt(k)?.let { a.put(k, it) } }
        if (a.length() == 0) return
        pr(ctx).edit().putString(area, org.json.JSONObject().put("id", id).put("b", b).put("a", a).toString()).apply() }
    /** Какой пресет области стоит сейчас (и после него ничего в этих настройках не правили), иначе null. */
    fun current(ctx: android.content.Context, area: String, p: Params): String? = rec(ctx, area)?.takeIf { holds(it, j(p)) }?.optString("id")
    /** Что будет после «снять» (без применения), или null — если не запомнено. */
    fun undoPreview(ctx: android.content.Context, area: String, p: Params): Params? { val o = rec(ctx, area)?.takeIf { holds(it, j(p)) } ?: return null
        val full = p.toJson(); val b = o.getJSONObject("b"); for (k in b.keys()) full.put(k, b.get(k)); return Params().also { q -> runCatching { q.fromJson(full) } } }
    fun undo(ctx: android.content.Context, area: String, p: Params): Boolean { val q = undoPreview(ctx, area, p) ?: return false
        val listen = p.listen; val mp = p.masterP; runCatching { p.fromJson(q.toJson()) }.onFailure { return false }; if (p.listen != listen) p.setListen(listen); p.masterP = mp
        clear(ctx, area); return true }
    fun clear(ctx: android.content.Context, area: String) = pr(ctx).edit().remove(area).apply()
}

/** «✖ Сбросить пресеты» страницы: снять все пресеты этих областей сразу (вернуть, как было до них). null — ничего не стоит. */
fun MainActivity.areaResetBtn(vararg areas: String): android.view.View? {
    val on = areas.filter { PresetUndo.current(this, it, P) != null }; if (on.isEmpty()) return null
    return u.btn("✖ " + L.t("Сбросить пресеты")) { var any = false; for (a in on) if (PresetUndo.undo(this, a, P)) any = true
        if (any) { Engine.changed(); Tip.show(this, L.t("Пресеты сняты — как было до них")) }; show() } }

/**
 * Кнопка-пресет, которую всегда можно снять: нажали выключенный — окно «было → станет» и применить (с запоминанием);
 * нажали включённый — окно «Снять пресет» и вернуть, как было. Не запомнено (пресет ставили до 1.0.40) — fallback (к исходному).
 * quick — без окна (для мелких пресетов вроде расстановки сцены).
 */
fun MainActivity.areaPreset(area: String, id: String, name: String, about: String?, active: Boolean, f: (Params) -> Unit, fallback: ((Params) -> Unit)? = null,
                            badge: String? = null, fit: Boolean = false, quick: Boolean = false, done: () -> Unit = {}) {
    if (active) {
        val mem = PresetUndo.undoPreview(this, area, P)
        val back = mem ?: fallback?.let { fb -> fullCopy(P).also { fb(it) } }
        fun go() { if (!PresetUndo.undo(this, area, P)) { fallback?.invoke(P); PresetUndo.clear(this, area) }; done(); Engine.changed(); show() }
        if (back == null) { Tip.show(this, L.t("Этот пресет уже стоит")); return }
        if (quick) { go(); return }
        confirmPreset(L.t("Снять пресет") + " " + L.t(name), if (mem != null) "Вернётся, как было до пресета." else "Вернётся к исходному.", back) { go() }
        return }
    if (quick) { PresetUndo.apply(this, area, id, P, f); done(); Engine.changed(); show(); return }
    val after = fullCopy(P); f(after)
    confirmPreset(name, about, after, badge = badge, fit = fit) { PresetUndo.apply(this, area, id, P, f); done(); Engine.changed(); show() }
}


/** Наушники — без следов машины: названия пресетов, которые говорят про дорогу, стоянку, салон, в наушниках — свои;
 *  пресеты, которые имеют смысл только в машине (двери, багажник, «салон шире», SPL), в наушниках не показываются. */
object HpLabels {
    private val NAME = mapOf("place:quiet" to "Тихо вокруг", "place:city" to "Обычно", "place:road" to "Шумно вокруг",
        "lim:safe" to "Бережно", "lim:road" to "Шумно вокруг", "tone:t_road" to "✨ Шумно вокруг",
        "bsoft:nosub" to "🔊 Гармоники баса", "blim:guard" to "🛡 Без перегруза",
        // динамика канала (окно канала): без динамиков, саба, мидбаса и твитеров
        "chdyn:safe" to "🛡 Без перегруза", "chdyn:bass" to "Плотный бас")
    /** Описания для наушников: те же пресеты, но без салона, дверей, трассы и пищалок. */
    private val ABOUT = mapOf(
        // мягкость, компрессор и лимитер «Баса» — без салона, дверей, саба и усилителя
        "bsoft:velvet" to "Самый мягкий: ни «зубов», ни гула, лёгкое тепло. Бас обволакивает, а не долбит.",
        "bsoft:round" to "Бас круглее и слышнее: больше тепла, мягкий верх баса.",
        "bsoft:clean" to "Мягкость средняя, без сатурации, гул вырезан глубже: бас чёткий, без «бубнения».",
        "bsoft:nosub" to "Для наушников без глубокого баса (вкладыши, Bluetooth): тепло и гармоники низа (как MaxxBass) — басовая линия слышна, даже если самый низ наушники не играют.",
        "bcomp:guard" to "Сжимает только громкие удары у потолка: бас как есть, но наушники не перегружаются.",
        "blim:guard" to "Ловит только опасные пики баса: удар почти целиком, наушники не перегружаются.",
        "bass:soft" to "Мощный, но круглый и тёплый бас: без удара в уши, без гула. Обволакивает, а не долбит.",
        "bass:night" to "Для малой громкости: бас не пропадает, но и не давит на уши.",
        "bass:noboom" to "Если бас гудит и бубнит (резонанс чашек, неплотное прилегание): вырезает гул, оставляет глубину.",
        "bass:ai_warm" to "Круглый, бархатный бас, объём вокруг головы. Немного «лампового» тепла, острых краёв нет.",
        "tone:t_soft" to "Убирает резкость и шипение верха, звук теплее и не утомляет при долгом прослушивании.",
        "tone:t_noboom" to "Нижняя середина гудит и мажет — тут она прибрана, бас и верх остаются.",
        "tone:t_road" to "Шум вокруг съедает низ и разборчивость — тут они чуть подняты, без крика.",
        "place:quiet" to "Шума вокруг нет — сжатие слабее, динамика почти вся.",
        "place:city" to "Обычный фон вокруг: улица, офис, дом.",
        "place:road" to "Шумно вокруг (транспорт, метро): тихие места поднимаются сильнее.",
        "lim:safe" to "Потолок −3 дБ: запас для наушников и слабого усилителя телефона.",
        "lim:road" to "Шумно вокруг: громче и ровнее, длинное удержание — бас не дрожит.",
        "lim:max" to "+7 дБ: максимум громкости. Звук плотный, «радийный» — береги уши.")
    private val HIDE = setOf("rev:cabin", "bass:ai_doors", "bass:ai_trunk",
        // окно канала: пресеты под динамики машины (мидбас, овалы, коаксиал, твитер, саб) — в наушниках не к месту
        "chdyn:mid", "chdyn:tw", "chpr:mid16", "chpr:cmp13", "chpr:oval69", "chpr:coax", "chpr:tw", "chpr:sub")
    fun name(kind: String, id: String, name: String): String = if (Engine.listenHp()) NAME["$kind:$id"] ?: name else name
    fun about(kind: String, id: String, about: String): String = if (Engine.listenHp()) ABOUT["$kind:$id"] ?: about else about
    fun shown(kind: String, id: String) = !Engine.listenHp() || "$kind:$id" !in HIDE
}

/** Полная копия всех настроек (через JSON) — для предпросмотра «было → станет». Params.copy() копирует только сцену. */
fun fullCopy(p: Params): Params = Params().also { q -> runCatching { q.fromJson(p.toJson()) } }


/** Пресет и исполнители: что из пресета в текущем режиме не прозвучит (нужен движок — Shizuku) и что эффекты Android сделают
 *  только приблизительно. Пресеты задуманы для движка: у Android нет параллельного сжатия, мягкости лимитера, пространства и т. п. */
fun MainActivity.presetExecNote(a: Params): View? {
    if (!a.enabled) return null
    val miss = ArrayList<String>(); val approx = ArrayList<String>()
    fun chk(on: Boolean, f: String, name: String) { if (on && Caps.why(a, f) != null) miss.add(name) }
    chk(a.space.active(), "space", "пространство (реверберация, дилей)")
    chk(a.vcActive() || a.deEss > 0.001 || a.hfrNow() > 0.001 || a.monoNow() > 1 || kotlin.math.abs(a.sideNow()) > 0.05, "space", "ширина, голос, антишипение, верха")
    chk(a.bass.on, "bassdyn", "«Бас» (компрессор, мягкость, против гула)")
    chk(a.vBass > 0.02, "vbass", "бас без саба")
    chk(a.eqDyn, "dyneq", "динамический EQ")
    chk((a.smartLoud && !a.ldChipNow()) || (a.bbOn && !a.chipFxNow()), "loud", "Loudness и бас-буст")
    if (a.comp.on && Caps.who(a, "comp") == "android" && (a.comp.mix < 0.99 || a.comp.rms || a.comp.scHp > 0.5)) approx.add("компрессор (параллельное сжатие, детектор)")
    if (a.lim.on && Caps.who(a, "lim") == "android" && (a.lim.drive > 2.05 || (a.lim.softOn && a.lim.soft > 0.05))) approx.add("лимитер (усиление на входе, мягкость)")
    if (miss.isEmpty() && approx.isEmpty()) return null
    val t = StringBuilder()
    if (miss.isNotEmpty()) t.append(ShizukuBridge.say("Сейчас не прозвучит (это делает только движок — нужен Shizuku):")).append(" ").append(miss.joinToString(", ") { L.t(it) }).append(".")
    if (approx.isNotEmpty()) { if (t.isNotEmpty()) t.append("\n"); t.append(L.t("Эффекты Android сделают приблизительно:")).append(" ").append(approx.joinToString(", ") { L.t(it) }).append(".") }
    return u.note(t.toString(), 2)
}
