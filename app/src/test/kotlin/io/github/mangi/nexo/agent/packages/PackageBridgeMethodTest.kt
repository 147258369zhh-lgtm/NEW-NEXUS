package io.github.mangi.nexo.agent.packages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PackageBridgeMethodTest {
    @Test
    fun currentSdkAndRuntimeMethodsKeepTheirOwnOperations() {
        assertEquals(PackageBridgeMethod.INVOKE, PackageBridgeMethod.parse("nexoInvoke"))
        assertEquals(PackageBridgeMethod.WASM, PackageBridgeMethod.parse("nexoWasm"))
        assertEquals(PackageBridgeMethod.CONSOLE, PackageBridgeMethod.parse("console.warn"))
        assertEquals(PackageBridgeMethod.SCHEDULE_TIMER, PackageBridgeMethod.parse("scheduleTimer"))
        assertEquals(PackageBridgeMethod.CANCEL_TIMER, PackageBridgeMethod.parse("cancelTimer"))
    }

    @Test
    fun legacyBridgeNamesCannotDispatchHostOrWasmCalls() {
        for (method in listOf("nexusInvoke", "nexusWasm", "NEXUSINVOKE", "NexusWasm")) {
            val failure = assertThrows(IllegalStateException::class.java) { PackageBridgeMethod.parse(method) }
            assertEquals("PACKAGE_LEGACY_BRIDGE_UNSUPPORTED", failure.message)
        }
        val unknown = assertThrows(IllegalStateException::class.java) { PackageBridgeMethod.parse("nexoOther") }
        assertEquals("PACKAGE_HOST_METHOD_UNAVAILABLE:nexoOther", unknown.message)
    }
}
