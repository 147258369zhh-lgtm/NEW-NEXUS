package io.github.mangi.nexo.ui.components

import io.github.mangi.nexo.ui.model.ConversationFolderUi
import io.github.mangi.nexo.ui.model.ConversationKindUi
import io.github.mangi.nexo.ui.model.ConversationModeUi
import io.github.mangi.nexo.ui.model.ConversationSummaryUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationFolderVisibilityPolicyTest {
    @Test
    fun nestedFoldersFlattenInStableDepthFirstOrderAndCollapsedBranchesAreHidden() {
        val root = folder("root", items = listOf(conversation("root-chat")), children = listOf(
            folder("first", items = listOf(conversation("first-chat")), children = listOf(
                folder("grandchild", items = listOf(conversation("grandchild-chat"))),
            )),
            folder("second", items = listOf(conversation("second-chat"))),
        ))

        val expanded = ConversationFolderVisibilityPolicy.flattenVisibleFolders(
            root = root,
            collapsedFolderIds = setOf("first"),
            forceExpanded = true,
        )

        assertEquals(
            listOf(
                "root:0:heading",
                "first:1:heading",
                "grandchild:2:heading",
                "grandchild:2:items",
                "first:1:items",
                "second:1:heading",
                "second:1:items",
                "root:0:items",
            ),
            expanded.map(::rowKey),
        )

        val collapsed = ConversationFolderVisibilityPolicy.flattenVisibleFolders(
            root = root,
            collapsedFolderIds = setOf("first"),
            forceExpanded = false,
        )
        assertEquals(
            listOf(
                "root:0:heading",
                "first:1:heading",
                "second:1:heading",
                "second:1:items",
                "root:0:items",
            ),
            collapsed.map(::rowKey),
        )
    }

    @Test
    fun collapsedAncestorHidesNestedFolderButNotSiblingAndSearchCanForceExpansion() {
        val folders = listOf(
            ConversationFolderUi("root", "Root", 0),
            ConversationFolderUi("child", "Child", 1, parentId = "root"),
            ConversationFolderUi("sibling", "Sibling", 2),
        )

        assertTrue(ConversationFolderVisibilityPolicy.hasCollapsedAncestor(folders[1], folders, setOf("root")))
        assertFalse(ConversationFolderVisibilityPolicy.hasCollapsedAncestor(folders[2], folders, setOf("root")))

        val tree = folder("root", children = listOf(folder("child")))
        val forced = ConversationFolderVisibilityPolicy.flattenVisibleFolders(tree, setOf("root"), forceExpanded = true)
        assertEquals(listOf("root:0:heading", "child:1:heading", "child:1:items", "root:0:items"), forced.map(::rowKey))
    }

    private fun folder(
        id: String,
        items: List<ConversationSummaryUi> = emptyList(),
        children: List<ConversationDrawerGroup> = emptyList(),
    ) = ConversationDrawerGroup(
        section = ConversationDrawerSection.Folder(ConversationFolderUi(id, id, 0)),
        items = items,
        children = children,
    )

    private fun conversation(id: String) = ConversationSummaryUi(
        id = id,
        title = id,
        preview = "",
        timeLabel = "",
        mode = ConversationModeUi.Chat,
    )

    private fun rowKey(row: VisibleConversationFolderRow): String {
        val folder = (row.group.section as ConversationDrawerSection.Folder).folder
        return "${folder.id}:${row.depth}:${if (row.heading) "heading" else "items"}"
    }
}
