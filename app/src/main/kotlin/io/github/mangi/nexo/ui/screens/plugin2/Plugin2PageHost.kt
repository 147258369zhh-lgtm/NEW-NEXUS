package io.github.mangi.nexo.ui.screens.plugin2

import io.github.mangi.nexo.agent.plugin2.Plugin2PageBridgePolicy
import io.github.mangi.nexo.agent.plugin2.Plugin2PageRequest
import io.github.mangi.nexo.agent.plugin2.Plugin2PageRequestSequence

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.content.ContextCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import io.github.mangi.nexo.agent.plugin2.Plugin2PageAssetServer
import io.github.mangi.nexo.agent.plugin2.Plugin2InvocationDenied
import io.github.mangi.nexo.agent.approval.PluginChatAudit
import io.github.mangi.nexo.agent.plugin2.Plugin2DocumentTransfer
import io.github.mangi.nexo.agent.plugin2.MiniAppPermissions
import io.github.mangi.nexo.agent.plugin2.MiniAppToolApprovalRequest
import io.github.mangi.nexo.agent.plugin2.Plugin2PageMediaCapability
import io.github.mangi.nexo.agent.plugin2.NexusAppPackager
import io.github.mangi.nexo.agent.plugin2.Plugin2LoginPolicy
import io.github.mangi.nexo.agent.plugin2.Plugin2Record
import io.github.mangi.nexo.agent.plugin2.Plugin2RuntimeManager
import io.github.mangi.nexo.ui.components.MiuixBackButton
import io.github.mangi.nexo.ui.components.MiuixDialogActions
import io.github.mangi.nexo.ui.components.NexoCompactAction
import io.github.mangi.nexo.ui.components.NexoWindowDialog as WindowDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private const val BRIDGE_NAME = "__NexoAndroidBridge"

private data class PendingWebPermission(
    val request: PermissionRequest,
    val record: Plugin2Record,
    val document: Plugin2LoginDocument,
    val versions: Map<String, Long>,
    val androidPermissions: List<String>,
)

private data class Plugin2LoginDocument(val view: WebView, val generation: Long)

private data class PendingToolApproval(
    val request: MiniAppToolApprovalRequest,
    val document: Plugin2LoginDocument,
    val result: CompletableDeferred<Boolean> = CompletableDeferred(),
)

private data class Plugin2PendingLogin(
    val sessionId: String,
    val record: Plugin2Record,
    val document: Plugin2LoginDocument,
    val policy: Plugin2LoginPolicy,
    val result: CompletableDeferred<JSONObject> = CompletableDeferred(),
)

private fun cancelledPluginLogin(): JSONObject = JSONObject().put("cancelled", true)

