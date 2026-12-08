package app.carsound

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * Эквалайзер, компрессор и лимитер работают ВСЕГДА (на сессии плееров, принудительно выбранные приложения и общий выход).
 * Режим ниже выбирает только, как работает МАТРИЦА 4 угла с задержками.
 */
enum class Mode(val title: String, val about: String) {
    HU("DSP магнитолы + Shizuku (без переходов)", "Чип магнитолы делает то, что умеет: эквалайзер, бас-буст, Loudness, задержки, фильтры и уровни каналов. Остальное — компрессор, лимитер, «Бас», тембр — свой движок через Shizuku или встроенный ADB. Петля запускается один раз при включении и дальше работает постоянно: эффекты включаются и выключаются без пауз и скачков звука. Пока права оболочки не подключены — работают эффекты Android."),
    STEREO("Без матрицы", "Другие приложения — эквалайзер, компрессор и лимитер средствами Android (где прошивка даёт). Встроенный плеер — свой движок с матрицей."),
    MATRIX("Матрица 4 угла (перехват звука)", "Как RootlessJamesDSP: звук приложений перехватывается и проходит весь движок — EQ, компрессор, лимитер и матрица с задержками. Нужно разрешение на запись экрана/звука."),
    SHIZUKU("Весь звук через Shizuku", "Как scrcpy/Castla: права оболочки без root. Весь медиа-звук телефона (и Spotify без патча) уходит в DSP вместо динамиков: EQ, компрессор, лимитер и матрица с задержками. Оригинал не играет — клона нет. Нужны права оболочки: встроенный ADB (ставить ничего не нужно) или приложение Shizuku."),
    ROOT("Весь звук через root (магнитолы)", "То же, что Shizuku, но через su — для магнитол и телефонов с root (Android 10+, Shizuku не нужен). Весь звук (и Spotify) идёт через DSP в 48 кГц, оригинал система выключает сама.")
}

/** 31 полоса ISO 1/3 октавы — как в Precise Volume и на сайте. */
val ISO31 = doubleArrayOf(20.0, 25.0, 31.5, 40.0, 50.0, 63.0, 80.0, 100.0, 125.0, 160.0, 200.0, 250.0, 315.0, 400.0, 500.0, 630.0, 800.0,
    1000.0, 1250.0, 1600.0, 2000.0, 2500.0, 3150.0, 4000.0, 5000.0, 6300.0, 8000.0, 10000.0, 12500.0, 16000.0, 20000.0)

/** Один угол сцены: задержка, уровень, фаза. */
class Corner(var ms: Double = 0.0, var db: Double = 0.0, var inv: Boolean = false) {
    /** Выбранные пресеты канала (через запятую): тип динамика + подгонки поверх — складываются. */
    var pre = ""
    var hp = 0.0; var hpSl = 12; var lp = 0.0; var lpSl = 12      // фильтры канала (0 — выкл), крутизна 12/24 дБ/окт
    val eq = DoubleArray(10)                                         // свой EQ канала, 10 полос по октавам
    var mute = false
    var bb = 0.0; var bbHz = 60.0                                    // буст баса канала: полка, дБ на частотах ниже bbHz
    var soft = 0.0                                                   // «мягкость» верха: срез полкой выше 5 кГц, дБ (0 — выкл)
    var cOn = false; var cThr = -18.0; var cRat = 2.0; var cAtt = 10.0; var cRel = 150.0   // свой компрессор канала
    var lOn = false; var lCeil = -1.0                                // свой лимитер канала (потолок, дБFS)
    var lvl = 0.0                                                    // добавка уровня от пресета канала (поверх уровня задержек)
    var cPost = 0.0; var lRel = 60.0; var dynP = ""                 // компенсация громкости компрессора канала, отпускание лимитера, выбранный пресет динамики
    fun toJson(): JSONObject = JSONObject().put("ms", ms).put("db", db).put("inv", inv).put("hp", hp).put("hpSl", hpSl).put("lp", lp).put("lpSl", lpSl).put("eq", JSONArray(eq.toList())).put("mute", mute)
        .put("bb", bb).put("bbHz", bbHz).put("soft", soft).put("cOn", cOn).put("cThr", cThr).put("cRat", cRat).put("cAtt", cAtt).put("cRel", cRel).put("lOn", lOn).put("lCeil", lCeil).put("lvl", lvl).put("cPost", cPost).put("lRel", lRel).put("dynP", dynP).put("pre", pre)
    /** Обработка канала (без задержки/уровня/фазы) — из JSON сайта или сохранения. */
    fun procFrom(c: JSONObject) {
        hp = c.optDouble("hp", 0.0); hpSl = c.optInt("hpSl", 12); lp = c.optDouble("lp", 0.0); lpSl = c.optInt("lpSl", 12)
        c.optJSONArray("eq")?.let { e -> for (k in 0 until minOf(10, e.length())) eq[k] = e.optDouble(k, 0.0) } ?: eq.fill(0.0)
        bb = c.optDouble("bb", 0.0); bbHz = c.optDouble("bbHz", 60.0); soft = c.optDouble("soft", 0.0)
        cOn = c.optBoolean("cOn", false); cThr = c.optDouble("cThr", -18.0); cRat = c.optDouble("cRat", 2.0); cAtt = c.optDouble("cAtt", 10.0); cRel = c.optDouble("cRel", 150.0)
        lOn = c.optBoolean("lOn", false); lCeil = c.optDouble("lCeil", -1.0); lvl = c.optDouble("lvl", 0.0); cPost = c.optDouble("cPost", 0.0); lRel = c.optDouble("lRel", 60.0); dynP = c.optString("dynP", ""); pre = c.optString("pre", "")
    }
    fun copyTo(c: Corner) { c.ms = ms; c.db = db; c.inv = inv; c.mute = mute; c.hp = hp; c.hpSl = hpSl; c.lp = lp; c.lpSl = lpSl; for (k in 0 until 10) c.eq[k] = eq[k]
        c.bb = bb; c.bbHz = bbHz; c.soft = soft; c.cOn = cOn; c.cThr = cThr; c.cRat = cRat; c.cAtt = cAtt; c.cRel = cRel; c.lOn = lOn; c.lCeil = lCeil; c.lvl = lvl; c.cPost = cPost; c.lRel = lRel; c.dynP = dynP; c.pre = pre }
    /** Скопировать только обработку канала (фильтры, EQ, буст, динамика, добавка уровня) — задержка, уровень сцены и фаза остаются свои. */
    fun procTo(c: Corner) { c.hp = hp; c.hpSl = hpSl; c.lp = lp; c.lpSl = lpSl; for (k in 0 until 10) c.eq[k] = eq[k]; c.bb = bb; c.bbHz = bbHz; c.soft = soft; c.cOn = cOn; c.cThr = cThr; c.cRat = cRat; c.cAtt = cAtt; c.cRel = cRel; c.lOn = lOn; c.lCeil = lCeil; c.lvl = lvl; c.cPost = cPost; c.lRel = lRel; c.dynP = dynP; c.pre = pre }
    fun procClear() { hp = 0.0; lp = 0.0; hpSl = 12; lpSl = 12; eq.fill(0.0); bb = 0.0; bbHz = 60.0; soft = 0.0; cOn = false; cThr = -18.0; cRat = 2.0; cAtt = 10.0; cRel = 150.0; lOn = false; lCeil = -1.0; lvl = 0.0; cPost = 0.0; lRel = 60.0; dynP = "" }
}
/** Car_GraphicEq_Power — кривая Precise Volume по умолчанию (как на сайте). */
val PV_DEFAULT = arrayOf(doubleArrayOf(20.0, -8.0), doubleArrayOf(25.0, -7.0), doubleArrayOf(32.0, -5.5), doubleArrayOf(40.0, -3.0), doubleArrayOf(50.0, -1.0), doubleArrayOf(63.0, 0.0), doubleArrayOf(80.0, 0.0), doubleArrayOf(100.0, -1.5), doubleArrayOf(125.0, -3.0), doubleArrayOf(160.0, -3.5), doubleArrayOf(200.0, -4.0), doubleArrayOf(250.0, -4.5), doubleArrayOf(315.0, -4.0), doubleArrayOf(400.0, -3.5), doubleArrayOf(500.0, -3.5), doubleArrayOf(630.0, -3.5), doubleArrayOf(800.0, -3.5), doubleArrayOf(1000.0, -3.5), doubleArrayOf(1250.0, -3.5), doubleArrayOf(1600.0, -3.0), doubleArrayOf(2000.0, -2.0), doubleArrayOf(2500.0, -2.0), doubleArrayOf(3150.0, -2.0), doubleArrayOf(4000.0, -2.0), doubleArrayOf(5000.0, -2.0), doubleArrayOf(6300.0, -2.5), doubleArrayOf(8000.0, -3.0), doubleArrayOf(10000.0, -2.5), doubleArrayOf(12500.0, -2.5), doubleArrayOf(16000.0, -1.5), doubleArrayOf(20000.0, 0.0))
val OCT10 = doubleArrayOf(31.5, 63.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0)

