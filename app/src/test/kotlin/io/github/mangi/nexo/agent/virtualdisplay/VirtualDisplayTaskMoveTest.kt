package io.github.mangi.nexo.agent.virtualdisplay

import org.junit.Assert.*
import org.junit.Test

class VirtualDisplayTaskMoveTest {
    @Test fun matchingUsesExactSourceDisplayAndPackageAndNeverGuessesBlankPackage() {
        val task = VirtualDisplayTaskMove.Task(7, 4, "example.app")
        val before = listOf(task.copy(id = 8, displayId = 0), task.copy(id = 9, packageName = "other"), task)
        assertEquals(task, VirtualDisplayTaskMove.find(before, 4, "example.app"))
        assertNull(VirtualDisplayTaskMove.find(before, 4, ""))
        assertNull(VirtualDisplayTaskMove.find(before, 0, "example.app"))
        assertNull(VirtualDisplayTaskMove.find(before + task.copy(id = 10), 4, "example.app"))
    }

    @Test fun reopeningSamePackageIsNotAnOriginalTaskMove() {
        val source = VirtualDisplayTaskMove.Task(7, 4, "example.app")
        assertTrue(VirtualDisplayTaskMove.verified(source, listOf(source.copy(displayId = 0))))
        assertFalse(VirtualDisplayTaskMove.verified(source, listOf(source, source.copy(id = 9, displayId = 0))))
        assertFalse(VirtualDisplayTaskMove.verified(source, listOf(source.copy(displayId = 0, packageName = "other"))))
        assertFalse(VirtualDisplayTaskMove.verified(source, emptyList()))
    }
}
