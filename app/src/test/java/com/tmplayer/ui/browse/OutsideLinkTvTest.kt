package com.tmplayer.ui.browse

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.ChatInfo
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SponsoredItem
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.update.rememberOutsideLink
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A4: on a television an ad's button, and a chat's Open in Telegram, launch nothing: they show the
 * address as a QR code, and Back leaves the remote where it was.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class OutsideLinkTvTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    /** A remote: a plain clickable, as the ad's buttons are, takes no focus in touch mode. */
    private val remote = object : InputModeManager {
        override val inputMode = InputMode.Keyboard
        override fun requestInputMode(inputMode: InputMode) = false
    }

    @After
    fun tearDown() = FormFactor.override(false)

    private var presses = 0

    private val ad = SponsoredItem(
        messageId = 1, label = "Sponsored", title = "Harbour", text = "Words", buttonText = "Visit",
        sponsorInfo = "", additionalInfo = "", sponsorUrl = "https://example.org/offer",
        canBeReported = false, miniThumbnail = null, thumbnailFileId = 0,
    )

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        rule.waitForIdle()
    }

    private fun pressThenBack(button: String, address: String) {
        val node = rule.onNodeWithText(button)
        node.performSemanticsAction(SemanticsActions.RequestFocus)
        idle()
        node.assertIsFocused()
        rule.onNodeWithText(address).assertDoesNotExist()
        node.performKeyInput { pressKey(Key.DirectionCenter) }
        idle()
        rule.onNodeWithText(address).assertExists()
        assertNull(shadowOf(rule.activity.application).nextStartedActivity)
        // Back goes to the window the card is in, which is the one holding Close.
        val window = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        rule.runOnUiThread { window.onBackPressed() }
        idle()
        rule.onNodeWithText(address).assertDoesNotExist()
        node.assertIsFocused()
    }

    @Test
    fun `an ad's press opens the code and Back returns to the ad`() {
        FormFactor.override(true)
        rule.setContent {
            TmMaterialTheme(dark = true) {
                CompositionLocalProvider(LocalInputModeManager provides remote) {
                    val open = rememberOutsideLink("the sponsor's page") {}
                    SponsoredCard(ad, onFullyVisible = {}, onOpen = { presses++; open(ad.sponsorUrl) }, onOpenMedia = {}, onReport = {})
                }
            }
        }
        assertEquals("Telegram hears of a click only from a press", 0, presses)
        pressThenBack("Visit", "example.org/offer")
        assertEquals(1, presses)
    }

    @Test
    fun `a chat's Open in Telegram shows its code`() {
        FormFactor.override(true)
        val info = ChatInfo(
            summary = ChatSummary(id = 1, title = "Harbour", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel),
            bigPhotoFileId = 0, username = "harbour", about = null, memberCount = null, canJoin = true,
        )
        rule.setContent { TmMaterialTheme(dark = true) { JoinChatButton(info) } }
        pressThenBack("Open in Telegram", "t.me/harbour")
    }
}
