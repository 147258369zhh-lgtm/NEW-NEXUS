package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val headingLine = Regex("^ {0,3}#{1,6}[ \t]+(.+)$")
private val fenceLine = Regex("^ {0,3}(`{3,}|~{3,})(.*)$")

/** Selectable document text. Only headings are styled; other lines stay unmodified. */
@Composable
internal fun NexoDocumentBody(body: String, modifier: Modifier = Modifier) {
    val headingSize = MiuixTheme.textStyles.body1.fontSize
    val text = remember(body, headingSize) {
        buildAnnotatedString {
            var fence: String? = null
            body.lineSequence().forEachIndexed { index, line ->
                if (index > 0) append('\n')
                val fenceMatch = fenceLine.matchEntire(line)
                val marker = fenceMatch?.groupValues?.get(1)
                val open = fence
                when {
                    open != null -> {
                        if (fenceMatch != null && marker != null && marker.first() == open.first() && marker.length >= open.length &&
                            fenceMatch.groupValues[2].isBlank()) fence = null
                        append(line)
                    }
                    marker != null -> {
                        fence = marker
                        append(line)
                    }
                    else -> {
                        val heading = headingLine.matchEntire(line)
                        if (heading == null) append(line)
                        else withStyle(SpanStyle(fontSize = headingSize, fontWeight = FontWeight.SemiBold)) {
                            append(heading.groupValues[1])
                        }
                    }
                }
            }
        }
    }
    SelectionContainer(modifier) {
        Text(text, style = MiuixTheme.textStyles.body2)
    }
}