class Params {
    var mode = Mode.STEREO
    /** Звук через Shizuku: обычный режим или «DSP магнитолы + Shizuku». */
    fun shz() = mode == Mode.SHIZUKU || mode == Mode.HU
    /** Режимы с петлёй (весь звук через приложение). */
    fun loopy() = shz() || mode == Mode.ROOT
    /** «DSP магнитолы + Shizuku»: петля работает всегда, когда Shizuku доступен — не ждёт, пока понадобится. */
    fun huLoop() = mode == Mode.HU && ShizukuBridge.shellOk()
    var enabled = true
    // эквалайзер: итоговая сумма = сайт DSP + Precise Volume + своя правка
    val siteDsp = DoubleArray(31)
    val sitePv = DoubleArray(31)
    val user = DoubleArray(31)          // (старый формат правки, для переноса)
    var nBands = 31                     // сколько полос показывать и править: 10…32
    var userN = DoubleArray(31)         // правка в приложении поверх сайта, на частотах freqsN(nBands)
    var useDsp = false                  // EQ магнитолы с сайта: обычно он УЖЕ стоит в самой магнитоле — повторять его в приложении = двойной EQ («бочка»)
    var dspMig = false
    /** «Динамика от громкости» ([VolDyn]): громче порога хрипа усилителя — потолок ниже дБ-в-дБ, тише −24 дБ — плотнее. ampVol — порог, дБ громкости. */
    var volDyn = false; var ampVol = -12.0
    /** «Бас-бустер» (1.0.92): тумблер у «Предела подъёма баса» (режим «Поверх, с пределом») и сам предел — до +30 дБ. Здесь, а не в
     *  BassFx: пресеты «Баса» их не затирают. Выключен — всё бит в бит как раньше. */
    var bstOn = false; var bstCap = 24.0
    var usePv = false                   // «Буст к EQ» (кнопка на «Сцене»): подъём частот под пресет и эквалайзер — см. boostCurve()
    var pvNorm = true                   // Precise Volume «как в приложении» (кривая вокруг 0, ±) или «как в файле» (AutoEQ — только срезы, всё в минусе)
    /** Сдвиг кривой Precise Volume: файл AutoEQ записан «в минус» (макс = 0), а Precise Volume показывает и играет её вокруг 0. */
    // как это делает сама Precise Volume: середина кривой (250 Гц…8 кГц) встаёт чуть выше нуля (+0,5), края — как в файле получится
    /** Откуда кривая Precise Volume: «site» — пришла с сайта, «file» — вставлена текстом GraphicEQ, «builtin» — встроенная. */
    var pvSrc = ""; var pvName = ""
    fun pvEmpty() = sitePv.all { kotlin.math.abs(it) < 1e-6 }
    /** Встроенная кривая — та же Car_GraphicEq_Power, что на сайте по умолчанию: работает, даже если сайт ничего не прислал. */
    fun pvBuiltin() { val fx = PV_DEFAULT.map { it[0] }.toDoubleArray(); val gx = PV_DEFAULT.map { it[1] }.toDoubleArray(); for (i in 0 until 31) sitePv[i] = interpLog(fx, gx, ISO31[i]); pvSrc = "builtin"; pvName = "Car_GraphicEq_Power" }
    /** Текст из Precise Volume / AutoEQ: «GraphicEQ: 20 -8.0; 25 -7.0; …» (или просто пары «частота усиление»). */
    fun pvFromText(t: String): Int {
        val pts = Regex("(\\d+(?:\\.\\d+)?)\\s+(-?\\d+(?:\\.\\d+)?)").findAll(t.replace(Regex("(\\d),(\\d)"), "$1.$2").replace("GraphicEQ:", " ")).mapNotNull { m -> val f = m.groupValues[1].toDoubleOrNull(); val g = m.groupValues[2].toDoubleOrNull(); if (f != null && g != null && f in 10.0..24000.0 && g in -40.0..40.0) doubleArrayOf(f, g) else null }.sortedBy { it[0] }.toList()
        if (pts.size < 5) return 0
        val fx = pts.map { it[0] }.toDoubleArray(); val gx = pts.map { it[1] }.toDoubleArray(); for (i in 0 until 31) sitePv[i] = interpLog(fx, gx, ISO31[i]); pvSrc = "file"; pvName = "GraphicEQ"; return pts.size
    }
    fun pvShift(): Double { if (!pvNorm || sitePv.all { kotlin.math.abs(it) < 1e-6 }) return 0.0; val v = (11..26).map { sitePv[it] }.sorted(); return 0.5 - v[v.size / 2] }
    fun pvAt(i: Int) = sitePv[i] + pvShift()
    var preGain = 0.0
    // «Тембр»: 4 широкие полосы (бас / низ середины / верх середины / верх), мягкость (сжатие добавки на громких местах), своя тонкомпенсация
    var masterP = ""
    var toneOn = false; val tone = DoubleArray(4); var toneSoft = 0.5; /** мягкость тембра — только кнопкой (по умолчанию выкл), % — вручную */ var toneSoftOn = false; var toneLoud = 0.0
    var eqLin = false                    // EQ с линейной фазой (без фазовых сдвигов; задержка 91 мс)
    var eqDyn = false                    // динамический EQ поверх обычного (полосы меняются по ходу музыки)
    var dynEqP = "dq_loud"; var dynEqAmt = 1.0   // пресет динамического EQ и его сила (0…1,5)
    var dynEqOver = true                 // динамический EQ поверх обычной кривой (false — сам по себе: кривая не работает, пресеты сильнее)
    /** Динамический EQ сам по себе: обычная кривая (сайт, Precise Volume, правка) выключена — её подъёмы не считаются и в запасе.
     *  В «Прямом управлении DSP» — только пока движок реально играет (Shizuku): тогда ровной становится кривая в DSP магнитолы
     *  (или в эффектах Android), а звук формирует динамический EQ движка. Движка нет — остаётся обычная кривая (иначе EQ просто пропал бы). */
    fun dynSolo() = eqDyn && !dynEqOver && (!direct || ShizukuBridge.looping)
    /** Кривая, которую делает не движок (DSP магнитолы в «Прямом управлении») — её видят полосы динамического EQ «curve»
     *  («Бас без хрипа» убирает ровно её подъём). null — кривую делает сам движок (берётся engineCurve). */
    @Transient var dynCurveX: DoubleArray? = null
    var autoGain = true                  // громкость как у оригинала: обработка не делает песню тише (потерю возвращает до +6 дБ, подъёмы не убирает)
    var smartLoud = true                 // тонкомпенсация по громкости (как в Hi-Fi): тише — больше низа и верха
    var smartLoudAmt = 1.0
    /** Компрессор и лимитер — движком (выбор в карточке), а не эффектами Android: движок включится сам (нужен Shizuku). */
    var dynEng = false
    /** Движок работает и делает весь звук (обычный режим с петлёй или «Прямое» без EQ в чипе), а в карточке компрессора/лимитера выбрано
     *  «Android» (или «Android + движок»): компрессор (и лимитер) делает Android на сессиях плееров (до петли), но БЕЗ своего эквалайзера
     *  (EQ — у движка): двойного EQ и перегруза нет. Раньше в этом состоянии ряд выбора пропадал, а движок молча забирал и компрессор.
     *  По умолчанию выкл — как было: всё делает движок. */
    var dynLoopAndroid = false
    /** Движок без своего компрессора, его делает Android (withoutComp): график компрессора — по уровню, который видит движок. Не сохраняется. */
    @Transient var compByAndroid = false
    fun androidDynLoop() = dynLoopAndroid && !dynEng && (comp.on || lim.on) && ShizukuBridge.looping && !hp() && (if (direct) directSelf() else true)
    /** «Android + движок» (частично): компрессор делает Android (основное — порог, степень, атака, восстановление, колено), а лимитер
     *  целиком — движок поверх (Shizuku): мягкость, просмотр вперёд, True Peak, лимитер низа, «не упираться в потолок» — то, чего у Android нет. */
    var dynPart = false
    /** «Прямое управление DSP» + Shizuku: тембр и «Бас» — движком целиком, а не переносом их подъёма в кривую чипа/Android.
     *  Тембр тогда с мягкостью и своей тонкомпенсацией, подъём «Баса» идёт ДО его компрессора и защиты динамиков. По умолчанию — как раньше (в кривую). */
    var toneEng = false; var bassEng = false
    fun directToneEng() = direct && toneEng && toneOn && ShizukuBridge.looping
    fun directBassEng() = direct && bassEng && bass.on && ShizukuBridge.looping
    // режим чипа AK7604 («DSP магнитолы»): эквалайзер / бас-буст+Loudness делает сам чип — после громкости, как родная обработка
    var eqChip = false; var chipFx = false
    /** Кто делает EQ — выбор человека кнопкой («chip», «eng», «lin»; "" — не выбирал). Режим «DSP магнитолы» и вход в «Прямое
     *  управление» раньше всегда ставили EQ чипом — выбранные «Движок» и «Лин. фаза» тихо пропадали (на пульте видно «Магнитола»). */
    var eqPick = ""
    /** Автоматически (режим «DSP магнитолы»): EQ — чипом, если человек сам не выбрал «Движок» или «Лин. фаза». */
    fun chipEqAuto() { when (eqPick) { "eng" -> { eqChip = false; eqLin = false }; "lin" -> { eqChip = false; eqLin = true }; else -> eqChip = true } }
    /** «Прямое управление»: движок там делает только линейную фазу (и только с Shizuku/ADB/root) — иначе EQ чипом. */
    fun chipEqDirect() { if (eqPick == "lin" && linOk()) { eqChip = false; eqLin = true } else eqChip = true }
    /** Кто делает бас-буст и Loudness — выбор человека («chip», «eng»; "" — не выбирал). Тот же случай, что с EQ: режим «DSP магнитолы»
     *  и «Прямое управление» всегда отдавали их чипу, а Loudness и бас движком звучат лучше — выбор тихо пропадал. */
    var fxPick = ""
    fun chipFxAuto() { chipFx = fxPick != "eng" }
    /** «Прямое управление»: Loudness и бас-буст движком — только с Shizuku/ADB/root (иначе движку негде работать) — иначе чипом. */
    fun chipFxDirect() { chipFx = !(fxPick == "eng" && linOk()) }
    @Transient var chipCurve: DoubleArray? = null   // кривая EQ для чипа (считается в copy())
    fun eqChipNow() = eqChip && huDelay && (Ak7604.on || "eq" in huChip)
    fun chipFxNow() = chipFx && huDelay && (Ak7604.on || "bb" in huChip || "ld" in huChip)
    /** Бас-буст блоком чипа — только с «Запасом под эквалайзер чипа». Блок бас-буста стоит в чипе до громкости, после нашего лимитера:
     *  +8 дБ поверх музыки у самого потолка и подъёмов EQ — перегруз внутри чипа (треск даже на тихой). Без запаса тот же бас-буст
     *  (та же частота и сила) идёт в кривую EQ — её подъёмы делает приложение до лимитера (чип без запаса только вырезает). Loudness чипа — как был
     *  (он у громкости: на тихой место есть). */
    /** Чип умеет блок бас-буста / Loudness (AK7604 — оба; выученный DSP — то, что выучено). Раньше хватало любого из двух —
     *  выучен только Loudness, и бас-буст с запасом уходил в блок, которого нет (пропадал, запас под него оставался). */
    fun chipBb() = Ak7604.on || "bb" in huChip
    fun chipLd() = Ak7604.on || "ld" in huChip
    fun chipBbOn() = chipHead && chipFxNow() && bbOn && chipBb()
    /** Бас-буст «чипом», но без запаса — переносится в кривую. */
    fun bbFold() = chipFxNow() && bbOn && bbDb > 0.05 && !chipBbOn()
    /** Бас-буст в кривой (31 полоса): колокол на его частоте, как у чипа (до +8 дБ). */
    fun bbCurve(): DoubleArray { val c = DoubleArray(31); if (!bbFold()) return c; val fs = 48000.0
        val b = Biquad().apply { peaking(fs, bbHz.coerceIn(30.0, 220.0), 0.9, bbDb.coerceIn(0.0, 8.0)) }; for (i in 0 until 31) c[i] = b.magDb(fs, ISO31[i]); return c }
    /** Эквалайзер родного DSP (частота → дБ) → правка приложения: общая кривая на этих частотах становится как там. */
    fun setEqTarget(t: List<Pair<Double, Double>>) { val fx = fN()
        for ((hz, g) in t) { val k = fx.indices.minByOrNull { kotlin.math.abs(kotlin.math.ln(fx[it] / hz)) } ?: continue
            val rest = (if (useDsp) interpLog(ISO31, siteDsp, fx[k]) else 0.0) + (if (usePv) interpLog(ISO31, boostCurve(), fx[k]) else 0.0)
            userN[k] = (g - rest).coerceIn(-12.0, 12.0) } }
    var dynAuto = false                  // авто-запас: сколько подняли низ (тонкомпенсация, бас-буст, тембр, «Бас», EQ) — столько примерно и оставить свободным
    var dynHead = 0.0                    // запас под динамику, дБ: всё тише на столько перед лимитером — удары проходят несжатыми (громкость — ручкой магнитолы)
    /** Запас держать (не возвращать после обработки): пресеты «Без сжатия» и «⚡ без потолка» — место под подъём остаётся запасом,
     *  звук тише на столько же, громкость — ручкой магнитолы, а лимитер только страхует. С 1.0.56 запас возвращался всем — и у этих
     *  пресетов лимитер резал удары на 4–7 дБ, а у «совсем без сжатия» (без лимитера) звук упирался в защиту от клиппинга (хрип). */
    var headKeep = false
    /** «Запас под динамику» выставлен вручную (ползунком): только такой запас остаётся и на выходе (звук тише — как обещает подпись).
     *  Запас, который ставят пресеты, — место под их подъёмы: на выходе возвращается (раньше пресеты из-за него были тише на 0,5–9 дБ). */
    var headMan = false
    var ldBase = 0.0                     // постоянная добавка тонкомпенсации (дБ низа), поверх зависящей от громкости
    // бас-буст приложения: колокол на выбранной частоте; «умный» — на большой громкости сам убавляется (динамики не хрипят)
    var bbOn = false; var bbHz = 54.0; var bbDb = 6.0; var bbW = 1; var bbSmart = false
    /** Подъём низа тонкомпенсацией при громкости v (дБ, 0 — максимум). */
    /** Loudness делят: чип — свой Loudness, а «сколько добавлять на тихой» сверх 100 % — движок (если он работает). */
    fun ldHybrid() = ldShare && !ldEng && smartLoud && chipFxNow() && smartLoudAmt > 1.01 && ShizukuBridge.looping
    /** «DSP + движок»: бас-буст делает чип, а Loudness — движок. Loudness чипа — своя кривая, он не знает, сколько низа уже подняли
     *  пресеты и «Бас»: на тихой громкости его подъём поверх них перегружал чип внутри (хрип и треск на тихой, и при этом тихо).
     *  Движок поднимает плавно по громкости, оставляет под подъём запас и держит низ лимитером низа. Работает, пока работает движок
     *  (петля Shizuku), — без него Loudness делает чип, как раньше. */
    var ldEng = false
    fun ldEngNow() = ldEng && chipFxNow() && ShizukuBridge.looping
    /** Loudness сейчас делает чип магнитолы (а не движок). */
    fun ldChipNow() = chipFxNow() && chipLd() && !ldEngNow()
    /** Делить Loudness: сверх чипа добавляет движок (включается вручную — по умолчанию звук как раньше). */
    var ldShare = false
    fun loudBassDb(v: Double): Double = if (ldHybrid()) (0.27 * (-v).coerceIn(0.0, 40.0) * (smartLoudAmt - 1.0).coerceIn(0.0, 2.0)).coerceAtMost(10.0) else if (!smartLoud || ldChipNow()) 0.0 else (ldBase.coerceIn(0.0, 8.0) + 0.27 * (-v).coerceIn(0.0, 40.0) * smartLoudAmt.coerceIn(0.0, 3.0)).coerceAtMost(15.0)
    fun loudTrebDb(v: Double): Double = if (ldHybrid()) (0.08 * (-v).coerceIn(0.0, 40.0) * (smartLoudAmt - 1.0).coerceIn(0.0, 2.0)).coerceAtMost(4.0) else if (!smartLoud || ldChipNow()) 0.0 else (0.35 * ldBase.coerceIn(0.0, 8.0) + 0.08 * (-v).coerceIn(0.0, 40.0) * smartLoudAmt.coerceIn(0.0, 3.0)).coerceAtMost(6.0)
    /** Бас-буст сейчас (дБ): умный — полный до −12 дБ громкости, к максимуму громкости — половина. */
    fun bbNowDb(v: Double): Double { if (!bbOn || chipFxNow()) return 0.0; val g = bbDb.coerceIn(0.0, 12.0)
        return if (!bbSmart) g else g * (0.5 + 0.5 * ((-v).coerceIn(0.0, 12.0) / 12.0)) }
    /** Наложение подъёмов низа на тихой громкости (−30 дБ): кто сколько добавляет и сколько всего (дБ). Для предупреждения. */
    fun stackLow(): Pair<Double, List<Pair<String, Double>>> {
        val v = -30.0; val parts = ArrayList<Pair<String, Double>>()
        val eq = if (eqChipNow()) eqRestMax(40.0, 200.0) else kotlin.math.max(0.0, sumMax(40.0, 200.0))
        val bs = if (bass.on) kotlin.math.max(0.0, bass.addAt(60.0)) else 0.0
        // «Бас» вместо EQ (не складывать) — в басу берётся большее
        if (bass.on && bass.eqMode == "max") parts.add("эквалайзер и «Бас» (большее)" to kotlin.math.max(eq, bs)) else { if (eq > 0.05) parts.add("эквалайзер" to eq); if (bs > 0.05) parts.add("«Бас»" to bs) }
        if (toneOn && tone[0] > 0.05) parts.add("тембр (низ)" to tone[0])
        val ld = if (smartLoud && !ldChipNow()) loudBassDb(v) else if (ldHybrid()) loudBassDb(v) else 0.0; if (ld > 0.05) parts.add("Loudness на тихой" to ld)
        val bb = bbNowDb(v); if (bb > 0.05) parts.add("бас-буст" to bb)
        val ch = (if (hp()) hpCorners else corners).maxOf { c -> kotlin.math.max(0.0, c.eq.take(3).maxOrNull() ?: 0.0) + kotlin.math.max(0.0, c.bb) }; if (ch > 0.05) parts.add("пресеты/EQ каналов" to ch)
        return parts.sumOf { it.second } to parts
    }
    /** «Сгладить наложение»: EQ и «Бас» — не складывать (большее), бас-буст убавляется на громкости, лимитер ловит пики;
     *  и если на тихой громкости всё ещё больше target — по 0,5 дБ убавляется самый большой из подъёмов, которые можно убавить
     *  (бас-буст, тембр низа, Loudness, «Бас»). Эквалайзер (подгонка под салон) и каналы не трогаются.
     *  Возвращает, что поменялось: «название: было → стало». */
    fun smoothStack(target: Double = 11.0): List<String> {
        fun f(v: Double) = String.format("%+.1f", v).replace('.', ',')
        val w = listOf(bass.on && bass.eqMode == "max", bbSmart, lim.on, bbDb, tone[0], ldBase, smartLoudAmt, bass.boost, bass.sub)
        bass.eqMode = "max"; bass.eqAware = false; bbSmart = true; if (!lim.on) lim.apply("clean")
        var guard = 0
        while (guard++ < 120) { val (tot, parts) = stackLow(); if (tot <= target) break
            var done = false
            for ((name, v) in parts.sortedByDescending { it.second }) { done = when (name) {
                "бас-буст" -> if (bbOn && bbDb > 0.05) { bbDb = kotlin.math.max(0.0, bbDb - 0.5); true } else false
                "тембр (низ)" -> if (tone[0] > 0.05) { tone[0] = kotlin.math.max(0.0, tone[0] - 0.5); true } else false
                "Loudness на тихой" -> if (ldBase > 0.05 || smartLoudAmt > 0.35) { ldBase = kotlin.math.max(0.0, ldBase - 0.25); smartLoudAmt = kotlin.math.max(0.3, smartLoudAmt - 0.05); true } else false
                "«Бас»", "эквалайзер и «Бас» (большее)" -> { val bs = bass.addAt(60.0); val eqv = if (name == "«Бас»") 0.0 else v
                    if (bass.on && bs >= eqv - 0.05 && (bass.boost > 0.05 || bass.sub > 0.05)) { if (bass.boost >= bass.sub) bass.boost = kotlin.math.max(0.0, bass.boost - 0.5) else bass.sub = kotlin.math.max(0.0, bass.sub - 0.5); true } else false }
                else -> false }
                if (done) break }
            if (!done) break }
        val r = ArrayList<String>()
        if (w[0] == false && bass.on) r.add("эквалайзер и «Бас» — не складываются (берётся большее)")
        if (w[1] == false) r.add("бас-буст — сам убавляется на большой громкости")
        if (w[2] == false) r.add("лимитер — включён «Чисто»")
        if (kotlin.math.abs((w[3] as Double) - bbDb) > 0.01) r.add("бас-буст: " + f(w[3] as Double) + " → " + f(bbDb) + " дБ")
        if (kotlin.math.abs((w[4] as Double) - tone[0]) > 0.01) r.add("тембр (низ): " + f(w[4] as Double) + " → " + f(tone[0]) + " дБ")
        if (kotlin.math.abs((w[5] as Double) - ldBase) > 0.01 || kotlin.math.abs((w[6] as Double) - smartLoudAmt) > 0.01) r.add("Loudness: " + "${((w[6] as Double) * 100).toInt()} % → ${(smartLoudAmt * 100).toInt()} %, " + f(w[5] as Double) + " → " + f(ldBase) + " дБ")
        if (kotlin.math.abs((w[7] as Double) - bass.boost) > 0.01) r.add("«Бас», объём: " + f(w[7] as Double) + " → " + f(bass.boost) + " дБ")
        if (kotlin.math.abs((w[8] as Double) - bass.sub) > 0.01) r.add("«Бас», глубина: " + f(w[8] as Double) + " → " + f(bass.sub) + " дБ")
        return r }
    /** Подъём низа, не зависящий от громкости: тембр, «Бас», эквалайзер ниже 200 Гц. */
    fun staticLiftDb(): Double = (if (toneOn) kotlin.math.max(0.0, tone[0]) else 0.0) + (if (bass.on) kotlin.math.max(0.0, bass.addAt(60.0)) else 0.0) + staticEqDb() + (if (bass.on && bass.eqMode == "cap") bass.eqHead else 0.0) + (if (!eqChipNow() && bbFold()) bbDb.coerceIn(0.0, 8.0) else 0.0)   // с EQ чипом бас-буст уже в остатке (eqRestMax)
    /** Подъём эквалайзера ниже 200 Гц — для запаса на входе. */
    fun staticEqDb(): Double = if (eqChipNow()) eqRestMax(0.0, 199.0) else kotlin.math.max(0.0, (0 until 31).filter { ISO31[it] < 200 }.maxOf { if (dynSolo()) 0.0 else sum(it) })
    /** Постоянный запас (дБ) на входе обработки: под подъёмы, не зависящие от громкости (тембр, «Бас», EQ, постоянный Loudness, бас-буст).
     *  Одинаков на любой громкости — шкала громкости магнитолы остаётся ровной (без провала на тихих делениях). */
    fun headStaticDb(): Double { val ld = if (smartLoud && !ldChipNow()) ldBase.coerceIn(0.0, 8.0) else 0.0
        return (if (dynAuto) kotlin.math.max(dynHead, 0.75 * (staticLiftDb() + ld + bbNowDb(-12.0))) else dynHead).coerceIn(0.0, 15.0) }
    /** Сколько не возвращать петлёй на тихой громкости — только под ту часть Loudness, что растёт на тихой (≈60 % её). */
    fun keepVolDb(v: Double): Double = if (!smartLoud || ldChipNow()) 0.0 else (0.6 * (loudBassDb(v) - ldBase.coerceIn(0.0, 8.0))).coerceIn(0.0, 9.0)
    fun bbQ() = when (bbW) { 0 -> 1.4; 2 -> 0.55; else -> 0.9 }
    var vBass = 0.0                      // «бас без саба» (гармоники низа), 0 — выкл
    /** Запас под подъёмы эквалайзера и бас-буста ЧИПА магнитолы: звук в чип приходит тише ровно на самый большой подъём — чип не перегружается внутри.
     *  Выкл по умолчанию (звук тише на это число — громкость магнитолы прибавить). */
    var chipHead = false
    fun chipBoostDb(): Double { var m = 0.0
        if (eqChipNow()) { val c = runCatching { chipShare() }.getOrNull(); if (c != null) for (x in c) if (x > m) m = x }
        if (chipBbOn()) m += bbDb.coerceIn(0.0, 8.0) * 0.7   // бас-буст чипа — полка на низу: к подъёму EQ добавляется не целиком
        return m.coerceIn(0.0, 24.0) }
    /** Что задумано для EQ чипа: кривая (в «Прямом» — с тембром и «Басом», как его делает движок) и срез инфранизких «Баса» —
     *  в движке он стоит в «Басе», а чипу без него приходилось поднимать 20–30 Гц, которые динамики не играют (запас съедался, чип трещал). */
    /** Для звука, который идёт мимо движка (эффекты Android: другие приложения в «Без матрицы», «Прямое управление»), — всё, что звучит
     *  у движка, одной кривой: EQ, тембр, подъём «Баса» и его срез инфранизких, бас-буст. Раньше там была только кривая EQ — переход
     *  «движок (Shizuku, плеер) ↔ эффекты Android» был слышен: без «Баса» и бас-буста низ тише на их подъём. Динамика (компрессоры, лимитер)
     *  — у эффекта Android своя; Loudness по громкости — только у движка и чипа (у эффекта Android перенастройка на каждом шаге громкости щёлкала бы). */
    /** «Прямое» с EQ в чипе и запущенной петлёй: движок делает добавки (ParamsJson.extrasOnly) — Loudness, бас-буст (не чипом),
     *  динамику «Баса» со срезом инфранизких. Их нет ни в кривой эффекта Android, ни в доле чипа (иначе дважды). */
    fun directExtrasEng() = direct && !directSelf() && ShizukuBridge.looping
    fun fxTarget(): DoubleArray { val bEng = direct && directBassEng(); val xe = directExtrasEng()
        val c = if (direct) directCurve() else foldCurve(curve(), false, false)
        // бас-буст: делает движок (для своего звука) — здесь тот же колокол; блок чипа с запасом — делает чип для всего звука, здесь нет
        if (bbOn && bbDb > 0.05 && !chipBbOn() && (bbFold() || !xe)) { val fs = 48000.0; val b = if (bbFold()) null else Biquad().apply { peaking(fs, bbHz.coerceIn(30.0, 160.0), bbQ(), bbDb.coerceIn(0.0, 12.0) * (if (bbSmart) 0.75 else 1.0)) }
            val bc = if (b == null) bbCurve() else DoubleArray(31) { b.magDb(fs, ISO31[it]) }; for (i in 0 until 31) c[i] += bc[i] }
        if (bass.on && !bEng && !xe) addSubsonic(c)
        return c }
    /** Срез инфранизких «Баса» — как в движке (BassProc: два ФВЧ 2-го порядка, 10…45 Гц, от 10 Гц), чтобы кривая чипа/Android совпала с ним. */
    private fun addSubsonic(c: DoubleArray) { if (bass.subsonic < 10.0) return; val fc = bass.subsonic.coerceIn(10.0, 45.0)
        for (i in 0 until 31) c[i] += 2 * 10 * kotlin.math.log10(1 / (1 + Math.pow(fc / ISO31[i], 4.0))) }
    /** Остаток для эффектов Android при EQ чипом: всё задуманное для звука мимо движка минус то, что делает чип. */
    fun fxRest(): DoubleArray { val t = fxTarget(); if (!eqChipNow()) return t; val re = chipReal(chipShare()); return DoubleArray(31) { t[it] - re[it] } }
    fun chipTarget(): DoubleArray { val c = if (direct) directCurve() else engineCurve()
        if (bbFold()) { val b = bbCurve(); for (i in 0 until 31) c[i] += b[i] }
        if (direct && bass.on && !directBassEng() && !directExtrasEng()) addSubsonic(c)
        return c }
    /** Доля чипа. Чип стоит после лимитера — его подъёмы ничем не прикрыты: музыка приходит почти к 0 дБ, подъём её переливает.
     *  Без «Запаса под эквалайзер чипа» чип делает только вырезы (подъёмы делает приложение до лимитера). Ниже 35 Гц — всё приложение:
     *  нижняя полоса чипа — 30 Гц (Q 2), 20–25 Гц так глубоко, как задумано (срез инфранизких до −30 дБ), она не вырежет — остаток
     *  считался бы сделанным и пропадал. Глубже ±12 дБ полосы чипа не умеют — остальное тоже приложение. */
    fun chipShare(t: DoubleArray = chipTarget()): DoubleArray = DoubleArray(31) { i -> val f = ISO31[i]
        (if (f < 35.0) 0.0 else if (chipHead) t[i] else kotlin.math.min(t[i], CHIP_LIFT)).coerceIn(-12.0, 12.0) }
    /** Сколько чип поднимает сам, без запаса, дБ. Чип стоит после лимитера: наш звук приходит к нему почти к 0 дБ (штатно — Spotify с
     *  выравниванием громкости, пики на 6–9 дБ ниже: потому штатный бас-буст +8 и не хрипел). Любой подъём в чипе — перегруз, поэтому 0:
     *  чип делает вырезы, а подъёмы — приложение до лимитера (бас — со своим сжатием: качает, середина не проседает). */
    val CHIP_LIFT get() = chipLiftDb
    /** Остаток эквалайзера — то, чего не делает чип: его делает приложение до лимитера (движок или эффекты Android). */
    fun eqRest(): DoubleArray { val t = chipTarget(); val re = chipReal(chipShare(t)); return DoubleArray(31) { t[it] - re[it] } }
    /** Что чип сыграет на самом деле (31 полоса ISO) по своей доле: его полосы (AK7604 — 16 или 40, Topway — 16) не повторяют кривую
     *  точно — узкие места (особенно при 32 ползунках) делают мягче, соседние задевают. Раньше остаток приложения считался от доли
     *  «на бумаге», и это расхождение (замер: до 2–2,7 дБ на узком вырезе 5–6 кГц) оставалось в звуке; теперь приложение досчитывает
     *  его само. В чип уходит то же, что и раньше (доля не меняется). Выученный EQ родного DSP — как на бумаге (его АЧХ неизвестна). */
    fun chipReal(sh: DoubleArray): DoubleArray { val who = if (Ak7604.on) 1 else if ("eq" in huChip) 2 else 0
        // запоминается (зовётся и из звукового потока — запас на входе): то же самое — без пересчёта и без лишних объектов
        realC?.let { c -> if (c.who == who && c.tw == TwDsp.chip && c.sh.contentEquals(sh)) return c.r.copyOf() }
        val r = runCatching { when { who == 1 -> Ak7604.realDb(sh); who == 2 && TwDsp.on(Engine.app) -> TwDsp.realDb(sh); else -> null } }.getOrNull() ?: sh.copyOf()
        realC = RealC(who, TwDsp.chip, sh.copyOf(), r.copyOf()); return r }
    private class RealC(val who: Int, val tw: Int, val sh: DoubleArray, val r: DoubleArray)
    @Transient @Volatile private var realC: RealC? = null
    /** Самый большой подъём остатка EQ в [lo, hi] Гц (для запаса движка). */
    fun eqRestMax(lo: Double = 0.0, hi: Double = 1e9): Double { val r = eqRest(); var m = 0.0; for (i in 0 until 31) if (ISO31[i] in lo..hi && r[i] > m) m = r[i]; return m }
    fun chipHeadDb() = if (chipHead && (eqChipNow() || chipFxNow())) -chipBoostDb() else 0.0
    var autoHead = false                // авто-уровень: самая высокая полоса итогового EQ — ровно у 0 дБ (EQ в минусе не делает тише, в плюсе — не перегружает)
    var bands32 = true                  // показывать 31 (≈32) или 16 полос
    val comp = Comp()
    /** Бас-процессор (вкладка «Бас»): свой компрессор баса, объём, глубина, против гула, мягкость, тепло, защита. */
    val bass = BassFx()
    /** «Пространство»: реверберация, дилей, комнаты-импульсы. */
    val space = Space()
    /** Коррекция DDC (.vdc из JamesDSP/ViPER): имя файла в files/ddc; «» — выкл. */
    var ddc = ""
    /** Свёртка-коррекция (весь звук через импульс, как Convolver в JamesDSP/ViPER). */
    val ir = IrCfg()
    /** Кроссфид в наушниках: 0 — выкл, 1 — мягкий, 2 — средний, 3 — сильный. */
    var xfeed = 0
    /** Ширина по частотам: бока ниже monoHz — в моно (0 — выкл); бока выше ~3 кГц на sideHi дБ. */
    var monoHz = 120.0; var sideHi = 3.0; var widthOn = false
    /** Что реально идёт в движок (выключатель сохраняет значения ползунков). */
    fun monoNow() = if (widthOn) monoHz else 0.0
    fun sideNow() = if (widthOn) sideHi else 0.0
    /** Восстановление верхов после сжатия (MP3, Bluetooth), 0…1. */
    var hfr = 0.5; var hfrOn = false
    /** Восстановление звука по группам: низ и середина — сила 0…1 и выключатель (выключатель сохраняет силу); верх — hfr/hfrOn. */
    var rvLo = 0.6; var rvLoOn = false; var rvMid = 0.6; var rvMidOn = false
    /** «Антишипение» (де-эссер), 0 — выкл, 1 — сильно: шипящие и тарелки убавляются только в те моменты, когда их слишком много. */
    var deEss = 0.0
    /** Режим потолка (Настройки → Звук): "new" — как сейчас: лимитер низа режет только низ, «Не упираться в потолок», пресеты
     *  оставляют запас 3,5 дБ до потолка (магнитола не хрипит рано); "soft" — как до 1.0.40: мягкость всегда, без «Не упираться»,
     *  лимитер низа убавляет низ при любом пике (звук мягче и ровнее, но на плотной музыке — «плоский»), пресеты — до самого потолка. */
    var limMode: String get() = if (CeilMode.soft) "soft" else "new"; set(v) { CeilMode.soft = v == "soft" }
    fun softCeil() = CeilMode.soft
    fun hfrNow() = if (hfrOn) hfr else 0.0
    fun rvLoNow() = if (rvLoOn) rvLo else 0.0
    fun rvMidNow() = if (rvMidOn) rvMid else 0.0
    /** Одинаковая громкость треков и цель, дБ (ближе к LUFS). */
    var normOn = false; var normTarget = -16.0
    /** «Только громкие — тише»: треки громче цели (сведённые «в ноль», с тяжёлым басом) убавляются до неё, тихие не поднимаются.
     *  Подъём баса тогда ложится в запас, а не в потолок: бас качает, а не упирается в лимитер (и не хрипит в чипе). */
    var normDown = false
    /** Коррекция слуха по уху (наушники): 10 полос на левое и правое ухо. */
    var earOn = false; val earL = DoubleArray(10); val earR = DoubleArray(10)
    val lim = Lim()
    // сцена
    var sceneOn = true                  // задержки делает приложение (полная замена DSP магнитолы)
    var matrix4 = false                 // 4 угла (матрица) или «Как DSP» — Л/П, каждый канал одной копией со своей задержкой (без гребёнки)
    // подстройка матрицы под магнитолу по слуху: для каждого угла — баланс Л↔П (0 — только Л, 1 — только П) и фаза П относительно Л, градусы
    val calPan = doubleArrayOf(0.0, 1.0, 0.33, 0.67); val calPh = doubleArrayOf(0.0, 0.0, 180.0, 180.0)
    fun calDefault(i: Int) { calPan[i] = doubleArrayOf(0.0, 1.0, 0.33, 0.67)[i]; calPh[i] = doubleArrayOf(0.0, 0.0, 180.0, 180.0)[i] }
    var matrixPos = "fixed"             // "fixed" — углы как сейчас; "car" — источники матрицы там, где динамики в машине (с сайта, от головы)
    @Transient var solo = -1            // соло канала (0..3) — не сохраняется
    // что слушаем: «car» — автомобиль (задержки салона, матрица, 4 канала), «hp» — наушники (4 виртуальных динамика вокруг головы)
    var listen = "car"
    val hpCorners = arrayOf(Corner(), Corner(), Corner(), Corner())   // свои уровни/EQ/фильтры/динамика виртуальных каналов наушников
    var hpFront = 30.0; var hpRear = 110.0; var hpRot = 0.0          // углы виртуальных динамиков и поворот сцены, градусы
    /** Свой сдвиг каждого виртуального динамика (ПЛ, ПП, ЗЛ, ЗП) поверх симметричной расстановки: угол, градусы, и расстояние
     *  (1 — на круге, меньше — ближе и громче, больше — дальше и тише). Нули/единицы — как раньше, звук бит-в-бит. */
    val hpOff = DoubleArray(4); val hpDist = DoubleArray(4) { 1.0 }
    fun hpMoved() = (0..3).any { kotlin.math.abs(hpOff[it]) > 0.01 || kotlin.math.abs(hpDist[it] - 1) > 0.005 }
    fun hpDistDb(i: Int) = if (kotlin.math.abs(hpDist[i] - 1) < 0.005) 0.0 else (-20 * kotlin.math.log10(hpDist[i].coerceIn(0.5, 1.6)))
    fun hpReset() { for (i in 0..3) { hpOff[i] = 0.0; hpDist[i] = 1.0 } }
    var hpRoom = 0.25                                                 // «комната» в наушниках: ранние отражения, 0 — выкл
    fun hp() = listen == "hp"
    /** Звук машины и звук наушников — два отдельных набора: эквалайзер, тембр, loudness, бас, компрессор, лимитер, ширина/голос.
     *  Переключился — текущий набор запомнился, загрузился набор другого; машина возвращается ровно такой, какой была. */
    var profCar = ""; var profHp = ""
    /** Только для машины (в наушниках не нужны): каналы вывода, матрица, задержки магнитолы, чип. */
    private val carOnly = listOf("och", "qWay", "m4", "mk", "huDel", "eqChip", "chipFx", "useDsp", "usePv")
    /** Переключить «что слушаем». Возвращает true, если поменялись выходы (нужен перезапуск вывода). */
    /** Наушники: у динамического EQ нет пресетов про машину (двери, салон) — пресеты «Максимальных» и сохранённые раньше
     *  настройки ставили «Дребезг дверей» и в наушниках. Замена по смыслу (DynEqPresets.hpSwap). */
    fun hpDq() { if (!hp()) return; val j = dynEqP.split("+").filter { it.isNotEmpty() }.map { DynEqPresets.hpSwap(it) }.distinct().joinToString("+"); if (j.isNotEmpty() && j != dynEqP) dynEqP = j }
    fun setListen(to: String): Boolean {
        if (to == listen || (to != "hp" && to != "car")) return false
        val cur = toJson(); val snap = JSONObject(); for (k in PROF + carOnly) if (cur.has(k)) snap.put(k, cur.get(k))
        if (listen == "hp") profHp = snap.toString() else profCar = snap.toString()
        val before = outCh
        listen = to
        val other = runCatching { JSONObject(if (to == "hp") profHp else profCar) }.getOrNull()
        val all = toJson()
        if (other != null) { val ks = other.keys(); while (ks.hasNext()) { val k = ks.next(); if (to == "car" || k !in carOnly) all.put(k, other.get(k)) } }
        val first = other == null && to == "hp"
        if (first) hpDefaults(all)
        if (to == "hp") { all.put("och", 2); all.put("m4", false); all.put("huDel", false); all.put("eqChip", false); all.put("chipFx", false); all.put("useDsp", false); all.put("usePv", false); all.put("sceneOn", true) }
        val keepCar = profCar; val keepHp = profHp
        fromJson(all); profCar = keepCar; profHp = keepHp; listen = to; solo = -1; hpDq()
        if (first) lim.apply("hp")
        if (to == "car") runCatching { Out.quadActive = outCh == 4; Out.wayId = quadWay }
        return before != outCh
    }
    /** Первый раз в наушниках: ровный звук без автомобильного — коррекция AutoEQ, свои пресеты и «Бережно к ушам» добавляются сверху. */
    private fun hpDefaults(o: JSONObject) {
        o.put("userN", JSONArray(DoubleArray(o.optInt("nB", 31)).toList())); o.put("eqName", ""); o.put("tOn", false); o.put("mP", ""); o.put("tSoftOn", false)
        o.put("bbOn", false); o.put("vB", 0.0); o.put("dynEng", false); o.put("dynPart", false); o.put("ldShare", false); o.put("ldE", false); o.put("aHead", false); o.put("dynA2", false)
        o.put("comp", JSONObject(o.optJSONObject("comp")?.toString() ?: "{}").put("on", false))
        o.put("bassFx", BassFx().toJson())
        o.put("lim", JSONObject(o.optJSONObject("lim")?.toString() ?: "{}").put("on", true).put("ceil", -1.0))
        o.put("dess", 0.5); o.put("width", 1.0); o.put("midDb", 0.0); o.put("vcOn", false); o.put("space", Space().toJson()); o.put("ir", IrCfg().toJson()); o.put("ogain", 0.0)
    }
    /** Набор каналов, который сейчас правится и играет. */
    fun cs() = if (hp()) hpCorners else corners
    fun hpAz() = doubleArrayOf(hpFront + hpRot + hpOff[0], -hpFront + hpRot + hpOff[1], hpRear + hpRot + hpOff[2], -hpRear + hpRot + hpOff[3])
    var trimFixed = false                // один раз убрать «уровни», ошибочно взятые из поправок задержек сайта
    var ai = false                      // «Пресет AI»: песня раскладывается на 4 стороны по своей сцене (матрица или 4 канала)
    var aiDepth = 0.6                   // сколько «пространства» уходит в тыл
    var matrixDelay = "wire"            // "wire" — задержка на провод Л/П, как DSP (без гребёнки); "corner" — у каждого угла своя (эффект, гребёнка)
    /** Свои задержки у тыла есть только там, где тыл — отдельный выход (4 канала) или в матрице «свои задержки углов». */
    fun rearDelays() = outCh == 4 || Out.quadActive || (matrix4 && matrixDelay == "corner") || huDly   // задержки у каждого из четырёх — чипом (если он их умеет)
    /** Два канала на четыре динамика: по какому динамику стороны выравнивать её задержку — "front" (перед), "rear" (зад), "mid" (середина между ними). */
    var sideRef = "front"
    /** Добавка к задержкам левой и правой стороны, мс: задержка считается не до переднего динамика, а до выбранного. Работает при любом источнике задержек. */
    fun sideAdjMs(): DoubleArray {
        if (sideRef == "front" || rearDelays() || hp() || !(0..3).all { spkOk[it] }) return doubleArrayOf(0.0, 0.0)
        val c = sound(); val a = DoubleArray(2) { k -> val f = dist(k); val r = dist(k + 2); (f - (if (sideRef == "rear") r else (f + r) / 2)) / c * 1000.0 }
        val m = a.min(); return doubleArrayOf(a[0] - m, a[1] - m)
    }
    /** Цифры задержек на главном экране «Сцены» — как на сайте и в окне канала: у каждого из 4 каналов своя, от самого раннего из четырёх
     *  (в любом выходе), без округления до сэмпла (иначе сайт 3,28 → 3,27, 2,24 → 2,25). До сэмпла округляет сам движок.
     *  Что реально получает провод в 2 каналах / матрице «на провод Л/П» — «итог» в окне канала. */
    fun shownDelays(): DoubleArray {
        val adj = sideAdjMs()
        val s = DoubleArray(4) { corners[it].ms + (if (it < 2) adj[it] else 0.0) + sceneOff[it] / 48.0 }
        val base = s.min()
        return DoubleArray(4) { (s[it] - base).coerceAtLeast(0.0) }
    }
    var matrixKind = "soft"             // "classic" — как было (тыл = полный сигнал), "soft" — тыл = только пространство Л−П
    val siteCh = arrayOfNulls<JSONObject>(4)   // обработка каналов с сайта (последняя присланная)
    var siteChSig = ""; var siteChPreset = ""; var siteChList = JSONArray()
    var bassHz = 100.0                  // «бас вне сцены» до этой частоты (0 — выкл): одна задержка на Л и П, в тыл матрицы не идёт
    var autoLevel = false               // по положению головы: ближние динамики тише. По умолчанию ВЫКЛ — голова задаёт только задержки
    var levelComp = true                // ровная громкость: задержки/матрица не меняют уровень Л и П (компенсация считается движком)
    var vcOn = false                    // «Виртуальный центр» включён (голос/ширина применяются только тогда)
    var midDb = 0.0                     // «Голос (центр)»: уровень середины Л+П, дБ (как виртуальный центр у Boom 3D)
    var width = 1.0                     // ширина сцены: 0 — моно, 1 — как есть, 1,5 — шире
    var sceneShift = 0.0                // центр сцены: −1 влево … +1 вправо — только задержкой (до 1 мс), громкость не трогаем
    var sceneDepth = 0.0                // сцена: +1 вперёд (тыл позже до 2 мс) … −1 назад
    var fader = 0.0                     // −1 = только тыл … 0 = ровно … +1 = только перед (как фейдер магнитолы), поверх уровней углов
    var quadWay = "quad"                // способ отдать 4 канала (см. Out.ways); quadRes — что показала проверка каждого способа: ok / mix / none / err
    var quadRes = JSONObject()
    /** Что из настроек каналов делает сам чип магнитолы в режиме «DSP магнитолы»: lvl, inv, hp, lp (задержки — чип, если умеет: huDly). */
    @Transient @Volatile var huChip: Set<String> = emptySet()
    /** Делает ли чип это (lvl / inv / hp / lp) у канала i (0 ПЛ, 1 ПП, 2 ЗЛ, 3 ЗП). Отметки «hp:2» — каналы, у которых регулятор есть
     *  (у выученного DSP — бывает только у передних); отметок нет (AK7604, старые сборки, пульт) — у всех четырёх. */
    /** Чип делает ФВЧ/ФНЧ на пару (AK7604: у переда и у тыла по одному значению) — у второго динамика пары физически то же самое. */
    /** Фильтры пары одинаковые: чип AK7604 делает их на пару — или выученный регулятор фильтра один на пару (зона, «pair»). */
    fun fltPaired() = huDelay && (Ak7604.on || "pair" in huChip) && !hp() && ("hp" in huChip || "lp" in huChip)
    /** Поменяли фильтр канала i — у второго в паре то же (ПЛ ↔ ПП, ЗЛ ↔ ЗП). */
    fun pairFlt(i: Int) { if (!fltPaired() || i !in 0..3) return; val a = corners[i]; val b = corners[i xor 1]; b.hp = a.hp; b.hpSl = a.hpSl; b.lp = a.lp; b.lpSl = a.lpSl }
    /** Пары разошлись (пресет, импорт, включили режим чипа) — у правого как у левого: так чип и играет. */
    fun alignPairs() { if (!fltPaired()) return; pairFlt(0); pairFlt(2) }
    fun chipDoes(kind: String, i: Int): Boolean { val k = huChip; if (!huDelay || kind !in k) return false
        return "$kind:$i" in k || k.none { it.startsWith("$kind:") } }
    var huDelay = false                 // задержки считает приложение, а делает DSP магнитолы (выученные регуляторы «Задержка ПЛ…»)
    var outCh = 2                       // 2 — стерео (Bluetooth), 4 — настоящие 4 канала (магнитола с 4-канальным выходом)
    var separation = 0.8                // развязка перед/зад 0..1
    val corners = arrayOf(Corner(), Corner(), Corner(), Corner())   // ПЛ, ПП, ЗЛ, ЗП
    var bufferFrames = 512
    var autoStart = true
    var radioMax = 40
    var radioClip = 33
    var carName = ""
    var lastSiteSync = 0L
    var siteEqName = ""
    var lrDiff = DoubleArray(31)        // общий выход: разница EQ правого канала
    val forced = mutableSetOf<String>()
    // геометрия салона (с сайта): где стоят динамики каждого угла и где голова. x — вбок (− левый), z — назад от основания лобового, м
    val spk = arrayOf(doubleArrayOf(-0.72, 0.47, 0.75), doubleArrayOf(0.72, 0.47, 0.75), doubleArrayOf(-0.70, 0.50, 2.2), doubleArrayOf(0.70, 0.50, 2.2))
    val spkOk = booleanArrayOf(true, true, true, true)
    val head = doubleArrayOf(-0.37, 1.12, 1.18)           // где сейчас «слушатель» (можно таскать)
    val siteHead = doubleArrayOf(-0.37, 1.12, 1.18)       // слушатель с сайта
    /** Расстановка динамиков с сайта (основной динамик угла и все динамики). Динамики можно двигать на схеме в приложении —
     *  тогда spkMoved = true и сайт их больше не перетирает, пока не нажмут «Цифры с сайта». */
    val siteSpk = arrayOf(doubleArrayOf(-0.72, 0.47, 0.75), doubleArrayOf(0.72, 0.47, 0.75), doubleArrayOf(-0.70, 0.50, 2.2), doubleArrayOf(0.70, 0.50, 2.2))
    val siteAll = ArrayList<Spk>()
    var spkMoved = false
    var carW = 1.8; var carL = 4.3
    var delaySrc = "site"                                 // site — цифры сайта; head — по положению головы; manual — свои цифры
    var tempC = 15.0
    var autostartDone = false; var pinnedDone = false
    var submixBad = false; var loopBad = false
    /** способ хоть раз реально пропустил звук на этом устройстве — тогда тишина в нём это сбой момента, а не «не работает» */
    var submixOk = false; var loopOk = false   // на этом устройстве способ не дал звука — больше не пробуем сам (кнопка «Попробовать снова»)
    var androidFx = true                 // эффекты Android для режимов без петли; в петле (Shizuku/root) всегда свой движок
    var useGlobal = false                // общий выход (сессия 0): опция, по умолчанию выкл
    /** «Прямое управление DSP»: звук НЕ перехватывается и не идёт через приложение (Shizuku не нужен).
     *  Эквалайзер, компрессор и лимитер — эффектами Android на общем выходе (или на плеерах), задержки, уровни, фаза
     *  и фильтры каналов — в чип DSP магнитолы. Включение мгновенное, без скачка. */
    var direct = false
    /** Что было до «Прямого управления» — при выходе всё возвращается как было. */
    var directSnap = ""
    /** Ушли из «Прямого управления» в другой режим — при возврате в «DSP магнитолы» включится снова. */
    var directResume = false
    fun directSave() { directSnap = JSONObject().put("hu", huDelay).put("eqChip", eqChip).put("chipFx", chipFx).put("eqLin", eqLin).put("outCh", outCh)
        .put("m4", matrix4).put("listen", listen).put("afx", androidFx).put("q", Out.quadActive).toString() }
    fun directRestore(): Boolean { val o = runCatching { JSONObject(directSnap) }.getOrNull() ?: return false
        o.optString("listen", listen).let { if (it != listen) setListen(it) }
        huDelay = o.optBoolean("hu", false); eqChip = o.optBoolean("eqChip", false); chipFx = o.optBoolean("chipFx", false); eqLin = o.optBoolean("eqLin", eqLin)
        outCh = o.optInt("outCh", outCh); matrix4 = o.optBoolean("m4", matrix4); androidFx = o.optBoolean("afx", true); Out.quadActive = o.optBoolean("q", false)
        directSnap = ""; return true }
    val appPresets = ArrayList<org.json.JSONObject>()   // свои пресеты приложения
    var sitePresets = org.json.JSONArray()             // стили сайта (с названиями и кривыми)
    var siteStyle = ""
    var loopOut = "media"
    var loopVolMode = "auto"             // «двойная громкость» в петле: auto — определить самим, on — всегда добавлять, off — не добавлять
    var loopVolPost = -1                 // определено: 1 — в петлю звук приходит уже убавленным, 0 — нет, −1 — ещё не знаем
    var loopVolEv = 0
    var outGainDb = 0.0                  // громкость DSP (ползунок), дБ — поверх всего, до лимитера
    var volPresets = JSONArray()         // сохранённые варианты громкости/качества: имя, громкость, режим петли, уровень до EQ, компрессор, лимитер                // выход петли: media — обычный; alarm — обход (поток будильника не уходит в submix)
    // последнее, что прислал сайт — для кнопок «↩ С сайта»
    val siteComp = Comp(); val siteLim = Lim(); val siteMs = DoubleArray(4); val siteDb = DoubleArray(4); var sitePre = -3.0 // приложения, к которым цепляемся принудительно (нужен DUMP)

