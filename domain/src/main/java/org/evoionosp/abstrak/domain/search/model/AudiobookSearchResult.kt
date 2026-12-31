package org.evoionosp.abstrak.domain.search.model
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook

data class AudiobookSearchResult(
    val audiobook: Audiobook,
    /** Null when the server has none for it. */
    val libraryName: String?,
)
