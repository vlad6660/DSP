package app.carsound

import android.view.View
import kotlin.math.roundToInt

// Динамический эквалайзер: пресеты, сила и живой показ — как сейчас меняется каждая полоса.

    private fun dqHz(f: Double) = if (f >= 1000) (if (f % 1000 == 0.0) "${(f / 1000).toInt()}" else String.format("%.1f", f / 1000).replace('.', ',')) + " " + L.t("кГц") else "${f.roundToInt()} " + L.t("Гц")

    fun MainActivity.dynEqCard(): View {
        val c = u.card(); c.addView(u.h("🎚 Динамический эквалайзер"))
        val sel = DynEqPresets.ids(P.dynEqP); val multi = uiPrefs().getBoolean("dqMulti", false)
        c.addView(u.kv(if (sel.size > 1) "Пресеты" else "Пресет", sel.joinToString(" + ") { L.t(DynEqPresets.title(it, P.hp())) }.ifEmpty { "—" }, C.acc))
        if (sel.size == 1) c.addView(u.mut(DynEqPresets.about(sel[0], P.hp())))
        // график: спектр музыки фоном, живая кривая полос
        c.addView(DynEqView(this))
        // что делает каждая полоса и сколько она меняется прямо сейчас
        val now = u.text("", 13, C.text); c.addView(now)
        // поверх обычной кривой или сам по себе — от этого и сила пресетов. В «Прямом управлении DSP» тоже: обычную кривую там играет
        // DSP магнитолы, а «сам по себе» делает её ровной, пока звук идёт через движок (Shizuku)
        Caps.why(P, "dyneq")?.let { c.addView(u.note("⚠ " + ShizukuBridge.say(it), 2)) }
        val chipMode = P.direct && P.eqChipNow()
        c.addView(u.switch("Поверх эквалайзера", P.dynEqOver, ShizukuBridge.say(if (P.dynEqOver) (if (P.hp()) "Вместе с обычной кривой (коррекция под модель и твоя правка): кривая настраивает наушники, динамические полосы поверх неё работают бережно — «Бас без хрипа» убирает ровно тот подъём, что дала кривая."
                else if (chipMode) "Вместе с кривой, которую играет DSP магнитолы (сайт, Precise Volume, твоя правка, тембр, «Бас»): кривая настраивает машину, динамические полосы движка поверх неё работают бережно — «Бас без хрипа» убирает ровно тот подъём, что дала кривая."
                else "Вместе с обычной кривой (сайт, Precise Volume, твоя правка): кривая настраивает машину, динамические полосы поверх неё работают бережно — «Бас без хрипа» убирает ровно тот подъём, что дала кривая.")
            else if (P.hp()) "Сам по себе: обычная кривая выключена (её подъёмы не играют и не забирают запас), звук формирует только динамический EQ — пресеты работают в 1,5 раза сильнее. Коррекция под модель наушников в этом режиме не звучит."
            else if (chipMode) "Сам по себе: обычная кривая в DSP магнитолы становится ровной (её подъёмы не играют), звук формирует динамический EQ движка — пресеты в 1,5 раза сильнее. Тембр и «Бас» остаются. Работает, пока звук идёт через движок (Shizuku); без него магнитола играет обычную кривую."
            else "Сам по себе: обычная кривая выключена (её подъёмы не играют и не забирают запас), звук формирует только динамический EQ — пресеты работают в 1,5 раза сильнее. Подгонка под салон с сайта в этом режиме не звучит.")) { P.dynEqOver = it; Engine.changed(); show() })
        // пресеты — выносной кнопкой: панель выезжает вниз
        c.addView(u.btn(if (dqPanelOpen) "✨ Пресеты динамического EQ ▴" else "✨ Пресеты динамического EQ ▾") { dqPanelOpen = !dqPanelOpen; show() })
        if (dqPanelOpen) {
            // один пресет или несколько сразу (складываются «грамотно»: одинаковые полосы не режут дважды)
            c.addView(segs(listOf(Triple("Один пресет", !multi) { uiPrefs().edit().putBoolean("dqMulti", false).apply(); if (sel.size > 1) { P.dynEqP = sel.last(); Engine.changed() }; show() },
                Triple("Несколько сразу", multi) { uiPrefs().edit().putBoolean("dqMulti", true).apply(); show() })))
            if (multi) c.addView(u.mut("Пресеты складываются с умом: полосы одного направления ближе полуоктавы становятся одной — берётся больший размах, а не сумма, и порог, что срабатывает раньше. Сочетание не режет сильнее самого сильного из них. Повторное нажатие убирает пресет из набора."))
            for (cat in DynEqPresets.cats) { c.addView(u.text(DynEqPresets.catTitle(cat, P.hp()), 13.5, C.mut)); val f = u.flow(6)
                for (q in DynEqPresets.list.filter { it.cat == cat && !(P.hp() && it.id in DynEqPresets.HP_HIDDEN) }) { val nm = DynEqPresets.title(q.id, P.hp()); f.addView(u.chip(if (multi && q.id in sel) "✓ " + L.t(nm) else nm, q.id in sel) {
                    P.dynEqP = if (!multi) q.id else { val s2 = sel.toMutableList(); if (!s2.remove(q.id)) s2.add(q.id); if (s2.isEmpty()) q.id else s2.joinToString("+") }
                    Engine.changed(); show() }) }
                c.addView(f) }
        }
        c.addView(u.slider("Сила", 0.0, 1.5, 0.05, P.dynEqAmt, { "${(it * 100).roundToInt()} %" }) { v, fin -> P.dynEqAmt = v; eqApply(fin) })
        c.addView(u.mut("Полоса со знаком «−» убавляется, только когда в ней громко; со знаком «+» — добавляется, только когда тихо. Кривая эквалайзера при этом не меняется. 100 % — как задумано в пресете, 150 % — сильнее."))
        val prev = live
        live = { prev?.invoke()
            val p = DynEqPresets.resolve(P.dynEqP)
            now.text = if (p == null) "" else L.t("Сейчас:") + " " + p.bands.take(8).mapIndexed { i, b -> dqHz(b.f) + " " + String.format("%+.1f", Procs.dynEq[i]).replace('.', ',').replace("-", "−") }.joinToString(" · ") + " " + L.t("дБ") }
        live?.invoke()
        return c
    }
