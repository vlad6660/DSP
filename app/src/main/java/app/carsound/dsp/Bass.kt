package app.carsound

import org.json.JSONObject
import kotlin.math.*

/**
 * Бас-процессор: свой компрессор баса + инструменты, чтобы бас был мощным, но мягким и обволакивающим, а не гудел.
 * Звук делится на низ и всё остальное (Линквиц–Райли 24 дБ/окт — в сумме ровно, без провала на разделе).
 * С низом: защита от инфранизких, глубина (саб), объём, «против гула», бас в моно, компрессор баса, тепло (мягкая
 * сатурация — бас слышнее на небольших динамиках), мягкость (убирает «зубы» и призвуки), защита динамиков (потолок).
 */
/** Что «Бас» сделал на частоте: штрих от lo до hi (в режиме «вместо EQ» — кусок EQ, отданный «Басу»; «с пределом» — что урезал предел), total — итог с басом. */
class BassVis(val lo: Double, val hi: Double, val total: Double)

class BassFx {
    var on = false
    var fc = 90.0          // раздел: всё ниже — «бас», Гц
    var boost = 0.0        // объём баса, дБ
    var sub = 0.0          // глубина: полка на 45 Гц, дБ
    var subsonic = 25.0    // срез инфранизких, Гц (0 — выкл)
    var boomF = 120.0; var boomCut = 0.0; var boomQ = 1.2    // «против гула»: колокол вниз
    var smooth = 40.0      // мягкость, %: фильтр сверху низа — от 300 Гц до самого раздела
    var warm = 0.0         // тепло, %: мягкая сатурация низа
    var mono = true        // бас в моно (так звучит плотнее и не «гуляет» по салону)
    var cOn = true; var thr = -20.0; var ratio = 3.0; var atk = 30.0; var rel = 300.0; var knee = 10.0; var auto = true; var post = 0.0
    var ceil = -1.0        // потолок лимитера баса, дБ полной шкалы
    /** Лимитер баса — отдельный от компрессора баса: свой выключатель, потолок и отпускание. По умолчанию выкл. */
    var limOn = false; var limRel = 80.0
    /** Расширенный лимитер баса: атака (мс — как быстро поджимает; медленнее — удар бочки проходит целиком, редкий выброс берёт общий
     *  лимитер), удержание (мс — сколько держит сжатие после пика; ~30–35 мс = период 30 Гц, волна баса не «рвётся»), мягкость
     *  (0–100 % — колено до 12 дБ: начинает поджимать задолго до потолка, плавно), по средней громкости (вместо пиков — мягче,
     *  длинные 808 ровнее), пресет лимитера (пусто — своя настройка). По умолчанию — ровно как было. */
    var limAtk = 4.0; var limHold = 35.0; var limSoft = 0.0; var limRms = false; var limP = ""
    /** «Защита от просадки питания»: резкий удар баса (бочка, начало 808) не выше среднего баса больше чем на sagDb — на большой
     *  громкости. Слабое питание (магнитола, усилитель без своего провода) на резком ударе проседает и хрипит, а длинный ровный бас —
     *  нет: у него пики почти как средний уровень. Срезается только всплеск удара, ровный бас не трогается. */
    var sag = false; var sagDb = 6.0
    var preset = ""
    /** Учитывать эквалайзеры: бас-процессор добавляет подъём только до общего предела (EQ + бас ≤ cap), чтобы не было пиков. */
    var eqAware = true; var cap = 15.0
    /** Как сочетаться с эквалайзерами: max — «вместо»: по басу берётся большее из EQ и «Баса», не сумма (по умолчанию);
     *  cap — поверх, но не выше общего предела; add — просто поверх. */
    var eqMode = "max"
    /** Запас на входе под подъём кривой пресета, отданный «Басу» при сложении (Params.bassStack): звук пресета — как был. */
    var eqHead = 0.0
    /** Итоговые объём и глубина с учётом того, сколько бас уже подняли эквалайзеры (eqLow, дБ). */
    /** capV — действующий предел (Params.capNow(): с «Бас-бустером» — его, иначе свой cap). */
    fun eff(eqLow: Double, capV: Double = cap): Pair<Double, Double> {
        val want = max(0.0, boost) + max(0.0, sub); if (eqMode != "cap" || want <= 0.0) return boost to sub
        val avail = (capV - eqLow).coerceAtLeast(0.0); if (want <= avail) return boost to sub   // eqLow — Params.bassEqLow(): может быть и меньше 0
        val k = avail / want; return (if (boost > 0) boost * k else boost) to sub * k
    }
    /** Авто-громкость: возвращает ровно то, что компрессор срезает на обычном уровне баса в музыке (−12 дБ) —
     *  подъём баса остаётся целиком, сжимаются только всплески, тихий бас подтягивается. */
    fun makeup(): Double { if (!auto) return post
        val r = max(1.0, ratio); val d = -12.0 - thr; val k = max(0.0, knee)
        val red = when { 2 * d < -k -> 0.0; 2 * abs(d) <= k && k > 0 -> (1 - 1 / r) * (d + k / 2).pow(2) / (2 * k); else -> (1 - 1 / r) * d }
        return red.coerceIn(0.0, 12.0) }
    fun toJson(): JSONObject = JSONObject().put("on", on).put("fc", fc).put("boost", boost).put("sub", sub).put("ss", subsonic).put("bf", boomF).put("bc", boomCut).put("bq", boomQ)
        .put("sm", smooth).put("wm", warm).put("mono", mono).put("cOn", cOn).put("thr", thr).put("ratio", ratio).put("atk", atk).put("rel", rel).put("knee", knee).put("auto", auto).put("post", post).put("ceil", ceil).put("lOn", limOn).put("lRel", limRel).put("lAtk", limAtk).put("lHold", limHold).put("lSoft", limSoft).put("lRms", limRms).put("lP", limP).put("sag", sag).put("sagDb", sagDb).put("eqH", eqHead).put("pr", preset).put("eqA", eqAware).put("cap", cap).put("eqM", eqMode)
    fun fromJson(o: JSONObject) { on = o.optBoolean("on", on); fc = o.optDouble("fc", fc); boost = o.optDouble("boost", boost); sub = o.optDouble("sub", sub); subsonic = o.optDouble("ss", subsonic)
        boomF = o.optDouble("bf", boomF); boomCut = o.optDouble("bc", boomCut); boomQ = o.optDouble("bq", boomQ); smooth = o.optDouble("sm", smooth); warm = o.optDouble("wm", warm); mono = o.optBoolean("mono", mono)
        cOn = o.optBoolean("cOn", cOn); thr = o.optDouble("thr", thr); ratio = o.optDouble("ratio", ratio); atk = o.optDouble("atk", atk); rel = o.optDouble("rel", rel); knee = o.optDouble("knee", knee)
        auto = o.optBoolean("auto", auto); post = o.optDouble("post", post); ceil = o.optDouble("ceil", ceil); limOn = o.optBoolean("lOn", false); limRel = o.optDouble("lRel", limRel)
        limAtk = o.optDouble("lAtk", 4.0); limHold = o.optDouble("lHold", 35.0); limSoft = o.optDouble("lSoft", 0.0); limRms = o.optBoolean("lRms", false); limP = o.optString("lP", ""); sag = o.optBoolean("sag", false); sagDb = o.optDouble("sagDb", 6.0); eqHead = o.optDouble("eqH", 0.0).let { if (it.isNaN()) 6.0 else it.coerceIn(3.0, 12.0) }; preset = o.optString("pr", ""); eqAware = o.optBoolean("eqA", eqAware); cap = o.optDouble("cap", cap); eqMode = o.optString("eqM", eqMode) }
    fun copyTo(b: BassFx) = b.fromJson(toJson())
    /** Лимитер баса — к исходным значениям (пресеты на всю систему задают его целиком, без хвостов от ручной настройки). */
    fun limReset() { ceil = -1.0; limRel = 80.0; limAtk = 4.0; limHold = 35.0; limSoft = 0.0; limRms = false; limP = "" }
    /** Сколько «Бас» добавляет на частоте f, дБ (объём + глубина, с учётом раздела) — чтобы в режиме «вместо EQ» не складывать. */
    fun addAt(f: Double, eqLow: Double = 0.0, raw: Boolean = false): Double {
        if (!on) return 0.0; val (bst, sb) = if (raw) boost to sub else eff(eqLow); val fs = 48000.0
        val lp = Biquad().apply { pass(fs, fc.coerceIn(40.0, 250.0), 0.7071, false) }; val w = 10.0.pow(2 * lp.magDb(fs, f) / 20.0)   // доля низа (LR4)
        val sh = Biquad().apply { lowShelf(fs, 45.0, sb.coerceIn(0.0, 12.0)) }.magDb(fs, f)
        return (max(0.0, bst) + max(0.0, sh)) * w
    }
}

