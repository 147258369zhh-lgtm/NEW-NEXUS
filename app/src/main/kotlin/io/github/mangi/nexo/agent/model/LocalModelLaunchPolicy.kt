package io.github.mangi.nexo.agent.model

import io.github.mangi.nexo.data.repository.LocalModelFormat
import io.github.mangi.nexo.data.repository.LocalModelRuntimeSettings

internal fun LocalModelFormat.supportsBuiltInRuntime(): Boolean =
    this == LocalModelFormat.LITERT_LM ||
        this == LocalModelFormat.GGUF ||
        this == LocalModelFormat.MNN

internal enum class LocalModelLaunchDecision {
    NONE,
    REGISTER_ONLY,
    START,
}

/**
 * Decides what a finished download or import should do with a local artifact. Loading the model
 * requires either an explicit "download and start" action or the user's auto-connect and
 * auto-start settings; attaching without starting only adds the model to the picker.
 */
internal fun localModelLaunchDecision(
    startAfterDownload: Boolean,
    format: LocalModelFormat?,
    settings: LocalModelRuntimeSettings?,
    supportsChat: Boolean = true,
): LocalModelLaunchDecision {
    if (format == null || !format.supportsBuiltInRuntime() || settings == null || !supportsChat) {
        return LocalModelLaunchDecision.NONE
    }
    if (startAfterDownload) return LocalModelLaunchDecision.START
    if (!settings.autoConnect) return LocalModelLaunchDecision.NONE
    return if (settings.autoStart) {
        LocalModelLaunchDecision.START
    } else {
        LocalModelLaunchDecision.REGISTER_ONLY
    }
}
