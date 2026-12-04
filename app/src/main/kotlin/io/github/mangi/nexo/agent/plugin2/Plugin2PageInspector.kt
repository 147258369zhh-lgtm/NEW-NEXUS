package io.github.mangi.nexo.agent.plugin2

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import io.github.mangi.nexo.agent.accessibility.MainThreadCallGate
import io.github.mangi.nexo.agent.media.encodeAgentScreenPng
import io.github.mangi.nexo.agent.model.AgentModelClient
import io.github.mangi.nexo.agent.tool.ToolPreconditionException
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

internal object Plugin2PageAssetServer {
    const val ERROR_CODE_HEADER = "X-Nexo-Plugin-Error"

    fun resourceLoadDiagnostic(errorCode: Int?, host: String?): String =
        "WEBVIEW_LOAD_ERROR ${errorCode ?: -1}: ${host.orEmpty()}"

    enum class RequestFailure {
        INVALID_REQUEST,
        METHOD_NOT_ALLOWED,
        RESOURCE_NOT_ALLOWED,
        RESOURCE_UNAVAILABLE,
    }

    const val PAGE_CSP =
        "script-src 'self' 'unsafe-inline'; connect-src 'self'; frame-src 'none'; " +
            "worker-src 'self'; object-src 'none'; base-uri 'none'; form-action 'self'"

    fun serveSdkAsset(
        appContext: Context,
        assetName: String,
        dynamicCssVars: String,
    ): WebResourceResponse? {
        val clean = assetName.substringBefore('?').substringBefore('#')
        if (clean.contains('/') || clean.contains("..")) return null
        return runCatching {
            val bytes = appContext.assets.open("nexo-plugin-ui/$clean").use { it.readBytes() }
            val finalBytes = if (clean == "theme.css" && dynamicCssVars.isNotBlank()) {
                (dynamicCssVars + "\n" + String(bytes, Charsets.UTF_8)).toByteArray(Charsets.UTF_8)
            } else bytes
            WebResourceResponse(
                mimeTypeForName(clean),
                "utf-8",
                200,
                "OK",
                mapOf("Cache-Control" to "no-store"),
                ByteArrayInputStream(finalBytes),
            )
        }.getOrNull()
    }

    fun servePluginFile(file: File): WebResourceResponse {
        if (!file.isFile) {
            return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
        }
        return WebResourceResponse(
            mimeTypeForName(file.name),
            "utf-8",
            200,
            "OK",
            mapOf(
                "Cache-Control" to "no-store",
                "Content-Security-Policy" to PAGE_CSP,
                "X-Content-Type-Options" to "nosniff",
            ),
            FileInputStream(file),
        )
    }

    fun blockedPageRequest(reason: RequestFailure): WebResourceResponse = WebResourceResponse(
        "text/plain", "utf-8", 403, "Forbidden",
        mapOf(ERROR_CODE_HEADER to reason.name, "Cache-Control" to "no-store"),
        ByteArrayInputStream(ByteArray(0)),
    )

    fun mimeTypeForName(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "html", "htm" -> "text/html"
        "js", "mjs", "cjs" -> "application/javascript"
        "css" -> "text/css"
        "json" -> "application/json"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "ico" -> "image/x-icon"
        "woff" -> "font/woff"
        "woff2" -> "font/woff2"
        "ttf" -> "font/ttf"
        "otf" -> "font/otf"
        "csv" -> "text/csv"
        "txt", "md" -> "text/plain"
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "mp4" -> "video/mp4"
        else -> "application/octet-stream"
    }
}

internal data class Plugin2InspectTarget(
    val pluginId: String,
    val rootDir: File,
    val pagePath: String,
    val spaFallback: Boolean,
    val fallbackEntry: String,
    val previewMode: String,
    val record: Plugin2Record?,
    val safeMode: Boolean,
)

