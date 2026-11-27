package io.github.mangi.nexo.ui.screens.plugin2

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import io.github.mangi.nexo.agent.plugin2.Plugin2ScreenEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Native Jetpack Compose JSON DSL v1 screen host for `contributes.screens` takeover.
 * Always renders an unavoidable top escape banner so the user can refresh or restore the default UI in one tap.
 */
@Composable
internal fun Plugin2DslScreen(
    entry: Plugin2ScreenEntry,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val manager = remember(context) { Plugin2RuntimeManager.get(context) }

    var doc by remember(entry) { mutableStateOf<JSONObject?>(null) }
    var errorText by remember(entry) { mutableStateOf<String?>(null) }
    var loading by remember(entry) { mutableStateOf(true) }
    var refreshKey by remember(entry) { mutableStateOf(0) }
    val stateMap = remember(entry) { mutableStateMapOf<String, Any?>() }

    suspend fun loadDocument() {
        loading = true
        errorText = null
        try {
            val loaded = withContext(Dispatchers.IO) {
                val scr = entry.screen
                if (scr.file != null) {
                    val file = entry.plugin.resolveInstallFile(scr.file)
                    JSONObject(file.readText(Charsets.UTF_8))
                } else {
                    manager.invokeHandler(entry.plugin.id, scr.handler!!, JSONObject())
                }
            }
            doc = loaded
            stateMap.clear()
            loaded.optJSONObject("state")?.let { st ->
                val keys = st.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    stateMap[k] = st.opt(k)
                }
            }
        } catch (t: Throwable) {
            errorText = t.message ?: "DSL 页面加载失败"
        } finally {
            loading = false
        }
    }

    LaunchedEffect(entry, refreshKey) {
        loadDocument()
    }

    fun triggerAction(action: JSONObject) {
        val type = action.optString("type").trim()
        when (type) {
            "setState" -> {
                val key = action.optString("key")
                if (key.isNotBlank()) stateMap[key] = action.opt("value")
            }
            "increment" -> {
                val key = action.optString("key")
                val delta = action.optInt("delta", 1)
                val cur = (stateMap[key] as? Number)?.toInt() ?: stateMap[key]?.toString()?.toIntOrNull() ?: 0
                stateMap[key] = cur + delta
            }
            "invoke" -> {
                val handler = action.optString("handler")
                val payload = action.optJSONObject("payload") ?: JSONObject()
                val args = JSONObject().put("payload", payload).put("state", JSONObject(stateMap.toMap()))
                scope.launch {
                    runCatching { manager.invokeHandler(entry.plugin.id, handler, args) }
                        .onSuccess { out ->
                            out.optJSONObject("state")?.let { st ->
                                val keys = st.keys()
                                while (keys.hasNext()) {
                                    val k = keys.next()
                                    stateMap[k] = st.opt(k)
                                }
                            }
                            if (out.optJSONObject("root") != null) doc = out
                        }
                        .onFailure { errorText = it.message ?: "动作执行失败" }
                }
            }
            "restoreDefault" -> {
                scope.launch { manager.store.setEnabled(entry.plugin.id, false) }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MiuixTheme.colorScheme.background),
    ) {
        // Persistent escape hatch bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MiuixTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "「${entry.plugin.manifest.name.resolve()}」接管中",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                text = "刷新",
                onClick = { refreshKey++ },
            )
            Spacer(Modifier.width(4.dp))
            TextButton(
                text = "恢复默认",
                onClick = {
                    scope.launch { manager.store.setEnabled(entry.plugin.id, false) }
                },
            )
        }

        if (loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                InfiniteProgressIndicator(size = 24.dp)
            }
            return@Column
        }

        errorText?.let { err ->
            Card(Modifier.padding(16.dp)) {
                Text(err, color = MiuixTheme.colorScheme.error, modifier = Modifier.padding(14.dp))
            }
        }

        val rootNode = doc?.optJSONObject("root")
        if (rootNode != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            ) {
                RenderDslNode(
                    node = rootNode,
                    stateMap = stateMap,
                    onAction = ::triggerAction,
                )
            }
        }
    }
}

