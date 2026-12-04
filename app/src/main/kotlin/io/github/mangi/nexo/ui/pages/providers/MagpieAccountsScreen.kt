package io.github.mangi.nexo.ui.pages.providers

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.mangi.nexo.NexoApp
import io.github.mangi.nexo.R
import io.github.mangi.nexo.agent.model.EmbeddedMagpieDaemon
import io.github.mangi.nexo.agent.model.MagpieAccountEntry
import io.github.mangi.nexo.agent.model.MagpiePresetEntry
import io.github.mangi.nexo.agent.model.MagpiePresetRegion
import io.github.mangi.nexo.agent.model.MagpieProviderEntry
import io.github.mangi.nexo.agent.model.MagpieSignInSessionState
import io.github.mangi.nexo.data.model.EmbeddedMagpieConnection
import io.github.mangi.nexo.data.model.OpenAiCompatibleProviderSetting
import io.github.mangi.nexo.data.model.ProviderAuthModes
import io.github.mangi.nexo.data.model.ProviderSourceTypes
import io.github.mangi.nexo.data.model.usesEmbeddedMagpie
import io.github.mangi.nexo.data.model.usesMagpieGateway
import io.github.mangi.nexo.data.provider.ProviderConnectionProfile
import io.github.mangi.nexo.data.repository.ModelRepository
import io.github.mangi.nexo.data.repository.ProviderCredentialRepository
import io.github.mangi.nexo.data.repository.ProviderRepository
import io.github.mangi.nexo.data.repository.ProviderSettingsService
import io.github.mangi.nexo.data.repository.RemoteModelFetcher
import io.github.mangi.nexo.data.repository.RuntimeConfigRepository
import io.github.mangi.nexo.data.repository.SoftwareAccountConnection
import io.github.mangi.nexo.ui.ProviderSettingsLoadState
import io.github.mangi.nexo.ui.asProviderSettingsLoadState
import io.github.mangi.nexo.ui.components.MiuixDialogActions
import io.github.mangi.nexo.ui.components.MiuixScaffoldPage
import io.github.mangi.nexo.ui.components.NexoCompactAction
import io.github.mangi.nexo.ui.components.NexoSegmentedTabs
import io.github.mangi.nexo.ui.components.NexoSettingsArrowPreference
import io.github.mangi.nexo.ui.components.NexoSettingsCard
import io.github.mangi.nexo.ui.components.NexoSettingsSmallTitle
import io.github.mangi.nexo.ui.components.NexoTextButton
import io.github.mangi.nexo.ui.components.NexoTextField
import io.github.mangi.nexo.ui.components.NexoWindowDialog
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private data class MagpieOAuthOption(
    val id: String,
    val agent: String,
    val site: String = "",
    val badge: String,
    val accent: Color,
    val authTag: String,
    val title: String,
    val summary: String,
)

private val MagpieOAuthOptions = listOf(
    MagpieOAuthOption(
        id = "codex-oauth",
        agent = "codex",
        badge = "CX",
        accent = Color(0xFF10A37F),
        authTag = "浏览器 OAuth",
        title = "Codex · ChatGPT（浏览器授权）",
        summary = "系统浏览器 / Custom Tabs 授权回跳，支持粘贴回调链接兜底",
    ),
    MagpieOAuthOption(
        id = "codex-device",
        agent = "codex",
        site = "device",
        badge = "CD",
        accent = Color(0xFF0E8F6E),
        authTag = "设备码",
        title = "Codex · ChatGPT（设备码登录）",
        summary = "免本地回调，输入 8 位一次性设备码接入",
    ),
    MagpieOAuthOption(
        id = "chatgpt-api",
        agent = "chatgpt-api",
        badge = "OA",
        accent = Color(0xFF1A7F64),
        authTag = "ChatGPT API",
        title = "ChatGPT API（Sign in with ChatGPT）",
        summary = "接入官方 ChatGPT 账号并统一汇总至喜鹊路由池",
    ),
    MagpieOAuthOption(
        id = "copilot",
        agent = "copilot",
        badge = "GH",
        accent = Color(0xFF6E56CF),
        authTag = "设备码",
        title = "GitHub Copilot（设备码登录）",
        summary = "输入 GitHub 设备码授权，反代 Copilot 全系编码与对话模型",
    ),
    MagpieOAuthOption(
        id = "gemini",
        agent = "gemini",
        badge = "GM",
        accent = Color(0xFF3B82F6),
        authTag = "浏览器 OAuth",
        title = "Gemini · Google（浏览器授权）",
        summary = "使用 Google 账号通过喜鹊反代调用 Gemini 模型",
    ),
    MagpieOAuthOption(
        id = "antigravity",
        agent = "antigravity",
        badge = "AG",
        accent = Color(0xFF0284C7),
        authTag = "浏览器 OAuth",
        title = "Antigravity · Google（浏览器授权）",
        summary = "接入 Google Antigravity 账号额度并参与统一路由",
    ),
    MagpieOAuthOption(
        id = "claude",
        agent = "claude",
        badge = "CL",
        accent = Color(0xFFD97706),
        authTag = "浏览器 OAuth",
        title = "Claude · Anthropic（浏览器授权）",
        summary = "接入 Claude Pro/Max 账号额度",
    ),
)

private val MagpieCNAccountOptions = listOf(
    MagpieOAuthOption(
        id = "workbuddy",
        agent = "workbuddy",
        badge = "WB",
        accent = Color(0xFF0EA5E9),
        authTag = "内置 WebView",
        title = "WorkBuddy · 腾讯国内版",
        summary = "微信 / 手机 / 企微登录 CodeBuddy（copilot.tencent.com）",
    ),
    MagpieOAuthOption(
        id = "workbuddy-ai",
        agent = "workbuddy-ai",
        badge = "WA",
        accent = Color(0xFF0284C7),
        authTag = "内置 WebView",
        title = "WorkBuddy AI · 国际版",
        summary = "登录 www.workbuddy.ai 国际账号接入 GPT / Gemini / GLM",
    ),
    MagpieOAuthOption(
        id = "trae-cn",
        agent = "trae-cn",
        badge = "TR",
        accent = Color(0xFF10B981),
        authTag = "内置 WebView",
        title = "TRAE CN · 个人版",
        summary = "内置 WebView 自动拦截回调与绑定设备签发 Cloud-IDE-JWT",
    ),
    MagpieOAuthOption(
        id = "trae-cn-ent",
        agent = "trae-cn",
        site = "enterprise",
        badge = "TE",
        accent = Color(0xFF059669),
        authTag = "企业控制台",
        title = "TRAE CN · 企业版（SaaS）",
        summary = "通过 console.enterprise.trae.cn 登录企业席位",
    ),
    MagpieOAuthOption(
        id = "qoder-cn",
        agent = "qoder-cn",
        badge = "QC",
        accent = Color(0xFFFF6A00),
        authTag = "PKCE WebView",
        title = "Qoder CN · 阿里国内版",
        summary = "阿里云账号 / 手机号授权（qoder.cn · COSY 信封）",
    ),
    MagpieOAuthOption(
        id = "qoder",
        agent = "qoder",
        badge = "QD",
        accent = Color(0xFFEA580C),
        authTag = "PKCE WebView",
        title = "Qoder · 国际版",
        summary = "登录 qoder.com 接入 Ultimate / Qwen / DeepSeek 等模型",
    ),
    MagpieOAuthOption(
        id = "qwenwork",
        agent = "qwenwork",
        badge = "QW",
        accent = Color(0xFF615CED),
        authTag = "PKCE WebView",
        title = "千问办公 · QwenWork",
        summary = "登录 gateway.qwenwork.cn 接入千问办公标准 / 高级模型",
    ),
    MagpieOAuthOption(
        id = "mimo-app",
        agent = "mimo-app",
        badge = "XM",
        accent = Color(0xFFFF6900),
        authTag = "小米账号",
        title = "小米 MiMo",
        summary = "小米账号 / 扫码授权，支持 MiMo Pro / Flash 与 Token Plan 回退",
    ),
    MagpieOAuthOption(
        id = "zcode-bigmodel",
        agent = "zcode",
        site = "bigmodel",
        badge = "ZC",
        accent = Color(0xFF3366FF),
        authTag = "内置 WebView",
        title = "ZCode · 智谱 GLM Coding Plan",
        summary = "BigModel 授权自动签发 Coding Plan / 团队席位 / Start Plan",
    ),
    MagpieOAuthOption(
        id = "zcode-zai",
        agent = "zcode",
        site = "zai",
        badge = "ZA",
        accent = Color(0xFF2563EB),
        authTag = "内置 WebView",
        title = "ZCode · Z.ai（国际版）",
        summary = "Z.ai 账号授权接入 GLM Coding Plan",
    ),
)

