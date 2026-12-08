package app.carsound

import android.app.AlertDialog
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.net.Uri

// «📱 Пульт»: управление приложением на магнитоле с телефона (Wi-Fi / Bluetooth / интернет через сайт).

/** Карточка в Настройках: на магнитоле — ждать телефон (код), на телефоне — подключиться к магнитоле. */
fun MainActivity.remoteCard(): LinearLayout { val c = u.card(); c.addView(u.h("📱 Пульт: управление с телефона"))
    c.addView(u.mut(L.t("Телефон управляет приложением на магнитоле: те же экраны, звук меняется в машине. На магнитоле включи «Ждать телефон», на телефоне введи её код. Связь — по общей Wi-Fi сети (точка доступа магнитолы или телефона), по Bluetooth или через интернет (у магнитолы свой 4G).")))
    val pr = getSharedPreferences("remote", 0)
    when (Remote.role) {
        "host" -> {
            c.addView(u.text(L.t("Код магнитолы"), 12.5, C.mut))
            c.addView(u.text(Remote.code.chunked(3).joinToString(" "), 34, C.acc, true).apply { gravity = Gravity.CENTER; letterSpacing = 0.12f })
            // QR: камера телефона откроет приложение и подключит пульт сама; приложения нет или оно старое — откроется страница загрузки
            if (Remote.code.length == 6) {
                val q = QrView(this, pultUrl()).apply { setOnClickListener { qrBig() } }
                c.addView(q, u.lp(u.dp(200), u.dp(200)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = u.dp(6); bottomMargin = u.dp(4) })
                c.addView(u.mut(L.t("Наведи камеру телефона на QR-код — приложение откроется и подключится само. Нет приложения или оно старое — сначала откроется страница загрузки. Тап по коду — крупнее.")))
            }
            c.addView(u.kv(L.t("Связь"), if (Remote.link.isEmpty()) L.t("жду телефон…") else Remote.linkName(Remote.link) + (if (Remote.peer.isNotEmpty()) " · " + Remote.peer else ""), if (Remote.link.isEmpty()) C.mut else C.acc))
            if (Remote.status.isNotEmpty()) c.addView(u.mut(Remote.status))
            val r = u.flow(6)
            r.addView(u.btn("🔄 " + L.t("Новый код")) { pr.edit().putString("code", Remote.newCode()).apply(); Remote.code = ""; Remote.startHost(this, pr.getInt("net", 15)); show() })
            r.addView(u.btn("⏹ " + L.t("Не ждать")) { Remote.stop(this, true); show() })
            c.addView(r)
            val pl = Remote.paired(this)
            if (pl.length() > 0) { c.addView(u.text(L.t("Привязанные телефоны"), 13.5, C.mut))
                for (i in 0 until pl.length()) { val d = pl.optJSONObject(i) ?: continue; val row = u.row(8)
                    row.addView(u.text("📱 " + d.optString("name").ifEmpty { L.t("Телефон") }, 14, C.text), u.lp(0, -2, 1f))
                    row.addView(u.btn("✖ " + L.t("Отвязать")) { AppAlert(this).setTitle(L.t("Отвязать телефон?")).setMessage(L.t("Сам он больше не подключится — только если снова ввести код магнитолы."))
                        .setPositiveButton(L.t("Отвязать")) { _, _ -> Remote.unpair(this, d.optString("id")); show() }.setNegativeButton(L.t("Отмена"), null).show() })
                    c.addView(row) } }
            c.addView(u.switch("Ждать и через интернет", pr.getInt("net", 15) > 0, L.t("Когда у магнитолы свой 4G, а у телефона — свой интернет. Связь через сайт, задержка ~1–2 с. Первые 15 минут после включения магнитола отвечает сразу, дальше — в пределах минуты (реже спрашивает сайт), пока телефон на связи — сразу.")) { v ->
                pr.edit().putInt("net", if (v) 15 else 0).apply(); Remote.code = pr.getString("code", "") ?: ""; Remote.startHost(this, if (v) 15 else 0); show() })
        }
        "client" -> {
            c.addView(u.kv(L.t("Магнитола"), (Remote.hu(this)?.optString("name")?.takeIf { it.isNotEmpty() }?.let { "$it · " } ?: "") + Remote.code.chunked(3).joinToString(" "), C.acc))
            c.addView(u.kv(L.t("Связь"), if (Remote.link.isEmpty()) L.t("нет — подключусь сам") else Remote.linkName(Remote.link), if (Remote.link.isEmpty()) C.yel else C.acc))
            // что умеет звук магнитолы: телефон показывает исполнителей как у неё (EQ чипом и т. д.), даже без связи — по памяти
            Remote.hostCaps?.let { hc -> val chip = hc.optString("chip"); val parts = ArrayList<String>()
                if (chip.isNotEmpty()) parts.add(L.t("чип") + " " + chip); if (hc.optBoolean("hd")) parts.add(L.t("режим «DSP магнитолы»")); if (hc.optBoolean("dir")) parts.add(L.t("Прямое управление"))
                val k = Remote.hostKinds; if ("eq" in k) parts.add(L.t("EQ чипом")); if (hc.optBoolean("dly")) parts.add(L.t("задержки чипом")); if ("bb" in k || "ld" in k) parts.add(L.t("бас-буст/Loudness чипом"))
                if (parts.isNotEmpty()) c.addView(u.kv(L.t("Звук магнитолы"), parts.joinToString(" · "), C.text)) }
            if (Remote.pend) c.addView(u.note(if (Remote.link.isEmpty()) "Настроено без связи — уйдёт в машину, как только магнитола появится." else "Отправляю в машину то, что настроено без связи…", 2))
            if (Remote.status.isNotEmpty()) c.addView(u.mut(Remote.status))
            val r = u.flow(6)
            r.addView(u.btn("⏏ " + L.t("Отключиться — вернуть телефону его настройки"), true) { Remote.stop(this, true); show() })
            r.addView(u.btn("✖ " + L.t("Отвязать магнитолу")) { askForget() })
            c.addView(r)
        }
        else -> {
            Remote.hu(this)?.let { h -> c.addView(u.kv(L.t("Привязана магнитола"), h.optString("name").ifEmpty { L.t("Магнитола") }, C.acc))
                val r0 = u.flow(6)
                // пульт машины: профиль машины из памяти, настраивать можно и без связи — подключится сам и отправит
                r0.addView(u.btn("📱 " + L.t("Пульт машины"), true) { askBt(); Remote.resume(this, h.optString("code")); go("dash") })
                r0.addView(u.btn("✖ " + L.t("Отвязать магнитолу")) { askForget() })
                c.addView(r0); if (Remote.status.isNotEmpty()) c.addView(u.mut(Remote.status)) }
            val r = u.flow(6)
            r.addView(u.btn("🚗 " + L.t("Это магнитола — ждать телефон"), true) { askBt(); Remote.code = pr.getString("code", "") ?: ""; Remote.startHost(this, pr.getInt("net", 15)); show() })
            r.addView(u.btn("📱 " + L.t("Это телефон — подключиться")) { askBt(); remoteConnectDialog() })
            c.addView(r)
        }
    }
    return c }

