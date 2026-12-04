package io.github.mangi.nexo.ui.screens.plugin2

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

enum class Plugin2PreferenceKind {
    BOOLEAN, SELECT, TEXT, PASSWORD,
}

data class Plugin2PreferenceChoice(val value: String, val label: String)

data class Plugin2PreferenceField(
    val key: String,
    val kind: Plugin2PreferenceKind,
    val title: String,
    val description: String = "",
    val inputLabel: String = "",
    val options: List<Plugin2PreferenceChoice> = emptyList(),
)

/** The host supplies the installed manifest's presentation and a snapshot of stored values. */
class Plugin2PreferencesUiState(
    internal val title: String,
    internal val fields: List<Plugin2PreferenceField>,
    internal val initialValues: Map<String, String>,
    internal val emptyMessage: String,
    internal val pluginMissing: Boolean = false,
)

/** Native preference editor for the fields declared by an installed plugin. */
@Composable
fun Plugin2PreferencesPage(
    state: Plugin2PreferencesUiState,
    onValueChanged: (Plugin2PreferenceField, String) -> Unit,
    page: @Composable (String, LazyListScope.() -> Unit) -> Unit,
    choiceChip: @Composable (String, Boolean, () -> Unit) -> Unit,
) {
    val values = remember(state) {
        mutableStateMapOf<String, String>().apply { putAll(state.initialValues) }
    }
    page(state.title) {
        if (state.fields.isEmpty()) {
            item {
                Text(
                    state.emptyMessage,
                    color = if (state.pluginMissing) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(16.dp),
                )
            }
            return@page
        }

        state.fields.forEach { def ->
            item(key = def.key) {
                val cur = values[def.key].orEmpty()
                val update = { value: String ->
                    values[def.key] = value
                    onValueChanged(def, value)
                }
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val title = def.title
                        val desc = def.description
                        when (def.kind) {
                            Plugin2PreferenceKind.BOOLEAN -> {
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
                                        onCheckedChange = { checked -> update(checked.toString()) },
                                    )
                                }
                            }
                            Plugin2PreferenceKind.SELECT -> {
                                Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                if (desc.isNotEmpty()) {
                                    Text(desc, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    def.options.forEach { opt ->
                                        choiceChip(opt.label, cur == opt.value) { update(opt.value) }
                                    }
                                }
                            }
                            Plugin2PreferenceKind.TEXT, Plugin2PreferenceKind.PASSWORD -> {
                                Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                if (desc.isNotEmpty()) {
                                    Text(desc, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                }
                                TextField(
                                    value = cur,
                                    onValueChange = update,
                                    label = def.inputLabel,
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