object BassPresets {
    class P(val id: String, val name: String, val about: String, val f: (BassFx) -> Unit)
    val list = listOf(
        P("soft", "☁️ Мягкий обволакивающий", "Мощный, но круглый и тёплый бас: без удара в уши, без гула. Обнимает салон, а не долбит.") { it.fc = 100.0; it.boost = 6.0; it.sub = 4.0; it.subsonic = 25.0; it.boomF = 125.0; it.boomCut = -4.0; it.boomQ = 1.0; it.smooth = 75.0; it.warm = 25.0; it.mono = true; it.cOn = true; it.thr = -22.0; it.ratio = 2.5; it.atk = 45.0; it.rel = 420.0; it.knee = 14.0; it.auto = true; it.ceil = -2.0 },
        P("deep", "🌊 Глубокий саб", "Упор в самый низ (30–60 Гц): давит, а не бубнит. Для электроники, трэпа, кино.") { it.fc = 80.0; it.boost = 4.0; it.sub = 8.0; it.subsonic = 22.0; it.boomF = 110.0; it.boomCut = -3.0; it.boomQ = 1.2; it.smooth = 65.0; it.warm = 10.0; it.mono = true; it.cOn = true; it.thr = -20.0; it.ratio = 3.0; it.atk = 35.0; it.rel = 320.0; it.knee = 10.0; it.auto = true; it.ceil = -2.0 },
        P("pump", "💪 Качалово", "Много баса во всю песню, плотно и ровно — для любителей покачать. Гул прибран, перегруз пойман.") { it.fc = 110.0; it.boost = 9.0; it.sub = 5.0; it.subsonic = 28.0; it.boomF = 140.0; it.boomCut = -2.5; it.boomQ = 1.2; it.smooth = 45.0; it.warm = 35.0; it.mono = true; it.cOn = true; it.thr = -18.0; it.ratio = 4.0; it.atk = 22.0; it.rel = 230.0; it.knee = 8.0; it.auto = true; it.ceil = -1.0 },
        P("spl", "🔥 Басс-заруб", "Максимум баса, жёсткая плотность, громко. Потолок защищает динамики — но слушай, не хрипит ли.") { it.fc = 120.0; it.boost = 12.0; it.sub = 6.0; it.subsonic = 30.0; it.boomF = 140.0; it.boomCut = 0.0; it.boomQ = 1.2; it.smooth = 25.0; it.warm = 50.0; it.mono = true; it.cOn = true; it.thr = -14.0; it.ratio = 6.0; it.atk = 10.0; it.rel = 160.0; it.knee = 6.0; it.auto = true; it.ceil = -0.5 },
        P("punch", "🥊 Плотный панч", "Удар бочки в грудь, быстрый и собранный, без тянучки. Для рока, хип-хопа, фанка.") { it.fc = 100.0; it.boost = 4.0; it.sub = 2.0; it.subsonic = 30.0; it.boomF = 160.0; it.boomCut = -3.0; it.boomQ = 1.5; it.smooth = 30.0; it.warm = 15.0; it.mono = true; it.cOn = true; it.thr = -16.0; it.ratio = 4.0; it.atk = 30.0; it.rel = 120.0; it.knee = 6.0; it.auto = true; it.ceil = -1.0 },
        P("sq", "🎻 Чистый SQ", "Бас как в записи, только ровнее: чуть глубже, без гула и без раскачки. Для живой музыки.") { it.fc = 80.0; it.boost = 2.0; it.sub = 2.0; it.subsonic = 20.0; it.boomF = 120.0; it.boomCut = -2.0; it.boomQ = 1.2; it.smooth = 50.0; it.warm = 0.0; it.mono = true; it.cOn = true; it.thr = -24.0; it.ratio = 2.0; it.atk = 35.0; it.rel = 320.0; it.knee = 12.0; it.auto = true; it.ceil = -1.0 },
        P("night", "🌙 Тихо, но с басом", "Для малой громкости: бас не пропадает, но и не будит соседей по трассе.") { it.fc = 120.0; it.boost = 6.0; it.sub = 3.0; it.subsonic = 28.0; it.boomF = 130.0; it.boomCut = -3.0; it.boomQ = 1.2; it.smooth = 60.0; it.warm = 30.0; it.mono = true; it.cOn = true; it.thr = -30.0; it.ratio = 4.0; it.atk = 15.0; it.rel = 300.0; it.knee = 10.0; it.auto = true; it.ceil = -1.0 },
        P("noboom", "🔇 Убрать гул", "Если бас гудит и бубнит (резонанс салона/двери): вырезает гул, оставляет глубину.") { it.fc = 100.0; it.boost = 0.0; it.sub = 1.0; it.subsonic = 30.0; it.boomF = 120.0; it.boomCut = -8.0; it.boomQ = 1.4; it.smooth = 60.0; it.warm = 0.0; it.mono = true; it.cOn = true; it.thr = -22.0; it.ratio = 3.0; it.atk = 30.0; it.rel = 300.0; it.knee = 10.0; it.auto = true; it.ceil = -1.0 })
    /** Пресеты от ИИ (✨): спокойнее заводских — бас добавляют умеренно, чтобы не упираться в лимитер; под систему подгоняются SystemFit.fitBass. */
    private fun c(b: BassFx, thr: Double, ratio: Double, atk: Double, rel: Double, knee: Double) { b.cOn = true; b.thr = thr; b.ratio = ratio; b.atk = atk; b.rel = rel; b.knee = knee; b.auto = true; b.mono = true; b.ceil = -1.0 }
    val ai = listOf(
        P("ai_clean", "✨ Чистый глубокий", "Глубина без гула и без раскачки: низ ниже 60 Гц чуть плотнее, середина баса ровная. Подходит почти ко всему.") { it.fc = 90.0; it.boost = 2.0; it.sub = 5.0; it.subsonic = 24.0; it.boomF = 120.0; it.boomCut = -2.0; it.boomQ = 1.2; it.smooth = 55.0; it.warm = 5.0; c(it, -18.0, 2.0, 40.0, 350.0, 14.0) },
        P("ai_kick", "✨ Упругий удар", "Бочка бьёт коротко и чётко, бас не тянется после удара. Гул на 180 Гц прибран.") { it.fc = 100.0; it.boost = 3.0; it.sub = 2.0; it.subsonic = 30.0; it.boomF = 180.0; it.boomCut = -3.0; it.boomQ = 1.4; it.smooth = 30.0; it.warm = 10.0; c(it, -14.0, 2.5, 25.0, 120.0, 8.0) },
        P("ai_warm", "✨ Тёплый объём", "Круглый, бархатный бас, заполняет салон. Немного «лампового» тепла, острых краёв нет.") { it.fc = 110.0; it.boost = 4.0; it.sub = 3.0; it.subsonic = 26.0; it.boomF = 140.0; it.boomCut = -2.5; it.boomQ = 1.2; it.smooth = 70.0; it.warm = 30.0; c(it, -20.0, 2.5, 40.0, 380.0, 14.0) },
        P("ai_doors", "✨ Двери без саба", "Для системы без сабвуфера: не гонит в двери то, что они не сыграют, а бас слышен за счёт обертонов. Динамики не хрипят.") { it.fc = 120.0; it.boost = 3.0; it.sub = 0.5; it.subsonic = 50.0; it.boomF = 150.0; it.boomCut = -3.0; it.boomQ = 1.3; it.smooth = 55.0; it.warm = 40.0; c(it, -18.0, 3.0, 30.0, 260.0, 10.0) },
        P("ai_trunk", "✨ Саб в багажнике", "Для саба сзади: глубина вперёд, гул короба/багажника прибран, бас собран и не отстаёт.") { it.fc = 80.0; it.boost = 2.0; it.sub = 6.0; it.subsonic = 25.0; it.boomF = 70.0; it.boomCut = -2.0; it.boomQ = 1.0; it.smooth = 60.0; it.warm = 10.0; c(it, -20.0, 3.0, 35.0, 320.0, 12.0) },
        P("ai_quiet", "✨ Бас на малой громкости", "Тихо — а бас на месте: тихий низ подтягивается, громкий не растёт.") { it.fc = 110.0; it.boost = 5.0; it.sub = 3.0; it.subsonic = 30.0; it.boomF = 130.0; it.boomCut = -2.0; it.boomQ = 1.2; it.smooth = 60.0; it.warm = 25.0; c(it, -30.0, 3.0, 20.0, 300.0, 12.0) })
    /** «✨ Под мою систему»: собирается из того, что стоит в машине (саб/без саба, саб на общем канале, размер динамиков). */
    const val SYS = "ai_sys"
    fun sysPreset(s: SystemFit.Sys): P = when {
        s.sub && s.subShared -> P(SYS, "✨ Под мою систему", "Саб делит канал магнитолы с другими динамиками — мощности на бас меньше: глубина есть, но без перегруза канала.") { it.fc = 90.0; it.boost = 1.5; it.sub = 3.5; it.subsonic = s.lowHz * 0.7; it.boomF = 110.0; it.boomCut = -2.0; it.boomQ = 1.2; it.smooth = 60.0; it.warm = 10.0; c(it, -22.0, 3.0, 35.0, 320.0, 12.0) }
        s.sub -> P(SYS, "✨ Под мою систему", "Есть сабвуфер: упор в глубину, гул прибран, бас собран.") { it.fc = 85.0; it.boost = 2.5; it.sub = 5.0; it.subsonic = s.lowHz * 0.7; it.boomF = 90.0; it.boomCut = -2.0; it.boomQ = 1.1; it.smooth = 55.0; it.warm = 10.0; c(it, -19.0, 2.5, 35.0, 320.0, 12.0) }
        else -> P(SYS, "✨ Под мою систему", "Саба нет: низ ниже того, что играют двери, не качается — бас слышен за счёт тепла и обертонов.") { it.fc = (s.lowHz * 2).coerceIn(100.0, 160.0); it.boost = if (s.lowHz >= 70) 2.0 else 3.0; it.sub = 0.0; it.subsonic = s.lowHz * 0.85; it.boomF = (s.lowHz * 2.5).coerceIn(130.0, 200.0); it.boomCut = -2.5; it.boomQ = 1.3; it.smooth = 55.0; it.warm = if (s.lowHz >= 70) 45.0 else 35.0; c(it, -18.0, 3.0, 30.0, 260.0, 10.0) } }
    val all get() = list + ai
    fun byId(id: String) = all.firstOrNull { it.id == id }
    /** «Поверх, с пределом» — у каждого пресета своё: floor — общий предел (эквалайзеры + «Бас») не ниже этого, room — на сколько ещё
     *  можно поднять бас эквалайзером поверх пресета, пока «Бас» не начнёт уступать. Голос и SQ — мало (бас не накрывает голос,
     *  гул салона не растёт), рок — средне (быстрая бочка без каши), бас и SPL — много (качать), двери без саба — мало (не сыграют). */
    class Stack(val floor: Double, val room: Double)
    private val STACK_BASS = mapOf("sq" to Stack(10.0, 2.0), "punch" to Stack(12.0, 3.0), "soft" to Stack(14.0, 3.0), "night" to Stack(12.0, 2.0),
        "deep" to Stack(16.0, 4.0), "pump" to Stack(18.0, 4.0), "spl" to Stack(22.0, 5.0), "noboom" to Stack(10.0, 2.0),
        "ai_clean" to Stack(12.0, 2.0), "ai_kick" to Stack(12.0, 3.0), "ai_warm" to Stack(14.0, 3.0), "ai_doors" to Stack(10.0, 2.0),
        "ai_trunk" to Stack(16.0, 4.0), "ai_quiet" to Stack(12.0, 2.0), "ai_sys" to Stack(14.0, 3.0))
    private val STACK_SET = mapOf(
        // голос, речь, живые инструменты: бас не накрывает голос
        "vocal" to Stack(8.0, 1.0), "talk" to Stack(8.0, 1.0), "acoustic" to Stack(10.0, 2.0), "jazz" to Stack(10.0, 2.0), "classic" to Stack(10.0, 2.0), "natural" to Stack(10.0, 2.0),
        // тяжёлое и быстрое: бочка без каши; резкие удары — меньше запаса (просадка питания на ударе)
        "heavy" to Stack(12.0, 2.0), "metal" to Stack(12.0, 2.0), "hits" to Stack(12.0, 2.0), "punk" to Stack(12.0, 2.0),
        // тихо: Loudness и так добавляет низ
        "night" to Stack(12.0, 2.0), "quiet" to Stack(12.0, 2.0), "openquiet" to Stack(12.0, 2.0),
        "spl" to Stack(24.0, 6.0),
        // «Максимальные»
        "ai_maxsoft" to Stack(16.0, 4.0), "ai_maxsub" to Stack(18.0, 5.0), "ai_max808" to Stack(18.0, 4.0), "ai_maxdoors" to Stack(12.0, 2.0),
        "ai_maxrock" to Stack(14.0, 3.0), "ai_maxall" to Stack(18.0, 4.0), "ai_maxspl" to Stack(22.0, 6.0),
        // треки «в ноль»: бас уже у потолка, лишний подъём только сплющивает удар и сажает питание
        "ai_hotbass" to Stack(18.0, 3.0))
    /** Предел пресета: один пресет — его собственный (если задан), иначе по пресету «Баса»; набор — самый басовый из частей и «Баса». */
    fun stackOf(set: String, bassId: String): Stack { val ids = set.split("+").filter { it.isNotEmpty() }; val byBass = STACK_BASS[bassId] ?: Stack(15.0, 3.0)
        if (ids.size == 1) STACK_SET[ids[0]]?.let { return it }
        // часть набора без своего значения — по её пресету «Баса» (у «Бас» + «Рок» «Бас» в наборе от «Рока», а предел — от «Баса»)
        val all = ids.mapNotNull { id -> STACK_SET[id] ?: MasterPresets.list.firstOrNull { it.id == id }?.bass?.let { STACK_BASS[it] } } + byBass
        return Stack(all.maxOf { it.floor }, all.maxOf { it.room }) }
    fun apply(b: BassFx, id: String) { byId(id)?.let { it.f(b); b.preset = id; b.on = true; b.eqHead = 0.0 } }
    fun applyP(b: BassFx, q: P) { q.f(b); b.preset = q.id; b.on = true; b.eqHead = 0.0 }
}