/** «📱 Пульт» в шторке «Режим вывода» (страница «Сцена»): телефон с привязанной магнитолой — сразу пульт и подключается сам;
 *  не привязана — страница подключения (на телефоне — сразу и ввод кода). Магнитола: включён — ждёт телефон. Выключить — отключиться. */
fun MainActivity.remoteSwitch(): View {
    val sub = when (Remote.role) {
        "client" -> L.t("Пульт магнитолы") + " · " + (if (Remote.link.isEmpty()) L.t("нет связи — подключусь сам") else Remote.linkName(Remote.link))
        "host" -> L.t("Магнитола ждёт телефон") + (if (Remote.link.isNotEmpty()) " · " + L.t("Телефон на связи") + " (" + Remote.linkName(Remote.link) + ")" else "")
        else -> Remote.hu(this)?.let { L.t("Привязана магнитола") + ": " + it.optString("name").ifEmpty { L.t("Магнитола") } + " — " + L.t("включу и подключусь сразу") }
            ?: L.t("Управлять магнитолой с телефона: те же экраны, звук меняется в машине.") }
    return u.switch("📱 Пульт", Remote.role.isNotEmpty(), sub) { v -> if (v) remoteOn() else { Remote.stop(this, true); show() } }
}
fun MainActivity.remoteOn() { if (Remote.role.isNotEmpty()) { show(); return }
    val h = Remote.hu(this)
    if (h != null) { askBt(); Remote.resume(this, h.optString("code")); Tip.show(this, L.t("Ищу магнитолу…")); closeSheet(false); show(); return }
    closeSheet(false); page = "set"; subSel["set"] = "Пульт"; fillRail(); show()
    // телефон — сразу ввод кода магнитолы; на самой магнитоле — только страница (там «Это магнитола — ждать телефон»)
    if (!runCatching { DspLearn.headUnit(this).yes }.getOrDefault(false)) remoteConnectDialog() }

