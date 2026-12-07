package io.github.mangi.nexo.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import io.github.mangi.nexo.storage.MediaArtifactStore
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

internal object ComposerImageThumbnails {
    private val decodeSlots = Semaphore(2)
    private val thumbnails = object : LruCache<String, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val sourceToKey = LruCache<String, String>(64)

    fun evictAll() {
        thumbnails.evictAll()
        sourceToKey.evictAll()
    }

    fun peek(source: String): ImageBitmap? {
        if (source.length > 512) return null
        val key = sourceToKey.get(source) ?: return null
        return thumbnails.get(key)?.asImageBitmap()
    }

    suspend fun load(context: Context, source: String): ImageBitmap? = withContext(Dispatchers.IO) {
        decodeSlots.withPermit {
            val resolved = MediaArtifactStore.resolveToFileUri(context, source)
            val file = if (resolved.startsWith("file:")) Uri.parse(resolved).path?.let(::File) else null
            val key = if (file != null) {
                "file:${file.path}:${file.length()}:${file.lastModified()}"
            } else {
                // A digest keeps the cache from retaining entire encoded images as map keys.
                Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(resolved.toByteArray()), Base64.NO_WRAP)
            }
            val cached = thumbnails.get(key)
            if (cached != null) {
                if (source.length <= 512) sourceToKey.put(source, key)
                return@withPermit cached.asImageBitmap()
            }
            val bitmap = if (file != null) runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, bounds)
                BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds) })
            }.getOrNull() else decodeInlineBitmap(resolved)
            currentCoroutineContext().ensureActive()
            bitmap?.also {
                thumbnails.put(key, it)
                if (source.length <= 512) sourceToKey.put(source, key)
            }?.asImageBitmap()
        }
    }
}

@Composable
internal fun rememberDataUrlBitmap(dataUrl: String): ImageBitmap? {
    val context = LocalContext.current
    val initialBitmap = remember(dataUrl) { ComposerImageThumbnails.peek(dataUrl) }
    val bitmap by produceState(initialValue = initialBitmap, dataUrl) {
        value = ComposerImageThumbnails.load(context, dataUrl)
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
