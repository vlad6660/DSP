package app.carsound

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import android.widget.*
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.roundToInt
import app.carsound.MainActivity.Companion.RQ_PROJ
import app.carsound.MainActivity.Companion.RQ_FILES
import app.carsound.MainActivity.Companion.RQ_WEBFILE
import app.carsound.MainActivity.Companion.RQ_AUTOEQ
import app.carsound.MainActivity.Companion.RQ_ROOM
import app.carsound.MainActivity.Companion.RQ_IMPORT
import app.carsound.MainActivity.Companion.RQ_BK_SAVE
import app.carsound.MainActivity.Companion.RQ_BK_LOAD
import app.carsound.MainActivity.Companion.SITE

// Вкладка «Сайт»: WebView сайта, загрузки, полноэкранный режим, тема и язык сайта, задержки от головы с сайта.
// Функции экрана — расширения MainActivity (состояние экрана — в MainActivity.kt).

    // ---------------- 1. Сайт внутри приложения ----------------
    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    /** Сайт подгружается заранее (в фоне), чтобы его данные приходили в движок без открытия вкладки. */
    fun MainActivity.preloadSite() { ensureSite() }
    /** Взять задержки сайта сейчас: копируем последние присланные и просим сайт прислать свежие (он шлёт только изменения). */
    fun MainActivity.siteDelaysNow() {
        val got = P.useSiteDelays(); Engine.changed()
        val w = site ?: runCatching { ensureSite() }.getOrNull()
        w?.evaluateJavascript("window.__csbLast='';", null)
        if (!got) Tip.show(this, L.t("Сайт ещё не прислал задержки. Открой вкладку «Сайт» — цифры подтянутся сами через пару секунд."), true)
        else Tip.show(this, L.t("Задержки с сайта:") + " " + (0..3).joinToString("  ") { L.t(chShort[it]) + " " + ms2(P.siteMs[it]) } + " " + L.t("мс"), true)
    }
    fun MainActivity.ensureSite(): WebView = site ?: WebView(this).also { wv ->
            val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/", SiteSync.handler(this)).build()
            wv.settings.javaScriptEnabled = true; wv.settings.domStorageEnabled = true; wv.settings.databaseEnabled = true; wv.settings.mediaPlaybackRequiresUserGesture = false
            wv.settings.allowFileAccess = false; wv.setBackgroundColor(C.bg)
            // сайт раскладывается шире (как при масштабе интерфейса) — на низких экранах магнитол всё влезает; нажатия и 3D работают как обычно
            wv.settings.useWideViewPort = true; wv.settings.loadWithOverviewMode = false
            wv.addJavascriptInterface(Bridge(), "CarSoundApp")
            wv.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest) = loader.shouldInterceptRequest(r.url)
                override fun onPageCommitVisible(v: WebView, url: String?) { siteFit() }
                override fun onPageFinished(v: WebView, url: String?) { siteFit(); v.evaluateJavascript(BRIDGE_JS, null); siteTheme() }
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                    val host = r.url.host ?: return false
                    if (host == "appassets.androidplatform.net") return false
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, r.url)) }; return true
                }
            }
            wv.webChromeClient = chrome(); downloads(wv)
            wv.loadUrl(SITE); site = wv
        }
    fun MainActivity.sitePage(): View {
        val w = ensureSite()
        (w.parent as? ViewGroup)?.removeView(w)
        val c = u.col(0, 0)
        val syncPill = u.pill(if (P.lastSiteSync > 0) "⟳ с движком: синхр." else "⟳ жду сайт", if (P.lastSiteSync > 0) 1 else 2)
        run {
            // у сайта своя шапка — сверху только тонкая строка значков, без заголовка (и на телефоне, и на магнитоле)
            val pr = u.row(6); pr.addView(u.text("🌐 Сайт DSP Car", 13, C.text, true)); pr.addView(syncPill); pr.addView(modeSwitch()); fillPills(pr)
            c.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; setBackgroundColor(C.bg2); setPadding(u.dp(10), u.dp(4), u.dp(10), u.dp(4)); addView(pr) })
        }
        w.settings.textZoom = 100; siteFit()
        c.addView(w, u.lp(-1, 0, 1f)); return c
    }

    /** Ссылки «скачать» во встроенном браузере и сайте: без этого WebView молча ничего не делает. Качает системный «Загрузчик» в «Загрузки». */
    fun MainActivity.downloads(wv: WebView) = wv.setDownloadListener { url, ua, cd, mime, _ ->
        if (!url.startsWith("http")) { Tip.show(this, L.t("Этот файл встроенный браузер скачать не может")); return@setDownloadListener }
        val name = android.webkit.URLUtil.guessFileName(url, cd, mime)
        runCatching {
            val r = android.app.DownloadManager.Request(Uri.parse(url)).setMimeType(mime).setTitle(name)
                .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, name)
            if (!ua.isNullOrEmpty()) r.addRequestHeader("User-Agent", ua)
            android.webkit.CookieManager.getInstance().getCookie(url)?.let { r.addRequestHeader("Cookie", it) }
            (getSystemService(android.content.Context.DOWNLOAD_SERVICE) as android.app.DownloadManager).enqueue(r)
            Tip.show(this, L.t("Скачиваю — файл появится в «Загрузках»:") + " " + name, true)
        }.onFailure { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
    }

    /** «Во весь экран (как в играх)»: строка уведомлений и кнопки Android спрятаны, показываются, если провести от края, и прячутся сами. */
    fun MainActivity.fullOn() = uiPrefs().getBoolean("full", Variant.FULL_DEFAULT)
    fun MainActivity.immersive(on: Boolean, force: Boolean = false) {
        if (on == immersed && !force) return; immersed = on
        if (android.os.Build.VERSION.SDK_INT >= 30) window.insetsController?.let { c ->
            if (on) { c.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; c.hide(android.view.WindowInsets.Type.systemBars()) }
            else c.show(android.view.WindowInsets.Type.systemBars()) }
        else @Suppress("DEPRECATION") { window.decorView.systemUiVisibility = if (on) (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION) else 0 }
        // прошивка не дала спрятать (своя строка у магнитолы) — ничего не ломается: строка просто остаётся
    }
    fun MainActivity.siteFull() = page == "site" && resources.configuration.let { it.screenWidthDp > it.screenHeightDp && it.screenHeightDp < 480 }

    fun MainActivity.chrome() = object : WebChromeClient() {
        override fun onPermissionRequest(r: PermissionRequest) { runOnUiThread { if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) r.grant(r.resources) else { askPerms(); r.deny() } } }
        override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
            fileCb?.onReceiveValue(null); fileCb = cb
            return try { startActivityForResult(p.createIntent(), RQ_WEBFILE); true } catch (e: Throwable) { fileCb = null; false }
        }
    }

