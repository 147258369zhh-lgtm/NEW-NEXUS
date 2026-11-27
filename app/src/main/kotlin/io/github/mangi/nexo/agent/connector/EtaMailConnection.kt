package io.github.mangi.nexo.agent.connector

import android.content.Context
import com.sun.mail.iap.ProtocolException
import com.sun.mail.imap.IMAPSSLStore
import com.sun.mail.imap.protocol.IMAPProtocol
import io.github.mangi.nexo.fork.a2a.A2ASecretStore
import java.time.Instant
import java.util.Properties
import javax.mail.AuthenticationFailedException
import javax.mail.Folder
import javax.mail.MessagingException
import javax.mail.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal enum class EtaMailLogin(val label: String) { CODE("授权码"), APP_PASSWORD("应用专用密码"), PASSWORD("邮箱密码"), TOKEN("OAuth 访问令牌") }

internal class EtaMailPreset(
    val id: String,
    val name: String,
    val imap: String,
    val smtp: String,
    val smtpPort: Int = 465,
    vararg val login: EtaMailLogin,
) {
    init { require(smtpPort in setOf(465, 587) && login.isNotEmpty()) }
}

internal object EtaMailDirectory {
    private val code = EtaMailLogin.CODE
    private val password = EtaMailLogin.PASSWORD
    private val app = EtaMailLogin.APP_PASSWORD
    private val oauth = EtaMailLogin.TOKEN

    val providers = listOf(
        EtaMailPreset("qq_mail", "QQ 邮箱", "imap.qq.com", "smtp.qq.com", 465, code),
        EtaMailPreset("mail_163", "163 邮箱", "imap.163.com", "smtp.163.com", 465, code),
        EtaMailPreset("mail_126", "126 邮箱", "imap.126.com", "smtp.126.com", 465, code),
        EtaMailPreset("netease_qiye", "网易企业邮", "imap.qiye.163.com", "smtp.qiye.163.com", 465, code, password),
        EtaMailPreset("tencent_exmail", "腾讯企业邮", "imap.exmail.qq.com", "smtp.exmail.qq.com", 465, code, password),
        EtaMailPreset("aliyun_exmail", "阿里企业邮", "imap.qiye.aliyun.com", "smtp.qiye.aliyun.com", 465, code, password),
        EtaMailPreset("mail_139", "139 邮箱", "imap.139.com", "smtp.139.com", 465, code),
        EtaMailPreset("mail_189", "189 邮箱", "imap.189.cn", "smtp.189.cn", 465, code),
        EtaMailPreset("sina_mail", "新浪邮箱", "imap.sina.com", "smtp.sina.com", 465, code),
        EtaMailPreset("sohu_mail", "搜狐邮箱", "imap.sohu.com", "smtp.sohu.com", 465, code),
        EtaMailPreset("mail_21cn", "21CN 邮箱", "imap.21cn.com", "smtp.21cn.com", 465, code),
        EtaMailPreset("feishu_mail", "飞书邮箱", "imap.feishu.cn", "smtp.feishu.cn", 465, password),
        EtaMailPreset("gmail", "Gmail", "imap.gmail.com", "smtp.gmail.com", 587, app, oauth),
        EtaMailPreset("outlook_mail", "Outlook", "outlook.office365.com", "smtp.office365.com", 587, oauth),
        EtaMailPreset("yahoo_mail", "Yahoo 邮箱", "imap.mail.yahoo.com", "smtp.mail.yahoo.com", 465, app),
        EtaMailPreset("icloud_mail", "iCloud 邮箱", "imap.mail.me.com", "smtp.mail.me.com", 587, app),
        EtaMailPreset("zoho_mail", "Zoho 邮箱", "imap.zoho.com", "smtp.zoho.com", 465, app, password),
        EtaMailPreset("gmx_mail", "GMX 邮箱", "imap.gmx.com", "mail.gmx.com", 587, password),
        EtaMailPreset("fastmail", "Fastmail", "imap.fastmail.com", "smtp.fastmail.com", 465, app),
        EtaMailPreset("aol_mail", "AOL 邮箱", "imap.aol.com", "smtp.aol.com", 465, app),
    )
    fun find(id: String): EtaMailPreset? = providers.find { it.id == id }
}

