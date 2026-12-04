package io.github.zhh_lgtm.nexo.ui.providers

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

enum class ProviderListStatusTone { Neutral, Positive, Error }

/** Provider details and selection are separate actions. The host supplies its themed surface and branding. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProviderListRow(
    name: String,
    enabled: Boolean,
    selected: Boolean,
    status: String,
    statusTone: ProviderListStatusTone,
    positiveStatusColor: Color,
    modelCount: String,
    onOpen: () -> Unit,
    onDelete: (() -> Unit)?,
    onSelect: () -> Unit,
    surface: @Composable (Modifier, @Composable () -> Unit) -> Unit,
    icon: @Composable () -> Unit,
    selectedBadge: @Composable () -> Unit,
) {
    val opacity = if (enabled) 1f else 0.6f
    surface(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp)
            .combinedClickable(onClick = onOpen, onLongClick = onDelete)
            .graphicsLayer { alpha = opacity },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            icon()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = name,
                        modifier = Modifier.weight(1f),
                        style = MiuixTheme.textStyles.body1,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (selected) selectedBadge()
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = status,
                        style = MiuixTheme.textStyles.footnote2,
                        color = when (statusTone) {
                            ProviderListStatusTone.Positive -> positiveStatusColor
                            ProviderListStatusTone.Error -> MiuixTheme.colorScheme.error
                            ProviderListStatusTone.Neutral -> MiuixTheme.colorScheme.onSurfaceVariantSummary
                        },
                        maxLines = 1,
                    )
                    Text("·", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    Text(
                        modelCount,
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                    )
                }
            }
            Checkbox(
                state = ToggleableState(selected),
                onClick = if (enabled) onSelect else null,
                enabled = enabled,
            )
        }
    }
}
