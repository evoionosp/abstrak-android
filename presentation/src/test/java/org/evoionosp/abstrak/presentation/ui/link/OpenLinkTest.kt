package org.evoionosp.abstrak.presentation.ui.link
import android.content.ActivityNotFoundException
import androidx.compose.ui.platform.UriHandler
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OpenLinkTest {
    @Test
    fun `a link opens where an app takes it`() {
        val opened = mutableListOf<String>()
        uriHandler { opened += it }.openIfAble("https://example.com/book")
        assertEquals(listOf("https://example.com/book"), opened)
    }

    @Test
    fun `with no app to open a link, nothing happens`() {
        uriHandler { throw IllegalArgumentException("Can't open $it.") }.openIfAble("https://example.com/book")
        uriHandler { throw ActivityNotFoundException() }.openIfAble("https://example.com/book")
    }

    private fun uriHandler(open: (String) -> Unit) =
        object : UriHandler {
            override fun openUri(uri: String) = open(uri)
        }
}
