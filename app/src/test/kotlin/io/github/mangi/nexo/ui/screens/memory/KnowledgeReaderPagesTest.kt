package io.github.mangi.nexo.ui.screens.memory

import androidx.compose.ui.text.AnnotatedString
import io.github.mangi.nexo.ui.markdown.MarkdownBlock
import io.github.mangi.nexo.ui.markdown.MarkdownDocument
import io.github.mangi.nexo.ui.markdown.MarkdownFootnote
import io.github.mangi.nexo.ui.markdown.MarkdownInlineStyle
import io.github.mangi.nexo.ui.markdown.MarkdownParagraph
import io.github.mangi.nexo.ui.markdown.MarkdownQuote
import org.junit.Assert.assertEquals
import org.junit.Test

class KnowledgeReaderPagesTest {
    @Test
    fun longDocumentKeepsAllBlocksAndIndexesFootnotesAcrossPages() {
        val blocks = buildList<MarkdownBlock> {
            repeat(72) { add(MarkdownParagraph(it, AnnotatedString("p$it"))) }
            add(MarkdownQuote(72, listOf(MarkdownFootnote(73, "note", AnnotatedString("definition")))))
        }
        val pages = KnowledgeReaderPages.from(MarkdownDocument(blocks, emptySet(), MarkdownInlineStyle.Default))
        assertEquals(listOf(24, 24, 24, 1), pages.documents.map { it.blocks.size })
        assertEquals(3, pages.definitionPages.getValue("note"))
        assertEquals(blocks, pages.documents.flatMap { it.blocks })
    }
}
