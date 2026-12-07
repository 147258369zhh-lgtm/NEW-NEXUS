package io.github.mangi.nexo.ui.screens.memory

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import io.github.mangi.nexo.R
import io.github.mangi.nexo.agent.memory.kb.KbDocumentEntity
import io.github.mangi.nexo.storage.NexoCoreDatabase
import io.github.mangi.nexo.ui.screens.memory.MemoryLearningPresentationTest.Panel
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.SQLiteMode
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "zh-rCN-w390dp-h760dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class KnowledgeDocumentReaderTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val document = KbDocumentEntity(
        id = "reader-test", title = "Reader test", sourceType = "local_file",
        sourceUri = "content://reader.test/original", mimeType = "text/markdown", conversionMode = "local_native",
        tags = "", markdownContent = "saved text", charCount = 10, chunkCount = 1, createdAt = 1, updatedAt = 1,
    )

    @After fun closeDatabase() = NexoCoreDatabase.closeForTests()

    @Test fun displaysSavedTextBeyondPreviewLimitAndNavigatesBack() {
        val tail = "End of saved document"
        val markdown = buildString {
            append("First paragraph\n\n[Reference](https://example.org/")
            append("a".repeat(24_100))
            append(")\n\n")
            repeat(25) { append("Section $it\n\n") }
            append(tail)
        }
        assertTrue(markdown.indexOf(tail) > 24_000)
        runBlocking {
            NexoCoreDatabase.get(app).knowledgeBaseDao().upsertDocument(
                document.copy(markdownContent = markdown, charCount = markdown.length)
            )
        }
        var returned = false
        Panel { KnowledgeDocumentReader(document.id, onBack = { returned = true }) }.use { panel ->
            panel.await { "First paragraph" in panel.texts() }
            panel.scrollUntil(tail)
            panel.clickDescription(app.getString(R.string.action_back))
            assertTrue(returned)
        }
    }

    @Test fun launchesReadableOriginalWithProviderMimeAndFallsBackWhenItDisappears() = runBlocking {
        val provider = object : ContentProvider() {
            val source = File(app.cacheDir, "reader-original.pdf").apply { writeText("test content") }
            override fun onCreate() = true
            override fun getType(uri: Uri) = "application/pdf"
            override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
            override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
                if (!source.isFile) throw FileNotFoundException()
                return ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY)
            }
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
        }
        provider.attachInfo(app, ProviderInfo().apply { authority = "reader.test"; exported = true; grantUriPermissions = true })
        ShadowContentResolver.registerProviderInternal("reader.test", provider)
        var launched: Intent? = null
        val context = object : ContextWrapper(app) {
            override fun startActivity(intent: Intent) { launched = intent }
        }
        assertTrue(openKnowledgeOriginal(context, document))
        val intent = requireNotNull(launched)
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("application/pdf", intent.type)
        assertEquals(document.sourceUri, intent.dataString)
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)

        assertTrue(provider.source.delete())
        launched = null
        assertFalse(openKnowledgeOriginal(context, document))
        assertNull(launched)
    }
}
