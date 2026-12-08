package app.carsound

import android.media.audiofx.DynamicsProcessing
import android.util.Log
import kotlin.math.sqrt

/**
 * Эффекты Android (DynamicsProcessing, API 28+) на аудиосессии чужих плееров и на общий выход (сессия 0).
 * Так EQ/компрессор/лимитер работают со Spotify и любыми приложениями — без перехвата звука.
 */
object SessionFx {
    private const val TAG = "CsFx"
    private val map = HashMap<Int, DynamicsProcessing>()          // сессия → эффект
    private val pkgOf = HashMap<Int, String>()
    private val muted = HashMap<Int, DynamicsProcessing>()        // заглушённые оригиналы (режим матрицы)
    private var global: DynamicsProcessing? = null
    @Volatile var lastError = ""

    fun sessions(): Map<Int, String> = synchronized(this) { HashMap(pkgOf) }
    fun hasGlobal() = global != null

    private fun cutoffs(): FloatArray = FloatArray(31) { i -> if (i == 30) 22000f else sqrt(ISO31[i] * ISO31[i + 1]).toFloat() }

    private fun build(prio: Int, session: Int, eqBands: Int = 31): DynamicsProcessing {
        val cfg = DynamicsProcessing.Config.Builder(DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
            true, eqBands, true, 3, false, 0, true).setPreferredFrameDuration(10f).build()
        return DynamicsProcessing(prio, session, cfg)
    }

