package io.github.mangi.nexo.fork.a2a

import android.app.Application
import android.content.Context
import io.github.zhh_lgtm.nexo.approval.AgentPermissionMode
import io.github.zhh_lgtm.nexo.kernel.api.ApprovalGrantScope
import io.github.zhh_lgtm.nexo.kernel.api.EffectClass
import io.github.zhh_lgtm.nexo.kernel.api.HardRedLine
import io.github.zhh_lgtm.nexo.kernel.api.PendingApprovalItem
import io.github.zhh_lgtm.nexo.kernel.api.PendingApprovalStatus
import io.github.zhh_lgtm.nexo.kernel.api.PolicyDecision
import io.github.zhh_lgtm.nexo.kernel.api.PolicyOrigin
import io.github.zhh_lgtm.nexo.kernel.api.PolicyRisk
import java.io.File
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class ImRemoteGatewayTest {
    private val context: Application get() = RuntimeEnvironment.getApplication()
    private var nowSec: Long = 1_760_000_000L
    private lateinit var testKey: SecretKeySpec

    @Before
    fun setUp() {
        context.getSharedPreferences(ImRemoteGatewayStore.PREFERENCES_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("nexo_a2a_secrets", Context.MODE_PRIVATE).edit().clear().commit()
        File(context.noBackupFilesDir ?: context.filesDir, "nexo_a2a_state").deleteRecursively()
        testKey = SecretKeySpec(ByteArray(32) { (it + 7).toByte() }, "AES")
    }

    private fun buildGateway(
        enabledChannels: Set<ImGatewayChannel> = ImGatewayChannel.entries.toSet(),
        allowedSenders: Map<ImGatewayChannel, Set<String>> = mapOf(
            ImGatewayChannel.FEISHU to setOf("ou_alice"),
            ImGatewayChannel.TELEGRAM to setOf("10086"),
            ImGatewayChannel.WEBHOOK to setOf("owner-1"),
        ),
        allowedChats: Map<ImGatewayChannel, Set<String>> = emptyMap(),
        secrets: Map<ImGatewayChannel, String> = mapOf(
            ImGatewayChannel.FEISHU to "feishu-secret-token-1234",
            ImGatewayChannel.TELEGRAM to "tg-secret-token-5678",
            ImGatewayChannel.WEBHOOK to "webhook-hmac-secret-9012",
        ),
        hostMode: () -> AgentPermissionMode = { AgentPermissionMode.SMART_APPROVAL },
        bridge: InMemoryImPendingApprovalBridge = InMemoryImPendingApprovalBridge { nowSec * 1_000L },
        dispatcher: RemoteTaskDispatcher = RemoteTaskDispatcher { req ->
            RemoteTaskDispatchResult(
                ok = true,
                taskId = req.taskId,
                statusSummary = "执行完成",
                outputText = "已处理：${req.prompt}",
                artifacts = listOf(ImWorkspaceArtifactSummary("summary.md", "/workspace/summary.md", 2048L, "text/markdown")),
            )
        },
    ): Triple<ImRemoteGateway, InMemoryImPendingApprovalBridge, InMemoryImGatewayConfigProvider> {
        val replay = ImReplayNonceCache(clockSeconds = { nowSec })
        val config = InMemoryImGatewayConfigProvider(
            initialSnapshot = ImGatewayConfigSnapshot(
                enabled = true,
                activeChannel = ImGatewayChannel.WEBHOOK,
                enabledChannels = enabledChannels,
                allowedSendersByChannel = allowedSenders,
                allowedChatsByChannel = allowedChats,
            ),
            initialSecrets = secrets,
            replayCache = replay,
        )
        val gw = ImRemoteGateway(
            configProvider = config,
            taskDispatcher = dispatcher,
            approvalBridge = bridge,
            hostPermissionModeProvider = hostMode,
            clockMs = { nowSec * 1_000L },
        )
        return Triple(gw, bridge, config)
    }

    private fun pendingItem(
        id: String,
        toolName: String = "write_file",
        risk: PolicyRisk = PolicyRisk.HIGH_RISK_IRREVERSIBLE,
        redLine: HardRedLine? = null,
        reasonCode: String = "A2A_SMART_CONFIRM",
        target: String = "/workspace/notes.md",
        what: String = "写入工作区文件",
        origin: PolicyOrigin = PolicyOrigin.A2A_REMOTE,
    ): PendingApprovalItem = PendingApprovalItem(
        approvalId = id,
        runId = "run-$id",
        toolName = toolName,
        origin = origin,
        risk = risk,
        status = PendingApprovalStatus.PENDING,
        title = "确认操作",
        who = "remote-im",
        what = what,
        target = target,
        reason = "需确认",
        redLine = redLine,
        reasonCode = reasonCode,
        createdAtMs = nowSec * 1_000L,
        expiresAtMs = (nowSec + 600L) * 1_000L,
    )

    @Test
    fun feishuChallengeAndSignatureVerifyAndCardReply() = runBlocking {
        val (gateway, _, _) = buildGateway()
        val secret = "feishu-secret-token-1234"

        // 1. url_verification challenge with valid token succeeds
        val challengeBody = JSONObject()
            .put("type", "url_verification")
            .put("token", secret)
            .put("challenge", "chal-abc-999")
            .toString()
        val challengeOk = gateway.handleInbound(ImGatewayChannel.FEISHU, ImInboundHttpRequest(body = challengeBody, receivedAtEpochSeconds = nowSec))
        assertEquals(200, challengeOk.httpStatus)
        assertTrue(challengeOk.accepted)
        assertEquals("chal-abc-999", JSONObject(challengeOk.challengeJson!!).getString("challenge"))

        // 2. url_verification with wrong token is rejected
        val badChallenge = JSONObject().put("type", "url_verification").put("token", "wrong-token").put("challenge", "chal").toString()
        val challengeFail = gateway.handleInbound(ImGatewayChannel.FEISHU, ImInboundHttpRequest(body = badChallenge, receivedAtEpochSeconds = nowSec))
        assertEquals(401, challengeFail.httpStatus)
        assertFalse(challengeFail.accepted)

        // 3. Signed Feishu event callback succeeds and formats interactive card reply
        val eventBody = JSONObject()
            .put("schema", "2.0")
            .put("header", JSONObject().put("event_id", "evt-101").put("token", secret))
            .put(
                "event",
                JSONObject()
                    .put("sender", JSONObject().put("sender_id", JSONObject().put("open_id", "ou_alice")))
                    .put(
                        "message",
                        JSONObject()
                            .put("message_id", "om_001")
                            .put("chat_id", "oc_chat1")
                            .put("content", JSONObject().put("text", "@_user_1 /run 汇总今天日报").toString()),
                    ),
            )
            .toString()
        val tsStr = nowSec.toString()
        val nonce = "lark-nonce-001"
        val validSig = FeishuImAdapter.computeSignature(tsStr, nonce, secret, eventBody)
        val okRes = gateway.handleInbound(
            ImGatewayChannel.FEISHU,
            ImInboundHttpRequest(
                headers = mapOf(
                    FeishuImAdapter.HEADER_TIMESTAMP to tsStr,
                    FeishuImAdapter.HEADER_NONCE to nonce,
                    FeishuImAdapter.HEADER_SIGNATURE to validSig,
                ),
                body = eventBody,
                receivedAtEpochSeconds = nowSec,
            ),
        )
        assertEquals(200, okRes.httpStatus)
        assertTrue(okRes.accepted)
        assertTrue(okRes.replyText.contains("summary.md"))
        val cardPayload = JSONObject(okRes.outboundPayload!!.bodyJson)
        assertEquals("interactive", cardPayload.getString("msg_type"))
        assertEquals("oc_chat1", cardPayload.getString("receive_id"))

        // 4. Tampered signature is rejected with 401
        val badSigRes = gateway.handleInbound(
            ImGatewayChannel.FEISHU,
            ImInboundHttpRequest(
                headers = mapOf(
                    FeishuImAdapter.HEADER_TIMESTAMP to tsStr,
                    FeishuImAdapter.HEADER_NONCE to "lark-nonce-002",
                    FeishuImAdapter.HEADER_SIGNATURE to "0".repeat(64),
                ),
                body = eventBody,
                receivedAtEpochSeconds = nowSec,
            ),
        )
        assertEquals(401, badSigRes.httpStatus)
        assertEquals("FEISHU_INVALID_SIGNATURE", badSigRes.errorCode)
    }

    @Test
    fun telegramSecretTokenVerifyAndSendMessagePayload() = runBlocking {
        val (gateway, _, _) = buildGateway()
        val body = JSONObject()
            .put("update_id", 42001L)
            .put(
                "message",
                JSONObject()
                    .put("message_id", 77)
                    .put("date", nowSec)
                    .put("from", JSONObject().put("id", 10086L).put("is_bot", false))
                    .put("chat", JSONObject().put("id", 99001L))
                    .put("text", "/status"),
            )
            .toString()

        // Missing or wrong secret token -> 401
        val badToken = gateway.handleInbound(
            ImGatewayChannel.TELEGRAM,
            ImInboundHttpRequest(mapOf(TelegramImAdapter.HEADER_SECRET_TOKEN to "wrong-token"), body, nowSec),
        )
        assertEquals(401, badToken.httpStatus)
        assertEquals("TELEGRAM_INVALID_SECRET_TOKEN", badToken.errorCode)

        // Valid secret token -> 200 + Telegram sendMessage JSON payload
        val okRes = gateway.handleInbound(
            ImGatewayChannel.TELEGRAM,
            ImInboundHttpRequest(mapOf(TelegramImAdapter.HEADER_SECRET_TOKEN to "tg-secret-token-5678"), body, nowSec),
        )
        assertEquals(200, okRes.httpStatus)
        assertTrue(okRes.accepted)
        val tgPayload = JSONObject(okRes.outboundPayload!!.bodyJson)
        assertEquals(99001L, tgPayload.getLong("chat_id"))
        assertEquals(77L, tgPayload.getLong("reply_to_message_id"))
        assertTrue(tgPayload.getString("text").contains("待审批"))
    }

    @Test
    fun genericWebhookHmacSignatureStaleTimestampAndReplayRejection() = runBlocking {
        val (gateway, _, _) = buildGateway()
        val secret = "webhook-hmac-secret-9012"
        val body = JSONObject()
            .put("sender_id", "owner-1")
            .put("chat_id", "chat-1")
            .put("message_id", "msg-unique-1")
            .put("text", "检查构建日志")
            .toString()
        val sig = GenericWebhookImAdapter.sign(secret, nowSec, body)
        val headers = mapOf(
            GenericWebhookImAdapter.HEADER_TIMESTAMP to nowSec.toString(),
            GenericWebhookImAdapter.HEADER_SIGNATURE to sig,
        )

        // 1. Valid signed request accepted
        val first = gateway.handleInbound(ImGatewayChannel.WEBHOOK, ImInboundHttpRequest(headers, body, nowSec))
        assertEquals(200, first.httpStatus)
        assertTrue(first.accepted)

        // 2. Replayed identical request within 300s rejected
        val replay = gateway.handleInbound(ImGatewayChannel.WEBHOOK, ImInboundHttpRequest(headers, body, nowSec))
        assertEquals(401, replay.httpStatus)
        assertEquals(ImReplayNonceCache.CODE_REPLAY_DETECTED, replay.errorCode)

        // 3. Stale timestamp (>300s old) rejected even with valid HMAC
        val staleTs = nowSec - 301L
        val staleBody = JSONObject().put("sender_id", "owner-1").put("message_id", "msg-stale").put("text", "/status").toString()
        val staleRes = gateway.handleInbound(
            ImGatewayChannel.WEBHOOK,
            ImInboundHttpRequest(
                mapOf(
                    GenericWebhookImAdapter.HEADER_TIMESTAMP to staleTs.toString(),
                    GenericWebhookImAdapter.HEADER_SIGNATURE to GenericWebhookImAdapter.sign(secret, staleTs, staleBody),
                ),
                staleBody,
                nowSec,
            ),
        )
        assertEquals(401, staleRes.httpStatus)
        assertEquals("WEBHOOK_TIMESTAMP_EXPIRED", staleRes.errorCode)

        // 4. Bad HMAC rejected
        val badSigRes = gateway.handleInbound(
            ImGatewayChannel.WEBHOOK,
            ImInboundHttpRequest(
                mapOf(
                    GenericWebhookImAdapter.HEADER_TIMESTAMP to nowSec.toString(),
                    GenericWebhookImAdapter.HEADER_SIGNATURE to "sha256=" + "a".repeat(64),
                ),
                staleBody,
                nowSec,
            ),
        )
        assertEquals(401, badSigRes.httpStatus)
        assertEquals("WEBHOOK_INVALID_SIGNATURE", badSigRes.errorCode)
    }

    @Test
    fun allowlistFailClosedAndChatScopingEnforced() = runBlocking {
        val secret = "webhook-hmac-secret-9012"
        val (gateway, _, _) = buildGateway(
            allowedSenders = mapOf(ImGatewayChannel.WEBHOOK to setOf("owner-1")),
            allowedChats = mapOf(ImGatewayChannel.WEBHOOK to setOf("chat-vip")),
        )

        fun signedWebhook(sender: String, chat: String, id: String, text: String): ImInboundHttpRequest {
            val body = JSONObject().put("sender_id", sender).put("chat_id", chat).put("message_id", id).put("text", text).toString()
            return ImInboundHttpRequest(
                mapOf(
                    GenericWebhookImAdapter.HEADER_TIMESTAMP to nowSec.toString(),
                    GenericWebhookImAdapter.HEADER_SIGNATURE to GenericWebhookImAdapter.sign(secret, nowSec, body),
                ),
                body,
                nowSec,
            )
        }

        val stranger = gateway.handleInbound(ImGatewayChannel.WEBHOOK, signedWebhook("stranger-9", "chat-vip", "m-1", "/status"))
        assertEquals(403, stranger.httpStatus)
        assertEquals(ImRemoteGateway.CODE_SENDER_NOT_ALLOWED, stranger.errorCode)

        val wrongChat = gateway.handleInbound(ImGatewayChannel.WEBHOOK, signedWebhook("owner-1", "chat-other", "m-2", "/status"))
        assertEquals(403, wrongChat.httpStatus)
        assertEquals(ImRemoteGateway.CODE_SENDER_NOT_ALLOWED, wrongChat.errorCode)

        val allowed = gateway.handleInbound(ImGatewayChannel.WEBHOOK, signedWebhook("owner-1", "chat-vip", "m-3", "/status"))
        assertEquals(200, allowed.httpStatus)
        assertTrue(allowed.accepted)
    }

    @Test
    fun nonRedLineRemoteApproveAndDenyAllowedOnlyForBoundSession() = runBlocking {
        val bridge = InMemoryImPendingApprovalBridge { nowSec * 1_000L }
        val (gateway, _, _) = buildGateway(bridge = bridge)
        val secret = "webhook-hmac-secret-9012"

        bridge.register(pendingItem("apr-ok-1", toolName = "write_file", risk = PolicyRisk.HIGH_RISK_IRREVERSIBLE), ImGatewayChannel.WEBHOOK, "owner-1", "chat-1")
        bridge.register(pendingItem("apr-deny-1", toolName = "write_file", risk = PolicyRisk.HIGH_RISK_IRREVERSIBLE), ImGatewayChannel.WEBHOOK, "owner-1", "chat-1")
        bridge.register(pendingItem("apr-other-session", toolName = "write_file", risk = PolicyRisk.HIGH_RISK_IRREVERSIBLE), ImGatewayChannel.WEBHOOK, "owner-1", "chat-other")

        fun sendCmd(msgId: String, text: String): ImInboundHttpRequest {
            val body = JSONObject().put("sender_id", "owner-1").put("chat_id", "chat-1").put("message_id", msgId).put("text", text).toString()
            return ImInboundHttpRequest(
                mapOf(
                    GenericWebhookImAdapter.HEADER_TIMESTAMP to nowSec.toString(),
                    GenericWebhookImAdapter.HEADER_SIGNATURE to GenericWebhookImAdapter.sign(secret, nowSec, body),
                ),
                body,
                nowSec,
            )
        }

        // Approve non-RL approval bound to this session -> APPROVED_ONCE (never FOR_THIS_RUN)
        val approveRes = gateway.handleInbound(ImGatewayChannel.WEBHOOK, sendCmd("m-a1", "/approve apr-ok-1"))
        assertEquals(200, approveRes.httpStatus)
        assertTrue(approveRes.accepted)
        assertEquals(PendingApprovalStatus.APPROVED_ONCE, bridge.get("apr-ok-1")?.status)
        assertEquals(ApprovalGrantScope.ONCE, bridge.get("apr-ok-1")?.grantScope)

        // Deny non-RL approval bound to this session -> REJECTED
        val denyRes = gateway.handleInbound(ImGatewayChannel.WEBHOOK, sendCmd("m-d1", "/deny apr-deny-1"))
        assertEquals(200, denyRes.httpStatus)
        assertEquals(PendingApprovalStatus.REJECTED, bridge.get("apr-deny-1")?.status)

        // Approval bound to a different chat session -> 403 forbidden
        val foreignRes = gateway.handleInbound(ImGatewayChannel.WEBHOOK, sendCmd("m-f1", "/approve apr-other-session"))
        assertEquals(403, foreignRes.httpStatus)
        assertEquals(ImRemoteGateway.CODE_APPROVAL_SESSION_MISMATCH, foreignRes.errorCode)
        assertEquals(PendingApprovalStatus.PENDING, bridge.get("apr-other-session")?.status)
    }

    @Test
    fun allFourHardRedLinesStrictlyRejectedRemotelyAndStayPending() = runBlocking {
        val bridge = InMemoryImPendingApprovalBridge { nowSec * 1_000L }
        val (gateway, _, _) = buildGateway(bridge = bridge)
        val secret = "webhook-hmac-secret-9012"

        val redLineCases = listOf(
            "rl1-pay" to pendingItem("rl1-pay", toolName = "pay_order", risk = PolicyRisk.HIGH_RISK_IRREVERSIBLE, redLine = HardRedLine.FINANCIAL_TRANSACTION),
            "rl2-wipe" to pendingItem("rl2-wipe", toolName = "uninstall_app", risk = PolicyRisk.HIGH_RISK_IRREVERSIBLE, redLine = HardRedLine.MASS_IRREVERSIBLE_DESTRUCTION),
            "rl3-social" to pendingItem("rl3-social", toolName = "send_wechat", risk = PolicyRisk.EXTERNAL_EGRESS, redLine = HardRedLine.UNSOLICITED_SOCIAL_MESSAGE),
            "rl4-egress" to pendingItem("rl4-egress", toolName = "http_post", risk = PolicyRisk.EXTERNAL_EGRESS, redLine = HardRedLine.SENSITIVE_DATA_EXTERNAL_EGRESS),
            // Defensive check: even if redLine field was omitted, HardRedLineDetector catches RL1/RL2/RL3!
            "rl1-inferred" to pendingItem("rl1-inferred", toolName = "alipay_pay", risk = PolicyRisk.STANDARD_WRITE, redLine = null),
            "rl2-inferred" to pendingItem("rl2-inferred", toolName = "terminal", risk = PolicyRisk.HIGH_RISK_IRREVERSIBLE, redLine = null, what = "rm -rf /sdcard/DCIM"),
            "rl3-inferred" to pendingItem("rl3-inferred", toolName = "send_sms", risk = PolicyRisk.EXTERNAL_EGRESS, redLine = null),
        )
        redLineCases.forEach { (_, item) -> bridge.register(item, ImGatewayChannel.WEBHOOK, "owner-1", "chat-1") }

        redLineCases.forEachIndexed { idx, (id, _) ->
            val body = JSONObject().put("sender_id", "owner-1").put("chat_id", "chat-1").put("message_id", "rl-msg-$idx").put("text", "/approve $id").toString()
            val req = ImInboundHttpRequest(
                mapOf(
                    GenericWebhookImAdapter.HEADER_TIMESTAMP to nowSec.toString(),
                    GenericWebhookImAdapter.HEADER_SIGNATURE to GenericWebhookImAdapter.sign(secret, nowSec, body),
                ),
                body,
                nowSec,
            )
            val res = gateway.handleInbound(ImGatewayChannel.WEBHOOK, req)
            assertEquals("Expected 403 for $id", 403, res.httpStatus)
            assertFalse("Expected rejected for $id", res.accepted)
            assertEquals(ImRemoteGateway.CODE_HARD_RED_LINE_LOCAL_ONLY, res.errorCode)
            assertTrue("Expected local-only message for $id, got ${res.replyText}", res.replyText.contains(ImRemoteGateway.HARD_RED_LINE_LOCAL_ONLY_MESSAGE))
            assertTrue(res.approvalResolution is ImApprovalResolution.RejectedHardRedLine)
            assertEquals("Red line $id must remain PENDING in inbox", PendingApprovalStatus.PENDING, bridge.get(id)?.status)
        }
    }

    @Test
    fun remoteCommandNeverInheritsFullAccessEvenWhenHostIsFullAccess() = runBlocking {
        var capturedRequest: RemoteTaskDispatchRequest? = null
        val (gateway, _, _) = buildGateway(
            hostMode = { AgentPermissionMode.FULL_ACCESS },
            dispatcher = RemoteTaskDispatcher { req ->
                capturedRequest = req
                RemoteTaskDispatchResult(ok = true, taskId = req.taskId, statusSummary = "done")
            },
        )
        val secret = "webhook-hmac-secret-9012"
        val body = JSONObject().put("sender_id", "owner-1").put("chat_id", "chat-1").put("message_id", "fa-1").put("text", "/run 编译测试").toString()
        val req = ImInboundHttpRequest(
            mapOf(
                GenericWebhookImAdapter.HEADER_TIMESTAMP to nowSec.toString(),
                GenericWebhookImAdapter.HEADER_SIGNATURE to GenericWebhookImAdapter.sign(secret, nowSec, body),
            ),
            body,
            nowSec,
        )
        val res = gateway.handleInbound(ImGatewayChannel.WEBHOOK, req)
        assertEquals(200, res.httpStatus)
        val dispatched = requireNotNull(capturedRequest)
        assertEquals(PolicyOrigin.A2A_REMOTE, dispatched.origin)
        assertEquals(AgentPermissionMode.SMART_APPROVAL, dispatched.effectivePermissionMode)
        assertFalse(dispatched.inheritsFullAccess)

        // Unified PolicyEngine also clamps FULL_ACCESS -> SMART_APPROVAL for remote origin
        val decision = ImRemoteGateway.evaluateRemotePolicy(
            toolName = "http_post",
            risk = PolicyRisk.EXTERNAL_EGRESS,
            effectClass = EffectClass.EXTERNAL_SIDE_EFFECT,
            hostMode = AgentPermissionMode.FULL_ACCESS,
            senderPeerId = "owner-1",
        )
        assertTrue("Remote IM must NOT get FULL_ACCESS Allow on external egress", decision is PolicyDecision.AskUser)
        assertFalse((decision as PolicyDecision.AskUser).allowForThisRunOption)
    }

    @Test
    fun storePersistsConfigEncryptedSecretAndArtifactRelayToggle() {
        val store = ImRemoteGatewayStore(context, A2ASecretStore(context) { testKey })
        store.setEnabled(true)
        store.setActiveChannel(ImGatewayChannel.FEISHU)
        store.setChannelEnabled(ImGatewayChannel.FEISHU, true)
        store.addAllowedSender(ImGatewayChannel.FEISHU, "ou_owner")
        store.setVerificationSecret(ImGatewayChannel.FEISHU, "super-secret-feishu-001")
        store.setArtifactRelayEnabled(true)

        val reloaded = ImRemoteGatewayStore(context, A2ASecretStore(context) { testKey })
        val snap = reloaded.snapshot()
        assertTrue(snap.enabled)
        assertEquals(ImGatewayChannel.FEISHU, snap.activeChannel)
        assertTrue(snap.isChannelEnabled(ImGatewayChannel.FEISHU))
        assertTrue(snap.isSenderAllowed(ImGatewayChannel.FEISHU, "ou_owner"))
        assertFalse(snap.isSenderAllowed(ImGatewayChannel.FEISHU, "ou_intruder"))
        assertTrue(snap.artifactRelayEnabled)
        assertTrue(snap.hasVerificationSecret(ImGatewayChannel.FEISHU))
        assertEquals("super-secret-feishu-001", reloaded.loadVerificationSecret(ImGatewayChannel.FEISHU))
        assertNull(reloaded.loadVerificationSecret(ImGatewayChannel.TELEGRAM))
    }
}
