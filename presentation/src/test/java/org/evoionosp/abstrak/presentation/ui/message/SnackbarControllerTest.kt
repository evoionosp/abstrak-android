package org.evoionosp.abstrak.presentation.ui.message
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.SnackbarType
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SnackbarControllerTest {
    @Test
    fun `messages arrive in order with their types, even before anyone collects`() =
        runTest {
            val controller = SnackbarController()
            controller.info(R.string.catalog_offline)
            controller.success(UiText.Plain("Saved"))
            controller.warning(R.string.catalog_ebook_not_supported)
            controller.error(UiText.Plural(R.plurals.downloads_delete_failed, 2))
            assertEquals(
                listOf(
                    SnackbarMessage(UiText.Resource(R.string.catalog_offline), SnackbarType.INFO),
                    SnackbarMessage(UiText.Plain("Saved"), SnackbarType.SUCCESS),
                    SnackbarMessage(UiText.Resource(R.string.catalog_ebook_not_supported), SnackbarType.WARNING),
                    SnackbarMessage(UiText.Plural(R.plurals.downloads_delete_failed, 2), SnackbarType.ERROR),
                ),
                controller.messages.take(4).toList(),
            )
        }

    @Test
    fun `clearing drops the messages still waiting, and later ones still arrive`() =
        runTest {
            val controller = SnackbarController()
            controller.show(SnackbarMessage(UiText.Plain("Marked finished"), action = SnackbarAction(UiText.Plain("Undo")) { }))
            controller.clear()
            controller.info(UiText.Plain("Signed in"))
            assertEquals(UiText.Plain("Signed in"), controller.messages.first().text)
            assertEquals(1, controller.clears.value)
        }

    @Test
    fun `news of the moment shows only while a host is on screen, and isn't kept for later`() =
        runTest {
            val controller = SnackbarController()
            controller.showIfOnScreen(SnackbarMessage(UiText.Plain("Moved to 1:00")))
            val leave = CompletableDeferred<Unit>()
            val host = launch { controller.whileOnScreen { leave.await() } }
            runCurrent()
            controller.showIfOnScreen(SnackbarMessage(UiText.Plain("Moved to 2:00")))
            leave.complete(Unit)
            host.join()
            controller.showIfOnScreen(SnackbarMessage(UiText.Plain("Moved to 3:00")))
            controller.info(UiText.Plain("Signed in"))
            assertEquals(
                listOf(UiText.Plain("Moved to 2:00"), UiText.Plain("Signed in")),
                controller.messages
                    .take(2)
                    .toList()
                    .map { it.text },
            )
        }
}
