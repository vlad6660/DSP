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

// AutoEQ: поиск профиля наушников и подробности коррекции.
// Функции экрана — расширения MainActivity (состояние экрана — в MainActivity.kt).

    fun MainActivity.n1(x: Double) = String.format(java.util.Locale.US, "%+.1f", x).replace('.', ',')
    /** Выбранный профиль: кривая с предусилением (пунктир), предусиление и фильтры. */
    fun MainActivity.aeqDetails(c: LinearLayout) {
        val pf = P.hpEqF.split('|', limit = 2); val pre = pf.getOrNull(0)?.toDoubleOrNull() ?: 0.0; val fl = AutoEq.unpack(pf.getOrNull(1) ?: "")
        c.addView(EqMini(this, P.hpEq.copyOf(), C.acc, shape = false, pre = pre), u.lp(-1, u.dp(84)))
        c.addView(u.text(L.t("Предусиление") + " " + n1(pre) + " " + L.t("дБ") + (if (fl.isNotEmpty()) " · " + L.t("фильтров:") + " " + fl.size else "") + " · " + L.t("компрессора и лимитера в AutoEQ нет"), 12.5, C.mut))
        if (fl.isNotEmpty()) { val fr = u.flow(4)
            for (x in fl.sortedBy { it.fc }) fr.addView(u.pill(L.t(when (x.type) { 'L' -> "Низ"; 'H' -> "Верх"; else -> "Пик" }) + " " + (if (x.fc >= 1000) String.format(java.util.Locale.US, "%.1f", x.fc / 1000).replace('.', ',').removeSuffix(",0") + " " + L.t("кГц") else "${x.fc.roundToInt()} " + L.t("Гц")) + " " + n1(x.g)).apply {
                setTextColor(if (x.g >= 0) C.acc else C.mut) })
            c.addView(fr) }
    }
    fun MainActivity.applyAeq(e: AutoEqDb.E) { val cv = e.curve() ?: return
        cv.copyInto(P.hpEq); P.hpEqName = "${e.name} · ${e.src}"; P.hpEqF = "${e.pre}|${e.f}"; Engine.changed(); closeSheet(false)
        Tip.show(this, L.t("Коррекция наушников загружена:") + " " + e.name); show() }
    fun MainActivity.autoEqSheet() = openSheet(L.t("AutoEQ — твои наушники")) { u.col(0, 10).apply {
        val st = u.text("", 12.5, C.mut)
        val ed = EditText(this@autoEqSheet).apply { hint = L.t("Название: например, HD 650, AirPods, KZ ZS10"); setText(aeqQ); setTextColor(C.text); setHintTextColor(C.mut)
            textSize = 15f * Ui.k; isSingleLine = true; background = u.bgr(C.card2, 12, C.line); setPadding(u.dp(12), u.dp(10), u.dp(12), u.dp(10)) }
        addView(ed); val tr = u.flow(6); addView(tr); addView(st)
        val box = u.col(0, 6); addView(box)
        fun row(e: AutoEqDb.E): View = LinearLayout(this@autoEqSheet).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(u.dp(12), u.dp(8), u.dp(10), u.dp(8)); minimumHeight = u.touch
            val sel = P.hpEqName == "${e.name} · ${e.src}"
            background = u.bgr(C.card2, 12, if (sel) C.acc else C.line)
            val l = u.col(0, 1); l.addView(u.text(e.name, 14, C.text, true))
            l.addView(u.text(e.src + (AutoEqDb.typeName(e.type).takeIf { it.isNotEmpty() }?.let { " · " + L.t(it) } ?: ""), 11.5, C.mut))
            addView(l, LinearLayout.LayoutParams(0, -2, 1f))
            if (e.online) addView(u.text("🌐 ⤓", 13, C.acc, true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(u.dp(96), u.dp(36)))
            else addView(EqMini(this@autoEqSheet, e.curve(), C.acc, shape = true, pre = e.pre), LinearLayout.LayoutParams(u.dp(96), u.dp(36)).apply { leftMargin = u.dp(8) })
            setOnClickListener {
                if (e.online) { st.text = L.t("Скачиваю профиль…") + " " + e.name
                    AutoEqDb.download(this@autoEqSheet, e) { ne -> runOnUiThread { if (ne == null) st.text = L.t("Не удалось скачать — нет интернета?") else applyAeq(ne) } } }
                else applyAeq(e) } }
        fun fill() { box.removeAllViews()
            if (!AutoEqDb.loaded) { st.text = L.t("Загружаю базу AutoEQ…"); return }
            val res = AutoEqDb.search(aeqQ, aeqT)
            st.text = (if (aeqQ.isBlank()) L.t("Профилей в базе:") + " " + AutoEqDb.list.size + (if (AutoEqDb.onlineCount > 0) " · 🌐 " + AutoEqDb.onlineCount else "") + ". " + L.t("Начни вводить название.")
                else L.t("Найдено:") + " " + res.size + (if (res.size >= 80) "+" else ""))
            if (aeqQ.isNotBlank()) for (e in res) box.addView(row(e))
            if (aeqQ.isNotBlank() && res.isEmpty()) box.addView(u.mut("Ничего не нашлось. Попробуй короче (например, «650» вместо «HD650») или обнови список из интернета.").apply { visibility = View.VISIBLE }) }
        fun types() { tr.removeAllViews(); for ((t, n) in listOf(null to "Все", 'o' to "Полноразмерные", 'i' to "Внутриканальные", 'e' to "Вкладыши")) tr.addView(u.chip(n, aeqT == t) { aeqT = t; types(); fill() }) }
        val deb = Runnable { fill() }
        ed.addTextChangedListener(object : android.text.TextWatcher { override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}; override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            override fun afterTextChanged(x: android.text.Editable?) { aeqQ = x?.toString() ?: ""; h.removeCallbacks(deb); h.postDelayed(deb, 220) } })
        types()
        addView(u.btn("🌐 Обновить из интернета") { st.text = L.t("Загружаю список AutoEQ…")
            AutoEqDb.fetchIndex(this@autoEqSheet) { n -> runOnUiThread { fill(); st.text = if (n == null) L.t("Не удалось загрузить список — нет интернета?") else (AutoEqDb.lastOpra?.let { L.t("База OPRA обновлена, профилей:") + " " + it + ". " } ?: "") + L.t("Новых моделей в интернете:") + " " + n } } })
        addView(u.mut(L.t("Профили: авторы указаны у каждого (AutoEQ, oratory1990, Rtings…). База — OPRA (github.com/opra-project/OPRA, CC BY-SA 4.0) и AutoEQ (Jaakko Pasanen, MIT), версия") + " " + AutoEqDb.version.ifEmpty { "—" } + ". " + L.t("Профили сделаны по замерам разных источников — варианты одной модели отличаются стендом замера. В профилях есть только эквалайзер и предусиление; компрессора и лимитера там нет.")).apply { visibility = View.VISIBLE })
        if (!AutoEqDb.loaded) Thread { AutoEqDb.load(this@autoEqSheet); runOnUiThread { fill() } }.start() else fill()
    } }

