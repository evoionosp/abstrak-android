package org.evoionosp.abstrak.presentation.ui.catalog
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.SnackbarType
import org.evoionosp.abstrak.presentation.ui.message.LocalSnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText
import org.evoionosp.abstrak.presentation.ui.model.AudiobookUiModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CatalogBookClickTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val snackbar = SnackbarController()
    private val opened = mutableListOf<String>()

    @Test
    fun `online an audiobook opens`() {
        click(book("dune"), CatalogAvailability(isOnline = true))
        assertEquals(listOf("dune"), opened)
    }

    @Test
    fun `an ebook says reading isn't supported`() {
        click(book("leviathan", hasAudio = false), CatalogAvailability(isOnline = true))
        assertEquals(emptyList<String>(), opened)
        assertEquals(warning(R.string.catalog_ebook_not_supported), nextMessage())
    }

    @Test
    fun `offline a book that isn't downloaded says so instead of opening`() {
        click(book("dune"), CatalogAvailability(isOnline = false))
        assertEquals(emptyList<String>(), opened)
        assertEquals(warning(R.string.catalog_offline_not_downloaded), nextMessage())
    }

    @Test
    fun `in offline mode the message points at offline mode`() {
        click(book("dune"), CatalogAvailability(isOnline = false, isOfflineMode = true))
        assertEquals(warning(R.string.catalog_offline_mode_not_downloaded), nextMessage())
    }

    @Test
    fun `offline a downloaded book opens`() {
        click(book("dune"), CatalogAvailability(isOnline = false, downloadedBookIds = setOf("dune")))
        assertEquals(listOf("dune"), opened)
    }

    private fun click(
        audiobook: AudiobookUiModel,
        availability: CatalogAvailability,
    ) {
        lateinit var onClick: (AudiobookUiModel) -> Unit
        composeRule.setContent {
            CompositionLocalProvider(
                LocalSnackbarController provides snackbar,
                LocalCatalogAvailability provides availability,
            ) {
                onClick = rememberCatalogBookClick { opened += it.id }
            }
        }
        composeRule.runOnIdle { onClick(audiobook) }
    }

    private fun nextMessage(): SnackbarMessage = runBlocking { withTimeout(1_000) { snackbar.messages.first() } }

    private fun warning(id: Int) = SnackbarMessage(UiText.Resource(id), SnackbarType.WARNING)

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
        timeLeftLabel = null,
        hasAudio = hasAudio,
    )
}
