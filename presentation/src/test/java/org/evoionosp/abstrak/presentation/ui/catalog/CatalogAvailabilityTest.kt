package org.evoionosp.abstrak.presentation.ui.catalog
import org.evoionosp.abstrak.presentation.ui.model.AudiobookUiModel
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogAvailabilityTest {
    private val book = book("dune")
    private val ebook = book("leviathan", hasAudio = false)

    @Test
    fun `online every audiobook plays, and an ebook never does`() {
        val online = CatalogAvailability(isOnline = true)
        assertTrue(online.isPlayable(book))
        assertFalse(online.isPlayable(ebook))
    }

    @Test
    fun `offline only books with something downloaded play`() {
        val offline = CatalogAvailability(isOnline = false, downloadedBookIds = setOf("dune"))
        assertTrue(offline.isPlayable(book))
        assertFalse(offline.isPlayable(book("arrakis")))
        assertFalse(CatalogAvailability(isOnline = false, isOfflineMode = true).isPlayable(book))
    }

    @Test
    fun `before it's read, no audiobook looks unplayable`() {
        assertTrue(CatalogAvailability.Unknown.isPlayable(book))
        assertTrue(CatalogAvailability.Unknown.copy(isOnline = false).isPlayable(book))
        assertFalse(CatalogAvailability.Unknown.isPlayable(ebook))
    }

    @Test
    fun `a downloaded ebook still does not play`() {
        assertFalse(CatalogAvailability(isOnline = false, downloadedBookIds = setOf("leviathan")).isPlayable(ebook))
    }

    private fun book(
        id: String,
        hasAudio: Boolean = true,
    ) = AudiobookUiModel(
        id = id,
        libraryId = "lib-1",
        title = id,
        author = "Author",
        authorNames = listOf("Author"),
        coverUrl = "",
        durationInSeconds = 3_600L,
        durationLabel = "1h",
        progressSeconds = null,
        hasAudio = hasAudio,
    )
}
