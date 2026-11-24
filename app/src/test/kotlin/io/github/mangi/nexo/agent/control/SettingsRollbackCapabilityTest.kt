package io.github.mangi.nexo.agent.control

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsRollbackCapabilityTest {
    @Test fun reversibleSettingsDeclareRollback() {
        assertTrue(NexoAppControlRegistry.canUndo("settings.memory.enabled"))
        assertTrue(NexoAppControlRegistry.canUndo("settings.appearance"))
        assertTrue(NexoAppControlRegistry.canUndo("settings.current_model"))
        assertTrue(NexoAppControlRegistry.canUndo("settings.model_candidates"))
        assertTrue(NexoAppControlRegistry.canUndo("settings.mcp_server"))
        assertTrue(NexoAppControlRegistry.canUndo("settings.mcp_tool"))
        assertTrue(NexoAppControlRegistry.canUndo("settings.skill.enabled"))
        assertTrue(NexoAppControlRegistry.canUndo("settings.learning"))
        assertFalse(NexoAppControlRegistry.canUndo("settings.memory.clear"))
    }
}
