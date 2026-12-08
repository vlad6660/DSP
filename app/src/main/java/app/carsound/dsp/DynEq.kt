package app.carsound

import kotlin.math.*

/**
 * Динамический эквалайзер: полосы, которые меняются сами по ходу музыки.
 *  • «−» полоса убавляется, только когда в ней громко (гул, бубнение, шипящие, удар 808 у потолка), в остальное время её нет;
 *  • «+» полоса добавляется, только когда тихо (бас и воздух в тихих местах, шум дороги).
 * Устройство без щелчков и «молний»: фильтр полосы постоянный (полосовой, 0 дБ в центре), а меняется только множитель
 * y = x + (G − 1)·BP(x) — без пересчёта коэффициентов на ходу; G сглаживается каждый сэмпл. Датчик полосы — тот же фильтр,
 * лишней нагрузки нет. В паузе между треками датчики держатся (новый трек не стартует «без обработки»).
 * Работает поверх обычного эквалайзера (кривая машины остаётся), в движке приложения.
 */
class DynBand(
    val f: Double, val q: Double,
    /** датчик: REL — полоса к СВОЕЙ обычной громкости в этой песне (+4 — всплеск на 4 дБ громче обычного: бубнящая нота, шипящая);
     *  баланс песни и кривая машины не трогаются — это не «выравнивание к ровной АЧХ». ABS — уровень полосы, дБ к потолку (защита от перегруза);
     *  WIDE — громкость всей музыки к её обычной громкости в этой песне (−8 — на 8 дБ тише обычного) */
    val det: Int, val thr: Double, val ratio: Double,
    /** насколько может измениться полоса, дБ: < 0 — убавлять, когда громко; > 0 — добавлять, когда тихо */
    val range: Double, val atk: Double, val rel: Double,
    /** датчик на другой частоте (0 — та же полоса): например, бас уступает, когда громко звучит голос */
    val detF: Double = 0.0, val detQ: Double = 0.8,
    /** убавлять не меньше, чем кривая машины подняла на этой частоте (её подъём уходит на громких ударах) */
    val curve: Boolean = false) {
    companion object { const val REL = 0; const val ABS = 1; const val WIDE = 2 }
}
class DynEqPreset(val id: String, val name: String, val cat: String, val about: String, val bands: List<DynBand>)

