package io.github.mangi.nexo.ui.screens.plugin2

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.mangi.nexo.agent.plugin2.Plugin2RuntimeManager
import io.github.mangi.nexo.ui.components.MiuixBackButton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.util.Locale

private const val VIRTUAL_ORIGIN = "https://appassets.androidplatform.net"

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun Plugin2PageHost(
    pluginId: String,
    pagePath: String,
    title: String = "",
    onBack: () -> Unit,
    onOpenPreferences: ((String) -> Unit)? = null,
    onAgentPrompt: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val manager = remember(appContext) { Plugin2RuntimeManager.get(appContext) }
    val record = remember(pluginId) { manager.store.findRecord(pluginId) }
    val safeFolder = remember(pluginId) { pluginId.replace(Regex("[^A-Za-z0-9._-]"), "_") }

    val colorScheme = MiuixTheme.colorScheme
    val isDark = colorScheme.background.luminance() < 0.5f
    val dynamicCssVars = remember(colorScheme, isDark) {
        fun hex(c: Color): String {
            val argb = c.toArgb()
            return String.format(Locale.US, "#%06X", argb and 0xFFFFFF)
        }
        """
        :root {
          color-scheme: ${if (isDark) "dark" else "light"};
          --nexo-bg: ${hex(colorScheme.background)};
          --nexo-surface: ${hex(colorScheme.surface)};
          --nexo-surface-2: ${hex(colorScheme.surfaceContainerHigh)};
          --nexo-text: ${hex(colorScheme.onSurface)};
          --nexo-muted: ${hex(colorScheme.onSurfaceVariantSummary)};
          --nexo-primary: ${hex(colorScheme.primary)};
          --nexo-primary-fg: ${hex(colorScheme.onPrimary)};
        }
        """.trimIndent()
    }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var pendingLogin by remember { mutableStateOf<CompletableDeferred<JSONObject>?>(null) }

    val loginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { res ->
        val deferred = pendingLogin
        pendingLogin = null
        if (deferred != null && !deferred.isCompleted) {
            if (res.resultCode == android.app.Activity.RESULT_OK && res.data != null) {
                val finalUrl = res.data!!.getStringExtra(Plugin2LoginWebViewActivity.RESULT_FINAL_URL).orEmpty()
                val cookiesRaw = res.data!!.getStringExtra(Plugin2LoginWebViewActivity.RESULT_COOKIES_JSON).orEmpty()
                val cookies = runCatching { JSONObject(cookiesRaw) }.getOrElse { JSONObject() }
                deferred.complete(JSONObject().put("cancelled", false).put("finalUrl", finalUrl).put("cookies", cookies))
            } else {
                deferred.complete(JSONObject().put("cancelled", true))
            }
        }
    }

    val bridge = remember(pluginId, record) {
        object {
            @JavascriptInterface
            fun call(reqId: String, method: String, paramsJson: String) {
                scope.launch {
                    val reply = try {
                        val params = runCatching { JSONObject(paramsJson) }.getOrElse { JSONObject() }
                        val resObj: Any = when (method) {
                            "plugin.invoke" -> {
                                val handler = params.getString("handler")
                                val args = params.optJSONObject("args") ?: JSONObject()
                                manager.invokeHandler(pluginId, handler, args)
                            }
                            "plugin.callTool" -> {
                                val toolId = params.getString("toolId")
                                val args = params.optJSONObject("args") ?: JSONObject()
                                val toolRef = record?.manifest?.contributes?.tools?.firstOrNull { it.id == toolId }
                                    ?: error("未找到工具：$toolId")
                                manager.invokeHandler(pluginId, toolRef.handler, args)
                            }
                            "ui.close" -> {
                                withContext(Dispatchers.Main) { onBack() }
                                JSONObject().put("closed", true)
                            }
                            "ui.openUrl" -> {
                                val targetUrl = params.optString("url").trim()
                                require(targetUrl.startsWith("https://") || targetUrl.startsWith("http://")) {
                                    "只允许打开 http/https 链接"
                                }
                                withContext(Dispatchers.Main) {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl))
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                }
                                JSONObject().put("opened", true)
                            }
                            "ui.openPreferences" -> {
                                withContext(Dispatchers.Main) { onOpenPreferences?.invoke(pluginId) }
                                JSONObject().put("opened", onOpenPreferences != null)
                            }
                            "ui.getContext" -> {
                                JSONObject()
                                    .put("pluginId", pluginId)
                                    .put("version", record?.version ?: "")
                                    .put("name", record?.manifest?.name?.resolve() ?: pluginId)
                                    .put("dark", isDark)
                            }
                            "ui.openLogin" -> {
                                val deferred = CompletableDeferred<JSONObject>()
                                pendingLogin = deferred
                                val intent = Intent(context, Plugin2LoginWebViewActivity::class.java).apply {
                                    putExtra(Plugin2LoginWebViewActivity.EXTRA_URL, params.optString("url"))
                                    putExtra(Plugin2LoginWebViewActivity.EXTRA_TITLE, params.optString("title", "账号授权登录"))
                                    putExtra(Plugin2LoginWebViewActivity.EXTRA_SUCCESS_HOST, params.optString("successHost"))
                                    putExtra(Plugin2LoginWebViewActivity.EXTRA_SUCCESS_PATH, params.optString("successPath"))
                                    val arr = params.optJSONArray("extractCookieNames") ?: JSONArray()
                                    val names = ArrayList<String>(arr.length())
                                    for (i in 0 until arr.length()) names += arr.optString(i)
                                    putStringArrayListExtra(Plugin2LoginWebViewActivity.EXTRA_EXTRACT_COOKIES, names)
                                }
                                withContext(Dispatchers.Main) { loginLauncher.launch(intent) }
                                deferred.await()
                            }
                            "agent.chat" -> {
                                val msg = params.optString("message").trim()
                                if (msg.isNotEmpty() && onAgentPrompt != null) {
                                    withContext(Dispatchers.Main) {
                                        onAgentPrompt.invoke(msg)
                                        onBack()
                                    }
                                    JSONObject().put("dispatched", true)
                                } else {
                                    val hostOut = manager.invokeHostBridge(pluginId, method, params)
                                    if (!hostOut.optBoolean("ok", false)) error(hostOut.optString("error", "BRIDGE_ERROR"))
                                    hostOut.opt("result") ?: JSONObject.NULL
                                }
                            }
                            else -> {
                                val hostOut = manager.invokeHostBridge(pluginId, method, params)
                                if (!hostOut.optBoolean("ok", false)) error(hostOut.optString("error", "BRIDGE_ERROR"))
                                hostOut.opt("result") ?: JSONObject.NULL
                            }
                        }
                        Result.success(
                            when (resObj) {
                                is JSONObject -> resObj.toString()
                                is JSONArray -> resObj.toString()
                                JSONObject.NULL -> "null"
                                is Boolean, is Number -> resObj.toString()
                                else -> JSONObject.quote(resObj.toString())
                            },
                        )
                    } catch (t: Throwable) {
                        Result.failure(t)
                    }

                    withContext(Dispatchers.Main) {
                        val wv = webViewRef ?: return@withContext
                        if (reply.isSuccess) {
                            val payloadJson = reply.getOrThrow()
                            wv.evaluateJavascript(
                                "window.__nexoBridgeResolve(${JSONObject.quote(reqId)}, true, ${JSONObject.quote(payloadJson)}, null)",
                                null,
                            )
                        } else {
                            val err = reply.exceptionOrNull()?.message ?: "PLUGIN2_BRIDGE_ERROR"
                            wv.evaluateJavascript(
                                "window.__nexoBridgeResolve(${JSONObject.quote(reqId)}, false, null, ${JSONObject.quote(err)})",
                                null,
                            )
                        }
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            pendingLogin?.cancel()
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    val resolvedTitle = title.ifBlank { record?.manifest?.name?.resolve() ?: pluginId }
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MiuixTheme.colorScheme.background,
        topBar = {
            SmallTopAppBar(
                title = resolvedTitle,
                navigationIcon = { MiuixBackButton(onClick = onBack) },
                actions = {
                    if (record != null && record.manifest.contributes.preferences.isNotEmpty() && onOpenPreferences != null) {
                        IconButton(onClick = { onOpenPreferences(pluginId) }) {
                            Icon(Icons.Rounded.Tune, contentDescription = "插件设置")
                        }
                    }
                    IconButton(onClick = { webViewRef?.reload() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新页面")
                    }
                },
            )
        },
    ) { innerPadding ->
        if (record == null) {
            Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                Text("插件未安装或已卸载：$pluginId", color = MiuixTheme.colorScheme.error)
            }
            return@Scaffold
        }
        Column(Modifier.fillMaxSize().padding(innerPadding)) {
            errorMessage?.let { err ->
                Text(
                    err,
                    color = MiuixTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                allowFileAccess = false
                                allowContentAccess = false
                                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            }
                            addJavascriptInterface(bridge, "__NexoAndroidBridge")
                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                ): WebResourceResponse? {
                                    val u = request?.url ?: return null
                                    if (u.scheme != "https" || u.host != "appassets.androidplatform.net") return null
                                    val path = u.path.orEmpty()
                                    return when {
                                        path.startsWith("/__nexo/") || path.startsWith("/__aicode/") -> {
                                            val assetName = path.substringAfterLast('/')
                                            val mapped = if (assetName == "aicode.js") "nexo.js" else assetName
                                            serveSdkAsset(appContext, mapped, dynamicCssVars)
                                        }
                                        path.startsWith("/plugin/$safeFolder/") -> {
                                            val rel = path.removePrefix("/plugin/$safeFolder/").trimStart('/')
                                            servePluginFile(record.resolveInstallFile(rel))
                                        }
                                        else -> WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                                    }
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    loading = false
                                }
                            }
                            val targetUrl = "$VIRTUAL_ORIGIN/plugin/$safeFolder/${pagePath.trimStart('/')}"
                            loadUrl(targetUrl)
                            webViewRef = this
                        }
                    },
                )
                if (loading) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        InfiniteProgressIndicator(size = 24.dp)
                    }
                }
            }
        }
    }
}

private fun serveSdkAsset(
    appContext: android.content.Context,
    assetName: String,
    dynamicCssVars: String,
): WebResourceResponse? {
    val clean = assetName.substringBefore('?').substringBefore('#')
    if (clean.contains('/') || clean.contains("..")) return null
    return runCatching {
        val bytes = appContext.assets.open("nexo-plugin-ui/$clean").use { it.readBytes() }
        val finalBytes = if (clean == "theme.css") {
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

private fun servePluginFile(file: File): WebResourceResponse {
    if (!file.isFile) {
        return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    }
    return WebResourceResponse(
        mimeTypeForName(file.name),
        "utf-8",
        200,
        "OK",
        mapOf("Cache-Control" to "no-store"),
        FileInputStream(file),
    )
}

private fun mimeTypeForName(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
    "html", "htm" -> "text/html"
    "js", "mjs" -> "application/javascript"
    "css" -> "text/css"
    "json" -> "application/json"
    "svg" -> "image/svg+xml"
    "png" -> "image/png"
    "jpg", "jpeg" -> "image/jpeg"
    "webp" -> "image/webp"
    else -> "text/plain"
}
