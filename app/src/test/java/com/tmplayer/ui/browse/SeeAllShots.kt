package com.tmplayer.ui.browse

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Recently added's See all and its empty states, drawn to `design/newest-released-2026-12-31/` for
 * review: phone, tablet, television at 1080 and 540, each at font 1.0, 1.3, 2.0 and mirrored.
 * Runs with `-Pshots=true`.
 */
@OptIn(ExperimentalTestApi::class)
abstract class SeeAllShots(private val device: String, private val tv: Boolean = false) {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        HomeFocusMemory.forget()
        Motion.reduced = false
    }

    private val chatIds = listOf(-1L, -2L)

    private fun video(chatId: Long, n: Int, name: String) = SeeAllFixture.video(chatId, n, name)

    private val shelf = listOf(
        video(-1, 1, "Harbour walk"), video(-2, 2, "Allotment notes"), video(-2, 3, "Evening by the river"),
        video(-1, 4, "Kite practice"), video(-2, 5, "Bread at the weekend"), video(-1, 6, "Hill path in fog"),
    )

    private val older = (1..200).map { SeeAllFixture.plain(-1, 10 + it) }

    private fun settle() {
        rule.mainClock.advanceTimeBy(1_500)
        rule.waitForIdle()
    }

    private fun press(node: SemanticsMatcher) {
        // A television's rows take no touch.
        if (tv) rule.onAllNodes(node and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        else rule.onAllNodes(node).onFirst().performClick()
        settle()
    }

    private fun focus(node: SemanticsMatcher) {
        if (!tv) return
        rule.onAllNodes(node).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        settle()
    }

    /** A chip by its tag: a finger on a phone, OK on the remote. */
    private fun chip(tag: String) {
        if (tv) {
            focus(hasTestTag(tag))
            press(hasTestTag(tag))
        } else {
            rule.onAllNodes(hasClickAction() and (hasAnyAncestor(hasTestTag(tag)) or hasTestTag(tag))).onFirst().performClick()
            settle()
        }
    }

    /** The television's panel opens in touch mode, where no line shows the focus ring. */
    private fun ring() {
        val window = org.robolectric.shadows.ShadowDialog.getLatestDialog()?.window?.decorView?.parent ?: return
        rule.runOnUiThread {
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                window, "ensureTouchMode",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
            )
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                window, "windowFocusChanged",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
            )
        }
        settle()
    }

    private fun open(
        font: Float,
        rtl: Boolean,
        seen: (MediaItem) -> Boolean = { false },
        page: List<MediaItem> = shelf,
        feed: RowFeed? = null,
    ) {
        FormFactor.override(tv)
        Motion.reduced = true
        if (tv) {
            val root = rule.activity.window.decorView.parent
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                root, "ensureTouchMode",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
            )
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                root, "windowFocusChanged",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
            )
        }
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, font)) {
                TMPlayerTheme {
                  // Inside the theme, which sets the direction from the language.
                  CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        HomePane(
                            rows = listOf(SeeAllFixture.row(page, chatIds)),
                            watch = SeriesWatch(point = { null }, finished = seen),
                            feedOf = { feed },
                            art = emptyMap(),
                            chatTitle = { if (it == -1L) "Weekend" else "Riverside garden club" },
                            start = if (tv) 48.dp else 16.dp, end = if (tv) 48.dp else 16.dp, bottom = 0.dp,
                            onRowShown = {}, onArtWanted = {}, onResume = {}, onPlay = { _, _ -> },
                            onHoldMedia = { _, _ -> }, onSeeContinue = {}, onOpenChat = {},
                            carouselOn = false,
                        )
                    }
                  }
                }
            }
        }
        settle()
        if (!tv) return press(hasText("See all"))
        // Along the row to its See all tile, and in.
        var steps = 0
        while (steps++ < 12 && rule.onAllNodes(hasTestTag("see-all-line")).fetchSemanticsNodes().isEmpty()) {
            val onTile = rule.onAllNodes(isFocused() and (hasText("See all") or hasAnyDescendant(hasText("See all")))).fetchSemanticsNodes().isNotEmpty()
            rule.onAllNodes(isFocused()).onFirst().performKeyInput { pressKey(if (onTile) Key.DirectionCenter else if (rtl) Key.DirectionLeft else Key.DirectionRight) }
            settle()
        }
        assertEquals(1, rule.onAllNodes(hasTestTag("see-all-line")).fetchSemanticsNodes().size)
    }

    /** Every window: the page first, then a panel or menu over it. */
    private fun shot(name: String, variant: String) {
        repeat(3) { Thread.sleep(50); settle() }
        val dir = File("../design/newest-released-2026-12-31").absoluteFile.apply { mkdirs() }
        val bitmap = rule.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, true)
        // A television's panel is a window of its own, drawn over the page's picture.
        val panel = org.robolectric.shadows.ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView
        if (panel != null) rule.runOnUiThread { panel.draw(android.graphics.Canvas(bitmap)) }
        dir.resolve("$device-$variant-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun unwatched() = chip("see-all-unwatched")

    private fun sortPanel() = chip("see-all-sort")

    private fun filtered(v: String, font: Float, rtl: Boolean) {
        open(font, rtl)
        shot("1-plain", v)
        unwatched()
        sortPanel()
        if (tv) ring()
        shot("2-panel", v)
        // A television's panel lists the chats flat and closes on the pick.
        if (!tv) press(hasText("Chat"))
        press(hasText("Riverside garden club") and hasClickAction())
        if (!tv) press(hasText("Done"))
        shot("3-filtered", v)
    }

    private fun typeChoice(v: String, font: Float, rtl: Boolean) {
        open(font, rtl)
        chip("see-all-type")
        shot("4-type", v)
    }

    private fun withFeed(v: String, font: Float, rtl: Boolean, name: String, more: List<MediaItem>, page: List<MediaItem>, seen: (MediaItem) -> Boolean, before: suspend () -> Unit = {}) {
        val feed = SeeAllFixture.feed(SeeAllFixture.row(page, chatIds), more, before = before)
        open(font, rtl, seen, page, feed)
        unwatched()
        val keep = hasText("Keep looking") and hasClickAction()
        if (rule.onAllNodes(keep).fetchSemanticsNodes().isNotEmpty()) focus(keep) else focus(hasTestTag("see-all-unwatched"))
        shot(name, v)
    }

    private val two = shelf.take(2)

    private fun stoppedNone(v: String, font: Float, rtl: Boolean) = withFeed(v, font, rtl, "5-stopped-none", older, two, { true })

    private fun stoppedSome(v: String, font: Float, rtl: Boolean) = withFeed(v, font, rtl, "6-stopped-some", older, two, { it !in two })

    private fun allReadNone(v: String, font: Float, rtl: Boolean) = withFeed(v, font, rtl, "7-none", older.take(4), two, { true })

    private fun reading(v: String, font: Float, rtl: Boolean) = withFeed(v, font, rtl, "8-reading", older, two, { true }, { CompletableDeferred<Unit>().await() })

    private fun failed(v: String, font: Float, rtl: Boolean) = withFeed(v, font, rtl, "9-failed", older, two, { true }, { throw java.io.IOException("offline") })

    @Test fun filtered10() = filtered("f10", 1f, false)
    @Test fun filtered13() = filtered("f13", 1.3f, false)
    @Test fun filtered20() = filtered("f20", 2f, false)
    @Test fun filteredRtl() = filtered("rtl", 1f, true)
    @Test fun type10() = typeChoice("f10", 1f, false)
    @Test fun type13() = typeChoice("f13", 1.3f, false)
    @Test fun type20() = typeChoice("f20", 2f, false)
    @Test fun typeRtl() = typeChoice("rtl", 1f, true)
    @Test fun stoppedNone10() = stoppedNone("f10", 1f, false)
    @Test fun stoppedNone13() = stoppedNone("f13", 1.3f, false)
    @Test fun stoppedNone20() = stoppedNone("f20", 2f, false)
    @Test fun stoppedNoneRtl() = stoppedNone("rtl", 1f, true)
    @Test fun stoppedSome10() = stoppedSome("f10", 1f, false)
    @Test fun stoppedSome13() = stoppedSome("f13", 1.3f, false)
    @Test fun stoppedSome20() = stoppedSome("f20", 2f, false)
    @Test fun stoppedSomeRtl() = stoppedSome("rtl", 1f, true)
    @Test fun allReadNone10() = allReadNone("f10", 1f, false)
    @Test fun allReadNone13() = allReadNone("f13", 1.3f, false)
    @Test fun allReadNone20() = allReadNone("f20", 2f, false)
    @Test fun allReadNoneRtl() = allReadNone("rtl", 1f, true)
    @Test fun reading10() = reading("f10", 1f, false)
    @Test fun reading20() = reading("f20", 2f, false)
    @Test fun failed10() = failed("f10", 1f, false)
    @Test fun failed20() = failed("f20", 2f, false)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-port-night-xhdpi")
class SeeAllPhoneShots : SeeAllShots("phone")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w800dp-h1280dp-port-night-mdpi")
class SeeAllTabletShots : SeeAllShots("tablet")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class SeeAllTv1080Shots : SeeAllShots("tv1080", tv = true)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-mdpi")
class SeeAllTv540Shots : SeeAllShots("tv540", tv = true)
