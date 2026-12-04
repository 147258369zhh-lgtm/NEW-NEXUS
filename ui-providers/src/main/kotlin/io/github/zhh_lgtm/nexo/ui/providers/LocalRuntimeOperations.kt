package io.github.zhh_lgtm.nexo.ui.providers

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Commands issued by the local model page; the host owns all native, network and storage effects. */
class LocalRuntimeOperations<R>(private val scope: CoroutineScope, private val host: Host<R>) {
    enum class Route { KEYWORD, SPEAKER, VECTOR, SPEECH, UNSUPPORTED_SPEECH, EXTERNAL, TEXT }
    sealed interface Notice {
        data object Stopped : Notice
        data object UnsupportedSpeech : Notice
        data class Attached(val label: String) : Notice
        data class Started(val name: String) : Notice
        data class Registered(val name: String) : Notice
        data class SpeechReady(val name: String, val backend: String?) : Notice
        data class VectorReady(val dimension: Int, val elapsedMs: Long, val backend: String) : Notice
        data class Failed(val operation: Operation, val name: String, val detail: String) : Notice
    }
    enum class Operation { START_TEXT, START_SPEECH, START_VECTOR, ATTACH, REGISTER, STOP }

    interface Host<R> {
        fun id(record: R): String
        fun name(record: R): String
        fun route(record: R): Route
        fun canRegister(record: R): Boolean
        fun selectSpeechRecognitionModel(record: R, keyword: Boolean)
        suspend fun startText(record: R, automatic: Boolean)
        suspend fun startSpeech(record: R): String?
        suspend fun startVector(record: R)
        suspend fun probeVector(record: R): Notice.VectorReady
        suspend fun register(record: R)
        suspend fun stop(record: R)
        suspend fun attach(record: R): String
        suspend fun refresh()
    }

    var busy by mutableStateOf(false)
        private set
    var attachingId by mutableStateOf<String?>(null)
        private set

    fun start(record: R, automatic: Boolean, select: (String) -> Unit, report: (Notice) -> String,
        openSpeechRecognition: () -> Unit, openBinding: (String) -> Unit) {
        if (busy) return
        when (val route = host.route(record)) {
            Route.KEYWORD, Route.SPEAKER -> {
                host.selectSpeechRecognitionModel(record, route == Route.KEYWORD)
                openSpeechRecognition()
            }
            Route.UNSUPPORTED_SPEECH -> report(Notice.UnsupportedSpeech)
            Route.EXTERNAL -> attach(record, report) { message, ok -> if (!ok) openBinding(message) }
            Route.VECTOR, Route.SPEECH, Route.TEXT -> {
                busy = true
                select(host.id(record))
                scope.launch {
                    try {
                        when (route) {
                            Route.VECTOR -> { host.startVector(record); report(host.probeVector(record)) }
                            Route.SPEECH -> {
                                val backend = host.startSpeech(record)
                                report(Notice.SpeechReady(host.name(record), backend))
                            }
                            else -> { host.startText(record, automatic); report(Notice.Started(host.name(record))); host.refresh() }
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        val operation = when (route) {
                            Route.VECTOR -> Operation.START_VECTOR
                            Route.SPEECH -> Operation.START_SPEECH
                            else -> Operation.START_TEXT
                        }
                        report(failure(record, operation, e))
                    } finally { busy = false }
                }
            }
        }
    }

    fun stop(record: R, report: (Notice) -> String) {
        if (busy) return
        busy = true
        scope.launch {
            try { host.stop(record); report(Notice.Stopped) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { report(failure(record, Operation.STOP, e)) }
            finally { busy = false }
        }
    }

    fun attach(record: R, report: (Notice) -> String, onFinished: (String, Boolean) -> Unit) {
        if (attachingId != null) return
        attachingId = host.id(record)
        scope.launch {
            try {
                val label = host.attach(record)
                onFinished(report(Notice.Attached(label)), true)
                host.refresh()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { onFinished(report(failure(record, Operation.ATTACH, e)), false) }
            finally { attachingId = null }
        }
    }

    /** Import/download may register the model without loading it or taking the launch slot. */
    fun register(record: R, select: (String) -> Unit, report: (Notice) -> String) {
        if (!host.canRegister(record)) return
        select(host.id(record))
        scope.launch {
            try { host.register(record); report(Notice.Registered(host.name(record))); host.refresh() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { report(failure(record, Operation.REGISTER, e)) }
        }
    }

    private fun failure(record: R, operation: Operation, error: Exception) =
        Notice.Failed(operation, host.name(record), error.message ?: error.javaClass.simpleName)
}
