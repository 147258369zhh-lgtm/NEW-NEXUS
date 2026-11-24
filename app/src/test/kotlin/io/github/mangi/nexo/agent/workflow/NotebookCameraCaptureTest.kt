package io.github.mangi.nexo.agent.workflow

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotebookCameraCaptureTest {
    @Test fun cancellationRemovesTemporaryImageWhileAnAcceptedCapturePreservesTheOriginal() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val camera = NotebookCameraCapture(app)
        // AndroidX FileProvider resolves '/'-delimited paths on Android; the Windows
        // Robolectric host uses backslashes. Exercise the real on-disk capture and copy.
        fun file(name: String) = File(app.cacheDir, "workspace-share/$name")
        val bitmap = Bitmap.createBitmap(24, 32, Bitmap.Config.ARGB_8888)
        val bytes = ByteArrayOutputStream().also { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 94, it)) }.toByteArray()
        bitmap.recycle()
        val cancelled = camera.prepare()
        file(cancelled).writeBytes(bytes)
        assertFalse(camera.completed(cancelled, false))
        assertFalse(file(cancelled).exists())
        val empty = camera.prepare()
        assertFalse(camera.completed(empty, true))
        val accepted = camera.prepare()
        val uri = Uri.parse("content://notebook-test-camera/$accepted")
        file(accepted).writeBytes(bytes)
        assertTrue(camera.completed(accepted, true))
        val provider = object : ContentProvider() {
            override fun onCreate() = true
            override fun getType(uri: Uri) = "image/jpeg"
            override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                selectionArgs: Array<out String>?, sortOrder: String?) =
                MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply { addRow(arrayOf(accepted)) }
            override fun openFile(uri: Uri, mode: String) = ParcelFileDescriptor.open(file(accepted), ParcelFileDescriptor.MODE_READ_ONLY)
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        }
        provider.attachInfo(app, ProviderInfo().apply { authority = uri.authority; exported = true })
        ShadowContentResolver.registerProviderInternal("notebook-test-camera", provider)
        val store = IndependentNotepadStore(app)
        val copied = store.copyAttachment(uri)
        camera.delete(accepted)
        assertTrue(copied.endsWith(".jpg"))
        assertArrayEquals(bytes, store.attachment(copied).readBytes())
        assertTrue(store.read().entries.isEmpty())
    }
}
