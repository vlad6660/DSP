package app.carsound

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/** «📸 Снимки экрана»: приложение само открывает главные экраны и сохраняет их снимки в «Изображения/DSP» (Pictures/DSP).
 *  На многих магнитолах нет кнопки скриншота, а для темы на форуме (4PDA) нужны настоящие снимки экрана, не картинки.
 *  Снимок — PixelCopy: ровно то, что нарисовано в окне приложения (строку уведомлений рисует система — её на снимке нет).
 *  Настройки звука не меняются: открываются только страницы и вкладки; в конце — возврат туда, где был. */
object Shots {
    @Volatile var running = false
    /** Что снимать: имя файла, что открыть, (необязательно) что сделать, когда страница встала. */
    class Step(val name: String, val open: MainActivity.() -> Unit, val then: (MainActivity.() -> Unit)? = null)
}

fun MainActivity.shotTour() {
    if (Shots.running) return
    Shots.running = true
    val h = Handler(Looper.getMainLooper())
    val backPage = page; val backTab = soundTab; val backSub = HashMap(subSel); val backHead = dashHeadOpen
    val ver = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: ""
    val steps = listOf(
        Shots.Step("scena", { closeSheet(false); dashHeadOpen = false; navGo("dash") }),
        Shots.Step("scena_knopki", { dashShade?.setOpenNow(true); dashHeadOpen = true }),
        Shots.Step("dinamika_limiter", { dashHeadOpen = false; subSel["dyn"] = "Лимитер"; navGo("sound:comp") }),
        Shots.Step("presety_maksimum_basa", { navGo("presets") }, { scrollToText(L.t(AiPresets.CAT_MAX).substringAfter("·").trim()) }),
        Shots.Step("bas", { subSel["bass"] = "Бас"; navGo("sound:bass") }),
        Shots.Step("ekvalaizer", { subSel["eq"] = "Кривая"; navGo("sound:eq") }))
    runCatching { android.widget.Toast.makeText(applicationContext, L.t("Снимаю экраны — около 10 секунд, ничего не нажимай"), android.widget.Toast.LENGTH_LONG).show() }
    var saved = 0
    fun finish() {
        Shots.running = false
        if (isFinishing || isDestroyed) return
        runCatching { subSel.clear(); subSel.putAll(backSub); dashHeadOpen = backHead
            if (backPage == "sound") navGo("sound:$backTab") else navGo(backPage) }
        Tip.show(this, if (saved > 0) L.t("Готово: снимков") + " $saved — " + L.t("«Изображения/DSP» (Pictures/DSP) в галерее или файлах") else L.t("Не получилось сохранить снимки"), true)
    }
    fun step(i: Int) {
        if (i >= steps.size || isFinishing || isDestroyed) { finish(); return }
        val s = steps[i]
        runCatching { s.open(this) }
        // страница строится и проявляется (до 0,25 с), графики набирают живые данные — ждём, потом (если надо) прокрутка
        h.postDelayed({
            runCatching { s.then?.invoke(this) }
            h.postDelayed({
                capture { bmp ->
                    if (bmp == null) { h.post { step(i + 1) }; return@capture }
                    Thread {
                        if (saveShot(bmp, "DSP_${ver}_${i + 1}_${s.name}")) saved++
                        bmp.recycle(); h.post { step(i + 1) }
                    }.start()
                }
            }, if (s.then != null) 600L else 200L)
        }, 1100L)
    }
    h.post { step(0) }
}

/** Снимок окна приложения (то, что на экране). null — не вышло. */
private fun MainActivity.capture(done: (Bitmap?) -> Unit) {
    val dv = window?.decorView
    if (dv == null || dv.width <= 0 || dv.height <= 0) { done(null); return }
    val bmp = runCatching { Bitmap.createBitmap(dv.width, dv.height, Bitmap.Config.ARGB_8888) }.getOrNull() ?: run { done(null); return }
    runCatching {
        android.view.PixelCopy.request(window, bmp, { r -> if (r == android.view.PixelCopy.SUCCESS) done(bmp) else { bmp.recycle(); done(null) } }, Handler(Looper.getMainLooper()))
    }.onFailure { bmp.recycle(); done(null) }
}

/** PNG в «Изображения/DSP» через MediaStore (Android 10+: разрешения не нужны). */
private fun MainActivity.saveShot(bmp: Bitmap, name: String): Boolean = runCatching {
    val cv = android.content.ContentValues().apply {
        put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "$name.png"); put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "image/png")
        put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_PICTURES + "/DSP"); put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1) }
    val uri = contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)!!
    contentResolver.openOutputStream(uri)!!.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    cv.clear(); cv.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0); contentResolver.update(uri, cv, null, null)
    true
}.getOrDefault(false)

/** Прокрутить текущую страницу так, чтобы карточка с этим текстом была вверху. */
private fun MainActivity.scrollToText(t: String) {
    val sc = curScroll ?: return; val inner = sc.getChildAt(0) ?: return
    fun find(v: View): View? { if (v is TextView && v.text?.contains(t) == true) return v
        if (v is ViewGroup) for (k in 0 until v.childCount) find(v.getChildAt(k))?.let { return it }; return null }
    var v: View = find(inner) ?: return
    var y = 0
    while (v !== inner) { y += v.top; v = (v.parent as? View) ?: return }
    sc.scrollTo(0, (y - u.dp(40)).coerceAtLeast(0))
}
