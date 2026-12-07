package io.github.mangi.nexo.agent.browser

import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Message
import android.webkit.ConsoleMessage
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import java.util.Locale

internal data class BrowserClassifiedError(
    val code: String,
    val message: String,
)

internal sealed class BrowserUrlLoadingDecision {
    data object Allow : BrowserUrlLoadingDecision()
    data object Block : BrowserUrlLoadingDecision()
    data class LoadFallbackUrl(val url: String) : BrowserUrlLoadingDecision()
    data class OpenExternalScheme(val url: String) : BrowserUrlLoadingDecision()
}

/**
 * Navigation hardening rules for [AgentBrowserSession]:
 * - Classifies WebView/Chromium errors into accurate Chinese diagnostics instead of blanket failures.
 * - Filters `ERR_ABORTED` and stale superseded main-frame errors during rapid redirects.
 * - Blocks non-http(s) custom schemes in sub-frames and parses `intent://` `S.browser_fallback_url`.
 * - Provides a self-cleaning fallback proxy for `target="_blank"` links when tabs reach [BrowserTabManager.MAX_TABS].
 */
internal object BrowserNavigationPolicy {
    private const val INTENT_FRAGMENT_MARKER = "#Intent;"
    private const val FALLBACK_URL_PREFIX = "S.browser_fallback_url="
    private const val MAX_EXTERNAL_SCHEME_URL_CHARS = 512
    private const val FALLBACK_PROXY_TTL_MS = 5_000L

    fun isAbortedNavigationError(errorCode: Int, description: String?): Boolean {
        val desc = description?.trim().orEmpty()
        return desc.contains("ERR_ABORTED", ignoreCase = true)
    }

    fun isStaleErrorUrl(
        failedUrl: String?,
        currentTabUrl: String,
        previousTabUrl: String,
        committedUrl: String,
        isLoading: Boolean,
    ): Boolean {
        val failed = normalizeUrlForMatch(failedUrl)
        if (failed.isEmpty()) return false
        val current = normalizeUrlForMatch(currentTabUrl)
        val previous = normalizeUrlForMatch(previousTabUrl)
        val committed = normalizeUrlForMatch(committedUrl)
        if (previous.isNotEmpty() && failed == previous && current.isNotEmpty() && failed != current) {
            return true
        }
        if (!isLoading && committed.isNotEmpty() && failed != committed && failed != current) {
            return true
        }
        return false
    }

