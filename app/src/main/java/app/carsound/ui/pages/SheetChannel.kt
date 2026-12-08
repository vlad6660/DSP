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

// Шторка канала (ПЛ/ПП/ЗЛ/ЗП): уровень, задержка, фаза, фильтры, EQ, динамика; общие помощники «paint/gate».
// Функции экрана — расширения MainActivity (состояние экрана — в MainActivity.kt).

    fun MainActivity.chanSheet(i: Int) {
        Crash.note("окно канала $i вкладка $chTab")
        selCorner = i
        openSheet(L.t(chFull[i]) + (if (P.hp()) " · " + L.t("наушники") else "")) {
            val cr = chCorner(i); val col = u.col(0, 12)
            val ch = u.row(6, false); for (k in 0..3) ch.addView(u.chip(chShort[k], k == i) { chanSheet(k) }, u.lp(0, -2, 1f)); col.addView(ch)
            val tabs = u.flow(6)
            if (chTab == "eq") chTab = "main"   // эквалайзер канала — на главном экране (тап по динамику на схеме)
            for ((k, t) in listOf("main" to (if (P.hp()) "Уровень" else "Задержка и уровень"), "flt" to "Фильтры, бас, мягкость", "comp" to "Компрессор", "lim" to "Лимитер")) tabs.addView(u.chip(t, chTab == k) { chTab = k; show() })
            col.addView(tabs)
            val c = u.card()
            if (P.huDelay && !P.hp()) c.addView(u.note(huRouteNote(i), 1))
            else if (i >= 2 && !(P.hp() || P.matrix4 || P.outCh == 4)) c.addView(u.note("В 2 каналах задний динамик получает тот же сигнал, что и ${chShort[i - 2]}: настраивай сторону на ${chShort[i - 2]}.", 2))
            // матрица «на провод Л/П»: цифра тыла на «Сцене» — как на сайте, а в провод тыл идёт с задержкой переда своей стороны
            else if (i >= 2 && !P.hp() && P.matrix4 && !P.rearDelays()) c.addView(u.note(L.t("Матрица «на провод Л/П»: тыл звучит в проводе своей стороны, с задержкой переда этой стороны. Своя задержка тыла — в 4 каналах, при «Задержки: у каждого из 4 углов» или чипом магнитолы."), 2))
            when (chTab) {
                "eq" -> { c.addView(u.h("Эквалайзер канала · 10 полос"))
                    for (k in 0 until 10) c.addView(u.slider(if (OCT10[k] >= 1000) "${(OCT10[k] / 1000).toInt()} " + L.t("кГц") else "${OCT10[k]} " + L.t("Гц"), -12.0, 12.0, 0.5, cr.eq[k], { String.format("%+.1f дБ", it) }) { v, f -> cr.eq[k] = v; eqApply(f) })
                    c.addView(u.btn("↺ Сбросить EQ канала") { cr.eq.fill(0.0); Engine.changed(); show() }) }
                "flt" -> { c.addView(u.h("Фильтры канала")); if (P.fltPaired() && !P.hp()) c.addView(u.mut(L.t("Чип делает ФВЧ и ФНЧ на пару: у второго динамика пары — то же самое.")))
                    c.addView(u.slider("ФВЧ (срез низа)", 0.0, 500.0, 5.0, cr.hp, { if (it <= 0) "выкл" else "${it.toInt()} Гц" }) { v, f -> cr.hp = v; P.pairFlt(i); eqApply(f) })
                    val hs = u.row(6); for ((s2, st) in SLOPES) hs.addView(u.chip(st, cr.hpSl == s2) { cr.hpSl = s2; P.pairFlt(i); slopeTip(s2); Engine.changed(); show() }); c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(hs) })
                    c.addView(u.slider("ФНЧ (срез верха)", 0.0, 20000.0, 50.0, cr.lp, { if (it <= 0) "выкл" else "${it.toInt()} Гц" }) { v, f -> cr.lp = v; P.pairFlt(i); eqApply(f) })
                    val ls = u.row(6); for ((s2, st) in SLOPES) ls.addView(u.chip(st, cr.lpSl == s2) { cr.lpSl = s2; P.pairFlt(i); slopeTip(s2); Engine.changed(); show() }); c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(ls) })
                    c.addView(u.h("Буст баса канала").apply { setPadding(0, u.dp(10), 0, u.dp(4)) })
                    c.addView(u.slider("Подъём", -6.0, 12.0, 0.5, cr.bb, { if (kotlin.math.abs(it) < 0.05) "выкл" else String.format("%+.1f дБ", it) }) { v, f -> cr.bb = v; eqApply(f) })
                    c.addView(u.slider("Ниже частоты", 30.0, 200.0, 5.0, cr.bbHz, { "${it.toInt()} Гц" }) { v, f -> cr.bbHz = v; eqApply(f) })
                    c.addView(u.h("Мягкость верха").apply { setPadding(0, u.dp(10), 0, u.dp(4)) })
                    c.addView(u.slider("Убрать резкость (выше 5 кГц)", 0.0, 9.0, 0.5, cr.soft, { if (it < 0.05) "выкл" else String.format("−%.1f дБ", it) }) { v, f -> cr.soft = v; eqApply(f) })
                    c.addView(u.slider("Добавка уровня канала", -24.0, 12.0, 0.5, cr.lvl, { String.format("%+.1f дБ", it) }) { v, f -> cr.lvl = v; eqApply(f) }) }
                "comp" -> { c.addView(u.h("Компрессор канала"))
                    val pr = u.row(6); val cur = if (!cr.cOn && !cr.lOn) "off" else cr.dynP; for (q in ChanDynPresets.list.filter { HpLabels.shown("chdyn", it.id) }) pr.addView(u.chip(HpLabels.name("chdyn", q.id, q.name), cur == q.id) { ChanDynPresets.apply(cr, if (cur == q.id && q.id != "off") "off" else q.id); Engine.changed(); show() })
                    c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(pr) })
                    c.addView(u.switch("Компрессор канала", cr.cOn, null) { cr.cOn = it; cr.dynP = ""; Engine.changed(); show() })
                    if (cr.cOn) { c.addView(u.slider("Порог", -50.0, 0.0, 1.0, cr.cThr, { String.format("%.0f дБ", it) }) { v, f -> cr.cThr = v; cr.dynP = ""; eqApply(f) })
                        c.addView(u.slider("Степень", 1.0, 10.0, 0.5, cr.cRat, { String.format("%.1f:1", it) }) { v, f -> cr.cRat = v; cr.dynP = ""; eqApply(f) })
                        c.addView(u.slider("Атака", 1.0, 100.0, 1.0, cr.cAtt, { "${it.toInt()} мс" }) { v, f -> cr.cAtt = v; cr.dynP = ""; eqApply(f) })
                        c.addView(u.slider("Спад", 20.0, 1000.0, 10.0, cr.cRel, { "${it.toInt()} мс" }) { v, f -> cr.cRel = v; cr.dynP = ""; eqApply(f) })
                        c.addView(u.slider("Компенсация громкости", 0.0, 12.0, 0.5, cr.cPost, { String.format("+%.1f дБ", it) }) { v, f -> cr.cPost = v; cr.dynP = ""; eqApply(f) })
                        c.addView(chanCompGraph(i, cr)) } }
                "lim" -> { c.addView(u.h("Лимитер канала"))
                    c.addView(u.switch("Лимитер канала", cr.lOn, if (P.hp()) "Этот канал не получит сигнал выше потолка — громкие пики не бьют по ушам" else "Динамик этого канала не получит сигнал выше потолка") { cr.lOn = it; cr.dynP = ""; Engine.changed(); show() })
                    if (cr.lOn) { c.addView(u.slider("Потолок", -12.0, 0.0, 0.5, cr.lCeil, { String.format("%.1f дБ", it) }) { v, f -> cr.lCeil = v; cr.dynP = ""; eqApply(f) })
                        if (!P.hp()) c.addView(u.slider("Отпускание", 10.0, 500.0, 5.0, cr.lRel, { "${it.toInt()} мс" }) { v, f -> cr.lRel = v; cr.dynP = ""; eqApply(f) })
                        c.addView(chanLimGraph(i, cr)) } }
                else -> {
                    if (!P.hp()) {
                        c.addView(u.h("Задержка"))
                        fun bump(k: Int) { cr.ms = (Math.round(cr.ms * 48.0) + k).coerceAtLeast(0L) / 48.0; P.delaySrc = "manual"; Engine.changed(); show() }
                        val bigMs = u.text(ms2(cr.ms) + " " + L.t("мс"), 34, C.corner[i], true).apply { gravity = Gravity.CENTER }; c.addView(bigMs)
                        val dr = u.row(8, false)
                        // узкое окно (телефон): кнопки без больших полей и в одну строку — иначе «0,1/0» рвалось
                        fun ar(v: View) = v.apply { (this as? TextView)?.let { t -> t.maxLines = 1; t.setPadding(u.dp(2), t.paddingTop, u.dp(2), t.paddingBottom) } }
                        // телефон стоя (окно канала узкое) — две строки: «раньше» и «позже», каждая кнопка вдвое шире
                        val two = !isWide() || resources.configuration.screenWidthDp < 560
                        val dr2 = if (two) u.row(8, false).apply { setPadding(0, u.dp(6), 0, 0) } else dr
                        dr.addView(ar(u.btn("◀◀\u00A00,10") { bump(-5) }), u.lp(0, -2, 1f)); dr.addView(ar(u.btn("◀\u00A00,02") { bump(-1) }), u.lp(0, -2, 1f))
                        dr2.addView(ar(u.btn("0,02\u00A0▶", true) { bump(1) }), u.lp(0, -2, 1f)); dr2.addView(ar(u.btn("0,10\u00A0▶▶", true) { bump(5) }), u.lp(0, -2, 1f)); c.addView(dr); if (two) c.addView(dr2)
                        c.addView(u.mut("◀ — раньше, ▶ — позже. Один шаг 0,02 мс = 1 сэмпл ≈ 7 мм пути звука."))
                        c.addView(u.slider("", 0.0, 20.0, 0.02, cr.ms, { String.format("%.2f мс", it) }) { v, f -> cr.ms = Math.round(v * 48.0) / 48.0; P.delaySrc = "manual"; bigMs.text = ms2(cr.ms) + " " + L.t("мс"); eqApply(f); if (f) show() })
                        c.addView(u.mut("Шаг 0,02 мс — это один сэмпл, 7 мм пути звука. В общей сцене считается от самого раннего канала: сейчас итог " + ms2(finalDelays()[i]) + " мс" + " (" + String.format("%.0f", finalDelays()[i] * P.sound() / 10).replace('.', ',') + " " + L.t("см") + ")."))
                    }
                    c.addView(u.h("Уровень").apply { setPadding(0, u.dp(8), 0, u.dp(4)) })
                    c.addView(u.slider("Уровень канала", -24.0, 6.0, 0.5, cr.db, { String.format("%+.1f дБ", it) }) { v, f -> cr.db = v; eqApply(f) })
                    val r = u.flow(8)
                    r.addView(u.chip(if (cr.mute) (if (chipMuteOnly()) "Канал: −10 дБ (чип)" else "Канал выключен") else "Канал играет", !cr.mute) { cr.mute = !cr.mute; Engine.changed(); show() })
                    r.addView(u.chip(if (cr.inv) "Фаза: перевёрнута" else "Фаза: прямая", !cr.inv) { cr.inv = !cr.inv; Engine.changed(); show() })
                    r.addView(u.chip("Соло", P.solo == i) { P.solo = if (P.solo == i) -1 else i; Engine.changed(false); show() })
                    if (P.huDelay && !P.hp() && cr.mute) c.addView(u.note(L.t(if (Ak7604.on) "DSP магнитолы не умеет выключать канал совсем — он убавлен на 10 дБ (тише чип не даёт)." else "DSP магнитолы выключать канал не умеет — убавь уровень этого канала его регулятором."), 2))
                    r.addView(u.btn("🔊 Тест") { Engine.testCorner(i) }); r.addView(u.btn("■ Стоп") { Procs.corner(-1); Engine.player?.stop() })
                    c.addView(r)
                    c.addView(u.btn("🎚 Эквалайзер этого канала") { dashCh = i; closeSheet(false); page = "dash"; show() })
                    if (!P.hp()) c.addView(u.btn("↩ Канал как на сайте (задержка, уровень, фильтры, EQ, бас, динамика)") { P.resetCorner(i); P.delaySrc = "manual"; Engine.changed(); show() })
                    c.addView(u.btn("Этот канал — на все 4 (фильтры, EQ, буст, динамика)") { for (o in (if (P.hp()) P.hpCorners else P.corners)) if (o !== cr) cr.procTo(o); Engine.changed(); Tip.show(this, L.t("Готово: обработка этого канала скопирована на все 4. Задержки и уровни сцены не тронуты.")); show() }) }
            }
            gate(c, when (chTab) { "eq" -> "cheq"; "flt" -> "chflt"; "comp", "lim" -> "chdyn"; else -> "chmain" }, i)
            col.addView(c); col
        }
    }

    fun MainActivity.fmtDb(d: Double) = if (d < -120) "тишина" else String.format("%.0f дБ", d)
    /** Не работает в текущем режиме — карточка серая и сверху пояснение (настройки при этом можно менять: заработают в другом режиме). */
    /** Расширенный вид + «Цвета по исполнителю»: метка «● Shizuku / Android / DSP магнитолы», рамка и заголовок карточки. */
    /** Заголовок карточки: жирный текст или строка, которая с него начинается. */
    fun MainActivity.isHead(v: View): Boolean = (v is TextView && v !is EditText && v.typeface?.isBold == true && v.text.length < 60) ||
        (v is LinearLayout && v.childCount > 0 && v.getChildAt(0).let { it is TextView && it !is EditText && it.typeface?.isBold == true })
    fun MainActivity.paint(c: LinearLayout, feat: String, ch: Int = 0): LinearLayout {
        if (!PathCol.on || !PathCol.ext) return c; val who = Caps.who(P, feat, ch) ?: return c; val col = PathCol.of(who)
        val head = c.childCount > 0 && isHead(c.getChildAt(0))
        if (head) c.getChildAt(0).let { h -> ((h as? TextView) ?: ((h as LinearLayout).getChildAt(0) as TextView)).setTextColor(col) }
        c.background = u.plate(cardColor[c] ?: C.card, 14, (col and 0x00FFFFFF) or 0xAA000000.toInt(), rivets = true)
        c.addView(u.pill("● " + L.t(Caps.whoName(P, who))).apply { setTextColor(col); background = u.bgr((col and 0x00FFFFFF) or 0x22000000, 99, (col and 0x00FFFFFF) or 0x77000000) },
            if (head) 1 else 0, LinearLayout.LayoutParams(-2, -2))
        return c }
    /** live = true: ручки двигаются и запоминаются и без движка (заработают, когда он запустится) — только пометка, без блокировки. */
    fun MainActivity.gate(c: LinearLayout, feat: String, ch: Int = 0, live: Boolean = false): LinearLayout { paint(c, feat, ch); val why = Caps.why(P, feat, ch) ?: return c
        val head = c.childCount > 0 && isHead(c.getChildAt(0))
        val shz = !P.direct && !Caps.canEngine(P) && !live
        for (k in 0 until c.childCount) if (!(k == 0 && head)) { c.getChildAt(k).alpha = if (live) 0.8f else 0.42f; if (shz) swallow(c.getChildAt(k)) }
        c.addView(u.note("⚠ " + ShizukuBridge.say(why) + " " + ShizukuBridge.say(Caps.where(P)), 2), if (head) 1 else 0)
        if (shz && PathCol.ext) c.addView(u.btn(ShizukuBridge.say("⚡ Включить через Shizuku"), true) { shizukuOffer() }, if (head) 2 else 1)
        return c }

