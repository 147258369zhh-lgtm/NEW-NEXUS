package io.github.mangi.nexo.ui.pages.providers

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.agent.connector.WorkBuddyConnection
import io.github.mangi.nexo.ui.components.MiuixScaffoldPage
import io.github.mangi.nexo.ui.components.NexoSettingsArrowPreference
import io.github.mangi.nexo.ui.components.NexoSettingsGroup
import io.github.mangi.nexo.ui.components.NexoTextField
import io.github.mangi.nexo.ui.components.NexoTextButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent

@Composable
internal fun WorkBuddyScreen(origin: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val service = remember(context, origin) { WorkBuddyConnection(context, origin) }
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf<Job?>(null) }
    var connected by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var tasks by remember { mutableStateOf<List<WorkBuddyConnection.Task>>(emptyList()) }
    fun launch(action: suspend () -> Unit) {
        if (working?.isActive == true) return
        working = scope.launch {
            try { action() }
            catch (_: TimeoutCancellationException) { status = "授权已超时" }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { status = "未确认成功，请刷新任务或重新授权" }
        }
    }
    LaunchedEffect(service) {
        try {
            connected = service.hasConnection()
            if (connected) tasks = service.tasks()
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { status = "暂时无法读取任务，可重新授权" }
    }
    MiuixScaffoldPage(title = "WorkBuddy", onBack = onBack) {
        item("workbuddy_connection") {
            ProviderSection(if (connected) "云端任务" else "账号授权") {
                NexoSettingsArrowPreference(title = if (connected) "重新授权" else "浏览器登录", onClick = {
                    launch {
                        status = "正在打开授权页"
                        val attempt = service.begin()
                        val error = openProviderAccountLink(context, attempt.page)
                        if (error != null) status = error else {
                            status = "在浏览器授权后返回"
                            tasks = service.finish(attempt)
                            connected = true
                            status = ""
                        }
                    }
                })
                if (connected) {
                    NexoSettingsArrowPreference(title = "刷新任务", onClick = { launch { tasks = service.tasks(); status = "" } })
                    NexoSettingsArrowPreference(title = "断开连接", onClick = {
                        launch {
                            service.disconnect()
                            connected = service.hasConnection()
                            tasks = if (connected) service.tasks() else emptyList()
                            status = ""
                        }
                    })
                }
                if (status.isNotBlank()) BasicComponent(title = status)
            }
        }
        if (connected) item("workbuddy_submit") {
            NexoSettingsGroup {
                Column(Modifier.padding(12.dp)) {
                    NexoTextField(prompt, { prompt = it.take(2_000) }, label = "云端任务指令")
                    NexoTextButton("提交到 WorkBuddy", enabled = prompt.isNotBlank() && working?.isActive != true, onClick = {
                        val instruction = prompt
                        launch {
                            val created = service.submit(instruction)
                            tasks = (listOf(created) + tasks).distinctBy { it.id }.take(10)
                            prompt = ""
                            status = "任务已提交"
                        }
                    })
                }
            }
        }
        if (tasks.isNotEmpty()) item("workbuddy_tasks") {
            ProviderSection("最近任务") {
                tasks.forEach { task -> BasicComponent(title = task.name.ifBlank { task.id }, summary = workBuddyStatus(task.status)) }
            }
        }
    }
}

private fun workBuddyStatus(status: String) = when (status.lowercase()) {
    "creating", "idle" -> "等待执行"
    "planning", "working" -> "执行中"
    "pending" -> "等待输入"
    "completed" -> "已完成"
    "failed" -> "失败"
    "archived", "deleted" -> "已结束"
    else -> "状态未识别"
}
