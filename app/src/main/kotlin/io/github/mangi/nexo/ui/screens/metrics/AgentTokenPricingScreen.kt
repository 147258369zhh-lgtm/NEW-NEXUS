package io.github.mangi.nexo.ui.screens.metrics

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mangi.nexo.R
import io.github.mangi.nexo.agent.runtime.AgentDeepSeekPriceSchedule
import io.github.mangi.nexo.agent.runtime.AgentOfficialPriceCatalog
import io.github.mangi.nexo.agent.runtime.AgentOfficialPriceRefresh
import io.github.mangi.nexo.agent.runtime.CustomModelPriceRule
import io.github.mangi.nexo.agent.runtime.CustomPriceScheduleStore
import io.github.mangi.nexo.application.metrics.RunMetricsActions
import io.github.mangi.nexo.data.repository.ProviderRepository
import io.github.mangi.nexo.agent.runtime.UpstreamAccountBillingClient
import io.github.mangi.nexo.ui.components.MiuixDialogActions
import io.github.mangi.nexo.ui.components.MiuixScaffoldPage
import io.github.mangi.nexo.ui.components.NexoCompactAction
import io.github.mangi.nexo.ui.components.NexoSettingsArrowPreference as ArrowPreference
import io.github.mangi.nexo.ui.components.NexoSettingsCard as Card
import io.github.mangi.nexo.ui.components.NexoSettingsSwitchPreference as SwitchPreference
import io.github.mangi.nexo.ui.components.NexoTextButton as TextButton
import io.github.mangi.nexo.ui.components.NexoTextField as TextField
import io.github.mangi.nexo.ui.components.NexoWindowDialog as WindowDialog
import io.github.zhh_lgtm.nexo.metrics.AgentTokenPrice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

private data class PriceModel(val provider: String, val model: String, val name: String, val providerName: String)

