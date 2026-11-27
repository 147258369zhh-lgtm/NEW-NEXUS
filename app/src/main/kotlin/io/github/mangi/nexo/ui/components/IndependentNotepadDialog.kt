@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.github.mangi.nexo.ui.components

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.mangi.nexo.agent.runtime.AgentRunController
import io.github.mangi.nexo.agent.workflow.*
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private enum class NotebookStage { HOME, EDITOR, RECORDING, AI_HUB, AUTOMATION }

/**
 * 完全独立的全局个人记事本与灵感中枢：
 * 不与任何单个对话会话绑定；支持文字、语音速记、图片与文件存储，
 * 并内置 AI 智能提取中枢，一键将笔记沉淀至「对应记忆 / 定时任务 / 到点提醒」。
 */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun IndependentNotepadDialog(
    context: Context,
    onDismiss: () -> Unit,
    currentConversationId: String? = null,
    onReference: (String) -> Unit = {},
    showRecording: Boolean = false,
    onRecordingShown: () -> Unit = {},
) {
    val model: NotebookEditorState = viewModel(key = "independent-notebook-v2")
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current
    var menu by remember { mutableStateOf(false) }
    var foldersMenu by remember { mutableStateOf(false) }
    var newFolder by remember { mutableStateOf(false) }
    var folderName by remember { mutableStateOf("") }
    var folder by rememberSaveable { mutableStateOf("all") }
    var query by rememberSaveable { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf(query) }
    LaunchedEffect(query) { delay(180); searchQuery = query }
    var limit by remember(folder, query) { mutableIntStateOf(60) }
    var singleColumn by rememberSaveable { mutableStateOf(false) }
    var selection by remember { mutableStateOf(emptySet<String>()) }
    var move by remember { mutableStateOf(false) }
    var confirmPurge by remember { mutableStateOf(false) }
    var versions by remember { mutableStateOf<List<NotebookVersionSummary>?>(null) }
    var preview by rememberSaveable { mutableStateOf(false) }
    var formatMenu by remember { mutableStateOf(false) }
    var attachmentMenu by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var audioBusy by remember { mutableStateOf(false) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf<String?>(null) }
    val recording by NotebookRecording.state.collectAsState()
    var recordingPage by rememberSaveable { mutableStateOf(recording.active) }
    LaunchedEffect(showRecording) {
        if (showRecording) {
            if (NotebookRecording.state.value.active) recordingPage = true
            onRecordingShown()
        }
    }
    var confirmDiscard by remember { mutableStateOf(false) }
    var recordingExisting by rememberSaveable { mutableStateOf(false) }
    var aiPage by rememberSaveable { mutableStateOf(false) }
    var automationPage by rememberSaveable { mutableStateOf(false) }
    val appContext = context.applicationContext
    var autoSettings by remember(appContext) { mutableStateOf(NotebookAutoSettings()) }
    var savingAutomation by remember { mutableStateOf(false) }
    LaunchedEffect(automationPage) {
        if (automationPage) autoSettings = withContext(Dispatchers.IO) { NotebookAutomation.read(appContext) }
    }
    var aiAction by remember { mutableStateOf(NotebookHomeAiAction.SUMMARY) }
    var aiResult by remember { mutableStateOf<NotebookAiResult?>(null) }
    var structuredExtraction by remember { mutableStateOf<NotebookStructuredExtraction?>(null) }
    var committedExtractIds by remember { mutableStateOf(emptySet<String>()) }
    var aiBusy by remember { mutableStateOf(false) }
    var aiJob by remember { mutableStateOf<Job?>(null) }
    var aiController by remember { mutableStateOf<AgentRunController?>(null) }
    var question by rememberSaveable { mutableStateOf("") }
    var aiChoosing by remember { mutableStateOf(false) }
    var aiLimit by remember { mutableIntStateOf(60) }
    val folders by remember(model.ready) {
        if (model.ready) model.repository.folders() else flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val notes by remember(model.ready, folder, searchQuery, limit) {
        if (model.ready) model.repository.summaries(folder, searchQuery, limit) else flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val aiNotes by remember(model.ready, aiPage, aiChoosing, aiLimit) {
        if (model.ready && aiPage && aiChoosing) model.repository.summaries("all", "", aiLimit) else flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val camera = remember(context.applicationContext) { NotebookCameraCapture(context) }
    var cameraName by rememberSaveable { mutableStateOf<String?>(null) }
    var cameraOwner by rememberSaveable { mutableStateOf<String?>(null) }
    var cameraFolder by rememberSaveable { mutableStateOf<String?>(null) }
    var pickerOwner by rememberSaveable { mutableStateOf<String?>(null) }
    var pickerFolder by rememberSaveable { mutableStateOf<String?>(null) }
    var imageOwner by rememberSaveable { mutableStateOf<String?>(null) }
    var imageFolder by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(model.ready) {
        if (!model.ready || NotebookRecording.state.value.active) return@LaunchedEffect
        try {
            if (model.repository.recoverRecordings() > 0) {
                model.editor?.id?.let { model.refreshRecording(it) }
                notice = "已恢复中断的录音"
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
        }
    }

    fun action(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                model.error = e.message ?: "操作未完成，请重试"
            }
        }
    }

    fun stopAudio() {
        player?.release()
        player = null
        playing = null
    }

    fun cancelAi() {
        aiController?.cancel()
        aiJob?.cancel()
        aiController = null
        aiBusy = false
    }

    fun back() {
        if (recordingPage) { recordingPage = false; return }
        if (automationPage) { automationPage = false; return }
        if (aiPage) { cancelAi(); aiPage = false; aiChoosing = false; return }
        if (selection.isNotEmpty()) { selection = emptySet(); return }
        stopAudio()
        action { if (model.editor != null) { model.home(); preview = false } else if (model.flush()) onDismiss() }
    }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                model.saveInBackground()
                stopAudio()
            }
        }
        lifecycle.lifecycle.addObserver(observer)
        onDispose {
            lifecycle.lifecycle.removeObserver(observer)
            model.saveInBackground()
            aiController?.cancel()
            aiJob?.cancel()
            player?.release()
        }
    }

    LaunchedEffect(recording.phase, recording.sessionId, model.ready) {
        if (!model.ready) return@LaunchedEffect
        if (recording.phase == NotebookRecordingPhase.SAVED) {
            val id = recording.noteId
            if (id != null) model.refreshRecording(id)
            if (recordingPage && id != null) {
                model.open(id)
                preview = false
            } else {
                notice = "语音笔记已保存"
            }
            recording.message?.let { notice = it }
            recordingPage = false
            NotebookRecording.acknowledge(recording.sessionId)
        } else if (recording.phase == NotebookRecordingPhase.ERROR) {
            model.error = recording.message
            recordingPage = false
            NotebookRecording.acknowledge(recording.sessionId)
        } else if (recording.phase == NotebookRecordingPhase.IDLE && recordingPage) {
            recordingPage = false
            recording.message?.let { notice = it }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val owner = pickerOwner
        val targetFolder = pickerFolder
        pickerOwner = null
        pickerFolder = null
        if (uri != null && owner != null) action { model.importAttachment(owner, targetFolder, uri, "附件") }
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val owner = imageOwner
        val targetFolder = imageFolder
        imageOwner = null
        imageFolder = null
        if (uri != null && owner != null) action { model.importAttachment(owner, targetFolder, uri, "图片") }
    }

    fun launchPicker(image: Boolean) {
        val entry = model.editor ?: return
        action {
            if (!model.flush()) return@action
            val target = model.editor ?: return@action
            if (target.id != entry.id && target.source != "conflict:${entry.id}:${entry.revision}") return@action
            if (image) {
                imageOwner = target.id
                imageFolder = target.folderId
                imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            } else {
                pickerOwner = target.id
                pickerFolder = target.folderId
                picker.launch(arrayOf("*/*"))
            }
        }
    }

    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { accepted ->
        val name = cameraName
        val owner = cameraOwner
        val targetFolder = cameraFolder
        cameraName = null
        cameraOwner = null
        cameraFolder = null
        if (name != null) action {
            val valid = withContext(Dispatchers.IO) { camera.completed(name, accepted) }
            if (valid && owner != null) {
                model.importAttachment(owner, targetFolder, camera.uri(name), "图片")
                withContext(NonCancellable + Dispatchers.IO) { camera.delete(name) }
            } else if (accepted) {
                model.error = "没有获得照片，请重新拍摄"
            }
        }
    }

    fun launchCamera() {
        val entry = model.editor ?: return
        action {
            if (!model.flush()) return@action
            val target = model.editor ?: return@action
            if (target.id != entry.id && target.source != "conflict:${entry.id}:${entry.revision}") return@action
            val name = withContext(Dispatchers.IO) { camera.prepare() }
            cameraName = name
            cameraOwner = target.id
            cameraFolder = target.folderId
            try {
                takePicture.launch(camera.uri(name))
            } catch (error: Exception) {
                cameraName = null
                cameraOwner = null
                cameraFolder = null
                withContext(Dispatchers.IO) { camera.delete(name) }
                throw IllegalStateException("无法打开相机，请检查是否安装了相机应用", error)
            }
        }
    }

    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else model.error = "需要相机权限才能拍照"
    }

    fun photograph() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) launchCamera()
        else cameraPermission.launch(Manifest.permission.CAMERA)
    }

    fun beginRecording() {
        action {
            stopAudio()
            if (recording.active) { recordingPage = true; return@action }
            if (!model.flush()) return@action
            val target = if (recordingExisting) model.editor?.id else null
            val targetFolder = if (recordingExisting) model.editor?.folderId else folder.takeUnless { it in setOf("all", "unfiled", "trash") }
            NotebookRecording.start(context, target, targetFolder)
            recordingPage = true
        }
    }

    val microphonePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) beginRecording() else model.error = "需要麦克风权限才能录音"
    }

    fun record(existing: Boolean) {
        recordingExisting = existing
        if (recording.active) { recordingPage = true; return }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) beginRecording()
        else microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    fun openAttachment(name: String) {
        if (name.endsWith(".wav")) {
            if (playing == name) { stopAudio(); return }
            stopAudio()
            runCatching {
                val next = MediaPlayer()
                player = next
                playing = name
                next.setDataSource(model.repository.attachment(name).absolutePath)
                next.setOnPreparedListener { it.start() }
                next.setOnCompletionListener { stopAudio() }
                next.setOnErrorListener { _, _, _ -> stopAudio(); model.error = "录音无法播放"; true }
                next.prepareAsync()
            }.onFailure {
                stopAudio()
                model.error = "无法播放录音"
            }
        } else runCatching {
            val file = model.repository.attachment(name)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream"
            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }.onFailure { model.error = "没有可打开此附件的应用" }
    }

    fun generate(type: NotebookHomeAiAction) {
        if (aiBusy) return
        aiAction = type
        aiResult = null
        aiBusy = true
        val chosen = selection.toSet()
        val prompt = question
        val controller = AgentRunController()
        aiController = controller
        aiJob = scope.launch {
            try {
                aiResult = model.ai.generateHome(type, chosen, prompt, controller)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                model.error = e.message ?: "AI 处理失败，原笔记未修改"
            } finally {
                controller.cancel()
                aiController = null
                aiBusy = false
            }
        }
    }

    fun runStructuredExtraction(explicitIds: Set<String> = selection) {
        if (aiBusy) return
        aiResult = null
        structuredExtraction = null
        committedExtractIds = emptySet()
        aiBusy = true
        val chosen = explicitIds.toSet()
        val hint = question
        val controller = AgentRunController()
        aiController = controller
        aiJob = scope.launch {
            try {
                structuredExtraction = model.ai.extractStructured(chosen, hint, controller)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                model.error = e.message ?: "智能提取失败，请检查模型配置后重试"
            } finally {
                controller.cancel()
                aiController = null
                aiBusy = false
            }
        }
    }

    val currentStage = when {
        recordingPage -> NotebookStage.RECORDING
        automationPage -> NotebookStage.AUTOMATION
        aiPage -> NotebookStage.AI_HUB
        model.editor != null -> NotebookStage.EDITOR
        else -> NotebookStage.HOME
    }

    Dialog(
        onDismissRequest = ::back,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        ApplyDialogWindowGlassBlur()
        NexoGlassWindowHost(inDialogWindow = true) {
            val tokens = LocalNexoDesignTokens.current
            val useAtmosphere = tokens.skin.isGlass || tokens.atmosphereIntensity > 0.02f
            Column(
                Modifier
                    .fillMaxSize()
                    .then(if (useAtmosphere) Modifier.nexoPageAtmosphere() else Modifier.background(MiuixTheme.colorScheme.background))
                    .statusBarsPadding()
                    .imePadding()
                    .navigationBarsPadding(),
            ) {
                AnimatedContent(
                    targetState = currentStage,
                    transitionSpec = {
                        (fadeIn(tween(180)) + scaleIn(NexoMotion.fluidSpring(), initialScale = 0.96f))
                            .togetherWith(fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.97f))
                    },
                    modifier = Modifier.fillMaxSize(),
                    label = "notebook-stage-transition",
                ) { stage ->
                    Column(Modifier.fillMaxSize()) {
                        when (stage) {
                            NotebookStage.RECORDING -> NotebookRecordingPage(
                                state = recording,
                                onBack = ::back,
                                onPause = {
                                    NotebookRecording.request(
                                        recording.sessionId,
                                        if (recording.phase == NotebookRecordingPhase.PAUSED) NotebookCaptureCommand.RECORD else NotebookCaptureCommand.PAUSE,
                                    )
                                },
                                onFinish = { NotebookRecording.request(recording.sessionId, NotebookCaptureCommand.FINISH) },
                                onDiscard = { confirmDiscard = true },
                            )

                            NotebookStage.AUTOMATION -> NotebookAutomationPage(
                                settings = autoSettings,
                                busy = savingAutomation,
                                onBack = ::back,
                            ) { value ->
                                if (!savingAutomation) {
                                    savingAutomation = true
                                    action {
                                        try {
                                            autoSettings = NotebookAutomation.update(appContext, value)
                                        } finally {
                                            savingAutomation = false
                                        }
                                    }
                                }
                            }

                            NotebookStage.AI_HUB -> NotebookHomeAiPage(
                                question = question,
                                onQuestion = { question = it },
                                selectedCount = selection.size,
                                choosing = aiChoosing,
                                onChoosePage = { aiChoosing = !aiChoosing },
                                notes = aiNotes,
                                selected = selection,
                                onChoose = { id -> selection = if (id in selection) selection - id else selection + id },
                                onMore = { aiLimit += 60 },
                                hasMore = aiNotes.size >= aiLimit,
                                result = aiResult,
                                busy = aiBusy,
                                onAction = ::generate,
                                onCancel = ::cancelAi,
                                onBack = ::back,
                                onSource = { id -> action { aiPage = false; model.open(id); preview = true } },
                                onSave = { result ->
                                    action {
                                        val saved = model.saveAiDraft(result, "${aiAction.label} · 笔记草稿")
                                        aiPage = false
                                        aiResult = null
                                        selection = emptySet()
                                        model.open(saved.id)
                                        preview = false
                                    }
                                },
                                extraction = structuredExtraction,
                                committedIds = committedExtractIds,
                                onExtractStructured = { runStructuredExtraction(selection) },
                                onCommitMemory = { mem ->
                                    action {
                                        NotebookExtractionDispatcher.commitMemory(context, mem)
                                        committedExtractIds = committedExtractIds + mem.id
                                        Toast.makeText(context, "已存入全局记忆库（${mem.layerLabel}）", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onCommitTask = { task ->
                                    action {
                                        NotebookExtractionDispatcher.commitScheduledTask(context, task)
                                        committedExtractIds = committedExtractIds + task.id
                                        Toast.makeText(context, "已创建定时任务：${task.title}", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onUpdateTaskTime = { taskId, hour, minute ->
                                    structuredExtraction = structuredExtraction?.let { hub ->
                                        hub.copy(
                                            tasks = hub.tasks.map {
                                                if (it.id == taskId) it.copy(hour = hour, minute = minute) else it
                                            },
                                        )
                                    }
                                },
                                onCommitReminder = { rem ->
                                    action {
                                        NotebookExtractionDispatcher.commitReminder(context, rem)
                                        committedExtractIds = committedExtractIds + rem.id
                                        Toast.makeText(context, "已设置提醒：${rem.formattedDueTime()}", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onUpdateReminderDue = { remId, dueMs ->
                                    structuredExtraction = structuredExtraction?.let { hub ->
                                        hub.copy(
                                            reminders = hub.reminders.map {
                                                if (it.id == remId) it.copy(dueAtEpochMs = dueMs) else it
                                            },
                                        )
                                    }
                                },
                            )

                            NotebookStage.HOME -> {
                                val colors = MiuixTheme.colorScheme
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = NotebookHeaderHeight)
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    NotebookIcon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", ::back)
                                    Row(
                                        modifier = Modifier.weight(1f).padding(start = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    ) {
                                        Text(
                                            text = if (selection.isEmpty()) "记事本" else "已选 ${selection.size} 篇",
                                            style = MiuixTheme.textStyles.title2.copy(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (selection.isEmpty() && notes.isNotEmpty()) {
                                            Text(
                                                text = "${notes.size}",
                                                style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                                                color = colors.primary,
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(colors.primary.copy(alpha = 0.12f))
                                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                    NotebookIcon(Icons.Rounded.FolderOpen, "文件夹", { foldersMenu = true })
                                    if (folder != "trash") {
                                        NotebookIcon(
                                            icon = Icons.Rounded.AutoAwesome,
                                            label = "AI 提取",
                                            onClick = {
                                                aiPage = true
                                                aiResult = null
                                                if (notes.isNotEmpty() && structuredExtraction == null) {
                                                    runStructuredExtraction(emptySet())
                                                }
                                            },
                                            highlighted = true,
                                        )
                                    }
                                    NotebookIcon(Icons.Rounded.MoreHoriz, "更多", { menu = true })
                                }

                                if (!model.ready) {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Text(if (model.error == null) "正在读取笔记…" else "笔记暂未载入，原数据已保留")
                                    }
                                } else {
                                    NotebookSearch(query) { query = it }
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState())
                                            .padding(horizontal = 18.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        NotebookFilter("全部", folder == "all") { folder = "all"; selection = emptySet() }
                                        NotebookFilter("未分类", folder == "unfiled") { folder = "unfiled"; selection = emptySet() }
                                        folders.forEach { item ->
                                            NotebookFilter(item.name, folder == item.id) { folder = item.id; selection = emptySet() }
                                        }
                                        if (folder == "trash") {
                                            NotebookFilter("最近删除", true) {}
                                        }
                                    }
                                    Row(
                                        Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = when {
                                                folder == "trash" -> "删除后保留 30 天"
                                                query.isNotBlank() -> "搜索结果"
                                                else -> "最近记录"
                                            },
                                            modifier = Modifier.weight(1f),
                                            style = MiuixTheme.textStyles.footnote2,
                                            color = colors.onSurfaceVariantSummary,
                                        )
                                        if (selection.isNotEmpty()) {
                                            NotebookTextAction("取消选择", icon = Icons.Rounded.Close) { selection = emptySet() }
                                        }
                                    }

                                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                                        val columns = if (singleColumn || maxWidth < 350.dp || LocalDensity.current.fontScale > 1.2f) 1 else 2
                                        if (notes.isEmpty()) {
                                            NotebookEmptyState(query, folder, Modifier.align(Alignment.Center))
                                        }
                                        LazyVerticalStaggeredGrid(
                                            columns = StaggeredGridCells.Fixed(columns),
                                            modifier = Modifier.fillMaxSize(),
                                            contentPadding = PaddingValues(
                                                start = 18.dp,
                                                top = 8.dp,
                                                end = 18.dp,
                                                bottom = if (LocalDensity.current.fontScale > 1.3f) 176.dp else 112.dp,
                                            ),
                                            horizontalArrangement = Arrangement.spacedBy(11.dp),
                                            verticalItemSpacing = 11.dp,
                                        ) {
                                            items(notes, key = { it.id }) { note ->
                                                NotebookCard(
                                                    note = note,
                                                    selected = note.id in selection,
                                                    repository = model.repository,
                                                    onClick = {
                                                        if (selection.isNotEmpty() || folder == "trash") {
                                                            selection = if (note.id in selection) selection - note.id else selection + note.id
                                                        } else {
                                                            action { model.open(note.id); preview = false }
                                                        }
                                                    },
                                                    onLongClick = { selection = selection + note.id },
                                                    allowPlayback = selection.isEmpty() && folder != "trash",
                                                    playing = playing,
                                                    onPlay = ::openAttachment,
                                                )
                                            }
                                            if (notes.size >= limit) {
                                                item(span = StaggeredGridItemSpan.FullLine) {
                                                    NotebookTextAction("加载更多", Modifier.fillMaxWidth()) { limit += 60 }
                                                }
                                            }
                                        }

                                        if (selection.isEmpty() && folder != "trash") {
                                            NotebookFloatingActionDock(
                                                recordingActive = recording.active,
                                                level = { NotebookRecording.state.value.level },
                                                onRecord = { record(false) },
                                                onCompose = {
                                                    model.newNote(folder.takeUnless { it in setOf("all", "unfiled", "trash") })
                                                    preview = false
                                                },
                                                modifier = Modifier
                                                    .align(Alignment.BottomCenter)
                                                    .padding(bottom = 16.dp),
                                            )
                                        }
                                    }

                                    if (selection.isNotEmpty()) {
                                        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                                            FlowRow(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .nexoGlassSurface(cornerRadius = 22.dp, elevated = true, shadowElevation = 4.dp)
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                if (folder == "trash") {
                                                    NotebookTextAction("恢复", icon = Icons.Rounded.RestoreFromTrash) {
                                                        action { model.repository.mutate(selection, "restore"); selection = emptySet() }
                                                    }
                                                    NotebookTextAction("永久删除", icon = Icons.Rounded.DeleteForever, destructive = true) {
                                                        confirmPurge = true
                                                    }
                                                } else {
                                                    NotebookTextAction("AI 提取", icon = Icons.Rounded.AutoAwesome) {
                                                        aiPage = true
                                                        runStructuredExtraction(selection)
                                                    }
                                                    NotebookTextAction("置顶", icon = Icons.Rounded.PushPin) {
                                                        action { model.repository.mutate(selection, "pin"); selection = emptySet() }
                                                    }
                                                    NotebookTextAction("移动", icon = Icons.AutoMirrored.Rounded.DriveFileMove) {
                                                        move = true
                                                    }
                                                    NotebookTextAction("删除", icon = Icons.Rounded.DeleteOutline, destructive = true) {
                                                        action { model.repository.mutate(selection, "trash"); selection = emptySet() }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            NotebookStage.EDITOR -> {
                                val entry = model.editor
                                if (entry != null) {
                                    val colors = MiuixTheme.colorScheme
                                    val saveFailed = model.saveStatus.startsWith("保存失败")
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = NotebookHeaderHeight)
                                            .padding(horizontal = 16.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        NotebookIcon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", ::back)
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable { action { model.flush() } }
                                                .padding(start = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(6.5.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (saveFailed) colors.error else Color(0xFF10B981),
                                                    ),
                                            )
                                            Text(
                                                text = model.saveStatus,
                                                style = MiuixTheme.textStyles.footnote2,
                                                color = if (saveFailed) colors.error else colors.onSurfaceVariantSummary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        NotebookPill(
                                            label = "完成",
                                            icon = Icons.Rounded.Check,
                                            onClick = { action { if (model.home()) preview = false } },
                                            enabled = !model.closing,
                                            primary = true,
                                        )
                                        NotebookIcon(Icons.Rounded.MoreHoriz, "更多", { menu = true })
                                    }

                                    if (recording.active) {
                                        NotebookTextAction(
                                            label = "返回正在进行的录音",
                                            modifier = Modifier.padding(horizontal = 20.dp),
                                            icon = Icons.Rounded.Mic,
                                        ) { recordingPage = true }
                                    }

                                    NotebookEditor(
                                        entry = entry,
                                        model = model,
                                        preview = preview,
                                        folder = folders.firstOrNull { it.id == entry.folderId }?.name ?: "未分类",
                                        onOpenNote = { id -> action { model.open(id); preview = true } },
                                        onOpenAttachment = ::openAttachment,
                                        onRemoveAttachment = { name ->
                                            model.change(
                                                entry.withEditorChanges(
                                                    entry.text.replace(Regex("!?\\[[^]]*]\\(notepad:${Regex.escape(name)}\\)"), ""),
                                                    entry.attachments - name,
                                                ),
                                            )
                                        },
                                        playing = playing,
                                        audioBusy = audioBusy,
                                        onTranscribe = { name ->
                                            action {
                                                audioBusy = true
                                                try {
                                                    val result = entry.transcripts[name] ?: model.ai.transcribe(name)
                                                    model.editor?.takeIf { it.id == entry.id && name in it.attachments }?.let { current ->
                                                        val next = if (name in current.transcriptsInText) current.text else current.text + "\n" + result
                                                        model.change(
                                                            current.copy(
                                                                text = next,
                                                                transcripts = current.transcripts + (name to result),
                                                                transcriptsInText = current.transcriptsInText + name,
                                                            ),
                                                        )
                                                        model.flush()
                                                    }
                                                } finally {
                                                    audioBusy = false
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                        onExtractCurrentNote = {
                                            action {
                                                if (model.flush()) {
                                                    selection = setOf(entry.id)
                                                    aiPage = true
                                                    runStructuredExtraction(setOf(entry.id))
                                                }
                                            }
                                        },
                                    )
                                    NotebookEditorToolbar(
                                        onFormat = { formatMenu = true },
                                        onTodo = { model.format("\n- [ ] "); preview = false },
                                        onImage = { launchPicker(true) },
                                        onCamera = ::photograph,
                                        onAttachment = { attachmentMenu = true },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (formatMenu) NotebookSheet("文字格式", { formatMenu = false }) {
                NotebookOption("加粗", Icons.Rounded.FormatBold) { model.format("**", "**"); formatMenu = false; preview = false }
                NotebookOption("小标题", Icons.Rounded.Title) { model.format("\n## "); formatMenu = false; preview = false }
                NotebookOption("项目列表", Icons.AutoMirrored.Rounded.FormatListBulleted) { model.format("\n- "); formatMenu = false; preview = false }
            }
            if (attachmentMenu) NotebookSheet("添加附件", { attachmentMenu = false }) {
                NotebookOption("本地文件", Icons.Rounded.AttachFile) { attachmentMenu = false; launchPicker(false) }
                NotebookOption("追加语音录音", Icons.Rounded.Mic) { attachmentMenu = false; record(true) }
            }
            if (menu) NotebookSheet("更多选项", { menu = false }) {
                if (model.editor == null) {
                    NotebookOption(if (singleColumn) "切换双列瀑布流" else "切换单列列表", Icons.Rounded.GridView) {
                        singleColumn = !singleColumn
                        menu = false
                    }
                    NotebookOption("自动整理与提醒策略", Icons.Rounded.Schedule) { menu = false; automationPage = true }
                    NotebookOption("新建文件夹", Icons.Rounded.CreateNewFolder) { newFolder = true; menu = false }
                    NotebookOption("最近删除回收站", Icons.Rounded.DeleteOutline) { folder = "trash"; selection = emptySet(); menu = false }
                } else {
                    val current = model.editor!!
                    NotebookOption("AI 提取记忆 / 任务 / 提醒", Icons.Rounded.AutoAwesome) {
                        menu = false
                        action {
                            if (model.flush()) {
                                selection = setOf(current.id)
                                aiPage = true
                                runStructuredExtraction(setOf(current.id))
                            }
                        }
                    }
                    NotebookOption(if (preview) "返回继续编辑" else "阅读预览模式", if (preview) Icons.Rounded.EditNote else Icons.Rounded.Visibility) {
                        preview = !preview
                        menu = false
                    }
                    if (model.undoAvailable) NotebookOption("撤销", Icons.AutoMirrored.Rounded.Undo) { model.undo(); menu = false }
                    if (model.redoAvailable) NotebookOption("重做", Icons.AutoMirrored.Rounded.Redo) { model.redo(); menu = false }
                    NotebookOption(if (current.pinned) "取消置顶" else "置顶笔记", Icons.Rounded.PushPin) {
                        model.change(current.copy(pinned = !current.pinned))
                        menu = false
                    }
                    NotebookOption("移动到文件夹", Icons.AutoMirrored.Rounded.DriveFileMove) { move = true; menu = false }
                    NotebookOption("历史版本回溯", Icons.Rounded.History) {
                        menu = false
                        action { if (model.flush()) versions = model.repository.versions(current.id) }
                    }
                    NotebookOption("移入最近删除", Icons.Rounded.DeleteOutline, destructive = true) {
                        menu = false
                        action {
                            if (model.flush()) {
                                model.repository.mutate(setOf(current.id), "trash")
                                model.home()
                            }
                        }
                    }
                }
            }
            if (foldersMenu || move) NotebookSheet(if (move) "移动到文件夹" else "选择文件夹", { foldersMenu = false; move = false }) {
                val choices = if (move) listOf("unfiled" to "未分类") else listOf("all" to "全部笔记", "unfiled" to "未分类", "trash" to "最近删除")
                (choices + folders.map { it.id to it.name }).forEach { (key, label) ->
                    val rowIcon = when (key) {
                        "trash" -> Icons.Rounded.DeleteOutline
                        "all" -> Icons.AutoMirrored.Rounded.Notes
                        else -> Icons.Rounded.FolderOpen
                    }
                    NotebookOption(label, rowIcon) {
                        if (move) {
                            val current = model.editor
                            if (current != null) model.change(current.copy(folderId = key.takeUnless { it == "unfiled" }))
                            else action { model.repository.mutate(selection, "move", key.takeUnless { it == "unfiled" }); selection = emptySet() }
                        } else {
                            folder = key
                            selection = emptySet()
                        }
                        foldersMenu = false
                        move = false
                    }
                }
                NotebookOption("新建文件夹", Icons.Rounded.CreateNewFolder) {
                    newFolder = true
                    foldersMenu = false
                    move = false
                }
            }
            if (newFolder) NotebookSheet("新建文件夹", { newFolder = false }) {
                NexoTextField(folderName, { folderName = it }, label = "文件夹名称", modifier = Modifier.fillMaxWidth())
                NotebookPrimaryAction("创建", Icons.Rounded.Check, modifier = Modifier.fillMaxWidth(), onClick = {
                    action { model.repository.createFolder(folderName); folderName = ""; newFolder = false }
                })
            }
            if (confirmDiscard) NotebookSheet("放弃这次录音？", { confirmDiscard = false }) {
                Text("这段尚未保存的录音将被删除。", style = MiuixTheme.textStyles.body2)
                NotebookPrimaryAction("保留并继续录音", Icons.Rounded.Mic, modifier = Modifier.fillMaxWidth(), onClick = { confirmDiscard = false })
                NotebookTextAction("放弃录音", Modifier.fillMaxWidth(), icon = Icons.Rounded.DeleteOutline, destructive = true) {
                    confirmDiscard = false
                    NotebookRecording.request(recording.sessionId, NotebookCaptureCommand.DISCARD)
                    recordingPage = false
                }
            }
            if (confirmPurge) NotebookSheet("永久删除 ${selection.size} 篇笔记？", { confirmPurge = false }) {
                Text("正文、历史版本及不再被使用的附件将无法恢复。", style = MiuixTheme.textStyles.body2)
                NotebookTextAction("永久删除", Modifier.fillMaxWidth(), icon = Icons.Rounded.DeleteForever, destructive = true) {
                    confirmPurge = false
                    action { model.repository.mutate(selection, "purge"); selection = emptySet() }
                }
            }
            versions?.let { history ->
                NotebookSheet("历史版本", { versions = null }) {
                    if (history.isEmpty()) Text("暂无历史版本；首次修改前会保留原稿。", style = MiuixTheme.textStyles.body2)
                    history.forEach { version ->
                        NotebookOption("${notebookDate(version.createdAt)} · ${version.reason}", Icons.Rounded.History) {
                            action {
                                model.restoreVersion(version.id)
                                versions = null
                            }
                        }
                    }
                }
            }
            (model.error ?: notice)?.let { message ->
                NotebookSheet(if (model.error != null) "操作提示" else "提示", { model.error = null; notice = null }) {
                    Text(message, style = MiuixTheme.textStyles.body2)
                    NotebookPrimaryAction("知道了", Icons.Rounded.Check, modifier = Modifier.fillMaxWidth(), onClick = {
                        model.error = null
                        notice = null
                    })
                }
            }
        }
    }
}

@Composable
internal fun NotebookSheet(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    NexoWindowDialog(show = true, title = title, onDismissRequest = onClose) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 540.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            content()
            Spacer(Modifier.height(2.dp))
            NotebookPill("关闭", Icons.Rounded.Close, onClose, modifier = Modifier.fillMaxWidth(), height = NotebookPrimaryButtonHeight)
        }
    }
}