    /** Полоса i → итог v (число на ползунке: основа + твоя правка). С «Бустом к EQ» основа зависит от твоей правки (буст отступает,
     *  где ты сам поднял или вырезал), и раньше правка = v − основа тут же сдвигала основу: вводишь 0,2 — на полосе то минус, то плюс,
     *  соседние полосы «плыли». Теперь правки подбираются так, чтобы у этой полосы был ровно v, а у остальных — что было. Без буста — как раньше. */
    /** quick — пока палец тянет: только эта полоса и точность ~0,01 дБ (быстро); отпустил — всё точно, с соседними. */
    fun setEqTotal(fq: DoubleArray, i: Int, v: Double, quick: Boolean = false) {
        if (!usePv) { userN[i] = v - siteAt(fq[i]); return }
        val n = minOf(fq.size, userN.size)
        val want = DoubleArray(n) { j -> if (j == i) v else siteAt(fq[j]) + userN[j] }
        // итог полосы (основа + правка) растёт вместе с правкой (буст отступает плавно) — подбор половинным делением, без раскачки
        fun solve(j: Int) { var lo = -24.0; var hi = 24.0
            repeat(if (quick) 12 else 32) { val m = (lo + hi) / 2; userN[j] = m; if (siteAt(fq[j]) + m < want[j]) lo = m else hi = m }
            userN[j] = Math.round((lo + hi) / 2 * 1000) / 1000.0 }
        solve(i); if (quick) return
        // буст общий для всех полос: если у соседних итог сдвинулся — вернуть их (обычно хватает одного прохода)
        for (pass in 0 until 4) { var moved = false
            for (j in 0 until n) if (kotlin.math.abs(siteAt(fq[j]) + userN[j] - want[j]) > 0.01) { solve(j); moved = true }
            if (!moved) break }
    }
    fun siteAt(f: Double) = (if (useDsp) interpLog(ISO31, siteDsp, f) else 0.0) + (if (usePv) interpLog(ISO31, boostCurve(), f) else 0.0)
    fun fN() = freqsN(nBands)
    fun userAt(f: Double) = interpLog(fN(), userN, f)
    /** Итог на сетке движка (31 полоса ISO). */
    /** Насколько бас (ниже fc) уже подняли эквалайзеры: общий EQ (с сайтом и Precise Volume) + EQ и бас передних каналов + «Бас» тембра. С запасом: берётся наибольший подъём каждого. */
    /** Пресеты складывают «Бас» с эквалайзерами («поверх, с пределом»), а не берут большее: с «вместо EQ» подъём эквалайзера в басу
     *  съедал подъём «Баса» и звук был плоский (владелец в машине: «поставил сложение — стало не плоско»). Предел — подъём самого «Баса»
     *  + то, что уже подняли эквалайзеры, + 3 дБ под правки EQ (не меньше предела пресета, до +30): сразу после пресета «Бас» складывается
     *  целиком — не тише, чем «вместо EQ», ни на одной частоте; «Бас» начнёт уступать, только если эквалайзер в басу поднять ещё больше.
     *  own — кривая EQ (userN) своя у пресета (ИИ): она рассчитана вместе с «Басом» «вместо EQ» — её подъём в басу, который «Бас» и так
     *  перекрывал, убирается из кривой (как это делал режим «вместо EQ»): звук пресета тот же, бит в бит по балансу (голос не тонет, сжатие
     *  то же), а СВОИ подъёмы EQ (сайт, правка после пресета) складываются с «Басом». */
    fun bassStack(own: Boolean = false, set: String = masterP) { val b = bass; if (!b.on) return
        if (own && b.eqMode == "max") { val e0 = staticEqDb(); val fq = fN(); for (i in userN.indices) if (i < fq.size && userN[i] > 0.0) userN[i] = Math.round((userN[i] - kotlin.math.min(userN[i], b.addAt(fq[i]))) * 10) / 10.0
            // запас на входе — как был: «вместо EQ» считал его по неподрезанной кривой (иначе бас пресета упирался бы в лимитер чуть раньше)
            b.eqHead = kotlin.math.max(0.0, e0 - staticEqDb()) }
        b.eqMode = "cap"; b.eqAware = true
        val want = kotlin.math.max(0.0, b.boost) + kotlin.math.max(0.0, b.sub)
        val st = BassPresets.stackOf(set, b.preset)
        b.cap = kotlin.math.ceil(kotlin.math.max(st.floor, want + eqBassDb(b.fc) + st.room) - 1e-9).coerceIn(6.0, 30.0) }
    /** «Поверх, с пределом» по частотам: эквалайзеры + «Бас» ≤ предела на КАЖДОЙ частоте, а не «самый большой подъём EQ + весь «Бас»».
     *  Раньше подъём EQ на 120–200 Гц (где «Бас» почти ничего не добавляет) урезал «Бас» целиком — и саб на 30–50 Гц пропадал.
     *  Возвращает «сколько EQ уже занял» в том виде, в каком его ждёт BassFx.eff: доля «Баса» k = (cap − это) / (объём + глубина).
     *  Всегда не меньше доли по-старому — «Бас» не становится тише, чем был; пик суммы — по-прежнему не выше предела. */
    /** Предел подъёма баса, который сейчас действует: с «Бас-бустером» — его (до +30), иначе — предел «Баса» (пресета). */
    fun capNow(): Double = if (bstOn && bass.on && bass.eqMode == "cap") bstCap else bass.cap
    /** Сколько баса реально поднимают эквалайзеры + «Бас» сейчас (пик суммы по частотам ниже 250 Гц) — выше этого предел ничего не даёт:
     *  «фактический» предел = min(предел, это). Тот же счёт, что в bassEqLow (там «Бас» урезается, если сумма выше предела). */
    fun bassNatural(): Double { val b = bass; val want = kotlin.math.max(0.0, b.boost) + kotlin.math.max(0.0, b.sub)
        val old = eqBassDb(b.fc); if (!b.on || want <= 0.0) return old
        val fs = 48000.0; val tb = if (toneOn) listOf(Biquad().apply { lowShelf(fs, Tone4.FREQ[0], tone[0].coerceIn(-12.0, 12.0)) }, Biquad().apply { peaking(fs, Tone4.FREQ[1], 0.6, tone[1].coerceIn(-12.0, 12.0)) }) else emptyList()
        var m = Double.NaN
        for (i in 0 until 31) { val f = ISO31[i]; if (f > 250.0) break; val a = b.addAt(f, raw = true); if (a < 0.5) continue
            var ch = 0.0; for (c in corners.take(2)) ch = kotlin.math.max(ch, kotlin.math.max(kotlin.math.max(0.0, c.bb), interpLog(OCT10, c.eq, f)))
            val e = kotlin.math.min(old, sum(i) + ch + tb.sumOf { it.magDb(fs, f) }); m = if (m.isNaN()) e + a else kotlin.math.max(m, e + a) }
        return if (m.isNaN()) old + want else m }
    /** «Бас-бустер»: на сколько дБ середина и верх (выше раздела «Баса») тише, чтобы низ поднялся до предела сверх того, что дают
     *  эквалайзеры и «Бас» (их фильтры упираются в +12…+15). Низ остаётся где был — у потолка; выход не выше 0 дБFS (общий лимитер тот же).
     *  0 — бустер не работает (выключен, «Бас» выключен, другой режим сочетания или предел не выше того, что уже есть). */
    fun boosterDb(): Double = if (!bstOn || !bass.on || bass.eqMode != "cap") 0.0 else (bstCap - bassNatural()).coerceIn(0.0, 24.0)
    fun bassEqLow(): Double { val b = bass; val want = kotlin.math.max(0.0, b.boost) + kotlin.math.max(0.0, b.sub)
        if (!b.on || b.eqMode != "cap" || want <= 0.0) return eqBassDb(b.fc)
        val fs = 48000.0; val tb = if (toneOn) listOf(Biquad().apply { lowShelf(fs, Tone4.FREQ[0], tone[0].coerceIn(-12.0, 12.0)) }, Biquad().apply { peaking(fs, Tone4.FREQ[1], 0.6, tone[1].coerceIn(-12.0, 12.0)) }) else emptyList()
        // не больше, чем считалось по-старому (самый большой подъём ниже раздела): «Бас» никогда не урезается сильнее прежнего
        val old = eqBassDb(b.fc); var k = 1.0; val cap = capNow()
        for (i in 0 until 31) { val f = ISO31[i]; if (f > 250.0) break; val a = b.addAt(f, raw = true); if (a < 0.5) continue
            var ch = 0.0; for (c in corners.take(2)) ch = kotlin.math.max(ch, kotlin.math.max(kotlin.math.max(0.0, c.bb), interpLog(OCT10, c.eq, f)))
            val e = kotlin.math.min(old, sum(i) + ch + tb.sumOf { it.magDb(fs, f) })
            k = kotlin.math.min(k, (cap - e).coerceAtLeast(0.0) / a) }
        return cap - k * want }
    fun eqBassDb(fc: Double): Double {
        val m = maxOf(0.0, sumMax(0.0, fc))
        var ch = 0.0; for (c in corners.take(2)) { var cm = maxOf(0.0, c.bb); for (k in 0 until 10) if (OCT10[k] <= fc) cm = maxOf(cm, c.eq[k]); ch = maxOf(ch, cm) }
        return maxOf(0.0, m) + ch + (if (toneOn) maxOf(0.0, tone[0]) else 0.0)
    }
    /** Для графиков эквалайзера: что сделал «Бас» на частоте f при подъёме EQ eq (null — «Бас» выключен). channel — EQ канала (там только «вместо EQ»). */
    fun bassVis(f: Double, eq: Double, channel: Boolean = false): BassVis? {
        val b = bass; if (!b.on) return null
        return when (b.eqMode) {
            "max" -> { val a = b.addAt(f); val cut = if (eq > 0) minOf(eq, a) else 0.0; BassVis(eq - cut, eq, eq - cut + if (channel) 0.0 else a) }
            "cap" -> if (channel) null else { val eqLow = bassEqLow(); val got = b.addAt(f, eqLow); val want = b.addAt(f, raw = true); BassVis(eq + got, eq + want, eq + got) }
            else -> if (channel) null else BassVis(0.0, 0.0, eq + b.addAt(f))
        }
    }
    fun sum(i: Int): Double = (if (useDsp) siteDsp[i] else 0.0) + (if (usePv) boostCurve()[i] else 0.0) + userIso(i) + (if (hp()) hpEq[i] else 0.0)

