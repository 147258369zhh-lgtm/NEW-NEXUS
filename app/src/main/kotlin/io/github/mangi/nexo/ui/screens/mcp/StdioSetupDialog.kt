package io.github.mangi.nexo.ui.screens.mcp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.data.model.McpCredential
import io.github.mangi.nexo.data.repository.McpServerRepository
import io.github.mangi.nexo.ui.components.MiuixDialogActions
import io.github.mangi.nexo.ui.components.NexoTextField
import io.github.mangi.nexo.ui.components.NexoWindowDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun StdioSetupDialog(entry: ConnectorCatalogEntry, onDismiss: () -> Unit, onSaved: (String) -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var preset by remember(entry.id) { mutableStateOf<StdioPreset?>(null) }
    var target by remember(entry.id) { mutableStateOf("debian") }
    var projectId by remember(entry.id) { mutableStateOf("") }
    var error by remember(entry.id) { mutableStateOf<String?>(null) }
    var saving by remember(entry.id) { mutableStateOf(false) }
    val fields = remember(entry.id) { mutableStateMapOf<String, String>() }
    LaunchedEffect(entry.id) {
        try {
            val existing = withContext(Dispatchers.IO) {
                McpPresetServerIds.installedStdio(McpServerRepository.servers(), entry.id)
            }
            if (existing != null) { onSaved(existing.id); return@LaunchedEffect }
            preset = withContext(Dispatchers.IO) { requireNotNull(StdioPresets.read(context)[entry.id]) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { error = "无法读取本地连接配置" }
    }
    NexoWindowDialog(show = true, title = entry.name, onDismissRequest = { if (!saving) onDismiss() }) {
        val recipe = preset
        Column(Modifier.heightIn(max = 390.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (recipe != null) {
                if (entry.id == "playwright") {
                    Text("先在 Linux 工具 → 开发中准备 Debian PRoot 的 Playwright。",
                        style = MiuixTheme.textStyles.body2)
                } else {
                    val runner = if (recipe.runner == "npx") "Node.js / npm" else "Python / uv"
                    Text("使用 PRoot Linux。请先在对应实例安装 $runner 并准备下列软件包；添加不会下载或运行。",
                        style = MiuixTheme.textStyles.body2)
                    Text((listOf(recipe.runner) + recipe.arguments).joinToString(" "), style = MiuixTheme.textStyles.body2)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("debian" to "Debian", "alpine" to "Alpine").forEach { (id, label) ->
                            TextButton(text = if (id == target) "✓ $label" else label, enabled = !saving, onClick = { target = id })
                        }
                    }
                }
                if (recipe.needsProjectId) NexoTextField(projectId, { projectId = it.take(80) }, label = "项目 ID",
                    enabled = !saving, singleLine = true, modifier = Modifier.fillMaxWidth())
                recipe.environmentNames.forEach { name ->
                    val default = recipe.defaults[name]
                    NexoTextField(fields[name] ?: default.orEmpty(), { fields[name] = it.take(8192) },
                        label = if (name in recipe.optional) "$name（可选）" else name, enabled = !saving,
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                        visualTransformation = if (default == null) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                        keyboardOptions = KeyboardOptions(keyboardType = if (default == null) KeyboardType.Password else KeyboardType.Ascii))
                }
            }
            error?.let { Text(it, color = MiuixTheme.colorScheme.error) }
        }
        MiuixDialogActions("添加", cancelEnabled = !saving,
            confirmEnabled = recipe != null && !saving && recipe.required.all { !fields[it].isNullOrBlank() } &&
                (!recipe.needsProjectId || projectId.matches(Regex("[A-Za-z0-9_-]{1,80}"))),
            onCancel = onDismiss, onConfirm = {
                if (recipe != null) {
                    val draft = recipe.draft(entry, target, projectId)
                    val values = recipe.environmentNames.associateWith { fields[it] ?: recipe.defaults[it].orEmpty() }
                        .filterValues(String::isNotEmpty)
                    saving = true
                    scope.launch {
                        try {
                            val saved = withContext(Dispatchers.IO) {
                                McpPresetServerIds.installedStdio(McpServerRepository.servers(), entry.id) ?: try {
                                    if (recipe.environmentNames.isEmpty()) McpServerRepository.addUnconfigured(draft)
                                    else McpServerRepository.addWithCredential(draft, McpCredential.StdioEnvironment(values))
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    McpPresetServerIds.installedStdio(McpServerRepository.servers(), entry.id) ?: throw failure
                                }
                            }
                            onSaved(saved.id)
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { error = "无法保存连接，请检查配置" }
                        finally { saving = false }
                    }
                }
            })
    }
}

