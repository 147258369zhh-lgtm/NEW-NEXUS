package io.github.mangi.nexo.ui.components

import android.graphics.ImageDecoder
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.agent.workflow.NotebookAiSource
import io.github.mangi.nexo.agent.workflow.NotebookRepository
import io.github.mangi.nexo.ui.components.NexoWindowDialog as WindowDialog
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Shared dialog sheet wrapper for Independent Notepad secondary actions. */
@Composable
internal fun NotebookSheet(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    WindowDialog(show = true, title = title, onDismissRequest = onClose) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 540.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            content()
            Spacer(Modifier.height(2.dp))
            NotebookPill("关闭", Icons.Rounded.Close, onClose, modifier = Modifier.fillMaxWidth(), height = NotebookPrimaryButtonHeight)
        }
    }
}

/** Decodes a notebook attachment image thumbnail asynchronously at bounded resolution. */
@Composable
internal fun NotebookThumbnail(
    repository: NotebookRepository,
    name: String,
    modifier: Modifier,
    maxEdge: Int = 400,
) {
    val bitmap by produceState<android.graphics.Bitmap?>(null, name, maxEdge) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(repository.attachment(name))) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val width = info.size.width
                    val height = info.size.height
                    require(width in 1..100_000 && height in 1..100_000)
                    val scale = (maxEdge.toFloat() / maxOf(width, height)).coerceAtMost(1f)
                    decoder.setTargetSize(
                        (width * scale).toInt().coerceAtLeast(1),
                        (height * scale).toInt().coerceAtLeast(1),
                    )
                }
            }.getOrNull()
        }
    }
    bitmap?.let {
        Image(
            bitmap = it.asImageBitmap(),
            contentDescription = "笔记图片",
            modifier = modifier.clip(RoundedCornerShape(12.dp)),
            contentScale = ContentScale.Crop,
        )
    }
}

/** Formats a notebook timestamp using the locale short date/time style. */
internal fun notebookDate(time: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(time))

/** Extracts referenced notepad source links (`notepad-note:<id>`) from AI assistant text. */
internal fun notebookSourceLinks(text: String): List<NotebookAiSource> =
    Regex("\\[([^]\\n]{1,300})]\\(notepad-note:([^()\\s]{1,512})\\)")
        .findAll(text)
        .map { NotebookAiSource(android.net.Uri.decode(it.groupValues[2]), it.groupValues[1]) }
        .distinctBy { it.id }
        .toList()
