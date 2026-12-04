package io.github.zhh_lgtm.nexo.toolpermissions

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ToolPermissionBoundaryTest {
    private data class Facts(
        override val rootAvailable: Boolean = false, override val lsposedAvailable: Boolean = false,
        override val accessibilityAvailable: Boolean = false, override val accessibilityRecoveryAvailable: Boolean = false,
        override val wirelessAdbAvailable: Boolean = false,
        override val notificationsAllowed: Boolean = false, override val usageAllowed: Boolean = false,
        override val locationAllowed: Boolean = false, override val colorOs: Boolean = false,
        override val calendarReadable: Boolean = false, override val calendarWritable: Boolean = false,
        override val notificationPolicyAllowed: Boolean = false, override val flashlightAvailable: Boolean = false,
        override val hotspotAvailable: Boolean = false, override val grantedAndroidPermissions: Set<String> = emptySet(),
    ) : ToolCapabilityFacts

    @Test fun requirementsDoNotTreatFrameworkOrAppPermissionsAsRootAuthority() {
        val ordinary = LocalToolRequirement(RootRequirement.NONE, androidPermissions = setOf("test.permission.record"))
        val rootOnly = LocalToolRequirement(RootRequirement.REQUIRED)
        val catalog = mapOf("record" to ordinary, "privileged" to rootOnly)
        val facts = Facts(lsposedAvailable = true, grantedAndroidPermissions = setOf("test.permission.record"))
        assertNull(ToolAvailability.unavailableCode("record", facts, catalog::get))
        assertEquals("ROOT_REQUIRED", ToolAvailability.unavailableCode("privileged", facts, catalog::get))
        assertEquals("UNKNOWN_TOOL", ToolAvailability.unavailableCode("absent", facts, catalog::get))
        assertEquals("ANDROID_PERMISSION_REQUIRED:test.permission.record",
            ToolAvailability.unavailableCode("record", facts.copy(grantedAndroidPermissions = emptySet()), catalog::get))
    }

    @Test fun executionAndPublishedSchemasRespectTheSameDenyRulesIncludingLegacyNames() {
        val names = listOf("read_notes", "write_notes", "nexo_control")
        val policy = AgentToolPolicy(allowedTools = listOf("*"), disallowedTools = listOf("write_*", "nexo_control"))
        val schemas = JSONArray(names.map { JSONObject().put("function", JSONObject().put("name", it)) })
        val published = policy.filterSchemas(schemas)
        val actual = (0 until published.length()).map { published.getJSONObject(it).getJSONObject("function").getString("name") }
        assertEquals(listOf("read_notes"), actual)
        assertEquals(names.filter(policy::isAllowed), actual)
        assertEquals(3, schemas.length())
    }

    @Test fun wirelessAdbOnlySatisfiesExplicitGuiFallbackRequirements() {
        val fallbackGui = LocalToolRequirement(RootRequirement.NONE, accessibility = true, wirelessAdbFallback = true)
        val accessibilityOnly = LocalToolRequirement(RootRequirement.NONE, accessibility = true)
        val catalog = mapOf("tap" to fallbackGui, "replace_text" to accessibilityOnly)
        val facts = Facts(wirelessAdbAvailable = true)

        assertNull(ToolAvailability.unavailableCode("tap", facts, catalog::get))
        assertEquals("ACCESSIBILITY_UNAVAILABLE", ToolAvailability.unavailableCode("replace_text", facts, catalog::get))
    }
}
