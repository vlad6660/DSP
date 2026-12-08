package app.carsound

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Устройство, которым сейчас управляем. Обычно — это же устройство. На телефоне-пульте — магнитола: что у неё есть и в каком
 * она состоянии (чип, выученные регуляторы, DSP FYT / Topway, Shizuku, петля, перехват, 4 канала…), присылает она сама
 * (Remote._caps — собирает collect() на магнитоле), и экраны пульта показывают ровно то же, что её экран.
 * Действия с последствиями (режим, «Прямое управление», выходы, чип) пульт не делает у себя — отправляет магнитоле (HuCtl).
 */
object Dev {
    private val EMPTY = JSONObject()
    /** Пульт: состояние магнитолы (ещё ни разу не связывались — пусто); null — управляем этим устройством. */
    fun h(): JSONObject? = if (Remote.isClient()) (Remote.hostCaps ?: EMPTY) else null
    val remote: Boolean get() = Remote.isClient()
    fun hb(k: String): Boolean = h()?.optBoolean(k) == true
    fun hs(k: String): String = h()?.optString(k) ?: ""
    fun ho(k: String): JSONObject = h()?.optJSONObject(k) ?: EMPTY
    private inline fun b(k: String, local: () -> Boolean): Boolean { val x = h() ?: return runCatching { local() }.getOrDefault(false); return x.optBoolean(k) }

