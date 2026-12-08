package app.carsound

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong

// Пресеты на всю систему (тембр, компрессор, лимитер, «Бас», Loudness, бас-буст, запас) и «Мои».

/** Пресеты мастера: одним нажатием — тембр, компрессор и лимитер под задачу. */
object MasterPresets {
    /** Полный пресет системы: тембр, компрессор, лимитер, «Бас», тонкомпенсация, бас-буст, бас без саба — и всё глубже:
     *  правка эквалайзера приложения, динамический EQ, антишипение, восстановление верха, голос и ширина, бас в моно, пространство.
     *  Не трогаются только каналы, сцена, задержки и эквалайзер сайта (подгонка под салон) — это своя настройка машины. */
    class P(val id: String, val name: String, val tone: DoubleArray?, val comp: Pair<String, String>?, val lim: String, val about: String,
            val bass: String = "", val loud: Pair<Double, Double> = 1.0 to 0.0, val bb: Pair<Double, Double>? = null, val vb: Double = 0.0, val head: Double = 0.0, val cat: String = "",
            /** «Без сжатия»: компрессор и «Бас» выключены, тембр не смягчается, лимитер только страхует от перегруза, а место под подъёмы — полным запасом на входе. */
            val open: Boolean = false)
    val list = listOf(
        P("clean", "Чисто", null, null, "clean", "Ничего лишнего: тембр, компрессор, «Бас» и бас-буст выключены, лимитер только ловит пики.", "", 1.0 to 0.0, null, head = 0.0, cat = "Универсальные"),
        P("open", "Открыто", doubleArrayOf(2.0, 0.0, 0.5, 2.0), null, "clean", "Без сжатия: живая динамика как в записи, чуть больше низа и воздуха. Лимитер только страхует от перегруза.", "", 1.0 to 1.0, null, head = 3.0, cat = "Без сжатия", open = true),
        P("openbass", "Бас без сжатия", doubleArrayOf(6.0, 0.0, 0.0, 1.5), null, "clean", "Много баса, но ни компрессора, ни потолка: удар бочки целиком. Место под подъём — запасом по песне: тише только громкие записи, тихие — громче оригинала.", "", 1.0 to 2.0, 50.0 to 4.0, head = 7.0, cat = "Без сжатия", open = true),
        P("openrock", "Рок без сжатия", doubleArrayOf(4.0, -1.0, 2.0, 3.0), null, "clean", "Бочка, бас и гитары с полной динамикой, голос вперёд. Ничего не поджимается.", "", 1.0 to 1.5, null, head = 5.0, cat = "Без сжатия", open = true),
        P("openrap", "Рэп без сжатия", doubleArrayOf(6.5, -1.0, 1.5, 2.0), null, "clean", "Глубокий 808 и чёткий голос — без компрессора, удары целиком.", "", 1.0 to 2.5, 45.0 to 4.0, head = 7.0, cat = "Без сжатия", open = true),
        P("openedm", "Электро без сжатия", doubleArrayOf(6.0, -1.5, 1.0, 3.5), null, "clean", "Качающий низ и яркий верх, но без «радийной» плотности: бочка бьёт, а не давит.", "", 1.0 to 2.0, 55.0 to 3.0, head = 7.0, cat = "Без сжатия", open = true),
        P("openpop", "Поп без сжатия", doubleArrayOf(3.0, -0.5, 1.5, 2.5), null, "clean", "Ярко и разборчиво, голос впереди, бас плотный — с живой динамикой.", "", 1.0 to 1.5, null, head = 4.0, cat = "Без сжатия", open = true),
        P("openquiet", "Тихо — без сжатия", doubleArrayOf(3.0, 0.0, 0.5, 2.0), null, "clean", "Для малой громкости: Loudness добавляет низ и верх, ничего не сжимается.", "", 1.5 to 2.5, null, head = 4.0, cat = "Без сжатия", open = true),
        // «Совсем без сжатия»: и лимитер выключен — ничего не сжимается вообще; от перегруза — только запас на входе
        P("raw", "Как есть", null, null, "off", "Совсем без обработки динамики: ни компрессора, ни лимитера, ни мягкости. Только твой эквалайзер и сцена; громкие записи — тише ровно настолько, чтобы не было перегруза.", "", 1.0 to 0.0, null, head = 0.0, cat = "Совсем без сжатия", open = true),
        P("rawbass", "Бас — совсем без сжатия", doubleArrayOf(6.0, 0.0, 0.0, 1.5), null, "off", "Подъём низа без компрессора и лимитера — удар целиком. Запас по песне (до 9,5 дБ): громкие записи тише ровно настолько, чтобы не хрипело, тихие — громче оригинала. Захрипит — убавь или возьми «Бас без сжатия» (там лимитер-страховка).", "", 1.0 to 2.0, 50.0 to 4.0, head = 9.5, cat = "Совсем без сжатия", open = true),
        P("rawrock", "Рок — совсем без сжатия", doubleArrayOf(4.0, -1.0, 2.0, 3.0), null, "off", "Полная динамика записи, бочка и гитары как есть, голос вперёд. Ничего не сжимается.", "", 1.0 to 1.5, null, head = 5.0, cat = "Совсем без сжатия", open = true),
        P("rawrap", "Рэп — совсем без сжатия", doubleArrayOf(6.5, -1.0, 1.5, 2.0), null, "off", "808 и голос без компрессора и лимитера. Запас по песне (до 9,5 дБ) — если захрипит, убавь громкость.", "", 1.0 to 2.5, 45.0 to 4.0, head = 9.5, cat = "Совсем без сжатия", open = true),
        P("rawedm", "Электро — совсем без сжатия", doubleArrayOf(6.0, -1.5, 1.0, 3.5), null, "off", "Низ и верх без «радийной» плотности и без страховки: бочка бьёт как в записи.", "", 1.0 to 2.0, 55.0 to 3.0, head = 9.5, cat = "Совсем без сжатия", open = true),
        P("rawpop", "Поп — совсем без сжатия", doubleArrayOf(3.0, -0.5, 1.5, 2.5), null, "off", "Ярко, голос впереди, живая динамика — ничего не поджимается.", "", 1.0 to 1.5, null, head = 4.0, cat = "Совсем без сжатия", open = true),
        P("natural", "Естественно", doubleArrayOf(1.5, 0.0, 0.5, 1.5), null, "clean", "Как в записи, чуть живее: лёгкий низ и воздух сверху. Общего сжатия нет — только бас слегка выровнен.", "sq", 1.0 to 1.0, null, head = 2.0, cat = "Универсальные"),
        P("full", "Объёмно", doubleArrayOf(3.0, -0.5, 0.5, 2.5), "uni" to "city", "loud", "Плотный, широкий звук на каждый день: низ, воздух, ровная громкость.", "soft", 1.0 to 2.0, 60.0 to 3.0, head = 2.0, cat = "Универсальные"),
        P("rock", "Рок", doubleArrayOf(4.5, -1.5, 2.5, 3.5), null, "clean", "Рок с живой динамикой: бочка и бас бьют, гитары и вокал вперёд. Общий компрессор выключен, сжат только бас (собран и бьёт ровно), запас 3 дБ — удары не срезаются.", "punch", 1.0 to 1.5, 80.0 to 3.0, head = 6.0, cat = "Рок"),
        P("heavy", "Тяжёлый рок", doubleArrayOf(5.0, -2.0, 3.0, 3.5), "rock" to "city", "solid", "Современный тяжёлый звук: плотная стена гитар, бочка и бас в грудь, гроул разборчив. Компрессор и лимитер мягко держат громкость, удары не срезаются.", "punch", 1.0 to 2.0, 60.0 to 3.0, head = 3.0, cat = "Рок"),
        P("metal", "Метал", doubleArrayOf(4.0, -3.0, 2.5, 3.0), "rock" to "city", "solid", "Быстрая бочка без каши: убрана бубнящая середина, гитары читаются, верх с атакой.", "punch", 1.0 to 1.5, 80.0 to 2.0, head = 3.0, cat = "Рок"),
        P("hits", "Резкие удары", doubleArrayOf(4.0, -1.0, 1.5, 3.0), "rock" to "city", "solid", "Для песен, где тишина сменяется резким ударом баса, бочки и гитар: запас 3 дБ на входе, компрессор держит плотность, лимитер с упреждением ловит удар до того, как он ударит по усилителю, — громко, плотно и без хрипа.", "punch", 1.0 to 2.0, null, head = 6.0, cat = "Рок"),
        P("alt", "Альтернатива", doubleArrayOf(3.0, -1.0, 1.5, 2.5), "rock" to "quiet", "clean", "Гитары и голос с воздухом, бережное сжатие.", "sq", 1.0 to 1.5, null, head = 4.0, cat = "Рок"),
        P("punk", "Панк", doubleArrayOf(3.0, -1.0, 2.5, 3.0), "rock" to "city", "loud", "Напористо и в лицо: середина и верх вперёд, плотно.", "punch", 1.0 to 1.0, null, head = 2.0, cat = "Рок"),
        P("rap", "Рэп", doubleArrayOf(6.0, -1.0, 1.5, 2.0), "rap" to "city", "loud", "Глубокий саб-бас (808) и чёткий голос.", "deep", 1.2 to 3.0, 45.0 to 6.0, head = 1.0, cat = "Рэп и бас"),
        P("heavyrap", "Тяжёлый рэп", doubleArrayOf(6.0, -1.5, 2.0, 2.5), "rap" to "city", "solid", "Тяжёлый бит: бочка и 808 давят, голос сверху читается. Сжатие и лимитер в разумных пределах — без срезанных ударов.", "punch", 1.0 to 2.5, 54.0 to 5.0, head = 3.0, cat = "Рэп и бас"),
        P("trap", "Трэп / 808", doubleArrayOf(7.0, -1.5, 1.0, 3.0), "rap" to "city", "solid", "Длинные 808 до самого низа и звонкие хэты.", "deep", 1.2 to 3.0, 40.0 to 7.0, head = 2.0, cat = "Рэп и бас"),
        P("phonk", "Фонк", doubleArrayOf(7.0, -1.0, 2.0, 3.5), "edm" to "city", "loud", "Каубелл и бас в грудь, плотно и громко.", "pump", 1.2 to 2.5, 50.0 to 6.0, head = 1.0, cat = "Рэп и бас"),
        P("oldschool", "Олдскул", doubleArrayOf(4.0, 0.0, 1.0, 1.0), "rap" to "quiet", "clean", "Тёплый бит и голос как на виниле, без лишнего сжатия.", "soft", 1.0 to 1.5, null, head = 3.0, cat = "Рэп и бас"),
        P("bass", "Бас", doubleArrayOf(7.0, 0.0, 2.0, 1.0), "edm" to "city", "solid", "Много баса без хрипа: полосы сжимаются отдельно, потолок с запасом.", "pump", 1.2 to 3.0, 50.0 to 6.0, head = 2.0, cat = "Рэп и бас"),
        P("edm", "Электро", doubleArrayOf(6.0, -1.5, 2.0, 3.5), "edm" to "city", "loud", "Качающий низ и яркий верх, плотно и громко.", "pump", 1.2 to 2.5, 55.0 to 5.0, head = 1.0, cat = "Электро"),
        P("house", "Хаус", doubleArrayOf(5.0, -1.0, 2.0, 3.0), "edm" to "city", "loud", "Ровная бочка на четыре, упругий бас, блеск сверху.", "pump", 1.0 to 2.0, 54.0 to 4.0, head = 1.0, cat = "Электро"),
        P("dnb", "Драм-н-бейс", doubleArrayOf(6.0, -1.5, 0.5, 3.5), "edm" to "city", "solid", "Быстрые барабаны с атакой и глубокий рёв баса.", "deep", 1.0 to 2.5, 50.0 to 5.0, head = 2.0, cat = "Электро"),
        P("dubstep", "Дабстеп", doubleArrayOf(7.0, -2.0, 1.5, 3.0), "edm" to "city", "solid", "Тяжёлый воблинг-бас и удар, потолок с запасом.", "pump", 1.2 to 3.0, 45.0 to 7.0, head = 3.0, cat = "Электро"),
        P("chill", "Чилл / лоу-фай", doubleArrayOf(3.0, 0.5, -0.5, -1.0), "jazz" to "quiet", "warm", "Мягко и тепло, верх приглушён — для спокойной езды.", "soft", 1.0 to 1.5, null, head = 2.0, cat = "Электро"),
        P("pop", "Поп", doubleArrayOf(3.0, -0.5, 1.5, 2.5), "pop" to "city", "loud", "Ярко и разборчиво: голос впереди, бас плотный.", "soft", 1.0 to 1.5, 60.0 to 3.0, head = 1.0, cat = "Поп и голос"),
        P("vocal", "Голос", doubleArrayOf(-1.5, -1.0, 3.5, 1.0), "pop" to "city", "clean", "Голос впереди и разборчив.", "sq", 1.0 to 0.0, null, head = 2.0, cat = "Поп и голос"),
        P("acoustic", "Акустика", doubleArrayOf(1.5, 0.5, 1.0, 1.5), "jazz" to "quiet", "clean", "Живые инструменты как в записи: бережно — очень мягкое сжатие пополам с исходным звуком, бас слегка выровнен.", "sq", 1.0 to 1.0, null, head = 4.0, cat = "Поп и голос"),
        P("jazz", "Джаз", doubleArrayOf(2.0, 0.5, 0.5, 1.5), "jazz" to "quiet", "clean", "Контрабас, тарелки и дыхание зала — с полной динамикой.", "sq", 1.0 to 1.0, null, head = 4.0, cat = "Поп и голос"),
        P("classic", "Классика (оркестр)", doubleArrayOf(1.0, 0.0, 0.0, 1.0), null, "clean", "Оркестр с полной динамикой: тихие места тихие, кульминации без среза.", "", 1.0 to 0.0, null, head = 6.0, cat = "Поп и голос"),
        P("talk", "Речь / подкасты", doubleArrayOf(-3.0, -1.0, 3.0, 0.0), "talk" to "city", "clean", "Голос разборчив даже в шуме, без бубнения.", "", 0.5 to 0.0, null, head = 0.0, cat = "Поп и голос"),
        P("drive", "Драйв", doubleArrayOf(5.0, -1.0, 1.5, 3.0), "rock" to "city", "loud", "Плотный бас, яркий верх, громче — для дороги с настроением.", "punch", 1.0 to 2.0, 70.0 to 4.0, head = 1.0, cat = "В дороге"),
        P("city", "Город", doubleArrayOf(4.0, 0.0, 1.5, 2.0), "uni" to "city", "loud", "Пробки и светофоры: тихие места подняты, бас плотный.", "soft", 1.0 to 2.0, 60.0 to 3.0, head = 1.0, cat = "В дороге"),
        P("road", "Трасса", doubleArrayOf(4.0, 0.0, 2.0, 2.0), "uni" to "road", "road", "Шумно: тихие места подняты, громко и ровно.", "soft", 1.5 to 2.0, 60.0 to 3.0, head = 0.0, cat = "В дороге"),
        P("quiet", "Стоянка", doubleArrayOf(3.0, 0.0, 0.5, 2.0), "uni" to "quiet", "clean", "Тихо и подробно: Loudness добавляет низ и верх.", "soft", 1.5 to 2.0, null, head = 3.0, cat = "В дороге"),
        P("night", "Ночь", doubleArrayOf(4.0, 0.0, 1.0, 3.0), "uni" to "night", "night", "Тихо и без скачков громкости.", "night", 1.5 to 2.5, null, head = 0.0, cat = "В дороге"),
        P("spl", "Громко (SPL)", doubleArrayOf(6.0, -1.0, 2.0, 2.0), "edm" to "road", "max", "Максимум громкости и баса — потолок держит лимитер.", "spl", 1.0 to 2.0, 50.0 to 6.0, head = 0.0, cat = "В дороге"))
    /** Наушники — без следов машины: свои названия и описания там, где пресет говорит про дорогу, стоянку, магнитолу.
     *  «Громко (SPL)» в наушниках не показывается (громкость для салона, ушам вредно). */
    private val HP_NAME = mapOf("city" to "На ходу", "road" to "Шумно вокруг", "quiet" to "Тихо и подробно")
    private val HP_ABOUT = mapOf(
        "city" to "Шум вокруг (улица, транспорт): тихие места подняты, бас плотный.",
        "road" to "Громкий фон (метро, самолёт): тихие места подняты, громко и ровно.",
        "quiet" to "Тихо вокруг: Loudness добавляет низ и верх, всё подробно.",
        "drive" to "Плотный бас, яркий верх, громче — для настроения.",
        "chill" to "Мягко и тепло, верх приглушён — для спокойного прослушивания.",
        "openbass" to "Много баса, но ни компрессора, ни потолка: удар бочки целиком. Место под подъём — запасом по песне: тише только громкие записи, тихие — громче оригинала.",
        "rawbass" to "Подъём низа без компрессора и лимитера — удар целиком. Запас по песне (до 9,5 дБ): громкие записи тише ровно настолько, чтобы не хрипело, тихие — громче оригинала. Захрипит — убавь или возьми «Бас без сжатия» (там лимитер-страховка).",
        "raw" to "Совсем без обработки динамики: ни компрессора, ни лимитера, ни мягкости. Только твой эквалайзер и подгонка под наушники; громкие записи — тише ровно настолько, чтобы не было перегруза.")
    val HP_HIDDEN = setOf("spl")
    fun title(id: String, hp: Boolean): String = (if (hp) HP_NAME[id] else null) ?: list.firstOrNull { it.id == id }?.name ?: id
    fun about(id: String, hp: Boolean): String = (if (hp) HP_ABOUT[id] else null) ?: list.firstOrNull { it.id == id }?.about ?: ""
    fun catTitle(cat: String, hp: Boolean) = if (hp && cat == "В дороге") "Вокруг шумно или тихо" else cat
    val cats = listOf("Универсальные", "Без сжатия", "Совсем без сжатия", "Рок", "Рэп и бас", "Электро", "Поп и голос", "В дороге")
    /** Что пресет задаёт «в глубине» сверх тембра и динамики. Раньше эти настройки пресет не трогал — от прошлого пресета (например,
     *  ИИ «Широкая сцена» или «Глубокий бас») оставались реверберация, ширина, своя кривая эквалайзера, и «Рок» звучал по-разному
     *  в зависимости от того, что стояло до него. Теперь всё это сначала — по умолчанию, потом — то, что нужно жанру. */
    private val DEEP_KEYS = listOf("space", "mono", "sHi", "wOn", "hfr", "hfrOn", "dess", "width", "midDb", "vcOn", "eqDyn", "dqP", "dqA", "dqO")
    fun deepReset(p: Params) { val d = Params().toJson(); val o = p.toJson(); for (k in DEEP_KEYS) if (d.has(k)) o.put(k, d.get(k)) else o.remove(k)
        val listen = p.listen; runCatching { p.fromJson(o) }; if (p.listen != listen) p.setListen(listen); p.userN.fill(0.0) }
    private val DQ = mapOf("heavy" to "dq_mud", "metal" to "dq_mud", "hits" to "dq_mud", "punk" to "dq_mud", "road" to "dq_loud", "city" to "dq_loud", "drive" to "dq_loud",
        "night" to "dq_night", "spl" to "dq_sub_guard", "vocal" to "dq_voice", "talk" to "dq_voice")
    private val WIDE = mapOf("full" to 1.2, "edm" to 1.1, "house" to 1.1, "chill" to 1.1, "classic" to 1.15)
    private val MID = mapOf("vocal" to 1.5, "talk" to 2.0)
    /** Глубокие настройки пресета (поверх уже стоящих — в сочетаниях берётся больше; динамический EQ — от последнего, кто его задаёт).
     *  «Совсем без сжатия» — без них: только эквалайзер, тембр и сцена. */
    private fun deep(p: Params, q: P) { if (q.cat == "Совсем без сжатия") return
        DQ[q.id]?.let { p.eqDyn = true; p.dynEqP = it; p.dynEqAmt = 1.0; p.dynEqOver = true; p.hpDq() }
        // яркий верх — антишипение (на «С», «Ш» и хэтах); «Без сжатия» — без него (там ничего не поджимается)
        if (!q.open && (q.tone?.get(3) ?: 0.0) >= 3.0) p.deEss = maxOf(p.deEss, 0.25)
        if (q.id == "vocal" || q.id == "pop") { p.hfrOn = true; p.hfr = maxOf(p.hfr, if (q.id == "vocal") 0.3 else 0.25) }
        if (q.id == "jazz") RevPresets.list.firstOrNull { it.id == "club" }?.let { p.space.room = ""; p.space.applyRev(it); p.space.mix = -28.0 }
        if (p.hp()) return   // в наушниках своя сцена (кроссфид, виртуальные динамики) — ширину и моно низа не трогаем
        WIDE[q.id]?.let { p.vcOn = true; p.width = maxOf(p.width, it) }
        MID[q.id]?.let { p.vcOn = true; p.midDb = maxOf(p.midDb, it) }
        // бас в моно пресеты больше не ставят: у «Баса» есть свой (моно до его раздела), а у «без сжатия» стерео-бас даёт объём
    }
    /** Под исполнителя: в «Прямом управлении» лимитер Android не умеет мягкость и просмотр вперёд, а усиление на входе даёт лишь
     *  наполовину. Если пресету это нужно и есть Shizuku — лимитер делает движок поверх («Android + движок»), сжимает по-прежнему Android. */
    /** Исполнители под пресет (приоритет: DSP магнитолы → Android → движок): что Android не умеет, а пресет на это рассчитан, —
     *  движку, если он есть («Android + движок»: сжимает Android, лимитер — движок). Раньше — только «максимайзер» и мягкость
     *  в «Прямом управлении»; теперь ещё лимитер низа у басовых наборов (подъём низа > 4 дБ: без него бас упирается в потолок
     *  Android — хрип) и то же при «Android» в обычном режиме с петлёй. Loudness поверх чипа — движком (ldEng, в apply/mix). */
    fun engineFit(p: Params) { if (p.dynEng || !p.lim.on) return
        val eng = runCatching { if (p.direct) Caps.extras(p) else p.androidDynLoop() }.getOrDefault(false); if (!eng) return
        if (p.lim.drive > 2.05 || (p.lim.softOn && p.lim.soft >= 0.3) || (p.lim.bassFirst && lowLift(p) > 4.0)) p.dynPart = true }
    fun apply(p: Params, id: String) { val q = list.firstOrNull { it.id == id } ?: return
        deepReset(p); deep(p, q)
        if (q.tone == null) { p.toneOn = false } else { p.toneOn = true; for (i in 0..3) p.tone[i] = q.tone[i] }
        if (q.comp == null) { p.comp.on = false; p.comp.style = ""; p.comp.place = "" } else p.comp.preset(q.comp.first, q.comp.second)
        if (q.lim == "off") { p.lim.on = false; p.lim.preset = "" } else p.lim.apply(q.lim)
        if (q.bass.isEmpty()) p.bass.on = false else BassPresets.apply(p.bass, q.bass)
        p.smartLoud = true; p.ldEng = true; p.smartLoudAmt = q.loud.first; p.ldBase = q.loud.second
        if (q.bb == null) p.bbOn = false else { p.bbOn = true; p.bbHz = q.bb.first; p.bbDb = q.bb.second; p.bbW = 1; p.bbSmart = false }
        p.vBass = q.vb; p.dynHead = if (q.open) q.head else q.head * 0.5; p.masterP = q.id; p.headKeep = q.open; p.headMan = false
        p.lim.bassFirst = !q.open; p.lim.bassPri = false; p.bass.limReset(); p.bass.limOn = q.lim == "safe" || q.lim == "solid"
        if (q.id in BASS_PRI) bassPriority(p)
        budget(p, q.open); p.bassStack(); engineFit(p) }
    /** Басовые пресеты: бас главный. Раньше на громких записях пики баса гасил лимитер низа — убавлял ТОЛЬКО бас, и глубже, чем
     *  в самой записи (на 3–5 дБ ниже оригинала), а середина и верх оставались громкими (бас уступал верху — логика наоборот);
     *  компрессор «Баса» сжимал весь бас с компенсацией — бас выходил ровным и плоским. Теперь: лимитер низа не опускает бас ниже
     *  записи +3 дБ (остаток пика берёт общий лимитер — весь звук на миг уступает басу), «Не упираться в потолок» учитывает работу
     *  лимитера низа наполовину (места басу больше, остальное чуть тише); компрессор «Баса» ловит только пики (порог +8 дБ,
     *  отпускание быстрее — между ударами бас полный), страхует лимитер баса. Замер на громкой записи (−9 LUFS): бас не ниже
     *  оригинала, громкость −1…−2 LU (раньше бас −1…−3 дБ и громкость до −4,5 LU). */
    val BASS_PRI = setOf("rap", "heavyrap", "trap", "phonk", "oldschool", "bass", "edm", "house", "dnb", "dubstep", "spl", "ai_maxsoft", "ai_maxsub", "ai_max808", "ai_maxdoors", "ai_maxrock")
    // в наушниках «бас главный» не включается: бас там и так +5…+13 дБ к середине, а качание середины от баса в ушах утомляет (замер: −1 LU)
    fun bassPriority(p: Params) { p.lim.bassFirst = true; p.lim.bassPri = !p.hp()
        // от значений самого пресета «Баса» (а не от текущих) — повторный вызов (сочетания, пересборка) не сдвигает порог ещё раз
        val ref = BassPresets.byId(p.bass.preset)?.let { q -> BassFx().also { q.f(it) } }
        if (p.bass.on && p.bass.cOn && ref != null && kotlin.math.abs(p.bass.thr - ref.thr) < 0.01) {
            // компенсация — прежняя (как у пресета «Баса»): тихий и средний бас поднимается так же, сжимаются только пики. С авто-компенсацией
            // она считалась от нового порога и падала на 4–5 дБ — бас на средних и тихих записях становился ТИШЕ (замер: «Рэп» +6,3 → +1,4 дБ к середине)
            val mk = ref.makeup(); p.bass.thr = (ref.thr + 8.0).coerceAtMost(-2.0); p.bass.rel = (ref.rel * 0.6).coerceAtLeast(60.0); p.bass.auto = false; p.bass.post = mk }
        if (p.bass.on) p.bass.limOn = true
        // общий компрессор 3 полос («Электро», «Рэп») у басовых: вдвое мягче (3:1 → 2:1) и с половиной компенсации. Он поднимал середину
        // и верх компенсацией на 5–7 дБ, а отделённый бас («Бас» со своим компрессором) — нет: задуманного удара 60–100 Гц доходило на
        // 5–13 дБ меньше, на громком рэпе бас «Фонка» был как в оригинале, «Тяжёлого рэпа» — слабее. Замер (сборка 182, Marlboro / КиШ /
        // Domsgard, 30 из 40): удар +2…+5 дБ, просадка середины на ударе меньше, хрип и качание середины басом на тонах — не хуже.
        // Пробовали поднимать басу ту же компенсацию — удар тот же, громкость та же, но на тонах 0 дБ бас качал середину (IMD −16 → −3 дБ)
        // и хрип +4…+11 дБ: лимитеру доставалось на 5 дБ больше баса. Только степень пресета (своя — не трогается), повторно не делится
        if (p.comp.on && p.comp.mb) { val m = CompPresets.music.firstOrNull { it.id == p.comp.style }; val w = CompPresets.places.firstOrNull { it.id == p.comp.place }
            if (m != null && w != null) { val r0 = (1 + (m.ratio - 1) * w.ratio).coerceIn(1.0, 10.0)
                if (kotlin.math.abs(p.comp.ratio - r0) < 0.01) { p.comp.ratio = 1 + (r0 - 1) * 0.5; val mk = p.comp.makeup(); p.comp.auto = false; p.comp.post = Math.round(mk * 5) / 10.0
                    // громкость, которую давала компенсация, — частично усилением на входе лимитера «Запас под бас» (у него своего нет):
                    // +1,5 дБ (вместе не больше 2 — budget). У «Тяжёлого рэпа», «Трэпа», «Драм-н-бейса» без него −1,5 LU; хрип и качание
                    // на тонах — те же. Только у него: «Прозрачный» («Олдскул», наборы со «Стоянкой») — без сжатия по замыслу
                    if (p.lim.on && p.lim.preset == "solid") p.lim.drive += 1.5 } } } }
    /** Бюджет низа: тембр, «Бас», бас-буст и Loudness складываются — без бюджета подъём доходил до +20…30 дБ, и лимитеры съедали
     *  больше баса, чем пресет добавлял («в пресете Бас баса меньше»). Теперь: «Бас» включён — бас-буст и низ тембра скромнее,
     *  постоянный Loudness ≤ 2 дБ, лимитер «громче» без лишнего усиления на входе, запас под подъём считается сам (кроме «без сжатия»). */
    fun budget(p: Params, open: Boolean) {
        // «Режим мягкого звука»: пресеты как в 1.0.39 — без бюджета, тембр складывается. Но запас под подъём низа — обязательно:
        // без него лимитер низа на громких записях съедал весь подъём и ещё до −12 дБ сверху («в пресете Бас баса меньше, чем без него»)
        if (p.softCeil() && !p.hp()) { if (!open) p.dynAuto = true; if (p.lim.on) p.lim.drive = minOf(p.lim.drive, 4.0); return }
        if (p.bass.on) { if (p.bbOn) p.bbDb = minOf(p.bbDb, 3.0); if (p.toneOn) p.tone[0] = minOf(p.tone[0], 3.0) }
        // бюджет верха: «голос» (2–5 кГц) и «верх» (от 8 кГц) — там шипящие и тарелки; в наушниках по Bluetooth лишний подъём
        // верха кодек превращает в «шуршание», поэтому там скромнее и включается антишипение
        if (p.toneOn) { p.tone[3] = minOf(p.tone[3], if (p.hp()) 2.5 else 4.5); p.tone[2] = minOf(p.tone[2], if (p.hp()) 2.0 else 3.5) }
        if (p.hp()) { if (p.deEss < 0.4) p.deEss = 0.5; if (p.comp.on && p.comp.place != "night" && p.comp.place != "quiet") p.comp.preset(p.comp.style, "hp") }
        p.ldBase = minOf(p.ldBase, 2.0)
        if (p.lim.on) p.lim.drive = minOf(p.lim.drive, 2.0)
        if (!open) p.dynAuto = true
        headroom(p) }
    /** Запас до потолка для пресетов (режим потолка «Обычный»): пики не выше −4 дБ — сигнал в магнитолу не у самого 0 дБ,
     *  и её усилитель на большой громкости не хрипит рано. Усиление на входе лимитера убавляется на тот же сдвиг — звук
     *  не сжимается сильнее, он просто на 3,5 дБ тише (громкость — ручкой магнитолы). Режим «Мягкий (как раньше)» и наушники —
     *  без этого: там пресет идёт до самого потолка, как было. Вручную потолок можно поднять в «Лимитере» — это не мешает. */
    /** Режим потолка сменили: стоящий набор пресетов (если его не правили руками) пересобрать под режим, без окна. */
    fun reapply(ctx: android.content.Context, p: Params) { val sel = selected(ctx, p); if (sel.isEmpty()) return
        // меняется только лимитер (потолок и усиление на входе) — всё остальное, в том числе правки руками, остаётся
        val q = Params(); runCatching { q.fromJson(org.json.JSONObject(undoBase(pr(ctx), p))) }
        if (q.listen != p.listen) q.setListen(p.listen); finish(ctx, q, sel)
        // выбор не правили руками (иначе selected() пуст) — набор пересобирается целиком под режим
        val lis = p.listen; runCatching { p.fromJson(q.toJson()) }; if (p.listen != lis) p.setListen(lis); p.masterP = sel.joinToString("+")
        saveAfter(pr(ctx), p, p.masterP) }
    const val HEADROOM_CEIL = -4.0
    /** Раньше пресеты ставили потолок −4 дБ всегда — и на тихой громкости звук был на 3,5 дБ тише других пресетов (смена пресета = «глохнет»).
     *  Теперь запас под усилитель магнитолы делает сам лимитер — только когда громкость магнитолы у верха. */
    @Suppress("UNUSED_PARAMETER") fun headroom(p: Params) { }
    private fun openSet(sel: List<String>) = sel.isNotEmpty() && sel.all { id -> list.firstOrNull { it.id == id }?.open == true }   // мягкость тембра пресеты не трогают — она включается только кнопкой   // запас вдвое меньше: пики от баса теперь берёт лимитер низа
    /** Какой пресет сейчас стоит (пусто — настройки менялись руками). */
    fun match(p: Params): String { val q = list.firstOrNull { it.id == p.masterP } ?: return ""
        val r = Params(); if (r.listen != p.listen) r.setListen(p.listen); apply(r, q.id)    // то же, что ставит пресет (с бюджетом низа)
        val tOk = if (!r.toneOn) !p.toneOn else p.toneOn && (0..3).all { kotlin.math.abs(p.tone[it] - r.tone[it]) < 0.01 }
        val cOk = if (!r.comp.on) !p.comp.on else p.comp.on && p.comp.style == r.comp.style && p.comp.place == r.comp.place
        val bOk = if (!r.bass.on) !p.bass.on else p.bass.on && p.bass.preset == r.bass.preset
        val bbOk = if (!r.bbOn) !p.bbOn else p.bbOn && kotlin.math.abs(p.bbHz - r.bbHz) < 0.5 && kotlin.math.abs(p.bbDb - r.bbDb) < 0.05
        return if (tOk && cOk && bOk && bbOk && (if (!r.lim.on) !p.lim.on else p.lim.on && p.lim.preset == r.lim.preset)) q.id else "" }
    /** Наложить пресет поверх уже стоящего (сочетание, напр. «Объёмно» + «Рок»): тембр складывается, подъёмы берутся большие,
     *  компрессор/лимитер/«Бас» — от последнего (если он их задаёт). */
    fun add(p: Params, id: String) { val q = list.firstOrNull { it.id == id } ?: return
        q.tone?.let { t -> if (!p.toneOn) { p.toneOn = true; for (i in 0..3) p.tone[i] = t[i] } else for (i in 0..3) p.tone[i] = (p.tone[i] + t[i]).coerceIn(-9.0, 9.0) }
        q.comp?.let { p.comp.preset(it.first, it.second) }
        if (q.lim != "off" && (q.lim != "clean" || !p.lim.on)) p.lim.apply(q.lim)   // «совсем без сжатия» в сочетании лимитер другого пресета не выключает
        if (q.bass.isNotEmpty()) BassPresets.apply(p.bass, q.bass)
        p.smartLoud = true; p.ldEng = true; p.smartLoudAmt = kotlin.math.max(p.smartLoudAmt, q.loud.first); p.ldBase = kotlin.math.max(p.ldBase, q.loud.second)
        q.bb?.let { if (!p.bbOn) { p.bbOn = true; p.bbHz = it.first; p.bbDb = it.second; p.bbW = 1; p.bbSmart = false } else p.bbDb = kotlin.math.max(p.bbDb, it.second) }
        p.vBass = kotlin.math.max(p.vBass, q.vb); p.dynHead = kotlin.math.max(p.dynHead, if (q.open) q.head else q.head * 0.5)
        if (q.open) p.lim.bassFirst = false else p.headKeep = false
        deep(p, q); p.bassStack(); engineFit(p) }
    /** Сочетание нескольких пресетов — не сумма, а лучшее от каждого:
     *  • тембр — среднее, подтянутое наполовину к самому выраженному значению (характер каждого слышен, но подъёмы не складываются
     *    в +10…+12 дБ — отсюда раньше выпирали шипящие и тарелки);
     *  • Loudness, бас-буст, бас без саба — так же; частота бас-буста — средняя;
     *  • компрессор: характер — от первого жанрового пресета, место — самое «бережное» из выбранных (ночь/трасса/стоянка важнее города);
     *  • лимитер — самый бережный из выбранных; «Бас» — от последнего, кто его задаёт; запас — наибольший. */
    private val PLACE_RANK = listOf("night", "road", "quiet", "hp", "city")
    private val COMP_RANK = listOf("rap", "edm", "rock", "pop", "uni", "talk", "jazz")
    private val LIM_RANK = listOf("night", "safe", "solid", "warm", "hp", "clean", "road", "loud", "max")
    /** Смешать кривые (EQ или тембр) так, чтобы от каждой осталось её отличительное: в каждой полосе вес пресета — насколько
     *  эта полоса для него выразительна (|подъём| к его же самому большому), в квадрате. Сильная черта одного не размывается
     *  ровными местами других (раньше «среднее, подтянутое к крайнему» срезало чужой подъём/вырез на четверть и больше, а вырез
     *  гула одного тонул в подъёме другого); где черты спорят — честный компромисс. Значение никогда не выходит за самое крайнее
     *  из выбранных — подъёмы не складываются. */
    fun blendCurves(cs: List<DoubleArray>, n: Int): DoubleArray {
        val pk = cs.map { c -> (0 until n).maxOfOrNull { kotlin.math.abs(c.getOrElse(it) { 0.0 }) } ?: 0.0 }
        return DoubleArray(n) { i -> var sw = 0.0; var sv = 0.0
            cs.forEachIndexed { k, c -> val v = c.getOrElse(i) { 0.0 }; val s = if (pk[k] < 0.05) 0.0 else kotlin.math.abs(v) / pk[k]; val w = s * s + 0.02; sw += w; sv += w * v }
            Math.round(sv / sw * 10) / 10.0 } }
    /** Подъём низа всеми средствами (тембр, «Бас», EQ, постоянный Loudness, бас-буст), дБ. */
    fun lowLift(q: Params) = q.staticLiftDb() + (if (q.smartLoud) q.ldBase.coerceIn(0.0, 8.0) else 0.0) + q.bbNowDb(-12.0)
    /** Бюджет низа сочетания: черты пресетов берутся разными средствами (тембр — от одного, бас-буст — от другого, кривая EQ —
     *  от третьего), и в сумме низ поднимался больше, чем у любого из них (замер: +12…+14 дБ против +10 у самого басового) —
     *  на громких записях лимитеры из-за этого убавляли всё остальное на 5–9 дБ. Теперь низ сочетания не выше, чем у самого
     *  басового из выбранных (+1 дБ): все подъёмы низа ужимаются в одной пропорции, характер каждого остаётся. */
    fun lowBudget(p: Params, parts: List<Params>) { if (parts.size < 2) return
        val target = parts.maxOf { lowLift(it) } + 1.0
        repeat(3) { val now = lowLift(p); if (now <= target + 0.05 || now <= 0.1) return
            val f = (target / now).coerceIn(0.3, 1.0)
            if (p.toneOn && p.tone[0] > 0) p.tone[0] = Math.round(p.tone[0] * f * 10) / 10.0
            if (p.bbOn) p.bbDb = Math.round(p.bbDb * f * 10) / 10.0
            if (p.smartLoud) p.ldBase = Math.round(p.ldBase * f * 10) / 10.0
            if (p.bass.on) { p.bass.boost *= f; p.bass.sub *= f }
            val fq = p.fN(); for (i in p.userN.indices) if (i < fq.size && fq[i] <= 200.0 && p.userN[i] > 0) p.userN[i] = Math.round(p.userN[i] * f * 10) / 10.0 } }
    /** Подъём низа всеми средствами по частотам (31 полоса ISO): тембр, «Бас», эквалайзер, бас-буст, постоянный Loudness, дБ. */
    fun lowResp(q: Params): DoubleArray { val fs = 48000.0
        val tb = if (q.toneOn && kotlin.math.abs(q.tone[0]) > 0.01) Biquad().apply { lowShelf(fs, Tone4.FREQ[0], q.tone[0].coerceIn(-12.0, 12.0)) } else null
        val bg = if (q.bbOn) q.bbDb.coerceIn(0.0, 12.0) else 0.0; val bb = if (bg > 0.05) Biquad().apply { peaking(fs, q.bbHz.coerceIn(30.0, 160.0), q.bbQ(), bg) } else null
        val ld = if (q.smartLoud) q.ldBase.coerceIn(0.0, 8.0) else 0.0; val l1 = if (ld > 0.05) Biquad().apply { lowShelf(fs, 90.0, ld * 0.86) } else null
        return DoubleArray(31) { i -> val f = ISO31[i]; (tb?.magDb(fs, f) ?: 0.0) + (if (q.bass.on) q.bass.addAt(f) else 0.0) + q.sum(i) + (bb?.magDb(fs, f) ?: 0.0) + (l1?.magDb(fs, f) ?: 0.0) } }
    /** Сочетание — не наложение: низ (до 300 Гц) по частотам не выше, чем у самого сильного из выбранных на ЭТОЙ частоте. Саб берётся от
     *  того, у кого саб сильнее, удар 60–100 Гц — от того, у кого удар, тело 100–250 — от своего; где подъёмы разных пресетов складывались
     *  выше любого из них — эквалайзер убирает лишнее (плавно, по полосам). Характер каждого остаётся, перегруза низа нет. */
    fun envelope(p: Params, parts: List<Params>) { if (parts.size < 2) return
        val rs = parts.map { lowResp(it) }; val env = DoubleArray(31) { i -> rs.maxOf { it[i] } }
        repeat(4) { val now = lowResp(p); val fq = p.fN(); var any = false
            val ex = DoubleArray(31) { i -> if (ISO31[i] <= 320.0) kotlin.math.max(0.0, now[i] - env[i] - 0.2) else 0.0 }
            for (k in p.userN.indices) { if (k >= fq.size || fq[k] > 360.0) continue; val e = Params.interpLog(ISO31, ex, fq[k])
                if (e > 0.05) { p.userN[k] = Math.round((p.userN[k] - 0.8 * e).coerceIn(-12.0, 12.0) * 10) / 10.0; any = true } }
            if (!any) return } }
    /** Голос в сочетании: если среди выбранных есть пресет, где голос впереди (подъём 1,5–4 кГц или «голос по центру»), — после сложения
     *  баса голос не тонет: разница «голос − бас» не меньше, чем в нём самом (подъём 1,5–4 кГц, не больше +3 дБ). */
    fun voiceGuard(p: Params, parts: List<Params>) { if (parts.size < 2) return
        fun avg(c: DoubleArray, lo: Double, hi: Double): Double { val ix = (0 until 31).filter { ISO31[it] in lo..hi }; return ix.sumOf { c[it] } / ix.size }
        fun pres(q: Params): Double { val c = DoubleArray(31) { q.sum(it) }; return avg(c, 1500.0, 4000.0) + (if (q.toneOn) 0.5 * q.tone[2] else 0.0) + (if (q.vcOn) 0.5 * q.midDb.coerceIn(0.0, 6.0) else 0.0) }
        fun bass(q: Params) = avg(lowResp(q), 50.0, 120.0)
        val voice = parts.filter { pres(it) >= 1.5 }; if (voice.isEmpty()) return
        val want = voice.maxOf { pres(it) - bass(it) }; val have = pres(p) - bass(p); if (have >= want - 0.5) return
        val add = ((want - have) * 0.6).coerceIn(0.0, 3.0); if (add < 0.2) return
        val fs = 48000.0; val bell = Biquad().apply { peaking(fs, 2500.0, 1.1, add) }; val fq = p.fN()
        for (k in p.userN.indices) if (k < fq.size && fq[k] in 700.0..8000.0) p.userN[k] = Math.round((p.userN[k] + bell.magDb(fs, fq[k])).coerceIn(-12.0, 12.0) * 10) / 10.0 }
    fun isAi(id: String) = AiPresets.byId(id) != null
    fun known(id: String) = list.any { it.id == id } || isAi(id)
    fun aboutAny(id: String, hp: Boolean) = if (list.any { it.id == id }) about(id, hp) else AiPresets.about(id, hp)
    /** Сочетание, где есть пресеты от ИИ: каждый собирается целиком от одного и того же «как было», потом от каждого берётся его
     *  отличительное — кривая EQ и тембр (среднее, подтянутое к самому выраженному), компрессор — от первого, кто его задаёт,
     *  лимитер — самый бережный, «Бас» — от самого басового, динамический EQ — меньше всех убирающий бас, пространство — от последнего, Loudness и бас-буст — смешанные,
     *  бас без саба, антишипение, верха, ширина, голос — наибольшие, запас — наибольший. Басовый в наборе — бас главный. */
    private fun mixAny(p: Params, sel: List<String>, sys: SystemFit.Sys?) {
        val lis = p.listen; val baseJ = p.toJson(); val one = sel.size == 1
        // один пресет от ИИ — ровно как в режиме «Один пресет» (с подгонкой под систему внутри); в сочетании — подгонка один раз, в конце
        val built = sel.map { id -> if (list.any { it.id == id }) Params().also { q -> runCatching { q.fromJson(baseJ) }; if (q.listen != lis) q.setListen(lis); apply(q, id) }
            else runCatching { val b = Params(); b.fromJson(baseJ); if (b.listen != lis) b.setListen(lis); AiPresets.build(b, id, if (one) sys else null, one) }.getOrNull() }
        // пресет не собрался — выпадает, но номера у остальных свои (раньше сдвигались: «Громкие треки» и выбор кривой брали чужую часть)
        val parts = built.filterNotNull(); val pid = sel.filterIndexed { i, _ -> built[i] != null }
        if (parts.isEmpty()) return
        // основа — от первой по каталогу части (не от последней нажатой): иначе всё, что дальше не пересчитывается, зависело от порядка
        runCatching { p.fromJson((if (parts.size == 1) parts[0] else parts.minByOrNull { catIdx(it.masterP) }!!).toJson()) }; if (p.listen != lis) p.setListen(lis); p.masterP = sel.joinToString("+")
        if (parts.size == 1) return
        fun blend(v: List<Double>): Double { val m = v.average(); val ex = v.maxByOrNull { kotlin.math.abs(it) } ?: 0.0; return Math.round((m + 0.5 * (ex - m)) * 10) / 10.0 }
        // кривая EQ — отличительное пресетов от ИИ (полные пресеты мастера EQ не задают): только из них
        val ai = pid.indices.filter { isAi(pid[it]) }.map { parts[it] }.ifEmpty { parts }
        blendCurves(ai.map { it.userN }, p.userN.size).copyInto(p.userN)
        val tp = parts.filter { it.toneOn }; p.toneOn = tp.isNotEmpty(); if (tp.isNotEmpty()) blendCurves(tp.map { it.tone }, 4).copyInto(p.tone)
        // компрессор и лимитер — не по порядку нажатия (раньше — от первого: «Кач для рока» + «Рэп» и наоборот отличались на 3 дБ баса).
        // Компрессор — от пресета от ИИ (у них он подобран: параллельный, детектор не слышит бас), иначе по старшинству стиля, поровну — по каталогу
        val cp = parts.filter { it.comp.on }; if (cp.isEmpty() || cp.size * 2 < parts.size) p.comp.on = false
            else cp.minWithOrNull(compareBy<Params>({ if (isAi(it.masterP)) 0 else 1 }, { COMP_RANK.indexOf(it.comp.style).let { i -> if (i < 0) 99 else i } }, { catIdx(it.masterP) }))!!.comp.copyTo(p.comp)
        val lp = parts.filter { it.lim.on }; if (lp.isEmpty()) p.lim.on = false else lp.minWithOrNull(compareBy<Params>({ it.lim.ceil }, { catIdx(it.masterP) }))!!.lim.copyTo(p.lim)
        // «Бас» целиком (подъём, компрессор и лимитер баса, мягкость) — от самого басового в наборе (больше объём + глубина), а не от
        // последнего нажатого: раньше «Кач для рока» + «Басовые партии» и те же два в другом порядке звучали по-разному (замер: бас
        // 10/6 против 5/4 дБ — у второго бас был от рокового). Поровну — по каталогу (сборка 182: не по порядку нажатия)
        bassOwner(parts)?.let { p.bass.fromJson(it.bass.toJson()) } ?: run { p.bass.on = false }
        p.smartLoud = parts.any { it.smartLoud }; if (parts.any { it.smartLoud && it.ldEng }) p.ldEng = true; p.smartLoudAmt = blend(parts.map { it.smartLoudAmt }); p.ldBase = blend(parts.map { it.ldBase })
        val bp = parts.filter { it.bbOn }; p.bbOn = bp.isNotEmpty(); if (bp.isNotEmpty()) { p.bbHz = Math.round(bp.map { it.bbHz }.average()).toDouble(); p.bbDb = blend(parts.map { if (it.bbOn) it.bbDb else 0.0 }); p.bbW = 1; p.bbSmart = false }
        p.vBass = parts.maxOf { it.vBass }; p.deEss = parts.maxOf { it.deEss }
        p.hfrOn = parts.any { it.hfrOn }; p.hfr = parts.filter { it.hfrOn }.maxOfOrNull { it.hfr } ?: p.hfr
        val vp = parts.filter { it.vcOn }; p.vcOn = vp.isNotEmpty(); if (vp.isNotEmpty()) { p.width = vp.maxByOrNull { kotlin.math.abs(it.width - 1.0) }!!.width; p.midDb = vp.maxOf { it.midDb } }
        val wp = parts.filter { it.widthOn }; p.widthOn = wp.isNotEmpty(); if (wp.isNotEmpty()) { p.monoHz = wp.maxOf { it.monoHz }; p.sideHi = blend(wp.map { it.sideHi }) }
        parts.filter { it.space.revOn }.minByOrNull { catIdx(it.masterP) }?.let { it.space.copyTo(p.space) }
        // динамический EQ — тот, что меньше всех убирает бас (басом набора заведует «Бас»): «Рэп: бас и голос» убавляет 60 Гц на каждом
        // громком ударе и в паре с роковым съедал 1,5–3 дБ баса (замер на Marlboro / КиШ / Domsgard). Поровну — по каталогу (сборка 182)
        dynEqPick(parts)?.let { p.eqDyn = true; p.dynEqP = it.dynEqP; p.dynEqAmt = it.dynEqAmt; p.dynEqOver = it.dynEqOver }
        p.dynHead = parts.maxOf { it.dynHead }; p.headKeep = parts.all { it.headKeep }; p.dynAuto = parts.any { it.dynAuto }; p.autoGain = parts.all { it.autoGain }
        // лимитер низа выключен только у чисто «без сжатия» набора: в смеси с пресетами со сжатием «без сжатия» уже нет, а без
        // лимитера низа пики баса гасил общий лимитер и «Не упираться в потолок» — середина на громких записях проседала на 7–10 дБ
        p.lim.bassFirst = !p.headKeep || parts.all { it.lim.bassFirst }; p.lim.bassPri = parts.any { it.lim.bassPri }; p.headMan = false
        if (pid.any { it in BASS_PRI }) bassPriority(p)
        // одинаковая громкость треков: включена хоть у одного — у набора тоже; цель — самая тихая из них, «только громкие» — если у всех так
        val np = parts.filter { it.normOn }; p.normOn = np.isNotEmpty(); if (np.isNotEmpty()) { p.normTarget = np.minOf { it.normTarget }; p.normDown = np.all { it.normDown } }
        hotLink(p, pid, parts)
        lowBudget(p, parts); envelope(p, parts); voiceGuard(p, parts); budget(p, p.headKeep); sys?.let { SystemFit.fit(p, it, true) }
        // кривая набора — из кривых пресетов, рассчитанных под «Бас» «вместо EQ»: подрезать её под итоговый «Бас» один раз и сложить с ним
        p.bass.eqMode = "max"; p.bassStack(true)
        if (pid.all { AiPresets.byId(it)?.free == true }) AiPresets.freeHead(p)   // все «⚡» — запас ровно под итоговый подъём
        engineFit(p) }
    /** Самый басовый пресет набора (объём + глубина «Баса»; поровну — по каталогу, не по порядку нажатия). */
    fun bassOwner(parts: List<Params>): Params? { val b = parts.filter { it.bass.on }; if (b.isEmpty()) return null
        val mx = b.maxOf { it.bass.boost + it.bass.sub }; return b.filter { it.bass.boost + it.bass.sub >= mx - 0.01 }.minByOrNull { catIdx(it.masterP) } }
    /** Сколько динамический EQ может убрать низа (полосы ниже 150 Гц), дБ: убавляющие сами себя — целиком, уступающие голосу — вполовину. */
    fun dqBassCut(id: String): Double = id.split("+").sumOf { one -> DynEqPresets.byId(one)?.bands?.filter { it.f < 150.0 && it.range < 0 }?.sumOf { -it.range * (if (it.detF > 0.0) 0.5 else 1.0) } ?: 0.0 }
    /** Динамический EQ набора: меньше всех убирающий бас (поровну — последний). */
    fun dynEqPick(parts: List<Params>): Params? { val d = parts.filter { it.eqDyn }; if (d.isEmpty()) return null
        // поровну — по каталогу (не по порядку нажатия): A+B и B+A звучат одинаково
        val mn = d.minOf { dqBassCut(it.dynEqP) }; return d.filter { dqBassCut(it.dynEqP) <= mn + 0.01 }.minByOrNull { catIdx(it.masterP) } }
    /** Место пресета в каталоге: сначала от ИИ, потом обычные; неизвестный — в конце. */
    fun catIdx(id: String): Int { val a = AiPresets.list.indexOfFirst { it.id == id }; if (a >= 0) return a
        val m = list.indexOfFirst { it.id == id }; return if (m >= 0) 1000 + m else 9999 }
    /** «Громкие треки с басом» в наборе — не ещё один подъём, а основа под остальные: его запас (громкие треки — тише), лимитер
     *  без усиления на входе и обработка баса (сжатие, лимитер низа, срез инфранизких, моно) остаются за ним — чужой лимитер «Громче»
     *  съел бы запас и бас снова упёрся бы в потолок; сила «Баса» — самая большая из выбранных (не сумма), Loudness — общий, кривая — общим конвертом
     *  (по частотным группам не выше самого сильного пресета), голос подстраивается под бас (voiceGuard). */
    private fun hotLink(p: Params, sel: List<String>, parts: List<Params>) {
        val k = sel.indexOf("ai_hotbass"); val h = parts.getOrNull(k) ?: return
        h.lim.copyTo(p.lim); p.normOn = true; p.normDown = h.normDown; p.normTarget = h.normTarget; p.dynHead = maxOf(p.dynHead, h.dynHead)
        val bp = parts.filter { it.bass.on }; val boost = bp.maxOfOrNull { it.bass.boost } ?: h.bass.boost; val sub = bp.maxOfOrNull { it.bass.sub } ?: h.bass.sub
        // сила «Баса» — самая большая из выбранных (не сумма), Loudness — общий: громкие треки и так убавлены нормализацией, запас под
        // бас есть (раньше сила и Loudness урезались до его — на тихой бас беднел, звук становился «плоским»)
        p.bass.fromJson(h.bass.toJson()); p.bass.boost = boost; p.bass.sub = sub
        p.lim.bassFirst = true; p.lim.bassPri = true }
    /** sys — подгонка под систему для наборов с пресетами от ИИ (делается внутри, один раз). */
    fun mix(p: Params, sel: List<String>, sys: SystemFit.Sys? = null) { if (sel.any { isAi(it) }) { mixAny(p, sel, sys); return }
        val qs = sel.mapNotNull { id -> list.firstOrNull { it.id == id } }; if (qs.isEmpty()) return
        // «Мягкий (как раньше)»: сочетание как в 1.0.39 — тембр складывается, подъёмы берутся большие, остальное от последнего
        if (p.softCeil() && !p.hp()) { qs.forEachIndexed { i, q -> if (i == 0) apply(p, q.id) else add(p, q.id) }
            if (qs.any { it.id in BASS_PRI }) bassPriority(p); p.masterP = sel.joinToString("+"); return }
        // основа набора — от первого по каталогу, а не от последнего нажатого: хвост apply (бюджет, «Бас» поверх EQ) оставлял следы,
        // и «Бас + Голос» / «Голос + Бас» расходились на 1,3 дБ баса (сборка 183)
        val base0 = p.toJson(); apply(p, (if (qs.size == 1) qs[0] else qs.minByOrNull { list.indexOf(it) }!!).id); if (qs.size == 1) return
        fun blend(v: List<Double>): Double { val m = v.average(); val ex = v.maxByOrNull { kotlin.math.abs(it) } ?: 0.0; return Math.round((m + 0.5 * (ex - m)) * 10) / 10.0 }
        if (qs.all { it.tone == null }) p.toneOn = false else { p.toneOn = true; blendCurves(qs.mapNotNull { it.tone }, 4).copyInto(p.tone) }
        val cs = qs.mapNotNull { it.comp }
        if (cs.isEmpty() || cs.size * 2 < qs.size) { p.comp.on = false; p.comp.style = ""; p.comp.place = "" }
        // стиль компрессора — по старшинству (раньше — от первого нажатого: «Бас + Голос» и «Голос + Бас» звучали по-разному, до 4–5 дБ баса).
        // 3 полосы (рэп, электро) старше — у них бас сжимается отдельно и не «качает» голос
        else p.comp.preset(COMP_RANK.firstOrNull { st -> cs.any { it.first == st } } ?: cs.first().first, PLACE_RANK.firstOrNull { pl -> cs.any { it.second == pl } } ?: cs.first().second)
        val ls = qs.map { it.lim }.filter { it != "off" }
        if (ls.isEmpty()) { p.lim.on = false; p.lim.preset = "" } else p.lim.apply(LIM_RANK.firstOrNull { it in ls } ?: ls.first())
        p.bass.limOn = "safe" in ls || "solid" in ls
        // «Бас» — от самого басового пресета набора (объём + глубина), поровну — по каталогу; раньше — от последнего нажатого (как у наборов с ИИ)
        val bq = qs.filter { it.bass.isNotEmpty() }.maxWithOrNull(compareBy<P> { q -> BassPresets.byId(q.bass)?.let { b -> BassFx().also { b.f(it) } }?.let { it.boost + it.sub } ?: 0.0 }
            .thenByDescending { q -> list.indexOf(q) }); if (bq == null) p.bass.on = false else BassPresets.apply(p.bass, bq.bass)
        p.smartLoud = true; p.ldEng = true; p.smartLoudAmt = blend(qs.map { it.loud.first }); p.ldBase = blend(qs.map { it.loud.second })
        val bbs = qs.mapNotNull { it.bb }
        if (bbs.isEmpty()) p.bbOn = false else { p.bbOn = true; p.bbHz = Math.round(bbs.map { it.first }.average()).toDouble(); p.bbDb = blend(qs.map { it.bb?.second ?: 0.0 }); p.bbW = 1; p.bbSmart = false }
        p.vBass = blend(qs.map { it.vb }); p.dynHead = qs.maxOf { if (it.open) it.head else it.head * 0.5 }
        p.lim.bassFirst = !qs.all { it.open }; p.lim.bassPri = false; p.headKeep = qs.all { it.open }; p.headMan = false; p.masterP = sel.joinToString("+")
        if (qs.any { it.id in BASS_PRI }) bassPriority(p)   // в наборе есть басовый — бас главный (его отличительная черта)
        for (q in qs) deep(p, q)   // глубокие настройки каждого: больше из них
        // динамический EQ набора — меньше всех убирающий бас (как у наборов с ИИ): «Громко и чисто» от «Трассы» / «Города» в паре с басовым
        // убавлял 40 и 120 Гц на каждом ударе. Поровну — по каталогу (сборка 182)
        qs.sortedBy { list.indexOf(it) }.mapNotNull { DQ[it.id] }.takeIf { it.size > 1 }?.let { l -> val mn = l.minOf { dqBassCut(it) }; p.dynEqP = l.first { dqBassCut(it) <= mn + 0.01 }; p.hpDq() }
        val partsQ = qs.map { q -> Params().also { r -> runCatching { r.fromJson(base0) }; if (r.listen != p.listen) r.setListen(p.listen); apply(r, q.id) } }
        lowBudget(p, partsQ); envelope(p, partsQ); voiceGuard(p, partsQ)
        budget(p, qs.all { it.open }); p.bassStack(); engineFit(p) }
    /** Ключи, которые меняются сами (замеры петли и громкости, признаки исправности, профиль громкости — Remote.LOCAL_KEYS) и пресеты
     *  не трогают. Раньше набор считался стоящим, только если ВСЕ настройки совпадали со снимком «после» — любой такой сдвиг снимал выбор:
     *  подсветка пресетов гасла при переходе по вкладкам, а следующий пресет брал за «как было» уже подкрученное — бас складывался. */
    private val VOL = Remote.LOCAL_KEYS + "mP"
    // через текст — числа в том же виде, что и в сохранённом снимке (3.0 и 3 — одно и то же)
    private fun js(p: Params) = org.json.JSONObject(p.toJson().apply { for (k in VOL) remove(k) }.toString())
    private fun key(p: Params) = js(p).toString()
    /** Набор стоит: всё, что пресеты поменяли, — как после них (прочее — сцену, задержки, замеры — могли менять, это не мешает). */
    private fun holds(r: android.content.SharedPreferences, p: Params): Boolean {
        val a = r.getString("after", null) ?: return false
        val ks = r.getString("keys", null) ?: return a == key(p)   // снимок старого формата — как раньше
        val aj = runCatching { org.json.JSONObject(a) }.getOrNull() ?: return false; val ka = runCatching { org.json.JSONArray(ks) }.getOrNull() ?: return false
        val cur = js(p); for (i in 0 until ka.length()) { val k = ka.getString(i); if (aj.opt(k)?.toString() != cur.opt(k)?.toString()) return false }
        return true }
    /** Что пресеты поменяли относительно «как было» (ключи). */
    private fun changed(undo: String?, p: Params): String { val a = js(p); val b = runCatching { org.json.JSONObject(undo ?: "{}").apply { for (k in VOL) remove(k) } }.getOrDefault(org.json.JSONObject())
        val ks = LinkedHashSet<String>(); for (k in a.keys()) if (a.opt(k)?.toString() != b.opt(k)?.toString()) ks.add(k); for (k in b.keys()) if (!a.has(k)) ks.add(k)
        return org.json.JSONArray(ks.toList()).toString() }
    /** «Как было» для пересборки набора: то, что пресеты не трогают, — как сейчас (правки сцены, задержек после пресета не теряются). */
    private fun undoBase(r: android.content.SharedPreferences, p: Params): String { val u = runCatching { org.json.JSONObject(r.getString("undo", "{}")!!) }.getOrDefault(org.json.JSONObject())
        val ka = r.getString("keys", null)?.let { runCatching { org.json.JSONArray(it) }.getOrNull() } ?: return u.toString()
        val cur = p.toJson(); for (i in 0 until ka.length()) { val k = ka.getString(i); if (u.has(k)) cur.put(k, u.get(k)) else cur.remove(k) }
        for (k in VOL) if (u.has(k) && !cur.has(k)) cur.put(k, u.get(k))
        return cur.toString() }
    private fun saveAfter(r: android.content.SharedPreferences, p: Params, sel: String) =
        r.edit().putString("sel", sel).putString("after", key(p)).putString("keys", changed(r.getString("undo", null), p)).apply()
    /** «Как было», набор и режим сочетания — свои у машины и у наушников (между режимами — стена). «Мои» — общая библиотека. */
    private fun pr(ctx: android.content.Context) = ctx.getSharedPreferences(if (Engine.listenHp()) "master_hp" else "master", 0)
    private fun prMine(ctx: android.content.Context) = ctx.getSharedPreferences("master", 0)
    /** Выбранные пресеты (пусто — если после них настройки менялись руками). */
    fun selected(ctx: android.content.Context, p: Params): List<String> { val r = pr(ctx)
        return if (holds(r, p)) (r.getString("sel", "") ?: "").split("+").filter { it.isNotEmpty() } else emptyList() }
    /** Собрать набор от «как было»: пресеты, бюджет, подгонка под систему. Наборы с пресетами от ИИ подгоняются внутри mix
     *  (их кривая EQ — тоже под систему, ровно один раз). */
    private fun finish(ctx: android.content.Context, p: Params, sel: List<String>) { if (sel.isEmpty()) return
        val sys = SystemFit.active(ctx, p)
        if (sel.any { isAi(it) }) { mix(p, sel, sys); return }
        mix(p, sel); if (sel.size > 1) budget(p, openSet(sel)); sys?.let { SystemFit.fit(p, it, false) }
        p.bassStack() }   // «Бас» — поверх эквалайзера, предел — под итоговые подъёмы (после бюджета и подгонки под систему)
    fun combine(ctx: android.content.Context) = pr(ctx).getBoolean("combine", false)
    fun setCombine(ctx: android.content.Context, on: Boolean) = pr(ctx).edit().putBoolean("combine", on).apply()
    /** Нажатие на пресет. Обычно — только он; в режиме «Сочетать» — добавить/убрать его из набора.
     *  Всё всегда собирается заново от снимка «как было до пресетов» — ничего не копится и не портится. */
    fun tap(ctx: android.content.Context, p: Params, id: String) { val r = pr(ctx)
        if (!r.contains("undo") || !holds(r, p)) r.edit().putString("undo", p.toJson().toString()).putString("sel", "").remove("keys").commit()
        else r.edit().putString("undo", undoBase(r, p)).commit()   // набор стоит — «как было» с сегодняшними правками того, что пресеты не трогают
        val sel = (r.getString("sel", "") ?: "").split("+").filter { s -> s.isNotEmpty() && known(s) }.toMutableList()
        if (combine(ctx)) { if (!sel.remove(id)) sel.add(id) } else { if (sel == listOf(id)) sel.clear() else { sel.clear(); sel.add(id) } }
        runCatching { p.fromJson(org.json.JSONObject(r.getString("undo", "{}")!!)) }
        finish(ctx, p, sel)
        p.masterP = sel.joinToString("+")
        if (sel.isEmpty()) r.edit().remove("undo").remove("sel").remove("after").remove("keys").apply()
        else saveAfter(r, p, p.masterP) }
    /** Что получится после нажатия (без применения): настройки и набор пресетов — для окна «было → станет». */
    fun preview(ctx: android.content.Context, p: Params, id: String): Pair<Params, List<String>> { val r = pr(ctx)
        val fresh = !r.contains("undo") || !holds(r, p)
        val base = Params(); runCatching { base.fromJson(if (fresh) p.toJson() else org.json.JSONObject(undoBase(r, p))) }
        val sel = (if (fresh) "" else r.getString("sel", "") ?: "").split("+").filter { s -> s.isNotEmpty() && known(s) }.toMutableList()
        if (combine(ctx)) { if (!sel.remove(id)) sel.add(id) } else { if (sel == listOf(id)) sel.clear() else { sel.clear(); sel.add(id) } }
        finish(ctx, base, sel)
        base.masterP = sel.joinToString("+"); return base to sel }
    /** Что вернёт «↩ Как было» (без применения). */
    fun undoPreview(ctx: android.content.Context): Params? = before(ctx)
    /** Что получится после «Моего» пресета (без применения). */
    fun minePreview(ctx: android.content.Context, p: Params, i: Int): Params? { val o = mine(ctx).optJSONObject(i)?.optJSONObject("s") ?: return null
        val full = p.toJson(); for (k in MINE_KEYS) if (o.has(k)) full.put(k, o.get(k)); return Params().also { q -> runCatching { q.fromJson(full) }; q.masterP = "" } }
    /** Полный пресет (от ИИ): все звуковые настройки разом, с запоминанием «как было» для «↩». */
    fun applyFull(ctx: android.content.Context, p: Params, after: Params, id: String) { val r = pr(ctx)
        if (!r.contains("undo") || !holds(r, p)) r.edit().putString("undo", p.toJson().toString()).remove("keys").commit()
        val listen = p.listen; runCatching { p.fromJson(after.toJson()) }; if (p.listen != listen) p.setListen(listen)
        p.masterP = id; saveAfter(r, p, id) }
    fun hasUndo(ctx: android.content.Context) = pr(ctx).contains("undo")
    /** Настройки «как были до пресетов» — для предпросмотра набора. */
    fun before(ctx: android.content.Context): Params? { val s = pr(ctx).getString("undo", null) ?: return null
        return runCatching { Params().also { it.fromJson(org.json.JSONObject(s)) } }.getOrNull() }
    /** «↩ Как было»: все настройки, как были до первого пресета. */
    fun undo(ctx: android.content.Context, p: Params): Boolean { val r = pr(ctx); val s = r.getString("undo", null) ?: return false
        runCatching { p.fromJson(org.json.JSONObject(s)) }.onFailure { return false }; p.masterP = ""; r.edit().remove("undo").remove("sel").remove("after").remove("keys").apply(); return true }