    // ---------- «Буст к EQ»: громче и чище — подъёмом частот под пресет и твой эквалайзер ----------
    // Раньше кнопка добавляла поверх одну и ту же кривую Precise Volume. Теперь буст считается сам:
    //  • основа — «громче и чище»: тело низа 50–100 Гц, разборчивость 2–4 кГц, воздух 10–16 кГц; «каша» 250–500 Гц не поднимается;
    //  • пресет (или их набор) задаёт, куда упор: его тембр — треть веса (бас-пресет — больше низа, «Голос» — середины);
    //  • сила — по пресету: «совсем без сжатия» (нет лимитера) — половина, «без сжатия» — 0,8, с лимитером — полная;
    //  • твой эквалайзер: где ты уже поднял — буст меньше (не стопкой), где вырезал — почти не трогаем (вырез твой);
    //  • ничего ещё не настроено (ни пресета, ни правок EQ, ни тембра) — средний буст «для качества».
    @Volatile private var boostKey = Long.MIN_VALUE; @Volatile private var boostArr = DoubleArray(31)
    private val BOOST_F = doubleArrayOf(20.0, 30.0, 45.0, 60.0, 100.0, 140.0, 200.0, 280.0, 450.0, 700.0, 1200.0, 1700.0, 2500.0, 4000.0, 5500.0, 7500.0, 11000.0, 16000.0, 20000.0)
    private val BOOST_G = doubleArrayOf(0.4, 0.9, 1.6, 2.0, 2.0, 1.3, 0.6, 0.2, 0.2, 0.5, 0.7, 1.1, 1.6, 1.6, 1.2, 1.0, 1.8, 2.0, 1.2)
    fun boostCurve(): DoubleArray {
        val ids = masterP.split("+").filter { it.isNotEmpty() }
        var key = masterP.hashCode().toLong() * 31 + tone.contentHashCode() + (if (toneOn) 7 else 0); key = key * 31 + userN.contentHashCode(); key = key * 31 + nBands
        if (key == boostKey) return boostArr
        val qs = ids.mapNotNull { id -> MasterPresets.list.firstOrNull { it.id == id } }
        // упор пресета — его тембр (4 полосы); пресеты от ИИ или свой тембр — то, что стоит сейчас
        val tc = when { qs.isNotEmpty() -> DoubleArray(4) { b -> qs.map { it.tone?.getOrNull(b) ?: 0.0 }.average() }
            toneOn -> tone.copyOf(); else -> doubleArrayOf(2.0, 0.0, 1.0, 1.5) }
        val eq = DoubleArray(31) { userIso(it) }
        // «нетронутый» эквалайзер — буст мягче (0,8); раньше переключение 0,8 → 0,9 шло скачком, как только любая полоса сдвигалась
        // на 0,3 дБ, — вся кривая прыгала, и соседние полосы «плыли» под пальцем. Теперь плавно: 0,3 дБ — 0,8, от 1 дБ — 0,9 (как было)
        val eMax = eq.maxOf { kotlin.math.abs(it) }
        val pristine = ids.isEmpty() && !toneOn && eMax < 0.3
        val s = when { ids.isEmpty() && !toneOn -> 0.8 + 0.1 * ((eMax - 0.3) / 0.7).coerceIn(0.0, 1.0); qs.isEmpty() -> 0.9
            else -> qs.map { when (it.lim) { "off" -> 0.5; "clean" -> 0.8; else -> 1.0 } }.average() }
        fun lg(f: Double) = kotlin.math.ln(f)
        val raw = DoubleArray(31) { i -> val f = ISO31[i]; (interpLog(BOOST_F, BOOST_G, f) * s + 0.35 * ToneShape.at(tc, f)).coerceAtLeast(0.0) }
        // соседние полосы — без ступенек (сглаживание по трём); твой эквалайзер — уже после: вырез остаётся вырезом
        val out = DoubleArray(31) { i -> var b = (raw[maxOf(0, i - 1)] + 2 * raw[i] + raw[minOf(30, i + 1)]) / 4
            // вырез остаётся вырезом: буст отступает плавно — от −1 до −2 дБ (раньше на −1 дБ скачком втрое, и на такой полосе часть значений
            // было не выставить: при бусте 4 дБ — ничего между −1,8 и +3,8, вводишь 0,2 — на полосе минус или плюс). До −1 и глубже −2 — как было
            val e = eq[i]; if (e > 0) b -= 0.6 * e else if (e < -1) b *= if (e <= -2) 0.3 else 1.0 + 0.7 * (e + 1)
            b.coerceIn(0.0, 4.0) }
        boostArr = out; boostKey = key; return out
    }
    /** Сколько в среднем добавляет буст сейчас, дБ (для подсказки). */
    fun boostMean() = boostCurve().average()
    /** Правка EQ на полосе ISO i: у 31 полосы — сам ползунок; у другого числа полос — что на этой частоте дают колокола ползунков. */
    fun userIso(i: Int): Double = if (!userBank()) userAt(ISO31[i]) else bank().iso[i]
    private class Bank(val n: Int, val u: DoubleArray, val g: DoubleArray, val iso: DoubleArray)
    @Transient @Volatile private var bankC: Bank? = null
    private fun bank(): Bank { val u = userN; val c = bankC; if (c != null && c.n == nBands && c.u.contentEquals(u)) return c
        val uu = u.copyOf(); val g = Eq31.fitUser(48000.0, uu)
        return Bank(uu.size, uu, g, Eq31.userResp(48000.0, g, ISO31)).also { bankC = it } }
    /** Коррекция под модель наушников (файл AutoEQ) — работает только в режиме «Наушники»; в машине её нет. */
    val hpEq = DoubleArray(31); var hpEqName = ""; var hpEqF = ""   // hpEqF — «предусиление|фильтры» выбранного профиля AutoEQ
    /** Поменять число полос: правка пересчитывается на новые частоты (значения ползунков — по прежней кривой между ними). */
    fun setBands(n: Int) {
        val nn = n.coerceIn(10, 32); if (nn == nBands) return
        val of = fN(); val ou = userN.copyOf(); nBands = nn
        val nf = fN(); userN = DoubleArray(nn) { interpLog(of, ou, nf[it]) }
    }
    /** Итоговые задержки всех 4 каналов в мс (задержка канала + сцена, ровно в сэмплах 48 кГц), отсчёт от самого раннего. */
    fun finalMs4(): DoubleArray { val adj = sideAdjMs(); val sm = DoubleArray(4) { (Math.round((corners[it].ms + (if (it < 2) adj[it] else 0.0)) * 48.0) + sceneOff[it]).toDouble() }; val b = sm.min(); return DoubleArray(4) { (sm[it] - b) / 48.0 } }
    fun curve(): DoubleArray = DoubleArray(31) { sum(it) }
    /** «Прямое управление DSP»: тембр (4 полосы) и «Бас» своего движка тут не работают — их подъём/спад
     *  переносится в общую кривую, которую делает чип или эффекты Android. Так пресеты звучат по тону так же. */
    fun directCurve(): DoubleArray = foldCurve(if (dynSolo()) DoubleArray(31) else curve(), directBassEng(), directToneEng())   // динамический EQ «сам по себе» — обычная кривая ровная, тембр и «Бас» остаются
    /** Кривая + то, что движок делает сам и что мимо движка не прозвучит: тембр (если его не делает движок) и подъём «Баса» (если «Бас» не движком). */
    private fun foldCurve(c: DoubleArray, bEng: Boolean, tEng: Boolean): DoubleArray { val fs = 48000.0
        // «Бас» движком в режиме «вместо EQ»: подъём кривой в басу не складывается с ним (как в движке — engineCurve)
        if (bEng && bass.eqMode == "max") for (i in 0 until 31) if (c[i] > 0) c[i] -= minOf(c[i], bass.addAt(ISO31[i]))
        val tb = if (toneOn && !tEng) Array(4) { b -> Biquad().also { val g = tone[b].coerceIn(-12.0, 12.0); when (b) { 0 -> it.lowShelf(fs, Tone4.FREQ[0], g); 3 -> it.highShelf(fs, Tone4.FREQ[3], g); else -> it.peaking(fs, Tone4.FREQ[b], 0.6, g) } } } else null
        // «Бас» не движком — его подъём в кривую так, как его играет движок: «вместо EQ» — большее из подъёма EQ и «Баса» (не сумма),
        // «потолок» — «Бас» урезан на то, что уже подняли эквалайзеры (eqBassDb), иначе — сумма
        val eqLow = if (bass.on && !bEng && bass.eqMode == "cap") bassEqLow() else 0.0
        for (i in 0 until 31) { val f = ISO31[i]; val e = c[i]
            if (tb != null) for (q in tb) c[i] += q.magDb(fs, f)
            if (bass.on && !bEng) { val a = bass.addAt(f, eqLow); c[i] += if (bass.eqMode == "max" && e > 0) a - minOf(e, a) else a } }
        return c }
    /** Кривая для своего движка: в режиме «Бас вместо EQ» подъём эквалайзера в басу не складывается с «Басом» — берётся большее
     *  (вырезы EQ против резонансов остаются). Для эффектов Android — обычная curve(): там «Бас» не работает. */
    fun engineCurve(): DoubleArray = DoubleArray(31) { i -> val c = if (dynSolo()) 0.0 else sum(i); if (bass.eqMode != "max" || c <= 0.0) c else c - minOf(c, bass.addAt(ISO31[i])) }
    /** Ползунки не на 31 полосу (10…30, 32): у каждого свой колокол ровно на его частоте. Раньше правка ложилась на 31 полосу ISO
     *  ломаной между ползунками — частота ползунка попадала между полосами, и «+6» давал +4,7 (10 полос), +2…+3 (32 полосы), «−12» — −3…−8. */
    fun userBank() = nBands != 31 && userN.size == nBands && nBands in 2..Eq31.UMAX
    /** Усиления для движка: 31 колокол ISO (сайт, Precise Volume, наушники, правка 31 полосы) и, если ползунков не 31, — их колокола (после 31-го). */
    fun eqFit(fs: Double, flat: Boolean = false): DoubleArray {
        if (flat) return DoubleArray(31)
        // EQ — чипом: у себя только то, чего чип не делает (подъёмы — до лимитера: в чипе их нечем прикрыть)
        if (eqChipNow()) return Eq31.fitGains(fs, eqRest())
        val c = engineCurve(); if (bbFold()) { val b = bbCurve(); for (i in 0 until 31) c[i] += b[i] }
        if (!userBank() || dynSolo()) return Eq31.fitGains(fs, c)
        val bk = bank(); val iso = DoubleArray(31) { c[it] - bk.iso[it] }
        return Eq31.fitGains(fs, iso) + (if (fs == 48000.0 && bk.u.size == nBands) bk.g else Eq31.fitUser(fs, bk.u))
    }
    /** Самый большой подъём правки EQ (ползунки) в [lo, hi] Гц: по полосам ISO и по самим ползункам (их колокола дают ровно своё значение). */
    fun userMax(lo: Double = 0.0, hi: Double = 1e9): Double { var m = Double.NEGATIVE_INFINITY; for (i in 0 until 31) if (ISO31[i] in lo..hi) m = kotlin.math.max(m, userIso(i))
        // один снимок ползунков и их частоты по его же длине: число полос могут менять в интерфейсе, пока звуковой поток читает
        if (userBank()) { val u = userN; val fc = freqsN(u.size); for (k in u.indices) if (fc[k] in lo..hi) m = kotlin.math.max(m, u[k]) }
        return if (m.isInfinite()) 0.0 else m }
    /** Самый большой подъём итогового EQ в [lo, hi] Гц: полосы ISO и (если ползунков не 31) — точки самих ползунков. */
    fun sumMax(lo: Double = 0.0, hi: Double = 1e9): Double {
        var m = Double.NEGATIVE_INFINITY; for (i in 0 until 31) if (ISO31[i] in lo..hi) m = kotlin.math.max(m, sum(i))
        if (userBank()) { val u = userN; val fc = freqsN(u.size); val rest = DoubleArray(31) { sum(it) - userIso(it) }
            for (k in u.indices) if (fc[k] in lo..hi) m = kotlin.math.max(m, interpLog(ISO31, rest, fc[k]) + u[k]) }
        return if (m.isInfinite()) 0.0 else m
    }

