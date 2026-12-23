package com.tmplayer.ui.auth

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.data.AuthState
import com.tmplayer.data.Country
import com.tmplayer.i18n.L
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * SI-1: a Bangladesh number typed with its calling code but no plus. The line under the fields
 * says what is sent, and that is what goes to Telegram. All numbers are made up.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class PhoneNumberSentTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val sent = mutableListOf<String>()
    private val bd = Country("BD", "Bangladesh", listOf("880"))

    /** Telegram's list and guess, put where the pane reads them: there is no TDLib in a test. */
    private fun prefetched(value: PrefetchedCountry) {
        val prefetcher = CountryPrefetch::class.java.getDeclaredField("prefetcher").apply { isAccessible = true }.get(CountryPrefetch)
        @Suppress("UNCHECKED_CAST")
        val state = prefetcher.javaClass.getDeclaredField("_state").apply { isAccessible = true }.get(prefetcher) as MutableStateFlow<PrefetchedCountry>
        state.value = value
    }

    @Before
    fun seed() = prefetched(PrefetchedCountry(listOf(bd), bd, PrefetchedCountry.Source.Telegram))

    @After
    fun tearDown() {
        prefetched(PrefetchedCountry())
        FormFactor.override(false)
    }

    private fun show(tv: Boolean) {
        FormFactor.override(tv)
        rule.setContent {
            TmMaterialTheme(dark = true) {
                Surface(Modifier.fillMaxSize(), color = Tone.background, contentColor = Tone.text) {
                    LoginScreen(state = AuthState.Phone(), onSubmitPassword = {}, submitError = null, onSubmitPhoneNumber = { sent += it })
                }
            }
        }
        rule.waitForIdle()
    }

    private fun line() = SignInWords.sentLine("+880 1700000000")

    private fun shot(name: String) {
        val out = System.getenv("TMPLAYER_SHOTS")?.takeIf { it.isNotBlank() } ?: return
        val bitmap = rule.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap()
        File(out).apply { mkdirs() }.resolve(name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-port-night-xhdpi")
    fun `the phone sends the number its line shows`() {
        show(tv = false)
        // The dial code field comes first, the number second.
        rule.onAllNodes(hasSetTextAction())[1].performTextReplacement("8801700000000")
        rule.waitForIdle()
        rule.onNodeWithText(line()).assertExists()
        shot("signin-sent-phone.png")
        rule.onNode(hasText(L.loginSendCode) and hasClickAction()).performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(listOf("+8801700000000"), sent)
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `the television shows the line when its field differs, and sends the line`() {
        show(tv = true)
        rule.onNode(hasSetTextAction()).performTextReplacement("+8808801700000000")
        rule.waitForIdle()
        rule.onNodeWithText(line()).assertExists()
        shot("signin-sent-tv.png")
        rule.onNode(hasText(L.loginSendCode) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        assertEquals(listOf("+8801700000000"), sent)
    }
}
