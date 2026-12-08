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

// Режимы и подсказки: Shizuku, матрица, «Автомобиль / Наушники», режим вывода, DSP магнитолы, прямое управление, громкость.
// Функции экрана — расширения MainActivity (состояние экрана — в MainActivity.kt).

    /** «💡 Предложения по твоей машине»: из данных сайта (тип, размер, место динамиков). Только кнопкой — само ничего не меняется. */
    fun MainActivity.suggestCard(): View? { val l = Suggest.list(P); if (l.isEmpty()) return null
        val c = u.card(); c.addView(u.h("💡 Предложения по твоей машине"))
        c.addView(u.text(L.t("По данным с сайта: тип, размер и место каждого динамика. Применяется только кнопкой."), 12.5, C.mut))
        for (s in l) { c.addView(u.text(L.t(s.title), 14, C.text, true)); c.addView(u.text(s.data.split(" ").joinToString(" ") { w -> w.trimEnd(')').trimStart('(').let { core -> w.replace(core, L.t(core)) } }, 13, C.text)); c.addView(u.text(L.t(s.why), 12.5, C.mut))
            c.addView(if (s.done) u.text("✓ " + L.t("Уже так"), 13, C.grn, true) else u.btn("Применить") { s.apply(P); Engine.changed(); Tip.show(this, L.t("Готово:") + " " + L.t(s.title)); show() }) }
        return c }

    /** Подъёмы низа складываются больше чем на +12 дБ — предупредить, кто сколько даёт, и предложить сгладить. */
    fun MainActivity.stackWarn(c: LinearLayout) {
        val (tot, parts) = P.stackLow()
        fun line(t: Double, ps: List<Pair<String, Double>>) = L.t("Подъёмы низа складываются: до") + " +" + String.format("%.1f", t).replace('.', ',') + " " + L.t("дБ") + " " + L.t("на тихой громкости") + " (" +
            ps.joinToString(", ") { L.t(it.first) + " +" + String.format("%.1f", it.second).replace('.', ',') } + ")."
        // только что сгладили и с тех пор не трогали — показать «было → стало» прямо здесь
        if (stackDone.isNotEmpty() && kotlin.math.abs(stackAfter - tot) < 0.05) { c.addView(u.note(stackDone, 1)); return }
        stackDone = ""
        if (tot < 12.0 || parts.size < 2) return
        c.addView(u.note(line(tot, parts) + " " + L.t("На громкости это может перегружать динамики и хрипеть."), 2))
        c.addView(u.btn("Сгладить наложение") {
            val ch = P.smoothStack(); val (t2, p2) = P.stackLow()
            stackAfter = t2
            stackDone = "✓ " + L.t("Сглажено:") + " +" + String.format("%.1f", tot).replace('.', ',') + " → +" + String.format("%.1f", t2).replace('.', ',') + " " + L.t("дБ") + " " + L.t("на тихой громкости") + "\n" +
                (if (ch.isEmpty()) L.t("Менять было нечего — всё уже так.") else ch.joinToString("\n") { "• " + L.t(it.substringBefore(":")) + (if (":" in it) ":" + it.substringAfter(":") else "") }) +
                (if (p2.isNotEmpty()) "\n" + L.t("Сейчас:") + " " + p2.joinToString(", ") { L.t(it.first) + " +" + String.format("%.1f", it.second).replace('.', ',') } else "") +
                (if (t2 > 11.5) "\n" + L.t("Остальное — эквалайзер и каналы (подгонка под салон): их не трогаю, убавь вручную, если хрипит.") else "")
            Engine.changed(); show() })
    }
    /** Выбор исполнителя наверху карточки: только доступные варианты, порядок — DSP магнитолы, Android, движок. */
    /** Ряд «Кто делает» и его пояснения — не заголовок карточки (по заголовку карточка уходит в свою подвкладку). */
    object ExecTag
    fun <T : View> execMark(v: T): T = v.apply { tag = ExecTag }
    fun MainActivity.execRow(c: LinearLayout, feat: String) {
        val chipFx = P.huDelay && (Ak7604.active(this) || DspLearn.chipKinds(this).any { it == "bb" || it == "ld" })
        // «Прямое управление DSP» + Shizuku: движок работает поверх чипа и эффектов Android — его можно выбрать и здесь
        val eng = (!P.direct && (Caps.engine(P) || Caps.canEngine(P))) || (P.direct && Caps.extras(P)); val loop = Dev.loop
        val opts = ArrayList<Triple<String, String, Boolean>>()   // id, подпись, выбран
        // «Прямое управление» без эквалайзера в чипе, петля играет: всё делает движок — выбирать нечего
        val selfEng = P.direct && P.directSelf() && loop
        when (feat) {
            // «DSP + движок»: бас-буст — чип, Loudness — движок (плавно по громкости, с запасом — чип на тихой не перегружается)
            "loud" -> { if (chipFx) opts.add(Triple("chip", "DSP магнитолы", P.chipFx && (!P.ldEng || !loop))); if (chipFx && eng && loop) opts.add(Triple("part", "DSP + движок", P.chipFx && P.ldEng))
                if (eng) opts.add(Triple("engine", "Движок", !P.chipFx || !chipFx)) }
            // тембр и «Бас» в «Прямом управлении»: подъём — в кривую чипа/Android (как раньше) или целиком движком
            "tone", "bass" -> if (P.direct && eng && !selfEng) { val curveBy = if (P.eqChipNow()) "chip" else "android"; val on = if (feat == "tone") P.toneEng else P.bassEng
                opts.add(Triple(curveBy, if (curveBy == "chip") "DSP магнитолы" else "Android", !on)); opts.add(Triple("engine", "Движок", on)) }
            // «Android + движок»: сжимает Android, а лимитер с мягкостью, просмотром вперёд и лимитером низа — движок поверх
            // ряд не прячется сам от своего выбора: раньше выбрали «Android + движок» → запускался движок → (без EQ в чипе) он брал всё
            // и ряд пропадал, вернуться было нельзя. Теперь при работающем движке «Android» — компрессор Android до петли, без его EQ
            "comp", "lim" -> if (P.direct) {
                if (selfEng) { val la = P.dynLoopAndroid && !P.dynEng
                    opts.add(Triple("android", "Android", la && !P.dynPart)); opts.add(Triple("part", "Android + движок", la && P.dynPart)); opts.add(Triple("engine", "Движок", !la)) }
                else { opts.add(Triple("android", "Android", (!P.dynEng && !P.dynPart) || !eng))
                    if (eng) { opts.add(Triple("part", "Android + движок", P.dynPart && !P.dynEng)); opts.add(Triple("engine", "Движок", P.dynEng)) } } }
                else if (!P.hp()) { val la = loop && P.dynLoopAndroid
                    opts.add(Triple("android", "Android", !loop || la)); if (eng) opts.add(Triple("engine", "Движок", loop && !la)) }
                else { if (!loop) opts.add(Triple("android", "Android", !P.dynEng)); if (eng) opts.add(Triple("engine", "Движок", P.dynEng || loop)) }
        }
        // Android делает только основное: что из карточки у него не работает — сказать прямо, а не молча игнорировать ручки
        if ((feat == "comp" || feat == "lim") && P.enabled && Caps.who(P, feat) == "android") {
            val head0 = c.childCount > 0 && c.getChildAt(0) is TextView
            c.addView(execMark(u.note(ShizukuBridge.say(if (feat == "comp") "Сейчас компрессор делает Android — основное: порог, степень, атака, восстановление, колено и компенсация (параллельное сжатие — приблизительно, через степень). RMS, «бас не управляет сжатием» (приблизительно) и отдельные настройки 3 полос — полностью только движком (Shizuku)."
                else "Сейчас лимитер делает Android — основное: потолок и отпускание (усиление на входе — бережно, половина и не больше +2 дБ; мягкость — приблизительно, через степень). Лимитер низа, «Не упираться в потолок», точная мягкость, удержание, просмотр вперёд и True Peak — «Android + движок» или «Движок» (Shizuku)."), 2)), if (head0) 1 else 0)
        }
        if (opts.size < 2) return
        val head = c.childCount > 0 && c.getChildAt(0) is TextView
        val r = u.flow(6); r.addView(u.text(L.t("Кто делает:"), 12.5, C.mut, true).apply { gravity = Gravity.CENTER_VERTICAL; minHeight = u.touch })
        for ((id, t, on) in opts) r.addView(tint(segBtn(t, on) {
            when (feat) { "loud" -> { P.chipFx = id != "engine"; P.ldEng = id == "part"; P.fxPick = if (P.chipFx) "chip" else "eng" } "tone" -> P.toneEng = id == "engine"; "bass" -> P.bassEng = id == "engine"
                else -> { P.dynLoopAndroid = id != "engine"; if (P.direct) { P.dynEng = id == "engine"; P.dynPart = id == "part" } } }
            Engine.changed(); Engine.route(); show() }, when (id) { "chip" -> PathCol.chip; "part" -> if (feat == "loud") PathCol.chip else PathCol.android; "android" -> PathCol.android; else -> PathCol.engine }, on))
        c.addView(execMark(r), if (head) 1 else 0)
        if (feat == "loud" && P.bbFold()) c.addView(execMark(u.mut(L.t("Бас-буст чипа — в кривой эквалайзера, его делает приложение до лимитера (та же частота и сила): блок бас-буста стоит в чипе после лимитера и без «Запаса под эквалайзер чипа» перегружал бы его (треск на басу)."))))
        if (feat == "loud" && P.chipFxNow() && !P.ldEngNow() && eng) c.addView(execMark(u.switch("Добавлять сверх чипа движком", P.ldShare, "Чип делает свой Loudness, а «Сколько добавлять на тихой» больше 100 % добавляет движок. Выключено — только чип, как раньше.") { P.ldShare = it; Engine.changed(); Engine.route(); show() }), if (head) 2 else 1)
        c.addView(execMark(u.text(ShizukuBridge.say(if (feat == "tone") "DSP магнитолы / Android — подъём тембра уходит в общую кривую (без мягкости и своей тонкомпенсации тембра). Движок — тембр целиком, с мягкостью и тонкомпенсацией (нужен Shizuku)."
            else if (feat == "bass") "DSP магнитолы / Android — подъём «Баса» делает общая кривая (с чипом без запаса — её подъёмы приложение до лимитера, чип только вырезает), а его компрессор, мягкость и защиту — движок до неё. Движок — «Бас» целиком: подъём идёт до компрессора и защиты динамиков (нужен Shizuku)."
            else if (feat == "loud") "Чип — Loudness и бас-буст после громкости. DSP + движок — бас-буст делает чип, а Loudness — движок: плавно по громкости, с запасом под подъём, чип на тихой не перегружается (нужен Shizuku). При смене на миг может щёлкнуть или чуть измениться громкость."
            else if (P.direct) "Android — компрессор и лимитер эффектами Android (основное). Android + движок — сжимает Android, а лимитер целиком (мягкость, просмотр вперёд, True Peak, лимитер низа, «не упираться в потолок») — движок поверх. Движок — оба целиком (нужен Shizuku). При смене на миг может щёлкнуть."
            else "Движок включится сам (нужен Shizuku) и дальше работает без переходов. При смене на миг может щёлкнуть или чуть измениться громкость."), 11.5, C.mut)), if (head) 2 else 1)
    }

    fun MainActivity.swallow(v: View) { v.setOnTouchListener { _, e -> if (e.actionMasked == android.view.MotionEvent.ACTION_UP) shizukuOffer(); true }
        if (v is ViewGroup) for (i in 0 until v.childCount) swallow(v.getChildAt(i)) }
    /** Что нужно, чтобы звук пошёл через приложение: установить / запустить Shizuku / разрешить / включить режим. */
    fun MainActivity.shizukuOffer() {
        if (offerOpen) return
        val (msg, btn) = when {
            // права оболочки уже есть (Shizuku или встроенный ADB) — сразу предложить режим
            Dev.shellOk() -> ShizukuBridge.say("Shizuku готов. Включить режим, где весь звук идёт через приложение?") to "Включить"
            // нет Shizuku — сначала свой встроенный ADB (ставить ничего не нужно), Shizuku — как вариант
            // встроенный ADB уже настраивали (сопряжение или автоподключение) — предложить его, а не Shizuku
            !Remote.isClient() && (AdbLocal.paired(this) || AdbLocal.auto(this)) -> "Встроенный ADB сейчас не подключён. Подключи его снова — ставить ничего не нужно." to "Встроенный ADB"
            !Dev.shzInstalled() && !Remote.isClient() -> "Для этого нужны права оболочки — root не нужен. Проще всего встроенный ADB: включить «Отладку по Wi‑Fi», один раз ввести код — дальше работает сам, как Shizuku. Или поставь Shizuku." to "Встроенный ADB"
            !Dev.shzInstalled() -> "Для этого нужен Shizuku — бесплатное приложение, root не нужен. Установи его, запусти через «Отладку по Wi‑Fi» и вернись сюда." to "Установить Shizuku"
            !Dev.shzRunning() -> "Shizuku установлен, но не запущен. Открой его и нажми «Запустить»." to "Открыть Shizuku"
            !Dev.shzGranted() -> "Shizuku запущен — разреши приложению DSP им пользоваться." to "Разрешить"
            else -> "Shizuku готов. Включить режим, где весь звук идёт через приложение?" to "Включить" }
        val b = AppAlert(this).setTitle(L.t(if (Dev.shellOk()) "Звук через приложение" else "Нужен Shizuku или встроенный ADB")).setMessage(L.t("Эта настройка работает, когда звук идёт через приложение.") + "\n\n" + L.t(msg))
            .setPositiveButton(L.t(btn)) { _, _ -> if (btn == "Встроенный ADB") openSheet(L.t("Встроенный ADB")) { adbCard() } else if (Dev.shellOk()) selectMode(if (P.huDelay) Mode.HU else Mode.SHIZUKU, false) else shizukuFlow() }
            .setNegativeButton(L.t("Не сейчас"), null).setOnDismissListener { offerOpen = false }
        if (Dev.root == true || (Dev.root == null && Dev.rootMaybe())) b.setNeutralButton(L.t("У меня root")) { _, _ -> selectMode(Mode.ROOT) }
        offerOpen = true; runCatching { b.show() }.onFailure { offerOpen = false } }

    fun MainActivity.matrixStatus(): Pair<String, Int> {
        if (!P.sceneOn) return "Задержки выключены — их делает магнитола. Включи, если магнитола без DSP или звук только с телефона." to 2
        val pl = "Встроенный плеер и тест — всегда с матрицей."
        val own = Dev.playing
        val others = if (Engine.captureOn && Engine.captured.isNotEmpty()) Engine.captured.values.joinToString { it.pkg.substringAfterLast('.') } else ""
        if (own) return ("✔ Матрица работает: встроенный плеер" + (if (others.isNotEmpty()) " и $others" else "") + ". Задержки и фильтры каналов звучат." +
            (if (P.mode == Mode.STEREO) "\nДругие приложения (Spotify, YouTube) — с EQ, без матрицы: режим «Без матрицы»." else if (others.isEmpty() && Engine.projection != null) "\nДругие приложения: жду плеер, который разрешает перехват (Spotify запрещает)." else "")) to 1
        return when {
            P.loopy() -> (if (Dev.loop) ShizukuBridge.say(if (P.mode == Mode.ROOT) "✔ Весь звук телефона идёт через DSP (root): матрица работает со всеми приложениями, включая Spotify. Оригинал не играет — клона нет." else "✔ Весь звук телефона идёт через DSP (Shizuku): матрица работает со всеми приложениями, включая Spotify. Оригинал не играет — клона нет.") else (if (P.mode == Mode.ROOT) "Root: ${if (Dev.root == true) "есть" else "проверяю"}. " else Dev.shzState().first.let { s -> if ("Shizuku" in s || "ADB" in s) s else "Shizuku: $s" } + ". ") + ShizukuBridge.status) to (if (Dev.loop) 1 else 2)
            P.mode == Mode.STEREO -> ShizukuBridge.say("Режим «Без матрицы»: другие приложения — с EQ Android, без задержек. $pl Для Spotify через свой движок и матрицу — режим «Весь звук через Shizuku» (или root на магнитоле).") to 2
            !Dev.proj -> "Матрица для других приложений ждёт разрешения на перехват звука — нажми «Разрешить». $pl" to 2
            Engine.captureOn && Engine.captured.isNotEmpty() -> "✔ Матрица работает: ${Engine.captured.values.joinToString { it.pkg.substringAfterLast('.') }}. Оригинал заглушён — клона нет." to 1
            else -> ((Engine.status.ifEmpty { "Матрица готова, жду плеер" }.replace("Матрица: жду плеер", "Матрица для других приложений: жду плеер")) + " " + pl + (if (Engine.blocked.isNotEmpty()) "\nБез матрицы сейчас: ${Engine.blocked.joinToString { it.substringAfterLast('.') }} — играют с EQ." else "")) to 2
        }
    }

    /** Автомобиль или наушники — что слушаем. Режимы не пересекаются: включил одно — настройки другого движок не трогает (и они сохраняются). */
    fun MainActivity.listenChips(): List<View> = listOf(
        u.chip("🚗  Автомобиль", !P.hp()) { if (P.hp()) { goListen("car"); show() } },
        u.chip("🎧  Наушники", P.hp()) { if (!P.hp()) { goListen("hp"); show() } })
    /** Машина ↔ наушники: у каждого свой звук (EQ, тембр, loudness, бас, динамика); машина возвращается такой, какой была. */
    fun MainActivity.goListen(to: String) { if (P.hp() == (to == "hp")) return
        // пульт: «где слушаю» вместе с «Прямым управлением» магнитолы — переключает она сама
        // «Наушники» в режиме пульта — это наушники у ТЕЛЕФОНА: пульт выключаем (телефону — его настройки) и слушаем в наушниках
        if (to == "hp" && HuCtl.hpFromRemote(this)) { Tip.show(this, L.t("📱 Пульт выключен, 🎧 телефон — в режиме «Наушники». На магнитоле всё осталось как было."), true); return }
        if (Remote.isClient()) { Remote.cmd(this, "listen", to); return }
        HuCtl.listen(this, to, this) }
    /** На низком экране выбор «Автомобиль / Наушники» уже стоит в ряду вкладок — отдельной строки нет. */
    fun MainActivity.listenRow(): View {
        val hide = lowScreen() && !Skin.modern && soundTab == "scene" && page == "sound"
        val r = u.row(8); if (!hide) for (c in listenChips()) r.addView(c)
        return HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(r); if (hide) visibility = View.GONE }
    }
    /** Громкость DSP: ползунок, «двойная громкость» петли и сохранённые варианты «как понравилось». */
    /** Пресеты мастера — ряд кнопок (есть во всех темах: в карточке громкости и на главном экране «Студии»). */
    /** Режим чипа AK7604 доступен: «DSP магнитолы» и проба прошла. */
    fun MainActivity.chipOk() = P.huDelay && (Ak7604.active(this) || DspLearn.chipKinds(this).any { it == "eq" || it == "bb" || it == "ld" })
    fun MainActivity.eqChipBtn(): View = segBtn("DSP магнитолы", P.eqChip && chipOk()) { P.eqChip = true; P.eqLin = false; P.eqPick = "chip"; Engine.changed(); Tip.show(this, L.t("Эквалайзер — с чипом магнитолы: вырезы делает чип (шаг 1 дБ), подъёмы — приложение до лимитера, чтобы чип не перегружался. С «Запасом под эквалайзер чипа» всю кривую делает чип.")); show() }