    fun classifyWebViewError(errorCode: Int, description: String?): BrowserClassifiedError {
        val desc = description?.trim().orEmpty()
        val upper = desc.uppercase(Locale.ROOT)
        return when {
            "ERR_CLEARTEXT_NOT_PERMITTED" in upper ->
                BrowserClassifiedError("CLEARTEXT_NOT_PERMITTED", "不支持明文 HTTP 连接")
            "ERR_NAME_NOT_RESOLVED" in upper || errorCode == WebViewClient.ERROR_HOST_LOOKUP ->
                BrowserClassifiedError("DNS_RESOLUTION_FAILED", "域名解析失败")
            "ERR_CONNECTION_RESET" in upper ->
                BrowserClassifiedError("CONNECTION_RESET", "连接被重置（目标站可能不可直连）")
            "ERR_TIMED_OUT" in upper || "ERR_CONNECTION_TIMED_OUT" in upper || errorCode == WebViewClient.ERROR_TIMEOUT ->
                BrowserClassifiedError("CONNECTION_TIMEOUT", "页面连接超时")
            "ERR_INTERNET_DISCONNECTED" in upper ->
                BrowserClassifiedError("INTERNET_DISCONNECTED", "当前无网络连接")
            "ERR_UNKNOWN_URL_SCHEME" in upper || errorCode == WebViewClient.ERROR_UNSUPPORTED_SCHEME ->
                BrowserClassifiedError("UNSUPPORTED_URL_SCHEME", "不支持该链接协议")
            "ERR_CONNECTION_REFUSED" in upper ->
                BrowserClassifiedError("CONNECTION_REFUSED", "目标服务器拒绝连接")
            "ERR_CONNECTION_CLOSED" in upper ->
                BrowserClassifiedError("CONNECTION_CLOSED", "连接被远端关闭")
            "ERR_CONNECTION_ABORTED" in upper ->
                BrowserClassifiedError("CONNECTION_ABORTED", "连接已中止")
            "ERR_ADDRESS_UNREACHABLE" in upper || "ERR_NETWORK_CHANGED" in upper ->
                BrowserClassifiedError("NETWORK_UNREACHABLE", "目标网络不可达")
            "ERR_SSL_" in upper || "ERR_CERT_" in upper || errorCode == WebViewClient.ERROR_FAILED_SSL_HANDSHAKE ->
                BrowserClassifiedError("SSL_ERROR", "安全连接（SSL）握手失败")
            "ERR_TOO_MANY_REDIRECTS" in upper || errorCode == WebViewClient.ERROR_REDIRECT_LOOP ->
                BrowserClassifiedError("REDIRECT_LOOP", "页面重定向次数过多")
            "ERR_PROXY_CONNECTION_FAILED" in upper ->
                BrowserClassifiedError("PROXY_ERROR", "代理服务器连接失败")
            "ERR_BLOCKED_BY_RESPONSE" in upper || "ERR_BLOCKED_BY_CLIENT" in upper ->
                BrowserClassifiedError("BLOCKED_BY_POLICY", "页面被站点安全策略拦截")
            errorCode == WebViewClient.ERROR_CONNECT ->
                BrowserClassifiedError("CONNECTION_FAILED", "无法连接到目标服务器")
            errorCode == WebViewClient.ERROR_IO ->
                BrowserClassifiedError("NETWORK_IO_ERROR", "网络连接读写异常")
            errorCode == WebViewClient.ERROR_BAD_URL ->
                BrowserClassifiedError("BAD_URL", "网址格式无效")
            errorCode == WebViewClient.ERROR_TOO_MANY_REQUESTS ->
                BrowserClassifiedError("TOO_MANY_REQUESTS", "请求过于频繁，请稍后重试")
            desc.isNotEmpty() ->
                BrowserClassifiedError("NETWORK_ERROR", "网页加载失败（${desc.take(64)}）")
            else ->
                BrowserClassifiedError("NETWORK_ERROR", "网页加载失败（错误码 $errorCode）")
        }
    }

    /** Parses `S.browser_fallback_url=...` from an Android `intent://` URI if it resolves to a safe http(s) URL. */
    fun extractIntentFallbackUrl(intentUrl: String): String? {
        val trimmed = intentUrl.trim()
        if (!trimmed.startsWith("intent:", ignoreCase = true)) return null
        val markerIndex = trimmed.indexOf(INTENT_FRAGMENT_MARKER, ignoreCase = true)
        if (markerIndex < 0) return null
        val fragment = trimmed.substring(markerIndex + INTENT_FRAGMENT_MARKER.length)
        for (segment in fragment.split(';')) {
            if (segment.equals("end", ignoreCase = true)) break
            if (segment.startsWith(FALLBACK_URL_PREFIX, ignoreCase = true)) {
                val rawValue = segment.substring(FALLBACK_URL_PREFIX.length).trim()
                if (rawValue.isEmpty()) return null
                val decoded = runCatching { Uri.decode(rawValue) }.getOrNull()?.trim().orEmpty()
                if (decoded.isEmpty()) return null
                return BrowserUrlValidator.validateNavigationUrl(decoded).getOrNull()
            }
        }
        return null
    }

