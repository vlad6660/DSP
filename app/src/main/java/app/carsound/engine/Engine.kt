package app.carsound

import android.annotation.SuppressLint
import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.*
import android.media.audiofx.AudioEffect
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max

/**
 * Мозг приложения. Главное правило: НИКОГДА не играть обработанный звук параллельно с оригиналом.
 *  • EQ/компрессор/лимитер — в одном месте: общий выход (сессия 0), а если прошивка не даёт — на сессии плееров.
 *    На сессии вешаем EQ только когда общего выхода нет, иначе EQ применился бы дважды.
 *  • Матрица с задержками — перехват звука. Перехватываем ТОЛЬКО приложения, чей оригинал удалось заглушить
 *    и чью заглушку мы контролируем. Не заглушили / потеряли контроль / приложение запрещает перехват (тишина) —
 *    сразу снимаем заглушку и убираем приложение из перехвата: оно играет оригиналом с EQ, без клона.
 *  • Наш собственный выход помечен «перехват запрещён» — сам себя не ловит.
 */
object Engine {
    const val TAG = "CsEngine"
    lateinit var app: Context
    lateinit var p: Params
    @Volatile var ver = 0
    var player: Player? = null
    var projection: MediaProjection? = null
    @Volatile var projQuiet = false
    /** Отпустить разрешение «Перехват звука»: пока оно живо, Android 14+/HyperOS считает, что экран записывается, и сворачивает уведомления. */
    fun stopProjection() { val pr = projection ?: return; projection = null; projQuiet = true; runCatching { pr.stop() }; note("Перехват звука отпущен (не нужен в этом режиме)") }
    val broadcastSessions = LinkedHashMap<Int, String>()     // от плееров (Spotify, YouTube Music…)
    /** Сессии через DUMP. Неизменяемый снимок, который целиком заменяется: его читают и звуковые потоки (перехват, петля) —
     *  раньше общую карту чистили и заполняли в главном потоке прямо во время их чтения (ConcurrentModification → обрыв звука). */
    @Volatile var dumpSessions: Map<Int, AppSession> = emptyMap()
    val captured = LinkedHashMap<Int, AppSession>()           // сессия → приложение, которое сейчас идёт через матрицу
    /** Приложения без матрицы: пакет → до какого момента (мс, uptime). Навсегда — только те, что запрещают перехват флагом в манифесте;
     *  «тишина в перехвате» и «заглушку перехватили» — временно (60 с): плеер мог просто буферизовать, другое приложение — отпустить эффект. */
    private val blockUntil = HashMap<String, Long>()
    val blocked: Set<String> get() { val now = android.os.SystemClock.uptimeMillis(); blockUntil.entries.removeAll { it.value <= now }; return blockUntil.keys.toSet() }
    private fun isBlocked(pkg: String) = (blockUntil[pkg] ?: 0L) > android.os.SystemClock.uptimeMillis()
    private fun blockTemp(pkg: String, ms: Long = 60_000L): Boolean { val had = isBlocked(pkg); blockUntil[pkg] = maxOf(blockUntil[pkg] ?: 0L, android.os.SystemClock.uptimeMillis() + ms); if (ms < Long.MAX_VALUE / 2) main.postDelayed({ route() }, ms + 200); return !had }
    private fun blockForever(pkg: String): Boolean { val had = blockUntil[pkg] == Long.MAX_VALUE; blockUntil[pkg] = Long.MAX_VALUE; return !had }
    /** Сбросить все блоки (для отладки: «⟲ Сбросить блоки матрицы»). */
    fun resetBlocks() { blockUntil.clear(); note("Блоки матрицы сброшены — пробую перехват снова"); route() }
    @Volatile var captureOn = false
    @Volatile var captureLevelDb = -120.0
    @Volatile var status = ""
    val log = ArrayDeque<String>()
    private val main = Handler(Looper.getMainLooper())
    var onUi: (() -> Unit)? = null
    /** Обработку включили/выключили не кнопкой экрана (уведомление) — экрану перерисоваться целиком. */
    @Volatile var onPower: (() -> Unit)? = null
    /** Вкл/выкл обработки — одно место для кнопки экрана и уведомления. Выкл — магнитола к заводским (выученные регуляторы, FYT). */
    fun setEnabled(ctx: Context, on: Boolean, fromScreen: Boolean = false) { init(ctx); if (p.enabled == on) return
        p.enabled = on
        if (!on) { runCatching { DspLearn.restoreAll(ctx, false) }; runCatching { if (HeadUnit.Fyt.active) HeadUnit.Fyt.use(false) } }
        changed()
        if (on) runCatching { ctx.startForegroundService(Intent(ctx, EngineService::class.java)) } else route()
        // кнопка экрана сама перерисовывает страницу — второй раз (через onPower) не надо: двойная перестройка и давала «мигание»
        EngineService.inst?.renotify(); if (!fromScreen) main.post { onPower?.invoke() } }
    private var inited = false

