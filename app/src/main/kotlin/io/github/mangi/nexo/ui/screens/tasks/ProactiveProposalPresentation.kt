package io.github.mangi.nexo.ui.screens.tasks

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.mangi.nexo.fork.tasks.AutomationTriggers
import io.github.mangi.nexo.fork.tasks.ProactiveProposalCategory
import io.github.mangi.nexo.fork.tasks.ProactiveProposalEntity
import io.github.mangi.nexo.fork.tasks.ProactiveProposalRepository
import io.github.mangi.nexo.ui.components.NexoChoiceChip
import io.github.mangi.nexo.ui.components.NexoSettingsCard
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal data class ProactiveActionCopy(
    val primaryButtonLabel: String,
    val sourceLabel: String,
    val effectHint: String,
)

internal data class MusePermissionHealth(
    val calendarGranted: Boolean,
    val notificationListenerGranted: Boolean,
    val usageAccessGranted: Boolean,
    val postNotificationsGranted: Boolean,
) {
    val readyCount: Int
        get() = listOf(
            calendarGranted,
            notificationListenerGranted,
            usageAccessGranted,
            postNotificationsGranted,
        ).count { it }
}

/**
 * Translates raw proactive proposal action types into clear, human-centric copy so the user
 * immediately understands where a card came from and exactly what tapping the primary button does.
 */
internal object ProactiveActionPresentation {
    fun describe(proposal: ProactiveProposalEntity): ProactiveActionCopy {
        val payload = runCatching { JSONObject(proposal.actionPayloadJson) }.getOrDefault(JSONObject())
        val primaryLabel = when (proposal.actionType) {
            ProactiveProposalRepository.ACTION_COPY_CODE -> {
                val code = payload.optString("code").trim()
                if (code.isNotEmpty()) "复制取件码 ${code.take(12)}" else "复制取件码"
            }
            ProactiveProposalRepository.ACTION_OPEN_DIGEST -> "查看简报全文"
            ProactiveProposalRepository.ACTION_PREPARE_MEETING_BRIEF -> "去聊聊会前准备"
            ProactiveProposalRepository.ACTION_OPEN_TRAVEL_BRIEF -> "查看出行清单"
            ProactiveProposalRepository.ACTION_REVIEW_BILL -> "去核对账单"
            ProactiveProposalRepository.ACTION_CREATE_REMINDER_TASK -> "加入定时提醒"
            ProactiveProposalRepository.ACTION_CREATE_ROUTINE_TASK -> "设为每日提醒"
            ProactiveProposalRepository.ACTION_COMMITMENT_FOLLOW_UP -> "去跟进待办"
            ProactiveProposalRepository.ACTION_STATUS_ALERT -> "排查任务异常"
            ProactiveProposalRepository.ACTION_PROACTIVE_CHECK_IN -> "进入今日轻聊"
            ProactiveProposalRepository.ACTION_SCREENSHOT_QUICK_ACTIONS -> "识别截屏信息"
            ProactiveProposalRepository.ACTION_LOCAL_REVIEW_ONLY -> {
                val pluginId = payload.optString("pluginId").trim()
                    .ifBlank { proposal.sourcePackage?.removePrefix("plugin2:")?.trim().orEmpty() }
                if (pluginId.isNotEmpty()) "打开插件页面" else "查看详情"
            }
            else -> "去对话处理"
        }
        val sourceLabel = when {
            proposal.sourcePackage?.startsWith("plugin2:") == true -> "来源：插件 2.0 监控"
            !proposal.sourcePackage.isNullOrBlank() -> "来源：系统通知捕获"
            proposal.parsedCategory() == ProactiveProposalCategory.DIGEST -> "来源：定时晨晚报"
            proposal.parsedCategory() == ProactiveProposalCategory.MEETING -> "来源：系统日历"
            proposal.parsedCategory() == ProactiveProposalCategory.COMMITMENT -> "来源：本地待办任务"
            proposal.parsedCategory() == ProactiveProposalCategory.STATUS_ALERT -> "来源：后台任务监控"
            proposal.parsedCategory() == ProactiveProposalCategory.ROUTINE -> "来源：本地习惯分析"
            proposal.parsedCategory() == ProactiveProposalCategory.NOTEBOOK -> "来源：记事本整理"
            else -> "来源：本地情境感知"
        }
        val effectHint = when (proposal.actionType) {
            ProactiveProposalRepository.ACTION_COPY_CODE -> "仅复制到剪贴板"
            ProactiveProposalRepository.ACTION_OPEN_DIGEST -> "只读展开简报内容"
            ProactiveProposalRepository.ACTION_REVIEW_BILL -> "仅带入对话核对，绝不执行支付"
            ProactiveProposalRepository.ACTION_CREATE_REMINDER_TASK,
            ProactiveProposalRepository.ACTION_CREATE_ROUTINE_TASK,
            -> "写入本地自动任务，受审批模式保护"
            ProactiveProposalRepository.ACTION_LOCAL_REVIEW_ONLY -> "跳转本地页面只读查看"
            else -> "填入对话输入框，由你决定是否发送"
        }
        return ProactiveActionCopy(
            primaryButtonLabel = primaryLabel,
            sourceLabel = sourceLabel,
            effectHint = effectHint,
        )
    }

