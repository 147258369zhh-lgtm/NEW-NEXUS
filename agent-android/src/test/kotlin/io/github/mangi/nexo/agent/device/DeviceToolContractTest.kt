package io.github.mangi.nexo.agent.device

import android.app.Application
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class DeviceToolContractTest {
    @Test fun scopeDefaultsToAppUserAndRejectsCrossProfileRequests() {
        val user = 10
        assertNull(DeviceToolContract.userScopeError(JSONObject(), user))
        assertNull(DeviceToolContract.userScopeError(JSONObject().put("user_id", user), user))
        val error = checkNotNull(DeviceToolContract.userScopeError(JSONObject().put("user_id", 0), user))
        assertEquals("USER_SCOPE_UNSUPPORTED", error.getString("code"))
        assertEquals(user, error.getInt("user_id"))
        assertEquals(0, error.getInt("requested_user_id"))
    }

    @Test fun malformedUserIdsAreNotCoercedToTheCurrentUser() {
        for (value in listOf("10", 10.5, -1, JSONObject.NULL)) {
            val error = checkNotNull(DeviceToolContract.userScopeError(JSONObject().put("user_id", value), 10))
            assertEquals("INVALID_ARGUMENT", error.getString("code"))
        }
    }

    @Test fun restrictsSettingsToKnownNamespacesAndSingleKeys() {
        assertTrue(DeviceToolContract.validSetting("secure", "input.default_1"))
        assertFalse(DeviceToolContract.validSetting("all", "input.default_1"))
        assertFalse(DeviceToolContract.validSetting("secure", "input default"))
        assertFalse(DeviceToolContract.validSetting("system", "x".repeat(201)))
    }
}
