package io.github.mangi.nexo.agent.device

import android.Manifest
import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class AndroidPermissionAdaptersTest {
    @Test fun calendarReadAndWriteRequireTheSamePermissionsAsBefore() {
        val context = RuntimeEnvironment.getApplication()
        assertEquals(
            listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR),
            CalendarPermissions.requested.toList(),
        )
        assertFalse(CalendarPermissions.granted(context, write = false))
        assertFalse(CalendarPermissions.granted(context, write = true))

        shadowOf(context).grantPermissions(Manifest.permission.READ_CALENDAR)
        assertTrue(CalendarPermissions.granted(context, write = false))
        assertFalse(CalendarPermissions.granted(context, write = true))

        shadowOf(context).grantPermissions(Manifest.permission.WRITE_CALENDAR)
        assertTrue(CalendarPermissions.granted(context, write = true))
    }

    @Test @Config(sdk = [36]) fun localNetworkPermissionIsNotRequiredBeforeAndroid37() {
        assertEquals(
            LocalNetworkPermission.AccessState.NOT_REQUIRED,
            LocalNetworkPermission.accessState(RuntimeEnvironment.getApplication()),
        )
    }

    @Test @Config(sdk = [37]) fun localNetworkPermissionReportsLiveGrantStateOnAndroid37() {
        val context = RuntimeEnvironment.getApplication()
        assertEquals(LocalNetworkPermission.AccessState.DENIED, LocalNetworkPermission.accessState(context))
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_LOCAL_NETWORK)
        assertEquals(LocalNetworkPermission.AccessState.GRANTED, LocalNetworkPermission.accessState(context))
    }
}