    /** Звук этих плееров через приложение не идёт — каналы попарно (сторона Л = ПЛ, сторона П = ПП) делает этот же эффект:
     *  EQ, буст баса, мягкость канала; ФВЧ/ФНЧ — если их не делает чип; компрессор и лимитер стороны. */
    // стороны (ПЛ/ПП) делает Android, пока каналы не взял движок. В «Прямом управлении» с EQ в чипе движок делает только добавки
    // (пространство и т. п.) — каналы остаются здесь, иначе включил реверб — и правка сторон молча пропала
    fun sides(p: Params) = (!ShizukuBridge.looping || (p.direct && !p.directSelf())) && !Engine.captureOn
    /** Сторона: в машине — ПЛ/ПП, в наушниках — левое/правое ухо (каналы ПЛ/ПП наушников). */
    private fun side(p: Params, ch: Int) = if (p.hp()) p.hpCorners[ch] else p.corners[ch]
    private fun sideCurve(p: Params, ch: Int): DoubleArray { val cr = side(p, ch); val cHp = !p.hp() && p.chipDoes("hp", ch); val cLp = !p.hp() && p.chipDoes("lp", ch)
        // «Бас вместо EQ»: подъёмы EQ и буста баса канала в басу не складываются с «Басом» (как в движке, Processor.configure)
        val bMax = p.bass.on && p.bass.eqMode == "max"; val eqv = if (bMax) DoubleArray(10) { j -> val e = cr.eq[j]; if (e > 0) e - minOf(e, p.bass.addAt(OCT10[j])) else e } else cr.eq
        val bbv = if (bMax && cr.bb > 0) cr.bb - minOf(cr.bb, p.bass.addAt(60.0)) else cr.bb
        return DoubleArray(31) { b -> val f = ISO31[b]
            var g = Params.interpLog(OCT10, eqv, f)
            if (bbv > 0.05 && f < cr.bbHz * 1.5) g += bbv * (if (f <= cr.bbHz) 1.0 else (cr.bbHz * 1.5 - f) / (cr.bbHz * 0.5))
            if (cr.soft > 0.05 && f > 4000) g -= cr.soft * kotlin.math.min(1.0, (f - 4000) / 4000)
            if (!cHp && cr.hp > 1) g += 10 * kotlin.math.log10(1 / (1 + Math.pow(cr.hp / f, 2.0 * cr.hpSl / 6)))
            if (!cLp && cr.lp in 1.0..19999.0) g += 10 * kotlin.math.log10(1 / (1 + Math.pow(f / cr.lp, 2.0 * cr.lpSl / 6)))
            g.coerceIn(-30.0, 12.0) } }
    /** Записать параметры в эффект. rightDiff — разный EQ для правого канала (общий выход). */
    private fun apply(dp: DynamicsProcessing, p: Params, rightDiff: DoubleArray?) {
        // эквалайзер ушёл в чип магнитолы — здесь его не повторяем (иначе EQ сработает дважды)
        // androidDynLoop: Android делает только компрессор/лимитер, эквалайзер — движок после петли (иначе EQ дважды)
        val dynOnly = p.androidDynLoop()
        val cut = cutoffs(); val curve = fxCurve(p, dynOnly)
        val sd = sides(p)
        for (ch in 0..1) {
            val eq = dp.getPreEqByChannelIndex(ch); val side = if (sd) sideCurve(p, ch) else null; val cr = side(p, ch)
            eq.isEnabled = true; var gMax = -99.0
            // чип получает только уровень канала (db) — добавка пресета канала (lvl) остаётся здесь в любом случае (как у движка)
            val lv = if (!sd) 0.0 else if (p.hp()) (if (cr.mute) -60.0 else cr.db + cr.lvl).coerceIn(-60.0, 12.0) else if (cr.mute && !p.chipDoes("lvl", ch)) -60.0 else ((if (p.chipDoes("lvl", ch)) 0.0 else cr.db) + cr.lvl).coerceIn(-30.0, 12.0)
            for (b in 0 until 31) {
                // разница правого канала — замер салона машины: в наушниках её нет (иначе звук уезжает в сторону)
                val g = curve[b] + (if (ch == 1 && rightDiff != null && !p.hp()) rightDiff[b] else 0.0) + (side?.get(b) ?: 0.0)
                eq.getBand(b).apply { isEnabled = true; cutoffFrequency = cut[b]; gain = g.toFloat() }; if (g > gMax) gMax = g
            }
            dp.setPreEqByChannelIndex(ch, eq)
            val mbc = dp.getMbcByChannelIndex(ch)
            // компрессор и лимитер делает движок («Прямое управление» + Shizuku, выбран «Движок») — здесь их нет, иначе сжатие дважды
            val eng = p.directDynEng(); val gComp = p.comp.on && !eng; val gLim = p.lim.on && !p.directLimEng()
            // компрессор стороны: свой у канала (ПЛ/ПП) — он и работает на этой стороне; иначе общий
            val own = sd && cr.cOn
            // «усиление на входе» лимитера (как в движке): у Android его нет — даём его ступенью усиления перед лимитером (полоса
            // компрессора 1:1), бережно: без просмотра вперёд лимитер Android на басу хрипел бы от полного усиления, поэтому половина, не больше 2 дБ
            val drive = if (gLim) (p.lim.drive.coerceIn(0.0, 12.0) * 0.5).coerceAtMost(2.0) else 0.0
            val cOn = gComp || own || drive > 0.05 || (p.huDelay && !p.hp() && p.bass.on && p.bass.cOn && !ShizukuBridge.looping && !Engine.captureOn)
            // компрессор «Баса» работает движком (петля идёт): бас — его
            val bassEng = gComp && !p.hp() && p.bass.on && p.bass.cOn && ShizukuBridge.looping
            val bassDp = p.huDelay && !p.hp() && p.bass.on && p.bass.cOn && !ShizukuBridge.looping && !Engine.captureOn
            mbc.isEnabled = cOn
            // параллельное сжатие (доля сжатого звука) у Android не бывает — то же действие даёт меньшая степень и меньшая компенсация:
            // сжатие на громких местах ≈ доля × сжатие движка. Раньше пресеты с «плотностью пополам» (от ИИ) сжимали здесь вдвое сильнее задуманного
            val mix = p.comp.mix.coerceIn(0.2, 1.0)
            val gRatio = 1.0 / (1.0 - mix * (1.0 - 1.0 / maxOf(1.0, p.comp.ratio)))
            // пресет «по громкости песни»: порог и компенсация — от средней громкости (её меряет движок); иначе — как задано
            val cThr = thrFor(p)
            val gPost = 20 * kotlin.math.log10((1 - mix) + mix * Params.db2lin(if (p.comp.adapt) p.comp.makeupAt(cThr) else p.comp.makeup()))
            // 3 полосы (160 Гц / 2,5 кГц / верх): в режиме «3 полосы» бочка не проваливает голос; иначе у всех полос одни настройки
            val mbcCut = floatArrayOf(160f, 2500f, 22000f)
            for (b in 0..2) mbc.getBand(b).apply {
                isEnabled = cOn; cutoffFrequency = mbcCut[b]
                if (own) { attackTime = cr.cAtt.toFloat(); releaseTime = cr.cRel.toFloat(); ratio = cr.cRat.toFloat(); threshold = cr.cThr.toFloat(); kneeWidth = 6f; postGain = (cr.cPost + drive).toFloat() }
                // низ (до 160 Гц) сжимает компрессор «Баса» движком — Android его не трогает (как в движке: компрессор баса включён — общий жмёт
                // только остальное). Без своей компенсации: остальное после сжатия и компенсации в среднем на том же уровне, бас — как был
                // «Бас» с компрессором, а движок не работает (режим с чипом без Shizuku): подъём баса делает EQ здесь же — низ (до 160 Гц)
                // сжимает его компрессор, как в движке: бас качает, а середина и голос не проседают под общим лимитером
                else if (b == 0 && bassDp) { attackTime = p.bass.atk.toFloat().coerceIn(1f, 200f); releaseTime = p.bass.rel.toFloat().coerceIn(20f, 2000f); ratio = p.bass.ratio.toFloat().coerceIn(1f, 20f)
                    threshold = p.bass.thr.toFloat().coerceIn(-60f, 0f); kneeWidth = p.bass.knee.toFloat().coerceIn(0f, 24f); postGain = (p.bass.makeup().coerceIn(-12.0, 12.0) + drive).toFloat() }   // компенсация — как у «Баса» движка
                else if (gComp && b == 0 && bassEng) { attackTime = 10f; releaseTime = 100f; ratio = 1f; threshold = 0f; kneeWidth = 0f; postGain = drive.toFloat() }
                else if (gComp) { attackTime = p.comp.atk.toFloat(); releaseTime = p.comp.rel.toFloat(); ratio = gRatio.toFloat(); kneeWidth = p.comp.knee.toFloat(); postGain = (gPost + drive).toFloat()
                    // «бас не управляет сжатием»: в одной полосе движка бочка не качает песню — здесь низ (до 160 Гц) сжимается позже
                    threshold = (cThr + (if (b == 0 && !p.comp.mb && p.comp.scHp >= 60) 6.0 else 0.0)).toFloat() }
                else { attackTime = 10f; releaseTime = 100f; ratio = 1f; threshold = 0f; kneeWidth = 0f; postGain = drive.toFloat() }   // только ступень усиления
                noiseGateThreshold = -90f; expanderRatio = 1f; preGain = 0f
            }
            dp.setMbcByChannelIndex(ch, mbc)
            val lim = dp.getLimiterByChannelIndex(ch)
            // лимитер стороны: общий и/или свой у канала — работает более строгий потолок
            // «Запас под EQ чипа»: подъёмы чипа после нас — потолок ниже ровно на них (как у движка)
            val hcA = if (p.hp()) 0.0 else p.chipHeadDb()
            val lOwn = sd && cr.lOn; val ceil = hcA + when { gLim && lOwn -> minOf(p.lim.ceil, cr.lCeil); lOwn -> cr.lCeil; else -> p.lim.ceil }
            // мягкость лимитера: у Android нет скругления пиков — то же на слух даёт меньшая степень и чуть медленнее атака
            // (пики сверх потолка ужимаются, а не срезаются); полная мягкость — «Android + движок» или «Движок»
            val sf = if (gLim && (p.lim.softOn || p.lim.soft > 0.0)) p.lim.soft.coerceIn(0.0, 1.0) else 0.0
            // EQ здесь поднимает (остаток EQ чипа, «Бас», бас-буст), а лимитер выключен («совсем без сжатия»): страховка у самого потолка —
            // иначе подъём упирается в 0 дБ и звук скругляется с хрипом (чип после нас перегружается тем более). Теперь и без чипа:
            // в кривой эффекта Android есть подъём «Баса» и бас-буста, как у движка, — у движка его прикрывает свой страховочный лимитер
            // подъём — не только общая кривая: EQ и буст баса канала, разница правого, громкость DSP и уровень стороны выше 0 дБ
            val gIn = if (dynOnly) 0.0 else p.preGain + p.headDb() + p.outGainDb.coerceIn(-24.0, 24.0) + lv
            // компенсация компрессора (общего, стороны, «Баса») — тоже подъём
            val mk = maxOf(if (cOn && gComp) gPost else 0.0, if (own) cr.cPost else 0.0, if (bassDp) p.bass.makeup().coerceIn(-12.0, 12.0) else 0.0, drive, 0.0)
            val safe = !gLim && !lOwn && gMax + maxOf(0.0, gIn) + mk > 0.5
            lim.isEnabled = gLim || lOwn || safe; if (safe) { lim.attackTime = 1f; lim.releaseTime = 80f; lim.ratio = 10f; lim.threshold = (-0.5 + hcA).toFloat(); lim.postGain = 0f; dp.setLimiterByChannelIndex(ch, lim) } else { lim.attackTime = (1.0 + 4.0 * sf).toFloat(); lim.releaseTime = (if (lOwn && !gLim) cr.lRel else p.lim.rel).toFloat(); lim.ratio = (20.0 - 12.0 * sf).toFloat(); lim.threshold = (ceil - 1.0 * sf).toFloat(); lim.postGain = 0f }
            dp.setLimiterByChannelIndex(ch, lim)
            // громкость DSP — тут же (звук этих плееров через приложение не идёт): «Прямое управление», режим без перехвата
            // уровень стороны (ПЛ/ПП) — если его не делает чип
            // androidDynLoop: громкость, запас и уровни — у движка после петли (здесь их нет, иначе дважды)
            dp.setInputGainbyChannel(ch, if (dynOnly) 0f else (p.preGain + p.headDb() + p.outGainDb.coerceIn(-24.0, 24.0) + lv).toFloat())
        }
        dp.enabled = p.enabled
    }

