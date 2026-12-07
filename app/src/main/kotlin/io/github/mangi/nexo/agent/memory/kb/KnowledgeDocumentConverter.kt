package io.github.mangi.nexo.agent.memory.kb

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.annotation.RequiresApi
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import io.github.mangi.nexo.agent.model.AgentHttpClient
import io.github.mangi.nexo.agent.terminal.LinuxCapabilityCatalog
import io.github.mangi.nexo.agent.terminal.LinuxEnvironmentPaths
import io.github.mangi.nexo.agent.terminal.LinuxPackageProfile
import io.github.mangi.nexo.agent.terminal.ProotCommandBuilder
import io.github.mangi.nexo.agent.terminal.TerminalRuntime
import io.github.mangi.nexo.agent.workflow.NotepadDocumentText
import java.io.File
import java.io.FilterInputStream
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

internal sealed interface KnowledgeConversionOutcome {
    data class Ready(
        val title: String,
        val markdown: String,
        val conversionMode: String,
        val mimeType: String,
        val truncatedNote: String? = null,
    ) : KnowledgeConversionOutcome

    /** Format requires a local Linux capability pack (PDF / OFFICE_MODERN / OCR) that is not installed yet. */
    data class NeedsLocalPack(
        val fileName: String,
        val packId: String,
        val packDisplayName: String,
        val reason: String,
        val canFallbackCloud: Boolean = true,
    ) : KnowledgeConversionOutcome

    /** File exceeds safe local limits (>16MB or >120 PDF pages); never silently sent to cloud without explicit consent. */
    data class NeedsCloudConsent(
        val fileName: String,
        val fileSizeBytes: Long,
        val reason: String,
        val suggestedPackId: String? = null,
        val suggestedPackName: String? = null,
        val canLocalTruncate: Boolean = true,
    ) : KnowledgeConversionOutcome

    data class Failed(val message: String) : KnowledgeConversionOutcome
}

/**
 * 100% local-first document-to-Markdown converter for Nexo's Local Knowledge Base.
 *
 * Conversion order:
 * 1. Instant pure-Kotlin/Android local parsers (TXT/MD/CSV/JSON/HTML/DOCX/Android 15+ PDF).
 * 2. Local Linux capability packs (`pdf`, `doc_convert`, `office_modern`, `ocr`) when installed.
 * 3. If a format needs an uninstalled local pack -> prompts user to install that local pack.
 * 4. If a file is abnormally huge (>16MB or >120 PDF pages) -> pops up explicit user consent dialog.
 * NEVER silently uploads any local document to the cloud.
 */
internal object KnowledgeDocumentConverter {
    const val LOCAL_SAFE_SIZE_BYTES = 16L * 1024 * 1024
    const val LOCAL_MAX_PDF_PAGES = 120
    const val LOCAL_MAX_OUTPUT_CHARS = 320_000
    private const val WORD_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"

    private val plainExtensions = setOf(
        "txt", "md", "markdown", "csv", "tsv", "json", "yaml", "yml", "xml", "log", "ini", "toml",
        "kt", "java", "py", "js", "ts", "tsx", "jsx", "go", "rs", "c", "cpp", "h", "sh", "sql", "css",
    )
    private val htmlExtensions = setOf("html", "htm", "xhtml")
    private val officePackExtensions = setOf("xlsx", "xls", "pptx", "ppt", "doc", "epub", "rtf", "odt")
    private val imageOcrExtensions = setOf("png", "jpg", "jpeg", "webp", "bmp", "tif", "tiff")

