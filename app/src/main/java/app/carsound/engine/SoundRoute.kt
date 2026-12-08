package app.carsound

import android.content.Context

/**
 * Доходит ли звук, который сейчас играет, до движка приложения — живая проверка для шапки, «Проверки совместимости» и пульта.
 * Петля (оба пути) и перехват отмечают, когда на их входе последний раз был звук; здесь это сводится с тем, кто сейчас играет.
 * Раньше шапка писала «Свой движок: весь звук», как только петля открылась, — даже если музыка шла мимо неё (плеер заиграл
 * раньше петли, приложение запрещает перехват, звук идёт не через Android — радио, Bluetooth магнитолы).
 */
object SoundRoute {
    /** Последний блок со звуком на входе движка (петля, перехват), мс по elapsedRealtime. */
    @Volatile var heardAt = 0L
    /** Сколько тишины на входе считается «мимо» при играющей музыке: переход между треками и тихое вступление — не беда. */
    const val QUIET_MS = 3000L

    /** Состояние: код и приложения, о которых речь (подписи).
     *  "" — проверять нечего (обработка выключена, движок не слушает весь звук);
     *  "ok" — звук идёт через движок; "idle" — движок слушает, ничего не играет;
     *  "deny" — играет только приложение, запретившее перехват (Spotify в основной петле): ему EQ делает Android, движок его не слышит;
     *  "miss" — играет приложение, чей звук движок должен слышать, а на входе тишина: звук идёт мимо DSP. */
    class S(val code: String, val apps: List<String>)

    /** Чистая логика (её проверяют тесты). act — играющие чужие приложения (пакет → разрешает ли перехват: true/false/null — не знаю). */
    fun classify(enabled: Boolean, engIn: Boolean, quietMs: Long, ownPlaying: Boolean, act: Map<String, Boolean?>, musicActive: Boolean, loopMode: String): S {
        if (!enabled || !engIn) return S("", emptyList())
        if (quietMs < QUIET_MS || ownPlaying) return S("ok", act.keys.toList())
        if (act.isEmpty()) return S(if (musicActive && loopMode == "submix") "miss" else "idle", emptyList())
        // основная петля (AudioPolicy) не ловит запретивших перехват — это не поломка, им EQ делает Android
        // разрешает ли приложение перехват, ещё не известно — не судить (через секунду-другую будет известно)
        if (loopMode == "loop") { if (act.values.any { it == null }) return S("", emptyList())
            val deny = act.filterValues { it == false }.keys.toList(); val rest = act.keys.filter { it !in deny }
            return if (rest.isEmpty()) S("deny", deny) else S("miss", rest) }
        return S("miss", act.keys.toList())
    }

    fun now(c: Context, p: Params): S {
        val eng = ShizukuBridge.looping || Engine.captureOn
        if (!p.enabled || !eng) return S("", emptyList())
        val quiet = android.os.SystemClock.elapsedRealtime() - heardAt
        val act = LinkedHashMap<String, Boolean?>()
        // перехват (матрица без Shizuku): слышит только перехваченные приложения — остальные играют с EQ Android, это не поломка
        val capPk = if (ShizukuBridge.looping) null else runCatching { Engine.captured.values.toList().map { it.pkg }.toSet() }.getOrDefault(emptySet())
        runCatching { for (s in Engine.dumpSessions.values) if (s.active && s.pkg != c.packageName && Sessions.capturable(s.usage) && (capPk == null || s.pkg in capPk))
            act[s.pkg] = if (capPk != null) true else Sessions.captureKnown(s.pkg) ?: null.also { ask(c, s.pkg) } }
        val music = runCatching { c.getSystemService(android.media.AudioManager::class.java).isMusicActive }.getOrDefault(false)
        return classify(true, true, quiet, Engine.player?.playing == true, act, music, if (ShizukuBridge.looping) ShizukuBridge.mode else "cap")
    }

    private val asking = java.util.Collections.synchronizedSet(HashSet<String>())
    /** Узнать в фоне (dumpsys package — сотни мс), не в главном потоке. */
    private fun ask(c: Context, pkg: String) { if (asking.add(pkg)) Thread { runCatching { Sessions.captureAllowed(c, pkg) }; asking.remove(pkg) }.start() }
    /** Имя приложения для подписи (Spotify, Яндекс Музыка…), а не пакет. */
    fun label(c: Context, pkg: String): String = runCatching { val pm = c.packageManager; pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
}
