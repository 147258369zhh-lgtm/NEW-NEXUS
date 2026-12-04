package io.github.zhh_lgtm.nexo.ui.providers

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

enum class LocalModelSlotCategory { TEXT, VISION, ASR, TTS, EMBEDDING }

@Immutable
data class LocalModelSlotItem(
    val id: String,
    val name: String,
    val detail: String,
    val running: Boolean,
    val starting: Boolean,
    val failed: Boolean,
)

@Immutable
data class LocalModelSlotState(
    val category: LocalModelSlotCategory,
    val title: String,
    val subtitle: String,
    val items: List<LocalModelSlotItem>,
    val selectedId: String?,
    val busy: Boolean,
)

/** Multi-slot overview allowing text, vision, ASR, TTS, and embedding runtimes to load independently. */
@Composable
fun LocalModelSlotBoard(
    slots: List<LocalModelSlotState>,
    onSelect: (LocalModelSlotCategory, String) -> Unit,
    onToggleStartStop: (LocalModelSlotCategory, String, Boolean) -> Unit,
    onBrowseCatalog: (LocalModelSlotCategory) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        slots.forEachIndexed { index, slot ->
            val currentItem = slot.items.firstOrNull { it.running }
                ?: slot.items.firstOrNull { it.id == slot.selectedId }
                ?: slot.items.firstOrNull()
            val status = when {
                currentItem?.starting == true -> ModelConnectivityStatus.PROBING
                currentItem?.running == true -> ModelConnectivityStatus.VERIFIED
                currentItem?.failed == true -> ModelConnectivityStatus.FAILED
                else -> ModelConnectivityStatus.UNCHECKED
            }
            if (index > 0) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .height(0.6.dp)
                        .background(colors.dividerLine.copy(alpha = 0.2f)),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !slot.busy) {
                        if (currentItem == null) {
                            onBrowseCatalog(slot.category)
                        } else if (slot.items.size > 1) {
                            val currentIdx = slot.items.indexOfFirst { it.id == currentItem.id }
                            val nextItem = slot.items[(currentIdx + 1) % slot.items.size]
                            onSelect(slot.category, nextItem.id)
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ModelConnectivityDot(
                    status = status,
                    contentDescription = currentItem?.name ?: slot.title,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = slot.title,
                            style = MiuixTheme.textStyles.body2,
                            fontWeight = FontWeight.Medium,
                            color = colors.onSurface,
                        )
                        if (slot.items.size > 1 && currentItem != null) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(colors.secondaryContainer)
                                    .padding(horizontal = 6.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    text = "${slot.items.indexOfFirst { it.id == currentItem.id }.coerceAtLeast(0) + 1}/${slot.items.size} 切换",
                                    style = MiuixTheme.textStyles.footnote2,
                                    color = colors.primary,
                                )
                            }
                        }
                    }
                    Text(
                        text = currentItem?.let {
                            if (it.detail.isNotBlank()) "${it.name} · ${it.detail}" else it.name
                        } ?: slot.subtitle,
                        style = MiuixTheme.textStyles.footnote2,
                        color = colors.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier)
                if (currentItem == null) {
                    TextButton(
                        text = "下载",
                        enabled = !slot.busy,
                        onClick = { onBrowseCatalog(slot.category) },
                        minHeight = 32.dp,
                        minWidth = 0.dp,
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    )
                } else {
                    TextButton(
                        text = when {
                            currentItem.starting -> "加载中"
                            currentItem.running -> "停止"
                            else -> "加载"
                        },
                        enabled = !slot.busy && !currentItem.starting,
                        onClick = { onToggleStartStop(slot.category, currentItem.id, currentItem.running) },
                        minHeight = 32.dp,
                        minWidth = 0.dp,
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}
