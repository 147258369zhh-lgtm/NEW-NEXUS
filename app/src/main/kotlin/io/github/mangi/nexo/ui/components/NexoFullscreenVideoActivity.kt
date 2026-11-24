package io.github.mangi.nexo.ui.components

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Share
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.ui.compose.ContentFrame
import io.github.mangi.nexo.data.repository.AppearanceSettingsRepository
import io.github.mangi.nexo.ui.app.AgentAppTheme
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** The intent carries only a one-session token, never a caller-supplied path or URI. */
internal object NexoVideoSession {
    data class Request(val source: NexoAttachmentSource, val durationMs: Long?, val initial: NexoMediaSnapshot, val poster: Bitmap?)
    private data class Entry(val id: String, val request: Request)
    private var entry: Entry? = null // All access is on the main thread; at most one foreground viewer.
    const val KEY = "nexo_video_session"

    fun create(context: Context, request: Request): Intent {
        val id = UUID.randomUUID().toString()
        entry = Entry(id, request)
        return Intent(context, NexoFullscreenVideoActivity::class.java).putExtra(KEY, id)
    }

    fun get(id: String?): Request? = entry?.takeIf { it.id == id }?.request
    fun clear(id: String?) { if (entry?.id == id) entry = null }
}

/** The video has its own window: landscape changes never dismiss a chat dialog or rebuild its player. */
class NexoFullscreenVideoActivity : ComponentActivity() {
    private var playback: NexoMediaPlayback? = null
    private var initial: NexoMediaSnapshot? = null
    private var sessionId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sessionId = intent.getStringExtra(NexoVideoSession.KEY)
        val request = NexoVideoSession.get(sessionId) ?: run { finish(); return }
        val resume = savedInstanceState?.mediaSnapshot() ?: request.initial
        initial = resume
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyImmersiveMode()
        lifecycleScope.launch {
            val appearance = AppearanceSettingsRepository.settings()
            setContent {
                AgentAppTheme(appearance, applyInterfaceScale = true) {
                    NexoGlassWindowHost {
                        val current = rememberNexoMediaPlayback(request.source.uri, request.durationMs)
                        DisposableEffect(current) {
                            playback = current
                            onDispose { if (playback === current) playback = null }
                        }
                        var sourceValid by remember { mutableStateOf<Boolean?>(null) }
                        LaunchedEffect(current) {
                            sourceValid = withContext(Dispatchers.IO) { runCatching { request.source.validate() }.getOrDefault(false) }
                            if (sourceValid == true) current.restore(resume, prepare = true)
                        }
                        BackHandler { finish() }
                        FullscreenVideo(request, current, sourceValid, ::finish)
                    }
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveMode()
    }

    private fun applyImmersiveMode() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        (playback?.snapshot() ?: initial)?.let { outState.putMediaSnapshot(it) }
        super.onSaveInstanceState(outState)
    }

    override fun finish() {
        (playback?.snapshot() ?: initial)?.let { snapshot ->
            setResult(Activity.RESULT_OK, Intent().putExtras(Bundle().apply { putMediaSnapshot(snapshot) }))
        }
        playback?.pause()
        super.finish()
    }

    override fun onDestroy() {
        if (isFinishing) NexoVideoSession.clear(sessionId)
        super.onDestroy()
    }
}

@Composable
private fun FullscreenVideo(request: NexoVideoSession.Request, playback: NexoMediaPlayback, sourceValid: Boolean?, exit: () -> Unit) {
    val source = request.source
    val actions = rememberNexoMediaFileActions(source)
    val playPause: () -> Unit = { if (sourceValid == true) playback.toggle() }
    Column(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)
        .nexoPageAtmosphere().safeDrawingPadding().padding(horizontal = 8.dp, vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth().nexoGlassSurface(cornerRadius = 18.dp, elevated = true).padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(source.label, Modifier.weight(1f), style = MiuixTheme.textStyles.footnote1, maxLines = 1, overflow = TextOverflow.Ellipsis)
            NexoMediaPill("保存视频", actions.save, icon = Icons.Rounded.Download, iconOnly = true, enabled = !actions.saving)
            NexoMediaPill("分享视频", actions.share, icon = Icons.Rounded.Share, iconOnly = true)
            NexoMediaPill("退出全屏", exit, icon = Icons.Rounded.FullscreenExit, iconOnly = true)
        }
        Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black).pointerInput(playPause) { detectTapGestures(onTap = { playPause() }) },
            contentAlignment = Alignment.Center) {
            NexoVideoSurface(playback, request.poster, source.label)
            val error = if (sourceValid == false) "原视频已不可读取" else playback.failure
            if (error != null) {
                Column(Modifier.nexoGlassSurface(cornerRadius = 18.dp, elevated = true).padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(error, style = MiuixTheme.textStyles.footnote2)
                    NexoMediaPill("外部打开", actions.open, icon = Icons.Rounded.OpenInNew)
                }
            }
        }
        NexoPlaybackControls(playback, sourceValid == null, playPause, playEnabled = sourceValid == true,
            modifier = Modifier.nexoGlassSurface(cornerRadius = 18.dp, elevated = true).padding(horizontal = 8.dp, vertical = 2.dp))
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun NexoVideoSurface(playback: NexoMediaPlayback, poster: Bitmap?, label: String) {
    if (playback.player != null) {
        ContentFrame(player = playback.player, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
            shutter = { VideoPoster(poster, label) })
    } else VideoPoster(poster, label)
}

@Composable
private fun VideoPoster(bitmap: Bitmap?, label: String) {
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        if (bitmap != null) Image(bitmap.asImageBitmap(), label, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    }
}

internal fun Bundle.mediaSnapshot(): NexoMediaSnapshot? = if (containsKey("nexo_position"))
    NexoMediaSnapshot(getLong("nexo_position"), getFloat("nexo_speed", 1f), getBoolean("nexo_muted"), getBoolean("nexo_play")) else null

private fun Bundle.putMediaSnapshot(value: NexoMediaSnapshot) {
    putLong("nexo_position", value.position)
    putFloat("nexo_speed", value.speed)
    putBoolean("nexo_muted", value.muted)
    putBoolean("nexo_play", value.play)
}

internal data class NexoMediaFileActions(val saving: Boolean, val save: () -> Unit, val share: () -> Unit, val open: () -> Unit)

@Composable
internal fun rememberNexoMediaFileActions(source: NexoAttachmentSource): NexoMediaFileActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember(source.uri) { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(source.mime)) { target ->
        if (target != null) scope.launch {
            saving = true
            try {
                source.export(context, target)
                Toast.makeText(context, "文件已保存", Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { Toast.makeText(context, "文件保存失败", Toast.LENGTH_SHORT).show() }
            finally { saving = false }
        }
    }
    fun handoff(share: Boolean) {
        scope.launch {
            try { source.launch(context, share = share) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                Toast.makeText(context, if (share) "无法分享文件" else "没有可打开此文件的应用，可先保存", Toast.LENGTH_SHORT).show()
            }
        }
    }
    return NexoMediaFileActions(saving, { save.launch(safeAttachmentName(source.label)) }, { handoff(true) }, { handoff(false) })
}
