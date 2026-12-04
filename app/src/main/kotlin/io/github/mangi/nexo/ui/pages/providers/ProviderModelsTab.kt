@file:android.annotation.SuppressLint("LocalContextGetResourceValueCall")

package io.github.mangi.nexo.ui.pages.providers

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import io.github.mangi.nexo.NexoApp
import io.github.mangi.nexo.R
import io.github.mangi.nexo.agent.auth.ProviderAuthException
import io.github.mangi.nexo.agent.model.ContextBudgetPolicy
import io.github.mangi.nexo.data.model.Model
import io.github.mangi.nexo.data.model.isChatModel
import io.github.mangi.nexo.data.model.ModelReasoningCapabilities
import io.github.mangi.nexo.data.model.ProviderAuthModes
import io.github.mangi.nexo.data.model.GeminiProviderSetting
import io.github.mangi.nexo.data.provider.GeminiModelCapabilities
import io.github.mangi.nexo.data.model.ProviderSetting
import io.github.mangi.nexo.data.model.ReasoningEffort
import io.github.mangi.nexo.data.repository.ModelRepository
import io.github.mangi.nexo.data.model.ModelToolMode
import io.github.mangi.nexo.data.model.catalogAcceptsChat
import io.github.mangi.nexo.data.model.catalogCapabilities
import io.github.mangi.nexo.data.model.chatSelectionIssue
import io.github.mangi.nexo.data.model.modelCatalogSource
import io.github.mangi.nexo.data.repository.ModelHealthKey
import io.github.mangi.nexo.data.repository.ModelHealthRecord
import io.github.mangi.nexo.data.repository.ProviderConnectionHealthStore
import io.github.mangi.nexo.data.repository.ProviderConnectionProbe
import io.github.mangi.nexo.data.repository.connectionHealthFailure
import io.github.mangi.nexo.ui.model.healthIsStale
import io.github.mangi.nexo.ui.model.modelCatalogDetails
import io.github.mangi.nexo.ui.model.modelHealthLabel
import io.github.mangi.nexo.data.repository.RuntimeConfigRepository
import io.github.mangi.nexo.ui.components.NexoChoiceChip
import io.github.mangi.nexo.ui.components.NexoPreferenceGroupItem
import io.github.mangi.nexo.ui.components.MiuixDialogActions
import io.github.mangi.nexo.ui.components.StatusError
import io.github.mangi.nexo.ui.components.StatusSuccess
import io.github.zhh_lgtm.nexo.ui.foundation.ModelSearchQuery
import io.github.mangi.nexo.ui.model.formatCompactTokenCount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.FloatingToolbar
import top.yukonga.miuix.kmp.basic.FloatingToolbarDefaults
import top.yukonga.miuix.kmp.basic.Icon
import io.github.mangi.nexo.ui.components.NexoIconButton as IconButton
import io.github.mangi.nexo.ui.components.NexoInputField as InputField
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import io.github.mangi.nexo.ui.components.NexoSettingsSmallTitle as SmallTitle
import io.github.mangi.nexo.ui.components.ModelHealthIndicator
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import io.github.mangi.nexo.ui.components.NexoTextButton as TextButton
import io.github.mangi.nexo.ui.components.NexoTextField as TextField
import io.github.mangi.nexo.ui.components.NexoSettingsSwitchPreference as SwitchPreference
import io.github.mangi.nexo.ui.components.NexoOverlayDialog as OverlayDialog
import io.github.mangi.nexo.ui.components.NexoSettingsArrowPreference as ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val editableReasoningEfforts = listOf(
    ReasoningEffort.OFF,
    ReasoningEffort.MINIMAL,
    ReasoningEffort.LOW,
    ReasoningEffort.MEDIUM,
    ReasoningEffort.HIGH,
    ReasoningEffort.XHIGH,
    ReasoningEffort.MAX,
)

/**
 * 常见上下文窗口档位。取十进制整数：标称 262,144、1,048,576 的模型按 256K、1M 填写只会略早压缩，
 * 不会越过真实上限。
 */
internal val contextWindowPresets = listOf(128_000, 200_000, 256_000, 512_000, 1_000_000)
private val localContextWindowPresets = listOf(8_192, 16_384, 32_768, 65_536, 131_072)

private val modelDialogBodyMaxHeight = 520.dp
internal fun Modifier.providerDialogScrollableBody(chromeHeight: Dp = 112.dp): Modifier = layout { measurable, constraints ->
    // 从弹窗实际约束中为标题、间距和操作栏让出空间，避免横屏时底部按钮被内容挤出边界。
    val fallbackMaxHeight = modelDialogBodyMaxHeight.roundToPx()
    val reservedHeight = chromeHeight.roundToPx()
    val maxHeight = if (constraints.hasBoundedHeight) {
        (constraints.maxHeight - reservedHeight)
            .coerceAtLeast(1)
            .coerceAtMost(fallbackMaxHeight)
    } else {
        fallbackMaxHeight
    }
    val placeable = measurable.measure(
        constraints.copy(
            minHeight = constraints.minHeight.coerceAtMost(maxHeight),
            maxHeight = maxHeight,
        ),
    )
    layout(placeable.width, placeable.height) {
        placeable.place(0, 0)
    }
}

