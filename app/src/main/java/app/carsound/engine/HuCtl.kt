package app.carsound

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject

/**
 * Действия с магнитолой, у которых есть последствия: режим, «Прямое управление DSP», «DSP магнитолы», выходы, «где слушаю»,
 * чип Topway / FYT, петля. Одно и то же делает экран магнитолы (кнопки вызывают эти функции) и пульт: телефон присылает
 * команду (Remote "cmd"), магнитола выполняет её здесь — так же, как при нажатии на ней самой. Экран магнитолы открыт —
 * то, что требует экрана (разрешение Shizuku, перехват, проба чипа), показывается на нём.
 */
object HuCtl {
    private val main = Handler(Looper.getMainLooper())
    private val p get() = Engine.p
    /** Эффекты самой магнитолы (выученные регуляторы родного DSP): вкл — как поставило оно, выкл — заводское. */
    val HW = listOf("Реверберация магнитолы", "Эхо магнитолы", "Звуковое поле магнитолы")
    fun hwSet(c: Context, name: String, on: Boolean) { val k = DspLearn.knobs(c).firstOrNull { it.name == name } ?: return
        Thread { DspLearn.write(c, k.key, if (on) k.on ?: return@Thread else k.stock ?: return@Thread) }.start(); c.getSharedPreferences("ui", 0).edit().putBoolean("hw_${k.key}", on).apply() }
    /** Живой экран магнитолы (или null — приложение в фоне без экрана). */
    fun act(): MainActivity? = NoCrash.act?.takeIf { !it.isFinishing && !it.isDestroyed }
    /** Сообщение: на экране магнитолы — подсказкой, телефону-пульту — тоже (он покажет у себя). */
    fun say(a: MainActivity?, t: String, long: Boolean = true) { a?.let { Tip.show(it, L.t(t), long) }
        if (Remote.role == "host") { Dev.sayT = t; Dev.sayN++ } }

