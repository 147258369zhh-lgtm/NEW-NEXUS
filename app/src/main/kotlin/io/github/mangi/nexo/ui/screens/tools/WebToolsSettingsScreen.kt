package io.github.mangi.nexo.ui.screens.tools

import io.github.mangi.nexo.data.provider.SharedProviderCredentials
import io.github.mangi.nexo.ui.pages.providers.SharedModelAccountPreference
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.mutableIntStateOf
import io.github.mangi.nexo.ui.components.NexoSettingsTabs
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.R
import io.github.mangi.nexo.data.model.WebHttpMethod
import io.github.mangi.nexo.data.model.WebToolBackend
import io.github.mangi.nexo.ui.components.ListEmptyState
import io.github.mangi.nexo.ui.components.MiuixScaffoldPage
import io.github.mangi.nexo.ui.components.StatusError
import io.github.mangi.nexo.ui.components.StatusSuccess
import io.github.mangi.nexo.ui.components.StatusWarning
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import io.github.mangi.nexo.ui.components.NexoSettingsCard as Card
import top.yukonga.miuix.kmp.basic.Icon
import io.github.mangi.nexo.ui.components.NexoIconButton as IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import io.github.mangi.nexo.ui.components.NexoSettingsSmallTitle as SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import io.github.mangi.nexo.ui.components.NexoTextButton as TextButton
import io.github.mangi.nexo.ui.components.NexoTextField as TextField
import io.github.mangi.nexo.ui.components.NexoSettingsDropdownPreference as OverlayDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

// These are settings-page choices, not CloudCapabilities runtime operations.
internal enum class WebToolsCapability(val operation: String, @StringRes val title: Int) {
    SEARCH("web_search", R.string.web_tools_search_service),
    FETCH("web_fetch", R.string.web_tools_fetch_service),
}

@Composable
internal fun WebToolsSettingsScreen(onBack: () -> Unit, onOpenConnections: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { WebToolsSettingsStore(context, scope) }
    val settings = store.settings
    val usesDeepSeek = settings.searchBackend == WebToolBackend.DEEPSEEK ||
        settings.fetchBackend == WebToolBackend.DEEPSEEK
    val usesRemote = settings.searchBackend != WebToolBackend.BUILTIN ||
        settings.fetchBackend != WebToolBackend.BUILTIN

    var category by rememberSaveable { mutableIntStateOf(0) }
    val serviceList = rememberLazyListState()
    val searchList = rememberLazyListState()
    val fetchList = rememberLazyListState()
    MiuixScaffoldPage(
        listState = listOf(serviceList, searchList, fetchList)[category],
        aboveContent = { NexoSettingsTabs(listOf(
            stringResource(R.string.web_tools_group_service),
            stringResource(R.string.web_tools_group_custom_search),
            stringResource(R.string.web_tools_group_custom_fetch),
        ), category, { category = it }) },
        title = stringResource(R.string.web_tools_settings_title),
        onBack = onBack,
        modifier = Modifier.imePadding(),
    ) {
        if (!store.loaded) {
            item(key = "loading") { WebToolsLoadingState(store.message) }
            return@MiuixScaffoldPage
        }
        if (category == 0) item(key = "service") {
            Column {
                SmallTitle(stringResource(R.string.web_tools_group_service))
                Card(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 12.dp),
                ) {
                    WebToolsServicePreference(store, WebToolsCapability.SEARCH)
                    WebToolsServicePreference(store, WebToolsCapability.FETCH)
                }
                WebToolsNote(
                    stringResource(
                        if (usesRemote) R.string.web_tools_overview_remote_note
                        else R.string.web_tools_overview_builtin_note,
                    ),
                )
            }
        }
        if (category == 0 && usesDeepSeek) {
            item(key = "deepseek") {
                DeepSeekWebSection(store)
            }
        }
        if (category == 1 && settings.searchBackend == WebToolBackend.CUSTOM) {
            item(key = "custom_search") {
                CustomSearchSection(store)
            }
        }
        if (category == 2 && settings.fetchBackend == WebToolBackend.CUSTOM) {
            item(key = "custom_fetch") {
                CustomFetchSection(store)
            }
        }
        if ((category == 1 && settings.searchBackend != WebToolBackend.CUSTOM) ||
            (category == 2 && settings.fetchBackend != WebToolBackend.CUSTOM)) item(key = "managed-interface") {
            WebToolsNote(stringResource(R.string.settings_web_managed_interface))
        }
        item(key = "credential_center") { WebConnectionsLink(onOpenConnections) }
        item(key = "save") {
            WebToolsSaveBlock(store)
        }
    }
}

