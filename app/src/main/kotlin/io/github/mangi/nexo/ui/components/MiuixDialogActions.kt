package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.R
import io.github.mangi.nexo.ui.app.LocalAppearanceSettings
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 弹窗共用操作区：常规宽度左右排列，窄屏或大字体纵向排列，保证文字和触控空间。
 *
 * @param confirmText 确认按钮文案。
 * @param onCancel 取消回调。
 * @param onConfirm 确认回调。
 * @param modifier 根修饰符。
 * @param cancelText 取消按钮文案。
 * @param cancelEnabled 取消按钮是否可用。
 * @param confirmEnabled 确认按钮是否可用。
 * @param destructive 确认是否为破坏性操作（使用 error 配色）。
 */
@Composable
fun MiuixDialogActions(
    confirmText: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    cancelText: String? = null,
    cancelEnabled: Boolean = true,
    confirmEnabled: Boolean = true,
    destructive: Boolean = false,
) {
    val tokens = LocalNexoDesignTokens.current
    val appearance = LocalAppearanceSettings.current
    val btnRadius = (16f * appearance.buttonCornerScale.coerceIn(0.4f, 1.6f)).dp
    val btnMinH = (48f * appearance.buttonHeightScale.coerceIn(0.82f, 1.22f)).dp
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(0.8.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, MiuixTheme.colorScheme.dividerLine.copy(alpha = 0.28f), Color.Transparent),
                    ),
                ),
        )
        Spacer(Modifier.height(12.dp))
        val cancelButton: @Composable (Modifier) -> Unit = { buttonModifier ->
            NexoTextButton(
                text = cancelText ?: stringResource(R.string.action_cancel),
                onClick = onCancel,
                enabled = cancelEnabled,
                cornerRadius = btnRadius,
                minHeight = btnMinH,
                modifier = buttonModifier.heightIn(min = btnMinH),
            )
        }
        val confirmButton: @Composable (Modifier) -> Unit = { buttonModifier ->
            NexoTextButton(
                text = confirmText,
                onClick = onConfirm,
                enabled = confirmEnabled,
                cornerRadius = btnRadius,
                minHeight = btnMinH,
                modifier = buttonModifier.heightIn(min = btnMinH),
                colors = if (destructive) {
                    ButtonDefaults.textButtonColorsPrimary(
                        color = MiuixTheme.colorScheme.error,
                        textColor = MiuixTheme.colorScheme.onError,
                    )
                } else ButtonDefaults.textButtonColorsPrimary(),
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 320.dp || LocalDensity.current.fontScale >= 1.3f) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    cancelButton(Modifier.fillMaxWidth())
                    confirmButton(Modifier.fillMaxWidth())
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(tokens.dialogActionSpacing)) {
                    cancelButton(Modifier.weight(1f))
                    confirmButton(Modifier.weight(1f))
                }
            }
        }
    }
}
