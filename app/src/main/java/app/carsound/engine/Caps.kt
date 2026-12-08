package app.carsound

/**
 * Что работает в текущем режиме, а что нет. Звук может идти тремя путями:
 *  • через движок приложения (Shizuku/root-петля, перехват или встроенный плеер) — работает всё;
 *  • «Прямое управление DSP» — эффекты Android + чип: тембр и «Бас» переносятся в эквалайзер, динамики «Баса», каналов и т. п. нет;
 *  • без перехвата (только эффекты Android на плеерах) — эквалайзер, компрессор, лимитер, громкость.
 * why() → null, если функция сейчас работает, иначе — короткое объяснение (кнопки в карточке становятся серыми).
 */
object Caps {
    fun engine(p: Params): Boolean = (!p.direct && (Dev.loop || Dev.capture || Dev.playing)) || (p.direct && p.directSelf() && Dev.loop)
    /** Движок включится сам, как только понадобится (Shizuku/root-петля или перехват) — такие функции не серые. */
    fun canEngine(p: Params): Boolean = !p.direct && (((p.shz() || p.mode == Mode.STEREO) && Dev.shellOk()) || p.mode == Mode.ROOT || (p.mode == Mode.MATRIX && Dev.proj))
    /** «Прямое управление DSP» + Shizuku: добавки (пространство и т. п.) работают движком поверх DSP магнитолы. */
    fun extras(p: Params) = p.direct && (Dev.loop || Dev.shellOk())
    /** Что в «Прямом управлении» с Shizuku делает движок поверх DSP магнитолы. */
    private val DIRECT_OK = setOf("space", "bassdyn", "bassfx", "vbass", "loud", "dyneq")
    private fun chipKinds(p: Params) = if (p.huDelay) p.huChip else emptySet()
    /** Почему: отдельной фразой (переводится отдельно). */
    fun where(p: Params) = if (p.direct) "Сейчас «Прямое управление DSP»: звук не идёт через приложение." else "Сейчас звук не идёт через приложение (нет Shizuku или перехвата)."
    /** Как сейчас идёт звук — одной строкой (главный экран, «DSP магнитолы», настройки). */
    fun path(p: Params): String = when {
        !p.enabled -> "Обработка выключена"
        p.direct && Dev.loop && p.directSelf() -> "Звук: «Прямое управление DSP» — у DSP нет своего эквалайзера, всё делает движок приложения (Shizuku)"
        p.direct && Dev.loop -> "Звук: «Прямое управление DSP» — эффекты Android + чип; то, чего они не умеют, — движок (Shizuku)"
        p.direct -> "Звук: «Прямое управление DSP» — эффекты Android + чип"
        Dev.loop && p.mode == Mode.ROOT -> "Звук: через приложение (root) — работает всё"
        Dev.loop -> "Звук: через приложение (Shizuku) — работает всё"
        canEngine(p) && !p.needEngine() -> "Звук: эффекты Android — Shizuku подключится сам, когда понадобится (потом уже не отключается — без переходов)"
        Dev.capture -> "Звук: через приложение (перехват) — работает всё"
        else -> "Звук: только эффекты Android — без перехвата"
    } + if (p.huDelay) " · " + "каналы: чип магнитолы" else ""
    /** Кто исполняет функцию сейчас: "engine" (свой движок — Shizuku/root/перехват/плеер), "android" (эффекты Android), "chip" (DSP магнитолы);
     *  null — сейчас не работает (серая карточка) или неважно. */
    fun who(p: Params, f: String, ch: Int = 0): String? {
        if (!p.enabled) return null
        val eng = engine(p) || canEngine(p); val ck = chipKinds(p)
        val chipDly = p.huDelay && DspLearn.delayKnobs(Engine.app).any { it != null }
        if (why(p, f, ch) != null) return null
        // «Прямое управление» без эквалайзера в чипе и с работающей петлёй: эффект Android снят, всё делает движок (как обычный Shizuku)
        val dir = p.direct && !(p.directSelf() && Dev.loop)
        return when (f) {
            "eq" -> if (p.eqChipNow()) "chip" else if (eng) "engine" else "android"
            // «Прямое» без EQ в чипе, движок работает, но компрессор (и лимитер) выбран «Android» — его делает Android (androidDynLoop)
            "comp" -> if (dir) (if (p.dynEng && extras(p)) "engine" else "android") else if (p.androidDynLoop()) "android" else if (eng) "engine" else "android"
            "lim" -> if (dir) (if ((p.dynEng || p.dynPart) && extras(p)) "engine" else "android") else if (p.androidDynLoop() && !p.dynPart) "android" else if (eng) "engine" else "android"
            // без движка подъём тембра, «Баса» и Loudness делает эффект Android (SessionFx.fxTarget) — как у движка, без перехода
            "loud" -> if (p.ldChipNow()) "chip" else if (eng || extras(p)) "engine" else if (p.androidFx) "android" else null
            "tone", "bass" -> if (dir) (if ((if (f == "tone") p.toneEng else p.bassEng) && extras(p)) "engine" else if (p.eqChipNow()) "chip" else "android") else if (eng) "engine" else if (p.androidFx) "android" else null
            "space", "bassdyn", "bassfx", "vbass" -> if (eng || extras(p)) "engine" else null
            "lin", "hp" -> if (eng) "engine" else null
            "chmain" -> if (!p.hp() && chipDly) "chip" else if (eng) "engine" else if (p.androidFx) "android" else null
            "chflt" -> if (!p.hp() && p.chipDoes("hp", ch) && p.chipDoes("lp", ch)) "chip" else if (eng) "engine" else if (p.androidFx) "android" else null
            "cheq", "chdyn" -> if (eng) "engine" else if (p.androidFx) "android" else null
            "dly" -> if (chipDly) "chip" else if (eng) "engine" else null
            else -> null
        }
    }
    /** Подпись исполнителя. */
    fun whoName(p: Params, w: String) = when (w) { "chip" -> "DSP магнитолы"; "android" -> "Android"
        else -> when { p.shz() -> Dev.shellName(); p.mode == Mode.ROOT -> "root"; p.mode == Mode.MATRIX && Dev.capture -> "перехват"; else -> "приложение" } }
    fun why(p: Params, f: String, ch: Int = 0): String? {
        if (!p.enabled || engine(p) || canEngine(p)) return null
        if (f in DIRECT_OK && extras(p)) return null
        return when (f) {
            "tone" -> if (p.direct || p.androidFx) null else "Тембр делает движок приложения. В «Прямом управлении DSP» он уходит в эквалайзер."
            "bass" -> if (p.direct || p.androidFx) null else "«Бас» делает движок приложения. В «Прямом управлении DSP» его подъём уходит в эквалайзер."
            "bassdyn" -> "Компрессор и лимитер баса работают только в движке приложения."
            "bassfx" -> "Мягкость баса и «без гула» работают только в движке приложения."
            "loud" -> if (p.chipFxNow() || p.androidFx) null else "Loudness и бас-буст приложения работают в его движке. С чипом магнитолы включи «Бас-буст и Loudness — чипом»."
            "vbass" -> "Бас без саба (гармоники) работает только в движке приложения."
            "lin" -> "Линейная фаза работает только в движке приложения."
            "dyneq" -> if (p.direct) "Динамический EQ делает движок приложения поверх DSP магнитолы — нужен Shizuku. Без него работает только обычная кривая." else "Динамический EQ работает только в движке приложения."
            "hp" -> "Объёмная сцена, голос, ширина и «комната» в наушниках работают только в движке приложения."
            "space" -> "Пространство (реверберация, дилей, комнаты, ширина, восстановление верхов) работает в движке приложения."
            // без движка каналы работают попарно: эффект Android на стороне — ПЛ задаёт левую сторону, ПП — правую
            "cheq", "chdyn" -> if (p.hp() && ch >= 2) "Задние каналы наушников — часть объёмной сцены: она работает только в движке приложения." else if (p.androidFx && ch < 2) null else if (p.androidFx) "Без движка приложения каналы работают попарно: тыл звучит с настройками своей стороны — настраивай ПЛ / ПП." else "Отдельные каналы без движка приложения делают эффекты Android — они выключены."
            "chflt" -> if (p.hp()) (if (ch < 2 && p.androidFx) null else "Задние каналы наушников — часть объёмной сцены: она работает только в движке приложения.") else if (p.chipDoes("hp", ch) && p.chipDoes("lp", ch)) null else if (p.androidFx && ch < 2) null else "Без движка приложения и чипа фильтры работают попарно: тыл — как перед своей стороны (ПЛ / ПП)."
            "chmain" -> if (p.hp() && ch < 2 && p.androidFx) null else if (p.hp()) "Задние каналы наушников — часть объёмной сцены: она работает только в движке приложения." else if (p.huDelay && DspLearn.delayKnobs(Engine.app).any { it != null }) null else "Задержки и уровни каналов делает движок приложения или чип магнитолы (режим «DSP магнитолы»)."
            else -> null
        }
    }
}
