package io.github.zhh_lgtm.nexo.ui.providers

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Order matches the model library filter saved by the host. */
enum class LocalCatalogKind { TEXT, TTS, ASR, VISION, EMBEDDING }

enum class LocalCatalogTier { LIGHT, BALANCED, HIGH, LARGE }

data class LocalCatalogCandidate(
    val id: String,
    val tier: LocalCatalogTier,
    val kind: LocalCatalogKind,
    val input: Set<String>,
    val output: Set<String>,
    val installed: Boolean,
    val recommendedForDevice: Boolean,
    val format: String,
    val size: String,
) {
    internal fun matches(filter: LocalCatalogKind): Boolean = when (filter) {
        LocalCatalogKind.TEXT -> "text" in input && "text" in output
        LocalCatalogKind.TTS -> "text" in input && "audio" in output
        LocalCatalogKind.ASR -> "audio" in input && ("text" in output || "keyword" in output || "speaker_embedding" in output)
        LocalCatalogKind.VISION -> "image" in input
        LocalCatalogKind.EMBEDDING -> "embedding" in output
    }
}

@Immutable
data class LocalCatalogLabels(val title: String, val empty: String, val installed: String, val download: String, val start: String)

/** Retains the host theme and shared controls; the catalog decides what and when to render. */
interface LocalCatalogChrome {
    @Composable fun Section(title: String, content: @Composable ColumnScope.() -> Unit)
    @Composable fun Badge(text: String)
    @Composable fun Progress(modifier: Modifier)
    @Composable fun Action(icon: ImageVector, description: String, enabled: Boolean, iconOnly: Boolean, onClick: () -> Unit)
}

internal enum class LocalCatalogAction { Downloading, Start, Download }
internal data class LocalCatalogRowState(val action: LocalCatalogAction, val enabled: Boolean)
internal data class LocalCatalogGroup(val tier: LocalCatalogTier?, val rows: List<LocalCatalogCandidate>)

internal fun groupLocalCatalog(candidates: List<LocalCatalogCandidate>, filter: LocalCatalogKind): List<LocalCatalogGroup> {
    val rows = candidates.filter { it.matches(filter) }
    if (rows.isEmpty()) return emptyList()
    return if (filter == LocalCatalogKind.TEXT) {
        val tiers = rows.groupBy(LocalCatalogCandidate::tier)
        LocalCatalogTier.entries.mapNotNull { tier -> tiers[tier]?.let { LocalCatalogGroup(tier, it) } }
    } else listOf(LocalCatalogGroup(null, rows))
}

internal fun LocalCatalogCandidate.rowState(busy: Boolean, downloadInProgress: Boolean, activeDownloadId: String?): LocalCatalogRowState {
    val downloading = activeDownloadId == id
    val action = when {
        downloading -> LocalCatalogAction.Downloading
        installed -> LocalCatalogAction.Start
        else -> LocalCatalogAction.Download
    }
    return LocalCatalogRowState(action, !downloading && !busy && (installed || !downloadInProgress))
}

@Composable
fun LocalModelCatalogContent(
    candidates: List<LocalCatalogCandidate>,
    filter: LocalCatalogKind,
    downloadInProgress: Boolean,
    activeDownloadPresetId: String?,
    busy: Boolean,
    labels: LocalCatalogLabels,
    titleFor: @Composable (String) -> String,
    kindLabel: @Composable (LocalCatalogKind) -> String,
    tierLabel: @Composable (LocalCatalogTier) -> String,
    kindIcon: (LocalCatalogKind) -> ImageVector,
    startIcon: ImageVector,
    downloadIcon: ImageVector,
    onDownload: (String) -> Unit,
    onStart: (String) -> Unit,
    chrome: LocalCatalogChrome,
) {
    val groups = remember(candidates, filter) { groupLocalCatalog(candidates, filter) }
    chrome.Section(labels.title) {
        groups.forEach { group ->
            group.tier?.let { tier ->
                Text(
                    text = tierLabel(tier),
                    style = MiuixTheme.textStyles.footnote1,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(start = 20.dp, top = 10.dp, bottom = 2.dp),
                )
            }
            group.rows.forEach { candidate ->
                val row = candidate.rowState(busy, downloadInProgress, activeDownloadPresetId)
                LocalCatalogModelRow(candidate, row, labels, { titleFor(candidate.id) }, kindLabel, kindIcon(candidate.kind),
                    startIcon, downloadIcon, chrome, onClick = {
                        if (row.enabled) when (row.action) {
                            LocalCatalogAction.Start -> onStart(candidate.id)
                            LocalCatalogAction.Download -> onDownload(candidate.id)
                            LocalCatalogAction.Downloading -> Unit
                        }
                    })
            }
        }
        if (groups.isEmpty()) BasicComponent(title = labels.empty)
    }
}

@Composable
private fun LocalCatalogModelRow(
    candidate: LocalCatalogCandidate,
    row: LocalCatalogRowState,
    labels: LocalCatalogLabels,
    title: @Composable () -> String,
    kindLabel: @Composable (LocalCatalogKind) -> String,
    icon: ImageVector,
    startIcon: ImageVector,
    downloadIcon: ImageVector,
    chrome: LocalCatalogChrome,
    onClick: () -> Unit,
) {
    BasicComponent(
        modifier = Modifier.fillMaxWidth().clickable(enabled = row.enabled) {
            onClick()
        },
        startAction = {
            Box(
                modifier = Modifier
                    .padding(end = 10.dp)
                    .size(36.dp)
                    .squircleSurface(MiuixTheme.colorScheme.secondaryContainer, 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.size(19.dp),
                )
            }
        },
        endActions = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                chrome.Badge(
                    when {
                        candidate.installed -> labels.installed
                        candidate.recommendedForDevice -> "本机推荐"
                        else -> kindLabel(candidate.kind)
                    },
                )
                when {
                    row.action == LocalCatalogAction.Downloading -> chrome.Progress(Modifier.size(38.dp))
                    row.action == LocalCatalogAction.Start -> chrome.Action(
                        icon = startIcon,
                        description = if (candidate.kind == LocalCatalogKind.EMBEDDING) "启动并检查" else labels.start,
                        enabled = row.enabled,
                        iconOnly = false,
                        onClick = onClick,
                    )
                    else -> chrome.Action(
                        icon = downloadIcon,
                        description = labels.download,
                        iconOnly = true,
                        enabled = row.enabled,
                        onClick = onClick,
                    )
                }
            }
        },
    ) {
        Text(
            text = title(),
            style = MiuixTheme.textStyles.body2,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "${candidate.size} · ${candidate.format}",
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}
