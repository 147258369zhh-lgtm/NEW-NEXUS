package io.github.mangi.nexo.ui.screens.meeting

import io.github.mangi.nexo.fork.meeting.MeetingParticipantEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class MeetingMentionCandidateProjectionTest {
    @Test
    fun queryMatchesProfileNameIgnoringCase() {
        val expected = participant("nexo-research", "Analyst")

        val matches = projectMeetingMentionCandidates(
            candidates = listOf(participant("writer", "Writer"), expected),
            query = "RESEARCH",
        )

        assertEquals(listOf(expected), matches)
    }

    @Test
    fun queryMatchesDisplayNameIgnoringCase() {
        val expected = participant("profile-x", "Research Specialist")

        val matches = projectMeetingMentionCandidates(
            candidates = listOf(participant("writer", "Writer"), expected),
            query = "specialist",
        )

        assertEquals(listOf(expected), matches)
    }

    @Test
    fun blankQueryReturnsAllCandidatesInTheirOriginalOrder() {
        val candidates = listOf(
            participant("last", "Last"),
            participant("first", "First"),
            participant("middle", "Middle"),
        )

        assertEquals(candidates, projectMeetingMentionCandidates(candidates, "  "))
    }

    @Test
    fun matchesPreserveCandidateOrderWhenBothNamesMatch() {
        val candidates = listOf(
            participant("agent-c", "Other"),
            participant("other", "Agent B"),
            participant("agent-a", "Agent A"),
        )

        assertEquals(
            listOf(candidates[0], candidates[1], candidates[2]),
            projectMeetingMentionCandidates(candidates, "agent"),
        )
    }

    private fun participant(profileName: String, displayName: String) = MeetingParticipantEntity(
        roomId = "room-1",
        profileName = profileName,
        displayName = displayName,
        profileSummary = "",
    )
}
