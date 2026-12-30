package org.evoionosp.abstrak.domain.library.usecase
import javax.inject.Inject
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.repository.LibraryRepository
import org.evoionosp.abstrak.domain.settings.AppSettingsStore

class SelectLibraryUseCase
    @Inject
    constructor(
        private val libraryRepository: LibraryRepository,
        private val appSettingsStore: AppSettingsStore,
    ) {
        suspend operator fun invoke(libraryId: String): DomainResult<Unit> {
            val selected = libraryRepository.selectLibrary(libraryId)
            // finished books show again, in the library left too
            if (selected is DomainResult.Success) {
                appSettingsStore.updateLibraryView { it.copy(finishedHiddenIn = null) }
            }
            return selected
        }
    }
