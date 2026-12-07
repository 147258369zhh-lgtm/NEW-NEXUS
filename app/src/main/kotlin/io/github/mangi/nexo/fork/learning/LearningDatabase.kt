package io.github.mangi.nexo.fork.learning

import io.github.mangi.nexo.storage.DatabaseRegistry
import io.github.mangi.nexo.storage.NexoCoreDatabase

internal const val LEARNING_DATABASE_VERSION: Int = DatabaseRegistry.CORE_DB_VERSION

internal typealias LearningDatabase = NexoCoreDatabase
