package org.evoionosp.abstrak.presentation.ui.clipboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CopyToClipboardTest {
    @Test
    fun `only below Android 13 does the app confirm a copy itself`() {
        (26..32).forEach { assertTrue("API $it", appConfirmsCopy(it)) }
        (33..37).forEach { assertFalse("API $it", appConfirmsCopy(it)) }
    }
}
