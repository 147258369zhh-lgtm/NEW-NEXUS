package io.github.mangi.nexo.agent.media

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream

const val MAX_AGENT_IMAGE_BYTES = 12 * 1024 * 1024

/** Serializes the original pixels without resizing or flattening transparency. */
fun encodeAgentScreenPng(bitmap: Bitmap): ByteArray {
    require(!bitmap.isRecycled && bitmap.width > 0 && bitmap.height > 0) { "图片位图不可用" }
    return encodeAgentBitmapBytes(bitmap, Bitmap.CompressFormat.PNG, 100)
}

fun encodeAgentBitmapBytes(bitmap: Bitmap, format: Bitmap.CompressFormat, quality: Int): ByteArray {
    val initialCapacity = minOf(
        bitmap.width * bitmap.height / 4,
        2 * 1024 * 1024,
    ).coerceAtLeast(32 * 1024)
    return ByteArrayOutputStream(initialCapacity).use { output ->
        check(bitmap.compress(format, quality, output)) { "图片编码失败" }
        output.toByteArray().also { encoded ->
            require(encoded.isNotEmpty() && encoded.size <= MAX_AGENT_IMAGE_BYTES) {
                "图片数据过大：${encoded.size}"
            }
        }
    }
}
