package io.github.zhh_lgtm.nexo.voice

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceSessionBoundaryTest {
    @Test fun aStuckPlaybackStopsWithAHardTimeoutAndDoesNotStartMicrophone() = runTest {
        val warnings = mutableListOf<String>()
        val coordinator = LocalVoiceSessionCoordinator(
            scope = this, stopSpeaking = { delay(10_000) }, startListening = { error("Unexpected microphone start") },
            stopTimeoutMs = 50, monotonicMillis = { 123L }, warn = { warnings += it },
            dispatcher = StandardTestDispatcher(testScheduler),
        )
        coordinator.onSpeakingStarted()
        coordinator.stopSpeakingNow()
        advanceUntilIdle()
        assertEquals(VoiceSessionPhase.IDLE, coordinator.state.value.phase)
        assertEquals(123L, coordinator.lastInterruptAtMs)
        assertTrue(warnings.single().contains("timed out"))
    }
}
