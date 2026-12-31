package org.evoionosp.abstrak.domain.library.model

data class AudiobookLibrary(
    val id: String,
    /** Null when the server has none. */
    val name: String?,
    val isSelected: Boolean,
)