/** Bluetooth-связь пульта: на Android 12+ нужно разрешение «Устройства поблизости» — спросить один раз (без него — Wi-Fi и интернет). */
fun MainActivity.askBt() { if (android.os.Build.VERSION.SDK_INT >= 31 && checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED)
    runCatching { requestPermissions(arrayOf(android.Manifest.permission.BLUETOOTH_CONNECT), 77) } }
/** Телефон: ввести код магнитолы и выбрать, чьи настройки взять. */
fun MainActivity.remoteConnectDialog() { val pr = getSharedPreferences("remote", 0)
    val box = u.col(0, 8).apply { setPadding(u.dp(20), u.dp(6), u.dp(20), 0) }
    val ed = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER; hint = L.t("Код с экрана магнитолы"); setText(pr.getString("last", "")); setTextColor(C.text); textSize = 22f; gravity = Gravity.CENTER }
    box.addView(ed)
    var take = true; val choice = u.flow(6)
    fun fill() { choice.removeAllViews()
        choice.addView(segBtn("⬇ " + L.t("Взять настройки с магнитолы"), take) { take = true; fill() })
        choice.addView(segBtn("⬆ " + L.t("Отправить мои на магнитолу"), !take) { take = false; fill() }) }
    fill(); box.addView(choice)
    box.addView(u.mut(L.t("Взять — телефон покажет то, что сейчас стоит в машине, звук в машине не меняется. Отправить — в машине станет как на телефоне. Свои настройки телефона вернутся, когда отключишься.")))
    AppAlert(this).setTitle(L.t("📱 Подключиться к магнитоле")).setView(box)
        .setPositiveButton(L.t("Подключиться")) { _, _ -> val code = ed.text.toString().filter { it.isDigit() }
            if (code.length != 6) { Tip.show(this, L.t("Код — 6 цифр"), true); return@setPositiveButton }
            Tip.show(this, L.t("Ищу магнитолу…")); Remote.connect(this, code, take) { ok -> if (ok) { Tip.show(this, L.t("На связи — меняй звук в машине с телефона")); go("dash") } else show() } }
        .setNegativeButton(L.t("Отмена"), null).show() }

/** Полоса сверху на всех страницах, пока телефон — пульт (или к магнитоле подключён телефон). */
fun MainActivity.remoteBanner(): View? {
    if (Remote.role == "client") return u.row(8).apply { background = u.bgr(C.card2, 12); setPadding(u.dp(12), u.dp(6), u.dp(8), u.dp(6))
        addView(u.text("📱 " + L.t("Пульт магнитолы") + " · " + (if (Remote.link.isEmpty()) L.t("нет связи") + (if (Remote.pend) " · " + L.t("изменения ждут") else "") else Remote.linkName(Remote.link)), 13, if (Remote.link.isEmpty()) C.yel else C.acc, true), u.lp(0, -2, 1f))
        addView(u.btn("⏏ " + L.t("Отключиться")) { Remote.stop(this@remoteBanner, true); show() }) }
    if (Remote.role == "host" && Remote.link.isNotEmpty()) return u.row(8).apply { background = u.bgr(C.card2, 12); setPadding(u.dp(12), u.dp(6), u.dp(12), u.dp(6))
        addView(u.text("📱 " + L.t("Телефон управляет магнитолой") + " · " + Remote.linkName(Remote.link), 13, C.acc, true), u.lp(0, -2, 1f)) }
    return null }

