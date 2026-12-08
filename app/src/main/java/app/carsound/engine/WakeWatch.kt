package app.carsound

/**
 * Автозапуск после сна магнитолы. Магнитолы FYT (и многие другие) при выключении зажигания закрывают сторонние приложения
 * насовсем, а после сна не шлют «включение» — BOOT_COMPLETED приходит только при настоящей перезагрузке. Закрытое так
 * приложение не получает ни одного системного сообщения, пока его не откроют руками.
 * Shizuku сон переживает: от имени оболочки работает маленький скрипт (assets/dsp_wake.sh) — заметил сон, и если обработка
 * была включена, а службы нет, — будит её. Что «была включена» — файл-флаг: пишем, только пока включены DSP и «Автостарт».
 */
object WakeWatch {
    private const val D = "/data/local/tmp/dsp_wake"
    private const val VER = "2"
    @Volatile private var want: String? = null      // что записано во флаг в этом запуске: «нужно будить/нужен сторож удаления»
    /** Изменился файл возврата (приложение начало/перестало менять регуляторы магнитолы) — пересмотреть на следующем тике. */
    fun kick() { want = null }
    @Volatile private var guardInit = false
    @Volatile private var busy = false
    @Volatile private var failAt = 0L              // когда не вышло: повтор не раньше чем через минуту
    @Volatile var state = ""                        // для настроек: ok — следит, need — нужен Shizuku, off, fail

    /** Раз в тик службы (2,5 с): сменилось «нужно/не нужно» или ещё не запускали в этом процессе — обновить флаг и скрипт. */
    fun tick(p: Params) {
        // только на магнитоле: телефон засыпает при каждом выключении экрана, а приложения насовсем не закрывает
        val need = p.enabled && p.autoStart && runCatching { DspLearn.headUnit(Engine.app).yes }.getOrDefault(false)
        // сторож удаления: приложение меняло регуляторы родного DSP — если его удалят, скрипт вернёт их к заводским (файл возврата)
        val guard = runCatching { DspLearn.touched(Engine.app) }.getOrDefault(false)
        // файл возврата — свежий в каждом запуске (и после обновления с 1.0.80, где его не было вовсе)
        if (guard && !guardInit) { guardInit = true; runCatching { DspLearn.guardSoon(Engine.app) } }
        val st = "$need/$guard"
        if (st == want || busy) return
        // не вышло (Shizuku ещё поднимается, ошибка) — следующая попытка не раньше чем через минуту, а не каждый тик
        val now = android.os.SystemClock.elapsedRealtime(); if (failAt != 0L && now - failAt < 60_000) return
        if (!ShizukuBridge.shellOk() && Root.known != true) { if (need) state = "need"; return }
        busy = true; failAt = now   // снимется, если получится
        Thread {
            runCatching {
                val r = if (need || guard) {
                    val sh = Engine.app.assets.open("dsp_wake.sh").bufferedReader().readText()
                    // старая версия скрипта (обновили приложение) — остановить, запустить новую
                    ShizukuBridge.exec((if (need) "touch $D.on; " else "rm -f $D.on; ") + "if [ \"\$(cat $D.ver 2>/dev/null)\" != \"$VER\" ]; then p=\$(cat $D.pid 2>/dev/null); [ -n \"\$p\" ] && grep -q dsp_wake /proc/\$p/cmdline 2>/dev/null && kill \$p; rm -f $D.pid; fi\n" +
                        "cat > $D.sh <<'DSPEOF'\n$sh\nDSPEOF\nchmod 755 $D.sh\n" +
                        // своя сессия (setsid): закроется служба оболочки вместе с приложением — скрипт останется
                        "if command -v setsid >/dev/null 2>&1; then setsid nohup sh $D.sh >/dev/null 2>&1 < /dev/null & else nohup sh $D.sh >/dev/null 2>&1 < /dev/null & fi\necho started")
                } else ShizukuBridge.exec("rm -f $D.on; echo off")
                val ok = if (need || guard) r.contains("started") else !r.startsWith("ERR")
                if (ok) { want = st; failAt = 0L }
                state = if (need) (if (ok) "ok" else "fail") else "off"
                Engine.note("Автостарт после сна: $state " + r.trim().take(120))
            }
            busy = false
        }.start()
    }
}

/** Для настроек: что со слежением за сном, по-человечески. */
fun WakeWatch.text(): String = when (state) { "ok" -> ShizukuBridge.say("следит (через Shizuku)"); "need" -> L.t("нужен запущенный Shizuku или встроенный ADB"); "fail" -> L.t("не запустилось — см. журнал"); "off" -> L.t("выключено"); else -> "…" }
