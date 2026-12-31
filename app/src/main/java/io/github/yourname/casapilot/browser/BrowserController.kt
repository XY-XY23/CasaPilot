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
import android.os.Message
import android.view.View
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
import java.util.Locale
import java.util.UUID

data class PageError(
    val title: String,
    val message: String,
    val detail: String
)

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

    var onShowCustomView: ((View, WebChromeClient.CustomViewCallback) -> Unit)? = null
    var onHideCustomView: (() -> Unit)? = null

    val activeServer: ServerConfig?
        get() = servers.firstOrNull { it.id == activeServerId } ?: servers.firstOrNull()

    private var mobileUserAgent: String = ""
    private val desktopUserAgent =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var popupCaptureView: WebView? = null
    private var failedUrl: String? = null
    private var fullscreenVideo = false
    private var insetTop = 0f
    private var insetBottom = 0f
    private var insetLeft = 0f
    private var insetRight = 0f
    private var lastShellArgb = 0xFF080B12.toInt()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var baseWatchdog: Runnable? = null
    private var baseWatchdogToken = 0

    private val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var autoLoginJob: Job? = null
    private var pendingSession: CasaOsSession? = null
    private var sessionInjectedForLoad = false
    private var loadGeneration = 0
    private var initialLoadDone = false
    private var lastLayoutWidth = 0
    private var lastLayoutHeight = 0

    init {
        configureWebView()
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
            setSupportMultipleWindows(true)
            allowFileAccess = true
            allowContentAccess = true
            builtInZoomControls = false
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_NO_CACHE
        }
        val baseUa = webView.settings.userAgentString ?: "Mozilla/5.0 (Linux; Android)"
        mobileUserAgent = "$baseUa CasaPilot/1.1"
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

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (showingErrorPage) return
                if (url.isNullOrBlank()) return
                val base = activeServer?.url
                if (baseWatchdog != null && base != null &&
                    (url.startsWith("http://") || url.startsWith("https://")) &&
                    !isSameServerDocument(url)
                ) {
                    cancelBaseWatchdog()
                }
                failedUrl = null
                isLoading = true
                currentUrl = url
                canGoBack = view?.canGoBack() == true
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (showingErrorPage) return
                if (url.isNullOrBlank()) return
                isLoading = false
                currentUrl = view?.url ?: url
                canGoBack = view?.canGoBack() == true
                val session = pendingSession
                if (session != null && !sessionInjectedForLoad && isSameServerDocument(url)) {
                    injectSession(session)
                    return
                }
                injectBootstrap()
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                if (showingErrorPage) return
                if (url.isNullOrBlank()) return
                currentUrl = url
                canGoBack = view?.canGoBack() == true
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame != true) return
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
                if (request?.isForMainFrame != true) return
                val url = request.url?.toString().orEmpty()
                val code = errorResponse?.statusCode ?: 0
                if (code < 400) return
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

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                if (resultMsg == null) return false
                if (!isAtCasaOsDashboard()) return false
                if (isAuthRoute()) return false
                if (popupCaptureView != null) return false
                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                val temp = WebView(activity)
                popupCaptureView = temp
                temp.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView?, request: WebResourceRequest?): Boolean {
                        capturePopupUrl(request?.url?.toString())
                        return true
                    }

                    @Deprecated("Deprecated in Java")
                    override fun shouldOverrideUrlLoading(v: WebView?, url: String?): Boolean {
                        capturePopupUrl(url)
                        return true
                    }
                }
                temp.webChromeClient = object : WebChromeClient() {
                    override fun onCloseWindow(window: WebView?) {
                        cancelPopupCapture()
                    }
                }
                transport.webView = temp
                resultMsg.sendToTarget()
                view?.postDelayed({
                    if (popupCaptureView === temp) cancelPopupCapture()
                }, 3000L)
                return true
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

    private fun capturePopupUrl(url: String?) {
        if (url.isNullOrBlank()) return
        cancelPopupCapture()
        when {
            isApplicationJump(url) -> {
                // A different host/port (for example an Emby app on another port):
                // open it as a top-level page instead of an iframe-prone popup window.
                loadUrlInternal(url)
            }
            isSameServerDocument(url) -> {
                // A CasaOS-internal route/popup: let the main WebView follow it normally.
                loadUrlInternal(url)
            }
            else -> {
                // Unknown / unsupported popup target: do not hijack the main page.
            }
        }
    }

    private fun cancelPopupCapture() {
        val temp = popupCaptureView ?: return
        popupCaptureView = null
        runCatching {
            temp.stopLoading()
            temp.destroy()
        }
    }

    private fun isAtCasaOsDashboard(): Boolean {
        val base = activeServer?.url ?: return false
        val current = webView.url ?: return false
        return try {
            val a = Uri.parse(base)
            val b = Uri.parse(current)
            val schemeA = a.scheme?.lowercase(Locale.US)
            val schemeB = b.scheme?.lowercase(Locale.US)
            val portA = if (a.port > 0) a.port else if (schemeA == "https") 443 else 80
            val portB = if (b.port > 0) b.port else if (schemeB == "https") 443 else 80
            schemeA == schemeB &&
                a.host.equals(b.host, ignoreCase = true) &&
                portA == portB &&
                b.path.orEmpty().trim('/') == a.path.orEmpty().trim('/')
        } catch (_: Exception) {
            false
        }
    }

    private fun isApplicationJump(url: String): Boolean {
        val base = activeServer?.url ?: return false
        return try {
            val a = Uri.parse(base)
            val b = Uri.parse(url)
            val schemeB = b.scheme?.lowercase(Locale.US)
            if (schemeB != "http" && schemeB != "https") return false
            val sameOrigin = a.scheme.equals(b.scheme, ignoreCase = true) &&
                a.host.equals(b.host, ignoreCase = true) &&
                effectivePort(a) == effectivePort(b)
            !sameOrigin
        } catch (_: Exception) {
            false
        }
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

    private fun isAuthRoute(): Boolean {
        val url = webView.url.orEmpty().lowercase(Locale.US)
        return url.contains("#/login") || url.contains("#/welcome") || url.contains("#/init")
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

    private fun loadUrlInternal(url: String) {
        showingErrorPage = false
        pageError = null
        failedUrl = null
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

    private fun loadBaseUrl(
        url: String,
        stage: Int = stageForUrl(url),
        autoLogin: Boolean = true
    ) {
        initialLoadDone = true
        cancelBaseWatchdog()
        cancelAutoLogin()
        loadGeneration++
        pendingSession = null
        sessionInjectedForLoad = false
        loadUrlInternal(url)
        startBaseWatchdog(stage)
        val server = activeServer
        if (autoLogin && server != null && server.hasCredentials) {
            startAutoLogin(server, loadGeneration)
        }
    }

    private fun startAutoLogin(server: ServerConfig, generation: Int) {
        autoLoginJob?.cancel()
        autoLoginJob = controllerScope.launch {
            val outcome = CasaOsAuth.login(server.url, server.username, server.password)
            if (generation != loadGeneration) return@launch
            when (outcome) {
                is LoginOutcome.Success -> {
                    pendingSession = outcome.session
                    sessionInjectedForLoad = false
                    cancelBaseWatchdog()
                    startBaseWatchdog(3)
                    val current = webView.url.orEmpty()
                    if (!isLoading && isSameServerDocument(current)) {
                        injectSession(outcome.session)
                    }
                }
                is LoginOutcome.TwoFactorRequired -> {
                    pendingSession = null
                    sessionInjectedForLoad = false
                    val base = server.url.trimEnd('/')
                    loadUrlInternal("$base/#/login")
                    startBaseWatchdog(2)
                    Toast.makeText(
                        activity,
                        activity.getString(R.string.toast_two_factor_required),
                        Toast.LENGTH_LONG
                    ).show()
                }
                is LoginOutcome.Failure -> {
                    pendingSession = null
                    failedUrl = server.url
                    showErrorPage(
                        activity.getString(R.string.error_login_title),
                        outcome.message,
                        outcome.detail
                    )
                }
            }
        }
    }

    private fun cancelAutoLogin() {
        autoLoginJob?.cancel()
        autoLoginJob = null
    }

    private fun injectSession(session: CasaOsSession) {
        if (sessionInjectedForLoad) return
        sessionInjectedForLoad = true
        pendingSession = null
        val base = activeServer?.url ?: return
        val cookieManager = CookieManager.getInstance()
        session.cookies.forEach { cookie ->
            runCatching { cookieManager.setCookie(base, cookie) }
        }
        runCatching { cookieManager.flush() }
        val version = session.version.ifBlank { "0.0.0" }
        val js = """
            (function(){
              try {
                localStorage.setItem('access_token', ${JSONObject.quote(session.accessToken)});
                localStorage.setItem('refresh_token', ${JSONObject.quote(session.refreshToken)});
                localStorage.setItem('expires_at', ${JSONObject.quote(session.expiresAt)});
                localStorage.setItem('user', ${JSONObject.quote(session.userJson)});
                localStorage.setItem('version', ${JSONObject.quote(version)});
                if (window.location.hash !== '#/') {
                  window.location.hash = '#/';
                }
                return 'ok';
              } catch (e) {
                return 'err:' + e;
              }
            })();
        """.trimIndent()
        val generation = loadGeneration
        webView.evaluateJavascript(js) {
            mainHandler.postDelayed({
                if (generation != loadGeneration || showingErrorPage) return@postDelayed
                webView.reload()
            }, 220L)
        }
    }

    private fun startBaseWatchdog(stage: Int) {
        cancelBaseWatchdog()
        val base = activeServer?.url?.trimEnd('/') ?: return
        val token = baseWatchdogToken
        val generation = loadGeneration
        val runnable = Runnable {
            if (token != baseWatchdogToken || generation != loadGeneration) return@Runnable
            if (showingErrorPage) return@Runnable
            if (autoLoginJob?.isActive == true) {
                startBaseWatchdog(stage)
                return@Runnable
            }
            val current = webView.url.orEmpty()
            if (!current.startsWith("http://") && !current.startsWith("https://")) return@Runnable
            if (!isSameServerDocument(current)) return@Runnable
            if (stage == 3 && pendingSession != null && !sessionInjectedForLoad) {
                startBaseWatchdog(3)
                return@Runnable
            }
            checkPageHasContent { hasContent ->
                if (token != baseWatchdogToken || generation != loadGeneration) return@checkPageHasContent
                if (hasContent) {
                    baseWatchdog = null
                    return@checkPageHasContent
                }
                when (stage) {
                    0 -> {
                        loadUrlInternal("$base/#/welcome")
                        startBaseWatchdog(1)
                    }
                    1 -> {
                        loadUrlInternal("$base/#/login")
                        startBaseWatchdog(2)
                    }
                    else -> {
                        failedUrl = current.ifBlank { base }
                        showErrorPage(
                            activity.getString(R.string.error_blank_title),
                            activity.getString(R.string.error_blank_message),
                            current.ifBlank { base }
                        )
                    }
                }
            }
        }
        baseWatchdog = runnable
        mainHandler.postDelayed(runnable, BASE_WATCHDOG_DELAY_MS)
    }

    private fun cancelBaseWatchdog() {
        baseWatchdogToken++
        baseWatchdog?.let { mainHandler.removeCallbacks(it) }
        baseWatchdog = null
    }

    private fun checkPageHasContent(onResult: (Boolean) -> Unit) {
        val js = """
            (function(){
              try {
                var body = document.body;
                if (!body) return false;
                var app = document.getElementById('app');
                if (app) {
                  var ar = app.getBoundingClientRect();
                  if (ar.width < 10 || ar.height < 10) return false;
                }
                var text = (body.innerText || '').replace(/\s+/g, '');
                if (text.length >= 2) return true;
                var nodes = document.querySelectorAll('input, button, a[href], img, video, canvas');
                for (var i = 0; i < nodes.length; i++) {
                  var r = nodes[i].getBoundingClientRect();
                  if (r.width > 1 && r.height > 1) return true;
                }
                return false;
              } catch (e) {
                return true;
              }
            })();
        """.trimIndent()
        webView.evaluateJavascript(js) { raw ->
            val hasContent = raw?.trim()?.trim('"')?.toBooleanStrictOrNull() ?: false
            onResult(hasContent)
        }
    }

    fun openInitializationPage() {
        val base = activeServer?.url?.trimEnd('/') ?: return
        drawerOpen = false
        loadBaseUrl("$base/#/welcome", 1, autoLogin = false)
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
                pendingSession = null
                sessionInjectedForLoad = false
                showingErrorPage = false
                pageError = null
                failedUrl = null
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
        loadBaseUrl(url, 0)
    }

    fun reload() {
        if (showingErrorPage) retry() else webView.reload()
    }

    fun retry() {
        val url = failedUrl ?: activeServer?.url ?: return
        loadBaseUrl(url, stageForUrl(url))
    }

    fun goBack(): Boolean {
        if (showingErrorPage && !webView.canGoBack()) {
            goHome()
            return true
        }
        if (!webView.canGoBack()) return false
        webView.goBack()
        return true
    }

    fun clearWebViewCache() {
        webView.clearCache(true)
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

    private fun injectBootstrap() {
        val top = formatInset(insetTop)
        val bottom = formatInset(insetBottom)
        val left = formatInset(insetLeft)
        val right = formatInset(insetRight)
        val js = """
            (function(){
              var root = document.documentElement;
              if (!root) return;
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
              window.__casapilotSyncViewport = function(){
                var h = window.innerHeight || root.clientHeight || 0;
                if (!h || h < 1) return;
                var unit = (h * 0.01) + 'px';
                root.style.setProperty('--casapilot-vh', unit);
                root.style.setProperty('--app-height', h + 'px');
                var app = document.getElementById('app');
                if (app) app.style.setProperty('--vh', unit);
              };
              if (!window.__casapilotResizeBound) {
                window.__casapilotResizeBound = true;
                window.addEventListener('resize', function(){
                  if (window.__casapilotSyncViewport) window.__casapilotSyncViewport();
                }, {passive: true});
              }
              if (!document.getElementById('casapilot-style')) {
                var style = document.createElement('style');
                style.id = 'casapilot-style';
                style.textContent = 'html,body{box-sizing:border-box;}#app{--vh:var(--casapilot-vh,1vh) !important;}';
                (document.head || root).appendChild(style);
              }
              window.__casapilotSyncViewport();
              try { window.dispatchEvent(new Event('resize')); } catch (e) {}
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
        pendingSession = null
        sessionInjectedForLoad = false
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
        cancelPopupCapture()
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
    }

    companion object {
        const val REQUEST_FILE_CHOOSER = 4101
        private const val BASE_WATCHDOG_DELAY_MS = 3000L
        private val COLOR_REGEX =
            Regex("""rgba?\(\s*(\d+)\s*[,\s]\s*(\d+)\s*[,\s]\s*(\d+)(?:\s*[,/]\s*([0-9.]+))?\s*\)""")
    }
}
