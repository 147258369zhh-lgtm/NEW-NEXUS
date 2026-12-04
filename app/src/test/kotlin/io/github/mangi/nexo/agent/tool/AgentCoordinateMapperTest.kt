package io.github.mangi.nexo.agent.tool

import io.github.mangi.nexo.agent.device.RootShellDeviceController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AgentCoordinateMapperTest {
    @Test
    fun normalizedCoordinatesMapInclusiveEndpointsUsingCurrentObservedDisplay() {
        val observed = RootShellDeviceController.CoordinateSpace(1080, 2400, 540, 1200)
        assertEquals(
            RootShellDeviceController.ScreenPoint(0, 0),
            AgentCoordinateMapper.map(0, 0, " NORMALIZED ", observed) { error("must use observation dimensions") },
        )
        assertEquals(
            RootShellDeviceController.ScreenPoint(1079, 2399),
            AgentCoordinateMapper.map(999, 999, "normalized", observed) { error("must use observation dimensions") },
        )
    }

    @Test
    fun screenCoordinatesValidateAgainstFallbackDisplayDimensions() {
        assertEquals(
            RootShellDeviceController.ScreenPoint(1079, 2399),
            AgentCoordinateMapper.map(1079, 2399, "screen", null) { 1080 to 2400 },
        )
        assertThrows(InvalidToolArgumentException::class.java) {
            AgentCoordinateMapper.map(1080, 1, "screen", null) { 1080 to 2400 }
        }
    }

    @Test
    fun screenshotCoordinatesRequireCurrentScreenshotAndStayInBounds() {
        val observed = RootShellDeviceController.CoordinateSpace(1080, 2400, 540, 1200)
        assertEquals(
            RootShellDeviceController.ScreenPoint(1078, 2398),
            AgentCoordinateMapper.map(539, 1199, "screenshot", observed) { error("not used") },
        )
        assertThrows(InvalidToolArgumentException::class.java) {
            AgentCoordinateMapper.map(0, 0, "screenshot", null) { error("not used") }
        }
        assertThrows(InvalidToolArgumentException::class.java) {
            AgentCoordinateMapper.map(540, 0, "screenshot", observed) { error("not used") }
        }
    }

    @Test
    fun undeclaredOrUnknownCoordinateSpacesAreRejected() {
        assertThrows(InvalidToolArgumentException::class.java) {
            AgentCoordinateMapper.map(10, 10, " ", null) { 100 to 100 }
        }
        assertThrows(InvalidToolArgumentException::class.java) {
            AgentCoordinateMapper.map(10, 10, "pixels", null) { 100 to 100 }
        }
    }
}
