package org.evoionosp.abstrak.data.test

import android.content.SharedPreferences

/** Preferences whose file can't be written, as on a full disk: a commit says so. */
class UnwritablePreferences(
    private val stored: SharedPreferences,
) : SharedPreferences by stored {
    override fun edit(): SharedPreferences.Editor =
        object : SharedPreferences.Editor by stored.edit() {
            override fun commit(): Boolean = false
        }
}
