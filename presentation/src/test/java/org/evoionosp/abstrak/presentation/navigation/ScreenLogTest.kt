package org.evoionosp.abstrak.presentation.navigation
import org.evoionosp.abstrak.presentation.testing.CapturingTree
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import timber.log.Timber

class ScreenLogTest {
    private val logged = CapturingTree()

    @Before
    fun plant() {
        // the log is the process's: start from a screen of the test's own
        ScreenLog.opened("screen_log_test")
        Timber.plant(logged)
    }

    @After
    fun uproot() {
        Timber.uproot(logged)
    }

    @Test
    fun `each screen opened leaves a breadcrumb of its route's name alone, once`() {
        ScreenLog.opened(AppRoute.Home.route)
        ScreenLog.opened(bookDetailsRoute("lib-1", "li_1"))
        ScreenLog.opened(AppRoute.BookDetails.route)
        ScreenLog.opened(ScreenLog.PLAYER)
        ScreenLog.opened(AppRoute.Home.route)
        assertEquals(
            listOf("Opened screen home", "Opened screen book_details", "Opened screen player", "Opened screen home"),
            logged.entries.map { it.message },
        )
    }
}
