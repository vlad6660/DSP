package app.carsound

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong

// Настройки в JSON и обратно, приём настроек с сайта, копии и пресеты громкости.

    /** В JSON. «Не число» или бесконечность в каком-нибудь поле (испорченный файл, чужой профиль, ошибка расчёта) раньше
     *  бросали JSONException при КАЖДОМ сохранении — приложение падало на любом изменении. Теперь такие поля чинятся
     *  (значение по умолчанию) и сохранение проходит. */
    fun Params.toJson(): JSONObject = try { toJson0() } catch (e: org.json.JSONException) { repairNumbers(); toJson0() }
    /** Все числа настроек — конечные: «не число»/бесконечность → значение по умолчанию (стресс-проверка испорченных настроек
     *  нашла такие поля вне clampAll: тембр сайта, компрессор/лимитер сайта, импульс, глубина AI…). Поле, у которого «не число» —
     *  задуманное «не задано» (например, температура с сайта), остаётся «не числом». Через отражение — новые поля тоже покрыты. */
    fun Params.repairNumbers() { fixNums(this, defP, 0) }
    /** Образец значений по умолчанию (один на всё приложение, никогда не меняется) и списки полей по классам — отражение
     *  не повторяется на каждой загрузке (на магнитоле это ~0,1 мс вместо ~1 мс). */
    private val defP by lazy { Params() }
    private val fieldCache = java.util.concurrent.ConcurrentHashMap<Class<*>, Array<java.lang.reflect.Field>>()
    private fun fieldsOf(k: Class<*>): Array<java.lang.reflect.Field> = fieldCache.getOrPut(k) {
        val l = ArrayList<java.lang.reflect.Field>(); var c: Class<*>? = k
        while (c != null && c != Any::class.java) { for (f in c.declaredFields) if (!java.lang.reflect.Modifier.isStatic(f.modifiers) && runCatching { f.isAccessible = true }.isSuccess) l.add(f); c = c.superclass }
        l.toTypedArray() }
    private fun fixNums(o: Any, def: Any?, depth: Int) {
        if (depth > 5) return
        for (f in fieldsOf(o.javaClass)) runCatching {
            when (f.type) {
                java.lang.Double.TYPE -> { val v = f.getDouble(o); if (!v.isFinite()) { val d0 = (def?.let { f.getDouble(it) }) ?: 0.0; f.setDouble(o, if (d0.isNaN() || d0.isFinite()) d0 else 0.0) } }
                java.lang.Float.TYPE -> { val v = f.getFloat(o); if (!v.isFinite()) { val d0 = (def?.let { f.getFloat(it) }) ?: 0f; f.setFloat(o, if (d0.isNaN() || d0.isFinite()) d0 else 0f) } }
                DoubleArray::class.java -> { val a = f.get(o) as? DoubleArray; if (a != null) for (i in a.indices) if (!a[i].isFinite()) a[i] = (def?.let { f.get(it) } as? DoubleArray)?.getOrNull(i)?.takeIf { it.isFinite() } ?: 0.0 }
                FloatArray::class.java -> { val a = f.get(o) as? FloatArray; if (a != null) for (i in a.indices) if (!a[i].isFinite()) a[i] = 0f }
                else -> { val v = f.get(o) ?: return@runCatching
                    fun ours(x: Any) = x !is Params && !x.javaClass.isEnum && x.javaClass.name.startsWith("app.carsound")
                    when (v) { is Array<*> -> { val da = def?.let { f.get(it) } as? Array<*>; for ((i, e) in v.withIndex()) if (e != null && ours(e)) fixNums(e, da?.getOrNull(i), depth + 1) }
                        is List<*> -> for (e in v) { if (e != null && ours(e)) fixNums(e, null, depth + 1) }
                        else -> if (ours(v)) fixNums(v, def?.let { f.get(it) }, depth + 1) } } } }
    }
    private fun Params.toJson0(): JSONObject = JSONObject().apply {
        put("mode", mode.name); put("enabled", enabled); put("dsp", JSONArray(siteDsp.toList())); put("pv", JSONArray(sitePv.toList())); put("pvSrc", pvSrc); put("pvName", pvName)
        put("nB", nBands); put("userN", JSONArray(userN.toList())); put("useDsp", useDsp); put("dspMig", dspMig); put("pvN", pvNorm); put("usePv", usePv); put("volDyn", volDyn); put("chDynM", chDynMig); put("bstOn", bstOn); put("bstCap", bstCap); put("ampV", ampVol); put("huDel", huDelay); put("dir", direct); put("chipHd", chipHead); put("dirSnap", directSnap); put("dirRes", directResume); put("pre", preGain); put("aHead", autoHead); put("aHM", true); put("sLd", smartLoud); put("aG", autoGain); put("eqLin", eqLin); put("eqPk", eqPick); put("fxPk", fxPick); put("eqDyn", eqDyn); put("dqP", dynEqP); put("dqA", dynEqAmt); put("dqO", dynEqOver); put("tOn", toneOn); put("mP", masterP); put("tone", JSONArray(tone.toList())); put("tSoft", toneSoft); put("tSoftOn", toneSoftOn); put("tLoud", toneLoud); put("sLdA", smartLoudAmt); put("ldB", ldBase); put("dynH", dynHead); put("hKeep", headKeep); put("hMan", headMan); put("eqChip", eqChip); put("chipFx", chipFx); put("dynA2", dynAuto); put("bbOn", bbOn); put("bbHz", bbHz); put("bbDb", bbDb); put("bbW", bbW); put("bbSm", bbSmart); put("vB", vBass); put("b32", bands32)
        put("bassFx", bass.toJson()); put("space", space.toJson()); put("ir", ir.toJson()); put("ddc", ddc); put("xf", xfeed); put("mono", monoHz); put("sHi", sideHi); put("wOn", widthOn); put("hfr", hfr); put("hfrOn", hfrOn); put("rvL", rvLo); put("rvLOn", rvLoOn); put("rvM", rvMid); put("rvMOn", rvMidOn); put("dess", deEss); put("norm", normOn); put("normD", normDown); put("normT", normTarget); put("earOn", earOn); put("earL", JSONArray(earL.toList())); put("earR", JSONArray(earR.toList())); put("dynEng", dynEng); put("dLA", dynLoopAndroid); put("dynPart", dynPart); put("tEng", toneEng); put("bEng", bassEng); put("ldShare", ldShare); put("ldE", ldEng); put("hpEq", JSONArray(hpEq.toList())); put("hpEqN", hpEqName); put("hpEqF", hpEqF)
        put("comp", JSONObject().put("on", comp.on).put("thr", comp.thr).put("ratio", comp.ratio).put("atk", comp.atk).put("rel", comp.rel).put("knee", comp.knee).put("post", comp.post).also { comp.putX(it) })
        put("lim", JSONObject().put("on", lim.on).put("ceil", lim.ceil).put("rel", lim.rel).also { lim.putX(it) }); put("ceilMig", true)
        put("sceneOn", sceneOn); put("m4", matrix4); put("mk", matrixKind); put("mdl", matrixDelay); put("ai", ai); put("trF", trimFixed); put("aiD", aiDepth); put("lis", listen); put("hpF", hpFront); put("hpR", hpRear); put("hpRot", hpRot); put("hpO", JSONArray(hpOff.toList())); put("hpD", JSONArray(hpDist.toList())); put("hpRoom", hpRoom); put("hpC", JSONArray(hpCorners.map { it.toJson() })); put("mpos", matrixPos); put("calPan", JSONArray(calPan.toList())); put("calPh", JSONArray(calPh.toList())); put("och", outCh); put("qWay", quadWay); put("qRes", quadRes); put("fad", fader); put("bassHz", bassHz); put("siteCh", JSONArray(siteCh.map { it ?: JSONObject.NULL })); put("siteChSig", siteChSig); put("siteChP", siteChPreset); put("siteChL", siteChList); put("alev2", autoLevel); put("sShift", sceneShift); put("sOffS", JSONArray(sceneOff.toList())); put("allSpk", JSONArray(allSpk.map { JSONObject().put("ch", it.ch).put("type", it.type).put("size", it.size).put("x", it.x).put("y", it.y).put("z", it.z) })); put("sStepS", sceneStep); put("midDb", midDb); put("vcOn", vcOn); put("lcomp", levelComp); put("width", width); put("sDepth", sceneDepth);  put("sep", separation)
        put("corners", JSONArray(corners.map { it.toJson() }))
        put("aSpk", JSONArray(allSpk.map { it.toJson() })); put("sSpk", JSONArray(siteAll.map { it.toJson() })); put("spkMv", spkMoved)
        put("subN", subN); put("subR", subRole); put("subs", JSONArray(subs.map { it.toJson().put("mute", it.mute) })); put("sxMs", JSONObject(siteExtraMs as Map<*, *>))
        put("buf", bufferFrames); put("auto", autoStart); put("rmax", radioMax); put("rclip", radioClip); put("car", carName)
        put("sync", lastSiteSync); put("eqName", siteEqName); put("lr", JSONArray(lrDiff.toList())); put("forced", JSONArray(forced.toList()))
        put("spk", JSONArray(spk.map { JSONArray(it.toList()) })); put("spkOk", JSONArray(spkOk.toList())); put("head", JSONArray(head.toList())); put("siteHead", JSONArray(siteHead.toList())); put("siteSpk", JSONArray(siteSpk.map { JSONArray(it.toList()) })); put("spkMv", spkMoved)
        put("sideRef", sideRef); if (!siteTemp.isNaN()) put("siteTemp", siteTemp); put("carW", carW); put("carL", carL); put("dsrc", delaySrc); put("temp", tempC); put("lout", loopOut); put("lvm", loopVolMode); put("ogain", outGainDb); put("volP", volPresets); put("lvp", loopVolPost); put("lve", loopVolEv); put("glob", useGlobal); put("afx", androidFx); put("appPre", JSONArray(appPresets)); put("sitePre", sitePresets); put("siteStyle", siteStyle); put("sxBad2", submixBad); put("sxOk", submixOk); put("lpBad2", loopBad); put("lpOk", loopOk); put("asd", autostartDone); put("pin", pinnedDone)
        put("profCar", profCar); put("profHp", profHp)
        put("sComp", JSONObject().put("thr", siteComp.thr).put("ratio", siteComp.ratio).put("atk", siteComp.atk).put("rel", siteComp.rel).put("knee", siteComp.knee).put("post", siteComp.post))
        put("sLim", JSONObject().put("ceil", siteLim.ceil).put("rel", siteLim.rel)); put("sMs", JSONArray(siteMs.toList())); put("sDb", JSONArray(siteDb.toList()))
    }

    /** Копия всего, что влияет на сцену (без JSON — работает и в тестах). */
    fun Params.copy(): Params = Params().also { q ->
        ir.copyTo(q.ir)
        q.sceneOn = sceneOn; q.matrix4 = matrix4; q.matrixKind = matrixKind; q.matrixDelay = matrixDelay; q.ai = ai; q.aiDepth = aiDepth; q.listen = listen; q.hpFront = hpFront; q.hpRear = hpRear; q.hpRot = hpRot; for (i in 0..3) { q.hpOff[i] = hpOff[i]; q.hpDist[i] = hpDist[i] }; q.hpRoom = hpRoom; for (i in 0..3) hpCorners[i].copyTo(q.hpCorners[i]); q.solo = solo; q.outGainDb = outGainDb; q.autoGain = autoGain; q.matrixPos = matrixPos; q.separation = separation
        for (i in 0..3) { q.calPan[i] = calPan[i]; q.calPh[i] = calPh[i]; q.spkOk[i] = spkOk[i]; for (k in 0..2) q.spk[i][k] = spk[i][k]; corners[i].copyTo(q.corners[i]) }
        q.subN = subN; q.subRole = subRole; for (k in 0..1) { subs[k].copyTo(q.subs[k]); q.subs[k].mute = subs[k].mute }; q.siteExtraMs.putAll(siteExtraMs)
        for (k in 0..2) { q.head[k] = head[k]; q.siteHead[k] = siteHead[k] }; for (i in 0..3) for (k in 0..2) q.siteSpk[i][k] = siteSpk[i][k]; q.siteAll.addAll(siteAll); q.spkMoved = spkMoved
        q.allSpk.addAll(allSpk); q.fader = fader; q.bassHz = bassHz; q.autoLevel = autoLevel; q.delaySrc = delaySrc; q.tempC = tempC; q.midDb = midDb; q.width = width; q.vcOn = vcOn
        q.eqChip = eqChip; q.chipFx = chipFx; q.ldEng = ldEng; q.bbOn = bbOn; q.bbHz = bbHz; q.bbDb = bbDb; q.smartLoud = smartLoud; q.huDelay = huDelay; q.huChip = huChip; q.huDly = huDly; q.direct = direct; q.chipCurve = chipCurve ?: if (eqChip) runCatching { chipShare() }.getOrNull() else null;   // копия копии (сверка после сна) — та же доля: у копии нет EQ, тембра и «Баса», пересчёт дал бы ровную кривую
        q.chipHead = chipHead; q.sceneShift = sceneShift; q.sceneDepth = sceneDepth; for (i in 0..3) q.sceneOff[i] = sceneOff[i]; q.outCh = outCh; q.levelComp = levelComp; q.carW = carW; q.carL = carL; q.sideRef = sideRef; q.tempC = tempC
    }
    fun Params.fromJson(o: JSONObject) {
        profCar = o.optString("profCar", ""); profHp = o.optString("profHp", "")
        mode = runCatching { Mode.valueOf(o.optString("mode", "STEREO")) }.getOrDefault(Mode.STEREO)
        enabled = o.optBoolean("enabled", true)
        fun arr4(k: String, d: DoubleArray) { o.optJSONArray(k)?.let { a -> for (i in 0 until min(4, a.length())) d[i] = a.optDouble(i, 0.0) } }
        fun arr(k: String, d: DoubleArray) { o.optJSONArray(k)?.let { a -> for (i in 0 until min(31, a.length())) d[i] = a.optDouble(i, 0.0) } }
        dynEng = o.optBoolean("dynEng", false); dynLoopAndroid = o.optBoolean("dLA", false); dynPart = o.optBoolean("dynPart", false); toneEng = o.optBoolean("tEng", false); bassEng = o.optBoolean("bEng", false); ldShare = o.optBoolean("ldShare", false); ldEng = o.optBoolean("ldE", false); hpEq.fill(0.0); arr("hpEq", hpEq); hpEqName = o.optString("hpEqN", ""); hpEqF = o.optString("hpEqF", "")
        arr("dsp", siteDsp); arr("pv", sitePv); pvSrc = o.optString("pvSrc", ""); pvName = o.optString("pvName", ""); if (pvEmpty()) pvBuiltin(); arr("user", user); arr("lr", lrDiff)
        nBands = o.optInt("nB", 31).coerceIn(10, 32); userN = DoubleArray(nBands)
        val un = o.optJSONArray("userN"); if (un != null) { for (i in 0 until min(nBands, un.length())) userN[i] = un.optDouble(i, 0.0) } else if (nBands == 31) user.copyInto(userN)
        useDsp = o.optBoolean("useDsp", false); dspMig = o.optBoolean("dspMig", false); if (!dspMig) { dspMig = true; useDsp = false }; usePv = o.optBoolean("usePv", false); volDyn = o.optBoolean("volDyn", false); bstOn = o.optBoolean("bstOn", false); bstCap = o.optDouble("bstCap", 24.0); ampVol = o.optDouble("ampV", -12.0).let { if (it.isNaN()) -12.0 else it.coerceIn(-40.0, 0.0) }; huDelay = o.optBoolean("huDel", false); direct = o.optBoolean("dir", false); directSnap = o.optString("dirSnap", ""); directResume = o.optBoolean("dirRes", false); pvNorm = o.optBoolean("pvN", true); preGain = o.optDouble("pre", 0.0); autoHead = o.optBoolean("aHead", false); if (!o.optBoolean("aHM", false)) autoHead = false; smartLoud = o.optBoolean("sLd", true); autoGain = o.optBoolean("aG", true); eqLin = o.optBoolean("eqLin", false); eqPick = o.optString("eqPk", ""); fxPick = o.optString("fxPk", ""); eqDyn = o.optBoolean("eqDyn", false); dynEqP = o.optString("dqP", "dq_loud"); dynEqAmt = o.optDouble("dqA", 1.0); dynEqOver = o.optBoolean("dqO", true); toneOn = o.optBoolean("tOn", false); masterP = o.optString("mP", ""); o.optJSONArray("tone")?.let { a -> for (i in 0 until min(4, a.length())) tone[i] = a.optDouble(i, 0.0) }; toneSoft = o.optDouble("tSoft", 0.5); toneSoftOn = o.optBoolean("tSoftOn", false); toneLoud = o.optDouble("tLoud", 0.0); smartLoudAmt = o.optDouble("sLdA", 1.0); ldBase = o.optDouble("ldB", 0.0); dynHead = o.optDouble("dynH", 0.0); headKeep = o.optBoolean("hKeep", false); headMan = o.optBoolean("hMan", false); eqChip = o.optBoolean("eqChip", false); chipFx = o.optBoolean("chipFx", false); dynAuto = o.optBoolean("dynA2", false); bbOn = o.optBoolean("bbOn", false); bbHz = o.optDouble("bbHz", 54.0); bbDb = o.optDouble("bbDb", 6.0); bbW = o.optInt("bbW", 1); bbSmart = o.optBoolean("bbSm", false); vBass = o.optDouble("vB", 0.0); bands32 = o.optBoolean("b32", true)
        chipHead = o.optBoolean("chipHd", false)
        o.optJSONObject("bassFx")?.let { bass.fromJson(it) }
        space.fromJson(o.optJSONObject("space") ?: JSONObject()); ir.fromJson(o.optJSONObject("ir")); ddc = o.optString("ddc", ""); xfeed = o.optInt("xf", 0).coerceIn(0, 3)
        monoHz = o.optDouble("mono", 120.0).let { if (it.isNaN()) 120.0 else it.coerceIn(0.0, 300.0) }; sideHi = o.optDouble("sHi", 3.0).let { if (it.isNaN()) 3.0 else it.coerceIn(-6.0, 9.0) }
        widthOn = o.optBoolean("wOn", o.has("mono") && (monoHz > 1 || kotlin.math.abs(sideHi) > 0.05))   // старые сохранения: было выставлено — включено
        hfr = o.optDouble("hfr", 0.5).let { if (it.isNaN()) 0.5 else it.coerceIn(0.0, 1.0) }; hfrOn = o.optBoolean("hfrOn", o.has("hfr") && hfr > 0.001); run { fun d(k: String) = o.optDouble(k, o.optDouble("rvv", 0.6)).let { if (it.isNaN()) 0.6 else it.coerceIn(0.0, 1.0) }   // «rvv» — общий из 1.0.75
            val old = o.optBoolean("rvvOn", false); rvLo = d("rvL"); rvMid = d("rvM"); rvLoOn = o.optBoolean("rvLOn", old); rvMidOn = o.optBoolean("rvMOn", old) }; deEss = o.optDouble("dess", 0.0).let { if (it.isNaN()) 0.0 else it.coerceIn(0.0, 1.0) }; normOn = o.optBoolean("norm", false); normDown = o.optBoolean("normD", false); normTarget = o.optDouble("normT", -16.0).let { if (it.isNaN()) -16.0 else it.coerceIn(-24.0, -8.0) }
        earOn = o.optBoolean("earOn", false); earL.fill(0.0); earR.fill(0.0)
        o.optJSONArray("earL")?.let { a -> for (i in 0 until min(10, a.length())) earL[i] = a.optDouble(i, 0.0).let { v -> if (v.isNaN()) 0.0 else v.coerceIn(-12.0, 12.0) } }
        o.optJSONArray("earR")?.let { a -> for (i in 0 until min(10, a.length())) earR[i] = a.optDouble(i, 0.0).let { v -> if (v.isNaN()) 0.0 else v.coerceIn(-12.0, 12.0) } }
        o.optJSONObject("comp")?.let { c -> comp.on = c.optBoolean("on", true); comp.thr = c.optDouble("thr", -18.0); comp.ratio = c.optDouble("ratio", 3.0); comp.atk = c.optDouble("atk", 12.0); comp.rel = c.optDouble("rel", 180.0); comp.knee = c.optDouble("knee", 6.0); comp.post = c.optDouble("post", 3.0); comp.getX(c) }
        o.optJSONObject("lim")?.let { c -> lim.on = c.optBoolean("on", true); lim.ceil = c.optDouble("ceil", -1.0); lim.rel = c.optDouble("rel", 60.0); lim.look = c.optDouble("look", 5.0); lim.getX(c) }
        // 1.0.56: потолок −4 дБ, который ставили пресеты «на всякий случай», возвращается к потолку самого пресета лимитера
        //  (запас под усилитель теперь делает лимитер сам — на большой громкости). Иначе пресеты звучали на 3,5 дБ тише
        if (!o.optBoolean("ceilMig", false) && kotlin.math.abs(lim.ceil + 4.0) < 0.01) LimPresets.list.firstOrNull { it.id == lim.preset }?.let { q -> lim.ceil = q.ceil; lim.drive = q.drive }
        sceneOn = o.optBoolean("sceneOn", true); matrix4 = o.optBoolean("m4", false); matrixKind = o.optString("mk", if (o.has("m4")) "classic" else "soft"); matrixPos = o.optString("mpos", "fixed"); matrixDelay = o.optString("mdl", "wire"); ai = o.optBoolean("ai", false); trimFixed = o.optBoolean("trF", false); aiDepth = o.optDouble("aiD", 0.6); listen = o.optString("lis", "car"); hpFront = o.optDouble("hpF", 30.0); hpRear = o.optDouble("hpR", 110.0); hpRot = o.optDouble("hpRot", 0.0); hpReset(); arr4("hpO", hpOff); arr4("hpD", hpDist); for (i in 0..3) { hpOff[i] = hpOff[i].let { if (it.isNaN()) 0.0 else it.coerceIn(-180.0, 180.0) }; hpDist[i] = hpDist[i].let { if (it.isNaN() || it <= 0) 1.0 else it.coerceIn(0.5, 1.6) } }; hpRoom = o.optDouble("hpRoom", 0.25)
        o.optJSONArray("hpC")?.let { a -> for (i in 0 until min(4, a.length())) a.optJSONObject(i)?.let { c -> hpCorners[i].db = c.optDouble("db", 0.0); hpCorners[i].inv = c.optBoolean("inv"); hpCorners[i].mute = c.optBoolean("mute"); hpCorners[i].procFrom(c) } }; o.optJSONArray("calPan")?.let { a -> for (i in 0 until min(4, a.length())) calPan[i] = a.optDouble(i, calPan[i]) }; o.optJSONArray("calPh")?.let { a -> for (i in 0 until min(4, a.length())) calPh[i] = a.optDouble(i, calPh[i]) }; outCh = o.optInt("och", 2); quadWay = o.optString("qWay", "quad"); quadRes = o.optJSONObject("qRes") ?: JSONObject(); runCatching { Out.quadActive = outCh == 4; Out.wayId = quadWay }; fader = o.optDouble("fad", 0.0); bassHz = o.optDouble("bassHz", 100.0); o.optJSONArray("siteCh")?.let { a -> for (i in 0 until min(4, a.length())) siteCh[i] = a.optJSONObject(i) }; siteChSig = o.optString("siteChSig", ""); siteChPreset = o.optString("siteChP", ""); siteChList = o.optJSONArray("siteChL") ?: JSONArray(); autoLevel = o.optBoolean("alev2", false); sceneShift = 0.0; sceneDepth = 0.0; allSpk.clear(); o.optJSONArray("allSpk")?.let { a -> for (n in 0 until a.length()) a.optJSONObject(n)?.let { s -> allSpk.add(Params.Spk(s.optString("ch"), s.optString("type"), s.optString("size"), s.optDouble("x"), s.optDouble("y"), s.optDouble("z"))) } }; o.optJSONArray("sOffS")?.let { a -> for (i in 0 until min(4, a.length())) sceneOff[i] = a.optInt(i, 0) }; sceneStep = o.optInt("sStepS", 1).coerceIn(1, 10); midDb = o.optDouble("midDb", 0.0); vcOn = o.optBoolean("vcOn", false); levelComp = o.optBoolean("lcomp", true); width = o.optDouble("width", 1.0); sceneDepth = o.optDouble("sDepth", 0.0); Out.quadActive = outCh == 4; separation = o.optDouble("sep", 0.8)
        o.optJSONArray("corners")?.let { a -> for (i in 0 until min(4, a.length())) { val c = a.optJSONObject(i) ?: continue; corners[i].ms = c.optDouble("ms", 0.0); corners[i].db = c.optDouble("db", 0.0); corners[i].inv = c.optBoolean("inv"); corners[i].mute = c.optBoolean("mute"); corners[i].procFrom(c) } }
        o.optJSONArray("sSpk")?.let { a -> siteAll.clear(); for (n in 0 until a.length()) a.optJSONObject(n)?.let { siteAll.add(Params.Spk.of(it)) } }
        o.optJSONArray("aSpk")?.let { a -> allSpk.clear(); for (n in 0 until a.length()) a.optJSONObject(n)?.let { allSpk.add(Params.Spk.of(it)) } }
        if (o.has("spkMv")) spkMoved = o.optBoolean("spkMv")
        subN = o.optInt("subN", 0).coerceIn(0, 2); subRole = o.optString("subR", "sub")
        o.optJSONArray("subs")?.let { a -> for (i in 0 until min(2, a.length())) { val c = a.optJSONObject(i) ?: continue; subs[i].ms = c.optDouble("ms", 0.0); subs[i].db = c.optDouble("db", 0.0); subs[i].inv = c.optBoolean("inv"); subs[i].mute = c.optBoolean("mute"); subs[i].procFrom(c) } }
        siteExtraMs.clear(); o.optJSONObject("sxMs")?.let { x -> for (k in x.keys()) siteExtraMs[k] = x.optDouble(k) }
        bufferFrames = o.optInt("buf", 512); autoStart = o.optBoolean("auto", true); radioMax = o.optInt("rmax", 40); radioClip = o.optInt("rclip", 33)
        o.optJSONArray("forced")?.let { a -> forced.clear(); for (i in 0 until a.length()) forced.add(a.optString(i)) }
        o.optJSONArray("spk")?.let { a -> for (i in 0 until min(4, a.length())) a.optJSONArray(i)?.let { v -> for (k in 0..2) spk[i][k] = v.optDouble(k, spk[i][k]) } } 
        o.optJSONArray("spkOk")?.let { a -> for (i in 0 until min(4, a.length())) spkOk[i] = a.optBoolean(i, true) }
        o.optJSONArray("head")?.let { v -> for (k in 0..2) head[k] = v.optDouble(k, head[k]) }
        o.optJSONArray("siteHead")?.let { v -> for (k in 0..2) siteHead[k] = v.optDouble(k, siteHead[k]) }
        o.optJSONArray("siteSpk")?.let { a -> for (i in 0 until min(4, a.length())) a.optJSONArray(i)?.let { v -> for (k in 0..2) siteSpk[i][k] = v.optDouble(k, siteSpk[i][k]) } }
        spkMoved = o.optBoolean("spkMv", false)
        sideRef = o.optString("sideRef", "front"); siteTemp = o.optDouble("siteTemp", Double.NaN); carW = o.optDouble("carW", 1.8); carL = o.optDouble("carL", 4.3); delaySrc = o.optString("dsrc", "site"); tempC = o.optDouble("temp", 15.0); loopOut = o.optString("lout", "media"); loopVolMode = o.optString("lvm", "auto"); outGainDb = o.optDouble("ogain", 0.0); volPresets = o.optJSONArray("volP") ?: JSONArray(); loopVolPost = o.optInt("lvp", -1); loopVolEv = o.optInt("lve", 0); useGlobal = o.optBoolean("glob", false); androidFx = o.optBoolean("afx", true); appPresets.clear(); o.optJSONArray("appPre")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { appPresets.add(it) } }; sitePresets = o.optJSONArray("sitePre") ?: JSONArray(); siteStyle = o.optString("siteStyle", ""); submixBad = o.optBoolean("sxBad2"); submixOk = o.optBoolean("sxOk"); loopBad = o.optBoolean("lpBad2"); loopOk = o.optBoolean("lpOk"); autostartDone = o.optBoolean("asd"); pinnedDone = o.optBoolean("pin")
        o.optJSONObject("sComp")?.let { c -> siteComp.thr = c.optDouble("thr", -18.0); siteComp.ratio = c.optDouble("ratio", 3.0); siteComp.atk = c.optDouble("atk", 12.0); siteComp.rel = c.optDouble("rel", 180.0); siteComp.knee = c.optDouble("knee", 6.0); siteComp.post = c.optDouble("post", 3.0) }
        o.optJSONObject("sLim")?.let { c -> siteLim.ceil = c.optDouble("ceil", -1.0); siteLim.rel = c.optDouble("rel", 60.0) }
        arr4("sMs", siteMs); arr4("sDb", siteDb)
        carName = o.optString("car", ""); lastSiteSync = o.optLong("sync", 0L); siteEqName = o.optString("eqName", "")
        // сохранение до сборки 184 (нет отметки) — динамику каналов от пресета сайта выключить; кусок без каналов — не трогать
        if (o.has("corners")) { chDynMig = o.optBoolean("chDynM", false); chDynMigrate() }
        clampAll(); repairNumbers(); hpDq()
    }
    /** Всё, что звучит, — в разумных пределах. Настройки приходят не только из ползунков: старые копии, пульт, сайт, ручная правка файла.
     *  Подъём на +1000 дБ, потолок лимитера +60 дБ или NaN давали «не число» или перегруз сразу за 0 дБ — звук пропадал или хрипел.
     *  Значения из ползунков в эти пределы входят — для них ничего не меняется. */
    fun Params.clampAll() {
        fun c(v: Double, lo: Double, hi: Double, def: Double) = if (v.isFinite()) v.coerceIn(lo, hi) else def
        fun arr(a: DoubleArray, lo: Double, hi: Double) { for (i in a.indices) a[i] = c(a[i], lo, hi, 0.0) }
        preGain = c(preGain, -48.0, 24.0, 0.0); outGainDb = c(outGainDb, -40.0, 24.0, 0.0); dynHead = c(dynHead, 0.0, 24.0, 0.0)
        bstCap = c(bstCap, 6.0, 30.0, 24.0)
        ldBase = c(ldBase, -6.0, 12.0, 0.0); smartLoudAmt = c(smartLoudAmt, 0.0, 3.0, 1.0); bbDb = c(bbDb, -12.0, 18.0, 6.0); bbHz = c(bbHz, 20.0, 300.0, 54.0)
        vBass = c(vBass, 0.0, 1.0, 0.0); width = c(width, 0.0, 3.0, 1.0); midDb = c(midDb, -24.0, 12.0, 0.0); hfr = c(hfr, 0.0, 1.0, 0.5); deEss = c(deEss, 0.0, 2.0, 0.0)
        normTarget = c(normTarget, -40.0, -3.0, -16.0); dynEqAmt = c(dynEqAmt, 0.0, 2.0, 1.0); toneSoft = c(toneSoft, 0.0, 1.0, 0.5); monoHz = c(monoHz, 0.0, 500.0, 120.0); sideHi = c(sideHi, -12.0, 12.0, 3.0)
        // углы виртуальных динамиков наушников: огромное значение из испорченного файла давало «не число» в звуке (стресс-проверка 1e308)
        hpFront = c(hpFront, 0.0, 90.0, 30.0); hpRear = c(hpRear, 90.0, 180.0, 110.0); hpRot = c(hpRot, -180.0, 180.0, 0.0); for (i in hpOff.indices) hpOff[i] = c(hpOff[i], -180.0, 180.0, 0.0)
        sceneShift = c(sceneShift, -1.0, 1.0, 0.0); sceneDepth = c(sceneDepth, -1.0, 1.0, 0.0); fader = c(fader, -1.0, 1.0, 0.0); separation = c(separation, 0.0, 1.0, 0.8); aiDepth = c(aiDepth, 0.0, 1.0, 0.6)
        arr(tone, -12.0, 12.0); arr(userN, -24.0, 24.0); arr(user, -24.0, 24.0); arr(lrDiff, -24.0, 24.0); arr(siteDsp, -30.0, 30.0); arr(sitePv, -30.0, 30.0); arr(hpEq, -30.0, 30.0)
        comp.thr = c(comp.thr, -80.0, 0.0, -18.0); comp.ratio = c(comp.ratio, 1.0, 100.0, 3.0); comp.atk = c(comp.atk, 0.01, 1000.0, 12.0); comp.rel = c(comp.rel, 1.0, 10000.0, 180.0)
        comp.knee = c(comp.knee, 0.0, 30.0, 6.0); comp.post = c(comp.post, -24.0, 24.0, 0.0); comp.mix = c(comp.mix, 0.0, 1.0, 1.0); comp.scHp = c(comp.scHp, 0.0, 1000.0, 0.0)
        lim.ceil = c(lim.ceil, -30.0, 0.0, -1.0); lim.rel = c(lim.rel, 1.0, 5000.0, 60.0); lim.look = c(lim.look, 0.0, 20.0, 5.0); lim.drive = c(lim.drive, 0.0, 12.0, 0.0)
        lim.hold = c(lim.hold, 0.0, 50.0, 0.0); lim.soft = c(lim.soft, 0.0, 1.0, 0.0)
        bass.run { thr = c(thr, -80.0, 0.0, -18.0); ratio = c(ratio, 1.0, 50.0, 3.0); atk = c(atk, 0.1, 500.0, 10.0); rel = c(rel, 5.0, 5000.0, 150.0); knee = c(knee, 0.0, 30.0, 6.0)
            post = c(post, -12.0, 18.0, 0.0); boost = c(boost, -12.0, 18.0, 0.0); sub = c(sub, -12.0, 18.0, 0.0); cap = c(cap, 0.0, 30.0, 12.0); fc = c(fc, 20.0, 400.0, 100.0)
            subsonic = c(subsonic, 0.0, 120.0, 0.0); warm = c(warm, 0.0, 100.0, 0.0); smooth = c(smooth, 0.0, 100.0, 0.0); boomCut = c(boomCut, -24.0, 0.0, 0.0)
            boomF = c(boomF, 30.0, 400.0, 120.0); boomQ = c(boomQ, 0.1, 10.0, 1.0); limRel = c(limRel, 1.0, 2000.0, 100.0)
            limAtk = c(limAtk, 0.5, 30.0, 4.0); limHold = c(limHold, 0.0, 100.0, 35.0); limSoft = c(limSoft, 0.0, 100.0, 0.0); ceil = c(ceil, -24.0, 0.0, -1.0) }
        for (k in corners + subs + hpCorners) { k.ms = c(k.ms, 0.0, 100.0, 0.0); k.db = c(k.db, -60.0, 12.0, 0.0); k.bb = c(k.bb, -12.0, 18.0, 0.0); k.bbHz = c(k.bbHz, 20.0, 300.0, 60.0)
            k.soft = c(k.soft, 0.0, 24.0, 0.0); k.hp = c(k.hp, 0.0, 20000.0, 0.0); k.lp = c(k.lp, 0.0, 22000.0, 0.0); arr(k.eq, -24.0, 24.0)
            k.cThr = c(k.cThr, -80.0, 0.0, -18.0); k.cRat = c(k.cRat, 1.0, 100.0, 2.0); k.cAtt = c(k.cAtt, 0.01, 1000.0, 10.0); k.cRel = c(k.cRel, 1.0, 10000.0, 150.0)
            k.lCeil = c(k.lCeil, -30.0, 0.0, -1.0); k.lvl = c(k.lvl, -30.0, 12.0, 0.0); k.cPost = c(k.cPost, -24.0, 24.0, 0.0); k.lRel = c(k.lRel, 1.0, 5000.0, 60.0) }
    }

    /**
     * Данные с сайта (window.MYF): EQ стиля на частотах сайта, Precise Volume (31 точка), компрессор/лимитер стиля,
     * задержки каналов (мс), шкала магнитолы. Всё переводится в 31 полосу ISO.
     */
    fun Params.applySite(j: JSONObject) {
        val eq = j.optJSONObject("eq")
        if (eq != null) {
            val f = eq.optJSONArray("f"); val g = eq.optJSONArray("g")
            if (f != null && g != null && f.length() >= 2 && g.length() >= 2) {
                val n = min(f.length(), g.length())
                val fx = DoubleArray(n) { f.optDouble(it) }; val gx = DoubleArray(n) { g.optDouble(it) }
                for (i in 0 until 31) siteDsp[i] = Params.interpLog(fx, gx, ISO31[i])
            }
            // точная кривая магнитолы так, как её считает сайт: колокола с их Q + бас-буст магнитолы (bg) — а не просто точки полос
            eq.optJSONArray("hu")?.let { h -> if (h.length() == 31) for (i in 0 until 31) siteDsp[i] = h.optDouble(i, siteDsp[i]) }
            siteEqName = eq.optString("name", siteEqName)
            siteFreqs = eq.optJSONArray("f")
        }
        j.optJSONArray("styles")?.let { if (it.length() > 0) sitePresets = it }
        siteStyle = j.optString("style", siteStyle)
        j.optJSONArray("pv")?.let { pv ->
            if (pv.length() >= 2) {
                val n = pv.length(); val fx = DoubleArray(n); val gx = DoubleArray(n)
                for (i in 0 until n) { val p = pv.optJSONArray(i) ?: continue; fx[i] = p.optDouble(0); gx[i] = p.optDouble(1) }
                // свою кривую, вставленную в приложении, сайт не затирает
                if (pvSrc != "file") { for (i in 0 until 31) sitePv[i] = Params.interpLog(fx, gx, ISO31[i]); pvSrc = "site"; pvName = j.optString("pvName", "").ifEmpty { "с сайта" } }
            }
        }
        if (pvEmpty()) pvBuiltin()
        j.optJSONObject("comp")?.let { c ->
            comp.thr = c.optDouble("thr", comp.thr); comp.atk = c.optDouble("atk", comp.atk); comp.rel = min(1000.0, c.optDouble("rel", comp.rel))
            comp.knee = c.optDouble("knee", comp.knee); comp.post = c.optDouble("post", comp.post)
            c.optString("ratio").takeIf { it.contains(":") }?.split(":")?.firstOrNull()?.toDoubleOrNull()?.let { comp.ratio = it }
        }
        siteComp.thr = comp.thr; siteComp.ratio = comp.ratio; siteComp.atk = comp.atk; siteComp.rel = comp.rel; siteComp.knee = comp.knee; siteComp.post = comp.post
        j.optJSONObject("lim")?.let { c -> lim.ceil = c.optDouble("thr", lim.ceil); lim.rel = c.optDouble("rel", lim.rel) }
        siteLim.ceil = lim.ceil; siteLim.rel = lim.rel
        j.optJSONArray("spk")?.let { a ->
            val keys = arrayOf("FL", "FR", "RL", "RR")
            for (i in 0..3) {
                // основной динамик угла: СЧ/НЧ (не пищалка), иначе любой на этом канале; несколько — среднее
                val all = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("ch") == keys[i] }
                val mid = all.filter { it.optString("type") == "nch" }.ifEmpty { all }
                spkOk[i] = mid.isNotEmpty()
                if (mid.isNotEmpty()) for (k in 0..2) siteSpk[i][k] = mid.map { it.optDouble(arrayOf("x", "y", "z")[k]) }.average()
            }
            // все динамики — для схемы и расчёта (на канале их бывает несколько: динамик + овал, мид + пищалка)
            siteAll.clear()
            for (n in 0 until a.length()) a.optJSONObject(n)?.let { s -> siteAll.add(Params.Spk.of(s)) }
            // динамики, сдвинутые в приложении, сайт не перетирает
            if (!spkMoved) { for (i in 0..3) for (k in 0..2) spk[i][k] = siteSpk[i][k]; allSpk.clear(); allSpk.addAll(siteAll) }
        }
        j.optJSONObject("lis")?.let { l -> siteHead[0] = l.optDouble("x", siteHead[0]); siteHead[1] = l.optDouble("y", siteHead[1]); siteHead[2] = l.optDouble("z", siteHead[2]) }
        j.optJSONObject("dims")?.let { d -> carW = d.optDouble("W", carW); carL = d.optDouble("L", carL) }
        // температура с сайта не затирает ползунок приложения: берём её, только когда на сайте её поменяли
        j.optDouble("temp", Double.NaN).let { t -> if (!t.isNaN() && t != siteTemp) { siteTemp = t; tempC = t } }
        j.optJSONObject("delays")?.let { d -> val keys = arrayOf("FL", "FR", "RL", "RR"); for (i in 0..3) if (d.has(keys[i])) siteMs[i] = d.optDouble(keys[i], 0.0)
            // каналы сайта сверх 4 углов: саб на своём канале (SB), пищалки на своих (TL/TR)
            siteExtraMs.clear(); for (k in listOf("SB", "TL", "TR")) if (d.has(k)) siteExtraMs[k] = d.optDouble(k, 0.0) }
        // «trim» на сайте — поправка ЗАДЕРЖКИ в мс (уже внутри задержек сайта), а не уровень. Раньше она ошибочно становилась
        // уровнем канала в дБ — каналы тихли/громчали на эти «дБ». Уровни с сайта не приходят: 0
        for (i in 0..3) siteDb[i] = 0.0
        if (delaySrc == "site") {
            j.optJSONObject("delays")?.let { d ->
                val keys = arrayOf("FL", "FR", "RL", "RR")
                for (i in 0..3) if (d.has(keys[i])) corners[i].ms = d.optDouble(keys[i], corners[i].ms)
            }
            if (subN > 0) subFromSite()
            for (k in 0..2) head[k] = siteHead[k]
        } else if (delaySrc == "head") headDelays()
        if (!trimFixed) { trimFixed = true; j.optJSONObject("trim")?.let { t -> val keys = arrayOf("FL", "FR", "RL", "RR"); for (i in 0..3) if (t.has(keys[i]) && kotlin.math.abs(corners[i].db - t.optDouble(keys[i], 0.0)) < 1e-6) corners[i].db = 0.0 } }
        // фильтры сайта (ФВЧ фронта/тыла) — это настройки МАГНИТОЛЫ; в каналы приложения не переносим, иначе срез сложится дважды
        j.optJSONObject("my")?.let { my -> if (my.has("vmax")) radioMax = my.optInt("vmax", radioMax); if (my.has("clipU")) radioClip = my.optInt("clipU", radioClip) }
        // обработка каналов с сайта (пресеты каналов): применяется, когда на сайте что-то поменяли
        j.optJSONObject("chp")?.let { c ->
            val arr = c.optJSONArray("ch")
            if (arr != null && arr.length() >= 4) {
                for (i in 0..3) siteCh[i] = arr.optJSONObject(i)
                siteChPreset = c.optString("p", "")
                val sig = arr.toString()
                if (sig != siteChSig) { siteChSig = sig; for (i in 0..3) siteCh[i]?.let { siteProc(corners[i], it) } }
            }
        }
        j.optJSONArray("chpList")?.let { siteChList = it }
        carName = j.optString("car", carName)
        lastSiteSync = System.currentTimeMillis()
        clampAll()   // пришло с сайта / из пресета — те же пределы, что и при загрузке
    }

    /** Стиль сайта → кривая DSP (31 полоса) и компрессор. */
    fun Params.applySiteStyle(st: JSONObject, fq: JSONArray?) {
        val g = st.optJSONArray("g") ?: return
        val f = fq ?: return
        val n = min(f.length(), g.length()); if (n < 2) return
        val fx = DoubleArray(n) { f.optDouble(it) }; val gx = DoubleArray(n) { g.optDouble(it) }
        for (i in 0 until 31) siteDsp[i] = Params.interpLog(fx, gx, ISO31[i])
        siteEqName = st.optString("name", siteEqName); siteStyle = st.optString("k", siteStyle)
        st.optJSONObject("comp")?.let { c -> comp.thr = c.optDouble("thr", comp.thr); comp.atk = c.optDouble("atk", comp.atk); comp.rel = min(1000.0, c.optDouble("rel", comp.rel)); comp.knee = c.optDouble("knee", comp.knee); comp.post = c.optDouble("post", comp.post)
            c.optString("ratio").takeIf { it.contains(":") }?.split(":")?.firstOrNull()?.toDoubleOrNull()?.let { comp.ratio = it } }
        clampAll()   // пришло с сайта / из пресета — те же пределы, что и при загрузке
    }
    fun Params.loadVol(o: JSONObject) {
        outGainDb = o.optDouble("g", outGainDb); loopVolMode = o.optString("lvm", loopVolMode); preGain = o.optDouble("pre", preGain)
        o.optJSONObject("comp")?.let { c -> comp.on = c.optBoolean("on", comp.on); comp.thr = c.optDouble("thr", comp.thr); comp.ratio = c.optDouble("ratio", comp.ratio); comp.atk = c.optDouble("atk", comp.atk); comp.rel = c.optDouble("rel", comp.rel); comp.knee = c.optDouble("knee", comp.knee); comp.post = c.optDouble("post", comp.post); comp.getX(c) }
        o.optJSONObject("lim")?.let { c -> lim.on = c.optBoolean("on", lim.on); lim.ceil = c.optDouble("ceil", lim.ceil); lim.rel = c.optDouble("rel", lim.rel); lim.getX(c) }
        clampAll()   // пришло с сайта / из пресета — те же пределы, что и при загрузке
    }
    fun Params.loadPreset(o: JSONObject) {
        nBands = o.optInt("n", 31).coerceIn(10, 32); userN = DoubleArray(nBands) { o.optJSONArray("u")?.optDouble(it, 0.0) ?: 0.0 }
        o.optJSONArray("dsp")?.let { a -> for (i in 0 until min(31, a.length())) siteDsp[i] = a.optDouble(i, 0.0) }
        preGain = o.optDouble("pre", preGain)
        o.optJSONObject("comp")?.let { c -> comp.on = c.optBoolean("on", true); comp.thr = c.optDouble("thr", comp.thr); comp.ratio = c.optDouble("ratio", comp.ratio); comp.atk = c.optDouble("atk", comp.atk); comp.rel = c.optDouble("rel", comp.rel); comp.knee = c.optDouble("knee", comp.knee); comp.post = c.optDouble("post", comp.post); comp.getX(c) }
        o.optJSONObject("lim")?.let { c -> lim.on = c.optBoolean("on", true); lim.ceil = c.optDouble("ceil", lim.ceil); lim.rel = c.optDouble("rel", lim.rel); lim.getX(c) }
        siteEqName = o.optString("name")
        clampAll()   // пришло с сайта / из пресета — те же пределы, что и при загрузке
    }

    /** Настройки движка для «Прямого управления»: только то, чего нет в чипе и эффектах Android; эквалайзер (с подъёмом «Баса» и тембром),
     *  компрессор, сцену и каналы делают они — движок их не повторяет (без двойной обработки). */
    /** Движок без своего компрессора — его делает Android (androidDynLoop). Лимитер движка остаётся: после Android идут EQ и подъёмы движка,
     *  потолок нужен (при «Android» лимитер Android стоит раньше — двойной, но безвредный). */
    fun Params.withoutComp(): Params = Params().also { q -> runCatching { q.fromJson(org.json.JSONObject(toJson().toString())) }; q.comp.on = false; q.compByAndroid = comp.on
        q.chipCurve = chipCurve; q.dynCurveX = dynCurveX; q.solo = solo; q.huChip = huChip; q.huDly = huDly; q.masterP = masterP }   // несохраняемое — как у оригинала
    fun Params.extrasOnly(): Params = Params().also { q -> space.copyTo(q.space); q.ddc = ddc; q.hfr = hfr; q.hfrOn = hfrOn; q.rvLo = rvLo; q.rvLoOn = rvLoOn; q.rvMid = rvMid; q.rvMidOn = rvMidOn; q.normOn = normOn; q.normTarget = normTarget; q.normDown = normDown; q.monoHz = monoHz; q.sideHi = sideHi; q.widthOn = widthOn
        // «Голос (центр)», «Ширина» и антишипение — только движок (ни чип, ни Android их не умеют): раньше в «Прямом управлении» они молча
        // пропадали, и пресеты от ИИ с ними («Клуб», «Кино», «Широкая сцена», «Рэп: голос вперёд») звучали не так, как задуманы
        q.deEss = deEss
        q.enabled = true; q.direct = false; q.listen = "car"; q.sceneOn = false; q.matrix4 = false; q.ai = false; q.outCh = 2; q.huDelay = false; q.eqLin = false; q.eqChip = false; q.chipFx = false
        q.toneOn = false; q.comp.on = false; q.autoGain = false; q.autoHead = false; q.dynHead = 0.0; q.dynAuto = false
        q.preGain = 0.0; q.outGainDb = 0.0; q.useDsp = false; q.usePv = false; q.vcOn = vcOn; q.midDb = midDb; q.width = width; q.levelComp = false; q.mode = mode
        // «Бас»: подъём и саб уже в эквалайзере чипа/Android — здесь только его динамика и фильтры (мягкость, против гула, компрессор, лимитер, тепло)
        // «Бас» движком целиком (выбор в его карточке) — и подъём тоже здесь, до его компрессора и защиты динамиков
        q.bass.fromJson(bass.toJson()); if (!bassEng) { q.bass.boost = 0.0; q.bass.sub = 0.0 }
        // тембр движком целиком: с мягкостью и своей тонкомпенсацией (в кривой чипа/Android их нет)
        if (toneEng && toneOn) { q.toneOn = true; for (i in 0..3) q.tone[i] = tone[i]; q.toneSoft = toneSoft; q.toneSoftOn = toneSoftOn; q.toneLoud = toneLoud }
        q.vBass = vBass
        // динамический EQ — добавка движка: кривую делает чип/Android, полосы по ходу музыки — движок
        // «поверх» — полосы «curve» видят кривую, которую играет DSP магнитолы; «сам по себе» — кривая там ровная, пресеты в 1,5 раза сильнее
        q.eqDyn = eqDyn; q.dynEqP = dynEqP; q.dynEqAmt = dynEqAmt; q.dynEqOver = dynEqOver || !ShizukuBridge.looping
        q.dynCurveX = if (eqDyn && eqChipNow()) runCatching { directCurve() }.getOrNull() else null
        // Loudness и бас-буст: если их не делает чип — делает движок
        val ld = !chipFxNow(); q.smartLoud = smartLoud && !ldChipNow(); q.smartLoudAmt = smartLoudAmt; q.ldBase = ldBase; q.bbOn = bbOn && ld; q.bbDb = bbDb; q.bbHz = bbHz; q.bbW = bbW; q.bbSmart = bbSmart
        // «Добавка поверх чипа» (ldHybrid): чип — своё, движок — только добавку (раньше в «Прямом» её не делал никто)
        if (ldHybrid()) { q.smartLoud = true; q.smartLoudAmt = (smartLoudAmt - 1.0).coerceAtLeast(0.0); q.ldBase = 0.0 }
        // петли нет — движок обрабатывает только встроенный плеер, а его звук проходит ещё и общий эффект Android, в котором уже
        // Loudness, бас-буст и срез инфранизких (SessionFx.fxTarget): здесь их нет, иначе плеер получал их дважды
        if (!ShizukuBridge.looping && androidFx && SessionFx.hasGlobal()) { if (!ldHybrid()) q.smartLoud = false; q.bbOn = false; q.bass.subsonic = 0.0 }
        // движок добавляет громкость (бас, Loudness) — свой лимитер, чтобы не перегрузить; иначе — только защита на выходе
        val adds = q.smartLoud || q.bbOn || q.vBass > 0.02 || q.bass.on || space.active() || vcActive() || (q.toneOn && q.tone.any { it > 0.05 })
        q.lim.on = false; if (adds) { q.lim.on = true; q.lim.ceil = lim.ceil; q.lim.rel = lim.rel; q.lim.look = lim.look }
        // компрессор и лимитер — движком (выбор «Движок» в их карточках): целиком, со всем, чего нет у эффектов Android; Android их тогда не делает
        if (dynEng) { comp.copyTo(q.comp); if (lim.on) lim.copyTo(q.lim) }
        // «Android + движок»: сжимает Android, лимитер целиком (с мягкостью, просмотром вперёд, лимитером низа) — движок после него
        else if (dynPart && lim.on) lim.copyTo(q.lim) }