    var siteFreqs: JSONArray? = null
    fun savePreset(name: String): JSONObject = JSONObject().put("name", name).put("n", nBands).put("u", JSONArray(userN.toList())).put("dsp", JSONArray(siteDsp.toList())).put("pre", preGain)
        .put("comp", JSONObject().put("on", comp.on).put("thr", comp.thr).put("ratio", comp.ratio).put("atk", comp.atk).put("rel", comp.rel).put("knee", comp.knee).put("post", comp.post).also { comp.putX(it) })
        .put("lim", JSONObject().put("on", lim.on).put("ceil", lim.ceil).put("rel", lim.rel).also { lim.putX(it) }).also { appPresets.add(it) }
    fun saveVol(name: String): JSONObject = JSONObject().put("name", name).put("g", outGainDb).put("lvm", loopVolMode).put("pre", preGain)
        .put("comp", JSONObject().put("on", comp.on).put("thr", comp.thr).put("ratio", comp.ratio).put("atk", comp.atk).put("rel", comp.rel).put("knee", comp.knee).put("post", comp.post).also { comp.putX(it) })
        .put("lim", JSONObject().put("on", lim.on).put("ceil", lim.ceil).put("rel", lim.rel).also { lim.putX(it) }).also { volPresets.put(it) }
    // ---- «↩ С сайта»: вернуть исходное ----
    fun resetEq() { user.fill(0.0); userN.fill(0.0); useDsp = false; usePv = false; preGain = 0.0; autoHead = false }
    /** Авто-уровень перед EQ: −(самая высокая полоса итога), дБ. */
    /** Запас под подъём EQ. EQ делает чип магнитолы — у нас кривая ровная, глушить звук под неё незачем (у чипа свой запас). */
    /** Запас на входе под подъёмы EQ («Громкость как у оригинала» вернёт его после). С EQ чипом подъёмы делает тоже приложение
     *  (чип без запаса только вырезает) — запас под них тот же, что без чипа: раньше его тут не было (подъёмы считались чиповыми),
     *  и они упирались прямо в лимитер — звук сплющивался, удар и бас теряли динамику по сравнению с «Движком». */
    fun headDb(): Double = (if (autoHead && !dynSolo()) -(if (eqChipNow()) eqRestMax() else sumMax()) else 0.0) + chipHeadDb()
    /**
     * «Чистый звук»: убрать всё, что глушит и плющит, оставить то, что настраивает.
     * Компрессор общий — выкл (он «тупит» динамику), лимитеры каналов — выкл (без просмотра вперёд они искажают), общий лимитер −0,5 дБ
     * с просмотром вперёд (ловит только редкие пики), авто-уровень EQ, классическая матрица → мягкая, без «эффектов».
     */
    /** Что «Чистый звук» ещё поменял бы (пусто — уже чисто). */
    fun dirtyList(): List<String> {
        val r = ArrayList<String>()
        if (comp.on) r.add("компрессор")
        val lims = (corners.toList() + hpCorners.toList()).count { it.lOn || it.cOn }; if (lims > 0) r.add("динамика каналов ×$lims")
        if (!lim.on || kotlin.math.abs(lim.ceil + 0.5) > 0.01 || lim.drive > 0.01 || lim.soft > 0.01) r.add("лимитер −0,5")
        if (matrix4 && (matrixKind == "classic" || matrixDelay == "corner")) r.add("гребёнка матрицы")
        if (vcOn || ai) r.add("эффекты")
        if (space.active()) r.add("реверберация и дилей")
        return r
    }
    fun cleanSound() {
        comp.on = false; lim.on = true; lim.ceil = -0.5; lim.look = 5.0; lim.drive = 0.0; lim.soft = 0.0; lim.hold = 5.0; lim.preset = "clean"; preGain = 0.0; autoHead = false; autoGain = true
        for (c in corners) { c.cOn = false; c.lOn = false }
        for (c in hpCorners) { c.cOn = false; c.lOn = false }
        if (matrix4) { matrixKind = "soft"; matrixDelay = "wire" }
        vcOn = false; midDb = 0.0; width = 1.0; ai = false; space.revOn = false; space.dlOn = false; separation = 0.8; fader = 0.0; levelComp = true; bassHz = 100.0
    }
    /** Есть ли обработка отдельных каналов (фильтры, EQ, буст, динамика, уровень) — её делает только свой движок. */
    fun chanProc() = (if (hp()) hpCorners else corners).any { it.hp > 0 || it.lp > 0 || it.eq.any { e -> kotlin.math.abs(e) > 0.01 } || kotlin.math.abs(it.bb) > 0.01 || it.cOn || it.lOn || kotlin.math.abs(it.lvl) > 0.01 }
    /** Задержки делает DSP магнитолы (чип или выученные регуляторы) — сцене движок не нужен. Ставит Engine.changed. */
    @Transient @Volatile var huDly = false
    /** То, что умеет только движок приложения (эффекты Android и чип этого не делают). */
    fun engineFx() = (toneOn && tone.any { kotlin.math.abs(it) > 0.01 } && !direct) || bass.on || vBass > 0.02 || (eqLin && !eqChipNow()) || eqDyn || ((smartLoud || bbOn) && !chipFxNow()) || (ldShare && smartLoud && chipFxNow() && smartLoudAmt > 1.01) || (dynEng && (comp.on || lim.on)) || (dynPart && lim.on) || (toneEng && toneOn) || (bassEng && bass.on) || (space.active() && !direct) || (ddc.isNotEmpty() && !direct) || (hp() && xfeed > 0) || ((monoNow() > 1 || kotlin.math.abs(sideNow()) > 0.05 || hfrNow() > 0.001 || rvLoNow() > 0.001 || rvMidNow() > 0.001 || normOn || (hp() && earOn)) && !direct)
    /** Добавки, которые делает только движок и которых нет ни в чипе, ни в эффектах Android. В «Прямом управлении DSP» они работают
     *  через движок поверх DSP магнитолы (если есть Shizuku): эквалайзер, компрессор и лимитер при этом остаются за чипом и Android. */
    fun extrasActive() = space.active() || ddc.isNotEmpty() || hfrNow() > 0.001 || rvLoNow() > 0.001 || rvMidNow() > 0.001 || normOn || monoNow() > 1 || kotlin.math.abs(sideNow()) > 0.05 || vcActive() || deEss > 0.001
    /** «Голос (центр)» / «Ширина» реально меняют звук (а не просто включены на 0 дБ и 100 %). */
    fun vcActive() = vcOn && (kotlin.math.abs(midDb) > 0.05 || kotlin.math.abs(width - 1.0) > 0.01)
    /** «Прямое управление DSP» + Shizuku: компрессор и лимитер — движком (полностью: параллельное сжатие, фильтр детектора, RMS,
     *  просмотр вперёд, лимитер низа, мягкость), а не эффектами Android. Только пока движок реально играет — иначе их делает Android. */
    fun directDynEng() = direct && dynEng && (comp.on || lim.on) && ShizukuBridge.looping
    /** Лимитер делает движок поверх Android: «Движок» целиком или «Android + движок». */
    fun directLimEng() = direct && (dynEng || dynPart) && lim.on && ShizukuBridge.looping
    /** «Прямое управление DSP»: что из включённого может сделать только движок (чип и эффекты Android этого не умеют). */
    /** «Прямое управление» без чипа-эквалайзера (телефон, магнитола без обученного EQ): когда движок запущен, он делает всё сам — как обычный
     *  режим Shizuku, — а эффект Android снимается. Иначе движок (Loudness/бас-буст с лимитером почти до 0 дБ) + EQ Android с подъёмами = перегруз. */
    fun directSelf() = !eqChipNow()
    /** Линейная фаза EQ доступна: вне «Прямого управления» — всегда, в нём — когда движок может работать (Shizuku/root или петля уже идёт). */
    fun linOk() = !direct || Remote.isClient() || ShizukuBridge.shellOk() || ShizukuBridge.looping || Root.known == true
    /** Движку есть что делать в «Прямом управлении DSP»: добавки, динамический EQ, бас, лоуд… и линейная фаза EQ (её умеет только движок). */
    fun directEngine() = extrasActive() || eqDyn || (eqLin && !eqChipNow()) || (bass.on && bassDynOn()) || vBass > 0.02 || ((smartLoud || bbOn) && !chipFxNow()) || (dynEng && (comp.on || lim.on))
    private fun bassDynOn() = bass.cOn || bass.limOn || bass.smooth > 0.5 || bass.warm > 0.5 || bass.boomCut > 0.05 || bass.mono || bass.subsonic > 0
    /** Обработка каналов, которую без движка никто не сделает. В 2 каналах с общим выходом Android перед (ПЛ/ПП) делает эффект Android попарно. */
    fun chanNeedsEngine(): Boolean { val two = outCh != 4 && !matrix4 && !hp() && androidFx && (SessionFx.hasGlobal() || ShizukuBridge.shellOk())
        val cs = if (hp()) hpCorners else corners
        return cs.indices.any { i -> val c = cs[i]; val ch = !hp()
            // ФВЧ и ФНЧ — каждый сам по себе (выученный DSP может уметь один из них) и по каналу (может — только у передних)
            val flt = (c.hp > 0 && !(ch && chipDoes("hp", i))) || (c.lp > 0 && !(ch && chipDoes("lp", i))); val lvl = kotlin.math.abs(c.lvl) > 0.01 && !(ch && chipDoes("lvl", i))
            val proc = c.eq.any { e -> kotlin.math.abs(e) > 0.01 } || kotlin.math.abs(c.bb) > 0.01 || c.cOn || c.lOn || c.soft > 0.01
            (flt || lvl || proc) && !two } }
    /** Нужен ли свой движок на всём звуке. Нет — звук идёт как обычно, с эффектами Android (без переходов), Shizuku не крутит петлю.
     *  Да — сцена (если задержки не в чипе), наушники, обработка каналов, которую не сделать иначе, тембр, «Бас», гармоники, линейная фаза, Loudness/бас-буст не чипом. */
    fun needEngine() = sceneOn || hp() || chanProc() || engineFx()
    /** То, что без своего движка не сделает никто (ни чип, ни эффекты Android): ради этого движок включается и в «Без матрицы». */
    fun engineOnly() = engineFx() || hp() || chanProc() || (sceneOn && !huDly && corners.any { kotlin.math.abs(it.ms) > 0.01 })
    /** «Без матрицы» + Shizuku: движок подключается сам, когда понадобилась функция только для него, и дальше не отключается (без переходов). */
    fun autoEng() = enabled && mode == Mode.STEREO && !direct && (engineOnly() || ShizukuBridge.looping) && ShizukuBridge.shellOk()
    fun resetComp() { comp.mix = 1.0; comp.scHp = 0.0; comp.rms = false; comp.auto = false; comp.mb = false; comp.style = ""; comp.place = ""; comp.on = true; comp.thr = siteComp.thr; comp.ratio = siteComp.ratio; comp.atk = siteComp.atk; comp.rel = siteComp.rel; comp.knee = siteComp.knee; comp.post = siteComp.post }
    fun resetLim() { lim.drive = 0.0; lim.hold = 0.0; lim.soft = 0.0; lim.preset = ""; lim.on = true; lim.ceil = siteLim.ceil; lim.rel = siteLim.rel; lim.look = 5.0 }
    fun resetCorner(i: Int) { val c = corners[i]; c.ms = siteMs[i]; c.db = siteDb[i]; c.inv = false; c.mute = false; siteCh[i]?.let { siteProc(c, it) } ?: c.procClear() }
    /** Обработка канала с сайта: фильтры, EQ, буст, уровень — как прислано; компрессор и лимитер канала — только если на сайте выбрано
     *  «Своё» (галочки руками). Пресеты каналов их больше не ставят (сборка 184): лимитер канала — без просмотра вперёд, мгновенная атака,
     *  и стоит ДО общего лимитера — на ударе баса он первым срезал волну (хрип); компрессор канала сжимал каждый канал на 3+ дБ. */
    fun siteProc(c: Corner, j: JSONObject) { c.procFrom(j); if (siteChPreset != "own") { c.cOn = false; c.lOn = false } }
    /** Один раз (сборка 184): динамику каналов, поставленную пресетом каналов сайта (совпадает с присланной), — выключить.
     *  Поставленную руками в приложении (другие значения или пресет динамики канала) — не трогать. */
    var chDynMig = false
    fun chDynMigrate() { if (chDynMig) return; chDynMig = true; if (siteChPreset == "own") return
        for (i in 0..3) { val s = siteCh[i] ?: continue; val c = corners[i]; if (!(c.cOn || c.lOn) || c.dynP.isNotEmpty()) continue
            fun same(a: Double, k: String, d: Double) = kotlin.math.abs(a - s.optDouble(k, d)) < 1e-6
            if (c.cOn == s.optBoolean("cOn", false) && c.lOn == s.optBoolean("lOn", false) && same(c.cThr, "cThr", -18.0) && same(c.cRat, "cRat", 2.0) && same(c.lCeil, "lCeil", -1.0)) { c.cOn = false; c.lOn = false } } }
    /** «Цифры с сайта»: сразу берём последние задержки, присланные сайтом (а не ждём, пока он пришлёт их снова). false — сайт ещё ничего не присылал. */
    fun useSiteDelays(): Boolean {
        delaySrc = "site"; for (k in 0..2) head[k] = siteHead[k]; resetSpk()
        val got = lastSiteSync > 0 || siteMs.any { it != 0.0 }
        if (got) for (i in 0..3) corners[i].ms = siteMs[i]
        return got
    }
    fun resetScene() { delaySrc = "site"; for (k in 0..2) head[k] = siteHead[k]; resetSpk(); for (i in 0..3) resetCorner(i); separation = 0.8 }