    fun inspectPermissions(context: Context): MusePermissionHealth {
        val app = context.applicationContext ?: context
        val calendarGranted = ContextCompat.checkSelfPermission(
            app,
            Manifest.permission.READ_CALENDAR,
        ) == PackageManager.PERMISSION_GRANTED
        val listeners = runCatching {
            Settings.Secure.getString(app.contentResolver, "enabled_notification_listeners").orEmpty()
        }.getOrDefault("")
        val notificationListenerGranted = listeners.contains(app.packageName)
        val usageAccessGranted = runCatching { AutomationTriggers.hasUsageAccess(app) }.getOrDefault(false)
        val postNotificationsGranted = runCatching {
            val nm = app.getSystemService(NotificationManager::class.java)
            val channelOk = nm?.areNotificationsEnabled() != false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                channelOk && ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            } else {
                channelOk
            }
        }.getOrDefault(false)
        return MusePermissionHealth(
            calendarGranted = calendarGranted,
            notificationListenerGranted = notificationListenerGranted,
            usageAccessGranted = usageAccessGranted,
            postNotificationsGranted = postNotificationsGranted,
        )
    }

    fun openNotificationListenerSettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun openUsageAccessSettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun openAppNotificationSettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MusePermissionHealthCard(
    health: MusePermissionHealth,
    onRequestCalendar: () -> Unit,
    onOpenNotificationListener: () -> Unit,
    onOpenUsageAccess: () -> Unit,
    onRequestNotifications: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val allReady = health.readyCount == 4
    NexoSettingsCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (allReady) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = if (allReady) colors.primary else colors.onSurfaceVariantSummary,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (allReady) "感知权限已全部就绪 (4/4)" else "感知权限体检 (${health.readyCount}/4 就绪)",
                        style = MiuixTheme.textStyles.body2,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "主动助手 100% 本地确定性运行，不自动执行操作；点击未授权项可一键前往开启",
                        style = MiuixTheme.textStyles.footnote2,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                NexoChoiceChip(
                    text = if (health.calendarGranted) "日历 ✓" else "日历 · 去授权",
                    selected = health.calendarGranted,
                    onClick = { if (!health.calendarGranted) onRequestCalendar() },
                )
                NexoChoiceChip(
                    text = if (health.notificationListenerGranted) "通知语义 ✓" else "通知使用权 · 去开启",
                    selected = health.notificationListenerGranted,
                    onClick = onOpenNotificationListener,
                )
                NexoChoiceChip(
                    text = if (health.postNotificationsGranted) "通知推送 ✓" else "通知推送 · 去开启",
                    selected = health.postNotificationsGranted,
                    onClick = { if (!health.postNotificationsGranted) onRequestNotifications() },
                )
                NexoChoiceChip(
                    text = if (health.usageAccessGranted) "习惯统计 ✓" else "使用情况 · 可选",
                    selected = health.usageAccessGranted,
                    onClick = onOpenUsageAccess,
                )
            }
        }
    }
}