    fun init(ctx: Context) {
        if (inited) return
        app = ctx.applicationContext; runCatching { ShizukuBridge.listen() }; CeilMode.load(app); AmpGuard.load(app); Import.init(app); runCatching { RoomLib.load(app) }; p = Params.load(app)
        // что умеет чип — сразу после загрузки: автозапуск идёт без changed(), и до первой правки движок не знал, что задержки, EQ
        // и каналы делает чип (делал их сам — дважды)
        runCatching { p.huChip = if (p.huDelay) DspLearn.chipKinds(app) else emptySet(); p.huDly = p.huDelay && DspLearn.delayKnobs(app).any { it != null } }
        player = Player(app); inited = true
        runCatching { Online.init(app) }   // онлайн-плеер: кэш, вход, радио
        // громкость магнитолы/телефона в дБ — для тонкомпенсации (раз в 0,4 с)
        val am = app.getSystemService(android.media.AudioManager::class.java)
        main.post(object : Runnable { override fun run() {
            runCatching { val dev = Out.realOutput(app)?.type ?: android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                val idx = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
                runCatching { VolWatch.poll(app, idx, am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)) }
                // магнитола с чипом AK7604: громкость делает чип после приложения, Android о ней «не знает» (дБ всегда ~0) —
                // для Loudness берём деление и таблицу громкости самого чипа, иначе тонкомпенсация почти не работала
                val chip = Ak7604.present(app); Procs.chipVol = chip
                Procs.volDb = if (chip) Ak7604.volDb(idx, am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC))
                    else LoopVol.idxDb(am, idx, dev) }
            main.postDelayed(this, 400) } })
        // «Прямое управление DSP» само включается, когда найден чип (после перезапуска магнитолы служба машины отвечает не сразу — пробуем несколько раз)
        for (t in longArrayOf(1500, 4000, 9000, 20000, 40000)) main.postDelayed({ if (autoDirect(app)) onUi?.invoke() }, t)
        main.postDelayed({ runCatching { Remote.autoStart(app) } }, 3000)
    }

    /** Чип магнитолы стал доступен (служба FYT подключилась): пересчитать, где что делается, и сверить/дослать в чип. */
    fun chipSync() { main.post { if (!inited) return@post; runCatching { changed(false) }; DspLearn.onShizuku() } }

    /** Ручное выключение «Прямого управления» запоминается — тогда само оно больше не включается, пока его не включат снова. */
    fun directOff(ctx: Context, off: Boolean) { ctx.getSharedPreferences("ui", 0).edit().putBoolean("directOff", off).apply() }
    /** Найден чип (проба пройдена) и «Прямое управление» не выключали вручную — включить его. Наушники не трогаем. */
    fun autoDirect(ctx: Context): Boolean {
        // только для режима «Без матрицы» (как после установки): кто выбрал «DSP магнитолы + Shizuku/ADB», «Весь звук» и т. п. — у того
        // «Прямое управление» само не включается (раньше включалось при каждом старте магнитолы и ставило EQ чипом)
        if (!inited || Remote.isClient() || p.direct || p.hp() || !p.enabled || p.mode != Mode.STEREO) return false
        if (ctx.getSharedPreferences("ui", 0).getBoolean("directOff", false)) return false
        if (!runCatching { Ak7604.active(ctx) }.getOrDefault(false)) return false
        p.directResume = false; p.directSave(); p.direct = true; p.androidFx = true; p.eqLin = false
        p.huDelay = true; p.outCh = 2; Out.quadActive = false; p.matrix4 = false; p.chipEqDirect(); p.chipFxDirect()
        runCatching { DspLearn.resync() }; changed(); runCatching { route() }; runCatching { restartOutputs() }
        note("Прямое управление DSP включено само: найден чип магнитолы"); return true }

    /** Сейчас режим «Наушники» (настройки ещё не загружены — машина). */
    fun listenHp() = inited && p.hp()
    fun note(s: String) { synchronized(log) { log.addFirst(s); while (log.size > 40) log.removeLast() }; Log.i(TAG, s); main.post { onUi?.invoke() } }

    /** Параметры поменялись (из приложения или с сайта). */
    /** Подгонка EQ считается здесь (не в звуковом потоке) — иначе поток не успевает и щёлкает. */
    @Volatile var eqGains: DoubleArray? = null
    private var eqKey = ""
    /** Ключ подгонки: кривая движка и (не 31 полоса) сами ползунки — у них свои колокола. */
    private fun fitKey(): String = p.engineCurve().joinToString(",") { String.format(java.util.Locale.US, "%.2f", it) } +
        (if (p.userBank()) "|" + p.nBands + ":" + p.userN.joinToString(",") { String.format(java.util.Locale.US, "%.2f", it) } else "") +
        // EQ чипом: движок делает остаток (подъёмы) — он меняется с «Запасом под EQ чипа», «Прямым» и «Басом»
        (if (p.eqChipNow()) "|chip:" + p.eqRest().joinToString(",") { String.format(java.util.Locale.US, "%.2f", it) } else "") +
        (if (p.bbFold()) "|bb:" + p.bbHz + "/" + p.bbDb else "")
    private fun refit() { val k = fitKey(); if (k != eqKey || eqGains == null) { eqGains = p.eqFit(48000.0); eqKey = k } }
    // подгонка EQ (десятки мс на слабой магнитоле) — в отдельном потоке: экран не подвисает, пока тянешь полосу
    private val fitPool = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "cs-eqfit").apply { isDaemon = true } }
    private val fitPend = java.util.concurrent.atomic.AtomicBoolean(false)

    private var lastNeed = true
    fun changed(save: Boolean = true) {
        // телефон — пульт магнитолы: звук на телефоне не обрабатывается, настройки уходят на магнитолу (свои не сохраняются)
        if (Remote.isClient()) { runCatching { p.alignPairs() }; ver++; if (save || Remote.link != "net") Remote.clientChanged(); main.post { onUi?.invoke() }; return }
        // сначала — что умеет чип: от этого зависят подбор EQ (доля чипа) и фильтры пар. Раньше обновлялось после подбора: включили
        // «DSP магнитолы» — и до следующей правки движок играл полную кривую, а чип — ещё и свои вырезы (дважды)
        p.huChip = if (p.huDelay) DspLearn.chipKinds(app) else emptySet(); p.huDly = p.huDelay && DspLearn.delayKnobs(app).any { it != null }
        runCatching { p.alignPairs() }   // фильтры, которые чип делает на пару, — у обоих динамиков пары одинаковые (и на экране тоже)
        val k = fitKey()
        if (eqGains != null && k != eqKey && fitPend.compareAndSet(false, true)) fitPool.execute {
            fitPend.set(false); val k2 = fitKey()
            if (k2 != eqKey) { eqGains = p.eqFit(48000.0); eqKey = k2; ver++ }
        } else if (eqGains == null) refit()
        ver++
        // появилась/пропала обработка каналов при выключенной сцене — весь звук надо завести в свой движок (или вернуть обратно)
        val need = p.needEngine() || (p.direct && p.directEngine()); if (need != lastNeed) { lastNeed = need; if (p.enabled) runCatching { route() } }
        // в чип — когда палец отпущен: чип меняет задержку скачком, и частые посылки при перетаскивании слышны как хрип
        // «Соло» не сохраняется (changed(false)) — но чипу его надо отправить сразу, иначе в режиме DSP магнитолы соло не работало
        if (p.huDelay && p.enabled && (save || p.solo != lastSolo)) { lastSolo = p.solo; DspLearn.pushAll(app, p) }
        // вне «DSP магнитолы»: родной DSP магнитолы — ровно, пока звук делает приложение (обработка выкл — вернётся сам)
        else if (save && !p.huDelay) runCatching { DspLearn.pushFlat(app, p) }
        soloChip = loopSig()
        if (save) Params.save(app, p)
        if (save) Remote.hostChanged()
        try { SessionFx.update(p) } catch (e: Throwable) { note("EQ: ${e.message}") }
        main.post { onUi?.invoke() }
    }

    /** «Прямое управление DSP» + динамический EQ «сам по себе»: он работает, только пока движок играет (Shizuku). Петля запустилась —
     *  обычная кривая в DSP магнитолы (или в эффектах Android) становится ровной; остановилась — возвращается. Вызывается из route() и раз в 2,5 с. */
    // то же для компрессора и лимитера «движком» в «Прямом управлении»: петля заиграла — эффект Android их снимает (сжатия дважды нет),
    // петля остановилась — Android снова их делает (звук не остаётся без компрессора и лимитера)
    @Volatile private var soloChip: String? = null
    @Volatile private var lastSolo = -1
    // и лимитер «Android + движок»: петля заиграла — лимитер Android снимается (раньше он оставался до любой другой правки — лимитер дважды)
    private fun loopSig() = "${p.direct && p.dynSolo()}|${p.directDynEng()}|${p.directLimEng()}|${p.directToneEng()}|${p.directBassEng()}|${p.directExtrasEng()}"
    /** Что зависит от того, работает ли петля, а не от настроек: компрессор «Android» при работающем движке (эффект Android на
     *  сессиях + движок без своего компрессора) и Loudness «DSP + движок». Раньше это пересчитывалось только при следующей правке:
     *  петля запустилась после маршрута — компрессор «Android» не цеплялся к плеерам, а движок уже был без компрессора (сжатия не
     *  было вовсе); петля встала — Loudness чипа оставался выключенным. Теперь — на ближайшем тике (2,5 с). */
    private fun loopSig2() = "${p.androidDynLoop()}|${p.ldEngNow()}"
    @Volatile private var sig2: String? = null
    fun syncSolo() {
        if (!inited || Remote.isClient()) return
        val s2 = loopSig2(); val w2 = sig2
        if (s2 != w2) { sig2 = s2; if (w2 != null && p.enabled) { runCatching { changed(false) }; runCatching { route() }; if (p.huDelay) runCatching { DspLearn.pushAll(app, p) } } }
        val s = loopSig(); val was = soloChip; if (s == was) return; soloChip = s
        if (was == null && !s.contains("true")) return
        ver++; if (p.huDelay && p.enabled && p.direct) runCatching { DspLearn.pushAll(app, p) }
        runCatching { SessionFx.update(p) }; main.post { onUi?.invoke() }
    }

    /** Нужен ли внутренний EQ в нашем движке: нет, если EQ уже делает общий выход (иначе двойной EQ). */
    fun internalEq() = !SessionFx.hasGlobal()

    fun newProcessor(fs: Double, internal: Boolean): Processor = Processor(fs).also { refreshProcessor(it, internal) }
    fun refreshProcessor(pr: Processor, internal: Boolean) {
        if (pr.ver == ver) return
        // номер версии — ДО настройки: если настройки поменялись, пока она шла, следующий блок настроит ещё раз (раньше брался номер
        // после настройки — и последнее изменение могло не дойти до звука, пока не поменяешь что-нибудь ещё)
        val v = ver
        try {
            if (eqGains == null) refit()
            // «Прямое управление DSP»: эквалайзер и динамику делают чип и эффекты Android — движку только добавки (без двойной обработки)
            if (p.direct && !p.directSelf()) pr.configure(p.extrasOnly(), true, null)
            // компрессор выбран «Android» (androidDynLoop): движок — всё, кроме компрессора (его делает Android до петли)
            else if (p.androidDynLoop()) pr.configure(p.withoutComp(), internalEq(), eqGains)
            else pr.configure(p, internalEq(), eqGains)
            pr.ver = v; pr.cfgFails = 0
        } catch (e: Throwable) {
            // настройки меняются из интерфейса в тот же момент (гонка) или в них что-то не так — звук идёт со старыми настройками,
            // а не обрывается: следующий блок попробует снова (после 3 неудач подряд — до следующего изменения)
            if (e is OutOfMemoryError) throw e
            audioError("настройка обработки", e); if (++pr.cfgFails >= 3) { pr.ver = v; pr.cfgFails = 0 }
        }
    }
    @Volatile private var lastAudioErr = 0L
    /** Ошибка в звуковом потоке: записать в отчёт (не чаще раза в минуту), звук не прерывать. */
    fun audioError(where: String, e: Throwable) {
        val now = android.os.SystemClock.uptimeMillis(); if (lastAudioErr != 0L && now - lastAudioErr < 60_000L) return; lastAudioErr = now
        runCatching { Log.w(TAG, "$where: ${e.javaClass.simpleName}: ${e.message}") }
        runCatching { NoCrash.soft("звук: $where", e) }
    }

    /** Перестроить маршрут обработки после смены режима/сессий. */
    @Synchronized fun route() {
        if (Remote.isClient()) { SessionFx.releaseAll(); stopCapture(); stopProjection(); runCatching { ShizukuBridge.stopLoop() }; note("Пульт магнитолы: звук на телефоне не обрабатывается"); return }
        if (!p.enabled) {
            SessionFx.releaseAll(); stopCapture(); stopProjection()
            // службу Shizuku закрываем чуть позже: чип магнитолы ещё может возвращать заводские значения через неё
            runCatching { ShizukuBridge.stopLoop() }
            main.postDelayed({ if (!p.enabled) runCatching { ShizukuBridge.release() } }, 4000)
            note("Обработка выключена — звук идёт как есть"); return }
        if (p.mode != Mode.MATRIX) stopProjection()   // перехват нужен только «Матрице»: иначе система считает, что идёт запись экрана, и прячет уведомления
        val all = LinkedHashMap<Int, String>(); all.putAll(broadcastSessions); for ((s, a) in dumpSessions) if (p.forced.isEmpty() || a.pkg in p.forced) all[s] = a.pkg
        if (p.direct) {
            // добавки (реверберация, дилей, комнаты, DDC, верха, громкость треков, ширина) — движок поверх DSP магнитолы, только они;
            // без добавок — как раньше: петли нет, звук идёт через эффекты Android и чип
            val xl = p.directEngine() && (ShizukuBridge.shellOk() || ShizukuBridge.looping)
            if (xl) { if (!ShizukuBridge.looping) ShizukuBridge.ensureLoop() }
            // «Прямое управление DSP»: звук не перехватываем и не крутим петлёй — он идёт как обычно, через эффекты Android и чип магнитолы
            else if (ShizukuBridge.looping) runCatching { ShizukuBridge.stopLoop() }
            stopCapture(); SessionFx.unmuteAll(); captured.clear()
            // эффект Android снимается только когда движок уже играет: пока петля запускается (до ~1 с), EQ держит Android — без «голого» звука
            if (xl && p.directSelf() && ShizukuBridge.looping && p.androidDynLoop()) {
                // всё делает движок, но компрессор (и лимитер) выбран «Android»: эффект Android — на сессиях плееров (до петли), без своего EQ.
                // Общий выход тут не годится: звук плееров идёт в петлю мимо него
                SessionFx.setGlobal(false, p)
                for (s in SessionFx.sessions().keys.toList()) if (s !in all) SessionFx.detach(s)
                for ((s, pkg) in all) SessionFx.attach(s, pkg, p)
                status = "Прямое управление: всё делает движок, " + (if (p.dynPart) "компрессор" else "компрессор и лимитер") + " — Android (плееров: ${SessionFx.sessions().size})"
            } else if (xl && p.directSelf() && ShizukuBridge.looping) {
                // чипа-эквалайзера нет — весь звук делает движок (как обычный Shizuku); эффект Android снят, чтобы не было двойного EQ и перегруза
                SessionFx.setGlobal(false, p); for (s in SessionFx.sessions().keys.toList()) SessionFx.drop(s)
                status = "Прямое управление: всё делает движок приложения (у DSP нет своего эквалайзера)"
            } else if (p.androidFx) {
                SessionFx.setGlobal(true, p)                       // общий выход: весь звук (Spotify, YouTube, радио приложения)
                val glob = SessionFx.hasGlobal()
                for (s in SessionFx.sessions().keys.toList()) if (glob || s !in all) SessionFx.detach(s)
                if (!glob) for ((s, pkg) in all) SessionFx.attach(s, pkg, p)   // прошивка не дала общий выход — на плееры, что сообщают свою сессию
                status = if (glob) "Прямое управление: эффекты на общем выходе" else "Прямое управление: эффекты на плеерах (${SessionFx.sessions().size})"
            } else { SessionFx.setGlobal(false, p); for (s in SessionFx.sessions().keys.toList()) SessionFx.drop(s); status = "Прямое управление: эффекты Android выключены" + (if (p.eqChipNow() && !p.chipHead) " — подъёмы эквалайзера и бас-буст сейчас никто не делает (чип без запаса только вырезает): включи эффекты Android или «Запас под эквалайзер чипа»" else "") }
            ver++; main.post { onUi?.invoke() }; main.post { syncSolo() }; return
        }
        // петля «липкая»: раз запустилась — работает, пока включена обработка и выбран этот режим. Включение/выключение «Баса», тембра и т. п.
        // идёт внутри уже работающей обработки — без пауз и переходов (переход только один раз, при старте)
        val loopMode = (p.loopy() && (p.needEngine() || ShizukuBridge.looping || p.huLoop()) && (p.mode != Mode.HU || ShizukuBridge.shellOk() || ShizukuBridge.looping) || p.autoEng()) && !(p.loopBad && p.submixBad) && !ShizukuBridge.hold
        if (loopMode || !p.androidFx) {
            // петля (Spotify и весь звук идут через нас) или эффекты Android выключены: EQ/уровень/компрессор/лимитер — только свой движок
            SessionFx.setGlobal(false, p)
            // компрессор выбран «Android» при работающем движке — эффект Android (только динамика, без EQ) на сессиях плееров, до петли
            if (loopMode && p.androidDynLoop()) { for (s in SessionFx.sessions().keys.toList()) if (s !in all) SessionFx.detach(s); for ((s, pkg) in all) SessionFx.attach(s, pkg, p) }
            else for (s in SessionFx.sessions().keys.toList()) SessionFx.drop(s)
        } else {
            // 1) общий выход (сессия 0) — только если включён в настройках: на новых Android он часто создаётся, но звук не меняет
            SessionFx.setGlobal(p.useGlobal, p)
            val glob = SessionFx.hasGlobal()
            // 2) эффект прямо на сессию плеера (Spotify и др.) — надёжно; при общем выходе не нужен (было бы дважды)
            val known = SessionFx.sessions().keys.toSet()
            for (s in known) if (glob || s !in all) SessionFx.detach(s)
            if (!glob) for ((s, pkg) in all) SessionFx.attach(s, pkg, p)
        }
        // 3) матрица
        // свой движок нужен не только для сцены: EQ/фильтры/динамика отдельных каналов тоже делает только он
        if (loopMode) {   // то же условие, что выше: «липкая» петля не останавливается при переключениях
            // весь звук идёт петлёй через нас (оригинал отводит система) — перехват и заглушки не нужны
            stopCapture(); SessionFx.unmuteAll(); captured.clear()
            if (!ShizukuBridge.looping) ShizukuBridge.ensureLoop()
        } else {
            if (ShizukuBridge.looping) ShizukuBridge.stopLoop()
            if (p.mode == Mode.STEREO || !p.needEngine()) { stopCapture(); SessionFx.unmuteAll(); captured.clear() }
            else rebuildCapture(all)
        }
        ver++   // маршрут поменялся (общий выход вкл/выкл) — движки пересоберутся с правильным EQ
        main.post { onUi?.invoke() }
    }

    // ---------------- перехват (матрица с задержками) ----------------
    private var capThread: Thread? = null
    @Volatile private var capStop = false
    private var capUids = setOf<Int>()

    private fun rebuildCapture(all: Map<Int, String>) {
        val proj = projection
        if (proj == null) { status = "Матрица ждёт разрешения на перехват звука"; stopCapture(); SessionFx.unmuteAll(); captured.clear(); return }
        val want = LinkedHashMap<Int, AppSession>()
        for ((s, pkg) in all) {
            if (isBlocked(pkg)) continue
            if (dumpSessions[s]?.usage?.let { !Sessions.capturable(it) } == true) continue   // звонок, навигатор, уведомление — никогда не глушим
            val uid = dumpSessions[s]?.uid ?: Sessions.uidOf(app, pkg)
            if (uid <= 0) continue
            val allowed = Sessions.captureAllowed(app, pkg) ?: true
            if (!allowed) { if (blockForever(pkg)) note("$pkg запрещает перехват — играет оригиналом с EQ, без матрицы"); continue }
            want[s] = AppSession(s, uid, pkg, true)
        }
        // заглушить оригиналы; кого не смогли — не перехватываем.
        // Перехват ловит ВСЕ медиа-потоки приложения, поэтому глушим все его сессии (видны через DUMP); не вышло хоть одну — приложение без матрицы.
        for ((s, a) in want.toList()) {
            val sibl = dumpSessions.values.filter { it.uid == a.uid && Sessions.capturable(it.usage) }.map { it.session }.toMutableSet(); sibl.add(s)
            var ok = true
            for (x in sibl) { SessionFx.mute(x); if (!SessionFx.isMuted(x)) ok = false }
            if (!ok) { for (x in sibl) SessionFx.unmute(x); want.remove(s); note("Не смог заглушить ${a.pkg} — без матрицы (чтобы не было клона)") }
        }
        val keepMuted = HashSet<Int>(); for (a in want.values) { keepMuted.add(a.session); dumpSessions.values.filter { it.uid == a.uid }.forEach { keepMuted.add(it.session) } }
        SessionFx.unmuteExcept(keepMuted)
        captured.clear(); captured.putAll(want)
        val uids = want.values.map { it.uid }.toSet()
        if (uids != capUids || capThread == null) { stopCapture(keepMutes = true); capUids = uids; if (uids.isNotEmpty()) startCapture(proj, uids) }
        status = if (uids.isEmpty()) "Матрица: жду плеер, который разрешает перехват" else "Матрица: " + want.values.joinToString { it.pkg.substringAfterLast('.') }
    }

    @SuppressLint("MissingPermission")
    private fun startCapture(proj: MediaProjection, uids: Set<Int>) {
        capStop = false
        capThread = Thread({
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO) }
            val rate = 48000; val n = p.bufferFrames.coerceIn(128, 4096)
            var rec: AudioRecord? = null; var at: AudioTrack? = null
            try {
                val cfgB = AudioPlaybackCaptureConfiguration.Builder(proj)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME).addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                for (u in uids) cfgB.addMatchingUid(u)
                val fmt = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build()
                rec = AudioRecord.Builder().setAudioPlaybackCaptureConfig(cfgB.build()).setAudioFormat(fmt).setBufferSizeInBytes(n * 8 * 4).build()
                at = Out.track(rate, n)
                var pr = newProcessor(rate.toDouble(), false)
                val buf = FloatArray(n * 2)
                val amC = app.getSystemService(android.media.AudioManager::class.java); VolFix.reset(LoopVol); VolFix.prime(amC, at)
                rec.startRecording(); at.play(); captureOn = true; note("Перехват запущен (${uids.size} прил.), буфер $n")
                var silentMs = 0L; var heardAny = false; var errs = 0
                while (!capStop) {
                    val got = rec.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING)
                    // ошибка чтения (аудиосервер перезапустился, перехват отозван): раньше — пустой цикл на 100 % ядра без звука;
                    // теперь короткая пауза, а если ошибка держится ~1 с или захват «умер» — выход, оригинальный звук возвращается
                    if (got <= 0) { if (got == AudioRecord.ERROR_DEAD_OBJECT || ++errs > 200) throw IllegalStateException("чтение перехвата: $got"); Thread.sleep(5); continue }
                    errs = 0
                    val fr = got / 2
                    var pk = 0f; for (i in 0 until got) { val a = abs(buf[i]); if (a > pk) pk = a }
                    captureLevelDb = if (pk < 1e-7f) -140.0 else 20 * log10(pk.toDouble())
                    if (pk > 1e-5f) { heardAny = true; silentMs = 0; SoundRoute.heardAt = android.os.SystemClock.elapsedRealtime() } else silentMs += fr * 1000L / rate
                    // приложение играет (сессия активна), а в перехвате тишина 2 с → оно запрещает перехват: вернуть оригинал
                    if (!heardAny && silentMs > 2000 && anyActive()) { main.post { onSilentCapture() }; heardAny = true }
                    // выход сменился (2 ↔ 4 канала) или «умер» (ошибка записи) — переоткрыть, перехват не прерывается
                    val a0 = at!!; if (Out.stale(a0)) { at = Out.swap(a0, rate, n, AudioAttributes.USAGE_MEDIA); VolFix.reset(LoopVol) }
                    VolFix.block(LoopVol, buf, fr, amC, at!!)
                    refreshProcessor(pr, false)
                    Smooth.before(at); Out.emit(at, pr, buf, fr); if (pr.poisoned) pr = newProcessor(rate.toDouble(), false)
                }
            } catch (e: Throwable) { note("Перехват: ${e.message}"); main.post { SessionFx.unmuteAll(); captured.clear() } }
            finally { captureOn = false; runCatching { rec?.stop(); rec?.release() }; runCatching { at?.pause(); at?.flush() }; Out.release(at) }
        }, "cs-capture").also { it.priority = Thread.MAX_PRIORITY; it.start() }
    }

    // зовётся из потока перехвата, а «captured» меняет главный поток — копия под защитой (иначе ConcurrentModification обрывал перехват)
    private fun anyActive(): Boolean = runCatching { val ds = dumpSessions; captured.keys.toList().any { s -> ds[s]?.active ?: true } }.getOrDefault(true)

    private fun onSilentCapture() {
        for (a in captured.values) { blockTemp(a.pkg); SessionFx.unmute(a.session) }
        note("В перехвате тишина — ${captured.values.joinToString { it.pkg }} не отдаёт звук. Вернул оригинал (EQ работает, матрица нет), через минуту попробую снова.")
        captured.clear(); stopCapture(); route()
    }

    fun stopCapture(keepMutes: Boolean = false) {
        capStop = true; capThread?.join(600); capThread = null; captureOn = false
        if (!keepMutes) { SessionFx.unmuteAll() }
    }

    /** Потеряли контроль над заглушкой (другое приложение перехватило эффект) — немедленно убрать из перехвата. */
    /** Потеряли контроль над заглушкой (другое приложение перехватило эффект): сразу одна попытка вернуть её — вышло, ничего не меняется.
     *  Не вышло — немедленно без матрицы (иначе оригинал и обработка играли бы вместе — клон), но только на минуту, потом снова пробуем.
     *  Ждать между попытками нельзя: всё это время звучал бы клон. */
    fun lostMute(session: Int) { main.post {
        val a = captured[session]
        if (a != null) { SessionFx.unmute(session); SessionFx.mute(session)   // старый эффект без управления — отпустить и поставить новый
            if (SessionFx.isMuted(session)) { note("${a.pkg}: заглушку вернул сразу"); return@post }
            blockTemp(a.pkg); note("${a.pkg}: заглушку перехватило другое приложение — минуту без матрицы, потом попробую снова") }
        route() } }

    fun onSessionOpen(session: Int, pkg: String) { if (session <= 0 || pkg == app.packageName) return; broadcastSessions[session] = pkg
        // новая сессия временно заблокированного плеера (новый трек/переоткрыл звук) — через 15 с после блока пробуем снова
        blockUntil[pkg]?.let { u -> if (u != Long.MAX_VALUE && android.os.SystemClock.uptimeMillis() > u - 45_000L) blockUntil.remove(pkg) }; note("Плеер: $pkg (сессия $session)"); route() }
    fun onSessionClose(session: Int) { broadcastSessions.remove(session); SessionFx.detach(session); captured.remove(session); route() }

    // «dumpsys audio» — отдельный процесс, на слабой магнитоле это сотни мс: раньше он шёл в главном потоке каждые 2,5 с (экран подёргивался)
    private val scanPool = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "cs-dump").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    private val scanBusy = java.util.concurrent.atomic.AtomicBoolean(false)
    fun scanDump() {
        if (!inited || !Sessions.hasDump(app)) return
        if (!scanBusy.compareAndSet(false, true)) return
        scanPool.execute { try { val now = runCatching { Sessions.scan(app).associateBy { it.session } }.getOrNull()
                if (now != null) main.post { val changed = now.keys != dumpSessions.keys; dumpSessions = now; if (changed) runCatching { route() } }
            } finally { scanBusy.set(false) } }
    }

    /** Смена числа каналов выхода: пересоздать выходы (петля/перехват) — новые AudioTrack откроются уже с нужными каналами. */
    fun restartOutputs() {
        Out.gen++
        // петля работает — она сама переоткроет свой выход на ходу (Out.gen): захват не трогаем, иначе Spotify и др. встают на паузу
        if (ShizukuBridge.looping) { ver++; return }
        Thread {
            stopCapture(); ver++; route()
            // встроенный плеер сам переоткрывает выход на ходу (Player: смена 2 ↔ 4 каналов) — трек не перезапускается
        }.start()
    }
    fun testCorner(i: Int) { player?.let { pl -> if (!pl.playing) pl.play(2) }; Procs.corner(i) }
}

