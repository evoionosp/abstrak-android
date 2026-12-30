package org.evoionosp.abstrak.presentation.ui.catalog
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.evoionosp.abstrak.domain.catalog.usecase.ObserveHomeShelvesUseCase

/**
 * Home's and the Library tab's shelves, read from the device once for the whole app and kept in memory: the splash
 * waits for them, and each screen's first frame draws them. The books are mapped off the main thread.
 */
@Singleton
class HomeShelvesSnapshot
    @Inject
    constructor(
        observeHomeShelves: ObserveHomeShelvesUseCase,
        @Named("application_scope") scope: CoroutineScope,
        @Named("default") defaultDispatcher: CoroutineDispatcher,
    ) {
        /** Null until read for whoever is signed in, and while no one is. */
        val shelves: StateFlow<CatalogShelves?> =
            observeHomeShelves()
                .map { it?.toCatalogShelves() }
                .flowOn(defaultDispatcher)
                .stateIn(scope, SharingStarted.Eagerly, initialValue = null)
    }
