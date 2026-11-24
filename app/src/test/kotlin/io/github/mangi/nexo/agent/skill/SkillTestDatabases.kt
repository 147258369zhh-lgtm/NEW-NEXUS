package io.github.mangi.nexo.agent.skill

import android.content.Context
import io.github.mangi.nexo.data.db.NexoDatabase
import io.github.mangi.nexo.fork.learning.LearningDatabase

// Only reset the current test application's Room database, using its actual filename.
internal fun resetSkillTestDatabase(context: Context) {
    val name = requireNotNull(NexoDatabase.get(context).openHelper.databaseName)
    NexoDatabase.closeForTests()
    context.deleteDatabase(name)
}

internal fun resetSkillTestLearningDatabase(context: Context) {
    val name = requireNotNull(LearningDatabase.get(context).openHelper.databaseName)
    LearningDatabase.closeForTests()
    context.deleteDatabase(name)
}
