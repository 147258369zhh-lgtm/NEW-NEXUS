package io.github.mangi.nexo.fork.meeting

import android.app.Application
import android.content.Context
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class MeetingAutomaticTitleTest {
    private lateinit var context: Context
    private val placeholder = "Design review"

    @Before fun setUp() {
        context = RuntimeEnvironment.getApplication()
        MeetingDatabase.closeForTests()
        io.github.mangi.nexo.storage.DatabaseRegistry.deleteAllForTests(context)
    }

    @After fun tearDown() = MeetingDatabase.closeForTests()

    @Test fun generatedTitleRequiresACommittedReplyAndOnlyAppliesOnce() = runBlocking {
        val room = room(systemSupplied = true)
        val user = user(room)
        assertNull(MeetingRepository.claimAutomaticTitle(context, room, user.id, setOf("uncommitted")))
        val reply = reply(room)
        assertNull(MeetingRepository.claimAutomaticTitle(context, room, user.id, setOf("wrong model's reply")))
        val candidate = checkNotNull(MeetingRepository.claimAutomaticTitle(context, room, user.id, setOf(reply.id)))
        assertEquals(reply.id, candidate.reply.id)
        assertNull(MeetingRepository.claimAutomaticTitle(context, room, user.id, setOf(reply.id)))
        assertFalse(MeetingRepository.applyAutomaticTitle(context, room, candidate, "Not\none line"))
        assertEquals(placeholder, title(room))
        assertTrue(MeetingRepository.applyAutomaticTitle(context, room, candidate, "Review handoff plan"))
        MeetingRepository.setRoomStatus(context, room, MeetingRoomStatus.WAITING_FOR_USER)
        assertEquals("Review handoff plan", title(room))
        assertFalse(MeetingRepository.applyAutomaticTitle(context, room, candidate, "A second title"))
    }

    @Test fun userSuppliedNameIsNeverEligibleEvenIfItEqualsTheSystemTitle() = runBlocking {
        val room = room(systemSupplied = false)
        val user = user(room)
        val reply = reply(room)
        assertNull(MeetingRepository.claimAutomaticTitle(context, room, user.id, setOf(reply.id)))
        assertEquals(placeholder, title(room))
    }

    @Test fun manualRenameToTheSamePlaceholderInvalidatesAnInFlightCandidate() = runBlocking {
        val room = room(systemSupplied = true)
        val user = user(room)
        val reply = reply(room)
        val candidate = checkNotNull(MeetingRepository.claimAutomaticTitle(context, room, user.id, setOf(reply.id)))
        MeetingRepository.renameRoom(context, room, placeholder)
        assertFalse(MeetingRepository.applyAutomaticTitle(context, room, candidate, "Generated title"))
        assertEquals(placeholder, title(room))
    }

    @Test fun cannotUseTheReplyFromAFollowingTurn() = runBlocking {
        val room = room(systemSupplied = true)
        val first = user(room)
        val second = user(room)
        val reply = reply(room)
        assertNull(MeetingRepository.claimAutomaticTitle(context, room, first.id, setOf(reply.id)))
        assertEquals(reply.id, MeetingRepository.claimAutomaticTitle(context, room, second.id, setOf(reply.id))?.reply?.id)
    }

    private suspend fun room(systemSupplied: Boolean): String = MeetingRepository.createRoom(
        context, placeholder, MeetingParticipantDraft("host", "Host", "host"), emptyList(),
        systemSuppliedTitle = systemSupplied,
    )
    private suspend fun user(room: String) =
        MeetingRepository.appendMessage(context, room, MeetingAuthorType.USER, null, "You", "Explain this handoff")
    private suspend fun reply(room: String) =
        MeetingRepository.appendMessage(context, room, MeetingAuthorType.HOST, "host", "Host", "A handoff plan")
    private suspend fun title(room: String) = MeetingRepository.room(context, room).first()?.title
}
