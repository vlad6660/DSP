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

// «Сцена подробно»: режим, задержки и каналы, проверка каналов, калибровка.
// Функции экрана — расширения MainActivity (состояние экрана — в MainActivity.kt).

    fun MainActivity.sceneTab(): LinearLayout {
        if (P.hp()) return hpTab()
        val col = u.col(0, 12)
        col.addView(listenRow())
        run { val qr = u.row(8)
            qr.addView(u.btn("🎚 Эквалайзер — окном") { openSheet(L.t("Эквалайзер")) { withListen(eqBody("eqS")) } })
            qr.addView(u.btn("🎛 Тембр") { openSheet(L.t("Тембр")) { u.col(0, 10).apply { if (!P.toneOn) P.toneOn = true; addView(toneCard()) } } })
            col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(qr) }) }
        val (msg, kind) = matrixStatus(); val stNote = u.note(msg, kind); col.addView(stNote)
        // «всё работает» — это пояснение: без пояснений строка не занимает место, предупреждения видны всегда
        if (kind == 1 && !Ui.hints) stNote.visibility = View.GONE
        if (P.sceneOn && (P.mode == Mode.MATRIX) && !Dev.proj) col.addView(u.btn("Разрешить перехват звука", true) { askProjection() })
        // уровни петли: что поймали → что отдаём → куда (строка есть только пока петля работает); управление петлёй — в «Настройках»
        val lv = u.mut(""); lv.visibility = View.GONE; col.addView(lv)
        if (P.loopy() && (P.submixBad || P.loopBad)) col.addView(u.note("Петля на этом устройстве не дала звука — открой «Настройки» → «Петля захвата».", 2))
        // громкость DSP — в «Динамика → Громкость» (в новых темах); в старых — здесь
        if (!Skin.modern) col.addView(volCard())
        val top = u.card()
        top.addView(u.switch("Задержки делает приложение", P.sceneOn, "Выключи, если задержки уже выставлены в магнитоле — иначе они сложатся") { P.sceneOn = it; Engine.changed(); Engine.route(); show() })
        // выход: 2 канала (Bluetooth) или 4 настоящих (магнитола)
        val mc = Out.maxChannels(this)
        // один ряд режимов: «Как DSP» на 2 или 4 канала и две матрицы (4 угла через 2 канала)
        fun two(m4: Boolean, kind: String) { leaveHu(); val wasQ = P.outCh == 4; P.outCh = 2; Out.quadActive = false; P.matrix4 = m4; if (m4) { P.matrixKind = kind; if (kind != "classic") P.matrixPos = "fixed" }; Engine.changed(); if (wasQ) Engine.restartOutputs(); show() }
        top.addView(modeRow(listen = false))
        // задержки матрицы: на провод (как DSP, без гребёнки) или у каждого угла — только для магнитол с декодером
        if (!P.hp() && P.outCh != 4 && P.matrix4 && !P.huDelay) { val md = u.flow(6)
            md.addView(u.chip("Задержки: на провод Л/П", P.matrixDelay != "corner") { P.matrixDelay = "wire"; Engine.changed(); show() })
            md.addView(u.chip("Задержки: у каждого из 4 углов", P.matrixDelay == "corner") { P.matrixDelay = "corner"; Engine.changed(); show()
                Tip.show(this, L.t("У каждого угла своя задержка. Работает чисто, только если магнитола сама отделяет тыл (сурраунд-декодер); без него перед и тыл сложатся с провалами по частотам."), true) })
            top.addView(md) }
        if (P.huDelay) chipRowTo(top)
        top.addView(aiCard())
        // динамик телефона / наушники: левый и правый рядом — противофаза матрицы и AI гасится в воздухе, звук «из бочки»
        run {
            val t = Out.realOutput(this)?.type
            if ((P.matrix4 || P.ai) && (t == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER || t == android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES || t == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)) {
                top.addView(u.note("Сейчас звук идёт в " + (if (t == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) "динамик телефона" else "наушники") + ": матрица и «Пресет AI» кладут тыл в левый и правый канал в противофазе. Когда левый и правый динамики рядом (телефон) или прямо в ушах, это звучит глухо и «из бочки». Они для машины. Здесь лучше «Как DSP · 2 канала» без AI, а для наушников — режим «🎧 Наушники».", 2))
                top.addView(u.btn("Как для телефона: «Как DSP · 2 канала», AI выкл") { P.matrix4 = false; P.ai = false; Engine.changed(); show() })
            }
            // слушаешь в наушниках, а режим автомобильный: одна кнопка — и сцена строится для ушей
            if (t == android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES || t == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET || t == android.media.AudioDeviceInfo.TYPE_USB_HEADSET || t == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET || t == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
                top.addView(u.btn(if (t == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) "🎧 Это наушники? Включить режим «Наушники»" else "🎧 Подключены наушники — включить режим «Наушники»", true) { goListen("hp"); show() })
        }
        // фильтры каналов (часто приходят пресетом с сайта) срезают низ у передних — без саба это и есть «нет баса»
        run {
            val hf = (0..1).filter { P.corners[it].hp > 45 }
            if (hf.isNotEmpty() && !P.hp()) {
                top.addView(u.note("Срез низа на передних: " + hf.joinToString(", ") { "${arrayOf("ПЛ", "ПП")[it]} ФВЧ ${P.corners[it].hp.roundToInt()} Гц ${P.corners[it].hpSl} дБ/окт" } + ". Если саба нет или он слабый — это и есть «мало баса»: низ ниже этой частоты не играет нигде.", 2))
                top.addView(u.btn("Вернуть бас передним (убрать ФВЧ ПЛ/ПП)") {
                    hpfUndo = doubleArrayOf(P.corners[0].hp, P.corners[1].hp); for (i in 0..1) P.corners[i].hp = 0.0; Engine.changed()
                    Tip.show(this, L.t("Срез низа у передних убран — бас вернулся")); show() })
            } else if (!P.hp()) hpfUndo?.takeIf { P.corners[0].hp == 0.0 && P.corners[1].hp == 0.0 }?.let { old ->
                // кнопка сработала: не исчезаем молча — говорим, что сделано, и даём вернуть как было
                top.addView(u.note(L.t("✓ Срез низа у передних убран — они снова играют бас.") + " " + L.t("Было:") + " " + (0..1).filter { old[it] > 0 }.joinToString(", ") { L.t(arrayOf("ПЛ", "ПП")[it]) + " " + old[it].roundToInt() + " " + L.t("Гц") }, 1))
                top.addView(u.btn("↩ Вернуть срез, как было") { for (i in 0..1) P.corners[i].hp = old[i]; hpfUndo = null; Engine.changed(); show() })
            }
        }
        if (P.outCh == 4) {
            top.addView(u.slider("Фейдер  зад ↔ перед", -1.0, 1.0, 0.05, P.fader, { if (kotlin.math.abs(it) < 0.025) "ровно" else if (it > 0) "перед +${(it * 100).roundToInt()}" else "зад +${(-it * 100).roundToInt()}" }) { v, f -> P.fader = v; eqApply(f) })
            top.addView(u.note("Как DSP · 4 канала: каждый угол — свой динамик со своей задержкой, как в DSP магнитолы. Без матрицы и без гребёнки. " +
                (if (mc >= 4) "Выход сообщает до $mc каналов — должно работать." else if (mc > 0) "Выход сообщает только $mc канала — Android смешает 4 обратно в 2. Проверь тестом «где играет»: если ЗЛ слышно спереди — вернись на 2 канала." else "Выход не сообщает число каналов — проверь тестом «где играет» ниже."), if (mc >= 4) 1 else 2))
        } else {
            top.addView(u.mut(when {
                !P.matrix4 -> "Как DSP · 2 канала: левый и правый каналы — каждый одной копией сигнала со своей задержкой, уровнем, фазой и фильтрами (берутся ПЛ и ПП). Ничего не подмешивается — эха и гребёнки нет. Тыл магнитола делает сама (фейдер)."
                P.matrixKind == "classic" -> "Классическая матрица (как было, эффект): тыл — полный сигнал своей стороны со сдвигом фазы 90°. Замер: голос и всё, что по центру, приходит в левый и правый провод с разницей фаз 87° — в машине без декодера звук «плывёт», центр глуше, бас слабее. Для обычной магнитолы лучше «4 динамика в 2 проводах»."
                P.matrixPos == "fixed" -> "Четыре динамика в двух проводах: в каждый провод идёт смесь передней и задней копии своей стороны — в фазе и с одной задержкой, без противофазы и гребёнки. У каждой копии свои уровень, EQ, фильтры, компрессор и лимитер. Фейдер переводит звук между копиями без потери громкости. Динамики одной стороны всё равно играют один провод: это управление тембром и уровнем, а не раздельные каналы."
                else -> "Мягкая матрица: в тыл идёт только «пространство» (разница Л и П) — голос и центр остаются спереди и не глохнут. Громкость сторон выравнивается сама."
            }))
            if (P.matrix4) {
                val virt = P.matrixKind != "classic" && P.matrixPos == "fixed"   // смесь: одна задержка на провод, выбора источников и задержек нет
                if (!virt) {
                val mp = u.row(8); mp.addView(u.text("Источники:", 13.5, C.mut))
                mp.addView(u.chip("Фиксированные углы", P.matrixPos == "fixed") { P.matrixPos = "fixed"; Engine.changed(); show() })
                mp.addView(u.chip("По расположению в машине", P.matrixPos == "car") { P.matrixPos = "car"; Engine.changed(); show() })
                mp.addView(u.chip("🎯 Подстроены по слуху", P.matrixPos == "cal") { P.matrixPos = "cal"; Engine.changed(); show() })
                top.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(mp) })
                }
                if (!virt) {
                val md = u.row(8); md.addView(u.text("Задержки:", 13.5, C.mut))
                md.addView(u.chip("Как DSP — на провод Л/П", P.matrixDelay != "corner") { P.matrixDelay = "wire"; Engine.changed(); show() })
                md.addView(u.chip("Свои у каждого угла (эффект)", P.matrixDelay == "corner") { P.matrixDelay = "corner"; Engine.changed(); show() })
                top.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(md) })
                top.addView(u.mut(if (P.matrixDelay != "corner") "Как DSP: левый провод — с задержкой ПЛ, правый — с задержкой ПП. Тыл матрицы кладётся в тот же провод без своей задержки, поэтому ничто не складывается само с собой: гребёнки и эха нет (замер: АЧХ ровная, 0,0 дБ). У тыла остаются свой уровень, EQ, фильтры, фейдер."
                    else "Свои задержки углов: тыл в том же проводе, но позже переда. По двум проводам это гребёнка — звук глуше, у сведённых в сторону звуков провалы до 10 дБ. Только как эффект «объёма»."))
                }
                if (P.matrixPos == "car") {
                    val az = (0..3).map { k -> val dx = -(P.spk[k][0] - P.head[0]); val dz = -(P.spk[k][2] - P.head[2]); Math.toDegrees(kotlin.math.atan2(dx, dz)).roundToInt() }
                    // переводим по частям и отдаём готовым (Spanned — без повторного перевода: углы со знаками словарь портил)
                    top.addView(u.mut(android.text.SpannableString(L.t("Каждый угол звучит из направления своего динамика — как он стоит в машине на сайте, от места слушателя (🎧 на схеме):") + " " +
                        (0..3).joinToString(", ") { L.t(chShort[it]) + " ${az[it]}°" } + " " + L.t("(0° — прямо, + влево).") + " " + L.t("Пересадишь слушателя — источники сдвинутся."))))
                }
                if (P.matrixPos == "cal") top.addView(calCard())
                top.addView(u.slider(if (virt) "Доля тыла в проводе" else "Развязка перед/зад", 0.0, 1.0, 0.05, P.separation, { "${(it * 100).roundToInt()} %" }) { v, f -> P.separation = v; eqApply(f) })
                top.addView(u.slider("Фейдер  зад ↔ перед", -1.0, 1.0, 0.05, P.fader, { if (kotlin.math.abs(it) < 0.025) "ровно" else if (it > 0) "перед +${(it * 100).roundToInt()}" else "зад +${(-it * 100).roundToInt()}" }) { v, f -> P.fader = v; eqApply(f) })
                val dL = kotlin.math.abs(P.corners[0].ms - P.corners[2].ms); val dR = kotlin.math.abs(P.corners[1].ms - P.corners[3].ms); val d = maxOf(dL, dR)
                if (d > 0.25 && P.matrixDelay == "corner" && !virt) top.addView(u.note(L.t("Перед и тыл одной стороны отличаются на ${String.format("%.2f", d)} мс — в двух каналах это гребёнка: провал около ${(500 / d).roundToInt()} Гц и дальше через ${(1000 / d).roundToInt()} Гц" +
                    (if (d > 15) ", на слух — эхо." else ", на слух — глуховато.")) + L.t(if (P.matrixKind == "classic") " Мягкая матрица или «Как DSP» это убирают." else " В мягкой матрице это касается только «пространства», голос чистый.").let { " " + it }, if (P.matrixKind == "classic" || d > 15) 2 else 1))
            }
        }
        if (!P.rearDelays() && (0..3).all { P.spkOk[it] }) {
            top.addView(u.text("Сторону выравнивать по:", 13.5, C.mut))
            val sr = u.flow(6); for ((k, t) in listOf("front" to "Переднему динамику", "mid" to "Середине", "rear" to "Заднему динамику")) sr.addView(u.chip(t, P.sideRef == k) { P.sideRef = k; Engine.changed(); show() }); top.addView(sr)
            val a = P.sideAdjMs(); top.addView(u.mut(L.t("Два канала на четыре динамика: перед и зад одной стороны получают один сигнал, задержка у стороны одна. Выбери, до какого динамика её считать: спереди играет громче — по переднему, сзади (овалы, саб) — по заднему, поровну — по середине.") + (if (P.sideRef != "front") " " + L.t("Сейчас добавка: Л") + " " + String.format("%+.2f", a[0]).replace('.', ',') + ", " + L.t("П") + " " + String.format("%+.2f", a[1]).replace('.', ',') + " " + L.t("мс") + "." else "")))
        }
        top.addView(u.switch("Ровная громкость сцены", P.levelComp, "Задержки и матрица не меняют громкость Л и П: движок сам сравнивает с вариантом без задержек и выравнивает. Твои уровни, фейдер и пресеты не трогает.") { P.levelComp = it; Engine.changed(); show() })
        if (P.outCh != 4) {
            top.addView(u.switch("Бас вне сцены", P.bassHz > 0, "Ниже раздела бас идёт в оба канала с ОДНОЙ задержкой и не попадает в тыл матрицы. Саб магнитолы (сумма Л+П) не гаснет, куда ни пересади слушателя. Как отдельная задержка саба в DSP.") { P.bassHz = if (it) 100.0 else 0.0; Engine.changed(); show() })
            if (P.bassHz > 0) top.addView(u.slider("Раздел баса", 60.0, 200.0, 10.0, P.bassHz, { "${it.roundToInt()} Гц" }) { v, f -> P.bassHz = v; eqApply(f) })
        }
        top.addView(u.mut("Тап по динамику на схеме — его канал: задержка, уровень, фаза, ФВЧ/ФНЧ и свой эквалайзер. Цифры задержек приходят с сайта (вкладка «Задержки»)."))
        col.addView(top)
        suggestCard()?.let { col.addView(it) }   // предложения по машине с сайта — сразу под режимом
        val wide = isWide()
        val mid = if (wide) u.row(12, false) else u.col(0, 12)
        val sv = SceneView(this).apply { p = P; sel = selCorner }
        if (!P.hp()) col.addView(channelsCard())
        val src = u.card(); src.addView(u.text("Откуда задержки", 14, C.text, true))
        val srcRow = u.row(6)
        fun srcChips() { srcRow.removeAllViews()
            for ((k, t) in listOf("site" to "Цифры с сайта", "head" to "По положению головы", "manual" to "Свои цифры")) srcRow.addView(u.chip(t, P.delaySrc == k) {
                if (k == "site") siteDelaysNow() else { P.delaySrc = k; if (k == "head") P.headDelays(); Engine.changed() }; show() }) }
        srcChips(); src.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(srcRow) })
        src.addView(u.mut("🎧 Голова = где ты сидишь. От неё считаются ТОЛЬКО задержки (звук от всех динамиков приходит к тебе одновременно), громкость каналов не меняется."))
        val scn = u.card(color = C.card2); scn.addView(u.text("Сцена (отдельно от места)", 14, C.text, true))
        scn.addView(u.mut("Сдвигает, откуда слышна сцена, — только малыми задержками (кто раньше пришёл, оттуда и звук). Громкость не трогается."))
        // крестовина: 8 направлений, в центре — сброс
        val quad4 = P.matrix4 || P.outCh == 4
        val pad = android.widget.GridLayout(this).apply { columnCount = 3; rowCount = 3 }
        val dirs = listOf(Triple("↖", -1, 1), Triple("↑", 0, 1), Triple("↗", 1, 1), Triple("←", -1, 0), Triple("⦿", 0, 0), Triple("→", 1, 0), Triple("↙", -1, -1), Triple("↓", 0, -1), Triple("↘", 1, -1))
        for ((ic, dx, dz) in dirs) {
            val ok = ic == "⦿" || dz == 0 || quad4
            val b = u.btn(ic, ic == "⦿") {
                if (ic == "⦿") { P.sceneReset(); Engine.changed(); show(); return@btn }
                val r = P.arrow(dx, dz)
                if (r.isEmpty()) Tip.show(this, L.t("Вперёд/назад — только с матрицей или 4 каналами"))
                else { Engine.changed(); updateTiles(); scnInfo?.text = scenePosText() }
            }
            b.alpha = if (ok) 1f else 0.35f; b.textSize = 20f * Ui.k
            pad.addView(b, android.widget.GridLayout.LayoutParams().apply { width = u.dp(64); height = u.dp(52); setMargins(u.dp(3), u.dp(3), u.dp(3), u.dp(3)) })
        }
        scn.addView(delayTiles())
        scn.addView(FrameLayout(this).apply { addView(pad, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL)) })
        val stp = u.row(6); stp.addView(u.text("Шаг:", 13, C.mut))
        for (v in listOf(1, 2, 5)) stp.addView(u.chip("$v " + L.t("сэмпл") + " · " + String.format("%.3f", P.sampMs(v)) + " " + L.t("мс"), P.sceneStep == v) { P.sceneStep = v; show() })
        scn.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(stp) })
        scnInfo = u.text(scenePosText(), 12.5, C.mut); scn.addView(scnInfo)
        scn.addView(u.mut(L.t("Стрелка двигает сцену в свою сторону: каждое нажатие — один шаг. Задержка добавляется тем динамикам, от которых звук уходит; остальные не трогаются. Обратная стрелка отменяет нажатие, ⦿ — сцена по центру. Это добавка поверх задержек с сайта/от головы.") + if (!quad4) " " + L.t("Вперёд/назад и диагонали — с матрицей или 4 каналами.") else ""))
        src.addView(scn)
        val vc = u.card(color = C.card2)
        vc.addView(u.switch("🎤 Виртуальный центр", P.vcOn, "Как центральный канал у Boom 3D: голос и солист (общее в Л и П) — отдельной ручкой, плюс ширина сцены. Работает во всех режимах.") { P.vcOn = it; Engine.changed(); show() })
        vcPresets(vc)
        if (P.vcOn) {
            vc.addView(u.slider("Голос (центр)", -12.0, 12.0, 0.5, P.midDb, { if (kotlin.math.abs(it) < 0.05) "как есть" else String.format("%+.1f дБ", it) }) { v, f -> P.midDb = v; eqApply(f) })
            vc.addView(u.slider("Ширина сцены", 0.0, 2.0, 0.05, P.width, { if (it < 0.02) "моно" else "${(it * 100).roundToInt()} %" }) { v, f -> P.width = v; eqApply(f) })
            vc.addView(u.btn("↺ Голос и ширину как есть") { P.midDb = 0.0; P.width = 1.0; Engine.changed(); show() })
        }
        src.addView(vc)
        if (P.delaySrc == "head") src.addView(u.switch("Выровнять громкость по расстоянию", P.autoLevel, "Ближний динамик слышно громче дальнего — звук тянется к нему, даже когда задержки верные. Включи — ближние станут тише ровно настолько, чтобы все доходили до тебя одинаково. Выключи, если уровни уже выставлены в магнитоле или на сайте. " +
            P.autoLevelDb(true).let { a -> L.t(if (P.autoLevel) "Сейчас убавлено:" else "Убавит так:") + " " + L.t("ПЛ") + " ${String.format("%.1f", a[0])}, " + L.t("ПП") + " ${String.format("%.1f", a[1])}" + (if (P.matrix4 || P.outCh == 4) ", " + L.t("ЗЛ") + " ${String.format("%.1f", a[2])}, " + L.t("ЗП") + " ${String.format("%.1f", a[3])}" else "") + " " + L.t("дБ") }) { P.autoLevel = it; Engine.changed(); show() })
        src.addView(u.mut("Возьми пальцем 🎧 на схеме и пересади, куда хочешь слышать сцену — хоть под лобовое. Задержки считаются по расстоянию до каждого динамика (звук ${P.sound().roundToInt()} м/с при ${P.tempC.roundToInt()}°C). Или впиши цифры сам в канале."))
        if (P.delaySrc == "head") src.addView(u.slider("Температура в салоне", -20.0, 45.0, 1.0, P.tempC, { "${it.roundToInt()} °C · ${(331.3 * kotlin.math.sqrt(1 + it / 273.15)).roundToInt()} " + L.t("м/с") }) { v, f -> P.tempC = v; P.headDelays(); sv.invalidate(); eqApply(f); if (f) show() })
        val sb2 = u.row(8)
        sb2.addView(u.btn("🎧 На место водителя") { for (k in 0..2) P.head[k] = P.siteHead[k]; P.delaySrc = "head"; P.headDelays(); Engine.changed(); show() })
        sb2.addView(u.btn("↩ Всё как на сайте") { P.resetScene(); site?.evaluateJavascript("window.__csbLast='';", null); Engine.changed(); show() })
        sb2.addView(u.btn("🎯 По центру салона") { P.head[0] = 0.0; P.delaySrc = "head"; P.headDelays(); Engine.changed(); show() })
        src.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(sb2) })
        col.addView(src)
        // высота схемы — по экрану: на низких магнитолах не больше видимой части
        val scH = minOf(u.dp(if (wide) 480 else 440), resources.displayMetrics.heightPixels - u.dp(150)).coerceAtLeast(u.dp(260))
        val scard = u.card(); scard.addView(sv, u.lp(-1, scH))
        val tests = u.row(6)
        val names = arrayOf("ПЛ", "ПП", "ЗЛ", "ЗП")
        for (i in 0..3) if (P.matrix4 || P.outCh == 4 || i < 2) tests.addView(u.btn("🔊 ${names[i]}") { Engine.testCorner(i); stNote.text = "Играет тон только из угла ${names[i]}. Слышно из другого динамика — подстрой «Развязку»." })
        tests.addView(u.btn("🎯 Центр") { Procs.corner(-1); Engine.player?.play(2); stNote.text = L.t("Играют пачки тона сразу из всех каналов. Звук должен стоять одной точкой посередине панели. Тянет к ближней двери — пересади 🎧 на схеме или прибавь задержку ближнему каналу.") })
        tests.addView(u.btn("■") { Procs.corner(-1); Engine.player?.stop() })
        scard.addView(u.text("Тест «где играет»", 14, C.text, true)); scard.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tests) })
        val panel = u.col(0, 10)
        fun fillPanel() {
            panel.removeAllViews(); val cr = P.corners[selCorner]; val full = arrayOf("Перед левый", "Перед правый", "Зад левый", "Зад правый")[selCorner]
            val pc = u.card(); pc.addView(u.text(full, 16, C.corner[selCorner], true))
            val dr = u.row(6)
            val ed = u.number(cr.ms) { v -> cr.ms = v.coerceIn(0.0, 20.0); P.delaySrc = "manual"; Engine.changed(); sv.invalidate() }
            fun step(dv: Double) { cr.ms = ((cr.ms + dv).coerceIn(0.0, 20.0) * 100).roundToInt() / 100.0; P.delaySrc = "manual"; ed.setText(String.format(java.util.Locale.US, "%.2f", cr.ms)); eqApply(true); sv.invalidate(); srcChips() }
            dr.addView(u.btn("−0,10") { step(-0.1) }); dr.addView(u.btn("−0,01") { step(-0.01) })
            dr.addView(ed, u.lp(u.dp(96), -2)); dr.addView(u.text("мс", 13, C.mut))
            dr.addView(u.btn("+0,01") { step(0.01) }); dr.addView(u.btn("+0,10") { step(0.1) })
            pc.addView(u.text("Задержка (${String.format("%.1f", cr.ms * P.sound() / 10)} см пути звука)", 13.5, C.mut))
            pc.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(dr) })
            pc.addView(u.slider("", 0.0, 20.0, 0.01, cr.ms, { String.format("%.2f мс", it) }) { v, f -> cr.ms = v; P.delaySrc = "manual"; ed.setText(String.format(java.util.Locale.US, "%.2f", v)); sv.invalidate(); if (f) srcChips(); eqApply(f) })
            pc.addView(u.slider("Уровень", -24.0, 6.0, 0.5, cr.db, { String.format("%+.1f дБ", it) }) { v, f -> cr.db = v; eqApply(f) })
            val r = u.row(8)
            r.addView(u.chip(if (cr.inv) "Фаза 180°" else "Фаза 0°", cr.inv) { cr.inv = !cr.inv; Engine.changed(); fillPanel() })
            r.addView(u.chip(if (cr.mute) (if (chipMuteOnly()) "Канал: −10 дБ (чип)" else "Канал выключен") else "Канал играет", !cr.mute) { cr.mute = !cr.mute; Engine.changed(); sv.invalidate(); fillPanel() })
            pc.addView(r); if (P.huDelay && !P.hp() && cr.mute) pc.addView(u.note(L.t(if (Ak7604.on) "DSP магнитолы не умеет выключать канал совсем — он убавлен на 10 дБ (тише чип не даёт)." else "DSP магнитолы выключать канал не умеет — убавь уровень этого канала его регулятором."), 2))
            pc.addView(u.btn("↩ Канал как на сайте (задержка, уровень, фильтры, EQ, бас, динамика)") { P.resetCorner(selCorner); P.delaySrc = "manual"; Engine.changed(); sv.invalidate(); srcChips(); fillPanel() })
            if (Skin.modern) { val tc = u.card(); tc.addView(u.text("Каналы", 14, C.text, true)); val dd = shownDelays(); val g = u.flow(8)
                for (k in 0..3) { if (!(P.matrix4 || P.outCh == 4 || P.rearDelays()) && k >= 2) continue; val c2 = P.corners[k]
                    val t = u.col(0, 2).apply { background = u.plate(C.card2, 16, if (k == selCorner) C.corner[k] else C.line); setPadding(u.dp(14), u.dp(9), u.dp(14), u.dp(9)); minimumWidth = u.dp(132)
                        addView(u.text(chFull[k], 12.5, C.corner[k], true)); addView(u.text(ms2(dd[k]) + " " + L.t("мс"), 19, C.text, true))
                        addView(u.text(String.format("%+.1f", c2.db).replace('.', ',') + " " + L.t("дБ") + (if (c2.mute) " · " + L.t("выкл") else ""), 12, C.mut))
                        setOnClickListener { selCorner = k; chTab = "main"; chanSheet(k) } }
                    g.addView(t) }
                tc.addView(g); tc.addView(u.mut("Нажми на канал — откроется окно: задержка и уровень, эквалайзер, фильтры, компрессор, лимитер.")); panel.addView(tc)
                val sel = u.row(6, false); for (k in 0..3) sel.addView(u.chip(chShort[k], k == selCorner) { selCorner = k; sv.sel = k; sv.invalidate(); fillPanel() }, u.lp(0, -2, 1f)); panel.addView(sel)
            } else panel.addView(pc)
            // готовые пресеты ЭТОГО канала — встроены в приложение, работают без сайта
            val cpc = u.card(); cpc.addView(u.text("Готовые пресеты канала", 14, C.text, true))
            val sel = ChPresets.selected(cr)
            val cpr = u.row(6)
            for (p in ChPresets.all.filter { HpLabels.shown("chpr", it.id) }) cpr.addView(u.chip(p.title, if (p.id == "flat") sel.isEmpty() && ChPresets.match(cr) == "flat" else p.id in sel) { ChPresets.toggle(cr, p.id); P.pairFlt(selCorner); Engine.changed(); fillPanel() })
            cpc.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(cpr) })
            if (sel.isNotEmpty()) cpc.addView(u.mut(sel.mapNotNull { id -> ChPresets.all.firstOrNull { it.id == id } }.joinToString(" + ") { L.t(it.title) } + ". " + L.t("Пресеты складываются: тип динамика — один, подгонки (вокал, больше баса, меньше гула, тыл) — поверх. Нажми ещё раз — снять.")))
            else if (ChPresets.match(cr) != "flat") cpc.addView(u.mut("Своё: фильтры и EQ правлены вручную или пришли с сайта."))
            val allRow = u.row(8)
            allRow.addView(u.btn("Этот канал — на все 4 (фильтры, EQ, буст, динамика)") {
                for (c in P.corners) if (c !== cr) cr.procTo(c); Engine.changed(); Engine.route(); fillPanel()
                Tip.show(this, L.t("Готово: обработка этого канала скопирована на все 4. Задержки и уровни сцены не тронуты.")) })
            cpc.addView(allRow)
            panel.addView(cpc)
            // пресеты каналов — считаются на сайте от твоих динамиков, раскладываются по всем 4 каналам
            val prc = u.card(); prc.addView(u.text("Пресет обработки каналов", 14, C.text, true))
            val list = P.siteChList
            if (list.length() == 0) prc.addView(u.mut("Пресеты приходят с сайта — открой вкладку «Сайт» один раз (можно без интернета)."))
            else {
                val pr = u.row(6)
                for (k in 0 until list.length()) { val o = list.optJSONObject(k) ?: continue; val id = o.optString("id")
                    pr.addView(u.chip(o.optString("t"), P.siteChPreset == id) { if (site == null) { Tip.show(this, L.t("Сначала открой вкладку «Сайт»")); go("site") } else { val nid = if (P.siteChPreset == id) (if (id == "auto") "off" else "auto") else id   // нажали включённый — снять: к «Авто» (а «Авто» — «Без обработки»)
                        site?.evaluateJavascript("window.CSCH&&CSCH.set(${JSONObject.quote(nid)});window.__csbLast='';", null); P.siteChPreset = nid; h.postDelayed({ if (page == "sound") fillPanel() }, 1800) } }) }
                if (P.siteChPreset == "own") pr.addView(u.chip("✏️ Своё (правлено на сайте)", true) {})
                prc.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(pr) })
                list.optJSONObject((0 until list.length()).firstOrNull { list.optJSONObject(it)?.optString("id") == P.siteChPreset } ?: -1)?.let { prc.addView(u.mut(it.optString("d"))) }
            }
            prc.addView(u.btn("🌐 Открыть «Каналы» на сайте") { go("site"); h.postDelayed({ site?.evaluateJavascript("try{MYF.tool('chp')}catch(e){}", null) }, 400) })
            prc.addView(u.mut("Пресет ставит всем каналам фильтры, EQ, буст баса, компрессор и лимитер — по динамикам с сайта. Правишь здесь — меняется только в приложении; «↩ Как на сайте» вернёт сайтовое."))
            panel.addView(prc)
            val fc = u.card(); fc.addView(u.text("Фильтры канала", 14, C.text, true)); if (P.fltPaired()) fc.addView(u.mut(L.t("Чип делает ФВЧ и ФНЧ на пару: у второго динамика пары — то же самое.")))
            fc.addView(u.slider("ФВЧ (срез низа)", 0.0, 500.0, 5.0, cr.hp, { if (it <= 0) "выкл" else "${it.toInt()} Гц" }) { v, f -> cr.hp = v; P.pairFlt(selCorner); sv.invalidate(); eqApply(f) })
            val hs = u.row(6); for ((sl, st) in SLOPES) hs.addView(u.chip(st, cr.hpSl == sl) { cr.hpSl = sl; P.pairFlt(selCorner); slopeTip(sl); Engine.changed(); fillPanel() }); fc.addView(hs)
            fc.addView(u.slider("ФНЧ (срез верха)", 0.0, 20000.0, 50.0, cr.lp, { if (it <= 0) "выкл" else "${it.toInt()} Гц" }) { v, f -> cr.lp = v; P.pairFlt(selCorner); sv.invalidate(); eqApply(f) })
            val ls = u.row(6); for ((sl, st) in SLOPES) ls.addView(u.chip(st, cr.lpSl == sl) { cr.lpSl = sl; P.pairFlt(selCorner); slopeTip(sl); Engine.changed(); fillPanel() }); fc.addView(ls)
            if (!Skin.modern) panel.addView(fc)
            val ec = u.card(); ec.addView(u.text("Эквалайзер канала (10 полос)", 14, C.text, true))
            for (k in 0 until 10) ec.addView(u.slider("${k + 1} · ${if (OCT10[k] >= 1000) "${(OCT10[k] / 1000).toInt()} кГц" else "${OCT10[k]} Гц"}", -12.0, 12.0, 0.5, cr.eq[k], { String.format("%+.1f дБ", it) }) { v, f -> cr.eq[k] = v; eqApply(f) })
            ec.addView(u.btn("↺ Сбросить EQ канала") { cr.eq.fill(0.0); Engine.changed(); fillPanel() })
            if (!Skin.modern) panel.addView(ec)
            val bc2 = u.card(); bc2.addView(u.text("Буст баса канала", 14, C.text, true))
            bc2.addView(u.slider("Подъём", -6.0, 12.0, 0.5, cr.bb, { if (kotlin.math.abs(it) < 0.05) "выкл" else String.format("%+.1f дБ", it) }) { v, f -> cr.bb = v; eqApply(f) })
            bc2.addView(u.slider("Ниже частоты", 30.0, 200.0, 5.0, cr.bbHz, { "${it.toInt()} Гц" }) { v, f -> cr.bbHz = v; eqApply(f) })
            bc2.addView(u.slider("Добавка уровня канала", -24.0, 12.0, 0.5, cr.lvl, { String.format("%+.1f дБ", it) }) { v, f -> cr.lvl = v; eqApply(f) })
            if (!Skin.modern) panel.addView(bc2)
            val dc = dynCard(cr) { fillPanel() }
            if (!Skin.modern) panel.addView(dc)
            val works = if (P.mode == Mode.STEREO && !Dev.loop) "⚠ " + ShizukuBridge.say("В режиме «Без матрицы» обработку каналов для Spotify и всего звука делает эффект Android — только передние (ПЛ/ПП, по сторонам); задние и всё остальное — встроенный плеер или режим «Весь звук через Shizuku/root».") else "✔ Работает во всех режимах — «Как DSP», матрица, 4 канала — для всего звука, что идёт через DSP."
            panel.addView(u.note(works, if (works.startsWith("✔")) 1 else 2))
        }
        sv.onPick = { i -> selCorner = i; if (Skin.modern) { chTab = "main"; chanSheet(i) } else fillPanel() }
        delayHooks.add { if (!fingerDown && panel.isAttachedToWindow) fillPanel() }
        // цифры над крестовиной — сразу, пока тащат; отпустили — их уточнит ответ сайта (его формула)
        sv.onHead = { fin -> P.delaySrc = "head"; P.headDelays(); eqApply(fin); updateTiles(); if (fin) { srcChips(); fillPanel() } }
        // любой динамик с сайта тянется сам; задержки — формулой сайта (типы, размеры, АЧХ, направление) от места слушателя
        sv.onOneMove = { id, x, z, fin -> P.moveOne(id, x, z); P.delaySrc = "head"; P.headDelays(); eqApply(fin); sv.invalidate(); updateTiles(); if (fin) { srcChips(); fillPanel() } }
        fillPanel()
        if (wide) { mid.addView(scard, u.lp(0, -2, 1f)); mid.addView(panel, u.lp(0, -2, 1f)) } else { mid.addView(scard); mid.addView(panel) }
        col.addView(mid)
        val bc = u.card(); bc.addView(u.kv("Буфер", "${P.bufferFrames} кадров · ${String.format("%.1f", P.bufferFrames / 48.0)} мс")); bc.addView(u.kv("Точность задержек", "1 сэмпл (0,02 мс)")); col.addView(bc)
        val prevLive = live
        live = { prevLive?.invoke(); lv.text = if (Remote.isClient()) (if (Dev.loop) L.t("Петля работает на магнитоле") else "") else if (ShizukuBridge.looping) "Петля (${ShizukuBridge.mode}): вход ${fmtDb(ShizukuBridge.inDb)} → выход ${fmtDb(ShizukuBridge.outDb)} → ${ShizukuBridge.outName}" else ""; lv.visibility = if (ShizukuBridge.looping) View.VISIBLE else View.GONE
            val (m, k) = matrixStatus(); if (stNote.text.startsWith("Играет тон").not()) { stNote.text = m; stNote.setTextColor(if (k == 1) Color.parseColor("#9FF0C9") else Color.parseColor("#F6D58A")); stNote.visibility = if (k == 1 && !Ui.hints) View.GONE else View.VISIBLE } }
        return col
    }

    fun MainActivity.calCard(): View {
        val c = u.card(color = C.card2); c.addView(u.text("🎯 Подстройка матрицы под твою магнитолу", 14, C.text, true))
        c.addView(u.mut("Каждая магнитола раскладывает Л/П по тылу по-своему. Выбери угол, нажми «▶ Слушать» и крути два ползунка, пока шум не будет идти ТОЛЬКО из этого угла, а остальные динамики не замолчат. Так для каждого угла — дальше музыка кодируется ровно под твою магнитолу."))
        val names = arrayOf("ПЛ", "ПП", "ЗЛ", "ЗП")
        val cr = u.row(6)
        for (i in 0..3) cr.addView(u.chip(names[i], calCorner == i) { calCorner = i; if (Procs.test >= 0) Engine.testCorner(i); show() })
        c.addView(cr)
        val i = calCorner
        val playing = Procs.test == i
        c.addView(u.btn(if (playing) "■ Стоп" else "▶ Слушать ${names[i]}", !playing) { if (playing) { Procs.corner(-1); Engine.player?.stop() } else Engine.testCorner(i); show() })
        c.addView(u.slider("Баланс Л ↔ П", 0.0, 1.0, 0.01, P.calPan[i], { v -> if (v < 0.02) "только Л" else if (v > 0.98) "только П" else "Л ${((1 - v) * 100).roundToInt()} · П ${(v * 100).roundToInt()}" }) { v, f -> P.calPan[i] = v; eqApply(f) })
        c.addView(u.slider("Фаза П относительно Л", 0.0, 345.0, 15.0, ((P.calPh[i] % 360) + 360) % 360, { v -> "${v.roundToInt()}°" + when (v.roundToInt()) { 0 -> " (в фазе)"; 180 -> " (противофаза)"; 90, 270 -> " (сдвиг ¼)"; else -> "" } }) { v, f -> P.calPh[i] = v; eqApply(f) })
        c.addView(u.text("Начать с готового кодирования (для всех углов):", 13, C.mut))
        val pre = u.row(6)
        fun put(q: Params, rl: Double, ph: Double) { q.calPan[0] = 0.0; q.calPh[0] = 0.0; q.calPan[1] = 1.0; q.calPh[1] = 0.0; q.calPan[2] = rl; q.calPh[2] = ph; q.calPan[3] = 1 - rl; q.calPh[3] = ph }
        fun isOn(rl: Double, ph: Double) = kotlin.math.abs(P.calPan[0]) < 1e-6 && kotlin.math.abs(P.calPan[1] - 1) < 1e-6 && kotlin.math.abs(P.calPan[2] - rl) < 1e-6 && kotlin.math.abs(P.calPan[3] - (1 - rl)) < 1e-6 &&
            kotlin.math.abs(P.calPh[0]) < 1e-6 && kotlin.math.abs(P.calPh[1]) < 1e-6 && kotlin.math.abs(P.calPh[2] - ph) < 1e-6 && kotlin.math.abs(P.calPh[3] - ph) < 1e-6
        fun setAll(t: String, rl: Double, ph: Double) = pre.addView(u.chip(t, isOn(rl, ph)) { areaPreset("surr", t, t, null, isOn(rl, ph), { q -> put(q, rl, ph) },
            { q -> val d = Params(); for (k in 0..3) { q.calPan[k] = d.calPan[k]; q.calPh[k] = d.calPh[k] } }, quick = true) })
        setAll("Pro Logic II (как у магнитол и Boom)", 0.33, 180.0)
        setAll("Pro Logic I (тыл моно)", 0.5, 180.0)
        setAll("Тыл сильнее в свою сторону", 0.22, 180.0)
        setAll("Тыл со сдвигом ¼", 0.33, 90.0)
        c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(pre) })
        val br = u.row(8)
        br.addView(u.btn("↺ Угол по умолчанию") { P.calDefault(i); Engine.changed(); show() })
        br.addView(u.btn("↺ Все углы") { for (k in 0..3) P.calDefault(k); Engine.changed(); show() })
        c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(br) })
        c.addView(u.mut("Подсказка: для тыла обычно помогает фаза около 180° (противофаза) и баланс ближе к своей стороне. Для переда — фаза 0° и баланс в свою сторону. Сохраняется сразу."))
        return c
    }

