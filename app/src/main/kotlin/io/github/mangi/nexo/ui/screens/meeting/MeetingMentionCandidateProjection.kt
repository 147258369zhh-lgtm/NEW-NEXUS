package io.github.mangi.nexo.ui.screens.meeting

import io.github.mangi.nexo.fork.meeting.MeetingParticipantEntity

/** Keeps mention suggestion filtering as a pure presentation projection over ordered candidates. */
internal fun projectMeetingMentionCandidates(
    candidates: List<MeetingParticipantEntity>,
    query: String,
): List<MeetingParticipantEntity> = candidates.filter { participant ->
    query.isBlank() || participant.profileName.contains(query, ignoreCase = true) ||
        participant.displayName.contains(query, ignoreCase = true)
}
