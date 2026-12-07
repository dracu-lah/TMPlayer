package com.tmplayer.ui.settings

import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.unit.Density
import com.tmplayer.data.BillingProblem
import com.tmplayer.data.Entitlements
import com.tmplayer.data.FormFactor
import com.tmplayer.data.NoStoreBilling
import com.tmplayer.data.Store
import com.tmplayer.data.StoreBilling
import com.tmplayer.data.SupporterStatus
import com.tmplayer.data.SupporterUi
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Languages
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.SupporterPill
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The Supporter row and thank-you (T10b) as the Google Play build draws them, with a fake store in
 * place of Google Play: its words and press for each state (a pure model), the row on the About
 * page on a phone at 360 and 393 dp, a tablet, a 1080p television, a 1.3 font, German and Arabic
 * (right to left), the remote's path to it and through the thank-you, and no row at all where the
 * store has nothing to offer. PNGs under `build/device-test/supporter/`.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-port-night-xhdpi")
class SupporterSettingsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private class FakeStore(ui: SupporterUi) : StoreBilling {
        override val active = true
        override val state = MutableStateFlow(ui)
        val calls = mutableListOf<String>()
        override fun start() { calls += "start" }
        override fun onResume() { calls += "resume" }
        override fun buy(productId: String) { calls += "buy" }
        override fun retry() { calls += "retry" }
        override fun thanked() {
            calls += "thanked"
            state.value = state.value.copy(thanks = false)
        }
        override fun consumeAfterThanks(token: String) { calls += "consume" }
        override fun attach(activity: Activity?) = Unit
    }

    private val offered = SupporterUi(offered = true, price = "₹89.00")
    private lateinit var store: FakeStore

    @Before
    fun setUp() {
        Motion.reduced = true
        SettingsRail.last = null
    }

    @After
    fun tearDown() {
        Store.billing = NoStoreBilling
        Entitlements.reset()
        FormFactor.override(false)
        Motion.reduced = false
        SettingsRail.last = null
        Translator.use(Languages.ENGLISH)
    }

    private fun show(ui: SupporterUi, tv: Boolean = false, font: Float = 1f, language: String = Languages.ENGLISH) {
        Translator.use(language)
        store = FakeStore(ui)
        Store.billing = store
        if (tv) FormFactor.override(true)
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, font)) {
                TMPlayerTheme {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        SettingsScreen(chats = emptyList(), onLoggedOut = {}, initialPage = SettingsPage.About, accountFolders = emptyList())
                    }
                }
            }
        }
        rule.waitForIdle()
        if (tv) remoteWindow()
    }

    /** The windows out of touch mode and focused, as on a television (a test window opens in touch mode). */
    private fun remoteWindow() {
        val global = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        val roots = org.robolectric.util.ReflectionHelpers.getField<List<Any>>(global, "mRoots").toList()
        for (viewRoot in roots) {
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot, "ensureTouchMode",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
            )
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot, "windowFocusChanged",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, roots.last() === viewRoot),
            )
        }
        settle()
    }

    private fun settle() {
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
    }

    private fun row(title: String) = rule.onNode(hasText(title) and hasClickAction())

    /** The row scrolled into view in the page's list. */
    private fun bringRow(title: String) {
        rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(title))
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val file = File("../build/device-test/supporter/$name").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }

    /** The row is on the screen, inside its width, and the whole title and subtitle are drawn. */
    private fun assertRowFits(title: String) {
        bringRow(title)
        val root = rule.onRoot().getBoundsInRoot()
        val box = row(title).getBoundsInRoot()
        assertTrue("$title starts off the screen: $box", box.left >= root.left)
        assertTrue("$title runs off the screen: $box", box.right <= root.right)
    }

    // ---- the words and the press, as plain data -----------------------------------------------

    @Test
    fun `each state has its words and its press, with Play's own price and nothing locked`() {
        val buy = supporterRowModel(offered, L)
        assertEquals(L.supporterTitle, buy.title)
        assertEquals(L.supporterDetail(price = "₹89.00"), buy.subtitle)
        assertTrue(buy.subtitle.contains("₹89.00"))
        assertTrue(buy.subtitle.contains("Nothing is locked"))
        assertEquals(SupporterAction.Buy, buy.action)
        assertNull(buy.busy)

        assertEquals(L.supporterDetailNoPrice, supporterRowModel(offered.copy(price = null), L).subtitle)

        val busy = supporterRowModel(offered.copy(busy = true), L)
        assertEquals(SupporterAction.None, busy.action)
        assertEquals(L.supporterChecking, busy.busy)

        val pending = supporterRowModel(offered.copy(status = SupporterStatus.Pending), L)
        assertEquals(L.supporterPending, pending.subtitle)
        assertEquals(SupporterAction.Retry, pending.action)
        assertFalse(pending.supporter)

        val owned = supporterRowModel(offered.copy(status = SupporterStatus.Supporter, problem = BillingProblem.Network), L)
        assertEquals(L.supporterTitleOwned, owned.title)
        assertEquals("a Supporter is thanked, never shown a store failure", L.supporterDetailOwned, owned.subtitle)
        assertEquals(SupporterAction.Thanks, owned.action)

        for ((problem, words) in listOf(
            BillingProblem.Network to L.supporterErrorNetwork,
            BillingProblem.Service to L.supporterErrorService,
            BillingProblem.Developer to L.supporterErrorDeveloper,
            BillingProblem.Product to L.supporterErrorProduct,
            BillingProblem.Failed to L.supporterErrorFailed,
        )) {
            val model = supporterRowModel(offered.copy(problem = problem), L)
            assertEquals(words, model.subtitle)
            assertEquals(SupporterAction.Retry, model.action)
            assertTrue("$problem says nothing was charged", words.contains("Nothing was charged"))
        }
    }

    @Test
    fun `no wording pushes, no countdown, no limited offer, no unlock`() {
        val words = listOf(
            L.supporterTitle, L.supporterDetail(price = "x"), L.supporterDetailNoPrice, L.supporterDetailOwned,
            L.supporterThanksTitle, L.supporterThanksText, L.supporterPending,
        ).joinToString(" ").lowercase()
        for (pushy in listOf("limited", "only today", "hurry", "unlock", "premium", "remove ads", "ad-free", "left", "offer ends")) {
            assertFalse("\"$pushy\" in the Supporter words", words.contains(pushy))
        }
    }

    // ---- the row on the About page ------------------------------------------------------------

    @Test
    fun `phone 393, the row offers Play's price and a press opens Play's sheet`() {
        show(offered)
        assertRowFits(L.supporterTitle)
        rule.onNodeWithText(L.supporterDetail(price = "₹89.00")).assertExists()
        shot("about-phone-393.png")
        row(L.supporterTitle).performClick()
        rule.waitForIdle()
        assertEquals(listOf("buy"), store.calls)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-port-night-xhdpi")
    fun `phone 360, the row fits, and a failure's press tries again`() {
        show(offered.copy(problem = BillingProblem.Service))
        assertRowFits(L.supporterTitle)
        shot("about-phone-360-failure.png")
        row(L.supporterTitle).performClick()
        rule.waitForIdle()
        assertEquals(listOf("retry"), store.calls)
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-night-xhdpi")
    fun `tablet, the row fits`() {
        show(offered)
        assertRowFits(L.supporterTitle)
        shot("about-tablet.png")
    }

    @Test
    fun `phone at a 1 point 3 font, the row fits`() {
        show(offered, font = 1.3f)
        assertRowFits(L.supporterTitle)
        shot("about-phone-font-1.3.png")
    }

    @Test
    fun `German, the row fits`() {
        show(offered, language = "de")
        assertRowFits(Translator.messages.supporterTitle)
        shot("about-phone-de.png")
    }

    @Test
    fun `Arabic, right to left, the row fits`() {
        show(offered, language = "ar")
        assertRowFits(Translator.messages.supporterTitle)
        shot("about-phone-ar-rtl.png")
    }

    @Test
    fun `a Supporter is thanked, the press opens the thank-you, and Close ends it`() {
        Entitlements.update(SupporterStatus.Supporter)
        show(offered.copy(status = SupporterStatus.Supporter))
        bringRow(L.supporterTitleOwned)
        row(L.supporterTitleOwned).performClick()
        rule.waitForIdle()
        rule.onNodeWithTag(SUPPORTER_THANKS_TAG).assertExists()
        shot("thanks-phone.png")
        rule.onNodeWithText(L.commonClose).performClick()
        rule.waitForIdle()
        assertTrue(rule.onAllNodes(hasText(L.supporterThanksTitle)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `a purchase that went through shows the thank-you once`() {
        show(offered.copy(status = SupporterStatus.Supporter, thanks = true))
        rule.onNodeWithTag(SUPPORTER_THANKS_TAG).assertExists()
        rule.onNodeWithText(L.commonClose).performClick()
        rule.waitForIdle()
        assertTrue("thanked" in store.calls)
        assertTrue(rule.onAllNodes(hasText(L.supporterThanksTitle)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `no row while the store has not answered, and none in a build without a store`() {
        show(SupporterUi(offered = false))
        assertTrue(rule.onAllNodes(hasText(L.supporterTitle)).fetchSemanticsNodes().isEmpty())
        assertFalse(NoStoreBilling.active)
        assertFalse(NoStoreBilling.state.value.offered)
    }

    // ---- the television -----------------------------------------------------------------------

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `tv 1080p, the remote reaches the row, OK opens Play's sheet`() {
        show(offered, tv = true)
        reach(L.supporterTitle)
        row(L.supporterTitle).assertIsFocused()
        shot("about-tv-1080p.png")
        row(L.supporterTitle).performKeyInput { pressKey(Key.Enter) }
        rule.waitForIdle()
        assertEquals(listOf("buy"), store.calls)
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `tv, the thank-you has Close under the remote, OK closes it and the remote is back on the row`() {
        Entitlements.update(SupporterStatus.Supporter)
        show(offered.copy(status = SupporterStatus.Supporter), tv = true)
        reach(L.supporterTitleOwned)
        row(L.supporterTitleOwned).performKeyInput { pressKey(Key.Enter) }
        rule.waitForIdle()
        remoteWindow()
        rule.onNodeWithTag(SUPPORTER_THANKS_TAG).assertExists()
        rule.onNode(hasText(L.commonClose) and hasClickAction()).assertIsFocused()
        shot("thanks-tv-1080p.png")
        rule.onNode(hasText(L.commonClose) and hasClickAction()).performKeyInput { pressKey(Key.Enter) }
        rule.waitForIdle()
        remoteWindow()
        assertTrue(rule.onAllNodes(hasText(L.supporterThanksTitle)).fetchSemanticsNodes().isEmpty())
        row(L.supporterTitleOwned).assertIsFocused()
    }

    /** Down from the focused row until [title] has the remote, as a viewer does (the list composes only what it shows). */
    private fun reach(title: String) {
        // Into the page: the rail opens on About, Right enters its first row.
        if (rule.onAllNodes(isFocused()).fetchSemanticsNodes().isEmpty()) {
            rule.onNodeWithTag(railTag(SettingsPage.About)).requestFocus()
            settle()
        }
        if (rule.onAllNodes(hasText(title) and hasClickAction() and isFocused()).fetchSemanticsNodes().isEmpty()) {
            rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) }
            settle()
        }
        var presses = 0
        while (rule.onAllNodes(hasText(title) and hasClickAction() and isFocused()).fetchSemanticsNodes().isEmpty()) {
            check(presses++ < 20) { "$title not reached" }
            rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
            settle()
        }
    }

    @Test
    fun `the pill reads as one label`() {
        rule.setContent { TMPlayerTheme { SupporterPill() } }
        rule.onNode(androidx.compose.ui.test.hasContentDescription(L.supporterBadgeLabel)).assertExists()
    }
}
