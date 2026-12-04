package io.github.mangi.nexo.ui.screens.mcp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.agent.mcp.McpConnectorAuthorization
import io.github.mangi.nexo.agent.mcp.McpOAuthAndroidFlow
import io.github.mangi.nexo.agent.mcp.McpOAuthAndroidPhase
import io.github.mangi.nexo.agent.mcp.McpOAuthAndroidStatus
import io.github.mangi.nexo.agent.mcp.McpOAuthError
import io.github.mangi.nexo.agent.mcp.McpOAuthException
import io.github.mangi.nexo.agent.mcp.NEXO_MCP_OAUTH_REDIRECT_URI
import io.github.mangi.nexo.agent.mcp.McpServerManager
import io.github.mangi.nexo.data.model.McpServerSetting
import io.github.mangi.nexo.ui.components.MiuixDialogActions
import io.github.mangi.nexo.ui.components.NexoTextField
import io.github.mangi.nexo.ui.components.NexoTextButton
import io.github.mangi.nexo.ui.components.NexoWindowDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun McpOAuthSetupDialog(
    server: McpServerSetting,
    automatic: Boolean,
    launchOnOpen: Boolean,
    onAutomaticLaunch: () -> Unit,
    onEnterPersonalToken: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by McpOAuthAndroidFlow.status.collectAsState()
    val officialPage = McpConnectorAuthorization.officialCredentialPage(server)
    var attemptId by rememberSaveable(server.id) { mutableStateOf<String?>(null) }
    val ownedStatus = status.takeIf { it.belongsTo(server.id, attemptId) }
    val phase = ownedStatus?.phase
    var launching by remember(server.id) { mutableStateOf(false) }
    var restoring by remember(server.id) { mutableStateOf(true) }
    var canAutoLaunch by remember(server.id) { mutableStateOf(false) }
    val active = restoring || launching || (ownedStatus?.isActive == true)
    var issuer by remember(server.id) { mutableStateOf("") }
    var clientId by remember(server.id) { mutableStateOf("") }
    var manual by rememberSaveable(server.id) { mutableStateOf(false) }
    var discovering by remember(server.id) { mutableStateOf(false) }
    var discoveryFailed by remember(server.id) { mutableStateOf(false) }
    val form = manual || (!automatic && officialPage == null)
    var error by remember(server.id) { mutableStateOf<String?>(null) }
    fun close() {
        attemptId?.let { McpOAuthAndroidFlow.cancel(server.id, it) }
        onDismiss()
    }
    suspend fun readyToLaunch(): Boolean {
        val existing = try {
            restoredMcpDialogStatus(server.id, attemptId, { McpOAuthAndroidFlow.status.value }) {
                McpOAuthAndroidFlow.restore(context.applicationContext)
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: McpOAuthException) { error = oauthFailureText(failure.reason); return false }
        catch (_: Exception) { error = oauthFailureText(McpOAuthError.STORE_UNAVAILABLE); return false }
        if (existing == null) return true
        if (existing.serverId == server.id) attemptId = existing.attemptId
        if (existing.phase == McpOAuthAndroidPhase.FAILED) error = oauthFailureText(existing.error)
        else if (existing.serverId != server.id) error = oauthFailureText(McpOAuthError.ATTEMPT_IN_PROGRESS)
        return false
    }
    fun launch(automaticLogin: Boolean, credentialPage: String? = null) {
        if (restoring || launching || ownedStatus?.isActive == true) return
        launching = true
        error = null
        val id = UUID.randomUUID().toString()
        val enteredIssuer = issuer.trim()
        val enteredId = clientId.trim()
        scope.launch authorize@{
            try {
                if (!readyToLaunch()) return@authorize
                if (credentialPage != null) {
                    McpAuthorizationBrowser.open(context, credentialPage, preferAppLink = true)
                    return@authorize
                }
                attemptId = id
                val app = context.applicationContext
                val url = if (automaticLogin) McpOAuthAndroidFlow.beginAutomatic(app, server, id)
                    else McpOAuthAndroidFlow.begin(app, server, enteredIssuer, enteredId, id)
                val current = McpOAuthAndroidFlow.status.value
                if (current.belongsTo(server.id, id) && current.phase == McpOAuthAndroidPhase.AWAITING_BROWSER) {
                    McpAuthorizationBrowser.open(context, url)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: McpOAuthException) { error = oauthFailureText(failure.reason) }
            catch (_: Exception) { McpOAuthAndroidFlow.cancel(server.id, id); error = "无法打开系统浏览器" }
            finally { launching = false }
        }
    }
    LaunchedEffect(server.id) {
        canAutoLaunch = readyToLaunch()
        restoring = false
    }
    LaunchedEffect(server.id, launchOnOpen, restoring) {
        if (launchOnOpen && !restoring) {
            onAutomaticLaunch()
            if (canAutoLaunch && !active) launch(true, officialPage)
        }
    }
    LaunchedEffect(attemptId, phase) {
        if (phase == McpOAuthAndroidPhase.CONNECTED) {
            discovering = true
            try {
                McpServerManager.refresh(server.id)
                onDismiss()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { discoveryFailed = true }
            finally { discovering = false }
        }
    }
    NexoWindowDialog(show = true, title = server.name, summary = null, onDismissRequest = ::close) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (form) {
                NexoTextField(issuer, { issuer = it.take(4096) }, label = "授权服务 Issuer（HTTPS）", singleLine = true,
                    enabled = !active, modifier = Modifier.fillMaxWidth())
                NexoTextField(clientId, { clientId = it.take(1024) }, label = "Client ID", singleLine = true,
                    enabled = !active, modifier = Modifier.fillMaxWidth())
                Text("回调地址：$NEXO_MCP_OAUTH_REDIRECT_URI", style = MiuixTheme.textStyles.body2)
            }
            val message = error ?: when {
                discovering -> "正在读取服务工具…"
                discoveryFailed -> "已授权，但未能读取工具。可回到详情重试。"
                phase == McpOAuthAndroidPhase.DISCOVERING -> "正在连接授权服务…"
                phase == McpOAuthAndroidPhase.AWAITING_BROWSER -> "请在浏览器完成授权后返回"
                phase == McpOAuthAndroidPhase.EXCHANGING -> "正在验证授权…"
                phase == McpOAuthAndroidPhase.FAILED -> oauthFailureText(ownedStatus?.error)
                else -> null
            }
            if (message != null) Text(message, style = MiuixTheme.textStyles.body2)
            if (!form && !active && !discovering && !discoveryFailed) {
                if (officialPage != null) {
                    NexoTextButton("填写官网 MCP Token", onClick = onEnterPersonalToken)
                    if (McpConnectorAuthorization.acceptsOAuthRegistration(server)) {
                        NexoTextButton("使用已获批准的 OAuth", onClick = { manual = true; error = null })
                    }
                } else if (automatic && message != null) {
                    NexoTextButton("手动配置", onClick = { manual = true; error = null })
                }
            }
        }
        MiuixDialogActions(when {
            discoveryFailed -> "返回详情"
            officialPage != null && !form -> "打开腾讯会议官网"
            else -> "打开浏览器"
        }, confirmEnabled = !active && !discovering && (!form || issuer.isNotBlank() && clientId.isNotBlank() || discoveryFailed),
            onCancel = ::close, onConfirm = {
                when {
                    discoveryFailed -> onDismiss()
                    officialPage != null && !form -> launch(false, officialPage)
                    else -> launch(!form)
                }
            })
    }
}

internal suspend fun restoredMcpDialogStatus(
    serverId: String,
    savedAttemptId: String?,
    status: () -> McpOAuthAndroidStatus,
    restore: suspend () -> Unit,
): McpOAuthAndroidStatus? {
    val before = status()
    restore()
    val current = status()
    return current.takeIf {
        it.isActive || (it.phase == McpOAuthAndroidPhase.CONNECTED &&
            it.serverId == serverId && (it != before || it.belongsTo(serverId, savedAttemptId))) ||
            (it.phase == McpOAuthAndroidPhase.FAILED && it != before && (it.serverId == null || it.serverId == serverId))
    }
}

private fun oauthFailureText(reason: McpOAuthError?): String = when (reason) {
    McpOAuthError.AUTHORIZATION_DENIED -> "授权已拒绝或取消"
    McpOAuthError.EXPIRED_ATTEMPT -> "授权已超时，请重试"
    McpOAuthError.ATTEMPT_IN_PROGRESS -> "另一个授权正在进行"
    McpOAuthError.ISSUER_MISMATCH, McpOAuthError.RESOURCE_MISMATCH -> "授权服务与 MCP 地址不匹配"
    McpOAuthError.UNSUPPORTED_PROVIDER -> "服务商不支持自动注册，请按其要求连接"
    McpOAuthError.REGISTRATION_REJECTED -> "服务商未批准 Nexo 的客户端或回调地址"
    McpOAuthError.RESOURCE_VERIFICATION_FAILED -> "服务未接受此次授权，原连接未变更"
    McpOAuthError.NETWORK, McpOAuthError.METADATA_UNAVAILABLE -> "暂时无法访问授权服务，请重试"
    else -> "授权未完成，请重试"
}