object DynEqPresets {
    private fun b(f: Double, q: Double, det: Int, thr: Double, ratio: Double, range: Double, atk: Double, rel: Double, detF: Double = 0.0, detQ: Double = 0.8, curve: Boolean = false) = DynBand(f, q, det, thr, ratio, range, atk, rel, detF, detQ, curve)
    private const val R = DynBand.REL; private const val A = DynBand.ABS; private const val W = DynBand.WIDE
    val cats = listOf("Бас", "Салон", "Верх и голос", "Громкость и дорога", "Жанры")
    val list = listOf(
        DynEqPreset("dq_bass_safe", "Бас без хрипа", "Бас", "Когда удар 808 или бочки подходит к потолку, самый низ на этот момент убавляется (до величины подъёма кривой машины) — магнитола и усилитель не хрипят, а между ударами бас полный.",
            listOf(b(40.0, 0.8, A, -6.0, 3.0, -6.0, 10.0, 250.0, curve = true), b(75.0, 1.0, A, -5.0, 3.0, -4.0, 10.0, 200.0))),
        DynEqPreset("dq_808_soft", "Мягкий 808", "Бас", "Длинные 808 не давят и не «бухают»: громкие ноты баса чуть приглушаются, тихие остаются — бас ровный и круглый.",
            listOf(b(50.0, 0.9, R, 3.0, 4.0, -4.0, 20.0, 300.0), b(100.0, 1.2, R, 3.0, 3.0, -3.0, 15.0, 200.0))),
        DynEqPreset("dq_kick", "Собранная бочка", "Бас", "Бочка бьёт коротко: её хвост 60 Гц и «картон» 150 Гц убираются сразу после удара — бас не тянется и не мажет.",
            listOf(b(60.0, 1.2, R, 3.0, 4.0, -4.0, 5.0, 120.0), b(150.0, 1.5, R, 2.5, 3.0, -3.0, 8.0, 150.0))),
        DynEqPreset("dq_sub_guard", "Защита саба", "Бас", "Для очень громкого прослушивания: инфраниз 25–40 Гц, который только перегружает саб и усилитель, убавляется, когда его много. Тихо — не трогается.",
            listOf(b(32.0, 0.9, A, -4.0, 4.0, -9.0, 5.0, 300.0), b(55.0, 0.9, A, -3.0, 3.0, -5.0, 5.0, 250.0))),
        DynEqPreset("dq_bass_quiet", "Бас в тихих местах", "Бас", "В тихих местах песни (вступление, бридж) низа добавляется, в громких — нет: бас слышен всю песню, а припев не перегружен.",
            listOf(b(55.0, 0.8, W, -6.0, 1.5, 6.0, 30.0, 400.0))),
        DynEqPreset("dq_boom", "Без гула (динамически)", "Салон", "Гул 90–140 Гц убирается только когда он есть — на громких нотах баса. Обычный вырез EQ съел бы этот диапазон всегда.",
            listOf(b(110.0, 1.6, R, 2.5, 4.0, -6.0, 10.0, 200.0))),
        DynEqPreset("dq_cabin", "Резонанс салона", "Салон", "Когда нота баса попадает в резонанс салона (60–90 Гц) и он «бубнит», эта нота приглушается. Остальной бас — как есть.",
            listOf(b(75.0, 3.0, R, 3.0, 4.0, -6.0, 8.0, 250.0))),
        DynEqPreset("dq_door", "Дребезг дверей", "Салон", "На громком мидбасе 150–220 Гц двери и пластик начинают дребезжать — на этих ударах полоса убавляется, тихо — не трогается.",
            listOf(b(180.0, 2.0, A, -16.0, 3.0, -5.0, 5.0, 150.0))),
        DynEqPreset("dq_mud", "Без каши 250–400", "Салон", "Каша низкой середины убирается только в плотных местах (гитары, синты, гул голоса) — в тихих местах тело звука остаётся.",
            listOf(b(300.0, 1.2, R, 2.0, 3.0, -4.0, 10.0, 150.0))),
        DynEqPreset("dq_deess", "Шипящие", "Верх и голос", "«С», «Ш», «Щ» и хэты не режут уши: 5–8 кГц убавляются только на шипящих, остальной верх целый.",
            listOf(b(6500.0, 2.0, R, 3.5, 5.0, -6.0, 1.0, 60.0))),
        DynEqPreset("dq_harsh", "Резкие пищалки", "Верх и голос", "Пищалки «кричат» на 3–4 кГц в громких местах — там эта полоса чуть убирается, в тихих местах детали остаются.",
            listOf(b(3500.0, 1.5, R, 3.5, 4.0, -4.0, 3.0, 100.0))),
        DynEqPreset("dq_cymbals", "Тарелки без звона", "Верх и голос", "Громкие тарелки и крэши не звенят: 8–12 кГц убавляются на ударах тарелок.",
            listOf(b(9500.0, 1.5, R, 3.5, 4.0, -4.0, 2.0, 80.0))),
        DynEqPreset("dq_fatigue", "Без усталости", "Верх и голос", "Для долгой езды: 3 и 7 кГц мягко уходят, когда их много, — громко, но уши не устают.",
            listOf(b(3000.0, 1.0, R, 3.0, 3.0, -3.0, 5.0, 150.0), b(7000.0, 1.5, R, 3.0, 3.0, -3.0, 2.0, 100.0))),
        DynEqPreset("dq_voice", "Голос не тонет", "Верх и голос", "Когда звучит голос (1–3 кГц), бас под ним чуть уступает — слова разборчивы, а в проигрышах бас полный.",
            listOf(b(80.0, 0.9, R, 1.5, 3.0, -3.0, 20.0, 250.0, detF = 1800.0, detQ = 0.7))),
        DynEqPreset("dq_air", "Воздух в тихих местах", "Верх и голос", "В тихих местах добавляется немного воздуха 10 кГц — детали слышны, а в громких верх не режет.",
            listOf(b(10000.0, 0.9, W, -6.0, 1.5, 3.0, 30.0, 400.0))),
        DynEqPreset("dq_loud", "Громко и чисто", "Громкость и дорога", "Для громкой езды: инфраниз у потолка, гул, резкость 3 кГц и шипящие убавляются только когда их много. Громко — и без хрипа и резкости.",
            listOf(b(40.0, 0.9, A, -6.0, 3.0, -5.0, 10.0, 250.0, curve = true), b(120.0, 1.3, R, 2.5, 4.0, -3.0, 10.0, 200.0), b(3200.0, 1.4, R, 3.5, 4.0, -3.0, 3.0, 100.0), b(7000.0, 2.0, R, 3.5, 5.0, -4.0, 1.0, 60.0))),
        DynEqPreset("dq_night", "Ночь: ровно", "Громкость и дорога", "Тихо и без скачков: в тихих местах бас и верх добавляются, громкая середина не выстреливает.",
            listOf(b(60.0, 0.8, W, -6.0, 1.5, 5.0, 30.0, 400.0), b(1500.0, 0.7, W, 3.0, 2.0, -3.0, 10.0, 250.0), b(9000.0, 1.0, W, -6.0, 1.5, 3.0, 30.0, 400.0))),
        DynEqPreset("dq_road", "Трасса: шум", "Громкость и дорога", "Шум дороги закрывает тихие места: там добавляются бас и разборчивость 2,5 кГц, громкие места не трогаются.",
            listOf(b(70.0, 0.8, W, -6.0, 1.5, 4.0, 30.0, 400.0), b(2500.0, 1.0, W, -6.0, 1.5, 3.0, 30.0, 400.0))),
        DynEqPreset("dq_rock", "Рок без каши", "Жанры", "Стена гитар не превращается в кашу: 250–500 Гц и резкость 3,5 кГц убираются только в плотных местах.",
            listOf(b(250.0, 1.0, R, 2.0, 3.0, -3.0, 10.0, 150.0), b(500.0, 1.0, R, 2.0, 3.0, -2.0, 10.0, 150.0), b(3500.0, 1.5, R, 3.5, 4.0, -3.0, 3.0, 100.0))),
        DynEqPreset("dq_rap", "Рэп: бас и голос", "Жанры", "808 не накрывает голос, бубнение 250 Гц и шипящие убираются по ходу — каждый куплет разборчив.",
            listOf(b(60.0, 0.9, R, 3.0, 3.0, -3.0, 15.0, 250.0), b(250.0, 1.2, R, 2.0, 3.0, -3.0, 10.0, 150.0), b(6500.0, 2.0, R, 3.5, 5.0, -5.0, 1.0, 60.0))),
        DynEqPreset("dq_phonk", "Фонк: каубелл без резкости", "Жанры", "Бас у потолка не хрипит, перегруженный каубелл (0,8 и 3,5 кГц) не режет — при этом всё громко и плотно.",
            listOf(b(50.0, 0.9, A, -6.0, 3.0, -4.0, 10.0, 250.0, curve = true), b(800.0, 2.0, R, 3.0, 4.0, -3.0, 3.0, 100.0), b(3500.0, 1.5, R, 3.5, 4.0, -3.0, 3.0, 100.0))),
        DynEqPreset("dq_edm", "Электро: плотный низ", "Жанры", "Бочка и бас не раздуваются на дропе, хэты не звенят — низ плотный и ровный.",
            listOf(b(45.0, 0.9, R, 3.0, 4.0, -4.0, 10.0, 200.0), b(9000.0, 1.5, R, 3.5, 4.0, -3.0, 2.0, 80.0))),
        DynEqPreset("dq_podcast", "Подкасты и речь", "Жанры", "Бубнение 150 Гц и шипящие уходят, в тихих фразах добавляется разборчивость — голос ровный.",
            listOf(b(150.0, 1.0, R, 2.0, 4.0, -5.0, 10.0, 150.0), b(6500.0, 2.0, R, 3.5, 5.0, -6.0, 1.0, 60.0), b(2500.0, 1.0, W, -6.0, 1.5, 3.0, 30.0, 300.0))),
        DynEqPreset("dq_classic", "Классика: тихие места", "Жанры", "Тихие места оркестра теплее и подробнее (низ и верх чуть добавляются), кульминации без изменений.",
            listOf(b(200.0, 0.5, W, -6.0, 1.5, 3.0, 40.0, 500.0), b(8000.0, 0.7, W, -6.0, 1.5, 2.0, 40.0, 500.0))))
    fun byId(id: String) = list.firstOrNull { it.id == id }
    // наушники: без следов машины — салонные пресеты скрыты, где название/описание про машину — своё
    val HP_HIDDEN = setOf("dq_cabin", "dq_door")
    /** Наушники: «салонный» пресет (дребезг дверей, резонанс салона) — замена по смыслу: удар баса у потолка / гул. */
    fun hpSwap(id: String) = when (id) { "dq_door" -> "dq_bass_safe"; "dq_cabin" -> "dq_boom"; else -> id }
    private val HP_NAME = mapOf("dq_harsh" to "Резкий верх", "dq_road" to "Шумно вокруг", "dq_sub_guard" to "Защита от перегруза низом")
    private val HP_ABOUT = mapOf(
        "dq_bass_safe" to "Когда удар 808 или бочки подходит к потолку, самый низ на этот момент убавляется — наушники и Bluetooth не искажают, а между ударами бас полный.",
        "dq_sub_guard" to "Для очень громкого прослушивания: инфраниз 25–40 Гц, который только перегружает наушники, убавляется, когда его много. Тихо — не трогается.",
        "dq_harsh" to "Верх «кричит» на 3–4 кГц в громких местах — там эта полоса чуть убирается, в тихих местах детали остаются.",
        "dq_fatigue" to "Для долгого прослушивания: 3 и 7 кГц мягко уходят, когда их много, — громко, но уши не устают.",
        "dq_loud" to "Для громкого прослушивания: инфраниз у потолка, гул, резкость 3 кГц и шипящие убавляются только когда их много. Громко — и без искажений и резкости.",
        "dq_road" to "Шум вокруг закрывает тихие места: там добавляются бас и разборчивость 2,5 кГц, громкие места не трогаются.")
    fun title(id: String, hp: Boolean) = (if (hp) HP_NAME[id] else null) ?: byId(id)?.name ?: id
    fun about(id: String, hp: Boolean) = (if (hp) HP_ABOUT[id] else null) ?: byId(id)?.about ?: ""
    fun catTitle(cat: String, hp: Boolean) = if (hp && cat == "Салон") "Гул и каша" else if (hp && cat == "Громкость и дорога") "Громкость и шум вокруг" else cat
    /** Выбранные пресеты (несколько — через «+»). */
    fun ids(key: String) = key.split("+").filter { id -> list.any { it.id == id } }
    private val cache = HashMap<String, DynEqPreset?>()
    /** Набор пресетов → один набор полос, сложенный «грамотно»: полосы одного направления и одного датчика ближе полуоктавы — одна полоса
     *  (не два выреза подряд на одной частоте): размах — больший из двух, а не сумма; порог — раньше срабатывающий; атака — быстрее,
     *  отпускание — дольше. Полос больше 8 — сливаются ближайшие одного направления. Так сочетание не режет больше, чем самый сильный из них. */
    @Synchronized fun resolve(key: String): DynEqPreset? { cache[key]?.let { return it }; if (cache.containsKey(key)) return null
        val ps = ids(key).mapNotNull { byId(it) }
        val r = if (ps.isEmpty()) null else if (ps.size == 1) ps[0] else {
            val m = ArrayList<DynBand>()
            fun near(a: DynBand, b: DynBand, oct: Double) = (a.range < 0) == (b.range < 0) && abs(ln(a.f / b.f) / ln(2.0)) < oct
            fun merge(a: DynBand, b: DynBand) = DynBand(sqrt(a.f * b.f), min(a.q, b.q), a.det,
                if (a.range < 0) min(a.thr, b.thr) else max(a.thr, b.thr), max(a.ratio, b.ratio),
                if (a.range < 0) min(a.range, b.range) else max(a.range, b.range), min(a.atk, b.atk), max(a.rel, b.rel),
                if (a.detF > 0) a.detF else b.detF, if (a.detF > 0) a.detQ else b.detQ, a.curve || b.curve)
            for (b in ps.flatMap { it.bands }) { val i = m.indexOfFirst { near(it, b, 0.5) && it.det == b.det && (it.detF > 0) == (b.detF > 0) }
                if (i >= 0) m[i] = merge(m[i], b) else m.add(b) }
            while (m.size > 8) { var bi = -1; var bj = -1; var bd = 99.0
                for (i in m.indices) for (j in i + 1 until m.size) if ((m[i].range < 0) == (m[j].range < 0)) { val d = abs(ln(m[i].f / m[j].f)); if (d < bd) { bd = d; bi = i; bj = j } }
                if (bi < 0) { m.subList(8, m.size).clear(); break }
                m[bi] = merge(m[bi], m[bj]); m.removeAt(bj) }
            DynEqPreset(key, ps.joinToString(" + ") { it.name }, ps[0].cat, ps.joinToString(" ") { it.about }, m) }
        cache[key] = r; return r }
}

