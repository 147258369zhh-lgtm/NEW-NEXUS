package io.github.mangi.nexo.agent.skill

import android.content.Context
import io.github.mangi.nexo.storage.DatabaseRegistry

// Reset the current test application's consolidated Room databases cleanly.
internal fun resetSkillTestDatabase(context: Context) {
    DatabaseRegistry.deleteAllForTests(context)
}

internal fun resetSkillTestLearningDatabase(context: Context) {
    DatabaseRegistry.deleteAllForTests(context)
}