/** Активные процессоры (для теста «где играет»). */
/** «Где хрип»: перегруз по ступеням — только замер, звук не трогается. Окно — последняя минута (потом счёт с нуля).
 *  inFull — блоки, где сама запись уже на 0 дБ (4+ отсчёта в потолке: мастер «в кирпич» или обрезан до нас);
 *  preOver/preMaxDb — блоки, где перед лимитером выше 0 дБ, и насколько (их ловит лимитер — это норма, пока выход чистый);
 *  outOver — блоки, где на выходе всё равно выше 0 дБ (это уже хрип — его быть не должно). */
object Clip {
    @Volatile var inFull = 0; @Volatile var preOver = 0; @Volatile var preMaxDb = -120.0; @Volatile var outOver = 0; @Volatile var blocks = 0; @Volatile var since = 0L
    private fun roll() { val t = System.currentTimeMillis(); if (t - since > 60_000) { inFull = 0; preOver = 0; preMaxDb = -120.0; outOver = 0; blocks = 0; since = t } }
    fun input(full: Int) { roll(); blocks++; if (full >= 4) inFull++ }
    fun pre(pk: Float) { if (pk > 1f) { preOver++; val d = 20 * kotlin.math.log10(pk.toDouble()); if (d > preMaxDb) preMaxDb = d } }
    fun out(over: Int) { if (over > 0) outOver++ }
    fun reset() { since = 0L; roll() }
}