/** Телефон: отвязать магнитолу — больше не подключаться самому. */
fun MainActivity.askForget() = AppAlert(this).setTitle(L.t("Отвязать магнитолу?")).setMessage(L.t("Телефон перестанет подключаться к ней сам. Подключиться снова — только с кодом магнитолы."))
    .setPositiveButton(L.t("Отвязать")) { _, _ -> Remote.forget(this); show() }.setNegativeButton(L.t("Отмена"), null).show()

/** Версия приложения (как в «О программе»: 1.0.81). */
fun MainActivity.appVer(): String = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: ""
/** Ссылка в QR магнитолы: код пульта и версия приложения на магнитоле. */
fun MainActivity.pultUrl(): String = "https://dsp-car.vercel.app/pult.html?c=" + Remote.code + "&v=" + appVer()
/** Сравнение версий «1.0.81»: меньше нуля — a старше b. */
fun verCmp(a: String, b: String): Int { val x = a.split('.').map { it.toIntOrNull() ?: 0 }; val y = b.split('.').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(x.size, y.size)) { val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }; if (d != 0) return d }
    return 0 }

/** QR крупно — удобно навести камеру с пассажирского места. */
fun MainActivity.qrBig() { val box = u.col(0, 8).apply { setPadding(u.dp(12), u.dp(6), u.dp(12), 0) }
    val side = (minOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels) * 0.62f).toInt()
    box.addView(QrView(this, pultUrl()), u.lp(side, side).apply { gravity = Gravity.CENTER_HORIZONTAL })
    box.addView(u.text(Remote.code.chunked(3).joinToString(" "), 26, C.acc, true).apply { gravity = Gravity.CENTER; letterSpacing = 0.12f })
    AppAlert(this).setTitle(L.t("📱 Наведи камеру телефона")).setView(box).setPositiveButton(L.t("Закрыть"), null).show() }

/** Телефон: открыли ссылку из QR магнитолы (камера, сканер, браузер). true — ссылка пульта (обработана). */
fun MainActivity.pultLink(d: Uri): Boolean {
    val web = (d.scheme == "https" || d.scheme == "http") && d.host == "dsp-car.vercel.app" && (d.path ?: "").startsWith("/pult")
    if (!web && d.scheme != "dspcar") return false
    val code = (d.getQueryParameter("c") ?: "").filter { it.isDigit() }; val hv = d.getQueryParameter("v") ?: ""
    if (code.length != 6) { Tip.show(this, L.t("В QR-коде нет кода магнитолы"), true); return true }
    if (Remote.role == "host") { Tip.show(this, L.t("Это устройство само ждёт телефон: QR-код магнитолы сканируют телефоном"), true); return true }
    fun start() { askBt(); Tip.show(this, L.t("Ищу магнитолу…"))
        Remote.connect(this, code, true) { ok -> if (ok) { Tip.show(this, "📱 " + L.t("Пульт подключён"), true); go("dash") }
            else { Tip.show(this, L.t("Магнитола не отвечает: телефон и магнитола должны быть в одной Wi-Fi сети, или на магнитоле включи «Ждать и через интернет»"), true); go("set") } } }
    // на магнитоле новее — старый пульт может не знать её новых настроек: сначала обновиться
    if (hv.isNotEmpty() && verCmp(appVer(), hv) < 0)
        AppAlert(this).setTitle(L.t("Обнови приложение на телефоне")).setMessage(L.t("На магнитоле DSP {hu}, на телефоне — {me}. Поставь ту же версию, чтобы пульт видел все настройки.").replace("{hu}", hv).replace("{me}", appVer()))
            .setPositiveButton(L.t("Скачать")) { _, _ -> runCatching { startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse("https://dsp-car.vercel.app/about.html"))) } }
            .setNegativeButton(L.t("Подключить так")) { _, _ -> start() }.show()
    else start()
    return true }
