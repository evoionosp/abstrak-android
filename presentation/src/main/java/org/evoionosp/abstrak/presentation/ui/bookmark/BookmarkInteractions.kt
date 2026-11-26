package org.evoionosp.abstrak.presentation.ui.bookmark

import javax.inject.Inject
import org.evoionosp.abstrak.domain.bookmark.usecase.AddBookmarkUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.DeleteBookmarkUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.ObserveBookmarksUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.RefreshBookmarksUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.RenameBookmarkUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.RestoreBookmarkUseCase

/** The bookmark use cases a screen works with, injected together. */
class BookmarkInteractions
    @Inject
    constructor(
        val observe: ObserveBookmarksUseCase,
        val add: AddBookmarkUseCase,
        val rename: RenameBookmarkUseCase,
        val delete: DeleteBookmarkUseCase,
        val restore: RestoreBookmarkUseCase,
        val refresh: RefreshBookmarksUseCase,
    )
