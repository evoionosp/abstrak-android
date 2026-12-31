package org.evoionosp.abstrak.presentation.settings

import android.app.Activity
import android.security.KeyChain
import android.security.KeyChainAliasCallback
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.testing.CapturingTree
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import timber.log.Timber

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClientCertificatePickerTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()
    private val logged = CapturingTree()
    private val picked = mutableListOf<String>()

    /** What Android's picker answers with; null when it's dismissed, or has nothing to pick. */
    private var alias: String? = null

    @Before
    fun setUp() {
        ShownErrors.forgetAll()
        Timber.plant(logged)
        mockkStatic(KeyChain::class)
        every { KeyChain.choosePrivateKeyAlias(any<Activity>(), any(), any(), any(), any(), any<Int>(), any()) } answers {
            secondArg<KeyChainAliasCallback>().alias(alias)
        }
    }

    @After
    fun tearDown() {
        unmockkStatic(KeyChain::class)
        Timber.uproot(logged)
    }

    @Test
    fun `a certificate picked is handed on, with nothing to say`() {
        alias = "phone"
        pick()
        assertEquals(listOf("phone"), picked)
        assertNull(ShadowToast.getLatestToast())
        assertEquals(emptyList<String>(), breadcrumbs())
    }

    @Test
    fun `none picked says where certificates come from, and leaves a breadcrumb`() {
        pick()
        assertEquals(emptyList<String>(), picked)
        assertEquals(composeRule.activity.getString(R.string.server_connection_client_cert_not_chosen), ShadowToast.getTextOfLatestToast())
        assertEquals(listOf("Showed warning NO_CERTIFICATE_CHOSEN on Client certificate"), breadcrumbs())
    }

    private fun pick() {
        lateinit var picker: (String?) -> Unit
        composeRule.setContent { picker = rememberClientCertificatePicker { picked += it } }
        composeRule.runOnIdle { picker(null) }
        composeRule.waitForIdle()
    }

    private fun breadcrumbs() = logged.entries.filter { it.priority == Log.INFO }.map { it.message }
}
