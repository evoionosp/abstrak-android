package org.evoionosp.abstrak.domain.library.repository
import kotlinx.coroutines.flow.Flow
import org.evoionosp.abstrak.domain.library.model.AudiobookLibrary
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.model.LibraryListRefresh

interface LibraryRepository {
    fun observeLibraries(): Flow<List<AudiobookLibrary>>

    fun observeSelectedLibrary(): Flow<AudiobookLibrary?>

    suspend fun refreshLibraries(
        baseUrl: String,
        accessToken: String,
    ): DomainResult<LibraryListRefresh>

    suspend fun selectLibrary(libraryId: String): DomainResult<Unit>
}