@Composable
internal fun AgentTokenPricingScreen(onBack: () -> Unit, onEdit: (String, String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }
    val prices by remember(context, reload) {
        RunMetricsActions.prices(context).observe().onEach { loading = false; failed = false }.catch { loading = false; failed = true }
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    var providersFailed by remember { mutableStateOf(false) }
    val providers by remember(reload) {
        ProviderRepository.providersFlow().onEach { providersFailed = false }.catch { providersFailed = true }
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    var search by rememberSaveable { mutableStateOf("") }
    var officialRefresh by remember { mutableStateOf(AgentOfficialPriceRefresh.enabled(context)) }
    var officialRefreshStatus by remember { mutableStateOf(AgentOfficialPriceRefresh.status(context)) }
    var syncingUpstream by remember { mutableStateOf(false) }
    var syncStatus by remember { mutableStateOf<String?>(null) }
    val customRules = remember(context, reload, prices) {
        CustomPriceScheduleStore.listAll(context).associateBy { it.providerId to it.modelId }
    }
    val configured = providers.flatMap { provider ->
        provider.models.map { model ->
            PriceModel(provider.id, model.modelId, model.displayName.ifBlank { model.modelId }, provider.name)
        }
    }
    val models = (configured + prices.map { PriceModel(it.providerId, it.modelId, it.modelId, it.providerId) })
        .distinctBy { it.provider to it.model }
        .sortedWith(
            compareByDescending<PriceModel> { model ->
                customRules[model.provider to model.model] != null ||
                    prices.any { it.providerId == model.provider && it.modelId == model.model }
            }.thenBy { it.providerName }.thenBy { it.name },
        )
        .filter { search.isBlank() || listOf(it.name, it.model, it.providerName).any { text -> text.contains(search.trim(), ignoreCase = true) } }

    MiuixScaffoldPage(title = stringResource(R.string.metrics_prices_title), onBack = onBack) {
        item(key = "note") {
            Card(Modifier.padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 12.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.metrics_prices_note), style = MiuixTheme.textStyles.body2)
                    Text(
                        "支持 4 层计价：上游接口实时价格 → models.dev 公开参考价 → 免费(¥0)/自定义分时阶梯 → 手动填写。",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NexoCompactAction(
                            text = if (syncingUpstream) "正在同步…" else "从上游/目录拉价",
                            enabled = !syncingUpstream && providers.isNotEmpty(),
                            onClick = {
                                syncingUpstream = true
                                syncStatus = null
                                scope.launch {
                                    try {
                                        val res = UpstreamAccountBillingClient.syncPricesForProviders(context, providers)
                                        syncStatus = buildString {
                                            append("已更新 ${res.updatedCount} 个模型单价")
                                            if (res.skippedCustomCount > 0) append("，保留 ${res.skippedCustomCount} 个自定义/免费规则")
                                            if (res.sources.isNotEmpty()) append("（${res.sources.joinToString("、")}）")
                                            res.note?.let { append("\n$it") }
                                        }
                                        reload++
                                    } catch (c: CancellationException) {
                                        throw c
                                    } catch (_: Exception) {
                                        syncStatus = "拉取上游价格失败，请检查网络后重试"
                                    } finally {
                                        syncingUpstream = false
                                    }
                                }
                            },
                        )
                        NexoCompactAction(
                            text = "复制管家查价指令",
                            onClick = {
                                val missing = models.filter { m ->
                                    customRules[m.provider to m.model] == null &&
                                        prices.none { it.providerId == m.provider && it.modelId == m.model }
                                }.take(8)
                                val prompt = buildString {
                                    append("请帮我联网查询以下模型的最新官方每百万 Token 定价，并用软件管家工具 settings.token_price.configure 帮我直接写入：\n")
                                    if (missing.isEmpty()) {
                                        append("请核对并更新我当前已配置模型的最新官方价格。")
                                    } else {
                                        missing.forEach { m ->
                                            append("- 服务商: ${m.providerName} (providerId=${m.provider}) | 模型: ${m.model}\n")
                                        }
                                    }
                                }
                                runCatching {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("nexo-steward-price", prompt))
                                    syncStatus = "已复制查价指令到剪贴板，回到聊天发送即可让软件管家联网查价并自动填表"
                                }
                            },
                        )
                    }
                    syncStatus?.let {
                        Text(it, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.primary)
                    }
                    TextField(
                        value = search,
                        onValueChange = { search = it.take(128) },
                        label = stringResource(R.string.metrics_prices_search),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (loading) Text(stringResource(R.string.metrics_loading))
                    if (failed || providersFailed) {
                        Text(stringResource(R.string.metrics_load_failed), color = MiuixTheme.colorScheme.error)
                        TextButton(stringResource(R.string.metrics_refresh), onClick = { loading = true; reload++ })
                    }
                }
            }
        }
        item(key = "official-refresh") {
            Card(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
                SwitchPreference(
                    title = "每周检查官方价格",
                    summary = officialRefreshStatus ?: "联网检查 OpenAI 与 DeepSeek 官方价格页，失败时保留现有价格",
                    checked = officialRefresh,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { AgentOfficialPriceRefresh.setEnabled(context, enabled) }
                                officialRefresh = enabled
                                officialRefreshStatus = if (enabled) "已安排每周检查" else "自动检查已关闭"
                            } catch (_: Exception) {
                                officialRefreshStatus = "设置未保存，请重试"
                            }
                        }
                    },
                )
            }
        }
        if (shouldShowTokenPricingEmptyState(models.isEmpty(), loading, failed || providersFailed)) item(key = "empty") {
            Text(stringResource(R.string.metrics_prices_empty), Modifier.padding(24.dp), style = MiuixTheme.textStyles.body2)
        }
        items(models, key = { "${it.provider.length}:${it.provider}${it.model}" }) { model ->
            val customRule = customRules[model.provider to model.model]
            val stored = prices.firstOrNull { it.providerId == model.provider && it.modelId == model.model }?.price
            val price = customRule?.resolvePrice()
                ?: stored
                ?: AgentDeepSeekPriceSchedule.currentPrice(context, model.provider, model.model)
            val sourceTag = when {
                customRule?.isFree == true -> "免费 ¥0"
                customRule?.scheduleEnabled == true -> if (customRule.isDiscountWindow()) "分时·优惠时段" else "分时·标准时段"
                price == null -> null
                price.revision == CustomModelPriceRule.FREE_REVISION -> "免费 ¥0"
                price.revision.startsWith("upstream:") -> "上游实时"
                price.revision.startsWith("models.dev:") -> "models.dev"
                AgentOfficialPriceCatalog.verifiedOn(price) != null -> "官方 ${AgentOfficialPriceCatalog.verifiedOn(price)}"
                else -> "手动"
            }
            Card(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                ArrowPreference(
                    title = model.name,
                    summary = model.providerName + " · " + model.model + "\n" +
                        if (price == null) stringResource(R.string.metrics_prices_unset)
                        else if (sourceTag == "免费 ¥0") "免费模型 (¥0 / 百万 Token)"
                        else stringResource(R.string.metrics_prices_rates, price.currency, price.input, price.output) +
                            sourceTag?.let { " · $it" }.orEmpty(),
                    enabled = !loading && !failed,
                    onClick = { onEdit(model.provider, model.model) },
                )
            }
        }
    }
}

