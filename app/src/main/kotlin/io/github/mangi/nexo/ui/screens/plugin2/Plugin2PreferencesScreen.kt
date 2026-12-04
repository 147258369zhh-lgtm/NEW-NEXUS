package io.github.mangi.nexo.ui.screens.plugin2

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import io.github.mangi.nexo.agent.plugin2.Plugin2Store
import io.github.mangi.nexo.ui.components.MiuixScaffoldPage
import io.github.mangi.nexo.ui.components.NexoChoiceChip

@Composable
internal fun Plugin2PreferencesScreen(
    pluginId: String,
    onBack: () -> Unit,
) {
    val appContext = LocalContext.current.applicationContext
    val store = remember(appContext) { Plugin2Store(appContext) }
    val record = remember(pluginId) { store.findRecord(pluginId) }
    val state = remember(pluginId, record) {
        val manifest = record?.manifest
        val preferences = manifest?.contributes?.preferences.orEmpty()
        Plugin2PreferencesUiState(
            title = "${manifest?.name?.resolve() ?: pluginId} · 设置",
            fields = preferences.map { def ->
                Plugin2PreferenceField(
                    key = def.key,
                    kind = when (def.type) {
                        "boolean" -> Plugin2PreferenceKind.BOOLEAN
                        "select" -> Plugin2PreferenceKind.SELECT
                        "password" -> Plugin2PreferenceKind.PASSWORD
                        else -> Plugin2PreferenceKind.TEXT
                    },
                    title = def.title.resolve() + if (def.required) " *" else "",
                    description = def.description.resolve(),
                    inputLabel = if (def.type == "password") "加密存储（KeyStore）" else def.defaultValue.orEmpty(),
                    options = def.options.map { Plugin2PreferenceChoice(it.value, it.label.resolve()) },
                )
            },
            initialValues = if (manifest == null) emptyMap() else preferences.associate { def ->
                val value = if (def.type == "password") store.secrets().get(pluginId, def.key)
                else store.preferences().get(pluginId, manifest, def.key).orEmpty()
                def.key to value
            },
            emptyMessage = if (manifest == null) "未找到插件：$pluginId" else "此插件未声明可配置项",
            pluginMissing = manifest == null,
        )
    }
    Plugin2PreferencesPage(
        state = state,
        onValueChanged = { field, value -> store.writePlugin2Preference(pluginId, field, value) },
        page = { title, content ->
            MiuixScaffoldPage(title = title, onBack = onBack, compactTitle = true, content = content)
        },
        choiceChip = { text, selected, onClick -> NexoChoiceChip(text = text, selected = selected, onClick = onClick) },
    )
}

internal fun Plugin2Store.writePlugin2Preference(pluginId: String, field: Plugin2PreferenceField, value: String) {
    if (field.kind == Plugin2PreferenceKind.PASSWORD) secrets().set(pluginId, field.key, value)
    else preferences().set(pluginId, field.key, value)
}