    /** Скорость звука при температуре в салоне, м/с. */
    var siteTemp = Double.NaN
    fun sound() = 331.3 * kotlin.math.sqrt(1 + tempC / 273.15)
    /** Расстояние канала до головы: среднее по всем его СЧ/НЧ-динамикам (на канале их бывает несколько), иначе — по точке канала. */
    fun dist(i: Int): Double {
        val ch = arrayOf("FL", "FR", "RL", "RR")[i]
        val on = allSpk.filter { it.ch == ch }
        if (on.isNotEmpty()) {
            // запасная формула (когда сайт не может посчитать сам): время прихода канала — среднее по его динамикам с весом по тому,
            // что ухо слышит для сцены: СЧ/НЧ (мидбасы, коаксиалы, овалы) — главный вес, пищалка — меньше, саб на общем канале почти не влияет
            fun w(s: Spk) = when (s.type) { "tw" -> 0.35; "sub" -> if (on.all { it.type == "sub" }) 1.0 else 0.08; else -> 1.0 }
            val sw = on.sumOf { w(it) }
            return on.sumOf { w(it) * kotlin.math.sqrt((it.x - head[0]).pow(2) + (it.y - head[1]).pow(2) + (it.z - head[2]).pow(2)) } / sw }
        return kotlin.math.sqrt((spk[i][0] - head[0]).pow(2) + (spk[i][1] - head[1]).pow(2) + (spk[i][2] - head[2]).pow(2))
    }
    /** Динамик с сайта: канал, тип (nch — СЧ/НЧ, tw — пищалка, sub — саб), размер (код сайта: c16, o69, tw25, tube30…), место (м), id сайта. */
    class Spk(val ch: String, val type: String, val size: String, val x: Double, val y: Double, val z: Double, val id: Int = -1, val coax: Boolean = false) {
        fun at(x2: Double, z2: Double) = Spk(ch, type, size, x2, y, z2, id, coax)
        fun toJson(): JSONObject = JSONObject().put("ch", ch).put("type", type).put("size", size).put("x", x).put("y", y).put("z", z).put("id", id).put("coax", coax)
        companion object { fun of(o: JSONObject) = Spk(o.optString("ch"), o.optString("type"), o.optString("size"), o.optDouble("x", 0.0), o.optDouble("y", 0.0), o.optDouble("z", 0.0), o.optInt("id", -1), o.optBoolean("coax")) } }
    val allSpk = ArrayList<Spk>()

