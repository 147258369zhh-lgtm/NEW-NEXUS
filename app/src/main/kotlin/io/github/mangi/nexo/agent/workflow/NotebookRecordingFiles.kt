package io.github.mangi.nexo.agent.workflow

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import io.github.mangi.nexo.agent.voice.SpeechRecorder
import io.github.mangi.nexo.agent.voice.pcmToWav
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import org.json.JSONObject

internal data class NotebookRecordingDraft(
    val id: String, val noteId: String, val audioName: String, val createdAt: Long,
    val folderId: String?, val existingNote: Boolean,
)

/** Audio is written to disk as it arrives; the journal is removed only after Room accepts it. */
internal class NotebookRecordingFiles(context: Context) {
    private val root = File(context.applicationContext.filesDir, "independent-notepad").apply { mkdirs() }
    private val journals = File(root, "recordings").apply { mkdirs() }

    fun create(noteId: String?, folderId: String?, activate: Boolean = false): NotebookRecordingDraft = synchronized(journalLock) {
        val id = UUID.randomUUID().toString()
        val draft = NotebookRecordingDraft(id, noteId ?: UUID.randomUUID().toString(), "$id.wav",
            System.currentTimeMillis(), folderId, noteId != null)
        val record = JSONObject().put("id", id).put("noteId", draft.noteId).put("audioName", draft.audioName)
            .put("createdAt", draft.createdAt).put("folderId", folderId).put("existingNote", draft.existingNote)
        val atomic = journal(id)
        if (activate) check(activeId == null) { "已有笔记录音正在进行" }
        val output = atomic.startWrite()
        try {
            output.write(record.toString().toByteArray(Charsets.UTF_8))
            output.fd.sync()
            atomic.finishWrite(output)
            check(atomic.baseFile.isFile) { "录音恢复记录写入失败" }
        } catch (error: Exception) {
            atomic.failWrite(output)
            throw error
        }
        if (activate) activeId = id
        draft
    }

    fun pending(): List<NotebookRecordingDraft> = synchronized(journalLock) {
        journalIds().filter { it != activeId }.mapNotNull { id ->
            try {
                val json = journal(id).openRead().bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
                require(json.getString("id") == id && json.getString("audioName") == "$id.wav")
                val noteId = json.getString("noteId")
                require(noteId.isNotBlank() && noteId.length <= 512)
                NotebookRecordingDraft(id, noteId, "$id.wav", json.getLong("createdAt"),
                    json.optString("folderId").takeUnless { it.isBlank() || it == "null" }, json.optBoolean("existingNote"))
            } catch (_: Exception) {
                Log.w("NotebookRecording", "Could not read one recording journal; retained its files")
                null
            }
        }
    }

    fun protectedAudioNames(): Set<String> = synchronized(journalLock) {
        (journalIds() + listOfNotNull(activeId)).mapTo(mutableSetOf()) { "$it.wav" }
    }

    private fun journalIds() = journals.listFiles().orEmpty().mapNotNull { file ->
        file.name.removeSuffix(".bak").removeSuffix(".json").takeIf { it.matches(ID) }
    }.distinct()
    private fun journal(id: String) = AtomicFile(File(journals, "$id.json"))

    fun audio(draft: NotebookRecordingDraft): File {
        require(draft.id.matches(ID) && draft.audioName == "${draft.id}.wav")
        return File(root, draft.audioName)
    }

    fun acknowledge(draft: NotebookRecordingDraft) = synchronized(journalLock) { journal(draft.id).delete() }
    fun discard(draft: NotebookRecordingDraft) = synchronized(journalLock) {
        // A failed delete must not let an abandoned recording become a note on the next launch.
        acknowledge(draft)
        audio(draft).delete()
    }

    fun deactivate(draft: NotebookRecordingDraft) = synchronized(journalLock) {
        if (activeId == draft.id) activeId = null
    }

    companion object {
        private val ID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        private val journalLock = Any()
        private var activeId: String? = null
    }
}

internal const val NOTEBOOK_MAX_PCM_BYTES = SpeechRecorder.RATE * 2L * 60 * 60
private val notebookWavHeader = pcmToWav(ByteArray(0))
private const val NOTEBOOK_WAV_HEADER_SIZE = 44

/** Checkpointing a valid WAV header also allows recovery after the Android process is killed. */
internal class NotebookWavWriter(file: File) : AutoCloseable {
    private val output = RandomAccessFile(file, "rw")
    var bytes: Long = 0; private set
    init {
        try {
            output.setLength(0)
            output.write(notebookWavHeader)
            output.fd.sync()
        } catch (error: Exception) {
            runCatching { output.close() }
            throw error
        }
    }
    fun append(data: ByteArray, count: Int = data.size) {
        require(count in 0..data.size && count % 2 == 0)
        require(bytes + count <= NOTEBOOK_MAX_PCM_BYTES) { "已达到 60 分钟，录音已保存" }
        output.seek(NOTEBOOK_WAV_HEADER_SIZE + bytes); output.write(data, 0, count); bytes += count
    }
    fun checkpoint() {
        output.seek(4); output.writeInt(Integer.reverseBytes((36 + bytes).toInt()))
        output.seek(40); output.writeInt(Integer.reverseBytes(bytes.toInt()))
        output.fd.sync()
    }
    override fun close() { try { checkpoint() } finally { output.close() } }
}

/** Only our own journaled recordings are repaired; arbitrary imported WAV files stay untouched. */
internal fun repairNotebookRecording(file: File): Long {
    if (!file.exists() || file.length() == 0L) return 0
    RandomAccessFile(file, "rw").use { output ->
        val bytes = notebookRecordingPcmSize(output, requireCheckpoint = false)
        output.setLength(NOTEBOOK_WAV_HEADER_SIZE + bytes)
        output.seek(4); output.writeInt(Integer.reverseBytes((36 + bytes).toInt()))
        output.seek(40); output.writeInt(Integer.reverseBytes(bytes.toInt())); output.fd.sync()
        return bytes
    }
}

/** The two length words can be stale after interruption, but all format bytes must match. */
internal fun notebookRecordingPcmSize(input: RandomAccessFile, requireCheckpoint: Boolean): Long {
    val header = ByteArray(NOTEBOOK_WAV_HEADER_SIZE)
    input.readFully(header)
    require(header.indices.all { it in 4..7 || it in 40..43 || header[it] == notebookWavHeader[it] }) {
        "录音文件格式无效，原文件已保留"
    }
    val available = input.length() - NOTEBOOK_WAV_HEADER_SIZE
    val bytes = (available / 2 * 2).coerceAtMost(NOTEBOOK_MAX_PCM_BYTES)
    if (requireCheckpoint) {
        val lengths = java.nio.ByteBuffer.wrap(header).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        require(bytes == available && lengths.getInt(4).toLong() == bytes + 36 && lengths.getInt(40).toLong() == bytes) {
            "录音文件不完整，原录音已保留"
        }
    }
    return bytes
}
