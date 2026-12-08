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

// «4 канала»: проверка способов вывода 4 каналов на магнитоле.
// Функции экрана — расширения MainActivity (состояние экрана — в MainActivity.kt).

    /** Вердикт одной строкой: подходит ли это устройство для 4 настоящих каналов (1 — да, 2 — надо проверить, 3 — нет). */
    fun MainActivity.quadVerdict(): Pair<String, Int> {
        val okWay = Out.ways.firstOrNull { P.quadRes.optString(it.id) == "ok" }
        if (okWay != null) return "✔ Подходит: 4 канала работают (проверено на слух, способ «${L.t(okWay.name)}»)." to 1
        val c = quadClaims(); val can = Out.ways.filter { c[it.id]?.opens != false }
        if (can.isNotEmpty() && can.all { P.quadRes.optString(it.id).isNotEmpty() }) return "✖ Не подходит: проверены все способы — магнитола отдаёт приложениям только 2 канала. Используй «4 динамика в 2 проводах»." to 3
        val t = Out.realOutput(this)?.type
        if (t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || t == AudioDeviceInfo.TYPE_WIRED_HEADSET || t == AudioDeviceInfo.TYPE_BLE_HEADSET)
            return "Сейчас звук идёт в телефон, наушники или Bluetooth — это всегда 2 канала. Для 4 каналов приложение должно стоять на самой магнитоле." to 3
        return when {
            c.values.any { it.opens && (it.hal || it.direct) } -> "Скорее всего подходит: магнитола сама заявляет многоканальный выход. Точно скажет проверка на слух (1 минута)." to 2
            c.values.any { it.opens && it.device } -> "Возможно подходит: выход сообщает больше 2 каналов. Точно скажет проверка на слух (1 минута)." to 2
            c.values.none { it.opens } -> "✖ Скорее всего не подходит: магнитола не открывает ни один многоканальный способ." to 3
            else -> "Неизвестно: магнитола заявляет только 2 канала, но прошивки часто говорят неправду. Точно скажет проверка на слух (1 минута)." to 2 }
    }
    /** Что магнитола заявляет про каждый способ (проверка без звука; считается один раз). */
    fun MainActivity.quadClaims(): Map<String, Out.Claim> = quadCl ?: Out.ways.associate { it.id to runCatching { Out.claim(this, it) }.getOrElse { e -> Out.Claim(false, false, false, true, "") } }.also { quadCl = it }
    /** Порядок перебора: сначала способы, которые магнитола заявляет сама, в конце — те, что она не открывает. */
    fun MainActivity.quadOrder(): List<Out.Way> { val c = quadClaims(); return Out.ways.sortedBy { w -> val x = c[w.id]; if (x == null) 1 else if (!x.opens) 3 else if (x.hal || x.direct) 0 else if (x.device) 1 else 2 } }
    /** Пульт: проверка 4 каналов идёт на самой магнитоле (шум из каждого динамика, ответ на слух) — здесь её итог и выбор выхода. */
    fun MainActivity.quadRemote(): LinearLayout { val col = u.col(0, 12); val c = u.card(); c.addView(u.h("4 настоящих канала"))
        val (t, k) = Dev.quadVerdict() ?: ("" to 2); c.addView(u.note(t, k))
        val ok = Dev.quadOkId()?.let { id -> Out.ways.firstOrNull { it.id == id } }
        val r = u.flow(6)
        if (ok != null) { r.addView(u.chip("4 выхода Android", P.outCh == 4 && !P.huDelay) { Remote.cmd(this, "out", "4") }); r.addView(u.chip("2 канала", P.outCh != 4 && !P.huDelay) { Remote.cmd(this, "out", "2") }) }
        r.addView(u.btn("▶ " + L.t("Открыть проверку на магнитоле")) { Remote.cmd(this, "quadTest"); Tip.show(this, L.t("Проверка — на экране магнитолы: шум должен идти только из того динамика, который назван."), true) })
        c.addView(r); c.addView(u.mut("Проверка 4 каналов идёт на самой магнитоле: она играет шум в каждый динамик, а ты отвечаешь, откуда он слышен. Итог приходит сюда сам."))
        col.addView(c); return col }
    fun MainActivity.quadUse(id: String?) { if (Remote.isClient()) { Remote.cmd(this, "out", if (id == null) "2" else "4"); return }; HuCtl.quadUse(id) }
    /**
     * «4 канала»: настоящие перед и тыл по отдельности — как DSP в магнитоле. Магнитолы принимают 4 канала по-разному,
     * поэтому здесь все способы и проверка каждого на слух: шум должен идти ТОЛЬКО из заднего левого динамика.
     */
    fun MainActivity.quadTab(): LinearLayout {
        if (Remote.isClient()) return quadRemote()
        val col = u.col(0, 12); val mc = Out.maxChannels(this); val dev = Out.realOutput(this)
        if (P.hp()) { val n = u.card(); n.addView(u.h("🎧 Сейчас — наушники")); n.addView(u.mut("4 выхода нужны только в машине. В наушниках 4 виртуальных динамика стоят вокруг головы — «Сцена». Выбери «Автомобиль», и вернутся твои настройки машины, включая 4 канала."))
            n.addView(u.btn("🚗 Слушаю в машине", true) { goListen("car"); show() }); col.addView(n); return col }
        val head = u.card(); head.addView(u.h("4 настоящих канала"))
        head.addView(u.text("Каждый из 4 динамиков получает свой сигнал: своя задержка, уровень, EQ, компрессор и лимитер — как в магнитоле с DSP.", 13.5, C.text))
        head.addView(u.mut("Работает, когда приложение стоит на самой магнитоле и она отдаёт 4 выхода. С телефона по Bluetooth идут только 2 канала — там выбирай «4 динамика в 2 проводах» во вкладке «Задержки и сцена»."))
        val now = Out.way()
        head.addView(u.note(when {
            P.outCh != 4 -> "Сейчас: 2 канала (4 канала выключены)."
            Out.lastErr.isNotEmpty() -> "Способ «${L.t(now.name)}» магнитола не открыла — звук идёт в 2 канала. Попробуй другой способ."
            P.quadRes.optString(now.id) == "ok" -> "Сейчас: 4 канала, способ «${L.t(now.name)}» — проверен на слух."
            else -> "Сейчас: 4 канала, способ «${L.t(now.name)}» — ещё не проверен. Нажми «Проверить»." }, if (P.outCh == 4 && Out.lastErr.isEmpty() && P.quadRes.optString(now.id) == "ok") 1 else 2))
        head.addView(u.kv("Выход", (dev?.productName?.toString() ?: "?") + " · " + L.t(if (mc > 0) "сообщает каналов: $mc" else "число каналов не сообщает")))
        head.addView(u.mut("Сколько каналов сообщает выход — только подсказка: прошивки магнитол часто говорят «2», а играют 4, и наоборот. Верить можно только проверке на слух."))
        col.addView(head)
        // идёт проверка способа
        if (quadTry.isNotEmpty()) {
            val w = Out.ways.first { it.id == quadTry }; val t = u.card(color = C.card2)
            t.addView(u.h("Проверка: " + L.t(w.name)))
            if (Out.lastErr.isNotEmpty()) t.addView(u.note("Магнитола не открыла этот способ. Жми «Дальше».", 3))
            else t.addView(u.text("Сейчас шум должен идти ТОЛЬКО из заднего левого динамика. Что слышно?", 14, C.text, true))
            fun res(r: String) { P.quadRes.put(w.id, r); Procs.corner(-1); Engine.player?.stop()
                if (r == "ok") { quadTry = ""; Engine.changed(); Tip.show(this, L.t("Готово: 4 канала работают. Способ запомнен."), true); show(); return }
                val ord = quadOrder(); val next = ord.getOrNull(ord.indexOfFirst { it.id == w.id } + 1)
                if (next == null) { quadTry = ""; quadUse(null); Tip.show(this, L.t("Ни один способ не подошёл — эта магнитола отдаёт приложениям только 2 канала."), true); show() }
                else { quadTry = next.id; quadUse(next.id); h.postDelayed({ Engine.testCorner(2); show() }, 900); show() } }
            val br = u.row(8)
            if (Out.lastErr.isEmpty()) {
                br.addView(u.btn("✔ Только сзади слева", true) { res("ok") })
                br.addView(u.btn("И спереди, и сзади") { res("mix") })
                br.addView(u.btn("Не тот динамик / тишина") { res("none") })
            } else br.addView(u.btn("Дальше", true) { res("err") })
            br.addView(u.btn("■ Стоп") { quadTry = ""; Procs.corner(-1); Engine.player?.stop(); show() })
            t.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(br) })
            col.addView(t)
        } else {
            val a = u.card(); val r = u.row(8)
            r.addView(u.btn("▶ Найти рабочий способ (проверка по очереди)", true) { val f = quadOrder()[0]; quadTry = f.id; quadUse(f.id); h.postDelayed({ Engine.testCorner(2); show() }, 900); show() })
            r.addView(u.btn("📄 Что сообщает магнитола") { val t = runCatching { Probe.report(HeadUnit, this) }.getOrElse { "$it" }
                AppAlert(this).setTitle(L.t("Выходы звука магнитолы")).setMessage(L.t(t)).setPositiveButton("OK", null)
                    .setNeutralButton(L.t("Копировать")) { _, _ -> getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("DSP", t)); Tip.show(this, L.t("Скопировано — отправь автору (Instagram в «О программе»)")) }.show() })
            if (P.outCh == 4) r.addView(u.btn("Выключить 4 канала") { quadUse(null); show() })
            a.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(r) })
            a.addView(u.mut("Приложение по очереди включает каждый способ и играет шум в задний левый канал. Ты отвечаешь, откуда он слышен. Первый способ, где шум только сзади слева, запоминается."))
            col.addView(a)
        }
        // все способы — можно выбрать и проверить любой вручную
        val lst = u.card(); lst.addView(u.h("Все способы"))
        lst.addView(u.mut("Пометки справа от названия — что удалось узнать без звука: «плата» — способ заявлен звуковой платой магнитолы, «выход» — устройством вывода, «прямой» — есть путь без смешивания, «не открывается» — магнитола его отвергла."))
        for (w in quadOrder()) {
            val rs = P.quadRes.optString(w.id); val on = P.outCh == 4 && P.quadWay == w.id; val cl = quadClaims()[w.id]
            val row = u.row(8)
            val tx = u.col(0, 1); tx.addView(u.text((if (on) "● " else "") + L.t(w.name), 14, if (on) C.acc else C.text, true)); tx.addView(u.text(w.about, 12.5, C.mut))
            if (cl != null) tx.addView(u.text(L.t("Магнитола:") + " " + (listOfNotNull(if (cl.hal) L.t("плата") + " ✔" else null, if (cl.device) L.t("выход") + " ✔" else null, if (cl.direct) L.t("прямой") + " ✔" else null, if (!cl.opens) L.t("не открывается") else null).ifEmpty { listOf(L.t("не заявляет")) }).joinToString(" · "), 12, if (!cl.opens) C.red else if (cl.any) C.grn else C.mut))
            if (isWide()) row.addView(tx, u.lp(0, -2, 1f)) else lst.addView(tx)
            row.addView(u.pill(when (rs) { "ok" -> "✔ работает"; "mix" -> "смешивает"; "none" -> "не то"; "err" -> "не открылся"; else -> "не проверен" }, when (rs) { "ok" -> 1; "" -> 0; else -> 3 }))
            row.addView(u.btn(if (on) "🔊 Проверить" else "Включить") { if (!on) quadUse(w.id); quadTry = w.id; h.postDelayed({ Engine.testCorner(2); show() }, if (on) 50 else 900); show() })
            lst.addView(row)
        }
        col.addView(lst)
        if (P.outCh == 4 && quadTry.isEmpty()) {
            val tc = u.card(); tc.addView(u.h("Проверка всех углов")); val tr = u.row(8); val nm = arrayOf("ПЛ", "ПП", "ЗЛ", "ЗП")
            for (i in 0..3) tr.addView(u.btn("🔊 ${nm[i]}") { Engine.testCorner(i) }); tr.addView(u.btn("■ Стоп") { Procs.corner(-1); Engine.player?.stop() })
            tc.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tr) })
            tc.addView(u.mut("Каждая кнопка — шум только из своего динамика. Задержки, уровни и обработка каждого канала — во вкладке «Задержки и сцена»."))
            col.addView(tc)
        }
        return col
    }