    fun decideUrlLoading(
        url: String,
        isForMainFrame: Boolean,
        isInteractiveUserMode: Boolean,
        isPopupWindow: Boolean,
    ): BrowserUrlLoadingDecision {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return BrowserUrlLoadingDecision.Allow
        if (BrowserCookieIsolation.isForbiddenMainBrowserUrl(trimmed)) return BrowserUrlLoadingDecision.Block
        val scheme = trimmed.substringBefore(':', missingDelimiterValue = "").lowercase(Locale.ROOT)
        if (!isForMainFrame) {
            return when {
                scheme == "http" || scheme == "https" -> BrowserUrlLoadingDecision.Allow
                trimmed.equals("about:blank", ignoreCase = true) || trimmed.equals("about:srcdoc", ignoreCase = true) ->
                    BrowserUrlLoadingDecision.Allow
                else -> BrowserUrlLoadingDecision.Block
            }
        }
        if (trimmed.equals("about:blank", ignoreCase = true)) return BrowserUrlLoadingDecision.Allow
        if (scheme == "intent") {
            val fallback = extractIntentFallbackUrl(trimmed)
            return if (fallback != null && (!isPopupWindow || BrowserInteractionPolicy.confirmedQrWebAddress(fallback) != null)) {
                BrowserUrlLoadingDecision.LoadFallbackUrl(fallback)
            } else {
                BrowserUrlLoadingDecision.Block
            }
        }
        if (scheme == "tel" || scheme == "mailto") {
            return if (
                isInteractiveUserMode &&
                !isPopupWindow &&
                trimmed.length <= MAX_EXTERNAL_SCHEME_URL_CHARS &&
                trimmed.none(Char::isISOControl)
            ) {
                BrowserUrlLoadingDecision.OpenExternalScheme(trimmed)
            } else {
                BrowserUrlLoadingDecision.Block
            }
        }
        if (BrowserUrlValidator.validateNavigationUrl(trimmed).isFailure) return BrowserUrlLoadingDecision.Block
        if (isPopupWindow && BrowserInteractionPolicy.confirmedQrWebAddress(trimmed) == null) {
            return BrowserUrlLoadingDecision.Block
        }
        return BrowserUrlLoadingDecision.Allow
    }

