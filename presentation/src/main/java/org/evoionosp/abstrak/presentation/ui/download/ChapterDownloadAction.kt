package org.evoionosp.abstrak.presentation.ui.download

/** What a chapter's download button asks for, by the chapter's index in the book. */
sealed interface ChapterDownloadAction {
    val index: Int

    data class Download(
        override val index: Int,
    ) : ChapterDownloadAction

    data class Cancel(
        override val index: Int,
    ) : ChapterDownloadAction

    /** Asks first: see [DeleteDownloadTarget.Chapter]. */
    data class Delete(
        override val index: Int,
    ) : ChapterDownloadAction
}