@OptIn(ExperimentalLayoutApi::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun Plugin2PageHost(
    pluginId: String,
    pagePath: String,
    title: String = "",
    onBack: () -> Unit,
    onOpenPreferences: ((String) -> Unit)? = null,
    onAgentPrompt: (suspend (String, String, () -> Boolean) -> Boolean)? = null,
    onOpenApproval: ((String) -> Unit)? = null,
    approvalReviewActive: Boolean = false,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val manager = remember(appContext) { Plugin2RuntimeManager.get(appContext) }
    val store = manager.store
    val rev by store.revisionFlow().collectAsState()
    val permRev by manager.permissionStore.revisionFlow.collectAsState()

    val record = remember(pluginId, rev) { store.findRecord(pluginId) }
    val pageBlock = if (approvalReviewActive) Plugin2PageBlock.APPROVAL else
        remember(record, rev) { record?.let { plugin2PageBlock(it, store.isSafeMode()) } }
    val safeFolder = remember(pluginId) { pluginId.replace(Regex("[^A-Za-z0-9._-]"), "_") }
    val isolatedOrigin = remember(pluginId) { Plugin2PageBridgePolicy.originForApp(pluginId) }
    val pagePolicy = remember(safeFolder, isolatedOrigin) {
        Plugin2PageBridgePolicy(safeFolder, isolatedOrigin)
    }
    val targetPageUrl = remember(pagePolicy, pagePath, record) {
        val resolvedPage = pagePath.ifBlank { record?.manifest?.primaryEntryPage() ?: "pages/index.html" }
        pagePolicy.pageUrl(resolvedPage)
    }
    val isImmersive = record?.manifest?.miniApp?.displayMode == "immersive"

    val colorScheme = MiuixTheme.colorScheme
    val isDark = colorScheme.background.luminance() < 0.5f
    val immersiveBgColor = remember(record, colorScheme) {
        parseHexColorOrNull(record?.manifest?.miniApp?.themeColor) ?: colorScheme.background
    }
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
    var showMenuSheet by remember { mutableStateOf(false) }
    var showLogsDialog by remember { mutableStateOf(false) }
    var pendingLogin by remember { mutableStateOf<Plugin2PendingLogin?>(null) }
    var pendingToolApproval by remember { mutableStateOf<PendingToolApproval?>(null) }
    var pendingSafExport by remember { mutableStateOf<CompletableDeferred<Uri?>?>(null) }
    var pendingSafImport by remember { mutableStateOf<CompletableDeferred<Uri?>?>(null) }
    var pendingWebPermission by remember { mutableStateOf<PendingWebPermission?>(null) }
    var mediaLauncherBusy by rememberSaveable { mutableStateOf(false) }
    var launchedMediaRequest by remember { mutableStateOf<PendingWebPermission?>(null) }
    var issuedMediaGrants by remember(pluginId) { mutableStateOf(emptyMap<String, Long>()) }
    var mediaPageGeneration by remember(pluginId) { mutableLongStateOf(0L) }
    var webPermissionAwaitingConsent by remember { mutableStateOf(false) }
    var documentGeneration by remember { mutableLongStateOf(0L) }
    var lastStartedPage by remember { mutableStateOf<String?>(null) }
    var requestSequence by remember { mutableStateOf(Plugin2PageRequestSequence()) }

    LaunchedEffect(pluginId, permRev, issuedMediaGrants) {
        if (issuedMediaGrants.any { (cap, version) -> manager.permissionStore.grantVersion(pluginId, cap) != version }) {
            issuedMediaGrants = emptyMap()
            mediaPageGeneration++
        }
    }

    fun isCurrentLoginDocument(document: Plugin2LoginDocument): Boolean =
        webViewRef === document.view && documentGeneration == document.generation &&
            document.view.url?.let(pagePolicy::pluginFile) != null

    fun isCurrentLoginRecord(requester: Plugin2Record): Boolean {
        val current = store.findRecord(requester.id) ?: return false
        return current.approved && current.isOperational(store.isSafeMode()) &&
            current.version == requester.version && current.installDir == requester.installDir &&
            current.installedAt == requester.installedAt && current.updatedAt == requester.updatedAt &&
            current.manifest.login == requester.manifest.login
    }

    fun dismissPendingWebPermission(deny: Boolean = true) {
        val pending = pendingWebPermission
        pendingWebPermission = null
        webPermissionAwaitingConsent = false
        if (deny && pending != null) {
            runCatching { pending.request.deny() }
        }
    }

    fun isCurrentMediaRequest(pending: PendingWebPermission): Boolean =
        pendingWebPermission === pending && isCurrentLoginRecord(pending.record) &&
            isCurrentLoginDocument(pending.document) &&
            pending.request.origin?.toString()?.trimEnd('/') == pagePolicy.origin

    fun finalizePendingWebPermission(pending: PendingWebPermission) {
        if (pendingWebPermission !== pending) return
        if (!isCurrentMediaRequest(pending) || pending.androidPermissions.any {
                ContextCompat.checkSelfPermission(appContext, it) != PackageManager.PERMISSION_GRANTED
            }) {
            dismissPendingWebPermission(deny = true)
            return
        }
        val granted = manager.permissionStore.useCurrentGrants(pending.record, pending.versions) {
            pendingWebPermission = null
            webPermissionAwaitingConsent = false
            runCatching { pending.request.grant(pending.request.resources) }
                .onSuccess {
                    // Keep the first grant for this WebView, even if a revoked permission is granted again.
                    issuedMediaGrants = pending.versions + issuedMediaGrants
                }
                .onFailure {
                    manager.appendLog(pluginId, "WEBVIEW_ERR", "媒体权限授权失败：${it.message ?: it.javaClass.simpleName}")
                }
        }
        if (!granted) dismissPendingWebPermission(deny = true)
    }

    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { _ ->
        val launched = launchedMediaRequest
        launchedMediaRequest = null
        mediaLauncherBusy = false
        if (launched != null) finalizePendingWebPermission(launched)
    }

    fun requestAndroidMediaPermissions(pending: PendingWebPermission) {
        val missing = pending.androidPermissions.filter {
            ContextCompat.checkSelfPermission(appContext, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            finalizePendingWebPermission(pending)
        } else {
            launchedMediaRequest = pending
            mediaLauncherBusy = true
            try {
                mediaPermissionLauncher.launch(missing.toTypedArray())
            } catch (_: IllegalStateException) {
                launchedMediaRequest = null
                mediaLauncherBusy = false
                dismissPendingWebPermission()
            }
        }
    }

    val loginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { res ->
        val session = pendingLogin ?: return@rememberLauncherForActivityResult
        val data = res.data
        val returnedSessionId = data?.getStringExtra(Plugin2LoginWebViewActivity.EXTRA_SESSION_ID)
        if (returnedSessionId != null && returnedSessionId != session.sessionId) {
            return@rememberLauncherForActivityResult
        }
        val result = runCatching {
            check(res.resultCode == android.app.Activity.RESULT_OK)
            check(returnedSessionId == session.sessionId)
            check(isCurrentLoginDocument(session.document) && isCurrentLoginRecord(session.record))
            requireNotNull(data)
            session.policy.validateResult(
                data.getStringExtra(Plugin2LoginWebViewActivity.RESULT_FINAL_URL).orEmpty(),
                data.getStringExtra(Plugin2LoginWebViewActivity.RESULT_COOKIES_JSON).orEmpty(),
            )
        }.getOrElse { cancelledPluginLogin() }
        session.result.complete(result)
    }

    val fileExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*"),
    ) { uri ->
        val pending = pendingSafExport ?: return@rememberLauncherForActivityResult
        pendingSafExport = null
        pending.complete(uri)
    }

    val fileImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val pending = pendingSafImport ?: return@rememberLauncherForActivityResult
        pendingSafImport = null
        pending.complete(uri)
    }

    val nexusAppExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        val current = record ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            runCatching {
                val dataJson = manager.storageEngine.exportDataJson(current.id)
                appContext.contentResolver.openOutputStream(uri)?.use { out ->
                    NexusAppPackager.exportToZip(current, out, includeDataJson = dataJson)
                } ?: error("无法创建 .nexusapp 导出文件")
            }.onFailure {
                withContext(Dispatchers.Main) { errorMessage = "导出失败：${it.message}" }
            }
        }
    }

    val bridge = remember(pluginId, record, targetPageUrl) {
        object {
            fun call(request: Plugin2PageRequest, document: Plugin2LoginDocument, proxy: JavaScriptReplyProxy) {
                val method = request.method
                val params = request.params
                scope.launch {
                    if (!isCurrentLoginDocument(document) || record == null || !isCurrentLoginRecord(record)) return@launch
                    suspend fun requireCurrentFileDocument() = withContext(Dispatchers.Main.immediate) {
                        if (!isCurrentLoginDocument(document)) {
                            throw Plugin2InvocationDenied("发起请求的插件页面已变化", "PLUGIN2_FILE_DOCUMENT_CHANGED")
                        }
                    }
                    var returnToChat = false
                    val reply = try {
                        val resObj: Any = when (method) {
                            "plugin.invoke" -> {
                                val handler = params.getString("handler")
                                val args = params.optJSONObject("args") ?: JSONObject()
                                manager.invokeHandler(pluginId, handler, args, expectedRecord = record)
                            }
                            "plugin.callTool" -> {
                                val toolId = params.getString("toolId")
                                val args = params.optJSONObject("args") ?: JSONObject()
                                val toolRef = record.manifest.contributes.tools.firstOrNull { it.id == toolId }
                                    ?: error("未找到工具：$toolId")
                                manager.invokeHandler(pluginId, toolRef.handler, args, expectedRecord = record)
                            }
                            "ui.close" -> {
                                withContext(Dispatchers.Main) { onBack() }
                                JSONObject().put("closed", true)
                            }
                            "ui.showMenu" -> {
                                withContext(Dispatchers.Main) { showMenuSheet = true }
                                JSONObject().put("opened", true)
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
                                    .put("version", record.version)
                                    .put("name", record.manifest.name.resolve())
                                    .put("dark", isDark)
                                    .put("displayMode", record.manifest.miniApp?.displayMode ?: "standard")
                                    .put("origin", pagePolicy.origin)
                            }
                            "ui.openLogin" -> {
                                val requester = record
                                check(isCurrentLoginRecord(requester)) { "PLUGIN2_LOGIN_APPROVAL_REQUIRED" }
                                check(isCurrentLoginDocument(document)) { "PLUGIN2_LOGIN_DOCUMENT_CHANGED" }
                                check(pendingLogin == null) { "PLUGIN2_LOGIN_IN_PROGRESS" }
                                val policy = Plugin2LoginPolicy.create(requester.manifest.login, params)
                                val session = Plugin2PendingLogin(UUID.randomUUID().toString(), requester, document, policy)
                                pendingLogin = session
                                try {
                                    val intent = Intent(context, Plugin2LoginWebViewActivity::class.java).apply {
                                        putExtra(Plugin2LoginWebViewActivity.EXTRA_SESSION_ID, session.sessionId)
                                        putExtra(Plugin2LoginWebViewActivity.EXTRA_LOGIN_POLICY, policy.toJson().toString())
                                        putExtra(Plugin2LoginWebViewActivity.EXTRA_TITLE, params.optString("title").take(256))
                                    }
                                    loginLauncher.launch(intent)
                                    session.result.await()
                                } finally {
                                    if (pendingLogin === session) pendingLogin = null
                                }
                            }
                            "files.export" -> {
                                val grant = manager.capabilityBroker.authorizeDocumentTransfer(
                                    record, Plugin2DocumentTransfer.Operation.EXPORT,
                                )
                                requireCurrentFileDocument()
                                check(pendingSafExport == null) { "已有文件导出操作正在进行中" }
                                val filename = params.optString("filename", "export.txt").ifBlank { "export.txt" }
                                val content = params.optString("content", "")
                                val isBase64 = params.optBoolean("isBase64", false)
                                val session = CompletableDeferred<Uri?>()
                                pendingSafExport = session
                                try {
                                    fileExportLauncher.launch(filename)
                                } catch (failure: Exception) {
                                    if (pendingSafExport === session) pendingSafExport = null
                                    throw failure
                                }
                                val uri = manager.capabilityBroker.awaitDocumentSelection(grant, session)
                                if (uri == null) JSONObject().put("cancelled", true)
                                else withContext(Dispatchers.IO) {
                                    grant.exportDocument(appContext.contentResolver, uri, content, isBase64, ::requireCurrentFileDocument)
                                }
                            }
                            "files.import" -> {
                                val grant = manager.capabilityBroker.authorizeDocumentTransfer(
                                    record, Plugin2DocumentTransfer.Operation.IMPORT,
                                )
                                requireCurrentFileDocument()
                                check(pendingSafImport == null) { "已有文件导入操作正在进行中" }
                                val mimeArr = params.optJSONArray("mimeTypes")
                                val mimeTypes = if (mimeArr != null && mimeArr.length() > 0) {
                                    Array(mimeArr.length()) { i -> mimeArr.optString(i, "*/*") }
                                } else {
                                    arrayOf("*/*")
                                }
                                val session = CompletableDeferred<Uri?>()
                                pendingSafImport = session
                                try {
                                    fileImportLauncher.launch(mimeTypes)
                                } catch (failure: Exception) {
                                    if (pendingSafImport === session) pendingSafImport = null
                                    throw failure
                                }
                                val uri = manager.capabilityBroker.awaitDocumentSelection(grant, session)
                                if (uri == null) JSONObject().put("cancelled", true)
                                else withContext(Dispatchers.IO) {
                                    grant.importDocument(appContext.contentResolver, uri, ::requireCurrentFileDocument)
                                }
                            }
                            "agent.chat" -> {
                                val msg = params.optString("message").trim()
                                if (msg.isNotEmpty() && onAgentPrompt != null) {
                                    val requestId = withContext(Dispatchers.IO) {
                                        PluginChatAudit.begin(appContext, record.id, record.version)
                                    }
                                    try {
                                        returnToChat = withContext(Dispatchers.Main.immediate) {
                                            onAgentPrompt(msg, requestId) {
                                                isCurrentLoginDocument(document) && isCurrentLoginRecord(record)
                                            }
                                        }
                                    } catch (failure: Exception) {
                                        if (failure !is CancellationException) withContext(Dispatchers.IO) {
                                            PluginChatAudit.draftResult(appContext, requestId, "draft_failed")
                                        }
                                        throw failure
                                    }
                                    withContext(Dispatchers.IO) {
                                        PluginChatAudit.draftResult(appContext, requestId,
                                            if (returnToChat) "draft_saved" else "draft_not_admitted")
                                    }
                                    JSONObject().put("dispatched", returnToChat)
                                } else {
                                    val hostOut = manager.invokeHostBridge(pluginId, method, params, expectedRecord = record)
                                    if (!hostOut.optBoolean("ok", false)) error(hostOut.optString("error", "BRIDGE_ERROR"))
                                    hostOut.opt("result") ?: JSONObject.NULL
                                }
                            }
                            else -> {
                                val hostOut = manager.invokeHostBridge(
                                    pluginId = pluginId,
                                    method = method,
                                    params = params,
                                    expectedRecord = record,
                                    fromPage = true,
                                    approveToolCall = { toolRequest ->
                                        withContext(Dispatchers.Main.immediate) {
                                            if (!isCurrentLoginDocument(document) || !isCurrentLoginRecord(record) ||
                                                pendingToolApproval != null) return@withContext false
                                            val pending = PendingToolApproval(toolRequest, document)
                                            pendingToolApproval = pending
                                            try {
                                                pending.result.await() && isCurrentLoginDocument(document) && isCurrentLoginRecord(record)
                                            } finally {
                                                if (pendingToolApproval === pending) pendingToolApproval = null
                                            }
                                        }
                                    },
                                    onStreamChunk = { chunk ->
                                        runCatching {
                                            proxy.postMessage(
                                                JSONObject()
                                                    .put("id", request.id)
                                                    .put("streamChunk", chunk)
                                                    .toString(),
                                            )
                                        }
                                    },
                                )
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
                        if (t is CancellationException) throw t
                        if (method == "ui.openLogin") {
                            val code = t.message?.takeIf { it.matches(Regex("PLUGIN2_LOGIN_[A-Z_]+")) }
                            Result.failure(IllegalStateException(code ?: "PLUGIN2_LOGIN_FAILED"))
                        } else Result.failure(t)
                    }

                    if (!isCurrentLoginDocument(document) || !isCurrentLoginRecord(record)) return@launch
                    val envelope = JSONObject().put("id", request.id).put("ok", reply.isSuccess)
                    if (reply.isSuccess) {
                        envelope.put("payloadJson", reply.getOrThrow())
                    } else {
                        val failure = reply.exceptionOrNull()
                        envelope.put("error", failure?.message ?: "PLUGIN2_BRIDGE_ERROR")
                        (failure as? Plugin2InvocationDenied)?.let { envelope.put("code", it.code) }
                    }
                    runCatching { proxy.postMessage(envelope.toString()) }
                    if (returnToChat && reply.isSuccess) onBack()
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            pendingLogin?.result?.cancel()
            pendingLogin = null
            pendingSafExport?.cancel()
            pendingSafExport = null
            pendingSafImport?.cancel()
            pendingSafImport = null
            dismissPendingWebPermission(deny = true)
        }
    }

    val resolvedTitle = title.ifBlank { record?.manifest?.name?.resolve() ?: pluginId }

    @Composable
    fun WebViewContent(modifier: Modifier) {
        if (record == null) {
            Box(modifier, contentAlignment = Alignment.Center) {
                Text("应用未安装或已卸载：$pluginId", color = MiuixTheme.colorScheme.error)
            }
            return
        }
        if (pageBlock != null) {
            Box(modifier, contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(pageBlock.message, color = MiuixTheme.colorScheme.onSurface)
                    if (pageBlock == Plugin2PageBlock.APPROVAL && onOpenApproval != null) {
                        NexoCompactAction("去批准", onClick = { onOpenApproval(pluginId) })
                    }
                }
            }
            return
        }
        Column(modifier) {
            errorMessage?.let { err ->
                Text(
                    err,
                    color = MiuixTheme.colorScheme.error,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                key(record.installDir, targetPageUrl, mediaPageGeneration) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    onReset = null,
                    onRelease = { view ->
                        pendingToolApproval?.takeIf { it.document.view === view }?.result?.complete(false)
                        if (webViewRef === view) {
                            issuedMediaGrants = emptyMap()
                            dismissPendingWebPermission(deny = true)
                            pendingLogin?.result?.cancel()
                            pendingLogin = null
                            // The launcher must drain its previous result before admitting a new document request.
                            pendingSafExport?.cancel()
                            pendingSafImport?.cancel()
                            webViewRef = null
                            lastStartedPage = null
                        }
                        view.stopLoading()
                        view.destroy()
                    },
                    factory = { ctx ->
                        WebView(ctx).apply {
                            loading = true
                            errorMessage = null
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                allowFileAccess = false
                                allowContentAccess = false
                                javaScriptCanOpenWindowsAutomatically = false
                                setSupportMultipleWindows(false)
                                mediaPlaybackRequiresUserGesture = false
                                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            }
                            if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                                WebViewCompat.addWebMessageListener(
                                    this,
                                    BRIDGE_NAME,
                                    setOf(pagePolicy.origin),
                                ) { view, message, origin, mainFrame, proxy ->
                                    val activeUrl = view.url
                                    if (view !== webViewRef || lastStartedPage == null ||
                                        !pagePolicy.acceptsSender(origin.toString(), mainFrame, activeUrl)
                                    ) return@addWebMessageListener
                                    val raw = runCatching { message.data }.getOrNull() ?: return@addWebMessageListener
                                    val request = Plugin2PageRequest.parse(raw) ?: return@addWebMessageListener
                                    if (!requestSequence.accept(request)) return@addWebMessageListener
                                    bridge.call(request, Plugin2LoginDocument(view, documentGeneration), proxy)
                                }
                            }
                            webChromeClient = object : Plugin2LoggingWebChromeClient(
                                pagePolicy = pagePolicy,
                                isCurrent = { this@apply === webViewRef },
                                appendLog = { level, message -> manager.appendLog(pluginId, level, message) },
                            ) {
                                override fun onPermissionRequest(request: PermissionRequest?) {
                                    if (request == null) return
                                    val current = store.findRecord(pluginId)
                                    val origin = request.origin?.toString()?.trimEnd('/')
                                    val activeUrl = this@apply.url
                                    if (this@apply !== webViewRef || current == null ||
                                        !isCurrentLoginRecord(record) ||
                                        origin != pagePolicy.origin ||
                                        activeUrl?.let(pagePolicy::pluginFile) == null ||
                                        pendingWebPermission != null || mediaLauncherBusy
                                    ) {
                                        runCatching { request.deny() }
                                        return
                                    }
                                    val resources = request.resources.orEmpty().toSet()
                                    val media = Plugin2PageMediaCapability.entries.filter { it.resource in resources }
                                    if (resources.isEmpty() || media.size != resources.size) {
                                        manager.appendLog(pluginId, "WEBVIEW_ERR", "拒绝未受支持的 WebView 权限请求：${resources.joinToString()}")
                                        runCatching { request.deny() }
                                        return
                                    }
                                    val requiredCaps = media.map { it.capability }
                                    val undeclared = requiredCaps.filterNot { manager.permissionStore.isDeclared(current, it) }
                                    if (undeclared.isNotEmpty()) {
                                        manager.appendLog(
                                            pluginId,
                                            "WEBVIEW_ERR",
                                            "插件清单未声明所需权限（请添加 ${undeclared.joinToString()}）：${resources.joinToString()}",
                                        )
                                        runCatching { request.deny() }
                                        return
                                    }
                                    val androidPerms = media.map { it.androidPermission }
                                    val pending = PendingWebPermission(request, record,
                                        Plugin2LoginDocument(this@apply, documentGeneration),
                                        manager.permissionStore.grantVersions(record.id, requiredCaps), androidPerms)
                                    val allAppGranted = requiredCaps.all { manager.permissionStore.isGranted(current, it) }
                                    pendingWebPermission = pending
                                    if (!allAppGranted) {
                                        webPermissionAwaitingConsent = true
                                    } else {
                                        requestAndroidMediaPermissions(pending)
                                    }
                                }

                                override fun onPermissionRequestCanceled(request: PermissionRequest?) {
                                    if (request != null && pendingWebPermission?.request === request) {
                                        dismissPendingWebPermission(deny = false)
                                    }
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                                    !request.isForMainFrame || pagePolicy.pluginFile(request.url.toString()) == null

                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                ): WebResourceResponse? {
                                    val url = request?.url?.toString()
                                        ?: return Plugin2PageAssetServer.blockedPageRequest(Plugin2PageAssetServer.RequestFailure.INVALID_REQUEST)
                                    if (request.method != "GET") {
                                        return Plugin2PageAssetServer.blockedPageRequest(Plugin2PageAssetServer.RequestFailure.METHOD_NOT_ALLOWED)
                                    }
                                    if (!request.isForMainFrame) {
                                        pagePolicy.sdkAsset(url)?.let { name ->
                                            return Plugin2PageAssetServer.serveSdkAsset(appContext, name, dynamicCssVars)
                                                ?: Plugin2PageAssetServer.blockedPageRequest(Plugin2PageAssetServer.RequestFailure.RESOURCE_UNAVAILABLE)
                                        }
                                    }
                                    val relativePath = pagePolicy.pluginFile(url)
                                        ?: return Plugin2PageAssetServer.blockedPageRequest(Plugin2PageAssetServer.RequestFailure.RESOURCE_NOT_ALLOWED)
                                    return runCatching {
                                        val root = File(record.installDir).canonicalFile
                                        var file = File(root, relativePath).canonicalFile
                                        if ((!file.isFile || file == root) &&
                                            record.manifest.miniApp?.spaFallback == true &&
                                            request.isForMainFrame &&
                                            !relativePath.substringAfterLast('/').contains('.')
                                        ) {
                                            file = File(root, record.manifest.miniApp.entry).canonicalFile
                                        }
                                        if (file == root || !file.toPath().startsWith(root.toPath())) {
                                            return Plugin2PageAssetServer.blockedPageRequest(Plugin2PageAssetServer.RequestFailure.RESOURCE_NOT_ALLOWED)
                                        }
                                        Plugin2PageAssetServer.servePluginFile(file)
                                    }.getOrElse { Plugin2PageAssetServer.blockedPageRequest(Plugin2PageAssetServer.RequestFailure.RESOURCE_UNAVAILABLE) }
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                    if (view !== webViewRef) return
                                    pendingToolApproval?.result?.complete(false)
                                    errorMessage = null
                                    loading = true
                                    dismissPendingWebPermission(deny = true)
                                    documentGeneration++
                                    requestSequence = Plugin2PageRequestSequence()
                                    lastStartedPage = url?.takeIf { pagePolicy.pluginFile(it) != null }
                                    if (lastStartedPage == null) view?.stopLoading()
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    if (view === webViewRef) loading = false
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: WebResourceError?,
                                ) {
                                    if (view !== webViewRef) return
                                    val msg = Plugin2PageAssetServer.resourceLoadDiagnostic(error?.errorCode, request?.url?.host)
                                    manager.appendLog(pluginId, "WEBVIEW_ERR", msg)
                                    if (request?.isForMainFrame == true) {
                                        loading = false
                                        errorMessage = "页面加载异常：${error?.description ?: "请查看运行日志"}"
                                    }
                                }

                                override fun onReceivedHttpError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    errorResponse: WebResourceResponse?,
                                ) {
                                    if (view !== webViewRef) return
                                    val status = errorResponse?.statusCode ?: 0
                                    val code = errorResponse?.responseHeaders?.get(Plugin2PageAssetServer.ERROR_CODE_HEADER)
                                    manager.appendLog(
                                        pluginId,
                                        "WEBVIEW_ERR",
                                        "HTTP $status ${code.orEmpty()}: ${request?.url?.host.orEmpty()}",
                                    )
                                    if (request?.isForMainFrame == true) {
                                        loading = false
                                        errorMessage = "页面加载失败（HTTP $status），请查看运行日志"
                                    }
                                }

                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: RenderProcessGoneDetail?,
                                ): Boolean {
                                    val crashed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) detail?.didCrash() == true else true
                                    manager.appendLog(pluginId, "WEBVIEW_ERR", "WebView 渲染进程退出（didCrash=$crashed）")
                                    if (view === webViewRef) {
                                        pendingToolApproval?.result?.complete(false)
                                        dismissPendingWebPermission(deny = true)
                                        loading = false
                                        errorMessage = "应用渲染进程异常中断，请点击刷新重试"
                                    }
                                    return true
                                }
                            }
                            webViewRef = this
                            issuedMediaGrants = emptyMap()
                            if (isCurrentLoginRecord(record)) loadUrl(targetPageUrl) else loading = false
                        }
                    },
                )
                }
                if (loading) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        InfiniteProgressIndicator(size = 24.dp)
                    }
                }
            }
        }
    }

    if (isImmersive) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(immersiveBgColor)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            WebViewContent(Modifier.fillMaxSize())

            // Refined Apple / HyperOS-grade floating capsule control pill
            val pillSurface = if (immersiveBgColor.luminance() < 0.45f) {
                Color(0xD91E293B)
            } else {
                Color(0xE6FFFFFF)
            }
            val pillIconTint = if (immersiveBgColor.luminance() < 0.45f) {
                Color(0xFFF8FAFC)
            } else {
                Color(0xFF0F172A)
            }
            val pillBorder = if (immersiveBgColor.luminance() < 0.45f) {
                Color.White.copy(alpha = 0.16f)
            } else {
                Color.Black.copy(alpha = 0.08f)
            }

            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 12.dp)
                    .shadow(4.dp, RoundedCornerShape(999.dp))
                    .clip(RoundedCornerShape(999.dp))
                    .background(pillSurface)
                    .border(0.6.dp, pillBorder, RoundedCornerShape(999.dp))
                    .height(34.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { showMenuSheet = true }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.MoreHoriz,
                        contentDescription = "应用菜单",
                        tint = pillIconTint,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Box(
                    Modifier
                        .width(0.6.dp)
                        .height(14.dp)
                        .background(pillBorder),
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(onClick = onBack)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "关闭应用",
                        tint = pillIconTint,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    } else {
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
                        IconButton(onClick = { showMenuSheet = true }) {
                            Icon(Icons.Rounded.MoreHoriz, contentDescription = "应用详情")
                        }
                        IconButton(onClick = { webViewRef?.reload() }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "刷新页面")
                        }
                    },
                )
            },
        ) { innerPadding ->
            WebViewContent(Modifier.fillMaxSize().padding(innerPadding))
        }
    }

    if (showMenuSheet && record != null) {
        val permStates = remember(record, permRev) { manager.permissionStore.listStates(record) }
        val storageSummary = remember(record, rev) { manager.storageEngine.summary(record.id) }
        WindowDialog(
            show = true,
            title = "${record.manifest.name.resolve()} · 应用控制台",
            summary = "v${record.version} · 独立域 ${pagePolicy.origin.removePrefix("https://")} · SQLite ${(storageSummary.dbBytes / 1024.0).let { String.format(Locale.US, "%.1f", it) }} KB",
            onDismissRequest = { showMenuSheet = false },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (permStates.isNotEmpty()) {
                    Text(
                        "独立权限控制（即时生效）",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    permStates.forEach { st ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(st.label, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                Text(
                                    st.description,
                                    fontSize = 11.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                            Switch(
                                checked = st.granted,
                                onCheckedChange = { next ->
                                    manager.permissionStore.setGrant(record.id, st.capability, next)
                                },
                            )
                        }
                    }
                    HorizontalDivider()
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    NexoCompactAction("刷新页面", onClick = {
                        showMenuSheet = false
                        webViewRef?.reload()
                    })
                    NexoCompactAction("导出 .nexusapp", onClick = {
                        showMenuSheet = false
                        nexusAppExportLauncher.launch("${record.id}-v${record.version}.nexusapp")
                    })
                    NexoCompactAction("运行日志", onClick = {
                        showMenuSheet = false
                        showLogsDialog = true
                    })
                    if (record.manifest.contributes.preferences.isNotEmpty() && onOpenPreferences != null) {
                        NexoCompactAction("偏好设置", onClick = {
                            showMenuSheet = false
                            onOpenPreferences(record.id)
                        })
                    }
                }
                Spacer(Modifier.height(2.dp))
                MiuixDialogActions(
                    confirmText = "关闭应用",
                    onCancel = { showMenuSheet = false },
                    onConfirm = {
                        showMenuSheet = false
                        onBack()
                    },
                )
            }
        }
    }

    pendingToolApproval?.let { pending ->
        val request = pending.request
        WindowDialog(
            show = true,
            title = "跨插件工具调用",
            summary = "请求插件：${request.requesterId}\n目标插件：${request.providerId}\n工具：${request.toolName}",
            onDismissRequest = { pending.result.complete(false) },
        ) {
            MiuixDialogActions(
                confirmText = "仅允许本次",
                cancelText = "拒绝",
                onCancel = { pending.result.complete(false) },
                onConfirm = { pending.result.complete(isCurrentLoginDocument(pending.document)) },
            )
        }
    }

    if (webPermissionAwaitingConsent && pendingWebPermission != null && record != null) {
        val pending = pendingWebPermission!!
        val labels = pending.versions.keys.joinToString("、") { MiniAppPermissions.labelFor(it) }
        WindowDialog(
            show = true,
            title = "媒体权限请求",
            summary = "「${record.manifest.name.resolve()}」正在请求${labels}，是否允许？可在右上角「应用菜单」随时收回。",
            onDismissRequest = { dismissPendingWebPermission(deny = true) },
        ) {
            MiuixDialogActions(
                confirmText = "允许使用",
                cancelText = "拒绝",
                onCancel = { dismissPendingWebPermission(deny = true) },
                onConfirm = {
                    if (pendingWebPermission === pending) {
                        val approved = if (isCurrentMediaRequest(pending))
                            manager.permissionStore.approveMediaRequest(pending.record, pending.versions) else null
                        if (approved == null) {
                            dismissPendingWebPermission()
                        } else {
                            val updated = pending.copy(versions = approved)
                            pendingWebPermission = updated
                            webPermissionAwaitingConsent = false
                            requestAndroidMediaPermissions(updated)
                        }
                    }
                },
            )
        }
    }

    if (showLogsDialog && record != null) {
        val logs = manager.logsFor(record.id)
        val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
        WindowDialog(
            show = true,
            title = "${record.manifest.name.resolve()} · 运行日志",
            summary = if (logs.isEmpty()) "暂无日志或报错记录" else logs.takeLast(20).joinToString("\n") {
                "[${fmt.format(Date(it.timestamp))}] ${it.level}: ${it.message}"
            },
            onDismissRequest = { showLogsDialog = false },
        ) {
            MiuixDialogActions(
                confirmText = "清空日志",
                onCancel = { showLogsDialog = false },
                onConfirm = {
                    manager.clearLogs(record.id)
                    showLogsDialog = false
                },
            )
        }
    }
}

private fun parseHexColorOrNull(hex: String?): Color? {
    if (hex.isNullOrBlank()) return null
    return runCatching {
        Color(android.graphics.Color.parseColor(hex.trim()))
    }.getOrNull()
}