    suspend fun convertUri(
        context: Context,
        uri: Uri,
        allowLocalTruncate: Boolean = false,
    ): KnowledgeConversionOutcome = withContext(Dispatchers.IO) {
        val (displayName, mimeType, sizeBytes) = inspectUri(context, uri)
        val ext = displayName.substringAfterLast('.', "").lowercase()
        val staged = stageTempFile(context, uri, displayName)
            ?: return@withContext KnowledgeConversionOutcome.Failed("无法读取所选文件，请确认文件权限有效")
        try {
            val actualSize = staged.length().coerceAtLeast(sizeBytes)
            if (actualSize <= 0L) {
                return@withContext KnowledgeConversionOutcome.Failed("文件内容为空")
            }
            if (actualSize > LOCAL_SAFE_SIZE_BYTES && !allowLocalTruncate) {
                val suggested = suggestedPackFor(ext)
                return@withContext KnowledgeConversionOutcome.NeedsCloudConsent(
                    fileName = displayName,
                    fileSizeBytes = actualSize,
                    reason = "文件体积为 ${"%.1f".format(actualSize / (1024.0 * 1024.0))} MB，超过本地一次性安全上限（16 MB）。可选择本地截断导入前段，或由你明确决定是否授权云端解析。",
                    suggestedPackId = suggested?.id,
                    suggestedPackName = suggested?.displayName,
                    canLocalTruncate = ext in plainExtensions || ext in htmlExtensions || ext == "pdf" || ext == "docx",
                )
            }
            convertLocalFile(context, staged, displayName, ext, mimeType, allowLocalTruncate)
        } finally {
            runCatching { staged.delete() }
        }
    }

