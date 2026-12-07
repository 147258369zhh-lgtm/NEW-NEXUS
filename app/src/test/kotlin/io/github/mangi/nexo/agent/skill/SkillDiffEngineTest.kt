package io.github.mangi.nexo.agent.skill

import io.github.zhh_lgtm.nexo.kernel.api.DiffLineKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillDiffEngineTest {

    @Test
    fun rejectsIdenticalAndCrlfOnlyNoOpBodies() {
        val body = "# PDF Helper\n\nStep 1: read file\nStep 2: summarize"
        assertNull(SkillDiffEngine.diff(body, body))
        assertTrue(SkillDiffEngine.computeHunks(body, body).isEmpty())

        val crlf = body.replace("\n", "\r\n")
        assertNull(SkillDiffEngine.diff(body, crlf))
        assertNull(SkillDiffEngine.diff("", ""))
    }

    @Test
    fun computesAccurateHunksCountsAndUnifiedDiffForSingleEdit() {
        val oldBody = listOf(
            "# Report Skill",
            "Step 1: read input",
            "Step 2: write report",
            "Step 3: done",
        ).joinToString("\n")
        val newBody = listOf(
            "# Report Skill",
            "Step 1: stat input file first",
            "Step 1b: read input",
            "Step 2: write report",
            "Step 3: done",
        ).joinToString("\n")

        val result = checkNotNull(SkillDiffEngine.diff(oldBody, newBody, contextLines = 1))
        assertEquals(2, result.addedLines)
        assertEquals(1, result.removedLines)
        assertEquals(1, result.hunks.size)

        val hunk = result.hunks.single()
        assertEquals("@@ -1,3 +1,4 @@", hunk.header)
        assertEquals(
            listOf(
                DiffLineKind.CONTEXT,
                DiffLineKind.REMOVED,
                DiffLineKind.ADDED,
                DiffLineKind.ADDED,
                DiffLineKind.CONTEXT,
            ),
            hunk.lines.map { it.kind },
        )
        assertTrue(result.unifiedDiff.startsWith("--- a/SKILL.md\n+++ b/SKILL.md\n@@ -1,3 +1,4 @@"))
        assertTrue(result.unifiedDiff.contains("-Step 1: read input"))
        assertTrue(result.unifiedDiff.contains("+Step 1: stat input file first"))
        assertTrue(result.unifiedDiff.contains("+Step 1b: read input"))
    }

    @Test
    fun splitsDistantEditsIntoMultipleHunksAndPreservesLineNumbers() {
        val oldLines = (1..20).map { "line-$it" }
        val newLines = oldLines.toMutableList().apply {
            this[1] = "line-2-updated"
            this[17] = "line-18-updated"
            add(18, "line-18b-added")
        }

        val result = checkNotNull(
            SkillDiffEngine.diff(
                oldBody = oldLines.joinToString("\n"),
                proposedBody = newLines.joinToString("\n"),
                contextLines = 2,
            ),
        )
        assertEquals(2, result.hunks.size)
        assertEquals(3, result.addedLines)
        assertEquals(2, result.removedLines)
        assertEquals("@@ -1,4 +1,4 @@", result.hunks[0].header)
        assertEquals("@@ -16,5 +16,6 @@", result.hunks[1].header)
    }

    @Test
    fun handlesEmptyInsertDeleteAndAsymmetricMyersCases() {
        val insertOnly = checkNotNull(SkillDiffEngine.diff("", "alpha\nbeta"))
        assertEquals(2, insertOnly.addedLines)
        assertEquals(0, insertOnly.removedLines)
        assertEquals("@@ -0,0 +1,2 @@", insertOnly.hunks.single().header)

        val deleteOnly = checkNotNull(SkillDiffEngine.diff("alpha\nbeta", ""))
        assertEquals(0, deleteOnly.addedLines)
        assertEquals(2, deleteOnly.removedLines)
        assertEquals("@@ -1,2 +0,0 @@", deleteOnly.hunks.single().header)

        val expand = checkNotNull(SkillDiffEngine.diff("a", "x\ny\nz"))
        assertEquals(3, expand.addedLines)
        assertEquals(1, expand.removedLines)
        assertNotNull(expand.unifiedDiff)

        val shrink = checkNotNull(SkillDiffEngine.diff("x\ny\nz", "a"))
        assertEquals(1, shrink.addedLines)
        assertEquals(3, shrink.removedLines)
    }

    @Test
    fun hunkReconstructionMatchesProposedBodyExactly() {
        val oldBody = (1..12).map { "item $it" }.joinToString("\n")
        val newBody = listOf(
            "item 1",
            "item 2 modified",
            "item 3",
            "item 4",
            "item 5",
            "inserted between 5 and 6",
            "item 6",
            "item 7",
            "item 8",
            "item 10",
            "item 11",
            "item 12",
            "item 13 appended",
        ).joinToString("\n")

        val hunks = SkillDiffEngine.computeHunks(oldBody, newBody, contextLines = 100)
        assertEquals(1, hunks.size)
        val reconstructed = hunks.single().lines
            .filter { it.kind != DiffLineKind.REMOVED }
            .joinToString("\n") { it.text }
        assertEquals(newBody, reconstructed)
        val reconstructedOld = hunks.single().lines
            .filter { it.kind != DiffLineKind.ADDED }
            .joinToString("\n") { it.text }
        assertEquals(oldBody, reconstructedOld)
    }
}
