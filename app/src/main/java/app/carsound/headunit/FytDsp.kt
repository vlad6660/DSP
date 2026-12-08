package app.carsound

import android.content.Context
import java.util.concurrent.ConcurrentHashMap

/**
 * Эксперимент: задержки (и по желанию уровни) каналов чипа AK7604 на магнитолах FYT — через ту же службу com.syu.ms,
 * что и баланс с эквалайзером ([HeadUnit.Fyt]). Команды взяты из кода самой службы (com.syu.ms, драйвер C7604, сборка 2021-11-11):
 *  • команда 32 [канал, 0…100] — задержка канала: 0…100 → 0…384 отсчёта (0…8 мс при 48 кГц); ответ — обновление 34 [канал, значение];
 *  • команда 55 [0] — уровни каналов отдельно от баланса, 55 [1] — снова от баланса; ответ — 55 [1|0];
 *  • команда 53 [канал, 0…16] — уровень канала: 8 и выше — полный, ниже — ступени тише, 0 — тишина; ответ — 53 [канал, значение].
 * Каналы: ПЛ 69632 · ПП 73728 · ЗЛ 135168 · ЗП 139264.
 *
 * Те же команды задержки (32 → ответ 34, те же коды каналов) есть и у двух других драйверов этой службы:
 *  • 6 — ADI (C32107): только при включённом «звуковом поле» (ответ 32 = 1) и режиме 33 = 0: 0…100 → 0…384 отсчёта;
 *  • 10 — ADI (C32107S): при режиме 33 = 1: 0…160 → 0…384 отсчёта.
 * Уровни каналов (53/55) — только у AK7604: у остальных другая шкала, её без живой магнитолы не проверить.
 *
 * Предлагается, только если магнитола сама сообщила: звуковой драйвер — один из этих (обновление 1), нужный режим и
 * текущие задержки всех четырёх каналов. Каждая команда проверяется по ответу магнитолы; не подтвердилось —
 * всё возвращается как было и эксперимент выключается сам. Заводские значения запоминаются до первой команды.
 */
object FytDsp {
    val CHC = intArrayOf(69632, 73728, 135168, 139264)
    private val CHS = setOf(65536, 69632, 73728, 131072, 135168, 139264)
    const val C_DLY = 32; const val U_DLY = 34; const val C_GAIN = 53; const val U_GAIN = 53; const val C_INDEP = 55; const val U_INDEP = 55
    const val U_STEREO = 64; const val U_CHIP = 1; const val U_FIELD = 32; const val U_MODE = 33; const val CHIP_AK7604 = 11
    /** Задержка 384 отсчёта = 8 мс (48 кГц) — у всех трёх драйверов при поддержанном режиме. */
    const val MS_MAX = 8.0
    /** Обновления, на которые подписываемся (только чтение — служба присылает текущие значения сразу после подписки). */
    val WATCH = intArrayOf(U_DLY, U_GAIN, U_INDEP, U_STEREO, U_FIELD, U_MODE)
    /** Драйвер чипа: имя, верх шкалы задержки (= 8 мс), умеет ли уровни каналов. */
    class Prof(val name: String, val max: Int, val levels: Boolean) { val perMs get() = max / MS_MAX }
    /** Что за чип, по словам самой магнитолы, — и подходит ли режим. null — задержки чипом не предлагаем. */
    fun prof(): Prof? = if (Remote.isClient()) Dev.ho("fyt").optJSONObject("pf")?.let { Prof(it.optString("n"), it.optInt("max"), it.optBoolean("lv")) } else profHere()
    private fun profHere(): Prof? = when (chip) {
        CHIP_AK7604 -> if (stereo == 1) Prof("AK7604", 100, true) else null
        6 -> if (field == 1 && mode == 0) Prof("ADI (C32107)", 100, false) else null
        10 -> if (mode == 1) Prof("ADI (C32107S)", 160, false) else null
        else -> null }

