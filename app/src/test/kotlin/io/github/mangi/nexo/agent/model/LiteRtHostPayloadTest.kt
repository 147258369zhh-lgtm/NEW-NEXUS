package io.github.mangi.nexo.agent.model

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LiteRtHostPayloadTest {
    @Test fun acceptsExistingMultiImageTurnShapeWithinBoundedPayloadContract() {
        val turns = JSONArray().put(LiteRtHostPayload.turn("user", "describe", listOf(
            "data:image/png;base64,AA==", "data:image/jpeg;base64,AQ==", "/app/files/image-3.png",
        )))
        LiteRtHostPayload.validate(turns)
        assertEquals(3, turns.getJSONObject(0).getJSONArray("images").length())
    }

    @Test fun rejectsInvalidRolesAndUnboundedImageReferencesBeforeBinderTransfer() {
        assertThrows(IllegalArgumentException::class.java) {
            LiteRtHostPayload.validate(JSONArray().put(LiteRtHostPayload.turn("tool", "bad")))
        }
        val tooLarge = "x".repeat(LiteRtHostPayload.MAX_PAYLOAD_BYTES + 1)
        assertThrows(IllegalArgumentException::class.java) {
            LiteRtHostPayload.validate(JSONArray().put(LiteRtHostPayload.turn("user", "", listOf(tooLarge))))
        }
    }
}