    /** Captures a `target="_blank"` URL when tabs are full and redirects it cleanly into [targetView]. */
    fun createSameTabFallbackWebView(context: Context, targetView: WebView, mainHandler: Handler): WebView {
        val proxy = WebView(context)
        var destroyed = false
        fun destroyOnce() {
            if (destroyed) return
            destroyed = true
            mainHandler.post { runCatching { proxy.stopLoading() }; runCatching { proxy.destroy() } }
        }
        fun forwardUrl(rawUrl: String?) {
            val url = rawUrl?.trim().orEmpty()
            if (url.isEmpty() || url.equals("about:blank", ignoreCase = true)) return
            val resolved = if (url.startsWith("intent:", ignoreCase = true)) {
                extractIntentFallbackUrl(url)
            } else {
                BrowserUrlValidator.validateNavigationUrl(url).getOrNull()
            }
            if (resolved != null) targetView.loadUrl(resolved)
            destroyOnce()
        }
        proxy.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                forwardUrl(request.url?.toString())
                return true
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                forwardUrl(url)
            }
        }
        mainHandler.postDelayed({ destroyOnce() }, FALLBACK_PROXY_TTL_MS)
        return proxy
    }

    /** Non-blocking interactive WebView dispatch for user back/forward/reload actions on main thread. */
    fun dispatchUserHistoryOrReloadOnMain(
        tab: BrowserTabState,
        delta: Int,
        closePopupOnMain: (BrowserTabState) -> Unit,
        publishSnapshotOnMain: () -> Unit,
    ): Pair<String, String>? {
        val view = tab.webView ?: return "NO_PAGE" to "当前没有网页"
        if (delta < 0 && tab.popupParent != null && !view.canGoBack()) {
            closePopupOnMain(tab)
            return null
        }
        if (delta < 0 && !view.canGoBack()) return "HISTORY_UNAVAILABLE" to "当前没有可用的浏览记录"
        if (delta > 0 && !view.canGoForward()) return "HISTORY_UNAVAILABLE" to "当前没有可用的浏览记录"
        if (delta == 0 && tab.url.isBlank()) return "NO_PAGE" to "当前没有网页"
        tab.error = null
        tab.navigationGeneration.incrementAndGet()
        tab.isLoading = true
        tab.progress = 0
        publishSnapshotOnMain()
        when {
            delta < 0 -> view.goBack()
            delta > 0 -> view.goForward()
            view.url.isNullOrBlank() && tab.url.isNotBlank() -> view.loadUrl(tab.url)
            else -> view.reload()
        }
        return null
    }

    /** Handles `WebChromeClient.onCreateWindow` in interactive user mode (real tabs for `_blank`, popup only for `isDialog`). */
    fun handleUserCreateWindowOnMain(
        tab: BrowserTabState,
        view: WebView,
        isDialog: Boolean,
        isUserGesture: Boolean,
        transport: WebView.WebViewTransport,
        resultMsg: Message,
        tabManager: BrowserTabManager,
        appContext: Context?,
        mainHandler: Handler,
        cancelPageRequests: () -> Unit,
        createWebView: (Context, BrowserTabState) -> WebView,
        syncAndPublish: () -> Unit,
    ): Boolean {
        if (tab.tabId != tabManager.activeTabId || !isUserGesture) return false
        val container = tabManager.attachedContainer ?: return false
        if (isDialog) {
            if (tab.popupParent != null) return false
            cancelPageRequests()
            val popup = createWebView(view.context, tab)
            tab.markPopupOpening(view, popup)
            BrowserTabManager.attachWebView(popup, container)
            syncAndPublish()
            transport.webView = popup
            resultMsg.sendToTarget()
            return true
        }
        val created = tabManager.createTab(switchTo = true).getOrNull()
        if (created != null) {
            cancelPageRequests()
            val wrapper = MutableContextWrapper(container.context)
            val newView = createWebView(wrapper, created)
            created.contextWrapper = wrapper
            created.webView = newView
            created.isLoading = true
            created.openedByWindowOpen = true
            tabManager.swapVisibleTab(tab, created, appContext)
            syncAndPublish()
            transport.webView = newView
            resultMsg.sendToTarget()
            return true
        }
        transport.webView = createSameTabFallbackWebView(view.context, view, mainHandler)
        resultMsg.sendToTarget()
        return true
    }

    fun handleAgentCreateWindowOnMain(
        view: WebView,
        transport: WebView.WebViewTransport,
        resultMsg: Message,
        tabManager: BrowserTabManager,
        appContext: Context?,
        createWebView: (Context, BrowserTabState) -> WebView,
        syncAndPublish: () -> Unit,
    ): Boolean {
        val created = tabManager.createTab(switchTo = true).getOrNull() ?: return false
        val wrapper = MutableContextWrapper(appContext ?: view.context.applicationContext)
        val newView = createWebView(wrapper, created)
        created.contextWrapper = wrapper
        created.webView = newView
        created.isLoading = true
        created.openedByWindowOpen = true
        BrowserTabManager.layoutOffscreen(newView, appContext)
        syncAndPublish()
        transport.webView = newView
        resultMsg.sendToTarget()
        return true
    }

    fun handleCloseWindowOnMain(
        tab: BrowserTabState,
        window: WebView,
        tabManager: BrowserTabManager,
        appContext: Context?,
        mainHandler: Handler,
        closePopupOnMain: (BrowserTabState) -> Unit,
        syncAndPublish: () -> Unit,
    ) {
        if (tab.popupParent != null) {
            mainHandler.post { if (tab.webView === window) closePopupOnMain(tab) }
        } else if (tab.openedByWindowOpen && tabManager.tabCount() > 1) {
            mainHandler.post {
                if (tab.webView === window && tabManager.tabCount() > 1) {
                    val prev = tabManager.activeTab()
                    tabManager.closeTab(tab.tabId)?.let { closed ->
                        tabManager.swapVisibleTab(prev, closed.newActiveTab, appContext)
                        syncAndPublish()
                    }
                }
            }
        }
    }

    fun handleReceivedErrorOnMain(
        tab: BrowserTabState,
        request: WebResourceRequest,
        error: WebResourceError,
        setNavigationError: (BrowserTabState, String, String) -> Unit,
        publishSnapshot: () -> Unit,
    ) {
        handleReceivedErrorOnMain(
            tab = tab,
            method = request.method.orEmpty(),
            failedUrl = request.url?.toString().orEmpty(),
            isForMainFrame = request.isForMainFrame,
            errorCode = error.errorCode,
            description = error.description?.toString().orEmpty(),
            setNavigationError = setNavigationError,
            publishSnapshot = publishSnapshot,
        )
    }

    fun handleReceivedErrorOnMain(
        tab: BrowserTabState,
        method: String,
        failedUrl: String,
        isForMainFrame: Boolean,
        errorCode: Int,
        description: String?,
        setNavigationError: (BrowserTabState, String, String) -> Unit,
        publishSnapshot: () -> Unit,
    ) {
        val desc = description.orEmpty()
        if (isAbortedNavigationError(errorCode, desc)) return
        if (isForMainFrame && isStaleErrorUrl(failedUrl, tab.url, tab.previousUrl, tab.committedMainFrameUrl, tab.isLoading)) {
            return
        }
        tab.devTools.recordWebViewResourceError(
            method.ifBlank { "GET" },
            failedUrl,
            isForMainFrame,
            errorCode,
            desc,
        )
        if (isForMainFrame) {
            val classified = classifyWebViewError(errorCode, desc)
            setNavigationError(tab, classified.code, classified.message)
        } else {
            publishSnapshot()
        }
    }

    fun prepareUserLoadOnMain(
        tab: BrowserTabState,
        view: WebView,
        validatedUrl: String,
        isActiveTab: Boolean,
        syncMirrorToActiveTab: () -> Unit,
        publishSnapshotOnMain: () -> Unit,
    ) {
        tab.activePreviewToken = ""
        tab.activePreviewBaseDir = ""
        tab.activeLocalPreviewResolver = null
        tab.devTools.clear()
        tab.navigationGeneration.incrementAndGet()
        tab.currentLoadWaiter?.complete(BrowserLoadOutcome(false, "CANCELLED", "已被用户导航替代"))
        tab.markNavigationStarted(validatedUrl)
        if (isActiveTab) syncMirrorToActiveTab()
        publishSnapshotOnMain()
        view.loadUrl(validatedUrl)
    }

    fun stopUserLoadingOnMain(tab: BrowserTabState, publishSnapshotOnMain: () -> Unit) {
        tab.navigationGeneration.incrementAndGet()
        tab.currentLoadWaiter?.complete(BrowserLoadOutcome(false, "CANCELLED", "操作已取消"))
        runCatching { tab.webView?.stopLoading() }
        tab.isLoading = false
        tab.isPageVisible = tab.committedMainFrameUrl.isNotBlank()
        publishSnapshotOnMain()
    }

    fun consoleLevelName(level: ConsoleMessage.MessageLevel): String = when (level) {
        ConsoleMessage.MessageLevel.ERROR -> "ERROR"
        ConsoleMessage.MessageLevel.WARNING -> "WARN"
        ConsoleMessage.MessageLevel.DEBUG -> "DEBUG"
        ConsoleMessage.MessageLevel.TIP -> "INFO"
        else -> "LOG"
    }

    private fun normalizeUrlForMatch(url: String?): String =
        url?.trim()?.substringBefore('#')?.trimEnd('/').orEmpty()
}
