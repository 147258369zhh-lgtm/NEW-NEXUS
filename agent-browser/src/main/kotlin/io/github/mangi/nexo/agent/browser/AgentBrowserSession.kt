package io.github.mangi.nexo.agent.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import io.github.mangi.nexo.agent.accessibility.MainThreadCallGate
import io.github.mangi.nexo.agent.media.encodeAgentScreenPng
import io.github.mangi.nexo.agent.tool.requiredText
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

data class BrowserSessionSnapshot(
    val available: Boolean = false,
    val url: String = "",
    val displayUrl: String = "",
    val host: String = "",
    val title: String = "",
    val isLoading: Boolean = false,
    val isPageVisible: Boolean = false,
    val hasCommittedPage: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val error: String? = null,
    val isUserControlling: Boolean = false,
    val lastAgentRunId: String? = null,
    val lastAgentToolCallId: String? = null,
    val desktopMode: Boolean = false,
)

data class BrowserImage(
    val dataUrl: String,
    val mimeType: String,
    val bytes: Int,
    val width: Int,
    val height: Int,
)

data class BrowserToolResult(
    val content: String,
    val images: List<BrowserImage> = emptyList(),
)

data class BrowserConsoleEntry(
    val level: String,
    val message: String,
    val source: String,
    val line: Int,
)

data class BrowserLocalPreviewFile(
    val mimeType: String,
    val bytes: ByteArray,
)

typealias BrowserLocalPreviewResolver = (requestedPath: String) -> BrowserLocalPreviewFile?

object BrowserLocalPreviewPolicy {
    const val PREVIEW_ORIGIN = "https://workspace.preview.nexo.local"
    const val PREVIEW_HOST = "workspace.preview.nexo.local"

    /** Validates a preview path and splits it into (baseDir, entryFileName) without allowing '..' traversal. */
    fun splitBaseAndEntry(rawPath: String): Pair<String, String>? {
        val clean = rawPath.trim().replace('\\', '/')
        if (clean.isEmpty() || clean.any(Char::isISOControl)) return null
        val isAbsolute = clean.startsWith("/")
        val segments = clean.split('/').filter { it.isNotEmpty() && it != "." }
        if (segments.isEmpty() || segments.any { it == ".." }) return null
        val fileName = segments.last()
        val dirSegments = segments.dropLast(1)
        val baseDir = when {
            isAbsolute && dirSegments.isEmpty() -> "/"
            isAbsolute -> "/" + dirSegments.joinToString("/")
            else -> dirSegments.joinToString("/")
        }
        return baseDir to fileName
    }

    /** Extracts a safe relative path under [expectedToken] for workspace.preview.nexo.local requests. */
    fun resolveRequestTarget(url: String, expectedToken: String, baseDir: String): String? {
        if (expectedToken.isEmpty()) return null
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true) ||
            !uri.host.equals(PREVIEW_HOST, ignoreCase = true)
        ) return null
        val rawPath = uri.encodedPath ?: return null
        if (rawPath.contains("%2e", ignoreCase = true) || rawPath.contains("%5c", ignoreCase = true)) return null
        val segments = (uri.path ?: return null).trimStart('/').split('/')
        if (segments.size < 2 || segments[0] != expectedToken) return null
        val relSegments = segments.drop(1).filter { it.isNotEmpty() && it != "." }
        if (relSegments.isEmpty() || relSegments.any { it == ".." || '\\' in it || it.any(Char::isISOControl) }) {
            return null
        }
        val rel = relSegments.joinToString("/")
        return when {
            baseDir.isEmpty() -> rel
            baseDir == "/" -> "/$rel"
            else -> "$baseDir/$rel"
        }
    }
}

/**
 * 同一会话内由 Agent 与用户共享的浏览器页面。
 *
 * WebView 可以离屏工作，也可以临时挂到 App 的浏览器页面供用户接管。
 */
