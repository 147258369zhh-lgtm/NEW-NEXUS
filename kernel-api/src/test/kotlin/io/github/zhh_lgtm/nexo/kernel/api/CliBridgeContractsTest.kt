package io.github.zhh_lgtm.nexo.kernel.api

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CliBridgeContractsTest {

    @Test
    fun commandDerivesPolicyRiskFromEffectClass() {
        val readCmd = CliBridgeCommand(
            namespace = "memory",
            action = "search",
            summary = "Search local memory entries",
            effectClass = EffectClass.READ,
        )
        assertEquals("memory.search", readCmd.fullName)
        assertEquals(PolicyRisk.READ_ONLY, readCmd.policyRisk)

        val notifyCmd = CliBridgeCommand(
            namespace = "notify",
            action = "send",
            summary = "Send a local notification",
            effectClass = EffectClass.REVERSIBLE_WRITE,
        )
        assertEquals(PolicyRisk.STANDARD_WRITE, notifyCmd.policyRisk)

        val egressCmd = CliBridgeCommand(
            namespace = "connector",
            action = "push",
            summary = "Send external webhook",
            effectClass = EffectClass.EXTERNAL_SIDE_EFFECT,
            dataSensitivity = DataSensitivity.PRIVATE_READ_ONLY,
        )
        assertEquals(PolicyRisk.EXTERNAL_EGRESS, egressCmd.policyRisk)
        assertEquals(DataSensitivity.PRIVATE_READ_ONLY, egressCmd.dataSensitivity)
    }

    @Test(expected = IllegalArgumentException::class)
    fun commandRejectsUppercaseNamespace() {
        CliBridgeCommand(namespace = "Memory", action = "search", summary = "invalid")
    }

    @Test
    fun responseFactoriesMapExitCodesConsistently() {
        val ok = CliBridgeResponse.ok(payloadJson = """{"items":[]}""")
        assertTrue(ok.ok)
        assertEquals(CliBridgeResponse.EXIT_OK, ok.exitCode)

        val approval = CliBridgeResponse.waitingForApproval(
            approvalId = "apr-123",
            message = "Approval required",
        )
        assertFalse(approval.ok)
        assertEquals(CliBridgeResponse.EXIT_APPROVAL_REQUIRED, approval.exitCode)
        assertEquals("apr-123", approval.approvalId)

        val denied = CliBridgeResponse.policyDenied(
            reasonCode = "RL4_BLOCK",
            message = "Blocked by policy",
        )
        assertFalse(denied.ok)
        assertEquals(CliBridgeResponse.EXIT_POLICY_DENIED, denied.exitCode)
        assertEquals("RL4_BLOCK", denied.errorCode)
    }

    @Test
    fun fakeRegistrySupportsDynamicRegistrationAndDispatch() = runBlocking {
        val handlers = linkedMapOf<String, CliBridgeHandler>()
        val registry = object : CliBridgeRegistry {
            override fun register(handler: CliBridgeHandler) {
                handlers[handler.namespace] = handler
            }

            override fun unregister(namespace: String): Boolean = handlers.remove(namespace) != null

            override fun listCommands(): List<CliBridgeCommand> = handlers.values.flatMap { it.commands() }

            override fun resolve(namespace: String): CliBridgeHandler? = handlers[namespace]
        }

        val handler = object : CliBridgeHandler {
            override val namespace: String = "plugin"
            override fun commands(): List<CliBridgeCommand> = listOf(
                CliBridgeCommand("plugin", "reload", "Hot reload plugin", EffectClass.REVERSIBLE_WRITE),
            )

            override suspend fun handle(request: CliBridgeRequest): CliBridgeResponse =
                CliBridgeResponse.ok("""{"reloaded":"${request.positional.firstOrNull().orEmpty()}"}""")
        }

        registry.register(handler)
        assertEquals(1, registry.listCommands().size)
        val resolved = registry.resolve("plugin")!!
        val res = resolved.handle(
            CliBridgeRequest(
                namespace = "plugin",
                action = "reload",
                positional = listOf("demo-plugin"),
                origin = PolicyOrigin.LOCAL_USER,
            ),
        )
        assertTrue(res.ok)
        assertTrue(res.payloadJson.contains("demo-plugin"))
        assertTrue(registry.unregister("plugin"))
        assertNull(registry.resolve("plugin"))
    }
}
