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

// Наушники: подгонка под слух, баланс Л/П, «Под твои наушники», вкладка наушников.
// Функции экрана — расширения MainActivity (состояние экрана — в MainActivity.kt).

    fun MainActivity.hearSheet(): View = u.col(0, 12).apply {
        val c = u.card(); c.addView(u.h("🦻 Тест слуха"))
        c.addView(u.mut(L.t("Надень наушники, громкость телефона — обычная, как слушаешь музыку, и не меняй её до конца теста. Для каждого тона двигай ползунок, пока тон не станет едва слышен. Тест не медицинский — только подгонка звука.")))
        if (hearStep < 0) {
            c.addView(u.btn("▶ Начать тест (левое ухо)", true) { hearEar = 0; hearStep = 0; HearTone.play(HEAR_F[0], hearThr[0][0], true); sheetFill() })
        } else {
            val f = HEAR_F[hearStep]; val ear = if (hearEar == 0) L.t("левое") else L.t("правое")
            c.addView(u.text(L.t("Ухо:") + " $ear · ${fmtHz(f)} · ${hearStep + 1}/${HEAR_F.size}", 14, C.text, true))
            c.addView(u.slider("Громкость тона", -90.0, -10.0, 1.0, hearThr[hearEar][hearStep], { spDb(it) }) { v, fin -> hearThr[hearEar][hearStep] = v; if (fin) HearTone.play(f, v, hearEar == 0) })
            val r = u.flow(6)
            r.addView(u.btn("✔ Едва слышно — дальше", true) {
                if (hearStep < HEAR_F.size - 1) { hearStep++; HearTone.play(HEAR_F[hearStep], hearThr[hearEar][hearStep], hearEar == 0) }
                else if (hearEar == 0) { hearEar = 1; hearStep = 0; HearTone.play(HEAR_F[0], hearThr[1][0], false) }
                else { HearTone.stop(); hearStep = -1; applyHear(); Tip.show(this@hearSheet, L.t("Готово: эквалайзер по ушам включён")) }
                sheetFill() })
            r.addView(u.btn("Стоп") { HearTone.stop(); hearStep = -1; sheetFill() })
            c.addView(r) }
        addView(c)
        val m = u.card(); m.addView(u.switch("Коррекция по ушам", P.earOn, L.t("Работает в наушниках, после всей остальной обработки.")) { v -> P.earOn = v; Engine.changed(); sheetFill() })
        for ((e, arr) in listOf(L.t("Левое ухо") to P.earL, L.t("Правое ухо") to P.earR)) { m.addView(u.text(e, 13.5, C.text, true))
            for (k in 0 until 10) m.addView(u.slider(fmtHz(OCT10[k]), -12.0, 12.0, 0.5, arr[k], { spDb(it) }) { v, fin -> arr[k] = v; eqApply(fin) }) }
        m.addView(u.btn("Сбросить") { P.earL.fill(0.0); P.earR.fill(0.0); P.earOn = false; Engine.changed(); sheetFill() })
        addView(m) }
    /** Пороги → поправка: где ухо слышит хуже своей середины — подъём (60 % разницы, не больше ±10 дБ); низ ниже 250 Гц и 16 кГц — как соседние. */
    fun MainActivity.applyHear() {
        for (e in 0..1) { val t = hearThr[e]; val med = t.sorted().let { (it[3] + it[4]) / 2 }; val corr = DoubleArray(8) { ((t[it] - med) * 0.6).coerceIn(-10.0, 10.0) }
            val arr = if (e == 0) P.earL else P.earR
            for (k in 0 until 10) { val f = OCT10[k]; arr[k] = Params.interpLog(HEAR_F, corr, f.coerceIn(250.0, 8000.0)) * (if (f < 250) 0.5 else 1.0) } }
        P.earOn = true; Engine.changed()
    }

    /** Карточка наушников: коррекция под модель (AutoEQ) и «Бережно к ушам» — в сцене наушников и сверху эквалайзера. */
    /** Баланс в наушниках: одинаковый шум в оба уха через движок с текущими настройками → разница громкости Л/П и сдвиг по времени;
     *  если звук уезжает — по очереди выключаются возможные причины, и называется та, что сдвигает. */
    /** Итог проверки баланса: разница ушей (дБ, + — правое громче), сдвиг по времени (мс, + — правое позже) и найденные причины. */
    class BalanceRes(val db: Double, val ms: Double, val causes: List<Triple<String, Double, (Params) -> Unit>>) { val ok get() = kotlin.math.abs(db) < 0.5 && kotlin.math.abs(ms) < 0.1 }
    fun MainActivity.balanceMeasure(): BalanceRes {
        fun meas(q: Params): Pair<Double, Double> { Out.quadActive = false; val pr = Processor(48000.0).apply { syncComp = true; configure(q, true, Engine.eqGains) }
            val n = 48000 * 2; val x = FloatArray(n * 2); val r = java.util.Random(11); var b0 = 0.0; var b1 = 0.0; var b2 = 0.0
            for (i in 0 until n) { val w = r.nextGaussian(); b0 = 0.99765 * b0 + w * 0.0990460; b1 = 0.96300 * b1 + w * 0.2965164; b2 = 0.57000 * b2 + w * 1.0526913
                val v = ((b0 + b1 + b2 + w * 0.1848) * 0.03).toFloat(); x[2 * i] = v; x[2 * i + 1] = v }
            val b = FloatArray(512); var i = 0; while (i < n) { val m = minOf(256, n - i); System.arraycopy(x, 2 * i, b, 0, 2 * m); pr.process(b, m); System.arraycopy(b, 0, x, 2 * i, 2 * m); i += m }
            var el = 0.0; var er = 0.0; val from = 24000; for (k in from until n) { el += x[2 * k] * x[2 * k].toDouble(); er += x[2 * k + 1] * x[2 * k + 1].toDouble() }
            // сдвиг по времени: максимум взаимной корреляции в пределах ±3 мс
            var best = 0; var bv = -1e30; for (lag in -144..144) { var s = 0.0; var k = from; while (k < n - 200) { s += x[2 * k] * x[2 * (k + lag).coerceIn(0, n - 1) + 1].toDouble(); k += 3 }; if (s > bv) { bv = s; best = lag } }
            return 10 * kotlin.math.log10((er + 1e-20) / (el + 1e-20)) to best / 48.0 }
        val base = Params().also { it.fromJson(P.toJson()); it.huChip = P.huChip }
        val (db, ms) = meas(base)
        val tries = listOf<Pair<String, (Params) -> Unit>>(
            "поворот сцены" to { q -> q.hpRot = 0.0 },
            "сдвинутые динамики" to { q -> q.hpReset() },
            "уровни и задержки виртуальных динамиков" to { q -> for (c in q.hpCorners) { c.db = 0.0; c.lvl = 0.0; c.ms = 0.0; c.mute = false; c.inv = false; c.eq.fill(0.0); c.hp = 0.0; c.lp = 0.0; c.bb = 0.0; c.soft = 0.0; c.cOn = false; c.lOn = false } },
            "подгонка под слух (по уху)" to { q -> q.earOn = false },
            "сцена в наушниках" to { q -> q.sceneOn = false },
            "ширина и голос" to { q -> q.vcOn = false; q.widthOn = false })
        val out = ArrayList<Triple<String, Double, (Params) -> Unit>>()
        if (kotlin.math.abs(db) >= 0.5 || kotlin.math.abs(ms) >= 0.1) for ((name, f) in tries) { val q = Params().also { it.fromJson(P.toJson()); it.huChip = P.huChip }; f(q); val (d2, m2) = meas(q)
            if (kotlin.math.abs(d2) + kotlin.math.abs(m2) * 3 < (kotlin.math.abs(db) + kotlin.math.abs(ms) * 3) * 0.5) out.add(Triple(name, d2, f)) }
        return BalanceRes(db, ms, out) }
    fun MainActivity.balanceText(r: BalanceRes): String {
        val sb = StringBuilder(); sb.append(L.t("Движок приложения, твои настройки наушников:") + "\n")
        sb.append((if (kotlin.math.abs(r.db) < 0.05) L.t("Громкость ушей одинаковая") else L.t(if (r.db > 0) "Правое ухо громче на" else "Левое ухо громче на") + String.format(" %.1f ", kotlin.math.abs(r.db)) + L.t("дБ"))
            + "; " + (if (kotlin.math.abs(r.ms) < 0.01) L.t("по времени ровно") else L.t(if (r.ms > 0) "правое запаздывает на" else "левое запаздывает на") + String.format(" %.2f ", kotlin.math.abs(r.ms)) + L.t("мс")) + "\n")
        if (r.ok) { sb.append("\n" + L.t("✔ Баланс ровный: приложение звук в сторону не сдвигает.")); return sb.toString() }
        for ((name, d2, _) in r.causes) sb.append("\n" + L.t("⚠ Сдвигает:") + " " + L.t(name) + String.format(" (" + L.t("без этого") + " %+.1f " + L.t("дБ") + ")", d2))
        if (r.causes.isEmpty()) sb.append("\n" + L.t("Одной настройкой причину не найти: сдвиг складывается из нескольких."))
        return sb.toString() }
    fun MainActivity.balanceCheck(): String = balanceText(balanceMeasure())
    /** Подровнять уши в приложении: громкое ухо тише на d дБ (виртуальные динамики этой стороны). */
    fun MainActivity.trimEar(right: Boolean, d: Double) { val idx = if (right) listOf(1, 3) else listOf(0, 2); for (i in idx) P.hpCorners[i].db = (P.hpCorners[i].db - d).coerceIn(-20.0, 6.0); Engine.changed() }
    /** Окно итога: вопрос — по тому каналу, что реально отличается. */
    fun MainActivity.balanceSheet(r: BalanceRes) = openSheet(L.t("Баланс Л/П")) { u.col(0, 10).apply {
        val cc = u.card(); cc.addView(u.text(balanceText(r), 14, C.text)); addView(cc)
        val q = u.card(); val loudR = r.db > 0; val side = L.t(if (loudR) "правое" else "левое")
        if (r.ok) {
            q.addView(u.text(L.t("Какое ухо ты слышишь громче?"), 14, C.text, true))
            val br = u.flow(6)
            br.addView(u.btn("◀ " + L.t("Левое")) { earAdvice(false) }); br.addView(u.btn(L.t("Правое") + " ▶") { earAdvice(true) }); br.addView(u.btn("✔ " + L.t("Одинаково")) { closeSheet(); Tip.show(this@balanceSheet, L.t("Отлично — баланс в порядке")) })
            q.addView(br)
        } else if (r.causes.isNotEmpty()) { val (name, _, fix) = r.causes.first()
            q.addView(u.text(L.t("Громче") + " " + side + " " + L.t("ухо") + String.format(" (%.1f ", kotlin.math.abs(r.db)) + L.t("дБ") + "). " + L.t("Убрать причину:") + " «" + L.t(name) + "»?", 14, C.text, true))
            val br = u.flow(6)
            br.addView(u.btn("✔ " + L.t("Убрать"), true) { fix(P); Engine.changed(); closeSheet(); Tip.show(this@balanceSheet, L.t("Убрано:") + " " + L.t(name)); show() })
            br.addView(u.btn(L.t("Оставить — так задумано")) { closeSheet() })
            q.addView(br)
        } else {
            q.addView(u.text(L.t("Громче") + " " + side + " " + L.t("ухо") + String.format(" (%.1f ", kotlin.math.abs(r.db)) + L.t("дБ") + "). " + L.t("Подровнять — сделать его тише?"), 14, C.text, true))
            val br = u.flow(6)
            br.addView(u.btn("✔ " + L.t("Подровнять"), true) { trimEar(loudR, kotlin.math.abs(r.db)); closeSheet(); Tip.show(this@balanceSheet, L.t("Подровнял")); show() })
            br.addView(u.btn(L.t("Оставить")) { closeSheet() })
            q.addView(br) }
        addView(q) } }
    /** Приложение ровное, а ухо слышит перекос: что проверить именно для этой стороны + подровнять вручную. */
    fun MainActivity.earAdvice(right: Boolean) = openSheet(L.t(if (right) "Громче правое ухо" else "Громче левое ухо")) { u.col(0, 10).apply {
        val c = u.card(); val s = L.t(if (right) "правое" else "левое"); val o = L.t(if (right) "левое" else "правое")
        c.addView(u.text(L.t("В обработке оба уха одинаковые — перекос дальше по пути звука. Проверь по порядку:"), 14, C.text, true))
        c.addView(u.text("1. " + L.t("«Баланс звука» в настройках Android (Специальные возможности → Аудио): ползунок посередине?"), 13.5, C.text))
        c.addView(u.text("2. " + L.t("Поменяй наушники местами (левый — в правое ухо). Если громче стало") + " " + o + " — " + L.t("дело в наушниках; если по-прежнему") + " " + s + " — " + L.t("в телефоне, источнике или самом треке."), 13.5, C.text))
        c.addView(u.text("3. " + L.t("Bluetooth: отключи и подключи наушники заново — иногда громкость каналов «залипает»."), 13.5, C.text))
        val br = u.flow(6)
        br.addView(u.btn(L.t("Подровнять в приложении:") + " " + s + " −1 " + L.t("дБ")) { trimEar(right, 1.0); Tip.show(this@earAdvice, s + " −1 " + L.t("дБ")) })
        br.addView(u.btn(L.t("Готово")) { closeSheet(); show() })
        c.addView(br); addView(c) } }
    fun MainActivity.hpCard(): LinearLayout { val c = u.card(); c.addView(u.h("🎧 Под твои наушники"))
        c.addView(u.mut("Работает и без Shizuku и встроенного ADB: коррекция под модель, бережный лимитер и настройки каждого уха (ПЛ — левое, ПП — правое, ниже)."))
        c.addView(u.text(L.t("Коррекция под модель (AutoEQ):") + " " + (P.hpEqName.ifEmpty { L.t("нет") }), 13.5, C.text, true))
        if (P.hpEqName.isNotEmpty()) aeqDetails(c)
        val r = u.flow(6)
        r.addView(u.btn("🔎 Найти свои наушники", true) { autoEqSheet() })
        r.addView(u.btn("📄 Свой файл…") { runCatching { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/*").putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/*", "application/octet-stream")), RQ_AUTOEQ) } })
        if (P.hpEqName.isNotEmpty()) r.addView(u.btn("Убрать") { P.hpEq.fill(0.0); P.hpEqName = ""; P.hpEqF = ""; Engine.changed(); show() })
        c.addView(r)
        c.addView(u.btn("⚖ Проверить баланс Л/П") { Tip.show(this, L.t("Проверяю…")); Thread { val r = runCatching { balanceMeasure() }
            runOnUiThread { r.onSuccess { balanceSheet(it) }.onFailure { Tip.show(this, L.t("Проверка не удалась:") + " " + it.message, true) } } }.start() })
        c.addView(u.mut("Коррекция (AutoEQ) выравнивает АЧХ самих наушников. Эквалайзер с пресетами работает поверх неё — это уже подгонка под стиль и под тебя. База встроена: OPRA (июль 2026) и AutoEQ — почти 10 000 профилей, у многих моделей несколько вариантов от разных замеров. Новее — «🌐 Обновить из интернета» в поиске. Свой файл: GraphicEQ или ParametricEQ (.txt) с autoeq.app. Коррекция работает только в наушниках — в машине её нет."))
        val safe = P.lim.on && P.lim.preset == "hp"
        c.addView(u.switch("Бережно к ушам", safe, "Лимитер «Наушники»: без усиления, мягкие пики. Выключишь — вернётся прежний лимитер.") { v ->
            if (v) { uiPrefs().edit().putString("hpLimBak", P.toJson().toString()).apply(); P.lim.apply("hp") }
            else { val b = uiPrefs().getString("hpLimBak", null)
                if (b != null) runCatching { val q = Params(); q.fromJson(org.json.JSONObject(b)); q.lim.copyTo(P.lim) } else P.lim.apply("clean")
                uiPrefs().edit().remove("hpLimBak").apply() }
            Engine.changed(); show() })
        // кроссфид: подпись — строкой выше, четыре кнопки — в один ряд поровну (на узком телефоне не переносятся)
        c.addView(u.text(L.t("Кроссфид"), 13.5, C.mut))
        val xr = u.row(6, false)
        for ((k, t) in listOf(0 to "Выкл", 1 to "Мягкий", 2 to "Средний", 3 to "Сильный")) xr.addView(u.chip(t, P.xfeed == k) { P.xfeed = k; Engine.changed(); show() }.apply {
            setPadding(u.dp(4), paddingTop, u.dp(4), paddingBottom); gravity = android.view.Gravity.CENTER; maxLines = 1 }, u.lp(0, -2, 1f))
        c.addView(xr); c.addView(u.mut(L.t("Кроссфид: немного низа каждого канала — в другое ухо, как от колонок. Звук выходит «из головы», жёсткое стерео старых записей не режет слух. Голос по центру не меняется.")))
        return c }

    fun MainActivity.hpTab(): LinearLayout {
        val col = u.col(0, 12)
        col.addView(listenRow())
        col.addView(hpCard())
        btCard()?.let { col.addView(it) }
        if (!Skin.modern) col.addView(volCard())   // в новых темах громкость — в «Динамика → Громкость»
        val top = u.card()
        top.addView(u.h("🎧 Сцена в наушниках"))
        top.addView(u.mut("Песня разбирается по частотам, и каждая ставится в одно место вокруг головы — туда, где она стоит в миксе: гитара слева — к ПЛ, вокал — прямо, «воздух» и реверб — назад к ЗЛ/ЗП. В каждое ухо звук приходит один раз, с разницей по времени и «тенью головы» — снаружи головы, без эха и гребёнки, тембр не окрашивается."))
        val hv = HpView(this).apply { p = P; sel = hpSel }
        val wide = isWide()
        val hvH = minOf(u.dp(if (wide) 360 else 320), resources.displayMetrics.heightPixels - u.dp(160)).coerceAtLeast(u.dp(220))
        top.addView(hv, u.lp(-1, hvH))
        top.addView(u.mut("Тап по динамику — его канал ниже. Потяни динамик — встанет куда угодно: по кругу — направление, ближе к голове — громче, дальше — тише. Ползунки двигают пары симметрично."))
        if (P.hpMoved() || kotlin.math.abs(P.hpRot) > 0.5) top.addView(u.btn("↺ " + L.t("Вернуть динамики и поворот на место")) { P.hpReset(); P.hpRot = 0.0; Engine.changed(); show() })
        top.addView(u.mut("Крутить сцену — тяни пальцем по внешнему кольцу или поверни двумя пальцами. Двойной тап по голове — всё на место."))
        val sl = u.col(0, 6)
        fun sliders() { sl.removeAllViews()
            sl.addView(u.slider("Ширина переда", 10.0, 80.0, 1.0, P.hpFront, { "±${it.roundToInt()}°" }) { v, f -> P.hpFront = v; hv.invalidate(); eqApply(f) })
            sl.addView(u.slider("Тыл", 95.0, 170.0, 1.0, P.hpRear, { "±${it.roundToInt()}°" }) { v, f -> P.hpRear = v; hv.invalidate(); eqApply(f) })
            sl.addView(u.slider("Поворот сцены", -180.0, 180.0, 1.0, P.hpRot, { if (kotlin.math.abs(it) < 0.5) "прямо" else if (it > 0) "влево ${it.roundToInt()}°" else "вправо ${(-it).roundToInt()}°" }) { v, f -> P.hpRot = v; hv.invalidate(); eqApply(f) })
            sl.addView(u.slider("Пространство назад (реверб, «воздух»)", 0.0, 1.0, 0.05, P.aiDepth, { if (it < 0.02) "всё спереди" else "${(it * 100).roundToInt()} %" }) { v, f -> P.aiDepth = v; eqApply(f) })
            sl.addView(u.slider("Комната (звук снаружи головы)", 0.0, 1.0, 0.05, P.hpRoom, { if (it < 0.02) "выкл" else "${(it * 100).roundToInt()} %" }) { v, f -> P.hpRoom = v; eqApply(f) })
        }
        sliders(); top.addView(sl)
        hv.onMove = { fin -> eqApply(fin); if (fin) sliders() }
        val pr = u.row(8)
        for ((t, a) in listOf(Triple("Стандарт 4.0", 30.0, 110.0) to 0.25, Triple("Студия", 30.0, 110.0) to 0.2, Triple("Широко", 45.0, 120.0) to 0.3, Triple("Зал", 35.0, 140.0) to 0.6, Triple("Чисто (без комнаты)", 30.0, 120.0) to 0.0))
            pr.addView(run { val on = !P.hpMoved() && kotlin.math.abs(P.hpFront - t.second) < 0.5 && kotlin.math.abs(P.hpRear - t.third) < 0.5 && kotlin.math.abs(P.hpRoom - a) < 0.01
                u.chip(t.first, on) { areaPreset("hpscene", t.first, t.first, null, on, { q -> q.hpFront = t.second; q.hpRear = t.third; q.hpRoom = a; q.hpRot = 0.0; q.hpReset() },
                    { q -> val d = Params(); q.hpFront = d.hpFront; q.hpRear = d.hpRear; q.hpRoom = d.hpRoom; q.hpRot = d.hpRot; q.hpReset() }, quick = true) } })
        top.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(pr) })
        val sr = u.row(6); sr.addView(u.text("Соло:", 13.5, C.mut))
        sr.addView(u.chip("выкл", P.solo < 0) { P.solo = -1; Engine.changed(false); show() })
        for (i in 0..3) sr.addView(u.chip(arrayOf("ПЛ", "ПП", "ЗЛ", "ЗП")[i], P.solo == i) { P.solo = i; Engine.changed(false); show() })
        top.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(sr) })
        col.addView(gate(top, "hp", live = true))
        val vc = u.card(color = C.card2)
        vc.addView(u.switch("🎤 Голос и ширина", P.vcOn, "Голос (общее в Л и П) отдельной ручкой и ширина сцены — расширение звука в наушниках.") { P.vcOn = it; Engine.changed(); show() })
        vcPresets(vc)
        if (P.vcOn) {
            vc.addView(u.slider("Голос (центр)", -12.0, 12.0, 0.5, P.midDb, { if (kotlin.math.abs(it) < 0.05) "как есть" else String.format("%+.1f дБ", it) }) { v, f -> P.midDb = v; eqApply(f) })
            vc.addView(u.slider("Ширина сцены", 0.0, 2.0, 0.05, P.width, { if (it < 0.02) "моно" else "${(it * 100).roundToInt()} %" }) { v, f -> P.width = v; eqApply(f) })
        }
        col.addView(gate(vc, "hp"))
        // канал наушников: свои уровень, фаза, фильтры, EQ, буст, динамика
        val panel = u.col(0, 10)
        fun fill() {
            panel.removeAllViews(); val cr = P.hpCorners[hpSel]
            val pc = u.card(); pc.addView(u.text(arrayOf("Перед левый", "Перед правый", "Зад левый", "Зад правый")[hpSel] + " · " + L.t("наушники"), 16, C.corner[hpSel], true))
            val chs = u.row(6); for (i in 0..3) chs.addView(u.chip(arrayOf("ПЛ", "ПП", "ЗЛ", "ЗП")[i], hpSel == i) { hpSel = i; hv.sel = i; hv.invalidate(); fill() })
            pc.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chs) })
            pc.addView(u.slider("Уровень", -24.0, 6.0, 0.5, cr.db, { String.format("%+.1f дБ", it) }) { v, f -> cr.db = v; eqApply(f) })
            val r = u.row(8)
            r.addView(u.chip(if (cr.mute) "Канал выключен" else "Канал играет", !cr.mute) { cr.mute = !cr.mute; Engine.changed(); hv.invalidate(); fill() })
            r.addView(u.btn("🔊 Тест") { Engine.testCorner(hpSel) }); r.addView(u.btn("■") { Procs.corner(-1); Engine.player?.stop() })
            pc.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(r) })
            val sel = ChPresets.selected(cr); val cpr = u.row(6)
            for (p in ChPresets.all.filter { it.id in setOf("flat", "voice", "bass", "nohum", "fill") }) cpr.addView(u.chip(p.title, if (p.id == "flat") sel.isEmpty() && ChPresets.match(cr) == "flat" else p.id in sel) { ChPresets.toggle(cr, p.id); Engine.changed(); fill() })
            pc.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(cpr) })
            pc.addView(u.btn("Этот канал — на все 4 (уровень, фильтры, EQ, буст, динамика)") { for (c in P.hpCorners) if (c !== cr) cr.copyTo(c); Engine.changed(); hv.invalidate(); fill()
                Tip.show(this, L.t("Готово: настройки этого канала скопированы на все 4.")) })
            if (hpSel >= 2) pc.addView(u.mut("Задние каналы в наушниках — это «воздух» песни своей стороны (эхо зала, широкие звуки) и половина её баса. Их настройки меняют именно эту часть. Проверить: «Соло» этого канала."))
            else pc.addView(u.mut("Канал обрабатывает только свою сторону песни: ПЛ — левую, ПП — правую, как настоящие динамики. Голос есть в обеих — чтобы изменить его целиком, настрой оба передних канала."))
            panel.addView(gate(pc, "chmain", hpSel))
            val fc = u.card(); fc.addView(u.text("Фильтры канала", 14, C.text, true))
            fc.addView(u.slider("ФВЧ (срез низа)", 0.0, 500.0, 5.0, cr.hp, { if (it <= 0) "выкл" else "${it.toInt()} Гц" }) { v, f -> cr.hp = v; eqApply(f) })
            val hs = u.row(6); for ((s2, st) in SLOPES) hs.addView(u.chip(st, cr.hpSl == s2) { cr.hpSl = s2; slopeTip(s2); Engine.changed(); fill() }); fc.addView(hs)
            fc.addView(u.slider("ФНЧ (срез верха)", 0.0, 20000.0, 50.0, cr.lp, { if (it <= 0) "выкл" else "${it.toInt()} Гц" }) { v, f -> cr.lp = v; eqApply(f) })
            val ls = u.row(6); for ((s2, st) in SLOPES) ls.addView(u.chip(st, cr.lpSl == s2) { cr.lpSl = s2; slopeTip(s2); Engine.changed(); fill() }); fc.addView(ls)
            panel.addView(gate(fc, "chflt", hpSel))
            val ec = u.card(); ec.addView(u.text("Эквалайзер канала (10 полос)", 14, C.text, true))
            for (k in 0 until 10) ec.addView(u.slider("${k + 1} · ${if (OCT10[k] >= 1000) "${(OCT10[k] / 1000).toInt()} кГц" else "${OCT10[k]} Гц"}", -12.0, 12.0, 0.5, cr.eq[k], { String.format("%+.1f дБ", it) }) { v, f -> cr.eq[k] = v; eqApply(f) })
            ec.addView(u.btn("↺ Сбросить EQ канала") { cr.eq.fill(0.0); Engine.changed(); fill() })
            panel.addView(gate(ec, "cheq", hpSel))
            val bc2 = u.card(); bc2.addView(u.text("Буст баса канала", 14, C.text, true))
            bc2.addView(u.slider("Подъём", -6.0, 12.0, 0.5, cr.bb, { if (kotlin.math.abs(it) < 0.05) "выкл" else String.format("%+.1f дБ", it) }) { v, f -> cr.bb = v; eqApply(f) })
            bc2.addView(u.slider("Ниже частоты", 30.0, 200.0, 5.0, cr.bbHz, { "${it.toInt()} Гц" }) { v, f -> cr.bbHz = v; eqApply(f) })
            panel.addView(gate(bc2, "cheq", hpSel))
            panel.addView(dynCard(cr) { fill() }.let { if (it is LinearLayout) gate(it, "chdyn", hpSel) else it })
        }
        hv.onSel = { i -> hpSel = i; fill() }
        fill(); col.addView(panel)
        // подгонка под слух — не на виду: свёрнута, открывается кнопкой
        col.addView(u.card(color = C.card2).apply { addView(u.text(L.t("🦻 Подгонка под слух") + (if (P.earOn) " · " + L.t("включена") else ""), 14, C.text, true))
            addView(u.mut(L.t("По желанию: короткий тест тонами для каждого уха — и свой эквалайзер на левое и правое ухо.")))
            addView(u.btn("Открыть подгонку…") { openSheet(L.t("Подгонка под слух")) { hearSheet() } }) })
        return col
    }

    /** Наушники по Bluetooth: у кодека свои ограничения (пики у 0 дБ хрипят, верх выше ~16 кГц почти не передаётся) и свои плюсы (низ — лучше любой машины). */
    fun MainActivity.btCard(): LinearLayout? { val t = runCatching { Out.realOutput(this)?.type }.getOrNull() ?: return null
        val bt = t == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || (android.os.Build.VERSION.SDK_INT >= 31 && (t == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET || t == android.media.AudioDeviceInfo.TYPE_BLE_SPEAKER))
        if (!bt) return null
        val c = u.card(); c.addView(u.h("🔵 Наушники по Bluetooth"))
        c.addView(u.mut(L.t("Кодек Bluetooth (SBC, AAC, LDAC) сжимает звук: пики у самого 0 дБ хрипят, верх выше ~16 кГц почти не доходит. Зато самый низ наушники играют лучше любых колонок. Лимитер наушников держит пики с запасом и между сэмплами — кодек не перегружается.")))
        c.addView(u.btn("🔵 " + L.t("Пресет «Bluetooth без перегруза»")) { tapAi("hp_bt") })
        c.addView(u.mut("Шипящие и тарелки «шуршат», будто пищалка подыхает — это кодек не успевает за поднятым верхом (и шумодав наушников его подчёркивает). Поможет антишипение и верх без лишних подъёмов."))
        deEssRows(c)
        return c }