    @Volatile var chip = -1; @Volatile var stereo = -1; @Volatile var indep = -1; @Volatile var field = -1; @Volatile var mode = -1
    /** Канал → значение, как прислала магнитола: задержка 0…100, уровень 0…16 (16 — громче всего). */
    val dly = ConcurrentHashMap<Int, Int>(); val gain = ConcurrentHashMap<Int, Int>()
    /** Сразу после подписки служба присылает уровни так, как хранит драйвер (16 − уровень), дальше — сам уровень. */
    @Volatile var flushUntil = 0L
    // для тестов: своя «магнитола» и часы
    @Volatile var tx: ((Int, IntArray) -> Boolean)? = null
    @Volatile var echoMs = 900L
    private fun send(code: Int, vararg a: Int): Boolean = tx?.invoke(code, a) ?: HeadUnit.Fyt.cmd(code, *a)
    private val lock = Object()

    /** Обновление от модуля SOUND (вызывается из обратного вызова [HeadUnit.Fyt]). */
    fun onUpdate(code: Int, ints: IntArray) {
        when (code) {
            U_CHIP -> ints.getOrNull(0)?.let { chip = it }
            U_STEREO -> ints.getOrNull(0)?.let { stereo = it }
            U_INDEP -> ints.getOrNull(0)?.let { indep = it }
            U_FIELD -> if (ints.size == 1) field = ints[0]
            U_MODE -> if (ints.size == 1) mode = ints[0]
            U_DLY -> if (ints.size >= 2 && ints[0] in CHS) dly[ints[0]] = ints[1]
            U_GAIN -> if (ints.size >= 2 && ints[0] in CHS) gain[ints[0]] = if (System.currentTimeMillis() < flushUntil) 16 - ints[1] else ints[1]
            else -> return
        }
        synchronized(lock) { lock.notifyAll() }
    }
    /** Перед подпиской на уровни: ответы ближайших 1,5 с — «как хранит драйвер». */
    fun subscribing() { flushUntil = System.currentTimeMillis() + 1500 }
    private fun await(ok: () -> Boolean): Boolean { val t0 = System.currentTimeMillis()
        synchronized(lock) { while (!ok()) { val left = echoMs - (System.currentTimeMillis() - t0); if (left <= 0) return false; lock.wait(minOf(left, 50)) } }; return true }

    /** Магнитола сама сказала, какой у неё драйвер чипа, и отдала задержки всех четырёх каналов в его шкале. */
    fun canDelay(): Boolean { if (Remote.isClient()) return Dev.ho("fyt").optBoolean("canD"); val pf = prof() ?: return false; return CHC.all { (dly[it] ?: -1) in 0..pf.max } }
    fun canGain() = if (Remote.isClient()) Dev.ho("fyt").optBoolean("canG") else canDelay() && prof()?.levels == true && indep in 0..1 && CHC.all { (gain[it] ?: -1) in 0..16 }

    private fun pr(c: Context) = c.getSharedPreferences("fytdsp", 0)
    /** Включено человеком (эксперимент). */
    fun wanted(c: Context) = if (Remote.isClient()) Dev.ho("fyt").optBoolean("want") else pr(c).getBoolean("on", false)
    fun on(c: Context) = if (Remote.isClient()) Dev.ho("fyt").optBoolean("on") else wanted(c) && canDelay() && !pr(c).getBoolean("bad", false)
    fun lvlWanted(c: Context) = if (Remote.isClient()) Dev.ho("fyt").optBoolean("lvl") else pr(c).getBoolean("lvl", false)
    fun lvlOn(c: Context) = on(c) && lvlWanted(c) && canGain()
    /** Почему эксперимент выключился сам (магнитола не подтвердила команду) — текстом, или null. */
    fun badWhy(c: Context): String? = if (Remote.isClient()) Dev.ho("fyt").optString("bad").takeIf { it.isNotEmpty() } else if (pr(c).getBoolean("bad", false)) whyText(pr(c).getString("why", "") ?: "") else null
    /** Причина («dly0», «lvl2», «indep») → текст на языке приложения. */
    fun whyText(code: String): String { val ch = code.drop(3).toIntOrNull()?.let { L.t(DspLearn.CH.getOrElse(it) { "?" }) } ?: ""
        return when { code.startsWith("dly") -> L.t("магнитола не подтвердила задержку канала") + " " + ch
            code.startsWith("lvl") -> L.t("магнитола не подтвердила уровень канала") + " " + ch
            else -> L.t("магнитола не перешла на уровни каналов отдельно от баланса") } }
    fun setOn(c: Context, on: Boolean) { pr(c).edit().putBoolean("on", on).remove("bad").remove("why").apply(); resend() }
    fun setLvl(c: Context, on: Boolean) { pr(c).edit().putBoolean("lvl", on).apply(); resend() }