internal data class EtaMailAccountStatus(val email: String, val login: EtaMailLogin, val outlookClientId: String? = null)
internal data class EtaMailCheck(val inboxCount: Int, val outgoingAuthenticated: Boolean?)

/** Credentials are encrypted locally with a Keystore-backed key. Connection checks never send mail. */
internal class EtaMailConnection(
    context: Context,
    private val secrets: A2ASecretStore = A2ASecretStore(context.applicationContext),
    private val outlook: OutlookDeviceAuthorization = OutlookDeviceAuthorization(),
    private val outlookInbox: (EtaMailPreset, String, String) -> Int = ::openOutlookInbox,
) {

    suspend fun account(preset: EtaMailPreset): EtaMailAccountStatus? = withContext(Dispatchers.IO) {
        read(preset)?.let {
            EtaMailAccountStatus(it.getString("email"), EtaMailLogin.valueOf(it.getString("login")), outlookClientId(preset, it))
        }
    }

    suspend fun save(preset: EtaMailPreset, email: String, method: EtaMailLogin, credential: String) = withContext(Dispatchers.IO) {
        require(preset.id != "outlook_mail" && EtaMailDirectory.find(preset.id) === preset)
        val address = mailboxAddress(email)
        require(method in preset.login && credential.length in 1..8_192 && credential.isNotBlank() && credential.none(Char::isISOControl))
        secrets.save(alias(preset), JSONObject().put("email", address).put("login", method.name).put("credential", credential).toString())
    }

    suspend fun beginOutlookAuthorization(preset: EtaMailPreset, email: String, clientId: String): OutlookDeviceAuthorization.Challenge {
        requireOutlook(preset)
        mailboxAddress(email)
        return outlook.begin(clientId.trim())
    }

    suspend fun finishOutlookAuthorization(preset: EtaMailPreset, email: String, challenge: OutlookDeviceAuthorization.Challenge) {
        requireOutlook(preset)
        val address = mailboxAddress(email)
        val grant = outlook.await(challenge)
        withContext(Dispatchers.IO) {
            coroutineContext.ensureActive()
            try {
                outlookInbox(preset, address, grant.accessToken)
            } catch (_: AuthenticationFailedException) {
                throw OutlookAuthorizationException(OutlookAuthorizationException.Kind.REJECTED)
            } catch (_: MessagingException) {
                throw OutlookAuthorizationException(OutlookAuthorizationException.Kind.NETWORK)
            }
            coroutineContext.ensureActive()
            saveOutlook(preset, address, grant)
        }
    }

    suspend fun disconnect(preset: EtaMailPreset) = withContext(Dispatchers.IO) { secrets.delete(alias(preset)) }

    suspend fun check(preset: EtaMailPreset): EtaMailCheck = withContext(Dispatchers.IO) {
        require(EtaMailDirectory.find(preset.id) === preset)
        val account = checkNotNull(read(preset))
        val method = EtaMailLogin.valueOf(account.getString("login"))
        check(method in preset.login)
        val session = Session.getInstance(settings(preset, method))
        val email = account.getString("email")
        val isOutlook = preset.id == "outlook_mail"
        val clientId = outlookClientId(preset, account)
        if (isOutlook && clientId == null) throw OutlookAuthorizationException(OutlookAuthorizationException.Kind.EXPIRED)
        val accessToken = account.getString("credential")
        val credential = if (clientId == null) accessToken else {
            val expiresAt = Instant.ofEpochMilli(account.getLong("expires"))
            val refresh = account.optString("refresh").takeIf { !account.isNull("refresh") && it.isNotBlank() }
            val now = Instant.now()
            when {
                refresh != null && !expiresAt.isAfter(now.plusSeconds(60)) -> {
                    val updated = withContext(NonCancellable) {
                        outlook.refresh(OutlookDeviceAuthorization.Grant(clientId, accessToken, refresh, expiresAt))
                            .also { saveOutlook(preset, email, it) }
                    }
                    updated.accessToken
                }
                expiresAt.isAfter(now) -> accessToken
                else -> throw OutlookAuthorizationException(OutlookAuthorizationException.Kind.EXPIRED)
            }
        }
        coroutineContext.ensureActive()
        val inbox = if (isOutlook) outlookInbox(preset, email, credential) else session.getStore("imaps").use {
            it.connect(preset.imap, 993, email, credential)
            it.getFolder("INBOX").messageCount
        }
        val outbound = if (isOutlook) null else runCatching {
            session.getTransport("smtp").use { transport -> transport.connect(preset.smtp, preset.smtpPort, email, credential) }
        }.isSuccess
        EtaMailCheck(inbox, outbound)
    }

    private fun requireOutlook(preset: EtaMailPreset) {
        require(preset.id == "outlook_mail" && EtaMailDirectory.find(preset.id) === preset)
    }

    private fun outlookClientId(preset: EtaMailPreset, account: JSONObject): String? =
        if (preset.id != "outlook_mail" || account.isNull("client_id")) null else account.getString("client_id")

    private fun saveOutlook(preset: EtaMailPreset, email: String, grant: OutlookDeviceAuthorization.Grant) {
        secrets.save(alias(preset), JSONObject().put("email", email).put("login", EtaMailLogin.TOKEN.name)
            .put("client_id", grant.clientId).put("credential", grant.accessToken)
            .put("expires", grant.expiresAt.toEpochMilli()).put("refresh", grant.refreshToken).toString())
    }

    private fun mailboxAddress(email: String): String = email.trim().also { address ->
        require(address.length in 3..254 && address.count { it == '@' } == 1 && address.first() != '@' && address.last() != '@' &&
            address.none { it.isWhitespace() || it.isISOControl() })
    }

    private fun read(preset: EtaMailPreset) = secrets.load(alias(preset))?.let(::JSONObject)
    private fun alias(preset: EtaMailPreset) = "eta-mail.${preset.id}"

    companion object {
        internal fun settings(preset: EtaMailPreset, method: EtaMailLogin): Properties = Properties().apply {
            for (protocol in listOf("imaps", "smtp")) {
                setProperty("mail.$protocol.connectiontimeout", "12000")
                setProperty("mail.$protocol.timeout", "12000")
                setProperty("mail.$protocol.writetimeout", "12000")
                setProperty("mail.$protocol.ssl.checkserveridentity", "true")
                if (method == EtaMailLogin.TOKEN) setProperty("mail.$protocol.auth.mechanisms", "XOAUTH2")
            }
            setProperty("mail.imaps.ssl.enable", "true")
            setProperty("mail.smtp.auth", "true")
            setProperty("mail.smtp.ssl.enable", (preset.smtpPort == 465).toString())
            setProperty("mail.smtp.starttls.enable", (preset.smtpPort == 587).toString())
            setProperty("mail.smtp.starttls.required", (preset.smtpPort == 587).toString())
            setProperty("mail.debug", "false")
            setProperty("mail.debug.auth", "false")
        }
    }
}

private fun openOutlookInbox(preset: EtaMailPreset, email: String, token: String): Int =
    OutlookImapsStore(Session.getInstance(EtaMailConnection.settings(preset, EtaMailLogin.TOKEN))).use { store ->
        store.connect(preset.imap, 993, email, token)
        val inbox = store.getFolder("INBOX")
        inbox.open(Folder.READ_ONLY)
        try { inbox.messageCount } finally { inbox.close(false) }
    }

/** JavaMail can fall back to IMAP LOGIN if the requested mechanism isn't advertised. */
private class OutlookImapsStore(session: Session) : IMAPSSLStore(session, null) {
    override fun preLogin(protocol: IMAPProtocol) {
        if (!protocol.hasCapability("AUTH=XOAUTH2")) throw ProtocolException("Outlook requires XOAUTH2")
    }
}