internal fun shouldShowTokenPricingEmptyState(modelsEmpty: Boolean, loading: Boolean, failed: Boolean): Boolean =
    modelsEmpty && !loading && !failed

@Composable
internal fun AgentTokenPriceEditorScreen(providerId: String, modelId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var loadFailed by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var hasPrice by remember { mutableStateOf(false) }
    var initialized by rememberSaveable(providerId, modelId) { mutableStateOf(false) }

    var isFree by rememberSaveable(providerId, modelId) { mutableStateOf(false) }
    var scheduleEnabled by rememberSaveable(providerId, modelId) { mutableStateOf(false) }
    var currency by rememberSaveable(providerId, modelId) { mutableStateOf("USD") }
    var input by rememberSaveable(providerId, modelId) { mutableStateOf("") }
    var output by rememberSaveable(providerId, modelId) { mutableStateOf("") }
    var read by rememberSaveable(providerId, modelId) { mutableStateOf("") }
    var write by rememberSaveable(providerId, modelId) { mutableStateOf("") }

    var timezoneId by rememberSaveable(providerId, modelId) { mutableStateOf("Asia/Shanghai") }
    var discountStart by rememberSaveable(providerId, modelId) { mutableStateOf("0") }
    var discountEnd by rememberSaveable(providerId, modelId) { mutableStateOf("8") }
    var weekendDiscount by rememberSaveable(providerId, modelId) { mutableStateOf(false) }
    var discountInput by rememberSaveable(providerId, modelId) { mutableStateOf("") }
    var discountOutput by rememberSaveable(providerId, modelId) { mutableStateOf("") }
    var discountRead by rememberSaveable(providerId, modelId) { mutableStateOf("") }
    var discountWrite by rememberSaveable(providerId, modelId) { mutableStateOf("") }

    var error by remember { mutableStateOf<Int?>(null) }
    var confirmRemove by remember { mutableStateOf(false) }
    var modelName by remember { mutableStateOf(modelId) }
    var providerName by remember { mutableStateOf(providerId) }

    LaunchedEffect(providerId, modelId, reload) {
        loading = true
        loadFailed = false
        try {
            val customRule = withContext(Dispatchers.IO) { CustomPriceScheduleStore.get(context, providerId, modelId) }
            val price = withContext(Dispatchers.IO) { RunMetricsActions.prices(context).resolve(providerId, modelId) }
            hasPrice = price != null || customRule != null
            withContext(Dispatchers.IO) { runCatching { ProviderRepository.allProviders() }.getOrNull() }
                ?.firstOrNull { it.id == providerId }?.let { provider ->
                    providerName = provider.name
                    modelName = provider.models.firstOrNull { it.modelId == modelId }?.displayName?.ifBlank { modelId } ?: modelId
                }
            if (!initialized) {
                if (customRule != null) {
                    isFree = customRule.isFree
                    scheduleEnabled = customRule.scheduleEnabled
                    currency = customRule.currency
                    input = customRule.standardInput
                    output = customRule.standardOutput
                    read = customRule.standardCacheRead
                    write = customRule.standardCacheWrite
                    timezoneId = customRule.timezoneId
                    discountStart = customRule.discountStartHour.toString()
                    discountEnd = customRule.discountEndHour.toString()
                    weekendDiscount = customRule.weekendAlwaysDiscount
                    discountInput = customRule.discountInput
                    discountOutput = customRule.discountOutput
                    discountRead = customRule.discountCacheRead
                    discountWrite = customRule.discountCacheWrite
                } else {
                    isFree = price?.revision == CustomModelPriceRule.FREE_REVISION
                    currency = price?.currency ?: "USD"
                    input = price?.input.orEmpty()
                    output = price?.output.orEmpty()
                    read = price?.cacheRead.orEmpty()
                    write = price?.cacheWrite.orEmpty()
                }
                initialized = true
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            loadFailed = true
        } finally {
            loading = false
        }
    }

    val validStandard = remember(currency, input, output, read, write, isFree) {
        if (isFree) AgentTokenPrice.create("CNY", "0", "0", "0", "0", revision = CustomModelPriceRule.FREE_REVISION)
        else runCatching { AgentTokenPrice.create(currency, input, output, read, write) }.getOrNull()
    }
    val validDiscount = remember(currency, discountInput, discountOutput, discountRead, discountWrite, scheduleEnabled, isFree) {
        if (isFree || !scheduleEnabled) true
        else runCatching { AgentTokenPrice.create(currency, discountInput, discountOutput, discountRead, discountWrite) }.isSuccess
    }

    MiuixScaffoldPage(title = stringResource(R.string.metrics_prices_edit), onBack = { if (!busy) onBack() }) {
        item(key = "model") {
            Card(Modifier.padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 12.dp)) {
                BasicComponent(title = modelName, summary = providerName + " · " + modelId + "\n" + stringResource(R.string.metrics_prices_history_note))
            }
        }
        item(key = "mode_switches") {
            Card(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
                SwitchPreference(
                    title = "设为免费模型 (¥0)",
                    summary = "适用于免费额度、公益站点或自建免费通道，后续调用计为 ¥0",
                    checked = isFree,
                    onCheckedChange = { checked ->
                        isFree = checked
                        if (checked) scheduleEnabled = false
                        error = null
                    },
                )
                if (!isFree) {
                    SwitchPreference(
                        title = "启用分时阶梯计价（峰谷分时）",
                        summary = "例如 DeepSeek 夜间 00:00–08:00 优惠价，支持任意模型自定义峰谷时段",
                        checked = scheduleEnabled,
                        onCheckedChange = {
                            scheduleEnabled = it
                            error = null
                        },
                    )
                }
            }
        }
        if (!isFree) {
            item(key = "form") {
                Card(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(if (scheduleEnabled) "标准时段单价（每百万 Token）" else stringResource(R.string.metrics_prices_unit), style = MiuixTheme.textStyles.body1)
                        Text(
                            stringResource(R.string.metrics_prices_rules),
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        TextField(
                            value = currency,
                            onValueChange = { currency = it.take(3); error = null },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, capitalization = KeyboardCapitalization.Characters),
                            label = stringResource(R.string.metrics_prices_currency),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy && !loading,
                        )
                        TextField(
                            value = input,
                            onValueChange = { input = it.take(20); error = null },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            label = stringResource(R.string.metrics_prices_input),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy && !loading,
                        )
                        TextField(
                            value = output,
                            onValueChange = { output = it.take(20); error = null },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            label = stringResource(R.string.metrics_prices_output),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy && !loading,
                        )
                        TextField(
                            value = read,
                            onValueChange = { read = it.take(20); error = null },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            label = stringResource(R.string.metrics_prices_read),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy && !loading,
                        )
                        TextField(
                            value = write,
                            onValueChange = { write = it.take(20); error = null },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            label = stringResource(R.string.metrics_prices_write),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy && !loading,
                        )
                    }
                }
            }
        }
        if (!isFree && scheduleEnabled) {
            item(key = "schedule_form") {
                Card(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("优惠时段规则与单价", style = MiuixTheme.textStyles.body1)
                            NexoCompactAction("DeepSeek 峰谷模板", onClick = {
                                val preset = CustomModelPriceRule.deepSeekPreset(providerId, modelId)
                                currency = preset.currency
                                timezoneId = preset.timezoneId
                                discountStart = preset.discountStartHour.toString()
                                discountEnd = preset.discountEndHour.toString()
                                weekendDiscount = preset.weekendAlwaysDiscount
                                input = preset.standardInput
                                output = preset.standardOutput
                                read = preset.standardCacheRead
                                write = preset.standardCacheWrite
                                discountInput = preset.discountInput
                                discountOutput = preset.discountOutput
                                discountRead = preset.discountCacheRead
                                discountWrite = preset.discountCacheWrite
                                error = null
                            })
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextField(
                                value = discountStart,
                                onValueChange = { discountStart = it.filter(Char::isDigit).take(2) },
                                label = "优惠开始(时 0-23)",
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                            )
                            TextField(
                                value = discountEnd,
                                onValueChange = { discountEnd = it.filter(Char::isDigit).take(2) },
                                label = "优惠结束(时 0-23)",
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NexoCompactAction(
                                text = if (timezoneId == "Asia/Shanghai") "时区：北京时间 ✓" else "切北京时间",
                                onClick = { timezoneId = "Asia/Shanghai" },
                            )
                            NexoCompactAction(
                                text = if (timezoneId == "UTC") "时区：UTC ✓" else "切 UTC",
                                onClick = { timezoneId = "UTC" },
                            )
                        }
                        SwitchPreference(
                            title = "周末全天按优惠价",
                            summary = "周六、周日不区分小时均按优惠时段计费",
                            checked = weekendDiscount,
                            onCheckedChange = { weekendDiscount = it },
                        )
                        TextField(
                            value = discountInput,
                            onValueChange = { discountInput = it.take(20); error = null },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            label = "优惠时段 · 输入单价",
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        TextField(
                            value = discountOutput,
                            onValueChange = { discountOutput = it.take(20); error = null },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            label = "优惠时段 · 输出单价",
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        TextField(
                            value = discountRead,
                            onValueChange = { discountRead = it.take(20); error = null },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            label = "优惠时段 · 缓存读取单价（可选）",
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        TextField(
                            value = discountWrite,
                            onValueChange = { discountWrite = it.take(20); error = null },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            label = "优惠时段 · 缓存写入单价（可选）",
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
        item(key = "save_section") {
            Card(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (loading) Text(stringResource(R.string.metrics_loading))
                    if (loadFailed) {
                        Text(stringResource(R.string.metrics_load_failed), color = MiuixTheme.colorScheme.error)
                        TextButton(stringResource(R.string.metrics_refresh), onClick = { reload++ })
                    }
                    error?.let { Text(stringResource(it), color = MiuixTheme.colorScheme.error) }
                    if (!isFree && input.isNotBlank() && output.isNotBlank() && (validStandard == null || !validDiscount)) {
                        Text(
                            stringResource(R.string.metrics_prices_invalid),
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.error,
                        )
                    }
                    TextButton(
                        stringResource(if (busy) R.string.metrics_prices_saving else R.string.metrics_prices_save),
                        enabled = !busy && !loading && !loadFailed && validStandard != null && validDiscount,
                        onClick = {
                            val priceToStore = validStandard
                            if (priceToStore == null) {
                                error = R.string.metrics_prices_invalid
                                return@TextButton
                            }
                            busy = true
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) {
                                        if (isFree || scheduleEnabled) {
                                            CustomPriceScheduleStore.save(
                                                context,
                                                CustomModelPriceRule(
                                                    providerId = providerId,
                                                    modelId = modelId,
                                                    isFree = isFree,
                                                    scheduleEnabled = scheduleEnabled && !isFree,
                                                    currency = if (isFree) "CNY" else currency.trim().uppercase(),
                                                    timezoneId = timezoneId,
                                                    discountStartHour = (discountStart.toIntOrNull() ?: 0).coerceIn(0, 23),
                                                    discountEndHour = (discountEnd.toIntOrNull() ?: 8).coerceIn(0, 23),
                                                    weekendAlwaysDiscount = weekendDiscount,
                                                    standardInput = input.trim(),
                                                    standardOutput = output.trim(),
                                                    standardCacheRead = read.trim(),
                                                    standardCacheWrite = write.trim(),
                                                    discountInput = discountInput.trim(),
                                                    discountOutput = discountOutput.trim(),
                                                    discountCacheRead = discountRead.trim(),
                                                    discountCacheWrite = discountWrite.trim(),
                                                ),
                                            )
                                        } else {
                                            CustomPriceScheduleStore.remove(context, providerId, modelId)
                                        }
                                        RunMetricsActions.prices(context).save(providerId, modelId, priceToStore)
                                    }
                                    onBack()
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    error = R.string.metrics_prices_failed
                                } finally {
                                    busy = false
                                }
                            }
                        },
                    )
                }
            }
        }
        if (hasPrice) item(key = "remove") {
            Card(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
                ArrowPreference(
                    title = stringResource(R.string.metrics_prices_remove),
                    enabled = !busy && !loading && !loadFailed,
                    summary = stringResource(R.string.metrics_prices_remove_note),
                    onClick = { confirmRemove = true },
                )
            }
        }
    }
    WindowDialog(
        show = confirmRemove,
        title = stringResource(R.string.metrics_prices_remove),
        summary = stringResource(R.string.metrics_prices_remove_note),
        onDismissRequest = { if (!busy) confirmRemove = false },
    ) {
        MiuixDialogActions(
            confirmText = stringResource(R.string.metrics_prices_remove),
            destructive = true,
            confirmEnabled = !busy,
            cancelEnabled = !busy,
            onCancel = { confirmRemove = false },
            onConfirm = {
                busy = true
                scope.launch {
                    try {
                        RunMetricsActions.prices(context).remove(providerId, modelId)
                        onBack()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        error = R.string.metrics_prices_failed
                        confirmRemove = false
                    } finally {
                        busy = false
                    }
                }
            },
        )
    }
}
