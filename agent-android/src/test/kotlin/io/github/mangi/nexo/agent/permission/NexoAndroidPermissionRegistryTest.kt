package io.github.mangi.nexo.agent.permission

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class NexoAndroidPermissionRegistryTest {
    @Test fun livePermissionCatalogIsUniqueAndRuntimeChecksUseAndroidGrantState() {
        val permissions = NexoAndroidPermissionRegistry.runtimePermissions
        assertTrue(permissions.isNotEmpty())
        assertEquals(permissions.size, permissions.distinct().size)
        assertEquals(0, NexoAndroidPermissionRegistry.grantedCount(RuntimeEnvironment.getApplication()))
        assertEquals(permissions, NexoAndroidPermissionRegistry.missingRuntimePermissions(RuntimeEnvironment.getApplication()))
        assertTrue(NexoAndroidPermissionRegistry.individualRuntimeSpecs.all { it.title.isNotBlank() && it.summary.isNotBlank() })
    }
}

