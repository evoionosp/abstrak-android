package org.evoionosp.abstrak.presentation.ui.image
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.staticCompositionLocalOf
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Covers that couldn't load for want of the server, which load again once it's in reach ([reloadFailed]), with no
 * scroll needed: the image loader tells how each cover's load ended, and each cover asks for the load [round] gives it.
 */
@Singleton
class CoverReloads
    @Inject
    constructor() {
        private val failed: MutableSet<String> = ConcurrentHashMap.newKeySet()
        private val rounds = mutableStateMapOf<String, Int>()

        /** The cover at [url] couldn't load: the server didn't answer, or the device kept the request from it. */
        fun onFailed(url: String) {
            failed += url
        }

        fun onLoaded(url: String) {
            failed -= url
        }

        /** Which load of the cover at [url] to ask for, read as covers compose: it moves on to load the cover again. */
        fun round(url: String): Int = rounds[url] ?: 0

        /** Loads again every cover that couldn't load, and nothing else; on the main thread, which draws the covers. */
        fun reloadFailed() {
            val urls = failed.toList()
            failed.removeAll(urls.toSet())
            urls.forEach { rounds[it] = round(it) + 1 }
        }
    }

/** The app's [CoverReloads]: a composition the app shell doesn't host loads each cover once. */
val LocalCoverReloads = staticCompositionLocalOf { CoverReloads() }
