package io.github.mangi.nexo.agent.mcp

import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.os.Process
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.mangi.nexo.data.model.McpServerSetting
import java.io.File
import java.security.KeyStore
import java.security.Security
import java.util.UUID
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlin.system.exitProcess
import kotlinx.coroutines.runBlocking
import okhttp3.Challenge
import okhttp3.FormBody

/** Runs under app_process in a disposable shell-owned directory. No Nexo application initialization. */
object ProcessDeathProbe {
    @JvmStatic fun main(args: Array<String>) {
        try {
            val (phase, id) = args
            require(id.matches(Regex("[0-9a-f]{32}")))
            val root = File("/data/local/tmp/nexo_mcp_oauth_fixture_$id")
            check(root.isDirectory)
            if (Security.getProvider("AndroidKeyStore") == null) {
                Class.forName("android.security.keystore2.AndroidKeyStoreProvider").getMethod("install").invoke(null)
            }
            val alias = "nexo_mcp_oauth_fixture_$id"
            val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (phase == "cleanup") {
                if (keys.containsAlias(alias)) keys.deleteEntry(alias)
                check(!keys.containsAlias(alias))
                println("FIXTURE key_removed=true")
                return
            }
            val key = if (phase == "begin") {
                check(!keys.containsAlias(alias))
                KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
                    init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
                    generateKey()
                }
            } else keys.getKey(alias, null) as SecretKey
            check(key.encoded == null)
            runBlocking { runPhase(phase, root, key) }
            if (phase == "begin") {
                System.out.flush()
                Process.killProcess(Process.myPid())
            }
        } catch (failure: Throwable) {
            // Never print exception messages, URIs, request bodies or credential material.
            val source = failure.stackTrace.firstOrNull()
            System.err.println("FIXTURE_FAIL type=${failure.javaClass.simpleName} site=${source?.className}:${source?.lineNumber}")
            exitProcess(1)
        }
    }

    private suspend fun runPhase(phase: String, root: File, key: SecretKey) {
        val context = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
        }
        val directory = File(root, "handoff")
        val store = EncryptedMcpOAuthPendingStore(directory, key)
        fun cleared() = store.read() == null && !File(directory, "pending.bin").exists() &&
            !File(directory, "pending.bin.new").exists()
        val server = McpServerSetting("fixture", "Fixture", "https://mcp.example/api", createdAt = 1L)
        val issuer = "https://auth.example"
        val metadata = "https://mcp.example/.well-known/oauth-protected-resource"
        val callback = File(root, "browser-response")
        val challenge = File(root, "browser-challenge")
        val commits = File(root, "commits")
        val exchanges = File(root, "exchanges")
        fun count(file: File) = if (file.exists()) file.readLines().size else 0
        val issued = UUID.randomUUID().toString()
        val client = McpOAuthClient(McpOAuthTransport { request ->
            when (request.url.toString()) {
                server.url -> McpOAuthResponse(401, challenges = listOf(Challenge("Bearer", mapOf("resource_metadata" to metadata))))
                metadata -> McpOAuthResponse(200, """{"resource":"${server.url}","authorization_servers":["$issuer"]}""")
                "$issuer/.well-known/oauth-authorization-server" -> McpOAuthResponse(200,
                    """{"issuer":"$issuer","authorization_endpoint":"$issuer/auth","token_endpoint":"$issuer/token","code_challenge_methods_supported":["S256"],"token_endpoint_auth_methods_supported":["none"]}""")
                "$issuer/token" -> {
                    exchanges.appendText("1\n")
                    check(phase == "callback" && count(exchanges) == 1 && store.read() == null)
                    val form = request.body as FormBody
                    val values = (0 until form.size).associate { form.name(it) to form.value(it) }
                    check(values["code"] == Uri.parse(callback.readText()).getQueryParameter("code"))
                    check(values["redirect_uri"] == NEXO_MCP_OAUTH_REDIRECT_URI)
                    check(oauthBase64(sha256(values.getValue("code_verifier").toByteArray(Charsets.US_ASCII))) == challenge.readText())
                    McpOAuthResponse(200, """{"access_token":"$issued","token_type":"Bearer"}""")
                }
                else -> error("unexpected fixture route")
            }
        })
        var verified = false
        val flow = McpOAuthAndroidCoordinator(client, verifyResource = { target, credential ->
            check(target.sameConnectionAs(server) && credential.bearerAuthorization(server.url) == "Bearer $issued")
            verified = true
        }, pendingStore = { store }, savedConnection = { _, id -> server.takeIf { id == server.id } to "revision-1" })
        flow.installRepositoryBridge { _, target, revision, provider, credential ->
            check(verified && target.id == server.id && target.createdAt == server.createdAt && revision == "revision-1")
            check(credential.binding == provider.binding && store.read() == null)
            commits.appendText("1\n")
            true
        }
        val pid = Process.myPid()
        when (phase) {
            "begin" -> {
                check(store.read() == null)
                val authorization = Uri.parse(flow.begin(context, server, issuer, "fixture-app"))
                check(flow.status.value.phase == McpOAuthAndroidPhase.AWAITING_BROWSER && store.read() != null)
                challenge.writeText(requireNotNull(authorization.getQueryParameter("code_challenge")))
                callback.writeText(Uri.parse(NEXO_MCP_OAUTH_REDIRECT_URI).buildUpon()
                    .appendQueryParameter("state", requireNotNull(authorization.getQueryParameter("state")))
                    .appendQueryParameter("iss", issuer).appendQueryParameter("code", UUID.randomUUID().toString()).build().toString())
                println("FIXTURE begin pid=$pid pending=true commits=0 exchanges=0")
            }
            "callback" -> {
                check(store.read() != null)
                val result = flow.complete(context, Uri.parse(callback.readText()))
                check(result.phase == McpOAuthAndroidPhase.CONNECTED && verified)
                check(count(commits) == 1 && count(exchanges) == 1 && cleared())
                println("FIXTURE callback pid=$pid recovered=true pending=false commits=1 exchanges=1")
            }
            "replay" -> {
                check(store.read() == null)
                val result = flow.complete(context, Uri.parse(callback.readText()))
                check(result.error == McpOAuthError.EXPIRED_ATTEMPT && !verified)
                check(count(commits) == 1 && count(exchanges) == 1 && cleared())
                println("FIXTURE replay pid=$pid rejected=true pending=false commits=1 exchanges=1")
            }
            else -> error("unknown phase")
        }
    }
}