internal object Plugin2InspectPolicy {
    fun resolveTarget(
        store: Plugin2Store,
        pluginId: String,
        rawPath: String,
        requestedPage: String,
    ): Plugin2InspectTarget {
        val safeMode = store.isSafeMode()
        val record = pluginId.takeIf(String::isNotBlank)?.let(store::findRecord)
        val rootDir: File
        val manifest: Plugin2Manifest?
        val previewMode: String
        if (rawPath.isNotBlank()) {
            val direct = File(rawPath)
            val underDev = File(store.devRoot, rawPath)
            val resolvedDir = when {
                direct.isDirectory -> direct
                underDev.isDirectory -> underDev
                else -> throw ToolPreconditionException("PLUGIN2_DIR_NOT_FOUND", "找不到插件目录：$rawPath")
            }
            val report = Plugin2Validator.validateDirectory(resolvedDir, store.devRoot)
            manifest = report.manifest
            rootDir = resolvedDir.canonicalFile
            previewMode = "draft_readonly"
        } else if (record != null) {
            rootDir = File(record.installDir).canonicalFile
            manifest = record.manifest
            previewMode = if (record.isOperational(safeMode)) "installed_readonly" else "installed_unapproved_readonly"
        } else if (pluginId.isNotBlank()) {
            val draftDir = File(store.devRoot, pluginId.replace(Regex("[^A-Za-z0-9._-]"), "_"))
            if (!draftDir.isDirectory) {
                throw ToolPreconditionException("PLUGIN2_NOT_FOUND", "未安装且未找到开发目录：$pluginId")
            }
            val report = Plugin2Validator.validateDirectory(draftDir, store.devRoot)
            manifest = report.manifest
            rootDir = draftDir.canonicalFile
            previewMode = "draft_readonly"
        } else {
            throw IllegalArgumentException("inspect 需要提供 plugin_id 或 path")
        }

        val entryPage = requestedPage.trim().trimStart('/').ifBlank {
            manifest?.primaryEntryPage() ?: "pages/index.html"
        }
        if (entryPage.contains("..") || entryPage.contains('\\') || entryPage.any(Char::isISOControl)) {
            throw ToolPreconditionException("INVALID_ARGUMENT", "page_path 非法：$entryPage")
        }
        val targetFile = File(rootDir, entryPage).canonicalFile
        if (targetFile == rootDir || !targetFile.toPath().startsWith(rootDir.toPath()) || !targetFile.isFile) {
            throw ToolPreconditionException("PLUGIN2_PAGE_NOT_FOUND", "找不到插件页面：$entryPage")
        }
        return Plugin2InspectTarget(
            pluginId = manifest?.id ?: pluginId.ifBlank { rootDir.name },
            rootDir = rootDir,
            pagePath = entryPage,
            spaFallback = manifest?.miniApp?.spaFallback == true,
            fallbackEntry = manifest?.miniApp?.entry ?: entryPage,
            previewMode = previewMode,
            record = record,
            safeMode = safeMode,
        )
    }

    fun domSummaryScript(): String = """
        (function() {
          try {
            var docEl = document.documentElement;
            var body = document.body;
            var text = (body ? (body.innerText || body.textContent || '') : '')
              .replace(/\s+/g, ' ').trim();
            var interactive = document.querySelectorAll('button,a[href],input,select,textarea,[role="button"]');
            var samples = [];
            for (var i = 0; i < interactive.length && samples.length < 15; i++) {
              var el = interactive[i];
              var label = (el.innerText || el.getAttribute('aria-label') || el.getAttribute('placeholder') || el.tagName).replace(/\s+/g, ' ').trim().slice(0, 60);
              if (label) samples.push(el.tagName.toLowerCase() + ':' + label);
            }
            var scrollW = Math.max(body ? body.scrollWidth : 0, docEl ? docEl.scrollWidth : 0);
            var clientW = docEl ? docEl.clientWidth : window.innerWidth;
            var scrollH = Math.max(body ? body.scrollHeight : 0, docEl ? docEl.scrollHeight : 0);
            return JSON.stringify({
              title: String(document.title || '').slice(0, 120),
              ready_state: String(document.readyState || ''),
              text_length: text.length,
              text_preview: text.slice(0, 1200),
              interactive_count: interactive.length,
              interactive_samples: samples,
              viewport_width: clientW,
              viewport_height: docEl ? docEl.clientHeight : window.innerHeight,
              content_width: scrollW,
              content_height: scrollH,
              horizontal_overflow: scrollW > clientW + 2,
              empty_body: text.length === 0 && (!body || body.children.length === 0)
            });
          } catch (e) {
            return JSON.stringify({ dom_error: String(e && e.message || e) });
          }
        })()
    """.trimIndent()
}

internal object Plugin2PageInspector {
    private val mainHandler = Handler(Looper.getMainLooper())
    private const val MAX_CONSOLE_ENTRIES = 40
    private const val LOAD_TIMEOUT_MS = 12_000L

    @SuppressLint("SetJavaScriptEnabled")
    fun inspect(context: Context, args: JSONObject): AgentModelClient.ToolResult {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw ToolPreconditionException("MAIN_THREAD_CALL", "plugin inspect 不能阻塞主线程")
        }
        val appContext = context.applicationContext
        val manager = Plugin2RuntimeManager.get(appContext)
        val target = Plugin2InspectPolicy.resolveTarget(
            store = manager.store,
            pluginId = args.optString("plugin_id").trim(),
            rawPath = args.optString("path").trim(),
            requestedPage = args.optString("page_path").trim(),
        )
        val waitMs = args.optLong("wait_ms", 450L).coerceIn(0L, 5_000L)
        val readImage = args.optBoolean("read_image", true)

