package io.github.mangi.nexo.ui.screens.plugin2

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.agent.plugin2.Plugin2CommandEntry
import io.github.mangi.nexo.agent.plugin2.Plugin2RuntimeManager
import io.github.mangi.nexo.agent.plugin2.Plugin2SlotEntry
import io.github.mangi.nexo.agent.plugin2.Plugin2Store
import io.github.mangi.nexo.agent.plugin2.Plugin2UiSlots
import io.github.mangi.nexo.ui.components.MiuixDialogActions
import io.github.mangi.nexo.ui.components.NexoCompactAction
import io.github.mangi.nexo.ui.components.NexoSettingsArrowPreference as ArrowPreference
import io.github.mangi.nexo.ui.components.NexoSettingsGroup
import io.github.mangi.nexo.ui.components.NexoWindowDialog as WindowDialog
import io.github.mangi.nexo.ui.navigation.AppRoute
import kotlinx.coroutines.launch
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun Plugin2SettingsSlotRows(
    slot: String,
    onNavigate: (AppRoute) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val settingsTakeover by remember { Plugin2Store.settingsTakeoverFlow() }.collectAsState()
    val entries = settingsTakeover?.takeIf { it.appContext === appContext }?.activeSlots(slot).orEmpty()
    if (entries.isEmpty()) return

    var pendingConfirm by remember { mutableStateOf<Plugin2SlotEntry?>(null) }

    NexoSettingsGroup(modifier = modifier) {
        entries.forEach { item ->
            ArrowPreference(
                title = item.entry.title.resolve(),
                summary = "${item.plugin.manifest.name.resolve()} · 插件扩展入口",
                startAction = {
                    Icon(Icons.Rounded.Extension, contentDescription = null, tint = MiuixTheme.colorScheme.primary)
                },
                onClick = {
                    val e = item.entry
                    if (e.page != null) {
                        onNavigate(AppRoute.Plugin2Page(item.plugin.id, e.page, e.title.resolve()))
                    } else if (e.handler != null) {
                        if (e.confirm) pendingConfirm = item
                        else scope.launch {
                            runCatching { Plugin2RuntimeManager.get(appContext).invokeHandler(item.plugin.id, e.handler, JSONObject()) }
                                .onSuccess { Toast.makeText(context, it.optString("text", "已执行"), Toast.LENGTH_SHORT).show() }
                                .onFailure { Toast.makeText(context, it.message ?: "执行失败", Toast.LENGTH_SHORT).show() }
                        }
                    }
                },
            )
        }
    }

    pendingConfirm?.let { item ->
        WindowDialog(
            show = true,
            title = item.entry.title.resolve(),
            summary = "确认触发插件「${item.plugin.manifest.name.resolve()}」的动作？",
            onDismissRequest = { pendingConfirm = null },
        ) {
            MiuixDialogActions(
                confirmText = "确认执行",
                onCancel = { pendingConfirm = null },
                onConfirm = {
                    val target = item
                    pendingConfirm = null
                    scope.launch {
                        runCatching {
                            Plugin2RuntimeManager.get(appContext).invokeHandler(target.plugin.id, target.entry.handler!!, JSONObject())
                        }.onSuccess {
                            Toast.makeText(context, it.optString("text", "已执行"), Toast.LENGTH_SHORT).show()
                        }.onFailure {
                            Toast.makeText(context, it.message ?: "执行失败", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Plugin2ComposerQuickBar(
    onOpenPluginPage: (pluginId: String, pagePath: String, title: String) -> Unit,
    onFillPrompt: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val store = remember(appContext) { Plugin2Store(appContext) }
    val rev by store.revisionFlow().collectAsState()
    val entries = remember(store, rev) {
        store.activeSlots(Plugin2UiSlots.CHAT_COMPOSER_BAR) + store.activeSlots(Plugin2UiSlots.HOME_CARD)
    }
    if (entries.isEmpty()) return

    FlowRow(
        modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        entries.take(6).forEach { item ->
            NexoCompactAction(
                text = item.entry.title.resolve(),
                onClick = {
                    val e = item.entry
                    if (e.page != null) {
                        onOpenPluginPage(item.plugin.id, e.page, e.title.resolve())
                    } else if (e.handler != null) {
                        scope.launch {
                            runCatching {
                                Plugin2RuntimeManager.get(appContext).invokeHandler(item.plugin.id, e.handler, JSONObject())
                            }.onSuccess { out ->
                                val prompt = out.optString("prompt").trim()
                                if (prompt.isNotEmpty()) onFillPrompt(prompt)
                                else Toast.makeText(context, out.optString("text", "已执行"), Toast.LENGTH_SHORT).show()
                            }.onFailure {
                                Toast.makeText(context, it.message ?: "执行失败", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Plugin2SlashCommandBar(
    inputText: String,
    onSelectCommand: (Plugin2CommandEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val trimmed = inputText.trimStart()
    if (!trimmed.startsWith("/")) return
    val appContext = LocalContext.current.applicationContext
    val store = remember(appContext) { Plugin2Store(appContext) }
    val rev by store.revisionFlow().collectAsState()
    val query = trimmed.removePrefix("/").substringBefore(' ').lowercase()
    val matches = remember(store, rev, query) {
        store.activeCommands().filter {
            query.isEmpty() || it.command.name.lowercase().startsWith(query) ||
                it.command.title.resolve().lowercase().contains(query)
        }.take(6)
    }
    if (matches.isEmpty()) return

    FlowRow(
        modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        matches.forEach { entry ->
            NexoCompactAction(
                text = "/${entry.command.name} · ${entry.command.title.resolve()}",
                onClick = { onSelectCommand(entry) },
            )
        }
    }
}

@Composable
internal fun rememberPlugin2TakeoverScreen(
    target: String,
): io.github.mangi.nexo.agent.plugin2.Plugin2ScreenEntry? {
    val appContext = LocalContext.current.applicationContext
    val store = remember(appContext) { Plugin2Store(appContext) }
    val rev by store.revisionFlow().collectAsState()
    return remember(store, target, rev) { store.activeScreen(target) }
}