/** Компрессор канала — как у общего: кривая вход → выход (порог, степень, компенсация), шарик — уровень канала сейчас и сколько
 *  сжимает; снизу (когда звук делает движок) — спектр того, что играет на этом канале (с его фильтрами, EQ, бустом) и сколько поджимается. */
fun MainActivity.chanCompGraph(i: Int, cr: Corner): View { val cp = Comp(); val eng = Caps.engine(P)
    val g = CompGraph(this).apply { pull = { cp.on = cr.cOn; cp.thr = cr.cThr; cp.ratio = cr.cRat; cp.atk = cr.cAtt; cp.rel = cr.cRel; cp.knee = 6.0; cp.post = cr.cPost; cp.auto = false }
        pull?.invoke(); comp = cp; spec = if (eng) SqueezeStrip("chc", i) { f -> ChanResp.db(cr, f) } else null
        liveIn = { Procs.chLev[i].takeIf { it > -90.0 } }; liveRed = { Procs.chRed[i] } }
    return g.also { it.layoutParams = u.lp(-1, u.dp(220 + (if (eng) 100 else 0))) } }
/** Лимитер канала — как у общего: потолок, шарик — пик канала сейчас и сколько срезает; снизу — что играет на канале и что срезается. */
fun MainActivity.chanLimGraph(i: Int, cr: Corner): View { val lm = Lim(); val eng = Caps.engine(P)
    val g = LimGraph(this).apply { pull = { lm.on = cr.lOn; lm.ceil = cr.lCeil; lm.rel = cr.lRel; lm.drive = 0.0 }
        pull?.invoke(); lim = lm; spec = if (eng) SqueezeStrip("chl", i) { f -> ChanResp.db(cr, f) } else null
        liveIn = { Procs.chLev[i].takeIf { it > -90.0 } }; liveRed = { Procs.chLim[i] } }
    return g.also { it.layoutParams = u.lp(-1, u.dp(190 + (if (eng) 100 else 0))) } }
/** DSP магнитолы с чипом AK7604: углы делает чип, а он убавляет канал только до −10 дБ — «выключить» и «соло» там значат «тише на 10 дБ». */
fun MainActivity.chipMuteOnly(): Boolean = !P.hp() && P.huDelay && Ak7604.active(this)
/** Задержки, которые чип магнитолы не примет (AK7604 — до 14 мс, FYT — до 8 мс): на схеме — полный расчёт, в чипе — урезано. */
fun MainActivity.chipOverNote(): View? { if (P.hp() || !P.huDelay) return null
    val mx = if (Ak7604.active(this)) 14.0 else if (FytDsp.on(this)) FytDsp.MS_MAX else return null
    if (P.shownDelays().none { it > mx + 0.004 }) return null
    return u.note("⚠ " + L.t("Чип магнитолы держит задержку только до") + " " + String.format("%.0f", mx) + " " + L.t("мс") + ". " + L.t("Каналы с большей задержкой урезаны до этого значения — сцена в машине будет чуть иначе, чем на схеме."), 2) }
