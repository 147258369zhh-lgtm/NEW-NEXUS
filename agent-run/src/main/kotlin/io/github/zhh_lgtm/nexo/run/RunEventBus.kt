package io.github.zhh_lgtm.nexo.run

import io.github.zhh_lgtm.nexo.kernel.api.RunEventEnvelope
import io.github.zhh_lgtm.nexo.kernel.api.RunEventType
import io.github.zhh_lgtm.nexo.kernel.api.RunId
import io.github.zhh_lgtm.nexo.kernel.api.RunState
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformWhile

/**
 * Per-run ordered event stream with monotonic sequences, bounded replay ring, and delta coalescing
 * under backpressure so lifecycle transitions are never dropped on reconnect or slow consumers.
 */
class RunEventBus(
    private val maxBufferedEvents: Int = DEFAULT_MAX_BUFFERED_EVENTS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    init {
        require(maxBufferedEvents >= 8) { "maxBufferedEvents must be >= 8" }
    }

    private data class Signal(
        val latestSeq: Long = -1L,
        val closed: Boolean = false,
    )

    private class RunChannel(
        private val maxBufferedEvents: Int,
    ) {
        private val lock = Any()
        private val ring = ArrayDeque<RunEventEnvelope>()
        private var nextSeq = 0L
        private var closed = false
        val signal = MutableStateFlow(Signal())

        fun publish(
            runId: RunId,
            type: RunEventType,
            state: RunState?,
            payloadJson: String,
            isDelta: Boolean,
            createdAtMs: Long,
        ): RunEventEnvelope {
            val envelope = synchronized(lock) {
                val seq = nextSeq++
                val created = RunEventEnvelope(
                    runId = runId,
                    seq = seq,
                    createdAtMs = createdAtMs,
                    type = type,
                    state = state,
                    payloadJson = payloadJson,
                    isDelta = isDelta,
                )
                appendLocked(created)
                created
            }
            signal.value = Signal(latestSeq = envelope.seq, closed = closed)
            return envelope
        }

        fun publishEnvelope(envelope: RunEventEnvelope): RunEventEnvelope {
            val normalized = synchronized(lock) {
                val seq = if (envelope.seq >= nextSeq) {
                    nextSeq = envelope.seq + 1L
                    envelope.seq
                } else {
                    nextSeq++
                }
                val item = if (seq == envelope.seq) envelope else envelope.copy(seq = seq)
                appendLocked(item)
                item
            }
            signal.value = Signal(latestSeq = normalized.seq, closed = closed)
            return normalized
        }

        private fun appendLocked(envelope: RunEventEnvelope) {
            if (ring.size >= maxBufferedEvents) {
                if (!coalesceDeltasLocked(envelope)) {
                    val deltaIndex = ring.indexOfFirst { it.isDelta }
                    if (deltaIndex >= 0) {
                        ring.removeAt(deltaIndex)
                    } else if (ring.isNotEmpty()) {
                        ring.removeFirst()
                    }
                    ring.addLast(envelope)
                }
            } else {
                ring.addLast(envelope)
            }
        }

        private fun coalesceDeltasLocked(incoming: RunEventEnvelope): Boolean {
            if (incoming.isDelta && ring.isNotEmpty()) {
                val tail = ring.last()
                if (tail.isDelta && tail.type == incoming.type && tail.state == incoming.state) {
                    val mergedPayload = mergeDeltaPayload(tail.payloadJson, incoming.payloadJson)
                    if (mergedPayload != null) {
                        ring.removeLast()
                        ring.addLast(incoming.copy(payloadJson = mergedPayload))
                        return true
                    }
                }
            }
            // Coalesce the oldest adjacent delta pair inside the ring to free space for non-delta events.
            for (i in 0 until ring.size - 1) {
                val first = ring[i]
                val second = ring[i + 1]
                if (first.isDelta && second.isDelta && first.type == second.type && first.state == second.state) {
                    val mergedPayload = mergeDeltaPayload(first.payloadJson, second.payloadJson) ?: continue
                    ring[i] = second.copy(payloadJson = mergedPayload)
                    ring.removeAt(i + 1)
                    ring.addLast(incoming)
                    return true
                }
            }
            return false
        }

        fun drainAfter(afterSequence: Long): List<RunEventEnvelope> = synchronized(lock) {
            if (ring.isEmpty()) emptyList()
            else ring.filter { it.seq > afterSequence }
        }

        fun latestSequence(): Long = synchronized(lock) { nextSeq - 1L }

        fun isClosed(): Boolean = synchronized(lock) { closed }

        fun close() {
            val latest = synchronized(lock) {
                closed = true
                nextSeq - 1L
            }
            signal.value = Signal(latestSeq = latest, closed = true)
        }
    }

    private val channels = ConcurrentHashMap<RunId, RunChannel>()

    private fun channelFor(runId: RunId): RunChannel =
        channels.computeIfAbsent(runId) { RunChannel(maxBufferedEvents) }

    fun publish(
        runId: RunId,
        type: RunEventType,
        state: RunState? = null,
        payloadJson: String = "",
        isDelta: Boolean = false,
        createdAtMs: Long = clock(),
    ): RunEventEnvelope = channelFor(runId).publish(runId, type, state, payloadJson, isDelta, createdAtMs)

    fun publishEnvelope(envelope: RunEventEnvelope): RunEventEnvelope =
        channelFor(envelope.runId).publishEnvelope(envelope)

    fun snapshot(runId: RunId, afterSequence: Long = -1L): List<RunEventEnvelope> =
        channels[runId]?.drainAfter(afterSequence).orEmpty()

    fun latestSequence(runId: RunId): Long = channels[runId]?.latestSequence() ?: -1L

    fun close(runId: RunId) {
        channelFor(runId).close()
    }

    fun remove(runId: RunId) {
        channels.remove(runId)?.close()
    }

    fun events(runId: RunId, afterSequence: Long = -1L): Flow<RunEventEnvelope> = flow {
        val channel = channelFor(runId)
        var cursor = afterSequence
        // Emit any already-buffered events first.
        for (item in channel.drainAfter(cursor)) {
            emit(item)
            cursor = item.seq
        }
        if (channel.isClosed() && cursor >= channel.latestSequence()) return@flow

        channel.signal
            .transformWhile { sig ->
                val pending = channel.drainAfter(cursor)
                for (item in pending) {
                    emit(item)
                    cursor = item.seq
                }
                !(sig.closed && cursor >= sig.latestSeq)
            }
            .collect { emit(it) }
        // Final drain in case an event landed immediately before close.
        for (item in channel.drainAfter(cursor)) {
            emit(item)
            cursor = item.seq
        }
    }

    companion object {
        const val DEFAULT_MAX_BUFFERED_EVENTS = 512

        private val DISCRIMINATOR_KEYS = setOf("type", "round", "index", "kind", "block_id", "tool_call_id")
        private val TEXT_DELTA_KEYS = setOf("delta", "text", "content", "chunk")

        private sealed interface JsonVal {
            data class Str(val value: String) : JsonVal
            data class Raw(val raw: String) : JsonVal
        }

        internal fun mergeDeltaPayload(first: String, second: String): String? {
            val a = first.trim()
            val b = second.trim()
            val aLooksJson = a.startsWith("{")
            val bLooksJson = b.startsWith("{")
            if (!aLooksJson && !bLooksJson) return first + second
            if (!aLooksJson || !bLooksJson) return null
            val firstObj = parseJsonObject(a) ?: return null
            val secondObj = parseJsonObject(b) ?: return null
            for (key in DISCRIMINATOR_KEYS) {
                val v1 = firstObj[key]
                val v2 = secondObj[key]
                if (v1 != null && v2 != null && v1 != v2) return null
            }
            var mergedAnyText = false
            val merged = LinkedHashMap<String, JsonVal>(firstObj)
            for ((key, v2) in secondObj) {
                val v1 = merged[key]
                if (key in TEXT_DELTA_KEYS && v1 is JsonVal.Str && v2 is JsonVal.Str) {
                    merged[key] = JsonVal.Str(v1.value + v2.value)
                    mergedAnyText = true
                } else if (key == "delta_chars" && v1 is JsonVal.Raw && v2 is JsonVal.Raw) {
                    val sum = v1.raw.toLongOrNull()?.let { x -> v2.raw.toLongOrNull()?.let { y -> x + y } }
                    merged[key] = if (sum != null) JsonVal.Raw(sum.toString()) else v2
                } else {
                    merged[key] = v2
                }
            }
            if (!mergedAnyText) return null
            return formatJsonObject(merged)
        }

        private fun parseJsonObject(input: String): LinkedHashMap<String, JsonVal>? {
            var idx = 0
            val n = input.length
            fun skipWs() { while (idx < n && input[idx].isWhitespace()) idx++ }
            fun readString(): String? {
                if (idx >= n || input[idx] != '"') return null
                idx++
                val sb = StringBuilder()
                while (idx < n) {
                    val c = input[idx++]
                    if (c == '"') return sb.toString()
                    if (c == '\\') {
                        if (idx >= n) return null
                        when (val esc = input[idx++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (idx + 4 > n) return null
                                val code = input.substring(idx, idx + 4).toIntOrNull(16) ?: return null
                                sb.append(code.toChar())
                                idx += 4
                            }
                            else -> return null
                        }
                    } else if (c.code < 0x20) {
                        return null
                    } else {
                        sb.append(c)
                    }
                }
                return null
            }
            fun readValue(): JsonVal? {
                skipWs()
                if (idx >= n) return null
                return when (val c = input[idx]) {
                    '"' -> readString()?.let(JsonVal::Str)
                    '{', '[' -> {
                        val start = idx
                        val stack = ArrayDeque<Char>()
                        stack.addLast(if (c == '{') '}' else ']')
                        idx++
                        while (idx < n && stack.isNotEmpty()) {
                            when (val ch = input[idx]) {
                                '"' -> if (readString() == null) return null
                                '{' -> { stack.addLast('}'); idx++ }
                                '[' -> { stack.addLast(']'); idx++ }
                                '}', ']' -> {
                                    if (stack.removeLast() != ch) return null
                                    idx++
                                }
                                else -> idx++
                            }
                        }
                        if (stack.isNotEmpty()) null else JsonVal.Raw(input.substring(start, idx))
                    }
                    else -> {
                        val start = idx
                        while (idx < n && input[idx] != ',' && input[idx] != '}' && !input[idx].isWhitespace()) idx++
                        val token = input.substring(start, idx)
                        if (token.isEmpty()) null else JsonVal.Raw(token)
                    }
                }
            }
            skipWs()
            if (idx >= n || input[idx] != '{') return null
            idx++
            val result = LinkedHashMap<String, JsonVal>()
            skipWs()
            if (idx < n && input[idx] == '}') {
                idx++
                skipWs()
                return if (idx == n) result else null
            }
            while (idx < n) {
                skipWs()
                val key = readString() ?: return null
                skipWs()
                if (idx >= n || input[idx] != ':') return null
                idx++
                val value = readValue() ?: return null
                result[key] = value
                skipWs()
                if (idx >= n) return null
                when (input[idx]) {
                    ',' -> idx++
                    '}' -> {
                        idx++
                        skipWs()
                        return if (idx == n) result else null
                    }
                    else -> return null
                }
            }
            return null
        }

        private fun formatJsonObject(entries: Map<String, JsonVal>): String = buildString {
            append('{')
            var first = true
            for ((key, value) in entries) {
                if (!first) append(',')
                first = false
                appendJsonString(key)
                append(':')
                when (value) {
                    is JsonVal.Str -> appendJsonString(value.value)
                    is JsonVal.Raw -> append(value.raw)
                }
            }
            append('}')
        }

        private fun StringBuilder.appendJsonString(value: String) {
            append('"')
            for (c in value) {
                when (c) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\b' -> append("\\b")
                    '\u000C' -> append("\\f")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (c.code < 0x20) {
                        append("\\u").append(c.code.toString(16).padStart(4, '0'))
                    } else {
                        append(c)
                    }
                }
            }
            append('"')
        }
    }
}
