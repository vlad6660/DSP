package app.carsound

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong

// Компрессор и лимитер: параметры и их пресеты; пресеты динамики канала.

class Comp(var on: Boolean = false, var thr: Double = -18.0, var ratio: Double = 3.0, var atk: Double = 12.0, var rel: Double = 180.0, var knee: Double = 6.0, var post: Double = 3.0) {
    var mix = 1.0            // параллельное сжатие: 1 — только сжатый звук, 0,5 — пополам с исходным (плотно, но атака живая)
    var scHp = 0.0           // фильтр детектора, Гц: бас ниже этой частоты не «качает» всю песню (0 — выкл)
    var rms = false          // детектор по средней громкости (как слышит ухо), а не по пикам
    var auto = false         // компенсация громкости считается сама из порога и степени
    var mb = false           // 3 полосы (низ / середина / верх): каждая сжимается отдельно
    var style = ""; var place = ""    // выбранные пресеты «музыка» и «где слушаю» (пусто — своя настройка)
    /** «По громкости песни» (пресеты компрессора): порог — на adaptOff дБ выше средней громкости самой песни (медленно, за секунды),
     *  а не одно число на все записи. Раньше порог −20 дБ на громких записях (−10 дБ) сжимал всё время на 6–8 дБ — звук плоский,
     *  «пережат», а на тихих (−22 дБ) почти не работал. Теперь сжимаются пики над песней — на любой записи одинаково. Компенсация
     *  (если «авто») считается от этого порога. Свои настройки компрессора (не пресет) — как раньше, одним порогом. */
    var adapt = false; var adaptOff = 4.0
    /** Порог для компрессора Android: у эффекта Android своего «по громкости песни» нет — по средней громкости, которую меряет
     *  движок (петля Shizuku), а без неё — на 8 дБ выше базового (под обычную современную запись). Шаг 1 дБ — эффект Android
     *  не перенастраивается на каждую мелочь. Не «по песне» — как раньше, базовый. */
    fun thrNow(): Double { if (!adapt) return thr
        val pr = Procs.progDb; val fresh = pr > -90.0 && System.currentTimeMillis() - Procs.progT < 10_000
        val t = if (fresh) pr + adaptOff else thr + 8.0; return Math.round(t.coerceIn(thr - 6.0, thr + 16.0)).toDouble() }
    /** Компенсация при пороге t (авто — от него, как у движка). */
    fun makeupAt(t: Double) = if (auto) (0.5 * (-t) * (1 - 1 / maxOf(1.0, ratio))).coerceIn(0.0, 12.0) else post
    fun putX(o: JSONObject): JSONObject = o.put("mix", mix).put("scHp", scHp).put("rms", rms).put("auto", auto).put("mb", mb).put("style", style).put("place", place).put("adapt", adapt).put("aOff", adaptOff)
    fun getX(o: JSONObject) { mix = o.optDouble("mix", 1.0); scHp = o.optDouble("scHp", 0.0); rms = o.optBoolean("rms", false); auto = o.optBoolean("auto", false); mb = o.optBoolean("mb", false); style = o.optString("style", ""); place = o.optString("place", "")
        adapt = o.optBoolean("adapt", false); adaptOff = o.optDouble("aOff", 4.0).let { if (it.isFinite()) it.coerceIn(-6.0, 12.0) else 4.0 } }
    fun copyTo(c: Comp) { c.on = on; c.thr = thr; c.ratio = ratio; c.atk = atk; c.rel = rel; c.knee = knee; c.post = post; c.mix = mix; c.scHp = scHp; c.rms = rms; c.auto = auto; c.mb = mb; c.style = style; c.place = place; c.adapt = adapt; c.adaptOff = adaptOff }
    /** Итоговая компенсация громкости, дБ. Авто: половина того, что компрессор снимает с самого громкого места. */
    fun makeup() = if (auto) (0.5 * (-thr) * (1 - 1 / maxOf(1.0, ratio))).coerceIn(0.0, 12.0) else post
    /** Стили и места, где компрессор пресета — «только пики над песней» (см. [adapt]). */
    private val ADAPT_MUSIC = setOf("uni", "rock", "pop", "jazz"); private val ADAPT_PLACE = setOf("city", "quiet", "hp")
    /** Пресет: характер — от музыки, глубина — от места, где слушаешь. */
    fun preset(st: String, pl: String) {
        val m = CompPresets.music.firstOrNull { it.id == st } ?: CompPresets.music[0]; val w = CompPresets.places.firstOrNull { it.id == pl } ?: CompPresets.places[1]
        on = true; style = m.id; place = w.id; auto = true
        thr = (m.thr + w.thr).coerceIn(-40.0, 0.0); ratio = (1 + (m.ratio - 1) * w.ratio).coerceIn(1.0, 10.0); atk = m.atk; rel = m.rel * w.rel; knee = m.knee
        mix = (m.mix * w.mix).coerceIn(0.2, 1.0); scHp = m.scHp; rms = m.rms; mb = m.mb; post = makeup()
        // только пики над песней: в городе — на 4 дБ выше её средней громкости; тихо — выше (сжатия меньше), трасса и ночь — ниже
        // (там и задумано ровнее); речь и рок/бас-стили — чуть ниже, джаз — мягко (у него и степень 1,6 пополам с исходным)
        // 3 полосы (электро, рэп) — как раньше, одним порогом: там сжатие полос — часть звука (ровный 808, плотная бочка), а голос
        // держится компенсацией; «по песне» у них голос уходил под бас (проверено на записях)
        // Речь, «Трасса» и «Ночь» — их смысл как раз выровнять громкость (тихое слышно, громкое не выстреливает) —
        // одним порогом, как раньше
        adapt = !m.mb && m.id in ADAPT_MUSIC && w.id in ADAPT_PLACE; adaptOff = (4.0 + 0.5 * w.thr + 0.5 * (m.thr + 18.0) - (if (m.id == "jazz") 2.5 else 0.0)).coerceIn(-3.0, 8.0)   // джаз: степень 1,6 пополам с исходным — порог ниже, иначе почти не работает
    }
}
object CompPresets {
    class Music(val id: String, val name: String, val thr: Double, val ratio: Double, val atk: Double, val rel: Double, val knee: Double, val mix: Double, val scHp: Double, val rms: Boolean, val mb: Boolean, val about: String)
    class Place(val id: String, val name: String, val thr: Double, val ratio: Double, val rel: Double, val mix: Double, val about: String)
    val music = listOf(
        Music("uni", "Универсал", -18.0, 2.5, 15.0, 200.0, 8.0, 1.0, 80.0, true, false, "Любая музыка: слегка выравнивает громкость, бас не качает."),
        Music("rock", "Рок / метал", -20.0, 3.0, 20.0, 150.0, 6.0, 1.0, 100.0, true, false, "Плотные гитары, удар барабанов остаётся — атака 20 мс пропускает щелчок."),
        Music("pop", "Поп", -18.0, 2.5, 12.0, 180.0, 8.0, 1.0, 80.0, true, false, "Голос ровно впереди, мягкое колено."),
        Music("edm", "Электроника / бас", -20.0, 3.0, 25.0, 120.0, 6.0, 1.0, 0.0, false, true, "3 полосы: бочка сжимается сама и не «проваливает» синты и верх."),
        Music("rap", "Рэп / хип-хоп", -20.0, 3.5, 30.0, 160.0, 6.0, 1.0, 0.0, false, true, "3 полосы: тяжёлый низ держится отдельно, голос не тонет под басом."),
        Music("jazz", "Джаз / классика", -24.0, 1.6, 30.0, 400.0, 12.0, 0.6, 60.0, true, false, "Очень мягко и пополам с исходным: тихие места слышнее, динамика живая."),
        Music("talk", "Речь / подкасты", -24.0, 4.0, 5.0, 250.0, 8.0, 1.0, 120.0, true, false, "Голос одной громкости — тихий собеседник не теряется."))
    val places = listOf(
        Place("quiet", "Тихо (стоянка, дом)", 4.0, 0.7, 1.2, 0.85, "Шума нет — сжатие слабее, динамика почти вся."),
        Place("city", "Город", 0.0, 1.0, 1.0, 1.0, "Обычный шум салона."),
        Place("road", "Трасса (шумно)", -6.0, 1.3, 0.9, 1.0, "Шум дороги глушит тихие места — они поднимаются сильнее."),
        Place("night", "Ночь (тихо и ровно)", -10.0, 1.6, 1.3, 1.0, "Слушаешь тихо: громкие места не подпрыгивают, тихие слышно."),
        Place("hp", "Наушники", 3.0, 0.8, 1.1, 0.7, "В наушниках шума нет и слышно всё — мягко и с долей исходного."))
}
class Lim(var on: Boolean = true, var ceil: Double = -1.0, var rel: Double = 60.0, var look: Double = 5.0) {
    var drive = 0.0          // усиление перед лимитером, дБ («максимайзер»: громче без перегруза)
    var hold = 0.0           // удержание, мс: усиление не возвращается сразу — бас не «дрожит»
    var soft = 0.0           // мягкое ограничение 0…1: короткие пики скругляются (теплее и громче), а не давятся
    var preset = ""
    var tp = true            // контроль пиков между сэмплами (True Peak)
    var bassFirst = true     // сначала — лимитер низа: пик от баса убирается убавлением только баса, голос и гитары не «качаются»
    /** «Не упираться в потолок»: если лимитер начинает резать постоянно (а не только редкие пики), вход плавно убавляется —
     *  звук остаётся живым, лимитер снова ловит только пики. Выключишь — можно сознательно упереться в потолок (максимайзер). */
    var guard = true
    /** Мягкое ограничение пиков — выключатель (значение «мягкости» при выключении сохраняется). */
    var softOn = true
    /** «Бас главный» (басовые пресеты): если лимитер низа убавляет бас постоянно, «Не упираться в потолок» немного убавляет весь
     *  звук — у баса появляется место (остальное чуть тише). Без него бас при нехватке места уступает только сам и не ниже оригинала. */
    var bassPri = false
    fun putX(o: JSONObject): JSONObject = o.put("softOn", softOn).put("guard", guard).put("bf", bassFirst).put("bp", bassPri).put("tp", tp).put("drive", drive).put("hold", hold).put("soft", soft).put("preset", preset).put("look", look)
    fun getX(o: JSONObject) { softOn = o.optBoolean("softOn", true); guard = o.optBoolean("guard", true); bassFirst = o.optBoolean("bf", true); bassPri = o.optBoolean("bp", false); tp = o.optBoolean("tp", true); drive = o.optDouble("drive", 0.0); hold = o.optDouble("hold", 0.0); soft = o.optDouble("soft", 0.0); preset = o.optString("preset", "") }
    fun copyTo(l: Lim) { l.softOn = softOn; l.guard = guard; l.bassFirst = bassFirst; l.bassPri = bassPri; l.tp = tp; l.on = on; l.ceil = ceil; l.rel = rel; l.look = look; l.drive = drive; l.hold = hold; l.soft = soft; l.preset = preset }
    fun apply(id: String) { val q = LimPresets.list.firstOrNull { it.id == id } ?: return; on = true; preset = q.id; ceil = q.ceil; rel = q.rel; look = q.look; drive = q.drive; hold = q.hold; soft = q.soft }
}
object LimPresets {
    class P(val id: String, val name: String, val ceil: Double, val rel: Double, val look: Double, val drive: Double, val hold: Double, val soft: Double, val about: String)
    val list = listOf(
        P("clean", "Прозрачный", -0.5, 80.0, 5.0, 0.0, 5.0, 0.0, "Только ловит редкие пики. Звук не меняется."),
        P("safe", "Защита динамиков", -3.0, 120.0, 5.0, 0.0, 10.0, 0.3, "Потолок −3 дБ: запас для слабых динамиков и усилителя магнитолы."),
        P("solid", "Запас под бас", -1.5, 100.0, 5.0, 0.0, 10.0, 0.3, "Потолок −1,5 дБ: пики баса берут лимитер низа и «Бас», весь звук — почти как в записи. Для тяжёлых и басовых пресетов."),
        P("loud", "Громче", -0.8, 60.0, 5.0, 4.0, 8.0, 0.2, "+4 дБ на входе: тихие записи громче, пики срезаются незаметно."),
        P("max", "Очень громко", -0.8, 50.0, 5.0, 7.0, 10.0, 0.4, "+7 дБ: максимум громкости. Динамики меньше — звук плотный, «радийный»."),
        P("warm", "Тёплый", -1.0, 90.0, 5.0, 2.0, 6.0, 0.7, "Пики скругляются, как в ламповой технике: мягче и чуть громче."),
        P("road", "Трасса", -1.0, 70.0, 5.0, 5.0, 12.0, 0.3, "Шумно: громче и ровнее, длинное удержание — бас не дрожит."),
        P("night", "Ночь", -6.0, 150.0, 5.0, 3.0, 15.0, 0.2, "Потолок −6 дБ: ничего не выстрелит громко."),
        P("hp", "Наушники", -1.0, 100.0, 5.0, 0.0, 8.0, 0.1, "Бережно к ушам: без усиления, мягкие пики."))
}
/** Пресеты динамики одного канала (угла): под то, какой там динамик. */
object ChanDynPresets {
    class P(val id: String, val name: String, val cOn: Boolean, val thr: Double, val rat: Double, val att: Double, val rel: Double, val post: Double, val lOn: Boolean, val ceil: Double, val lRel: Double)
    val list = listOf(
        P("off", "Выкл", false, -18.0, 2.0, 10.0, 150.0, 0.0, false, -1.0, 60.0),
        P("safe", "Защита динамика", false, -18.0, 2.0, 10.0, 150.0, 0.0, true, -2.0, 80.0),
        P("bass", "Плотный бас / саб", true, -16.0, 3.0, 25.0, 180.0, 2.0, true, -1.0, 120.0),
        P("mid", "Мидбас / овалы", true, -18.0, 2.5, 15.0, 150.0, 1.5, true, -1.5, 80.0),
        P("tw", "Твитеры / верх", true, -20.0, 2.0, 3.0, 80.0, 0.0, true, -4.0, 40.0),
        P("voice", "Голос", true, -20.0, 2.5, 8.0, 120.0, 2.0, false, -1.0, 60.0))
    fun apply(c: Corner, id: String) { val q = list.firstOrNull { it.id == id } ?: return; c.cOn = q.cOn; c.cThr = q.thr; c.cRat = q.rat; c.cAtt = q.att; c.cRel = q.rel; c.cPost = q.post; c.lOn = q.lOn; c.lCeil = q.ceil; c.lRel = q.lRel; c.dynP = q.id }
}