    /** «Прямое управление DSP»: включить/выключить. false — уже так. */
    fun direct(c: Context, on: Boolean): Boolean { val p = p; if (on == p.direct) return false
        p.directResume = false; Engine.directOff(c, !on)
        if (on) {
            // запоминаем всё как было — при выходе вернём
            p.directSave(); if (p.hp()) p.setListen("car"); p.direct = true; p.androidFx = true; p.eqLin = false
            if (Ak7604.active(c) || DspLearn.delayKnobs(c).any { it != null }) { p.huDelay = true; p.outCh = 2; Out.quadActive = false; p.matrix4 = false }
            // чип есть — эквалайзер, бас-буст и Loudness сразу делает он (переключаются как обычно)
            if (Ak7604.active(c)) { p.chipEqDirect(); p.chipFxDirect() }
        } else {
            p.direct = false
            // приложение — к своим настройкам до «Прямого управления»; чип: снова «DSP магнитолы» — значения приложения поверх (без
            // промежуточного возврата заводских), движок — прямо в «ровно» (или к заводским, если «ровно» выключено)
            p.directRestore()
            if (!p.huDelay) DspLearn.leaveToEngine(c, p)
        }
        DspLearn.resync(); Engine.changed(); Engine.route(); Engine.restartOutputs(); return true }
    fun directText(on: Boolean) = if (on) "Прямое управление DSP включено: звук идёт как обычно, без перехвата, Shizuku и ADB." else "Прямое управление DSP выключено: магнитола и приложение вернулись к прежним настройкам."
    /** Чип после смены режима иногда ещё занят возвратом заводских значений — через 1,5 с отправляем всё ещё раз. */
    fun hu2() { main.postDelayed({ if (p.huDelay) { DspLearn.resync(); Engine.changed(false) } }, 1500) }
    /** Включить режим «DSP магнитолы»: каналы (задержки, уровни, фаза, ФВЧ/ФНЧ) делает чип, общее — приложение. */
    fun enterHu(c: Context, a: MainActivity?) { val p = p
        // до этого было «Прямое управление» — возвращаемся в него же, со всеми его настройками
        if (p.directResume && !p.direct) { p.directResume = false; if (direct(c, true)) { a?.show(); say(a, directText(true)) }; hu2(); return }
        if (p.hp()) p.setListen("car"); p.huDelay = true; p.outCh = 2; Out.quadActive = false; p.matrix4 = false
        DspLearn.resync(); Engine.changed(); Engine.restartOutputs(); a?.show(); hu2()
        if (DspLearn.delayKnobs(c).none { it != null }) say(a, "Режим включён. Чтобы задержки и настройки каналов ушли в чип, научи приложение его регуляторам: Настройки → Магнитола → «DSP магнитолы — обучение».") }
    /** Кнопка «DSP магнитолы», DSP найден: с чипом AK7604 — «Прямое управление DSP», иначе — режим «DSP магнитолы». */
    fun huOn(c: Context, a: MainActivity?) {
        if (Ak7604.active(c) && !p.direct) { Engine.directOff(c, false); if (direct(c, true)) { a?.show(); say(a, directText(true)) }; hu2() } else enterHu(c, a) }
    /** Ушли из режима «DSP магнитолы» — регуляторы магнитолы возвращаются как были. */
    fun leaveHu(c: Context, a: MainActivity?) { val p = p
        if (p.direct) { Engine.directOff(c, true); p.directResume = true; p.direct = false; p.directRestore(); if (p.huDelay) DspLearn.resync() else DspLearn.leaveToEngine(c, p); Engine.route(); say(a, "Прямое управление DSP выключено: этот режим обрабатывает звук в самом приложении.") }
        if (p.huDelay) { p.huDelay = false; DspLearn.leaveToEngine(c, p) } }   // звук теперь делает приложение — родной DSP прямо в «ровно»
    /** 4 выхода Android выбранным способом (null — назад на 2 канала). */
    fun quadUse(id: String?) { val p = p
        if (id != null && p.hp()) p.setListen("car")
        if (id == null) { p.outCh = 2; Out.quadActive = false } else { p.outCh = 4; p.quadWay = id; Out.wayId = id; Out.quadActive = true; p.matrix4 = false; p.sceneOn = true }
        Engine.changed(); Engine.restartOutputs() }
    /** Выход: "2" — 2 канала, "2m" — «Как DSP · 2 канала» (из карточки «DSP магнитолы»), "4" — 4 выхода Android (проверенный способ). */
    fun out(c: Context, v: String, a: MainActivity?) { val p = p
        when (v) {
            "2" -> { leaveHu(c, a); if (p.hp()) p.setListen("car"); p.outCh = 2; Out.quadActive = false; Engine.changed(); Engine.restartOutputs() }
            "2m" -> { leaveHu(c, a); p.outCh = 2; Out.quadActive = false; p.matrix4 = false; Engine.changed(); Engine.restartOutputs() }
            "4" -> { leaveHu(c, a); if (p.hp()) p.setListen("car"); val ok = Out.ways.firstOrNull { p.quadRes.optString(it.id) == "ok" }
                if (ok != null) quadUse(ok.id) else say(a, "Сначала проверь, какой способ 4 каналов работает на этой магнитоле.") } } }
    /** Машина ↔ наушники (как MainActivity.goListen): наушники и «Прямое управление DSP» несовместимы — выходим и потом возвращаем. */
    /** «Наушники» на пульте — это наушники у телефона: пульт выключается (телефону — его настройки), телефон слушает в наушниках. Магнитола — как была. */
    fun hpFromRemote(c: Context): Boolean { if (!Remote.isClient()) return false; Remote.stop(c, true); listen(c, "hp", null); return true }
    fun listen(c: Context, to: String, a: MainActivity?) { val p = p; if (p.hp() == (to == "hp")) return
        val ui = c.getSharedPreferences("ui", 0)
        if (to == "hp" && p.direct) { p.directResume = true; p.direct = false; p.directRestore(); if (p.huDelay) DspLearn.resync() else DspLearn.leaveToEngine(c, p); ui.edit().putBoolean("hpFromDirect", true).apply() }
        if (p.setListen(to)) Engine.restartOutputs()
        if (to == "car" && ui.getBoolean("hpFromDirect", false)) { ui.edit().remove("hpFromDirect").apply(); if (direct(c, true)) { a?.show(); say(a, directText(true)) } }
        Engine.changed(); Engine.route()
        say(a, if (to == "hp") "🎧 Наушники: свой звук. Настройки машины сохранены и вернутся при выборе «Автомобиль»." else "🚗 Автомобиль: вернулись настройки машины. Настройки наушников сохранены.", false) }

