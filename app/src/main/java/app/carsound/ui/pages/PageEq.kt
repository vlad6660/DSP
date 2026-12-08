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

// Эквалайзер: кривая, полосы, пресеты стилей с сайта, свои пресеты, запас под подъём EQ.
// Функции экрана — расширения MainActivity (состояние экрана — в MainActivity.kt).

    fun MainActivity.setEqTotal(fq: DoubleArray, i: Int, v: Double, quick: Boolean = false) = P.setEqTotal(fq, i, v, quick)
    fun MainActivity.eqApply(final: Boolean) {
        // живое применение: не чаще ~8 раз в секунду, финал — сразу
        if (final) { Engine.changed(); return }
        if (eqPending) return; eqPending = true
        h.postDelayed({ eqPending = false; Engine.changed(save = false) }, 120)
    }

    fun MainActivity.eqTab(): LinearLayout {
        val col = u.col(0, 12)
        col.addView(toneCard())
        val card = paint(u.card(), "eq")
        val head = u.row(6); head.addView(u.h("Эквалайзер — ${P.nBands} ${if (P.nBands % 10 == 1 && P.nBands != 11) "полоса" else if (P.nBands % 10 in 2..4 && P.nBands !in 12..14) "полосы" else "полос"}").apply { setPadding(0, 0, 0, 0) }, u.lp(0, -2, 1f))

        card.addView(head)
        // в темах по макету график — сразу под заголовком, а переключатели и Precise Volume — отдельной карточкой «Настройки эквалайзера» (подвкладка «Ещё»)
        val opt = if (Skin.modern) u.card().also { it.addView(u.h("Настройки эквалайзера")) } else card
        // Precise Volume: какая кривая сейчас и откуда; свою можно вставить текстом — сайт для этого не нужен
        if (false) run {
            if (P.pvEmpty()) P.pvBuiltin()
            val sh = P.pvShift(); val lo = P.sitePv.min() + sh; val hi = P.sitePv.max() + sh
            opt.addView(u.text(L.t("Precise Volume:") + " " + L.t(when (P.pvSrc) { "site" -> "кривая с сайта"; "file" -> "своя кривая"; else -> "встроенная кривая" }) + (if (P.pvName.isNotEmpty()) " «" + P.pvName + "»" else "") + " · " + String.format("%+.1f…%+.1f", lo, hi) + " " + L.t("дБ") + (if (P.usePv) "" else " · " + L.t("выключена")), 13, if (P.usePv) C.text else C.mut))
            val pr = u.row(6)
            pr.addView(u.btn("📋 Вставить свою (GraphicEQ)") {
                val ed = EditText(this).apply { hint = "GraphicEQ: 20 -8.0; 25 -7.0; 32 -5.5; …"; setTextColor(C.text); setHintTextColor(C.mut); minLines = 3; textSize = 13f
                    runCatching { (getSystemService(android.content.ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString() ?: "").takeIf { it.contains(Regex("\\d+\\s+-?\\d")) }?.let { setText(it) } } }
                AppAlert(this).setTitle(L.t("Кривая Precise Volume")).setMessage(L.t("Вставь текст из Precise Volume (Auto EQ → экспорт) или из файла GraphicEQ. Если текст уже скопирован — он подставлен.")).setView(ed)
                    .setPositiveButton("OK") { _, _ -> val n = P.pvFromText(ed.text.toString()); if (n > 0) { P.usePv = true; Engine.changed(); Tip.show(this, L.t("Загружено точек:") + " $n"); show() } else Tip.show(this, L.t("Не похоже на GraphicEQ: нужны пары «частота усиление»"), true) }
                    .setNegativeButton(L.t("Отмена"), null).show() })
            pr.addView(u.btn("↩ С сайта / встроенная") { P.pvSrc = ""; P.sitePv.fill(0.0); P.pvBuiltin(); site?.evaluateJavascript("window.__csbLast='';", null); Engine.changed(); show() })
            opt.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(pr) })
        }
        // EQ магнитолы: обычно он уже выставлен в самой магнитоле (с сайта) — повторять его здесь = двойной EQ («бочка»)
        if (!P.hp()) { opt.addView(u.text("EQ магнитолы", 13.5, C.mut))
            opt.addView(segs(listOf(Triple("Стоит в магнитоле", !P.useDsp) { P.useDsp = false; Engine.changed(); show() }, Triple("Делает приложение", P.useDsp) { P.useDsp = true; Engine.changed(); show() }))) }
        if (P.hp()) opt.addView(u.mut("🎧 Наушники: здесь свой эквалайзер — поверх коррекции AutoEQ."))
        if (!P.hp()) opt.addView(u.mut((if (P.useDsp) "Приложение делает и EQ магнитолы с сайта (как его считает сайт — колокола с их Q и бас-буст), и Precise Volume поверх. В самой магнитоле EQ должен быть ровным, иначе он сложится дважды. "
            else "EQ магнитолы стоит в самой магнитоле — приложение его НЕ повторяет (иначе дважды — «бочка»). Здесь только Precise Volume и твоя правка — они ложатся поверх магнитолы, как на сайте. ") +
            "Жёлтая линия — что получится в машине: магнитола + приложение. Тяни полосу — звук меняется сразу, тап — точное число. " +
            (if (P.siteEqName.isNotEmpty()) "Стиль на сайте: «${P.siteEqName}»." else "Сайт ещё не прислал настройки — открой вкладку «Сайт».")))
        if (chipOk() && !P.hp()) opt.addView(u.switch("Эквалайзер — чипом магнитолы", P.eqChip, "Твоя кривая уходит в эквалайзер чипа AK7604 (16 или 40 полос, шаг 1 дБ, ±12 дБ). Чип считает её уже после громкости — как родная обработка: подъёмам не нужен запас, лимитер их не трогает. Эквалайзеры каналов и всё остальное — по-прежнему в приложении.") { P.eqChip = it; if (it) P.eqLin = false; P.eqPick = if (it) "chip" else if (P.eqLin) "lin" else "eng"; Engine.changed(); show() })
        if (!P.direct) Caps.why(P, "lin")?.let { if (P.eqLin) opt.addView(u.note("⚠ " + ShizukuBridge.say(it) + " " + ShizukuBridge.say(Caps.where(P)), 2)) }
        // режим общего EQ: фаза (обычная · линейная) и, отдельно, динамический EQ поверх кривой — их можно включить вместе.
        // Раньше это были три взаимоисключающие кнопки: включил «Динамический» — линейная фаза выключалась (движок же умеет оба сразу)
        run {
            // «Прямое управление DSP»: кривую делает DSP магнитолы, линейной фазы нет, а динамический EQ работает добавкой движка
            // «Прямое управление DSP» с Shizuku/root: линейную фазу делает движок (петля), как и вне его
            if (P.linOk()) { opt.addView(u.text("Фаза EQ", 13.5, C.mut))
                opt.addView(segs(listOf(Triple("Обычная", !P.eqLin) { P.eqLin = false; if (!P.eqChip) P.eqPick = "eng"; Engine.changed(); if (P.direct) Engine.route(); show() },
                    Triple("Линейная фаза", P.eqLin) { P.eqLin = true; P.eqChip = false; P.eqPick = "lin"; Engine.changed(); if (P.direct) Engine.route(); show() }))) }
            if (P.linOk()) opt.addView(u.mut(if (P.eqLin) (if (P.hp()) "Обычный EQ чуть сдвигает частоты по времени там, где меняет их громкость. Здесь та же кривая, но все частоты идут вместе — атака барабанов и струн чётче. Цена: звук задерживается на 0,09 с — для музыки незаметно, а видео чуть отстаёт: для видео выключи." else "Обычный EQ (как в любой магнитоле) чуть сдвигает частоты по времени там, где меняет их громкость. Здесь та же кривая, но все частоты идут вместе — атака барабанов и струн чётче. Цена: звук задерживается на 0,09 с — для музыки незаметно, а видео чуть отстаёт: для видео выключи.")
                else if (P.hp()) "Обычная — без задержки. «Линейная фаза» — та же кривая без фазовых сдвигов (задержка 0,09 с)." else "Обычная — как в любой магнитоле, без задержки. «Линейная фаза» — та же кривая без фазовых сдвигов (задержка 0,09 с)."))
            opt.addView(u.switch("Динамический EQ", P.eqDyn, if (P.eqDyn) "Кривая эквалайзера остаётся как есть (и с линейной фазой тоже), а поверх неё работают полосы, которые меняются сами по ходу музыки — гул, шипящие, удар 808 у потолка убираются только в тот момент, когда они есть; в тихих местах можно добавить бас и воздух. Пресеты и живой график — в карточке «Динамический эквалайзер»."
                else "Поверх кривой — полосы, которые сами меняются по ходу музыки. Работает и с обычной, и с линейной фазой.") { P.eqDyn = it; Engine.changed(); show() })
        }
        // число полос: 10…32
        val nb = u.row(6); nb.addView(u.text("Полос", 13.5, C.mut), u.lp(0, -2, 1f))
        nb.addView(u.btn("−") { P.setBands(P.nBands - 1); Engine.changed(); show() })
        nb.addView(u.text("${P.nBands}", 16, C.text, true).apply { setPadding(u.dp(6), 0, u.dp(6), 0) })
        nb.addView(u.btn("+") { P.setBands(P.nBands + 1); Engine.changed(); show() })
        opt.addView(nb)
        opt.addView(segs(listOf(10, 15, 16, 20, 31, 32).map { k -> Triple("$k", P.nBands == k) { P.setBands(k); Engine.changed(); show() } }))
        val n = P.nBands; val fq = P.fN()
        val eq = EqView(this, fq)
        val hpm = P.hp()
        fun load() { for (i in 0 until n) { eq.values[i] = P.siteAt(fq[i]) + P.userN[i]; eq.dsp[i] = Params.interpLog(ISO31, if (hpm) P.hpEq else P.siteDsp, fq[i]); eq.car[i] = eq.values[i] + if (P.useDsp && !hpm) 0.0 else eq.dsp[i]; eq.pv[i] = if (P.usePv) Params.interpLog(ISO31, P.sitePv, fq[i]) + P.pvShift() else 0.0 }; eq.invalidate() }
        load(); eq.bass = if (P.bass.on) Array(n) { P.bassVis(fq[it], eq.car[it]) } else null
        // оранжевый пунктир («Бас» поверх кривой) — сразу за ползунком (раньше обновлялся только при новом входе в эквалайзер)
        eq.onChange = { i, v, fin -> setEqTotal(fq, i, v, !fin); load(); eq.bass = if (P.bass.on) Array(n) { P.bassVis(fq[it], eq.car[it]) } else null; eq.invalidate(); eqApply(fin) }
        eq.onTap = { i ->
            val ed = u.number(P.siteAt(fq[i]) + P.userN[i]) {}
            AppAlert(this).setTitle(L.t("Полоса ${i + 1} · ${fq[i].roundToInt()} Гц, дБ")).setView(ed)
                .setPositiveButton("OK") { _, _ -> ed.text.toString().replace(',', '.').toDoubleOrNull()?.let { v -> setEqTotal(fq, i, v.coerceIn(-12.0, 12.0)); Engine.changed(); load() } }
                .setNegativeButton(L.t("Отмена"), null).show()
        }
        // полоса ~46 dp — под палец; вверх-вниз двигает ползунок, вбок — листает
        val bw = maxOf(u.dp(n * 46), resources.displayMetrics.widthPixels - u.dp(if (isWide()) 208 else 108)); val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = true }
        val holder = FrameLayout(this); holder.addView(eq, FrameLayout.LayoutParams(bw, u.dp(280))); hs.addView(holder, FrameLayout.LayoutParams(bw, u.dp(280)))
        // шкала дБ с двух сторон — стоит на месте, пока полосы листаются
        val er = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        er.addView(EqAxis(this), LinearLayout.LayoutParams(u.dp(24), u.dp(280)))
        er.addView(hs, LinearLayout.LayoutParams(0, u.dp(286), 1f))
        er.addView(EqAxis(this, right = true), LinearLayout.LayoutParams(u.dp(24), u.dp(280)))
        card.addView(er, u.lp(-1, u.dp(286)))
        card.addView(u.mut("").apply { text = android.text.SpannableString(L.t("← листай полосы пальцем вбок · тяни полосу вверх-вниз →").replace("← ", "←\u00A0").replace(" →", "\u00A0→")); visibility = View.VISIBLE })
        val leg = u.row(14); leg.addView(u.text(if (hpm) "┅ коррекция наушников" else "┅ EQ магнитолы", 12, C.acc)); leg.addView(u.text(if (hpm) "━ в ушах" else "━ в машине", 12, C.yel)); leg.addView(u.text("▮ итог в движке", 12, C.text))
        card.addView(leg); bassLegend()?.let { card.addView(it) }
        // Precise Volume: файл AutoEQ записан «в минус» (макс = 0), а сама Precise Volume показывает и играет его вокруг 0 (±)
        val pvr = u.row(6); pvr.addView(u.text("Precise Volume:", 13.5, C.mut))
        pvr.addView(u.chip("Как в приложении (±)", P.pvNorm) { P.pvNorm = true; Engine.changed(); show() })
        pvr.addView(u.chip("Как в файле AutoEQ (в минус)", !P.pvNorm) { P.pvNorm = false; Engine.changed(); show() })

        card.addView(u.btn(if (eqPanelOpen) "✨ Пресеты эквалайзера ▴" else "✨ Пресеты эквалайзера ▾") { eqPanelOpen = !eqPanelOpen; show() })
        if (eqPanelOpen) card.addView(eqPresetsBody())
        val btns = u.row(8)
        btns.addView(u.btn("↩ Как на сайте") { P.resetEq(); Engine.changed(); show() })
        btns.addView(u.btn("⇩ Взять с сайта заново") { go("site"); site?.evaluateJavascript("window.__csbLast='';", null) })
        card.addView(btns)
        col.addView(card); if (opt !== card) col.addView(opt)
        if (P.eqDyn) col.addView(dynEqCard())
        // пресеты: под графиком — выносной кнопкой (панель выезжает вниз), и полностью — на вкладке «Пресеты»
        val pc = u.card(); pc.addView(u.h("Пресеты")); pc.addView(eqPresetsBody())
        col.addView(pc)
        val c2 = u.card()
        c2.addView(u.switch("Запас под подъём EQ (авто)", P.autoHead, "Выкл (обычно): подняла полоса — эта частота стала громче, пики ловит лимитер, а «Громкость как у оригинала» не даёт EQ в минусе сделать звук тише. Вкл: перед эквалайзером всё опускается на самую высокую полосу (${String.format("%+.1f", -P.headDb())} дБ), перед компрессором возвращается — громкость та же, поднятая полоса громче; меняется только то, какой уровень видит «Бас».") { P.autoHead = it; Engine.changed(); show() })
        c2.addView(u.slider(if (P.autoHead) "Подстройка уровня поверх авто" else "Общий уровень перед обработкой (запас от перегрузки)", -12.0, 12.0, 0.5, P.preGain, { String.format("%+.1f дБ", it) }) { v, fin -> P.preGain = v; eqApply(fin) })
        // кривая из двух частей: EQ сайта (DSP магнитолы, ±) + Precise Volume (профиль телефона — только срезы) → итог почти весь в минусе.
        // Это нормально: важна форма, а громкость возвращает общий уровень — кнопка поднимает его так, чтобы самая высокая полоса была у 0 дБ
        run {
            val mx = P.sumMax()
            if (mx < -1 && !P.autoHead) c2.addView(u.mut("Итог EQ ниже нуля — звук тише, но форма та же: её задаёт разница между полосами. Громкость возвращает общий уровень. Самая высокая полоса сейчас ${String.format("%+.1f", mx)} дБ."))
            if (!P.autoHead) c2.addView(u.btn("⇧ Поднять уровень: самая высокая полоса — к 0 дБ") { P.preGain = ((-mx - 0.5) * 2).roundToInt() / 2.0; P.preGain = P.preGain.coerceIn(-12.0, 12.0); Engine.changed(); show() })
        }
        val warn = u.note("", 1); c2.addView(warn)
        val prevT = live
        live = { prevT?.invoke()
            val mx = P.sumMax(); val head = -(mx + P.preGain + P.headDb())
            val wi = (0 until 31).maxByOrNull { P.sum(it) } ?: 0
            // наушники — без магнитолы и её шкалы громкости (раньше и в «Наушниках» писалось «перегрузит магнитолу ближе к 31/40»)
            val hpm = P.hp()
            if (head >= 0) { warn.text = L.t(if (hpm) "✔ Запас до перегрузки ${String.format("%.1f", head)} дБ — чисто на любой громкости." else "✔ Запас до перегрузки ${String.format("%.1f", head)} дБ — чисто на любой громкости до ${P.radioClip - 2}/${P.radioMax}."); warn.setTextColor(Color.parseColor("#9FF0C9")) }
            else { warn.text = L.t(if (hpm) "⚠ Полоса ${wi + 1} (${ISO31[wi].toInt()} Гц, ${String.format("%+.1f", P.sum(wi))}) выше 0 дБ — на большой громкости звук может перегрузиться. Лимитер подстрахует, но лучше убавь «Общий уровень» на ${String.format("%.1f", -head)} дБ."
                    else "⚠ Полоса ${wi + 1} (${ISO31[wi].toInt()} Гц, ${String.format("%+.1f", P.sum(wi))}) перегрузит магнитолу ближе к ${P.radioClip - 2}/${P.radioMax}. Лимитер подстрахует, но лучше убавь «Общий уровень» на ${String.format("%.1f", -head)} дБ."); warn.setTextColor(Color.parseColor("#F6D58A")) }
        }
        col.addView(c2)
        // Loudness и бас-буст в новых темах — в «Динамика → Loudness и бас» (одно место), в старых — здесь
        if (!Skin.modern) col.addView(enhanceCard())
        return col
    }

