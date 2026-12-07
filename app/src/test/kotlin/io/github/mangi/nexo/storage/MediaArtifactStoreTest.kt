package io.github.mangi.nexo.storage

import android.app.Application
import android.content.Context
import io.github.mangi.nexo.application.conversation.AgentConversationPersistence
import io.github.mangi.nexo.application.conversation.AgentConversationStore
import io.github.mangi.nexo.ui.model.AgentChatHomeUiState
import io.github.mangi.nexo.ui.model.UserMessageUi
import java.io.File
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class MediaArtifactStoreTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        DatabaseRegistry.deleteAllForTests(context)
        MediaArtifactStore.deleteAllForTests(context)
    }

    @After
    fun tearDown() {
        DatabaseRegistry.deleteAllForTests(context)
        MediaArtifactStore.deleteAllForTests(context)
    }

    @Test
    fun externalizesDataImageUriDeduplicatesAndRoundTripsExactBytes() {
        val rawBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4)
        val dataUri = "data:image/png;base64,${Base64.getEncoder().encodeToString(rawBytes)}"

        val firstRef = MediaArtifactStore.externalizeImageRef(context, dataUri)
        val secondRef = MediaArtifactStore.externalizeImageRef(context, dataUri)

        assertTrue(firstRef.startsWith(MediaArtifactStore.SCHEME))
        assertTrue(firstRef.endsWith(".png"))
        assertEquals(firstRef, secondRef)

        val file = MediaArtifactStore.resolveToFile(context, firstRef)
        assertNotNull(file)
        assertTrue(file!!.isFile)
        assertEquals(MediaArtifactStore.mediaDir(context).canonicalFile, file.parentFile?.canonicalFile)
        assertArrayEquals(rawBytes, MediaArtifactStore.readBytes(context, firstRef))

        val fileUri = MediaArtifactStore.resolveToFileUri(context, firstRef)
        assertTrue(fileUri.startsWith("file://"))

        val (count, totalBytes) = MediaArtifactStore.stats(context)
        assertEquals(1, count)
        assertEquals(rawBytes.size.toLong(), totalBytes)
    }

    @Test
    fun leavesNonDataRefsUntouchedAndBlocksPathTraversal() {
        val passthrough = listOf(
            "file:///tmp/sample.jpg",
            "content://media/external/images/1",
            "https://example.com/pic.webp",
        )
        assertEquals(passthrough, MediaArtifactStore.externalizeImageRefs(context, passthrough))

        File(context.filesDir, "secret.png").writeBytes(byteArrayOf(9, 8, 7))
        assertNull(MediaArtifactStore.resolveToFile(context, "nexo-media://../secret.png"))
        assertNull(MediaArtifactStore.resolveToFile(context, "nexo-media://../../etc/passwd"))
        assertNull(MediaArtifactStore.resolveToFile(context, "nexo-media://sub/file.png"))
        assertNull(MediaArtifactStore.resolveToFile(context, "nexo-media://not-a-sha256.png"))
        assertNull(MediaArtifactStore.resolveToFile(context, "file:///tmp/sample.jpg"))
    }

    @Test
    fun conversationStoreExternalizesInlineImagesBeforePersistingToCoreDb() = runBlocking {
        val rawBytes = byteArrayOf(11, 22, 33, 44, 55, 66)
        val inlineUri = "data:image/jpeg;base64,${Base64.getEncoder().encodeToString(rawBytes)}"
        val convId = "conv-media-test"
        val state = AgentChatHomeUiState(
            input = "",
            messages = listOf(UserMessageUi(id = "msg-1", content = "look", images = listOf(inlineUri))),
            isStreaming = false,
            thinkingEnabled = false,
        )
        val snapshot = AgentConversationStore.Snapshot(
            selectedConversationId = convId,
            conversationsById = mapOf(convId to state),
            titles = mapOf(convId to "Media"),
            updatedAt = mapOf(convId to 123L),
        )
        AgentConversationPersistence().save(context, snapshot)

        val storedJson = NexoCoreDatabase.get(context).openHelper.readableDatabase
            .query("SELECT images_json FROM conversation_messages WHERE id = 'msg-1'")
            .use { cursor ->
                assertTrue(cursor.moveToFirst())
                cursor.getString(0)
            }
        assertFalse("DB must not retain inline base64 data:image URI: $storedJson", storedJson.contains("data:image/"))
        val storedRef = org.json.JSONArray(storedJson).getString(0)
        assertTrue("DB must store nexo-media:// reference: $storedJson", MediaArtifactStore.isMediaRef(storedRef))

        val loaded = checkNotNull(AgentConversationStore.loadConversation(context, convId))
        val restoredRef = (loaded.messages.single() as UserMessageUi).images.single()
        assertTrue(MediaArtifactStore.isMediaRef(restoredRef))
        assertArrayEquals(rawBytes, MediaArtifactStore.readBytes(context, restoredRef))
    }
}