/** Reuses the web settings owner and fields without embedding another settings scaffold. */
@Composable
internal fun WebToolsCapabilitySection(store: WebToolsSettingsStore, capability: WebToolsCapability, onOpenConnections: () -> Unit) {
    if (!store.loaded) {
        WebToolsLoadingState(store.message)
        return
    }
    val backend = when (capability) {
        WebToolsCapability.SEARCH -> store.settings.searchBackend
        WebToolsCapability.FETCH -> store.settings.fetchBackend
    }
    Column {
        SmallTitle(stringResource(capability.title))
        Card(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
            WebToolsServicePreference(store, capability)
        }
        WebToolsNote(stringResource(
            if (backend == WebToolBackend.BUILTIN) R.string.web_tools_overview_builtin_note
            else R.string.web_tools_overview_remote_note,
        ))
        when (backend) {
            WebToolBackend.BUILTIN -> Unit
            WebToolBackend.DEEPSEEK -> DeepSeekWebSection(store)
            WebToolBackend.CUSTOM -> when (capability) {
                WebToolsCapability.SEARCH -> CustomSearchSection(store)
                WebToolsCapability.FETCH -> CustomFetchSection(store)
            }
        }
        if (backend != WebToolBackend.BUILTIN) WebConnectionsLink(onOpenConnections)
    }
}

@Composable
private fun WebConnectionsLink(onClick: () -> Unit) {
    Card(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
        io.github.mangi.nexo.ui.components.NexoSettingsArrowPreference(title = "服务账户与凭据",
            summary = "独立网页凭据在提供商设置中统一录入", onClick = onClick)
    }
}

@Composable
private fun WebToolsServicePreference(store: WebToolsSettingsStore, capability: WebToolsCapability) {
    val settings = store.settings
    val backend = when (capability) {
        WebToolsCapability.SEARCH -> settings.searchBackend
        WebToolsCapability.FETCH -> settings.fetchBackend
    }
    OverlayDropdownPreference(
        title = stringResource(capability.title),
        items = WebToolBackend.entries.map {
            if (capability == WebToolsCapability.SEARCH) it.searchLabel() else it.fetchLabel()
        },
        selectedIndex = backend.ordinal,
        onSelectedIndexChange = { index ->
            WebToolBackend.entries.getOrNull(index)?.let { selected ->
                store.edit(when (capability) {
                    WebToolsCapability.SEARCH -> settings.copy(searchBackend = selected)
                    WebToolsCapability.FETCH -> settings.copy(fetchBackend = selected)
                })
            }
        },
    )
}

@Composable
private fun DeepSeekWebSection(store: WebToolsSettingsStore) {
    val settings = store.settings
    val credentials = store.credentials
    var advanced by rememberSaveable { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(if (advanced) 180f else 0f)

    Column {
        SmallTitle(stringResource(R.string.web_tools_backend_deepseek))
        Card(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .padding(bottom = 12.dp),
        ) {
            SharedModelAccountPreference(settings.deepSeek.baseUrl.ifBlank { io.github.mangi.nexo.data.model.DeepSeekWebConfig.DEFAULT_BASE_URL },
                settings.deepSeekAccountId, credentials.deepSeekApiKey.isNotBlank(), store.editable,
                SharedProviderCredentials::deepSeek) { id -> store.edit(settings.copy(deepSeekAccountId = id)) }
            BasicComponent(
                title = stringResource(R.string.speech_advanced),
                endActions = {
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = stringResource(
                            if (advanced) R.string.speech_collapse else R.string.speech_expand,
                        ),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        modifier = Modifier.rotate(chevronRotation),
                    )
                },
                onClick = { advanced = !advanced },
            )
            AnimatedVisibility(visible = advanced) {
                WebToolsFieldColumn {
                    WebToolsField(
                        label = "Base URL",
                        value = settings.deepSeek.baseUrl,
                        onChange = {
                            store.edit(settings.copy(deepSeek = settings.deepSeek.copy(baseUrl = it.trim())))
                        },
                    )
                }
            }
        }

    }
}

