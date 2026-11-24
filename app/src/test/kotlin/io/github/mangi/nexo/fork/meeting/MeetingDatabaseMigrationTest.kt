package io.github.mangi.nexo.fork.meeting

import android.app.Application
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36, 37], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class MeetingDatabaseMigrationTest {
    private val context = RuntimeEnvironment.getApplication()

    @Before fun reset() { MeetingDatabase.closeForTests(); context.deleteDatabase("nexo_meeting.db") }
    @After fun close() { MeetingDatabase.closeForTests() }

    @Test fun versionSixPreservesRoomParticipantsAndMessagesWithoutSettingWorkflow() = runBlocking(Dispatchers.IO) {
        val original = MeetingDatabase.get(context)
        val room = MeetingRoomEntity("r", "Standing meeting", "host", MeetingRoomStatus.IDLE, 10, 20,
            archivedAt = 30, pinnedAt = 40, contextWindowOverride = 4096, compactionModelId = "model",
            compactionProviderId = "provider")
        val member = MeetingParticipantEntity(room.id, "host", "Host", "summary", isHost = true)
        val message = MeetingMessageEntity("msg", room.id, 0, MeetingAuthorType.HOST,
            authorProfile = "host", authorName = "Host", content = "Existing transcript", createdAt = 12)
        original.withTransaction {
            original.meetingDao().insertRoom(room)
            original.meetingDao().insertParticipants(listOf(member))
            original.meetingDao().insertMessage(message)
        }
        // The then-current table layout differs only by one nullable column added by v7.
        original.openHelper.writableDatabase.apply {
            execSQL("ALTER TABLE meeting_rooms DROP COLUMN workflow_snapshot_json")
            version = 6
        }
        MeetingDatabase.closeForTests()
        val migrated = MeetingDatabase.get(context)
        val dao = migrated.meetingDao()
        assertEquals(7, migrated.openHelper.readableDatabase.version)
        assertEquals(room, dao.room(room.id))
        assertEquals(listOf(member), dao.participants(room.id))
        assertEquals(listOf(message), dao.messages(room.id))
        assertNull(dao.room(room.id)?.workflowSnapshotJson)
        MeetingDatabase.closeForTests()
        assertEquals(listOf(message), MeetingDatabase.get(context).meetingDao().messages(room.id))
    }
}
