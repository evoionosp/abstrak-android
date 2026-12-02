package org.evoionosp.abstrak.presentation.ui.image
import android.content.Context
import coil.ImageLoader
import okhttp3.Call

/**
 * The app's image loader. A cover the device keeps shows from there without asking the server: Audiobookshelf's
 * covers carry no cache headers, and a cover's address changes with its book's (the `ts` the library's sync puts in
 * it). [callFactory] is the covers' own client.
 */
fun coverImageLoader(
    context: Context,
    callFactory: Call.Factory,
    reloads: CoverReloads,
): ImageLoader =
    ImageLoader
        .Builder(context)
        .components { add(newCoverArtInterceptor(reloads)) }
        .callFactory(callFactory)
        .respectCacheHeaders(false)
        .build()
