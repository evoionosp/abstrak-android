package org.evoionosp.abstrak.presentation.ui.localnetwork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whether Android will show its local network dialog again, read from its answer to an ask. */
class LocalNetworkAnswerTest {
    @Test
    fun `a first no leaves Android willing to ask again`() {
        val answer = read(wouldAskBefore = false, willAskNow = true)
        assertTrue(answer.willAskAgain)
        assertFalse(answer.answeredWithoutDialog)
    }

    @Test
    fun `a second no, after Android was willing to ask, is the last ask`() {
        assertFalse(read(wouldAskBefore = true, willAskNow = false).willAskAgain)
    }

    @Test
    fun `a no that changes nothing, after a while, is the dialog put away with Back, so Android may still ask`() {
        val answer = read(wouldAskBefore = false, willAskNow = false)
        assertTrue(answer.willAskAgain)
        assertFalse(answer.answeredWithoutDialog)
    }

    @Test
    fun `a second such no in a row is taken for Android's own, so it won't ask`() {
        assertFalse(read(wouldAskBefore = false, willAskNow = false, silentNoBefore = true).willAskAgain)
    }

    @Test
    fun `a no that changes nothing and comes at once is Android's own, without its dialog`() {
        val answer = read(wouldAskBefore = false, willAskNow = false, answeredWithinMillis = AT_ONCE)
        assertFalse(answer.willAskAgain)
        assertTrue(answer.answeredWithoutDialog)
    }

    @Test
    fun `a yes or a first no that comes at once is no answer without a dialog`() {
        assertFalse(read(granted = true, wouldAskBefore = false, willAskNow = false, answeredWithinMillis = AT_ONCE).answeredWithoutDialog)
        assertFalse(read(wouldAskBefore = false, willAskNow = true, answeredWithinMillis = AT_ONCE).answeredWithoutDialog)
    }

    @Test
    fun `only a no that leaves Android as unwilling as before counts as silent`() {
        assertEquals(
            listOf(true, false, false, false),
            listOf(
                LocalNetworkAnswer.isSilentNo(granted = false, wouldAskBefore = false, willAskNow = false),
                LocalNetworkAnswer.isSilentNo(granted = true, wouldAskBefore = false, willAskNow = false),
                LocalNetworkAnswer.isSilentNo(granted = false, wouldAskBefore = true, willAskNow = false),
                LocalNetworkAnswer.isSilentNo(granted = false, wouldAskBefore = false, willAskNow = true),
            ),
        )
    }

    /** A no by default, which a person took a while over. */
    private fun read(
        granted: Boolean = false,
        wouldAskBefore: Boolean,
        willAskNow: Boolean,
        silentNoBefore: Boolean = false,
        answeredWithinMillis: Long = PERSON,
    ) = LocalNetworkAnswer.read(granted, wouldAskBefore, willAskNow, silentNoBefore, answeredWithinMillis)

    private companion object {
        /** How long a person takes to answer the dialog, or put it away. */
        const val PERSON = 2_000L

        /** How soon Android answers on its own, without showing its dialog. */
        const val AT_ONCE = 60L
    }
}
