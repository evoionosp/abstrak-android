package org.evoionosp.abstrak.presentation.bookdetails.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookDetailsHeroTest {
    @Test
    fun `book length rounds to the minute and splits hours from minutes`() {
        assertEquals(12 to 5, bookLength(12 * 3_600L + 5 * 60))
        assertEquals(1 to 0, bookLength(3_599L))
        assertEquals(0 to 45, bookLength(45 * 60L + 29))
        assertEquals(0 to 1, bookLength(30L))
    }

    @Test
    fun `book length under half a minute is unknown`() {
        assertNull(bookLength(29L))
        assertNull(bookLength(0L))
        assertNull(bookLength(-120L))
    }
}
