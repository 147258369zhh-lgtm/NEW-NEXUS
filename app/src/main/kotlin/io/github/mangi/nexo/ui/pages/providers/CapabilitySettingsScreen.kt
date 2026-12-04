package io.github.mangi.nexo.ui.pages.providers

import io.github.mangi.nexo.ui.rememberProviderConfiguration
import io.github.mangi.nexo.data.model.ProviderModel
import io.github.mangi.nexo.agent.cloud.OnlineImageGeneration
import io.github.mangi.nexo.agent.cloud.OnlineVideoGeneration
import io.github.mangi.nexo.agent.cloud.OnlineMusicGeneration

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import io.github.mangi.nexo.R
import io.github.mangi.nexo.data.model.CloudCapabilities
import io.github.mangi.nexo.ui.navigation.EntryBackHandler
import io.github.mangi.nexo.ui.screens.tools.CloudCapabilitySection
import io.github.mangi.nexo.ui.screens.tools.CloudSaveBlock
import io.github.mangi.nexo.ui.screens.tools.CloudProviderSection
import io.github.mangi.nexo.ui.screens.tools.cloudProviders
import io.github.mangi.nexo.ui.screens.tools.cloudToolProviderLabel
import io.github.mangi.nexo.ui.screens.tools.CustomSearchSection
import io.github.mangi.nexo.ui.screens.tools.CustomFetchSection
import io.github.mangi.nexo.ui.screens.tools.WebToolsDeepSeekEndpoint
import io.github.mangi.nexo.ui.screens.tools.CloudToolsSettingsStore
import io.github.mangi.nexo.ui.screens.tools.WebToolsCapability
import io.github.mangi.nexo.ui.screens.tools.WebToolsLoadingState
import io.github.mangi.nexo.ui.screens.tools.WebToolsSaveBlock
import io.github.mangi.nexo.ui.screens.tools.WebToolsServicePreference
import io.github.mangi.nexo.ui.screens.tools.WebToolsSettingsStore
import io.github.mangi.nexo.ui.voice.rememberSpeechSettingsContent
import io.github.mangi.nexo.application.capability.ConfiguredCapabilities
import io.github.mangi.nexo.data.model.ProviderAuthModes
import io.github.mangi.nexo.data.model.hasUsableConnection
import io.github.mangi.nexo.data.repository.*
import io.github.mangi.nexo.ui.components.*
import io.github.mangi.nexo.ui.navigation.AppRoute
import kotlinx.coroutines.CancellationException
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon

private enum class CapabilityTab(val title: String) {
    MEDIA("创作"), SPEECH("语音"), WEB("网页"), CLOUD("云工具"),
}