object Procs {
    /** Компрессор и лимитер каждого канала (ПЛ ПП ЗЛ ЗП): сколько сжимали / срезали за последний блок, дБ — только для приборов. */
    @JvmField val chRed = DoubleArray(4); @JvmField val chLim = DoubleArray(4)
    /** Средняя громкость песни на месте компрессора (дБ, как у его датчика) и когда мерили — для компрессора Android «по песне». */
    @Volatile var progDb = -120.0; @Volatile var progT = 0L
    /** Порог компрессора прямо сейчас (у «по громкости песни» — плавает), дБ; −999 — не знаю. */
    @Volatile var compThr = -999.0
    /** Нагрузка обработки (Настройки → Движок → «Нагрузка»): сколько от длительности блока звука уходит на его обработку, %.
     *  loadPct — среднее (~2 с), loadMax — недавний максимум (спадает ~5 %/с), blockMs — длина блока. 100 % — обработка не успевает. */
    @Volatile var loadPct = 0.0; @Volatile var loadMax = 0.0; @Volatile var blockMs = 0.0; @Volatile var loadAt = 0L
    fun load(ns: Long, n: Int, fs: Double) { if (n <= 0 || fs <= 0) return
        val blk = n / fs; val pct = ns / 1e9 / blk * 100.0; val now = System.nanoTime(); val dt = if (loadAt == 0L) 0.0 else ((now - loadAt) / 1e9).coerceIn(0.0, 1.0)
        loadPct += (pct - loadPct) * (blk / 2.0).coerceAtMost(1.0); loadMax = maxOf(pct, loadMax - 5.0 * dt); blockMs = blk * 1000; loadAt = now }

