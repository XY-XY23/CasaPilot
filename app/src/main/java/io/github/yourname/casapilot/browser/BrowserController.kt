package io.github.yourname.casapilot.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import io.github.yourname.casapilot.BuildConfig
import io.github.yourname.casapilot.MainActivity
import io.github.yourname.casapilot.R
import io.github.yourname.casapilot.data.CasaOsAuth
import io.github.yourname.casapilot.data.CasaOsSession
import io.github.yourname.casapilot.data.LoginOutcome
import io.github.yourname.casapilot.data.ServerConfig
import io.github.yourname.casapilot.data.ServerStore
import io.github.yourname.casapilot.data.defaultServerName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

data class PageError(
    val title: String,
    val message: String,
    val detail: String
)

data class PageProbe(
    val url: String,
    val hash: String,
    val innerHeight: Int,
    val appWidth: Int,
    val appHeight: Int,
    val textLen: Int,
    val textSample: String,
    val hasPasswordInput: Boolean,
    val hasVisibleInput: Boolean,
    val hasVisibleButton: Boolean,
    val hasLoginPanel: Boolean,
    val readyState: String,
    val homeCards: Int,
    val lastError: String,
    val dvhPx: Int = 0,
    val geoText: String = ""
) {
    val looksLikeLogin: Boolean
        get() = hasPasswordInput || hasLoginPanel

    /**
     * A usable page must contain either the login form or a real dashboard.
     * CasaOS Home renders its static "Apps / Drag icons to sort." section title (12 chars)
     * long before the dashboard widgets and app list finish loading; treating that tiny
     * title as usable hid the loading overlay and left the user staring at wallpaper.
     */
    val hasUsableContent: Boolean
        get() = appHeight >= 40 && (
            looksLikeLogin ||
                (appHeight >= 80 && (textLen >= 30 || homeCards > 0)) ||
                (hasVisibleInput && hasVisibleButton && appHeight >= 80)
            )

    val looksLikeDashboard: Boolean
        get() = !looksLikeLogin && appHeight >= 120 && (textLen >= 30 || homeCards > 0)
}

class BrowserController(private val activity: MainActivity) {

    private val store = ServerStore(activity)

    val webView: WebView = WebView(activity)

    var servers by mutableStateOf(store.loadServers())
        private set

    var activeServerId by mutableStateOf(store.loadActiveId())
        private set

    var currentUrl by mutableStateOf("")
        private set

    var pageTitle by mutableStateOf("")
        private set

    var isLoading by mutableStateOf(false)
        private set

    var canGoBack by mutableStateOf(false)
        private set

    var desktopUa by mutableStateOf(false)
        private set

    var immersive by mutableStateOf(false)
        private set

    var drawerOpen by mutableStateOf(false)

    var shellBackgroundColor by mutableStateOf(Color(0xFF080B12))
        private set

    var handleOnRight by mutableStateOf(store.loadHandleOnRight())
        private set

    var handleFraction by mutableStateOf(store.loadHandleFraction())
        private set

    var handleHidden by mutableStateOf(store.loadHandleHidden())
        private set

    var showingErrorPage by mutableStateOf(false)
        private set

    var pageError by mutableStateOf<PageError?>(null)
        private set

    /** Native login card shown when auto sign-in is running/failed or the web login page is blank. */
    var loginOverlayVisible by mutableStateOf(false)
        private set

    var loginBusy by mutableStateOf(false)
        private set

    var loginMessage by mutableStateOf("")
        private set

    var loginError by mutableStateOf<String?>(null)
        private set

    var diagnosticSummary by mutableStateOf("")
        private set

    var onShowCustomView: ((View, WebChromeClient.CustomViewCallback) -> Unit)? = null
    var onHideCustomView: (() -> Unit)? = null

    val activeServer: ServerConfig?
        get() = servers.firstOrNull { it.id == activeServerId } ?: servers.firstOrNull()

    private var mobileUserAgent: String = ""
    private val desktopUserAgent =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var failedUrl: String? = null
    private var fullscreenVideo = false
    private var insetTop = 0f
    private var insetBottom = 0f
    private var insetLeft = 0f
    private var insetRight = 0f
    private var lastShellArgb = 0xFF080B12.toInt()
    private val recentErrors = CopyOnWriteArrayList<String>()
    private val assetLocks = ConcurrentHashMap<String, Any>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var baseWatchdog: Runnable? = null
    private var baseWatchdogToken = 0
    private var pendingWatchdogStage: Int? = null
    private var watchdogStage = 0
    private var watchdogStartedAt = 0L
    private var stagePollCount = 0

    // One-shot same-origin bootstrap page used to seed localStorage with the native login
    // session before the CasaOS SPA is loaded. This replaces the old "load SPA -> inject ->
    // reload SPA" sequence, which downloaded the whole 2 MB app bundle twice per launch.
    @Volatile
    private var sessionBootstrapUrl: String? = null
    @Volatile
    private var pendingBootstrapHtml: String? = null

    private val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var autoLoginJob: Job? = null
    private var loadGeneration = 0
    private var initialLoadDone = false
    private var lastLayoutWidth = 0
    private var lastLayoutHeight = 0

