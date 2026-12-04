package io.github.zhh_lgtm.nexo.kernel.api

/** Stable local artifact receipt shared across Agent, persistence, and presentation boundaries. */
data class RunArtifactReference(
    val id: String,
    val name: String,
    val mediaType: String? = null,
)
