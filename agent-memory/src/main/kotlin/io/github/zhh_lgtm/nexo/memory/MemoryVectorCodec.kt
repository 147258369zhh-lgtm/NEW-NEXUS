package io.github.zhh_lgtm.nexo.memory

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Compact Int8 scalar quantization for storing text embeddings directly inside SQLite BLOBs.
 * Format: 4-byte IEEE-754 big-endian Float scale factor followed by N signed Int8 values.
 */
object MemoryVectorCodec {
    fun encode(vector: FloatArray): ByteArray {
        if (vector.isEmpty()) return ByteArray(0)
        var maxAbs = 0f
        for (value in vector) {
            if (value.isFinite()) {
                val a = abs(value)
                if (a > maxAbs) maxAbs = a
            }
        }
        val scale = if (maxAbs > 1e-8f) maxAbs / 127f else 1f
        val buffer = ByteBuffer.allocate(4 + vector.size).order(ByteOrder.BIG_ENDIAN)
        buffer.putFloat(scale)
        for (value in vector) {
            val clean = if (value.isFinite()) value else 0f
            val quantized = (clean / scale).roundToInt().coerceIn(-127, 127).toByte()
            buffer.put(quantized)
        }
        return buffer.array()
    }

    fun decode(blob: ByteArray): FloatArray {
        if (blob.size <= 4) return FloatArray(0)
        val buffer = ByteBuffer.wrap(blob).order(ByteOrder.BIG_ENDIAN)
        val scale = buffer.getFloat()
        if (!scale.isFinite() || scale <= 0f) return FloatArray(0)
        val dim = blob.size - 4
        return FloatArray(dim) { index -> blob[4 + index].toInt() * scale }
    }

    fun cosineSimilarity(query: FloatArray, encodedBlob: ByteArray): Double {
        if (query.isEmpty() || encodedBlob.size <= 4) return 0.0
        val dim = encodedBlob.size - 4
        if (dim != query.size) return 0.0
        val scale = ByteBuffer.wrap(encodedBlob, 0, 4).order(ByteOrder.BIG_ENDIAN).getFloat()
        if (!scale.isFinite() || scale <= 0f) return 0.0
        var dot = 0.0
        var normQ = 0.0
        var normB = 0.0
        for (i in 0 until dim) {
            val q = query[i].toDouble()
            if (!q.isFinite()) return 0.0
            val b = encodedBlob[4 + i].toInt().toDouble()
            dot += q * b
            normQ += q * q
            normB += b * b
        }
        val denom = sqrt(normQ) * sqrt(normB)
        return if (denom <= 1e-12) 0.0 else (dot / denom).coerceIn(-1.0, 1.0)
    }

    fun cosineSimilarity(a: ByteArray, b: ByteArray): Double {
        if (a.size <= 4 || a.size != b.size) return 0.0
        val dim = a.size - 4
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in 0 until dim) {
            val x = a[4 + i].toInt().toDouble()
            val y = b[4 + i].toInt().toDouble()
            dot += x * y
            normA += x * x
            normB += y * y
        }
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom <= 1e-12) 0.0 else (dot / denom).coerceIn(-1.0, 1.0)
    }
}
