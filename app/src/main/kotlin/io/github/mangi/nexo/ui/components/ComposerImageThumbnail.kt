package io.github.mangi.nexo.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private object ComposerImageThumbnails {
    private val decodeSlots = Semaphore(2)
    private val thumbnails = object : LruCache<String, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    suspend fun load(source: String): ImageBitmap? = withContext(Dispatchers.IO) {
        decodeSlots.withPermit {
            val file = if (source.startsWith("file:")) Uri.parse(source).path?.let(::File) else null
            val key = if (file != null) {
                "file:${file.path}:${file.length()}:${file.lastModified()}"
            } else {
                // A digest keeps the cache from retaining entire encoded images as map keys.
                Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(source.toByteArray()), Base64.NO_WRAP)
            }
            val cached = thumbnails.get(key)
            if (cached != null) return@withPermit cached.asImageBitmap()
            val bitmap = if (file != null) runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, bounds)
                BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds) })
            }.getOrNull() else decodeInlineBitmap(source)
            currentCoroutineContext().ensureActive()
            bitmap?.also { thumbnails.put(key, it) }?.asImageBitmap()
        }
    }
}

@Composable
internal fun rememberDataUrlBitmap(dataUrl: String): ImageBitmap? {
    val bitmap by produceState<ImageBitmap?>(null, dataUrl) {
        value = ComposerImageThumbnails.load(dataUrl)
    }
    return bitmap
}

internal fun decodeDataUrlBitmap(dataUrl: String): ImageBitmap? = decodeInlineBitmap(dataUrl)?.asImageBitmap()

private fun decodeInlineBitmap(dataUrl: String): Bitmap? {
    val base64 = dataUrl.substringAfter("base64,", "")
    if (base64.isBlank()) return null
    return runCatching {
        val bytes = Base64.decode(base64, Base64.NO_WRAP)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds) })
    }.getOrNull()
}

private fun sampleSize(bounds: BitmapFactory.Options): Int {
    var sample = 1
    while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) sample *= 2
    return sample
}
