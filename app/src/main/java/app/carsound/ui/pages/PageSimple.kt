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

// Простой режим: одна страница со звуком.
// Функции экрана — расширения MainActivity (состояние экрана — в MainActivity.kt).

    fun MainActivity.setSimple(on: Boolean) {
        uiPrefs().edit().putBoolean("simple", on).apply(); closeSheet(false)
        page = if (on) "simple" else if (Skin.modern) "dash" else { soundTab = "scene"; "sound" }; build()
    }
    /** «Простой | Pro» — две пилюли в шапке. */
    fun MainActivity.modeSwitch(): View = u.row(4).apply {
        // «DSP»: утопленная подложка, выбранное — светится (у «Pro» — фиолетовым), остальное — просто текст
        if (Dsp.on) { background = Dsp.Seg(u.d); setPadding(u.dp(3), u.dp(3), u.dp(3), u.dp(3)) }
        for ((t, on) in listOf("Простой" to simple, "Pro" to !simple)) addView(u.pill(t).apply {
            if (Dsp.on) { background = if (on) Dsp.Lit(if (t == "Pro") C.acc2 else C.acc, u.dp(99).toFloat(), u.d) else null; setTextColor(if (on) (if (Prem.on) Prem.ON_GOLD else Skin.mix(if (t == "Pro") C.acc2 else C.acc, 1.35f)) else C.mut); setPadding(u.dp(14), u.dp(6), u.dp(14), u.dp(6)) }
            else if (on) { setTextColor(Skin.onColor(C.acc)); background = u.bgr(C.acc, 99, C.acc, 0) }
            setOnClickListener { if (!on) setSimple(t == "Простой") } }) }
    fun MainActivity.simplePage(): View {
        val col = u.col(0, 12)
        run { val r = u.flow(6); r.addView(u.text(L.t("Слушаю:"), 13.5, C.mut)); for (ch in listenChips()) r.addView(ch); col.addView(r) }
        val rear = P.hp() || P.rearDelays() || P.matrix4 || P.outCh == 4
        val dlyHu = P.huDelay && DspLearn.delayKnobs(this).any { it != null }
        // 1. Куда садишься (в наушниках — своя сцена ниже)
        if (!P.hp()) run { val c = u.card(); c.addView(u.h("🪑 Куда садишься"))
            c.addView(u.mut("Задержки, как в DSP магнитолы: звук от всех динамиков приходит к тебе одновременно — сцена перед тобой. Потяни кружок слушателя или нажми динамик."))
            val car = CarView(this).apply { selfAnim = true
                carW = if (P.carW in 1.2..2.6) P.carW else 1.8; zMax = maxOf(2.8, P.spk[2][2] + 0.6, P.spk[3][2] + 0.6)
                for (i in 0..3) { spk[i][0] = P.spk[i][0]; spk[i][1] = P.spk[i][2]; mute[i] = chCorner(i).mute || (!rear && i >= 2) }
                hx = P.head[0]; hz = P.head[2]; canDrag = !P.hp()
                onSpeaker = { chanSheet(if (rear) it else it % 2) }
                onHead = { x, z, fin -> P.head[0] = x; P.head[2] = z; P.delaySrc = "head"; P.headDelays(); Engine.changed(fin); if (fin) show() else updateTiles() } }
            c.addView(car, u.lp(-1, u.dp(200)))
            val drv = P.delaySrc == "head" && (0..2).all { kotlin.math.abs(P.head[it] - P.siteHead[it]) < 0.02 }
            val cen = P.delaySrc == "head" && kotlin.math.abs(P.head[0]) < 0.02 && !drv
            val r = u.flow(6)
            r.addView(segBtn("Водитель", drv) { for (k in 0..2) P.head[k] = P.siteHead[k]; P.delaySrc = "head"; P.headDelays(); Engine.changed(); show() })
            r.addView(segBtn("Центр", cen) { P.head[0] = 0.0; P.delaySrc = "head"; P.headDelays(); Engine.changed(); show() })
            if (P.siteMs.any { it > 0.0 }) r.addView(segBtn("Цифры с сайта", P.delaySrc == "site" && !P.spkMoved) { siteDelaysNow(); show() })
            c.addView(r)
            val n = if (rear) 4 else 2
            fun nums() = shownDelays().let { d -> (0 until n).joinToString("   ") { L.t(chShort[it]) + " " + ms2(d[it]) } + " " + L.t("мс") }
            val numT = u.mut(nums(), 12.5).apply { visibility = View.VISIBLE }; c.addView(numT)
            delayHooks.add { numT.text = nums() }
            c.addView(u.mut(L.t(when (Caps.who(P, "dly")) { "chip" -> "Задержки делает магнитола."; null -> "Задержки сейчас не работают: звук идёт мимо приложения, а чип магнитолы их не делает."; else -> "Задержки делает приложение." }), 12.5).apply { visibility = View.VISIBLE })
            col.addView(paint(c, "dly")) }
        // 2. Эквалайзер: правка поверх подгонки под салон (сайт и замер не трогаются)
        run { val c = u.card(); c.addView(u.h("🎚 Эквалайзер"))
            val f = P.fN()
            fun curve(id: String?): DoubleArray { val a = id?.let { k -> ChPresets.all.firstOrNull { it.id == k }?.eq }; return DoubleArray(P.userN.size) { k -> if (a == null || k >= f.size) 0.0 else Params.interpLog(OCT, a, f[k]) } }
            val r = u.flow(6)
            for ((t, id) in listOf("Ровно" to null, "Бас" to "bass", "Голос" to "voice")) { val cv = curve(id)
                val on = P.userN.indices.all { kotlin.math.abs(P.userN[it] - cv[it]) < 0.05 }
                // «Ровно» — это и есть «без пресета»; «Бас»/«Голос» снимаются повторным нажатием
                r.addView(u.chip(t, on) { if (id == null && on) return@chip
                    areaPreset("eq", "simple:${id ?: "flat"}", t, null, on, { q -> for (k in cv.indices) if (k < q.userN.size) q.userN[k] = cv[k] }, { q -> for (k in q.userN.indices) q.userN[k] = 0.0 }, quick = true) }) }
            r.addView(u.chip("✏ Своя кривая", false) { openSheet(L.t("Эквалайзер")) { withListen(eqBody("eqS")) } })
            c.addView(r)
            if (P.useDsp || P.siteEqName.isNotEmpty()) c.addView(u.mut("Подгонка под салон с сайта остаётся — это правка поверх неё."))
            c.addView(u.mut(L.t(if (P.eqChipNow()) "Эквалайзер делает магнитола." else "Эквалайзер делает приложение."), 12.5).apply { visibility = View.VISIBLE })
            col.addView(paint(c, "eq")) }
        // 3. Loudness и бас-буст — штатные функции; если чип умеет — делает чип (после громкости)
        run { val c = u.card(); c.addView(u.h("🔊 Loudness и бас-буст"))
            val chip = P.ldChipNow()
            c.addView(u.switch("Loudness", P.smartLoud, "Тише громкость — больше низа и верха, как кнопка Loudness на магнитоле.") { P.smartLoud = it; eqApply(true); show() })
            if (P.smartLoud && !chip) c.addView(u.slider("Сколько добавлять на тихой", 0.0, 3.0, 0.1, P.smartLoudAmt, { "${(it * 100).roundToInt()} %" }) { v, fin -> P.smartLoudAmt = v; eqApply(fin) })
            c.addView(u.switch("Бас-буст", P.bbOn, "Подъём низа, как Bass Boost магнитолы.") { P.bbOn = it; eqApply(true); show() })
            if (P.bbOn) c.addView(u.slider("Сила бас-буста", 0.0, if (chip) 8.0 else 12.0, if (chip) 1.0 else 0.5, P.bbDb.coerceIn(0.0, if (chip) 8.0 else 12.0), { String.format("+%.1f " + L.t("дБ"), it) }) { v, fin -> P.bbDb = v; eqApply(fin) })
            c.addView(u.mut(L.t(if (chip) "Делает чип магнитолы — после громкости, общая громкость не проседает." else "Делает приложение."), 12.5).apply { visibility = View.VISIBLE })
            // предупреждение — простыми словами, без технических названий путей звука
            if (Caps.why(P, "loud") != null) c.addView(u.note(L.t("Сейчас музыка идёт мимо приложения — эти ручки приложения не слышны. Как пустить звук через приложение — «Все ручки (Pro)» → «Настройки» → «Подключение»."), 2))
            col.addView(paint(c, "loud")) }
        // 4. Фильтры и уровни — окно канала из Pro
        run { val c = u.card(); c.addView(u.h(if (P.hp()) "🔈 Каналы наушников" else "🔈 Фильтры, как в магнитоле"))
            c.addView(u.mut(if (P.hp()) "ФВЧ/ФНЧ, уровень и фаза каждого виртуального динамика — нажми динамик." else "ФВЧ/ФНЧ, уровень и фаза каждого динамика — нажми динамик."))
            val r = u.flow(6)
            for (i in 0 until (if (rear) 4 else 2)) { val cr = chCorner(i)
                val parts = ArrayList<String>(); if (cr.hp > 0) parts.add(L.t("ФВЧ") + " ${cr.hp.roundToInt()}"); if (cr.lp > 0) parts.add(L.t("ФНЧ") + " ${cr.lp.roundToInt()}")
                if (kotlin.math.abs(cr.db) >= 0.05) parts.add(String.format("%+.1f", cr.db).replace('.', ',') + " " + L.t("дБ"))
                r.addView(u.chip(L.t(chShort[i]) + (if (parts.isEmpty()) "" else " · " + parts.joinToString(" · ")), false) { chanSheet(i) }) }
            c.addView(r); col.addView(paint(c, "chflt")) }
        suggestCard()?.let { col.addView(it) }
        // 5. «Плотнее и громче» — компрессор и лимитер из пресета «Объёмно» (те же числа каталога); выкл — как было до включения
        run { val c = u.card()
            val on = P.comp.on && P.comp.style == "uni" && P.comp.place == "city" && P.lim.on && P.lim.preset == "loud"
            c.addView(u.switch("Плотнее и громче", on, "Компрессор и лимитер «Громче» из пресетов: тихие места слышнее, пики не хрипят. Выключишь — вернётся как было.") { v ->
                if (v) { uiPrefs().edit().putString("denseBak", P.toJson().toString()).apply(); denseOn(P) }
                else { val b = uiPrefs().getString("denseBak", null)
                    if (b != null) runCatching { val q = Params(); q.fromJson(org.json.JSONObject(b)); q.comp.copyTo(P.comp); q.lim.copyTo(P.lim) } else { P.comp.on = false; P.lim.apply("clean") }
                    uiPrefs().edit().remove("denseBak").apply() }
                Engine.changed(); show() })
            col.addView(c) }
        // наушники: только уже существующий переключатель
        if (P.hp()) { var at = 1; fun ins(v: View) { col.addView(v, minOf(at, col.childCount)); at++ }
            ins(u.card().apply { addView(u.note(L.t("Звук идёт в наушники — включён режим «Наушники». Настройки машины сохранены."), 1))
                addView(u.btn("🚗 Слушаю в машине") { goListen("car"); show() }) })
            ins(hpCard())
            ins(gate(u.card().apply { addView(u.h("🎧 Сцена в наушниках"))
                val hv = HpView(this@simplePage).apply { p = P; sel = hpSel }; hv.onMove = { fin -> Engine.changed(fin) }
                addView(hv, u.lp(-1, u.dp(220)))
                val pr = u.flow(6)
                for ((t, a) in listOf(Triple("Стандарт 4.0", 30.0, 110.0) to 0.25, Triple("Широко", 45.0, 120.0) to 0.3, Triple("Зал", 35.0, 140.0) to 0.6, Triple("Чисто (без комнаты)", 30.0, 120.0) to 0.0))
                    pr.addView(segBtn(t.first, kotlin.math.abs(P.hpFront - t.second) < 0.5 && kotlin.math.abs(P.hpRear - t.third) < 0.5 && kotlin.math.abs(P.hpRoom - a) < 0.01) { P.hpFront = t.second; P.hpRear = t.third; P.hpRoom = a; P.hpRot = 0.0; P.hpReset(); Engine.changed(); show() })
                addView(pr); addView(u.mut("Тяни динамики пальцем. 4 виртуальных стоят как в студии: перед ±30°, тыл ±110°.")) }, "hp", live = true)) }
        // пространство: одним рядом пресетов (тонко — в Pro, «Пространство»)
        run { val c = u.card(); c.addView(u.h("🌌 Пространство")); val sp = P.space; val cur = sp.revMatch(); val r = u.flow(6)
            r.addView(segBtn("Выкл", !sp.revOn && !sp.dlOn) { sp.revOn = false; sp.dlOn = false; Engine.changed(); show() })
            for (id in listOf("cabin", "room", "studio", "club", "hall", "church")) RevPresets.list.firstOrNull { it.id == id }?.let { q -> r.addView(segBtn(q.name, cur == q.id) { if (cur == q.id) sp.revOn = false else sp.applyRev(q); Engine.changed(); show() }) }
            r.addView(segBtn("Эхо", sp.dlOn) { if (sp.dlOn) sp.dlOn = false else sp.applyDl(DlPresets.list[1]); Engine.changed(); show() })
            c.addView(r); c.addView(u.mut(L.t("Отражения помещения вокруг звука; сам звук не меняется. Комнаты, дилей и тонкие ручки — в Pro, раздел «Пространство».")))
            col.addView(gate(c, "space")) }
        // 6. Кто что делает
        run { val c = u.card(); c.addView(u.h("Кто что делает"))
            val hu = ArrayList<String>(); val app = ArrayList<String>(); val off = ArrayList<String>()
            // по тому же правилу, что и цвета: кто исполняет сейчас; не работает — отдельной строкой
            fun put(name: String, feat: String) = when (Caps.who(P, feat)) { "chip" -> hu.add(name); null -> off.add(name); else -> app.add(name) }
            put("задержки", "dly"); put("эквалайзер", "eq")
            if (P.smartLoud || P.bbOn) put("Loudness и бас-буст", "loud"); if (P.comp.on) put("компрессор", "comp"); if (P.lim.on) put("лимитер", "lim")
            fun line(l: List<String>, who: String) { if (l.isEmpty()) return
                val s = l.joinToString(", ") { L.t(it) }.replaceFirstChar { it.uppercase() } + " — " + L.t(who) + "."; c.addView(u.text(s, 13.5, C.text)) }
            line(hu, "магнитола"); line(app, "приложение")
            if (off.isNotEmpty()) c.addView(u.text(L.t("Сейчас не работает:") + " " + off.joinToString(", ") { L.t(it) } + ".", 13.5, C.mut))
            val through = Dev.loop || Dev.capture || Dev.hasGlobal() || Dev.sessions() > 0
            c.addView(u.note(L.t(when { !P.enabled -> "Обработка выключена — звук идёт как есть."; through -> "Музыка идёт через приложение. Если какое-то приложение запрещает перехват звука — оно играет мимо, с обработкой магнитолы."
                else -> "Музыка сейчас идёт мимо приложения — работает только то, что делает магнитола." }), if (P.enabled && through) 1 else 2))
            if (Ak7604.present(this) || DspLearn.delayKnobs(this).any { it != null }) c.addView(u.mut("Радио и AUX обрабатывает только DSP магнитолы.", 12.5).apply { visibility = View.VISIBLE })
            col.addView(c) }
        col.addView(u.btn("⚙ Все ручки (Pro)") { setSimple(false) })
        return if (Skin.modern) modernPage("Звук", col) else page("Звук", col)
    }

    /** «Плотно» = компрессор и лимитер ровно как у пресета «Объёмно» в текущем режиме (с его запасом до потолка и ограничением
     *  усиления на входе; в режиме мягкого звука и в наушниках — как там). Раньше числа были свои и расходились с пресетом. */
    fun denseOn(p: Params) { val ref = Params(); if (ref.listen != p.listen) ref.setListen(p.listen); MasterPresets.apply(ref, "full"); ref.comp.copyTo(p.comp); ref.lim.copyTo(p.lim) }
