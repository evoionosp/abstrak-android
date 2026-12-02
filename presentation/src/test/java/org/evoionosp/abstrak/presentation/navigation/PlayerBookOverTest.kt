package org.evoionosp.abstrak.presentation.navigation

import org.evoionosp.abstrak.domain.testing.testAudiobook
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PlayerBookOverTest {
    private val book = testAudiobook("dune")

    @Test
    fun `the player shows its book over the app's pages`() {
        AppRoute.entries
            .filterNot { it == AppRoute.Auth }
            .forEach { route -> assertSame(route.name, book, playerBookOver(route, book)) }
    }

    @Test
    fun `the player never shows over the sign-in screen, under which a sign-in brings the last book back`() {
        assertNull(playerBookOver(AppRoute.Auth, book))
    }
}
