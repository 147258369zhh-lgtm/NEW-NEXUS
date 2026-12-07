package io.github.zhh_lgtm.nexo.kernel.api

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceSessionContractsTest {

    @Test
    fun `canonical state machine completes full turn from Idle through Speaking back to Idle`() {
        var snap = VoiceSessionSnapshot()
        assertEquals(VoiceSessionState.IDLE, snap.state)
        assertFalse(snap.state.isActive)
        assertTrue(snap.state.isTerminal)

        val r1 = VoiceSessionStateMachine.reduce(
            snap,
            VoiceSessionAction.Start(
                surface = VoiceSessionSurface.ASSISTANT_OVERLAY,
                transportMode = VoiceTransportMode.ONLINE,
                sttVendor = VoiceVendorId.QWEN,
                ttsVendor = VoiceVendorId.DOUBAO,
                turnId = "turn-1",
            ),
        )
        assertTrue(r1.accepted)
        snap = r1.snapshot
        assertEquals(VoiceSessionState.STARTING, snap.state)
        assertEquals(VoiceSessionSurface.ASSISTANT_OVERLAY, snap.surface)
        assertEquals(VoiceAudioOwner.ASSISTANT_CAPTURE, snap.audioOwner)
        assertEquals(VoiceVendorId.QWEN, snap.sttVendor)
        assertEquals(VoiceVendorId.DOUBAO, snap.ttsVendor)

        snap = VoiceSessionStateMachine.reduce(snap, VoiceSessionAction.ListeningStarted()).also { assertTrue(it.accepted) }.snapshot
        assertEquals(VoiceSessionState.LISTENING, snap.state)
        assertEquals(VoiceAudioOwner.ASSISTANT_CAPTURE, snap.audioOwner)

        snap = VoiceSessionStateMachine.reduce(snap, VoiceSessionAction.TranscribingStarted).also { assertTrue(it.accepted) }.snapshot
        assertEquals(VoiceSessionState.TRANSCRIBING, snap.state)
        assertEquals(VoiceAudioOwner.NONE, snap.audioOwner)

        snap = VoiceSessionStateMachine.reduce(snap, VoiceSessionAction.ThinkingStarted()).also { assertTrue(it.accepted) }.snapshot
        assertEquals(VoiceSessionState.THINKING, snap.state)
        assertEquals(VoiceAudioOwner.NONE, snap.audioOwner)

        snap = VoiceSessionStateMachine.reduce(snap, VoiceSessionAction.SpeakingStarted(bargeInArmed = false)).also { assertTrue(it.accepted) }.snapshot
        assertEquals(VoiceSessionState.SPEAKING, snap.state)
        assertEquals(VoiceAudioOwner.ASSISTANT_PLAYBACK, snap.audioOwner)
        assertFalse(snap.bargeInArmed)

        snap = VoiceSessionStateMachine.reduce(snap, VoiceSessionAction.BargeInChanged(true)).also { assertTrue(it.accepted) }.snapshot
        assertTrue(snap.bargeInArmed)

        snap = VoiceSessionStateMachine.reduce(snap, VoiceSessionAction.Completed).also { assertTrue(it.accepted) }.snapshot
        assertEquals(VoiceSessionState.IDLE, snap.state)
        assertEquals(VoiceAudioOwner.NONE, snap.audioOwner)
        assertFalse(snap.bargeInArmed)
        assertNull(snap.turnId)
        assertEquals(7L, snap.transitionSequence)
    }

    @Test
    fun `barge-in interrupt path transitions Speaking to Interrupted to Stopping to Listening`() {
        var snap = VoiceSessionSnapshot()
        snap = VoiceSessionStateMachine.reduce(snap, VoiceSessionAction.Start(VoiceSessionSurface.ASSISTANT_OVERLAY)).snapshot
        snap = VoiceSessionStateMachine.reduce(snap, VoiceSessionAction.SpeakingStarted(bargeInArmed = true)).snapshot
        assertEquals(VoiceSessionState.SPEAKING, snap.state)
        assertTrue(snap.bargeInArmed)

        val interrupted = VoiceSessionStateMachine.reduce(snap, VoiceSessionAction.Interrupt("voice_barge_in"))
        assertTrue(interrupted.accepted)
        assertEquals(VoiceSessionState.INTERRUPTED, interrupted.snapshot.state)
        assertEquals(VoiceAudioOwner.USER, interrupted.snapshot.audioOwner)
        assertFalse(interrupted.snapshot.bargeInArmed)

        val stopping = VoiceSessionStateMachine.reduce(interrupted.snapshot, VoiceSessionAction.StoppingStarted)
        assertTrue(stopping.accepted)
        assertEquals(VoiceSessionState.STOPPING, stopping.snapshot.state)
        assertEquals(VoiceAudioOwner.NONE, stopping.snapshot.audioOwner)

        val listening = VoiceSessionStateMachine.reduce(stopping.snapshot, VoiceSessionAction.ListeningStarted(VoiceSessionSurface.ASSISTANT_OVERLAY))
        assertTrue(listening.accepted)
        assertEquals(VoiceSessionState.LISTENING, listening.snapshot.state)
        assertEquals(VoiceAudioOwner.ASSISTANT_CAPTURE, listening.snapshot.audioOwner)
    }

    @Test
    fun `invalid transitions are rejected with reason and preserve current snapshot`() {
        val idle = VoiceSessionSnapshot()

        listOf(
            VoiceSessionAction.TranscribingStarted,
            VoiceSessionAction.Interrupt(),
            VoiceSessionAction.StoppingStarted,
            VoiceSessionAction.BargeInChanged(true),
        ).forEach { action ->
            val result = VoiceSessionStateMachine.reduce(idle, action)
            assertFalse("Expected $action from IDLE to be rejected", result.accepted)
            assertNotNull(result.rejectionReason)
            assertEquals(idle, result.snapshot)
        }

        val speaking = VoiceSessionStateMachine.reduce(
            VoiceSessionStateMachine.reduce(idle, VoiceSessionAction.Start(VoiceSessionSurface.READ_ALOUD)).snapshot,
            VoiceSessionAction.SpeakingStarted(),
        ).snapshot
        val directListen = VoiceSessionStateMachine.reduce(speaking, VoiceSessionAction.ListeningStarted())
        assertFalse(directListen.accepted)
        assertEquals(VoiceSessionState.SPEAKING, directListen.snapshot.state)

        val listening = VoiceSessionStateMachine.reduce(idle, VoiceSessionAction.ListeningStarted(VoiceSessionSurface.CHAT_COMPOSER)).snapshot
        assertFalse(VoiceSessionStateMachine.reduce(listening, VoiceSessionAction.SpeakingStarted()).accepted)
        assertFalse(VoiceSessionStateMachine.reduce(listening, VoiceSessionAction.BargeInChanged(true)).accepted)

        val failed = VoiceSessionStateMachine.reduce(listening, VoiceSessionAction.Failed("AUDIO", "mic error")).snapshot
        assertEquals(VoiceSessionState.FAILED, failed.state)
        assertEquals("AUDIO", failed.errorCode)
        assertFalse(VoiceSessionStateMachine.reduce(failed, VoiceSessionAction.SpeakingStarted()).accepted)
        assertFalse(VoiceSessionStateMachine.reduce(failed, VoiceSessionAction.StoppingStarted).accepted)

        val retried = VoiceSessionStateMachine.reduce(failed, VoiceSessionAction.Start(VoiceSessionSurface.CHAT_COMPOSER))
        assertTrue(retried.accepted)
        assertEquals(VoiceSessionState.STARTING, retried.snapshot.state)
        assertNull(retried.snapshot.errorCode)

        val reset = VoiceSessionStateMachine.reduce(failed, VoiceSessionAction.Reset)
        assertTrue(reset.accepted)
        assertEquals(VoiceSessionState.IDLE, reset.snapshot.state)
    }

    @Test
    fun `vendor enum exposes all 11 speech vendors and transport mode selector follows priority`() {
        val expected = setOf(
            VoiceVendorId.QWEN, VoiceVendorId.DOUBAO, VoiceVendorId.GEMINI, VoiceVendorId.MINIMAX,
            VoiceVendorId.LOCAL, VoiceVendorId.AZURE, VoiceVendorId.BAIDU, VoiceVendorId.IFLYTEK,
            VoiceVendorId.TENCENT, VoiceVendorId.XIAOMI, VoiceVendorId.DEEPSEEK,
        )
        assertEquals(11, VoiceVendorId.entries.size)
        assertEquals(expected, VoiceVendorId.entries.toSet())

        assertEquals(
            VoiceTransportMode.REALTIME_DIRECT,
            VoiceSessionStateMachine.selectTransportMode(preferRealtimeDirect = true, realtimeAvailable = true, useLocalModel = true),
        )
        assertEquals(
            VoiceTransportMode.LOCAL_MODEL,
            VoiceSessionStateMachine.selectTransportMode(preferRealtimeDirect = true, realtimeAvailable = false, useLocalModel = true),
        )
        assertEquals(
            VoiceTransportMode.ONLINE,
            VoiceSessionStateMachine.selectTransportMode(preferRealtimeDirect = true, realtimeAvailable = false, useLocalModel = false),
        )
        assertEquals(
            VoiceTransportMode.LOCAL_MODEL,
            VoiceSessionStateMachine.selectTransportMode(preferRealtimeDirect = false, realtimeAvailable = true, useLocalModel = true),
        )
    }

    @Test
    fun `realtime voice provider contract handles audio in, audio out, and barge-in cancel`() = runBlocking {
        withTimeout(5_000L) {
            val receivedIn = mutableListOf<ByteArray>()
            var closed = false
            val provider = object : RealtimeVoiceProvider {
                override val id: String = "fake-realtime"
                override val displayName: String = "Fake Realtime"
                override fun isAvailable(): Boolean = true

                override suspend fun openSession(config: RealtimeVoiceSessionConfig): RealtimeVoiceSession {
                    val flow = MutableSharedFlow<RealtimeVoiceEvent>(extraBufferCapacity = 16)
                    return object : RealtimeVoiceSession {
                        override val sessionId: String = "rt-1"
                        override val providerId: String = id
                        override val events: Flow<RealtimeVoiceEvent> = flow.asSharedFlow()

                        override suspend fun sendAudioIn(pcmChunk: ByteArray) {
                            receivedIn += pcmChunk
                            flow.emit(RealtimeVoiceEvent.TranscriptDelta("hello", isFinal = false))
                        }

                        override suspend fun commitAudioIn() {
                            flow.emit(RealtimeVoiceEvent.AudioOut(byteArrayOf(7, 8, 9), config.outputSampleRateHz))
                        }

                        override suspend fun cancelBargeIn(reason: String) {
                            flow.emit(RealtimeVoiceEvent.BargeInCancelled(reason))
                        }

                        override suspend fun close() {
                            closed = true
                        }
                    }
                }
            }

            assertEquals(VoiceTransportMode.REALTIME_DIRECT, provider.transportMode)
            assertTrue(provider.isAvailable())

            val startSnap = VoiceSessionStateMachine.reduce(
                VoiceSessionSnapshot(),
                VoiceSessionAction.Start(VoiceSessionSurface.ASSISTANT_OVERLAY, VoiceTransportMode.REALTIME_DIRECT, realtimeProviderId = provider.id),
            ).snapshot
            assertEquals(VoiceAudioOwner.DUPLEX, startSnap.audioOwner)

            val session = provider.openSession(RealtimeVoiceSessionConfig(surface = VoiceSessionSurface.ASSISTANT_OVERLAY))
            val collected = mutableListOf<RealtimeVoiceEvent>()
            val collector = launch(start = CoroutineStart.UNDISPATCHED) { session.events.take(3).toList(collected) }
            session.sendAudioIn(byteArrayOf(1, 2, 3, 4))
            session.commitAudioIn()
            session.cancelBargeIn("user_spoke")
            collector.join()
            session.close()

            assertEquals(1, receivedIn.size)
            assertArrayEquals(byteArrayOf(1, 2, 3, 4), receivedIn.single())
            assertTrue(collected[0] is RealtimeVoiceEvent.TranscriptDelta)
            assertArrayEquals(byteArrayOf(7, 8, 9), (collected[1] as RealtimeVoiceEvent.AudioOut).pcmChunk)
            assertEquals("user_spoke", (collected[2] as RealtimeVoiceEvent.BargeInCancelled).reason)
            assertTrue(closed)
        }
    }
}
