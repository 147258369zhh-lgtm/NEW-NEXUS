package io.github.mangi.nexo.ui.pages.providers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.data.model.OnlineImageGenerationConfig
import io.github.mangi.nexo.data.repository.CloudToolsSettingsRepository
import io.github.mangi.nexo.ui.components.MiuixScaffoldPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import io.github.mangi.nexo.ui.components.NexoTextButton as TextButton

/** This entry is only visible while an existing, separately billed connection is active. */
@Composable
internal fun OnlineImageSettingsPage(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var config by remember { mutableStateOf<OnlineImageGenerationConfig?>(null) }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        try { config = CloudToolsSettingsRepository.settings().onlineImage }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { message = "读取失败，请返回后重试。" }
    }
    MiuixScaffoldPage(title = "已有图片连接", onBack = onBack) {
        item(key = "image_connection") {
            ProviderSection(title = "独立文生图连接") {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("图片模型现在统一使用所属提供商的 API Key；请在模型策略里选择默认生图和改图。")
                    config?.let { Text("旧连接：${it.model}") }
                    message?.let { Text(it) }
                    TextButton(text = if (saving) "关闭中" else "关闭旧连接", enabled = config?.enabled == true && !saving,
                        onClick = {
                            val expected = config ?: return@TextButton
                            saving = true
                            scope.launch {
                                try {
                                    CloudToolsSettingsRepository.disableOnlineImage(expected)
                                    config = expected.copy(enabled = false)
                                    message = "已关闭，之后不会再走这个独立接口。"
                                } catch (cancelled: CancellationException) { throw cancelled }
                                catch (_: Exception) { message = "关闭失败，请返回后重试。" }
                                finally { saving = false }
                            }
                        })
                }
            }
        }
    }
}