private data class BrandVisualSpec(
    val displayName: String,
    val badge: String,
    val accent: Color,
    val tagline: String,
)

private fun brandSpecForPreset(preset: MagpiePresetEntry): BrandVisualSpec = when (preset.id) {
    "deepseek" -> BrandVisualSpec("DeepSeek 深度求索", "DS", Color(0xFF4D6BFE), "官方按量 API · OpenAI / Anthropic 协议")
    "moonshot-cn" -> BrandVisualSpec("Kimi · Moonshot 中国站", "KM", Color(0xFF1F2937), "月之暗面国内节点（platform.kimi.com）")
    "kimi-code-cn" -> BrandVisualSpec("Kimi Code 会员（中国站）", "KC", Color(0xFF111827), "Kimi 会员编码端点（k3 / kimi-for-coding）")
    "zhipu" -> BrandVisualSpec("智谱 GLM · BigModel", "GLM", Color(0xFF3366FF), "支持 GLM Coding Plan 套餐与按量 API")
    "minimax-cn" -> BrandVisualSpec("MiniMax 海螺（中国站）", "MM", Color(0xFFE11D48), "国内节点 · Text / Coding 统一反代")
    "stepfun-cn" -> BrandVisualSpec("阶跃星辰 StepFun（国内）", "SF", Color(0xFF0EA5E9), "支持 Step Plan 订阅与按量 API")
    "xiaomi" -> BrandVisualSpec("小米 MiMo", "XM", Color(0xFFFF6900), "支持 MiMo Token Plan（中国/新加坡/欧洲）与按量")
    "longcat" -> BrandVisualSpec("美团 LongCat", "LC", Color(0xFFFAAD14), "longcat.chat 开放平台 · 支持双协议")
    "baidu-qianfan" -> BrandVisualSpec("百度千帆 Qianfan", "QF", Color(0xFF2468F2), "支持 Token Plan 个人版/企业版 与 V2 按量")
    "tencent-cloud" -> BrandVisualSpec("腾讯云 TokenHub", "TX", Color(0xFF0052D9), "支持 Token Plan 中国/国际企业版与按量（混元/DS/GLM/Kimi）")
    "huaweicloud" -> BrandVisualSpec("华为云 MaaS", "HW", Color(0xFFC7000B), "西南-贵阳一 Token Plan 与按量")
    "volcengine" -> BrandVisualSpec("火山方舟 Ark · 豆包", "HS", Color(0xFF165DFF), "支持 Coding Plan、Agent Plan 与按量 API")
    "qwen-cn" -> BrandVisualSpec("通义千问 DashScope（国内）", "QW", Color(0xFF615CED), "阿里云灵积国内按量接入")
    "qwen-token-plan" -> BrandVisualSpec("通义 Qwen AI Token Plan", "QP", Color(0xFF6D28D9), "Qwen AI 平台 Token Plan 订阅")
    "bailian-token-plan" -> BrandVisualSpec("阿里云百炼 Token Plan", "BL", Color(0xFFFF6A00), "阿里云百炼北京订阅端点（含决策模型）")
    "siliconflow" -> BrandVisualSpec("硅基流动 SiliconFlow", "SF", Color(0xFF7C3AED), "国内/国际高性价比开源模型聚合")
    "modelscope" -> BrandVisualSpec("魔搭社区 ModelScope", "MS", Color(0xFF624AFF), "阿里魔搭推理 API")
    "302ai" -> BrandVisualSpec("302.AI", "302", Color(0xFF8B5CF6), "国内直连全模型按量中转")
    "aihubmix" -> BrandVisualSpec("AiHubMix", "AH", Color(0xFF059669), "国内可直连多模型中转池")
    "cherryin" -> BrandVisualSpec("CherryIN", "CI", Color(0xFFEC4899), "聚合中转平台")
    "yylx" -> BrandVisualSpec("鱼鱼连线", "YY", Color(0xFF06B6D4), "支持国内专线与全球加速节点")
    "openai" -> BrandVisualSpec("OpenAI", "OA", Color(0xFF10A37F), "官方 Chat / Responses API")
    "anthropic" -> BrandVisualSpec("Anthropic Claude", "AN", Color(0xFFD97706), "官方 Claude Messages API")
    "google" -> BrandVisualSpec("Google Gemini", "GG", Color(0xFF2563EB), "AI Studio Developer API")
    "openrouter" -> BrandVisualSpec("OpenRouter", "OR", Color(0xFF4F46E5), "全球聚合路由平台")
    else -> BrandVisualSpec(
        displayName = preset.name,
        badge = (preset.shortName.ifBlank { preset.name }).take(3).uppercase(),
        accent = if (preset.regionGroup == "cn") Color(0xFF2563EB) else Color(0xFF6366F1),
        tagline = preset.note.ifBlank { if (preset.regions.isNotEmpty()) "${preset.regions.size} 个区域/套餐可选" else "API Key 多池反代" },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MagpieAccountsScreen(onBack: () -> Unit, onOpenProvider: (String) -> Unit) {
    val context = LocalContext.current
    val accountNameFormat = stringResource(R.string.magpie_account_name)
    val scope = rememberCoroutineScope()
    val catalog by remember { ProviderRepository.settingsCatalog() }.collectAsState()
    val loadState = catalog.asProviderSettingsLoadState()
    val providers = (loadState as? ProviderSettingsLoadState.Loaded)?.providers.orEmpty()

    var refreshTrigger by remember { mutableIntStateOf(0) }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refreshTrigger++ }

    var daemonOnline by remember { mutableStateOf(false) }
    var daemonStatusMessage by remember { mutableStateOf("正在唤醒喜鹊常驻反代网关…") }
    var daemonAccounts by remember { mutableStateOf<List<MagpieAccountEntry>>(emptyList()) }
    var daemonProviders by remember { mutableStateOf<List<MagpieProviderEntry>>(emptyList()) }
    var daemonPresets by remember { mutableStateOf<List<MagpiePresetEntry>>(emptyList()) }
    var activeSignIn by remember { mutableStateOf<MagpieSignInSessionState?>(null) }
    var activeSignInTitle by rememberSaveable { mutableStateOf("") }
    var pastedCallbackUrl by rememberSaveable { mutableStateOf("") }
    var showCallbackInput by rememberSaveable { mutableStateOf(false) }
    var busyMessage by remember { mutableStateOf<String?>(null) }
    var isErrorBanner by remember { mutableStateOf(false) }
    var browserError by remember { mutableStateOf<String?>(null) }
    var syncingModels by remember { mutableStateOf(false) }

    suspend fun syncMagpieGatewayProvider(): String {
        val gatewayProvider = (withContext(Dispatchers.IO) {
            ProviderRepository.providerById(EmbeddedMagpieConnection.GATEWAY_PROVIDER_ID)
        }
            as? OpenAiCompatibleProviderSetting)?.copy(
            isEnabled = true,
            endpointMode = EmbeddedMagpieConnection.GATEWAY_MODE,
        ) ?: OpenAiCompatibleProviderSetting(
            id = EmbeddedMagpieConnection.GATEWAY_PROVIDER_ID,
            name = "喜鹊网关 · Magpie",
            baseUrl = EmbeddedMagpieConnection.GATEWAY_DEFAULT_BASE_URL,
            sourceType = ProviderSourceTypes.CUSTOM,
            apiKey = "",
            isEnabled = true,
            isBuiltIn = false,
            endpointMode = EmbeddedMagpieConnection.GATEWAY_MODE,
            authMode = ProviderAuthModes.API_KEY,
        )
        val saved = withContext(Dispatchers.IO) {
            ProviderSettingsService(context.applicationContext).save(gatewayProvider)
        }
        val catalog = RemoteModelFetcher.fetchCatalog(saved).getOrThrow()
        val result = ModelRepository.syncRemoteCatalog(catalog)
        RuntimeConfigRepository.syncToRemotePreferences(NexoApp.serviceInstance)
        return "已同步 ${result.fetchedCount} 个喜鹊反代模型到模型选择器"
    }

    suspend fun refreshDaemonState() {
        try {
            withContext(Dispatchers.IO) { EmbeddedMagpieDaemon.ensureRunning(context.applicationContext) }
            val accounts = EmbeddedMagpieDaemon.listAccounts()
            val keyProviders = EmbeddedMagpieDaemon.listProviders()
            val presets = EmbeddedMagpieDaemon.listPresets()
            daemonOnline = true
            daemonAccounts = accounts
            daemonProviders = keyProviders
            daemonPresets = presets
            val total = accounts.size + keyProviders.size
            daemonStatusMessage = if (total == 0) {
                "本地网关已就绪 · 请选择国内或海外平台接入"
            } else {
                "网关运行中 · 已接入 $total 个反代通道"
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            daemonOnline = false
            daemonStatusMessage = "喜鹊守护进程暂未就绪：${error.message ?: error.javaClass.simpleName}"
        }
    }

    val webLoginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val resultSessionId = result.data
            ?.getStringExtra(MagpieWebLoginActivity.EXTRA_RESULT_SESSION_ID)
            .orEmpty()
        if (MagpieLoginLifecyclePolicy.matchesWebResult(activeSignIn?.id, resultSessionId)) {
            when (result.resultCode) {
                Activity.RESULT_OK -> {
                    val user = result.data?.getStringExtra(MagpieWebLoginActivity.EXTRA_RESULT_USER).orEmpty()
                    val agent = result.data?.getStringExtra(MagpieWebLoginActivity.EXTRA_RESULT_AGENT).orEmpty()
                    activeSignIn = null
                    pastedCallbackUrl = ""
                    showCallbackInput = false
                    isErrorBanner = false
                    busyMessage = "登录成功：${user.ifBlank { agentDisplayName(agent) }}，正在同步模型…"
                    scope.launch {
                        val syncResult = MagpieLoginLifecyclePolicy.completeLogin(
                            refreshDaemon = ::refreshDaemonState,
                            syncModels = ::syncMagpieGatewayProvider,
                        )
                        when (syncResult) {
                            is MagpieLoginModelSyncResult.Success -> busyMessage = "登录成功 · ${syncResult.message}"
                            is MagpieLoginModelSyncResult.Failure -> {
                                isErrorBanner = true
                                busyMessage = "账号已接入，点击「同步模型」载入列表（${syncResult.error.message}）"
                            }
                        }
                        refreshTrigger++
                    }
                }
                MagpieWebLoginActivity.RESULT_ERROR -> {
                    val err = result.data?.getStringExtra(MagpieWebLoginActivity.EXTRA_RESULT_ERROR).orEmpty()
                    isErrorBanner = true
                    busyMessage = "WebView 登录未完成：${err.ifBlank { "请重试或切换外部浏览器" }}"
                    activeSignIn = null
                }
                Activity.RESULT_CANCELED -> Unit
            }
        }
    }

    fun launchWebViewLogin(session: MagpieSignInSessionState, title: String) {
        if (session.url.isBlank()) return
        val intent = Intent(context, MagpieWebLoginActivity::class.java).apply {
            putExtra(MagpieWebLoginActivity.EXTRA_SESSION_ID, session.id)
            putExtra(MagpieWebLoginActivity.EXTRA_URL, session.url)
            putExtra(MagpieWebLoginActivity.EXTRA_TITLE, title)
            putExtra(MagpieWebLoginActivity.EXTRA_USE_DESKTOP_UA, true)
        }
        webLoginLauncher.launch(intent)
    }

    LaunchedEffect(refreshTrigger) { refreshDaemonState() }

    LaunchedEffect(activeSignIn?.id) {
        val sessionId = activeSignIn?.id?.takeIf(String::isNotBlank) ?: return@LaunchedEffect
        while (true) {
            delay(1_400)
            val updated = try {
                EmbeddedMagpieDaemon.pollSignIn(sessionId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                continue
            }
            if (!MagpieLoginLifecyclePolicy.matchesPollResult(activeSignIn?.id, sessionId, updated.id)) {
                return@LaunchedEffect
            }
            activeSignIn = updated
            when (updated.state) {
                "done" -> {
                    isErrorBanner = false
                    busyMessage = "登录成功：${updated.user.ifBlank { agentDisplayName(updated.agent) }}，正在同步模型…"
                    activeSignIn = null
                    pastedCallbackUrl = ""
                    showCallbackInput = false
                    val syncResult = MagpieLoginLifecyclePolicy.completeLogin(
                        refreshDaemon = ::refreshDaemonState,
                        syncModels = ::syncMagpieGatewayProvider,
                    )
                    when (syncResult) {
                        is MagpieLoginModelSyncResult.Success -> busyMessage = syncResult.message
                        is MagpieLoginModelSyncResult.Failure -> {
                            isErrorBanner = true
                            busyMessage = "账号已接入，点击「同步模型」载入列表（${syncResult.error.message}）"
                        }
                    }
                    refreshTrigger++
                    break
                }
                "failed" -> {
                    isErrorBanner = true
                    busyMessage = "登录未完成：${updated.error.ifBlank { "请重试或粘贴回调链接" }}"
                    activeSignIn = null
                    break
                }
                "canceled" -> {
                    isErrorBanner = false
                    busyMessage = "已取消本次登录"
                    activeSignIn = null
                    break
                }
            }
        }
    }

    val gatewayProvider = providers.firstOrNull { it.usesMagpieGateway }
    val softwareAccounts = providers.filter { ProviderAuthModes.isOAuth(it.authMode) }
    val relayAccounts = providers.filter { it.usesEmbeddedMagpie }
    val totalPoolCount = daemonAccounts.size + daemonProviders.size + softwareAccounts.size
    val syncedModelCount = gatewayProvider?.models?.count { it.isEnabled } ?: 0

    val cnPresets = remember(daemonPresets, searchQuery) {
        val q = searchQuery.trim().lowercase()
        daemonPresets.filter { it.regionGroup == "cn" }.filter { preset ->
            if (q.isEmpty()) true
            else {
                val spec = brandSpecForPreset(preset)
                preset.name.lowercase().contains(q) || preset.id.lowercase().contains(q) ||
                    spec.displayName.lowercase().contains(q) || spec.tagline.lowercase().contains(q)
            }
        }
    }
    val globalPresets = remember(daemonPresets, searchQuery) {
        val q = searchQuery.trim().lowercase()
        daemonPresets.filter { it.regionGroup != "cn" }.filter { preset ->
            if (q.isEmpty()) true
            else {
                val spec = brandSpecForPreset(preset)
                preset.name.lowercase().contains(q) || preset.id.lowercase().contains(q) ||
                    spec.displayName.lowercase().contains(q)
            }
        }
    }
    val filteredCNAccounts = remember(searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) MagpieCNAccountOptions
        else MagpieCNAccountOptions.filter {
            it.title.lowercase().contains(q) || it.agent.lowercase().contains(q) || it.summary.lowercase().contains(q)
        }
    }

    // 国内 / 国际 Preset 接入弹窗状态
    var selectedPresetForAdd by remember { mutableStateOf<MagpiePresetEntry?>(null) }
    var customDialogOpen by remember { mutableStateOf(false) }
    var addRegionId by rememberSaveable { mutableStateOf("") }
    var addDisplayName by rememberSaveable { mutableStateOf("") }
    var addApiKeys by rememberSaveable { mutableStateOf("") }
    var addBaseUrl by rememberSaveable { mutableStateOf("") }
    var addBaseApi by rememberSaveable { mutableStateOf("chat") }
    var addingProvider by remember { mutableStateOf(false) }

    // Grok Nexo 原生直连设备码通道
    var pendingDirect by remember { mutableStateOf<OpenAiCompatibleProviderSetting?>(null) }
    val activeDirect = pendingDirect
    val directStore = remember(activeDirect?.id) { activeDirect?.let { ProviderLoginStore(it.id, scope) } }
    val directState = directStore?.state?.collectAsState()?.value
    var directBrowserError by remember(activeDirect?.id) { mutableStateOf<String?>(null) }
    DisposableEffect(directStore) { onDispose { directStore?.close() } }
    LaunchedEffect(directStore) {
        if (directStore != null && activeDirect != null) directStore.connectNew(activeDirect)
    }
    LaunchedEffect(directStore, directState?.prompt) {
        directState?.prompt?.let { directBrowserError = openProviderAccountLink(context, it.authorizationUrl) }
    }
    LaunchedEffect(activeDirect?.id, directState?.account, directState?.phase) {
        if (activeDirect != null && directState?.account != null && !directState.isBusy) {
            pendingDirect = null
            refreshTrigger++
        }
    }

    val filteredOAuth = remember(searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) MagpieOAuthOptions
        else MagpieOAuthOptions.filter {
            it.title.lowercase().contains(q) || it.agent.lowercase().contains(q) || it.summary.lowercase().contains(q)
        }
    }

    fun openPresetDialog(preset: MagpiePresetEntry) {
        selectedPresetForAdd = preset
        customDialogOpen = false
        addRegionId = preset.regions.firstOrNull()?.id.orEmpty()
        addDisplayName = brandSpecForPreset(preset).displayName
        addApiKeys = ""
        addBaseUrl = ""
        addBaseApi = "chat"
    }

    fun openCustomDialog() {
        selectedPresetForAdd = null
        customDialogOpen = true
        addRegionId = ""
        addDisplayName = ""
        addApiKeys = ""
        addBaseUrl = ""
        addBaseApi = "chat"
    }

    MiuixScaffoldPage(
        title = stringResource(R.string.magpie_accounts_title),
        onBack = onBack,
        aboveContent = {
            NexoSegmentedTabs(
                tabs = listOf("国内平台", "海外账号", "已接池 ($totalPoolCount)"),
                selectedTabIndex = selectedTab.coerceIn(0, 2),
                onTabSelected = { selectedTab = it },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        },
        overlay = {
            // 1. 国内 / 海外 Preset 或自定义 Key 接入弹窗
            val editingPreset = selectedPresetForAdd
            NexoWindowDialog(
                show = editingPreset != null || customDialogOpen,
                title = editingPreset?.let { brandSpecForPreset(it).displayName } ?: "接入自定义中转站",
                summary = editingPreset?.let { brandSpecForPreset(it).tagline } ?: "填写兼容 OpenAI / Anthropic 协议的服务地址与 Key",
                onDismissRequest = {
                    if (!addingProvider) {
                        selectedPresetForAdd = null
                        customDialogOpen = false
                    }
                },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 430.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (editingPreset != null && editingPreset.regions.isNotEmpty()) {
                        val selectedRegion: MagpiePresetRegion? =
                            editingPreset.regions.firstOrNull { it.id == addRegionId } ?: editingPreset.regions.firstOrNull()
                        Text(
                            text = editingPreset.regionLabel.ifBlank { "套餐 / 区域" },
                            style = MiuixTheme.textStyles.footnote1,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            editingPreset.regions.forEach { reg ->
                                val active = reg.id == selectedRegion?.id
                                SelectablePillChip(
                                    label = reg.name,
                                    selected = active,
                                    onClick = { addRegionId = reg.id },
                                )
                            }
                        }
                        selectedRegion?.let { reg ->
                            val endpoint = reg.chatUrl.ifBlank { reg.responsesUrl.ifBlank { reg.anthropicUrl } }
                            if (endpoint.isNotBlank()) {
                                Text(
                                    text = "接入端点：$endpoint",
                                    style = MiuixTheme.textStyles.footnote2,
                                    color = MiuixTheme.colorScheme.primary,
                                )
                            }
                        }
                    } else if (editingPreset != null) {
                        val endpoint = editingPreset.regions.firstOrNull()?.chatUrl.orEmpty()
                        if (endpoint.isNotBlank()) {
                            Text(
                                text = "接入端点：$endpoint",
                                style = MiuixTheme.textStyles.footnote2,
                                color = MiuixTheme.colorScheme.primary,
                            )
                        }
                    }

                    if (customDialogOpen) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("chat" to "OpenAI Chat", "anthropic" to "Anthropic", "responses" to "Responses").forEach { (id, label) ->
                                SelectablePillChip(
                                    label = label,
                                    selected = addBaseApi == id,
                                    onClick = { addBaseApi = id },
                                )
                            }
                        }
                        NexoTextField(
                            value = addBaseUrl,
                            onValueChange = { addBaseUrl = it.trim() },
                            label = "服务地址（如 https://api.example.com/v1）",
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    NexoTextField(
                        value = addDisplayName,
                        onValueChange = { addDisplayName = it.take(48) },
                        label = "通道显示名称",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    NexoTextField(
                        value = addApiKeys,
                        onValueChange = { addApiKeys = it },
                        label = if (editingPreset?.noKey == true) "API Key（可选，留空用免费凭证）" else "API Key（支持每行一个，多 Key 自动池化轮询）",
                        singleLine = false,
                        minLines = 2,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    editingPreset?.keysUrl?.takeIf(String::isNotBlank)?.let { keysUrl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { openProviderAccountLink(context, keysUrl) }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp), tint = MiuixTheme.colorScheme.primary)
                            Text("前往官方控制台获取 API Key", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.primary)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                val canSubmit = !addingProvider && (
                    editingPreset?.noKey == true || addApiKeys.isNotBlank()
                ) && (!customDialogOpen || addBaseUrl.isNotBlank())
                MiuixDialogActions(
                    confirmText = if (addingProvider) "接入中…" else "接入并同步",
                    confirmEnabled = canSubmit,
                    cancelEnabled = !addingProvider,
                    onCancel = {
                        selectedPresetForAdd = null
                        customDialogOpen = false
                    },
                    onConfirm = {
                        val preset = editingPreset
                        scope.launch {
                            addingProvider = true
                            try {
                                val id = EmbeddedMagpieDaemon.addPresetProvider(
                                    preset = preset?.id ?: "custom",
                                    region = addRegionId,
                                    name = addDisplayName.ifBlank { preset?.name ?: "自定义中转" },
                                    apiKey = addApiKeys,
                                    baseUrl = addBaseUrl,
                                    baseApi = addBaseApi,
                                )
                                selectedPresetForAdd = null
                                customDialogOpen = false
                                isErrorBanner = false
                                busyMessage = "已接入 $id，正在同步模型列表…"
                                refreshDaemonState()
                                when (val syncResult = MagpieLoginLifecyclePolicy.syncModelsSafely(::syncMagpieGatewayProvider)) {
                                    is MagpieLoginModelSyncResult.Success -> busyMessage = "已接入 $id · ${syncResult.message}"
                                    is MagpieLoginModelSyncResult.Failure -> {
                                        busyMessage = "通道 $id 已保存，可稍后点击同步模型（${syncResult.error.message}）"
                                    }
                                }
                                refreshTrigger++
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (err: Throwable) {
                                isErrorBanner = true
                                busyMessage = "接入失败：${err.message ?: err.javaClass.simpleName}"
                            } finally {
                                addingProvider = false
                            }
                        }
                    },
                )
            }

            // 2. OAuth / 设备码授权弹窗
            val signIn = activeSignIn
            NexoWindowDialog(
                show = signIn != null,
                title = signIn?.let { "连接 ${agentDisplayName(it.agent)}" } ?: "账号授权",
                summary = if (signIn?.code?.isNotBlank() == true) "请复制下方设备码并在浏览器中确认授权"
                else "授权后将自动回跳 Nexo 并把可用模型汇入喜鹊网关",
                onDismissRequest = {
                    signIn?.let { s ->
                        scope.launch {
                            EmbeddedMagpieDaemon.cancelSignIn(s.id)
                            activeSignIn = null
                            pastedCallbackUrl = ""
                        }
                    }
                },
            ) {
                if (signIn != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 400.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (signIn.code.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.08f))
                                    .border(1.dp, MiuixTheme.colorScheme.primary.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
                                    .padding(vertical = 14.dp, horizontal = 16.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                SelectionContainer {
                                    Text(
                                        text = signIn.code,
                                        fontSize = 26.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        color = MiuixTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                        browserError?.let { err ->
                            Text(err, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.error)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (signIn.url.isNotBlank()) {
                                NexoTextButton(
                                    text = "内置 WebView",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        launchWebViewLogin(
                                            signIn,
                                            activeSignInTitle.ifBlank { agentDisplayName(signIn.agent) },
                                        )
                                    },
                                )
                                NexoTextButton(
                                    text = "外部浏览器",
                                    modifier = Modifier.weight(1f),
                                    onClick = { browserError = openProviderAccountLink(context, signIn.url) },
                                )
                            }
                            if (signIn.code.isNotBlank()) {
                                NexoTextButton(
                                    text = "复制设备码",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        copyTextToClipboard(context, "Device Code", signIn.code)
                                        busyMessage = "设备码 ${signIn.code} 已复制"
                                    },
                                )
                            } else if (signIn.url.isNotBlank()) {
                                NexoTextButton(
                                    text = "复制链接",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        copyTextToClipboard(context, "Magpie OAuth URL", signIn.url)
                                        busyMessage = "授权链接已复制"
                                    },
                                )
                            }
                        }
                        if (signIn.pasteCallback) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { showCallbackInput = !showCallbackInput }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = if (showCallbackInput) "收起回调链接兜底" else "浏览器未自动回跳？粘贴回调链接兜底",
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.primary,
                                )
                            }
                            if (showCallbackInput) {
                                NexoTextField(
                                    value = pastedCallbackUrl,
                                    onValueChange = { pastedCallbackUrl = it.take(4_096) },
                                    label = "粘贴 http://localhost:.../auth/callback?... 链接",
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    MiuixDialogActions(
                        confirmText = if (signIn.pasteCallback && showCallbackInput && pastedCallbackUrl.isNotBlank()) "提交回调" else "等待浏览器回跳…",
                        confirmEnabled = signIn.pasteCallback && showCallbackInput && pastedCallbackUrl.isNotBlank(),
                        cancelText = "取消登录",
                        onCancel = {
                            scope.launch {
                                EmbeddedMagpieDaemon.cancelSignIn(signIn.id)
                                activeSignIn = null
                                pastedCallbackUrl = ""
                            }
                        },
                        onConfirm = {
                            scope.launch {
                                try {
                                    EmbeddedMagpieDaemon.submitSignInCallback(signIn.id, pastedCallbackUrl)
                                    isErrorBanner = false
                                    busyMessage = "已提交回调，正在换取凭据…"
                                } catch (error: Throwable) {
                                    isErrorBanner = true
                                    busyMessage = "回调提交失败：${error.message ?: "请检查链接是否完整"}"
                                }
                            }
                        },
                    )
                }
            }
        },
    ) {
        // 顶部旗舰 Hero 网关状态卡
        item(key = "hero-gateway") {
            MagpieHeroGatewayCard(
                online = daemonOnline,
                statusText = daemonStatusMessage,
                oauthCount = daemonAccounts.size + softwareAccounts.size,
                presetCount = daemonProviders.size,
                modelCount = syncedModelCount,
                syncing = syncingModels,
                gatewayProviderName = gatewayProvider?.name,
                onSyncModels = {
                    scope.launch {
                        syncingModels = true
                        isErrorBanner = false
                        busyMessage = null
                        try {
                            refreshDaemonState()
                            busyMessage = syncMagpieGatewayProvider()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (err: Throwable) {
                            isErrorBanner = true
                            busyMessage = "同步失败：${err.message ?: err.javaClass.simpleName}"
                        } finally {
                            syncingModels = false
                        }
                    }
                },
                onRestartGateway = {
                    scope.launch {
                        busyMessage = "正在重启喜鹊内核…"
                        isErrorBanner = false
                        runCatching {
                            withContext(Dispatchers.IO) { EmbeddedMagpieDaemon.restart(context.applicationContext) }
                            refreshDaemonState()
                        }.onSuccess {
                            busyMessage = "喜鹊反代内核已重启"
                        }.onFailure { err ->
                            isErrorBanner = true
                            busyMessage = "重启失败：${err.message}"
                        }
                    }
                },
                onOpenGatewayDetail = gatewayProvider?.let { gp -> { onOpenProvider(gp.id) } },
            )
        }

        // 操作反馈横幅
        busyMessage?.let { msg ->
            item(key = "busy-banner") {
                val bg = if (isErrorBanner) MiuixTheme.colorScheme.error.copy(alpha = 0.1f)
                else MiuixTheme.colorScheme.primary.copy(alpha = 0.09f)
                val fg = if (isErrorBanner) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(bg)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(msg, modifier = Modifier.weight(1f), style = MiuixTheme.textStyles.footnote1, color = fg)
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "关闭提示",
                        tint = fg,
                        modifier = Modifier.size(16.dp).clickable { busyMessage = null },
                    )
                }
            }
        }

        // 内置 Grok 直连正在授权提示
        if (activeDirect != null && directStore != null && directState != null) {
            item(key = "pending-direct-${activeDirect.id}") {
                ProviderSection(title = activeDirect.name) {
                    ProviderAccountControls(
                        state = directState,
                        authMode = activeDirect.authMode,
                        enabled = true,
                        browserError = directBrowserError,
                        onOpenBrowser = {
                            directState.prompt?.let {
                                directBrowserError = openProviderAccountLink(context, it.authorizationUrl)
                            }
                        },
                        onManageUsage = {
                            directBrowserError = openProviderAccountLink(context, "https://chatgpt.com/codex/settings/usage")
                        },
                        onLogin = { directBrowserError = null; directStore.connectNew(activeDirect) },
                        onDisconnect = directStore::disconnect,
                        onCancel = { directStore.cancel(); pendingDirect = null },
                    )
                }
            }
        }

        // 发现 Tab 下的搜索框
        if (selectedTab != 2) {
            item(key = "search-bar") {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    NexoTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it.take(40) },
                        label = if (selectedTab == 0) "搜索国内平台" else "搜索海外账号",
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        when (selectedTab) {
            // Tab 0: 国内平台
            0 -> {
                if (filteredCNAccounts.isNotEmpty()) {
                    item(key = "cn-accounts-title") {
                        NexoSettingsSmallTitle("国内软件账号 · ${filteredCNAccounts.size}")
                    }
                    item(key = "cn-accounts-list") {
                        NexoSettingsCard(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            insideMargin = PaddingValues(0.dp),
                        ) {
                            filteredCNAccounts.forEachIndexed { index, option ->
                                val count = daemonAccounts.count { it.agent.equals(option.agent, ignoreCase = true) }
                                MagpieBrandRow(
                                    badge = option.badge,
                                    accent = option.accent,
                                    title = option.title,
                                    subtitle = option.summary,
                                    tagText = option.authTag,
                                    connectedCount = count,
                                    showDivider = index > 0,
                                    onClick = {
                                        scope.launch {
                                            isErrorBanner = false
                                            busyMessage = "正在发起 ${option.title} 授权…"
                                            browserError = null
                                            pastedCallbackUrl = ""
                                            showCallbackInput = false
                                            try {
                                                val started = EmbeddedMagpieDaemon.startSignIn(option.agent, option.site)
                                                activeSignIn = started
                                                activeSignInTitle = option.title
                                                busyMessage = null
                                                if (started.url.isNotBlank()) {
                                                    launchWebViewLogin(started, option.title)
                                                }
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (err: Throwable) {
                                                isErrorBanner = true
                                                busyMessage = "无法发起登录：${err.message ?: err.javaClass.simpleName}"
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
                item(key = "cn-title") {
                    NexoSettingsSmallTitle("国内大模型平台 · ${cnPresets.size}")
                }
                if (cnPresets.isEmpty()) {
                    item(key = "cn-empty") {
                        NexoSettingsCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                            BasicComponent(
                                title = if (daemonOnline) "未找到匹配的国内平台" else "等待喜鹊内核加载国内预设",
                                summary = if (daemonOnline) "请换个关键词试试，或点击下方接入自定义国内中转站" else daemonStatusMessage,
                            )
                        }
                    }
                } else {
                    item(key = "cn-presets-list") {
                        NexoSettingsCard(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            insideMargin = PaddingValues(0.dp),
                        ) {
                            cnPresets.forEachIndexed { index, preset ->
                                val spec = brandSpecForPreset(preset)
                                val connectedCount = daemonProviders.count { it.preset == preset.id }
                                MagpieBrandRow(
                                    badge = spec.badge,
                                    accent = spec.accent,
                                    title = spec.displayName,
                                    subtitle = spec.tagline,
                                    tagText = if (preset.regions.size > 1) "${preset.regions.size} 种套餐/区域" else "API Key",
                                    connectedCount = connectedCount,
                                    showDivider = index > 0,
                                    onClick = { openPresetDialog(preset) },
                                )
                            }
                        }
                    }
                }
                item(key = "cn-custom-relay") {
                    NexoSettingsSmallTitle("自定义服务")
                    NexoSettingsCard(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        insideMargin = PaddingValues(0.dp),
                    ) {
                        MagpieBrandRow(
                            badge = "+",
                            accent = MiuixTheme.colorScheme.primary,
                            title = "自定义国内 API / 中转站",
                            subtitle = "兼容 OpenAI / Anthropic / Responses，支持多 Key 自动轮询",
                            tagText = "自定义 URL",
                            connectedCount = daemonProviders.count { it.preset.isBlank() },
                            showDivider = false,
                            onClick = { openCustomDialog() },
                        )
                    }
                }
            }

            // Tab 1: 海外账号
            1 -> {
                item(key = "global-oauth-title") {
                    NexoSettingsSmallTitle("OAuth / 设备码账号")
                }
                item(key = "global-oauth-list") {
                    NexoSettingsCard(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        insideMargin = PaddingValues(0.dp),
                    ) {
                        filteredOAuth.forEachIndexed { index, option ->
                            val count = daemonAccounts.count { it.agent.equals(option.agent, ignoreCase = true) }
                            MagpieBrandRow(
                                badge = option.badge,
                                accent = option.accent,
                                title = option.title,
                                subtitle = option.summary,
                                tagText = option.authTag,
                                connectedCount = count,
                                showDivider = index > 0,
                                onClick = {
                                    scope.launch {
                                        isErrorBanner = false
                                        busyMessage = "正在发起 ${option.title} 授权…"
                                        browserError = null
                                        pastedCallbackUrl = ""
                                        showCallbackInput = false
                                        try {
                                            val started = EmbeddedMagpieDaemon.startSignIn(option.agent, option.site)
                                            activeSignIn = started
                                            activeSignInTitle = option.title
                                            busyMessage = null
                                            if (started.url.isNotBlank()) {
                                                browserError = openProviderAccountLink(context, started.url)
                                            }
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (err: Throwable) {
                                            isErrorBanner = true
                                            busyMessage = "无法发起登录：${err.message ?: err.javaClass.simpleName}"
                                        }
                                    }
                                },
                            )
                        }
                        MagpieBrandRow(
                            badge = "GK",
                            accent = Color(0xFF111827),
                            title = "Grok · xAI（设备码登录）",
                            subtitle = "通过 Nexo 原生 xAI 设备码通道接入 Grok 订阅",
                            tagText = "原生设备码",
                            connectedCount = softwareAccounts.count { it.authMode == ProviderAuthModes.XAI_GROK },
                            showDivider = filteredOAuth.isNotEmpty(),
                            onClick = {
                                val profile = ProviderConnectionProfile.XAI_GROK
                                val used = providers.mapTo(hashSetOf()) { it.name }
                                val name = generateSequence(1) { it + 1 }
                                    .map { String.format(Locale.getDefault(), accountNameFormat, profile.displayName, it) }
                                    .first { it !in used }
                                pendingDirect = SoftwareAccountConnection.draft(profile, name)
                            },
                        )
                    }
                }
                if (globalPresets.isNotEmpty()) {
                    item(key = "global-api-title") {
                        NexoSettingsSmallTitle("海外 API 与聚合平台 · ${globalPresets.size}")
                    }
                    item(key = "global-api-list") {
                        NexoSettingsCard(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            insideMargin = PaddingValues(0.dp),
                        ) {
                            globalPresets.forEachIndexed { index, preset ->
                                val spec = brandSpecForPreset(preset)
                                MagpieBrandRow(
                                    badge = spec.badge,
                                    accent = spec.accent,
                                    title = spec.displayName,
                                    subtitle = spec.tagline,
                                    tagText = if (preset.regions.size > 1) "${preset.regions.size} 节点" else "API Key",
                                    connectedCount = daemonProviders.count { it.preset == preset.id },
                                    showDivider = index > 0,
                                    onClick = { openPresetDialog(preset) },
                                )
                            }
                        }
                    }
                }
            }

            // Tab 2: 已接池
            2 -> {
                if (daemonProviders.isEmpty() && daemonAccounts.isEmpty() && softwareAccounts.isEmpty() && relayAccounts.isEmpty()) {
                    item(key = "pool-empty") {
                        NexoSettingsCard(Modifier.padding(16.dp)) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Rounded.Hub, contentDescription = null, modifier = Modifier.size(36.dp), tint = MiuixTheme.colorScheme.primary)
                                Text("反代账号与 Key 池为空", style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "去「国内平台」或「海外账号」接入账号后，所有通道会自动汇聚到喜鹊网关并参与智能轮询与容灾。",
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                                NexoTextButton(text = "去接入国内平台", onClick = { selectedTab = 0 })
                            }
                        }
                    }
                }

                if (daemonProviders.isNotEmpty()) {
                    item(key = "pool-key-providers-title") {
                        NexoSettingsSmallTitle("国内 / Preset Key 池（${daemonProviders.size}）")
                    }
                    item(key = "pool-key-providers") {
                        NexoSettingsCard(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            insideMargin = PaddingValues(0.dp),
                        ) {
                            daemonProviders.forEachIndexed { index, item ->
                                if (index > 0) Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(0.6.dp).background(MiuixTheme.colorScheme.dividerLine.copy(alpha = 0.25f)))
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp), tint = MiuixTheme.colorScheme.primary)
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(item.name, style = MiuixTheme.textStyles.body2, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            if (item.region.isNotBlank()) {
                                                StatusBadge(item.region, MiuixTheme.colorScheme.primary)
                                            }
                                        }
                                        Text(
                                            text = buildString {
                                                append("${item.keyCount} 个 Key")
                                                if (item.keyPreview.isNotBlank()) append(" (${item.keyPreview})")
                                                val ep = item.chatUrl.ifBlank { item.anthropicUrl }
                                                if (ep.isNotBlank()) append(" · ${ep.removePrefix("https://")}")
                                            },
                                            style = MiuixTheme.textStyles.footnote2,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Switch(
                                        checked = item.enabled,
                                        onCheckedChange = { on ->
                                            scope.launch {
                                                runCatching { EmbeddedMagpieDaemon.setProviderEnabled(item.id, on) }
                                                    .onFailure { busyMessage = "切换失败：${it.message}"; isErrorBanner = true }
                                                refreshDaemonState()
                                            }
                                        },
                                    )
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = "移除通道",
                                        tint = MiuixTheme.colorScheme.error,
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clickable {
                                                scope.launch {
                                                    runCatching { EmbeddedMagpieDaemon.removeProvider(item.id) }
                                                        .onSuccess {
                                                            isErrorBanner = false
                                                            busyMessage = "已移除 ${item.name}"
                                                        }
                                                        .onFailure {
                                                            isErrorBanner = true
                                                            busyMessage = "移除失败：${it.message}"
                                                        }
                                                    refreshDaemonState()
                                                }
                                            },
                                    )
                                }
                            }
                        }
                    }
                }

                if (daemonAccounts.isNotEmpty()) {
                    item(key = "pool-oauth-title") {
                        NexoSettingsSmallTitle("OAuth 订阅账号池（${daemonAccounts.size}）")
                    }
                    item(key = "pool-oauth-list") {
                        NexoSettingsCard(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            insideMargin = PaddingValues(0.dp),
                        ) {
                            daemonAccounts.forEachIndexed { index, account ->
                                if (index > 0) Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(0.6.dp).background(MiuixTheme.colorScheme.dividerLine.copy(alpha = 0.25f)))
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(Color(0xFF10A37F).copy(alpha = 0.14f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = account.agent.take(2).uppercase(),
                                            style = MiuixTheme.textStyles.footnote1,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF10A37F),
                                        )
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = account.user.ifBlank { agentDisplayName(account.agent) },
                                                style = MiuixTheme.textStyles.body2,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (account.active) StatusBadge("当前路由", Color(0xFF10B981))
                                            if (account.lapsed.isNotBlank()) StatusBadge("需重连", MiuixTheme.colorScheme.error)
                                        }
                                        Text(
                                            text = listOfNotNull(
                                                agentDisplayName(account.agent),
                                                account.plan.takeIf(String::isNotBlank),
                                            ).joinToString(" · "),
                                            style = MiuixTheme.textStyles.footnote2,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        )
                                    }
                                    Switch(
                                        checked = account.enabled,
                                        onCheckedChange = { enabled ->
                                            scope.launch {
                                                runCatching { EmbeddedMagpieDaemon.setAccountEnabled(account.agent, account.user, enabled) }
                                                    .onFailure { isErrorBanner = true; busyMessage = "切换失败：${it.message}" }
                                                refreshDaemonState()
                                            }
                                        },
                                    )
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = "移除账号",
                                        tint = MiuixTheme.colorScheme.error,
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clickable {
                                                scope.launch {
                                                    runCatching { EmbeddedMagpieDaemon.forgetAccount(account.agent, account.user) }
                                                        .onSuccess { isErrorBanner = false; busyMessage = "已移除 ${account.user}" }
                                                        .onFailure { isErrorBanner = true; busyMessage = "移除失败：${it.message}" }
                                                    refreshDaemonState()
                                                }
                                            },
                                    )
                                }
                            }
                        }
                    }
                }

                if (softwareAccounts.isNotEmpty()) {
                    item(key = "direct-accounts") {
                        ProviderSection(title = stringResource(R.string.magpie_account_existing_heading)) {
                            for (provider in softwareAccounts) {
                                var accountTitle by remember(provider.id, provider.authMode) { mutableStateOf<String?>(null) }
                                LaunchedEffect(provider.id, provider.authMode, provider.isEnabled, refreshTrigger) {
                                    accountTitle = withContext(Dispatchers.IO) {
                                        runCatching { ProviderCredentialRepository.account(provider.id, provider.authMode) }
                                            .getOrNull()
                                            ?.takeIf { !it.needsReauthentication && it.planEnabled }
                                            ?.let { it.email ?: it.displayName.orEmpty() }
                                    }
                                }
                                val summary = when {
                                    !provider.isEnabled -> stringResource(R.string.magpie_account_disabled)
                                    accountTitle == null -> stringResource(R.string.magpie_account_reauthorize)
                                    accountTitle.isNullOrBlank() -> stringResource(
                                        R.string.magpie_account_model_count,
                                        provider.models.count { it.isEnabled },
                                    )
                                    else -> stringResource(
                                        R.string.magpie_account_named_model_count,
                                        accountTitle.orEmpty(),
                                        provider.models.count { it.isEnabled },
                                    )
                                }
                                NexoSettingsArrowPreference(
                                    title = provider.name,
                                    summary = summary,
                                    enabled = directState?.isBusy != true,
                                    onClick = { onOpenProvider(provider.id) },
                                )
                            }
                        }
                    }
                }

                if (relayAccounts.isNotEmpty()) {
                    item(key = "legacy_relays") {
                        ProviderSection(title = stringResource(R.string.magpie_legacy_accounts)) {
                            for (provider in relayAccounts) {
                                NexoSettingsArrowPreference(
                                    title = provider.name,
                                    summary = stringResource(R.string.magpie_legacy_account_summary),
                                    enabled = directState?.isBusy != true,
                                    onClick = { onOpenProvider(provider.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MagpieHeroGatewayCard(
    online: Boolean,
    statusText: String,
    oauthCount: Int,
    presetCount: Int,
    modelCount: Int,
    syncing: Boolean,
    gatewayProviderName: String?,
    onSyncModels: () -> Unit,
    onRestartGateway: () -> Unit,
    onOpenGatewayDetail: (() -> Unit)?,
) {
    val colors = MiuixTheme.colorScheme
    val pulseTransition = rememberInfiniteTransition(label = "magpie-dot")
    val dotAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
        label = "dot-alpha",
    )
    val dotColor by animateColorAsState(
        targetValue = if (online) Color(0xFF10B981) else Color(0xFFF59E0B),
        label = "dot-color",
    )

    NexoSettingsCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        insideMargin = PaddingValues(0.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        listOf(
                            colors.primary.copy(alpha = 0.11f),
                            colors.surfaceContainer,
                        ),
                    ),
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.primary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Hub, contentDescription = null, modifier = Modifier.size(24.dp), tint = colors.primary)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("喜鹊多账号反代网关", style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(dotColor.copy(alpha = 0.15f))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(Modifier.size(6.dp).alpha(if (online) dotAlpha else 1f).background(dotColor, CircleShape))
                            Text(
                                text = if (online) "在线" else "启动中",
                                style = MiuixTheme.textStyles.footnote2,
                                fontWeight = FontWeight.SemiBold,
                                color = dotColor,
                            )
                        }
                    }
                    Text(
                        text = statusText,
                        style = MiuixTheme.textStyles.footnote1,
                        color = colors.onSurfaceVariantSummary,
                        maxLines = 2,
                    )
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HeroKpiPill("OAuth 账号", oauthCount.toString(), Modifier.weight(1f))
                HeroKpiPill("国内/Key 池", presetCount.toString(), Modifier.weight(1f))
                HeroKpiPill("已同步模型", modelCount.toString(), Modifier.weight(1f))
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NexoTextButton(
                    text = if (syncing) "同步中…" else "同步可用模型",
                    enabled = !syncing,
                    modifier = Modifier.weight(1f),
                    onClick = onSyncModels,
                )
                NexoTextButton(
                    text = "重启网关",
                    enabled = !syncing,
                    onClick = onRestartGateway,
                )
            }

            if (gatewayProviderName != null && onOpenGatewayDetail != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceContainerHigh.copy(alpha = 0.65f))
                        .clickable(onClick = onOpenGatewayDetail)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Dns, contentDescription = null, modifier = Modifier.size(16.dp), tint = colors.primary)
                        Text(gatewayProviderName, style = MiuixTheme.textStyles.footnote1, fontWeight = FontWeight.Medium)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("管理已同步模型", style = MiuixTheme.textStyles.footnote2, color = colors.onSurfaceVariantSummary)
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp), tint = colors.onSurfaceVariantSummary)
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroKpiPill(label: String, value: String, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceContainerHigh.copy(alpha = 0.72f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(value, style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.Bold, color = colors.onSurface)
        Text(label, style = MiuixTheme.textStyles.footnote2, color = colors.onSurfaceVariantSummary, maxLines = 1)
    }
}

@Composable
private fun MagpieBrandRow(
    badge: String,
    accent: Color,
    title: String,
    subtitle: String,
    tagText: String,
    connectedCount: Int,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        if (showDivider) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(0.6.dp)
                    .background(colors.dividerLine.copy(alpha = 0.24f)),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(accent.copy(alpha = 0.14f))
                    .border(0.8.dp, accent.copy(alpha = 0.28f), RoundedCornerShape(13.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = badge,
                    fontSize = if (badge.length >= 3) 11.sp else 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    style = MiuixTheme.textStyles.body1,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MiuixTheme.textStyles.footnote1,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (connectedCount > 0) {
                    StatusBadge("已接 $connectedCount", Color(0xFF10B981))
                } else {
                    StatusBadge(tagText, accent)
                }
                Icon(
                    Icons.Rounded.Add,
                    contentDescription = "接入",
                    tint = colors.onSurfaceVariantSummary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun StatusBadge(text: String, accent: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(accent.copy(alpha = 0.13f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = accent,
            maxLines = 1,
        )
    }
}

@Composable
private fun SelectablePillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val bg = if (selected) colors.primary.copy(alpha = 0.16f) else colors.surfaceContainerHigh
    val fg = if (selected) colors.primary else colors.onSurface
    val borderColor = if (selected) colors.primary.copy(alpha = 0.55f) else Color.Transparent
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(label, style = MiuixTheme.textStyles.footnote1, fontWeight = FontWeight.Medium, color = fg)
    }
}

private fun agentDisplayName(agent: String): String = when (agent.lowercase()) {
    "codex" -> "Codex · ChatGPT"
    "chatgpt-api" -> "ChatGPT API"
    "copilot" -> "GitHub Copilot"
    "gemini" -> "Gemini · Google"
    "antigravity" -> "Antigravity · Google"
    "claude" -> "Claude · Anthropic"
    "workbuddy" -> "WorkBuddy · 腾讯国内版"
    "workbuddy-ai" -> "WorkBuddy AI · 国际版"
    "trae-cn" -> "TRAE CN"
    "qoder-cn" -> "Qoder CN · 国内版"
    "qoder" -> "Qoder · 国际版"
    "qwenwork" -> "千问办公 · QwenWork"
    "mimo-app" -> "小米 MiMo"
    "zcode" -> "ZCode · 智谱 / Z.ai"
    else -> agent
}

private fun copyTextToClipboard(context: Context, label: String, text: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    manager.setPrimaryClip(ClipData.newPlainText(label, text))
}