    // ── добавленные каналы: саб на своём выходе DSP магнитолы (чип: «Саб Л» и «Саб П») ──
    /** Сколько каналов саба добавлено: 0 — нет (выходы саба в чипе не трогаются, как раньше), 1 — один (оба выхода саба одинаково), 2 — два. */
    var subN = 0
    /** Что подключено к добавленным каналам (выходам саба чипа): sub — саб, mid — мидбасы, full — ещё пара динамиков, tw — пищалки. */
    var subRole = "sub"
    /** Каналы саба: задержка, уровень, фаза; ФНЧ/ФВЧ — общие на оба (так их делает чип), берутся у первого. */
    val subs = arrayOf(Corner(), Corner())
    /** С сайта: задержки каналов, которых нет среди 4 углов (SB — саб на своём канале, TL/TR — пищалки на своих каналах), мс. */
    val siteExtraMs = HashMap<String, Double>()
    /** Что стоит на канале по сайту: «sub» — только саб(ы), «tw» — только пищалки, «mix» — разное, «» — нет данных. */
    fun siteRole(ch: String): String { val on = allSpk.filter { it.ch == ch }; if (on.isEmpty()) return ""
        return when { on.all { it.type == "sub" } -> "sub"; on.all { it.type == "tw" } -> "tw"; on.any { it.type == "sub" } -> "mix"; else -> "" } }
    /** Каналы сайта сверх 4 углов: SB, TL, TR (порядок для показа). */
    fun siteExtra(): List<String> = listOf("SB", "TL", "TR").filter { k -> siteExtraMs.containsKey(k) || allSpk.any { it.ch == k } }
    /** Задержки всех выходов чипа: 4 угла + 2 саба (NaN — канал саба не добавлен). Общий ноль — самый поздний из всех. */
    fun finalMs6(): DoubleArray { val adj = sideAdjMs()
        val sm = DoubleArray(6) { i -> if (i < 4) (Math.round((corners[i].ms + (if (i < 2) adj[i] else 0.0)) * 48.0) + sceneOff[i]).toDouble()
            else if (subN == 0) Double.NaN else Math.round(subs[if (subN == 1) 0 else i - 4].ms * 48.0).toDouble() }
        val b = sm.filter { !it.isNaN() }.min(); return DoubleArray(6) { if (sm[it].isNaN()) Double.NaN else (sm[it] - b) / 48.0 } }
    /** Задержка саба с сайта (канал SB) — в каналы саба. */
    fun subFromSite() { when (subRole) { "sub" -> siteExtraMs["SB"]?.let { v -> for (k in 0..1) subs[k].ms = v }
        "tw" -> { siteExtraMs["TL"]?.let { subs[0].ms = it }; siteExtraMs["TR"]?.let { subs[1].ms = it } } } }