class DynEq(private val fs: Double) {
    private val MAXB = 8
    private var nb = 0; private var on = false
    // полосовые фильтры (RBJ, 0 дБ в центре): [полоса][канал] — состояние, коэффициенты [полоса]
    private val b0 = DoubleArray(MAXB); private val a1 = DoubleArray(MAXB); private val a2 = DoubleArray(MAXB)
    private val z1 = Array(MAXB) { DoubleArray(2) }; private val z2 = Array(MAXB) { DoubleArray(2) }
    // датчик на другой частоте (моно)
    private val hasDet = BooleanArray(MAXB); private val db0 = DoubleArray(MAXB); private val da1 = DoubleArray(MAXB); private val da2 = DoubleArray(MAXB); private val dz1 = DoubleArray(MAXB); private val dz2 = DoubleArray(MAXB)
    private val det = IntArray(MAXB); private val thr = DoubleArray(MAXB); private val slope = DoubleArray(MAXB); private val rng = DoubleArray(MAXB)
    private val aA = DoubleArray(MAXB); private val aR = DoubleArray(MAXB); private val env = DoubleArray(MAXB)
    private val bLong = DoubleArray(MAXB); private var lN = 0; private var pauseT = 0
    /** Сколько сэмплов звук идёт до динамического EQ после конца паузы (просмотр «Баса»; задержку линейной фазы Processor
     *  уже учёл — пауза к нам приходит задержанной): ставит Processor. После паузы (и при запуске) сюда сначала приходит тишина
     *  и нарастающий «предзвон» фильтра — если по ним учить «обычный уровень», он получался на 4–7 дБ ниже настоящего и полосы REL
     *  резали весь трек (замер 1.0.67: «Шипящие» с линейной фазой −3,8 дБ против −0,3 дБ с обычной). Учёба — когда пришёл сам звук. */
    @Volatile var preLat = 0
    private var waitN = 0; private var wasPause = true
    private val gT = DoubleArray(MAXB) { 1.0 }; private val gS = DoubleArray(MAXB) { 1.0 }
    private var wEnv = 0.0; private val wA = exp(-1.0 / (0.010 * fs)); private val wR = exp(-1.0 / (0.150 * fs))
    // плавность для резкой музыки (рок, тяжёлый рок): множитель уходит от 1 не быстрее ~5 мс, возвращается — не быстрее ~половины
    // отпускания полосы (≥ 40 мс), датчик держит пик 40 мс — короткий провал между ударами не дёргает полосу туда-обратно
    private val kAway = 1 - exp(-1.0 / (0.005 * fs)); private val kBack = DoubleArray(MAXB) { 1 - exp(-1.0 / (0.04 * fs)) }
    private val holdN = (0.04 * fs).toInt(); private val hold = IntArray(MAXB)
    private var cnt = 0; private var solo = false
    // обычная громкость песни (дБ, медленно, ~6 с) — для датчика WIDE; в паузе держится
    private var wLong = Double.NaN; private val wLongK = 1 - exp(-16.0 / (6.0 * fs))
    /** Пауза на входе (ставит Processor) — датчики держатся. */
    @Volatile var pause = false
    /** Изменение каждой полосы сейчас, дБ — для индикатора. */
    val nowDb = DoubleArray(MAXB)
    /** Уровень датчика каждой полосы сейчас, дБ (для подбора порогов). */
    val lvDb = DoubleArray(MAXB)
    /** Сколько полоса меняет звук на самом деле (после сглаживания), дБ. */
    val curDb = DoubleArray(MAXB)
    val bands get() = nb
    // без диапазона (0 until n).any: на Android он создаёт объекты на каждый блок звука (мусор → паузы сборщика)
    private fun unity(eps: Double): Boolean { var i = 0; while (i < MAXB) { if (abs(gS[i] - 1.0) >= eps) return false; i++ }; return true }
    val active: Boolean get() { if (on || pend != null) return true; var i = 0; while (i < MAXB) { if (abs(gS[i] - 1.0) > 1e-4) return true; i++ }; return false }
    private fun bp(f: Double, q: Double): DoubleArray { val w = 2 * PI * f.coerceIn(20.0, fs * 0.45) / fs; val al = sin(w) / (2 * q.coerceIn(0.3, 8.0)); val a0 = 1 + al
        return doubleArrayOf(al / a0, -2 * cos(w) / a0, (1 - al) / a0) }
    /** amt — сила (0…1,5); curveAt — подъём кривой машины на частоте (для полос «curve»); head — запас на входе, дБ (для датчика ABS). */
    // смена пресета (другие частоты полос): сначала все полосы плавно в 0 дБ (≈10 мс), потом новые фильтры — без щелчка
    private var pend: (() -> Unit)? = null
    /** solo — сам по себе (обычная кривая выключена): полосы «curve» берут свой размах, пресет сильнее в 1,5 раза. */
    /** bassLift — сколько бас-процессор уже поднял низ, дБ: защитные полосы низа (ABS, до 200 Гц) после него срабатывают позже и мягче —
     *  ловят только удары у потолка, а не «съедают» подъём баса всю песню (бас-процессор сам держит бас своим компрессором и лимитером). */
    private var bassLift = 0.0
    fun set(p: DynEqPreset?, amt: Double, curveAt: (Double) -> Double, solo: Boolean, bassLift: Double = 0.0) {
        this.solo = solo; this.bassLift = bassLift.coerceIn(0.0, 6.0)
        if (p == null) { pend = null; on = false; for (k in 0 until MAXB) gT[k] = 1.0; return }
        val n = min(MAXB, p.bands.size)
        val same = n == nbUsed && (0 until n).all { k -> val c = bp(p.bands[k].f, p.bands[k].q); b0[k] == c[0] && a1[k] == c[1] && hasDet[k] == (p.bands[k].detF > 0) }
        if (!same && (0 until MAXB).any { abs(gS[it] - 1.0) > 1e-3 }) { pend = { apply(p, n, amt, curveAt) }; on = false; return }
        pend = null; apply(p, n, amt, curveAt) }
    private fun apply(p: DynEqPreset, n: Int, amt: Double, curveAt: (Double) -> Double) {
        for (k in 0 until n) { val bd = p.bands[k]; val c = bp(bd.f, bd.q)
            if (k >= nbUsed || b0[k] != c[0] || a1[k] != c[1]) { z1[k].fill(0.0); z2[k].fill(0.0); qz1[k].fill(0.0); qz2[k].fill(0.0); env[k] = 0.0; dz1[k] = 0.0; dz2[k] = 0.0 }
            b0[k] = c[0]; a1[k] = c[1]; a2[k] = c[2]
            hasDet[k] = bd.detF > 0; if (hasDet[k]) { val d = bp(bd.detF, bd.detQ); db0[k] = d[0]; da1[k] = d[1]; da2[k] = d[2] }
            val lowGuard = bd.det == DynBand.ABS && bd.f < 200 && bd.range < 0
            det[k] = bd.det; thr[k] = bd.thr + (if (lowGuard) bassLift else 0.0); slope[k] = 1 - 1 / max(1.0, bd.ratio)
            val r = if (bd.curve && !solo) -max(-bd.range, curveAt(bd.f).coerceIn(0.0, 12.0)) else bd.range
            rng[k] = (r * amt.coerceIn(0.0, 1.5) * (if (solo) 1.5 else 1.0) * (if (lowGuard && bassLift > 0) 0.6 else 1.0)).coerceIn(-15.0, 12.0)
            // атака не быстрее полупериода полосы: на басу быстрый датчик «дрожал» бы в такт волне
            val minAtk = when { bd.f < 300 -> 8.0; bd.f < 2000 -> 4.0; else -> 1.5 }
            aA[k] = exp(-1.0 / (max(minAtk, bd.atk) * 1e-3 * fs)); aR[k] = exp(-1.0 / (max(30.0, bd.rel) * 1e-3 * fs))
            kBack[k] = 1 - exp(-1.0 / (max(40.0, bd.rel * 0.5) * 1e-3 * fs)) }
        // полосы, которых в новом пресете нет, плавно уходят в 0 дБ (обрабатываются, пока множитель не станет 1)
        for (k in n until MAXB) { gT[k] = 1.0; rng[k] = 0.0 }
        nb = max(n, (0 until MAXB).lastOrNull { abs(gS[it] - 1.0) > 1e-4 }?.plus(1) ?: 0).coerceAtMost(MAXB); on = true; nbUsed = n
    }
    private var nbUsed = 0
    /** Мягкое колено 3 дБ: сколько дБ изменить полосу при уровне датчика lv (дБ). */
    private fun law(k: Int, lv: Double): Double { val r = rng[k]; if (abs(r) < 0.01) return 0.0
        val over = if (r < 0) lv - thr[k] else thr[k] - lv; val kn = 1.5   // мягкое колено 3 дБ
        val x = when { over <= -kn -> 0.0; over >= kn -> over * slope[k]; else -> slope[k] * (over + kn) * (over + kn) / (4 * kn) }
        return if (r < 0) -min(x, -r) else min(x, r) }
    // просмотр вперёд 3 мс: датчики слушают звук раньше, чем он проходит через полосы, — удар (бочка, малый, крэш) встречает уже
    // готовое усиление, без проскока первых миллисекунд и без рывка «догоняющего» множителя. Задержка — только пока динамический
    // EQ включён; включение/выключение — плавный переход 10 мс между звуком без задержки и с ней (без щелчка и без «дырки»).
    private val LA = (0.003 * fs).toInt(); private val dly = DoubleArray(2 * (LA + 1)); private var dw = 0
    val latency get() = LA
    private val qz1 = Array(MAXB) { DoubleArray(2) }; private val qz2 = Array(MAXB) { DoubleArray(2) }
    private var dm = 0.0; private val dmK = 1.0 / (0.010 * fs)
    /** Звук сейчас идёт с задержкой (динамический EQ включён или ещё затихает переход). */
    val delayed get() = dm > 0.0 || on || pend != null
    fun process(buf: FloatArray, n: Int) {
        val act = active; val dT = if (on || pend != null) 1.0 else 0.0
        if (!act && dm == 0.0 && dT == 0.0) { var j = 0; while (j < n * 2) { dly[2 * dw] = buf[j].toDouble(); dly[2 * dw + 1] = buf[j + 1].toDouble(); dw = (dw + 1) % (LA + 1); j += 2 }; return }
        var i = 0
        while (i < n * 2) {
            val l0 = buf[i].toDouble(); val r0 = buf[i + 1].toDouble()
            dly[2 * dw] = l0; dly[2 * dw + 1] = r0; dw = (dw + 1) % (LA + 1)
            var l = dly[2 * dw]; var r = dly[2 * dw + 1]
            dm = if (dT > dm) min(dT, dm + dmK) else max(dT, dm - dmK)
            if (!act) { val x = dm * dm * (3 - 2 * dm); buf[i] = (l0 * (1 - x) + l * x).toFloat(); buf[i + 1] = (r0 * (1 - x) + r * x).toFloat(); i += 2; continue }
            // общий уровень (для датчика WIDE) — по звуку «из будущего»
            val aw = max(abs(l0), abs(r0)); wEnv = if (aw > wEnv) wA * wEnv + (1 - wA) * aw else if (pause) wEnv else wR * wEnv + (1 - wR) * aw
            for (k in 0 until nb) {
                // датчик: та же полоса на звуке без задержки (свои фильтры — параллельно, не после других полос)
                val ql = b0[k] * l0 + qz1[k][0]; qz1[k][0] = -a1[k] * ql + qz2[k][0]; qz2[k][0] = -b0[k] * l0 - a2[k] * ql
                val qr = b0[k] * r0 + qz1[k][1]; qz1[k][1] = -a1[k] * qr + qz2[k][1]; qz2[k][1] = -b0[k] * r0 - a2[k] * qr
                var a = max(abs(ql), abs(qr))
                if (hasDet[k] && k < nbUsed) { val m = 0.5 * (l0 + r0); val yd = db0[k] * m + dz1[k]; dz1[k] = -da1[k] * yd + dz2[k]; dz2[k] = -db0[k] * m - da2[k] * yd; a = abs(yd) * 1.4142 }
                if (a > env[k]) { env[k] = aA[k] * env[k] + (1 - aA[k]) * a; hold[k] = holdN }
                else if (pause) { } else if (hold[k] > 0) hold[k] -= 1 else env[k] = aR[k] * env[k] + (1 - aR[k]) * a
                gS[k] += (gT[k] - gS[k]) * (if (abs(gT[k] - 1.0) > abs(gS[k] - 1.0)) kAway else kBack[k])
                // звук (с задержкой): y = x + (G − 1)·BP(x), TDF2, b1 = 0, b2 = −b0
                val yl = b0[k] * l + z1[k][0]; z1[k][0] = -a1[k] * yl + z2[k][0]; z2[k][0] = -b0[k] * l - a2[k] * yl
                val yr = b0[k] * r + z1[k][1]; z1[k][1] = -a1[k] * yr + z2[k][1]; z2[k][1] = -b0[k] * r - a2[k] * yr
                val g = gS[k] - 1.0
                if (g != 0.0) { l += g * yl; r += g * yr }
            }
            // цель множителя — раз в 16 сэмплов (логарифмы не на каждом сэмпле); сам множитель сглажен каждый сэмпл
            if (++cnt >= 16) { cnt = 0
                pend?.let { f -> if (unity(1e-3)) { pend = null; f() } }
                val wDb = 20 * log10(wEnv + 1e-9)
                // обычная громкость песни и каждой полосы: первые ~0,5 с — среднее (быстро узнать новую песню), дальше — медленно (~6 с).
                // В паузе между треками — заново (у новой песни свой баланс); пока не узнали — полосы не работают
                // заново — только после паузы ≥ 1 с (смена трека); обрывы в роке (30–200 мс) норму песни не сбрасывают
                if (pause) { if (++pauseT > 3000) lN = 0 } else pauseT = 0
                if (pause) wasPause = true else if (wasPause) { wasPause = false; waitN = preLat + (0.02 * fs).toInt() } else if (waitN > 0) waitN -= 16
                val learn = !pause && wDb > -70 && waitN <= 0; val kL = if (lN < 1500) 1.0 / (lN + 1) else wLongK
                if (learn) { wLong = if (lN == 0) wDb else wLong + (wDb - wLong) * kL }
                for (k in 0 until nbUsed) { val bDb = 20 * log10(env[k] + 1e-9)
                    if (learn) bLong[k] = if (lN == 0) bDb else bLong[k] + (bDb - bLong[k]) * kL
                    val known = lN >= 300   // ~0,1 с звука
                    val lv = when (det[k]) { DynBand.REL -> if (known) bDb - bLong[k] else -99.0; DynBand.ABS -> bDb; else -> if (known && !wLong.isNaN()) wDb - wLong else 0.0 }
                    lvDb[k] = lv; val d = if (!on) 0.0 else law(k, lv); nowDb[k] = d; gT[k] = 10.0.pow(d / 20) }
                for (k in nbUsed until MAXB) { gT[k] = 1.0; nowDb[k] = 0.0 }
                for (k in 0 until MAXB) curDb[k] = 20 * log10(gS[k].coerceAtLeast(1e-6))
                if (learn) lN++ }
            if (dm < 1.0) { val x = dm * dm * (3 - 2 * dm); l = l0 * (1 - x) + l * x; r = r0 * (1 - x) + r * x }
            buf[i] = l.toFloat(); buf[i + 1] = r.toFloat(); i += 2
        }
    }
}
