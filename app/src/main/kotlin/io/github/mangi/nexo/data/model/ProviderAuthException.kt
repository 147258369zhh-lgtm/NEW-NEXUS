package io.github.mangi.nexo.data.model

internal class ProviderAuthException(val code: String, message: String) : RuntimeException(message)