@Composable
private fun CustomSearchSection(store: WebToolsSettingsStore) {
    val settings = store.settings
    val config = settings.customSearch
    val credentials = store.credentials
    var advanced by rememberSaveable { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(if (advanced) 180f else 0f)

    Column {
        SmallTitle(stringResource(R.string.web_tools_group_custom_search))
        Card(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .padding(bottom = 12.dp),
        ) {
            OverlayDropdownPreference(
                title = stringResource(R.string.web_tools_http_method),
                items = WebHttpMethod.entries.map { it.name },
                selectedIndex = config.method.ordinal,
                onSelectedIndexChange = { index ->
                    WebHttpMethod.entries.getOrNull(index)?.let {
                        store.edit(settings.copy(customSearch = config.copy(method = it)))
                    }
                },
            )
            WebToolsFieldColumn {
                WebToolsField(
                    label = stringResource(R.string.web_tools_endpoint_url),
                    value = config.url,
                    onChange = { store.edit(settings.copy(customSearch = config.copy(url = it.trim()))) },
                )
                WebToolsField(
                    label = stringResource(R.string.web_tools_api_key_optional),
                    value = credentials.customSearchApiKey,
                    secret = true,
                    onChange = { store.editCredentials(credentials.copy(customSearchApiKey = it.trim())) },
                )
            }
            BasicComponent(
                title = stringResource(R.string.web_tools_mapping_and_template),
                endActions = {
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = stringResource(
                            if (advanced) R.string.speech_collapse else R.string.speech_expand,
                        ),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        modifier = Modifier.rotate(chevronRotation),
                    )
                },
                onClick = { advanced = !advanced },
            )
            AnimatedVisibility(visible = advanced) {
                WebToolsFieldColumn {
                    if (config.method == WebHttpMethod.POST) {
                        WebToolsField(
                            label = stringResource(R.string.web_tools_body_template),
                            value = config.bodyTemplate,
                            singleLine = false,
                            onChange = {
                                store.edit(settings.copy(customSearch = config.copy(bodyTemplate = it)))
                            },
                        )
                    }
                    WebToolsField(
                        label = stringResource(R.string.web_tools_results_path),
                        value = config.resultsPath,
                        onChange = {
                            store.edit(settings.copy(customSearch = config.copy(resultsPath = it.trim())))
                        },
                    )
                    WebToolsField(
                        label = stringResource(R.string.web_tools_title_field),
                        value = config.titleField,
                        onChange = {
                            store.edit(settings.copy(customSearch = config.copy(titleField = it.trim())))
                        },
                    )
                    WebToolsField(
                        label = stringResource(R.string.web_tools_url_field),
                        value = config.urlField,
                        onChange = {
                            store.edit(settings.copy(customSearch = config.copy(urlField = it.trim())))
                        },
                    )
                    WebToolsField(
                        label = stringResource(R.string.web_tools_snippet_field),
                        value = config.snippetField,
                        onChange = {
                            store.edit(settings.copy(customSearch = config.copy(snippetField = it.trim())))
                        },
                    )
                    WebToolsField(
                        label = stringResource(R.string.web_tools_custom_headers),
                        value = config.headersText,
                        singleLine = false,
                        onChange = {
                            store.edit(settings.copy(customSearch = config.copy(headersText = it)))
                        },
                    )
                }
            }
        }
        WebToolsNote(stringResource(R.string.web_tools_custom_search_note))
    }
}

@Composable
private fun CustomFetchSection(store: WebToolsSettingsStore) {
    val settings = store.settings
    val config = settings.customFetch
    val credentials = store.credentials
    var advanced by rememberSaveable { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(if (advanced) 180f else 0f)

    Column {
        SmallTitle(stringResource(R.string.web_tools_group_custom_fetch))
        Card(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .padding(bottom = 12.dp),
        ) {
            OverlayDropdownPreference(
                title = stringResource(R.string.web_tools_http_method),
                items = WebHttpMethod.entries.map { it.name },
                selectedIndex = config.method.ordinal,
                onSelectedIndexChange = { index ->
                    WebHttpMethod.entries.getOrNull(index)?.let {
                        store.edit(settings.copy(customFetch = config.copy(method = it)))
                    }
                },
            )
            val matchingOrigin = io.github.mangi.nexo.data.provider.webSearchReadSharedOrigin(settings)
            val reuse = settings.customFetchSearchAccountOrigin != null
            io.github.mangi.nexo.ui.components.NexoSettingsSwitchPreference(title = "与自定义搜索共用 API Key",
                summary = "仅支持同一 HTTPS 地址来源及 Bearer 认证；连接变更后须重新绑定",
                checked = reuse, enabled = store.editable && (reuse || matchingOrigin != null),
                onCheckedChange = { value -> store.edit(settings.copy(customFetchSearchAccountOrigin =
                    if (value) matchingOrigin else null)) })
            WebToolsFieldColumn {
                WebToolsField(
                    label = stringResource(R.string.web_tools_endpoint_url),
                    value = config.url,
                    onChange = { store.edit(settings.copy(customFetch = config.copy(url = it.trim()))) },
                )
                WebToolsField(
                    label = stringResource(R.string.web_tools_api_key_optional),
                    value = credentials.customFetchApiKey,
                    secret = true,
                    onChange = { store.editCredentials(credentials.copy(customFetchApiKey = it.trim())) },
                )
            }
            BasicComponent(
                title = stringResource(R.string.web_tools_mapping_and_template),
                endActions = {
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = stringResource(
                            if (advanced) R.string.speech_collapse else R.string.speech_expand,
                        ),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        modifier = Modifier.rotate(chevronRotation),
                    )
                },
                onClick = { advanced = !advanced },
            )
            AnimatedVisibility(visible = advanced) {
                WebToolsFieldColumn {
                    if (config.method == WebHttpMethod.POST) {
                        WebToolsField(
                            label = stringResource(R.string.web_tools_body_template),
                            value = config.bodyTemplate,
                            singleLine = false,
                            onChange = {
                                store.edit(settings.copy(customFetch = config.copy(bodyTemplate = it)))
                            },
                        )
                    }
                    WebToolsField(
                        label = stringResource(R.string.web_tools_content_field),
                        value = config.contentField,
                        onChange = {
                            store.edit(settings.copy(customFetch = config.copy(contentField = it.trim())))
                        },
                    )
                    WebToolsField(
                        label = stringResource(R.string.web_tools_title_field),
                        value = config.titleField,
                        onChange = {
                            store.edit(settings.copy(customFetch = config.copy(titleField = it.trim())))
                        },
                    )
                    WebToolsField(
                        label = stringResource(R.string.web_tools_custom_headers),
                        value = config.headersText,
                        singleLine = false,
                        onChange = {
                            store.edit(settings.copy(customFetch = config.copy(headersText = it)))
                        },
                    )
                }
            }
        }
        WebToolsNote(stringResource(R.string.web_tools_custom_fetch_note))
    }
}

