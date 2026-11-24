package io.github.mangi.nexo.ui.components

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.sp

/** Render basic note formatting while retaining portable plain text and exact cursor offsets. */
internal object NotebookTextStyle : VisualTransformation {
    private val headingPattern = Regex("#{1,3} ")
    private val taskPattern = Regex("- \\[([ xX])] ")
    private val attachmentPattern = Regex("!?\\[([^]]*)]\\(notepad:[0-9a-f-]{36}\\.[a-z0-9]{1,10}\\)")
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val output = AnnotatedString.Builder()
        val originalOffsets = IntArray(raw.length + 1)
        val transformedOffsets = mutableListOf(0)
        val bold = mutableListOf<Int>()
        var offset = 0
        fun hide(count: Int) {
            repeat(count) { originalOffsets[offset++] = output.length }
            originalOffsets[offset] = output.length
            transformedOffsets[output.length] = offset
        }
        fun append(value: Char, consumed: Int = 1) {
            val end = offset + consumed
            for (index in offset until end) originalOffsets[index] = output.length
            output.append(value)
            offset = end; originalOffsets[offset] = output.length
            transformedOffsets += offset
        }
        while (offset < raw.length) {
            val lineStart = offset == 0 || raw[offset - 1] == '\n'
            if (lineStart) {
                val heading = headingPattern.matchAt(raw, offset)
                if (heading != null) {
                    hide(heading.value.length)
                    val start = output.length
                    while (offset < raw.length && raw[offset] != '\n') append(raw[offset])
                    output.addStyle(SpanStyle(fontWeight = FontWeight.SemiBold,
                        fontSize = if (heading.value.length <= 2) 24.sp else 21.sp), start, output.length)
                    continue
                }
                val task = taskPattern.matchAt(raw, offset)
                if (task != null) {
                    append(if (task.groupValues[1] == " ") '☐' else '☑', task.value.length - 1)
                    append(' '); continue
                }
                if (raw.startsWith("- ", offset)) { append('•'); append(' '); continue }
            }
            if (raw.startsWith("**", offset)) {
                if (bold.isNotEmpty()) {
                    val start = bold.removeAt(bold.lastIndex); hide(2)
                    output.addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, output.length)
                    continue
                } else if (raw.indexOf("**", offset + 2) >= 0) {
                    hide(2); bold += output.length; continue
                }
            }
            val attachment = if (raw[offset] == '[' || raw[offset] == '!') attachmentPattern.matchAt(raw, offset) else null
            if (attachment != null) {
                val start = output.length
                val prefix = if (raw[offset] == '!') 2 else 1
                hide(prefix)
                repeat(attachment.groupValues[1].length) { append(raw[offset]) }
                hide(attachment.range.last + 1 - offset)
                output.addStyle(SpanStyle(fontWeight = FontWeight.Medium), start, output.length)
                continue
            }
            append(raw[offset])
        }
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int = originalOffsets[offset.coerceIn(0, raw.length)]
            override fun transformedToOriginal(offset: Int): Int = transformedOffsets[offset.coerceIn(0, output.length)]
        }
        return TransformedText(output.toAnnotatedString(), mapping)
    }
}
