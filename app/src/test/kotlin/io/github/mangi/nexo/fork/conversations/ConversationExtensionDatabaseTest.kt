package io.github.mangi.nexo.fork.conversations

import android.app.Application
import android.content.Context
import io.github.mangi.nexo.storage.DatabaseRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ConversationExtensionDatabaseTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        DatabaseRegistry.deleteAllForTests(context)
    }

    @After
    fun tearDown() {
        DatabaseRegistry.deleteAllForTests(context)
    }

    @Test
    fun coreV1PersistsFoldersExtensionsCompactionAndArchiveEvents() = runBlocking(Dispatchers.IO) {
        val dao = ConversationExtensionDatabase.get(context).conversationExtensionDao()
        dao.insertFolder(ConversationFolderEntity("folder-root", "Root folder", 3L, 10L, 20L, null))
        dao.insertFolder(ConversationFolderEntity("folder-child", "Child folder", 4L, 30L, 40L, "folder-root"))
        dao.upsertExtension(
            ConversationExtensionEntity(
                conversationId = "conv-1",
                folderId = "folder-root",
                folderSortOrder = 7L,
                lastActiveAt = 100L,
                createdAt = 10L,
                updatedAt = 20L,
            ),
        )
        dao.setCompactionBinding("conv-1", "summary-model", "summary-provider", 80L)
        dao.upsertArchiveSettings(ConversationArchiveSettingsEntity(enabled = false, idleDays = 14))
        dao.insertArchiveEvent(
            ConversationArchiveEventEntity(
                conversationId = "conv-1",
                type = "archived",
                reason = IDLE_ARCHIVE_REASON,
                isAutomatic = true,
                createdAt = 42L,
            ),
        )

        DatabaseRegistry.closeAllForTests(context)
        val reopened = ConversationExtensionDatabase.get(context).conversationExtensionDao()
        val folder = reopened.folder("folder-root")!!
        assertEquals("Root folder", folder.name)
        assertNull(folder.parentId)
        assertEquals("folder-root", reopened.folder("folder-child")!!.parentId)

        val extension = reopened.extension("conv-1")!!
        assertEquals("folder-root", extension.folderId)
        assertEquals(7L, extension.folderSortOrder)
        assertFalse(extension.autoArchiveExempt)
        assertEquals("summary-model", extension.compactionModelId)
        assertEquals("summary-provider", extension.compactionProviderId)
        assertEquals(14, reopened.archiveSettings()!!.idleDays)
    }
}
