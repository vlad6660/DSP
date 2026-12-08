package app.carsound

import android.content.Context
import android.webkit.WebResourceResponse
import androidx.webkit.WebViewAssetLoader
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Свежий сайт с dsp-car.vercel.app: приложение скачивает новую версию само (когда есть интернет),
 * проверяет её и подменяет встроенную копию. Не скачалось / битое — работает встроенная, ничего не ломается.
 */
object SiteSync {
    private const val GL_GUARD = """(function(){if(window.__glGuard)return;window.__glGuard=1;var g=HTMLCanvasElement.prototype.getContext;
function fake(cv){var names={},ids={},n=40000;function id(k){if(!(k in ids)){ids[k]=++n;names[n]=k}return ids[k]}
var fixed={VERSION:7938,SHADING_LANGUAGE_VERSION:35724};
var fn={getParameter:function(p){var k=p===7938?'VERSION':p===35724?'SHADING_LANGUAGE_VERSION':(names[p]||'');if(k==='VERSION')return'WebGL 2.0 (none)';if(k==='SHADING_LANGUAGE_VERSION')return'WebGL GLSL ES 3.00';if(k==='VIEWPORT'||k==='SCISSOR_BOX')return new Int32Array([0,0,cv.width||1,cv.height||1]);if(k.indexOf('MAX_')===0)return 16;if(k==='COLOR_CLEAR_VALUE')return new Float32Array(4);return 0},
getExtension:function(){return null},getSupportedExtensions:function(){return[]},getContextAttributes:function(){return{alpha:true,antialias:false,depth:true,stencil:false,premultipliedAlpha:true,preserveDrawingBuffer:false,powerPreference:'default',failIfMajorPerformanceCaveat:false}},
getShaderPrecisionFormat:function(){return{precision:23,rangeMin:127,rangeMax:127}},getProgramParameter:function(){return 0},getShaderParameter:function(){return 1},getProgramInfoLog:function(){return''},getShaderInfoLog:function(){return''},
checkFramebufferStatus:function(){return id('FRAMEBUFFER_COMPLETE')},isContextLost:function(){return false},getError:function(){return 0},getUniformLocation:function(){return null},getAttribLocation:function(){return -1},
readPixels:function(){},getActiveUniform:function(){return null},getActiveAttrib:function(){return null}};
return new Proxy({canvas:cv,drawingBufferWidth:cv.width||1,drawingBufferHeight:cv.height||1},{get:function(t,k){if(k in t)return t[k];if(typeof k!=='string')return undefined;if(k in fn)return fn[k];if(k in fixed)return fixed[k];if(/^[A-Z0-9_]+$/.test(k))return id(k);if(/^(create|fence)/.test(k))return function(){return{}};return function(){}}})}
HTMLCanvasElement.prototype.getContext=function(t){var c=null;try{c=g.apply(this,arguments)}catch(e){}if(!c&&/webgl/.test(String(t))){window.__glFake=1;if(!this.__fk)this.__fk=fake(this);return this.__fk}return c}})();"""
    const val BASE = "https://dsp-car.vercel.app/"
    /** Номер сборки встроенного сайта (из его sw.js: myford-vNN). Скачиваем только сайт новее — старый с Vercel не откатит встроенный.
     *  Раньше число было вписано руками (58) и отстало от встроенного сайта (v62): приложение скачивало с Vercel сайт v59–v62 и
     *  открывало его вместо встроенного — в том числе более старый, чем пришёл с новым APK. Теперь номер читается из самого sw.js. */
    const val BUILT = 64
    @Volatile private var builtC = 0
    fun built(c: Context): Int { if (builtC > 0) return builtC
        val n = runCatching { c.assets.open("site/sw.js").bufferedReader().use { r -> Regex("myford-v(\\d+)").find(r.readText())?.groupValues?.get(1)?.toIntOrNull() } }.getOrNull()
        builtC = maxOf(BUILT, n ?: 0); return builtC }
    /** Обязательные файлы и необязательные (переводы — могут отсутствовать на старом сайте). */
    private val MUST = listOf("index.html", "mech.js", "eqsafe.js", "clipcalc.js", "mode.js", "chan.js", "cars.js", "privacy.html")
    private val OPT = listOf("chp.js", "i18n.js", "lang/en.json", "lang/uk.json", "manifest.webmanifest")
    @Volatile var busy = false
    @Volatile var last = ""          // последний результат для экрана «О приложении»

