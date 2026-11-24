package io.github.mangi.nexo.agent.voice

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ComposerSpeechProfileTest {
    @Test fun correctionPreservesRawTextWhenUnavailable() = runBlocking {
        assertEquals("原文", finishSpeechTranscript("原文", false) { error("not called") })
        assertEquals("原文", finishSpeechTranscript("原文", true) { "  " })
        assertEquals("原文", finishSpeechTranscript("原文", true) { error("failed") })
        assertEquals("修正", finishSpeechTranscript("原文", true) { "修正" })
    }

    @Test fun cancellationIsNotConvertedIntoSendableRawText() = runBlocking {
        val result = runCatching { finishSpeechTranscript("原文", true) { throw CancellationException("cancel") } }
        assertTrue(result.exceptionOrNull() is CancellationException)
    }
}