    @Synchronized fun attach(session: Int, pkg: String, p: Params) {
        if (session <= 0 || map.containsKey(session)) return
        try { val dp = build(100, session); apply(dp, p, null); map[session] = dp; pkgOf[session] = pkg; Log.i(TAG, "attach $session $pkg") }
        catch (e: Throwable) { lastError = "Сессия $session ($pkg): ${e.message}"; Log.w(TAG, lastError) }
    }

    @Synchronized fun detach(session: Int) { map.remove(session)?.let { runCatching { it.release() } }; pkgOf.remove(session); unmute(session) }

    /** Снять только эффект Android, заглушку оригинала (матрица) не трогать. */
    @Synchronized fun drop(session: Int) { map.remove(session)?.let { runCatching { it.release() } }; pkgOf.remove(session) }

    @Synchronized fun setGlobal(on: Boolean, p: Params) {
        if (!on) { global?.let { runCatching { it.release() } }; global = null; return }
        try { if (global == null) { global = build(0, 0); apply(global!!, p, p.lrDiff) } }
        catch (e: Throwable) { lastError = "Общий выход: ${e.message}"; global = null }
    }

    private var lastKey = ""
    /** Кривая эффекта: всё задуманное для звука мимо движка (Params.fxTarget — EQ, тембр, подъём и срез «Баса», бас-буст);
     *  EQ делает чип — только остаток (подъёмы: в чипе их нечем прикрыть). */
    fun fxCurve(p: Params, dynOnly: Boolean): DoubleArray = fxCurve(p, dynOnly, Double.NaN)
    fun fxCurve(p: Params, dynOnly: Boolean, vol: Double): DoubleArray { if (dynOnly) return DoubleArray(31)
        val c = p.fxRest()   // всё, что звучит у движка (тембр, «Бас», бас-буст), минус доля чипа
        if (fxLoud(p)) { val v = if (vol.isNaN()) ldVol() else vol; val lb = p.loudBassDb(v); val lt = p.loudTrebDb(v); val fs = 48000.0
            // те же полки, что у Loudness движка (Processor): 90 и 200 Гц, 10 кГц; при большом подъёме — срез ниже 22 Гц
            val st = listOf(Biquad().apply { lowShelf(fs, 90.0, lb * 0.86) }, Biquad().apply { lowShelf(fs, 200.0, lb * 0.36) }, Biquad().apply { highShelf(fs, 10000.0, lt) })
            val ss = if (lb > 3.0) Biquad().apply { pass(fs, 22.0, 0.6, true) } else null
            for (i in 0 until 31) { val f = ISO31[i]; c[i] += st.sumOf { it.magDb(fs, f) } + (ss?.magDb(fs, f) ?: 0.0) } }
        return c }
    /** Loudness по громкости делает движок (для своего звука) — его же подъём и в эффекте Android: иначе на тихой громкости низ у других
     *  приложений тише, чем в плеере и в петле Shizuku, на весь подъём Loudness (до 8–10 дБ на −30). Loudness чипа — для всего звука, здесь не нужен. */
    fun fxLoud(p: Params) = p.smartLoud && !p.ldChipNow() && !p.androidDynLoop() && !p.directExtrasEng()   // «Прямое» + петля: Loudness делает движок (extrasOnly)
    // перенастройка эффекта Android слышна щелчком — громкость для Loudness «удержанная»: шагами от 3 дБ и когда 2 с не менялась
    @Volatile private var ldV = Double.NaN; @Volatile private var ldSeen = Double.NaN; @Volatile private var ldSeenAt = 0L
    fun ldVol(): Double { val v = Procs.volDb; val now = android.os.SystemClock.elapsedRealtime()
        if (ldSeen.isNaN() || Math.abs(v - ldSeen) >= 0.5) { ldSeen = v; ldSeenAt = now }
        if (ldV.isNaN() || (Math.abs(v - ldV) >= 3.0 && now - ldSeenAt >= 2000L)) ldV = v
        return ldV }
    // Перенастройка эффекта Android на ходу слышна щелчком (поэтому задержки и сцена в ключ не входят). Порог «по громкости песни»
    // меняется сам — эффект перенастраивается редко: шагами от 3 дБ и не чаще раза в 30 с
    @Volatile private var thrHeld = Double.NaN; @Volatile private var thrAt = 0L
    fun thrFor(p: Params): Double { if (!p.comp.adapt) return p.comp.thrNow(); val t = p.comp.thrNow(); val now = android.os.SystemClock.elapsedRealtime()
        if (thrHeld.isNaN() || (Math.abs(t - thrHeld) >= 3.0 && now - thrAt >= 30_000L)) { thrHeld = t; thrAt = now }; return thrHeld }

