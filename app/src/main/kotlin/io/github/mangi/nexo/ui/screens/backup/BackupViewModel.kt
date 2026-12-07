package io.github.mangi.nexo.ui.screens.backup

import android.content.Context
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.mangi.nexo.application.backup.SwitchPhoneBackupScanner
import io.github.mangi.nexo.data.repository.NexoBackupOptions
import io.github.mangi.nexo.data.repository.NexoBackupProgress
import io.github.mangi.nexo.data.repository.NexoBackupSummary
import io.github.zhh_lgtm.nexo.kernel.api.BackupScanReport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal enum class BackupOperation { EXPORT, INSPECT, IMPORT }

internal class BackupViewModel : ViewModel() {
    val optionsState = mutableStateOf(NexoBackupOptions())
    val exportDialogState = mutableStateOf(false)
    val importUriState = mutableStateOf<android.net.Uri?>(null)
    val importDialogState = mutableStateOf(false)
    val previewState = mutableStateOf<NexoBackupSummary?>(null)
    val importSha256State = mutableStateOf<String?>(null)
    val passwordState = mutableStateOf("")
    val destinationPasswordState = mutableStateOf<String?>(null)
    val selectedOptionsState = mutableStateOf(NexoBackupOptions())
    var operation by mutableStateOf<BackupOperation?>(null); private set
    var progress by mutableStateOf<NexoBackupProgress?>(null); private set
    var status by mutableStateOf<String?>(null)
    var pendingRestart by mutableStateOf(false)
    var scanReport by mutableStateOf<BackupScanReport?>(null); private set
    var scanning by mutableStateOf(false); private set
    var scanError by mutableStateOf<String?>(null); private set
    private var job: Job? = null
    private var scanJob: Job? = null
    private var generation = 0L

    fun cancel() { job?.cancel() }

    fun scan(context: Context, includeNotepad: Boolean = true) {
        scanJob?.cancel()
        val appContext = context.applicationContext
        scanning = true
        scanError = null
        scanJob = viewModelScope.launch {
            try {
                scanReport = SwitchPhoneBackupScanner.scan(appContext, includeNotepad = includeNotepad)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                scanError = failure.message ?: "扫描失败，请重试"
            } finally {
                scanning = false
            }
        }
    }

    fun start(kind: BackupOperation, block: suspend ((NexoBackupProgress) -> Unit) -> String) {
        if (operation != null) return
        operation = kind
        val current = ++generation
        progress = NexoBackupProgress(if (kind == BackupOperation.EXPORT) "checking_runtime" else "verify_file")
        status = null
        job = viewModelScope.launch {
            try {
                status = block { value -> viewModelScope.launch { if (generation == current && operation != null) progress = value } }
            } catch (cancelled: CancellationException) {
                status = "操作已取消"
                throw cancelled
            } catch (failure: Exception) {
                status = "操作未完成 · ${failure.message ?: "请重试"}"
            } finally {
                operation = null
                generation++
                progress = null
                job = null
            }
        }
    }
}
