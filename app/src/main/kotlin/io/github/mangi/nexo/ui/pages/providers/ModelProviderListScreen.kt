package io.github.mangi.nexo.ui.pages.providers

import io.github.mangi.nexo.data.model.usesEmbeddedMagpie
import io.github.mangi.nexo.data.model.usesMagpieGateway

import io.github.mangi.nexo.ui.navigation.EntryBackHandler
import io.github.mangi.nexo.application.metrics.RunMetricsActions
import android.content.SharedPreferences
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.NexoApp
import io.github.mangi.nexo.R
import io.github.zhh_lgtm.nexo.ui.providers.ProviderListRow
import io.github.zhh_lgtm.nexo.ui.providers.ProviderListStatusTone
import io.github.zhh_lgtm.nexo.metrics.AgentCandidateReliability
import io.github.zhh_lgtm.nexo.metrics.AgentCandidateReliabilityKey
import io.github.zhh_lgtm.nexo.metrics.AgentCandidateReliabilityStats
import io.github.mangi.nexo.config.Prefs
import io.github.mangi.nexo.data.model.Model
import io.github.mangi.nexo.data.model.ModelCandidateBinding
import io.github.mangi.nexo.data.model.ModelCandidateSettings
import io.github.mangi.nexo.data.model.ReasoningEffort
import io.github.mangi.nexo.data.model.EntryTextModelRole
import io.github.mangi.nexo.data.model.ModelRoleBinding
import io.github.mangi.nexo.data.model.ModelRoleSettings
import io.github.mangi.nexo.data.model.ProviderAuthModes
import io.github.mangi.nexo.data.model.ProviderSetting
import io.github.mangi.nexo.data.model.ProviderSourceTypes
import io.github.mangi.nexo.data.model.catalogCapabilities
import io.github.mangi.nexo.ui.model.modelCatalogDetails
import io.github.mangi.nexo.data.model.modelCatalogSource
import io.github.mangi.nexo.ui.model.modelHealthLabel
import io.github.mangi.nexo.data.repository.ModelHealthKey
import io.github.mangi.nexo.data.model.isChatModel
import io.github.mangi.nexo.data.model.hasUsableConnection
import io.github.mangi.nexo.data.model.typeLabel
import io.github.mangi.nexo.data.repository.ProviderRepository
import io.github.mangi.nexo.data.repository.ProviderCredentialRepository
import io.github.mangi.nexo.data.repository.ProviderConnectionHealthStore
import io.github.mangi.nexo.data.repository.ProviderConnectionProbe
import io.github.mangi.nexo.data.repository.providerModelProbeTargets
import io.github.mangi.nexo.ui.asProviderSettingsLoadState
import io.github.mangi.nexo.data.repository.ProviderHealthRecord
import io.github.mangi.nexo.data.repository.ProviderHealthState
import io.github.mangi.nexo.data.repository.RuntimeConfigRepository
import io.github.mangi.nexo.ui.components.MiuixDialogActions
import io.github.mangi.nexo.ui.components.MiuixScaffoldPage
import io.github.mangi.nexo.ui.components.NexoCompactAction
import io.github.mangi.nexo.ui.components.NexoSettingsTabs
import io.github.mangi.nexo.ui.components.NexoSettingsSurface
import io.github.mangi.nexo.ui.components.ModelBrandMark
import io.github.mangi.nexo.ui.components.PreferenceIcon
import io.github.mangi.nexo.ui.components.NexoIconTile
import io.github.mangi.nexo.ui.components.NexoIconTone
import io.github.mangi.nexo.ui.components.NexoStatusPill
import io.github.mangi.nexo.ui.components.NexoStatusTone
import io.github.mangi.nexo.ui.components.NexoSculptedIcon
import io.github.mangi.nexo.ui.components.nexoCardSurface
import io.github.mangi.nexo.ui.components.nexoPressScale
import io.github.mangi.nexo.ui.components.nexoControlSurface
import io.github.mangi.nexo.ui.navigation.AppRoute
import io.github.mangi.nexo.ui.navigation.NewProviderType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.BasicComponent
import io.github.mangi.nexo.ui.components.NexoSettingsCard as Card
import top.yukonga.miuix.kmp.basic.Icon
import io.github.mangi.nexo.ui.components.NexoInputField as InputField
import io.github.mangi.nexo.ui.components.NexoSettingsSmallTitle as SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleSurface
import io.github.mangi.nexo.ui.components.NexoOverlayDialog as OverlayDialog
import io.github.mangi.nexo.ui.components.NexoSettingsArrowPreference as ArrowPreference
import io.github.mangi.nexo.ui.components.NexoSettingsSwitchPreference as SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ModelProviderListScreen(
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current.applicationContext
    val catalog by remember { ProviderRepository.settingsCatalog() }.collectAsState()
    val providerLoadState = catalog.asProviderSettingsLoadState()
    val providers = (providerLoadState as? io.github.mangi.nexo.ui.ProviderSettingsLoadState.Loaded)?.providers.orEmpty()
    val connectionHealth by ProviderConnectionHealthStore.records.collectAsState()
    val modelHealth by ProviderConnectionHealthStore.modelRecords.collectAsState()
    LaunchedEffect(context) {
        withContext(Dispatchers.IO) { ProviderConnectionHealthStore.observe(context) }
    }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val pageTab = selectedTab.coerceIn(0, 2)
    var candidateSettings by remember { mutableStateOf(ModelCandidateSettings()) }
    var modelRoleSettings by remember { mutableStateOf(ModelRoleSettings()) }
    var candidateReliability by remember {
        mutableStateOf(emptyMap<AgentCandidateReliabilityKey, AgentCandidateReliabilityStats>())
    }
    LaunchedEffect(Unit) {
        RuntimeConfigRepository.modelCandidateSettingsFlow().collect { candidateSettings = it }
    }
    LaunchedEffect(pageTab) {
        if (pageTab != 1) return@LaunchedEffect
        RuntimeConfigRepository.modelRoleSettingsFlow().collect { modelRoleSettings = it }
    }
    LaunchedEffect(context, pageTab) {
        if (pageTab != 1) return@LaunchedEffect
        RunMetricsActions.queries(context).candidateReliability().collect { candidateReliability = it }
    }
    val providerCredentialState by produceState<Map<String, Boolean>>(emptyMap(), catalog) {
        value = catalog?.getOrNull()?.checkConfiguration { configured ->
            configured.associate { provider -> provider.id to provider.hasUsableCredentials() }
        }.orEmpty()
    }
    var searchQuery by remember { mutableStateOf("") }
    var showCandidateModels by rememberSaveable { mutableStateOf(false) }
    val mediaSettings by remember { io.github.mangi.nexo.data.repository.CloudToolsSettingsRepository.settingsFlow() }
        .collectAsState(initial = null)
    var providerToDelete by remember { mutableStateOf<ProviderSetting?>(null) }
    var batchProbeJob by remember { mutableStateOf<Job?>(null) }
    var batchProbeProgress by remember { mutableIntStateOf(0) }
    var batchProbeTotal by remember { mutableIntStateOf(0) }
    var candidatePickerOpen by remember { mutableStateOf(false) }
    var savingOrder by remember { mutableStateOf(false) }
    fun saveOrder(order: List<ModelCandidateBinding>) {
        if (savingOrder) return
        savingOrder = true
        scope.launch {
            try {
                RuntimeConfigRepository.setModelCandidateSettings(ModelCandidateSettings(candidates = order, globalOrder = true))
                candidateSettings = RuntimeConfigRepository.modelCandidateSettings()
                withContext(Dispatchers.IO) { RuntimeConfigRepository.syncToRemotePreferences(NexoApp.serviceInstance) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Toast.makeText(context, "模型顺序未保存，请重试", Toast.LENGTH_LONG).show()
            } finally {
                savingOrder = false
            }
        }
    }
    var rolePickerTarget by remember { mutableStateOf<ModelRolePickerTarget?>(null) }
    suspend fun saveRoleSettings(save: suspend () -> Unit) {
        try {
            save()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Toast.makeText(context, failure.message ?: "处理模型未保存，请重新选择", Toast.LENGTH_LONG).show()
        }
    }
    val providerListState = rememberLazyListState()
    val strategyListState = rememberLazyListState()
    val runtimeListState = rememberLazyListState()

    fun runModelProbeBatch() {
        if (batchProbeJob?.isActive == true) {
            batchProbeJob?.cancel()
            Toast.makeText(context, "正在停止模型检测", Toast.LENGTH_SHORT).show()
            return
        }
        batchProbeProgress = 0
        batchProbeJob = scope.launch {
            var succeeded = 0
            var failed = 0
            var skipped = 0
            try {
                val targets = withContext(Dispatchers.IO) { providerModelProbeTargets(ProviderRepository.allProviders()) }
                if (targets.isEmpty()) {
                    Toast.makeText(context, "没有待检测的云端文本模型", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                batchProbeTotal = targets.size
                targets.forEachIndexed { index, target ->
                    batchProbeProgress = index + 1
                    val currentProvider = withContext(Dispatchers.IO) {
                        ProviderRepository.providerById(target.provider.id)
                    }
                    val currentModel = currentProvider?.models?.firstOrNull { it.id == target.model.id }
                    if (currentProvider == null || currentModel == null || currentModel != target.model ||
                        !currentProvider.isEnabled || !currentModel.isEnabled ||
                        !currentModel.isChatModel() || currentModel.source == io.github.mangi.nexo.data.model.ModelSource.LOCAL ||
                        io.github.mangi.nexo.data.model.ProviderEndpoint.isLocalOrPrivate(currentProvider.baseUrl)) {
                        skipped += 1
                    } else {
                        val result = ProviderConnectionProbe.test(context, currentProvider, currentModel)
                        if (result.isSuccess) succeeded += 1 else failed += 1
                    }
                }
                Toast.makeText(
                    context,
                    "模型检测完成：成功 $succeeded，失败 $failed，跳过 $skipped；本地及非文本模型未检测",
                    Toast.LENGTH_LONG,
                ).show()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Toast.makeText(context, "模型检测中断；已完成结果已同步到模型列表", Toast.LENGTH_LONG).show()
            } finally {
                batchProbeJob = null
                batchProbeProgress = 0
                batchProbeTotal = 0
            }
        }
    }

    LaunchedEffect(Unit) {
        RuntimeConfigRepository.ensureDefaults(NexoApp.serviceInstance)
    }

    val filteredProviders = remember(providers, searchQuery) {
        val query = searchQuery.trim()
        providers.filter { provider ->
            query.isBlank() ||
                provider.name.contains(query, ignoreCase = true) ||
                provider.baseUrl.contains(query, ignoreCase = true) ||
                provider.typeLabel.contains(query, ignoreCase = true)
        }.sortedByDescending { it.usesMagpieGateway || it.usesEmbeddedMagpie }
    }
    val usableProviders = remember(providers, providerCredentialState) {
        providers.filter { provider ->
            provider.isEnabled && providerCredentialState[provider.id] == true
        }.mapNotNull { provider ->
            provider.models.filter(Model::isEnabled).takeIf(List<Model>::isNotEmpty)
                ?.let { FallbackProviderChoice(provider, it) }
        }
    }
    val primary = remember(usableProviders, candidateSettings.candidates) {
        candidateSettings.candidates.firstNotNullOfOrNull { binding ->
            if (!binding.enabled) null else usableProviders.firstOrNull { it.provider.id == binding.providerId }?.let { choice ->
                choice.models.firstOrNull { it.id == binding.modelId && it.isChatModel() }
                    ?.let { FallbackModelSelection(choice.provider, it) }
            }
        }
    }
    val primarySummary = primary?.model?.displayName ?: "按全局顺序选择"
    val candidateRows = remember(candidateSettings.candidates, providers, providerCredentialState, candidateReliability, modelHealth) {
        candidateSettings.candidates.map { binding ->
            val provider = providers.firstOrNull { it.id == binding.providerId }
            val model = provider?.models?.firstOrNull { it.id == binding.modelId }
            val status = when {
                provider == null || model == null -> "模型已移除"
                !provider.isEnabled || !model.isEnabled || !binding.enabled -> "已停用"
                providerCredentialState[provider.id] == false -> "服务商连接未配置"
                else -> null
            }
            val health = modelHealth[ModelHealthKey(binding.providerId, binding.modelId)]?.takeIf { it.wireModelId == model?.modelId }
            CandidateModelRowUi(
                binding = binding,
                provider = provider,
                model = model,
                details = model?.let { modelCatalogDetails(requireNotNull(provider).modelCatalogSource(it), it.catalogCapabilities(), modelHealthLabel(health), status) }
                    ?: status.orEmpty(),
                stats = candidateReliability[AgentCandidateReliabilityKey(binding.providerId, binding.modelId)],
            )
        }
    }
    val candidatePickerProviders = remember(usableProviders, candidateSettings.candidates) {
        usableProviders.mapNotNull { choice ->
            val selectedModelIds = candidateSettings.candidates
                .filter { it.providerId == choice.provider.id }
                .mapTo(mutableSetOf()) { it.modelId }
            choice.models.filter { it.id !in selectedModelIds }
                .takeIf(List<Model>::isNotEmpty)
                ?.let { FallbackProviderChoice(choice.provider, it) }
        }
    }
    val textRoleProviders = remember(usableProviders) {
        usableProviders.mapNotNull { choice ->
            choice.models.filter { it.isChatModel() }.takeIf(List<Model>::isNotEmpty)
                ?.let { FallbackProviderChoice(choice.provider, it) }
        }
    }
    val selectedAuxiliary = remember(textRoleProviders, modelRoleSettings.auxiliaryModelId, modelRoleSettings.auxiliaryProviderId) {
        textRoleProviders.firstNotNullOfOrNull { choice ->
            if (modelRoleSettings.auxiliaryProviderId != null && choice.provider.id != modelRoleSettings.auxiliaryProviderId) {
                return@firstNotNullOfOrNull null
            }
            choice.models.firstOrNull { it.id == modelRoleSettings.auxiliaryModelId }
                ?.let { FallbackModelSelection(choice.provider, it) }
        }
    }
    fun chooseRole(modelId: String?, providerId: String?): FallbackModelSelection? =
        textRoleProviders.firstNotNullOfOrNull { choice ->
            if (providerId != null && choice.provider.id != providerId) return@firstNotNullOfOrNull null
            choice.models.firstOrNull { it.id == modelId }
                ?.let { FallbackModelSelection(choice.provider, it) }
        }
    val selectedMemory = remember(textRoleProviders, modelRoleSettings.memoryModelId, modelRoleSettings.memoryProviderId) {
        chooseRole(modelRoleSettings.memoryModelId, modelRoleSettings.memoryProviderId)
    }
    val selectedLearning = remember(textRoleProviders, modelRoleSettings.learningModelId, modelRoleSettings.learningProviderId) {
        chooseRole(modelRoleSettings.learningModelId, modelRoleSettings.learningProviderId)
    }
    val selectedTranscript = remember(textRoleProviders, modelRoleSettings.transcriptModelId, modelRoleSettings.transcriptProviderId) {
        chooseRole(modelRoleSettings.transcriptModelId, modelRoleSettings.transcriptProviderId)
    }
    fun effectiveRole(explicit: String?, selected: FallbackModelSelection?): FallbackModelSelection? =
        if (explicit != null) selected ?: primary else selectedAuxiliary ?: primary
    fun inheritedRole(title: String, explicit: String?, selected: FallbackModelSelection?): String = when {
        selected != null -> title
        explicit != null -> "$title · 已回退到全局顺序"
        selectedAuxiliary != null -> "$title · 继承辅助模型"
        else -> "$title · 跟随全局顺序"
    }
    val effectiveCompaction = effectiveRole(modelRoleSettings.compactionModelId,
        chooseRole(modelRoleSettings.compactionModelId, modelRoleSettings.compactionProviderId))
    val effectiveMemory = effectiveRole(modelRoleSettings.memoryModelId, selectedMemory)
    val effectiveLearning = effectiveRole(modelRoleSettings.learningModelId, selectedLearning)
    val effectiveTranscript = effectiveRole(modelRoleSettings.transcriptModelId, selectedTranscript)
    fun selectedEntryModel(role: EntryTextModelRole): FallbackModelSelection? {
        val binding = modelRoleSettings.entryBinding(role) ?: return null
        return chooseRole(binding.modelId, binding.providerId)?.takeIf { role.accepts(it.model) }
    }
    if (rolePickerTarget != null) {
        val target = rolePickerTarget ?: return
        val entryRole = target.entryRole
        val pickerProviders = if (entryRole == null) textRoleProviders else textRoleProviders.mapNotNull { choice ->
            choice.models.filter(entryRole::accepts).takeIf(List<Model>::isNotEmpty)
                ?.let { FallbackProviderChoice(choice.provider, it) }
        }
        fun updateBinding(binding: ModelRoleBinding?) {
            rolePickerTarget = null
            scope.launch {
                saveRoleSettings {
                    RuntimeConfigRepository.setModelRoleBinding(target.keyPrefix, binding)
                }
            }
        }
        val explicitCompaction = chooseRole(modelRoleSettings.compactionModelId, modelRoleSettings.compactionProviderId)
        FallbackModelPickerPage(
            providers = pickerProviders,
            selected = when (target) {
                ModelRolePickerTarget.AUXILIARY -> selectedAuxiliary
                ModelRolePickerTarget.COMPACTION -> explicitCompaction
                ModelRolePickerTarget.MEMORY -> selectedMemory
                ModelRolePickerTarget.LEARNING -> selectedLearning
                ModelRolePickerTarget.TRANSCRIPT -> selectedTranscript
                ModelRolePickerTarget.NOTEBOOK -> selectedEntryModel(EntryTextModelRole.NOTEBOOK)
                ModelRolePickerTarget.APP_MANAGER -> selectedEntryModel(EntryTextModelRole.APP_MANAGER)
                ModelRolePickerTarget.FLOATING_ASSISTANT -> selectedEntryModel(EntryTextModelRole.FLOATING_ASSISTANT)
            },
            clearTitle = when (target) {
                ModelRolePickerTarget.AUXILIARY -> "清除辅助模型"
                ModelRolePickerTarget.COMPACTION -> "清除压缩模型，恢复继承"
                ModelRolePickerTarget.MEMORY -> "清除记忆模型，恢复继承"
                ModelRolePickerTarget.LEARNING -> "清除自学习模型，恢复继承"
                ModelRolePickerTarget.TRANSCRIPT -> "清除语音整理模型，恢复继承"
                ModelRolePickerTarget.NOTEBOOK, ModelRolePickerTarget.APP_MANAGER, ModelRolePickerTarget.FLOATING_ASSISTANT -> "清除专属模型，跟随全局顺序"
            },
            onDismissRequest = { rolePickerTarget = null },
            onSelect = { provider, model -> updateBinding(ModelRoleBinding(model.id, provider.id)) },
            onClear = { updateBinding(null) },
        )
        return
    }
    if (candidatePickerOpen) {
        FallbackModelPickerPage(
            providers = candidatePickerProviders,
            selected = null,
            clearTitle = "取消添加",
            onDismissRequest = { candidatePickerOpen = false },
            onSelect = { provider, model ->
                candidatePickerOpen = false
                saveOrder(candidateSettings.candidates + ModelCandidateBinding(providerId = provider.id, modelId = model.id))
            },
            onClear = { candidatePickerOpen = false },
        )
        return
    }

    val closeCandidates = { showCandidateModels = false }
    EntryBackHandler(enabled = showCandidateModels, onBack = closeCandidates)
    if (showCandidateModels) {
        val canAdd = candidatePickerProviders.isNotEmpty() && !savingOrder &&
            candidateRows.size < ModelCandidateSettings.MAX_CANDIDATES
        MiuixScaffoldPage(title = "全局模型顺序", onBack = closeCandidates) {
            item(key = "info") {
                ProviderSection(title = "按顺序使用") {
                    Text("第一位是首选。会话、会议和自动任务会跳过不支持本次能力的模型。专用模型不可用时也沿此顺序选择。",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    FailoverModelRow(
                        role = "添加模型", provider = null, model = null,
                        fallbackText = if (canAdd) "选择模型，添加到队尾" else "暂无可添加模型",
                        enabled = canAdd, onClick = { candidatePickerOpen = true },
                    )
                }
            }
            items(candidateRows, key = { "${it.binding.providerId}:${it.binding.modelId}" }) { row ->
                val index = candidateRows.indexOf(row)
                fun move(offset: Int) {
                    val updated = candidateSettings.candidates.toMutableList()
                    val targetIndex = index + offset
                    if (index in updated.indices && targetIndex in updated.indices) {
                        updated.add(targetIndex, updated.removeAt(index))
                        saveOrder(updated)
                    }
                }
                CandidateModelRow(
                    row = row, position = index + 1,
                    onMoveUp = if (index > 0 && !savingOrder) { { move(-1) } } else null,
                    onMoveDown = if (index < candidateRows.lastIndex && !savingOrder) { { move(1) } } else null,
                    onRemove = if (candidateRows.size > 1 && !savingOrder) {
                        { saveOrder(candidateSettings.candidates.filterNot { it == row.binding }) }
                    } else null,
                )
            }
        }
        return
    }
    MiuixScaffoldPage(
        title = stringResource(R.string.ui_model_provider_e8c7f5),
        onBack = onBack,
        actions = {
            if (pageTab == 0) {
                val running = batchProbeJob?.isActive == true
                NexoCompactAction(
                    text = if (running) "取消 $batchProbeProgress/$batchProbeTotal" else "检测文本模型（可能计费）",
                    icon = if (running) Icons.Rounded.Block else Icons.Rounded.Refresh,
                    enabled = running || providerLoadState is io.github.mangi.nexo.ui.ProviderSettingsLoadState.Loaded,
                    onClick = ::runModelProbeBatch,
                    modifier = Modifier.padding(end = 12.dp),
                )
            }
        },
        listState = when (pageTab) {
            1 -> strategyListState
            2 -> runtimeListState
            else -> providerListState
        },
        aboveContent = {
            NexoSettingsTabs(
                tabs = listOf(
                    stringResource(R.string.settings_tab_providers),
                    "本地模型",
                    "模型策略",
                    stringResource(R.string.settings_tab_runtime),
                ),
                selectedTab = if (pageTab == 0) 0 else pageTab + 1,
                onTabSelected = { index ->
                    if (index == 1) onNavigate(AppRoute.LocalModels)
                    else selectedTab = if (index == 0) 0 else index - 1
                },
            )
        },
    ) {
        if (pageTab == 0) {
            item(key = "search") {
                InputField(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    onSearch = {},
                    expanded = false,
                    onExpandedChange = {},
                    label = stringResource(R.string.ui_search_provider_74e049),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(top = 8.dp, bottom = 4.dp),
                )
            }
        }

        if (pageTab == 1) {
            item(key = "model_order") {
                ProviderSection(title = "运行与容灾") {
                    val first = candidateRows.firstOrNull()
                    FailoverModelRow(
                        role = "全局模型顺序",
                        provider = first?.provider,
                        model = first?.model,
                        fallbackText = "选择首选和后续备用模型",
                        onClick = { showCandidateModels = true },
                    )
                }
            }
        }
        if (pageTab == 1) {
            item(key = "model_roles") {
                ProviderSection(title = "处理模型") {
                    FailoverModelRow(
                        role = "辅助模型",
                        provider = selectedAuxiliary?.provider,
                        model = selectedAuxiliary?.model,
                        fallbackText = "未指定，使用全局顺序",
                        onClick = { rolePickerTarget = ModelRolePickerTarget.AUXILIARY },
                    )
                    FailoverModelRow(
                        role = if (modelRoleSettings.compactionModelId != null) {
                            "上下文压缩"
                        } else if (modelRoleSettings.auxiliaryModelId != null) {
                            "上下文压缩 · 继承辅助模型"
                        } else {
                            "上下文压缩 · 跟随全局顺序"
                        },
                        provider = effectiveCompaction?.provider,
                        model = effectiveCompaction?.model,
                        fallbackText = primarySummary,
                        onClick = { rolePickerTarget = ModelRolePickerTarget.COMPACTION },
                    )
                    FailoverModelRow(
                        role = inheritedRole("记忆提取", modelRoleSettings.memoryModelId, selectedMemory),
                        provider = effectiveMemory?.provider,
                        model = effectiveMemory?.model,
                        fallbackText = primarySummary,
                        onClick = { rolePickerTarget = ModelRolePickerTarget.MEMORY },
                    )
                    FailoverModelRow(
                        role = inheritedRole("自学习", modelRoleSettings.learningModelId, selectedLearning),
                        provider = effectiveLearning?.provider,
                        model = effectiveLearning?.model,
                        fallbackText = primarySummary,
                        onClick = { rolePickerTarget = ModelRolePickerTarget.LEARNING },
                    )
                    FailoverModelRow(
                        role = inheritedRole("语音整理", modelRoleSettings.transcriptModelId, selectedTranscript),
                        provider = effectiveTranscript?.provider,
                        model = effectiveTranscript?.model,
                        fallbackText = primarySummary,
                        onClick = { rolePickerTarget = ModelRolePickerTarget.TRANSCRIPT },
                    )
                    listOf(
                        "记事本" to ModelRolePickerTarget.NOTEBOOK,
                        "软件管家" to ModelRolePickerTarget.APP_MANAGER,
                        "悬浮助手" to ModelRolePickerTarget.FLOATING_ASSISTANT,
                    ).forEach { (title, target) ->
                        val role = requireNotNull(target.entryRole)
                        val selected = selectedEntryModel(role)
                        val label = when {
                            selected != null -> title
                            modelRoleSettings.entryBinding(role) != null -> "$title · 已回退到全局顺序"
                            else -> "$title · 跟随全局顺序"
                        }
                        FailoverModelRow(
                            role = label,
                            provider = (selected ?: primary)?.provider,
                            model = (selected ?: primary)?.model,
                            fallbackText = primarySummary,
                            onClick = { rolePickerTarget = target },
                        )
                    }
                    val floatingEfforts = listOf(null, ReasoningEffort.OFF, ReasoningEffort.DEFAULT, ReasoningEffort.LOW,
                        ReasoningEffort.MEDIUM, ReasoningEffort.HIGH)
                    io.github.mangi.nexo.ui.components.NexoSettingsDropdownPreference(
                        title = "悬浮助手思考等级",
                        items = floatingEfforts.map { it?.displayName ?: "跟随模型" },
                        selectedIndex = floatingEfforts.indexOf(ReasoningEffort.fromWireValue(modelRoleSettings.floatingAssistantEffort)).coerceAtLeast(0),
                        onSelectedIndexChange = { index -> scope.launch {
                            saveRoleSettings { RuntimeConfigRepository.setFloatingAssistantEffort(floatingEfforts[index]) }
                        } },
                    )
                }
            }
        }

        if (pageTab == 2) {
            item(key = "default_runtime") {
                ProviderSection(title = "默认运行") {
                    ProviderRuntimeSwitch(
                        title = stringResource(R.string.ui_deep_thinking_enabled_by_default_c032d6),
                        prefKey = Prefs.Keys.AGENT_THINKING_ENABLED,
                    )
                    ProviderRuntimeSwitch(
                        title = stringResource(R.string.settings_auto_compaction),
                        prefKey = Prefs.Keys.AGENT_AUTO_COMPACTION_ENABLED,
                    )
                }
            }
        }

        if (pageTab == 0) {
            if (searchQuery.isBlank()) {
                item(key = "account_connections") {
                    ProviderSection(title = "账号接入") {
                        ArrowPreference(
                            title = stringResource(R.string.magpie_accounts_title),
                            summary = "内置喜鹊常驻反代网关 · Codex / ChatGPT / Copilot / Gemini / Antigravity / Grok 多账号融合",
                            onClick = { onNavigate(AppRoute.MagpieAccounts) },
                        )
                        ArrowPreference(
                            title = "服务账户与凭据",
                            onClick = { onNavigate(AppRoute.ServiceConnections()) },
                        )
                        if (mediaSettings?.onlineImage?.enabled == true) {
                            ArrowPreference(
                                title = "已有独立图片连接",
                                summary = "查看或关闭以前配置的图片接口；新模型请加到所属提供商",
                                onClick = { onNavigate(AppRoute.ExistingImageConnection) },
                            )
                        }
                    }
                }
            }
            item(key = "list_heading") {
                SmallTitle(
                    text = pluralStringResource(R.plurals.provider_configured_count, filteredProviders.size, filteredProviders.size),
                    modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
                )
            }
            if (providerLoadState is io.github.mangi.nexo.ui.ProviderSettingsLoadState.Loading) {
                item(key = "providers_loading") {
                        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                            Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                                Text("正在加载模型服务商…", style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            }
                        }
                }
            } else if (providerLoadState is io.github.mangi.nexo.ui.ProviderSettingsLoadState.Failed) {
                item(key = "providers_error") {
                        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                            Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                                Text("模型服务商加载失败，请稍后重试", style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            }
                        }
                }
            } else if (filteredProviders.isEmpty()) {
                item(key = "providers_empty") {
                        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (searchQuery.isBlank()) stringResource(R.string.provider_empty) else stringResource(R.string.provider_no_matches),
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                }
            } else {
                items(filteredProviders, key = { "provider-${it.id}" }) { provider ->
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        ProviderListItem(
                            provider = provider,
                            isSelected = provider.id == primary?.provider?.id,
                            credentialsReady = providerCredentialState[provider.id] == true,
                            health = connectionHealth[provider.id],
                            onOpen = { onNavigate(AppRoute.ModelProviderDetail(provider.id)) },
                            onDelete = if (!provider.isBuiltIn) ({ providerToDelete = provider }) else null,
                            onSelect = {
                                scope.launch {
                                    try {
                                        RuntimeConfigRepository.setSelectedProviderId(provider.id)
                                        RuntimeConfigRepository.syncToRemotePreferences(NexoApp.serviceInstance)
                                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        Toast.makeText(context, "没有切换模型，请检查提供商连接或模型顺序容量", Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                        )
                    }
                }
            }
            item(key = "create_section") {
                ProviderSection(title = stringResource(R.string.ui_add_new_provider_74df54)) {
                    ArrowPreference(
                        title = "从 models.dev 添加",
                        startAction = {
                            PreferenceIcon(Icons.Rounded.TravelExplore, NexoIconTone.MODEL)
                        },
                        onClick = { onNavigate(AppRoute.CommunityCatalog) },
                    )
                    ArrowPreference(
                        title = stringResource(R.string.ui_added_openai_compatible_6bd471),
                        startAction = {
                            ProviderBrandIcon(ProviderSourceTypes.OPENAI)
                        },
                        onClick = { onNavigate(AppRoute.ModelProviderNew(NewProviderType.OpenAiCompatible)) },
                    )
                    ArrowPreference(
                        title = stringResource(R.string.ui_new_anthropic_db6098),
                        startAction = {
                            ProviderBrandIcon(ProviderSourceTypes.ANTHROPIC)
                        },
                        onClick = { onNavigate(AppRoute.ModelProviderNew(NewProviderType.Anthropic)) },
                    )
                    ArrowPreference(
                        title = "新增 Gemini",
                        startAction = { ProviderBrandIcon(ProviderSourceTypes.GEMINI) },
                        onClick = { onNavigate(AppRoute.ModelProviderNew(NewProviderType.Gemini)) },
                    )
                }
            }
        }
    }

    if (providerToDelete != null) {
        OverlayDialog(
            show = true,
            title = stringResource(R.string.ui_remove_provider_9f848f),
            summary = stringResource(R.string.provider_delete_summary, providerToDelete?.name.orEmpty()),
            onDismissRequest = { providerToDelete = null },
        ) {
            MiuixDialogActions(
                confirmText = stringResource(R.string.ui_delete_3755f5),
                destructive = true,
                onCancel = { providerToDelete = null },
                onConfirm = {
                    scope.launch {
                        providerToDelete?.let { provider ->
                            ProviderRepository.deleteProvider(provider.id)
                            withContext(Dispatchers.IO) {
                                ProviderConnectionHealthStore.clear(context, provider.id)
                            }
                            RuntimeConfigRepository.syncToRemotePreferences(NexoApp.serviceInstance)
                        }
                        providerToDelete = null
                    }
                },
            )
        }
    }

}

@Composable
private fun FailoverModelRow(
    role: String,
    provider: ProviderSetting?,
    model: Model?,
    fallbackText: String,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val modelLabel = model?.displayName ?: fallbackText
    val providerName = provider?.name?.takeIf { it.isNotBlank() && it != modelLabel }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(
                if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick)
                else Modifier
            )
            .graphicsLayer { alpha = if (enabled) 1f else 0.5f }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .squircleSurface(MiuixTheme.colorScheme.secondaryContainer, 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (provider != null || model != null) {
                ModelBrandMark(
                    modelId = model?.id,
                    sourceType = provider?.sourceType,
                    size = 20.dp,
                )
            } else {
                Icon(
                    Icons.Rounded.SwapHoriz,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = role,
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = modelLabel,
                style = MiuixTheme.textStyles.body1,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            providerName?.let { providerName ->
                Text(
                    text = providerName,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onClick != null) {
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(17.dp),
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        } else {
            Icon(
                Icons.Rounded.Check,
                contentDescription = "当前模型",
                modifier = Modifier.size(18.dp),
                tint = MiuixTheme.colorScheme.primary,
            )
        }
    }
}

private data class CandidateModelRowUi(
    val binding: ModelCandidateBinding,
    val provider: ProviderSetting?,
    val model: Model?,
    val details: String,
    val stats: AgentCandidateReliabilityStats? = null,
)

@Composable
private fun CandidateModelRow(
    row: CandidateModelRowUi,
    position: Int,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    onRemove: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .padding(horizontal = 16.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .squircleSurface(MiuixTheme.colorScheme.secondaryContainer, 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            ModelBrandMark(
                modelId = row.model?.id ?: row.binding.modelId,
                sourceType = row.provider?.sourceType,
                size = 21.dp,
            )
        }
        Column(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "$position. ${row.model?.displayName ?: row.binding.modelId}",
                style = MiuixTheme.textStyles.body1,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = row.provider?.name ?: row.binding.providerId,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(row.details, style = MiuixTheme.textStyles.footnote2,
                maxLines = 2, overflow = TextOverflow.Ellipsis, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            Text(
                text = row.stats?.reliabilitySummary() ?: "最近 30 天暂无终态请求",
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        ModelOrderIcon(Icons.Rounded.ArrowUpward, "向前移动", onMoveUp)
        ModelOrderIcon(Icons.Rounded.ArrowDownward, "向后移动", onMoveDown)
        ModelOrderIcon(Icons.Rounded.Delete, "从模型顺序移除", onRemove)
    }
}

@Composable
private fun ModelOrderIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, click: (() -> Unit)?) {
    Icon(icon, contentDescription = description,
        modifier = Modifier.size(36.dp).clickable(enabled = click != null) { click?.invoke() }.padding(8.dp),
        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = if (click != null) 1f else 0.35f))
}

internal fun candidateContextWindowInputError(value: String): String? {
    val normalized = value.trim()
    if (normalized.isEmpty()) return null
    val parsed = normalized.toIntOrNull()
    return if (parsed != null && parsed in 1..ModelCandidateBinding.MAX_CONTEXT_WINDOW) {
        null
    } else {
        "最低上下文窗口必须是 1 到 10,000,000 之间的整数"
    }
}

private fun AgentCandidateReliabilityStats.reliabilitySummary(): String {
    if (sampleCount == 0) return "最近 30 天暂无终态请求"
    val details = buildList {
        add("30 天 $sampleCount 次")
        successRate?.let { add("成功率 ${(it * 100).roundToInt()}%") }
        medianTotalMs?.let { add("中位 ${it.latencyLabel()}") }
        priceCoverage?.let { coverage ->
            val priced = "价格覆盖 ${(coverage * 100).roundToInt()}%"
            if (costs.isEmpty()) add(priced) else add(
                "$priced · " + costs.joinToString(" + ") { cost ->
                    "${cost.amount.stripTrailingZeros().toPlainString()} ${cost.currency}"
                },
            )
        }
    }
    val prefix = if (dataSufficient) ""
    else "数据不足（$sampleCount/${AgentCandidateReliability.MINIMUM_SAMPLES}）· "
    return prefix + details.joinToString(" · ")
}

private fun Long.latencyLabel(): String = if (this < 1_000) "${this}ms" else "${(this / 100.0).roundToInt() / 10.0}s"

private data class FallbackProviderChoice(
    val provider: ProviderSetting,
    val models: List<Model>,
)

private data class FallbackModelSelection(
    val provider: ProviderSetting,
    val model: Model,
)

private enum class ModelRolePickerTarget(val keyPrefix: String, val entryRole: EntryTextModelRole? = null) {
    AUXILIARY("auxiliary"),
    COMPACTION("compaction"),
    MEMORY("memory"),
    LEARNING("learning"),
    TRANSCRIPT("transcript"),
    NOTEBOOK(EntryTextModelRole.NOTEBOOK.keyPrefix, EntryTextModelRole.NOTEBOOK),
    APP_MANAGER(EntryTextModelRole.APP_MANAGER.keyPrefix, EntryTextModelRole.APP_MANAGER),
    FLOATING_ASSISTANT(EntryTextModelRole.FLOATING_ASSISTANT.keyPrefix, EntryTextModelRole.FLOATING_ASSISTANT),
}

@Composable
private fun FallbackModelPickerPage(
    providers: List<FallbackProviderChoice>,
    selected: FallbackModelSelection?,
    clearTitle: String,
    onDismissRequest: () -> Unit,
    onSelect: (ProviderSetting, Model) -> Unit,
    onClear: () -> Unit,
) {
    var selectedProviderId by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    val activeProvider = providers.firstOrNull { it.provider.id == selectedProviderId }
    val query = searchQuery.trim()
    val filteredProviders = remember(providers, query) {
        if (query.isBlank()) providers
        else providers.filter { choice ->
            choice.provider.name.contains(query, ignoreCase = true) ||
                choice.models.any { it.displayName.contains(query, ignoreCase = true) || it.modelId.contains(query, ignoreCase = true) }
        }
    }
    val filteredModels = remember(activeProvider, query) {
        val models = activeProvider?.models.orEmpty()
        if (query.isBlank()) models
        else models.filter { it.displayName.contains(query, ignoreCase = true) || it.modelId.contains(query, ignoreCase = true) }
    }

    MiuixScaffoldPage(
        title = if (activeProvider == null) "选择供应商" else "选择模型",
        onBack = {
            if (activeProvider == null) onDismissRequest() else {
                selectedProviderId = null
                searchQuery = ""
            }
        },
    ) {
        item(key = "picker_search") {
            InputField(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                onSearch = {},
                expanded = false,
                onExpandedChange = {},
                label = if (activeProvider == null) "搜索供应商或模型" else "搜索模型",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
        item(key = "clear") {
            FallbackPickerRow(
                title = clearTitle,
                subtitle = null,
                selected = selected == null,
                modelId = null,
                sourceType = activeProvider?.provider?.sourceType,
                leadingIcon = Icons.Rounded.Block,
                trailingCheck = activeProvider != null,
                trailingChevron = activeProvider == null,
                onClick = onClear,
            )
        }
        if (activeProvider == null) {
            items(filteredProviders, key = { "provider:${it.provider.id}" }) { choice ->
                val isSelected = selected?.provider?.id == choice.provider.id
                val rowInteraction = remember { MutableInteractionSource() }
                val rowPressed by rowInteraction.collectIsPressedAsState()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .padding(horizontal = 16.dp, vertical = 3.dp)
                        .nexoPressScale(rowInteraction, enabled = true, pressedScale = 0.97f, label = "prov-pick-${choice.provider.id}")
                        .nexoControlSurface(
                            cornerRadius = 14.dp,
                            accent = MiuixTheme.colorScheme.primary,
                            elevated = false,
                            selected = isSelected,
                            pressed = rowPressed,
                            shadowElevation = 0.dp,
                        )
                        .clickable(interactionSource = rowInteraction, indication = null) { selectedProviderId = choice.provider.id }
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.size(34.dp).nexoControlSurface(
                            cornerRadius = 10.dp,
                            elevated = false,
                            shadowElevation = 0.dp,
                        ),
                        contentAlignment = Alignment.Center,
                    ) {
                        ProviderIcon(choice.provider)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            choice.provider.name,
                            style = MiuixTheme.textStyles.body1,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${choice.models.size} 个可用模型",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    Icon(
                        Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        } else {
            item(key = "provider_header") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier.size(32.dp).nexoControlSurface(
                            cornerRadius = 10.dp,
                            elevated = false,
                            shadowElevation = 0.dp,
                        ),
                        contentAlignment = Alignment.Center,
                    ) { ProviderIcon(activeProvider.provider) }
                    Text(
                        activeProvider.provider.name,
                        style = MiuixTheme.textStyles.body1,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            items(filteredModels, key = { "model:${it.id}" }) { model ->
                FallbackPickerRow(
                    title = model.displayName,
                    subtitle = model.id.takeIf { !it.equals(model.displayName, ignoreCase = true) },
                    selected = selected?.provider?.id == activeProvider.provider.id &&
                        selected.model.id == model.id,
                    modelId = model.id,
                    sourceType = activeProvider.provider.sourceType,
                    trailingCheck = true,
                    onClick = { onSelect(activeProvider.provider, model) },
                )
            }
        }
    }
}

@Composable
private fun FallbackPickerRow(
    title: String,
    subtitle: String?,
    selected: Boolean,
    modelId: String?,
    sourceType: String?,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    trailingCheck: Boolean = false,
    trailingChevron: Boolean = false,
    onClick: () -> Unit,
) {
    val rowInteraction = remember { MutableInteractionSource() }
    val rowPressed by rowInteraction.collectIsPressedAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 2.dp, vertical = 2.dp)
            .nexoPressScale(rowInteraction, enabled = true, pressedScale = 0.97f, label = "fallback-pick-$title")
            .nexoControlSurface(
                cornerRadius = 14.dp,
                accent = MiuixTheme.colorScheme.primary,
                elevated = false,
                selected = selected,
                pressed = rowPressed,
                shadowElevation = 0.dp,
            )
            .clickable(interactionSource = rowInteraction, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            Box(
                modifier = Modifier.size(26.dp).nexoControlSurface(
                    cornerRadius = 8.dp,
                    elevated = false,
                    shadowElevation = 0.dp,
                ),
                contentAlignment = Alignment.Center,
            ) {
                NexoSculptedIcon(
                    icon = leadingIcon,
                    contentDescription = null,
                    size = 15.dp,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        } else if (modelId != null) {
            ModelBrandMark(modelId = modelId, sourceType = sourceType, size = 22.dp)
        } else {
            Box(
                modifier = Modifier.size(22.dp).nexoControlSurface(
                    cornerRadius = 7.dp,
                    elevated = false,
                    shadowElevation = 0.dp,
                ),
                contentAlignment = Alignment.Center,
            ) {
                NexoSculptedIcon(
                    icon = Icons.Rounded.Dns,
                    contentDescription = null,
                    size = 14.dp,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                title,
                style = MiuixTheme.textStyles.body1,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MiuixTheme.colorScheme.onTertiaryContainer
                else MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected && trailingCheck) {
            Icon(
                Icons.Rounded.Check,
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(18.dp),
            )
        } else if (trailingChevron) {
            Text(
                "›",
                style = MiuixTheme.textStyles.body1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

@Composable
private fun ProviderListItem(
    provider: ProviderSetting,
    isSelected: Boolean,
    credentialsReady: Boolean,
    health: ProviderHealthRecord?,
    onOpen: () -> Unit,
    onDelete: (() -> Unit)?,
    onSelect: () -> Unit,
) {
    val activeModelId = provider.models.firstOrNull { it.isEnabled }?.id
    val currentHealth = health?.takeIf { it.modelId.isBlank() || activeModelId != null && it.modelId == activeModelId }
    ProviderListRow(
        name = provider.name,
        enabled = provider.isEnabled,
        selected = isSelected,
        status = when {
            !provider.isEnabled -> stringResource(R.string.ui_disabled_0fe5a9)
            !credentialsReady -> "待配置"
            currentHealth?.state == ProviderHealthState.HEALTHY -> "已连接"
            currentHealth?.state == ProviderHealthState.CATALOG_AVAILABLE -> "目录可用"
            currentHealth?.state == ProviderHealthState.FAILED -> "故障"
            else -> "待检查"
        },
        statusTone = when (currentHealth?.state) {
            ProviderHealthState.HEALTHY, ProviderHealthState.CATALOG_AVAILABLE -> ProviderListStatusTone.Positive
            ProviderHealthState.FAILED -> ProviderListStatusTone.Error
            else -> ProviderListStatusTone.Neutral
        },
        positiveStatusColor = NexoIconTone.SYSTEM.accent,
        modelCount = pluralStringResource(R.plurals.provider_models_count, provider.models.size, provider.models.size),
        onOpen = onOpen,
        onDelete = onDelete,
        onSelect = onSelect,
        surface = { modifier, content -> NexoSettingsSurface(modifier, content) },
        icon = { ProviderIcon(provider) },
        selectedBadge = { TagChip(text = stringResource(R.string.ui_current_25e74d), tone = TagChipTone.Emphasized) },
    )
}

@Composable
private fun ProviderRuntimeSwitch(title: String, prefKey: String) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember(prefKey) { mutableStateOf(false) }
    val preferences = remember { Prefs.localAgentPreferences() }
    val default = Prefs.Keys.BOOLEAN_DEFAULTS[prefKey] ?: true
    var checked by remember(preferences, prefKey) {
        mutableStateOf(preferences?.getBoolean(prefKey, default) ?: default)
    }
    DisposableEffect(preferences, prefKey) {
        val target = preferences ?: return@DisposableEffect onDispose {}
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { changed, key ->
            if (key == prefKey) checked = changed.getBoolean(prefKey, default)
        }
        target.registerOnSharedPreferenceChangeListener(listener)
        onDispose { target.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    SwitchPreference(
        title = title,
        checked = checked,
        enabled = preferences != null && !saving,
        onCheckedChange = { enabled ->
            if (preferences == null || saving) return@SwitchPreference
            saving = true
            scope.launch {
                try {
                    io.github.mangi.nexo.agent.control.NexoSettingsControlPlane.get(context).setRuntimePreferenceFromUi(prefKey, enabled)
                    checked = enabled
                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: Exception) { Toast.makeText(context, R.string.settings_write_failed, Toast.LENGTH_SHORT).show() }
                finally { saving = false }
            }
        },
    )
}

private fun ProviderSetting.hasUsableCredentials(): Boolean {
    if (io.github.mangi.nexo.agent.packages.PackageAiRegistry.isPackageProvider(id))
        return isEnabled && baseUrl != "https://plugin.nexo.invalid" && runCatching {
            io.github.mangi.nexo.agent.packages.PackageAiRegistry(io.github.mangi.nexo.data.datastore.SettingsDataStore.applicationContext()).available(id)
        }.getOrDefault(false)
    if (!ProviderAuthModes.isOAuth(authMode)) return hasUsableConnection()
    return runCatching {
        ProviderCredentialRepository.account(id, authMode)?.let { account ->
            !account.needsReauthentication && account.planEnabled
        } == true
    }.getOrDefault(false) && isEnabled
}
