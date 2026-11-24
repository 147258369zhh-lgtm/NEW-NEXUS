package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.R
import io.github.mangi.nexo.fork.conversations.ConversationFolderException
import io.github.mangi.nexo.fork.conversations.ConversationFolderTree
import io.github.mangi.nexo.fork.conversations.MAX_CONVERSATION_FOLDER_DEPTH
import io.github.mangi.nexo.ui.model.ConversationFolderUi
import io.github.mangi.nexo.ui.model.ConversationSummaryUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import io.github.mangi.nexo.ui.components.NexoTextButton as TextButton
import io.github.mangi.nexo.ui.components.NexoTextField as TextField
import top.yukonga.miuix.kmp.layout.DialogDefaults
import io.github.mangi.nexo.ui.components.NexoWindowDialog as WindowDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface

internal sealed interface ConversationFolderDialogRequest {
    data class Menu(val folder: ConversationFolderUi) : ConversationFolderDialogRequest
    data class Create(val parentId: String?) : ConversationFolderDialogRequest
    data class Rename(val folder: ConversationFolderUi) : ConversationFolderDialogRequest
    data class MoveFolder(val folder: ConversationFolderUi) : ConversationFolderDialogRequest
    data class MoveConversation(val conversation: ConversationSummaryUi) : ConversationFolderDialogRequest
    data class Delete(val folder: ConversationFolderUi) : ConversationFolderDialogRequest
}

