package io.github.mangi.nexo.ui.components

import android.app.Application
import androidx.compose.runtime.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.mangi.nexo.agent.workflow.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/** Serial autosave survives page disposal; only immutable snapshots cross the storage boundary. */
internal class NotebookEditorState(app: Application) : AndroidViewModel(app) {
    val repository = NotebookRepository(app)
    val ai = NotebookAi(app, repository)
    var ready by mutableStateOf(false); private set
    var editor by mutableStateOf<NotepadEntry?>(null); private set
    var body by mutableStateOf(TextFieldValue()); private set
    var saveStatus by mutableStateOf("已保存"); private set
    var error by mutableStateOf<String?>(null)
    var undoAvailable by mutableStateOf(false); private set
    var redoAvailable by mutableStateOf(false); private set
    var closing by mutableStateOf(false); private set
    private var saved: NotepadEntry? = null
    private var pending: Job? = null
    private val gate = Mutex()
    private val undo = ArrayDeque<NotepadEntry>()
    private val redo = ArrayDeque<NotepadEntry>()
    private var lastHistoryAt = 0L
    private var checkpointed = false
    private val initialized = CompletableDeferred<Unit>()

    init { viewModelScope.launch {
        try {
            repository.initialize(); repository.lastEditor()?.let { openInternal(it) }; ready = true
            initialized.complete(Unit)
        } catch (e: Exception) {
            error = e.message ?: "无法读取笔记，原数据已保留"
            initialized.completeExceptionally(e)
        }
    } }

    suspend fun importAttachment(owner: String, folder: String?, uri: android.net.Uri, label: String) {
        withContext(NonCancellable) {
            initialized.await()
            val name = repository.importAttachment(uri)
            snapshotFlow { !closing }.first { it }
            val current = editor?.takeIf { it.id == owner }
            if (current != null) {
                val link = "\n[$label](notepad:$name)\n"
                val start = body.selection.min; val end = body.selection.max
                val text = body.text.replaceRange(start, end, link)
                require(text.length <= 256_000 && current.attachments.size < 100) { "笔记内容或附件数量超过上限，原文件已保留" }
                change(current.withEditorChanges(text, current.attachments + name))
                body = TextFieldValue(text, TextRange(start + link.length))
                check(flush()) { "附件暂未保存成功，请重试保存" }
            } else {
                val original = repository.read(owner)
                val base = original ?: NotepadEntry(owner, System.currentTimeMillis(), "", folderId = folder)
                val updated = repository.save(base.copy(text = base.text + "\n[$label](notepad:$name)\n",
                    attachments = base.attachments + name)).entry
                if (editor == null) openInternal(updated)
            }
        }
    }

    suspend fun saveAiDraft(result: NotebookAiResult, title: String): NotepadEntry {
        val references = result.sources.joinToString("\n") {
            val label = it.title.replace(Regex("[\\[\\]\\r\\n]"), " ").trim().ifBlank { "来源笔记" }
            "- [$label](notepad-note:${android.net.Uri.encode(it.id)})"
        }
        val entry = repository.save(NotepadEntry(UUID.randomUUID().toString(), System.currentTimeMillis(),
            result.content + "\n\n来源笔记：\n" + references, title = title.take(300), source = "notebook-ai")).entry
        repository.rememberEditor(editor?.id)
        return entry
    }

    fun newNote(folder: String?) {
        if (closing || !ready) return
        val entry = NotepadEntry(UUID.randomUUID().toString(), System.currentTimeMillis(), "", folderId = folder)
        openInternal(entry)
    }
    suspend fun open(id: String) {
        initialized.await()
        if (!flush()) return
        val previous = editor?.id
        repository.read(id)?.let {
            openInternal(it); repository.rememberEditor(id)
            if (previous != null && previous != id) repository.editingFinished(previous)
        }
    }
    suspend fun refreshRecording(id: String) {
        if (editor?.id != id) return
        if (!flush()) return
        gate.withLock {
            val current = editor ?: return@withLock
            if (current.id == id && current == saved) {
                val refreshed = repository.read(id)
                if (refreshed != null && current == editor && refreshed != current) openInternal(refreshed)
            }
        }
    }
    private fun openInternal(entry: NotepadEntry) {
        editor = entry; saved = entry.takeIf { it.revision > 0 }; body = TextFieldValue(entry.text)
        undo.clear(); redo.clear(); updateHistory(); saveStatus = if (entry.revision == 0L) "草稿" else "已保存"
        checkpointed = false
    }
    fun changeTitle(value: String) { if (!closing) editor?.let { change(it.copy(title = value.take(300))) } }
    fun changeBody(value: TextFieldValue) {
        if (closing) return
        body = value
        editor?.let { if (value.text != it.text) change(it.withEditorChanges(value.text, it.attachments)) }
    }
    fun change(entry: NotepadEntry, history: Boolean = true) {
        if (closing) return
        val old = editor ?: return
        if (old == entry) return
        if (history) {
            if (undo.isEmpty() || System.currentTimeMillis() - lastHistoryAt > 600 || old.text == entry.text || old.attachments != entry.attachments) {
                undo.addLast(old); if (undo.size > 60) undo.removeFirst()
            }
            lastHistoryAt = System.currentTimeMillis(); redo.clear(); updateHistory()
        }
        editor = entry
        if (body.text != entry.text) body = TextFieldValue(entry.text, TextRange(entry.text.length))
        saveStatus = "未保存"; pending?.cancel()
        pending = viewModelScope.launch { delay(450); saveInBackground() }
    }
    fun undo() { val old = undo.removeLastOrNull() ?: return; editor?.let(redo::addLast); applyHistory(old) }
    fun redo() { val next = redo.removeLastOrNull() ?: return; editor?.let(undo::addLast); applyHistory(next) }
    private fun applyHistory(value: NotepadEntry) {
        val current = editor ?: return
        change(value.copy(id = current.id, revision = current.revision, updatedAt = current.updatedAt), false)
        updateHistory()
    }
    private fun updateHistory() { undoAvailable = undo.isNotEmpty(); redoAvailable = redo.isNotEmpty() }
    fun format(prefix: String, suffix: String = "") {
        val range = body.selection
        val start = range.min; val end = range.max
        val replacement = prefix + body.text.substring(start, end) + suffix
        val value = body.text.replaceRange(start, end, replacement)
        changeBody(TextFieldValue(value, if (start == end) TextRange(start + prefix.length) else TextRange(start + prefix.length, end + prefix.length)))
    }
    fun insert(value: String) {
        val start = body.selection.min; val end = body.selection.max
        changeBody(TextFieldValue(body.text.replaceRange(start, end, value), TextRange(start + value.length)))
    }

