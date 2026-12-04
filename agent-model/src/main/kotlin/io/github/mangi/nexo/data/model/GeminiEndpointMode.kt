package io.github.mangi.nexo.data.model

object GeminiEndpointMode {
    const val AI_STUDIO = ""
    const val VERTEX_STANDARD = "vertex_standard"
    const val VERTEX_EXPRESS = "vertex_express"
    fun isVertex(mode: String): Boolean = mode == VERTEX_STANDARD || mode == VERTEX_EXPRESS
}