    /** Приборы (уровни каналов, полосы, пик, сжатие) пишет поток, в котором есть звук. Плеер играет, а петля захвата параллельно
     *  обрабатывает тишину (Spotify на паузе) — раньше она через блок перезаписывала уровни плеера на −120 дБ: ореолы мигали,
     *  «пик −120 дБ». Тихий блок пишет, только если звук был у него же или больше нигде нет звука 0,3 с. */
    @Volatile private var sndWho: Any? = null; @Volatile private var sndT = 0L
    fun meterOwn(who: Any, sound: Boolean): Boolean { val now = System.nanoTime()
        if (sound) { sndWho = who; sndT = now; return true }
        return sndWho === who || now - sndT > 300_000_000L }
    /** Снимок полос в историю (поток обработки). Момент звучания — пока «сейчас»; Out.emit уточнит его после записи в выход. */
    fun bandSnap() { val n = bandHistN; val k = (n and 127L).toInt(); val h = bandHist[k]
        for (c in 0..3) { for (b in 0..2) h[c * 3 + b] = chBand[c][b]; h[12 + c] = chLev[c] }
        bandHistT[k] = System.nanoTime(); bandHistN = n + 1 }
    /** Последний снимок прозвучит через lagNs (то, что уже стоит в буфере выхода перед ним). */
    fun bandLag(lagNs: Long) { val n = bandHistN; if (n == 0L) return; val k = ((n - 1) and 127L).toInt()
        // моменты звучания только вперёд: снимок не может прозвучать раньше предыдущего (иначе ореол на кадр «откатывался»)
        val prev = if (n >= 2) bandHistT[((n - 2) and 127L).toInt()] else 0L
        bandHistT[k] = maxOf(System.nanoTime() + lagNs.coerceIn(0L, 800_000_000L), prev) }

