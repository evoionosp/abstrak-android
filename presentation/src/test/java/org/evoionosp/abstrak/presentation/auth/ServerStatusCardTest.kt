package org.evoionosp.abstrak.presentation.auth

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.CompletableDeferred
import org.evoionosp.abstrak.domain.auth.model.AuthError
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.auth.repository.AuthRepository
import org.evoionosp.abstrak.domain.auth.usecase.LoginUseCase
import org.evoionosp.abstrak.domain.server.ServerUrlValidator
import org.evoionosp.abstrak.domain.server.model.ServerStatus
import org.evoionosp.abstrak.domain.server.usecase.ServerHealthCheckUseCase
import org.evoionosp.abstrak.domain.server.usecase.ServerPingUseCase
import org.evoionosp.abstrak.domain.session.usecase.ObserveLastServerUrlUseCase
import org.evoionosp.abstrak.domain.testing.FakeLocalNetworkAccess
import org.evoionosp.abstrak.domain.testing.FakeServerRepository
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.testSaveSessionUseCase
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The card that shows the checked server on the sign-in screen: the whole card is the one way back to the server's address. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class ServerStatusCardTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var fontScale by mutableStateOf(1f)

    private fun string(id: Int) = composeRule.activity.getString(id)

    private val serverLabel get() = composeRule.activity.getString(R.string.server_label, STATUS.app, STATUS.serverVersion)
    private val languageLabel get() = composeRule.activity.getString(R.string.language_label, STATUS.language)

    private fun show(content: @Composable () -> Unit) {
        composeRule.setContent {
            AbstrakTheme(themePreference = ThemePreference.LIGHT, animateColors = false) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale), content = content)
            }
        }
        composeRule.waitForIdle()
    }

    private val isButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    /** What TalkBack says a double tap does. */
    private fun clickLabelled(label: String) =
        SemanticsMatcher("a click labelled \"$label\"") { it.config.getOrNull(SemanticsActions.OnClick)?.label == label }

    private val isCard get() = isButton and clickLabelled(string(R.string.auth_change_server))

    private fun card() = composeRule.onNode(isCard)

    private fun addressField() = composeRule.onNode(hasSetTextAction() and hasText(string(R.string.server_url_label)))

    @Test
    fun `the card shows the server's details and no edit icon or any other icon`() {
        show { ServerStatusCard(state = CHECKED, onClick = {}) }
        composeRule.onNode(hasText(CHECKED_URL), useUnmergedTree = true).assertExists()
        composeRule.onNode(hasText(serverLabel), useUnmergedTree = true).assertExists()
        composeRule.onNode(hasText(languageLabel), useUnmergedTree = true).assertExists()
        composeRule
            .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription), useUnmergedTree = true)
            .assertCountEquals(0)
        composeRule
            .onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Image), useUnmergedTree = true)
            .assertCountEquals(0)
    }

    @Test
    fun `TalkBack finds one button, the whole card, which reads the server's details and says it changes the server`() {
        show { ServerStatusCard(state = CHECKED, onClick = {}) }
        composeRule.onAllNodes(isButton).assertCountEquals(1)
        composeRule.onAllNodes(hasClickAction()).assertCountEquals(1)
        card()
            .assertIsEnabled()
            .assert(hasText(CHECKED_URL))
            .assert(hasText(serverLabel))
            .assert(hasText(languageLabel))
        val cardBounds = card().fetchSemanticsNode().dpBounds()
        composeRule
            .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .forEach { assertTrue("${it.name()} is on the card", cardBounds.contains(it.dpBounds())) }
    }

    @Test
    fun `a tap anywhere on the card changes the server, where the edit icon was too`() {
        var taps = 0
        show { ServerStatusCard(state = CHECKED, onClick = { taps++ }) }
        card().performTouchInput { click(topRight + Offset(-24.dp.toPx(), 24.dp.toPx())) }
        card().performTouchInput { click(center) }
        card().performTouchInput { click(bottomLeft + Offset(16.dp.toPx(), -8.dp.toPx())) }
        card().performClick()
        assertEquals(4, taps)
    }

    @Test
    fun `a tap on the card goes back to the server address, filled in to change it`() {
        show { AuthRoute(onOpenSettings = {}, onOpenServerConnection = {}, viewModel = authViewModel()) }
        connect()
        card().performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodes(isCard).assertCountEquals(0)
        addressField().assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(HOST)))
        composeRule.onNode(hasText(HTTPS_LABEL) and hasClickAction()).assertIsSelected()
        composeRule.onNode(hasText(string(R.string.check_server)) and hasClickAction()).assertIsEnabled()
    }

    @Test
    fun `while a sign-in is out the card is off and a tap on it does nothing, and once it ends the card works again`() {
        val answer = CompletableDeferred<Unit>()
        show { AuthRoute(onOpenSettings = {}, onOpenServerConnection = {}, viewModel = authViewModel(RefusingAuthRepository(answer))) }
        connect()
        composeRule.onNode(hasSetTextAction() and hasText(string(R.string.username_label))).performTextInput("user")
        composeRule.onNode(hasSetTextAction() and hasText(string(R.string.password_label))).performTextInput("pass")
        composeRule.onNode(hasText(string(R.string.login_button)) and hasClickAction()).performClick()
        composeRule.waitForIdle()
        card().assertIsNotEnabled()
        card().performClick()
        composeRule.waitForIdle()
        card().assertIsNotEnabled()
        addressField().assertDoesNotExist()
        answer.complete(Unit)
        composeRule.waitForIdle()
        card().assertIsEnabled().performClick()
        composeRule.waitForIdle()
        addressField().assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(HOST)))
    }

    @Test
    fun `a card shown while signing in is off, and a tap on it does nothing`() {
        var taps = 0
        show { ServerStatusCard(state = CHECKED.copy(isLoggingIn = true), onClick = { taps++ }) }
        card().assertIsNotEnabled()
        card().performClick()
        assertEquals(0, taps)
    }

    @Config(qualifiers = "w320dp-h2400dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun `on a narrow phone a long address takes at most two lines, ends in an ellipsis, and overlaps nothing, at 100 and 200 percent text`() {
        show { AuthScreen(state = LONG, onAction = {}, onOpenSettings = {}, onOpenServerConnection = {}) }
        listOf(1f, 2f).forEach { scale ->
            fontScale = scale
            composeRule.waitForIdle()
            val where = "at ${scale}x"
            val card = card().fetchSemanticsNode().dpBounds()
            val inside = DpRect(card.left + CARD_PADDING, card.top + CARD_PADDING, card.right - CARD_PADDING, card.bottom - CARD_PADDING)
            val address = composeRule.onNode(hasText(LONG_URL), useUnmergedTree = true)
            val addressBounds = address.fetchSemanticsNode().dpBounds()
            assertEquals("starts at the card's padding $where", inside.left.value, addressBounds.left.value, 0.5f)
            assertEquals("ends at the card's padding $where", inside.right.value, addressBounds.right.value, 0.5f)
            val layout = address.textLayout()
            assertTrue("at most two lines $where", layout.lineCount <= 2)
            if (scale == 2f) {
                assertEquals("too long for two lines $where", 2, layout.lineCount)
                assertTrue("ends in an ellipsis $where", layout.isLineEllipsized(1))
            }
            val onCard = nodesWhere(hasTextOn and hasAnyAncestor(isCard))
            assertEquals(where, 4, onCard.size)
            onCard.forEach { (text, bounds) -> assertTrue("$text inside the card's padding $where", inside.contains(bounds)) }
            nodesWhere(showsOrActs and !isCard and !hasText(LONG_URL)).forEach { (other, bounds) ->
                assertFalse("the address clear of $other $where", bounds.overlaps(addressBounds))
            }
            val offCard = nodesWhere(showsOrActs and !isCard and !hasAnyAncestor(isCard))
            assertTrue(where, offCard.isNotEmpty())
            offCard.forEach { (other, bounds) -> assertFalse("$other clear of the card $where", bounds.overlaps(card)) }
            val texts = nodesWhere(hasTextOn)
            texts.forEachIndexed { i, (text, bounds) ->
                texts.drop(i + 1).forEach { (other, otherBounds) ->
                    assertFalse("$text clear of $other $where", bounds.overlaps(otherBounds))
                }
            }
        }
    }

    /** Checks the server [HOST] through the address entry, which brings up the card. */
    private fun connect() {
        addressField().performTextInput(HOST)
        composeRule.onNode(hasText(string(R.string.check_server)) and hasClickAction()).performClick()
        composeRule.waitForIdle()
        card().assertIsEnabled()
        addressField().assertDoesNotExist()
    }

    private fun authViewModel(authRepository: AuthRepository = RefusingAuthRepository()): AuthViewModel {
        val sessionStore = FakeSessionStore(initialSession = null)
        val serverRepository = FakeServerRepository()
        return AuthViewModel(
            serverPingUseCase = ServerPingUseCase(serverRepository),
            serverHealthCheckUseCase = ServerHealthCheckUseCase(serverRepository),
            loginUseCase = LoginUseCase(authRepository),
            saveSessionUseCase = testSaveSessionUseCase(sessionStore),
            observeLastServerUrlUseCase = ObserveLastServerUrlUseCase(sessionStore),
            serverUrlValidator = ServerUrlValidator { it == CHECKED_URL },
            snackbar = SnackbarController(),
            localNetworkAccess = FakeLocalNetworkAccess(),
        )
    }

    private val hasTextOn = SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)

    /** Whatever shows something or takes a tap: text, an icon, a field, a button. */
    private val showsOrActs =
        hasTextOn or
            SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription) or
            SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText) or
            hasClickAction()

    /** Each node [matcher] picks, named, with where it is: unclipped, so text the card cut off would still count. */
    private fun nodesWhere(matcher: SemanticsMatcher): List<Pair<String, DpRect>> =
        composeRule
            .onAllNodes(matcher, useUnmergedTree = true)
            .fetchSemanticsNodes()
            .map { it.name() to it.dpBounds() }

    private fun SemanticsNode.name(): String =
        config.getOrNull(SemanticsProperties.Text)?.joinToString()
            ?: config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
            ?: config.getOrNull(SemanticsProperties.EditableText)?.let { "the field with \"$it\"" }
            ?: "a button"

    private fun SemanticsNode.dpBounds(): DpRect =
        with(composeRule.density) {
            val bounds = Rect(positionInRoot, size.toSize())
            DpRect(bounds.left.toDp(), bounds.top.toDp(), bounds.right.toDp(), bounds.bottom.toDp())
        }

    private fun SemanticsNodeInteraction.textLayout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        return results.first()
    }

    private fun DpRect.contains(other: DpRect): Boolean =
        other.left >= left - EPSILON && other.top >= top - EPSILON && other.right <= right + EPSILON && other.bottom <= bottom + EPSILON

    private fun DpRect.overlaps(other: DpRect): Boolean =
        left < other.right - EPSILON && other.left < right - EPSILON && top < other.bottom - EPSILON && other.top < bottom - EPSILON

    private companion object {
        const val HOST = "abs.example.com"
        const val CHECKED_URL = "https://$HOST"
        const val HTTPS_LABEL = "HTTPS://"
        const val LONG_HOST = "audiobookshelf.family-media-server.example.com:13378/audiobookshelf"
        const val LONG_URL = "https://$LONG_HOST"
        val CARD_PADDING = 16.dp
        val EPSILON: Dp = 0.5.dp

        val STATUS =
            ServerStatus(
                app = "audiobookshelf",
                serverVersion = "2.20.0",
                isInit = true,
                language = "en-us",
                authMethods = listOf("local"),
                authLoginCustomMessage = "",
            )

        val CHECKED =
            AuthUiState(
                protocol = "https://",
                baseUrl = HOST,
                isBaseUrlValid = true,
                showLoginFields = true,
                serverStatus = STATUS,
                verifiedBaseUrl = CHECKED_URL,
            )

        val LONG =
            CHECKED.copy(
                baseUrl = LONG_HOST,
                verifiedBaseUrl = LONG_URL,
                serverStatus = STATUS.copy(authLoginCustomMessage = "Welcome to the <b>family library</b>. Ask the admin for an account."),
            )
    }
}

/** Turns every sign-in down, once [answer] completes: until then the sign-in is out. */
private class RefusingAuthRepository(
    private val answer: CompletableDeferred<Unit> = CompletableDeferred(Unit),
) : AuthRepository {
    override suspend fun login(
        baseUrl: String,
        username: String,
        password: String,
    ): LoginResult {
        answer.await()
        return LoginResult.Failure(AuthError.HTTP, code = 401)
    }

    override suspend fun refreshSession(
        baseUrl: String,
        refreshToken: String,
    ): LoginResult = LoginResult.Failure(AuthError.UNEXPECTED)
}