    suspend fun clipWebUrl(url: String): KnowledgeConversionOutcome = withContext(Dispatchers.IO) {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
            return@withContext KnowledgeConversionOutcome.Failed("请输入以 http:// 或 https:// 开头的网页链接")
        }
        val client = AgentHttpClient.client.newBuilder()
            .followRedirects(true)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url(trimmed)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/130.0 Mobile Safari/537.36")
            .header("Accept", "text/html,application/xhtml+xml,text/plain;q=0.9,*/*;q=0.8")
            .get()
            .build()
        val (contentType, bodyText) = runCatching {
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext KnowledgeConversionOutcome.Failed("网页请求失败（HTTP ${resp.code}）")
                }
                val ct = resp.header("Content-Type").orEmpty()
                val raw = resp.body.string().take(1_500_000)
                ct to raw
            }
        }.getOrElse { err ->
            return@withContext KnowledgeConversionOutcome.Failed("无法抓取网页：${err.message ?: err.javaClass.simpleName}")
        }

        if (contentType.contains("text/plain", ignoreCase = true) || contentType.contains("markdown", ignoreCase = true)) {
            val title = trimmed.substringAfter("://").substringBefore('/').ifBlank { "网页剪藏" }
            val md = "# $title\n\n> 来源：$trimmed\n\n${bodyText.take(LOCAL_MAX_OUTPUT_CHARS).trim()}"
            return@withContext KnowledgeConversionOutcome.Ready(title, md, "web_clip", "text/markdown")
        }

        val (title, md) = htmlToCleanMarkdown(bodyText, baseUrl = trimmed)
        if (md.isBlank()) {
            return@withContext KnowledgeConversionOutcome.Failed("未能在网页中提取到有效正文（可能是需要登录或纯 JS 渲染页面，建议在内置浏览器打开后点「剪藏」）")
        }
        val fullMd = "# $title\n\n> 来源：$trimmed\n\n$md".take(LOCAL_MAX_OUTPUT_CHARS)
        KnowledgeConversionOutcome.Ready(title, fullMd, "web_clip", "text/markdown")
    }

    internal fun htmlToCleanMarkdown(html: String, baseUrl: String = ""): Pair<String, String> {
        val doc = Jsoup.parse(html, baseUrl)
        val title = doc.title().trim().ifBlank {
            doc.selectFirst("h1")?.text()?.trim().orEmpty().ifBlank { "网页文档" }
        }
        doc.select("script, style, nav, footer, aside, noscript, iframe, svg, form, .advertisement, .ads").remove()
        val mainRoot = doc.selectFirst("article")
            ?: doc.selectFirst("main")
            ?: doc.selectFirst("[role=main]")
            ?: doc.body()
            ?: return title to ""

        val out = StringBuilder()
        fun walk(el: Element) {
            when (el.tagName().lowercase()) {
                "h1" -> appendBlock(out, "# ${el.text().trim()}")
                "h2" -> appendBlock(out, "## ${el.text().trim()}")
                "h3" -> appendBlock(out, "### ${el.text().trim()}")
                "h4", "h5", "h6" -> appendBlock(out, "#### ${el.text().trim()}")
                "pre" -> appendBlock(out, "```\n${el.text().trimEnd()}\n```")
                "blockquote" -> {
                    val text = el.text().trim()
                    if (text.isNotEmpty()) appendBlock(out, "> $text")
                }
                "li" -> {
                    val text = el.text().trim()
                    if (text.isNotEmpty()) out.append("- ").append(text).append('\n')
                }
                "p" -> {
                    val text = el.text().trim()
                    if (text.isNotEmpty()) appendBlock(out, text)
                }
                "tr" -> {
                    val cells = el.select("th, td").map { it.text().trim().replace("|", "\\|") }
                    if (cells.isNotEmpty()) out.append("| ").append(cells.joinToString(" | ")).append(" |\n")
                }
                else -> {
                    if (el.children().isEmpty()) {
                        val text = el.ownText().trim()
                        if (text.length >= 16) appendBlock(out, text)
                    } else {
                        el.children().forEach(::walk)
                    }
                }
            }
        }
        walk(mainRoot)
        val cleaned = out.toString().replace(Regex("\n{3,}"), "\n\n").trim()
        val fallback = if (cleaned.length < 40) mainRoot.text().trim() else cleaned
        return title to fallback.take(LOCAL_MAX_OUTPUT_CHARS)
    }

    private fun appendBlock(out: StringBuilder, text: String) {
        if (text.isBlank()) return
        if (out.isNotEmpty() && !out.endsWith("\n\n")) {
            if (!out.endsWith("\n")) out.append('\n')
            out.append('\n')
        }
        out.append(text).append("\n\n")
    }

    private fun convertLocalFile(
        context: Context,
        file: File,
        displayName: String,
        ext: String,
        mimeType: String,
        allowLocalTruncate: Boolean,
    ): KnowledgeConversionOutcome {
        val baseTitle = displayName.substringBeforeLast('.').ifBlank { displayName }
        return when {
            ext in plainExtensions || mimeType.startsWith("text/") -> {
                val raw = file.inputStream().bufferedReader(Charsets.UTF_8).use { reader ->
                    val buf = CharArray(LOCAL_MAX_OUTPUT_CHARS)
                    val read = reader.read(buf)
                    if (read <= 0) "" else String(buf, 0, read)
                }
                val md = if (ext == "csv" || ext == "tsv") csvToMarkdown(raw, if (ext == "tsv") '\t' else ',')
                else if (ext in setOf("json", "yaml", "yml", "xml", "kt", "java", "py", "js", "ts", "go", "rs", "sh", "sql")) {
                    "# $baseTitle\n\n```$ext\n${raw.trim()}\n```"
                } else {
                    raw.trim()
                }
                KnowledgeConversionOutcome.Ready(baseTitle, md.take(LOCAL_MAX_OUTPUT_CHARS), "local_native", mimeType)
            }
            ext in htmlExtensions -> {
                val raw = file.readText(Charsets.UTF_8).take(1_500_000)
                val (t, md) = htmlToCleanMarkdown(raw)
                KnowledgeConversionOutcome.Ready(t.ifBlank { baseTitle }, md, "local_native", "text/markdown")
            }
            ext == "docx" -> {
                val md = runCatching { docxToMarkdown(file) }.getOrElse {
                    runCatching { NotepadDocumentText.extract(file) {} }.getOrElse { err ->
                        return KnowledgeConversionOutcome.Failed("DOCX 本地解析失败：${err.message ?: "格式异常"}")
                    }
                }
                if (md.isBlank()) KnowledgeConversionOutcome.Failed("DOCX 中没有可提取的正文文字")
                else KnowledgeConversionOutcome.Ready(baseTitle, "# $baseTitle\n\n$md".take(LOCAL_MAX_OUTPUT_CHARS), "local_native", "text/markdown")
            }
            ext == "pdf" -> convertPdfLocally(context, file, baseTitle, displayName, allowLocalTruncate)
            ext in officePackExtensions -> convertViaLinuxPackOrPrompt(
                context = context,
                file = file,
                baseTitle = baseTitle,
                displayName = displayName,
                preferredPack = LinuxCapabilityCatalog.OFFICE_MODERN,
                fallbackPack = LinuxCapabilityCatalog.DOC_CONVERT,
                commandBuilder = { guestPath ->
                    "if [ -x ${ProotCommandBuilder.DEFAULT_GLOBAL_VENV}/bin/markitdown ]; then " +
                        "${ProotCommandBuilder.DEFAULT_GLOBAL_VENV}/bin/markitdown \"$guestPath\"; " +
                        "elif command -v pandoc >/dev/null 2>&1; then pandoc \"$guestPath\" -t gfm; else exit 42; fi"
                },
            )
            ext in imageOcrExtensions || mimeType.startsWith("image/") -> convertImageLocally(
                context = context,
                file = file,
                baseTitle = baseTitle,
                displayName = displayName,
                ext = ext,
            )
            else -> KnowledgeConversionOutcome.Failed("暂不支持直接解析 .$ext 格式，建议先转为 Markdown / PDF / DOCX / TXT。")
        }
    }

    private fun convertPdfLocally(
        context: Context,
        file: File,
        baseTitle: String,
        displayName: String,
        allowLocalTruncate: Boolean,
    ): KnowledgeConversionOutcome {
        // 1. Prefer installed local Linux PDF/Office pack (`pdftotext` or `markitdown`) for highest fidelity.
        val linuxResult = tryConvertInLinuxIfInstalled(
            context = context,
            file = file,
            packs = listOf(LinuxCapabilityCatalog.OFFICE_MODERN, LinuxCapabilityCatalog.DOC_CONVERT, LinuxCapabilityCatalog.PDF),
            commandBuilder = { guestPath ->
                "if [ -x ${ProotCommandBuilder.DEFAULT_GLOBAL_VENV}/bin/markitdown ]; then " +
                    "${ProotCommandBuilder.DEFAULT_GLOBAL_VENV}/bin/markitdown \"$guestPath\"; " +
                    "elif command -v pdftotext >/dev/null 2>&1; then pdftotext -layout \"$guestPath\" -; else exit 42; fi"
            },
        )
        if (!linuxResult.isNullOrBlank()) {
            return KnowledgeConversionOutcome.Ready(
                title = baseTitle,
                markdown = "# $baseTitle\n\n${linuxResult.trim()}".take(LOCAL_MAX_OUTPUT_CHARS),
                conversionMode = "local_linux",
                mimeType = "text/markdown",
            )
        }

        // 2. Native Android 15+ PdfRenderer text extraction (zero cloud, zero extra packages).
        if (Build.VERSION.SDK_INT >= 35) {
            return extractPdfAndroid15(file, baseTitle, displayName, allowLocalTruncate)
        }

        // 3. Prompt user to install local Linux PDF pack (never silently send to cloud).
        return KnowledgeConversionOutcome.NeedsLocalPack(
            fileName = displayName,
            packId = LinuxCapabilityCatalog.PDF.id,
            packDisplayName = LinuxCapabilityCatalog.PDF.displayName,
            reason = "当前系统低于 Android 15，本地转换 PDF 需要安装「${LinuxCapabilityCatalog.PDF.displayName}」（Poppler / Pandoc）本地插件包。",
            canFallbackCloud = true,
        )
    }

    @RequiresApi(35)
    private fun extractPdfAndroid15(
        file: File,
        baseTitle: String,
        displayName: String,
        allowLocalTruncate: Boolean,
    ): KnowledgeConversionOutcome {
        val pfd = runCatching { ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY) }
            .getOrElse { return KnowledgeConversionOutcome.Failed("无法打开 PDF 文件") }
        val renderer = try {
            PdfRenderer(pfd)
        } catch (e: Exception) {
            runCatching { pfd.close() }
            return KnowledgeConversionOutcome.Failed("PDF 损坏或受密码保护，无法本地读取")
        }
        return renderer.use { pdf ->
            val totalPages = pdf.pageCount
            if (totalPages <= 0) return KnowledgeConversionOutcome.Failed("PDF 不包含任何页面")
            if (totalPages > LOCAL_MAX_PDF_PAGES && !allowLocalTruncate) {
                return KnowledgeConversionOutcome.NeedsCloudConsent(
                    fileName = displayName,
                    fileSizeBytes = file.length(),
                    reason = "该 PDF 共 $totalPages 页，超过本地快速转换上限（$LOCAL_MAX_PDF_PAGES 页）。可选择仅本地提取前 $LOCAL_MAX_PDF_PAGES 页、安装本地文档转换插件，或由你决定是否使用云端模型解析。",
                    suggestedPackId = LinuxCapabilityCatalog.PDF.id,
                    suggestedPackName = LinuxCapabilityCatalog.PDF.displayName,
                    canLocalTruncate = true,
                )
            }
            val limitPages = minOf(totalPages, LOCAL_MAX_PDF_PAGES)
            val sb = StringBuilder("# ").append(baseTitle).append("\n\n")
            var extractedChars = 0
            for (idx in 0 until limitPages) {
                pdf.openPage(idx).use { page ->
                    val pageText = buildString {
                        for (part in page.textContents) {
                            append(part.text)
                            if (!part.text.endsWith("\n")) append('\n')
                        }
                    }.trim()
                    if (pageText.isNotEmpty()) {
                        sb.append("## 第 ").append(idx + 1).append(" 页\n\n")
                        sb.append(pageText).append("\n\n")
                        extractedChars += pageText.length
                    }
                }
                if (sb.length >= LOCAL_MAX_OUTPUT_CHARS) break
            }
            if (extractedChars == 0) {
                // Fallback: render up to first 12 pages and run bundled offline Android ML Kit Chinese+Latin OCR.
                val ocrPages = minOf(totalPages, 12)
                val ocrSb = StringBuilder("# ").append(baseTitle).append("\n\n")
                var ocrChars = 0
                for (idx in 0 until ocrPages) {
                    val pageText = pdf.openPage(idx).use { page ->
                        val scale = (1400f / maxOf(page.width, page.height).coerceAtLeast(1)).coerceIn(1f, 2.5f)
                        val w = (page.width * scale).toInt().coerceIn(320, 2200)
                        val h = (page.height * scale).toInt().coerceIn(320, 2800)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        try {
                            Canvas(bmp).drawColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            recognizeBitmapOffline(bmp)
                        } finally {
                            bmp.recycle()
                        }
                    }
                    if (!pageText.isNullOrBlank()) {
                        ocrSb.append("## 第 ").append(idx + 1).append(" 页（离线 OCR）\n\n")
                        ocrSb.append(pageText.trim()).append("\n\n")
                        ocrChars += pageText.length
                    }
                    if (ocrSb.length >= LOCAL_MAX_OUTPUT_CHARS) break
                }
                if (ocrChars > 0) {
                    val note = if (totalPages > ocrPages) "扫描件已离线 OCR 识别前 $ocrPages / $totalPages 页" else "扫描件已完成本地离线 OCR 识别"
                    return KnowledgeConversionOutcome.Ready(
                        title = baseTitle,
                        markdown = ocrSb.toString().take(LOCAL_MAX_OUTPUT_CHARS).trim(),
                        conversionMode = "local_android_ocr",
                        mimeType = "text/markdown",
                        truncatedNote = note,
                    )
                }
                return KnowledgeConversionOutcome.NeedsLocalPack(
                    fileName = displayName,
                    packId = LinuxCapabilityCatalog.OCR.id,
                    packDisplayName = LinuxCapabilityCatalog.OCR.displayName,
                    reason = "该 PDF 似乎是纯图片扫描件（未检测到可选中文字层）。安装本地「${LinuxCapabilityCatalog.OCR.displayName}」（Tesseract 中英文）插件即可增强离线识别。",
                    canFallbackCloud = true,
                )
            }
            val note = if (totalPages > limitPages) "已本地提取前 $limitPages / $totalPages 页" else null
            KnowledgeConversionOutcome.Ready(baseTitle, sb.toString().take(LOCAL_MAX_OUTPUT_CHARS).trim(), "local_native", "text/markdown", note)
        }
    }

    private fun convertImageLocally(
        context: Context,
        file: File,
        baseTitle: String,
        displayName: String,
        ext: String,
    ): KnowledgeConversionOutcome {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeFile(file.absolutePath, bounds) }
        val width = bounds.outWidth
        val height = bounds.outHeight

        // 1. Built-in 100% offline Android ML Kit Chinese+Latin neural OCR (zero cloud, zero Linux required).
        val androidOcrText = recognizeImageFileOffline(file, width, height)
        if (!androidOcrText.isNullOrBlank()) {
            val md = buildString {
                append("# ").append(baseTitle).append("\n\n")
                if (width > 0 && height > 0) {
                    append("> 图片离线文字识别（").append(displayName).append(" · ").append(width).append("×").append(height).append("）\n\n")
                }
                append(androidOcrText.trim())
            }.take(LOCAL_MAX_OUTPUT_CHARS)
            return KnowledgeConversionOutcome.Ready(
                title = baseTitle,
                markdown = md,
                conversionMode = "local_android_ocr",
                mimeType = "text/markdown",
            )
        }

        // 2. Fallback to installed local Linux Tesseract OCR pack if available.
        val linuxOcr = tryConvertInLinuxIfInstalled(
            context = context,
            file = file,
            packs = listOf(LinuxCapabilityCatalog.OCR),
            commandBuilder = { guestPath ->
                "if command -v tesseract >/dev/null 2>&1; then tesseract \"$guestPath\" stdout -l chi_sim+eng 2>/dev/null; else exit 42; fi"
            },
        )
        if (!linuxOcr.isNullOrBlank()) {
            return KnowledgeConversionOutcome.Ready(
                title = baseTitle,
                markdown = "# $baseTitle\n\n${linuxOcr.trim()}".take(LOCAL_MAX_OUTPUT_CHARS),
                conversionMode = "local_linux",
                mimeType = "text/markdown",
            )
        }

        // 3. Pure photo / graphic with no legible text: save clean structured image note instead of failing.
        val sizeKb = (file.length() / 1024L).coerceAtLeast(1L)
        val dimText = if (width > 0 && height > 0) "${width} × ${height} px" else "未知尺寸"
        val noteMd = buildString {
            append("# ").append(baseTitle).append("\n\n")
            append("- 文件名：`").append(displayName).append("`\n")
            append("- 格式：").append(ext.uppercase().ifBlank { "IMAGE" }).append('\n')
            append("- 分辨率：").append(dimText).append('\n')
            append("- 大小：").append(sizeKb).append(" KB\n\n")
            append("本地离线 OCR 未在该图片中检测到可识别文字；如需由多模态模型解读画面细节，可在对话中直接发送原图。")
        }
        return KnowledgeConversionOutcome.Ready(
            title = baseTitle,
            markdown = noteMd,
            conversionMode = "local_image_note",
            mimeType = "text/markdown",
            truncatedNote = "图片中未检测到明显文字，已作为图片记录入库",
        )
    }

    private fun recognizeImageFileOffline(file: File, rawWidth: Int, rawHeight: Int): String? {
        val maxEdge = maxOf(rawWidth, rawHeight)
        var sampleSize = 1
        while (maxEdge > 0 && maxEdge / sampleSize > 2400) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = runCatching { BitmapFactory.decodeFile(file.absolutePath, opts) }.getOrNull() ?: return null
        return try {
            recognizeBitmapOffline(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    private fun recognizeBitmapOffline(bitmap: Bitmap): String? {
        val recognizer = runCatching {
            TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        }.getOrNull() ?: return null
        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val result = Tasks.await(recognizer.process(image), 25, TimeUnit.SECONDS)
            val blocks = result.textBlocks
                .map { it.text.trim() }
                .filter(String::isNotEmpty)
            if (blocks.isNotEmpty()) blocks.joinToString("\n\n") else result.text.trim().takeIf(String::isNotEmpty)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { recognizer.close() }
        }
    }

    private fun convertViaLinuxPackOrPrompt(
        context: Context,
        file: File,
        baseTitle: String,
        displayName: String,
        preferredPack: LinuxPackageProfile,
        fallbackPack: LinuxPackageProfile?,
        commandBuilder: (String) -> String,
    ): KnowledgeConversionOutcome {
        val packs = listOfNotNull(preferredPack, fallbackPack)
        val converted = tryConvertInLinuxIfInstalled(context, file, packs, commandBuilder)
        if (!converted.isNullOrBlank()) {
            return KnowledgeConversionOutcome.Ready(
                title = baseTitle,
                markdown = "# $baseTitle\n\n${converted.trim()}".take(LOCAL_MAX_OUTPUT_CHARS),
                conversionMode = "local_linux",
                mimeType = "text/markdown",
            )
        }
        return KnowledgeConversionOutcome.NeedsLocalPack(
            fileName = displayName,
            packId = preferredPack.id,
            packDisplayName = preferredPack.displayName,
            reason = "本地转换「$displayName」需要先安装本地插件「${preferredPack.displayName}」（${preferredPack.description}）。",
            canFallbackCloud = true,
        )
    }

    private fun tryConvertInLinuxIfInstalled(
        context: Context,
        file: File,
        packs: List<LinuxPackageProfile>,
        commandBuilder: (String) -> String,
    ): String? {
        if (!ProotCommandBuilder.available()) return null
        val rootfs = resolveInstalledRootfsDir(context) ?: return null
        val hasAnyPack = packs.any { profile ->
            File(rootfs, profile.markerName).isFile ||
                File(rootfs, "root/${profile.markerName}").isFile ||
                File(rootfs, "etc/nexo/${profile.markerName}").isFile ||
                (profile.id == LinuxCapabilityCatalog.OCR.id && File(rootfs, "usr/bin/tesseract").isFile) ||
                (profile.id == LinuxCapabilityCatalog.PDF.id && File(rootfs, "usr/bin/pdftotext").isFile)
        }
        if (!hasAnyPack) return null
        val workspaceDir = File(TerminalRuntime.userWorkspacePath).apply { mkdirs() }
        val tempInWs = File(workspaceDir, ".kb_convert_${System.nanoTime()}.${file.extension.ifBlank { "bin" }}")
        return try {
            file.copyTo(tempInWs, overwrite = true)
            val guestPath = "/workspace/${tempInWs.name}"
            val payload = ProotCommandBuilder.payload(
                rootfsPath = rootfs.absolutePath,
                command = commandBuilder(guestPath),
            )
            val proc = ProcessBuilder("sh", "-c", payload).redirectErrorStream(false).start()
            val out = proc.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val finished = proc.waitFor(45, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return null
            }
            if (proc.exitValue() == 0 && out.isNotBlank()) out.take(LOCAL_MAX_OUTPUT_CHARS) else null
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { tempInWs.delete() }
        }
    }

    private fun resolveInstalledRootfsDir(context: Context): File? {
        val candidates = listOf(
            File(context.filesDir, "linux-rootfs/proot-ubuntu"),
            File(context.filesDir, "linux-rootfs/proot-debian"),
            File(context.filesDir, "linux/rootfs"),
        )
        return candidates.firstOrNull { File(it, "bin/sh").exists() }
            ?: runCatching {
                val base = File(context.filesDir, "linux-rootfs")
                base.listFiles()?.firstOrNull { it.isDirectory && File(it, "bin/sh").exists() }
            }.getOrNull()
    }

    private fun suggestedPackFor(ext: String): LinuxPackageProfile? = when {
        ext == "pdf" -> LinuxCapabilityCatalog.PDF
        ext in officePackExtensions -> LinuxCapabilityCatalog.OFFICE_MODERN
        ext in imageOcrExtensions -> LinuxCapabilityCatalog.OCR
        else -> null
    }

    private fun docxToMarkdown(file: File): String = ZipFile(file).use { zip ->
        val entry = zip.getEntry("word/document.xml") ?: error("缺少 word/document.xml")
        zip.getInputStream(entry).use { rawStream ->
            val bounded = object : FilterInputStream(rawStream) {
                var total = 0L
                override fun read(): Int {
                    val v = super.read()
                    if (v >= 0 && ++total > 4L * 1024 * 1024) error("DOCX XML 过大")
                    return v
                }

                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    val n = super.read(b, off, len)
                    if (n > 0) {
                        total += n
                        if (total > 4L * 1024 * 1024) error("DOCX XML 过大")
                    }
                    return n
                }
            }
            val parser = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
            parser.setInput(bounded, null)
            val out = StringBuilder()
            val para = StringBuilder()
            var headingLevel = 0
            var inText = false
            while (true) {
                when (parser.nextToken()) {
                    XmlPullParser.END_DOCUMENT -> break
                    XmlPullParser.DOCDECL -> error("不支持的 XML 声明")
                    XmlPullParser.START_TAG -> if (parser.namespace == WORD_NS) when (parser.name) {
                        "p" -> {
                            para.clear()
                            headingLevel = 0
                        }
                        "pStyle" -> {
                            val styleVal = parser.getAttributeValue(WORD_NS, "val").orEmpty().lowercase()
                            headingLevel = when {
                                styleVal.contains("heading1") || styleVal == "1" || styleVal.contains("title") -> 1
                                styleVal.contains("heading2") || styleVal == "2" -> 2
                                styleVal.contains("heading3") || styleVal == "3" -> 3
                                else -> 0
                            }
                        }
                        "t" -> inText = true
                        "tab" -> para.append('\t')
                        "br", "cr" -> para.append('\n')
                    }
                    XmlPullParser.TEXT, XmlPullParser.CDSECT -> if (inText) para.append(parser.text)
                    XmlPullParser.END_TAG -> if (parser.namespace == WORD_NS) when (parser.name) {
                        "t" -> inText = false
                        "p" -> {
                            val line = para.toString().trim()
                            if (line.isNotEmpty()) {
                                if (headingLevel > 0) {
                                    out.append("#".repeat(headingLevel)).append(' ').append(line).append("\n\n")
                                } else {
                                    out.append(line).append("\n\n")
                                }
                            }
                        }
                    }
                }
                if (out.length >= LOCAL_MAX_OUTPUT_CHARS) break
            }
            out.toString().trim()
        }
    }

    private fun csvToMarkdown(raw: String, delim: Char): String {
        val lines = raw.lineSequence().map(String::trim).filter(String::isNotEmpty).take(300).toList()
        if (lines.isEmpty()) return ""
        val rows = lines.map { line -> line.split(delim).map { it.trim().trim('"').replace("|", "\\|") } }
        val cols = rows.maxOf { it.size }.coerceIn(1, 20)
        return buildString {
            rows.forEachIndexed { idx, row ->
                val padded = List(cols) { c -> row.getOrElse(c) { "" } }
                append("| ").append(padded.joinToString(" | ")).append(" |\n")
                if (idx == 0) {
                    append("| ").append(List(cols) { "---" }.joinToString(" | ")).append(" |\n")
                }
            }
        }
    }

    private fun inspectUri(context: Context, uri: Uri): Triple<String, String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "document"
        var size = -1L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) c.getString(nameIdx)?.takeIf(String::isNotBlank)?.let { name = it }
                    if (sizeIdx >= 0 && !c.isNull(sizeIdx)) size = c.getLong(sizeIdx)
                }
            }
        }
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty().ifBlank { "application/octet-stream" }
        return Triple(name, mime, size)
    }

    private fun stageTempFile(context: Context, uri: Uri, displayName: String): File? {
        val ext = displayName.substringAfterLast('.', "").filter { it.isLetterOrDigit() }.take(12)
        val out = File(context.cacheDir, "kb_import_${System.nanoTime()}.${ext.ifBlank { "tmp" }}")
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                out.outputStream().use { output -> input.copyTo(output, bufferSize = 32 * 1024) }
            } ?: return null
            out
        }.getOrNull()
    }
}
