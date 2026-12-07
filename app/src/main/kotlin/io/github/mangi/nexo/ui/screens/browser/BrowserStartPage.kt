package io.github.mangi.nexo.ui.screens.browser

import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import io.github.mangi.nexo.ui.components.NexoChoiceChip
import io.github.mangi.nexo.ui.components.NexoSettingsCard
import io.github.mangi.nexo.ui.components.nexoGlassSurface
import io.github.mangi.nexo.ui.components.smoothShape
import kotlin.math.absoluteValue
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val SpeedDialPalette = listOf(
    Color(0xFF3B82F6),
    Color(0xFF0EA5E9),
    Color(0xFF6366F1),
    Color(0xFF10B981),
    Color(0xFFF59E0B),
    Color(0xFFEC4899),
    Color(0xFF8B5CF6),
    Color(0xFF14B8A6),
)

/**
 * Native Browser Start Page rendered whenever the active tab has no committed web URL.
 * Adaptive to both Liquid Glass and Pure Classic materials.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun BrowserStartPage(
    library: BrowserLibraryState,
    searchEngineLabel: String,
    adBlockEnabled: Boolean,
    darkWebEnabled: Boolean,
    onFocusSearch: () -> Unit,
    onChooseSearchEngine: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onAddBookmark: () -> Unit,
    onRemoveBookmark: (BrowserBookmark) -> Unit,
    onOpenBookmarksHistory: () -> Unit,
    onScanQr: () -> Unit,
    onToggleAdBlock: () -> Unit,
    onToggleDarkWeb: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val tokens = LocalNexoDesignTokens.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 1. Minimalist Hero + Interactive Search Pill
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(colors.primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Text(
                    text = "Nexo 浏览器",
                    style = MiuixTheme.textStyles.title3,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(smoothShape(24.dp))
                    .then(
                        if (tokens.skin.isGlass) {
                            Modifier.nexoGlassSurface(cornerRadius = 24.dp, elevated = true)
                        } else {
                            Modifier
                                .background(tokens.surfaceElevated, smoothShape(24.dp))
                                .border(1.dp, colors.outline.copy(alpha = 0.16f), smoothShape(24.dp))
                        },
                    )
                    .clickable(onClick = onFocusSearch)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "搜索内容或输入网址…",
                        style = MiuixTheme.textStyles.body2,
                        color = colors.onSurfaceVariantSummary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(
                        modifier = Modifier
                            .clip(smoothShape(12.dp))
                            .background(colors.primary.copy(alpha = 0.12f))
                            .clickable(onClick = onChooseSearchEngine)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = searchEngineLabel,
                            style = MiuixTheme.textStyles.footnote2,
                            color = colors.primary,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }

        // 2. Quick Feature Chips
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NexoChoiceChip(
                text = "书签与历史",
                selected = false,
                onClick = onOpenBookmarksHistory,
            )
            NexoChoiceChip(
                text = "扫二维码",
                selected = false,
                onClick = onScanQr,
            )
            NexoChoiceChip(
                text = if (adBlockEnabled) "广告拦截：开" else "广告拦截：关",
                selected = adBlockEnabled,
                onClick = onToggleAdBlock,
            )
            NexoChoiceChip(
                text = if (darkWebEnabled) "网页深色：开" else "网页深色：关",
                selected = darkWebEnabled,
                onClick = onToggleDarkWeb,
            )
        }

        // 3. Speed Dial Bookmarks Grid (4 per row)
        NexoSettingsCard(Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bookmarks,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "快速访问",
                        style = MiuixTheme.textStyles.body2,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "长按可移除",
                        style = MiuixTheme.textStyles.footnote2,
                        color = colors.onSurfaceVariantSummary,
                    )
                }

                val tiles = library.bookmarks.take(11)
                val rows = (tiles + listOf<BrowserBookmark?>(null)).chunked(4)
                rows.forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowItems.forEach { item ->
                            if (item == null) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(smoothShape(14.dp))
                                        .clickable(onClick = onAddBookmark)
                                        .padding(vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(smoothShape(14.dp))
                                            .background(colors.primary.copy(alpha = 0.10f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Add,
                                            contentDescription = "添加快捷方式",
                                            tint = colors.primary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                    Text(
                                        text = "添加",
                                        style = MiuixTheme.textStyles.footnote2,
                                        color = colors.onSurfaceVariantSummary,
                                        maxLines = 1,
                                    )
                                }
                            } else {
                                val accent = SpeedDialPalette[item.url.hashCode().absoluteValue % SpeedDialPalette.size]
                                val monogram = item.title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "W"
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(smoothShape(14.dp))
                                        .combinedClickable(
                                            onClick = { onOpenUrl(item.url) },
                                            onLongClick = { onRemoveBookmark(item) },
                                        )
                                        .padding(vertical = 8.dp, horizontal = 2.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(smoothShape(14.dp))
                                            .background(accent.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = monogram,
                                            style = MiuixTheme.textStyles.main,
                                            fontWeight = FontWeight.Bold,
                                            color = accent,
                                        )
                                    }
                                    Text(
                                        text = item.title,
                                        style = MiuixTheme.textStyles.footnote2,
                                        color = colors.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                        repeat(4 - rowItems.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // 4. Recent History Section
        if (library.history.isNotEmpty()) {
            NexoSettingsCard(Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "最近访问",
                            style = MiuixTheme.textStyles.body2,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "全部",
                            style = MiuixTheme.textStyles.footnote1,
                            color = colors.primary,
                            modifier = Modifier
                                .clip(smoothShape(8.dp))
                                .clickable(onClick = onOpenBookmarksHistory)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    library.history.take(5).forEach { entry ->
                        val host = runCatching { Uri.parse(entry.url).host }.getOrNull().orEmpty().ifBlank { entry.url }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(smoothShape(10.dp))
                                .clickable { onOpenUrl(entry.url) }
                                .padding(horizontal = 6.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = entry.title,
                                    style = MiuixTheme.textStyles.body2,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = host,
                                    style = MiuixTheme.textStyles.footnote2,
                                    color = colors.onSurfaceVariantSummary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Subtle privacy & AI hint footer
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = if (adBlockEnabled) Icons.Rounded.Shield else Icons.Rounded.DarkMode,
                contentDescription = null,
                tint = colors.onSurfaceVariantSummary,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = "浏览任意网页时可一键开启阅读模式、剪藏到知识库或直接问 Nexo",
                style = MiuixTheme.textStyles.footnote2,
                color = colors.onSurfaceVariantSummary,
            )
        }
        Spacer(Modifier.height(12.dp))
    }
}
