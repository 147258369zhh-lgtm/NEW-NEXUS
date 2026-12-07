package io.github.mangi.nexo.ui.screens.memory

import android.net.Uri
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mangi.nexo.agent.memory.kb.KbTableEntity
import io.github.mangi.nexo.agent.memory.kb.KnowledgeBaseRepository
import io.github.mangi.nexo.agent.memory.kb.KnowledgeConversionOutcome
import io.github.mangi.nexo.agent.memory.kb.KnowledgeDocumentConverter
import io.github.mangi.nexo.ui.components.DetailListRow
import io.github.mangi.nexo.ui.components.MiuixDialogActions
import io.github.mangi.nexo.ui.components.MiuixScaffoldPage
import io.github.mangi.nexo.ui.components.NexoCompactAction
import io.github.mangi.nexo.ui.components.NexoIconButton
import io.github.mangi.nexo.ui.components.NexoIconTile
import io.github.mangi.nexo.ui.components.NexoIconTone
import io.github.mangi.nexo.ui.components.NexoSegmentedTabs
import io.github.mangi.nexo.ui.components.NexoSettingsCard
import io.github.mangi.nexo.ui.components.NexoSettingsSmallTitle
import io.github.mangi.nexo.ui.components.NexoTextField
import io.github.mangi.nexo.ui.components.NexoWindowDialog
import io.github.mangi.nexo.ui.components.smoothShape
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun MemoryKnowledgeBaseScreen(
    onBack: () -> Unit,
    onOpenLinuxPlugins: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val documents by remember(context) {
        KnowledgeBaseRepository.observeDocuments(context).catch { emit(emptyList()) }
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val tables by remember(context) {
        KnowledgeBaseRepository.observeTables(context).catch { emit(emptyList()) }
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0 = 文档库, 1 = 结构化微表
    var search by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    var readingId by rememberSaveable { mutableStateOf<String?>(null) }
    val libraryListState = rememberLazyListState()
    val viewerContext = LocalContext.current
    var showClipUrlDialog by remember { mutableStateOf(false) }
    var clipUrlDraft by remember { mutableStateOf("") }
    var showManualNoteDialog by remember { mutableStateOf(false) }
    var noteTitleDraft by remember { mutableStateOf("") }
    var noteBodyDraft by remember { mutableStateOf("") }

    var pendingUri by remember { mutableStateOf<Uri?>(null) }
    var needsLocalPack by remember { mutableStateOf<KnowledgeConversionOutcome.NeedsLocalPack?>(null) }
    var needsCloudConsent by remember { mutableStateOf<KnowledgeConversionOutcome.NeedsCloudConsent?>(null) }

    var selectedTable by remember { mutableStateOf<KbTableEntity?>(null) }
    var showCreateTableDialog by remember { mutableStateOf(false) }
    var newTableName by remember { mutableStateOf("") }
    var newTableDesc by remember { mutableStateOf("") }
    var newTableCols by remember { mutableStateOf("名称, 分类, 状态, 备注") }
    var showAddRowDialog by remember { mutableStateOf(false) }
    val rowFieldDrafts = remember { mutableStateMapOf<String, String>() }

    fun importFileUri(uri: Uri, allowLocalTruncate: Boolean = false) {
        if (busy) return
        busy = true
        statusMessage = "正在本地转换并建立分块索引…"
        pendingUri = uri
        scope.launch {
            try {
                when (val outcome = KnowledgeDocumentConverter.convertUri(context, uri, allowLocalTruncate = allowLocalTruncate)) {
                    is KnowledgeConversionOutcome.Ready -> {
                        try {
                            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        } catch (_: SecurityException) {
                            // Some providers only grant access for this session. The local copy is still readable.
                        }
                        val saved = KnowledgeBaseRepository.ingestMarkdown(
                            context = context,
                            title = outcome.title,
                            markdown = outcome.markdown,
                            sourceType = "local_file",
                            sourceUri = uri.toString(),
                            mimeType = outcome.mimeType,
                            conversionMode = outcome.conversionMode,
                        )
                        statusMessage = buildString {
                            append("已本地转 Markdown 并入库「${saved.title}」（${saved.chunkCount} 个检索块）")
                            outcome.truncatedNote?.let { append(" · $it") }
                        }
                        pendingUri = null
                    }
                    is KnowledgeConversionOutcome.NeedsLocalPack -> {
                        needsLocalPack = outcome
                        statusMessage = null
                    }
                    is KnowledgeConversionOutcome.NeedsCloudConsent -> {
                        needsCloudConsent = outcome
                        statusMessage = null
                    }
                    is KnowledgeConversionOutcome.Failed -> {
                        statusMessage = outcome.message
                        pendingUri = null
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (err: Exception) {
                statusMessage = "导入失败：${err.message ?: err.javaClass.simpleName}"
            } finally {
                busy = false
            }
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importFileUri(uri, allowLocalTruncate = false)
    }

    val filteredDocs = remember(documents, search) {
        val needle = search.trim()
        if (needle.isEmpty()) documents
        else documents.filter {
            it.title.contains(needle, ignoreCase = true) ||
                it.markdownContent.contains(needle, ignoreCase = true) ||
                it.tags.contains(needle, ignoreCase = true)
        }
    }

    val currentTable = selectedTable
    val currentRows by remember(context, currentTable?.id) {
        val tid = currentTable?.id
        if (tid == null) kotlinx.coroutines.flow.flowOf(emptyList())
        else KnowledgeBaseRepository.observeRows(context, tid).catch { emit(emptyList()) }
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    readingId?.let { id ->
        KnowledgeDocumentReader(id, onBack = { readingId = null })
        return
    }

    MiuixScaffoldPage(
        listState = libraryListState,
        title = currentTable?.name ?: "本地知识库",
        onBack = {
            if (currentTable != null) selectedTable = null else onBack()
        },
        compactTitle = true,
        aboveContent = {
            if (currentTable == null) {
                NexoSegmentedTabs(
                    tabs = listOf("文档库 (${documents.size})", "结构化微表 (${tables.size})"),
                    selectedTabIndex = selectedTab.coerceIn(0, 1),
                    onTabSelected = { selectedTab = it },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        },
        actions = {
            if (currentTable != null) {
                NexoIconButton(onClick = {
                    rowFieldDrafts.clear()
                    KnowledgeBaseRepository.parseColumns(currentTable).forEach { col -> rowFieldDrafts[col] = "" }
                    showAddRowDialog = true
                }) {
                    Icon(Icons.Rounded.Add, contentDescription = "新增记录")
                }
            } else if (selectedTab == 0) {
                NexoIconButton(enabled = !busy, onClick = {
                    runCatching { filePicker.launch(arrayOf("*/*")) }
                }) {
                    Icon(Icons.Rounded.UploadFile, contentDescription = "导入本地文件")
                }
            } else {
                NexoIconButton(onClick = { showCreateTableDialog = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = "新建微表")
                }
            }
        },
        overlay = {
            // 1. Local Linux conversion pack reminder dialog
            needsLocalPack?.let { pack ->
                NexoWindowDialog(
                    show = true,
                    title = "需要安装本地格式转换插件",
                    summary = pack.reason,
                    onDismissRequest = { needsLocalPack = null },
                ) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "Nexo 坚持本地优先转换，默认不会把你的文档上传到云端。安装「${pack.packDisplayName}」后即可离线转换该格式。",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        MiuixDialogActions(
                            confirmText = "去安装本地插件",
                            cancelText = "稍后再说",
                            onCancel = { needsLocalPack = null },
                            onConfirm = {
                                needsLocalPack = null
                                onOpenLinuxPlugins()
                            },
                        )
                    }
                }
            }

            // 2. Huge-file explicit user consent dialog
            needsCloudConsent?.let { huge ->
                NexoWindowDialog(
                    show = true,
                    title = "大文件解析方式确认",
                    summary = huge.reason,
                    onDismissRequest = { needsCloudConsent = null },
                ) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (huge.canLocalTruncate) {
                            NexoCompactAction(
                                text = "本地截断导入前段（零云端上传）",
                                onClick = {
                                    val uri = pendingUri
                                    needsCloudConsent = null
                                    if (uri != null) importFileUri(uri, allowLocalTruncate = true)
                                },
                            )
                        }
                        if (huge.suggestedPackName != null) {
                            NexoCompactAction(
                                text = "安装本地「${huge.suggestedPackName}」插件",
                                onClick = {
                                    needsCloudConsent = null
                                    onOpenLinuxPlugins()
                                },
                            )
                        }
                        Text(
                            "如需由云端多模态模型完整解析超大文件，可在对话中将其作为附件发送并由 AI 提炼后写入知识库，本界面绝不会未经确认自动上传。",
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        MiuixDialogActions(
                            confirmText = "知道了",
                            onCancel = { needsCloudConsent = null },
                            onConfirm = { needsCloudConsent = null },
                        )
                    }
                }
            }

            // 3. Web URL clipping dialog
            NexoWindowDialog(show = showClipUrlDialog, title = "网页剪藏到本地知识库", onDismissRequest = { if (!busy) showClipUrlDialog = false }) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    NexoTextField(
                        value = clipUrlDraft,
                        onValueChange = { clipUrlDraft = it.take(1024) },
                        label = "粘贴网页链接 (https://...)",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "本地抓取正文并清洗为 Markdown，自动切块供 AI 低 Token 检索。",
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    MiuixDialogActions(
                        confirmText = if (busy) "剪藏中…" else "开始剪藏",
                        cancelText = "取消",
                        confirmEnabled = !busy && clipUrlDraft.isNotBlank(),
                        onCancel = { showClipUrlDialog = false },
                        onConfirm = {
                            val url = clipUrlDraft.trim()
                            busy = true
                            scope.launch {
                                try {
                                    val res = KnowledgeBaseRepository.clipWebPage(context, url)
                                    res.fold(
                                        onSuccess = { doc ->
                                            statusMessage = "已剪藏「${doc.title}」（${doc.chunkCount} 个检索块）"
                                            clipUrlDraft = ""
                                            showClipUrlDialog = false
                                        },
                                        onFailure = { statusMessage = it.message ?: "网页剪藏失败" },
                                    )
                                } finally {
                                    busy = false
                                }
                            }
                        },
                    )
                }
            }

            // 4. Manual Markdown Note dialog
            NexoWindowDialog(show = showManualNoteDialog, title = "新建知识库 Markdown 文档", onDismissRequest = { showManualNoteDialog = false }) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    NexoTextField(
                        value = noteTitleDraft,
                        onValueChange = { noteTitleDraft = it.take(120) },
                        label = "文档标题",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    NexoTextField(
                        value = noteBodyDraft,
                        onValueChange = { noteBodyDraft = it.take(32_000) },
                        label = "Markdown 正文内容",
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 260.dp),
                    )
                    MiuixDialogActions(
                        confirmText = "保存入库",
                        cancelText = "取消",
                        confirmEnabled = noteBodyDraft.isNotBlank(),
                        onCancel = { showManualNoteDialog = false },
                        onConfirm = {
                            val title = noteTitleDraft.trim().ifBlank { "手动知识笔记" }
                            val body = noteBodyDraft.trim()
                            scope.launch {
                                val saved = KnowledgeBaseRepository.ingestMarkdown(
                                    context = context,
                                    title = title,
                                    markdown = body,
                                    sourceType = "manual",
                                    conversionMode = "manual",
                                )
                                statusMessage = "已入库「${saved.title}」（${saved.chunkCount} 块）"
                                noteTitleDraft = ""
                                noteBodyDraft = ""
                                showManualNoteDialog = false
                            }
                        },
                    )
                }
            }

            // 6. Create micro-table dialog
            NexoWindowDialog(show = showCreateTableDialog, title = "新建结构化微表", onDismissRequest = { showCreateTableDialog = false }) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        NexoCompactAction("读书清单", onClick = {
                            newTableName = "读书与资料库"
                            newTableDesc = "记录读过的书、笔记与评分"
                            newTableCols = "书名, 作者, 进度, 核心摘录"
                        })
                        NexoCompactAction("设备清单", onClick = {
                            newTableName = "常用设备与资产"
                            newTableDesc = "个人设备型号、购入时间与备注"
                            newTableCols = "设备名, 型号, 购入日期, 备注"
                        })
                    }
                    NexoTextField(
                        value = newTableName,
                        onValueChange = { newTableName = it.take(64) },
                        label = "数据表名称",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    NexoTextField(
                        value = newTableDesc,
                        onValueChange = { newTableDesc = it.take(160) },
                        label = "用途说明（可选）",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    NexoTextField(
                        value = newTableCols,
                        onValueChange = { newTableCols = it.take(240) },
                        label = "字段列（用中/英文逗号分隔）",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    MiuixDialogActions(
                        confirmText = "创建",
                        cancelText = "取消",
                        confirmEnabled = newTableName.isNotBlank() && newTableCols.isNotBlank(),
                        onCancel = { showCreateTableDialog = false },
                        onConfirm = {
                            val cols = newTableCols.split(',', '，').map(String::trim).filter(String::isNotEmpty)
                            if (cols.isNotEmpty()) {
                                scope.launch {
                                    val tbl = KnowledgeBaseRepository.createTable(context, newTableName, newTableDesc, cols)
                                    selectedTable = tbl
                                    newTableName = ""
                                    newTableDesc = ""
                                    showCreateTableDialog = false
                                }
                            }
                        },
                    )
                }
            }

            // 7. Add row dialog for active micro-table
            if (currentTable != null && showAddRowDialog) {
                val cols = remember(currentTable) { KnowledgeBaseRepository.parseColumns(currentTable) }
                NexoWindowDialog(show = true, title = "新增记录 · ${currentTable.name}", onDismissRequest = { showAddRowDialog = false }) {
                    Column(
                        Modifier.fillMaxWidth().heightIn(max = 400.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        cols.forEach { col ->
                            NexoTextField(
                                value = rowFieldDrafts[col].orEmpty(),
                                onValueChange = { rowFieldDrafts[col] = it.take(500) },
                                label = col,
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    MiuixDialogActions(
                        confirmText = "保存",
                        cancelText = "取消",
                        onCancel = { showAddRowDialog = false },
                        onConfirm = {
                            val map = cols.associateWith { rowFieldDrafts[it].orEmpty() }
                            scope.launch {
                                KnowledgeBaseRepository.upsertRow(context, currentTable.id, map)
                                showAddRowDialog = false
                            }
                        },
                    )
                }
            }
        },
    ) {
        statusMessage?.let { msg ->
            item("kb_status") {
                NexoSettingsCard(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    BasicComponent(title = msg)
                }
            }
        }

        if (currentTable != null) {
            val cols = KnowledgeBaseRepository.parseColumns(currentTable)
            item("table_header") {
                NexoSettingsCard(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(currentTable.description.ifBlank { "结构化微表 · AI 可通过 knowledge_table_query / upsert 直接读写" }, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        Text("字段：${cols.joinToString(" / ")}", style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.primary)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NexoCompactAction("新增一行", onClick = {
                                rowFieldDrafts.clear()
                                cols.forEach { rowFieldDrafts[it] = "" }
                                showAddRowDialog = true
                            })
                            NexoCompactAction("删除此表", onClick = {
                                scope.launch {
                                    KnowledgeBaseRepository.deleteTable(context, currentTable.id)
                                    selectedTable = null
                                }
                            })
                        }
                    }
                }
            }
            if (currentRows.isEmpty()) {
                item("table_empty") {
                    Text("暂无记录，点击「新增一行」或让 AI 帮你录入。", Modifier.padding(horizontal = 24.dp, vertical = 14.dp), style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            } else {
                items(currentRows, key = { it.id }) { row ->
                    val values = remember(row.valuesJson) { KnowledgeBaseRepository.parseRowValues(row) }
                    val primary = cols.firstOrNull()?.let { values[it] }.orEmpty().ifBlank { "未命名条目" }
                    val summary = cols.drop(1).mapNotNull { col -> values[col]?.takeIf(String::isNotBlank)?.let { "$col：$it" } }.joinToString(" · ")
                    NexoSettingsCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(primary, style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (summary.isNotBlank()) {
                                    Text(summary, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            NexoIconButton(onClick = { scope.launch { KnowledgeBaseRepository.deleteRow(context, row.id) } }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除行", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        } else if (selectedTab == 0) {
            item("kb_actions") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        KnowledgeEntryActionCard(
                            title = "导入文件",
                            caption = "文档 / PDF / 图片OCR",
                            icon = Icons.Rounded.UploadFile,
                            tone = NexoIconTone.MODEL,
                            enabled = !busy,
                            onClick = { runCatching { filePicker.launch(arrayOf("*/*")) } },
                            modifier = Modifier.weight(1f),
                        )
                        KnowledgeEntryActionCard(
                            title = "网页剪藏",
                            caption = "链接转 Markdown",
                            icon = Icons.Rounded.Language,
                            tone = NexoIconTone.SYSTEM,
                            enabled = !busy,
                            onClick = { showClipUrlDialog = true },
                            modifier = Modifier.weight(1f),
                        )
                        KnowledgeEntryActionCard(
                            title = "新建笔记",
                            caption = "手动记录与沉淀",
                            icon = Icons.Rounded.EditNote,
                            tone = NexoIconTone.MEMORY,
                            enabled = !busy,
                            onClick = { showManualNoteDialog = true },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    NexoSettingsCard(Modifier.fillMaxWidth()) {
                        Box(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            NexoTextField(
                                value = search,
                                onValueChange = { search = it.take(100) },
                                label = "搜索知识库文档与正文",
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
            if (filteredDocs.isEmpty()) {
                item("kb_docs_empty") {
                    NexoSettingsCard(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        BasicComponent(
                            title = if (search.isBlank()) "本地知识库为空" else "未匹配到相关文档",
                            summary = "支持 TXT / MD / CSV / JSON / HTML / DOCX / PDF 与图片离线 OCR 识别入库。",
                        )
                    }
                }
            } else {
                items(filteredDocs, key = { it.id }) { doc ->
                    val dateLabel = remember(doc.updatedAt) { DateFormat.getDateInstance(DateFormat.SHORT).format(Date(doc.updatedAt)) }
                    NexoSettingsCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                DetailListRow(
                                    title = doc.title,
                                    subtitle = "${conversionLabel(doc.conversionMode)} · ${doc.chunkCount} 块 · ${doc.charCount} 字 · $dateLabel",
                                    icon = if (doc.sourceType == "web_clip") Icons.Rounded.Language else Icons.Rounded.Description,
                                    tone = NexoIconTone.MEMORY,
                                    onClick = {
                                        if (!doc.hasKnowledgeOriginal) readingId = doc.id
                                        else scope.launch {
                                            if (!openKnowledgeOriginal(viewerContext, doc)) readingId = doc.id
                                        }
                                    },
                                )
                            }
                            if (doc.hasKnowledgeOriginal) {
                                NexoIconButton(onClick = { readingId = doc.id }) {
                                    Icon(Icons.Rounded.LibraryBooks, contentDescription = "在 Nexo 阅读")
                                }
                            }
                        }
                    }
                }
            }
        } else {
            item("kb_tables_intro") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    NexoSettingsSmallTitle("结构化微表")
                    NexoCompactAction("新建微表", icon = Icons.Rounded.Add, onClick = { showCreateTableDialog = true })
                }
            }
            if (tables.isEmpty()) {
                item("kb_tables_empty") {
                    NexoSettingsCard(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        BasicComponent(title = "暂无结构化微表", summary = "点击上方「新建微表」或一键套用读书/设备模板开始使用。")
                    }
                }
            } else {
                items(tables, key = { it.id }) { table ->
                    val cols = remember(table.columnsJson) { KnowledgeBaseRepository.parseColumns(table) }
                    NexoSettingsCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        DetailListRow(
                            title = table.name,
                            subtitle = table.description.ifBlank { "字段：${cols.joinToString(" · ")}" },
                            icon = Icons.Rounded.TableChart,
                            tone = NexoIconTone.MEMORY,
                            onClick = { selectedTable = table },
                        )
                    }
                }
            }
        }
        item("kb_bottom_spacer") { Spacer(Modifier.size(20.dp)) }
    }
}

@Composable
private fun KnowledgeEntryActionCard(
    title: String,
    caption: String,
    icon: ImageVector,
    tone: NexoIconTone,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val dark = colors.surface.luminance() < 0.42f
    val shape = remember { smoothShape(16.dp) }
    NexoSettingsCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .clickable(enabled = enabled, onClick = onClick)
                .background(tone.accent.copy(alpha = if (dark) 0.08f else 0.055f))
                .border(0.5.dp, tone.accent.copy(alpha = if (dark) 0.22f else 0.16f), shape)
                .padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            NexoIconTile(icon = icon, tone = tone, size = 38.dp, glyphSize = 20.dp)
            Text(
                text = title,
                style = MiuixTheme.textStyles.body2,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface.copy(alpha = if (enabled) 1f else 0.45f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = caption,
                style = MiuixTheme.textStyles.footnote2,
                color = colors.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

internal fun conversionLabel(mode: String): String = when (mode) {
    "local_android_ocr" -> "本地离线 OCR 转 MD"
    "local_image_note" -> "图片记录"
    "local_linux" -> "本地 Linux 插件转 MD"
    "web_clip" -> "网页剪藏"
    "cloud_authorized" -> "云端授权解析"
    "manual" -> "手动笔记"
    else -> "本地直转 MD"
}
