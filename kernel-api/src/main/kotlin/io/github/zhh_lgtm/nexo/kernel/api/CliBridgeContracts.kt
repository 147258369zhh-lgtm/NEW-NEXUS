package io.github.zhh_lgtm.nexo.kernel.api

/**
 * Declarative metadata for a single `nexo <namespace> <action>` CLI bridge command.
 */
data class CliBridgeCommand(
    val namespace: String,
    val action: String,
    val summary: String,
    val effectClass: EffectClass = EffectClass.READ,
    val policyRisk: PolicyRisk = PolicyRisk.fromEffectClass(effectClass),
    val dataSensitivity: DataSensitivity = DataSensitivity.NORMAL,
) {
    init {
        require(namespace.matches(NAMESPACE_PATTERN)) {
            "CliBridgeCommand namespace must match $NAMESPACE_PATTERN: $namespace"
        }
        require(action.matches(ACTION_PATTERN)) {
            "CliBridgeCommand action must match $ACTION_PATTERN: $action"
        }
        require(summary.isNotBlank()) { "CliBridgeCommand summary must not be blank" }
    }

    val fullName: String
        get() = "$namespace.$action"

    companion object {
        val NAMESPACE_PATTERN: Regex = Regex("^[a-z][a-z0-9_-]{0,31}$")
        val ACTION_PATTERN: Regex = Regex("^[a-z][a-z0-9_-]{0,47}$")
    }
}

/**
 * Request dispatched from `/usr/local/bin/nexo` over the loopback CLI bridge to a [CliBridgeHandler].
 */
data class CliBridgeRequest(
    val namespace: String,
    val action: String,
    val args: Map<String, String> = emptyMap(),
    val positional: List<String> = emptyList(),
    val origin: PolicyOrigin = PolicyOrigin.LOCAL_USER,
    val runId: String? = null,
    val sessionKey: String? = null,
    val jsonOutput: Boolean = true,
) {
    init {
        require(namespace.matches(CliBridgeCommand.NAMESPACE_PATTERN)) {
            "CliBridgeRequest namespace is invalid: $namespace"
        }
        require(action.matches(CliBridgeCommand.ACTION_PATTERN)) {
            "CliBridgeRequest action is invalid: $action"
        }
    }

    val fullCommandName: String
        get() = "$namespace.$action"
}

/**
 * Structured response returned by a [CliBridgeHandler] and mapped to exit codes by `/usr/local/bin/nexo`.
 */
data class CliBridgeResponse(
    val ok: Boolean,
    val exitCode: Int = if (ok) EXIT_OK else EXIT_ERROR,
    val payloadJson: String = "{}",
    val errorCode: String? = null,
    val message: String = "",
    val approvalId: String? = null,
) {
    init {
        require(exitCode in 0..255) { "CliBridgeResponse exitCode must be in 0..255: $exitCode" }
        require(payloadJson.isNotBlank()) { "CliBridgeResponse payloadJson must not be blank" }
        if (ok) {
            require(exitCode == EXIT_OK) { "Successful CliBridgeResponse must use exitCode=0" }
        }
    }

    companion object {
        const val EXIT_OK: Int = 0
        const val EXIT_ERROR: Int = 1
        const val EXIT_UNAUTHORIZED: Int = 41
        const val EXIT_APPROVAL_REQUIRED: Int = 42
        const val EXIT_POLICY_DENIED: Int = 43
        const val EXIT_NOT_FOUND: Int = 44

        fun ok(
            payloadJson: String = "{}",
            message: String = "",
        ): CliBridgeResponse = CliBridgeResponse(
            ok = true,
            exitCode = EXIT_OK,
            payloadJson = payloadJson,
            message = message,
        )

        fun error(
            errorCode: String,
            message: String,
            exitCode: Int = EXIT_ERROR,
            payloadJson: String = "{}",
        ): CliBridgeResponse = CliBridgeResponse(
            ok = false,
            exitCode = exitCode,
            payloadJson = payloadJson,
            errorCode = errorCode,
            message = message,
        )

        fun waitingForApproval(
            approvalId: String,
            message: String,
            payloadJson: String = "{}",
        ): CliBridgeResponse = CliBridgeResponse(
            ok = false,
            exitCode = EXIT_APPROVAL_REQUIRED,
            payloadJson = payloadJson,
            errorCode = "WAITING_FOR_APPROVAL",
            message = message,
            approvalId = approvalId,
        )

        fun policyDenied(
            reasonCode: String,
            message: String,
            payloadJson: String = "{}",
        ): CliBridgeResponse = CliBridgeResponse(
            ok = false,
            exitCode = EXIT_POLICY_DENIED,
            payloadJson = payloadJson,
            errorCode = reasonCode.ifBlank { "POLICY_DENIED" },
            message = message,
        )
    }
}

/**
 * Dynamic namespace handler plugged into [CliBridgeRegistry] (e.g. `memory`, `browser`, `artifact`, `plugin`).
 */
interface CliBridgeHandler {
    val namespace: String

    fun commands(): List<CliBridgeCommand>

    suspend fun handle(request: CliBridgeRequest): CliBridgeResponse
}

/**
 * Registry allowing built-in host subsystems and Stage 5B plugins/skills/MCP bridges
 * to expose CLI namespaces without editing Stage 5A server code.
 */
interface CliBridgeRegistry {
    fun register(handler: CliBridgeHandler)

    fun unregister(namespace: String): Boolean

    fun listCommands(): List<CliBridgeCommand>

    fun resolve(namespace: String): CliBridgeHandler?
}