    /** Выравнивание уровней по расстоянию (только когда задержки считаются от головы): ближний динамик тише на 20·lg(d/dмакс). */
    /** На сколько дБ убавить каждый угол, чтобы все доходили до слушателя одинаково громкими (preview — показать, даже если выключено). */
    fun autoLevelDb(preview: Boolean = false): DoubleArray {
        val r = DoubleArray(4); if ((!autoLevel && !preview) || delaySrc != "head") return r
        val used = (0..3).filter { spkOk[it] && (matrix4 || Out.quadActive || it < 2) }; if (used.isEmpty()) return r
        val far = used.maxOf { dist(it) }
        for (i in used) r[i] = (20 * kotlin.math.log10(kotlin.math.max(0.05, dist(i)) / far)).coerceAtLeast(-12.0)
        return r
    }

    /** Добавка к задержке угла от «сцены»: сдвиг влево/вправо и вперёд/назад — только временем (эффект предшествования), без громкости. */
    /** Добавка сцены в мс при частоте fs — ровно целое число сэмплов (не теряется при округлении задержки). */
    fun sceneExtraMs(i: Int, fs: Double = 48000.0): Double = sceneOff[i] * 1000.0 / fs

    /** Добавки к задержкам от стрелок сцены — в ЦЕЛЫХ СЭМПЛАХ, поверх задержек с сайта/от головы/своих. */
    val sceneOff = IntArray(4)
    var sceneStep = 1                    // шаг стрелки, сэмплов (1 сэмпл при 48 кГц = 0,0208 мс ≈ 7 мм пути звука)
    fun sampMs(n: Int) = n * 1000.0 / 48000.0
    /** Где сейчас сцена: [вправо, вперёд] в сэмплах (минус — влево/назад). Считается из добавок, отдельно не хранится. */
    fun scenePos(): IntArray {
        return if (rearDelays()) intArrayOf(((sceneOff[0] + sceneOff[2]) - (sceneOff[1] + sceneOff[3])) / 2, ((sceneOff[2] + sceneOff[3]) - (sceneOff[0] + sceneOff[1])) / 2)
        else intArrayOf(sceneOff[0] - sceneOff[1], 0)
    }
    /**
     * Стрелка сцены (dx: −1 влево … +1 вправо, dz: +1 вперёд … −1 назад). Одно нажатие — один шаг в эту сторону:
     * задержка добавляется каналам, ОТ которых уходит звук (кто раньше пришёл, оттуда и слышно). Обратная стрелка
     * ровно отменяет нажатие; каналы, к которым звук идёт, не трогаются (у них добавка 0).
     * Возвращает, что поменялось (для подсказки), или пустую строку, если в этом режиме двигать некуда.
     */
    fun arrow(dx: Int, dz: Int): String {
        val quad = rearDelays()
        val used = if (quad) (0..3).toList() else listOf(0, 1)
        val mz = if (quad) dz else 0
        if (dx == 0 && mz == 0) return ""
        val pos = scenePos(); val x = pos[0] + dx * sceneStep; val z = pos[1] + mz * sceneStep
        val sx = intArrayOf(-1, 1, -1, 1); val sz = intArrayOf(1, 1, -1, -1)
        val raw = IntArray(4) { -(sx[it] * x + sz[it] * z) }
        val base = used.minOf { raw[it] }
        val names = arrayOf("ПЛ", "ПП", "ЗЛ", "ЗП")
        val diff = IntArray(4)
        for (i in used) { val v = (raw[i] - base) / 2; diff[i] = v - sceneOff[i]; sceneOff[i] = v }
        return used.filter { diff[it] != 0 }.groupBy { diff[it] }.entries.joinToString(" · ") { (d, l) ->
            l.joinToString(", ") { names[it] } + (if (d > 0) " +" else " −") + "${kotlin.math.abs(d)} сэмпл (" + String.format("%.3f", sampMs(kotlin.math.abs(d))) + " мс)" }
    }
    fun sceneReset() { sceneOff.fill(0); sceneShift = 0.0; sceneDepth = 0.0 }

    /** Задержки по положению головы: ближние динамики ждут дальних, чтобы звук пришёл одновременно. */
    /** Сдвинуть динамик угла i на схеме (x — поперёк, z — вдоль, метры). Все его динамики (мид, пищалка) едут вместе. */
    /** Сдвинуть один динамик (по id сайта). Центр канала (точка для лучей и подписи) — по его СЧ/НЧ-динамикам. */
    fun moveOne(id: Int, x: Double, z: Double) {
        val n = allSpk.indexOfFirst { it.id == id }; if (n < 0) return
        val s = allSpk[n]; allSpk[n] = s.at(x, z); spkMoved = true
        val i = arrayOf("FL", "FR", "RL", "RR").indexOf(s.ch); if (i < 0) return
        val on = allSpk.filter { it.ch == s.ch }; val mid = on.filter { it.type == "nch" }.ifEmpty { on }
        spk[i][0] = mid.map { it.x }.average(); spk[i][2] = mid.map { it.z }.average()
    }
    /** Динамики, которые в приложении стоят не так, как на сайте: id → (x, z). Их сайт подставит в свой расчёт задержек. */
    fun movedSpk(): List<Spk> = allSpk.filter { a -> a.id >= 0 && siteAll.firstOrNull { it.id == a.id }?.let { kotlin.math.abs(it.x - a.x) + kotlin.math.abs(it.z - a.z) > 1e-4 } == true }
    fun moveSpk(i: Int, x: Double, z: Double) {
        val key = arrayOf("FL", "FR", "RL", "RR")[i]; val dx = x - spk[i][0]; val dz = z - spk[i][2]
        spk[i][0] = x; spk[i][2] = z
        for (n in allSpk.indices) { val s = allSpk[n]; if (s.ch == key) allSpk[n] = s.at(s.x + dx, s.z + dz) }
        spkMoved = true
    }
    /** Вернуть динамики как на сайте. */
    fun resetSpk() { for (i in 0..3) for (k in 0..2) spk[i][k] = siteSpk[i][k]; if (siteAll.isNotEmpty()) { allSpk.clear(); allSpk.addAll(siteAll) }; spkMoved = false }
    fun headDelays() {
        // все 4 угла — от самого дальнего из четырёх, как сайт и чип (раньше без своих задержек тыла — только перед, а тыл = 0:
        // на «Сцене» у ЗЛ/ЗП при перемещении слушателя стояли нули). Звук тот же: в 2 каналах и в матрице «на провод Л/П» движок
        // берёт только разницу передних (общий сдвиг вычитается), тыл там своей задержки не получает
        val used = (0..3).filter { spkOk[it] }
        if (used.isEmpty()) return
        // саб на своём канале (добавлен и стоит на сайте) — тоже выравнивается: он обычно дальше всех, тогда задержки получают остальные
        val sb = allSpk.filter { it.ch == "SB" }.takeIf { subN > 0 }?.map { kotlin.math.sqrt((it.x - head[0]).pow(2) + (it.y - head[1]).pow(2) + (it.z - head[2]).pow(2)) }?.average()
        val far = maxOf(used.maxOf { dist(it) }, sb ?: 0.0); val c = sound()
        for (i in 0..3) corners[i].ms = if (i in used) ((far - dist(i)) / c * 1000.0 * 100).roundToLong() / 100.0 else 0.0
        if (sb != null) for (k in 0..1) subs[k].ms = ((far - sb) / c * 1000.0 * 100).roundToLong() / 100.0
        onHead?.invoke(this)   // затем сайт пересчитает своей логикой (типы динамиков, их АЧХ и направление) — с теми динамиками, что сдвинуты в приложении
    }
    @Transient var onHead: ((Params) -> Unit)? = null
    @Volatile var headBySite = false

    companion object {
        /** Подъём, который чип делает сам без запаса (дБ): 0 — только вырезы (см. CHIP_LIFT). Для замеров — переменная. */
        @JvmStatic @Volatile var chipLiftDb = 0.0
        /** Что входит в «звук машины» / «звук наушников» (ключи toJson). Сцена, каналы и всё, что знает про машину, сюда не входят — у наушников свои. */
        val PROF = listOf("nB", "userN", "pre", "aHead", "sLd", "aG", "eqLin", "eqDyn", "dqP", "dqA", "dqO", "tOn", "mP", "tone", "tSoft", "tSoftOn", "tLoud", "sLdA", "ldB", "dynH", "hKeep", "hMan",
            "dynA2", "bbOn", "bbHz", "bbDb", "bbW", "bbSm", "vB", "b32", "bassFx", "space", "ir", "ddc", "xf", "mono", "sHi", "wOn", "hfr", "hfrOn", "rvL", "rvLOn", "rvM", "rvMOn", "dess", "norm", "normT", "normD", "dynEng", "dynPart", "tEng", "bEng", "ldShare", "ldE", "dLA", "comp", "lim", "width", "midDb", "vcOn", "sceneOn",
            // стена «машина / наушники»: громкость DSP, импульс, всё наушниковое и бас вне сцены — у каждого режима своё
            "ogain", "bassHz", "sideRef", "hpEq", "hpEqN", "hpEqF", "aiD", "hpF", "hpR", "hpRot", "hpO", "hpD", "hpRoom", "hpC", "earOn", "earL", "earR")
        private const val KEY = "params_v1"
        /** Частоты полос: 31 — стандарт ISO (как Precise Volume); иначе ровно по октавам от 20 Гц до 20 кГц, «круглые» числа. */
        fun freqsN(n: Int): DoubleArray {
            if (n == 31) return ISO31
            return DoubleArray(n) { i -> val f = 20.0 * 1000.0.pow(i / (n - 1.0)); val m = 10.0.pow(kotlin.math.floor(kotlin.math.log10(f)) - 1); kotlin.math.round(f / m) * m }
        }
        fun interpLog(fx: DoubleArray, gx: DoubleArray, f: Double): Double {
            // длины могут на миг разойтись: число полос меняют в интерфейсе, а звуковой поток в этот момент читает кривую
            // (раньше — выход за край массива и обрыв звука); берём общую часть
            val n = minOf(fx.size, gx.size)
            if (n == 0) return 0.0
            if (f <= fx[0]) return gx[0]
            if (f >= fx[n - 1]) return gx[n - 1]
            for (i in 0 until n - 1) if (f >= fx[i] && f <= fx[i + 1]) {
                val a = ln(max(1e-3, fx[i])); val b = ln(max(1e-3, fx[i + 1])); val t = if (b - a < 1e-9) 0.0 else (ln(f) - a) / (b - a)
                return gx[i] + (gx[i + 1] - gx[i]) * t
            }
            return 0.0
        }
        fun load(ctx: Context): Params {
            val p = Params()
            val s = ctx.getSharedPreferences("cs", Context.MODE_PRIVATE).getString(KEY, null)
            if (s != null) runCatching { p.fromJson(JSONObject(s)) }
            return p
        }
        fun save(ctx: Context, p: Params) {
            // «не число» в массиве всплывает только в toString — тогда починить и сохранить (раньше — падение при каждом изменении)
            val s = runCatching { p.toJson().toString() }.getOrElse { p.repairNumbers(); p.toJson().toString() }
            ctx.getSharedPreferences("cs", Context.MODE_PRIVATE).edit().putString(KEY, s).apply()
        }
        fun db2lin(db: Double) = 10.0.pow(db / 20.0)
    }
}


/** Режим «Мягкий (как раньше)» — общая настройка приложения (не пресет и не снимок): хранится отдельно, поэтому «как было»
 *  у пресетов и снимки её не откатывают; одна на машину и наушники. */
/** Запас под усилитель магнитолы на большой громкости: громкость у верха — потолок лимитера плавно ниже (до −3,5 дБ на максимуме),
 *  её усилитель не хрипит. Можно выключить: на максимуме громче, но хрип усилителя — на совести его ручки. */
object AmpGuard {
    @Volatile var on = true
    fun load(ctx: android.content.Context) { on = ctx.getSharedPreferences("ui", 0).getBoolean("ampGuard", true) }
    fun set(ctx: android.content.Context, v: Boolean) { on = v; ctx.getSharedPreferences("ui", 0).edit().putBoolean("ampGuard", v).apply() }
}
object CeilMode {
    @Volatile var soft = false
    fun load(ctx: android.content.Context) { soft = ctx.getSharedPreferences("ui", 0).getString("ceil", "new") == "soft" }
    fun set(ctx: android.content.Context, on: Boolean) { soft = on; ctx.getSharedPreferences("ui", 0).edit().putString("ceil", if (on) "soft" else "new").apply() }
}
