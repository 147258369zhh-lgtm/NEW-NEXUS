package io.github.mangi.nexo.ui.components

import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.*
import org.junit.Test

class NotebookTextStyleTest {
    @Test fun formattingKeepsCursorMappingsInBoundsAndPreservesText() {
        val samples = listOf("", "普通正文\n第二行", "## 小标题\n**加粗文字**和普通文字", "- [ ] 待办一\n- [x] 待办二\n- 列表",
            "前言\n[图片](notepad:12345678-1234-1234-1234-123456789abc.png)\n后记", "**未完成的标记", "## ", "**粗体**")
        samples.forEach { raw ->
            val transformed = NotebookTextStyle.filter(AnnotatedString(raw))
            val mapping = transformed.offsetMapping
            val forward = (0..raw.length).map(mapping::originalToTransformed)
            val backward = (0..transformed.text.length).map(mapping::transformedToOriginal)
            assertTrue(forward.all { it in 0..transformed.text.length })
            assertTrue(backward.all { it in 0..raw.length })
            assertEquals(forward.sorted(), forward)
            assertEquals(backward.sorted(), backward)
        }
        assertEquals("小标题\n加粗文字和普通文字", NotebookTextStyle.filter(AnnotatedString("## 小标题\n**加粗文字**和普通文字")).text.text)
        assertEquals("☐ 待办", NotebookTextStyle.filter(AnnotatedString("- [ ] 待办")).text.text)
    }
}
