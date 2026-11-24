package io.github.mangi.nexo.ui.pages.providers

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import io.github.mangi.nexo.data.model.ProviderSetting
import io.github.mangi.nexo.data.repository.ProviderRepository
import io.github.mangi.nexo.ui.components.NexoSettingsDropdownPreference

@Composable
internal fun SharedModelAccountPreference(
    target: String, accountId: String?, hasDedicated: Boolean, enabled: Boolean,
    lookup: (String, List<ProviderSetting>) -> String?, onAccount: (String?) -> Unit,
) {
    val providers by remember { ProviderRepository.providersFlow() }.collectAsState(initial = emptyList())
    val choices = providers.filter { lookup(target, listOf(it)) != null }
    val index = choices.indexOfFirst { it.id == accountId }
    val missing = accountId != null && index == -1
    val labels = listOf(if (hasDedicated) "独立服务连接" else "未绑定（唯一匹配时自动复用）") +
        choices.map { it.name } + if (missing) listOf("所选账户不可用") else emptyList()
    NexoSettingsDropdownPreference(title = "服务账户", items = labels, selectedIndex = if (missing) labels.lastIndex else index + 1,
        summary = when {
            missing -> "账户已删除、禁用或与地址不匹配；不会换用其他账户"
            index >= 0 -> "复用该模型提供商账户的 API Key"
            hasDedicated -> "使用在服务账户与凭据中保存的独立连接"
            choices.size == 1 -> "复用 ${choices.first().name} 的 API Key"
            choices.size > 1 -> "有多个账户，请选择要使用的一个"
            else -> "未发现匹配当前地址的模型提供商账户"
        }, enabled = enabled && (choices.isNotEmpty() || missing), maxHeight = androidx.compose.ui.unit.Dp(320f),
        onSelectedIndexChange = { selected -> if (selected <= choices.size) onAccount(choices.getOrNull(selected - 1)?.id) })
}
