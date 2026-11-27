package io.github.mangi.nexo.agent.connector

import java.io.InterruptedIOException
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.FormBody
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CloudDriveProtocolTest {
    private val now = Instant.parse("2026-11-26T00:00:00Z")

    @Test fun pkceUses115Sha256StandardPaddedBase64() {
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw+cM=", pkceChallenge115("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
    }

    @Test fun drive115IssuesQrPollsAndExchangesOnlyAfterConfirmation() = runBlocking {
        val fake = Wire(
            Reply("""{"state":1,"code":0,"data":{"uid":"fixture-uid","qrcode":"fixture-payload","sign":"fixture+&sign","time":123}}"""),
            Reply("""{"state":1,"code":0}"""),
            Reply("""{"state":1,"code":0,"data":{"status":1}}"""),
            Reply("""{"state":1,"code":0,"data":{"status":2}}"""),
            Reply("""{"state":1,"code":0,"data":{"access_token":"fixture-access","refresh_token":"fixture-refresh","expires_in":7200}}"""),
        )
        val drive = CloudDrive115(fake.client) { now }
        val qr = drive.beginAuthorization("123456789")
        assertEquals("fixture-payload", qr.qrPayload)
        assertFalse(qr.toString().contains("fixture"))
        assertEquals(CloudDrive115.QrProgress.AwaitingScan, drive.pollAuthorization(qr))
        assertEquals(CloudDrive115.QrProgress.AwaitingConfirmation, drive.pollAuthorization(qr))
        val confirmed = drive.pollAuthorization(qr) as CloudDrive115.QrProgress.Confirmed
        assertEquals(4, fake.requests.size)
        val auth = drive.finishAuthorization(confirmed)
        assertEquals("fixture-access", auth.token.accessToken)
        assertEquals("fixture-refresh", auth.refreshToken)
        assertEquals(now.plusSeconds(7200), auth.token.expiresAt)
        assertFalse(auth.toString().contains("fixture"))
        assertFalse(auth.token.toString().contains("fixture"))
        val begin = fake.requests.first()
        assertEquals("https://passportapi.115.com/open/authDeviceCode", begin.url.toString())
        assertEquals("POST", begin.method)
        val beginForm = begin.form()
        assertEquals("123456789", beginForm["client_id"])
        assertEquals("sha256", beginForm["code_challenge_method"])
        assertFalse(beginForm.containsKey("code_verifier"))
        for (poll in fake.requests.subList(1, 4)) {
            assertEquals("GET", poll.method)
            assertEquals("qrcodeapi.115.com", poll.url.host)
            assertEquals("/get/status/", poll.url.encodedPath)
            assertEquals("fixture+&sign", poll.url.queryParameter("sign"))
            assertEquals("fixture-uid", poll.url.queryParameter("uid"))
            assertEquals("123", poll.url.queryParameter("time"))
            assertNull(poll.header("Authorization"))
        }
        val result = fake.requests.last()
        assertEquals("https://passportapi.115.com/open/deviceCodeToToken", result.url.toString())
        assertEquals("POST", result.method)
        val finish = result.form()
        assertEquals("fixture-uid", finish["uid"])
        val verifier = requireNotNull(finish["code_verifier"])
        assertTrue(verifier.matches(Regex("[A-Za-z0-9_-]{43}")))
        assertEquals(pkceChallenge115(verifier), beginForm["code_challenge"])
    }

    @Test fun drive115RotatesExistingGrantAndPersistsBeforeRetryingRead() = runBlocking {
        val fake = Wire(
            Reply("""{"state":false,"code":0,"errno":40140125}"""),
            Reply("""{"state":1,"code":0,"data":{"access_token":"fixture-access-2","refresh_token":"fixture-refresh-2","expires_in":7200}}"""),
            Reply("""{"state":true,"code":0,"data":[],"count":0,"offset":0}"""),
        )
        val drive = CloudDrive115(fake.client) { now }
        val auth = CloudDrive115.Authorization(token(CloudDriveProvider.DRIVE_115), "fixture-refresh+&")
        var saved: CloudDrive115.Authorization? = null
        val page = drive.listAuthorizedFolder(auth, folderId = "42") {
            assertEquals(2, fake.requests.size)
            saved = it
        }
        assertTrue(page.entries.isEmpty())
        assertEquals("fixture-refresh-2", saved?.refreshToken)
        assertEquals(now.plusSeconds(7200), saved?.token?.expiresAt)
        val (initialRead, refresh, retry) = fake.requests
        assertEquals("POST", refresh.method)
        assertEquals("https://passportapi.115.com/open/refreshToken", refresh.url.toString())
        assertEquals(mapOf("refresh_token" to "fixture-refresh+&"), refresh.form())
        assertNull(refresh.header("Authorization"))
        assertNull(refresh.header("Cookie"))
        assertEquals(initialRead.url, retry.url)
        assertEquals("GET", retry.method)
        assertEquals("Bearer fixture-access-2", retry.header("Authorization"))
    }

    @Test fun drive115RefreshesAnExpiredGrantOnceButNotOnForbiddenOrRateLimit() = runBlocking {
        val expired = CloudDrive115.Authorization(CloudDriveToken(CloudDriveProvider.DRIVE_115, "expired", now), "fixture-refresh")
        val fake = Wire(
            Reply("""{"state":1,"data":{"access_token":"rotated","refresh_token":"rotated-refresh","expires_in":7200}}"""),
            Reply(status = 401),
            Reply(status = 403),
            Reply("""{"state":0,"errno":40140117}"""),
        )
        val drive = CloudDrive115(fake.client) { now }
        var saved: CloudDrive115.Authorization? = null
        failure(CloudDriveProtocolException.Kind.AUTHORIZATION) { drive.listAuthorizedFolder(expired) { saved = it } }
        val fresh = requireNotNull(saved)
        assertEquals(listOf("POST", "GET"), fake.requests.map { it.method })
        failure(CloudDriveProtocolException.Kind.AUTHORIZATION) {
            drive.listAuthorizedFolder(fresh) { fail("Must not refresh on a generic 403") }
        }
        failure(CloudDriveProtocolException.Kind.RATE_LIMITED) {
            drive.listAuthorizedFolder(fresh) { fail("Must not refresh on a provider rate limit") }
        }
        assertEquals(listOf("POST", "GET", "GET", "GET"), fake.requests.map { it.method })
    }

    @Test fun drive115HandlesTerminalQrStatesAndDoesNotConvertTimeoutIntoAuthorizationFailure() = runBlocking {
        val fake = Wire(
            Reply("""{"state":1,"data":{"uid":"u","qrcode":"q","sign":"s","time":1}}"""),
            Reply(timeout = true),
            Reply("""{"state":1,"data":{"status":-1}}"""),
            Reply("""{"state":1,"data":{"status":-2}}"""),
            Reply("""{"state":0,"code":100,"message":"do not expose provider text"}"""),
        )
        val drive = CloudDrive115(fake.client) { now }
        val qr = drive.beginAuthorization("100000000")
        failure(CloudDriveProtocolException.Kind.TIMEOUT) { drive.pollAuthorization(qr) }
        assertEquals(CloudDrive115.QrProgress.Expired, drive.pollAuthorization(qr))
        assertEquals(CloudDrive115.QrProgress.Cancelled, drive.pollAuthorization(qr))
        assertEquals(CloudDrive115.QrProgress.Invalidated, drive.pollAuthorization(qr))
        assertEquals(5, fake.requests.size)
    }

    @Test fun drive115ListsFoldersAndFilesWithOffsetPagination() = runBlocking {
        val fake = Wire(
            Reply("""{"state":true,"code":0,"count":3,"offset":0,"data":[{"fid":"9007199254740993","fn":"Samples","fc":"0"},{"fid":"10","fn":"report.pdf","fc":"1","fs":42}]}"""),
            Reply("""{"state":true,"code":0,"count":3,"offset":2,"data":[{"fid":"11","fn":"other.pdf","fc":1,"fs":"51"}]}"""),
        )
        val drive = CloudDrive115(fake.client) { now }
        val token = token(CloudDriveProvider.DRIVE_115)
        val first = drive.listFolder(token, folderId = "51", pageSize = 2)
        assertEquals(CloudDrivePage(listOf(CloudDriveEntry("9007199254740993", "Samples", true, null), CloudDriveEntry("10", "report.pdf", false, 42L)), "2"), first)
        val second = drive.listFolder(token, "51", first.nextCursor, 2)
        assertNull(second.nextCursor)
        assertEquals("11", second.entries.single().id)
        val list = fake.requests.last()
        assertEquals("GET", list.method)
        assertEquals("proapi.115.com", list.url.host)
        assertEquals("/open/ufile/files", list.url.encodedPath)
        assertEquals("Bearer fixture-access", list.header("Authorization"))
        assertEquals(mapOf("cid" to "51", "offset" to "2", "limit" to "2", "cur" to "1", "show_dir" to "1"),
            list.url.queryParameterNames.associateWith { list.url.queryParameter(it) })
    }

    @Test fun drive123ExchangesJsonCredentialsAndPreservesCursorForTrashedOnlyPages() = runBlocking {
        val fake = Wire(
            Reply("""{"code":0,"data":{"accessToken":"fixture-123","expiredAt":"2026-11-26T09:00:00+08:00"}}"""),
            Reply("""{"code":0,"data":{"lastFileId":800,"fileList":[{"fileId":800,"trashed":1}]}}"""),
            Reply("""{"code":0,"data":{"lastFileId":-1,"fileList":[{"fileId":9007199254740993,"filename":"Folder","type":1,"trashed":0},{"fileId":802,"filename":"File","type":0,"size":512,"trashed":0}]}}"""),
        )
        val drive = CloudDrive123(fake.client) { now }
        val token = drive.exchangeCredentials("fixture-client", "fixture-secret")
        assertEquals(now.plusSeconds(3600), token.expiresAt)
        val exchange = fake.requests.first()
        assertEquals("https://open-api.123pan.com/api/v1/access_token", exchange.url.toString())
        assertEquals("POST", exchange.method)
        assertEquals("open_platform", exchange.header("Platform"))
        assertNull(exchange.header("Authorization"))
        assertEquals("application/json", exchange.body!!.contentType()!!.let { "${it.type}/${it.subtype}" })
        val body = JSONObject(Buffer().also { exchange.body!!.writeTo(it) }.readUtf8())
        assertEquals("fixture-client", body.getString("clientID"))
        assertEquals("fixture-secret", body.getString("clientSecret"))
        val first = drive.listFolder(token)
        assertEquals(CloudDrivePage(emptyList(), "800"), first)
        assertNull(fake.requests[1].url.queryParameter("lastFileId"))
        assertEquals("0", fake.requests[1].url.queryParameter("parentFileId"))
        val second = drive.listFolder(token, cursor = first.nextCursor)
        assertEquals(CloudDrivePage(listOf(CloudDriveEntry("9007199254740993", "Folder", true, null), CloudDriveEntry("802", "File", false, 512L)), null), second)
        val list = fake.requests.last()
        assertEquals("GET", list.method)
        assertEquals("open-api.123pan.com", list.url.host)
        assertEquals("/api/v2/file/list", list.url.encodedPath)
        assertEquals("open_platform", list.header("Platform"))
        assertEquals("Bearer fixture-123", list.header("Authorization"))
        assertEquals("800", list.url.queryParameter("lastFileId"))
        assertNull(list.body)
    }

    @Test fun wrongProviderExpiredTokenAndInvalidPaginationFailBeforeAnyRequest() = runBlocking {
        val fake = Wire()
        val drive = CloudDrive123(fake.client) { now }
        try {
            drive.listFolder(token(CloudDriveProvider.DRIVE_115))
            fail("Expected a provider mismatch")
        } catch (_: IllegalArgumentException) { }
        failure(CloudDriveProtocolException.Kind.AUTHORIZATION) {
            drive.listFolder(CloudDriveToken(CloudDriveProvider.DRIVE_123, "fixture-access", now))
        }
        try {
            drive.listFolder(token(CloudDriveProvider.DRIVE_123), cursor = "https://untrusted.invalid/")
            fail("Expected a malformed cursor to be rejected")
        } catch (_: IllegalArgumentException) { }
        assertTrue(fake.requests.isEmpty())
    }

    @Test fun providerErrorsAndMalformedResponsesDoNotEchoSensitiveTextOrLoop() = runBlocking {
        val fake = Wire(
            Reply("""{"code":401,"message":"fixture-sensitive"}"""),
            Reply("{}", status = 429),
            Reply("not-json fixture-sensitive"),
            Reply("""{"code":0,"data":{"lastFileId":77,"fileList":[]}}"""),
            Reply("""{"code":0,"data":{"accessToken":"fixture-sensitive","expiredAt":"broken"}}"""),
        )
        val drive = CloudDrive123(fake.client) { now }
        val token = token(CloudDriveProvider.DRIVE_123)
        val rejected = failure(CloudDriveProtocolException.Kind.AUTHORIZATION) { drive.listFolder(token) }
        assertEquals(401L, rejected.providerCode ?: -1L)
        val rateLimited = failure(CloudDriveProtocolException.Kind.RATE_LIMITED) { drive.listFolder(token) }
        assertEquals(429, rateLimited.httpStatus ?: -1)
        failure(CloudDriveProtocolException.Kind.MALFORMED_RESPONSE) { drive.listFolder(token) }
        failure(CloudDriveProtocolException.Kind.MALFORMED_RESPONSE) { drive.listFolder(token, cursor = "77") }
        failure(CloudDriveProtocolException.Kind.MALFORMED_RESPONSE) { drive.exchangeCredentials("fixture-client", "fixture-secret") }
        assertEquals(5, fake.requests.size)
    }

    private fun token(provider: CloudDriveProvider) = CloudDriveToken(provider, "fixture-access", now.plusSeconds(3600))

    private suspend fun failure(kind: CloudDriveProtocolException.Kind, block: suspend () -> Unit): CloudDriveProtocolException {
        try {
            block()
        } catch (failure: CloudDriveProtocolException) {
            assertEquals(kind, failure.kind)
            assertFalse(failure.toString().contains("fixture-sensitive"))
            assertNull(failure.cause)
            return failure
        }
        throw AssertionError("Expected $kind")
    }

    private fun Request.form(): Map<String, String> = (body as FormBody).let { form ->
        (0 until form.size).associate { form.name(it) to form.value(it) }
    }

    private data class Reply(val body: String = "{}", val status: Int = 200, val timeout: Boolean = false)

    /** Application interceptor terminates every call, so tests cannot reach provider hosts. */
    private class Wire(vararg replies: Reply) {
        private val index = AtomicInteger()
        val requests = CopyOnWriteArrayList<Request>()
        val client = cloudDriveHttpClient.newBuilder().addInterceptor(Interceptor { chain ->
            val request = chain.request()
            requests.add(request)
            val reply = replies.getOrNull(index.getAndIncrement()) ?: Reply(status = 598)
            if (reply.timeout) throw InterruptedIOException("fixture-sensitive")
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(reply.status)
                .message("fixture").body(reply.body.toResponseBody("application/json".toMediaType())).build()
        }).build()
    }
}