    /** Режим обработки (как выбор в Настройках). a — экран магнитолы: на нём Shizuku/перехват спрашивают разрешение. */
    fun mode(c: Context, md: Mode, user: Boolean, a: MainActivity?) { val p = p
        if (md != Mode.STEREO && p.direct) { if (user) Engine.directOff(c, true); p.direct = false; p.directRestore(); if (p.huDelay) DspLearn.resync() else DspLearn.leaveToEngine(c, p); say(a, "Прямое управление DSP выключено: этот режим обрабатывает звук в самом приложении.") }
        p.mode = md; Engine.changed()
        when (md) {
            Mode.STEREO -> { Engine.route(); a?.show() }
            Mode.MATRIX -> { if (!p.sceneOn) { p.sceneOn = true; Engine.changed() }
                if (Engine.projection == null) { if (a != null) a.askProjection() else say(null, "Перехват звука: разреши его на экране магнитолы (открой там приложение).") } else Engine.route(); a?.show() }
            Mode.SHIZUKU -> shizuku(c, a)
            Mode.HU -> {   // чип — каналы, EQ, бас-буст, Loudness; петля Shizuku — всё остальное, постоянно
                if (p.hp()) p.setListen("car"); p.huDelay = true; p.outCh = 2; Out.quadActive = false; p.matrix4 = false; p.androidFx = true
                if (Ak7604.active(c)) { p.chipEqAuto(); p.chipFxAuto() }
                DspLearn.resync(); Engine.changed(); Engine.route(); Engine.restartOutputs(); shizuku(c, a); hu2()
            }
            Mode.ROOT -> Thread {
                // проверка заново (по выбору режима): раньше «нет» запоминалось до перезапуска, а su в /sbin (Magisk на магнитолах) не искался
                val su = Root.available(true); val ok = su || ShizukuBridge.shellOk(); if (ok) Root.grantAll(c.packageName)
                main.post { say(a, if (su) "Root есть — включаю весь звук через DSP" else if (ok) ShizukuBridge.say("su не найден — весь звук пойдёт через Shizuku") else "Root не найден — на телефоне используй Shizuku")
                    if (ok) { if (!p.sceneOn) { p.sceneOn = true; Engine.changed() }; Engine.route() }; a?.show(); Remote.hostChanged() }
            }.start()
        }
    }
    /** Shizuku: есть экран — как кнопка на нём (установить / запустить / разрешить / включить); нет — включить, если уже разрешён. */
    fun shizuku(c: Context, a: MainActivity?) {
        if (a != null) { a.shizukuFlow(); return }
        when {
            // встроенный ADB подключён — Shizuku не нужен: сразу права и режим
            !ShizukuBridge.granted() && AdbLocal.ready() -> { if (p.mode == Mode.SHIZUKU && !p.sceneOn) { p.sceneOn = true; Engine.changed() }
                ShizukuBridge.grantAsync { r -> main.post { say(null, r); Engine.route(); Remote.hostChanged() } } }
            !ShizukuBridge.installed() -> say(null, "На магнитоле нет Shizuku: подключи там встроенный ADB («Настройки» → «Подключение») — ставить ничего не нужно.")
            !ShizukuBridge.running() -> say(null, "Shizuku на магнитоле не запущен: открой его там и нажми «Запустить» — или подключи там встроенный ADB.")
            !ShizukuBridge.granted() -> say(null, "Разреши приложению DSP пользоваться Shizuku — на экране магнитолы.")
            else -> { if (p.mode == Mode.SHIZUKU && !p.sceneOn) { p.sceneOn = true; Engine.changed() }
                ShizukuBridge.grantAsync { r -> main.post { say(null, r); Engine.route(); Remote.hostChanged() } } }
        }
    }
    /** Topway: EQ чипом магнитолы. */
    fun tw(c: Context, on: Boolean) { val p = p; TwDsp.setOn(c, on)
        if (on) { p.huDelay = true; p.eqChip = true; DspLearn.resync() } else { p.eqChip = false }
        Engine.changed() }
    fun twReset(c: Context, a: MainActivity?) { TwDsp.setOn(c, false); TwDsp.setFlat(c, false); p.eqChip = false; Engine.changed(); say(a, "Возвращаю исходные значения", false) }
    /** FYT: задержки каналов чипом. */
    fun fyt(c: Context, on: Boolean) { val p = p; FytDsp.setOn(c, on)
        if (on) { p.huDelay = true; p.outCh = 2; Out.quadActive = false; p.matrix4 = false; DspLearn.resync() }
        else { FytDsp.restore(c); if (DspLearn.knobs(c).none { it.name.startsWith("Задержка ") } && !Ak7604.active(c)) p.huDelay = false }
        Engine.changed() }
    fun fytReset(c: Context, a: MainActivity?) { FytDsp.setOn(c, false); FytDsp.restore(c); Engine.changed(); say(a, "Возвращаю исходные значения", false) }
    /** FYT: «Использовать DSP магнитолы» (родной баланс, EQ, тонкомпенсация, саб). */
    fun fytUse(c: Context, on: Boolean, done: () -> Unit) { val f = HeadUnit.Fyt
        c.getSharedPreferences("hudsp", 0).edit().putBoolean("want", on).apply()   // выбор запоминается: при следующем запуске включится сам
        if (on) { f.use(true); f.calibrate(c) { Thread { f.flat() }.start(); done() } } else f.use(false) }
    /** Петля: попробовать снова / выключить (вернуть обычный звук). */
    fun loopRetry() { val p = p; p.submixBad = false; p.loopBad = false; ShizukuBridge.hold = false; Engine.changed(); ShizukuBridge.stopLoop(); Engine.route() }
    fun loopOff() { ShizukuBridge.stopLoop(); p.mode = Mode.STEREO; Engine.changed(); Engine.route() }
    /** «Звук мимо DSP»: плеер открыл поток раньше петли — его звук в петлю не попадёт, пока он не начнёт играть заново.
     *  Пауза → петля заново → Play (то же, что сделать руками). Плеер, который не слушает кнопки, просто играет дальше как было. */
    fun loopKick(c: Context) { val am = c.getSystemService(android.media.AudioManager::class.java)
        fun key(k: Int) = runCatching { am.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, k)); am.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, k)) }
        val was = runCatching { am.isMusicActive }.getOrDefault(false)
        Thread { runCatching {
            if (was) { key(android.view.KeyEvent.KEYCODE_MEDIA_PAUSE); Thread.sleep(450) }
            ShizukuBridge.hold = false; ShizukuBridge.stopLoop(); main.post { runCatching { Engine.route() } }
            var t = 0; while (!ShizukuBridge.looping && t < 30) { Thread.sleep(100); t++ }
            if (was) key(android.view.KeyEvent.KEYCODE_MEDIA_PLAY)
            Engine.note("Звук мимо DSP: пауза → петля заново → Play" + if (ShizukuBridge.looping) "" else " (петля не включилась)") } }.start() }

    /** Команда пульта (магнитола, главный поток). */
    fun run(c: Context, cmd: String, v: Any?) { val a = act(); val p = p
        fun on() = v == true || v == "true"
        when (cmd) {
            "mode" -> { val md = runCatching { Mode.valueOf(v.toString()) }.getOrNull() ?: return; mode(c, md, true, a) }
            "dir" -> if (direct(c, on())) { a?.show(); say(a, directText(on())) }
            "hu" -> huOn(c, a)
            "huOff" -> leaveHu(c, a)
            "out" -> out(c, v.toString(), a)
            "listen" -> listen(c, v.toString(), a)
            "tw" -> tw(c, on())
            "twReset" -> twReset(c, a)
            "twFlat", "huFlat" -> { DspLearn.setFlat(c, on()); Engine.changed() }
            "fyt" -> fyt(c, on())
            "fytLvl" -> { FytDsp.setLvl(c, on()); Engine.changed() }
            "hw" -> { val o = v as? JSONObject ?: return; hwSet(c, o.optString("n"), o.optBoolean("v")) }
            "fytOff" -> { FytDsp.setOn(c, false); Engine.changed() }
            "fytReset" -> fytReset(c, a)
            "fytUse" -> fytUse(c, on()) { main.post { a?.show(); Remote.hostChanged() } }
            "fytSet" -> { val o = v as? JSONObject ?: return; val f = HeadUnit.Fyt; val x = f.ctls.firstOrNull { it.ok && it.key == o.optString("k") } ?: return
                f.set(x, o.optInt("v")) { ok -> main.post { if (!ok) say(a, "✖ Магнитола не приняла", false); a?.show(); Remote.hostChanged() } } }
            "fytFlat" -> Thread { HeadUnit.Fyt.flat(); main.post { a?.show(); Remote.hostChanged() } }.start()
            "fytStock" -> HeadUnit.Fyt.restore()
            "shz" -> shizuku(c, a)
            "proj" -> if (a != null) a.askProjection() else say(null, "Перехват звука: разреши его на экране магнитолы (открой там приложение).")
            "loopRetry" -> { loopRetry(); say(a, "Включаю петлю заново", false) }
            "loopKick" -> { loopKick(c); say(a, "Пауза → петля заново → Play", false) }
            "loopOff" -> loopOff()
            // пульт: сменили выход петли — петля магнитолы перезапускается (без сброса «не работает здесь»)
            "loopRestart" -> { ShizukuBridge.stopLoop(); Engine.route() }
            // пульт: «Забыть выученное» — как на магнитоле
            "forget" -> { DspLearn.restoreAll(c, true); DspLearn.resetLearning(c); Engine.changed(); say(a, "Выученное забыто, регуляторы магнитолы — как были", false) }
            "root" -> Thread { Root.available(true); val r = Root.grantAll(c.packageName); main.post { say(a, "root: $r"); a?.show(); Remote.hostChanged() } }.start()
            "import" -> Thread { val t = runCatching { DspLearn.importTo(c, p) }.getOrElse { "✖ " + it.message }; main.post { Engine.changed(); say(a, t); a?.show(); Remote.hostChanged() } }.start()
            "restore" -> { DspLearn.setFlat(c, false); runCatching { DspLearn.restoreAll(c, true) }; runCatching { if (HeadUnit.Fyt.active) HeadUnit.Fyt.use(false) }; say(a, "Возвращаю настройки DSP магнитолы к исходным", false) }
            "akProbe" -> if (a != null) a.akProbeAsk() else say(null, "Проба AK7604 — на экране магнитолы: открой там приложение (Настройки → Магнитола).")
            "quadTest" -> if (a != null) { a.openQuad() } else say(null, "Проверка 4 каналов — на экране магнитолы: открой там приложение (Настройки → «4 канала»).")
            else -> return
        }
        a?.let { x -> main.post { if (!x.isFinishing) x.show() } }
    }

    /** Пульт поменял настройки (как ползунками и переключателями на магнитоле): то, что при этом делает её экран, — здесь
     *  (перезапуск выхода, возврат регуляторов чипа, петля, вкл/выкл обработки). b — настройки до изменения (toJson). */
    fun afterSet(c: Context, b: JSONObject) { val p = p; val n = p.toJson()
        fun ch(k: String) = b.opt(k)?.toString() != n.opt(k)?.toString()
        if (ch("enabled")) { val on = p.enabled; p.enabled = !on; Engine.setEnabled(c, on) }
        if (ch("huDel")) { if (!p.huDelay) DspLearn.leaveToEngine(c, p) else DspLearn.resync() }
        if (ch("och") && p.outCh != 4) Out.quadActive = false
        if (ch("och") || ch("m4") || ch("lis")) Engine.restartOutputs()
        if (ch("lout")) { ShizukuBridge.stopLoop(); Engine.route() }
        else if (ch("afx") || ch("glob") || ch("buf") || ch("forced")) Engine.route()
    }
}
