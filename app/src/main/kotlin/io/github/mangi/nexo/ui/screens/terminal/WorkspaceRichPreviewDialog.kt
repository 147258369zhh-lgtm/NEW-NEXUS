package io.github.mangi.nexo.ui.screens.terminal

import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.R
import io.github.mangi.nexo.data.repository.NexoArtifactMedia
import io.github.mangi.nexo.ui.app.WorkspaceEntry
import io.github.mangi.nexo.ui.app.WorkspaceFileStore
import io.github.mangi.nexo.ui.app.WorkspacePreview
import io.github.mangi.nexo.ui.components.DocumentCardKind
import io.github.mangi.nexo.ui.components.NexoAttachmentContent
import io.github.mangi.nexo.ui.components.NexoAttachmentSource
import io.github.mangi.nexo.ui.components.NexoBoundedFilePreview
import io.github.mangi.nexo.ui.components.NexoCompactAction
import io.github.mangi.nexo.ui.components.NexoImagePreview
import io.github.mangi.nexo.ui.components.NexoMonospace
import io.github.mangi.nexo.ui.components.NexoWindowDialog as WindowDialog
import io.github.mangi.nexo.ui.components.classifyDocumentKind
import io.github.mangi.nexo.ui.components.isOfficeDocumentKind
import java.io.File
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Unified multimedia & document preview dialog for Workspace ("文件与文件夹"). */
@Composable
internal fun WorkspaceRichPreviewDialog(
    entry: WorkspaceEntry,
    store: WorkspaceFileStore,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mime = remember(entry.path) { store.mimeType(entry.path) }
    val mediaKind = remember(mime, entry.name) { NexoArtifactMedia.kind(mime, entry.name) }
    val docKind = remember(mime, entry.name) { classifyDocumentKind(mime, entry.name) }
    var localFile by remember(entry.path) { mutableStateOf<File?>(null) }
    var fileResolved by remember(entry.path) { mutableStateOf(false) }
    var preview by remember(entry.path) { mutableStateOf<WorkspacePreview?>(null) }
    var failed by remember(entry.path) { mutableStateOf(false) }

    val useRichPreview = mediaKind == NexoArtifactMedia.Kind.IMAGE ||
        mediaKind == NexoArtifactMedia.Kind.VIDEO ||
        mediaKind == NexoArtifactMedia.Kind.AUDIO ||
        docKind == DocumentCardKind.PDF ||
        isOfficeDocumentKind(docKind) ||
        mime in setOf("application/zip", "text/csv", "text/tab-separated-values", "application/json")

    LaunchedEffect(entry.path, useRichPreview) {
        fileResolved = false
        failed = false
        try {
            val resolved = store.resolveLocalFile(entry.path)
            localFile = resolved
            fileResolved = true
            if (!useRichPreview || resolved == null) {
                preview = store.preview(entry.path)
            }
        } catch (_: Throwable) {
            fileResolved = true
            failed = true
        }
    }

    val resolvedFile = localFile
    val attachmentSource = remember(resolvedFile, entry.name, mime, entry.size) {
        resolvedFile?.let { file ->
            NexoAttachmentSource(
                uri = Uri.fromFile(file).toString(),
                label = entry.name,
                mime = mime,
                byteCount = entry.size.takeIf { it > 0L } ?: file.length(),
                validate = { file.isFile && file.canRead() },
            )
        }
    }

    if (fileResolved && attachmentSource != null) {
        if (mediaKind == NexoArtifactMedia.Kind.IMAGE) {
            NexoImagePreview(
                uri = attachmentSource.uri,
                label = entry.name,
                show = true,
                onDismiss = onDismiss,
                attachmentSource = attachmentSource,
            )
            return
        }
        if (docKind == DocumentCardKind.PDF ||
            mime in setOf("application/zip", "text/csv", "text/tab-separated-values", "application/json")
        ) {
            NexoBoundedFilePreview(source = attachmentSource, dismiss = onDismiss)
            return
        }
        if (mediaKind == NexoArtifactMedia.Kind.VIDEO ||
            mediaKind == NexoArtifactMedia.Kind.AUDIO ||
            isOfficeDocumentKind(docKind)
        ) {
            WindowDialog(
                show = true,
                title = entry.name,
                summary = Formatter.formatShortFileSize(context, attachmentSource.byteCount ?: entry.size),
                onDismissRequest = onDismiss,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    NexoAttachmentContent(source = attachmentSource)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        NexoCompactAction(text = stringResource(R.string.action_close), onClick = onDismiss)
                    }
                }
            }
            return
        }
    }

    WindowDialog(
        show = true,
        title = entry.name,
        summary = Formatter.formatShortFileSize(context, entry.size),
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val current = preview
            when {
                failed -> Text(
                    stringResource(R.string.capability_workspace_preview_failed),
                    color = MiuixTheme.colorScheme.error,
                    style = MiuixTheme.textStyles.body2,
                )
                current == null -> Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center,
                ) { InfiniteProgressIndicator(size = 24.dp) }
                current.binary -> {
                    Text(
                        stringResource(R.string.capability_workspace_preview_binary),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.body2,
                    )
                    if (attachmentSource != null) {
                        NexoCompactAction(
                            text = "用外部应用打开",
                            selected = true,
                            onClick = { scope.launch { runCatching { attachmentSource.launch(context, share = false) } } },
                        )
                    }
                }
                else -> SelectionContainer {
                    Text(
                        text = current.text.ifEmpty { stringResource(R.string.capability_workspace_preview_empty) },
                        style = MiuixTheme.textStyles.body2.copy(fontFamily = NexoMonospace),
                        color = MiuixTheme.colorScheme.onBackground,
                    )
                }
            }
            if (current?.truncated == true) {
                Text(
                    text = stringResource(R.string.capability_workspace_preview_truncated),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}