internal fun contextWindowInputError(
    value: String,
    errorMessage: String = "Context window must be a positive integer",
): String? {
    val normalized = value.trim()
    return if (normalized.isEmpty() || normalized.toIntOrNull()?.let { it > 0 } == true) {
        null
    } else {
        errorMessage
    }
}

internal fun filterProviderModels(models: List<Model>, query: String): List<Model> {
    val search = ModelSearchQuery(query)
    return models
        .sortedBy { it.sortOrder }
        .filter { model -> search.matches(model.displayName, model.modelId) }
}

@Composable
internal fun ProviderModelsTab(
    provider: ProviderSetting,
    visible: Boolean,
    scope: CoroutineScope,
    scrollBehavior: ScrollBehavior,
    contentSidePadding: Dp,
    externalProbingModelId: String? = null,
) {
    if (!visible) return
    val context = LocalContext.current
    val fetchScope = rememberCoroutineScope()
    val selectedModelId by remember { RuntimeConfigRepository.selectedModelIdFlow() }.collectAsState(initial = null)
    val modelHealth by ProviderConnectionHealthStore.modelRecords.collectAsState()
    var probingModelId by remember(provider.id) { mutableStateOf<String?>(null) }
    var isFetching by remember { mutableStateOf(false) }
    var isMutatingModel by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var editingModel by remember { mutableStateOf<Model?>(null) }
    var isCreatingModel by remember { mutableStateOf(false) }
    var editorError by remember { mutableStateOf<String?>(null) }
    var modelPendingDelete by remember { mutableStateOf<Model?>(null) }
    var selectionMode by remember(provider.id) { mutableStateOf(false) }
    // 退出多选时不清空已选集合：编辑栏和删除按钮还在退场动画里，清空会让数量闪成 0。
    // 下次进入多选会整体替换为当次长按的模型，旧集合不会带进新一轮选择。
    var selectedModelIds by remember(provider.id) { mutableStateOf(setOf<String>()) }
    var showBatchDeleteDialog by remember { mutableStateOf(false) }
    var modelSearchQuery by remember(provider.id) { mutableStateOf("") }
    var pendingImport by remember(provider.id) { mutableStateOf<RemoteModelImport?>(null) }
    val listState = rememberLazyListState()
    val normalizedModelSearchQuery = modelSearchQuery.trim()
    val filteredModels = remember(provider.models, modelSearchQuery) {
        filterProviderModels(provider.models, modelSearchQuery)
    }

    val selectionBackState = rememberNavigationEventState(NavigationEventInfo.None)
    NavigationBackHandler(
        state = selectionBackState,
        isBackEnabled = visible && selectionMode,
        onBackCompleted = {
            selectionMode = false
        },
    )

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                start = contentSidePadding,
                end = contentSidePadding,
            ),
            overscrollEffect = null,
        ) {
            item(key = "actions", contentType = "section") {
                AnimatedVisibility(
                    visible = !selectionMode,
                    // 卡片先淡出再收起高度，避免内容被压扁的观感；回来时先撑开再淡入。
                    enter = expandVertically(selectionMotion(), expandFrom = Alignment.Top) +
                        fadeIn(selectionFade(delayMillis = SelectionMotionMillis / 3)),
                    exit = shrinkVertically(selectionMotion(), shrinkTowards = Alignment.Top) +
                        fadeOut(selectionFade()),
                ) {
                    ProviderSection(title = stringResource(R.string.ui_model_management_183414)) {
                        ArrowPreference(
                            title = if (isFetching) context.getString(R.string.page_retrieving_a880c9)
                            else context.getString(R.string.page_automatically_pull_from_remote_f883d0),
                            summary = if (io.github.mangi.nexo.agent.cloud.OnlineMusicGeneration.catalog(provider) != null)
                                stringResource(R.string.provider_music_presets_summary)
                            else stringResource(R.string.provider_models_endpoint_summary, provider.baseUrl),
                            enabled = !isFetching && !isMutatingModel,
                            onClick = {
                                fetchScope.launch {
                                    isFetching = true
                                    message = null
                                    try {
                                        val catalog = ProviderConnectionProbe.testCatalog(context, provider).getOrElse { throwable ->
                                            message = context.getString(
                                                R.string.provider_error,
                                                connectionHealthFailure(throwable),
                                            )
                                            return@launch
                                        }
                                        if (ProviderAuthModes.isOAuth(provider.authMode)) {
                                            val sync = ModelRepository.syncRemoteCatalog(catalog)
                                            if (sync.applied) {
                                                RuntimeConfigRepository.syncToRemotePreferences(NexoApp.serviceInstance)
                                            }
                                            message = if (sync.applied) "已同步 ${sync.fetchedCount} 个远端模型"
                                            else "远端目录未返回可用模型，已保留现有模型"
                                            return@launch
                                        }
                                        val candidates = ModelRepository.newRemoteModels(provider.id, catalog.models)
                                        if (candidates.isNotEmpty()) {
                                            pendingImport = RemoteModelImport(catalog, candidates)
                                            return@launch
                                        }
                                        // 没有新模型时仍刷新已有条目的元数据；目录缺项不代表下线。
                                        val sync = ModelRepository.syncRemoteCatalog(catalog, emptySet())
                                        if (sync.applied) {
                                            RuntimeConfigRepository.syncToRemotePreferences(NexoApp.serviceInstance)
                                        }
                                        message = if (sync.applied) {
                                            context.getString(R.string.provider_models_up_to_date)
                                        } else {
                                            context.getString(R.string.page_the_remote_end_did_not_return_a_usable_conversation__781487)
                                        }
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (throwable: Throwable) {
                                        message = context.getString(
                                            R.string.provider_error,
                                            throwable.message ?: context.getString(R.string.provider_sync_failed),
                                        )
                                    } finally {
                                        isFetching = false
                                    }
                                }
                            },
                        )

                        if (io.github.mangi.nexo.data.provider.OfficialModelCatalog.missingBailianMediaModels(provider).isNotEmpty()) {
                            ArrowPreference(
                                title = stringResource(R.string.bailian_media_add_presets),
                                summary = stringResource(R.string.bailian_media_add_presets_summary),
                                enabled = !isFetching && !isMutatingModel,
                                onClick = {
                                    fetchScope.launch {
                                        isFetching = true
                                        message = null
                                        try {
                                            val count = ModelRepository.addBailianMediaPresets(provider.id)
                                            if (count > 0) RuntimeConfigRepository.syncToRemotePreferences(NexoApp.serviceInstance)
                                            message = context.getString(R.string.bailian_media_presets_added, count)
                                        } catch (cancelled: CancellationException) { throw cancelled }
                                        catch (_: Exception) { message = context.getString(R.string.provider_sync_failed) }
                                        finally { isFetching = false }
                                    }
                                },
                            )
                        }
                        ArrowPreference(
                            title = stringResource(R.string.ui_add_custom_model_a5ddc0),
                            summary = stringResource(R.string.ui_manually_fill_in_the_display_name_and_model_id_077a7b),
                            enabled = !isFetching && !isMutatingModel,
                            onClick = {
                                editorError = null
                                isCreatingModel = true
                                editingModel = Model(
                                    id = "",
                                    modelId = "",
                                    displayName = context.getString(R.string.page_custom_model_25be0f),
                                )
                            },
                        )
                        message?.let {
                            Text(
                                text = it,
                                style = MiuixTheme.textStyles.footnote2,
                                color = if (it.startsWith(context.getString(R.string.page_fail_3e3c80))) StatusError else StatusSuccess,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }

            item(key = "model_search", contentType = "search") {
                InputField(
                    query = modelSearchQuery,
                    onQueryChange = { modelSearchQuery = it },
                    onSearch = {},
                    expanded = false,
                    onExpandedChange = {},
                    label = stringResource(R.string.ui_search_model_df5586),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(top = 4.dp, bottom = 8.dp),
                )
            }

            val modelListTitle = if (normalizedModelSearchQuery.isBlank()) {
                context.getString(R.string.provider_model_list_count, provider.models.size)
            } else {
                context.getString(
                    R.string.provider_model_list_matches,
                    filteredModels.size,
                    provider.models.size,
                )
            }
            if (provider.models.isEmpty() || filteredModels.isEmpty()) {
                item(key = "models_empty", contentType = "empty") {
                    ProviderSection(
                        title = modelListTitle,
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (provider.models.isEmpty()) {
                                    context.getString(R.string.page_there_is_no_model_yet_please_pull_it_from_the_remote_ced865)
                                } else {
                                    context.getString(R.string.page_no_matching_model_found_ae7e96)
                                },
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                }
            } else {
                item(key = "models_title", contentType = "section_title") {
                    if (selectionMode) {
                        val visibleIds = filteredModels.mapTo(mutableSetOf()) { it.id }
                        val allVisibleSelected = visibleIds.isNotEmpty() && selectedModelIds.containsAll(visibleIds)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SmallTitle(
                                text = pluralStringResource(
                                    R.plurals.provider_models_selected,
                                    selectedModelIds.size,
                                    selectedModelIds.size,
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            SelectionHeaderAction(
                                text = stringResource(
                                    if (allVisibleSelected) R.string.page_select_none_ba20eb else R.string.page_select_all_3e44b2,
                                ),
                                color = MiuixTheme.colorScheme.primary,
                                enabled = !isFetching && !isMutatingModel && visibleIds.isNotEmpty(),
                                onClick = {
                                    selectedModelIds = if (allVisibleSelected) {
                                        selectedModelIds - visibleIds
                                    } else {
                                        selectedModelIds + visibleIds
                                    }
                                },
                            )
                        }
                    } else {
                        SmallTitle(modelListTitle)
                    }
                }
                itemsIndexed(
                    items = filteredModels,
                    key = { _, model -> "model:${model.id}" },
                    contentType = { _, _ -> "model" },
                ) { index, model ->
                    NexoPreferenceGroupItem(
                        isFirst = index == 0,
                        isLast = index == filteredModels.lastIndex,
                    ) {
                        val issue = provider.chatSelectionIssue(model)
                        val health = modelHealth[ModelHealthKey(provider.id, model.id)]?.takeIf { it.wireModelId == model.modelId }
                        ModelListItem(
                            model = model,
                            health = health,
                            issue = issue,
                            probing = probingModelId == model.id || externalProbingModelId == model.id,
                            onProbe = if (issue == null && probingModelId == null && externalProbingModelId == null && !isFetching && !isMutatingModel) {
                                {
                                    if (probingModelId == null) {
                                        probingModelId = model.id
                                        fetchScope.launch {
                                            try { ProviderConnectionProbe.test(context, provider, model) }
                                            finally { probingModelId = null }
                                        }
                                    }
                                }
                            } else null,
                            enabled = !isFetching && !isMutatingModel,
                            isSelected = model.id == selectedModelId,
                            selectionMode = selectionMode,
                            checked = model.id in selectedModelIds,
                            onToggleChecked = {
                                selectedModelIds = if (model.id in selectedModelIds) {
                                    selectedModelIds - model.id
                                } else {
                                    selectedModelIds + model.id
                                }
                            },
                            onEnterSelection = {
                                selectionMode = true
                                selectedModelIds = setOf(model.id)
                            },
                            onEdit = {
                                editorError = null
                                isCreatingModel = false
                                editingModel = model
                            },
                            onSetCurrent = {
                                scope.launch {
                                    try {
                                        if (issue == null) {
                                            RuntimeConfigRepository.setSelectedModelId(model.id)
                                            RuntimeConfigRepository.syncToRemotePreferences(NexoApp.serviceInstance)
                                        } else {
                                            editorError = null
                                            isCreatingModel = false
                                            editingModel = model
                                        }
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (failure: ProviderAuthException) {
                                        message = context.getString(
                                            R.string.provider_error,
                                            failure.message ?: context.getString(R.string.state_ui_model_switching_failed_please_try_again_later_4af439),
                                        )
                                    } catch (_: Exception) {
                                        message = context.getString(
                                            R.string.provider_error,
                                            context.getString(R.string.state_ui_model_switching_failed_please_try_again_later_4af439),
                                        )
                                    }
                                }
                            },
                        )
                    }
                }
                item(key = "models_section_gap", contentType = "spacer") {
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }

            item(key = "bottom_spacer", contentType = "spacer") {
                // 多选操作栏悬浮在底部时，预留高度避免遮挡最后一个列表项；其余情况与大圆角屏幕下沿保持间距
                Spacer(
                    modifier = Modifier
                        .height(if (selectionMode) 88.dp else 24.dp)
                        .navigationBarsPadding(),
                )
            }
        }

        AnimatedVisibility(
            visible = selectionMode,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(selectionMotion()) { it } + fadeIn(selectionFade()),
            exit = slideOutVertically(selectionMotion()) { it } + fadeOut(selectionFade()),
        ) {
            ModelDeleteBar(
                selectedCount = selectedModelIds.size,
                enabled = !isFetching && !isMutatingModel,
                onCancel = { selectionMode = false },
                onDelete = { showBatchDeleteDialog = true },
            )
        }
    }

    editingModel?.let { model ->
        ModelEditDialog(
            nativeGemini = provider is GeminiProviderSetting,
            openAiImages = io.github.mangi.nexo.agent.cloud.OnlineImageGeneration.api(provider) ==
                io.github.mangi.nexo.agent.cloud.OnlineImageGeneration.Api.OPENAI,
            localService = isLocalModelServiceUrl(provider.baseUrl),
            model = model,
            isNew = isCreatingModel,
            isSaving = isMutatingModel,
            error = editorError,
            onDismiss = {
                if (!isMutatingModel) editingModel = null
            },
            onSubmit = { updated ->
                if (isMutatingModel) return@ModelEditDialog
                scope.launch {
                    isMutatingModel = true
                    editorError = null
                    try {
                        val saved = io.github.mangi.nexo.agent.control.NexoSettingsControlPlane.get(context).saveModel(provider.id, updated)
                        RuntimeConfigRepository.syncToRemotePreferences(NexoApp.serviceInstance)
                        val created = isCreatingModel
                        if (created && provider.chatSelectionIssue(saved) == null) {
                            RuntimeConfigRepository.setSelectedModelId(saved.id)
                        }
                        editingModel = null
                        isCreatingModel = false
                        message = context.getString(R.string.provider_model_saved, saved.displayName)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (throwable: Throwable) {
                        editorError = throwable.message ?: context.getString(R.string.page_save_failed_40525a)
                    } finally {
                        isMutatingModel = false
                    }
                }
            },
            onDelete = if (isCreatingModel) null else {
                {
                    modelPendingDelete = model
                    editingModel = null
                }
            },
        )
    }

    modelPendingDelete?.let { model ->
        OverlayDialog(
            show = true,
            title = stringResource(R.string.ui_delete_model_cf24da),
            summary = stringResource(R.string.provider_model_delete_summary, model.displayName),
            onDismissRequest = { if (!isMutatingModel) modelPendingDelete = null },
        ) {
            MiuixDialogActions(
                confirmText = if (isMutatingModel) context.getString(R.string.page_deleting_6f941d) else context.getString(R.string.page_delete_3755f5),
                cancelEnabled = !isMutatingModel,
                confirmEnabled = !isMutatingModel,
                destructive = true,
                onCancel = { modelPendingDelete = null },
                onConfirm = {
                    scope.launch {
                        isMutatingModel = true
                        try {
                            ModelRepository.deleteModel(provider.id, model.id)
                            RuntimeConfigRepository.syncToRemotePreferences(NexoApp.serviceInstance)
                            message = context.getString(R.string.provider_model_deleted, model.displayName)
                            modelPendingDelete = null
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (throwable: Throwable) {
                            message = context.getString(
                                R.string.provider_error,
                                throwable.message ?: context.getString(R.string.provider_delete_failed),
                            )
                            modelPendingDelete = null
                        } finally {
                            isMutatingModel = false
                        }
                    }
                },
            )
        }
    }

    if (showBatchDeleteDialog) {
        OverlayDialog(
            show = true,
            title = stringResource(R.string.ui_delete_model_cf24da),
            summary = pluralStringResource(
                R.plurals.provider_selected_delete_summary,
                selectedModelIds.size,
                selectedModelIds.size,
            ),
            onDismissRequest = { if (!isMutatingModel) showBatchDeleteDialog = false },
        ) {
            MiuixDialogActions(
                confirmText = if (isMutatingModel) context.getString(R.string.page_deleting_6f941d) else context.getString(R.string.page_delete_3755f5),
                cancelEnabled = !isMutatingModel,
                confirmEnabled = !isMutatingModel,
                destructive = true,
                onCancel = { showBatchDeleteDialog = false },
                onConfirm = {
                    scope.launch {
                        val deletedCount = selectedModelIds.size
                        isMutatingModel = true
                        try {
                            ModelRepository.deleteModels(provider.id, selectedModelIds)
                            RuntimeConfigRepository.syncToRemotePreferences(NexoApp.serviceInstance)
                            message = context.resources.getQuantityString(
                                R.plurals.provider_models_deleted,
                                deletedCount,
                                deletedCount,
                            )
                            showBatchDeleteDialog = false
                            selectionMode = false
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (throwable: Throwable) {
                            message = context.getString(
                                R.string.provider_error,
                                throwable.message ?: context.getString(R.string.provider_delete_failed),
                            )
                            showBatchDeleteDialog = false
                        } finally {
                            isMutatingModel = false
                        }
                    }
                },
            )
        }
    }

    RemoteModelImportSheet(
        pending = pendingImport,
        onDismissRequest = { pendingImport = null },
        onConfirm = { pending, adopted ->
            pendingImport = null
            scope.launch {
                isMutatingModel = true
                try {
                    val sync = ModelRepository.syncRemoteCatalog(pending.catalog, adopted)
                    if (sync.applied) {
                        RuntimeConfigRepository.syncToRemotePreferences(NexoApp.serviceInstance)
                    }
                    message = when {
                        !sync.applied -> context.getString(R.string.page_the_remote_end_did_not_return_a_usable_conversation__781487)
                        adopted.isEmpty() -> context.getString(R.string.provider_models_up_to_date)
                        else -> context.resources.getQuantityString(
                            R.plurals.provider_models_added,
                            sync.addedCount,
                            sync.addedCount,
                        )
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (throwable: Throwable) {
                    message = context.getString(
                        R.string.provider_error,
                        throwable.message ?: context.getString(R.string.provider_sync_failed),
                    )
                } finally {
                    isMutatingModel = false
                }
            }
        },
    )
}

/** 进出多选的统一节奏：强调型减速曲线，起步干脆、收尾柔和，几处动画共用同一时长。 */
private const val SelectionMotionMillis = 360
private val SelectionEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

private fun <T> selectionMotion() = tween<T>(SelectionMotionMillis, easing = SelectionEasing)

private fun selectionFade(delayMillis: Int = 0) =
    tween<Float>(SelectionMotionMillis / 2, delayMillis = delayMillis, easing = LinearEasing)

@Composable
private fun SelectionHeaderAction(
    text: String,
    color: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.subtitle,
        color = if (enabled) color else MiuixTheme.colorScheme.disabledOnSecondaryVariant,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    )
}

/** 多选模式底部使用 Miuix 原生 FloatingToolbar 居中悬浮，避开手机屏幕底部大圆角裁切区。 */
@Composable
private fun ModelDeleteBar(
    selectedCount: Int,
    enabled: Boolean,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val active = enabled && selectedCount > 0
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomPadding = if (navBarBottom > 0.dp) 20.dp + navBarBottom else 28.dp
    FloatingToolbar(
        outSidePadding = PaddingValues(
            start = 24.dp,
            top = 8.dp,
            end = 24.dp,
            bottom = bottomPadding,
        ),
        showDivider = true,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                text = stringResource(R.string.action_cancel),
                onClick = onCancel,
                cornerRadius = FloatingToolbarDefaults.CornerRadius,
                minHeight = 38.dp,
                insideMargin = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            )
            TextButton(
                text = if (selectedCount > 0) {
                    pluralStringResource(R.plurals.provider_delete_models_action, selectedCount, selectedCount)
                } else {
                    stringResource(R.string.page_delete_3755f5)
                },
                enabled = active,
                onClick = onDelete,
                cornerRadius = FloatingToolbarDefaults.CornerRadius,
                minHeight = 38.dp,
                insideMargin = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                colors = ButtonDefaults.textButtonColorsPrimary(
                    color = MiuixTheme.colorScheme.error,
                    textColor = MiuixTheme.colorScheme.onError,
                ),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ModelListItem(
    model: Model,
    health: ModelHealthRecord?,
    issue: String?,
    probing: Boolean,
    onProbe: (() -> Unit)?,
    enabled: Boolean,
    isSelected: Boolean,
    selectionMode: Boolean,
    checked: Boolean,
    onToggleChecked: () -> Unit,
    onEnterSelection: () -> Unit,
    onEdit: () -> Unit,
    onSetCurrent: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val freshHealth = health?.takeIf { it.wireModelId == model.modelId && !healthIsStale(it.checkedAt) }
    val errorSummary = issue ?: freshHealth?.takeIf { !it.verified }?.message
    Row(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                enabled = enabled,
                onClick = if (selectionMode) onToggleChecked else onSetCurrent,
                onLongClick = {
                    if (selectionMode) onToggleChecked() else onEnterSelection()
                },
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModelHealthIndicator(
                    modelId = model.modelId,
                    health = health,
                    probing = probing,
                    showUnchecked = true,
                )
                Text(
                    text = model.displayName,
                    modifier = Modifier.weight(1f),
                    fontSize = MiuixTheme.textStyles.headline1.fontSize,
                    fontWeight = FontWeight.Medium,
                    color = if (isSelected && !selectionMode) {
                        MiuixTheme.colorScheme.primary
                    } else {
                        MiuixTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = model.modelId,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            errorSummary?.let { err ->
                Text(
                    text = err,
                    style = MiuixTheme.textStyles.footnote2,
                    color = StatusError,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(top = 3.dp),
            ) {
                capabilityTags(model).forEach { tag ->
                    TagChip(text = tag)
                }
                if (isSelected) {
                    TagChip(text = stringResource(R.string.ui_current_25e74d), tone = TagChipTone.Emphasized)
                }
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        if (selectionMode) {
            Checkbox(
                state = if (checked) ToggleableState.On else ToggleableState.Off,
                onClick = onToggleChecked,
                enabled = enabled,
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (onProbe != null || probing) {
                    TextButton(
                        text = if (probing) "检测中" else "测通",
                        onClick = { onProbe?.invoke() },
                        enabled = onProbe != null && !probing,
                        minHeight = 32.dp,
                        minWidth = 0.dp,
                        insideMargin = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                IconButton(onClick = onEdit, enabled = enabled) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = stringResource(R.string.ui_edit_model_parameters_ba4864),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelEditDialog(
    nativeGemini: Boolean,
    openAiImages: Boolean,
    localService: Boolean,
    model: Model,
    isNew: Boolean,
    isSaving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSubmit: (Model) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val context = LocalContext.current
    var selectedTab by rememberSaveable(model.id, isNew) { mutableIntStateOf(0) }
    val configurationScrollState = rememberScrollState()
    val capabilitiesScrollState = rememberScrollState()
    var displayName by remember(model.id, isNew) { mutableStateOf(model.displayName) }
    var modelId by remember(model.id, isNew) { mutableStateOf(model.modelId) }
    var contextWindowOverrideText by remember(model.id, isNew) {
        mutableStateOf(model.contextWindowOverride?.toString().orEmpty())
    }
    var reasoningOverrideActive by remember(model.id, isNew) {
        mutableStateOf(
            model.reasoningOverride != null || model.reasoningCapabilitiesOverride != null
        )
    }
    var reasoningEnabled by remember(model.id, isNew) {
        mutableStateOf(model.supportsReasoning)
    }
    var toolsSupported by remember(model.id, isNew) { mutableStateOf(model.toolCall) }
    var visionSupported by remember(model.id, isNew) { mutableStateOf(model.attachment) }
    var imageOutput by remember(model.id, isNew) {
        mutableStateOf(model.outputModalities.any { it.equals(Model.IMAGE_MODALITY, ignoreCase = true) })
    }
    var imageEditing by remember(model.id, isNew) {
        mutableStateOf(io.github.mangi.nexo.agent.cloud.OnlineImageGeneration.supportsOpenAiEdit(model))
    }
    var textOutput by remember(model.id, isNew) { mutableStateOf(model.isChatModel()) }
    var selectedReasoningEfforts by remember(model.id, isNew) {
        mutableStateOf(
            model.effectiveReasoningCapabilities
                ?.selectableEfforts
                ?.toSet()
                .orEmpty() + ReasoningEffort.DEFAULT
        )
    }
    val contextError = contextWindowInputError(contextWindowOverrideText)
    val contextValue = contextWindowOverrideText.trim().toIntOrNull()
    val draftOutputModalities = if (!imageOutput && model.outputModalities.none { it.equals(Model.IMAGE_MODALITY, true) }) {
        model.outputModalities
    } else imageOutputModalities(model.outputModalities, imageOutput, textOutput)
    val draft = model.copy(
        modelId = modelId.trim(),
        contextWindowOverride = contextValue,
        outputModalities = draftOutputModalities,
        toolCall = toolsSupported,
        tryUnknownCapabilities = model.tryUnknownCapabilities || isNew,
    )
    val geminiCapabilities = if (nativeGemini) GeminiModelCapabilities.requestReasoningCapabilities(modelId) else null
    val availableContextPresets = if (localService) localContextWindowPresets else contextWindowPresets

    fun resetAutomaticReasoning() {
        reasoningOverrideActive = false
        reasoningEnabled = model.reasoning == true
        selectedReasoningEfforts = model.reasoningCapabilities
            ?.selectableEfforts
            ?.toSet()
            .orEmpty() + ReasoningEffort.DEFAULT
    }

    fun updated(): Model = model.copy(
        displayName = displayName.trim(),
        modelId = modelId.trim(),
        contextWindowOverride = contextValue,
        reasoningOverride = reasoningEnabled.takeIf { reasoningOverrideActive && geminiCapabilities == null },
        reasoningCapabilitiesOverride = if (reasoningOverrideActive && reasoningEnabled && geminiCapabilities == null) {
            val canDisable = ReasoningEffort.OFF in selectedReasoningEfforts
            (model.effectiveReasoningCapabilities ?: ModelReasoningCapabilities()).copy(
                supportedEfforts = editableReasoningEfforts.filter { effort ->
                    effort != ReasoningEffort.OFF && effort in selectedReasoningEfforts
                },
                defaultEffort = model.effectiveReasoningCapabilities
                    ?.defaultEffort
                    ?.takeIf { it in selectedReasoningEfforts },
                defaultEnabled = true,
                mandatory = !canDisable,
                canDisable = canDisable,
            )
        } else {
            null
        },
        toolCall = toolsSupported,
        attachment = visionSupported,
        supportsImageEditing = if (openAiImages) imageOutput && imageEditing else model.supportsImageEditing,
        outputModalities = draftOutputModalities,
    )

    OverlayDialog(
        show = true,
        title = if (isNew) context.getString(R.string.page_add_model_532a64) else context.getString(R.string.page_edit_model_29e31e),
        onDismissRequest = { if (!isSaving) onDismiss() },
    ) {
        Column {
            io.github.mangi.nexo.ui.components.NexoSettingsTabs(
                tabs = listOf(
                    stringResource(R.string.page_configuration_d7d7ce),
                    stringResource(R.string.settings_tab_capabilities),
                ),
                selectedTab = selectedTab,
                onTabSelected = { selectedTab = it },
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .providerDialogScrollableBody(chromeHeight = 168.dp)
                    .scrollEndHaptic()
                    .verticalScroll(if (selectedTab == 0) configurationScrollState else capabilitiesScrollState),
            ) {
                if (selectedTab == 0) {
                    TextField(
                        value = displayName,
                        onValueChange = { displayName = it },
                        label = stringResource(R.string.ui_display_name_ed16be),
                        singleLine = true,
                        enabled = !isSaving,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    TextField(
                        value = modelId,
                        onValueChange = { modelId = it },
                        label = "Model ID",
                        singleLine = true,
                        enabled = !isSaving,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Ascii,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    TextField(
                        value = contextWindowOverrideText,
                        onValueChange = { contextWindowOverrideText = it },
                        label = "上下文覆盖（Token，可留空）",
                        singleLine = true,
                        enabled = !isSaving,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 10.dp),
                    ) {
                        availableContextPresets.forEach { preset ->
                            NexoChoiceChip(
                                text = formatCompactTokenCount(preset),
                                selected = contextValue == preset,
                                onClick = { contextWindowOverrideText = preset.toString() },
                                enabled = !isSaving,
                            )
                        }
                    }
                    Text(
                        text = if (contextError != null) {
                            stringResource(R.string.provider_context_window_invalid)
                        } else {
                            modelContextWindowSummary(draft)
                        },
                        style = MiuixTheme.textStyles.footnote2,
                        color = if (contextError != null) {
                            StatusError
                        } else {
                            MiuixTheme.colorScheme.onSurfaceVariantSummary
                        },
                        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                    )
                    if (localService) {
                        Text(
                            text = "本地小模型常见上下文为 8K–32K；手动覆盖请按模型的实际能力填写。",
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(start = 4.dp, top = 6.dp),
                        )
                    }
                }
                if (selectedTab == 1) {
                    // 弹窗内不再套卡片：卡片与弹窗同色看不出边界，内边距只会让这一段错开左缘。
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = !isSaving && geminiCapabilities == null) {
                                reasoningOverrideActive = true
                                reasoningEnabled = !reasoningEnabled
                            }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (geminiCapabilities != null && !geminiCapabilities.mandatory) "思考档位使用 Default"
                                    else stringResource(R.string.ui_support_thinking_5b9e4c),
                                style = MiuixTheme.textStyles.body1,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (geminiCapabilities != null) {
                                    if (geminiCapabilities.mandatory) "该模型必须思考，不支持 Off；Default 使用模型默认档位。"
                                    else "尚未确认该模型的思考档位；仅使用 Default，不发送自定义思考档位。"
                                } else if (reasoningOverrideActive) {
                                    stringResource(R.string.page_covered_model_automatic_capabilities_3fa7d4)
                                } else {
                                    stringResource(
                                        if (model.reasoning == true) {
                                            R.string.provider_auto_reasoning_detected
                                        } else {
                                            R.string.provider_auto_reasoning_unknown
                                        },
                                    )
                                },
                                style = MiuixTheme.textStyles.footnote2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = geminiCapabilities != null || reasoningEnabled,
                            onCheckedChange = { enabled ->
                                reasoningOverrideActive = true
                                reasoningEnabled = enabled
                            },
                            enabled = !isSaving && geminiCapabilities == null,
                        )
                    }
                    if (geminiCapabilities != null || reasoningEnabled) {
                        // Default 始终可用（交给模型或 Provider 决定），不作为可选项展示。
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 10.dp),
                        ) {
                            (geminiCapabilities?.supportedEfforts ?: editableReasoningEfforts).forEach { effort ->
                                val checked = geminiCapabilities != null || effort in selectedReasoningEfforts
                                NexoChoiceChip(
                                    text = effort.displayName,
                                    selected = checked,
                                    onClick = {
                                        reasoningOverrideActive = true
                                        selectedReasoningEfforts = if (checked) {
                                            selectedReasoningEfforts - effort
                                        } else {
                                            selectedReasoningEfforts + effort
                                        }
                                    },
                                    enabled = !isSaving && geminiCapabilities == null,
                                )
                            }
                        }
                    }
                    SwitchPreference(
                        title = "工具调用",
                        summary = when (draft.toolMode) {
                            ModelToolMode.SUPPORTED -> "已声明支持或手动开启"
                            ModelToolMode.AUTO_TRY -> "未确认支持，运行时会自动尝试；可关闭"
                            ModelToolMode.DISABLED -> "已关闭，不会向模型发送工具定义"
                            ModelToolMode.UNKNOWN -> "未声明支持，不会向模型发送工具定义"
                        },
                        checked = draft.supportsTools,
                        onCheckedChange = { toolsSupported = it },
                        enabled = !isSaving,
                    )
                    SwitchPreference(
                        title = "图片输入",
                        summary = "模型是否接受图片内容",
                        checked = visionSupported == true,
                        onCheckedChange = { visionSupported = it },
                        enabled = !isSaving,
                    )
                    SwitchPreference(
                        title = "图片输出",
                        summary = "用于文生图；自定义供应商须提供 OpenAI Images 接口",
                        checked = imageOutput,
                        onCheckedChange = { imageOutput = it },
                        enabled = !isSaving,
                    )
                    if (imageOutput && openAiImages) {
                        SwitchPreference(
                            title = "图片编辑接口",
                            summary = "仅当此模型支持 /images/edits 时开启；与对话的图片输入无关",
                            checked = imageEditing,
                            onCheckedChange = { imageEditing = it },
                            enabled = !isSaving,
                        )
                    }
                    if (imageOutput) {
                        SwitchPreference(
                            title = "文本输出",
                            summary = "开启后也可作为聊天模型使用",
                            checked = textOutput,
                            onCheckedChange = { textOutput = it },
                            enabled = !isSaving,
                        )
                    }
                    Text(
                        text = if (nativeGemini) "Gemini 原生连接只发送已确认支持的思考档位。"
                            else stringResource(R.string.ui_only_check_the_ranges_actually_supported_by_the_mode_2c343d),
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                    )
                }
                error?.let { message ->
                    Text(
                        text = message,
                        style = MiuixTheme.textStyles.footnote2,
                        color = StatusError,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                if (reasoningOverrideActive || onDelete != null) {
                    // 文字链接保持轻量外观，但点击区扩展到 40dp 高，避免在弹窗底部误触。
                    Row(
                        modifier = Modifier.padding(top = 4.dp).offset(x = (-4).dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (selectedTab == 1 && reasoningOverrideActive) {
                            Text(
                                text = stringResource(R.string.ui_restore_automatic_8d4e1e),
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(
                                        enabled = !isSaving,
                                        onClick = ::resetAutomaticReasoning,
                                    )
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                            )
                        }
                        onDelete?.let { delete ->
                            Text(
                                text = stringResource(R.string.ui_delete_model_cf24da),
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.error,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(enabled = !isSaving, onClick = delete)
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }
        }
        MiuixDialogActions(
            confirmText = if (isSaving) context.getString(R.string.page_saving_d70d42) else context.getString(R.string.page_save_fadf24),
            confirmEnabled = !isSaving &&
                displayName.isNotBlank() &&
                modelId.isNotBlank() &&
                contextError == null,
            cancelEnabled = !isSaving,
            onCancel = onDismiss,
            onConfirm = { onSubmit(updated()) },
            modifier = Modifier.padding(top = 16.dp),
        )
    }
}

internal fun modelContextWindowSummary(model: Model): String {
    val upstream = model.upstreamContextWindow
    val limit = upstream?.let { "目录上限：${formatCompactTokenCount(it)} Token" } ?: "目录未提供上限"
    val effective = model.effectiveContextWindow
    val usage = when {
        effective != null && model.contextWindowOverride?.let { it > 0 } == true ->
            "覆盖生效值：${formatCompactTokenCount(effective)} Token"
        effective != null -> "自动使用：${formatCompactTokenCount(effective)} Token"
        model.catalogAcceptsChat() -> "自动压缩按 ${formatCompactTokenCount(ContextBudgetPolicy.UNKNOWN_WINDOW_FALLBACK_TOKENS)} Token 估算（非模型上限）"
        else -> "无自动对话预算"
    }
    return "$limit · $usage"
}

@Composable
private fun capabilityTags(model: Model): List<String> {
    val context = LocalContext.current
    return buildList {
        add(
            model.effectiveContextWindow?.let { contextWindow ->
                stringResource(
                    R.string.provider_context_tag,
                    formatCompactTokenCount(contextWindow),
                )
            } ?: context.getString(R.string.page_context_unknown_b6ae7b),
        )
        if (model.supportsReasoning) add(context.getString(R.string.page_support_thinking_5b9e4c))
        if (model.supportsTools) add("工具")
        if (model.attachment == true) add("视觉")
        if (model.outputModalities.any { it.equals(Model.IMAGE_MODALITY, ignoreCase = true) }) add("生图")
    }
}
