package io.github.mangi.nexo.agent.device

import android.app.Application
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class LauncherAppCatalogTest {
    private val context = RuntimeEnvironment.getApplication()
    private val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

    private fun launchable(packageId: String, label: String, activity: String = "Main", system: Boolean = false) {
        shadowOf(context.packageManager).addResolveInfoForIntent(launcherIntent, ResolveInfo().apply {
            nonLocalizedLabel = label
            activityInfo = ActivityInfo().apply {
                packageName = packageId
                name = "$packageId.$activity"
                applicationInfo = ApplicationInfo().apply {
                    packageName = packageId
                    if (system) flags = ApplicationInfo.FLAG_SYSTEM
                }
            }
        })
    }

    @Test fun searchesLauncherVisibleAppsInExistingRankOrderAndFiltersSystemApps() {
        launchable("catalog.mixed.name", "catalog.clock Tools")
        launchable("catalog.work.clock", "Work Clock")
        launchable("catalog.clock", "Clock")
        launchable("catalog.other", "catalog.clock")
        launchable("catalog.system", "catalog.clock", system = true)
        launchable("catalog.blank", " ")
        assertEquals(listOf("catalog.clock", "catalog.other", "catalog.mixed.name"),
            LauncherAppCatalog.search(context, "catalog.clock", false).map { it.packageName })
        assertEquals(listOf("catalog.clock", "catalog.other", "catalog.system", "catalog.mixed.name"),
            LauncherAppCatalog.search(context, "catalog.clock", true).map { it.packageName })
        assertEquals("catalog.blank", LauncherAppCatalog.findByPackage(context, "catalog.blank")?.appName)
        assertNull(LauncherAppCatalog.findByPackage(context, "CATALOG.CLOCK"))
    }

    @Test fun multipleLauncherActivitiesReturnOneEntryPerPackage() {
        launchable("catalog.dupe", "Calendar", "One")
        launchable("catalog.dupe", "Calendar", "Two")
        assertEquals(listOf("catalog.dupe"), LauncherAppCatalog.search(context, "Calendar", false).map { it.packageName })
    }
}