    private fun prefs(c: Context) = c.getSharedPreferences("site", 0)
    fun liveDir(c: Context) = File(c.filesDir, "site_live")
    fun usingLive(c: Context) = File(liveDir(c), "index.html").isFile && prefs(c).getBoolean("useLive", true) && prefs(c).getInt("build", 0) > built(c)
    fun auto(c: Context) = prefs(c).getBoolean("auto", true)
    fun setAuto(c: Context, v: Boolean) = prefs(c).edit().putBoolean("auto", v).apply()
    fun liveVersion(c: Context) = prefs(c).getString("ver", "") ?: ""
    fun liveTime(c: Context) = prefs(c).getLong("time", 0L)
    fun checkedTime(c: Context) = prefs(c).getLong("checked", 0L)

    /** Текст index.html, который сейчас открывается в приложении (свежий или встроенный). */
    fun indexHtml(c: Context): String = runCatching {
        if (usingLive(c)) File(liveDir(c), "index.html").readText() else c.assets.open("site/index.html").bufferedReader().readText()
    }.getOrDefault("")

    /** Те же правки, что и в сайте v56+: внутри приложения абсолютные ссылки и без service worker. На старом сайте доправляем сами. */
    fun appPatch(s: String): String {
        var t = s
        // 3D-графика (WebGL) на магнитоле или в фоновой загрузке может не создаться — тогда весь скрипт сайта падал,
        // и приложение не получало от него ничего (ни задержек, ни эквалайзера). Подставляем «пустую» графику: расчёты работают, 3D просто не рисуется.
        if (!t.contains("__glGuard")) t = t.replaceFirst("<head>", "<head><script>" + java.util.regex.Matcher.quoteReplacement(GL_GUARD) + "</script>")
        if (!t.contains("var lx=(window.CarSoundApp") && t.contains("}var lx=")) t = t.replaceFirst("}var lx=", "}var lx=(window.CarSoundApp?\"https://dsp-car.vercel.app/\":\"\")+")
        if (!t.contains("\"serviceWorker\"in navigator&&!window.CarSoundApp") && t.contains("\"serviceWorker\"in navigator&&")) t = t.replaceFirst("\"serviceWorker\"in navigator&&", "\"serviceWorker\"in navigator&&!window.CarSoundApp&&")
        return t
    }

