package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.data.repository.NexoArtifactAccess
import io.github.mangi.nexo.data.repository.NexoArtifactMedia
import io.github.mangi.nexo.ui.screens.artwork.NexoWebArtworkActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import io.github.mangi.nexo.ui.components.NexoWindowDialog as WindowDialog

/** Subject files share the same bounded viewers as message attachments. */
@Composable
internal fun SubjectArtifactPreview(artifactId: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var source by remember(artifactId) { mutableStateOf<NexoAttachmentSource?>(null) }
    var error by remember(artifactId) { mutableStateOf<String?>(null) }
    val dismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(artifactId) {
        try {
            source = withContext(Dispatchers.IO) {
                val access = NexoArtifactAccess(context)
                val record = access.record(artifactId) ?: error("文件记录已不存在")
                val uri = access.readableUri(artifactId) ?: error("文件已不可读取")
                val mime = NexoArtifactMedia.mimeType(record.mediaType, record.label, record.path)
                NexoAttachmentSource(uri, record.label, mime, record.sizeBytes, artifactId,
                    validate = { NexoArtifactAccess(context).readableUri(artifactId) == uri })
            }
            val loaded = source
            if (loaded != null && NexoArtifactMedia.kind(loaded.mime, loaded.label) == NexoArtifactMedia.Kind.HTML) {
                NexoWebArtworkActivity.openArtifact(context, artifactId)
                dismiss()
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.localizedMessage ?: "文件暂不可预览" }
    }
    val loaded = source
    when {
        error != null || loaded == null -> WindowDialog(show = true, title = loaded?.label ?: "文件预览", onDismissRequest = onDismiss) {
            Text(error ?: "正在读取文件…", Modifier.padding(16.dp))
            NexoCompactAction("关闭", onClick = onDismiss)
        }
        NexoArtifactMedia.kind(loaded.mime, loaded.label) == NexoArtifactMedia.Kind.IMAGE ->
            NexoImagePreview(loaded.uri, loaded.label, show = true, onDismiss = onDismiss, artifactId = artifactId)
        NexoArtifactMedia.kind(loaded.mime, loaded.label) == NexoArtifactMedia.Kind.HTML -> Unit
        NexoArtifactMedia.kind(loaded.mime, loaded.label) in setOf(NexoArtifactMedia.Kind.AUDIO, NexoArtifactMedia.Kind.VIDEO) ->
            WindowDialog(show = true, title = loaded.label, onDismissRequest = onDismiss) {
                Column(Modifier.fillMaxWidth().heightIn(max = 560.dp)) {
                    NexoAttachmentContent(loaded, Modifier.fillMaxWidth())
                    NexoCompactAction("关闭", onClick = onDismiss)
                }
            }
        else -> NexoBoundedFilePreview(loaded, onDismiss)
    }
}
