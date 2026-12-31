package org.evoionosp.abstrak.playback

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalizedNamesTest {
    private val names = LocalizedNames(ApplicationProvider.getApplicationContext<Context>())

    @Test
    fun `the server's names show as they are`() {
        assertEquals(
            listOf("Dune", "Frank Herbert", "Arrakis", "dune-01"),
            listOf(names.title("Dune"), names.author("Frank Herbert"), names.chapter("Arrakis", 2), names.track("dune-01", 2)),
        )
    }

    @Test
    fun `the phone's words stand in for one it doesn't have, a chapter's or an audio file's counted from 1`() {
        assertEquals(
            listOf("Untitled", "Unknown Author", "Chapter 3", "Track 3"),
            listOf(names.title(null), names.author(null), names.chapter(null, 2), names.track(null, 2)),
        )
    }
}
