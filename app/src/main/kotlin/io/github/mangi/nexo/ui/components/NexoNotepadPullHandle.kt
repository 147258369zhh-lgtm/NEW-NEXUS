package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import io.github.mangi.nexo.R
import kotlin.math.abs
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.ui.semantics.role

internal val NexoNotepadHandleTouchHeight = 28.dp

/** A compact centered top-edge pill keeps the note gesture discoverable without stealing list scrolling. */
@Composable
internal fun NexoNotepadPullHandle(
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val openLabel = stringResource(R.string.notepad_open)
    Box(
        modifier = modifier
            .width(112.dp)
            .height(NexoNotepadHandleTouchHeight)
            .clickable(onClick = onOpen)
            .semantics {
                role = Role.Button
                contentDescription = openLabel
            }
            .pointerInput(onOpen) {
                val slop = viewConfiguration.touchSlop
                val triggerPx = 42.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var acquired = false
                    var totalY = 0f
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (acquired && totalY > triggerPx) onOpen()
                            break
                        }
                        if (change.isConsumed) break
                        val dx = change.position.x - down.position.x
                        val dy = change.position.y - down.position.y
                        if (!acquired) {
                            // Never steal upward or horizontal drags from the chat timeline.
                            if (dy < -slop || abs(dx) > slop) break
                            if (dy > slop && dy > abs(dx) * 1.35f) {
                                acquired = true
                                totalY = dy
                                change.consume()
                            }
                        } else {
                            totalY = dy
                            change.consume()
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(30.dp)
                .height(3.dp)
                .background(
                    MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.20f),
                    RoundedCornerShape(50),
                ),
        )
    }
}
