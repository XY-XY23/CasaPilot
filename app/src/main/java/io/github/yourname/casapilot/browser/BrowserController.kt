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
import android.text.TextUtils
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import io.github.yourname.casapilot.MainActivity
import io.github.yourname.casapilot.R
import io.github.yourname.casapilot.data.ServerConfig
import io.github.yourname.casapilot.data.ServerStore
import io.github.yourname.casapilot.data.defaultServerName
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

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

    init {
        configureWebView()
        ensureActiveServer()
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
        mobileUserAgent = "$baseUa CasaPilot/1.0"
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
                if (url.isNullOrBlank() || url.startsWith(ERROR_BASE_URL)) return
                val base = activeServer?.url
                if (baseWatchdog != null && base != null && (url.startsWith("http://") || url.startsWith("https://")) && !isSameServerDocument(url)) {
                    cancelBaseWatchdog()
                }
                showingErrorPage = false
                failedUrl = null
                isLoading = true
                currentUrl = url
                canGoBack = view?.canGoBack() == true
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (url.isNullOrBlank() || url.startsWith(ERROR_BASE_URL)) return
                isLoading = false
                currentUrl = view?.url ?: url
                canGoBack = view?.canGoBack() == true
                injectBootstrap()
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                if (url.isNullOrBlank() || url.startsWith(ERROR_BASE_URL)) return
                currentUrl = url
                canGoBack = view?.canGoBack() == true
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame != true) return
                if (request.url?.toString()?.startsWith(ERROR_BASE_URL) == true) return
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
                if (url.startsWith(ERROR_BASE_URL)) return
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

    private fun loadBaseUrl(url: String, stage: Int = stageForUrl(url)) {
        cancelBaseWatchdog()
        loadUrlInternal(url)
        startBaseWatchdog(stage)
    }

    private fun startBaseWatchdog(stage: Int) {
        cancelBaseWatchdog()
        val base = activeServer?.url?.trimEnd('/') ?: return
        val token = baseWatchdogToken
        val runnable = Runnable {
            if (token != baseWatchdogToken) return@Runnable
            val current = webView.url.orEmpty()
            if (!current.startsWith("http://") && !current.startsWith("https://")) return@Runnable
            if (!isSameServerDocument(current)) return@Runnable
            checkPageHasContent { hasContent ->
                if (token != baseWatchdogToken) return@checkPageHasContent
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
                        failedUrl = base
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
                var text = (body.innerText || '').replace(/\s+/g, '');
                if (text.length >= 2) return true;
                if (document.querySelector('input, button, a[href], img, video, canvas')) return true;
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
        loadBaseUrl("$base/#/welcome", 1)
    }

    fun saveServer(id: String?, rawName: String, normalizedUrl: String, note: String): ServerConfig {
        val candidateId = id ?: UUID.randomUUID().toString()
        val existing = servers.firstOrNull { it.id == candidateId }
        val hadDefault = servers.any { it.isDefault }
        val finalName = rawName.trim().ifBlank { defaultServerName(normalizedUrl) }
        var config = ServerConfig(
            id = candidateId,
            name = finalName,
            url = normalizedUrl,
            note = note.trim(),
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
                showingErrorPage = false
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
              root.style.setProperty('--vh', window.innerHeight + 'px');
              root.style.setProperty('--app-height', window.innerHeight + 'px');
              if (!window.__casapilotResizeBound) {
                window.__casapilotResizeBound = true;
                window.addEventListener('resize', function(){
                  root.style.setProperty('--vh', window.innerHeight + 'px');
                  root.style.setProperty('--app-height', window.innerHeight + 'px');
                }, {passive: true});
              }
              if (!document.getElementById('casapilot-style')) {
                var style = document.createElement('style');
                style.id = 'casapilot-style';
                style.textContent = 'html,body{box-sizing:border-box;}';
                (document.head || root).appendChild(style);
              }
              if (!document.body) return;
              var bg = getComputedStyle(document.body).backgroundColor;
              if (!bg || bg === 'rgba(0, 0, 0, 0)' || bg === 'transparent') {
                bg = getComputedStyle(root).backgroundColor;
              }
              if (!bg || bg === 'rgba(0, 0, 0, 0)' || bg === 'transparent') return;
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
        showingErrorPage = true
        isLoading = false
        canGoBack = false
        applyShellColor(0xFF080B12.toInt())
        val retryLabel = activity.getString(R.string.error_retry)
        val initLabel = activity.getString(R.string.error_init)
        val serversLabel = activity.getString(R.string.error_servers)
        val tip = activity.getString(R.string.error_tip)
        val safeTitle = TextUtils.htmlEncode(title)
        val safeMessage = TextUtils.htmlEncode(message)
        val safeDetail = TextUtils.htmlEncode(detail)
        val safeTip = TextUtils.htmlEncode(tip)
        val html = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
              <title>$safeTitle</title>
              <style>
                :root { color-scheme: dark; }
                * { box-sizing: border-box; }
                html, body { margin: 0; padding: 0; min-height: 100%; background: #080B12; color: #E6EDF7; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "Noto Sans SC", sans-serif; }
                body { display: flex; align-items: center; justify-content: center; min-height: 100vh; padding: 24px; }
                .card { width: 100%; max-width: 420px; background: linear-gradient(160deg, #111A2C 0%, #0B1220 100%); border: 1px solid #24314A; border-radius: 24px; padding: 28px 24px 24px; box-shadow: 0 24px 60px rgba(0,0,0,.45); text-align: center; }
                .logo { width: 72px; height: 72px; margin: 0 auto 18px; border-radius: 22px; background: radial-gradient(circle at 30% 20%, #1D2E52 0%, #0C1322 70%); border: 1px solid #2B3E62; display: flex; align-items: center; justify-content: center; }
                h1 { margin: 0 0 10px; font-size: 21px; font-weight: 700; letter-spacing: .2px; }
                p { margin: 0 0 14px; color: #94A3B8; font-size: 14px; line-height: 1.65; }
                .detail { margin: 0 0 20px; padding: 10px 12px; border-radius: 12px; background: #0A1020; border: 1px solid #1E2A40; color: #7DD3FC; font-size: 12px; word-break: break-all; font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace; }
                .actions { display: flex; flex-direction: column; gap: 10px; margin-bottom: 18px; }
                a.btn { display: inline-flex; align-items: center; justify-content: center; min-height: 48px; border-radius: 14px; text-decoration: none; font-size: 15px; font-weight: 600; padding: 0 16px; }
                a.primary { color: #04121A; background: linear-gradient(120deg, #4FE3FF, #7C8CFF); }
                a.secondary { color: #D6E4FF; background: #17223A; border: 1px solid #2C3D5C; }
                .tip { margin: 0; font-size: 12px; color: #64748B; }
              </style>
            </head>
            <body>
              <div class="card">
                <div class="logo">
                  <svg width="44" height="44" viewBox="0 0 108 108" fill="none" xmlns="http://www.w3.org/2000/svg">
                    <path d="M18 57C16 36 33 19 55 19C75 19 91 31 94 50" stroke="#4FE3FF" stroke-width="5" stroke-linecap="round"/>
                    <path d="M27 55L54 31L81 55" stroke="#6D8CFF" stroke-width="7" stroke-linecap="round" stroke-linejoin="round"/>
                    <path d="M35 51V78H73V51" stroke="#9B86FF" stroke-width="7" stroke-linecap="round" stroke-linejoin="round"/>
                    <path d="M44 59H60M44 66H60M44 73H56" stroke="#6FEDFF" stroke-width="5" stroke-linecap="round"/>
                  </svg>
                </div>
                <h1>$safeTitle</h1>
                <p>$safeMessage</p>
                <div class="detail">$safeDetail</div>
                <div class="actions">
                  <a class="btn primary" href="casapilot://retry">$retryLabel</a>
                  <a class="btn secondary" href="casapilot://init">$initLabel</a>
                  <a class="btn secondary" href="casapilot://servers">$serversLabel</a>
                </div>
                <p class="tip">$safeTip</p>
              </div>
            </body>
            </html>
        """.trimIndent()
        webView.loadDataWithBaseURL(ERROR_BASE_URL, html, "text/html", "utf-8", null)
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
        private const val ERROR_BASE_URL = "casapilot://error"
        private val COLOR_REGEX =
            Regex("""rgba?\(\s*(\d+)\s*[,\s]\s*(\d+)\s*[,\s]\s*(\d+)(?:\s*[,/]\s*([0-9.]+))?\s*\)""")
    }
}