        val safeFolder = target.pluginId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val isolatedOrigin = Plugin2PageBridgePolicy.originForApp(target.pluginId)
        val pagePolicy = Plugin2PageBridgePolicy(safeFolder, isolatedOrigin)
        val startUrl = pagePolicy.pageUrl(target.pagePath)

        val consoleLogs = mutableListOf<JSONObject>()
        val resourceErrors = mutableListOf<String>()
        val loadLatch = CountDownLatch(1)
        var mainFrameLoadError: String? = null
        var webView: WebView? = null

        val defaultCssVars = """
            :root {
              color-scheme: light;
              --nexo-bg: #F7F8FA;
              --nexo-surface: #FFFFFF;
              --nexo-surface-2: #F0F2F5;
              --nexo-text: #1B1D21;
              --nexo-muted: #6E737D;
              --nexo-primary: #3C8CFF;
              --nexo-primary-fg: #FFFFFF;
            }
        """.trimIndent()

        try {
            callOnMain {
                val view = WebView(appContext).apply {
                    setBackgroundColor(Color.WHITE)
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        javaScriptCanOpenWindowsAutomatically = false
                        setSupportMultipleWindows(false)
                        mediaPlaybackRequiresUserGesture = true
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    }
                    // No __NexoAndroidBridge is registered in inspect mode so unapproved drafts stay strictly read-only.
                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                            if (consoleMessage == null) return false
                            synchronized(consoleLogs) {
                                if (consoleLogs.size < MAX_CONSOLE_ENTRIES) {
                                    consoleLogs.add(
                                        JSONObject()
                                            .put("level", consoleMessage.messageLevel().name)
                                            .put("message", consoleMessage.message().orEmpty().take(400))
                                            .put("source", consoleMessage.sourceId()?.let(pagePolicy::pluginFile) ?: "")
                                            .put("line", consoleMessage.lineNumber()),
                                    )
                                }
                            }
                            return true
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                            !request.isForMainFrame || pagePolicy.pluginFile(request.url.toString()) == null

                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): WebResourceResponse {
                            val url = request?.url?.toString()
                                ?: return Plugin2PageAssetServer.blockedPageRequest(Plugin2PageAssetServer.RequestFailure.INVALID_REQUEST)
                            if (request.method != "GET") {
                                return Plugin2PageAssetServer.blockedPageRequest(Plugin2PageAssetServer.RequestFailure.METHOD_NOT_ALLOWED)
                            }
                            if (!request.isForMainFrame) {
                                pagePolicy.sdkAsset(url)?.let { name ->
                                    return Plugin2PageAssetServer.serveSdkAsset(appContext, name, defaultCssVars)
                                        ?: Plugin2PageAssetServer.blockedPageRequest(Plugin2PageAssetServer.RequestFailure.RESOURCE_UNAVAILABLE)
                                }
                            }
                            val relativePath = pagePolicy.pluginFile(url)
                                ?: return Plugin2PageAssetServer.blockedPageRequest(Plugin2PageAssetServer.RequestFailure.RESOURCE_NOT_ALLOWED)
                            return runCatching {
                                var file = File(target.rootDir, relativePath).canonicalFile
                                if ((!file.isFile || file == target.rootDir) &&
                                    target.spaFallback &&
                                    request.isForMainFrame &&
                                    !relativePath.substringAfterLast('/').contains('.')
                                ) {
                                    file = File(target.rootDir, target.fallbackEntry).canonicalFile
                                }
                                if (file == target.rootDir || !file.toPath().startsWith(target.rootDir.toPath())) {
                                    return Plugin2PageAssetServer.blockedPageRequest(Plugin2PageAssetServer.RequestFailure.RESOURCE_NOT_ALLOWED)
                                }
                                Plugin2PageAssetServer.servePluginFile(file)
                            }.getOrElse { Plugin2PageAssetServer.blockedPageRequest(Plugin2PageAssetServer.RequestFailure.RESOURCE_UNAVAILABLE) }
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            loadLatch.countDown()
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?,
                        ) {
                            val desc = Plugin2PageAssetServer.resourceLoadDiagnostic(error?.errorCode, request?.url?.host)
                            synchronized(resourceErrors) {
                                if (resourceErrors.size < 20) resourceErrors.add(desc.take(240))
                            }
                            if (request?.isForMainFrame == true) {
                                mainFrameLoadError = desc
                                loadLatch.countDown()
                            }
                        }

                        override fun onReceivedHttpError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            errorResponse: WebResourceResponse?,
                        ) {
                            val code = errorResponse?.responseHeaders?.get(Plugin2PageAssetServer.ERROR_CODE_HEADER)
                            val desc = "HTTP ${errorResponse?.statusCode ?: 0} ${code.orEmpty()}: ${request?.url?.host.orEmpty()}"
                            synchronized(resourceErrors) {
                                if (resourceErrors.size < 20) resourceErrors.add(desc.take(240))
                            }
                        }
                    }
                }
                val metrics = appContext.resources.displayMetrics
                val width = metrics.widthPixels.coerceIn(720, 1_080)
                val height = metrics.heightPixels.coerceIn(1_280, 2_160)
                view.measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
                )
                view.layout(0, 0, width, height)
                webView = view
                view.loadUrl(startUrl)
            }

            val loaded = loadLatch.await(LOAD_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            if (loaded && waitMs > 0) Thread.sleep(waitMs)

            val domJson = evaluateDomSummary(requireNotNull(webView))
            val image = if (readImage) capturePng(requireNotNull(webView)) else null
            val errorLogs = JSONArray()
            val allLogs = JSONArray()
            synchronized(consoleLogs) {
                consoleLogs.forEach { entry ->
                    allLogs.put(entry)
                    if (entry.optString("level") == "ERROR") errorLogs.put(entry)
                }
            }
            val payload = JSONObject()
                .put("ok", mainFrameLoadError == null)
                .put("plugin_id", target.pluginId)
                .put("page_path", target.pagePath)
                .put("preview_mode", target.previewMode)
                .put("loaded", loaded)
                .put("main_frame_error", mainFrameLoadError ?: JSONObject.NULL)
                .put("dom", domJson)
                .put("console_error_count", errorLogs.length())
                .put("console_errors", errorLogs)
                .put("console_logs", allLogs)
                .put("resource_errors", JSONArray(synchronized(resourceErrors) { resourceErrors.toList() }))
            target.record?.let { rec ->
                payload.put("enabled", rec.enabled)
                    .put("approved", rec.approved)
                    .put("operational", rec.isOperational(target.safeMode))
            }
            if (image != null) {
                payload.put("image_width", image.width)
                    .put("image_height", image.height)
                    .put("image_bytes", image.bytes)
            }
            return AgentModelClient.ToolResult(
                content = payload.toString(2),
                images = listOfNotNull(image),
            )
        } finally {
            webView?.let { view ->
                mainHandler.post {
                    runCatching { view.stopLoading() }
                    runCatching { view.destroy() }
                }
            }
        }
    }

    private fun evaluateDomSummary(view: WebView): JSONObject {
        val future = CompletableFuture<String>()
        mainHandler.post {
            runCatching {
                view.evaluateJavascript(Plugin2InspectPolicy.domSummaryScript()) { raw ->
                    future.complete(raw ?: "{}")
                }
            }.onFailure { future.complete("{}") }
        }
        val raw = runCatching { future.get(4_000L, TimeUnit.MILLISECONDS) }.getOrDefault("{}")
        val decoded = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull() ?: raw
        return runCatching { JSONObject(decoded) }.getOrElse { JSONObject() }
    }

    private fun capturePng(view: WebView): AgentModelClient.ModelImage? {
        val bitmap = callOnMain {
            val w = view.width.coerceAtLeast(1)
            val h = view.height.coerceAtLeast(1)
            val scale = minOf(1f, 720f / w, 1_440f / h)
            val outW = (w * scale).roundToInt().coerceAtLeast(1)
            val outH = (h * scale).roundToInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            try {
                Canvas(bmp).also { canvas ->
                    canvas.drawColor(Color.WHITE)
                    canvas.scale(scale, scale)
                    view.draw(canvas)
                }
                bmp
            } catch (t: Throwable) {
                bmp.recycle()
                throw t
            }
        }
        return try {
            val bytes = encodeAgentScreenPng(bitmap)
            AgentModelClient.ModelImage(
                reference = "data:image/png;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP),
                mimeType = "image/png",
                bytes = bytes.size,
                width = bitmap.width,
                height = bitmap.height,
                source = "plugin_inspect",
                preserveOriginal = true,
            )
        } finally {
            bitmap.recycle()
        }
    }

    private fun <T> callOnMain(timeoutMs: Long = 10_000L, block: () -> T): T {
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
        check(mainHandler.post(action)) { "主线程不可用" }
        return future.get(timeoutMs, TimeUnit.MILLISECONDS)
    }
}