    // ── звук через приложение: Shizuku, петля, root, перехват, плеер ──
    val loop: Boolean get() = b("loop") { ShizukuBridge.looping }
    fun shzInstalled() = b("shzI") { ShizukuBridge.installed() }
    fun shzRunning() = b("shzR") { ShizukuBridge.running() }
    fun shzGranted() = b("shzG") { ShizukuBridge.granted() }
    /** Права оболочки: Shizuku или встроенный ADB. */
    fun shellOk(): Boolean = h()?.let { it.optBoolean("shellOk", it.optBoolean("shzG")) } ?: runCatching { ShizukuBridge.shellOk() }.getOrDefault(false)   // старая магнитола без этого поля — как Shizuku
    /** Что даёт права оболочки сейчас: «Shizuku», «ADB» (встроенный) или «Shizuku/ADB» (ничего) — для подписей. */
    fun shellName(): String = h()?.let { x -> x.optString("shellName").ifEmpty { if (x.optBoolean("shzG")) "Shizuku" else "Shizuku/ADB" } } ?: runCatching { ShizukuBridge.shellName() }.getOrDefault("Shizuku/ADB")
    fun shzState(): Pair<String, Int> = h()?.let { it.optString("shzS", "нет связи") to it.optInt("shzK", 2) } ?: ShizukuBridge.state()
    val hold: Boolean get() = b("hold") { ShizukuBridge.hold }
    /** Громкость кнопок/крутилки: деление, максимум, видна ли (менялась хоть раз), дБ, секунд с последней смены (−1 — не менялась в этом запуске). */
    class Vol(val idx: Int, val max: Int, val seen: Boolean, val db: Double, val ago: Long, val chip: Boolean)
    fun vol(c: Context): Vol = h()?.let { Vol(it.optInt("vI", -1), it.optInt("vM", 0), it.optBoolean("vS"), it.optDouble("vDb", 0.0), it.optLong("vAgo", -1L), it.optBoolean("vChip")) }
        ?: run { VolWatch.load(c); Vol(VolWatch.idx, VolWatch.max, VolWatch.seen, Procs.volDb, if (VolWatch.changedAt == 0L) -1L else (android.os.SystemClock.elapsedRealtime() - VolWatch.changedAt) / 1000, Procs.chipVol) }
    /** Сбои вывода: за последнюю минуту и всего с запуска (на пульте — с магнитолы). */
    fun xrun(): Pair<Int, Int> = h()?.let { it.optInt("xr") to it.optInt("xrT") } ?: (Xrun.perMin() to Xrun.total)
    /** Доходит ли играющий звук до движка ([SoundRoute]): код и имена приложений; на пульте — как на магнитоле. */
    fun route(c: Context): Pair<String, List<String>> = h()?.let { x -> x.optString("rt") to (x.optJSONArray("rtA")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()) }
        ?: runCatching { val r = SoundRoute.now(c, Engine.p); r.code to r.apps.map { SoundRoute.label(c, it) } }.getOrDefault("" to emptyList())
    fun bits(): Int = h()?.optInt("bits", 32) ?: ShizukuBridge.bits()
    val capture: Boolean get() = b("cap") { Engine.captureOn }
    val playing: Boolean get() = b("ply") { Engine.player?.playing == true }
    val proj: Boolean get() = b("proj") { Engine.projection != null }
    /** root: true — есть, false — нет, null — не проверяли. */
    val root: Boolean? get() = h()?.let { if (it.has("root")) it.optBoolean("root") else null } ?: Root.known
    fun rootShz() = b("rootS") { Root.shizukuRoot() }
    fun rootMaybe() = b("rootM") { Root.maybe() }
    fun hasGlobal() = b("glob") { SessionFx.hasGlobal() }
    fun sessions(): Int = h()?.optInt("ses") ?: SessionFx.sessions().size
    fun dump(c: Context) = b("dump") { Sessions.hasDump(c) }
    fun lastGrant(): String = h()?.optString("lastG") ?: ShizukuBridge.lastGrant
    val loopBad: Boolean get() = b("lpBad") { Engine.p.loopBad }
    val submixBad: Boolean get() = b("sxBad") { Engine.p.submixBad }
    /** Значения не дошли до DSP магнитолы: 1 — Shizuku не запущен, 2 — магнитола не приняла (имена — pendNames). */
    fun pendWhy(): Int = h()?.optInt("pendW") ?: DspLearn.pendingWhy
    fun pendNames(): String = h()?.optString("pendN") ?: DspLearn.pendingNames
    /** Есть DSP магнитолы, которым приложение умеет управлять (как MainActivity.dspFound). */
    fun found(c: Context): Boolean = b("found") { foundHere(c) }
    private fun foundHere(c: Context) = runCatching { Ak7604.present(c) || Ak7604.active(c) }.getOrDefault(false) || DspLearn.delayKnobs(c).any { it != null } || runCatching { HeadUnit.Fyt.canUse() }.getOrDefault(false)
    /** Пульт: приложения магнитолы, к которым можно цепляться принудительно (пакет, имя). */
    fun apps(): List<Pair<String, String>>? = h()?.let { x -> x.optJSONArray("apps")?.let { a -> (0 until a.length()).mapNotNull { i -> a.optJSONArray(i)?.let { it.optString(0) to it.optString(1) } } }
        ?: Engine.p.forced.map { it to it } }   // магнитола ещё не прислала список — хотя бы уже отмеченные
    /** Музыкальные приложения устройства (известные + с категорией «музыка») и уже отмеченные — для «Принудительно цеплять». */
    fun musicApps(c: Context, p: Params): List<Pair<String, String>> {
        val known = listOf("com.spotify.music", "ru.yandex.music", "com.vkontakte.android", "com.uma.musicvk", "com.google.android.apps.youtube.music", "com.google.android.youtube", "deezer.android.app", "com.soundcloud.android", "com.apple.android.music", "com.aspiro.tidal", "com.zvooq.openplay", "com.maxmpz.audioplayer", "com.aimp.player", "ru.mts.music.android", "com.amazon.mp3", "org.telegram.messenger")
        val pm = c.packageManager; val out = LinkedHashMap<String, String>()
        for (k in known) runCatching { out[k] = pm.getApplicationLabel(pm.getApplicationInfo(k, 0)).toString() }
        runCatching { pm.queryIntentActivities(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_APP_MUSIC), 0).forEach { out[it.activityInfo.packageName] = it.loadLabel(pm).toString() } }
        for (k in p.forced) if (k !in out) out[k] = k
        return out.toList() }
    /** Пульт: проверка 4 каналов на магнитоле (текст, вид) и рабочий способ (id). */
    fun quadVerdict(): Pair<String, Int>? = h()?.let { it.optString("qV", "Проверка 4 каналов — на экране магнитолы (Настройки → «4 канала»).") to it.optInt("qK", 2) }
    fun quadOkId(): String? = h()?.optString("qOk")?.takeIf { it.isNotEmpty() }

    // ── что магнитола сказала в ответ на команду пульта ──
    @Volatile var sayN = 0; @Volatile var sayT = ""

    /** Магнитола: всё, что пульту нужно, чтобы показать её экраны как есть. Собирается в главном потоке (дёшево: без чтения чипа). */
    fun collect(c: Context, p: Params): JSONObject { val o = JSONObject()
        fun put(k: String, f: () -> Any?) { runCatching { f()?.let { o.put(k, it) } } }
        val ak = runCatching { Ak7604.active(c) }.getOrDefault(false); val kinds = runCatching { DspLearn.chipKinds(c) }.getOrDefault(emptySet())
        o.put("ak", ak).put("kinds", JSONArray(kinds.toList())).put("dly", p.huDly).put("hd", p.huDelay).put("dir", p.direct).put("mode", p.mode.name)
        put("chip") { when { ak -> "AK7604"; TwDsp.present() && TwDsp.knownChip(c) >= 0 -> "Topway " + TwDsp.chipName(TwDsp.knownChip(c)); kinds.isNotEmpty() -> L.t("выученный"); else -> "" } }
        put("ver") { c.packageManager.getPackageInfo(c.packageName, 0).versionName }
        // чип AK7604
        put("akP") { Ak7604.present(c) }; put("akK") { Ak7604.known(c) }; put("akR") { Ak7604.reachable() }; put("akV") { Ak7604.viaShizuku() }
        if (ak) { put("xo") { Ak7604.xoverInfo() }; put("akLast") { Ak7604.lastPush } }
        // выученные регуляторы: задержки и каналы по углам, имена всех
        put("dk") { JSONArray(DspLearn.delayKnobs(c).map { it != null }) }
        put("kk") { val k = JSONObject(); for (kind in listOf("lvl", "inv", "hp", "lp")) k.put(kind, JSONArray(DspLearn.kindKnobs(c, kind).map { it != null })); k }
        put("kn") { JSONArray(DspLearn.knobs(c).map { it.name }) }
        put("hw") { val y = JSONObject(); val st = c.getSharedPreferences("ui", 0); for (k in DspLearn.knobs(c).filter { it.name in HuCtl.HW }) y.put(k.name, st.getBoolean("hw_${k.key}", false)); y }
        put("ready") { DspLearn.ready() }; put("done") { DspLearn.isDone(c) }
        put("found") { foundHere(c) }
        put("pendW") { DspLearn.pendingWhy }; put("pendN") { DspLearn.pendingNames }
        // DSP FYT: родной (баланс, EQ, тонкомпенсация) и каналы чипа
        put("fyt") { val f = HeadUnit.Fyt; val y = JSONObject()
            y.put("use", f.canUse()).put("act", f.active).put("cal", f.calibrated).put("calg", f.calibrating).put("stOk", f.state.ok)
            y.put("canD", FytDsp.canDelay()).put("canG", FytDsp.canGain()).put("want", FytDsp.wanted(c)).put("on", FytDsp.on(c)).put("lvl", FytDsp.lvlWanted(c))
            y.put("over", FytDsp.over).put("last", FytDsp.lastPush); FytDsp.badWhy(c)?.let { y.put("bad", it) }
            FytDsp.prof()?.let { pf -> y.put("pf", JSONObject().put("n", pf.name).put("max", pf.max).put("lv", pf.levels)) }
            if (f.active && f.calibrated) y.put("ctls", JSONArray().apply { for (x in f.ctls.filter { it.ok }) { val v = x.cur() ?: continue
                put(JSONObject().put("k", x.key).put("t", x.title).put("min", x.min).put("max", x.max).put("v", v)) } })
            y }
        put("flat") { DspLearn.flatWanted(c) }
        // Topway: EQ чипа через TWUtil
        put("tw") { val y = JSONObject(); val pr = TwDsp.present(); y.put("p", pr)
            if (pr) { val t = TwDsp.knownChip(c); y.put("t", t).put("w", TwDsp.wanted(c)).put("on", TwDsp.on(c)).put("d", TwDsp.describe(c)); TwDsp.badWhy(c)?.let { y.put("bad", it) }
                if (t >= 0) y.put("max", TwDsp.maxDb(t)) }
            y }
        // звук через приложение
        put("loop") { ShizukuBridge.looping }; put("shzI") { ShizukuBridge.installed() }; put("shzR") { ShizukuBridge.running() }; put("shzG") { ShizukuBridge.granted() }; put("shellOk") { ShizukuBridge.shellOk() }; o.put("shellName", runCatching { ShizukuBridge.shellName() }.getOrDefault("Shizuku/ADB"))
        put("shzS") { ShizukuBridge.state().first }; put("shzK") { ShizukuBridge.state().second }; put("hold") { ShizukuBridge.hold }; put("bits") { ShizukuBridge.bits() }
        put("lastG") { ShizukuBridge.lastGrant }
        put("cap") { Engine.captureOn }; put("ply") { Engine.player?.playing == true }; put("proj") { Engine.projection != null }
        Root.known?.let { r -> o.put("root", r) }; put("rootS") { Root.shizukuRoot() }; put("rootM") { Root.maybe() }
        put("glob") { SessionFx.hasGlobal() }; put("ses") { SessionFx.sessions().size }; put("dump") { Sessions.hasDump(c) }
        put("lpBad") { p.loopBad }; put("sxBad") { p.submixBad }
        // громкость кнопок/крутилки магнитолы: деление, максимум, видна ли приложению, дБ, сколько секунд назад меняли
        put("vI") { VolWatch.idx }; put("vM") { VolWatch.max }; put("vS") { VolWatch.seen }; put("vDb") { Procs.volDb }; put("vChip") { Procs.chipVol }
        put("vAgo") { if (VolWatch.changedAt == 0L) -1L else (android.os.SystemClock.elapsedRealtime() - VolWatch.changedAt) / 1000 }
        // сбои вывода за минуту (треск от нехватки процессора) и всего с запуска
        put("xr") { Xrun.perMin() }; put("xrT") { Xrun.total }
        // доходит ли звук до движка магнитолы: код и подписи приложений (пульт показывает то же, что экран магнитолы)
        runCatching { val r = SoundRoute.now(c, p); o.put("rt", r.code); o.put("rtA", JSONArray(r.apps.map { SoundRoute.label(c, it) })) }
        // 4 канала: рабочий способ и вывод проверки (текст — как на экране магнитолы)
        put("qOk") { Out.ways.firstOrNull { p.quadRes.optString(it.id) == "ok" }?.id ?: "" }
        // вывод проверки — только когда магнитола его уже посчитала (первый подсчёт открывает выходы — не в каждой посылке)
        NoCrash.act?.let { a -> if (a.quadCl != null || o.optString("qOk").isNotEmpty()) runCatching { val (t, k) = a.quadVerdict(); o.put("qV", t).put("qK", k) } }
        put("apps") { apps(c) }
        if (sayN > 0) o.put("sayN", sayN).put("sayT", sayT)
        return o }
    /** Список приложений магнитолы — раз в минуту (PackageManager не дёргаем на каждую посылку). */
    private var appsAt = 0L; private var appsC: JSONArray? = null
    private fun apps(c: Context): JSONArray? { val now = System.currentTimeMillis(); appsC?.let { if (now - appsAt < 60_000) return it }
        val l = JSONArray(); for ((k, n) in musicApps(c, Engine.p)) l.put(JSONArray().put(k).put(n)); appsC = l; appsAt = now; return l }
}