    // ── «Мои»: свой пресет мастера — всё, что задают пресеты мастера, плюс ручные правки поверх ──
    /** Что хранит «Мой» пресет: тембр (и мягкость, тонкомпенсация), компрессор, лимитер, «Бас» (с компрессором и лимитером баса),
     *  Loudness, бас-буст, виртуальный бас, запас и уровень до эквалайзера. Эквалайзер (подгонка под салон) и сцена — не трогаются. */
    val MINE_KEYS = listOf("tOn", "tone", "tSoft", "tSoftOn", "tLoud", "comp", "lim", "bassFx", "sLd", "sLdA", "ldB", "bbOn", "bbHz", "bbDb", "bbW", "bbSm", "vB", "dynH", "hKeep", "hMan", "aHead", "pre",
        // всё глубже — как у пресетов на всю систему: своя правка эквалайзера, динамический EQ, антишипение, верха, голос и ширина, моно низа, пространство
        "userN", "eqDyn", "dqP", "dqA", "dqO", "dess", "hfr", "hfrOn", "rvL", "rvLOn", "rvM", "rvMOn", "vcOn", "midDb", "width", "wOn", "mono", "sHi", "space")
    fun mine(ctx: android.content.Context): org.json.JSONArray = runCatching { org.json.JSONArray(prMine(ctx).getString("mine", "[]")) }.getOrDefault(org.json.JSONArray())
    private fun putMine(ctx: android.content.Context, a: org.json.JSONArray) = prMine(ctx).edit().putString("mine", a.toString()).apply()
    private fun snap(p: Params): org.json.JSONObject { val f = p.toJson(); val o = org.json.JSONObject(); for (k in MINE_KEYS) if (f.has(k)) o.put(k, f.get(k)); return o }
    fun saveMine(ctx: android.content.Context, p: Params, name: String) { val a = mine(ctx)
        // то же имя — перезаписать (так удобно «дошлифовать» свой пресет)
        for (i in 0 until a.length()) if (a.optJSONObject(i)?.optString("name") == name) { a.put(i, org.json.JSONObject().put("name", name).put("s", snap(p))); putMine(ctx, a); return }
        a.put(org.json.JSONObject().put("name", name).put("s", snap(p))); putMine(ctx, a) }
    fun applyMine(ctx: android.content.Context, p: Params, i: Int) { val o = mine(ctx).optJSONObject(i)?.optJSONObject("s") ?: return; val r = pr(ctx)
        if (!r.contains("undo") || !holds(r, p)) r.edit().putString("undo", p.toJson().toString()).remove("keys").commit()
        val full = p.toJson(); for (k in MINE_KEYS) if (o.has(k)) full.put(k, o.get(k)); runCatching { p.fromJson(full) }
        p.masterP = ""; saveAfter(r, p, "") }
    /** Стоит ли сейчас ровно этот «Мой» пресет. */
    fun isMine(ctx: android.content.Context, p: Params, i: Int): Boolean { val o = mine(ctx).optJSONObject(i)?.optJSONObject("s") ?: return false; val n = org.json.JSONObject(snap(p).toString())   // через текст — числа в том же виде, что в сохранённом
        // сохранённые раньше «Мои» не знают новых ключей — сравниваются только те, что в них есть
        return MINE_KEYS.all { k -> !o.has(k) || o.opt(k)?.toString() == n.opt(k)?.toString() } }
    fun delMine(ctx: android.content.Context, i: Int) { val a = mine(ctx); a.remove(i); putMine(ctx, a) }
}
