package org.evoionosp.abstrak.presentation.ui.catalog
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

/** Feeds [LocalCatalogAvailability]: whether the app is online, and which books are downloaded. */
@HiltViewModel
class CatalogAvailabilityViewModel
    @Inject
    constructor(
        source: CatalogAvailabilitySource,
    ) : ViewModel() {
        val availability: StateFlow<CatalogAvailability> = source.availability
    }
