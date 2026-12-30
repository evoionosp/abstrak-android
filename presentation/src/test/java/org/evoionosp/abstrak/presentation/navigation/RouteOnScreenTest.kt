package org.evoionosp.abstrak.presentation.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

class RouteOnScreenTest {
    @Test
    fun `before the back stack is read, on the first frame, the route on screen is the start destination`() {
        assertEquals(AppRoute.Home.route, routeOnScreen(backStackRoute = null, startDestination = AppRoute.Home))
    }

    @Test
    fun `once read, the route on screen is the back stack's`() {
        assertEquals(
            AppRoute.Downloads.route,
            routeOnScreen(backStackRoute = AppRoute.Downloads.route, startDestination = AppRoute.Home),
        )
    }
}
