package org.evoionosp.abstrak.presentation.navigation
import timber.log.Timber

/**
 * A breadcrumb for each screen the user opens, by its route's name alone: a route's arguments stay out. The same
 * screen again, as after a rotation, leaves no second line.
 */
internal object ScreenLog {
    /** The full player, which opens over the screens rather than as one of them. */
    const val PLAYER = "player"

    private var lastShown: String? = null

    @Synchronized
    fun opened(route: String) {
        val name = route.substringBefore('/')
        if (name == lastShown) return
        lastShown = name
        Timber.i("Opened screen %s", name)
    }
}