/** Стили сайта, которых нет в приложении: «Пресет создателя» (основа сайта) и «Громко и чисто (25+ из 40)». */
val HIDDEN_STYLES = setOf("base", "loud")

    /** Ряд кнопок-сегментов во всю ширину, всегда в одну строку (не переносится): подпись — строкой выше. */
    fun MainActivity.segs(items: List<Triple<String, Boolean, () -> Unit>>): View {
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((i, it) in items.withIndex()) { val ch = u.chip(it.first, it.second) { _ -> it.third() } as TextView
            ch.minWidth = 0; ch.minimumWidth = 0; ch.maxLines = 1; ch.ellipsize = android.text.TextUtils.TruncateAt.END; ch.setPadding(u.dp(4), ch.paddingTop, u.dp(4), ch.paddingBottom)
            // не влезает — шрифт чуть меньше (до 10 sp), а не «…»
            // максимум должен быть строго больше минимума (иначе Android падает: на мелком шрифте/масштабе они совпадали) — считаем в пикселях
            if (android.os.Build.VERSION.SDK_INT >= 26) runCatching { val mx = ch.textSize.toInt(); val mn = minOf(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 10f, resources.displayMetrics).toInt(), mx - 2)
                if (mn >= 4 && mx > mn) ch.setAutoSizeTextTypeUniformWithConfiguration(mn, mx, 1, android.util.TypedValue.COMPLEX_UNIT_PX) }
            r.addView(ch, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) leftMargin = u.dp(5) }) }
        return r }

    /** Пресеты эквалайзера (от ИИ по разделам, стили сайта, свои) — для выезжающей панели под графиком и вкладки «Пресеты». */
    fun MainActivity.eqPresetsBody(): LinearLayout { val pc = u.col(0, 8)
        areaResetBtn("eq")?.let { pc.addView(it) }
        val sp = P.sitePresets
        // стили от ИИ — свои, всегда есть (только кривая EQ: правка приложения поверх сайта), по разделам
        val aiNow = AiPresets.eqNow(P)
        for (cat in AiPresets.eqCats) { val qs = AiPresets.eqList.filter { it.cat == cat && !(P.hp() && it.id in AiPresets.EQ_HP_HIDDEN) }; if (qs.isEmpty()) continue
            pc.addView(u.text("✨ " + L.t(cat), 13.5, C.mut)); val fa = u.flow(6)
            // любой пресет EQ снимается повторным нажатием — возвращается кривая, что была до него
            for (st in qs) fa.addView(u.chip(st.name, aiNow?.id == st.id) {
                areaPreset("eq", st.id, "✨ " + L.t(st.name), AiPresets.eqAbout(st, P.hp()), aiNow?.id == st.id, { q -> AiPresets.applyEq(q, st.id) }, { q -> for (k in q.userN.indices) q.userN[k] = 0.0 }) })
            pc.addView(fa) }
        val sfq = P.siteFreqs ?: org.json.JSONArray(listOf(30,50,80,125,200,300,500,800,1000,1250,2000,3000,5000,8000,12000,16000))
        if (P.hp()) {}   // стили сайта — под машину; в наушниках их нет
        else if (sp.length() == 0) pc.addView(u.mut("Стили сайта появятся, когда откроется вкладка «Сайт» (приложение их возьмёт оттуда)."))
        else {
            pc.addView(u.text("С сайта", 13.5, C.mut))
            val r1 = u.flow(6)
            for (i in 0 until sp.length()) { val st = sp.optJSONObject(i) ?: continue; val k = st.optString("k")
                if (k in HIDDEN_STYLES) continue
                // снять стиль сайта: вернуть, как было; не запомнено — основа сайта «Базовый»
                val baseSt = (0 until sp.length()).mapNotNull { sp.optJSONObject(it) }.firstOrNull { it.optString("k") == "base" }
                r1.addView(u.chip(st.optString("name", k), k == P.siteStyle) {
                    areaPreset("eq", "site:$k", st.optString("name", k), st.optString("d").takeIf { it.isNotEmpty() }, k == P.siteStyle,
                        { q -> q.useDsp = true; q.applySiteStyle(st, sfq) }, if (baseSt != null && k != "base") { q -> q.applySiteStyle(baseSt, sfq) } else null) {
                        site?.evaluateJavascript("try{MYF.m.eq.preset=${org.json.JSONObject.quote(P.siteStyle)};MYF.save();MYF.refresh()}catch(e){}", null) } }) }
            pc.addView(r1)
        }
        pc.addView(u.text("Мои (в приложении)", 13.5, C.mut))
        val r2 = u.flow(6)
        val eqCur = PresetUndo.current(this, "eq", P)
        P.appPresets.forEachIndexed { i, o -> val pid = "app:" + o.optString("name"); r2.addView(u.chip("⭐ " + o.optString("name"), eqCur == pid) {
            areaPreset("eq", pid, "⭐ " + o.optString("name"), null, eqCur == pid, { q -> q.loadPreset(o) }) }.apply {
            setOnLongClickListener { AppAlert(this@eqPresetsBody).setTitle(L.t("Удалить «${o.optString("name")}»?")).setPositiveButton(L.t("Удалить")) { _, _ -> P.appPresets.removeAt(i); Engine.changed(); show() }.setNegativeButton(L.t("Нет"), null).show(); true } }) }
        r2.addView(u.btn("💾 Сохранить текущий") {
            val ed = EditText(this).apply { setText("Мой ${P.appPresets.size + 1}"); setTextColor(C.text) }
            AppAlert(this).setTitle(L.t("Название пресета")).setView(ed).setPositiveButton(L.t("Сохранить")) { _, _ -> P.savePreset(ed.text.toString().trim().ifEmpty { "Мой" }); Engine.changed(); show() }.setNegativeButton(L.t("Отмена"), null).show() })
        pc.addView(r2)
        pc.addView(u.mut("Свой пресет хранит всё: полосы, общий уровень, компрессор и лимитер. Удалить — долгое нажатие."))
        return pc }

/** Выезжающие панели пресетов под графиками (обычный и динамический EQ) — открыты/закрыты, пока приложение запущено. */
var eqPanelOpen = false
var dqPanelOpen = false