@Composable
private fun WebToolBackend.searchLabel(): String = when (this) {
    WebToolBackend.BUILTIN -> "DuckDuckGo"
    WebToolBackend.DEEPSEEK -> stringResource(R.string.web_tools_backend_deepseek)
    WebToolBackend.CUSTOM -> stringResource(R.string.web_tools_backend_custom)
}

@Composable
private fun WebToolBackend.fetchLabel(): String = stringResource(
    when (this) {
        WebToolBackend.BUILTIN -> R.string.web_tools_backend_builtin
        WebToolBackend.DEEPSEEK -> R.string.web_tools_backend_deepseek
        WebToolBackend.CUSTOM -> R.string.web_tools_backend_custom
    },
)

@Composable
private fun WebToolsNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.footnote2,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = modifier.padding(horizontal = 28.dp).padding(bottom = 12.dp),
    )
}

@Composable
private fun WebToolsLoadingState(failure: String?) {
    if (failure != null) {
        ListEmptyState(title = failure, icon = Icons.Rounded.ErrorOutline)
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 48.dp),
            contentAlignment = Alignment.Center,
        ) {
            InfiniteProgressIndicator(size = 24.dp)
        }
    }
}

@Composable
private fun WebToolsFieldColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
private fun WebToolsField(
    label: String,
    value: String,
    secret: Boolean = false,
    singleLine: Boolean = true,
    onChange: (String) -> Unit,
) {
    if (secret) return // Dedicated credentials are edited only in ServiceConnectionsScreen.
    var visible by rememberSaveable(label) { mutableStateOf(false) }
    TextField(
        value = value,
        onValueChange = onChange,
        label = label,
        singleLine = singleLine,
        maxLines = if (singleLine) 1 else Int.MAX_VALUE,
        modifier = Modifier.fillMaxWidth(),
        visualTransformation = if (secret && !visible) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = if (secret) {
            {
                IconButton(onClick = { visible = !visible }) {
                    Icon(
                        imageVector = if (visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                        contentDescription = stringResource(
                            if (visible) R.string.page_hide_bb0e7e else R.string.page_show_71b677,
                        ),
                    )
                }
            }
        } else {
            null
        },
    )
}

@Composable
internal fun WebToolsSaveBlock(store: WebToolsSettingsStore, showPendingState: Boolean = false) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (showPendingState) {
            Text(
                text = stringResource(if (store.hasUnsavedChanges) R.string.cloud_tools_pending else R.string.cloud_tools_no_pending),
                style = MiuixTheme.textStyles.footnote2,
                color = if (store.hasUnsavedChanges) StatusWarning else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        TextButton(
            text = stringResource(if (store.saving) R.string.speech_saving else R.string.speech_save),
            enabled = store.editable && store.hasUnsavedChanges,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.textButtonColorsPrimary(),
            onClick = store::save,
        )
        store.message?.let { message ->
            Text(
                text = message,
                style = MiuixTheme.textStyles.footnote2,
                color = if (store.messageIsError) StatusError else StatusSuccess,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}