    /** Подпись того, что реально влияет на эффекты Android. Задержки/голова/матрица сюда не входят — их перемещение не трогает EQ (иначе треск во всём звуке). */
    private fun key(p: Params) = buildString {
        fxCurve(p, p.androidDynLoop()).forEach { append(String.format(java.util.Locale.US, "%.2f,", it)) }
        append(p.enabled); append(p.preGain); append(p.outGainDb); append(p.headDb()); append(p.comp.on); append(p.comp.thr); append(thrFor(p)); append(p.comp.ratio); append(p.comp.atk); append(p.comp.rel); append(p.comp.knee); append(p.comp.makeup())
        append(p.direct); append(p.lim.on); append(p.lim.ceil); append(p.lim.rel); append(p.lim.drive); append(p.comp.mix); append(p.comp.scHp); append(p.comp.mb); append(p.directDynEng()); append(p.directLimEng()); append(p.lim.soft); p.lrDiff.forEach { append(it) }
        append(p.androidDynLoop()); append(p.bass.on && p.bass.cOn && ShizukuBridge.looping); append(p.bass.on); append(p.bass.cOn); append(p.bass.thr); append(p.bass.ratio); append(p.bass.atk); append(p.bass.rel); append(p.bass.knee); append(p.chipHead); append(p.huDelay); append(p.bass.post); append(p.bass.auto); append(ShizukuBridge.looping); append(p.bbFold()); append(p.bbHz); append(p.bbDb); append(sides(p)); append(p.huChip); append(p.hp()); for (i in 0..1) { append(p.corners[i].toJson()); append(p.hpCorners[i].toJson()) }
    }
    @Synchronized fun update(p: Params) {
        val k = key(p); if (k == lastKey) return; lastKey = k
        for ((s, dp) in map) runCatching { apply(dp, p, null) }.onFailure { lastError = "update $s: ${it.message}" }
        global?.let { runCatching { apply(it, p, p.lrDiff) } }
    }

