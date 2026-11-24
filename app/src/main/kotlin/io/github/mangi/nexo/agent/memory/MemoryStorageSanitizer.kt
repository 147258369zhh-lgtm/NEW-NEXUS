package io.github.mangi.nexo.agent.memory

import io.github.mangi.nexo.fork.learning.LearningPolicy

internal fun sanitizeMemoryForStorage(text: String, max: Int): String = LearningPolicy.sanitizeForStorage(text, max)