    private fun get(url: String): ByteArray? = runCatching {
        val c = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 8000; readTimeout = 15000; instanceFollowRedirects = true; setRequestProperty("Cache-Control", "no-cache") }
        try { if (c.responseCode != 200) null else c.inputStream.use { it.readBytes() } } finally { c.disconnect() }
    }.getOrNull()

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-1").digest(b).joinToString("") { "%02x".format(it) }.take(12)
    fun siteVer(html: String) = Regex("var xR=\"([^\"]+)\"").find(html)?.groupValues?.get(1) ?: ""

    /** Проверить и, если сайт на Vercel новее, скачать. onDone(true) — обновили, нужно перезагрузить страницу. */
    fun check(c: Context, force: Boolean = false, onDone: (Boolean, String) -> Unit = { _, _ -> }) {
        if (busy) return
        if (!force && (!auto(c) || System.currentTimeMillis() - checkedTime(c) < 6 * 3600_000L)) return
        busy = true
        Thread {
            var updated = false
            try {
                prefs(c).edit().putLong("checked", System.currentTimeMillis()).apply()
                val sw = get(BASE + "sw.js?cs=" + System.currentTimeMillis() / 60000)?.let { String(it) }
                val remote = sw?.let { Regex("myford-v(\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull() }
                if (sw == null) { last = "Нет связи с сайтом — работает " + (if (usingLive(c)) "скачанная" else "встроенная") + " версия"; return@Thread }
                val mine = if (usingLive(c)) maxOf(built(c), prefs(c).getInt("build", 0)) else built(c)
                if (remote == null || remote <= mine) { last = "Сайт свежий (сборка ${mine})"; return@Thread }
                val idx = get(BASE + "index.html?cs=" + System.currentTimeMillis() / 60000)
                if (idx == null || idx.size < 200_000) { last = "Нет связи с сайтом — работает " + (if (usingLive(c)) "скачанная" else "встроенная") + " версия"; return@Thread }
                val html = String(idx, Charsets.UTF_8)
                if (!html.contains("window.MYF=")) { last = "Сайт ответил странно — оставил прежнюю версию"; return@Thread }
                val h = sha(idx)
                // качаем всё во временную папку; хоть один обязательный файл не скачался — ничего не меняем
                val tmp = File(c.filesDir, "site_dl"); tmp.deleteRecursively(); tmp.mkdirs()
                File(tmp, "index.html").writeText(appPatch(html))
                for (f in MUST.drop(1)) { val b = get(BASE + f) ?: run { last = "Не скачался $f — оставил прежнюю версию"; tmp.deleteRecursively(); return@Thread }; File(tmp, f).apply { parentFile?.mkdirs(); writeBytes(b) } }
                for (f in OPT) get(BASE + f)?.let { b -> File(tmp, f).apply { parentFile?.mkdirs(); writeBytes(b) } }
                val live = liveDir(c); live.deleteRecursively()
                if (!tmp.renameTo(live)) { tmp.copyRecursively(live, true); tmp.deleteRecursively() }
                prefs(c).edit().putString("hash", h).putInt("build", remote).putString("ver", "${siteVer(html)} · сборка $remote").putLong("time", System.currentTimeMillis()).putBoolean("useLive", true).apply()
                last = "Сайт обновлён до версии ${siteVer(html)}"; updated = true
            } catch (e: Throwable) { last = "Обновление не вышло: ${e.message}" }
            finally { busy = false; Engine.note(last); onDone(updated, last) }
        }.start()
    }

    fun useBuiltIn(c: Context) { prefs(c).edit().putBoolean("useLive", false).apply(); last = "Включена встроенная версия сайта" }

    private fun mime(n: String) = when (n.substringAfterLast('.').lowercase()) {
        "html" -> "text/html"; "js" -> "application/javascript"; "json", "webmanifest" -> "application/json"; "css" -> "text/css"; "png" -> "image/png"; "svg" -> "image/svg+xml"; else -> "application/octet-stream" }

    /** Отдача файлов сайта WebView: свежая копия, если есть, иначе встроенная. */
    fun handler(c: Context): WebViewAssetLoader.PathHandler {
        val assets = WebViewAssetLoader.AssetsPathHandler(c)
        return WebViewAssetLoader.PathHandler { path ->
            if (path.startsWith("site/") && usingLive(c)) {
                val root = liveDir(c); val f = File(root, path.removePrefix("site/"))
                // только файлы внутри папки сайта (путь с «..» не выйдет к настройкам приложения)
                val inside = runCatching { f.canonicalPath.startsWith(root.canonicalPath + File.separator) }.getOrDefault(false)
                if (inside && f.isFile) return@PathHandler WebResourceResponse(mime(f.name), if (mime(f.name).startsWith("text") || mime(f.name).contains("javascript") || mime(f.name).contains("json")) "utf-8" else null, FileInputStream(f))
            }
            assets.handle(path)
        }
    }
}