    /** Режим матрицы: оригинал сессии глушится (звук играет наш обработанный перехват). */
    @Synchronized fun mute(session: Int) {
        if (session <= 0 || muted.containsKey(session)) return
        try {
            val cfg = DynamicsProcessing.Config.Builder(DynamicsProcessing.VARIANT_FAVOR_TIME_RESOLUTION, 2, false, 0, false, 0, false, 0, false).build()
            val dp = DynamicsProcessing(Int.MAX_VALUE, session, cfg)
            for (ch in 0..1) dp.setInputGainbyChannel(ch, -200f)
            dp.enabled = true
            if (!dp.hasControl()) { dp.release(); lastError = "Сессию $session контролирует другое приложение"; return }
            dp.setControlStatusListener { _, granted -> if (!granted) Engine.lostMute(session) }
            muted[session] = dp
        } catch (e: Throwable) { lastError = "Не смог заглушить оригинал сессии $session: ${e.message}" }
    }
    @Synchronized fun isMuted(session: Int): Boolean = muted[session]?.let { runCatching { it.hasControl() && it.enabled }.getOrDefault(false) } ?: false
    @Synchronized fun unmute(session: Int) { muted.remove(session)?.let { runCatching { it.release() } } }
    @Synchronized fun unmuteExcept(keep: Set<Int>) { for (s in muted.keys.toList()) if (s !in keep) unmute(s) }
    @Synchronized fun unmuteAll() { muted.values.forEach { runCatching { it.release() } }; muted.clear() }
    @Synchronized fun mutedCount() = muted.size

    @Synchronized fun releaseAll() {
        map.values.forEach { runCatching { it.release() } }; map.clear(); pkgOf.clear(); unmuteAll(); setGlobal(false, Params())
    }

    /** Проверка: даёт ли прошивка вешать эффект на общий выход. */
    fun probeGlobal(): Boolean = try { val d = build(0, 0, 4); d.release(); true } catch (e: Throwable) { false }
}
