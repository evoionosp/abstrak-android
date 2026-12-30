package org.evoionosp.abstrak.presentation.ui.state
import org.evoionosp.abstrak.domain.library.model.CatalogError

/**
 * What a screen shows from its data. It starts as [Loading], never as empty lists that look like data; [Empty] takes a
 * finished load that found nothing; and a refresh or a failed sync never replaces [Content] with anything else.
 */
sealed interface ScreenState<out T> {
    /** Nothing read yet, or a first load still running: drawn as placeholders, never as "nothing here". */
    data object Loading : ScreenState<Nothing>

    data class Content<out T>(
        val value: T,
    ) : ScreenState<T>

    /** A finished load found nothing. */
    data object Empty : ScreenState<Nothing>

    /** Nothing to show, and nothing can load it now, for [reason]. */
    data class Error(
        val reason: CatalogError,
    ) : ScreenState<Nothing>
}

fun <T> ScreenState<T>.contentOrNull(): T? = (this as? ScreenState.Content)?.value
