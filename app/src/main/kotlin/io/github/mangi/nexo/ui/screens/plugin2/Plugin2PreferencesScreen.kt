package io.github.mangi.nexo.ui.screens.plugin2

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.agent.plugin2.Plugin2Store
import io.github.mangi.nexo.ui.components.MiuixScaffoldPage
import io.github.mangi.nexo.ui.components.NexoChoiceChip
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Raycast-style automatic native Miuix preferences editor generated from `manifest.contributes.preferences`.
 */
@Composable
internal fun Plugin2PreferencesScreen(
    pluginId: String,
    onBack: () -> Unit,
) {
    val appContext = LocalContext.current.applicationContext
    val store = remember(appContext) { Plugin2Store(appContext) }
    val record = remember(pluginId) { store.findRecord(pluginId) }
    val prefStore = remember(store) { store.preferences() }
    val secretStore = remember(store) { store.secrets() }

    val values = remember(pluginId, record) {
        mutableStateMapOf<String, String>().apply {
            record?.manifest?.contributes?.preferences?.forEach { p ->
                val v = if (p.type == "password") secretStore.get(pluginId, p.key)
                else prefStore.get(pluginId, record.manifest, p.key).orEmpty()
                put(p.key, v)
            }
        }
    }

    MiuixScaffoldPage(
        title = "${record?.manifest?.name?.resolve() ?: pluginId} · 设置",
        onBack = onBack,
        compactTitle = true,
    ) {
        if (record == null) {
            item {
                Text("未找到插件：$pluginId", color = MiuixTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
            }
            return@MiuixScaffoldPage
        }
        val prefs = record.manifest.contributes.preferences
        if (prefs.isEmpty()) {
            item {
                Text("此插件未声明可配置项", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.padding(16.dp))
            }
            return@MiuixScaffoldPage
        }

        prefs.forEach { def ->
            item(key = def.key) {
                val cur = values[def.key].orEmpty()
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val title = def.title.resolve() + if (def.required) " *" else ""
                        val desc = def.description.resolve()
                        when (def.type) {
                            "boolean" -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                                        Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                        if (desc.isNotEmpty()) {
                                            Text(desc, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                        }
                                    }
                                    Switch(
                                        checked = cur.toBooleanStrictOrNull() ?: false,
                                        onCheckedChange = { checked ->
                                            val next = checked.toString()
                                            values[def.key] = next
                                            prefStore.set(pluginId, def.key, next)
                                        },
                                    )
                                }
                            }
                            "select" -> {
                                Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                if (desc.isNotEmpty()) {
                                    Text(desc, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    def.options.forEach { opt ->
                                        NexoChoiceChip(
                                            text = opt.label.resolve(),
                                            selected = cur == opt.value,
                                            onClick = {
                                                values[def.key] = opt.value
                                                prefStore.set(pluginId, def.key, opt.value)
                                            },
                                        )
                                    }
                                }
                            }
                            else -> {
                                Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                if (desc.isNotEmpty()) {
                                    Text(desc, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                }
                                TextField(
                                    value = cur,
                                    onValueChange = { next ->
                                        values[def.key] = next
                                        if (def.type == "password") secretStore.set(pluginId, def.key, next)
                                        else prefStore.set(pluginId, def.key, next)
                                    },
                                    label = if (def.type == "password") "加密存储（KeyStore）" else def.defaultValue.orEmpty(),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
