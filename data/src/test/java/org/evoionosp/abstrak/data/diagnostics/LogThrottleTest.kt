package org.evoionosp.abstrak.data.diagnostics
import java.io.IOException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LogThrottleTest {
    private var nowMillis = 0L
    private val throttle = LogThrottle(windowMillis = 60_000L) { nowMillis }

    @Test
    fun `one line goes through per window, and the next one says how many were held back`() {
        assertEquals(0, throttle.pass())
        nowMillis = 1_000L
        assertNull(throttle.pass())
        nowMillis = 59_999L
        assertNull(throttle.pass())
        nowMillis = 60_000L
        assertEquals(2, throttle.pass())
        assertNull(throttle.pass())
    }

    @Test
    fun `the note on a line says nothing when none was held back`() {
        assertEquals("", heldBackNote(0))
        assertEquals(" (3 more like it held back)", heldBackNote(3))
    }

    @Test
    fun `the cause classes name each class, outermost first, and never a message`() {
        val error = IOException("connect to abs.example.com failed", UnknownHostException("abs.example.com"))
        assertEquals("IOException caused by UnknownHostException", error.causeClasses())
    }
}
