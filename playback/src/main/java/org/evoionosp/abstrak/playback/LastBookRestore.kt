package org.evoionosp.abstrak.playback

/** The account's last book coming back into the player at each sign-in, the app's start included, from the device alone. */
fun interface LastBookRestore {
    /**
     * Returns once [signInKey]'s last book shows in the player, paused, or once it's known that none comes back, that
     * sign-in having ended or been replaced included.
     */
    suspend fun awaitLastBook(signInKey: String)
}