    init {
        configureWebView()
        clearStaleCacheOnUpgrade()
        ensureActiveServer()
        // Do not load the URL before the WebView is attached and measured. CasaOS computes
        // its --vh viewport unit from window.innerHeight once at mount; loading at 0x0
        // freezes #app at 0 height and shows only the wallpaper.
        webView.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            val width = right - left
            val height = bottom - top
            if (width <= 0 || height <= 0) return@addOnLayoutChangeListener
            if (!initialLoadDone) {
                lastLayoutWidth = width
                lastLayoutHeight = height
                performInitialLoadIfReady()
            } else if (width != lastLayoutWidth || height != lastLayoutHeight) {
                lastLayoutWidth = width
                lastLayoutHeight = height
                refreshViewportMetrics()
            }
        }
        webView.post { performInitialLoadIfReady() }
    }

    private fun performInitialLoadIfReady() {
        if (initialLoadDone) return
        if (webView.width <= 0 || webView.height <= 0) return
        initialLoadDone = true
        activeServer?.let { loadBaseUrl(it.url, 0) }
    }

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    private fun configureWebView() {
        webView.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            javaScriptCanOpenWindowsAutomatically = true
            // Let target="_blank" / window.open follow the default single-WebView behavior.
            // Intercepting every popup in onCreateWindow could swallow CasaOS auth redirects.
            setSupportMultipleWindows(false)
            allowFileAccess = true
            allowContentAccess = true
            builtInZoomControls = false
            displayZoomControls = false
            // Keep normal HTTP caching. Forcing LOAD_NO_CACHE made every launch re-download
            // CasaOS's multi-megabyte bundles from the slow Tailscale link, which is exactly
            // what broke the page after the first simple version worked. Stale cache is
            // cleared once per app upgrade in clearStaleCacheOnUpgrade().
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        val baseUa = webView.settings.userAgentString ?: "Mozilla/5.0 (Linux; Android)"
        mobileUserAgent = "$baseUa CasaPilot/${BuildConfig.VERSION_NAME}"
        webView.settings.userAgentString = mobileUserAgent
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        webView.addJavascriptInterface(ShellBridge(), "CasaPilot")
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                return handleUrl(request?.url?.toString(), view)
            }

            @Deprecated("Deprecated in Java")
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                return handleUrl(url, view)
            }

            /**
             * CasaOS's router guard awaits /v1/users/status before rendering the matched route.
             * If that single XHR stalls inside WebView, the app shell (wallpaper) renders but
             * router-view stays empty forever. Proxy only this read-only endpoint through the
             * native HTTP stack, which is the same stack used by the connection test and login.
             */
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val uri = request?.url ?: return null
                if (!request.method.equals("GET", ignoreCase = true)) return null
                if (!isSameServerDocument(uri.toString())) return null

                // 1) One-shot same-origin page that seeds localStorage with the native login
                // session and immediately replaces itself with the real CasaOS URL. The SPA
                // therefore loads exactly once with a valid session already in place.
                val bootUrl = sessionBootstrapUrl
                val bootHtml = pendingBootstrapHtml
                if (bootUrl != null && bootHtml != null && uri.toString() == bootUrl) {
                    return WebResourceResponse(
                        "text/html",
                        "utf-8",
                        200,
                        "OK",
                        mapOf("Cache-Control" to "no-store"),
                        bootHtml.toByteArray(Charsets.UTF_8).inputStream()
                    )
                }

                val path = uri.path.orEmpty().trimEnd('/')

                // 2) CasaOS's router guard awaits /v1/users/status before rendering the
                // matched route. Proxy this small endpoint through the native stack.
                if (path.endsWith("/v1/users/status")) {
                    val body = CasaOsAuth.fetchUserStatusRaw(uri.toString()) ?: return null
                    return WebResourceResponse(
                        "application/json",
                        "utf-8",
                        200,
                        "OK",
                        mapOf("Cache-Control" to "no-store"),
                        body.toByteArray(Charsets.UTF_8).inputStream()
                    )
                }

                // 3) Cache static JS/CSS/font/image assets natively. CasaOS's server gzips
                // large files extremely slowly (~12 KB/s) while identity is ~6x faster;
                // WebView always asks for gzip. Fetching with Accept-Encoding: identity and
                // keeping a disk cache makes first load much faster and every later launch
                // instant even on a slow Tailscale relay.
                if (isCacheableAsset(uri)) {
                    val range = request.requestHeaders?.keys?.any { it.equals("Range", ignoreCase = true) } == true
                    if (!range) return interceptAsset(uri)
                }
                return null
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (showingErrorPage) return
                if (url.isNullOrBlank() || url == "about:blank") return
                isLoading = true
                currentUrl = url
                canGoBack = view?.canGoBack() == true
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (showingErrorPage) return
                if (url.isNullOrBlank() || url == "about:blank") return
                val bootUrl = sessionBootstrapUrl
                // The tiny bootstrap page immediately redirects to the real CasaOS page.
                // Ignore it so its onPageFinished cannot arm the watchdog too early.
                if (bootUrl != null && url == bootUrl) return
                if (bootUrl != null) {
                    sessionBootstrapUrl = null
                    pendingBootstrapHtml = null
                }
                isLoading = false
                currentUrl = view?.url ?: url
                canGoBack = view?.canGoBack() == true
                // Only inject the CasaOS-specific layout patches on CasaOS's own pages.
                // Third-party web apps opened from dashboard cards (e.g. Emby on :8096)
                // are ordinary websites that rely on standard viewport sizing; forcing
                // `html,body{height:auto!important}` there collapses <body> to 0px (all of
                // its children are absolutely positioned) and clips their whole UI behind
                // the fixed header — that was the black screen when opening Emby (v1.8.0).
                if (isSameServerDocument(url)) {
                    injectBootstrap()
                    injectOwnPageViewportUnitFix()
                    val stage = pendingWatchdogStage
                    if (stage != null) {
                        pendingWatchdogStage = null
                        startBaseWatchdog(stage)
                    } else if (loginOverlayVisible && loginBusy) {
                        // Native login succeeded earlier and the page navigated by itself.
                        startBaseWatchdog(3)
                    }
                } else if (url.startsWith("http://") || url.startsWith("https://")) {
                    injectThirdPartyViewportFix()
                }
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                if (showingErrorPage) return
                if (url.isNullOrBlank() || url == "about:blank") return
                // Fix third-party pages as early as possible so the broken initial paint
                // (0-height containing block) is corrected before onPageFinished.
                if ((url.startsWith("http://") || url.startsWith("https://")) && !isSameServerDocument(url)) {
                    injectThirdPartyViewportFix()
                }
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                if (showingErrorPage) return
                if (url.isNullOrBlank() || url == "about:blank") return
                currentUrl = url
                canGoBack = view?.canGoBack() == true
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame != true) {
                    recordJsError("资源加载失败: ${request?.url ?: "?"} ${error?.description ?: ""}")
                    return
                }
                failedUrl = request.url?.toString() ?: activeServer?.url
                val detail = "${error?.description ?: "Load error"} (${error?.errorCode ?: -1})"
                showErrorPage(
                    activity.getString(R.string.error_unreachable_title),
                    activity.getString(R.string.error_unreachable_message),
                    detail
                )
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?
            ) {
                val code = errorResponse?.statusCode ?: 0
                if (request?.isForMainFrame != true) {
                    if (code >= 400) recordJsError("资源 HTTP $code: ${request?.url?.path ?: "?"}")
                    return
                }
                if (code < 400) return
                val url = request.url?.toString().orEmpty()
                failedUrl = url
                val reason = errorResponse?.reasonPhrase ?: "HTTP error"
                showErrorPage(
                    activity.getString(R.string.error_http_title),
                    activity.getString(R.string.error_http_message),
                    "HTTP $code · $reason"
                )
            }

            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                handler?.cancel()
                failedUrl = error?.url ?: activeServer?.url
                showErrorPage(
                    activity.getString(R.string.error_ssl_title),
                    activity.getString(R.string.error_ssl_message),
                    error?.url ?: ""
                )
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(view: WebView?, title: String?) {
                pageTitle = title?.takeIf { it.isNotBlank() } ?: ""
            }

            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                if (consoleMessage == null) return false
                if (consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                    recordJsError("CONSOLE: ${consoleMessage.message()}")
                }
                return false
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null || callback == null) return
                val handler = onShowCustomView
                if (handler != null) handler(view, callback) else callback.onCustomViewHidden()
            }

            override fun onHideCustomView() {
                onHideCustomView?.invoke()
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@BrowserController.filePathCallback?.onReceiveValue(null)
                this@BrowserController.filePathCallback = filePathCallback
                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    if (fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                }
                return try {
                    activity.startActivityForResult(Intent.createChooser(intent, null), REQUEST_FILE_CHOOSER)
                    true
                } catch (_: Exception) {
                    this@BrowserController.filePathCallback = null
                    filePathCallback?.onReceiveValue(null)
                    false
                }
            }
        }

        webView.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
            if (!url.startsWith("blob:", ignoreCase = true)) {
                try {
                    val uri = Uri.parse(url)
                    val scheme = uri.scheme?.lowercase(Locale.US)
                    if (scheme == "http" || scheme == "https") {
                        val fileName = URLUtil.guessFileName(url, contentDisposition, mimetype)
                        val request = DownloadManager.Request(uri).apply {
                            setMimeType(mimetype)
                            addRequestHeader("User-Agent", userAgent)
                            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                            setDestinationInExternalFilesDir(
                                activity,
                                Environment.DIRECTORY_DOWNLOADS,
                                fileName
                            )
                        }
                        val manager = activity.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                        manager.enqueue(request)
                    }
                } catch (_: Exception) {
                    // Ignore malformed or unsupported download requests.
                }
            }
        })
    }

    private fun handleUrl(url: String?, view: WebView?): Boolean {
        if (url.isNullOrBlank()) return false
        val uri = Uri.parse(url)
        val scheme = uri.scheme?.lowercase(Locale.US)
        if (scheme == "http" || scheme == "https") {
            return false
        }
        if (scheme == "casapilot") {
            when (uri.host?.lowercase(Locale.US)) {
                "retry" -> retry()
                "init" -> openInitializationPage()
                "servers" -> drawerOpen = true
            }
            return true
        }
        return true
    }

    private fun isSameServerDocument(url: String): Boolean {
        val base = activeServer?.url ?: return false
        return try {
            val a = Uri.parse(base)
            val b = Uri.parse(url)
            val schemeB = b.scheme?.lowercase(Locale.US)
            if (schemeB != "http" && schemeB != "https") return false
            val sameOrigin = a.scheme.equals(b.scheme, ignoreCase = true) &&
                a.host.equals(b.host, ignoreCase = true) &&
                effectivePort(a) == effectivePort(b)
            if (!sameOrigin) return false
            val basePath = a.path.orEmpty().trimEnd('/')
            val targetPath = b.path.orEmpty()
            targetPath.startsWith(basePath)
        } catch (_: Exception) {
            false
        }
    }

    private fun effectivePort(uri: Uri): Int {
        if (uri.port > 0) return uri.port
        return if (uri.scheme.equals("https", ignoreCase = true)) 443 else 80
    }

    private fun ensureActiveServer() {
        val list = servers
        if (list.isEmpty()) {
            activeServerId = null
            store.saveActiveId(null)
            return
        }
        if (activeServerId == null || list.none { it.id == activeServerId }) {
            val chosen = list.firstOrNull { it.isDefault } ?: list.first()
            activeServerId = chosen.id
            store.saveActiveId(chosen.id)
        }
        if (list.none { it.isDefault }) {
            val fallbackId = activeServerId ?: list.first().id
            persistServers(list.map { if (it.id == fallbackId) it.copy(isDefault = true) else it })
        }
    }

    private fun persistServers(list: List<ServerConfig>) {
        servers = list
        store.saveServers(list)
    }

    private fun clearErrorState() {
        showingErrorPage = false
        pageError = null
        failedUrl = null
    }

    private fun loadUrlInternal(url: String) {
        clearErrorState()
        webView.loadUrl(url)
    }

    private fun stageForUrl(url: String): Int {
        val lower = url.lowercase(Locale.US)
        return when {
            lower.contains("#/welcome") -> 1
            lower.contains("#/login") -> 2
            else -> 0
        }
    }

    private fun resetSessionBootstrap() {
        sessionBootstrapUrl = null
        pendingBootstrapHtml = null
    }

    private fun resetDiagnostics() {
        recentErrors.clear()
        diagnosticSummary = ""
    }

    /**
     * Arm a watchdog for a navigation that has just been started. Normal full page loads
     * are caught by onPageFinished(); this also covers same-document hash navigations where
     * WebView does not fire onPageFinished again.
     */
    private fun armWatchdogAfterNavigation(stage: Int) {
        pendingWatchdogStage = stage
        val generation = loadGeneration
        mainHandler.postDelayed({
            if (generation != loadGeneration || showingErrorPage) return@postDelayed
            if (pendingWatchdogStage != stage) return@postDelayed
            val cur = webView.url.orEmpty()
            val boot = sessionBootstrapUrl
            if (boot != null && cur == boot) return@postDelayed
            if (!isLoading && webView.progress >= 100 && isSameServerDocument(cur)) {
                pendingWatchdogStage = null
                startBaseWatchdog(stage)
            }
        }, 1200L)
    }

    private fun loadBaseUrl(
        url: String,
        stage: Int = stageForUrl(url),
        autoLogin: Boolean = true
    ) {
        initialLoadDone = true
        cancelBaseWatchdog()
        cancelAutoLogin()
        loadGeneration++
        pendingWatchdogStage = null
        resetSessionBootstrap()
        resetDiagnostics()
        loginError = null
        clearErrorState()

        val server = activeServer
        if (autoLogin && server != null && server.hasCredentials) {
            // Authenticate through the native API first. The WebView stays on a dark
            // backdrop behind the Compose login overlay until a valid session is ready.
            loginOverlayVisible = true
            loginBusy = true
            loginMessage = activity.getString(R.string.login_busy_auto, server.username)
            webView.stopLoading()
            webView.loadUrl("about:blank")
            startNativeLogin(server, loadGeneration, isAuto = true)
            return
        }

        loginOverlayVisible = false
        loginBusy = false
        loginMessage = ""
        loadUrlInternal(url)
        armWatchdogAfterNavigation(stage)
    }

    private fun startNativeLogin(server: ServerConfig, generation: Int, isAuto: Boolean) {
        cancelAutoLogin()
        autoLoginJob = controllerScope.launch {
            val outcome = CasaOsAuth.login(server.url, server.username, server.password)
            if (generation != loadGeneration) return@launch
            when (outcome) {
                is LoginOutcome.Success -> {
                    loginOverlayVisible = true
                    loginBusy = true
                    loginMessage = activity.getString(R.string.login_busy_entering)
                    loginError = null
                    clearErrorState()
                    applySessionCookies(outcome.session, server.url)
                    val base = server.url.trimEnd('/')
                    val bootUrl = "$base/__casapilot_session__"
                    sessionBootstrapUrl = bootUrl
                    pendingBootstrapHtml = buildSessionBootstrapHtml(outcome.session, "$base/#/")
                    clearErrorState()
                    // Load a tiny same-origin page that writes localStorage and immediately
                    // replaces itself with the real CasaOS URL. The SPA is downloaded once.
                    webView.stopLoading()
                    webView.loadUrl(bootUrl)
                    armWatchdogAfterNavigation(3)
                }
                is LoginOutcome.TwoFactorRequired -> {
                    loginOverlayVisible = false
                    loginBusy = false
                    loginMessage = ""
                    resetSessionBootstrap()
                    clearErrorState()
                    val base = server.url.trimEnd('/')
                    loadUrlInternal("$base/#/login")
                    armWatchdogAfterNavigation(2)
                    Toast.makeText(
                        activity,
                        activity.getString(R.string.toast_two_factor_required),
                        Toast.LENGTH_LONG
                    ).show()
                }
                is LoginOutcome.Failure -> {
                    loginOverlayVisible = true
                    loginBusy = false
                    loginMessage = ""
                    resetSessionBootstrap()
                    val prefix = if (isAuto) {
                        activity.getString(R.string.error_login_title) + "："
                    } else {
                        ""
                    }
                    loginError = "$prefix${outcome.message}\n${outcome.detail}"
                    if (!isAuto) {
                        diagnosticSummary = buildDiagnostics(null)
                    }
                }
            }
        }
    }

    private fun applySessionCookies(session: CasaOsSession, baseUrl: String) {
        val cookieManager = CookieManager.getInstance()
        session.cookies.forEach { cookie ->
            runCatching { cookieManager.setCookie(baseUrl, cookie) }
        }
        runCatching { cookieManager.flush() }
    }

    private fun jsLiteral(value: String): String =
        JSONObject.quote(value).replace("<", "\\u003c")

    private fun buildSessionBootstrapHtml(session: CasaOsSession, targetUrl: String): String {
        val version = session.version.ifBlank { "0.0.0" }
        return """
            <!doctype html>
            <html><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
            <style>html,body{margin:0;height:100%;background:#06101e;}</style></head>
            <body><script>
            (function(){
              try {
                localStorage.setItem('access_token', ${jsLiteral(session.accessToken)});
                localStorage.setItem('refresh_token', ${jsLiteral(session.refreshToken)});
                localStorage.setItem('expires_at', ${jsLiteral(session.expiresAt)});
                localStorage.setItem('user', ${jsLiteral(session.userJson)});
                localStorage.setItem('version', ${jsLiteral(version)});
              } catch (e) {}
              location.replace(${jsLiteral(targetUrl)});
            })();
            </script></body></html>
        """.trimIndent()
    }

    private fun cancelAutoLogin() {
        autoLoginJob?.cancel()
        autoLoginJob = null
    }

    /** Manual login from the native fallback card. Also saves credentials for next launch. */
    fun submitNativeLogin(rawUsername: String, rawPassword: String) {
        val server = activeServer ?: return
        val username = rawUsername.trim()
        val password = rawPassword
        if (username.isBlank() || password.isEmpty()) {
            loginError = activity.getString(R.string.login_error_empty)
            return
        }
        val updated = server.copy(username = username, password = password)
        persistServers(servers.map { if (it.id == server.id) updated else it })
        activeServerId = updated.id
        store.saveActiveId(updated.id)

        cancelBaseWatchdog()
        cancelAutoLogin()
        loadGeneration++
        pendingWatchdogStage = null
        resetSessionBootstrap()
        resetDiagnostics()
        loginOverlayVisible = true
        loginBusy = true
        loginError = null
        loginMessage = activity.getString(R.string.login_busy_auto, username)
        clearErrorState()
        webView.stopLoading()
        webView.loadUrl("about:blank")
        startNativeLogin(updated, loadGeneration, isAuto = false)
    }

    fun retryFromOverlay() {
        val server = activeServer ?: return
        diagnosticSummary = ""
        if (server.hasCredentials) {
            loadBaseUrl(server.url, 0)
        } else {
            loginOverlayVisible = false
            loginBusy = false
            loginError = null
            loadBaseUrl(server.url, 0, autoLogin = false)
        }
    }

    private fun navigateHash(route: String, stage: Int) {
        val js = """
            (function(){
              try {
                var h = '#/$route';
                if (window.location.hash !== h) {
                  window.location.hash = h;
                } else {
                  window.dispatchEvent(new HashChangeEvent('hashchange'));
                }
              } catch (e) {}
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
        startBaseWatchdog(stage)
    }

    private fun startBaseWatchdog(
        stage: Int,
        resetTimer: Boolean = true,
        delayMs: Long = BASE_WATCHDOG_DELAY_MS
    ) {
        cancelBaseWatchdog()
        val base = activeServer?.url?.trimEnd('/') ?: return
        watchdogStage = stage
        if (resetTimer) {
            watchdogStartedAt = SystemClock.uptimeMillis()
            stagePollCount = 0
        }
        val token = baseWatchdogToken
        val generation = loadGeneration
        val runnable = Runnable {
            if (token != baseWatchdogToken || generation != loadGeneration) return@Runnable
            if (showingErrorPage) return@Runnable
            if (autoLoginJob?.isActive == true) {
                mainHandler.postDelayed({ startBaseWatchdog(stage, resetTimer = false) }, 700L)
                return@Runnable
            }
            val current = webView.url.orEmpty()
            if (!current.startsWith("http://") && !current.startsWith("https://")) return@Runnable
            if (!isSameServerDocument(current)) return@Runnable
            inspectPage { probe ->
                if (token != baseWatchdogToken || generation != loadGeneration) return@inspectPage
                if (showingErrorPage) return@inspectPage
                if (probe?.hasUsableContent == true) {
                    baseWatchdog = null
                    if (loginOverlayVisible) {
                        loginOverlayVisible = false
                        loginBusy = false
                    }
                    return@inspectPage
                }
                when (stage) {
                    0 -> navigateHash("welcome", 1)
                    1 -> navigateHash("login", 2)
                    2 -> {
                        // Give the lazily-loaded login page a few seconds before falling back
                        // to the native login card.
                        stagePollCount++
                        if (stagePollCount < 3) {
                            startBaseWatchdog(2, resetTimer = false, delayMs = 2500L)
                        } else {
                            showNativeLoginFallback(probe)
                        }
                    }
                    else -> {
                        // Signed in natively. Keep the "opening CasaOS" overlay visible while
                        // the multi-megabyte Home bundle loads over a slow link, and poll
                        // until real dashboard content appears.
                        val elapsed = SystemClock.uptimeMillis() - watchdogStartedAt
                        if (elapsed >= STAGE3_MAX_WAIT_MS) {
                            failedUrl = base
                            showErrorPage(
                                activity.getString(R.string.error_blank_title),
                                activity.getString(R.string.error_blank_message),
                                buildDiagnostics(probe)
                            )
                        } else {
                            if (elapsed >= STAGE3_SLOW_HINT_MS && loginOverlayVisible && loginBusy) {
                                loginMessage = activity.getString(R.string.login_busy_slow)
                            }
                            startBaseWatchdog(3, resetTimer = false, delayMs = STAGE3_POLL_MS)
                        }
                    }
                }
            }
        }
        baseWatchdog = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun cancelBaseWatchdog() {
        baseWatchdogToken++
        baseWatchdog?.let { mainHandler.removeCallbacks(it) }
        baseWatchdog = null
    }

    private fun showNativeLoginFallback(probe: PageProbe?) {
        cancelBaseWatchdog()
        cancelAutoLogin()
        pendingWatchdogStage = null
        resetSessionBootstrap()
        showingErrorPage = false
        pageError = null
        loginOverlayVisible = true
        loginBusy = false
        loginMessage = ""
        loginError = activity.getString(R.string.login_blank_hint)
        diagnosticSummary = buildDiagnostics(probe)
    }

    private fun inspectPage(onResult: (PageProbe?) -> Unit) {
        val url = webView.url.orEmpty()
        if (url.isBlank() || url == "about:blank") {
            onResult(null)
            return
        }
        webView.evaluateJavascript(INSPECT_JS) { raw ->
            val probe = parseProbe(raw)
            if (probe != null) {
                diagnosticSummary = buildDiagnostics(probe)
            }
            onResult(probe)
        }
    }

    private fun parseProbe(raw: String?): PageProbe? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return try {
            val decoded = JSONTokener(raw).nextValue() as? String ?: raw
            val o = JSONObject(decoded)
            if (o.has("error")) return null
            PageProbe(
                url = o.optString("url"),
                hash = o.optString("hash"),
                innerHeight = o.optInt("innerHeight"),
                appWidth = o.optInt("appWidth"),
                appHeight = o.optInt("appHeight"),
                textLen = o.optInt("textLen"),
                textSample = o.optString("textSample"),
                hasPasswordInput = o.optBoolean("hasPasswordInput"),
                hasVisibleInput = o.optBoolean("hasVisibleInput"),
                hasVisibleButton = o.optBoolean("hasVisibleButton"),
                hasLoginPanel = o.optBoolean("hasLoginPanel"),
                readyState = o.optString("readyState"),
                homeCards = o.optInt("homeCards"),
                lastError = o.optString("lastError"),
                dvhPx = o.optInt("dvhPx"),
                geoText = o.optString("geoText")
            )
        } catch (_: Exception) {
            null
        }
    }

    /** Re-run the page probe when the control drawer opens so diagnostics show the live state. */
    fun refreshDiagnostics() {
        val url = webView.url.orEmpty()
        if (url.isBlank() || url == "about:blank") return
        inspectPage { }
    }

    private fun buildDiagnostics(probe: PageProbe?): String {
        val parts = ArrayList<String>()
        parts.add("v${BuildConfig.VERSION_NAME}")
        val url = probe?.url?.takeIf { it.isNotBlank() } ?: webView.url.orEmpty()
        if (url.isNotBlank()) parts.add(url)
        if (probe != null) {
            parts.add("innerH=${probe.innerHeight} app=${probe.appWidth}x${probe.appHeight}")
            parts.add("text=${probe.textLen} cards=${probe.homeCards}")
            parts.add("pass=${if (probe.hasPasswordInput) 1 else 0}")
            parts.add("login=${if (probe.hasLoginPanel) 1 else 0}")
            if (probe.textSample.isNotBlank()) {
                parts.add("“${probe.textSample.take(36)}”")
            }
        }
        val errors = LinkedHashSet<String>()
        probe?.lastError?.takeIf { it.isNotBlank() }?.let { errors.add(it) }
        recentErrors.takeLast(2).forEach { errors.add(it) }
        if (errors.isNotEmpty()) {
            parts.add("JS: ${errors.joinToString(" ; ").take(260)}")
        }
        val first = parts.joinToString(" · ")
        if (probe == null || probe.geoText.isBlank()) return first
        return first + "\n几何: " + probe.geoText.take(300)
    }

    private fun recordJsError(message: String?) {
        val clean = message?.replace('\n', ' ')?.trim()?.takeIf { it.isNotBlank() } ?: return
        val short = clean.take(240)
        if (recentErrors.lastOrNull() != short) {
            recentErrors.add(short)
            while (recentErrors.size > 4) {
                runCatching { recentErrors.removeAt(0) }
            }
        }
    }

    // ------------------------- native static asset cache -------------------------

    private fun clearStaleCacheOnUpgrade() {
        val prefs = activity.getSharedPreferences("casapilot_store", Context.MODE_PRIVATE)
        val lastVersion = prefs.getInt("asset_cache_version", 0)
        if (lastVersion != BuildConfig.VERSION_CODE) {
            // Clear only WebView's HTTP cache (root index.html) on upgrade. Keep the
            // native asset cache keyed by URL, so a small CSS-only update does not force
            // the user to re-download multi-megabyte bundles over a slow link.
            runCatching { webView.clearCache(true) }
            prefs.edit().putInt("asset_cache_version", BuildConfig.VERSION_CODE).apply()
        }
    }

    private fun assetCacheDir(): File {
        val dir = File(activity.cacheDir, "casapilot_assets")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun deleteAssetCacheDir() {
        runCatching {
            val dir = File(activity.cacheDir, "casapilot_assets")
            if (dir.exists()) dir.deleteRecursively()
        }
    }

    private fun isCacheableAsset(uri: Uri): Boolean {
        val path = uri.path.orEmpty().lowercase(Locale.US)
        if (path.startsWith("/v1/") || path.startsWith("/api/") || path.endsWith("/v1/users/status")) {
            return false
        }
        val ext = path.substringAfterLast('.', "")
        return ext in CACHEABLE_ASSET_EXTENSIONS
    }

    private fun assetExtension(uri: Uri): String =
        uri.path.orEmpty().lowercase(Locale.US).substringAfterLast('.', "")

    private fun mimeForExtension(ext: String): String = when (ext) {
        "js", "mjs" -> "application/javascript"
        "css" -> "text/css"
        "json" -> "application/json"
        "woff2" -> "font/woff2"
        "woff" -> "font/woff"
        "ttf" -> "font/ttf"
        "otf" -> "font/otf"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "ico" -> "image/x-icon"
        "mp4", "webm" -> "video/$ext"
        else -> "application/octet-stream"
    }

    private fun isTextAsset(ext: String): Boolean =
        ext == "js" || ext == "mjs" || ext == "css" || ext == "json" || ext == "svg"

    private fun assetCacheKey(url: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder()
        for (b in digest) sb.append(String.format(Locale.US, "%02x", b))
        return sb.toString()
    }

    private fun interceptAsset(uri: Uri): WebResourceResponse? {
        val url = uri.toString()
        val ext = assetExtension(uri)
        val key = assetCacheKey(url)
        val lock = assetLocks.getOrPut(key) { Any() }
        synchronized(lock) {
            val file = File(assetCacheDir(), key)
            if (!file.exists() || file.length() <= 0L) {
                if (!fetchAssetToCache(url, file)) {
                    runCatching { assetLocks.remove(key, lock) }
                    return null
                }
            }
            val charset = if (isTextAsset(ext)) "utf-8" else null
            return try {
                WebResourceResponse(
                    mimeForExtension(ext),
                    charset,
                    200,
                    "OK",
                    mapOf("Cache-Control" to "public, max-age=86400"),
                    FileInputStream(file)
                )
            } catch (_: Exception) {
                null
            }
        }
    }

    /**
     * Downloads one static asset with Accept-Encoding: identity. CasaOS's server gzips
     * very slowly on this box, so letting WebView negotiate gzip makes 2-3 MB bundles take
     * minutes and frequently fail with net::ERR_FAILED.
     */
    private fun fetchAssetToCache(url: String, target: File): Boolean {
        val tmp = File(target.parentFile, target.name + ".part")
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 30000
                instanceFollowRedirects = true
                useCaches = false
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty(
                    "User-Agent",
                    mobileUserAgent.ifBlank { "Mozilla/5.0 (Linux; Android) CasaPilot" }
                )
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                tmp.delete()
                return false
            }
            var total = 0L
            connection.inputStream.use { input ->
                FileOutputStream(tmp).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (total + read > MAX_ASSET_BYTES) {
                            tmp.delete()
                            return false
                        }
                        output.write(buffer, 0, read)
                        total += read
                    }
                    output.flush()
                }
            }
            if (total <= 0L) {
                tmp.delete()
                return false
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            true
        } catch (_: Exception) {
            runCatching { tmp.delete() }
            false
        } finally {
            runCatching { connection?.disconnect() }
        }
    }

    fun openInitializationPage() {
        val base = activeServer?.url?.trimEnd('/') ?: return
        drawerOpen = false
        loginOverlayVisible = false
        loginBusy = false
        loginError = null
        loginMessage = ""
        diagnosticSummary = ""
        loadBaseUrl("$base/#/welcome", 1, autoLogin = false)
    }

    fun hideLoginOverlayForWebLogin() {
        val base = activeServer?.url?.trimEnd('/') ?: return
        loginOverlayVisible = false
        loginBusy = false
        loginError = null
        diagnosticSummary = ""
        loadBaseUrl("$base/#/login", 2, autoLogin = false)
    }

    fun saveServer(
        id: String?,
        rawName: String,
        normalizedUrl: String,
        note: String,
        username: String = "",
        password: String = ""
    ): ServerConfig {
        val candidateId = id ?: UUID.randomUUID().toString()
        val existing = servers.firstOrNull { it.id == candidateId }
        val hadDefault = servers.any { it.isDefault }
        val finalName = rawName.trim().ifBlank { defaultServerName(normalizedUrl) }
        var config = ServerConfig(
            id = candidateId,
            name = finalName,
            url = normalizedUrl,
            note = note.trim(),
            username = username.trim(),
            password = password,
            isDefault = existing?.isDefault ?: !hadDefault,
            lastUsedAt = System.currentTimeMillis()
        )
        var list = servers.filter { it.id != candidateId } + config
        if (config.isDefault || list.none { it.isDefault }) {
            config = config.copy(isDefault = true)
            list = list.map { if (it.id == config.id) config else it.copy(isDefault = false) }
        }
        persistServers(list)
        activeServerId = config.id
        store.saveActiveId(config.id)
        drawerOpen = false
        loadBaseUrl(config.url, 0)
        return list.first { it.id == config.id }
    }

    fun switchServer(id: String) {
        val target = servers.firstOrNull { it.id == id } ?: return
        val updated = servers.map {
            if (it.id == id) target.copy(lastUsedAt = System.currentTimeMillis()) else it
        }
        persistServers(updated)
        activeServerId = id
        store.saveActiveId(id)
        drawerOpen = false
        loadBaseUrl(target.url, 0)
    }

    fun setDefaultServer(id: String) {
        if (servers.none { it.id == id }) return
        persistServers(servers.map { it.copy(isDefault = it.id == id) })
    }

    fun deleteServer(id: String) {
        if (servers.none { it.id == id }) return
        var list = servers.filter { it.id != id }
        if (list.isNotEmpty() && list.none { it.isDefault }) {
            val newDefault = list.firstOrNull { it.id == activeServerId } ?: list.first()
            list = list.map { if (it.id == newDefault.id) it.copy(isDefault = true) else it }
        }
        persistServers(list)
        if (activeServerId == id) {
            val next = list.firstOrNull { it.isDefault } ?: list.firstOrNull()
            activeServerId = next?.id
            store.saveActiveId(activeServerId)
            if (next != null) {
                loadBaseUrl(next.url, 0)
            } else {
                cancelBaseWatchdog()
                cancelAutoLogin()
                loadGeneration++
                pendingWatchdogStage = null
                resetSessionBootstrap()
                clearErrorState()
                loginOverlayVisible = false
                loginBusy = false
                loginError = null
                loginMessage = ""
                diagnosticSummary = ""
                webView.loadUrl("about:blank")
                currentUrl = ""
                pageTitle = ""
                canGoBack = false
                applyShellColor(0xFF080B12.toInt())
            }
        } else {
            store.saveActiveId(activeServerId)
        }
    }

    fun goHome() {
        val url = activeServer?.url ?: return
        drawerOpen = false
        if (showingErrorPage) {
            loadBaseUrl(url, 0)
            return
        }
        val current = webView.url.orEmpty()
        if (current.startsWith("http") && isSameServerDocument(current)) {
            if (current.contains("#/")) {
                // Already inside the living CasaOS single-page app: just route back to the
                // home view. Reloading the dashboard here forced a whole native login again.
                clearErrorState()
                if (!current.endsWith("#/")) navigateHash("", 0)
            } else {
                // Same-server non-SPA document (raw file/API page): reload the dashboard
                // without forcing the auto-login overlay.
                loadBaseUrl(url, 0, autoLogin = false)
            }
            return
        }
        // Third-party app page (Emby, etc.) opened from a dashboard card: return to the
        // CasaOS page that is still alive in WebView history instead of reloading the
        // dashboard (a reload always re-ran the native auto-login, v1.8.0).
        val list = try {
            webView.copyBackForwardList()
        } catch (_: Exception) {
            null
        }
        var target = -1
        if (list != null) {
            for (i in list.currentIndex - 1 downTo 0) {
                val candidate = list.getItemAtIndex(i)?.url.orEmpty()
                if (candidate.isNotBlank() && isSameServerDocument(candidate) &&
                    !candidate.contains("__casapilot_session__") &&
                    !candidate.contains("#/launch")
                ) {
                    target = i
                    break
                }
            }
        }
        if (list != null && target >= 0) {
            cancelBaseWatchdog()
            cancelAutoLogin()
            pendingWatchdogStage = null
            loginOverlayVisible = false
            loginBusy = false
            clearErrorState()
            webView.goBackOrForward(target - list.currentIndex)
            val generation = loadGeneration
            mainHandler.postDelayed({
                if (generation != loadGeneration || showingErrorPage) return@postDelayed
                val now = webView.url.orEmpty()
                if (isSameServerDocument(now)) {
                    if (!now.endsWith("#/")) {
                        webView.evaluateJavascript(
                            "(function(){try{var h=window.location.hash;" +
                                "if(h&&h.indexOf('#/login')!==0&&h.indexOf('#/welcome')!==0&&h!=='#/')" +
                                "{window.location.hash='#/';}}catch(e){}})();",
                            null
                        )
                    }
                } else {
                    loadBaseUrl(url, 0, autoLogin = false)
                }
            }, 700L)
            return
        }
        // Nothing to go back to: reload the dashboard but keep the stored session, only
        // falling back to the login card if the session really has expired.
        loadBaseUrl(url, 0, autoLogin = false)
    }

    fun reload() {
        if (showingErrorPage) retry() else webView.reload()
    }

    fun retry() {
        val server = activeServer ?: return
        if (showingErrorPage) {
            val url = failedUrl ?: server.url
            if (loginOverlayVisible) {
                loadBaseUrl(server.url, 0)
            } else {
                loadBaseUrl(url, stageForUrl(url))
            }
        } else {
            webView.reload()
        }
    }

    fun goBack(): Boolean {
        if (showingErrorPage && !webView.canGoBack()) {
            goHome()
            return true
        }
        if (!webView.canGoBack()) return false
        // A freshly created WebView keeps its initial about:blank as the first history
        // entry, so canGoBack() was true on the CasaOS home page and a single Back press
        // navigated to about:blank, blanking the whole app (the page watchdog then
        // thrashed through welcome/login). Treat about:blank as "nothing to go back to".
        val prevUrl = try {
            val list = webView.copyBackForwardList()
            val idx = list.currentIndex - 1
            if (idx >= 0) list.getItemAtIndex(idx)?.url else null
        } catch (_: Exception) {
            null
        }
        if (prevUrl.isNullOrBlank() || prevUrl == "about:blank") {
            if (showingErrorPage) {
                goHome()
                return true
            }
            return false
        }
        webView.goBack()
        return true
    }

    fun clearWebViewCache() {
        webView.clearCache(true)
        deleteAssetCacheDir()
        resetDiagnostics()
    }

    fun toggleUserAgent() {
        desktopUa = !desktopUa
        webView.settings.userAgentString = if (desktopUa) desktopUserAgent else mobileUserAgent
        webView.reload()
    }

    fun toggleImmersive() {
        immersive = !immersive
        activity.applyImmersiveMode(immersive)
        pushInsetsToPage()
    }

    fun changeHandleSide(onRight: Boolean) {
        handleOnRight = onRight
        store.saveHandleOnRight(onRight)
        activity.updateEdgeGestureExclusion()
    }

    fun changeHandleHidden(hidden: Boolean) {
        handleHidden = hidden
        store.saveHandleHidden(hidden)
        activity.updateEdgeGestureExclusion()
    }

    fun updateHandleFraction(fraction: Float, persist: Boolean) {
        handleFraction = fraction.coerceIn(0.15f, 0.86f)
        if (persist) store.saveHandleFraction(handleFraction)
    }

    fun openDrawerFromError() {
        drawerOpen = true
    }

    fun updateSystemInsets(topPx: Int, bottomPx: Int, leftPx: Int, rightPx: Int) {
        val density = activity.resources.displayMetrics.density.coerceAtLeast(1f)
        insetTop = topPx / density
        insetBottom = bottomPx / density
        insetLeft = leftPx / density
        insetRight = rightPx / density
        pushInsetsToPage()
    }

    fun setFullscreenVideo(active: Boolean) {
        fullscreenVideo = active
        pushInsetsToPage()
    }

    private fun formatInset(value: Float): String =
        String.format(Locale.US, "%.1fpx", if (immersive || fullscreenVideo) 0f else value.coerceAtLeast(0f))

    private fun pushInsetsToPage() {
        if (webView.url.isNullOrBlank() || showingErrorPage) return
        val top = formatInset(insetTop)
        val bottom = formatInset(insetBottom)
        val left = formatInset(insetLeft)
        val right = formatInset(insetRight)
        val js = "(function(){if(window.__casapilotSetInsets){window.__casapilotSetInsets('$top','$bottom','$left','$right');}})();"
        webView.evaluateJavascript(js, null)
    }

    private fun refreshViewportMetrics() {
        if (webView.url.isNullOrBlank() || showingErrorPage) return
        val js = """
            (function(){
              try {
                if (window.__casapilotSyncViewport) window.__casapilotSyncViewport();
                window.dispatchEvent(new Event('resize'));
              } catch (e) {}
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    /**
     * Third-party web apps opened from dashboard cards (Emby on :8096, EmbyX on :8090, ...).
     *
     * On this phone's WebView (vivo V2403A, Android 16, WebView 159) the viewport HEIGHT is
     * reported as 0 to CSS: `100vh`/`100dvh`/`100svh`/`100lvh`/`vmin` resolve to 0px,
     * `html{height:100%}` resolves to 0px and absolutely positioned children with
     * `top:0;bottom:0` collapse to 0 height — while `vw` and `window.innerHeight` (744) are
     * fine, and Chrome on the same phone is unaffected. CasaOS pages carry their own px-based
     * layout overrides (see injectBootstrap); ordinary sites rely on standard viewport
     * sizing, so this shim recreates it:
     *   1. root height = window.innerHeight px (important), body position:relative and
     *      min-height = innerHeight px, so `height:100%` chains and absolute fills work
     *      (verified live: Emby's login page renders).
     *   2. Every stylesheet rule's declarations that use vh/dvh/svh/lvh/vmin are rewritten
     *      to `calc(N * var(--casapilot-vh))` (a pixel CSS variable kept in sync with
     *      innerHeight), because viewport-height units are dead in this WebView (verified
     *      live: EmbyX's `.slide-container{height:100dvh}` collapsed the whole app to a
     *      black screen). Selectors are never touched, stylesheets added later by SPAs are
     *      picked up through a MutationObserver and the 1s tick.
     */
    private fun injectThirdPartyViewportFix() {
        injectViewportUnitFix(fixRoot = true)
    }

    /**
     * CasaOS's own pages need the stylesheet half of the same fix (fixRoot = false: the
     * bootstrap already owns the html/body/#app geometry, so the root-height/body block is
     * skipped). Bulma/Buefy rules such as
     * `.dropdown.is-mobile-modal > .dropdown-menu{max-height:calc(-120px + 100vh)}` collapse
     * to 0 height while viewport-height units are dead; that is why the dashboard's top-bar
     * dropdowns (account / system settings) only showed a full-screen dim backdrop with
     * nothing inside it (v1.8.2).
     */
    private fun injectOwnPageViewportUnitFix() {
        injectViewportUnitFix(fixRoot = false)
    }

    private fun injectViewportUnitFix(fixRoot: Boolean) {
        val js = """
            (function(){
              var FIX_ROOT = $fixRoot;
              var root = document.documentElement;
              if (!root) return;
              var seenSheets = window.__casapilotSeenSheets || (window.__casapilotSeenSheets = new WeakSet());
              var TEST_RE = /(^|[^\w.\-])-?\d*\.?\d+(?:dvh|svh|lvh|vh|vmin)(?![\w-])/;
              var UNIT_RE = /(^|[^\w.\-])(-?)(\d*\.?\d+)(dvh|svh|lvh|vh|vmin)(?![\w-])/g;
              function rewriteText(text){
                if (!text || !TEST_RE.test(text)) return null;
                var out = text.replace(UNIT_RE, function(m, pre, sign, num, unit){
                  var v = unit === 'vmin' ? '--casapilot-vmin' : '--casapilot-vh';
                  return pre + 'calc(' + (sign || '') + num + ' * var(' + v + ', 1px))';
                });
                return out === text ? null : out;
              }
              function rewriteRules(rules){
                if (!rules) return;
                for (var i = 0; i < rules.length; i++) {
                  var r = rules[i];
                  try {
                    if (r.style && r.style.cssText && TEST_RE.test(r.style.cssText)) {
                      var out = rewriteText(r.style.cssText);
                      if (out) r.style.cssText = out;
                    }
                  } catch (e) {}
                  try {
                    if (r.cssRules && r.cssRules.length) rewriteRules(r.cssRules);
                  } catch (e) {}
                }
              }
              function rewriteSheet(sheet){
                if (!sheet || seenSheets.has(sheet)) return;
                seenSheets.add(sheet);
                try { rewriteRules(sheet.cssRules); } catch (e) {}
              }
              function scanSheets(){
                try {
                  var list = document.styleSheets;
                  for (var i = 0; i < list.length; i++) rewriteSheet(list[i]);
                } catch (e) {}
              }
              // Some apps (EmbyX) compile their <style> text with the Tailwind CDN at runtime:
              // every DOM class change makes Tailwind rewrite the whole <style> textContent,
              // which throws away our CSSOM edits. Re-rewrite whenever that text changes.
              function rescanStyleEl(el){
                try {
                  if (!el || el.tagName !== 'STYLE') return;
                  if (el.__casapilotTxt !== el.textContent) el.__casapilotTxt = el.textContent;
                  if (el.sheet) {
                    seenSheets.delete(el.sheet);
                    rewriteSheet(el.sheet);
                  }
                } catch (e) {}
              }
              function scanStyleTags(){
                try {
                  var tags = document.getElementsByTagName('style');
                  for (var i = 0; i < tags.length; i++) {
                    var el = tags[i];
                    if (el.__casapilotTxt !== el.textContent) rescanStyleEl(el);
                  }
                } catch (e) {}
              }
              function scanNode(n){
                if (!n || n.nodeType !== 1) return;
                try {
                  if (n.tagName === 'STYLE' || (n.tagName === 'LINK' && n.rel && n.rel.indexOf('stylesheet') >= 0)) {
                    if (n.tagName === 'STYLE') { rescanStyleEl(n); return; }
                    if (n.sheet) rewriteSheet(n.sheet);
                    n.addEventListener('load', function(){ rewriteSheet(this.sheet); });
                    return;
                  }
                  if (n.querySelectorAll) {
                    var st = n.querySelectorAll('style,link[rel~="stylesheet"]');
                    for (var i = 0; i < st.length; i++) {
                      if (st[i].tagName === 'STYLE') { rescanStyleEl(st[i]); continue; }
                      if (st[i].sheet) rewriteSheet(st[i].sheet);
                    }
                  }
                } catch (e) {}
              }
              function apply(){
                try {
                  var w = window.innerWidth || 0;
                  var h = window.innerHeight || 0;
                  if (h < 1) return;
                  root.style.setProperty('--casapilot-vh', (h / 100) + 'px');
                  root.style.setProperty('--casapilot-vmin', (Math.min(w || h, h) / 100) + 'px');
                  if (FIX_ROOT) {
                    var body = document.body;
                    if (body) {
                      var px = h + 'px';
                      if (root.style.getPropertyValue('height') !== px || root.style.getPropertyPriority('height') !== 'important') {
                        root.style.setProperty('height', px, 'important');
                      }
                      if (getComputedStyle(body).position === 'static') {
                        body.style.setProperty('position', 'relative');
                      }
                      if (body.style.getPropertyValue('min-height') !== px) {
                        body.style.setProperty('min-height', px);
                      }
                    }
                  }
                  scanSheets();
                  scanStyleTags();
                } catch (e) {}
              }
              window.__casapilotViewportFix = apply;
              apply();
              if (!window.__casapilotViewportFixBound) {
                window.__casapilotViewportFixBound = true;
                window.addEventListener('resize', apply, {passive: true});
                window.addEventListener('orientationchange', function(){ setTimeout(apply, 250); }, {passive: true});
                if (window.MutationObserver) {
                  try {
                    var mo = new MutationObserver(function(muts){
                      for (var i = 0; i < muts.length; i++) {
                        var rec = muts[i];
                        var t = rec.target;
                        if (t && t.nodeType === 1 && t.tagName === 'STYLE') {
                          rescanStyleEl(t);
                          continue;
                        }
                        if (t && t.nodeType === 3 && t.parentNode && t.parentNode.tagName === 'STYLE') {
                          rescanStyleEl(t.parentNode);
                          continue;
                        }
                        var added = rec.addedNodes;
                        for (var j = 0; j < added.length; j++) scanNode(added[j]);
                      }
                    });
                    mo.observe(root, {childList: true, characterData: true, subtree: true});
                  } catch (e) {}
                }
                window.__casapilotViewportFixTimer = setInterval(apply, 1000);
              }
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    private fun injectBootstrap() {
        val top = formatInset(insetTop)
        val bottom = formatInset(insetBottom)
        val left = formatInset(insetLeft)
        val right = formatInset(insetRight)
        val js = """
            (function(){
              var root = document.documentElement;
              if (!root) return;
              window.__casapilotLastError = window.__casapilotLastError || '';
              window.__casapilotSetInsets = function(t, b, l, r){
                root.style.setProperty('--sat', t);
                root.style.setProperty('--sab', b);
                root.style.setProperty('--sal', l);
                root.style.setProperty('--sar', r);
              };
              window.__casapilotSetInsets('$top', '$bottom', '$left', '$right');
              // CasaOS derives #app height from --vh, which it computes only once on mount
              // as 1% of window.innerHeight. If the page mounted before the WebView had a
              // size, --vh is stuck at 0px and only the fixed wallpaper is visible.
              window.__casapilotSetImp = function(el, prop, val){
                if (!el || !el.style) return;
                try {
                  if (el.style.getPropertyValue(prop) === val && el.style.getPropertyPriority(prop) === 'important') return;
                  el.style.setProperty(prop, val, 'important');
                } catch (_) {}
              };
              window.__casapilotSyncViewport = function(){
                var h = window.innerHeight || root.clientHeight || 0;
                if (!h || h < 1) return 0;
                var unit = (h * 0.01) + 'px';
                root.style.setProperty('--casapilot-vh', unit);
                root.style.setProperty('--casapilot-app-height', h + 'px');
                root.style.setProperty('--app-height', h + 'px');
                root.style.setProperty('--vh', unit);
                var app = document.getElementById('app');
                if (app) {
                  window.__casapilotSetImp(app, '--vh', unit);
                  // CasaOS's scoped CSS sets `#app { height: 100dvh }` and the Home view
                  // uses `height: calc(100dvh - 44px) !important` on mobile. This phone's
                  // WebView resolves viewport units to 0px, which clipped the whole
                  // dashboard while the DOM was fully rendered. Force real pixel sizes.
                  window.__casapilotSetImp(app, 'height', h + 'px');
                  window.__casapilotSetImp(app, 'min-height', h + 'px');
                }
                return h;
              };
              // Runs on a timer (see below) and rewrites the Home dashboard geometry with
              // real pixel sizes every time Vue re-renders it. Pure CSS overrides were not
              // enough on the phone, so this also kills the top bar's fadeInDown intro
              // animation (with animation-fill-mode:both, a stalled animation clock leaves
              // the white top bar at opacity 0 forever).
              // Root cause found on the real device (vivo V2403A, Android 16, WebView 159):
              // the initial containing block reports 0 height there, so `100vh`/`100dvh`
              // and `height:100%` on html/body all resolve to 0px. Setting `html,body
              // {height:100%; overflow:hidden}` therefore clipped the whole document to a
              // 0px-tall viewport (only position:fixed layers escaped), which is why the
              // phone showed nothing but the wallpaper from v1.1 to v1.4 and a blank
              // white page in v1.5. Never constrain html/body height or overflow here —
              // let them size to their content and keep every size in px below.
              window.__casapilotEnforceLayout = function(){
                try {
                  var h = window.__casapilotSyncViewport();
                  if (!h) return;
                  var app = document.getElementById('app');
                  if (!app) return;
                  var setImp = window.__casapilotSetImp;
                  if (window.scrollY || window.scrollX || root.scrollTop) {
                    window.scrollTo(0, 0);
                  }
                  // Flatten the wallpaper onto #app itself (a parent's own background
                  // always paints behind its children) and take the separate fixed
                  // wallpaper layer out of painting and hit-testing entirely, so it can
                  // never cover the dashboard regardless of how the WebView orders layers.
                  var bgEl = document.getElementById('background');
                  if (bgEl) {
                    try {
                      var bi = '';
                      try { bi = getComputedStyle(bgEl).backgroundImage || ''; } catch (_) {}
                      if (bi && bi !== 'none') {
                        if (app.style.backgroundImage !== bi) {
                          app.style.setProperty('background-image', bi, 'important');
                        }
                        setImp(app, 'background-size', 'cover');
                        setImp(app, 'background-position', 'center center');
                        setImp(app, 'background-repeat', 'no-repeat');
                      }
                      setImp(bgEl, 'display', 'none');
                      var bgp = bgEl.parentElement;
                      if (bgp && bgp !== app) setImp(bgp, 'pointer-events', 'none');
                    } catch (_) {}
                  }
                  var out = document.querySelector('#app .out-container');
                  if (!out) return;
                  var top = null, contents = null, kids = out.children;
                  for (var i = 0; i < kids.length; i++) {
                    var k = kids[i];
                    if (!top && k.classList && k.classList.contains('top-bar')) top = k;
                    if (!contents && k.classList && k.classList.contains('contents')) contents = k;
                  }
                  if (!contents && !top) return;
                  setImp(out, 'position', 'relative');
                  setImp(out, 'z-index', '1');
                  setImp(out, 'display', 'block');
                  setImp(out, 'height', h + 'px');
                  setImp(out, 'min-height', h + 'px');
                  setImp(out, 'visibility', 'visible');
                  setImp(out, 'opacity', '1');
                  var barH = 44;
                  if (top) {
                    if (top.classList) {
                      top.classList.remove('animated');
                      top.classList.remove('fadeInDown');
                    }
                    setImp(top, 'animation', 'none');
                    setImp(top, 'opacity', '1');
                    setImp(top, 'transform', 'none');
                    setImp(top, 'visibility', 'visible');
                    setImp(top, 'display', 'flex');
                    setImp(top, 'position', 'relative');
                    setImp(top, 'z-index', '20');
                    setImp(top, 'height', '44px');
                    setImp(top, 'min-height', '44px');
                    var tr = top.getBoundingClientRect();
                    if (tr.height > 8 && tr.height < 200) barH = Math.round(tr.height);
                  }
                  if (contents) {
                    var ch = h - barH;
                    if (ch < 80) ch = Math.max(80, h - 44);
                    setImp(contents, 'display', 'block');
                    setImp(contents, 'height', ch + 'px');
                    setImp(contents, 'max-height', ch + 'px');
                    setImp(contents, 'min-height', '0px');
                    setImp(contents, 'overflow-y', 'auto');
                    setImp(contents, 'overflow-x', 'hidden');
                    setImp(contents, 'visibility', 'visible');
                    setImp(contents, 'opacity', '1');
                  }
                  window.__casapilotEnforceCount = (window.__casapilotEnforceCount || 0) + 1;
                } catch (e) {}
              };
              if (!window.__casapilotResizeBound) {
                window.__casapilotResizeBound = true;
                var casapilotEnforce = function(){
                  if (window.__casapilotEnforceLayout) window.__casapilotEnforceLayout();
                };
                window.addEventListener('resize', casapilotEnforce, {passive: true});
                window.addEventListener('orientationchange', casapilotEnforce, {passive: true});
                window.addEventListener('pageshow', casapilotEnforce, {passive: true});
                window.addEventListener('hashchange', function(){
                  casapilotEnforce();
                  setTimeout(casapilotEnforce, 150);
                  setTimeout(casapilotEnforce, 600);
                }, {passive: true});
                document.addEventListener('visibilitychange', casapilotEnforce, {passive: true});
              }
              if (!window.__casapilotEnforceTimer) {
                window.__casapilotEnforceTimer = setInterval(function(){
                  if (window.__casapilotEnforceLayout) window.__casapilotEnforceLayout();
                }, 500);
              }
              if (!window.__casapilotErrorBound) {
                window.__casapilotErrorBound = true;
                window.addEventListener('error', function(e){
                  var m = '';
                  if (e && e.target && (e.target.tagName === 'SCRIPT' || e.target.tagName === 'LINK')) {
                    m = '资源加载失败: ' + (e.target.src || e.target.href || e.target.tagName);
                  } else if (e) {
                    m = e.message || (e.error && e.error.message) || 'script error';
                  }
                  if (!m) return;
                  window.__casapilotLastError = String(m).slice(0, 300);
                  try {
                    if (window.CasaPilot && window.CasaPilot.reportJsError) {
                      window.CasaPilot.reportJsError(window.__casapilotLastError);
                    }
                  } catch (_) {}
                }, true);
                window.addEventListener('unhandledrejection', function(e){
                  var r = e && e.reason;
                  var m = r ? (r.message || ('' + r)) : 'unhandledrejection';
                  window.__casapilotLastError = String(m).slice(0, 300);
                  try {
                    if (window.CasaPilot && window.CasaPilot.reportJsError) {
                      window.CasaPilot.reportJsError(window.__casapilotLastError);
                    }
                  } catch (_) {}
                });
              }
              if (!document.getElementById('casapilot-style')) {
                var style = document.createElement('style');
                style.id = 'casapilot-style';
                style.textContent = 'html,body{box-sizing:border-box;margin:0 !important;padding:0 !important;height:auto !important;min-height:0 !important;overflow:visible !important;}#app{--vh:var(--casapilot-vh,1vh) !important;height:var(--casapilot-app-height,100vh) !important;min-height:var(--casapilot-app-height,100vh) !important;width:100vw !important;position:relative !important;isolation:isolate !important;z-index:0 !important;background-size:cover !important;background-position:center center !important;background-repeat:no-repeat !important;}#app #background{display:none !important;}#app .out-container{position:relative !important;z-index:1 !important;}#app .out-container > .top-bar{animation:none !important;opacity:1 !important;transform:none !important;visibility:visible !important;}#app .out-container > .contents{height:calc(var(--casapilot-app-height,100vh) - 44px) !important;max-height:calc(var(--casapilot-app-height,100vh) - 44px) !important;opacity:1 !important;visibility:visible !important;}body > div[style*="position: absolute"][style*="width: 100%"]{pointer-events:none !important;}body > div[style*="position: absolute"][style*="width: 100%"] > div > .dropdown{pointer-events:auto !important;}@media (max-width: 480px){#terminal .card .card-content{width:auto !important;max-width:100% !important;}}';
                (document.head || root).appendChild(style);
              }
              window.__casapilotEnforceLayout();
              try { window.dispatchEvent(new Event('resize')); } catch (e) {}
              (function(){
                var delays = [60, 200, 500, 1000, 1800, 3000, 5000];
                for (var i = 0; i < delays.length; i++) {
                  setTimeout(function(){
                    if (window.__casapilotEnforceLayout) window.__casapilotEnforceLayout();
                  }, delays[i]);
                }
              })();
              if (!document.body) return;
              var bg = getComputedStyle(document.body).backgroundColor;
              if (!bg || bg === 'rgba(0, 0, 0, 0)' || bg === 'transparent') {
                bg = getComputedStyle(root).backgroundColor;
              }
              if (!bg || bg === 'rgba(0, 0, 0, 0)' || bg === 'transparent') return;
              var m = bg.match(/rgba?\(\s*(\d+)\s*[,\s]\s*(\d+)\s*[,\s]\s*(\d+)/);
              if (m) {
                var rr = parseInt(m[1], 10), gg = parseInt(m[2], 10), bb = parseInt(m[3], 10);
                // CasaOS login has a default white body background behind a dark fixed
                // wallpaper; propagating white would turn the system bar strips white.
                if (rr >= 245 && gg >= 245 && bb >= 245) return;
              }
              root.style.backgroundColor = bg;
              if (window.CasaPilot && window.CasaPilot.setBackgroundColor) {
                window.CasaPilot.setBackgroundColor(bg);
              }
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    private fun applyShellColor(argb: Int) {
        if (argb == lastShellArgb) return
        lastShellArgb = argb
        val r = android.graphics.Color.red(argb)
        val g = android.graphics.Color.green(argb)
        val b = android.graphics.Color.blue(argb)
        shellBackgroundColor = Color(r, g, b)
        webView.setBackgroundColor(argb)
        activity.setRootBackground(argb)
        val luminance = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
        activity.updateSystemBarIcons(luminance > 0.58)
    }

    private fun showErrorPage(title: String, message: String, detail: String) {
        cancelBaseWatchdog()
        cancelAutoLogin()
        pendingWatchdogStage = null
        resetSessionBootstrap()
        loginOverlayVisible = false
        loginBusy = false
        loginMessage = ""
        loginError = null
        showingErrorPage = true
        pageError = PageError(title, message, detail)
        isLoading = false
        canGoBack = false
        applyShellColor(0xFF080B12.toInt())
        runCatching { webView.stopLoading() }
    }

    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != REQUEST_FILE_CHOOSER) return
        val callback = filePathCallback ?: return
        filePathCallback = null
        val results: Array<Uri>? = when {
            resultCode != Activity.RESULT_OK -> null
            data?.clipData != null -> {
                val clip = data.clipData
                Array(clip?.itemCount ?: 0) { index -> clip!!.getItemAt(index).uri }
            }
            data?.data != null -> arrayOf(data.data!!)
            else -> null
        }
        callback.onReceiveValue(results)
    }

    fun onResume() {
        webView.onResume()
    }

    fun onPause() {
        webView.onPause()
    }

    fun destroy() {
        cancelBaseWatchdog()
        cancelAutoLogin()
        controllerScope.cancel()
        filePathCallback?.onReceiveValue(null)
        filePathCallback = null
        onShowCustomView = null
        onHideCustomView = null
        runCatching {
            webView.stopLoading()
            webView.removeJavascriptInterface("CasaPilot")
            webView.destroy()
        }
    }

    inner class ShellBridge {
        @JavascriptInterface
        fun setBackgroundColor(cssColor: String?) {
            if (cssColor.isNullOrBlank()) return
            val match = COLOR_REGEX.find(cssColor) ?: return
            val r = match.groupValues[1].toIntOrNull()?.coerceIn(0, 255) ?: return
            val g = match.groupValues[2].toIntOrNull()?.coerceIn(0, 255) ?: return
            val b = match.groupValues[3].toIntOrNull()?.coerceIn(0, 255) ?: return
            val alpha = match.groupValues[4].toFloatOrNull() ?: 1f
            if (alpha < 0.05f) return
            val argb = android.graphics.Color.rgb(r, g, b)
            activity.runOnUiThread {
                applyShellColor(argb)
            }
        }

        @JavascriptInterface
        fun reportJsError(message: String?) {
            if (message.isNullOrBlank()) return
            activity.runOnUiThread {
                recordJsError(message)
            }
        }
    }

    companion object {
        const val REQUEST_FILE_CHOOSER = 4101
        private const val BASE_WATCHDOG_DELAY_MS = 3000L
        private const val STAGE3_POLL_MS = 2000L
        private const val STAGE3_SLOW_HINT_MS = 6000L
        private const val STAGE3_MAX_WAIT_MS = 150_000L
        private const val MAX_ASSET_BYTES = 32L * 1024L * 1024L
        private val CACHEABLE_ASSET_EXTENSIONS = setOf(
            "js", "mjs", "css", "woff2", "woff", "ttf", "otf",
            "svg", "png", "jpg", "jpeg", "webp", "gif", "ico", "mp4", "webm"
        )
        private val COLOR_REGEX =
            Regex("""rgba?\(\s*(\d+)\s*[,\s]\s*(\d+)\s*[,\s]\s*(\d+)(?:\s*[,/]\s*([0-9.]+))?\s*\)""")

        private val INSPECT_JS = """
            (function(){
              try {
                var app = document.getElementById('app');
                var ar = app ? app.getBoundingClientRect() : {width:0, height:0};
                var nodes = document.querySelectorAll('input,button,textarea,select,a');
                var hasPass = false, hasVisInput = false, hasVisBtn = false;
                for (var i = 0; i < nodes.length; i++) {
                  var el = nodes[i];
                  var r = el.getBoundingClientRect();
                  var s;
                  try { s = getComputedStyle(el); } catch (_) { continue; }
                  if (r.width < 2 || r.height < 2) continue;
                  if (s.visibility === 'hidden' || s.display === 'none' || parseFloat(s.opacity || '1') < 0.05) continue;
                  var tag = el.tagName.toLowerCase();
                  if (tag === 'input' || tag === 'textarea') {
                    hasVisInput = true;
                    if ((el.getAttribute('type') || '').toLowerCase() === 'password') hasPass = true;
                  }
                  if (tag === 'button' || tag === 'a') hasVisBtn = true;
                }
                var lp = document.querySelector('.login-panel');
                if (lp) {
                  var lr = lp.getBoundingClientRect();
                  if (lr.width < 2 || lr.height < 2) lp = null;
                }
                var cards = 0;
                try {
                  cards = document.querySelectorAll('.app-card').length;
                  if (!cards) cards = document.querySelectorAll('.app-list .handle').length;
                } catch (_) {}
                var txt = ((document.body && document.body.innerText) || '').replace(/\s+/g, ' ').trim();
                var geoText = '';
                var dvhPx = -1;
                try {
                  var pr = document.createElement('div');
                  pr.style.cssText = 'position:fixed;left:-9999px;top:0;width:1px;height:100dvh;visibility:hidden;pointer-events:none;';
                  (document.body || document.documentElement).appendChild(pr);
                  dvhPx = Math.round(pr.getBoundingClientRect().height);
                  pr.style.height = '100vh';
                  var vhPx = Math.round(pr.getBoundingClientRect().height);
                  if (pr.parentNode) pr.parentNode.removeChild(pr);
                  var rc = function(el){
                    if (!el) return '-';
                    var r = el.getBoundingClientRect();
                    return Math.round(r.width) + 'x' + Math.round(r.height) + '@' + Math.round(r.left) + ',' + Math.round(r.top);
                  };
                  var outEl = document.querySelector('#app .out-container');
                  var contEl = document.querySelector('#app .out-container > .contents') || document.querySelector('#app .contents');
                  var topEl = document.querySelector('#app .out-container > .top-bar');
                  var cardEl = document.querySelector('.app-card');
                  var g = 'dvh=' + dvhPx + ' vh=' + vhPx + ' out=' + rc(outEl) + ' cont=' + rc(contEl) + ' top=' + rc(topEl) + ' card=' + rc(cardEl);
                  if (topEl) {
                    var tcs = getComputedStyle(topEl);
                    g += ' topOp=' + tcs.opacity + ' topAn=' + (tcs.animationName === 'none' ? 'none' : tcs.animationName);
                  }
                  if (contEl) {
                    var ccs = getComputedStyle(contEl);
                    g += ' contH=' + ccs.height + ' contOv=' + ccs.overflowY + ' contDisp=' + ccs.display;
                  }
                  var desc = function(el){
                    if (!el) return '-';
                    var t = el.tagName.toLowerCase();
                    if (el.id) t += '#' + el.id;
                    var cls = String(el.className || '').split(' ').filter(function(c){ return !!c; }).slice(0, 2);
                    if (cls.length) t += '.' + cls.join('.');
                    if (!el.id && !cls.length && el.attributes) {
                      for (var ai = 0; ai < el.attributes.length; ai++) {
                        if (el.attributes[ai].name.indexOf('data-v-') === 0) { t += '[' + el.attributes[ai].name.slice(0, 13) + ']'; break; }
                      }
                    }
                    return t;
                  };
                  var ex = Math.round((window.innerWidth || 360) / 2), ey = Math.round((window.innerHeight || 744) * 0.62);
                  var hits = [];
                  try { hits = document.elementsFromPoint(ex, ey) || []; } catch (_) {}
                  var e1 = hits.length ? hits[0] : document.elementFromPoint(ex, ey);
                  g += ' efp=' + desc(e1);
                  g += ' hits=' + hits.slice(0, 3).map(desc).join('>');
                  var bgNow = document.getElementById('background');
                  g += ' bg=' + (bgNow ? (getComputedStyle(bgNow).display + '/' + getComputedStyle(bgNow).zIndex) : 'na');
                  if (cardEl) {
                    var cr = cardEl.getBoundingClientRect();
                    var ccs2 = getComputedStyle(cardEl);
                    var inView = cr.width > 20 && cr.height > 20 && cr.bottom > 0 && cr.top < (window.innerHeight || 744) && cr.right > 0 && cr.left < (window.innerWidth || 360);
                    g += ' cardVis=' + ((inView && ccs2.visibility !== 'hidden' && parseFloat(ccs2.opacity || '1') > 0.05) ? 1 : 0);
                  }
                  g += ' scroll=' + Math.round(window.scrollY || 0);
                  try {
                    g += ' html=' + Math.round(document.documentElement.getBoundingClientRect().height) + '/' + getComputedStyle(document.documentElement).overflowY + '/' + document.documentElement.clientHeight;
                  } catch (_) {}
                  g += ' css=' + (document.getElementById('casapilot-style') ? 1 : 0);
                  g += ' fix=' + (window.__casapilotEnforceCount || 0);
                  geoText = g;
                } catch (_) {}
                return JSON.stringify({
                  url: location.href,
                  hash: location.hash || '',
                  innerHeight: window.innerHeight || 0,
                  appWidth: Math.round(ar.width || 0),
                  appHeight: Math.round(ar.height || 0),
                  textLen: txt.length,
                  textSample: txt.slice(0, 80),
                  hasPasswordInput: hasPass,
                  hasVisibleInput: hasVisInput,
                  hasVisibleButton: hasVisBtn,
                  hasLoginPanel: !!lp,
                  readyState: document.readyState || '',
                  homeCards: cards,
                  lastError: window.__casapilotLastError || '',
                  dvhPx: dvhPx,
                  geoText: geoText
                });
              } catch (e) {
                return JSON.stringify({error: '' + e});
              }
            })();
        """.trimIndent()
    }
}
