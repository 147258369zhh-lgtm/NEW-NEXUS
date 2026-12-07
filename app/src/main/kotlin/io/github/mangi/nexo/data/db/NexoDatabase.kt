package io.github.mangi.nexo.data.db

import io.github.mangi.nexo.storage.DatabaseRegistry
import io.github.mangi.nexo.storage.NexoCoreDatabase

internal const val NEXO_DATABASE_VERSION: Int = DatabaseRegistry.CORE_DB_VERSION

internal typealias NexoDatabase = NexoCoreDatabase
