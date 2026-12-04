package io.github.mangi.nexo.agent.runtime

import android.content.Context
import android.util.AtomicFile
import io.github.mangi.nexo.agent.model.AgentConversationCodec
import io.github.mangi.nexo.data.repository.NexoExecutionStore
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** A staged result can be recovered only after its exact reference is committed in the ledger. */
internal object AgentPendingTerminalReceipt {
    @Serializable
    data class Receipt(
        val reference: String,
        val handoffId: String,
        val source: String,
        val owner: String,
        val dismissEntrySurface: Boolean,
        val createdAt: Long,
        val result: AgentRuntimeWire.RunResult,
    ) {
        fun completed() = AgentRuntimeWire.CompletedRun(
            AgentRuntimeWire.EntryHandoff(handoffId, source, owner, dismissEntrySurface), result, createdAt,
        )
    }

    fun stage(context: Context, handoff: AgentRuntimeWire.EntryHandoff, result: AgentRuntimeWire.RunResult): Receipt {
        require(result.runId.isNotBlank() && result.contextSnapshotRef.isBlank())
        val reference = "nexo-result://${UUID.randomUUID()}"
        val transcript = if (result.operation == AgentRuntimeWire.OP_DIRECT_MEDIA) emptyList() else
            AgentConversationCodec.decodeTranscript(AgentConversationCodec.encodeTranscriptForStorage(result.transcript))
        val receipt = Receipt(reference, handoff.id, handoff.source, handoff.payload,
            handoff.dismissEntrySurfaceOnForegroundOperation, System.currentTimeMillis(), result.copy(transcript = transcript))
        val file = file(context, result.runId)
        check(file.baseFile.parentFile?.let { it.isDirectory || it.mkdirs() || it.isDirectory } == true)
        val output = file.startWrite()
        try {
            output.write(Json.encodeToString(receipt).toByteArray(Charsets.UTF_8))
            file.finishWrite(output)
        } catch (failure: Throwable) {
            file.failWrite(output)
            throw failure
        }
        return receipt
    }

    fun read(context: Context, runId: String): Receipt? = read(file(context, runId))?.takeIf { it.result.runId == runId }

    fun recoverAll(context: Context): Sequence<Receipt> = directory(context).listFiles()
        .orEmpty().asSequence().filter { it.name.endsWith(".json") }.mapNotNull { file ->
            runCatching { read(AtomicFile(file)) }.getOrNull()
        }

    fun isCommitted(context: Context, receipt: Receipt): Boolean = NexoExecutionStore.get(context)
        .hasTerminalResult(NexoRunMapper.canonicalRunId(receipt.result.runId), receipt.reference)

    fun discard(context: Context, runId: String) = file(context, runId).delete()

    private fun read(file: AtomicFile): Receipt? {
        val input = try { file.openRead() } catch (_: FileNotFoundException) { return null }
        return input.bufferedReader(Charsets.UTF_8).use { Json.decodeFromString<Receipt>(it.readText()) }
    }

    private fun file(context: Context, runId: String): AtomicFile {
        val hash = MessageDigest.getInstance("SHA-256").digest(runId.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return AtomicFile(File(directory(context), "$hash.json"))
    }

    private fun directory(context: Context) = File(context.applicationContext.noBackupFilesDir, "terminal-receipts")
}