@Composable
internal fun CapabilitySettingsScreen(onBack: () -> Unit, onNavigate: (AppRoute) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    val tab = CapabilityTab.entries.getOrElse(tabIndex) { CapabilityTab.MEDIA }
    val media = if (tab == CapabilityTab.MEDIA) {
        val options by rememberProviderConfiguration(MediaSettingsOptions()) { providers ->
            fun List<ProviderModel>.display() = map { ModelSettingsOption(it.provider.id, it.provider.name, it.model) }
            MediaSettingsOptions(
                OnlineImageGeneration.candidates(providers).filter(OnlineImageGeneration::candidateValid).display(),
                OnlineImageGeneration.candidates(providers, edit = true).filter(OnlineImageGeneration::candidateValid).display(),
                OnlineVideoGeneration.candidates(providers, fromImage = false).display(),
                OnlineVideoGeneration.candidates(providers, fromImage = true).display(),
                OnlineMusicGeneration.candidates(providers).display(),
            )
        }
        options
    } else MediaSettingsOptions()
    val listStates = listOf(rememberLazyListState(), rememberLazyListState(), rememberLazyListState(), rememberLazyListState())
    var info by rememberSaveable { mutableStateOf(false) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var webAdvanced by rememberSaveable { mutableStateOf(false) }
    var cloudAdvanced by rememberSaveable { mutableStateOf(false) }
    var cloudProvider by rememberSaveable { mutableStateOf(cloudProviders.first()) }
    var openWeb by rememberSaveable { mutableStateOf(false) }
    var openCloud by rememberSaveable { mutableStateOf(false) }
    var leaveAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val web = if (openWeb || tab == CapabilityTab.WEB) remember(context, scope) { WebToolsSettingsStore(context, scope) } else null
    val cloud = if (openCloud || tab == CapabilityTab.CLOUD) remember(context, scope) { CloudToolsSettingsStore(context, scope) } else null
    val busy = web?.saving == true || cloud?.saving == true
    val dirty = web?.hasUnsavedChanges == true || cloud?.hasUnsavedChanges == true
    fun leave(action: () -> Unit) {
        if (busy) return
        if (dirty) leaveAction = action else action()
    }
    val speech = rememberSpeechSettingsContent({ route -> leave { onNavigate(route) } }, showCredentials = false)
    EntryBackHandler(enabled = busy || dirty) { leave(onBack) }

    MiuixScaffoldPage(
        title = "能力配置",
        onBack = { leave(onBack) },
        modifier = Modifier.imePadding(),
        listState = listStates[tab.ordinal],
        aboveContent = {
            NexoSettingsTabs(CapabilityTab.entries.map { it.title }, tab.ordinal, { selected ->
                if (tab == CapabilityTab.WEB || selected == CapabilityTab.WEB.ordinal) openWeb = true
                if (tab == CapabilityTab.CLOUD || selected == CapabilityTab.CLOUD.ordinal) openCloud = true
                tabIndex = selected
            })
        },
        actions = {
            NexoIconButton(onClick = { info = true }) {
                Icon(Icons.Rounded.Info, contentDescription = "查看已连接服务商的能力")
            }
            NexoIconButton(onClick = { advanced = true }, modifier = Modifier.padding(end = 8.dp)) {
                Icon(Icons.Rounded.Settings, contentDescription = "能力高级设置")
            }
        },
        overlay = {
            if (info) ConnectedCapabilitiesDialog(onClose = { info = false })
            if (advanced) NexoWindowDialog(show = true, title = "高级设置", onDismissRequest = { advanced = false }) {
                fun open(route: AppRoute) {
                    advanced = false
                    leave { onNavigate(route) }
                }
                Column {
                    NexoSettingsArrowPreference(
                        title = "服务账户与凭据",
                        summary = "仅管理未共用模型提供商的独立服务凭据",
                        onClick = { open(AppRoute.ServiceConnections()) },
                    )
                    NexoSettingsArrowPreference(title = "自定义网页接口", onClick = {
                        advanced = false
                        openWeb = true
                        tabIndex = CapabilityTab.WEB.ordinal
                        webAdvanced = !webAdvanced || tab != CapabilityTab.WEB
                    })
                    NexoSettingsArrowPreference(title = "云服务商参数", onClick = {
                        advanced = false
                        openCloud = true
                        tabIndex = CapabilityTab.CLOUD.ordinal
                        cloudAdvanced = !cloudAdvanced || tab != CapabilityTab.CLOUD
                    })
                }
            }
            if (leaveAction != null) NexoWindowDialog(show = true, title = "有未保存的配置", onDismissRequest = { leaveAction = null }) {
                MiuixDialogActions(
                    confirmText = "放弃修改",
                    cancelText = "继续编辑",
                    onCancel = { leaveAction = null },
                    onConfirm = {
                        if (!busy) {
                            val action = leaveAction
                            leaveAction = null
                            web?.discardDraft()
                            cloud?.discardDraft()
                            action?.invoke()
                        }
                    },
                )
            }
        },
    ) {
        when (tab) {
            CapabilityTab.MEDIA -> {
                item("media_overview") {
                    val imageCount = media.image.size
                    val videoCount = media.textVideo.size
                    val musicCount = media.music.size
                    ProviderSection("已接入能力概览") {
                        NexoSettingsArrowPreference(
                            title = "管理已配置模型提供商",
                            summary = "生图可用 $imageCount 个 · 视频可用 $videoCount 个 · 音乐可用 $musicCount 个",
                            onClick = { leave { onNavigate(AppRoute.ModelProviders) } },
                        )
                    }
                }
                item("image_defaults") { ImageModelPreferences(media.image, media.imageEdit) }
                item("video_defaults") { VideoModelPreferences(media.textVideo, media.imageVideo) }
                item("music_defaults") { MusicModelPreferences(media.music) }
            }
            CapabilityTab.SPEECH -> speech(this)
            CapabilityTab.WEB -> if (web != null) {
                if (!web.loaded) item("web_loading") { WebToolsLoadingState(web.message) }
                else {
                    item("web_services") {
                        ProviderSection("网页服务") {
                            WebToolsServicePreference(web, WebToolsCapability.SEARCH)
                            WebToolsServicePreference(web, WebToolsCapability.FETCH)
                        }
                    }
                    if (webAdvanced) {
                        item("web_deepseek") { WebToolsDeepSeekEndpoint(web) }
                        item("web_search_settings") { CustomSearchSection(web) }
                        item("web_fetch_settings") { CustomFetchSection(web) }
                    }
                    item("web_save") { WebToolsSaveBlock(web, showPendingState = true) }
                }
            }
            CapabilityTab.CLOUD -> if (cloud != null) {
                item("cloud_routing") {
                    CloudRoutingSettings(cloud, onProvider = { provider ->
                        if (provider in cloudProviders) {
                            cloudProvider = provider
                            cloudAdvanced = true
                        } else leave { onNavigate(AppRoute.ModelProviders) }
                    })
                }
                if (cloud.loaded) {
                    if (cloudAdvanced) {
                        item("cloud_backend_picker") {
                            ProviderSection("服务商参数") {
                                NexoSettingsDropdownPreference(
                                    title = stringResource(R.string.cloud_tools_provider),
                                    items = cloudProviders.map { stringResource(cloudToolProviderLabel(it)) },
                                    selectedIndex = cloudProviders.indexOf(cloudProvider).coerceAtLeast(0),
                                    onSelectedIndexChange = { index -> cloudProviders.getOrNull(index)?.let { cloudProvider = it } },
                                )
                            }
                        }
                        item("cloud_backend_fields") { key(cloudProvider) { CloudProviderSection(cloud, cloudProvider) } }
                    }
                    item("cloud_save") { CloudSaveBlock(cloud) }
                }
            }
        }
    }
}

@Composable
private fun CloudRoutingSettings(store: CloudToolsSettingsStore, onProvider: (String) -> Unit) {
    val definitions = CloudCapabilities.definitions
    var selected by rememberSaveable { mutableStateOf(definitions.first().operation) }
    val index = definitions.indexOfFirst { it.operation == selected }.coerceAtLeast(0)
    Column {
        if (!store.loaded) {
            WebToolsLoadingState(store.message)
            if (store.message != null) NexoSettingsArrowPreference(title = stringResource(R.string.cloud_tools_retry), onClick = store::reload)
        } else {
            ProviderSection("云端工具") {
                NexoSettingsSwitchPreference(
                    title = stringResource(R.string.cloud_tools_enable),
                    checked = store.settings.enabled,
                    enabled = store.editable,
                    onCheckedChange = { store.edit(store.settings.copy(enabled = it)) },
                )
                NexoSettingsDropdownPreference(
                    title = stringResource(R.string.cloud_tools_capability),
                    items = definitions.map { it.label },
                    selectedIndex = index,
                    onSelectedIndexChange = { definitions.getOrNull(it)?.let { definition -> selected = definition.operation } },
                    maxHeight = 320.dp,
                )
                if (store.credentialsError != null) NexoSettingsArrowPreference(
                    title = stringResource(R.string.cloud_tools_retry_credentials),
                    summary = store.credentialsError,
                    onClick = store::retryCredentials,
                )
            }
            key(selected) { CloudCapabilitySection(store, definitions[index], onProvider) }
        }
    }
}

internal data class ModelSettingsOption(val providerId: String, val providerName: String, val modelId: String, val modelName: String) {
    constructor(providerId: String, providerName: String, model: io.github.mangi.nexo.data.model.Model) :
        this(providerId, providerName, model.id, model.displayName)
}

private data class MediaSettingsOptions(
    val image: List<ModelSettingsOption> = emptyList(),
    val imageEdit: List<ModelSettingsOption> = emptyList(),
    val textVideo: List<ModelSettingsOption> = emptyList(),
    val imageVideo: List<ModelSettingsOption> = emptyList(),
    val music: List<ModelSettingsOption> = emptyList(),
)

@Composable
private fun ConnectedCapabilitiesDialog(onClose: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val cloud by remember { CloudToolsSettingsRepository.settingsFlow() }.collectAsState(initial = null)
    val speech by remember { SpeechSettingsRepository.settingsFlow() }.collectAsState(initial = null)
    val web by remember { WebToolsSettingsRepository.settingsFlow() }.collectAsState(initial = null)
    val revision by ServiceConnectionsRepository.changes.collectAsState()
    val accounts by rememberProviderConfiguration<Result<List<ConfiguredCapabilities.Account>>?>(null, cloud, speech, web, revision) { rows ->
        val cloudSettings = cloud ?: return@rememberProviderConfiguration null
        val speechSettings = speech ?: return@rememberProviderConfiguration null
        val webSettings = web ?: return@rememberProviderConfiguration null
        try {
            val credentials = try { SpeechSettingsRepository.credentials(context) }
                catch (_: SpeechCredentialsUnavailable) { null }
            val asr = ConfiguredCapabilities.speechChoices(speechSettings, credentials, rows, null, false, false)
            val tts = ConfiguredCapabilities.speechChoices(speechSettings, credentials, rows, null, true, false)
            Result.success(ConfiguredCapabilities.accountOverview(rows, cloudSettings, webSettings, asr, tts) { provider ->
                if (ProviderAuthModes.isOAuth(provider.authMode)) {
                    runCatching { ProviderCredentialRepository.account(provider.id, provider.authMode) }
                        .getOrNull()?.let { !it.needsReauthentication && it.planEnabled } == true
                } else provider.hasUsableConnection() && provider.apiKey.isNotBlank()
            })
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { Result.failure(failure) }
    }
    NexoWindowDialog(show = true, title = "服务商能力", summary = "根据当前配置判断，未发起实际调用。", onDismissRequest = onClose) {
        LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val rows = accounts?.getOrNull()
            when {
                accounts == null -> item { BasicComponent(title = "正在读取连接") }
                rows == null -> item { BasicComponent(title = "暂时无法读取服务商能力") }
                rows.isEmpty() -> item { BasicComponent(title = "暂无已接入的模型提供商") }
                else -> items(rows, key = { it.id }) { row ->
                    val ready = row.capabilities.filter { it.selectable }.joinToString("、") { it.label }
                    val missing = row.capabilities.filterNot { it.selectable }.joinToString("、") { it.label }
                    NexoSettingsGroup {
                        BasicComponent(title = row.name, summary = listOfNotNull(
                            ready.takeIf(String::isNotBlank)?.let { "可配置：$it" },
                            missing.takeIf(String::isNotBlank)?.let { "未就绪：$it" },
                        ).joinToString("\n").ifBlank { "暂无可匹配能力" })
                    }
                }
            }
        }
        NexoTextButton(text = "关闭", onClick = onClose, modifier = Modifier.fillMaxWidth())
    }
}