// 共享 WebView 必须跨工具调用存活；Activity 容器只在浏览器页面可见时持有，并在 dispose 时解绑。
@SuppressLint("StaticFieldLeak")
class AgentBrowserSession(
    private val onIdle: () -> Unit = {},
    private val isDataClearing: () -> Boolean = { false },
    private val launchUserWindow: ((Context) -> Unit)? = null,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val operationLock = ReentrantLock()
    private val interrupted = AtomicBoolean(false)
    private val operationEpoch = AtomicLong(0L)
    private val navigationGeneration = AtomicLong(0L)

    private val mutableSnapshots = MutableStateFlow(BrowserSessionSnapshot())
    val snapshots: StateFlow<BrowserSessionSnapshot> = mutableSnapshots.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var contextWrapper: MutableContextWrapper? = null

    @Volatile
    private var webView: WebView? = null

    @Volatile
    private var attachedContainer: ViewGroup? = null

    private var interactionHost: BrowserUserInteractionHost? = null
    private var hostForeground = false
    private var popupParent: WebView? = null
    private var userHandoffGeneration = 0L

    @Volatile
    private var currentLoadWaiter: LoadWaiter? = null

    @Volatile
    private var currentUrl: String = ""

    @Volatile
    private var currentHost: String = ""

    @Volatile
    private var currentTitle: String = ""

    @Volatile
    private var currentError: String? = null

    @Volatile
    private var currentHttpStatus: Int? = null

    @Volatile
    private var currentProgress: Int = 0

    @Volatile
    private var currentLoading: Boolean = false

    @Volatile
    private var currentPageVisible: Boolean = false

    @Volatile
    private var committedMainFrameUrl: String = ""

    @Volatile
    private var userControlActive: Boolean = false

    @Volatile
    private var desktopModeEnabled: Boolean = false

    @Volatile
    private var defaultUserAgent: String = ""

    @Volatile
    private var activeActionIsUserInitiated: Boolean = false

    @Volatile
    private var activeOperationEpoch: Long = 0L

    @Volatile
    private var lastAgentToolCallId: String? = null

    @Volatile
    private var lastAgentRunId: String? = null

    @Volatile
    private var activeAgentRunId: String? = null

    @Volatile
    private var closed = false

    private val consoleLock = Any()
    private val consoleEntries = ArrayDeque<BrowserConsoleEntry>()

    @Volatile
    private var activeLocalPreviewResolver: BrowserLocalPreviewResolver? = null

    @Volatile
    private var activePreviewToken: String = ""

    @Volatile
    private var activePreviewBaseDir: String = ""

    fun initialize(context: Context) {
        if (appContext == null) {
            synchronized(this) {
                if (appContext == null) appContext = context.applicationContext
            }
        }
    }

    fun execute(
        context: Context,
        args: JSONObject,
        runId: String,
        toolCallId: String,
        checkCancellation: () -> Unit = {},
        localPreviewResolver: BrowserLocalPreviewResolver? = null,
    ): BrowserToolResult {
        val result = executeInternal(
            context = context,
            args = args,
            userInitiated = false,
            agentRunId = runId,
            checkCancellation = checkCancellation,
            localPreviewResolver = localPreviewResolver,
        )
        val succeeded = runCatching { JSONObject(result.content).optBoolean("ok", false) }
            .getOrDefault(false)
        if (succeeded && toolCallId.isNotBlank()) {
            runCatching {
                callOnMain {
                    lastAgentRunId = runId.takeIf(String::isNotBlank)
                    lastAgentToolCallId = toolCallId
                    publishSnapshotOnMain()
                }
            }
        }
        return result
    }

    fun navigateFromUser(context: Context, url: String): BrowserToolResult {
        val target = url.trim().let { value ->
            if (value.isNotBlank() && "://" !in value) "https://$value" else value
        }
        return executeInternal(
            context = context,
            args = JSONObject().put("action", "navigate").put("url", target),
            userInitiated = true,
        )
    }

    fun goBackFromUser(): BrowserToolResult =
        executeFromExistingContext("go_back", userInitiated = true)

    fun goForwardFromUser(): BrowserToolResult =
        executeFromExistingContext("go_forward", userInitiated = true)

    fun reloadFromUser(): BrowserToolResult =
        executeFromExistingContext("reload", userInitiated = true)

    /** 停止必须能越过串行操作锁，才能立刻唤醒正在等待导航的工具调用。 */
    fun stopFromUser(): BrowserToolResult {
        interruptCurrentAction(force = true)
        return toolResult(baseEnvelope("stop", ok = true, status = "ok"))
    }

    fun setDesktopModeFromUser(enabled: Boolean): BrowserToolResult = operationLock.withLock {
        if (closed) return@withLock errorResult("desktop_mode", "BROWSER_SESSION_CLOSED", "浏览器会话已关闭")
        callOnMain {
            desktopModeEnabled = enabled
            webView?.let { view ->
                if (defaultUserAgent.isBlank()) {
                    defaultUserAgent = view.settings.userAgentString.orEmpty()
                }
                view.settings.userAgentString = if (enabled) {
                    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
                } else {
                    defaultUserAgent
                }
                if (currentUrl.isNotBlank()) view.reload()
            }
            publishSnapshotOnMain()
        }
        toolResult(baseEnvelope("desktop_mode", ok = true, status = "ok").put("desktop_mode", desktopModeEnabled))
    }

    fun resetFromUser(): BrowserToolResult {
        val context = appContext
            ?: return errorResult("reset", "BROWSER_NOT_INITIALIZED", "浏览器尚未初始化")
        return try {
            operationLock.withLock {
                if (closed) return@withLock errorResult("reset", "BROWSER_SESSION_CLOSED", "浏览器会话已关闭")
                interrupted.set(true)
                currentLoadWaiter?.complete(LoadOutcome(false, "CANCELLED", "操作已取消"))
                callOnMain {
                    destroyWebViewOnMain()
                    clearSessionStateOnMain()
                }
                initialize(context)
                toolResult(baseEnvelope("reset", ok = true, status = "ok"))
            }
        } finally {
            onIdle()
        }
    }

    fun interruptAgentAction(runId: String? = null) {
        if (userControlActive) return
        if (!runId.isNullOrBlank() && activeAgentRunId != runId) return
        interruptCurrentAction(force = false)
    }

    private fun interruptCurrentAction(force: Boolean) {
        if (!force && activeActionIsUserInitiated) return
        interrupted.set(true)
        operationEpoch.incrementAndGet()
        activeOperationEpoch = 0L
        navigationGeneration.incrementAndGet()
        currentLoadWaiter?.complete(LoadOutcome(false, "CANCELLED", "操作已取消"))
        mainHandler.post {
            runCatching { webView?.stopLoading() }
            currentLoading = false
            currentPageVisible = committedMainFrameUrl.isNotBlank()
            publishSnapshotOnMain()
        }
    }

    fun attachTo(container: ViewGroup, hostContext: Context) {
        if (closed) return
        initialize(hostContext)
        val wasAlreadyControlling = userControlActive
        userControlActive = true
        if (!wasAlreadyControlling) interruptCurrentAction(force = true)
        runOnMain {
            if (attachedContainer != null && attachedContainer !== container) cancelPageRequestsOnMain()
            attachedContainer?.takeIf { it !== container }?.removeAllViews()
            attachedContainer = container
            contextWrapper?.baseContext = hostContext
            webView?.let { attachWebViewOnMain(it, container) }
            publishSnapshotOnMain()
        }
    }

    fun detachFrom(container: ViewGroup) {
        runOnMain {
            if (attachedContainer === container) {
                cancelPageRequestsOnMain()
                webView?.onPause()
                val wasControlling = userControlActive
                userControlActive = false
                if (wasControlling) interruptCurrentAction(force = true)
                webView?.takeIf { it.parent === container }?.let(container::removeView)
                attachedContainer = null
                appContext?.let { contextWrapper?.baseContext = it }
                publishSnapshotOnMain()
                onIdle()
            }
        }
    }

    fun bindInteractionHost(host: BrowserUserInteractionHost) = runOnMain {
        if (interactionHost !== host) interactionHost?.cancelPageRequests()
        interactionHost = host
    }

    fun setHostForeground(host: BrowserUserInteractionHost, foreground: Boolean) = runOnMain {
        if (interactionHost !== host) return@runOnMain
        hostForeground = foreground
        if (foreground) webView?.onResume() else {
            interactionHost?.cancelMediaPermission()
            webView?.onPause()
            CookieManager.getInstance().flush()
        }
    }

    fun unbindInteractionHost(host: BrowserUserInteractionHost) = runOnMain {
        if (interactionHost !== host) return@runOnMain
        cancelPageRequestsOnMain()
        interactionHost = null
        hostForeground = false
    }

    private fun canShowUserPrompt(): Boolean =
        userControlActive && hostForeground && interactionHost != null && attachedContainer != null && !isDataClearing()

    private fun cancelPageRequestsOnMain() {
        interactionHost?.cancelPageRequests()
        if (popupParent != null) closePopupOnMain()
    }

    private fun closePopupOnMain() {
        val parent = popupParent ?: return
        val child = webView ?: return
        popupParent = null
        webView = parent
        interactionHost?.cancelPageRequests()
        (child.parent as? ViewGroup)?.removeView(child)
        child.destroy()
        attachedContainer?.let { attachWebViewOnMain(parent, it) }
        currentUrl = parent.url.orEmpty()
        currentHost = hostOf(currentUrl)
        currentTitle = parent.title.orEmpty()
        currentProgress = parent.progress
        currentLoading = currentProgress < 100
        currentPageVisible = !currentLoading && currentUrl.isNotBlank()
        committedMainFrameUrl = if (currentPageVisible) currentUrl else ""
        currentHttpStatus = null
        currentError = null
        publishSnapshotOnMain()
    }

    /** 主线程只尝试回收空闲页面，不等待正在执行的导航或脚本。 */
    internal fun releaseIdlePage(dispose: Boolean = false): Boolean {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (userControlActive || !operationLock.tryLock()) return false
        return try {
            if (dispose) closed = true
            destroyWebViewOnMain()
            clearSessionStateOnMain()
            true
        } finally {
            operationLock.unlock()
        }
    }

    /**
     * 聊天页工具卡片的实时预览截图。
     *
     * 只在主线程绘制当前视口，不占用串行操作锁、不中断 Agent 或用户操作；
     * 页面不存在或绘制失败时返回 null，由调用方显示占位。
     */
    fun capturePreview(): BrowserImage? {
        if (Looper.myLooper() == Looper.getMainLooper()) return null
        val view = webView ?: return null
        if (currentUrl.isBlank()) return null
        return runCatching {
            captureViewport(view, preview = true)
        }.getOrNull()
    }

    private fun executeFromExistingContext(action: String, userInitiated: Boolean): BrowserToolResult {
        val context = appContext
            ?: return errorResult(action, "BROWSER_NOT_INITIALIZED", "浏览器尚未初始化")
        return executeInternal(
            context = context,
            args = JSONObject().put("action", action),
            userInitiated = userInitiated,
        )
    }

    private fun executeInternal(
        context: Context,
        args: JSONObject,
        userInitiated: Boolean,
        agentRunId: String? = null,
        checkCancellation: () -> Unit = {},
        localPreviewResolver: BrowserLocalPreviewResolver? = null,
    ): BrowserToolResult {
        initialize(context)
        val action = args.optString("action").trim().lowercase(Locale.ROOT)
        if (action !in SUPPORTED_ACTIONS) {
            return errorResult(action.ifBlank { "unknown" }, "INVALID_ACTION", "浏览器 action 无效或缺失")
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return errorResult(action, "MAIN_THREAD_CALL", "浏览器操作不能阻塞主线程")
        }
        checkCancellation()
        if (isDataClearing()) return errorResult(action, "BROWSER_DATA_CLEARING", "正在清除浏览器数据，请稍后再试", "blocked")
        // 等待另一动作时也响应本 run 的取消，不能获得锁后清掉已经到达的取消信号。
        while (!operationLock.tryLock(100L, TimeUnit.MILLISECONDS)) checkCancellation()
        return try {
            checkCancellation()
            if (closed) return errorResult(action, "BROWSER_SESSION_CLOSED", "浏览器会话已关闭")
            if (isDataClearing()) return errorResult(action, "BROWSER_DATA_CLEARING", "正在清除浏览器数据，请稍后再试", "blocked")
            if (!userInitiated && userControlActive) {
                return errorResult(
                    action = action,
                    code = "USER_CONTROL_ACTIVE",
                    message = "用户正在接管浏览器，请等待用户离开浏览器页面后再继续",
                    status = "blocked",
                )
            }
            interrupted.set(false)
            val epoch = operationEpoch.incrementAndGet()
            activeOperationEpoch = epoch
            activeActionIsUserInitiated = userInitiated
            activeAgentRunId = agentRunId.takeUnless { userInitiated }
            try {
                checkCancellation()
                callOnMain {
                    currentError = null
                    publishSnapshotOnMain()
                }
                runCatching {
                    when (action) {
                        "navigate" -> navigate(args)
                        "preview_file" -> previewFile(args, localPreviewResolver)
                        "open_for_user" -> openForUser()
                        "get_readable" -> readPage(args, readable = true)
                        "get_text" -> readPage(args, readable = false)
                        "find_elements" -> findElements(args)
                        "click" -> click(args)
                        "type" -> type(args)
                        "scroll" -> scroll(args)
                        "screenshot" -> screenshot(args)
                        "get_page_info" -> pageInfo()
                        "get_console" -> consoleLogs()
                        "go_back" -> historyNavigation(action, backwards = true)
                        "go_forward" -> historyNavigation(action, backwards = false)
                        "reload" -> reload()
                        "wait_for_selector" -> waitForSelector(args)
                        else -> throw BrowserFailure("INVALID_ACTION", "浏览器 action 无效")
                    }
                }.getOrElse { throwable -> failureResult(action, throwable) }
            } finally {
                if (activeOperationEpoch == epoch) activeOperationEpoch = 0L
                activeActionIsUserInitiated = false
                if (activeAgentRunId == agentRunId) activeAgentRunId = null
            }
        } finally {
            operationLock.unlock()
            onIdle()
        }
    }

    private fun navigate(args: JSONObject): BrowserToolResult {
        val rawUrl = args.optString("url").trim()
        if (rawUrl.isBlank()) throw BrowserFailure("INVALID_ARGUMENT", "navigate 缺少 url")
        activePreviewToken = ""
        activePreviewBaseDir = ""
        activeLocalPreviewResolver = null
        return loadUrlAndAwait("navigate", rawUrl, args)
            .also { /* result built inside */ }
    }

    private fun previewFile(args: JSONObject, resolver: BrowserLocalPreviewResolver?): BrowserToolResult {
        if (resolver == null) {
            throw BrowserFailure("LOCAL_PREVIEW_UNAVAILABLE", "当前环境未开放工作区本地文件预览")
        }
        val rawPath = args.optString("path").trim()
        if (rawPath.isBlank()) throw BrowserFailure("INVALID_ARGUMENT", "preview_file 缺少 path")
        val split = BrowserLocalPreviewPolicy.splitBaseAndEntry(rawPath)
            ?: throw BrowserFailure("INVALID_ARGUMENT", "预览路径非法：$rawPath")
        val entryFile = resolver(rawPath)
            ?: throw BrowserFailure("PREVIEW_FILE_NOT_FOUND", "找不到或无权预览工作区文件：$rawPath")
        if (entryFile.bytes.isEmpty()) {
            throw BrowserFailure("PREVIEW_FILE_EMPTY", "目标预览文件为空：$rawPath")
        }
        val token = UUID.randomUUID().toString().replace("-", "")
        activeLocalPreviewResolver = resolver
        activePreviewToken = token
        activePreviewBaseDir = split.first
        val previewUrl = "${BrowserLocalPreviewPolicy.PREVIEW_ORIGIN}/$token/${split.second}"
        return loadUrlAndAwait("preview_file", previewUrl, args)
    }

    private fun loadUrlAndAwait(action: String, targetUrl: String, args: JSONObject): BrowserToolResult {
        val view = ensureWebView()
        val epoch = activeOperationEpoch
        val waiter = LoadWaiter()
        currentLoadWaiter = waiter
        val timeout = args.optLong("timeout_ms", NAVIGATION_TIMEOUT_MS)
            .coerceIn(500L, NAVIGATION_TIMEOUT_MS)
        val generation = navigationGeneration.incrementAndGet()
        clearConsoleEntries()
        callOnMain {
            requireActiveOperation(epoch)
            if (navigationGeneration.get() != generation) {
                throw BrowserFailure("NAVIGATION_SUPERSEDED", "页面导航已被新的操作替代", "cancelled")
            }
            currentError = null
            currentHttpStatus = null
            currentUrl = targetUrl
            currentHost = hostOf(targetUrl)
            currentLoading = true
            currentPageVisible = false
            currentProgress = 0
            publishSnapshotOnMain()
            view.loadUrl(targetUrl)
        }

        val outcome = try {
            waiter.await(timeout) ?: run {
                navigationGeneration.incrementAndGet()
                callOnMain {
                    view.stopLoading()
                    currentLoading = false
                    currentPageVisible = committedMainFrameUrl.isNotBlank()
                    currentError = "页面加载超时"
                    publishSnapshotOnMain()
                }
                throw BrowserFailure("NAVIGATION_TIMEOUT", "页面加载超时", status = "timeout")
            }
        } finally {
            if (currentLoadWaiter === waiter) currentLoadWaiter = null
        }
        if (!outcome.ok) throw BrowserFailure(outcome.code, outcome.message)
        throwIfInterrupted()

        currentHttpStatus?.takeIf { it >= 400 }?.let { code ->
            throw BrowserFailure("HTTP_$code", "网页返回 HTTP $code")
        }
        return toolResult(
            baseEnvelope(action, ok = true, status = "ok")
                .put("redirected", targetUrl != currentUrl)
        )
    }

    private fun consoleLogs(): BrowserToolResult {
        requirePage()
        val entries = snapshotConsoleEntries()
        val arr = JSONArray()
        var errorCount = 0
        entries.forEach { entry ->
            if (entry.level == "ERROR") errorCount++
            arr.put(
                JSONObject()
                    .put("level", entry.level)
                    .put("message", entry.message)
                    .put("source", entry.source)
                    .put("line", entry.line)
            )
        }
        return toolResult(
            baseEnvelope("get_console", ok = true, status = "ok")
                .put("total", entries.size)
                .put("error_count", errorCount)
                .put("entries", arr)
        )
    }

    /** Opens the same registered page without waiting for the user or exposing a second execution route. */
    private fun openForUser(): BrowserToolResult {
        val context = appContext ?: throw BrowserFailure("BROWSER_NOT_INITIALIZED", "浏览器尚未初始化")
        val launch = launchUserWindow
            ?: throw BrowserFailure("BROWSER_SESSION_NOT_SHARED", "当前浏览器未绑定可接管会话，请从当前对话重新打开浏览器")
        val epoch = activeOperationEpoch
        callOnMain {
            requireActiveOperation(epoch)
            val generation = ++userHandoffGeneration
            userControlActive = true
            publishSnapshotOnMain()
            try {
                launch(context)
            } catch (failure: Exception) {
                userControlActive = attachedContainer != null
                publishSnapshotOnMain()
                throw BrowserFailure("BROWSER_USER_HANDOFF_FAILED", "未能打开浏览器接管页面，请让用户从当前对话打开浏览器")
            }
            // Android may silently block a background Activity start. Do not strand the session in takeover.
            mainHandler.postDelayed({
                if (userHandoffGeneration == generation && attachedContainer == null && userControlActive) {
                    userControlActive = false
                    publishSnapshotOnMain()
                    onIdle()
                }
            }, 15_000L)
        }
        return toolResult(baseEnvelope("open_for_user", ok = true, status = "waiting_for_user")
            .put("requires_user_action", true)
            .put("next_tool", "request_user_input")
            .put("message", "已请求打开当前会话浏览器。请立即调用 request_user_input，告知用户完成登录、授权或从浏览器菜单扫描二维码后返回对话并确认。用户接管期间不得继续操作网页；收到用户确认后再读取页面状态，禁止索要密码、验证码或登录Cookie。若系统未打开页面，请让用户从当前对话打开浏览器。"))
    }

    private fun readPage(args: JSONObject, readable: Boolean): BrowserToolResult {
        val view = requirePage()
        val offset = args.optInt("offset", 0).coerceIn(0, 200_000)
        val maxChars = args.optInt("max_chars", DEFAULT_TEXT_CHARS)
            .coerceIn(256, MAX_TEXT_CHARS)
        val selector = if (readable) null else validatedSelector(args, required = false)
        val value = evaluateObject(
            view,
            if (readable) {
                BrowserDomScripts.readable(offset, maxChars)
            } else {
                BrowserDomScripts.text(selector, offset, maxChars)
            }
        )
        val action = if (readable) "get_readable" else "get_text"
        return toolResult(
            mergeValue(baseEnvelope(action, true, "ok"), value)
                .put("content_format", if (readable) "markdown" else "text")
        )
    }

    private fun findElements(args: JSONObject): BrowserToolResult {
        val view = requirePage()
        val selector = validatedSelector(args, required = false)
        val value = evaluateObject(view, BrowserDomScripts.findElements(selector))
        return toolResult(
            mergeValue(baseEnvelope("find_elements", true, "ok"), value)
        )
    }

    private fun click(args: JSONObject): BrowserToolResult {
        val target = targetFrom(args)
        val view = requirePage()
        val value = evaluateObject(view, BrowserDomScripts.click(target.selector, target.x, target.y))
        waitForPostAction()
        return toolResult(
            mergeValue(baseEnvelope("click", true, "ok"), value)
                .put("side_effect", "possible")
        )
    }

    private fun type(args: JSONObject): BrowserToolResult {
        val inputText = args.requiredText("text")
        val submit = args.optBoolean("submit", false)
        val target = targetFrom(args)
        val view = requirePage()
        val value = evaluateObject(
            view,
            BrowserDomScripts.type(
                selector = target.selector,
                x = target.x,
                y = target.y,
                text = inputText,
                submit = submit,
            )
        )
        waitForPostAction()
        return toolResult(
            mergeValue(baseEnvelope("type", true, "ok"), value)
                .put("side_effect", if (submit) "possible" else "local_input")
        )
    }

    private fun scroll(args: JSONObject): BrowserToolResult {
        val view = requirePage()
        val direction = args.optString("direction", "down").lowercase(Locale.ROOT)
            .takeIf { it == "up" || it == "down" }
            ?: throw BrowserFailure("INVALID_ARGUMENT", "direction 仅支持 up 或 down")
        val amount = args.optInt("amount", 600).coerceIn(1, 5_000)
        val selector = validatedSelector(args, required = false)
        val value = evaluateObject(view, BrowserDomScripts.scroll(selector, direction, amount))
        Thread.sleep(200)
        return toolResult(mergeValue(baseEnvelope("scroll", true, "ok"), value))
    }

    private fun screenshot(args: JSONObject): BrowserToolResult {
        val view = requirePage()
        val captured = captureViewport(view)
        val includeImage = args.optBoolean("read_image", true)
        val envelope = baseEnvelope("screenshot", true, "ok")
            .put("image_width", captured.width)
            .put("image_height", captured.height)
            .put("image_bytes", captured.bytes)
        val image = captured.takeIf { includeImage }
        return toolResult(envelope, listOfNotNull(image))
    }

    private fun pageInfo(): BrowserToolResult {
        val view = requirePage()
        val value = evaluateObject(view, BrowserDomScripts.pageInfo())
        return toolResult(mergeValue(baseEnvelope("get_page_info", true, "ok"), value))
    }

    private fun historyNavigation(action: String, backwards: Boolean): BrowserToolResult {
        val view = requirePage()
        if (backwards && callOnMain {
            if (webView === view && popupParent != null && !view.canGoBack()) {
                closePopupOnMain()
                true
            } else false
        }) return toolResult(baseEnvelope(action, true, "ok"))
        val hasTarget = callOnMain {
            val history = view.copyBackForwardList()
            val targetIndex = history.currentIndex + if (backwards) -1 else 1
            targetIndex in 0 until history.size
        }
        if (!hasTarget) throw BrowserFailure("HISTORY_UNAVAILABLE", "当前没有可用的浏览记录")
        val epoch = activeOperationEpoch
        val generation = navigationGeneration.incrementAndGet()
        callOnMain {
            requireActiveOperation(epoch)
            if (navigationGeneration.get() != generation) return@callOnMain
            currentLoading = true
            currentPageVisible = false
            currentProgress = 0
            publishSnapshotOnMain()
            if (backwards) view.goBack() else view.goForward()
        }
        waitForPostAction()
        return toolResult(baseEnvelope(action, true, "ok"))
    }

    private fun reload(): BrowserToolResult {
        val view = requirePage()
        val epoch = activeOperationEpoch
        val generation = navigationGeneration.incrementAndGet()
        callOnMain {
            requireActiveOperation(epoch)
            if (navigationGeneration.get() != generation) return@callOnMain
            currentLoading = true
            currentPageVisible = false
            currentProgress = 0
            publishSnapshotOnMain()
            view.reload()
        }
        waitForPostAction()
        return toolResult(baseEnvelope("reload", true, "ok"))
    }

    private fun waitForSelector(args: JSONObject): BrowserToolResult {
        val view = requirePage()
        val selector = validatedSelector(args, required = true)!!
        val timeout = args.optLong("timeout_ms", 5_000L).coerceIn(500L, 30_000L)
        val deadline = System.currentTimeMillis() + timeout
        var state = JSONObject().put("found", false).put("visible", false)
        while (System.currentTimeMillis() < deadline) {
            throwIfInterrupted()
            state = evaluateObject(view, BrowserDomScripts.selectorState(selector))
            if (state.optBoolean("found")) {
                return toolResult(
                    mergeValue(baseEnvelope("wait_for_selector", true, "ok"), state)
                        .put("selector", selector.take(240))
                )
            }
            Thread.sleep(250L)
        }
        return toolResult(
            mergeValue(baseEnvelope("wait_for_selector", false, "not_found"), state)
                .put("code", "ELEMENT_NOT_FOUND")
                .put("message", "等待的网页元素未出现")
        )
    }

    private fun targetFrom(args: JSONObject): BrowserTarget {
        val selector = validatedSelector(args, required = false)
        val hasX = args.has("coordinate_x") && !args.isNull("coordinate_x")
        val hasY = args.has("coordinate_y") && !args.isNull("coordinate_y")
        if (hasX != hasY) {
            throw BrowserFailure("INVALID_ARGUMENT", "coordinate_x 与 coordinate_y 必须同时提供")
        }
        if (selector == null && !hasX) {
            throw BrowserFailure("INVALID_ARGUMENT", "需要 selector 或 coordinate_x/coordinate_y")
        }
        val x = if (hasX) coordinateFrom(args, "coordinate_x") else null
        val y = if (hasY) coordinateFrom(args, "coordinate_y") else null
        return BrowserTarget(
            selector = selector,
            x = x,
            y = y,
        )
    }

    private fun coordinateFrom(args: JSONObject, name: String): Int {
        val value = (args.opt(name) as? Number)?.toDouble()
        if (value == null || value != value.toInt().toDouble()) {
            throw JSONException("$name 必须是整数坐标")
        }
        return value.toInt()
    }

    private fun validatedSelector(args: JSONObject, required: Boolean): String? {
        val selector = args.optString("selector").trim()
        if (selector.isBlank()) {
            if (required) throw BrowserFailure("INVALID_ARGUMENT", "缺少 CSS selector")
            return null
        }
        return selector
    }

    private fun requirePage(): WebView {
        val view = ensureWebView()
        if (!snapshots.value.available || currentUrl.isBlank()) {
            throw BrowserFailure("NO_PAGE", "当前没有网页，请先调用 navigate")
        }
        throwIfInterrupted()
        return view
    }

    private fun waitForPostAction() {
        Thread.sleep(250L)
        val deadline = System.currentTimeMillis() + POST_ACTION_TIMEOUT_MS
        while (snapshots.value.isLoading && System.currentTimeMillis() < deadline) {
            throwIfInterrupted()
            Thread.sleep(100L)
        }
        if (snapshots.value.isLoading) {
            navigationGeneration.incrementAndGet()
            mainHandler.post { runCatching { webView?.stopLoading() } }
            throw BrowserFailure("ACTION_TIMEOUT", "网页操作后的页面加载超时", "timeout")
        }
    }

    private fun throwIfInterrupted() {
        if (isDataClearing() || interrupted.get() || activeOperationEpoch == 0L) {
            throw BrowserFailure("CANCELLED", "操作已取消", "cancelled")
        }
    }

    private fun requireActiveOperation(epoch: Long) {
        if (isDataClearing() || epoch == 0L || activeOperationEpoch != epoch || interrupted.get()) {
            throw BrowserFailure("CANCELLED", "操作已取消", "cancelled")
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWebView(): WebView {
        webView?.let { return it }
        return callOnMain(timeoutMs = WEBVIEW_START_TIMEOUT_MS) {
            webView ?: run {
                val base = appContext ?: error("browser context unavailable")
                val wrapper = MutableContextWrapper(attachedContainer?.context ?: base)
                val view = createSessionWebView(wrapper)
                contextWrapper = wrapper
                webView = view
                if (hostForeground) view.onResume()
                layoutOffscreenOnMain(view)
                attachedContainer?.let { attachWebViewOnMain(view, it) }
                publishSnapshotOnMain()
                view
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createSessionWebView(context: Context): WebView = WebView(context).apply {
        setBackgroundColor(Color.WHITE)
        isLongClickable = true
        isFocusable = true
        isFocusableInTouchMode = true
        setOnLongClickListener { false }
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.setSupportMultipleWindows(true)
        settings.mediaPlaybackRequiresUserGesture = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.safeBrowsingEnabled = true
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        if (defaultUserAgent.isBlank()) {
            defaultUserAgent = settings.userAgentString.orEmpty()
        }
        if (desktopModeEnabled) {
            settings.userAgentString =
                "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
        }
        setDownloadListener { url, _, _, _, _ ->
            if ((userControlActive || hostForeground) && (url.startsWith("https://") || url.startsWith("http://"))) {
                runCatching {
                    val viewIntent = android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url))
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    appContext?.startActivity(viewIntent)
                }
            }
        }
        webViewClient = BrowserClient()
        webChromeClient = BrowserChrome(this)
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
    }

    private fun attachWebViewOnMain(view: WebView, container: ViewGroup) {
        // 前台跟随窗口的硬件加速，不能继承离屏绘制遗留的软件图层。
        view.setLayerType(View.LAYER_TYPE_NONE, null)
        view.isLongClickable = true
        view.isFocusableInTouchMode = true
        (view.parent as? ViewGroup)?.takeIf { it !== container }?.removeView(view)
        if (view.parent == null) {
            container.removeAllViews()
            container.addView(
                view,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
            )
        }
    }

    private fun enablePageTextSelection(view: WebView) {
        // Restore native copying on prose even when a site's presentation CSS disables selection.
        // Buttons, inputs and editable widgets retain their normal interaction.
        view.evaluateJavascript("""
            (() => {
              if (!document.head || document.getElementById('nexo-native-selection')) return;
              const style = document.createElement('style'); style.id = 'nexo-native-selection';
              style.textContent = 'body,main,div:not([role=button]):not([contenteditable]),p,article,section,blockquote,pre,code,td,th,h1,h2,h3,h4,h5,h6,li,span:not([role=button]) { -webkit-user-select:text !important; user-select:text !important; -webkit-touch-callout:default !important; }';
              document.head.appendChild(style);
            })()
        """.trimIndent(), null)
    }

    private fun layoutOffscreenOnMain(view: WebView) {
        if (view.width > 0 && view.height > 0) return
        val metrics = (appContext ?: return).resources.displayMetrics
        val width = metrics.widthPixels.coerceIn(720, OFFSCREEN_VIEWPORT_MAX_WIDTH)
        val height = metrics.heightPixels.coerceIn(1_280, OFFSCREEN_VIEWPORT_MAX_HEIGHT)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, width, height)
    }

    private fun destroyWebViewOnMain() {
        cancelPageRequestsOnMain()
        val view = webView ?: return
        (view.parent as? ViewGroup)?.removeView(view)
        runCatching { view.stopLoading() }
        runCatching { view.clearHistory() }
        runCatching { view.clearFormData() }
        runCatching { view.destroy() }
        webView = null
        contextWrapper = null
    }

    private fun clearSessionStateOnMain() {
        currentUrl = ""
        currentHost = ""
        currentTitle = ""
        currentError = null
        currentHttpStatus = null
        currentProgress = 0
        currentLoading = false
        currentPageVisible = false
        committedMainFrameUrl = ""
        lastAgentRunId = null
        lastAgentToolCallId = null
        activePreviewToken = ""
        activePreviewBaseDir = ""
        activeLocalPreviewResolver = null
        clearConsoleEntries()
        navigationGeneration.incrementAndGet()
        publishSnapshotOnMain()
    }

    private fun recordConsoleEntry(level: String, message: String, source: String, line: Int) {
        val cleanMsg = message.filterNot(Char::isISOControl).trim().take(400)
        if (cleanMsg.isEmpty()) return
        val cleanSource = runCatching {
            val uri = Uri.parse(source)
            uri.lastPathSegment ?: uri.host.orEmpty()
        }.getOrDefault("").take(120)
        synchronized(consoleLock) {
            if (consoleEntries.size >= MAX_CONSOLE_ENTRIES) consoleEntries.removeFirst()
            consoleEntries.addLast(BrowserConsoleEntry(level, cleanMsg, cleanSource, line))
        }
    }

    private fun clearConsoleEntries() {
        synchronized(consoleLock) { consoleEntries.clear() }
    }

    private fun snapshotConsoleEntries(): List<BrowserConsoleEntry> =
        synchronized(consoleLock) { consoleEntries.toList() }

    private fun evaluateObject(view: WebView, body: String): JSONObject {
        throwIfInterrupted()
        val epoch = activeOperationEpoch
        val future = CompletableFuture<String>()
        mainHandler.post {
            if (isDataClearing() || webView !== view || interrupted.get() || activeOperationEpoch != epoch || epoch == 0L) {
                future.completeExceptionally(BrowserFailure("CANCELLED", "操作已取消", "cancelled"))
            } else {
                runCatching {
                    view.evaluateJavascript(BrowserDomScripts.wrap(body)) { raw ->
                        if (!isDataClearing() && !interrupted.get() && activeOperationEpoch == epoch) {
                            future.complete(raw ?: "null")
                        } else {
                            future.completeExceptionally(BrowserFailure("CANCELLED", "操作已取消", "cancelled"))
                        }
                    }
                }.onFailure(future::completeExceptionally)
            }
        }
        val raw = try {
            future.get(JAVASCRIPT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            future.cancel(true)
            if (activeOperationEpoch == epoch) {
                interrupted.set(true)
                operationEpoch.incrementAndGet()
                activeOperationEpoch = 0L
            }
            mainHandler.post { runCatching { view.stopLoading() } }
            throw BrowserFailure("SCRIPT_TIMEOUT", "网页响应超时", "timeout")
        } catch (error: ExecutionException) {
            throw error.cause ?: error
        }
        throwIfInterrupted()
        return decodeEvaluation(raw)
    }

    private fun decodeEvaluation(raw: String): JSONObject {
        val outer = runCatching { JSONTokener(raw).nextValue() }.getOrNull()
        val decoded = when (outer) {
            is String -> outer
            null, JSONObject.NULL -> throw BrowserFailure("SCRIPT_FAILED", "网页没有返回可读结果")
            else -> outer.toString()
        }
        val envelope = runCatching { JSONObject(decoded) }
            .getOrElse { throw BrowserFailure("SCRIPT_FAILED", "网页结果格式无效") }
        if (!envelope.optBoolean("ok", false)) {
            val code = envelope.optString("error")
            val message = when {
                code.contains("TARGET_NOT_FOUND") ||
                    code.contains("TARGET_NOT_VISIBLE") ||
                    code.contains("TARGET_OCCLUDED") -> "目标网页元素不可见或被其他内容遮挡"
                code.contains("TARGET_DISABLED") -> "目标网页元素当前不可操作"
                code.contains("TARGET_NOT_EDITABLE") -> "目标网页元素不可输入"
                code.contains("not a valid selector", ignoreCase = true) -> "CSS selector 无效"
                else -> "网页元素操作失败"
            }
            throw BrowserFailure("SCRIPT_FAILED", message)
        }
        val value = envelope.opt("value")
        if (value == null || value === JSONObject.NULL) return JSONObject()
        if (value is JSONObject) return value
        if (value is JSONArray) return JSONObject().put("items", value)
        return JSONObject().put("value", value)
    }

    private fun captureViewport(view: WebView, preview: Boolean = false): BrowserImage {
        val bitmap = callOnMain {
            layoutOffscreenOnMain(view)
            val sourceWidth = view.width.coerceAtLeast(1)
            val sourceHeight = view.height.coerceAtLeast(1)
            val scale = if (preview) minOf(
                1f,
                PREVIEW_MAX_WIDTH.toFloat() / sourceWidth,
                PREVIEW_MAX_HEIGHT.toFloat() / sourceHeight,
            ) else 1f
            val width = (sourceWidth * scale).roundToInt().coerceAtLeast(1)
            val height = (sourceHeight * scale).roundToInt().coerceAtLeast(1)
            // Bitmap Canvas 已决定截图采用软件绘制，不能修改共享 WebView 的持久图层类型。
            val captured = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                Canvas(captured).also { canvas ->
                    if (preview) {
                        canvas.drawColor(Color.WHITE)
                        canvas.scale(scale, scale)
                    }
                    view.draw(canvas)
                }
                captured
            } catch (failure: Throwable) {
                captured.recycle()
                throw failure
            }
        }
        // 主线程仅绘制，模型截图的必要编码留在浏览器执行线程；预览不参与模型输入。
        return try {
            if (preview) {
                val bytes = ByteArrayOutputStream().use { stream ->
                    check(bitmap.compress(Bitmap.CompressFormat.JPEG, PREVIEW_QUALITY, stream))
                    stream.toByteArray()
                }
                BrowserImage(
                    dataUrl = "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP),
                    mimeType = "image/jpeg", bytes = bytes.size,
                    width = bitmap.width, height = bitmap.height,
                )
            } else {
                val bytes = encodeAgentScreenPng(bitmap)
                BrowserImage(
                    dataUrl = "data:image/png;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP),
                    mimeType = "image/png", bytes = bytes.size,
                    width = bitmap.width, height = bitmap.height,
                )
            }
        } finally { bitmap.recycle() }
    }

    private fun baseEnvelope(action: String, ok: Boolean, status: String): JSONObject {
        val snapshot = snapshots.value
        val errors = snapshotConsoleEntries().filter { it.level == "ERROR" }
        return JSONObject()
            .put("ok", ok)
            .put("tool", TOOL_NAME)
            .put("action", action)
            .put("status", status)
            .put("url", currentUrl)
            .put("display_url", currentUrl)
            .put("host", snapshot.host)
            .put("title", snapshot.title)
            .put("is_loading", snapshot.isLoading)
            .put("can_go_back", snapshot.canGoBack)
            .put("can_go_forward", snapshot.canGoForward)
            .put("console_error_count", errors.size)
            .also { json ->
                currentHttpStatus?.let { json.put("http_status", it) }
                if (errors.isNotEmpty()) {
                    json.put(
                        "recent_console_errors",
                        JSONArray(errors.takeLast(5).map { "[L${it.line}] ${it.message}" }),
                    )
                }
            }
    }

    private fun mergeValue(target: JSONObject, value: JSONObject): JSONObject = target.apply {
        value.keys().forEach { key -> put(key, value.opt(key)) }
    }

    private fun toolResult(
        envelope: JSONObject,
        images: List<BrowserImage> = emptyList(),
    ): BrowserToolResult = BrowserToolResult(
        content = BrowserPayloadLimiter.serialize(envelope),
        images = images,
    )

    private fun failureResult(action: String, throwable: Throwable): BrowserToolResult {
        val failure = throwable as? BrowserFailure
        val message = failure?.message ?: if (throwable is JSONException) throwable.message.orEmpty() else "浏览器操作失败"
        if (failure?.code !in setOf("CANCELLED", "USER_CONTROL_ACTIVE")) {
            runCatching {
                callOnMain {
                    currentLoading = false
                    currentPageVisible = committedMainFrameUrl.isNotBlank()
                    currentError = message
                    publishSnapshotOnMain()
                }
            }
        }
        return errorResult(
            action = action,
            code = failure?.code ?: if (throwable is JSONException) "INVALID_ARGUMENT" else "BROWSER_ERROR",
            message = message,
            status = failure?.status ?: "error",
        )
    }

    private fun errorResult(
        action: String,
        code: String,
        message: String,
        status: String = "error",
    ): BrowserToolResult = toolResult(
        baseEnvelope(action, ok = false, status = status)
            .put("code", code)
            .put("message", message)
    )

    private fun publishSnapshotOnMain() {
        val view = webView
        val pageAvailable = view != null && currentUrl.isNotBlank()
        mutableSnapshots.value = BrowserSessionSnapshot(
            available = pageAvailable,
            url = if (pageAvailable) currentUrl else "",
            displayUrl = if (pageAvailable) currentUrl else "",
            host = if (pageAvailable) currentHost else "",
            title = safeTitle(currentTitle),
            isLoading = currentLoading,
            isPageVisible = currentPageVisible,
            hasCommittedPage = committedMainFrameUrl.isNotBlank(),
            progress = currentProgress.coerceIn(0, 100),
            canGoBack = popupParent != null || runCatching { view?.canGoBack() == true }.getOrDefault(false),
            canGoForward = runCatching { view?.canGoForward() == true }.getOrDefault(false),
            error = currentError,
            isUserControlling = userControlActive,
            lastAgentRunId = lastAgentRunId,
            lastAgentToolCallId = lastAgentToolCallId,
            desktopMode = desktopModeEnabled,
        )
    }

    private fun safeTitle(value: String): String =
        value.filterNot(Char::isISOControl)
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(160)

    private fun hostOf(url: String): String =
        runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")

    private fun isLoopbackOAuthCallback(uri: Uri?): Boolean {
        uri ?: return false
        return uri.scheme.equals("http", ignoreCase = true) &&
            uri.host?.lowercase() in setOf("127.0.0.1", "localhost")
    }

    private fun setNavigationErrorOnMain(code: String, message: String) {
        navigationGeneration.incrementAndGet()
        currentLoading = false
        currentPageVisible = committedMainFrameUrl.isNotBlank()
        currentError = message
        currentLoadWaiter?.complete(LoadOutcome(false, code, message))
        publishSnapshotOnMain()
    }

    private fun <T> callOnMain(timeoutMs: Long = JAVASCRIPT_TIMEOUT_MS, block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        val future = CompletableFuture<T>()
        val gate = MainThreadCallGate()
        val action = Runnable {
            if (gate.tryStart()) {
                try { future.complete(block()) }
                catch (failure: Throwable) { future.completeExceptionally(failure) }
                finally { gate.finish() }
            }
        }
        if (!mainHandler.post(action)) throw BrowserFailure("MAIN_THREAD_UNAVAILABLE", "浏览器主线程不可用")
        return try {
            future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            if (gate.cancelIfPending()) {
                mainHandler.removeCallbacks(action)
                throw BrowserFailure("MAIN_THREAD_TIMEOUT", "浏览器主线程等待超时，本次操作未执行", "timeout")
            }
            throw BrowserFailure("MAIN_THREAD_OUTCOME_UNKNOWN", "浏览器操作已开始但未及时返回；请先重新观察页面，勿重复提交", "timeout")
        } catch (interrupted: InterruptedException) {
            if (gate.cancelIfPending()) mainHandler.removeCallbacks(action)
            Thread.currentThread().interrupt()
            throw interrupted
        } catch (error: ExecutionException) {
            throw error.cause ?: error
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    private inner class BrowserClient : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (popupParent != null && webView === view && request.isForMainFrame &&
                request.url.toString() != "about:blank" && BrowserInteractionPolicy.confirmedQrWebAddress(request.url.toString()) == null) return true
            if (request.isForMainFrame && isLoopbackOAuthCallback(request.url)) {
                return false
            }
            return super.shouldOverrideUrlLoading(view, request)
        }

        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
            val url = request?.url?.toString() ?: return super.shouldInterceptRequest(view, request)
            val uri = request.url
            if (uri?.host.equals(BrowserLocalPreviewPolicy.PREVIEW_HOST, ignoreCase = true)) {
                if (!request.method.equals("GET", ignoreCase = true)) {
                    return previewErrorResponse(403, "Forbidden")
                }
                val resolvedPath = BrowserLocalPreviewPolicy.resolveRequestTarget(
                    url = url,
                    expectedToken = activePreviewToken,
                    baseDir = activePreviewBaseDir,
                ) ?: return previewErrorResponse(403, "Forbidden")
                val file = activeLocalPreviewResolver?.invoke(resolvedPath)
                    ?: return previewErrorResponse(404, "Not Found")
                return WebResourceResponse(
                    file.mimeType,
                    "utf-8",
                    200,
                    "OK",
                    mapOf(
                        "Cache-Control" to "no-store",
                        "X-Content-Type-Options" to "nosniff",
                        "Content-Security-Policy" to
                            "default-src 'self' data: blob: 'unsafe-inline' 'unsafe-eval'; connect-src 'self' http://127.0.0.1:* http://localhost:* ws://127.0.0.1:* ws://localhost:*; object-src 'none'; frame-src 'none';",
                    ),
                    ByteArrayInputStream(file.bytes),
                )
            }
            return super.shouldInterceptRequest(view, request)
        }

        private fun previewErrorResponse(code: Int, reason: String) = WebResourceResponse(
            "text/plain", "utf-8", code, reason, emptyMap(), ByteArrayInputStream(ByteArray(0)),
        )

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            if (webView !== view) return
            interactionHost?.cancelPageRequests()
            currentUrl = url.orEmpty()
            currentHost = hostOf(currentUrl)
            currentTitle = view.title.orEmpty()
            currentError = null
            currentHttpStatus = null
            currentLoading = true
            currentPageVisible = false
            currentProgress = 0
            publishSnapshotOnMain()
        }

        override fun onPageFinished(view: WebView, url: String?) {
            if (webView !== view) return
            currentUrl = url.orEmpty()
            currentHost = hostOf(currentUrl)
            committedMainFrameUrl = currentUrl
            currentPageVisible = true
            currentTitle = view.title.orEmpty()
            enablePageTextSelection(view)
            currentLoading = false
            currentProgress = 100
            CookieManager.getInstance().flush()
            publishSnapshotOnMain()
            currentLoadWaiter?.complete(LoadOutcome(true, "OK", ""))
        }

        override fun onPageCommitVisible(view: WebView, url: String?) {
            if (webView !== view) return
            committedMainFrameUrl = url.orEmpty()
            currentPageVisible = true
            publishSnapshotOnMain()
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            if (webView !== view) return
            currentUrl = url.orEmpty()
            currentHost = hostOf(currentUrl)
            currentTitle = view.title.orEmpty()
            publishSnapshotOnMain()
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (webView !== view) return
            recordConsoleEntry(
                level = "ERROR",
                message = "Resource error ${error.errorCode}: ${error.description}",
                source = request.url?.toString().orEmpty(),
                line = 0,
            )
            if (!request.isForMainFrame) return
            setNavigationErrorOnMain("NETWORK_ERROR", "页面加载失败，请检查网络连接")
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            if (webView === view) setNavigationErrorOnMain("SSL_ERROR", "网站安全证书无效，已取消连接")
        }

        override fun onReceivedHttpError(
            view: WebView,
            request: WebResourceRequest,
            errorResponse: WebResourceResponse,
        ) {
            if (webView !== view) return
            if (errorResponse.statusCode >= 400) {
                recordConsoleEntry(
                    level = "ERROR",
                    message = "HTTP ${errorResponse.statusCode}",
                    source = request.url?.toString().orEmpty(),
                    line = 0,
                )
            }
            if (!request.isForMainFrame) return
            currentHttpStatus = errorResponse.statusCode
            if (errorResponse.statusCode >= 400) {
                currentError = "网页返回 HTTP ${errorResponse.statusCode}"
            }
            publishSnapshotOnMain()
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (webView !== view) return true
            mainHandler.post {
                if (webView === view) {
                    destroyWebViewOnMain()
                    currentError = "网页渲染进程已退出，请重新打开页面"
                    currentLoading = false
                    currentPageVisible = false
                    committedMainFrameUrl = ""
                    publishSnapshotOnMain()
                }
            }
            currentLoadWaiter?.complete(LoadOutcome(false, "RENDERER_GONE", "网页渲染进程已退出"))
            return true
        }
    }

    private inner class BrowserChrome(private val owner: WebView) : WebChromeClient() {
        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
            if (webView !== owner || consoleMessage == null) return false
            val level = when (consoleMessage.messageLevel()) {
                ConsoleMessage.MessageLevel.ERROR -> "ERROR"
                ConsoleMessage.MessageLevel.WARNING -> "WARN"
                ConsoleMessage.MessageLevel.DEBUG -> "DEBUG"
                else -> "LOG"
            }
            recordConsoleEntry(
                level = level,
                message = consoleMessage.message().orEmpty(),
                source = consoleMessage.sourceId().orEmpty(),
                line = consoleMessage.lineNumber(),
            )
            return super.onConsoleMessage(consoleMessage)
        }

        override fun onShowFileChooser(
            view: WebView,
            callback: ValueCallback<Array<Uri>>,
            params: FileChooserParams,
        ): Boolean {
            if (webView !== view || !canShowUserPrompt()) {
                callback.onReceiveValue(null)
            } else {
                interactionHost?.chooseFiles(callback, params)
            }
            return true
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            if (webView !== owner || !canShowUserPrompt() ||
                !BrowserInteractionPolicy.sameSecureOrigin(currentUrl, request.origin.toString()) ||
                request.resources.any { it != PermissionRequest.RESOURCE_AUDIO_CAPTURE && it != PermissionRequest.RESOURCE_VIDEO_CAPTURE }
            ) {
                request.deny()
                return
            }
            interactionHost?.requestMediaPermission(request) ?: request.deny()
        }

        override fun onPermissionRequestCanceled(request: PermissionRequest) {
            interactionHost?.cancelMediaPermission(request)
        }

        /** Keep the Chromium opener alive until the visible child closes. */
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (webView !== view || popupParent != null || !isUserGesture || !canShowUserPrompt()) return false
            val container = attachedContainer ?: return false
            val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
            interactionHost?.cancelPageRequests()
            val popup = createSessionWebView(view.context)
            popupParent = view
            webView = popup
            currentUrl = ""
            currentTitle = ""
            currentHost = ""
            committedMainFrameUrl = ""
            currentPageVisible = false
            currentLoading = true
            currentProgress = 0
            currentError = null
            currentHttpStatus = null
            attachWebViewOnMain(popup, container)
            publishSnapshotOnMain()
            transport.webView = popup
            resultMsg.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView) {
            if (window === webView && popupParent != null) mainHandler.post {
                if (window === webView) closePopupOnMain()
            }
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            if (webView !== view) return
            currentTitle = title.orEmpty()
            publishSnapshotOnMain()
        }

        override fun onProgressChanged(view: WebView, newProgress: Int) {
            if (webView !== view) return
            currentProgress = newProgress.coerceIn(0, 100)
            // 进度回调可能在主页面结束后继续到达，不能反复切换导航的加载状态。
            publishSnapshotOnMain()
        }
    }

    private data class BrowserTarget(
        val selector: String?,
        val x: Int?,
        val y: Int?,
    )

    private data class LoadOutcome(
        val ok: Boolean,
        val code: String,
        val message: String,
    )

    private class LoadWaiter {
        private val latch = CountDownLatch(1)

        @Volatile
        private var outcome: LoadOutcome? = null

        fun complete(value: LoadOutcome) {
            if (outcome != null) return
            synchronized(this) {
                if (outcome == null) {
                    outcome = value
                    latch.countDown()
                }
            }
        }

        fun await(timeoutMs: Long): LoadOutcome? =
            if (latch.await(timeoutMs, TimeUnit.MILLISECONDS)) outcome else null
    }

    private class BrowserFailure(
        val code: String,
        override val message: String,
        val status: String = "error",
    ) : RuntimeException(message)

    private companion object {
        private const val TOOL_NAME = "browser_use"
        private const val DEFAULT_TEXT_CHARS = 8_000
        private const val MAX_TEXT_CHARS = 12_000
        private const val NAVIGATION_TIMEOUT_MS = 25_000L
        private const val JAVASCRIPT_TIMEOUT_MS = 8_000L
        private const val WEBVIEW_START_TIMEOUT_MS = 25_000L
        private const val POST_ACTION_TIMEOUT_MS = 10_000L
        private const val OFFSCREEN_VIEWPORT_MAX_WIDTH = 1_280
        private const val OFFSCREEN_VIEWPORT_MAX_HEIGHT = 2_400
        private const val PREVIEW_MAX_WIDTH = 480
        private const val PREVIEW_MAX_HEIGHT = 900
        private const val PREVIEW_QUALITY = 60
        private const val MAX_CONSOLE_ENTRIES = 50
        private val SUPPORTED_ACTIONS = setOf(
            "navigate",
            "preview_file",
            "open_for_user",
            "get_readable",
            "get_text",
            "find_elements",
            "click",
            "type",
            "scroll",
            "screenshot",
            "get_page_info",
            "get_console",
            "go_back",
            "go_forward",
            "reload",
            "wait_for_selector",
        )
    }

}
