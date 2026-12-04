package io.github.mangi.nexo.ui.pages.providers

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import io.github.mangi.nexo.data.model.ProviderSetting
import io.github.mangi.nexo.ui.rememberProviderConfiguration
import io.github.mangi.nexo.ui.components.NexoSettingsDropdownPreference

@Composable
internal fun SharedModelAccountPreference(
    target: String, accountId: String?, hasDedicated: Boolean, enabled: Boolean,
    lookup: (String, List<ProviderSetting>) -> String?, onAccount: (String?) -> Unit,
) {
    val choices by rememberProviderConfiguration(emptyList<Pair<String, String>>(), target, lookup) { providers ->
        providers.filter { lookup(target, listOf(it)) != null }.map { it.id to it.name }
    }
    val index = choices.indexOfFirst { it.first == accountId }
    val missing = accountId != null && index == -1
    val labels = listOf(if (hasDedicated) "独立服务连接" else "未绑定（唯一匹配时自动复用）") +
        choices.map { it.second } + if (missing) listOf("所选账户不可用") else emptyList()
    NexoSettingsDropdownPreference(title = "服务账户", items = labels, selectedIndex = if (missing) labels.lastIndex else index + 1,
        summary = when {
            missing -> "账户已删除、禁用或与地址不匹配；不会换用其他账户"
            index >= 0 -> "复用该模型提供商账户的 API Key"
            hasDedicated -> "使用在服务账户与凭据中保存的独立连接"
            choices.size == 1 -> "复用 ${choices.first().second} 的 API Key"
            choices.size > 1 -> "有多个账户，请选择要使用的一个"
            else -> "未发现匹配当前地址的模型提供商账户"
        }, enabled = enabled && (choices.isNotEmpty() || missing), maxHeight = androidx.compose.ui.unit.Dp(320f),
        onSelectedIndexChange = { selected -> if (selected <= choices.size) onAccount(choices.getOrNull(selected - 1)?.first) })
}
