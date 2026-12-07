package io.github.mangi.nexo.agent.capability

import android.app.Application
import android.content.Context
import android.net.Uri
import com.sun.net.httpserver.HttpServer
import io.github.mangi.nexo.data.repository.McpSecretStore
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class ApiOAuth2ClientTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private lateinit var server: HttpServer
    private val tokenRequests = CopyOnWriteArrayList<Map<String, String>>()
    private var beforeReply: (Map<String, String>) -> Unit = { }
    private var key: SecretKey? = null
    private val secrets get() = McpSecretStore(context) { create ->
        key ?: if (create) KeyGenerator.getInstance("AES").run {
            init(128)
            generateKey()
        }.also { key = it } else error("test key unavailable")
    }

    @Before
    fun setUp() {
        context.getSharedPreferences("nexo_mcp_secrets", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("nexo_capability_oauth", Context.MODE_PRIVATE).edit().clear().commit()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).also { instance ->
            instance.createContext("/token") { exchange ->
                val fields = exchange.requestBody.bufferedReader().use { it.readText() }
                    .split('&')
                    .filter(String::isNotBlank)
                    .associate { pair ->
                        val parts = pair.split('=', limit = 2)
                        URLDecoder.decode(parts[0], Charsets.UTF_8.name()) to
                            URLDecoder.decode(parts.getOrElse(1) { "" }, Charsets.UTF_8.name())
                    }
                tokenRequests += fields
                beforeReply(fields)
                val rejected = fields["code"] == "leak-code"
                val response = (if (rejected) {
                    """{"error":"invalid_grant","error_description":"client-secret-leak"}"""
                } else if (fields["grant_type"] == "refresh_token") {
                    """{"access_token":"fresh-token","token_type":"Bearer","expires_in":3600}"""
                } else if (fields["code"] == "second-account") {
                    """{"access_token":"second-token","token_type":"Bearer","expires_in":1}"""
                } else {
                    """{"access_token":"initial-token","token_type":"Bearer","expires_in":1,"refresh_token":"refresh-token"}"""
                }).toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(if (rejected) 400 else 200, response.size.toLong())
                exchange.responseBody.use { it.write(response) }
            }
            instance.start()
        }
    }

    @After
    fun tearDown() {
        server.stop(0)
        key = null
    }

    @Test
    fun exchangesPkceCodeRefreshesTokenAndRejectsWrongState() {
        val connector = connector()
        val client = ApiOAuth2Client(
            context = context,
            secretStore = secrets,
            connectorProvider = { if (it == connector.id) connector else null },
            allowPrivateEndpoints = true,
        )
        val authorization = client.beginAuthorization(connector.id)
        val authorizationUri = Uri.parse(authorization.authorizationUrl)
        assertEquals("S256", authorizationUri.getQueryParameter("code_challenge_method"))
        assertEquals(43, authorizationUri.getQueryParameter("code_challenge")?.length)
        val state = requireNotNull(authorizationUri.getQueryParameter("state"))
        assertEquals(ApiOAuth2Configuration.REDIRECT_URI, authorizationUri.getQueryParameter("redirect_uri"))
        assertTrue(client.completeAuthorization(Uri.parse("nexo-invalid://capability-oauth/callback?state=$state&code=wrong-app")) is ApiOAuthCallbackResult.Failure)

        val rejected = client.completeAuthorization(
            Uri.parse("${ApiOAuth2Configuration.REDIRECT_URI}?state=wrong&code=one"),
        )
        assertTrue(rejected is ApiOAuthCallbackResult.Failure)
        assertTrue(tokenRequests.isEmpty())

        val completed = client.completeAuthorization(
            Uri.parse("${ApiOAuth2Configuration.REDIRECT_URI}?state=$state&code=authorization-code"),
        )
        assertTrue(completed is ApiOAuthCallbackResult.Success)
        assertEquals("authorization_code", tokenRequests.single()["grant_type"])
        val grant = requireNotNull(client.grantRevision(connector.id))
        assertEquals("fresh-token", client.accessToken(connector))
        assertEquals("refresh_token", tokenRequests.last()["grant_type"])
        assertEquals(grant, client.grantRevision(connector.id))

        val nextState = Uri.parse(client.beginAuthorization(connector.id).authorizationUrl).getQueryParameter("state")
        assertTrue(client.completeAuthorization(
            Uri.parse("${ApiOAuth2Configuration.REDIRECT_URI}?state=$nextState&code=second-account"),
        ) is ApiOAuthCallbackResult.Success)
        assertTrue(grant != client.grantRevision(connector.id))
        assertEquals("OAUTH_REFRESH_MISSING",
            assertThrows(ApiConnectorException::class.java) { client.accessToken(connector) }.code)
        assertEquals(3, tokenRequests.size)
    }

    @Test
    fun expiredAccessTokenWithoutRefreshTokenRequiresAuthorization() {
        val connector = connector()
        secrets.setBearerToken(
            apiConnectorSecretKey(connector.id),
            JSONObject()
                .put("accessToken", "expired-token")
                .put("expiresAt", System.currentTimeMillis() - 1_000L)
                .toString(),
        )
        val client = ApiOAuth2Client(
            context = context,
            secretStore = secrets,
            connectorProvider = { connector },
            allowPrivateEndpoints = true,
        )
        val failure = assertThrows(ApiConnectorException::class.java) {
            client.accessToken(connector)
        }
        assertEquals("OAUTH_REFRESH_MISSING", failure.code)
        assertTrue(tokenRequests.isEmpty())
    }

    @Test
    fun providerErrorTextCannotLeakClientSecretsOrTokens() {
        val connector = connector()
        val client = ApiOAuth2Client(
            context = context,
            secretStore = secrets,
            connectorProvider = { connector },
            allowPrivateEndpoints = true,
        )
        val state = requireNotNull(
            Uri.parse(client.beginAuthorization(connector.id).authorizationUrl)
                .getQueryParameter("state"),
        )
        val result = client.completeAuthorization(
            Uri.parse("${ApiOAuth2Configuration.REDIRECT_URI}?state=$state&code=leak-code"),
        ) as ApiOAuthCallbackResult.Failure

        assertTrue(result.message.contains("失效"))
        assertFalse(result.message.contains("client-secret-leak"))
        assertFalse(result.message.contains("leak-code"))
    }

    @Test fun disconnectWhileRefreshingDoesNotRestoreRevokedCredentials() {
        val connector = connector()
        secrets.setBearerToken(apiConnectorSecretKey(connector.id), JSONObject()
            .put("accessToken", "expired").put("expiresAt", 1L).put("refreshToken", "refresh").toString())
        ApiOAuth2Client(context, secretStore = secrets, connectorProvider = { connector }, allowPrivateEndpoints = true).use { client ->
            beforeReply = { client.clear(connector.id) }
            val failure = assertThrows(ApiConnectorException::class.java) { client.accessToken(connector) }
            assertEquals("OAUTH_AUTHORIZATION_CHANGED", failure.code)
            assertFalse(client.credentialAvailable(connector.id))
            assertEquals(null, client.grantRevision(connector.id))
            assertEquals(null, secrets.bearerToken(apiConnectorSecretKey(connector.id)))
        }
    }

    @Test fun olderCallbackCannotOverwriteOrClearNewAuthorization() {
        val connector = connector()
        ApiOAuth2Client(context, secretStore = secrets, connectorProvider = { connector }, allowPrivateEndpoints = true).use { client ->
            val oldState = Uri.parse(client.beginAuthorization(connector.id).authorizationUrl).getQueryParameter("state")
            var newState: String? = null
            beforeReply = { newState = Uri.parse(client.beginAuthorization(connector.id).authorizationUrl).getQueryParameter("state") }
            assertTrue(client.completeAuthorization(Uri.parse("${ApiOAuth2Configuration.REDIRECT_URI}?state=$oldState&code=old")) is ApiOAuthCallbackResult.Failure)
            assertFalse(client.credentialAvailable(connector.id))
            beforeReply = { }
            assertTrue(client.completeAuthorization(Uri.parse("${ApiOAuth2Configuration.REDIRECT_URI}?state=$newState&code=new")) is ApiOAuthCallbackResult.Success)
            assertEquals(2, tokenRequests.size)
        }
    }

    @Test fun concurrentClientsShareOneTokenRefreshAndNullRefreshIsMissing() {
        val connector = connector()
        secrets.setBearerToken(apiConnectorSecretKey(connector.id), JSONObject()
            .put("accessToken", "expired").put("expiresAt", 1L).put("refreshToken", "refresh").toString())
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        val first = ApiOAuth2Client(context, secretStore = secrets, connectorProvider = { connector }, allowPrivateEndpoints = true)
        val second = ApiOAuth2Client(context, secretStore = secrets, connectorProvider = { connector }, allowPrivateEndpoints = true)
        try {
            val start = java.util.concurrent.CountDownLatch(1)
            val futures = listOf(first, second).map { client -> pool.submit<String> { start.await(); client.accessToken(connector) } }
            start.countDown()
            futures.forEach { assertEquals("fresh-token", it.get(5, java.util.concurrent.TimeUnit.SECONDS)) }
            assertEquals(1, tokenRequests.size)
            secrets.setBearerToken(apiConnectorSecretKey(connector.id), JSONObject()
                .put("accessToken", "expired").put("expiresAt", 1L).put("refreshToken", JSONObject.NULL).toString())
            assertEquals("OAUTH_REFRESH_MISSING", assertThrows(ApiConnectorException::class.java) { first.accessToken(connector) }.code)
            assertEquals(1, tokenRequests.size)
        } finally { first.close(); second.close(); pool.shutdownNow() }
    }

    @Test
    fun invalidGrantDuringRefreshClearsInvalidatedCredentialsAndStopsRetrying() {
        val publicConnector = connector()
        secrets.setBearerToken(
            apiConnectorSecretKey(publicConnector.id),
            JSONObject()
                .put("accessToken", "expired-access")
                .put("expiresAt", 1L)
                .put("refreshToken", "dead-refresh")
                .put("grantRevision", "grant-1")
                .toString(),
        )
        server.createContext("/invalid-grant") { exchange ->
            exchange.requestBody.use { it.readBytes() }
            val body = """{"error":"invalid_grant","error_description":"revoked"}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(400, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        val failingPublic = publicConnector.copy(
            oauth = publicConnector.oauth!!.copy(tokenEndpoint = "http://127.0.0.1:${server.address.port}/invalid-grant"),
        )
        ApiOAuth2Client(context, secretStore = secrets, connectorProvider = { failingPublic }, allowPrivateEndpoints = true).use { client ->
            val failure = assertThrows(ApiConnectorException::class.java) { client.accessToken(failingPublic) }
            assertEquals(ApiOAuth2Client.CODE_INVALID_GRANT, failure.code)
            assertFalse(client.credentialAvailable(failingPublic.id))
            assertEquals(null, client.grantRevision(failingPublic.id))
            assertEquals(null, secrets.bearerToken(apiConnectorSecretKey(failingPublic.id)))
            val retryFailure = assertThrows(ApiConnectorException::class.java) { client.accessToken(failingPublic) }
            assertEquals("OAUTH_NOT_AUTHORIZED", retryFailure.code)
        }

        // Confidential client preserves clientSecret while clearing dead access/refresh tokens.
        val confidential = failingPublic.copy(
            id = "api-oauth-confidential",
            oauth = failingPublic.oauth!!.copy(usesClientSecret = true),
        )
        secrets.setBearerToken(
            apiConnectorSecretKey(confidential.id),
            JSONObject()
                .put("accessToken", "expired-access")
                .put("expiresAt", 1L)
                .put("refreshToken", "dead-refresh")
                .put("clientSecret", "kept-secret")
                .put("grantRevision", "grant-2")
                .toString(),
        )
        ApiOAuth2Client(context, secretStore = secrets, connectorProvider = { confidential }, allowPrivateEndpoints = true).use { client ->
            val failure = assertThrows(ApiConnectorException::class.java) { client.accessToken(confidential) }
            assertEquals(ApiOAuth2Client.CODE_INVALID_GRANT, failure.code)
            assertFalse(client.credentialAvailable(confidential.id))
            assertEquals(null, client.grantRevision(confidential.id))
            val stored = JSONObject(requireNotNull(secrets.bearerToken(apiConnectorSecretKey(confidential.id))))
            assertEquals("kept-secret", stored.getString("clientSecret"))
            assertTrue(stored.isNull("refreshToken"))
            assertEquals("", stored.getString("accessToken"))
        }
    }

    @Test
    fun ssrfGuardBlocksPrivateLoopbackMetadataDnsAndRedirectOAuthEndpointsByDefault() {
        val blockedUrls = listOf(
            "http://127.0.0.1:${server.address.port}/token",
            "https://localhost/token",
            "https://127.0.0.1/token",
            "https://[::1]/token",
            "https://10.0.0.5/token",
            "https://172.16.0.9/token",
            "https://192.168.1.10/token",
            "https://169.254.169.254/latest/meta-data/",
            "https://[fe80::1]/token",
            "https://0.0.0.0/token",
            "https://100.64.0.1/token",
            "https://[fc00::1]/token",
            "file:///etc/passwd",
        )
        for (badUrl in blockedUrls) {
            val badConnector = connector().copy(
                oauth = connector().oauth!!.copy(tokenEndpoint = badUrl),
            )
            secrets.setBearerToken(
                apiConnectorSecretKey(badConnector.id),
                JSONObject().put("accessToken", "expired").put("expiresAt", 1L).put("refreshToken", "r1").toString(),
            )
            ApiOAuth2Client(context, secretStore = secrets, connectorProvider = { badConnector }).use { client ->
                val error = assertThrows(ApiConnectorException::class.java) { client.accessToken(badConnector) }
                assertEquals("Expected SSRF block for $badUrl", ApiConnectorSsrfGuard.CODE_SSRF_BLOCKED, error.code)
            }
        }
        // DNS resolving to cloud metadata IP is blocked fail-closed.
        val dnsClient = OkHttpClient.Builder()
            .dns(Dns { listOf(InetAddress.getByName("169.254.169.254")) })
            .build()
        val dnsConnector = connector().copy(
            oauth = connector().oauth!!.copy(tokenEndpoint = "https://oauth.public.example/token"),
        )
        secrets.setBearerToken(
            apiConnectorSecretKey(dnsConnector.id),
            JSONObject().put("accessToken", "expired").put("expiresAt", 1L).put("refreshToken", "r1").toString(),
        )
        ApiOAuth2Client(context, baseClient = dnsClient, secretStore = secrets, connectorProvider = { dnsConnector }).use { client ->
            val error = assertThrows(ApiConnectorException::class.java) { client.accessToken(dnsConnector) }
            assertEquals(ApiConnectorSsrfGuard.CODE_SSRF_BLOCKED, error.code)
        }
        // Redirect to cloud metadata is rejected and never followed.
        server.createContext("/redirect-metadata") { exchange ->
            exchange.requestBody.use { it.readBytes() }
            exchange.responseHeaders.add("Location", "http://169.254.169.254/latest/meta-data/")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        val redirectConnector = connector().copy(
            oauth = connector().oauth!!.copy(tokenEndpoint = "http://127.0.0.1:${server.address.port}/redirect-metadata"),
        )
        secrets.setBearerToken(
            apiConnectorSecretKey(redirectConnector.id),
            JSONObject().put("accessToken", "expired").put("expiresAt", 1L).put("refreshToken", "r1").toString(),
        )
        ApiOAuth2Client(context, secretStore = secrets, connectorProvider = { redirectConnector }, allowPrivateEndpoints = true).use { client ->
            val error = assertThrows(ApiConnectorException::class.java) { client.accessToken(redirectConnector) }
            assertEquals("OAUTH_REDIRECT", error.code)
        }
    }

    @Test
    fun cancellingSuspendRefreshAbortsInFlightOkHttpCallAndRethrowsCancellation() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.createContext("/slow-token") { exchange ->
            exchange.requestBody.use { it.readBytes() }
            started.countDown()
            release.await(5, TimeUnit.SECONDS)
            runCatching { exchange.close() }
        }
        val slowConnector = connector().copy(
            oauth = connector().oauth!!.copy(tokenEndpoint = "http://127.0.0.1:${server.address.port}/slow-token"),
        )
        secrets.setBearerToken(
            apiConnectorSecretKey(slowConnector.id),
            JSONObject().put("accessToken", "expired").put("expiresAt", 1L).put("refreshToken", "r1").toString(),
        )
        ApiOAuth2Client(context, secretStore = secrets, connectorProvider = { slowConnector }, allowPrivateEndpoints = true).use { client ->
            var caught: Throwable? = null
            val job = async(Dispatchers.IO) {
                try {
                    client.accessTokenSuspend(slowConnector)
                } catch (e: Throwable) {
                    caught = e
                    throw e
                }
            }
            try {
                assertTrue(started.await(3, TimeUnit.SECONDS))
                job.cancelAndJoin()
                assertTrue("Expected CancellationException, got $caught", caught is CancellationException)
            } finally {
                release.countDown()
            }
        }
    }

    private fun connector() = ApiConnectorDefinition(
        id = "api-oauth-test",
        name = "OAuth test",
        baseUrl = "https://api.example.com",
        authType = ApiConnectorAuthType.OAUTH2,
        oauth = ApiOAuth2Configuration(
            authorizationEndpoint = "https://auth.example.com/authorize",
            tokenEndpoint = "http://127.0.0.1:${server.address.port}/token",
            clientId = "nexo-test-client",
            scopes = listOf("read", "write"),
        ),
    )

}