@Composable
internal fun ConversationFolderDialogs(
    request: ConversationFolderDialogRequest?,
    folders: List<ConversationFolderUi>,
    onRequestChange: (ConversationFolderDialogRequest?) -> Unit,
    onCreate: suspend (String, String?) -> Unit,
    onRename: suspend (String, String) -> Unit,
    onMoveFolder: suspend (String, String?) -> Unit,
    onMoveConversation: suspend (String, String?) -> Unit,
    onSetFolderPinned: suspend (String, Boolean) -> Unit,
    onDelete: suspend (String) -> Unit,
    deleteMessage: String? = null,
) {
    if (request == null) return
    key(request) {
        var name by remember { mutableStateOf((request as? ConversationFolderDialogRequest.Rename)?.folder?.name.orEmpty()) }
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        val scope = rememberCoroutineScope()
        val tree = remember(folders) { ConversationFolderTree(folders, { it.id }, { it.parentId }) }
        val dismiss = { if (!busy) onRequestChange(null) }
        fun submit(operation: suspend () -> Unit) {
            if (busy) return
            busy = true
            error = null
            scope.launch {
                try {
                    operation()
                    onRequestChange(null)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    error = (failure as? ConversationFolderException)?.code ?: "UNKNOWN"
                } finally {
                    busy = false
                }
            }
        }
        val title = when (request) {
            is ConversationFolderDialogRequest.Menu -> request.folder.name
            is ConversationFolderDialogRequest.Create -> stringResource(R.string.conversation_folder_create_title)
            is ConversationFolderDialogRequest.Rename -> stringResource(R.string.conversation_folder_rename_title)
            is ConversationFolderDialogRequest.MoveFolder -> stringResource(R.string.folder_tree_move)
            is ConversationFolderDialogRequest.MoveConversation -> stringResource(R.string.conversation_folder_move_title)
            is ConversationFolderDialogRequest.Delete -> stringResource(R.string.folder_tree_delete)
        }
        WindowDialog(show = true, cornerRadius = DialogDefaults.CornerRadius, title = title, onDismissRequest = dismiss) {
            Column {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    when (request) {
                        is ConversationFolderDialogRequest.Menu -> {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                FolderActionRow(
                                    text = stringResource(R.string.folder_tree_create_child),
                                    enabled = tree.ancestors(request.folder.id).size + 2 <= MAX_CONVERSATION_FOLDER_DEPTH,
                                    onClick = { onRequestChange(ConversationFolderDialogRequest.Create(request.folder.id)) },
                                )
                                FolderActionRow(
                                    text = if (request.folder.isPinned) "取消置顶" else "置顶文件夹",
                                    enabled = !busy,
                                    onClick = { submit { onSetFolderPinned(request.folder.id, !request.folder.isPinned) } },
                                )
                                FolderActionRow(
                                    text = stringResource(R.string.conversation_folder_rename_action),
                                    onClick = { onRequestChange(ConversationFolderDialogRequest.Rename(request.folder)) },
                                )
                                FolderActionRow(
                                    text = stringResource(R.string.folder_tree_move),
                                    onClick = { onRequestChange(ConversationFolderDialogRequest.MoveFolder(request.folder)) },
                                )
                                FolderActionRow(
                                    text = stringResource(R.string.folder_tree_delete),
                                    destructive = true,
                                    onClick = { onRequestChange(ConversationFolderDialogRequest.Delete(request.folder)) },
                                )
                            }
                        }
                        is ConversationFolderDialogRequest.Create, is ConversationFolderDialogRequest.Rename -> {
                            val parentId = when (request) {
                                is ConversationFolderDialogRequest.Create -> request.parentId
                                is ConversationFolderDialogRequest.Rename -> folders.firstOrNull { it.id == request.folder.id }?.parentId
                            }
                            Text(text = parentId?.let { id ->
                                (tree.ancestors(id) + folders.filter { it.id == id }).joinToString(" / ") { it.name }
                            } ?: stringResource(R.string.folder_tree_root), style = MiuixTheme.textStyles.footnote2)
                            TextField(value = name, onValueChange = { name = it; error = null },
                                enabled = !busy, label = stringResource(R.string.conversation_folder_name_hint),
                                singleLine = true, modifier = Modifier.fillMaxWidth())
                        }
                        is ConversationFolderDialogRequest.MoveFolder, is ConversationFolderDialogRequest.MoveConversation -> {
                            fun move(destination: String?) = submit {
                                when (request) {
                                    is ConversationFolderDialogRequest.MoveFolder -> onMoveFolder(request.folder.id, destination)
                                    is ConversationFolderDialogRequest.MoveConversation -> onMoveConversation(request.conversation.id, destination)
                                }
                            }
                            TextButton(text = stringResource(if (request is ConversationFolderDialogRequest.MoveFolder) R.string.folder_tree_root else R.string.conversation_folder_none),
                                enabled = !busy && (request !is ConversationFolderDialogRequest.MoveFolder || tree.canMove(request.folder.id, null)),
                                onClick = { move(null) }, modifier = Modifier.fillMaxWidth())
                            tree.rows.forEach { row ->
                                val folder = row.item
                                TextButton(text = (tree.ancestors(folder.id) + folder).joinToString(" / ") { it.name },
                                    enabled = !busy && (request !is ConversationFolderDialogRequest.MoveFolder || tree.canMove(request.folder.id, folder.id)),
                                    onClick = { move(folder.id) }, modifier = Modifier.fillMaxWidth())
                            }
                        }
                        is ConversationFolderDialogRequest.Delete -> Text(deleteMessage ?: stringResource(R.string.folder_tree_delete_message))
                    }
                }
                error?.let { code ->
                    Text(text = stringResource(when (code) {
                        "INVALID_NAME" -> R.string.folder_tree_invalid_name
                        "DUPLICATE_NAME" -> R.string.folder_tree_duplicate
                        "NOT_FOUND", "CONVERSATION_NOT_FOUND" -> R.string.folder_tree_not_found
                        "DEPTH_LIMIT" -> R.string.folder_tree_depth_limit
                        "CYCLE" -> R.string.folder_tree_cycle
                        else -> R.string.folder_tree_failed
                    }), color = MiuixTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
                }
                if (busy) Text(stringResource(R.string.folder_tree_saving), modifier = Modifier.padding(top = 12.dp))
                when (request) {
                    is ConversationFolderDialogRequest.Create, is ConversationFolderDialogRequest.Rename, is ConversationFolderDialogRequest.Delete -> {
                        MiuixDialogActions(
                            confirmText = stringResource(when (request) {
                                is ConversationFolderDialogRequest.Create -> R.string.conversation_folder_create_confirm
                                is ConversationFolderDialogRequest.Delete -> R.string.action_delete
                                else -> R.string.action_save
                            }),
                            confirmEnabled = !busy && (request is ConversationFolderDialogRequest.Delete || name.isNotBlank()),
                            cancelEnabled = !busy, destructive = request is ConversationFolderDialogRequest.Delete,
                            onCancel = dismiss,
                            onConfirm = { submit {
                                when (request) {
                                    is ConversationFolderDialogRequest.Create -> onCreate(name, request.parentId)
                                    is ConversationFolderDialogRequest.Rename -> onRename(request.folder.id, name)
                                    is ConversationFolderDialogRequest.Delete -> onDelete(request.folder.id)
                                }
                            } }, modifier = Modifier.padding(top = 16.dp),
                        )
                    }
                    else -> TextButton(stringResource(R.string.action_cancel), onClick = dismiss, enabled = !busy, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun FolderActionRow(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    val colors = MiuixTheme.colorScheme
    val accent = if (destructive) colors.error else colors.primary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .nexoControlSurface(
                cornerRadius = 14.dp,
                accent = accent,
                elevated = false,
                selected = true,
                shadowElevation = 0.dp,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            color = if (enabled) accent else colors.onSurfaceVariantSummary.copy(alpha = 0.5f),
            style = MiuixTheme.textStyles.body2,
            modifier = Modifier.weight(1f),
        )
    }
}
