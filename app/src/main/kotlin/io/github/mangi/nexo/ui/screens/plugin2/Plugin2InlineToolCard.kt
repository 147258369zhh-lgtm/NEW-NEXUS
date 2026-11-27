package io.github.mangi.nexo.ui.screens.plugin2

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.agent.plugin2.Plugin2RuntimeManager
import io.github.mangi.nexo.ui.components.NexoCompactAction
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * MCP-Apps-style interactive card parsed cleanly from a plugin tool result JSON (`_nexo_ui` / `_meta.ui`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Plugin2InlineToolCard(
    toolName: String,
    resultText: String,
    modifier: Modifier = Modifier,
) {
    val uiPayload = remember(resultText) { parseNexoUiPayload(resultText) } ?: return
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val manager = remember(context) { Plugin2RuntimeManager.get(context) }

    // Resolve owning pluginId from qualified name `plugin__pub_name__tool` or active tools
    val pluginId = remember(toolName, manager) {
        manager.store.activeTools().firstOrNull { it.qualifiedName == toolName }?.plugin?.id
    }

    var actionResultText by remember(resultText) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val title = uiPayload.optString("title").trim()
    val subtitle = uiPayload.optString("subtitle").trim()
    val badge = uiPayload.optString("badge").trim()
    val metrics = uiPayload.optJSONArray("metrics") ?: JSONArray()
    val actions = uiPayload.optJSONArray("actions") ?: JSONArray()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (title.isNotEmpty()) {
                    Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
                }
                if (subtitle.isNotEmpty()) {
                    Text(subtitle, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
            if (badge.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.14f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(badge, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.primary)
                }
            }
        }

        if (metrics.length() > 0) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (i in 0 until metrics.length()) {
                    val m = metrics.optJSONObject(i) ?: continue
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(MiuixTheme.colorScheme.surface.copy(alpha = 0.85f))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(m.optString("label"), fontSize = 11.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        Text(m.optString("value"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
                    }
                }
            }
        }

        if (actions.length() > 0 && pluginId != null) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (i in 0 until actions.length()) {
                    val act = actions.optJSONObject(i) ?: continue
                    val label = act.optString("label").trim().ifBlank { "执行" }
                    val handler = act.optString("handler").trim()
                    val payload = act.optJSONObject("payload") ?: JSONObject()
                    if (handler.isNotEmpty()) {
                        NexoCompactAction(
                            text = label,
                            enabled = !busy,
                            onClick = {
                                scope.launch {
                                    busy = true
                                    actionResultText = runCatching {
                                        manager.invokeHandler(pluginId, handler, payload).toString(2)
                                    }.getOrElse { "调用失败：${it.message}" }
                                    busy = false
                                }
                            },
                        )
                    }
                }
            }
        }

        actionResultText?.let { out ->
            Text(
                text = out.take(360),
                fontSize = 11.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(MiuixTheme.colorScheme.surface)
                    .padding(8.dp),
            )
        }
    }
}

internal fun parseNexoUiPayload(raw: String): JSONObject? {
    val trimmed = raw.trim()
    if (!trimmed.startsWith("{")) return null
    return runCatching {
        val root = JSONObject(trimmed)
        root.optJSONObject("_nexo_ui") ?: root.optJSONObject("_meta")?.optJSONObject("ui")
    }.getOrNull()
}
