package app.carsound

import android.app.AlertDialog
import android.view.View
import android.widget.LinearLayout
import kotlin.math.roundToInt

// Каналы машины: 4 угла + добавленные каналы саба (выходы «Саб Л/Саб П» DSP магнитолы) + что стоит на каналах по сайту.

    private fun fmtMs(v: Double) = String.format("%.2f", v).replace('.', ',') + " " + L.t("мс")
    private fun fmtDb1(v: Double) = (if (kotlin.math.abs(v) < 0.05) "0" else String.format("%+.1f", v).replace('.', ',')) + " " + L.t("дБ")
    /** Название канала саба: один — «Саб», два — «Саб Л»/«Саб П». */
    fun subName(k: Int): String { val p = Engine.p
        val base = when (p.subRole) { "mid" -> "Мидбас"; "full" -> "Доп. канал"; "tw" -> "Пищалка"; else -> "Саб" }
        return if (p.subN == 1) base else base + " " + arrayOf("Л", "П")[k] }

    fun MainActivity.channelsCard(): View {
        val c = u.card(); c.addView(u.h("🔌 Каналы"))
        val chip = runCatching { Ak7604.present(this) }.getOrDefault(false)
        val ms = P.finalMs6()
        val keys = arrayOf("FL", "FR", "RL", "RR")
        for (i in 0..3) { val role = when (P.siteRole(keys[i])) { "sub" -> " · " + L.t("саб (по сайту)"); "tw" -> " · " + L.t("пищалки (по сайту)"); "mix" -> " · " + L.t("с сабом (по сайту)"); else -> "" }
            c.addView(u.kv(L.t(chFull[i]) + role, fmtMs(ms[i]) + " · " + fmtDb1(P.corners[i].db), C.corner[i]).apply { isClickable = true; setOnClickListener { chanSheet(i) } }) }
        for (k in 0 until P.subN) c.addView(u.kv(L.t(subName(k)), fmtMs(ms[4 + k]) + " · " + fmtDb1(P.subs[k].db), C.acc).apply { isClickable = true; setOnClickListener { subSheet(k) } })
        // каналы сайта сверх 4 углов
        for (k in P.siteExtra()) { val v = P.siteExtraMs[k]
            val t = when (k) {
                "SB" -> if (P.subN > 0) L.t("На сайте саб на своём канале — его задержка идёт в каналы саба") + (v?.let { " (" + fmtMs(it) + ")" } ?: "")
                    else L.t("На сайте саб на своём канале") + (v?.let { " · " + fmtMs(it) } ?: "") + ". " + L.t(if (chip) "Добавь канал саба — задержка, уровень и фаза уйдут в выход саба магнитолы." else "У этой магнитолы нет отдельного выхода саба, которым управляет приложение: выставь это в своём DSP / усилителе.")
                else -> L.t(if (k == "TL") "Пищалка левая на своём канале" else "Пищалка правая на своём канале") + (v?.let { " · " + fmtMs(it) } ?: "") + ". " +
                    L.t("Отдельных выходов для пищалок у магнитолы нет: если они на своём DSP/усилителе — выставь эту задержку там; если подключены через фильтр к передним — играют с задержкой ПЛ/ПП.") }
            c.addView(u.mut(t, 12.5).apply { visibility = View.VISIBLE }) }
        // саб подключён к заднему каналу (по сайту) — сделать тыл каналом саба
        val rearSub = P.siteRole("RL") == "sub" || P.siteRole("RR") == "sub"
        if (rearSub) { val done = (2..3).all { "sub" in ChPresets.selected(P.corners[it]) }
            c.addView(u.note(L.t(if (done) "Тыл — канал саба: ФНЧ 80 Гц, сабсоник 25 Гц (как на сайте)." else "По сайту саб подключён к заднему каналу. Сделай ЗЛ/ЗП каналом саба — ФНЧ 80 Гц и сабсоник 25 Гц, чтобы в саб не шли голос и верх."), if (done) 1 else 2))
            if (!done) c.addView(u.btn("🔊 Тыл — канал саба") { for (i in 2..3) if ("sub" !in ChPresets.selected(P.corners[i])) ChPresets.toggle(P.corners[i], "sub"); Engine.changed(); show() }) }
        val r = u.flow(8)
        if (P.subN < 2) r.addView(u.btn("＋ Добавить канал") { addChannelDialog(chip) })
        if (P.subN > 0) r.addView(u.btn("− Убрать добавленные каналы") { P.subN = 0; Engine.changed(); show(); Tip.show(this, L.t("Каналы убраны — выходы саба магнитолы вернулись к своим настройкам")) })
        c.addView(r)
        if (P.subN > 0 && !(chip && (P.direct || P.huDelay))) c.addView(u.note(L.t("Каналы саба работают через DSP магнитолы (чип): включи «Прямое управление DSP» или режим «DSP магнитолы».") , 2))
        return c
    }

    private fun MainActivity.addChannelDialog(chip: Boolean) {
        if (!chip) { AppAlert(this).setTitle(L.t("Добавить канал"))
            .setMessage(L.t("Звук Android выходит максимум на 4 канала (ПЛ, ПП, ЗЛ, ЗП) — других выходов у магнитолы без своего DSP нет. Саб обычно подключают к заднему каналу: тогда сделай тыл каналом саба (ФНЧ 80 Гц, сабсоник 25 Гц). Пищалки на отдельных каналах — только на внешнем DSP."))
            .setPositiveButton(L.t("Тыл — канал саба")) { _, _ -> NoCrash.act("тыл — саб") { for (i in 2..3) if ("sub" !in ChPresets.selected(P.corners[i])) ChPresets.toggle(P.corners[i], "sub"); Engine.changed(); show() } }
            .setNegativeButton(L.t("Отмена"), null).show(); return }
        // выходы саба DSP магнитолы — что к ним подключено (от этого фильтры по умолчанию, название и откуда задержка с сайта)
        val opts = listOf(Triple("Саб — один канал (оба выхода саба одинаково)", 1, "sub"), Triple("Саб Л и Саб П — два канала", 2, "sub"),
            Triple("Мидбасы Л и П (на выходах саба)", 2, "mid"), Triple("Ещё пара динамиков Л и П (на выходах саба)", 2, "full"), Triple("Пищалки Л и П (на выходах саба)", 2, "tw"))
        AppAlert(this).setTitle(L.t("Добавить канал")).setItems(opts.map { L.t(it.first) }.toTypedArray()) { _, w -> NoCrash.act("добавить канал") {
            val (_, n, role) = opts[w]; val was = P.subN; val roleWas = P.subRole; P.subN = n; P.subRole = role
            if (was == 0 || roleWas != role) { for (k in 0..1) { P.subs[k].db = 0.0; P.subs[k].inv = false; P.subs[k].mute = false }
                val (hp, lp) = when (role) { "sub" -> 25.0 to 80.0; "mid" -> 50.0 to 400.0; "tw" -> 3000.0 to 0.0; else -> 0.0 to 0.0 }
                for (k in 0..1) { P.subs[k].hp = hp; P.subs[k].lp = lp; P.subs[k].hpSl = 24; P.subs[k].lpSl = 24 }
                P.subFromSite(); if (P.delaySrc == "head") P.headDelays() }
            if (n == 2 && was == 1 && roleWas == role) P.subs[0].copyTo(P.subs[1])
            Engine.changed(); show(); Tip.show(this, L.t("Добавлено:") + " " + L.t(opts[w].first.substringBefore(" (").substringBefore(" —"))) } }
            .setNegativeButton(L.t("Отмена"), null).show()
    }

    /** Настройки канала саба: задержка, уровень, фаза, выключить; ФНЧ/ФВЧ саба — общие (так их делает чип). */
    fun MainActivity.subSheet(k: Int) = openSheet(L.t(subName(k))) {
        val col = u.col(0, 10); val sc = P.subs[k]; val s0 = P.subs[0]
        val c = u.card(); c.addView(u.h(L.t(subName(k)) + " · " + L.t("выход саба DSP магнитолы")))
        // что подключено к этому выходу — можно поменять
        run { val r = u.flow(6); for ((id, nm) in listOf("sub" to "Саб", "mid" to "Мидбасы", "full" to "Динамики", "tw" to "Пищалки")) r.addView(u.chip(nm, P.subRole == id) { if (P.subRole != id) { P.subRole = id; P.subFromSite(); Engine.changed(); show() } }); c.addView(r) }
        c.addView(u.slider("Задержка", 0.0, 14.0, 0.01, sc.ms, { fmtMs(it) }) { v, f -> sc.ms = v; Engine.changed(f) })
        val sk = when (P.subRole) { "sub" -> "SB"; "tw" -> if (k == 0) "TL" else "TR"; else -> "" }
        if (P.siteExtraMs.containsKey(sk)) c.addView(u.btn("↺ Задержка с сайта (" + fmtMs(P.siteExtraMs[sk] ?: 0.0) + ")") { P.siteExtraMs[sk]?.let { v -> sc.ms = v }; Engine.changed(); show() })
        c.addView(u.slider("Уровень", -10.0, 0.0, 1.0, sc.db.coerceIn(-10.0, 0.0), { fmtDb1(it) }) { v, f -> sc.db = v; Engine.changed(f) })
        c.addView(u.switch("Фаза 180°", sc.inv, "Бас тише или «отстаёт» в месте слушателя — попробуй перевернуть фазу саба.") { sc.inv = it; Engine.changed(); show() })
        c.addView(u.switch("Канал выключен", sc.mute, null) { sc.mute = it; Engine.changed(); show() })
        col.addView(c)
        val fc = u.card(); fc.addView(u.text(L.t("Фильтры саба") + (if (P.subN == 2) " · " + L.t("общие на Саб Л и Саб П") else ""), 14, C.text, true))
        val tw = P.subRole == "tw"; val lpMax = if (P.subRole == "sub") 250.0 else 20000.0; val hpMax = if (tw) 10000.0 else if (P.subRole == "sub") 60.0 else 500.0
        fc.addView(u.slider("ФНЧ (выше не играет)", 0.0, lpMax, if (lpMax > 1000) 50.0 else 5.0, s0.lp.coerceIn(0.0, lpMax), { if (it <= 0) L.t("выкл") else "${it.roundToInt()} " + L.t("Гц") }) { v, f -> s0.lp = v; P.subs[1].lp = v; Engine.changed(f) })
        fc.addView(u.slider(if (P.subRole == "sub") "Сабсоник (ниже не играет)" else "ФВЧ (ниже не играет)", 0.0, hpMax, if (hpMax > 1000) 50.0 else 1.0, s0.hp.coerceIn(0.0, hpMax), { if (it <= 0) L.t("выкл") else "${it.roundToInt()} " + L.t("Гц") }) { v, f -> s0.hp = v; P.subs[1].hp = v; Engine.changed(f) })
        val sl = u.flow(6); sl.addView(u.text(L.t("Крутизна:"), 12.5, C.mut))
        for (d in listOf(12, 24, 36, 48)) sl.addView(u.chip("$d", s0.lpSl == d) { s0.lpSl = d; s0.hpSl = d; P.subs[1].lpSl = d; P.subs[1].hpSl = d; Engine.changed(); show() })
        fc.addView(sl); col.addView(fc)
        col.addView(u.mut("Задержка, уровень, фаза и фильтры уходят в выход саба DSP магнитолы. В режиме «Цифры с сайта» задержку саба задаёт сайт (канал «Саб»), как и у остальных каналов."))
        col }