    /** Громкость делает чип магнитолы (AK7604) ПОСЛЕ приложения: звук в петлю приходит полным, «двойной громкости» нет —
     *  возврат по шкале Android (у неё на этой магнитоле свой скачок между 15 и 16 делением) только портил шаги громкости. */
    @Volatile var chipVol = false
    /** «Звук плоский»: flatDb — какая доля перепадов громкости записи осталась на выходе (1 — как в записи, 0,5 — вдвое меньше),
     *  и сколько в среднем режут лимитер, компрессор, «Бас» (компрессор/лимитер баса), дБ; flatAt — когда обновлялось (играет музыка через движок). */
    /** «Оживить старые записи»: поправки сейчас, дБ (низ, «каша», «нос», разборчивость, шипение) и срез гула */ @Volatile var rvLow = 0.0; @Volatile var rvMud = 0.0; @Volatile var rvBox = 0.0; @Volatile var rvPres = 0.0; @Volatile var rvTop = 0.0; @Volatile var rvHiss = 0.0; @Volatile var rvRumble = false; @Volatile var rvSeen = false
    /** «Бас-бустер»: на сколько дБ сейчас тише середина и верх (0 — не работает). */ @Volatile var bstDb = 0.0
    @Volatile var flatDb = 0.0; /** разброс уровня самой записи (блоки 10 мс за 2 с), дБ: у громкого мастера «в потолок» ≈ 1,3, у обычной записи 2,5–3,5 */ @Volatile var flatIn = 9.0; @Volatile var flatLim = 0.0; @Volatile var flatComp = 0.0; @Volatile var flatBass = 0.0; @Volatile var flatAt = 0L; /** восстановление верхов: найденный срез, Гц (0 — полоса полная); громкость трека и поправка, дБ */ @Volatile var hfCut = 0.0; @Volatile var trackDb = -99.0; @Volatile var normDb = 0.0; /** сколько раз защита на выходе (лимитер выключен) скругляла перегруз */ @Volatile var safeHits = 0L; @Volatile var headDb = 0.0; @Volatile var bassLimCut = 0.0; @Volatile var keepDb = 0.0; @Volatile var bassRed = 0.0; @Volatile var bassCut = 0.0; /** когда обработка последний раз отдала блок звука (по нему видно «тишину», а не 0 дБ сжатия) */ @Volatile var peakAt = 0L; val chLev = DoubleArray(4) { -120.0 }
    /** Уровни каналов по полосам (дБ, огибающая с отпусканием ~0,15 с): [канал][0 — низ до ~120 Гц, 1 — середина, 2 — верх от ~4 кГц] —
     *  ореолы динамиков на схеме машины: саб — от низа, пищалка — от верха, коаксиал — от всего, мидбас — от низа и середины */
    val chBand = Array(4) { DoubleArray(3) { -120.0 } }; /** когда обработка последний раз писала chBand (System.nanoTime): звук остановили — ореолы гаснут, а не застывают */ @Volatile var bandT = 0L; /** История полос (кольцо 128 снимков): когда снимок прозвучит из динамика (nanoTime). Плеер и петля обрабатывают звук наперёд, на размер буфера выхода (0,2–0,3 с), и пачками — ореолы берут снимок, который звучит сейчас, а не тот, что только что посчитан */ val bandHist = Array(128) { DoubleArray(16) { -120.0 } }; val bandHistT = LongArray(128); @Volatile var bandHistN = 0L; val compBand = DoubleArray(3); val tone = DoubleArray(4); @Volatile var agDb = 0.0; @Volatile var volDb = 0.0; val hpLev = DoubleArray(4) { -120.0 }; @Volatile var aiRear = -1.0; @Volatile var test = -1; @Volatile var compRed = 0.0; @Volatile var limHits = 0; @Volatile var limCut = 0.0; /** лимитер и лимитер низа — сжатие прямо сейчас, дБ (для графика «что поджимается») */ @Volatile var limNow = 0.0; @Volatile var bLimNow = 0.0; /** «Не упираться в потолок»: насколько убавлен вход, дБ */ @Volatile var guardDb = 0.0; /** «Антишипение»: насколько сейчас убавлен верх, дБ */ @Volatile var dessDb = 0.0; @Volatile var peak = -120.0; /** динамический EQ: изменение полос сейчас, дБ */ val dynEq = DoubleArray(8); /** уровни на датчиках (для «шарика» на графиках), дБ */ @Volatile var compIn = -120.0; @Volatile var limIn = -120.0; @Volatile var bassIn = -120.0; @Volatile var bassLimIn = -120.0; fun corner(i: Int) { test = i } }