    private val pool = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "cs-fyt").apply { isDaemon = true } }
    private val pend = java.util.concurrent.atomic.AtomicReference<Params?>(null)
    private val sentD = arrayOfNulls<Int>(4); private val sentG = arrayOfNulls<Int>(4)
    @Volatile var lastPush = ""
    /** Какой-то канал хочет задержку больше 8 мс — чип столько не умеет, урезано до 8. */
    @Volatile var over = false
    /** Команда не ушла (служба FYT не подключена) — отправить, когда подключится. */
    @Volatile var pending = false
    fun resend() { sentD.fill(null); sentG.fill(null) }

    /** Значения приложения → в чип. Пачки склеиваются: пока пишем — копится только последнее. */
    fun push(c: Context, p: Params) { if (Remote.isClient()) return; 
        if (pend.getAndSet(p.copy()) != null) return
        pool.execute { Thread.sleep(60); val q = pend.getAndSet(null) ?: return@execute; runCatching { apply(c, q) }.onFailure { lastPush = "✖ " + it.message } }
    }
    /** Сразу (для тестов и проверки после сна). */
    fun pushNow(c: Context, p: Params) = apply(c, p)

    /** Уровень приложения (дБ, чип умеет только убавлять) → ступень чипа: 8 — полный, ниже — ступени ≈ 3 дБ, 0 — тишина. */
    fun step(db: Double, quiet: Boolean) = if (quiet) 0 else (8 + Math.round(db / 3.0).toInt()).coerceIn(1, 8)

    @Synchronized private fun apply(c: Context, q: Params) {
        if (!on(c)) return
        val pf = prof() ?: return
        saveStock(c)
        val ms = q.finalMs4(); over = ms.any { it > MS_MAX + 0.04 }
        var n = 0
        for (i in 0..3) { val v = Math.round(ms[i] * pf.perMs).toInt().coerceIn(0, pf.max); val ch = CHC[i]
            if (dly[ch] == v) { sentD[i] = v; continue }
            if (!send(C_DLY, ch, v)) { pending = true; lastPush = "✖ " + L.t("служба FYT не отвечает — отправлю, когда подключится"); return }
            // ответ магнитолы: задержка канала стала той, что послали (не дождались — ещё раз, потом — назад и выключить)
            if (!await { dly[ch] == v }) { send(C_DLY, ch, v); if (!await { dly[ch] == v }) { fail(c, "dly$i"); return } }
            sentD[i] = v; n++; touch(c) }
        if (lvlOn(c)) {
            if (indep != 0) { send(C_INDEP, 0); if (!await { indep == 0 }) { fail(c, "indep"); return }; touch(c); pr(c).edit().putBoolean("tI", true).apply() }
            val off = maxOf(0.0, q.corners.maxOf { it.db })
            for (i in 0..3) { val cr = q.corners[i]; val ch = CHC[i]
                val g = step(cr.db - off, cr.mute || (q.solo in 0..3 && q.solo != i))
                if (gain[ch] == g) { sentG[i] = g; continue }
                send(C_GAIN, ch, g)
                if (!await { gain[ch] == g }) { send(C_GAIN, ch, g); if (!await { gain[ch] == g }) { fail(c, "lvl$i"); return } }
                sentG[i] = g; n++; touch(c) }
        } else if (pr(c).getBoolean("tI", false)) restoreLevels(c)
        pending = false
        lastPush = "✔ " + L.t("в чипе") + " " + pf.name + ": " + (0..3).joinToString(" · ") { L.t(DspLearn.CH[it]) + " " + String.format(java.util.Locale.US, "%.2f", (dly[CHC[it]] ?: 0) / pf.perMs) + " " + L.t("мс") } +
            (if (over) " · " + L.t("урезано до 8 мс") else "")
    }
    private fun touch(c: Context) { if (!pr(c).getBoolean("t", false)) pr(c).edit().putBoolean("t", true).apply() }
    /** Не подтвердилось — всё назад, эксперимент выключается сам (человек видит почему). */
    private fun fail(c: Context, why: String) {
        lastPush = "✖ " + whyText(why) + " — " + L.t("вернул как было и выключил")
        pr(c).edit().putBoolean("bad", true).putString("why", why).apply()
        restoreNow(c); Engine.note("FYT: $why — эксперимент выключен")
        runCatching { android.os.Handler(android.os.Looper.getMainLooper()).post { runCatching { Engine.changed(false) } } }
    }

    /** Заводские значения — один раз, до первой команды: задержки, уровни и режим уровней. */
    private fun saveStock(c: Context) {
        if (pr(c).contains("stock")) return
        val o = org.json.JSONObject().put("d", org.json.JSONArray(CHC.map { dly[it] ?: 0 })).put("i", indep)
        if (CHC.all { gain.containsKey(it) }) o.put("g", org.json.JSONArray(CHC.map { gain[it] }))
        pr(c).edit().putString("stock", o.toString()).apply()
    }
    private fun stock(c: Context) = pr(c).getString("stock", null)?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
    private fun restoreLevels(c: Context) {
        val o = stock(c); val si = o?.optInt("i", 1) ?: 1
        if (si == 0) o?.optJSONArray("g")?.let { a -> for (i in 0..3) send(C_GAIN, CHC[i], a.getInt(i).coerceIn(0, 16)) }
        else send(C_INDEP, 1)   // уровни снова от баланса — служба сама пересчитает их, как было
        sentG.fill(null); pr(c).edit().remove("tI").apply()
    }
    /** Вернуть заводские задержки и уровни (по кнопке «Как было» и при выключении режима). */
    fun restore(c: Context) { if (Remote.isClient() || !pr(c).getBoolean("t", false)) return; pool.execute { runCatching { restoreNow(c) } } }
    @Synchronized private fun restoreNow(c: Context) {
        val o = stock(c)
        val mx = prof()?.max ?: 100
        o?.optJSONArray("d")?.let { a -> for (i in 0..3) { val v = a.getInt(i).coerceIn(0, mx); if (dly[CHC[i]] != v) send(C_DLY, CHC[i], v) } }
        if (pr(c).getBoolean("tI", false) || (o != null && o.optInt("i", 1) == 1 && indep == 0)) restoreLevels(c)
        resend(); pr(c).edit().remove("t").remove("tI").remove("stock").apply()
        Engine.note("FYT: заводские задержки возвращены")
    }

    /** Сверка после сна магнитолы и переподключения: магнитола сама вернула своё (или не дошло) — отправить заново только расходящееся. */
    fun verify(c: Context, p: Params): Int {
        if (!on(c)) return 0
        var n = 0
        for (i in 0..3) { val s = sentD[i] ?: continue; if (dly[CHC[i]] != s) { sentD[i] = null; n++ } }
        if (lvlOn(c)) { if (indep != 0 && sentG.any { it != null }) { sentG.fill(null); n++ }
            for (i in 0..3) { val s = sentG[i] ?: continue; if (gain[CHC[i]] != s) { sentG[i] = null; n++ } } }
        if (n > 0 || pending) pushNow(c, p)
        return n
    }
    /** Задержки чипа → в приложение («⬇ Забрать»). */
    fun importTo(p: Params): Boolean { val pf = prof() ?: return false; if (!canDelay()) return false; for (i in 0..3) p.corners[i].ms = (dly[CHC[i]] ?: 0) / pf.perMs; p.delaySrc = "manual"; return true }

    /** Для отчёта и архива «Глубокой проверки»: что магнитола сообщила о чипе. */
    fun describe(): String { fun t(x: String) = L.t(x)
        val parts = listOf(t("драйвер") + "=" + (if (chip < 0) "?" else chip.toString()) + (prof()?.let { " (${it.name})" } ?: ""),
            t("поле") + "=$field", t("режим") + "=$mode",
            t("задержки") + "=" + CHC.joinToString(",") { dly[it]?.toString() ?: "?" },
            t("уровни") + "=" + CHC.joinToString(",") { gain[it]?.toString() ?: "?" },
            t("уровни отдельно") + "=" + when (indep) { 0 -> t("да"); 1 -> t("нет (от баланса)"); else -> "?" },
            t("задержки включены") + "=" + when (stereo) { 1 -> t("да"); 0 -> t("нет"); else -> "?" })
        return "FYT: " + parts.joinToString(" · ") + " → " + t(if (canDelay()) "задержки чипом можно" else "задержки чипом — нет") }
}
