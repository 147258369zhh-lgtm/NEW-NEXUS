package io.github.mangi.nexo.agent.packages

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A single fixed WordprocessingML table. No templates, external relationships, or file access. */
internal object WorkshopCsvDocx {
    const val MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    // Base64 expansion must fit within the Workshop result budget.
    private const val MAX_DOCX_BYTES = WorkshopCsv.MAX_BYTES / 4 * 3
    private const val WORD_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private const val XML = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"

    fun convert(csv: String): ByteArray {
        val rows = WorkshopCsv.parse(csv)
        val width = 9000 / rows.first().size
        val document = buildString {
            append(XML)
            append("<w:document xmlns:w=\"$WORD_NS\"><w:body><w:tbl>")
            append("<w:tblPr><w:tblW w:w=\"0\" w:type=\"auto\"/></w:tblPr><w:tblGrid>")
            repeat(rows.first().size) { append("<w:gridCol w:w=\"$width\"/>") }
            append("</w:tblGrid>")
            rows.forEachIndexed { index, row ->
                append("<w:tr>")
                if (index == 0) append("<w:trPr><w:tblHeader/></w:trPr>")
                for (cell in row) {
                    append("<w:tc><w:p><w:r><w:t xml:space=\"preserve\">")
                    cell.forEach { ch ->
                        when (ch) {
                            '&' -> append("&amp;")
                            '<' -> append("&lt;")
                            '>' -> append("&gt;")
                            '\n' -> append("</w:t><w:br/><w:t xml:space=\"preserve\">")
                            '\t' -> append("</w:t><w:tab/><w:t xml:space=\"preserve\">")
                            else -> append(ch)
                        }
                    }
                    append("</w:t></w:r></w:p></w:tc>")
                }
                append("</w:tr>")
            }
            append("</w:tbl></w:body></w:document>")
        }
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            fun part(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name).apply { time = 0L })
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            part("[Content_Types].xml", XML + """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>""")
            part("_rels/.rels", XML + """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""")
            part("word/document.xml", document)
        }
        require(buffer.size() <= MAX_DOCX_BYTES) { "WORKSHOP_CSV_DOCX_OUTPUT_LIMIT" }
        return buffer.toByteArray()
    }
}