    suspend fun flush(retainVersion: Boolean = false, reason: String = "编辑前"): Boolean = gate.withLock {
        val before = editor ?: return@withLock true
        if (before == saved) return@withLock true
        if (before.revision == 0L && before.text.isBlank() && before.title.isBlank() && before.attachments.isEmpty()) return@withLock true
        saveStatus = "正在保存…"
        try {
            val base = saved
            val result = withContext(NonCancellable) { repository.save(before, retainVersion || !checkpointed, reason, base) }
            checkpointed = true
            val current = editor
            if (current?.id == before.id) {
                saved = result.entry
                editor = if (current == before) result.entry else current.withRecordingAttachments(result.addedRecordings).copy(id = result.entry.id,
                    title = if (result.conflictCopy && current.title == before.title) result.entry.title else current.title,
                    revision = result.entry.revision, updatedAt = result.entry.updatedAt)
                if (body.text != editor?.text) body = body.copy(text = requireNotNull(editor).text)
                saveStatus = if (editor == saved) "已保存" else "未保存"
                if (result.conflictCopy) error = "笔记已被其他操作修改，当前编辑已保存为冲突副本，两个版本均已保留。"
            }
            true
        } catch (e: Exception) {
            error = e.message ?: "保存失败，当前编辑仍保留，请重试"; saveStatus = "保存失败，点击重试"; false
        }
    }
    suspend fun home(): Boolean {
        closing = true
        pending?.cancel()
        try {
            if (!flush()) return false
            val previous = editor?.id
            repository.rememberEditor(null)
            editor = null; saved = null
            if (previous != null) repository.editingFinished(previous)
            return true
        } finally { closing = false }
    }
    fun saveInBackground() { viewModelScope.launch { flush() } }
    suspend fun restoreVersion(id: String) {
        closing = true
        try {
            if (!flush()) return
            val current = editor ?: return
            val result = repository.restoreVersion(current.id, id, current.revision)
            openInternal(result.entry)
            if (result.conflictCopy) error = "原笔记有更新，恢复的版本已另存为冲突副本。"
        } finally { closing = false }
    }
    suspend fun applyAi(text: String, base: NotepadEntry, selection: TextRange?, mode: String) {
        val current = editor ?: return
        if (mode != "new") check(current.id == base.id && current.text == base.text && current.title == base.title) {
            "原文已更新。AI 结果仍在预览中，请另存为新笔记，避免覆盖刚才的编辑。"
        }
        closing = true
        try {
            if (!flush()) return
            if (mode == "new") {
                repository.save(NotepadEntry(UUID.randomUUID().toString(), System.currentTimeMillis(), text,
                    title = "${base.displayTitle().take(240)} · AI 草稿", source = "notepad:${base.id}"))
                repository.rememberEditor(editor?.id)
                return
            }
            val now = requireNotNull(editor)
            val next = if (mode == "replace") {
                if (selection == null) text else now.text.replaceRange(selection.min, selection.max, text)
            } else now.text + (if (now.text.isBlank()) "" else "\n\n") + text
            val result = repository.save(now.withEditorChanges(next, now.attachments), retainVersion = true, reason = "应用 AI 结果前")
            undo.addLast(now); redo.clear(); updateHistory()
            saved = result.entry; editor = result.entry; body = TextFieldValue(next, TextRange(next.length)); saveStatus = "已保存"
            if (result.conflictCopy) error = "原笔记有更新，AI 结果已保存为冲突副本。"
        } finally { closing = false }
    }
}
