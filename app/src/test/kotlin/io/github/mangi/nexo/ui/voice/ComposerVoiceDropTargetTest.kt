package io.github.mangi.nexo.ui.voice

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Test

class ComposerVoiceDropTargetTest {
    private val target = ComposerVoiceDropTarget(rise = 150f, radius = 53f, flickSpeed = 720f)

    @Test fun restingReleaseAndUnrelatedDragStayInConversation() {
        assertEquals(ComposerVoiceDestination.CONVERSATION, target.destination(Offset.Zero, Offset.Zero))
        assertEquals(ComposerVoiceDestination.CONVERSATION, target.destination(Offset(90f, -150f), Offset(0f, -900f)))
        assertEquals(ComposerVoiceDestination.CONVERSATION, target.destination(Offset(0f, -70f), Offset(0f, -2500f)))
    }

    @Test fun droppingInsideOrFlickingTowardsTheRingCreatesOneNotebookNote() {
        assertEquals(ComposerVoiceDestination.NOTEBOOK, target.destination(Offset(20f, -160f), Offset.Zero))
        assertEquals(ComposerVoiceDestination.NOTEBOOK, target.destination(Offset(4f, -79f), Offset(0f, -1100f)))
        assertEquals(ComposerVoiceDestination.CONVERSATION, target.destination(Offset(4f, -79f), Offset(0f, -200f)))
    }
}
