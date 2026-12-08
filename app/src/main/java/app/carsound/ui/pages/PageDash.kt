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

// Главная («Сцена» на телефоне / панель): машина с головой, полосы EQ, каналы.
// Функции экрана — расширения MainActivity (состояние экрана — в MainActivity.kt).

    fun MainActivity.chCorner(i: Int) = if (P.hp()) P.hpCorners[i] else P.corners[i]
    fun MainActivity.ms2(v: Double) = String.format("%.2f", v).replace('.', ',')
    fun MainActivity.modeName() = when { P.direct && P.huDelay -> "Прямое · чип"; P.direct -> "Прямое управление"; P.hp() -> "Наушники"; P.huDelay && Ak7604.active(this) -> "4 канала · чип"; P.huDelay -> "4 канала · DSP магнитолы"; P.outCh == 4 -> "4 выхода Android"; P.matrix4 && P.matrixKind != "classic" && P.matrixPos == "fixed" -> "2 канала · матрица"; P.matrix4 -> "2 канала · матрица (декодер)"; else -> "2 канала" }
    fun MainActivity.glassCard(pad: Int = 14) = u.col(0, 6).apply { background = u.plate(C.card, 22, C.line); setPadding(u.dp(pad), u.dp(pad - 2), u.dp(pad), u.dp(pad - 2)) }
    /** Надпись в одну строку, которая при нехватке места ужимает шрифт (до 60 %), а не обрезается. Ширина должна быть задана родителем. */
    fun MainActivity.fit1(v: TextView): TextView { v.maxLines = 1; v.ellipsize = null; val mx = v.textSize.toInt().coerceAtLeast(8)
        v.setAutoSizeTextTypeUniformWithConfiguration(maxOf(6, (mx * 0.6f).toInt()), mx, 1, android.util.TypedValue.COMPLEX_UNIT_PX); return v }
    fun MainActivity.capLabel(t: String, color: Int = C.mut, size: Number = 11) = u.text(t, size, color, true).apply { if (!Skin.glass) { isAllCaps = true; letterSpacing = 0.12f } ; maxLines = 1 }
    fun MainActivity.segBtn(t: String, on: Boolean, f: () -> Unit) = u.chip(t, on) { f() }

    /** Эквалайзер главного экрана: чипы «Общий · ПЛ · ПП · ЗЛ · ЗП», «Ровно» и сама кривая.
     *  Общий — 31 полоса (тап — подробно), канал — 10 полос, тянутся пальцем, плюс готовые пресеты канала. */
    /** Подпись к оранжевому наложению «Баса» на графиках эквалайзера. */
    fun MainActivity.bassLegend(): View? { if (!P.bass.on) return null
        val t = when (P.bass.eqMode) { "max" -> L.t("Оранжевым — «Бас»: штрих — подъём эквалайзера, отданный «Басу» (не складывается), пунктир — итог с басом.")
            "cap" -> L.t("Оранжевым — «Бас»: пунктир — итог с басом, штрих — сколько «Баса» урезал общий предел.")
            else -> L.t("Оранжевым пунктиром — итог с «Басом» (поверх эквалайзера).") }
        return u.text(t, 11.5, 0xFFFF9A3D.toInt()).apply { setOnClickListener { navGo("sound:bass") } } }
    fun MainActivity.eqFlatNow() {
        if (dashCh < 0) { val f = Params.freqsN(P.nBands); for (k in P.userN.indices) P.userN[k] = if (k < f.size && P.useDsp) -Params.interpLog(ISO31, P.siteDsp, f[k]) else 0.0 }   // «Буст к EQ» остаётся поверх, если включён
        else { val cr = chCorner(dashCh); cr.eq.fill(0.0); cr.bb = 0.0; cr.soft = 0.0 }
        Engine.changed(); Tip.show(this, L.t(if (dashCh < 0) "Общий эквалайзер — ровно" else "Эквалайзер канала — ровно")); show() }
    fun MainActivity.boostToggle() { P.usePv = !P.usePv; Engine.changed()
        Tip.show(this, if (P.usePv) L.t("Буст к EQ включён: в среднем") + " +" + String.format("%.1f", P.boostMean()).replace('.', ',') + " " + L.t("дБ") + " — " + L.t(if (P.masterP.isEmpty()) "под твой эквалайзер" else "под пресет и твой эквалайзер") else L.t("Буст к EQ выключен")); show() }
    /** Premium: дорожка-переключатель во всю ширину — кнопки поровну, в одну строку; выбранная — золотом. */
    fun MainActivity.premSeg(): LinearLayout = u.row(0, false).apply { background = Dsp.Seg(u.d); setPadding(u.dp(3), u.dp(3), u.dp(3), u.dp(3))
        isBaselineAligned = false }   // по базовой линии кнопка с ужатым шрифтом съезжала вниз, соседние — вверх
    fun MainActivity.premSegItem(t: TextView, on: Boolean): TextView = t.apply { background = if (on) Prem.Pick(true, u.d) else null; setTextColor(if (on) Prem.ON_GOLD else 0xFFB9BEC6.toInt())
        gravity = Gravity.CENTER; minHeight = u.touch; minWidth = 0; minimumWidth = 0; setPadding(u.dp(4), 0, u.dp(4), 0); fit1(this) }
    /** Premium: переключатель-добавка (включается поверх, а не вместо) — своя кнопка с кромкой; включён — золотая кромка и точка. */
    fun MainActivity.premToggle(t: TextView, on: Boolean): TextView = t.apply {
        background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = u.dp(10).toFloat(); setColor(if (on) Prem.a(Prem.GOLD, 0x1E) else Prem.BTN); setStroke(maxOf(1, u.dp(1)), if (on) Prem.a(Prem.GOLD, 0xC0) else Prem.BTN_EDGE) }
        setTextColor(if (on) Prem.GOLD_TXT else 0xFFB9BEC6.toInt()); gravity = Gravity.CENTER; minHeight = u.touch; maxLines = 1; setPadding(u.dp(12), 0, u.dp(14), 0)
        setCompoundDrawablesRelativeWithIntrinsicBounds(Prem.Dot(if (on) Prem.GOLD else Prem.BTN_EDGE, u.d), null, null, null); compoundDrawablePadding = u.dp(8) }
    /** Premium, телефон: верх эквалайзера — каналы дорожкой (Общий · ПЛ · ПП · ЗЛ · ЗП), под ней — «Весь эквалайзер ›» и «Ровно» («Буст к EQ» — выше, рядом с «Динамическим»).
     *  Раньше всё стояло одной россыпью разных кнопок в две строки — выбор канала, действия и переключатель выглядели одинаково. */
    fun MainActivity.premEqTop(rear: Boolean): View { val col = u.col(0, 8)
        val seg = premSeg()
        fun one(t: String, on: Boolean, f: () -> Unit) = seg.addView(premSegItem(u.text(t, 13.5, C.text).apply { isClickable = true; setOnClickListener { NoCrash.act("кнопка «$t»") { f() } } }, on), u.lp(0, -2, 1f))
        one("Общий", dashCh < 0) { dashCh = -1; show() }
        for (i in 0..3) { if (!rear && i >= 2) continue; one(if (!rear) arrayOf("Левая", "Правая")[i] else chShort[i], dashCh == i) { dashCh = i; show() } }
        col.addView(seg, u.lp(-1, -2))
        val act = u.row(8, false).apply { isBaselineAligned = false }
        act.addView(u.row(8).apply { background = Prem.Bar(u.d); setPadding(u.dp(14), 0, u.dp(12), 0); minimumHeight = u.touch; isClickable = true
            setOnClickListener { openSheet(L.t("Эквалайзер")) { withListen(eqBody("eqS")) } }
            addView(u.text("Весь эквалайзер", 13.5, C.text, true).apply { maxLines = 1 }, u.lp(0, -2, 1f)); addView(u.text("›", 17, C.mut)) }, u.lp(0, -1, 1f))
        act.addView(premToggle(u.text("Ровно", 13.5, C.text).apply { isClickable = true; setOnClickListener { NoCrash.act("кнопка «Ровно»") { eqFlatNow() } } }, false).apply { setCompoundDrawablesRelative(null, null, null, null); setPadding(u.dp(14), 0, u.dp(14), 0) }, u.lp(-2, -1))
        col.addView(act, u.lp(-1, -2))
        return col }
    fun MainActivity.eqPanel(master: View, fill: Boolean): LinearLayout {
        val box = u.col(0, 6)
        // свой звук у заднего канала — только если он отдельный провод (4 канала, матрица, наушники); при DSP магнитолы — стороны Л/П
        val rear = P.hp() || P.matrix4 || P.outCh == 4 || P.huDly
        if (!rear && dashCh >= 2) dashCh -= 2
        if (Prem.on && !isWide()) { box.addView(premEqTop(rear)); return eqBody2(box, master, fill) }
        // магнитола (лёжа), любая тема: кнопки компактнее — место под график. Раньше компактной была только «Premium»: в остальных темах
        // кнопки эквалайзера на 1280×720 вставали в 4 ряда, график сжимался в полоску, а кнопку «Пресет» под громкостью обрезало
        val compact = isWide()
        // телефон, обычные темы: каналы — одним рядом, действия — другим (раньше «Весь эквалайзер», каналы, «Ровно» и «Буст»
        // шли россыпью в три строки, и каналы разрывало между строками)
        if (!compact && !Prem.on) { val chs = u.flow(6); chs.addView(u.chip("Общий", dashCh < 0) { dashCh = -1; show() })
            for (i in 0..3) { if (!rear && i >= 2) continue; chs.addView(u.chip(if (!rear) arrayOf("Левая сторона", "Правая сторона")[i] else chShort[i], dashCh == i) { dashCh = i; show() }) }
            val act = u.flow(6); act.addView(u.btn("🎚 Весь эквалайзер", true) { openSheet(L.t("Эквалайзер")) { withListen(eqBody("eqS")) } }); act.addView(u.btn("⟲ Ровно") { eqFlatNow() })
            if (dashCh < 0 && !P.hp()) act.addView(u.chip("🚀 Буст к EQ", P.usePv) { boostToggle() })
            box.addView(chs); box.addView(act); return eqBody2(box, master, fill) }
        val top = u.flow(if (compact) 4 else 6)
        // весь эквалайзер (тембр, пресеты, настройки, наушники) — отдельной вкладки больше нет, он здесь
        top.addView(u.btn(if (compact) "Весь EQ" else if (Prem.on) "Весь эквалайзер" else "🎚 Весь эквалайзер", true) { openSheet(L.t("Эквалайзер")) { withListen(eqBody("eqS")) } }.apply { if (compact) {
            textSize = 13f * Ui.k; setPadding(u.dp(10), u.dp(6), u.dp(10), u.dp(6)); minWidth = kotlin.math.ceil(paint.measureText(text.toString()) * 1.03f).toInt() + paddingLeft + paddingRight + u.dp(3) } })
        top.addView(u.chip("Общий", dashCh < 0) { dashCh = -1; show() })
        for (i in 0..3) { if (!rear && i >= 2) continue; top.addView(u.chip(if (!rear) arrayOf("Левая сторона", "Правая сторона")[i] else chShort[i], dashCh == i) { dashCh = i; show() }) }
        top.addView(u.btn(if (Prem.on || compact) "Ровно" else "⟲ Ровно") { eqFlatNow() })
        // «Буст к EQ»: громче и чище — подъём частот под пресет (их набор) и твой эквалайзер; сайт для этого не нужен
        if (dashCh < 0 && !P.hp()) top.addView(u.chip(if (Prem.on || compact) "Буст к EQ" else "🚀 Буст к EQ", P.usePv) { boostToggle() })
        if (compact && Prem.on) { (top.getChildAt(0) as? TextView)?.apply { background = Prem.Bar(u.d); setTextColor(C.text) }
            if (dashCh < 0 && !P.hp()) (top.getChildAt(top.childCount - 1) as? TextView)?.let { b -> premToggle(b, P.usePv); b.setCompoundDrawablesRelative(null, null, null, null); b.textSize = 13f * Ui.k; b.setPadding(u.dp(9), 0, u.dp(9), 0) }
            // каналы (Общий · ПЛ · ПП · ЗЛ · ЗП) — дорожкой, как «Движок · Лин. фаза»: выбор одного из них, а не отдельные кнопки
            val chips = (1..(if (rear) 5 else 3)).mapNotNull { top.getChildAt(it) as? TextView }; chips.forEach { top.removeView(it) }
            val seg = premSeg().apply { setPadding(u.dp(2), u.dp(2), u.dp(2), u.dp(2)) }
            for (t in chips) seg.addView(premSegItem(t, t.isSelected).apply { setAutoSizeTextTypeWithDefaults(android.widget.TextView.AUTO_SIZE_TEXT_TYPE_NONE); textSize = 13f * Ui.k; setPadding(u.dp(10), 0, u.dp(10), 0); minHeight = u.dp(32) }, u.lp(-2, -2))
            top.addView(seg, 1)
            for (k in 0 until top.childCount) (top.getChildAt(k) as? TextView)?.let { it.minHeight = u.dp(36); it.minimumHeight = u.dp(36); it.gravity = Gravity.CENTER } }
        if (compact) for (k in 1 until top.childCount) (top.getChildAt(k) as? TextView)?.let { v -> v.setPadding(u.dp(9), v.paddingTop, u.dp(9), v.paddingBottom)
            if (v.minWidth > 0) v.minWidth = kotlin.math.ceil(v.paint.measureText(v.text.toString()) * 1.03f).toInt() + u.dp(21) }   // ширина по тексту — без прежнего запаса на поля 14 dp
        // магнитола, обычные темы: каналы (Общий · ПЛ · ПП · ЗЛ · ЗП) — одной дорожкой без зазоров, как в «Premium». Раньше пять отдельных
        // кнопок с промежутками не помещались в ряд с «Весь EQ», «Ровно» и «Буст к EQ» — «Буст» уходил третьей строкой, график сжимался
        if (compact && !Prem.on) { val chips = (1..(if (rear) 5 else 3)).mapNotNull { top.getChildAt(it) as? TextView }; chips.forEach { top.removeView(it) }
            val seg = u.row(0, false).apply { isBaselineAligned = false; background = u.bgr(C.card2, 99, C.line); setPadding(u.dp(2), u.dp(2), u.dp(2), u.dp(2)) }
            for (t in chips) { if (!t.isSelected) t.background = null; t.setPadding(u.dp(7), t.paddingTop, u.dp(7), t.paddingBottom)
                t.minWidth = kotlin.math.ceil(t.paint.measureText(if (t.isAllCaps) t.text.toString().uppercase() else t.text.toString()) * 1.03f).toInt() + u.dp(16)
                seg.addView(t, u.lp(-2, -2)) }
            top.addView(seg, 1) }
        box.addView(top)
        return eqBody2(box, master, fill, compact)
    }
    /** Низ панели эквалайзера: общий график или эквалайзер канала с его пресетами. */
    private fun MainActivity.eqBody2(box: LinearLayout, master: View, fill: Boolean, compact: Boolean = false): LinearLayout {
        if (dashCh < 0) { box.addView(master, if (fill) u.lp(-1, 0, 1f) else u.lp(-1, u.dp(120))); bassLegend()?.let { if (compact) { (it as? TextView)?.textSize = 10.5f * Ui.k; it.tag = "bassLegend" }; box.addView(it) }; return box }
        val cr = chCorner(dashCh)
        val eq = TouchEq(this, OCT10).apply { values = cr.eq.copyOf(); color = C.corner[dashCh]; bass = if (P.bass.on && P.bass.eqMode == "max") Array(10) { P.bassVis(OCT10[it], cr.eq[it], true) } else null
            onChange = { k, v, fin -> cr.eq[k] = v; bass = if (P.bass.on && P.bass.eqMode == "max") Array(10) { P.bassVis(OCT10[it], cr.eq[it], true) } else null; eqApply(fin) } }
        box.addView(eq, if (fill) u.lp(-1, 0, 1f) else u.lp(-1, u.dp(190)))
        if (P.bass.on && P.bass.eqMode == "max") bassLegend()?.let { box.addView(it) }
        val sel = ChPresets.selected(cr); val pr = u.row(6)
        for (q in ChPresets.all.filter { HpLabels.shown("chpr", it.id) }) pr.addView(u.chip(q.title, if (q.id == "flat") sel.isEmpty() && ChPresets.match(cr) == "flat" else q.id in sel) { ChPresets.toggle(cr, q.id); P.pairFlt(dashCh); Engine.changed(); show() })
        box.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(pr) })
        return box
    }

    fun MainActivity.dashPage(): View {
        val wide = isWide(); val d = shownDelays(); val mx = maxOf(1.0, d.max()); val rear = P.hp() || P.rearDelays() || P.matrix4 || P.outCh == 4
        val fitOpt = ArrayList<View>()   // широкий экран: что можно спрятать, если «Сцена» не влезает по высоте (по порядку)
        val upd = ArrayList<(DoubleArray, Double) -> Unit>()      // плитки/приборы задержек — обновляются, пока тащат слушателя
        // сайт досчитал задержки для нового места слушателя (своей формулой, все 4 канала) — цифры на плитках его (когда палец отпущен:
        // пока тащат — формула приложения, иначе цифры прыгали бы между двумя формулами)
        if (!P.hp()) delayHooks.add { val dd = shownDelays(); val m = maxOf(1.0, dd.max()); for (f in upd) f(dd, m) }
        val car = CarView(this).apply {
            carW = if (P.carW in 1.2..2.6) P.carW else 1.8; zMax = maxOf(2.8, P.spk[2][2] + 0.6, P.spk[3][2] + 0.6, (P.allSpk.maxOfOrNull { it.z } ?: 0.0) + 0.4)
            for (i in 0..3) { spk[i][0] = P.spk[i][0]; spk[i][1] = P.spk[i][2]; mute[i] = chCorner(i).mute || (!rear && i >= 2) }
            hx = P.head[0]; hz = P.head[2]; canDrag = !P.hp()
            onSpeaker = { val k = if (P.hp() || P.matrix4 || P.outCh == 4 || P.huDly) it else it % 2; dashCh = if (dashCh == k) -1 else k; show() }; sel = dashCh
            onHead = { x, z, fin -> P.head[0] = x; P.head[2] = z; P.delaySrc = "head"; P.headDelays(); Engine.changed(fin)
                if (fin) show() else { val dd = shownDelays(); val m = maxOf(1.0, dd.max()); for (f in upd) f(dd, m) } }
            // динамик тащат: расстановка меняется → задержки пересчитываются от слушателя («Цифры с сайта» вернут всё как на сайте)
            onSpkMove = { i, x, z, fin -> P.moveSpk(i, x, z); P.delaySrc = "head"; P.headDelays(); Engine.changed(fin)
                if (fin) show() else { val dd = shownDelays(); val m = maxOf(1.0, dd.max()); for (f in upd) f(dd, m) } }
            // все динамики с сайта: каждый тянется сам; задержки — формулой сайта (типы, размеры, АЧХ, направление) от места слушателя
            if (!P.hp() && P.allSpk.any { it.id >= 0 }) { all = P.allSpk.toList()
                onOneMove = { id, x, z, fin -> P.moveOne(id, x, z); for (i in 0..3) { spk[i][0] = P.spk[i][0]; spk[i][1] = P.spk[i][2] }; P.delaySrc = "head"; P.headDelays(); Engine.changed(fin)
                    if (fin) show() else { val dd = shownDelays(); val m = maxOf(1.0, dd.max()); for (f in upd) f(dd, m) } } } }
        // наушники: вместо салона — голова и 4 виртуальных динамика (тянутся пальцем, тап — канал)
        if (P.hp()) car.hpInner = HpView(this).apply { p = P; sel = dashCh; onSel = { i -> car.onSpeaker?.invoke(i) }; onMove = { fin -> Engine.changed(fin); if (fin) show() } }
        val curveM = CurveView(this).apply { if (Prem.on) { range = 18.0; if (wide) minDp = 110f }; for (i in 0 until 31) values[i] = P.sum(i); bass = if (P.bass.on) Array(31) { P.bassVis(ISO31[it], P.sum(it)) } else null; setOnClickListener { openSheet(L.t("Эквалайзер")) { withListen(eqBody("eqS")) } } }
        val curve = eqPanel(curveM, wide)
        val eqTitle = if (dashCh >= 0) L.t("Эквалайзер") + " · " + L.t(chFull[dashCh]) else L.t("Эквалайзер") + (if (P.siteEqName.isNotEmpty()) " · «" + P.siteEqName + "»" else "")
        val meters = MeterView(this); val bars = BarsView(this)
        val compName = if (!P.comp.on) L.t("Выключен") else listOfNotNull(CompPresets.music.firstOrNull { it.id == P.comp.style }?.let { L.t(it.name) }, CompPresets.places.firstOrNull { it.id == P.comp.place }?.let { L.t(it.name) }).joinToString(" · ").ifEmpty { L.t("Своя настройка") }
        val limName = if (!P.lim.on) L.t("выключен") else (LimPresets.list.firstOrNull { it.id == P.lim.preset }?.let { "«" + L.t(it.name) + "»" } ?: L.t("свой")) + (if (P.lim.tp) " · True Peak" else "")
        val redT = u.text("", 12, C.mut); val seat = { -> val drv = P.delaySrc == "head" && (0..2).all { kotlin.math.abs(P.head[it] - P.siteHead[it]) < 0.02 }; val cen = P.delaySrc == "head" && kotlin.math.abs(P.head[0]) < 0.02; Pair(drv, cen && !drv) }
        fun seatRow(): View { val (drv, cen) = seat(); val r = u.flow(6)
            r.addView(segBtn("Водитель", drv) { for (k in 0..2) P.head[k] = P.siteHead[k]; P.delaySrc = "head"; P.headDelays(); Engine.changed(); show() })
            r.addView(segBtn("Центр", cen) { P.head[0] = 0.0; P.delaySrc = "head"; P.headDelays(); Engine.changed(); show() })
            r.addView(segBtn("Своё место", P.delaySrc == "head" && !drv && !cen) { Tip.show(this, L.t("Потяни пальцем кружок слушателя или любой динамик на схеме — задержки пересчитаются сами. «Цифры с сайта» вернут и слушателя, и динамики как на сайте."), true) })
            r.addView(segBtn("Цифры с сайта", P.delaySrc == "site" && !P.spkMoved) { siteDelaysNow(); show() })
            return r }
        // наушники: вместо «Водитель / Центр» — вернуть динамики на место и повернуть сцену (кольцо на схеме, два пальца или кнопки)
        fun hpSeatRow(): View { val r = u.flow(6); val home = !P.hpMoved() && kotlin.math.abs(P.hpRot) < 0.5
            fun turn(dg: Double) { var v = P.hpRot + dg; v = ((v + 540) % 360) - 180; if (kotlin.math.abs(v) < 0.5) v = 0.0; P.hpRot = v; Engine.changed(); show() }
            r.addView(segBtn("↺ На место", home) { P.hpReset(); P.hpRot = 0.0; Engine.changed(); show() })
            r.addView(segBtn("⟲ 15°", false) { turn(15.0) }); r.addView(segBtn("⟳ 15°", false) { turn(-15.0) })
            r.addView(segBtn(if (kotlin.math.abs(P.hpRot) < 0.5) "Прямо" else (if (P.hpRot > 0) "⟲ " else "⟳ ") + "${kotlin.math.abs(P.hpRot).roundToInt()}°", kotlin.math.abs(P.hpRot) < 0.5) { P.hpRot = 0.0; Engine.changed(); show() })
            return r }
        // фаза 180° поканально — кнопками, как в родном приложении магнитолы (в режиме «DSP магнитолы» переворачивает сам чип)
        fun phaseRow(): View { val r = u.flow(6); r.addView(u.text(L.t("Фаза 180°:"), 12.5, C.mut, true).apply { gravity = Gravity.CENTER_VERTICAL; minHeight = u.touch })
            for (i in 0..3) { if (!rear && i >= 2) continue; val cr = chCorner(i)
                r.addView(segBtn(L.t(if (!rear) arrayOf("Лев.", "Прав.")[i] else chShort[i]), cr.inv) { cr.inv = !cr.inv; Engine.changed()
                    Tip.show(this, L.t(chFull[i]) + ": " + L.t(if (cr.inv) "фаза перевёрнута (180°)" else "фаза прямая (0°)")); show() }) }
            return r }
        // на низком экране магнитолы ряд «Фаза» не помещается без ущерба кривой EQ — там фаза в листе канала (кнопка Ø) и в разделе чипа
        fun phaseRowOrNot(): View = if (isWide() && resources.configuration.screenHeightDp < 720) View(this).apply { visibility = View.GONE } else phaseRow()   // GONE: пустой View с wrap_content занял бы всё место (машина с головой пропадала)
        fun listenSeg(): View { val r = u.flow(6); for (c in listenChips()) r.addView(c); return r }
        fun volSlider() = u.slider("Громкость DSP", -24.0, 24.0, 0.5, P.outGainDb, { if (kotlin.math.abs(it) < 0.05) L.t("как есть") else String.format("%+.1f " + L.t("дБ"), it) }) { v, f -> P.outGainDb = v; eqApply(f) }
        val root: LinearLayout
        val dials = ArrayList<DialView>(); val vus = ArrayList<VuBar>()
        fun dial(i: Int) = DialView(this).apply { color = if (!rear && i >= 2) C.mut else C.corner[i]; label = L.t(chMid[i]); value = if (P.hp()) String.format("%+.1f", chCorner(i).db).replace('.', ',') else ms2(d[i]); unit = L.t(if (P.hp()) "дБ" else "мс")
            frac = if (P.hp()) ((chCorner(i).db + 24) / 30).toFloat() else (d[i] / mx).toFloat(); setOnClickListener { chTab = "main"; chanSheet(i) } }.also { dv -> dials.add(dv); if (!P.hp()) upd.add { dd, m -> dv.value = ms2(dd[i]); dv.frac = (dd[i] / m).toFloat(); dv.invalidate() } }
        // ОБЩЕЕ ДЛЯ ВСЕХ ТЕМ — одни и те же функции на виду в любой теме (как в «Стекле»)
        fun salonTitle(): TextView = u.text(if (P.hp()) "Наушники · 4 виртуальных канала" else (if (P.huDelay) L.t("Задержки → DSP магнитолы") + " · " else "") + "Салон · " + L.t(if (P.delaySrc == "site") "задержки с сайта" else if (P.delaySrc == "manual") "задержки выставлены вручную" else if (seat().first) "слушатель на месте водителя" else if (seat().second) "слушатель по центру" else "своё место слушателя"), 12.5, C.mut, true)
        fun eqSrcBtns(row: Boolean = false): View = (if (row) u.row(6) else u.flow(6)).apply { val ch = P.eqChip && chipOk(); if (chipOk()) addView(eqChipBtn()); addView(segBtn(if (Dev.loop || (P.hp() && Caps.engine(P))) "Движок" else "Android", !P.eqLin && !ch) { P.eqLin = false; P.eqChip = false; P.eqPick = "eng"; Engine.changed(); show() })
            // наушники: «Движок · лин. фаза» всегда на месте; движку негде работать (нет петли, перехвата, своего плеера) — серая, с объяснением
            val linCan = P.direct || Caps.engine(P) || Caps.canEngine(P)
            if (linCan || P.hp()) addView(segBtn("Движок · лин. фаза", P.eqLin && !ch) { if (!linCan) { Tip.show(this@dashPage, L.t("Линейную фазу делает движок приложения: в наушниках он работает со встроенным плеером, а для других приложений нужен Shizuku, встроенный ADB или root."), true); return@segBtn }
                if (!P.linOk()) { Tip.show(this@dashPage, L.t("Линейную фазу делает движок приложения — в «Прямом управлении DSP» ему нужен Shizuku, встроенный ADB или root."), true); return@segBtn }; P.eqLin = true; P.eqChip = false; P.eqPick = "lin"; Engine.changed(); if (P.direct) Engine.route(); show() }.apply { if (!P.linOk() || !linCan) alpha = 0.45f }); addView(segBtn("Динамический", P.eqDyn) { P.eqDyn = !P.eqDyn; Engine.changed()
                // динамический EQ — добавка поверх того, кто делает кривую (чип, Android или движок): нажатие включает и выключает только его
                Tip.show(this@dashPage, L.t(if (P.eqDyn) "Динамический EQ включён — поверх кривой (настройки — в «Эквалайзере»)" else "Динамический EQ выключен — кривая осталась")); show() }) }
        fun eqSrcHint(): TextView = u.text(L.t(if (P.hp()) "Кто делает EQ. При смене на миг может щёлкнуть или чуть измениться громкость." else "Кто делает EQ. При смене на миг может щёлкнуть или чуть измениться громкость. Линейная фаза: EQ делает движок, а EQ магнитолы стоит ровно."), 11.5, C.mut)
        /** Магнитола, обычные темы: кто делает EQ — короче и плотнее («Магнитола», «Лин. фаза», поля 9 dp) — в один ряд с «Динамическим». */
        fun compactRow(g: ViewGroup) {
            for (k in 0 until g.childCount) (g.getChildAt(k) as? TextView)?.let { t -> if (t.text.toString() == L.t("Движок · лин. фаза")) t.text = L.t("Лин. фаза"); if (t.text.toString() == L.t("DSP магнитолы")) t.text = L.t("Магнитола")
                t.setPadding(u.dp(9), t.paddingTop, u.dp(9), t.paddingBottom); if (t.minWidth > 0) t.minWidth = kotlin.math.ceil(t.paint.measureText(t.text.toString()) * 1.03f).toInt() + u.dp(21) } }
        fun eqSrcBlock(): View = u.col(0, 4).apply { addView(eqSrcBtns()); addView(eqSrcHint()) }
        fun presetBtn(): View = u.btn(L.t("Пресет:") + " " + (masterName()) + "\u00A0\u00A0›") { go("presets") }
        fun limLine(): View = u.text(L.t("Лимитер:") + " " + limName, 12, C.mut).apply { setPadding(0, u.dp(5), 0, u.dp(5)); setOnClickListener { openSheet(L.t("Лимитер")) { limTab() } } }
        fun seatBlock(): View = u.col(0, 4).apply { addView(if (P.hp()) hpSeatRow() else seatRow()); addView(phaseRowOrNot()) }
        if (Skin.studio) {
            // ---------------- «Студия»: полосы каналов + общий эквалайзер + мастер ----------------
            // кнопки S / M / Ø / EQ — не меньше 34×32 dp и шрифт 12 (раньше 26 dp и 10,5 — на магнитоле в них было не попасть)
            fun tg(t: String, on: Boolean, f: () -> Unit) = TT(this).apply { text = t; textSize = 12f * Ui.k; typeface = android.graphics.Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; setPadding(u.dp(9), u.dp(5), u.dp(9), u.dp(5)); minWidth = u.dp(34); minHeight = u.dp(32)
                setTextColor(if (on) Skin.onColor(C.acc) else C.mut); background = u.bgr(if (on) C.acc else C.card2, 6, C.line, 0); setOnClickListener { f() } }
            fun kv(k: String, v: String, f: () -> Unit) = KvRow(this, u.dp(6)).apply { gravity = Gravity.CENTER_VERTICAL; background = u.bgr(C.bg, 7, C.line, 0); setPadding(u.dp(8), u.dp(5), u.dp(8), u.dp(5)); addView(u.text(k, 11, C.mut), u.lp(0, -2, 1f)); addView(u.text(v, 13.5, C.text, true).apply { maxLines = 1 }); setOnClickListener { f() } }
            // лёжа полосы стоят справа от салона по четыре в ряд — узкие (≈140 dp): подпись отдельной строкой, кнопки растянуты на всю ширину
            fun strip(i: Int, cpt: Boolean = false): View { val cr = chCorner(i); val off = !rear && i >= 2
                val st = u.col(0, 6).apply { background = u.bgr(C.card, 12); val pd = u.dp(if (cpt) 8 else 10); setPadding(pd, pd, pd, pd); alpha = if (off) 0.45f else 1f }
                val hd = u.row(4)
                if (cpt) { st.addView(u.text(chShort[i], 15, C.corner[i], true)) } else hd.addView(u.text(chShort[i], 15, C.corner[i], true), u.lp(0, -2, 1f))
                fun hdAdd(v: View) { if (cpt) hd.addView(v, u.lp(0, -2, 1f)) else hd.addView(v) }
                hdAdd(tg("S", P.solo == i) { P.solo = if (P.solo == i) -1 else i; Engine.changed(false); show() }); hdAdd(tg("M", cr.mute) { cr.mute = !cr.mute; Engine.changed(); show() }); hdAdd(tg("Ø", cr.inv) { cr.inv = !cr.inv; Engine.changed(); show() }); st.addView(hd)
                // лёжа полосы ниже (66 dp вместо 92) — салону под ними остаётся высота
                val mid = u.row(8, false); val vu = VuBar(this).apply { color = C.corner[i]; ch = i }; vus.add(vu); mid.addView(vu, LinearLayout.LayoutParams(u.dp(9), u.dp(if (wide) 66 else 74)))
                val lvKv = kv("Уровень", String.format("%+.1f", cr.db).replace('.', ',') + " " + L.t("дБ")) { chTab = "main"; chanSheet(i) }
                mid.addView(FaderView(this).apply { value = cr.db.coerceIn(-24.0, 6.0); onChange = { v, f -> cr.db = v; (lvKv.getChildAt(1) as TextView).text = String.format("%+.1f", v).replace('.', ',') + " " + L.t("дБ"); eqApply(f); if (f) show() } }, LinearLayout.LayoutParams(u.dp(30), u.dp(if (wide) 66 else 74)))
                val rows = u.col(0, 4)
                if (!P.hp()) rows.addView(kv("Задержка", ms2(d[i]) + " " + L.t("мс")) { chTab = "main"; chanSheet(i) })
                rows.addView(lvKv)
                if (wide && !cpt && !lowScreen()) rows.addView(kv("ФВЧ", if (cr.hp > 0) "${cr.hp.roundToInt()} " + L.t("Гц") else "—") { chTab = "flt"; chanSheet(i) })
                mid.addView(rows, u.lp(0, -2, 1f)); st.addView(mid)
                // крошечная кривая канала — стоя; лёжа её место отдано салону (эквалайзер канала — кнопкой «EQ»)
                if (!wide) st.addView(CurveView(this).apply { spectrum = false; values = DoubleArray(10) { cr.eq[it] }; setOnClickListener { dashCh = i; show() } }, u.lp(-1, u.dp(26)))
                val bt = u.row(4); fun btAdd(v: TextView) { if (cpt) { v.setPadding(u.dp(3), v.paddingTop, u.dp(3), v.paddingBottom); v.maxLines = 1; bt.addView(fit1(v), u.lp(0, -2, 1f)) } else bt.addView(v) }
                btAdd(tg("EQ", dashCh == i) { dashCh = if (dashCh == i) -1 else i; show() }); btAdd(tg("Комп", cr.cOn) { chTab = "comp"; chanSheet(i) }); btAdd(tg("Лим", cr.lOn) { chTab = "lim"; chanSheet(i) }); st.addView(bt)
                return st }
            val modes = modeRow()
            val top = u.row(8); top.addView(u.text("Процессор", 20, C.text, true), u.lp(0, -2, 1f))
            if (!wide) top.addView(segBtn(if (P.enabled) "DSP вкл" else "DSP выкл", P.enabled) { togglePower() })
            val master = u.col(0, 5); master.addView(capLabel("Мастер"))
            master.addView(kv("Пресет", masterName()) { go("presets") })
            master.addView(kv("Громкость", String.format("%+.1f", P.outGainDb).replace('.', ',')) { openSheet(L.t("Громкость")) { u.col(0, 10).apply { addView(volCard()) } } }); master.addView(volSlider())
            val compKv = kv("Компрессор", if (P.comp.on) "—" else L.t("выкл")) { openSheet(L.t("Компрессор")) { compTab() } }; master.addView(compKv)
            val limKv = kv("Лимитер", if (P.lim.on) "—" else L.t("выкл")) { openSheet(L.t("Лимитер")) { limTab() } }; master.addView(limKv)
            master.addView(kv("True Peak", L.t(if (P.lim.tp) "вкл" else "выкл")) { P.lim.tp = !P.lim.tp; Engine.changed(); show() })
            val eqc = u.col(0, 6).apply { background = u.bgr(C.card, 12); setPadding(u.dp(14), u.dp(12), u.dp(14), u.dp(12)) }
            val eh = u.col(0, 4); eh.addView(capLabel("Общий эквалайзер · " + P.nBands).apply { maxLines = 2; gravity = Gravity.CENTER_VERTICAL; minHeight = u.dp(24) }); if (wide) { eh.addView(eqSrcBtns()); eh.addView(eqSrcHint().also { fitOpt.add(it) }) } else eh.addView(eqSrcBlock()); eqc.addView(eh)   // кто делает EQ — те же кнопки, что в «Стекле» (Android/Движок, лин. фаза, динамический, чип)
            // сцена с головой — как в других темах: тащишь слушателя, тап по динамику выбирает канал, и эквалайзер ниже — его
            fun scene(hh: Int): View = u.col(0, 6).apply { background = u.bgr(C.card, 12); setPadding(u.dp(12), u.dp(10), u.dp(12), u.dp(10))
                addView(capLabel(if (dashCh >= 0) L.t("Сцена") + " · " + L.t(chShort[dashCh]) else if (wide) L.t("Сцена") else L.t("Сцена · нажми динамик — его эквалайзер")).apply { maxLines = 2 })
                addView(salonTitle()); addView(car, if (hh > 0) u.lp(-1, hh) else u.lp(-1, 0, 1f)); addView(if (P.hp()) hpSeatRow() else seatRow()); addView(phaseRowOrNot()) }
            if (wide) {
                root = u.col(0, 10); root.setPadding(u.dp(16), u.dp(12), u.dp(16), u.dp(12))
                // заголовок — в одну строку своей ширины, режимы — сколько осталось (переносятся строками), иначе «Процесс-ор»
                val tr = u.row(12, false); tr.addView(u.text("Процессор", 20, C.text, true).apply { maxLines = 1; setPadding(0, u.dp(6), 0, 0) }, u.lp(-2, -2)); tr.addView(modes, u.lp(0, -2, 1f)); root.addView(tr); alertStrip()?.let { root.addView(it) }
                // как во всех темах лёжа: салон слева во всю высоту (динамики и слушатель тянутся пальцем); справа — полосы каналов
                // в ряд, под ними эквалайзер и мастер. Раньше полосы шли по всей ширине сверху, а салону оставался низ — мелко
                val body = u.row(14, false)
                body.addView(scene(0), u.lp(0, -1, 0.38f))   // салон — той же ширины, что в остальных темах
                val right = u.col(0, 10)
                val cw = (resources.displayMetrics.widthPixels - railW() - u.dp(46)) * 0.62f
                if (cw / 4 >= u.dp(128)) { val strips = u.row(8, false); for (i in 0..3) strips.addView(strip(i, true), u.lp(0, -2, 1f)); right.addView(strips) }
                else for (rw in 0..1) { val r = u.row(8, false); for (i in rw * 2..rw * 2 + 1) r.addView(strip(i, true), u.lp(0, -2, 1f)); right.addView(r) }   // узко — 2×2, ничего не сжимается
                val bot = u.row(12, false); eqc.addView(curve, u.lp(-1, 0, 1f)); bot.addView(eqc, u.lp(0, -1, 1f))
                bot.addView(u.col(0, 0).apply { background = u.bgr(C.card, 12); setPadding(u.dp(12), u.dp(12), u.dp(12), u.dp(12)); addView(master) }, u.lp(u.dp(170), -1))
                right.addView(bot, u.lp(-1, -2, 1f)); body.addView(right, u.lp(0, -1, 0.62f)); root.addView(body, u.lp(-1, -2, 1f))
            } else {
                root = u.col(0, 10); root.setPadding(u.dp(14), u.dp(12), u.dp(14), u.dp(16)); root.addView(top)
                root.addView(modes); alertStrip()?.let { root.addView(it) }
                if ((resources.displayMetrics.widthPixels - u.dp(28)) / 2 >= u.dp(140)) for (rw in 0..1) { val r = u.row(8, false); for (i in rw * 2..rw * 2 + 1) r.addView(strip(i), u.lp(0, -2, 1f)); root.addView(r) }
                else for (i in 0..3) root.addView(strip(i))   // очень узко (360 dp при 125 %) — по одной полосе, ничего не срезано
                root.addView(scene(u.dp(250)))
                eqc.addView(curve, u.lp(-1, -2)); root.addView(eqc); root.addView(u.col(0, 0).apply { background = u.bgr(C.card, 12); setPadding(u.dp(12), u.dp(12), u.dp(12), u.dp(12)); addView(master) })
            }
            live = { for (i in 0..3) { vus[i].level = Procs.chLev[i]; vus[i].invalidate() }; car.levels = Procs.chLev; car.invalidate()
                (compKv.getChildAt(1) as TextView).text = if (P.comp.on && quiet()) L.t("тишина") else compNow(false, false); (limKv.getChildAt(1) as TextView).text = if (P.lim.on) String.format("−%.1f", Procs.limCut).replace('.', ',') else L.t("выкл") }
        } else if (Skin.cockpit) {
            // ---------------- «Приборы»: круглые приборы каналов вокруг салона, снизу — громкость, кривая, уровни ----------------
            var seatIn = false
            val st = u.row(12); st.setPadding(u.dp(4), 0, u.dp(4), 0)
            val pw = u.row(8).apply { addView(View(this@dashPage).apply { background = Skin.ChipIcon(if (P.enabled) C.grn else C.red, P.enabled, u.d) }, LinearLayout.LayoutParams(u.dp(20), u.dp(20))); addView(u.text(if (P.enabled) "DSP ON" else "DSP OFF", 13, if (P.enabled) C.grn else C.red, true).apply { letterSpacing = 0.16f }); setOnClickListener { togglePower() } }
            st.addView(pw); st.addView(View(this).apply { setBackgroundColor(C.line) }, LinearLayout.LayoutParams(u.dp(1), u.dp(16)))
            st.addView(capLabel(modeName()).apply { setOnClickListener { modeSheet() } }, u.lp(0, -2, 1f))
            if (wide) st.addView(capLabel("48 " + L.t("кГц") + (if (P.eqLin) " · " + L.t("линейная фаза") else "") + (if (P.lim.on && P.lim.tp) " · True Peak" else "")))
            val volT = u.text(String.format("%+.1f", P.outGainDb).replace('.', ','), 26, C.acc, true)
            val nums = u.col(0, 2); nums.addView(capLabel("Громкость")); nums.addView(u.row(4).apply { addView(volT); addView(capLabel("дБ")) }); nums.addView(fit1(capLabel("Сжатие")).apply { setPadding(0, u.dp(8), 0, 0) }); redT.textSize = 19f * Ui.k; redT.setTextColor(C.text); redT.typeface = android.graphics.Typeface.DEFAULT_BOLD; nums.addView(redT)
            nums.setOnClickListener { openSheet(L.t("Громкость")) { u.col(0, 10).apply { addView(volCard()) } } }
            val eqb = u.col(0, 4); eqb.addView(capLabel(eqTitle))
            val mt = u.col(0, 4); mt.addView(capLabel("Уровни"))
            val panel = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; background = Skin.Line(C.card, u.dp(14).toFloat(), u.d, false); setPadding(u.dp(16), u.dp(12), u.dp(16), u.dp(12)) }
            // «Карбон»: канал — полоска со шкалой из сегментов и цифрой
            fun chRow(i: Int): View { val off = !rear && i >= 2; val colr = if (off) C.mut else C.corner[i]
                val r = u.row(10).apply { background = Skin.Line(C.card, u.dp(14).toFloat(), u.d, false); setPadding(u.dp(10), u.dp(4), u.dp(12), u.dp(4)); minimumHeight = u.touch; alpha = if (off) 0.5f else 1f; setOnClickListener { chTab = "main"; chanSheet(i) } }
                r.addView(View(this).apply { background = u.bgr(colr, 4, colr, 0) }, LinearLayout.LayoutParams(u.dp(6), u.dp(26)))
                val seg = SegBar(this).apply { color = colr; frac = if (P.hp()) ((chCorner(i).db + 24) / 30).toFloat() else (d[i] / mx).toFloat() }
                val mc = u.col(0, 3); mc.addView(capLabel(chMid[i]).apply { setTextColor(colr) }); mc.addView(seg, u.lp(-1, u.dp(9))); r.addView(mc, u.lp(0, -2, 1f))
                val num = u.text(if (P.hp()) String.format("%+.1f", chCorner(i).db).replace('.', ',') else ms2(d[i]), 19, C.text, true); r.addView(num); r.addView(capLabel(if (P.hp()) "дБ" else "мс"))
                if (!P.hp()) upd.add { dd, m -> num.text = ms2(dd[i]); seg.frac = (dd[i] / m).toFloat(); seg.invalidate() }
                return r }
            if (Skin.carbon) {
                val volDial = DialView(this).apply { color = C.acc; label = L.t("Громкость"); value = String.format("%+.1f", P.outGainDb).replace('.', ','); unit = L.t("дБ"); frac = ((P.outGainDb + 12) / 24).toFloat().coerceIn(0.02f, 1f)
                    setOnClickListener { openSheet(L.t("Громкость")) { u.col(0, 10).apply { addView(volCard()) } } } }
                (redT.parent as? ViewGroup)?.removeView(redT)
                redT.textSize = 17f * Ui.k; redT.setTextColor(C.text); redT.typeface = android.graphics.Typeface.DEFAULT_BOLD
                val cmp = u.col(0, 1).apply { background = Skin.Line(C.card2, u.dp(12).toFloat(), u.d, false); setPadding(u.dp(10), u.dp(5), u.dp(10), u.dp(5)); minimumHeight = u.touch; addView(fit1(capLabel("Сжатие")), u.lp(-1, -2)); addView(fit1(redT), u.lp(-1, -2)); setOnClickListener { openSheet(L.t("Компрессор")) { compTab() } } }
                val limT = u.text(if (P.lim.on) "—" else L.t("выкл"), 17, C.text, true).apply { tag = "limT" }
                val lmc = u.col(0, 1).apply { background = Skin.Line(C.card2, u.dp(12).toFloat(), u.d, false); setPadding(u.dp(10), u.dp(5), u.dp(10), u.dp(5)); minimumHeight = u.touch; addView(fit1(capLabel("Лимитер")), u.lp(-1, -2)); addView(fit1(limT), u.lp(-1, -2)); setOnClickListener { openSheet(L.t("Лимитер")) { limTab() } } }
                val two = if (wide) u.row(8, false).apply { addView(cmp, u.lp(0, -2, 1f)); addView(lmc, u.lp(0, -2, 1f)) } else u.col(0, 8).apply { addView(cmp); addView(lmc) }
                eqb.setOnClickListener(null)
                if (wide) {
                    // лёжа — по раскладке «DSP»: салон слева во всю высоту (динамики и слушатель тянутся пальцем), справа — каналы,
                    // эквалайзер и громкость. Раньше салон был узкой полосой между приборами, а снизу ещё карточка — страница
                    // ужималась под экран, и мелкими становились и текст, и кнопки, и динамики
                    root = u.col(0, 6); root.setPadding(u.dp(16), u.dp(6), u.dp(16), u.dp(10)); root.addView(st); root.addView(modeRow()); alertStrip()?.let { root.addView(it) }
                    val body = u.row(12, false)
                    val left = u.col(0, 6).apply { background = Skin.Line(C.card, u.dp(18).toFloat(), u.d, false); setPadding(u.dp(12), u.dp(10), u.dp(12), u.dp(10)) }
                    left.addView(salonTitle()); left.addView(car, u.lp(-1, 0, 1f)); left.addView(if (P.hp()) hpSeatRow() else seatRow()); left.addView(phaseRowOrNot()); seatIn = true
                    body.addView(left, u.lp(0, -1, 0.38f))
                    val right = u.col(0, 8)
                    for (rw in 0..1) { val r = u.row(8, false); for (i in rw * 2..rw * 2 + 1) r.addView(chRow(i), u.lp(0, -2, 1f)); right.addView(r) }
                    val ep = u.col(0, 4).apply { background = Skin.Line(C.card, u.dp(16).toFloat(), u.d, false); setPadding(u.dp(12), u.dp(8), u.dp(12), u.dp(8)) }
                    val eh = KvRow(this, u.dp(6)).apply { gravity = Gravity.CENTER_VERTICAL }; eh.addView(capLabel(eqTitle).apply { ellipsize = android.text.TextUtils.TruncateAt.END }, u.lp(0, -2, 1f)); eh.addView(eqSrcBtns().also { g -> compactRow(g as ViewGroup) }); ep.addView(eh)
                    ep.addView(eqSrcHint().also { fitOpt.add(it) }); ep.addView(curve, u.lp(-1, 0, 1f)); right.addView(ep, u.lp(-1, -2, 1.25f))
                    val br = u.row(10, false)
                    val vb = u.col(0, 6).apply { background = Skin.Line(C.card, u.dp(16).toFloat(), u.d, false); setPadding(u.dp(12), u.dp(8), u.dp(12), u.dp(8)) }
                    val vr = u.row(10, false); vr.addView(volDial, LinearLayout.LayoutParams(u.dp(if (lowScreen()) 92 else 112), u.dp(if (lowScreen()) 92 else 112))); vr.addView(u.col(0, 6).apply { addView(two); addView(presetBtn()) }, u.lp(0, -2, 1f)); vb.addView(vr)
                    if (!P.hp()) { headroomHint(vb, false); fitOpt.add(vb.getChildAt(vb.childCount - 1)) }
                    vb.addView(limLine().also { fitOpt.add(it) }); br.addView(vb, u.lp(0, -1, 1.4f))
                    val mb = u.col(0, 4).apply { background = Skin.Line(C.card, u.dp(16).toFloat(), u.d, false); setPadding(u.dp(12), u.dp(8), u.dp(12), u.dp(8)) }
                    mb.addView(capLabel("Уровни")); mb.addView(meters, u.lp(-1, 0, 1f)); br.addView(mb, u.lp(0, -1, 0.8f))
                    right.addView(br, u.lp(-1, -2, 1f))
                    body.addView(right, u.lp(0, -1, 0.62f)); root.addView(body, u.lp(-1, -2, 1f))
                } else {
                    root = u.col(0, 8); root.setPadding(u.dp(16), u.dp(12), u.dp(16), u.dp(16)); root.addView(st); root.addView(modeRow()); alertStrip()?.let { root.addView(it) }; root.addView(salonTitle()); root.addView(car, u.lp(-1, u.dp(270))); root.addView(seatBlock()); seatIn = true
                    for (i in 0..3) root.addView(chRow(i))
                    val vr = u.row(10, false); vr.addView(volDial, u.lp(u.dp(150), u.dp(150))); vr.addView(two, u.lp(0, -2, 1f)); root.addView(vr)
                    val ep = u.col(0, 4).apply { background = Skin.Line(C.card, u.dp(16).toFloat(), u.d, false); setPadding(u.dp(12), u.dp(10), u.dp(12), u.dp(10)) }; ep.addView(capLabel(eqTitle)); ep.addView(curve, u.lp(-1, -2))   /* высота — по содержимому: кнопки каналов + кривая (раньше 100 dp — кривую задавило кнопками) */; ep.addView(capLabel("Уровни")); ep.addView(meters, u.lp(-1, u.dp(70))); root.addView(ep)
                }
            } else if (wide) {
                // лёжа — по раскладке «DSP»: салон слева во всю высоту, справа — приборы каналов в ряд, эквалайзер, громкость и уровни.
                // Раньше салон стоял между приборами, а снизу была ещё карточка — страница ужималась под экран (мелкий текст и кнопки)
                root = u.col(0, 6); root.setPadding(u.dp(18), u.dp(8), u.dp(18), u.dp(10)); root.addView(st); root.addView(modeRow()); alertStrip()?.let { root.addView(it) }
                val body = u.row(12, false)
                val left = u.col(0, 6).apply { background = Skin.Line(C.card, u.dp(14).toFloat(), u.d, false); setPadding(u.dp(12), u.dp(10), u.dp(12), u.dp(10)) }
                left.addView(salonTitle()); left.addView(car, u.lp(-1, 0, 1f)); left.addView(if (P.hp()) hpSeatRow() else seatRow()); left.addView(phaseRowOrNot()); seatIn = true
                body.addView(left, u.lp(0, -1, 0.38f))
                val right = u.col(0, 10)
                val dr = u.row(0, false); for (i in 0..3) dr.addView(dial(i), u.lp(0, u.dp(if (lowScreen()) 92 else 116), 1f)); right.addView(dr)
                val eh = KvRow(this, u.dp(6)).apply { gravity = Gravity.CENTER_VERTICAL }; eh.addView(capLabel(eqTitle).apply { ellipsize = android.text.TextUtils.TruncateAt.END }, u.lp(0, -2, 1f)); eh.addView(eqSrcBtns().also { g -> compactRow(g as ViewGroup) })
                eqb.removeAllViews(); eqb.addView(eh); eqb.addView(eqSrcHint().also { fitOpt.add(it) }); eqb.addView(curve, u.lp(-1, 0, 1f))
                right.addView(u.col(0, 0).apply { background = Skin.Line(C.card, u.dp(14).toFloat(), u.d, false); setPadding(u.dp(14), u.dp(10), u.dp(14), u.dp(10)); addView(eqb, u.lp(-1, 0, 1f)) }, u.lp(-1, -2, 1.25f))
                val br = u.row(10, false)
                val vb = u.col(0, 6).apply { background = Skin.Line(C.card, u.dp(14).toFloat(), u.d, false); setPadding(u.dp(14), u.dp(10), u.dp(14), u.dp(10)) }
                vb.addView(nums); vb.addView(presetBtn()); if (!P.hp()) { headroomHint(vb, false); fitOpt.add(vb.getChildAt(vb.childCount - 1)) }; vb.addView(limLine().also { fitOpt.add(it) })
                br.addView(vb, u.lp(0, -1, 1f))
                val cb = u.col(0, 4).apply { background = Skin.Line(C.card, u.dp(14).toFloat(), u.d, false); setPadding(u.dp(14), u.dp(10), u.dp(14), u.dp(10)); setOnClickListener { openSheet(L.t("Компрессор")) { compTab() } } }
                cb.addView(capLabel("Компрессор")); cb.addView(u.text(compName, 14, C.text, true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
                mt.addView(meters, u.lp(-1, 0, 1f)); cb.addView(mt, u.lp(-1, 0, 1f)); br.addView(cb, u.lp(0, -1, 1f))
                right.addView(br, u.lp(-1, -2, 1f))
                body.addView(right, u.lp(0, -1, 0.62f)); root.addView(body, u.lp(-1, -2, 1f))
            } else {
                root = u.col(0, 10); root.setPadding(u.dp(16), u.dp(12), u.dp(16), u.dp(16)); root.addView(st); root.addView(modeRow()); alertStrip()?.let { root.addView(it) }; root.addView(salonTitle()); root.addView(car, u.lp(-1, u.dp(290))); root.addView(seatBlock()); seatIn = true
                for (rw in 0..1) { val r = u.row(0, false); for (i in rw * 2..rw * 2 + 1) r.addView(FrameLayout(this).apply { addView(dial(i), FrameLayout.LayoutParams(u.dp(148), u.dp(148), Gravity.CENTER)) }, u.lp(0, -2, 1f)); root.addView(r) }
                panel.orientation = LinearLayout.VERTICAL; eqb.addView(curve, u.lp(-1, -2)); panel.addView(eqb)
                val r2 = u.row(16, false); r2.addView(nums, u.lp(0, -2, 1f)); mt.addView(meters, u.lp(-1, u.dp(80))); r2.addView(mt, u.lp(u.dp(130), -2)); panel.addView(r2); root.addView(panel)
            }
            // то же, что в «Стекле»: место слушателя, цифры каналов, кто делает EQ, громкость DSP, пресет, лимитер, компрессор
            // (лёжа всё это уже разложено по карточкам справа — как в «DSP»)
            if (!wide) root.addView(u.col(0, 8).apply { background = Skin.Line(C.card, u.dp(16).toFloat(), u.d, false); setPadding(u.dp(14), u.dp(12), u.dp(14), u.dp(12))
                if (!seatIn) { addView(salonTitle()); addView(seatBlock()) }
                addView(u.text(eqTitle, 12.5, C.mut, true)); addView(eqSrcBlock()); if (!P.hp()) headroomHint(this, false); addView(presetBtn()); addView(limLine())
                if (!Skin.carbon) addView(u.col(0, 2).apply { addView(u.text("Компрессор", 12.5, C.mut, true)); addView(u.text(compName, 15, C.text, true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }); setOnClickListener { openSheet(L.t("Компрессор")) { compTab() } } }) })
            live = { redT.text = if (P.comp.on && quiet()) L.t("тишина") else compNow(false); meters.levels = Procs.chLev; meters.invalidate(); car.levels = Procs.chLev; car.invalidate()
                if (Skin.carbon) (root.findViewWithTag<TextView>("limT"))?.text = if (P.lim.on) String.format("−%.1f ", Procs.limCut).replace('.', ',') + L.t("дБ") else L.t("выкл") }
        } else {
            // ---------------- «Стекло»: салон слева, плитки задержек, эквалайзер, громкость и компрессор ----------------
            // единица — мелко в подписи канала («ПЛ · мс»), число — отдельно и крупно: на узкой плитке магнитолы 7" ничего не переносится
            val numSp = if (wide && !lowScreen()) 23 else 20
            fun tile(i: Int) = u.col(0, 0).apply { background = if (Dsp.on) Dsp.Tile(C.corner[i], u.d) else u.plate(C.card2, 18, C.line); setPadding(u.dp(if (lowScreen()) 9 else 13), u.dp(9), u.dp(if (lowScreen()) 9 else 13), u.dp(9)); alpha = if (!rear && i >= 2) 0.45f else 1f
                val unit = L.t(if (P.hp()) "дБ" else "мс"); val lab = L.t(chShort[i])
                addView(u.text(android.text.SpannableString("$lab · $unit").apply { setSpan(android.text.style.ForegroundColorSpan(C.mut), lab.length, length, 0) }, 12, C.corner[i], true).apply { fit1(this) }, u.lp(-1, -2))
                val num = u.text(if (P.hp()) String.format("%+.1f", chCorner(i).db).replace('.', ',') else ms2(d[i]), if (Dsp.on) numSp + 3 else numSp, C.text, !Dsp.on).apply { maxLines = 1; if (Dsp.on) typeface = android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL) }
                if (!P.hp()) upd.add { dd, _ -> num.text = ms2(dd[i]) }
                addView(num)
                setOnClickListener { chTab = "main"; chanSheet(i) } }
            // ---- «Premium» (по эскизу): плитки — одной карточкой с разделителями, точка цвета канала, моноширинные цифры, точечная матрица;
            // заголовки карточек — заглавными с подписью, под ними черта; переключатели — дорожкой с золотым выбранным ----
            fun premTiles(chs: IntRange): View = u.row(0, false).apply { background = u.plate(C.card, 12, C.line)
                for (i in chs) addView(u.col(0, 4).apply { background = Prem.Cell(i == chs.last, u.d); setPadding(u.dp(if (lowScreen()) 10 else 14), u.dp(10), u.dp(10), u.dp(10)); alpha = if (!rear && i >= 2) 0.45f else 1f
                    val unit = L.t(if (P.hp()) "дБ" else "мс"); val lab = L.t(chShort[i])
                    addView(u.text("$lab · $unit", 11.5, 0xFFB4B9C1.toInt()).apply { setCompoundDrawables(Prem.Dot(C.corner[i], u.d).apply { setBounds(0, 0, u.dp(8), u.dp(8)) }, null, null, null); compoundDrawablePadding = u.dp(7); fit1(this) }, u.lp(-1, -2))
                    val num = u.text(if (P.hp()) String.format("%+.1f", chCorner(i).db).replace('.', ',') else ms2(d[i]), numSp + 3, C.text).apply { maxLines = 1; typeface = Prem.mono; fit1(this) }
                    if (!P.hp()) upd.add { dd, _ -> num.text = ms2(dd[i]) }
                    addView(num, u.lp(-1, -2))
                    setOnClickListener { chTab = "main"; chanSheet(i) } }, u.lp(0, -2, 1f)) }
            // заголовок карточки — одной надписью в две строки (заглавными; под ним мелко серым — подпись): строка с переключателем
            // (KvRow) сама решает, встать рядом или уйти под заголовок, если места мало
            fun premHead(title: CharSequence, sub: String?): TextView { val t = L.t(title.toString()).uppercase(); val sp = android.text.SpannableStringBuilder(t)
                if (sub != null) { val a = sp.length + 1; sp.append("\n").append(sub); sp.setSpan(android.text.style.RelativeSizeSpan(0.8f), a, sp.length, 0); sp.setSpan(android.text.style.ForegroundColorSpan(C.mut), a, sp.length, 0); sp.setSpan(android.text.style.TypefaceSpan(android.graphics.Typeface.DEFAULT), a, sp.length, 0) }
                return u.text(sp, 13, C.text, true).apply { letterSpacing = 0.04f; maxLines = 3; setLineSpacing(u.dp(1).toFloat(), 1f) } }
            fun premDiv(): View = View(this).apply { setBackgroundColor(Prem.EDGE) }
            fun LinearLayout.addDiv() = addView(premDiv(), u.lp(-1, maxOf(1, u.dp(1))).apply { setMargins(-u.dp(14), u.dp(4), -u.dp(14), u.dp(4)) })
            /** Дорожка-переключатель из кнопок: выбранная — золотом (bright — ярким, как «Движок»), остальные — просто текст. */
            fun premTrack(v: ViewGroup, bright: Boolean): ViewGroup { v.background = Dsp.Seg(u.d); v.setPadding(u.dp(3), u.dp(3), u.dp(3), u.dp(3))
                for (k in 0 until v.childCount) (v.getChildAt(k) as? TextView)?.let { t -> if (t.background == null) return@let
                    // невыбранные — со своей кромкой кнопки (как «ПЛ», «Ровно»): без неё на телефоне они читались как надписи, а не кнопки
                    if (t.isSelected) t.background = Prem.Pick(bright, u.d); t.setTextColor(if (t.isSelected) (if (bright) Prem.ON_GOLD else Prem.GOLD_TXT) else 0xFFB9BEC6.toInt()) }
                return v }
            /** fill — во всю ширину (телефон); иначе — по тексту (магнитола: рядом с заголовком или под ним, высота графика не тратится). */
            fun premSrcRow(fill: Boolean = true): View { val src = eqSrcBtns(true) as ViewGroup; val kids = (0 until src.childCount).map { src.getChildAt(it) as TextView }; src.removeAllViews()
                val row = u.row(8, false).apply { isBaselineAligned = false }; val seg = premSeg()
                // телефон: дорожка «Магнитола · Движок · Лин. фаза» — во всю ширину, а добавки поверх кривой («Динамический», «Буст к EQ») —
                // своей строкой ниже, поровну. Раньше «Динамический» стоял в том же ряду: с кнопкой чипа на дорожку оставалось ~60 dp на кнопку —
                // «DSP магнитолы» ужималась до мелкого шрифта и съезжала вниз
                if (fill) { val col = u.col(0, 8)
                    for (t in kids.dropLast(1)) { if (t.text.toString() == L.t("Движок · лин. фаза")) t.text = L.t("Лин. фаза"); if (t.text.toString() == L.t("DSP магнитолы")) t.text = L.t("Магнитола")
                        seg.addView(premSegItem(t, t.isSelected), u.lp(0, -2, 1f)) }
                    col.addView(seg, u.lp(-1, -2))
                    val tg = u.row(8, false).apply { isBaselineAligned = false }
                    fun TextView.left() = apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL; setPadding(u.dp(16), 0, u.dp(10), 0); fit1(this) }   // точка у текста, а не у края
                    kids.lastOrNull()?.let { dyn -> tg.addView(premToggle(dyn, P.eqDyn).left(), u.lp(0, -2, 1f)) }
                    if (dashCh < 0 && !P.hp()) tg.addView(premToggle(u.text("Буст к EQ", 13.5, C.text).apply { isClickable = true; setOnClickListener { NoCrash.act("кнопка «Буст к EQ»") { boostToggle() } } }, P.usePv).left(), u.lp(0, -2, 1f))
                    else tg.addView(View(this@dashPage), u.lp(0, 1, 1f))
                    col.addView(tg, u.lp(-1, -2)); return col }
                for (t in kids.dropLast(1)) { if (t.text.toString() == L.t("Движок · лин. фаза")) t.text = L.t("Лин. фаза"); if (t.text.toString() == L.t("DSP магнитолы")) t.text = L.t("Магнитола")
                    seg.addView(premSegItem(t, t.isSelected).apply { if (!fill) { setAutoSizeTextTypeWithDefaults(android.widget.TextView.AUTO_SIZE_TEXT_TYPE_NONE); textSize = 13f * Ui.k; setPadding(u.dp(12), 0, u.dp(12), 0); minHeight = u.dp(36) } }, if (fill) u.lp(0, -2, 1f) else u.lp(-2, -2)) }
                row.addView(seg, if (fill) u.lp(0, -2, 1f) else u.lp(-2, -2)); kids.lastOrNull()?.let { dyn -> row.addView(premToggle(dyn, P.eqDyn).apply { if (!fill) { textSize = 13f * Ui.k; minHeight = u.dp(36) } }, u.lp(-2, -1)) }
                return row }
            fun premSeat(): View { val (drv, cen) = seat(); val box = u.col(0, 6)
                val seg = u.row(0, true).apply { background = Dsp.Seg(u.d); setPadding(u.dp(3), u.dp(3), u.dp(3), u.dp(3)) }
                fun one(t: String, on: Boolean, f: () -> Unit) = seg.addView(u.text(t, 13.5, if (on) Prem.GOLD_TXT else 0xFFB9BEC6.toInt()).apply { gravity = Gravity.CENTER; minHeight = u.touch; maxLines = 1; setPadding(u.dp(6), 0, u.dp(6), 0)
                    background = if (on) Prem.Pick(false, u.d) else null; isClickable = true; setOnClickListener { NoCrash.act("кнопка «$t»") { f() } }; fit1(this) }, u.lp(0, -2, 1f))
                one("Водитель", drv) { for (k in 0..2) P.head[k] = P.siteHead[k]; P.delaySrc = "head"; P.headDelays(); Engine.changed(); show() }
                one("Центр", cen) { P.head[0] = 0.0; P.delaySrc = "head"; P.headDelays(); Engine.changed(); show() }
                one("Своё место", P.delaySrc == "head" && !drv && !cen) { Tip.show(this, L.t("Потяни пальцем кружок слушателя или любой динамик на схеме — задержки пересчитаются сами. «Цифры с сайта» вернут и слушателя, и динамики как на сайте."), true) }
                box.addView(seg, u.lp(-1, -2))
                box.addView(FrameLayout(this).apply { addView(segBtn("Цифры с сайта", P.delaySrc == "site" && !P.spkMoved) { siteDelaysNow(); show() }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL)) }, u.lp(-1, -2))
                return box }
            /** Подпись под графиком (как на эскизе): движок считает в 32-битной плавающей точке, 31 полоса 20 Гц…20 кГц. */
            fun premSpec(): View = u.text("32-BIT FLOAT · 20 HZ – 20 KHZ", 10.5, C.mut).apply { gravity = Gravity.END; letterSpacing = 0.04f; maxLines = 1 }
            val top = u.row(8); if (Dsp.on) top.addView(dspTitle("Сцена"), u.lp(0, -2, 1f)) else top.addView(u.text("Сцена", if (wide) 23 else 27, if (Fx.on && Fx.k == "halloween") C.acc else C.text, true).apply { if (Fx.on) { typeface = Fx.title(); letterSpacing = Fx.titleSpacing() } }, u.lp(0, -2, 1f))
            val dspInk = if (!P.enabled) C.red else if (Fx.on) Fx.onAcc() else if (Skin.garage) C.onAcc else 0xFF04221B.toInt()
            if (Dsp.on) top.addView(dspBadge()) else
            top.addView(u.text(if (P.enabled) (if (wide) "DSP включён" else "DSP") else "DSP выкл", 12.5, dspInk, true).apply {
                val ic = Skin.ChipIcon(dspInk, P.enabled, u.d).apply { setBounds(0, 0, u.dp(17), u.dp(17)) }; setCompoundDrawables(ic, null, null, null); compoundDrawablePadding = u.dp(7); setPadding(u.dp(13), u.dp(8), u.dp(15), u.dp(8))
                background = if (Fx.on) Skin.Glass(u.dp(99).toFloat(), u.d, P.enabled, false) else if (Skin.garage) u.plate(if (P.enabled) C.acc else C.card2, 10, C.acc) else if (P.enabled) android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF34E3A1.toInt(), 0xFF1FB6FF.toInt())).apply { cornerRadius = u.dp(99).toFloat() } else u.plate(C.card, 99, C.red)
                setOnClickListener { togglePower() } })
            val carCard = glassCard(); if (Prem.on) { carCard.addView(premHead(salonTitle().text, "X / Y")); carCard.addDiv() } else carCard.addView(salonTitle())
            // заголовок и переключатель фазы: помещаются — в одну строку; узкая карточка (магнитола 7") — переключатель уходит под заголовок
            val eqCard = glassCard(); val eh = KvRow(this, u.dp(6)).apply { gravity = Gravity.CENTER_VERTICAL }; eh.addView(if (Prem.on) premHead(eqTitle, if (wide) null else Dsp.subtitle("Сцена")).also { h -> eh.labMin = h.text.split('\n').maxOf { kotlin.math.ceil(h.paint.measureText(it)).toInt() } + u.dp(4) } else u.text(eqTitle, 12.5, C.mut, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, u.lp(0, -2, 1f))
            // кнопки — с переносом: в ряд без переноса четвёртая («Динамический») уходила за край и сжималась в столбик букв —
            // ряд вырастал на полэкрана, и над и под кнопками было пусто
            // Premium на телефоне: кто делает EQ — дорожкой во всю ширину под заголовком (кнопки поровну, в одну строку), «Динамический» —
            // отдельной кнопкой справа: он не «вместо», а поверх. Раньше три кнопки переносились в две строки и были одного вида
            if (Prem.on && !wide) { eqCard.addView(eh); eqCard.addView(premSrcRow(), u.lp(-1, -2)); eqCard.addDiv() }
            else { eh.addView(if (Prem.on) premSrcRow(false) else eqSrcBtns().also { g -> compactRow(g as ViewGroup) }); eqCard.addView(eh) }
            eqCard.addView(eqSrcHint().also { fitOpt.add(it) })
            val volCardV = glassCard(); volCardV.addView(volSlider().also { vs -> if (Prem.on) ((vs.getChildAt(0) as? ViewGroup)?.let { tr -> (tr.getChildAt(0) as? TextView)?.apply { setTextColor(C.text); isAllCaps = true; letterSpacing = 0.05f; typeface = DSP_MED; textSize = 13f * Ui.k }
                (tr.getChildAt(1) as? TextView)?.apply { textSize = 14f * Ui.k } }) })
            if (!P.hp()) { headroomHint(volCardV, false); fitOpt.add(volCardV.getChildAt(volCardV.childCount - 1)) }
            if (Prem.on) volCardV.addView(u.row(8).apply { background = Prem.Bar(u.d); setPadding(u.dp(14), u.dp(9), u.dp(12), u.dp(9)); minimumHeight = u.touch; isClickable = true; setOnClickListener { go("presets") }
                    // подпись — своей ширины, имя набора — всё остальное (до 2 строк, дальше «…»): раньше длинный набор пресетов забирал
                    // всю ширину, «Пресет» сжимался в столбик букв, и строка вырастала на полэкрана
                    addView(u.text("Пресет", 13.5, C.mut).apply { maxLines = 1 }, u.lp(-2, -2))
                    addView(u.text(masterName() + "\u00A0\u00A0›", 13.5, C.text, true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.END or Gravity.CENTER_VERTICAL }, u.lp(0, -2, 1f)) })
            else volCardV.addView(u.btn(L.t("Пресет:") + " " + (masterName()) + "\u00A0\u00A0›") { go("presets") })
            volCardV.addView(u.text(L.t("Лимитер:") + " " + limName, 12, C.mut).apply { setPadding(0, u.dp(5), 0, u.dp(5)); setOnClickListener { openSheet(L.t("Лимитер")) { limTab() } } }.also { fitOpt.add(it) })
            val compCard = glassCard()
            if (Prem.on) { compCard.addView(premHead("Компрессор", if (wide) null else "DYNAMICS"))
                val cr = u.row(10); cr.addView(u.col(0, 2).apply { addView(u.text(compName, if (wide) 17 else 20, C.text, true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }); addView(redT) }, u.lp(0, -2, 1f))
                cr.addView(u.switchOnly(P.comp.on) { P.comp.on = it; Engine.changed(); show() }); compCard.addView(cr) }
            else { compCard.addView(u.text("Компрессор", 12.5, C.mut, true)); compCard.addView(u.text(compName, 16, C.text, true).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END }); compCard.addView(redT) }
            compCard.setOnClickListener { openSheet(L.t("Компрессор")) { compTab() } }
            if (wide) {
                root = u.col(0, 8); root.setPadding(u.dp(16), u.dp(10), u.dp(16), u.dp(12)); root.addView(top); root.addView(modeRow()); alertStrip()?.let { root.addView(it) }
                val body = u.row(12, false)
                // «Аврора» лёжа — как «DSP»: салон во всю карточку (раньше его сжимали приборы по бокам — динамики было не ухватить), приборы — рядом справа
                carCard.addView(car, u.lp(-1, 0, 1f))
                carCard.addView(if (P.hp()) hpSeatRow() else if (Prem.on) premSeat() else seatRow()); carCard.addView(phaseRowOrNot()); body.addView(carCard, u.lp(0, -1, 0.38f))
                val right = u.col(0, 10); val tr = u.row(8, false)
                if (Skin.aurora) { for (i in 0..3) tr.addView(dial(i), u.lp(0, u.dp(if (lowScreen()) 92 else 112), 1f)); right.addView(tr) }
                else if (Prem.on) right.addView(premTiles(0..3), u.lp(-1, -2))
                else { for (i in 0..3) tr.addView(tile(i), u.lp(0, -2, 1f)); right.addView(tr) }
                chipOverNote()?.let { right.addView(it) }   // задержка больше, чем примет чип магнитолы, — сказать (обычно не видно)
                eqCard.addView(curve, u.lp(-1, 0, 1f)); right.addView(eqCard, u.lp(-1, -2, if (Prem.on) 1.6f else 1.25f))
                // «Premium»: подпись к оранжевому «Басу» — прячется последней, если «Сцена» не влезает по высоте (график важнее)
                if (Prem.on) curve.findViewWithTag<View>("bassLegend")?.let { fitOpt.add(it) }
                val br = u.row(10, false); br.addView(volCardV, u.lp(0, -1, 1f)); compCard.addView(bars, u.lp(-1, 0, 1f)); br.addView(compCard, u.lp(0, -1, 1f)); right.addView(br, u.lp(-1, -2, 1f))
                body.addView(right, u.lp(0, -1, 0.62f)); root.addView(body, u.lp(-1, -2, 1f))
            } else {
                root = u.col(0, 10); root.setPadding(u.dp(16), u.dp(14), u.dp(16), u.dp(16)); root.addView(top); root.addView(modeRow()); alertStrip()?.let { root.addView(it) }
                carCard.addView(car, u.lp(-1, u.dp(270))); carCard.addView(if (P.hp()) hpSeatRow() else if (Prem.on) premSeat() else seatRow()); carCard.addView(phaseRowOrNot()); root.addView(carCard)
                if (Skin.aurora) { val dc = glassCard(); for (rw in 0..1) { val r = u.row(0, false); for (i in rw * 2..rw * 2 + 1) r.addView(FrameLayout(this).apply { addView(dial(i), FrameLayout.LayoutParams(u.dp(128), u.dp(128), Gravity.CENTER)) }, u.lp(0, -2, 1f)); dc.addView(r) }; root.addView(dc) }
                else if (Prem.on) { root.addView(premTiles(0..1)); root.addView(premTiles(2..3)) }
                else for (rw in 0..1) { val r = u.row(10, false); for (i in rw * 2..rw * 2 + 1) r.addView(tile(i), u.lp(0, -2, 1f)); root.addView(r) }
                chipOverNote()?.let { root.addView(it) }
                root.addView(volCardV); eqCard.addView(curve, u.lp(-1, -2)); if (Prem.on) eqCard.addView(premSpec()); root.addView(eqCard); compCard.addView(bars, u.lp(-1, u.dp(54))); root.addView(compCard)
            }
            live = { redT.text = if (!P.comp.on) L.t(if (Prem.on) "Нажмите для настройки и выбора пресета" else "нажми, чтобы включить и выбрать пресет") else if (quiet()) L.t("нет звука — нечего сжимать") else L.t("сейчас сжимает") + " " + compNow(false); bars.push((maxOf(Procs.compRed, 0.0) / 12.0).toFloat()); car.levels = Procs.chLev; car.invalidate() }
        }
        // Широкий экран: всё по весам во весь экран, пока помещается; если текст не влезает по высоте (низкий экран, крупный шрифт) —
        // карточки берут свою высоту, а страница листается. Ничего не сжимается и не срезается.
        // режим «DSP магнитолы»: под шапкой — что уже делает чип, что приложение
        // шапка (заголовок, «DSP», режимы) — сворачивается: «Сцена» во весь экран магнитолы, шапка выезжает, если у верха потянуть вниз
        val (shade, pill, head) = dashHead(root, if (Skin.studio && wide) 1 else 2)
        // карточка «DSP магнитолы» (что делает чип, обучение, «не найден») — в той же шторке: прячется вместе с кнопками сверху.
        // Пока шторка закрыта, а в карточке предупреждение — «ручка» шторки красная: видно, что там есть что посмотреть
        if (P.huDelay && !P.hp() && root.orientation == LinearLayout.VERTICAL) { head.addView(huCard(), (0 until head.childCount).firstOrNull { head.getChildAt(it) is ShadeLogo } ?: head.childCount, LinearLayout.LayoutParams(-1, -2))
            if (!dspFound()) pill.background = u.bgr((C.red and 0x00FFFFFF) or 0xCC000000.toInt(), 99, 0, 0) }
        // «Сцена по размеру экрана» (Настройки → Вид; только в горизонтальном положении): сначала прячутся подсказки, потом страница целиком чуть
        // уменьшается — влезает по высоте без прокрутки. Выключено — как было: страница листается
        val fit = wide && sceneFit() && resources.configuration.let { it.screenWidthDp > it.screenHeightDp }   // только горизонтально; вертикально — всегда как было
        val sc = PullScroll(this, u.d).apply { isFillViewport = true; setPadding(0, shade.peek, 0, 0)   // страница — под «ручкой» шторки
            if (fit) addView(FitFrame(this@dashPage, { height - paddingTop - paddingBottom }).apply { addView(root, ViewGroup.LayoutParams(-1, -2)) }, ViewGroup.LayoutParams(-1, -2))
            else addView(root, ViewGroup.LayoutParams(-1, -2))
            scrollBarSize = u.dp(3)
            runCatching { verticalScrollbarThumbDrawable = android.graphics.drawable.GradientDrawable().apply { setColor(0x33FFFFFF); cornerRadius = u.dp(2).toFloat() } } }
        if (fit) { sc.fitViews = fitOpt; sc.fitTarget = root }
        sc.shade = shade
        curScroll = sc
        // шторка — поверх страницы (отдельный слой): открывается и закрывается, не трогая раскладку страницы
        return FrameLayout(this).apply { addView(sc, FrameLayout.LayoutParams(-1, -1)); addView(shade, FrameLayout.LayoutParams(-1, -1)) }
    }
    /** Вынести первые n элементов страницы (заголовок, режимы) в шторку поверх страницы; под ней — «ручка» (тап — открыть/закрыть, тянуть — за пальцем).
     *  Возвращает шторку, полоску «ручки» (её цвет — сигнал) и колонку с кнопками (туда же кладётся карточка «DSP магнитолы»). */
    fun MainActivity.dashHead(root: LinearLayout, n: Int): Triple<Shade, View, LinearLayout> {
        val head = u.col(0, 8); head.setPadding(root.paddingLeft, u.dp(12), root.paddingRight, u.dp(14))
        val moved = ArrayList<View>()
        repeat(n) { if (root.childCount > 1) { val v = root.getChildAt(0); root.removeViewAt(0); head.addView(v, LinearLayout.LayoutParams(-1, -2)); moved.add(v) } }
        root.setPadding(root.paddingLeft, minOf(root.paddingTop, u.dp(4)), root.paddingRight, root.paddingBottom)
        // поверхность шторки — как у окон по центру: непрозрачная (страница под ней не просвечивает), низ скруглён, тонкая кромка
        val rr = u.dp(22).toFloat()
        // поверхность — рисунок своей темы (как у страницы), притушенный; логотип — в цветах темы, без своего фона:
        // горизонтально — справа от кнопок режимов (кнопки занимают левую половину и переносятся в 2–3 строки, как на эскизе),
        // вертикально — полосой внизу шторки
        val stack = FrameLayout(this)
        val wideNow = resources.configuration.let { it.screenWidthDp > it.screenHeightDp }
        val modes = moved.getOrNull(1)
        if (wideNow && modes != null) {
            val at = head.indexOfChild(modes); head.removeView(modes)
            val mrow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            mrow.addView(modes, LinearLayout.LayoutParams(0, -2, 0.54f)); mrow.addView(View(this), LinearLayout.LayoutParams(0, 1, 0.46f))
            head.addView(mrow, at, LinearLayout.LayoutParams(-1, -2))
            val logo = ShadeLogo(this, u.d, false); stack.addView(logo, FrameLayout.LayoutParams(-1, -1))
            logo.area = { dashLogoArea(stack, moved.first(), modes, mrow) }; logo.btn = { dashBtnRect(stack, moved.first()) }
            head.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> logo.invalidate() }
        } else head.addView(ShadeLogo(this, u.d, true).apply { hMax = if (wideNow) 110f else 150f; setPadding(0, u.dp(4), 0, 0) }, LinearLayout.LayoutParams(-1, -2))
        stack.addView(head, FrameLayout.LayoutParams(-1, -2))
        val card = ScrollView(this).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER
            background = ShadeFace(resources, u.d, rr); clipToOutline = true; addView(stack, FrameLayout.LayoutParams(-1, -2)) }
        val peek = u.dp(18)
        val pill = View(this).apply { background = u.bgr((C.mut and 0x00FFFFFF) or 0x99000000.toInt(), 99, 0, 0) }
        val grab = FrameLayout(this).apply { isClickable = true; contentDescription = L.t("Показать или спрятать кнопки сверху")
            addView(pill, FrameLayout.LayoutParams(u.dp(40), u.dp(4), Gravity.CENTER)) }
        val panel = FrameLayout(this).apply { clipChildren = false
            addView(card, FrameLayout.LayoutParams(-1, -2).apply { bottomMargin = peek }); addView(grab, FrameLayout.LayoutParams(-1, peek, Gravity.BOTTOM)) }
        val shade = Shade(this, u.d, peek, panel, card)
        grab.setOnClickListener { shade.settle(!shade.open) }
        shade.setOpenNow(dashHeadOpen); shade.onState = { dashHeadOpen = it }
        dashShade = shade
        return Triple(shade, pill, head)
    }
    /** Положение вида v в слое шторки. */
    private fun relIn(stack: View, v: View): android.graphics.RectF { var x = 0f; var y = 0f; var c: View = v
        while (c !== stack) { x += c.left; y += c.top; c = (c.parent as? View) ?: break }
        return android.graphics.RectF(x, y, x + v.width, y + v.height) }
    /** Кнопка «DSP» справа в строке заголовка (её рисунок не задевает). */
    private fun dashBtnRect(stack: View, titleRow: View): android.graphics.RectF? = (titleRow as? ViewGroup)?.let { g ->
        (g.childCount - 1 downTo 0).map { g.getChildAt(it) }.firstOrNull { it.visibility == View.VISIBLE && it.background != null && it.isClickable } }?.let { relIn(stack, it) }
    /** Свободное место справа от кнопок режимов: от правого края того, что занято на самом деле (кнопки — целиком, текст — по строкам),
     *  до правого края шторки; по высоте — от заголовка до низа кнопок режимов. */
    private fun MainActivity.dashLogoArea(stack: View, titleRow: View, modes: View, mrow: View): android.graphics.RectF? {
        if (stack.width <= 0) return null
        fun right(v: View): Float { if (v.visibility != View.VISIBLE) return 0f
            if (v is ViewGroup) { var m = 0f; for (i in 0 until v.childCount) m = maxOf(m, right(v.getChildAt(i))); return m }
            val r = relIn(stack, v)
            if (v is TextView && v.background == null) { val l = v.layout ?: return r.right; var mx = 0f; for (i in 0 until l.lineCount) mx = maxOf(mx, l.getLineRight(i)); return r.left + v.totalPaddingLeft + mx }
            return r.right }
        val t = relIn(stack, titleRow).top; val b = relIn(stack, mrow).bottom
        return android.graphics.RectF(right(modes) + u.dp(24), t, stack.width - u.dp(16).toFloat(), b)
    }