/** Обработка баса (стерео, на месте). */
/** Пресеты лимитера баса: потолок, атака, удержание, отпускание, мягкость, датчик. */
object BassLimPresets {
    class P(val id: String, val name: String, val about: String, val ceil: Double, val atk: Double, val hold: Double, val rel: Double, val soft: Double, val rms: Boolean)
    val list = listOf(
        P("guard", "🛡 Защита саба", "Ловит только опасные пики баса: удар почти целиком, саб и усилитель не перегружаются.", -2.0, 2.0, 35.0, 120.0, 20.0, false),
        P("soft", "☁️ Мягкий", "Поджимает плавно, задолго до потолка: бас круглый и обволакивающий, «щелчка» лимитера не слышно.", -2.5, 8.0, 40.0, 250.0, 80.0, false),
        P("punch", "🥊 Удар целиком", "Атака бочки проходит (медленная атака), сразу после неё бас поджат: удар в грудь есть, гула после — нет.", -1.5, 12.0, 15.0, 70.0, 30.0, false),
        P("rock", "🎸 Рок и метал", "Быстрые бочки и бас-гитара не сливаются в гул: короткое удержание, быстрое отпускание, мягкое колено.", -1.5, 4.0, 20.0, 80.0, 40.0, false),
        P("dense", "🧱 Плотно (808)", "Длинные 808 и басовые ноты — ровной стеной: по средней громкости, медленное отпускание, бас не «дышит».", -2.0, 6.0, 50.0, 300.0, 50.0, true),
        P("loud", "🔥 Громко", "Бас у самого потолка: быстрая атака, короткое отпускание, без мягкости. Слушай, не хрипит ли.", -0.5, 1.0, 30.0, 50.0, 0.0, false),
        P("night", "🌙 Ночь", "Бас не выстрелит громко: низкий потолок, мягко и ровно.", -8.0, 2.0, 50.0, 300.0, 60.0, true))
    fun byId(id: String) = list.firstOrNull { it.id == id }
    fun apply(b: BassFx, id: String) { val q = byId(id) ?: return; b.limOn = true; b.ceil = q.ceil; b.limAtk = q.atk; b.limHold = q.hold; b.limRel = q.rel; b.limSoft = q.soft; b.limRms = q.rms; b.limP = q.id }
    /** Какой пресет сейчас стоит (сравнение по значениям; пусто — своя настройка). */
    fun match(b: BassFx): String = list.firstOrNull { q -> b.limOn && kotlin.math.abs(b.ceil - q.ceil) < 0.01 && kotlin.math.abs(b.limAtk - q.atk) < 0.01 && kotlin.math.abs(b.limHold - q.hold) < 0.01 &&
        kotlin.math.abs(b.limRel - q.rel) < 0.01 && kotlin.math.abs(b.limSoft - q.soft) < 0.01 && b.limRms == q.rms }?.id ?: ""
}
/** Пресеты мягкости баса: мягкость (фильтр сверху низа), тепло (сатурация), вырез гула, бас без саба. */
object BassSoftPresets {
    class P(val id: String, val name: String, val about: String, val smooth: Double, val warm: Double, val boomCut: Double, val boomF: Double, val boomQ: Double, val vb: Double)
    val list = listOf(
        P("velvet", "🧸 Бархат", "Самый мягкий: ни «зубов», ни гула, лёгкое тепло. Бас обволакивает салон, а не долбит.", 85.0, 30.0, -3.0, 120.0, 1.2, 0.0),
        P("round", "🟠 Круглый тёплый", "Бас круглее и слышнее на дверных динамиках: больше тепла, мягкий верх баса.", 65.0, 55.0, -2.0, 130.0, 1.2, 0.0),
        P("tube", "📻 Ламповый", "Много тепла (мягкая сатурация): жирный «ламповый» бас. Лучше всего на тихой и средней громкости.", 70.0, 75.0, -1.5, 140.0, 1.4, 0.0),
        P("clean", "🔹 Чистый, без гула", "Мягкость средняя, без сатурации, гул салона вырезан глубже: бас чёткий, без «бубнения».", 50.0, 0.0, -5.0, 110.0, 1.0, 0.0),
        P("tight", "🥊 Собранный", "Мягкости немного — бочка и бас быстрые и чёткие, гул чуть прибран. Для метала и панка.", 25.0, 15.0, -2.5, 140.0, 1.4, 0.0),
        P("nosub", "🔊 Без саба", "Для машин без саба: тепло и гармоники низа (как MaxxBass) — басовая линия слышна на дверях.", 60.0, 40.0, -2.0, 130.0, 1.2, 0.45))
    fun byId(id: String) = list.firstOrNull { it.id == id }
    fun apply(b: BassFx, p: Params, id: String) { val q = byId(id) ?: return
        b.smooth = q.smooth; b.warm = q.warm; b.boomCut = q.boomCut; b.boomF = q.boomF; b.boomQ = q.boomQ; p.vBass = q.vb }
    fun match(b: BassFx, p: Params): String = list.firstOrNull { q -> kotlin.math.abs(b.smooth - q.smooth) < 0.01 && kotlin.math.abs(b.warm - q.warm) < 0.01 && kotlin.math.abs(b.boomCut - q.boomCut) < 0.01 &&
        kotlin.math.abs(b.boomF - q.boomF) < 0.01 && kotlin.math.abs(b.boomQ - q.boomQ) < 0.01 && kotlin.math.abs(p.vBass - q.vb) < 0.01 }?.id ?: ""
}
class BassProc(private val fs: Double) {
    private val lp = Array(2) { Array(2) { Biquad() } }; private val hp = Array(2) { Array(2) { Biquad() } }
    private val ss = Array(2) { Array(2) { Biquad() } }; private val subS = Array(2) { Biquad() }; private val boom = Array(2) { Biquad() }; private val sm = Array(2) { Biquad() }
    private var on = false; private var g = 1.0; private var thr = -20.0; private var ratio = 3.0; private var knee = 10.0; private var pg = 1.0; private var cOn = true
    private var aC = 0.0; private var rC = 0.0; private var gr = 0.0; private var env = 0.0; private val envK = exp(-1.0 / (0.010 * fs))
    /** Пауза на входе обработки (ставит Processor) — сжатие баса держится, новый трек не стартует «без компрессора». */
    @Volatile var pause = false
    /** Защита от просадки: насколько она сейчас работает (0…1, от громкости — ставит Processor каждый блок). */
    @Volatile var sagAmt = 0.0
    private var sagOn = false; private var sagLin = 2.0; private var sEnv = 0.0; private val sK = exp(-1.0 / (0.3 * fs))
    private var warm = 0.0; private var drive = 1.0; private var mono = true; private var ceilLin = 0.0; private var lg = 1.0; private var wEnv = 0.0; private val wRel = exp(-1.0 / (0.06 * fs)); private var lHold = 1.0; private var lHc = 0; private var lAtk = exp(-1.0 / (0.004 * fs)); private var lHoldN = (0.035 * fs).toInt()
    // просмотр вперёд 3 мс: обработанный звук (низ и верх вместе — без сдвига фаз на разделе) идёт с задержкой, датчик лимитера — без неё
    private val dN = max(1, (0.003 * fs).toInt()); private val dH0 = FloatArray(dN); private val dH1 = FloatArray(dN); private val dB0 = DoubleArray(dN); private val dB1 = DoubleArray(dN); private var dW = 0
    /** Задержка обработанного звука, отсчётов (просмотр вперёд лимитера баса). */
    val latency get() = dN
    private var lKnee = 0.0; private var lKneeLin = 1.0; private var lRms = false; private var lEnv = 0.0; private val lEnvK = exp(-1.0 / (0.010 * fs)); private var ceilDb = -1.0; private var lRel = exp(-1.0 / (0.080 * fs))
    private var ssOn = false; private var key = ""; private var mixS = 0.0
    @Volatile var red = 0.0; @Volatile var cut = 0.0
    /** Поправка потолка лимитера баса, дБ: «Бас» стоит ДО возврата запаса — то, что после него возвращается (Processor ставит
     *  −возврат), иначе бас на выходе был выше обещанного потолка (замер: «Ночь» −8 дБ → −7,2 дБ, «Защита саба» −2 → −1,5). */
    @Volatile var ceilAdjDb = 0.0
    private var ceilBase = Double.NaN; private var adjNow = Double.NaN
    /** Для графиков: уровень на датчике компрессора баса и лимитера баса за блок, дБ (−120 — нет). */
    @Volatile var inDb = -120.0; @Volatile var limInDb = -120.0
    val active get() = on || mixS > 1e-4
    /** Очистить линию просмотра вперёд: после паузы в работе (бас был выключен, смена режима) в ней лежит старый звук — он бы щёлкнул при включении. */
    fun flush() { dH0.fill(0f); dH1.fill(0f); dB0.fill(0.0); dB1.fill(0.0); dW = 0; lg = 1.0; lHold = 1.0; lHc = 0; lEnv = 0.0; warmN = dN }
    private var warmN = 0
    fun set(b: BassFx, eqLow: Double = 0.0, capV: Double = b.cap) {
        if (b.on && !on && mixS <= 1e-4) flush()
        on = b.on; val (bst, sb) = b.eff(eqLow, capV)
        val k = "${b.fc}|$sb|${b.subsonic}|${b.boomF}|${b.boomCut}|${b.boomQ}|${b.smooth}"
        if (k != key) { key = k; val fc = b.fc.coerceIn(40.0, 250.0)
            for (c in 0..1) { for (j in 0..1) { lp[c][j].pass(fs, fc, 0.7071, false); hp[c][j].pass(fs, fc, 0.7071, true) }
                ssOn = b.subsonic >= 10; if (ssOn) for (j in 0..1) ss[c][j].pass(fs, b.subsonic.coerceIn(10.0, 45.0), 0.7071, true)
                subS[c].lowShelf(fs, 45.0, sb.coerceIn(0.0, 12.0))
                boom[c].peaking(fs, b.boomF.coerceIn(60.0, 250.0), b.boomQ.coerceIn(0.4, 4.0), b.boomCut.coerceIn(-15.0, 0.0))
                // мягкость: 0 % — низ без доп. фильтра (300 Гц), 100 % — фильтр у самого раздела: ни «зубов», ни призвуков
                val f = 300.0 - b.smooth.coerceIn(0.0, 100.0) / 100.0 * (300.0 - max(60.0, fc * 1.15)); sm[c].pass(fs, f, 0.6, false) } }
        g = 10.0.pow(bst.coerceIn(-12.0, 15.0) / 20.0)
        cOn = b.cOn; thr = b.thr; ratio = max(1.0, b.ratio); knee = max(0.0, b.knee); pg = 10.0.pow(b.makeup() / 20.0)
        aC = exp(-1.0 / (max(1.0, b.atk) * 1e-3 * fs)); rC = exp(-1.0 / (max(20.0, b.rel) * 1e-3 * fs))
        warm = b.warm.coerceIn(0.0, 100.0) / 100.0; drive = 1.0 + warm * 1.5;   // теплота — лёгкие гармоники, не перегруз (было ×3: на громком басе 15 % искажений)
        mono = b.mono
        // лимитер баса — отдельный блок со своим выключателем (не зависит от компрессора баса)
        ceilBase = if (b.limOn) (if (b.ceil < -0.05) b.ceil else -1.0).coerceIn(-18.0, 0.0) else Double.NaN; adjNow = Double.NaN
        ceilLin = if (b.limOn) 10.0.pow((ceilBase + ceilAdjDb) / 20.0) else 0.0
        lRel = exp(-1.0 / (b.limRel.coerceIn(20.0, 500.0) * 1e-3 * fs))
        // «атака» — за сколько сжатие доходит почти до конца (≈95 %, постоянная — треть атаки); с просмотром вперёд 3 мс быстрая атака
        // успевает до пика — потолок держится и на первом периоде удара; медленная — удар проходит, дальше бас поджат
        lAtk = exp(-1.0 / (b.limAtk.coerceIn(0.5, 30.0) / 3.0 * 1e-3 * fs)); lHoldN = (b.limHold.coerceIn(0.0, 100.0) * 1e-3 * fs).toInt()
        lKnee = b.limSoft.coerceIn(0.0, 100.0) / 100.0 * 12.0; lKneeLin = 10.0.pow(-lKnee / 40.0); lRms = b.limRms; ceilDb = 20 * log10(max(ceilLin, 1e-9))
        sagOn = b.on && b.sag; sagLin = 10.0.pow(b.sagDb.coerceIn(3.0, 12.0) / 20.0)
    }
    private fun curve(x: Double): Double { val d = x - thr
        return when { 2 * d < -knee -> 0.0; 2 * abs(d) <= knee && knee > 0 -> (1 / ratio - 1) * (d + knee / 2).pow(2) / (2 * knee); else -> (1 / ratio - 1) * d } }
    /** lowOut != null — раздельно: в buf остаётся всё, кроме баса (его сжимает общий компрессор), бас — в lowOut
     *  (его сжимает только свой компрессор); после общего компрессора их складывают. Два компрессора не работают на одних частотах. */
    fun process(buf: FloatArray, n: Int, lowOut: FloatArray? = null) {
        var mx = 0.0; var mc = 0.0; var i = 0; val tn = tanh(drive); var eMx = 0.0; var pMx = 0.0
        while (i < n * 2) {
            // после очистки линия ещё пустая: переход начинается, когда в ней уже настоящий звук (иначе ступенька = щелчок)
            if (warmN > 0) warmN -= 1 else mixS += ((if (on) 1.0 else 0.0) - mixS) * 0.002
            val x0 = buf[i].toDouble(); val x1 = buf[i + 1].toDouble()
            var lo0 = lp[0][1].process(lp[0][0].process(x0)); var lo1 = lp[1][1].process(lp[1][0].process(x1))
            val hi0 = hp[0][1].process(hp[0][0].process(x0)); val hi1 = hp[1][1].process(hp[1][0].process(x1))
            // ровная сумма (низ + верх LR4) — этим же путём идёт звук и при выключенном басе, поэтому включение без щелчка
            var b0 = lo0; var b1 = lo1
            if (mono) { val m = 0.5 * (b0 + b1); b0 = m; b1 = m }
            if (ssOn) { b0 = ss[0][1].process(ss[0][0].process(b0)); b1 = ss[1][1].process(ss[1][0].process(b1)) }
            // датчик компрессора — по басу САМОЙ МУЗЫКИ (до подъёма): сжимаются её всплески, а не наш подъём
            val lvIn = max(abs(b0), abs(b1))
            b0 = boom[0].process(subS[0].process(b0)) * g; b1 = boom[1].process(subS[1].process(b1)) * g
            if (cOn) {
                val lv = lvIn; env = envK * env + (1 - envK) * lv * lv; if (env > eMx) eMx = env
                val dbIn = 10 * log10(env * 2 + 1e-12); val tgt = curve(dbIn)
                gr = if (tgt < gr) aC * gr + (1 - aC) * tgt else if (pause) gr else   /* пауза между треками — сжатие баса держится */ rC * gr + (1 - rC) * tgt
                val gl = 10.0.pow(gr / 20.0) * pg; b0 *= gl; b1 *= gl; if (-gr > mx) mx = -gr
            }
            // теплота — от уровня НЕ зависит: волна нормируется по своей огибающей, скругляется и возвращается к прежнему уровню.
            // Раньше после подъёма +9 дБ бас уходил выше 1 и tanh его «давил» — громкий бас хрипел (до 15 % искажений)
            if (warm > 0.001) { val pkb = max(abs(b0), abs(b1)); wEnv = if (pkb > wEnv) pkb else wEnv * wRel + pkb * (1 - wRel); val e = max(wEnv, 1e-6); val w = warm * 0.4
                b0 = (1 - w) * b0 + w * e * tanh(drive * b0 / e) / tn; b1 = (1 - w) * b1 + w * e * tanh(drive * b1 / e) / tn }
            b0 = sm[0].process(b0); b1 = sm[1].process(b1)
            // линия просмотра вперёд: датчик видит бас сейчас, а звучит он (вместе с верхом) через dN отсчётов
            val r0 = dB0[dW]; val r1 = dB1[dW]; val rh0 = dH0[dW]; val rh1 = dH1[dW]; dB0[dW] = b0; dB1[dW] = b1; dH0[dW] = hi0.toFloat(); dH1[dW] = hi1.toFloat(); dW = if (dW + 1 >= dN) 0 else dW + 1
            if (ceilLin > 0 && ceilAdjDb != adjNow) { adjNow = ceilAdjDb; ceilLin = 10.0.pow((ceilBase + adjNow).coerceIn(-30.0, 0.0) / 20.0); ceilDb = 20 * log10(max(ceilLin, 1e-9)) }
            val sg = sagOn && sagAmt > 0.01
            // средний бас — честное среднее за ~0,3 с (в обе стороны одинаково): бочка раз в полсекунды его не «догоняет», а ровный бас
            // после паузы входит мягко, но быстро (≈0,15 с) — питание успевает
            if (sg) { val pq = max(abs(b0), abs(b1)); sEnv = sK * sEnv + (1 - sK) * pq * pq }
            if (ceilLin > 0 || sg) { val pk0 = max(abs(b0), abs(b1))
                // датчик: пики — или средний уровень за ~10 мс (в пересчёте на пик синуса): мягче, длинные ноты ровнее
                val pk = if (lRms) { lEnv = lEnvK * lEnv + (1 - lEnvK) * pk0 * pk0; sqrt(2 * lEnv) } else pk0; if (pk > pMx) pMx = pk
                // мягкость — колено до 12 дБ: поджимает уже на подходе к потолку, плавно; выше колена — ровно до потолка
                var need = if (ceilLin <= 0) 1.0 else if (pk <= ceilLin * lKneeLin) 1.0 else if (lKnee < 0.01) ceilLin / pk else {
                    val over = 20 * log10(pk) - ceilDb; val red = if (2 * over <= lKnee) (over + lKnee / 2).pow(2) / (2 * lKnee) else over
                    10.0.pow(-red / 20.0) }
                // защита от просадки: всплеск удара — не выше среднего баса (≈0,3 с, в пересчёте на пик синуса) больше чем на sagDb;
                // только громкий бас (от −20 дБFS), не больше 6 дБ, по громкости — плавно (sagAmt)
                if (sg && pk0 > 0.1) { val cc = sqrt(2 * sEnv) * sagLin; if (pk0 > cc) { val ns = max(cc / pk0, 0.5); need = min(need, 1 - sagAmt * (1 - ns)) }
                }
                // без просмотра вперёд мгновенное усиление рвало бы волну баса (хрип). Поэтому — огибающая с удержанием (по умолчанию на период 30 Гц)
                // и плавным спуском за «атаку»: усиление меняется медленнее волны. Редкий выброс сверху добирает общий лимитер с просмотром вперёд
                if (need < lHold) { lHold = need; lHc = lHoldN } else if (lHc > 0) lHc -= 1 else lHold = lRel * lHold + (1 - lRel) * 1.0
                lg = if (lHold < lg) lAtk * lg + (1 - lAtk) * lHold else lHold; lg = min(lg, 1.0); val cdb = -20 * log10(lg); if (cdb > mc) mc = cdb } else lg = 1.0
            b0 = r0 * lg; b1 = r1 * lg
            // вкл/выкл — плавный переход между исходным звуком и обработанным (без щелчка)
            val k = mixS
            if (lowOut != null) { buf[i] = (x0 * (1 - k) + rh0 * k).toFloat(); buf[i + 1] = (x1 * (1 - k) + rh1 * k).toFloat(); lowOut[i] = (b0 * k).toFloat(); lowOut[i + 1] = (b1 * k).toFloat() }
            else { buf[i] = (x0 * (1 - k) + (rh0 + b0) * k).toFloat(); buf[i + 1] = (x1 * (1 - k) + (rh1 + b1) * k).toFloat() }
            i += 2
        }
        red = if (on && cOn) mx else 0.0; cut = if (on) mc else 0.0
        inDb = if (on && cOn && eMx > 1e-12) 10 * log10(eMx * 2) else -120.0; limInDb = if (on && ceilLin > 0 && pMx > 1e-6) 20 * log10(pMx) else -120.0
    }
}
