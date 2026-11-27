package io.github.mangi.nexo.agent.mcp

import android.app.Application
import android.net.Uri
import io.github.mangi.nexo.data.model.McpServerSetting
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Challenge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class McpOAuthAndroidFlowTest {
    private val server = McpServerSetting("test-server", "Test", "https://mcp.example/api")
    private val issuer = "https://auth.example"
    private val tokenUrl = "$issuer/token"
    private val metadata = "https://mcp.example/metadata"
    private val context get() = RuntimeEnvironment.getApplication()

    @Test fun validCallbackPersistsOnceWithCapturedRepositoryRevision() = runBlocking {
        val fixture = Fixture()
        val callback = fixture.begin()
        assertEquals(McpOAuthAndroidPhase.AWAITING_BROWSER, fixture.flow.status.value.phase)
        val duplicateBegin = runCatching { fixture.flow.begin(context, server, issuer, "nexo-id") }.exceptionOrNull()
        assertEquals(McpOAuthError.ATTEMPT_IN_PROGRESS, (duplicateBegin as McpOAuthException).reason)
        val invalid = fixture.flow.complete(context, callback.buildUpon().appendQueryParameter("state", "wrong").build())
        assertNull(invalid.serverId)
        assertEquals(McpOAuthAndroidPhase.AWAITING_BROWSER, fixture.flow.status.value.phase)
        assertEquals(0, fixture.exchanges)
        assertEquals(McpOAuthAndroidPhase.CONNECTED, fixture.flow.complete(context, callback).phase)
        assertNull(fixture.flow.complete(context, callback).serverId)
        assertEquals(1, fixture.exchanges)
        assertEquals(1, fixture.commits)
    }

    @Test fun cancelAndTtlPreventExchangeWhileRepositoryRejectsStaleCommit() = runBlocking {
        val fixture = Fixture()
        val cancelled = fixture.begin()
        assertFalse(fixture.flow.cancel("another-server"))
        assertTrue(fixture.flow.cancel(server.id))
        assertEquals(McpOAuthAndroidPhase.CANCELLED, fixture.flow.status.value.phase)
        assertNull(fixture.flow.complete(context, cancelled).serverId)

        val expired = fixture.begin()
        fixture.now += MCP_OAUTH_ATTEMPT_AGE_MILLIS + 1
        assertEquals(McpOAuthError.EXPIRED_ATTEMPT, fixture.flow.complete(context, expired).error)
        assertEquals(McpOAuthAndroidPhase.FAILED, fixture.flow.status.value.phase)
        assertFalse(fixture.flow.cancel())
        assertEquals(0, fixture.exchanges)
        assertEquals(0, fixture.commits)

        fixture.allowCommit = false
        val stale = fixture.begin()
        val result = fixture.flow.complete(context, stale)
        assertEquals(McpOAuthAndroidPhase.FAILED, result.phase)
        assertEquals(McpOAuthError.BINDING_MISMATCH, result.error)
        assertEquals(1, fixture.exchanges)
        assertEquals(1, fixture.commits)
    }

    @Test fun cancellationDuringTokenExchangeNeverCommitsOrDisruptsNextAttempt() = runBlocking {
        val tokenStarted = CompletableDeferred<Unit>()
        val fixture = Fixture().apply {
            tokenGate = {
                tokenStarted.complete(Unit)
                awaitCancellation()
            }
        }
        val callback = fixture.begin()
        val exchange = async { fixture.flow.complete(context, callback) }
        withTimeout(5_000) { tokenStarted.await() }
        assertEquals(McpOAuthAndroidPhase.EXCHANGING, fixture.flow.status.value.phase)
        assertEquals(McpOAuthError.ATTEMPT_IN_PROGRESS, fixture.flow.complete(context, callback).error)
        assertTrue(fixture.flow.cancel(server.id))
        withTimeout(5_000) { exchange.join() }
        assertTrue(exchange.isCancelled)
        assertEquals(McpOAuthAndroidPhase.CANCELLED, fixture.flow.status.value.phase)
        assertEquals(1, fixture.exchanges)
        assertEquals(0, fixture.commits)

        fixture.tokenGate = {}
        val next = fixture.begin()
        assertEquals(McpOAuthError.INVALID_CALLBACK, fixture.flow.complete(context, callback).error)
        assertEquals(McpOAuthAndroidPhase.AWAITING_BROWSER, fixture.flow.status.value.phase)
        assertEquals(McpOAuthAndroidPhase.CONNECTED, fixture.flow.complete(context, next).phase)
        assertEquals(2, fixture.exchanges)
        assertEquals(1, fixture.commits)
    }

    @Test fun beginRejectsLegacyEndpointWithQueryBeforeAnyNetworkRequest() = runBlocking {
        val unsafeServer = server.copy(url = "${server.url}?key=test-key")
        var requests = 0
        val flow = McpOAuthAndroidCoordinator(McpOAuthClient(McpOAuthTransport {
            requests++
            McpOAuthResponse(404)
        })) { _, _ -> unsafeServer to null }.apply {
            installRepositoryBridge { _, _, _, _, _ -> error("Unexpected credential write") }
        }
        val failure = runCatching { flow.begin(context, unsafeServer, issuer, "nexo-id") }.exceptionOrNull()
        assertEquals(McpOAuthError.INVALID_CONFIGURATION, (failure as McpOAuthException).reason)
        assertFalse(failure.message.orEmpty().contains("test-key"))
        assertEquals(0, requests)
    }

    @Test fun notionFixtureStatusAndCancellationAreBoundToTheCurrentAttempt() = runBlocking {
        val notion = server.copy(id = "notion", url = "https://mcp.notion.com/mcp")
        val fixture = Fixture(notion)
        val old = fixture.begin("old-attempt")
        assertEquals(McpOAuthAndroidPhase.CONNECTED, fixture.flow.complete(context, old).phase)
        val previous = fixture.flow.status.value
        assertTrue(previous.belongsTo(notion.id, "old-attempt"))
        assertFalse(previous.belongsTo(notion.id, "new-attempt"))
        assertFalse(previous.isActive)

        val next = fixture.begin("new-attempt")
        assertFalse(fixture.flow.cancel(notion.id, "old-attempt"))
        assertEquals(McpOAuthError.INVALID_CALLBACK, fixture.flow.complete(context, old).error)
        assertTrue(fixture.flow.status.value.belongsTo(notion.id, "new-attempt"))
        assertTrue(fixture.flow.status.value.isActive)
        assertTrue(fixture.flow.complete(context, next).belongsTo(notion.id, "new-attempt"))
    }

    @Test fun tencentServiceCredentialRouteDoesNotProbeOrTryDynamicRegistration() = runBlocking {
        val tencent = server.copy(url = McpConnectorAuthorization.TENCENT_MEETING_ENDPOINT)
        var requests = 0
        val flow = McpOAuthAndroidCoordinator(McpOAuthClient(McpOAuthTransport {
            requests++
            McpOAuthResponse(404)
        })) { _, _ -> error("The official browser handoff must not need a repository lookup") }
        val failure = runCatching { flow.beginAutomatic(context, tencent) }.exceptionOrNull()
        assertEquals(McpOAuthError.UNSUPPORTED_PROVIDER, (failure as McpOAuthException).reason)
        assertEquals(0, requests)
        assertEquals(McpOAuthAndroidPhase.IDLE, flow.status.value.phase)
    }

    @Test fun suppliedRegistrationStillUsesTheVerifiedOAuthFlowForTencent() = runBlocking {
        val tencent = server.copy(url = McpConnectorAuthorization.TENCENT_MEETING_ENDPOINT)
        val fixture = Fixture(tencent)
        val callback = fixture.begin()
        assertEquals(McpOAuthAndroidPhase.CONNECTED, fixture.flow.complete(context, callback).phase)
        assertEquals(1, fixture.commits)
    }

    @Test fun resourceVerificationFailureDoesNotReplaceSavedCredential() = runBlocking {
        val fixture = Fixture().apply { allowVerification = false }
        val failed = fixture.flow.complete(context, fixture.begin())
        assertEquals(McpOAuthAndroidPhase.FAILED, failed.phase)
        assertEquals(McpOAuthError.RESOURCE_VERIFICATION_FAILED, failed.error)
        assertEquals(0, fixture.commits)
        fixture.allowVerification = true
        assertEquals(McpOAuthAndroidPhase.CONNECTED, fixture.flow.complete(context, fixture.begin()).phase)
        assertEquals(1, fixture.commits)
    }

    private inner class Fixture(target: McpServerSetting? = null) {
        private val server = target ?: this@McpOAuthAndroidFlowTest.server
        var exchanges = 0
        var commits = 0
        var now = 0L
        var allowCommit = true
        var allowVerification = true
        var tokenGate: suspend () -> Unit = {}
        val flow = McpOAuthAndroidCoordinator(McpOAuthClient(McpOAuthTransport { request ->
            when (request.url.toString()) {
                server.url -> McpOAuthResponse(401, challenges = listOf(Challenge("Bearer", mapOf("resource_metadata" to metadata))))
                metadata -> McpOAuthResponse(200, """{"resource":"${server.url}","authorization_servers":["$issuer"]}""")
                "$issuer/.well-known/oauth-authorization-server" -> McpOAuthResponse(200,
                    """{"issuer":"$issuer","authorization_endpoint":"$issuer/auth","token_endpoint":"$tokenUrl",
                        "code_challenge_methods_supported":["S256"],"token_endpoint_auth_methods_supported":["none"]}""")
                tokenUrl -> {
                    exchanges++
                    tokenGate()
                    McpOAuthResponse(200, """{"access_token":"test-token","token_type":"Bearer"}""")
                }
                else -> McpOAuthResponse(404)
            }
        }, clock = { now }), verifyResource = { expected, credential ->
            assertEquals(server, expected)
            assertEquals("Bearer test-token", credential.bearerAuthorization(server.url))
            check(allowVerification)
        }) { _, id -> server.takeIf { id == server.id } to "before-sign-in" }.apply {
            installRepositoryBridge { _, expected, revision, provider, credential ->
                assertEquals(server, expected)
                assertEquals("before-sign-in", revision)
                assertEquals(provider.binding, credential.binding)
                commits++
                allowCommit
            }
        }

        suspend fun begin(attemptId: String = "fixture-${java.util.UUID.randomUUID()}"): Uri {
            val authorization = Uri.parse(flow.begin(context, server, issuer, "nexo-id", attemptId))
            return Uri.parse(NEXO_MCP_OAUTH_REDIRECT_URI).buildUpon()
                .appendQueryParameter("state", authorization.getQueryParameter("state"))
                .appendQueryParameter("iss", issuer)
                .appendQueryParameter("code", "fake-code").build()
        }
    }
}
