package io.github.mangi.nexo.ui.components

import io.github.mangi.nexo.ui.model.ConversationFolderUi

internal data class VisibleConversationFolderRow(
    val group: ConversationDrawerGroup,
    val depth: Int,
    val heading: Boolean,
)

/** Pure folder visibility projection shared by folder rendering and ancestor visibility checks. */
internal object ConversationFolderVisibilityPolicy {
    fun flattenVisibleFolders(
        root: ConversationDrawerGroup,
        collapsedFolderIds: Set<String>,
        forceExpanded: Boolean,
    ): List<VisibleConversationFolderRow> = buildList {
        fun append(node: ConversationDrawerGroup, depth: Int) {
            add(VisibleConversationFolderRow(node, depth, heading = true))
            val folder = (node.section as ConversationDrawerSection.Folder).folder
            if (forceExpanded || folder.id !in collapsedFolderIds) {
                node.children.forEach { child -> append(child, depth + 1) }
                add(VisibleConversationFolderRow(node, depth, heading = false))
            }
        }
        append(root, 0)
    }

    fun hasCollapsedAncestor(
        folder: ConversationFolderUi,
        folders: List<ConversationFolderUi>,
        collapsedFolderIds: Set<String>,
    ): Boolean {
        var parent = folder.parentId
        val visited = hashSetOf(folder.id)
        while (parent != null && visited.add(parent)) {
            if (parent in collapsedFolderIds) return true
            parent = folders.firstOrNull { it.id == parent }?.parentId
        }
        return false
    }
}