class EngineService : Service() {
    companion object { @Volatile var inst: EngineService? = null }
    /** Обновить строку в шторке (вкл/выкл обработки, текст). */
    fun renotify() { h.post { runCatching { getSystemService(NotificationManager::class.java).notify(1, notif()) } } }
    // приложение смахнули из недавних — DSP магнитолы к заводским
    // (режим движка с «ровно»: служба работает дальше — родной DSP остаётся ровным, вернётся при выключении обработки / остановке службы)
    override fun onTaskRemoved(rootIntent: Intent?) { if (HeadUnit.Fyt.active) HeadUnit.Fyt.use(false)
        runCatching { DspLearn.restoreAll(this, keepFlat = Engine.p.enabled && !Engine.p.huDelay && DspLearn.flatWanted(this)) }; super.onTaskRemoved(rootIntent) }
    private val h = Handler(Looper.getMainLooper())
    private var dumpTried = false
    private var adbTry = 0L
    private val tick = object : Runnable { override fun run() {
        runCatching { Engine.scanDump() }
        // встроенный ADB (своя замена Shizuku): включено «подключаться самому», нет ни Shizuku, ни root — подключиться
        // (сразу и потом раз в минуту; без вопросов на экране — разрешение спрашивается только по кнопке «Подключить»)
        runCatching { if (AdbLocal.auto(Engine.app) && (!AdbLocal.ready() || AdbLocal.srv) && !AdbLocal.busy && !ShizukuBridge.granted() && Engine.p.mode != Mode.ROOT && System.currentTimeMillis() - adbTry > 60_000L) { adbTry = System.currentTimeMillis(); AdbLocal.connect(Engine.app, false) } }
        runCatching { val p = Engine.p; val am = getSystemService(android.media.AudioManager::class.java)
            // петля на паузе после тишины: плеер встал на паузу / меняет трек — можно включать снова (новый поток плеера уже пойдёт в петлю)
            if (ShizukuBridge.hold && !ShizukuBridge.looping && !am.isMusicActive) { ShizukuBridge.hold = false; Engine.note("Музыка на паузе — петля снова готова"); if (p.enabled) Engine.route() }
            // после переустановки приложения DUMP пропадает (без него не видно плееров) — Shizuku есть, выдать заново, один раз за запуск
            if (p.enabled && !dumpTried && ShizukuBridge.shellOk() && !Sessions.hasDump(Engine.app)) { dumpTried = true; Thread { runCatching { ShizukuBridge.grantAll(); h.post { runCatching { Engine.scanDump(); Engine.route() } } } }.start() } }
        runCatching { DspLearn.bgTick(Engine.app) }
        // режим «DSP магнитолы»: после сна магнитолы, запуска Shizuku и раз в минуту — сверить регуляторы и дослать то, что не дошло
        runCatching { DspLearn.tick(Engine.app, Engine.p) }
        runCatching { Engine.syncSolo() }
        // компрессор Android «по громкости песни»: порог следует за песней (шаг 1 дБ — эффект перенастраивается, только когда сдвинулся)
        // и Loudness эффекта Android по громкости (удержанной: шагами от 3 дБ, когда громкость 2 с не менялась)
        runCatching { val p = Engine.p; if (p.enabled && ((p.comp.on && p.comp.adapt) || SessionFx.fxLoud(p))) SessionFx.update(p) }
        // автостарт после сна магнитолы: флаг и скрипт-сторож через Shizuku (только при смене настройки — не каждый тик)
        runCatching { WakeWatch.tick(Engine.p) }
        // Shizuku: разрешение дали позже / служба упала — переподключиться сами (не чаще раза в 10 с)
        runCatching { val p = Engine.p
            if (p.enabled && (p.needEngine() || p.mode == Mode.HU || (p.direct && p.directEngine())) && !ShizukuBridge.looping && (((p.shz() || (p.mode == Mode.STEREO && !p.direct && p.engineOnly()) || (p.direct && p.directEngine())) && ShizukuBridge.shellOk()) || (p.mode == Mode.ROOT && Root.known == true)) && System.currentTimeMillis() - ShizukuBridge.lastBind > 10000) Engine.route() }
        h.postDelayed(this, 2500) } }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate(); Engine.init(this); L.init(this); inst = this
        // задержки чипом FYT включены: служба движка подключается к com.syu.ms сама (магнитола запустилась без экрана приложения)
        runCatching { if (FytDsp.wanted(this)) HeadUnit.Fyt.connect(this) }
        Engine.player?.onMedia = { h.post { runCatching { getSystemService(NotificationManager::class.java).notify(1, notif()) } } }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("cs", "Обработка звука", NotificationManager.IMPORTANCE_LOW))
        // Android 8+ не доставляет такие «неявные» сообщения приёмнику из манифеста — слушаем плееры (Spotify и др.) прямо из службы
        val f = android.content.IntentFilter().apply { addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION); addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION) }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(rx, f, Context.RECEIVER_EXPORTED) else registerReceiver(rx, f)
        // включение экрана (зажигание) — сверить DSP магнитолы: прошивка могла вернуть своё, не засыпая
        // запуск службы (автостарт, после сна) в режиме движка — родной DSP сразу «ровно»
        runCatching { if (Engine.p.enabled && !Engine.p.huDelay) DspLearn.pushFlat(this, Engine.p) }
        val fs = android.content.IntentFilter(Intent.ACTION_SCREEN_ON)
        runCatching { if (Build.VERSION.SDK_INT >= 33) registerReceiver(rxOn, fs, Context.RECEIVER_NOT_EXPORTED) else registerReceiver(rxOn, fs) }
    }
    private val rxOn = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { runCatching { DspLearn.onWake() } } }
    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val ses = i.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0); val pkg = i.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME) ?: ""
            if (i.action == AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION) Engine.onSessionOpen(ses, pkg) else Engine.onSessionClose(ses)
        }
    }

    private fun notif(): Notification {
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val b = Notification.Builder(this, "cs").setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(L.t("DSP — обработка звука"))
            .setContentText(L.t(if (Engine.p.enabled) "EQ · компрессор · лимитер" + (if (Engine.captureOn || ShizukuBridge.looping) " · весь звук" else "") else "выключено")).setContentIntent(pi).setOngoing(true)
        // встроенный плеер играет/на паузе — уведомление становится плеером: ⏮ ⏯ ⏭ в шторке, кнопки руля работают
        val nb = if (MediaCtl.active()) MediaCtl.notification(this, b) else b
        // вкл/выкл обработки прямо из шторки (у плеера — четвёртой кнопкой, в свёрнутом виде остаются ⏮ ⏯ ⏭)
        val on = Engine.p.enabled
        nb.addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, if (on) android.R.drawable.ic_lock_power_off else android.R.drawable.ic_media_play),
            L.t(if (on) "Выключить DSP" else "Включить DSP"), PendingIntent.getService(this, 31, Intent(this, EngineService::class.java).setAction("dspToggle"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build())
        return nb.build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val wantProj = intent?.getIntExtra("projCode", 0) == Activity.RESULT_OK
        val type = if (wantProj) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        val fg = try { startForeground(1, notif(), type); true } catch (e: Throwable) { runCatching { startForeground(1, notif(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) }.isSuccess }
        // система не дала стать службой переднего плана (запуск из фона/после загрузки на новых Android): раньше служба оставалась
        // «обещанной», и через 5–10 с система закрывала приложение целиком. Теперь служба тихо останавливается — откроешь приложение,
        // и она запустится как обычно (эффекты Android на плеерах продолжают работать без неё)
        if (!fg) { intent?.let { i -> runCatching { if (i.action == "open") Engine.onSessionOpen(i.getIntExtra("s", 0), i.getStringExtra("pkg") ?: ""); if (i.action == "close") Engine.onSessionClose(i.getIntExtra("s", 0)) } }
            Engine.note("Служба не стала службой переднего плана (ограничение Android на запуск из фона) — остановлена до открытия приложения"); stopSelf(); return START_NOT_STICKY }
        if (wantProj) {
            val data: Intent? = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra("projData", Intent::class.java) else @Suppress("DEPRECATION") intent?.getParcelableExtra("projData")
            if (data != null) try {
                val mpm = getSystemService(MediaProjectionManager::class.java)
                Engine.stopProjection()
                Engine.projection = mpm.getMediaProjection(Activity.RESULT_OK, data)?.also {
                    it.registerCallback(object : MediaProjection.Callback() { override fun onStop() { if (Engine.projQuiet) { Engine.projQuiet = false; return }; Engine.projection = null; Engine.stopCapture(); Engine.note("Разрешение на перехват закончилось — матрица выключена, звук идёт оригиналом"); Engine.route() } }, h)
                }
                Engine.note("Разрешение на перехват получено")
            } catch (e: Throwable) { Engine.note("Проекция: ${e.message}") }
        }
        intent?.let { i ->
            when (i.action) { "dspToggle" -> { Engine.note("Обработка " + (if (Engine.p.enabled) "выключена" else "включена") + " из уведомления"); Engine.setEnabled(this, !Engine.p.enabled) }
                "mprev" -> Engine.player?.prev(); "mnext" -> Engine.player?.next(); "mpp" -> { if (Engine.player?.playing == true) Engine.note("Плеер: пауза из уведомления"); Engine.player?.pause() } }
            if (i.action == "open") Engine.onSessionOpen(i.getIntExtra("s", 0), i.getStringExtra("pkg") ?: "")
            if (i.action == "close") Engine.onSessionClose(i.getIntExtra("s", 0))
        }
        if (intent?.action != "player") Engine.route()   // плеер только поднимает уведомление, маршрут звука не трогает
        h.removeCallbacks(tick); h.post(tick)
        Engine.player?.onMedia = { h.post { runCatching { getSystemService(NotificationManager::class.java).notify(1, notif()) } } }
        return START_STICKY
    }

    override fun onDestroy() {
        h.removeCallbacks(tick); runCatching { unregisterReceiver(rx) }; runCatching { unregisterReceiver(rxOn) }; if (inst === this) inst = null
        // служба остановилась в режиме движка — родной DSP («ровно») назад
        if (!Engine.p.huDelay) runCatching { DspLearn.restoreAll(this) }
        // при остановке — сразу вернуть оригиналы (никакой тишины и никакого клона)
        Engine.stopCapture(); runCatching { ShizukuBridge.stopLoop() }; SessionFx.releaseAll(); Engine.projection?.stop(); Engine.projection = null
        super.onDestroy()
    }
}

class SessionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val s = i.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0); val pkg = i.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME) ?: ""
        val open = i.action == AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION
        Engine.init(ctx)
        if (!Engine.p.enabled) return
        val si = Intent(ctx, EngineService::class.java).setAction(if (open) "open" else "close").putExtra("s", s).putExtra("pkg", pkg)
        try { ctx.startForegroundService(si) } catch (e: Throwable) { if (open) Engine.onSessionOpen(s, pkg) else Engine.onSessionClose(s) }
    }
}

/** Включение: перезагрузка, «быстрая загрузка», зажигание (ACC ON у FYT, GLSX, MTCD), обновление приложения,
 *  и WAKE — его шлёт сторож сна (WakeWatch) через Shizuku. Обработка — только если она была включена и стоит «Автостарт». */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        Engine.init(ctx)
        if (!(Engine.p.enabled && Engine.p.autoStart)) return
        Engine.note("Автостарт: " + (i.action ?: "").substringAfterLast('.'))
        runCatching { ctx.startForegroundService(Intent(ctx, EngineService::class.java)) }
            .onFailure { Engine.note("Автостарт: Android не дал запустить обработку из фона (${it.javaClass.simpleName})") }
    }
}
