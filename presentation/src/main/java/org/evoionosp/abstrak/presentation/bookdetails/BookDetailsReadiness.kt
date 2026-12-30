package org.evoionosp.abstrak.presentation.bookdetails
import android.content.Context
import coil.Coil
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.presentation.ui.book.bookCoverBackdropRequest
import org.evoionosp.abstrak.presentation.ui.cover.prepareCoverColorsOnDevice
import org.evoionosp.abstrak.presentation.ui.image.CoverArt

/**
 * Whether Book Details can open on a book in full, from the device alone: what the page draws of the book read
 * ([BookDetailsSnapshot]), the device's copies of the cover and its backdrop decoded as the page asks for them, and the
 * cover's colors when the page takes them from it. Never the network: what the device doesn't have settles in place
 * once the page is open.
 */
@Singleton
class BookDetailsReadiness
    @Inject
    constructor(
        private val snapshot: BookDetailsSnapshot,
        private val appSettingsStore: AppSettingsStore,
        @ApplicationContext private val context: Context,
        @param:Named("default") private val defaultDispatcher: CoroutineDispatcher,
    ) {
        /** Returns once [book]'s page can draw it in full; [coverPx] is the size of its cover in this window. */
        suspend fun prepare(
            book: Audiobook,
            coverPx: Int,
        ) {
            val cover = CoverArt(url = book.coverUrl, title = book.title, author = book.author)
            coroutineScope {
                launch { snapshot.read(book) }
                launch { decodeOnDevice(cover, coverPx) }
                launch {
                    val settings = appSettingsStore.settings.first()
                    if (settings.useCoverTheme) prepareCoverColorsOnDevice(context, cover, settings, defaultDispatcher)
                }
            }
        }

        /** Puts the device's copies of the cover and its backdrop in the memory cache as the page's images ask for them. */
        private suspend fun decodeOnDevice(
            cover: CoverArt,
            coverPx: Int,
        ) {
            if (cover.url.isBlank()) return
            val loader = Coil.imageLoader(context)
            coroutineScope {
                launch {
                    loader.execute(
                        ImageRequest
                            .Builder(context)
                            .data(cover.url)
                            .networkCachePolicy(CachePolicy.DISABLED)
                            .size(coverPx, coverPx)
                            // as the cropping cover image asks for it
                            .scale(Scale.FILL)
                            .precision(Precision.INEXACT)
                            .build(),
                    )
                }
                launch {
                    loader.execute(
                        // the device's own copy needs no token
                        bookCoverBackdropRequest(context, accessToken = "", cover)
                            .newBuilder()
                            .data(cover.url)
                            .networkCachePolicy(CachePolicy.DISABLED)
                            .build(),
                    )
                }
            }
        }
    }
