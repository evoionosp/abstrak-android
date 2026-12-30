package org.evoionosp.abstrak.presentation.auth

import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.AndroidComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasImeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.CompletableDeferred
import org.evoionosp.abstrak.domain.auth.model.AuthError
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.auth.repository.AuthRepository
import org.evoionosp.abstrak.domain.auth.usecase.LoginUseCase
import org.evoionosp.abstrak.domain.server.ServerUrlValidator
import org.evoionosp.abstrak.domain.server.model.ServerCheckResult
import org.evoionosp.abstrak.domain.server.model.ServerStatus
import org.evoionosp.abstrak.domain.server.repository.ServerRepository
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
import org.evoionosp.abstrak.presentation.ui.form.keepKeyboardBetweenTextFields
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The sign-in screen with the keyboard up: the field being typed in and its step's button (Connect, or Login) show
 * whole above the keyboard, the space above them giving way, not only the field. A short window stands for the space
 * the keyboard leaves, or a keyboard comes up as Android reports one: an inset at the window's bottom.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h380dp")
class AuthScreenKeyboardTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var state by mutableStateOf(SERVER_STEP)
    private lateinit var view: View
    private var statusBarPx = 0
    private var keyboardPx = 0

    private fun string(id: Int) = composeRule.activity.getString(id)

    private fun show(
        fontScale: Float = 1f,
        content: @Composable () -> Unit,
    ) {
        composeRule.setContent {
            view = LocalView.current
            AbstrakTheme(themePreference = ThemePreference.LIGHT, animateColors = false) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale), content = content)
            }
        }
        composeRule.waitForIdle()
    }

    private fun showScreen(
        first: AuthUiState,
        fontScale: Float = 1f,
    ) {
        state = first
        show(fontScale) { AuthScreen(state = state, onAction = {}, onOpenSettings = {}, onOpenServerConnection = {}) }
    }

    private fun field(label: Int) = composeRule.onNode(hasSetTextAction() and hasText(string(label)))

    private fun button(label: Int) = composeRule.onNode(hasClickAction() and hasText(string(label)))

    private fun focus(label: Int) {
        field(label).requestFocus()
        composeRule.waitForIdle()
    }

    /** The keyboard comes up [height] tall, in steps as it slides in, under a status bar. */
    private fun showKeyboard(height: Dp) {
        statusBarPx = with(composeRule.density) { STATUS_BAR.roundToPx() }
        val full = with(composeRule.density) { height.roundToPx() }
        listOf(full / 4, full / 2, full * 3 / 4, full).forEach { step ->
            keyboardPx = step
            val insets =
                WindowInsetsCompat
                    .Builder()
                    .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, statusBarPx, 0, 0))
                    .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, step))
                    .setVisible(WindowInsetsCompat.Type.ime(), true)
                    .build()
            composeRule.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(view, insets) }
            composeRule.waitForIdle()
        }
    }

    private fun SemanticsNodeInteraction.bounds(): Rect = fetchSemanticsNode().let { Rect(it.positionInRoot, it.size.toSize()) }

    /** Where the window starts showing the screen: its top, or the status bar's bottom. */
    private fun visibleTop(): Float = statusBarPx.toFloat()

    /** Where the window stops showing the screen: its bottom, or the keyboard's top. */
    private fun visibleBottom(): Float =
        composeRule
            .onRoot()
            .fetchSemanticsNode()
            .size.height - keyboardPx.toFloat()

    private fun assertWhole(
        what: String,
        node: SemanticsNodeInteraction,
    ) {
        val bounds = node.bounds()
        val top = visibleTop()
        val bottom = visibleBottom()
        assertTrue("$what shows whole, from $top to $bottom: $bounds", bounds.top >= top - EPSILON && bounds.bottom <= bottom + EPSILON)
    }

    @Test
    fun `the server address focused shows Connect too, at 100 percent text`() = assertServerStep(fontScale = 1f)

    @Test
    fun `the server address focused shows Connect too, at 200 percent text`() = assertServerStep(fontScale = 2f)

    private fun assertServerStep(fontScale: Float) {
        showScreen(SERVER_STEP, fontScale)
        focus(R.string.server_url_label)
        assertWhole("the server address", field(R.string.server_url_label))
        assertWhole("Connect", button(R.string.check_server))
    }

    @Test
    fun `the username focused shows Login too, at 100 percent text`() = assertCredentials(R.string.username_label, fontScale = 1f)

    @Test
    fun `the username focused shows Login too, at 200 percent text`() = assertCredentials(R.string.username_label, fontScale = 2f)

    @Test
    fun `the password focused shows Login too, at 100 percent text`() = assertCredentials(R.string.password_label, fontScale = 1f)

    @Test
    fun `the password focused shows Login too, at 200 percent text`() = assertCredentials(R.string.password_label, fontScale = 2f)

    private fun assertCredentials(
        label: Int,
        fontScale: Float,
    ) {
        showScreen(CREDENTIALS_STEP, fontScale)
        focus(label)
        assertWhole("the focused field", field(label))
        assertWhole("Login", button(R.string.login_button))
    }

    @Config(qualifiers = "w411dp-h891dp")
    @Test
    fun `the keyboard sliding up under the focused username brings Login up above it`() {
        showScreen(CREDENTIALS_STEP)
        focus(R.string.username_label)
        showKeyboard(400.dp)
        assertWhole("the username", field(R.string.username_label))
        assertWhole("Login", button(R.string.login_button))
    }

    @Config(qualifiers = "w411dp-h891dp")
    @Test
    fun `the username's Next moves to the password with Login still above the keyboard`() {
        showScreen(CREDENTIALS_STEP)
        focus(R.string.username_label)
        showKeyboard(400.dp)
        field(R.string.username_label).performImeAction()
        composeRule.waitForIdle()
        assertWhole("the password", field(R.string.password_label))
        assertWhole("Login", button(R.string.login_button))
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Config(qualifiers = "w891dp-h411dp-land")
    @Test
    fun `the username's Next moves to the password and never tells the keyboard to hide`() {
        val outOfFrame = AndroidComposeUiFlags.isOutOfFrameSchedulerForTextInputEventsEnabled
        try {
            // as the app does when it starts
            keepKeyboardBetweenTextFields()
            showScreen(CREDENTIALS_STEP)
            focus(R.string.username_label)
            // Robolectric starts the next field's input at once and has no full-screen keyboard, so the keyboard hiding in
            // landscape doesn't happen here: this pins focus moving, and the app never hiding the keyboard itself
            val keyboard = shadowOf(composeRule.activity.getSystemService(InputMethodManager::class.java))
            assertTrue("the keyboard is up for the username", keyboard.isSoftInputVisible)
            val shown = mutableListOf<Boolean>()
            keyboard.setSoftInputVisibilityHandler { shown += it }
            field(R.string.username_label).performImeAction()
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(1_000)
            field(R.string.password_label).assertIsFocused()
            assertFalse("the keyboard was told to hide on the way: $shown", false in shown)
            assertTrue("the keyboard is up for the password", keyboard.isSoftInputVisible)
        } finally {
            AndroidComposeUiFlags.isOutOfFrameSchedulerForTextInputEventsEnabled = outOfFrame
        }
    }

    /**
     * A keyboard that leaves room for the password and Login with 8 dp to spare, less than the card's padding under
     * Login, so the card's end doesn't fit.
     */
    private fun showKeyboardLeavingRoomForPasswordAndLogin() {
        val needed = button(R.string.login_button).bounds().bottom - field(R.string.password_label).bounds().top
        val root =
            composeRule
                .onRoot()
                .fetchSemanticsNode()
                .size.height
        val room = needed + with(composeRule.density) { 8.dp.toPx() }
        showKeyboard(with(composeRule.density) { (root - STATUS_BAR.toPx() - room).toDp() })
    }

    @Config(qualifiers = "w891dp-h411dp-land")
    @Test
    fun `in landscape, with room for the password and Login, Next shows both whole`() {
        showScreen(CREDENTIALS_STEP)
        focus(R.string.username_label)
        showKeyboardLeavingRoomForPasswordAndLogin()
        field(R.string.username_label).performImeAction()
        composeRule.waitForIdle()
        assertWhole("the password", field(R.string.password_label))
        assertWhole("Login", button(R.string.login_button))
    }

    @Config(qualifiers = "w891dp-h411dp-land")
    @Test
    fun `in landscape, with room for the password and Login, focusing the password shows both whole`() {
        showScreen(CREDENTIALS_STEP)
        showKeyboardLeavingRoomForPasswordAndLogin()
        focus(R.string.password_label)
        assertWhole("the password", field(R.string.password_label))
        assertWhole("Login", button(R.string.login_button))
    }

    @Test
    fun `an error showing under the server address keeps Connect in view`() {
        showScreen(SERVER_STEP)
        focus(R.string.server_url_label)
        state = SERVER_STEP.copy(baseUrl = "abs example", isBaseUrlValid = false)
        composeRule.waitForIdle()
        composeRule.onNode(hasText(string(R.string.error_invalid_base_url))).assertExists()
        assertWhole("the server address with its error", field(R.string.server_url_label))
        assertWhole("Connect", button(R.string.check_server))
    }

    @Config(qualifiers = "w891dp-h411dp-land")
    @Test
    fun `with no room for both, the focused field shows whole at the top and Connect as much as fits under it`() {
        showScreen(SERVER_STEP, fontScale = 2f)
        focus(R.string.server_url_label)
        showKeyboard(260.dp)
        val address = field(R.string.server_url_label).bounds()
        val connect = button(R.string.check_server).bounds()
        val bottom = visibleBottom()
        assertTrue("too little room for both: $address, $connect, $bottom", connect.bottom - address.top > bottom - visibleTop())
        assertWhole("the server address", field(R.string.server_url_label))
        assertEquals("the server address at the top", visibleTop(), address.top, EPSILON)
        assertTrue("part of Connect shows: $connect, $bottom", connect.top < bottom)
    }

    @Config(qualifiers = "w411dp-h891dp")
    @Test
    fun `with room for the whole step, a focused field moves nothing`() {
        showScreen(CREDENTIALS_STEP)
        val title = composeRule.onNode(hasText(string(R.string.auth_app_title))).bounds()
        focus(R.string.password_label)
        assertEquals(title, composeRule.onNode(hasText(string(R.string.auth_app_title))).bounds())
    }

    @Config(qualifiers = "w411dp-h891dp")
    @Test
    fun `the server address's Done connects, once while the check is out`() {
        val answer = CompletableDeferred<Unit>()
        val server = HeldServerRepository(answer)
        show { AuthRoute(onOpenSettings = {}, onOpenServerConnection = {}, viewModel = authViewModel(server)) }
        field(R.string.server_url_label).assert(hasImeAction(ImeAction.Done)).performTextInput(HOST)
        repeat(2) {
            field(R.string.server_url_label).performImeAction()
            composeRule.waitForIdle()
        }
        assertEquals(1, server.pings)
        answer.complete(Unit)
        composeRule.waitForIdle()
        field(R.string.username_label).assertExists()
    }

    @Config(qualifiers = "w411dp-h891dp")
    @Test
    fun `the password's Done logs in, once while the sign-in is out`() {
        val answer = CompletableDeferred<Unit>()
        val auth = HeldAuthRepository(answer)
        show { AuthRoute(onOpenSettings = {}, onOpenServerConnection = {}, viewModel = authViewModel(FakeServerRepository(), auth)) }
        field(R.string.server_url_label).performTextInput(HOST)
        button(R.string.check_server).performClick()
        composeRule.waitForIdle()
        field(R.string.username_label).performTextInput("listener")
        field(R.string.password_label).assert(hasImeAction(ImeAction.Done)).performTextInput("secret")
        repeat(2) {
            field(R.string.password_label).performImeAction()
            composeRule.waitForIdle()
        }
        assertEquals(1, auth.logins)
        answer.complete(Unit)
        composeRule.waitForIdle()
    }

    private fun authViewModel(
        server: ServerRepository,
        auth: AuthRepository = HeldAuthRepository(CompletableDeferred()),
    ): AuthViewModel {
        val sessionStore = FakeSessionStore(initialSession = null)
        return AuthViewModel(
            serverPingUseCase = ServerPingUseCase(server),
            serverHealthCheckUseCase = ServerHealthCheckUseCase(server),
            loginUseCase = LoginUseCase(auth),
            saveSessionUseCase = testSaveSessionUseCase(sessionStore),
            observeLastServerUrlUseCase = ObserveLastServerUrlUseCase(sessionStore),
            serverUrlValidator = ServerUrlValidator { it == "https://$HOST" },
            snackbar = SnackbarController(),
            localNetworkAccess = FakeLocalNetworkAccess(),
        )
    }

    private companion object {
        const val HOST = "abs.example.com"
        const val EPSILON = 0.5f
        val STATUS_BAR = 24.dp

        val SERVER_STEP = AuthUiState(protocol = "https://", baseUrl = HOST, isBaseUrlValid = true)

        val CREDENTIALS_STEP =
            SERVER_STEP.copy(
                showLoginFields = true,
                serverStatus =
                    ServerStatus(
                        app = "audiobookshelf",
                        serverVersion = "2.20.0",
                        isInit = true,
                        language = "en-us",
                        authMethods = listOf("local"),
                        authLoginCustomMessage = "",
                    ),
                verifiedBaseUrl = "https://$HOST",
            )
    }
}

/** A server whose ping answers once [answer] completes, counting the pings. */
private class HeldServerRepository(
    private val answer: CompletableDeferred<Unit>,
) : ServerRepository by FakeServerRepository() {
    var pings = 0
        private set

    override suspend fun ping(baseUrl: String): ServerCheckResult<Boolean> {
        pings++
        answer.await()
        return ServerCheckResult.Success(true)
    }
}

/** Turns every sign-in down once [answer] completes, counting the sign-ins. */
private class HeldAuthRepository(
    private val answer: CompletableDeferred<Unit>,
) : AuthRepository {
    var logins = 0
        private set

    override suspend fun login(
        baseUrl: String,
        username: String,
        password: String,
    ): LoginResult {
        logins++
        answer.await()
        return LoginResult.Failure(AuthError.HTTP, code = 401)
    }

    override suspend fun refreshSession(
        baseUrl: String,
        refreshToken: String,
    ): LoginResult = LoginResult.Failure(AuthError.UNEXPECTED)
}
