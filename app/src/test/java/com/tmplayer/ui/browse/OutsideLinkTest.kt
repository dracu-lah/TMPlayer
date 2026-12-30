package com.tmplayer.ui.browse

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import com.tmplayer.data.ChatInfo
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SponsoredItem
import com.tmplayer.online.MetaTrailer
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.online.openTrailerOutside
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.update.LinkQrDialog
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A4: on a television an ad's button and a chat's Open in Telegram launch nothing: they show the
 * address as a QR code. A phone opens it. Telegram hears of an ad's click once, from a press.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class OutsideLinkTest {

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

    /** Every click Telegram was told of. */
    private val clicks = mutableListOf<Long>()

    private val ad = SponsoredItem(
        messageId = 1, label = "Sponsored", title = "Harbour", text = "Words", buttonText = "Visit",
        sponsorInfo = "", additionalInfo = "", sponsorUrl = "https://example.org/offer",
        canBeReported = false, miniThumbnail = null, thumbnailFileId = 0,
    )

    /** The ad as the grid wires it: [clicks] stands for TDLib, which accepts at once. */
    @Composable
    private fun Ad() {
        val press = rememberSponsorPress(
            click = { item, _, onSuccess, _ -> clicks += item.messageId; onSuccess() },
            onFailure = {},
        )
        SponsoredCard(ad, onFullyVisible = {}, onOpen = { press(ad, false) }, onOpenMedia = {}, onReport = {})
    }

    private fun started(): String? = shadowOf(rule.activity.application).nextStartedActivity?.dataString

    private val info = ChatInfo(
        summary = ChatSummary(id = 1, title = "Harbour", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel),
        bigPhotoFileId = 0, username = "harbour", about = null, memberCount = null, canJoin = true,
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
        assertNull(started())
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
            TmMaterialTheme(dark = true) { CompositionLocalProvider(LocalInputModeManager provides remote) { Ad() } }
        }
        idle()
        assertEquals("nothing before a press", emptyList<Long>(), clicks)
        pressThenBack("Visit", "example.org/offer")
        assertEquals(listOf(1L), clicks)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w400dp-h800dp-port-xhdpi")
    fun `a phone's press opens the ad's address, and Telegram hears of it once`() {
        rule.setContent { TmMaterialTheme(dark = true) { Ad() } }
        idle()
        assertEquals(emptyList<Long>(), clicks)
        assertNull(started())
        rule.onNodeWithText("Visit").performClick()
        idle()
        assertEquals(listOf(1L), clicks)
        assertEquals("https://example.org/offer", started())
    }

    @Test
    fun `a link sheet's Open in Telegram shows its code`() {
        FormFactor.override(true)
        lateinit var flow: LinkFlow
        rule.setContent {
            TmMaterialTheme(dark = true) {
                flow = rememberLinkFlow(onPlay = { _, _ -> }, onOpenChat = {})
                val step by flow.step.collectAsState()
                step?.let { LinkStepSheet(it, flow) }
            }
        }
        // The answer TDLib would give for a public chat the account is not in.
        @Suppress("UNCHECKED_CAST")
        val step = LinkFlow::class.java.getDeclaredField("_step").apply { isAccessible = true }.get(flow) as MutableStateFlow<LinkStep?>
        step.value = LinkStep.Public(info)
        idle()
        rule.onNodeWithText("Open in Telegram").performClick()
        idle()
        rule.onNodeWithText("t.me/harbour").assertExists()
        assertNull(started())
    }

    @Test
    fun `a very long address leaves Close on the screen`() {
        FormFactor.override(true)
        val long = "https://example.org/" + "a".repeat(5_000)
        rule.setContent { TmMaterialTheme(dark = true) { LinkQrDialog(url = long, what = "the page", onClose = {}) } }
        idle()
        rule.onNodeWithText("Close").assertIsDisplayed()
    }

    @Test
    fun `a television without a YouTube app opens no browser for a trailer`() {
        FormFactor.override(true)
        assertFalse(openTrailerOutside(rule.activity, MetaTrailer("dQw4w9WgXcQ")))
        assertNull(started())
    }

    @Test
    fun `a chat's Open in Telegram shows its code`() {
        FormFactor.override(true)
        rule.setContent { TmMaterialTheme(dark = true) { JoinChatButton(info) } }
        pressThenBack("Open in Telegram", "t.me/harbour")
    }
}