@Composable
private fun RenderDslNode(
    node: JSONObject,
    stateMap: MutableMap<String, Any?>,
    onAction: (JSONObject) -> Unit,
) {
    val type = node.optString("type").trim()
    val style = node.optJSONObject("style")
    val pad = style?.optDouble("padding", 0.0)?.toFloat()?.takeIf { !it.isNaN() && it > 0f }?.dp ?: 0.dp
    val gap = style?.optDouble("gap", 8.0)?.toFloat()?.takeIf { !it.isNaN() }?.dp ?: 8.dp
    val radius = style?.optDouble("radius", 16.0)?.toFloat()?.takeIf { !it.isNaN() }?.dp ?: 16.dp

    fun resolveTemplate(raw: String): String {
        return Regex("""\{\{\s*state\.([A-Za-z0-9_.-]+)\s*\}\}""").replace(raw) { m ->
            val key = m.groupValues[1]
            stateMap[key]?.toString().orEmpty()
        }
    }

    when (type) {
        "column" -> {
            Column(
                modifier = Modifier.fillMaxWidth().padding(pad),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                val children = node.optJSONArray("children") ?: JSONArray()
                for (i in 0 until children.length()) {
                    children.optJSONObject(i)?.let { RenderDslNode(it, stateMap, onAction) }
                }
            }
        }
        "row" -> {
            Row(
                modifier = Modifier.fillMaxWidth().padding(pad),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val children = node.optJSONArray("children") ?: JSONArray()
                for (i in 0 until children.length()) {
                    children.optJSONObject(i)?.let { child ->
                        val w = child.optJSONObject("style")?.optDouble("weight", 0.0)?.toFloat() ?: 0f
                        Box(if (w > 0f) Modifier.weight(w) else Modifier) {
                            RenderDslNode(child, stateMap, onAction)
                        }
                    }
                }
            }
        }
        "card" -> {
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = radius,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(if (pad > 0.dp) pad else 14.dp),
                    verticalArrangement = Arrangement.spacedBy(gap),
                ) {
                    val children = node.optJSONArray("children") ?: JSONArray()
                    for (i in 0 until children.length()) {
                        children.optJSONObject(i)?.let { RenderDslNode(it, stateMap, onAction) }
                    }
                }
            }
        }
        "text" -> {
            val fontSize = style?.optDouble("fontSize", 14.0)?.toFloat()?.takeIf { !it.isNaN() }?.sp ?: 14.sp
            val weightNum = style?.optInt("weight", 400) ?: 400
            val fg = parsePlugin2Color(
                style?.optString("foreground"),
                MiuixTheme.colorScheme.primary,
                MiuixTheme.colorScheme.surface,
                MiuixTheme.colorScheme.onSurface,
            ) ?: MiuixTheme.colorScheme.onSurface
            Text(
                text = resolveTemplate(node.optString("text")),
                fontSize = fontSize,
                fontWeight = if (weightNum >= 600) FontWeight.SemiBold else FontWeight.Normal,
                color = fg,
            )
        }
        "badge" -> {
            val label = resolveTemplate(node.optString("text"))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.14f))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.primary)
            }
        }
        "button" -> {
            val label = resolveTemplate(node.optString("text", "确定"))
            val onClick = node.optJSONObject("onClick")
            Button(
                onClick = { onClick?.let(onAction) },
            ) {
                Text(label)
            }
        }
        "textField" -> {
            val stateKey = node.optString("bindState").ifBlank { "input" }
            val currentVal = stateMap[stateKey]?.toString().orEmpty()
            TextField(
                value = currentVal,
                onValueChange = { stateMap[stateKey] = it },
                label = node.optString("placeholder"),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        "switch" -> {
            val stateKey = node.optString("bindState").ifBlank { "enabled" }
            val checked = stateMap[stateKey] as? Boolean ?: stateMap[stateKey]?.toString()?.toBooleanStrictOrNull() ?: false
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(resolveTemplate(node.optString("text")), fontSize = 14.sp)
                Switch(checked = checked, onCheckedChange = { stateMap[stateKey] = it })
            }
        }
        "divider" -> HorizontalDivider()
        "spacer" -> Spacer(Modifier.height(style?.optDouble("height", 8.0)?.toFloat()?.dp ?: 8.dp))
    }
}
