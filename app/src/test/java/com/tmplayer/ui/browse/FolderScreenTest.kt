package com.tmplayer.ui.browse

import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.FolderMarks
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private const val TV = "w960dp-h540dp-land-television-night-xhdpi"
private const val PHONE = "w411dp-h891dp-port-night-xhdpi"

/** A folder's page on a television and a phone: where the remote goes, and what each state says. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = TV)
class FolderScreenTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() = FormFactor.override(false)

    private val played = ArrayList<Long>()
    private var chatsOpened = 0
    private var searched = 0
    private val onHomeAsked = ArrayList<Boolean>()

    /** Named by a letter: numbered names would be one show's episodes. */
    private fun video(id: Int) = MediaItem(
        chatId = 1, messageId = id.toLong(), fileId = id, title = "Sample clip ${'A' + id}",
        sizeBytes = 600L * 1024 * 1024, durationSec = 600, mimeType = "video/mp4", thumbnailFileId = 0,
        miniThumbnail = null, date = 1_000_000 - id, fileName = "Sample clip ${'A' + id}.mp4",
    )

    private fun page(count: Int) = FolderPage(
        folder = ChatFolderSummary(1, "Recipes"),
        chats = listOf(1L, 2L, 3L),
        names = mapOf(1L to "Sample kitchen", 2L to "Sample garden", 3L to "Sample shed"),
        videos = (1..count).map(::video),
        loading = false,
    )

    private val shownPage = androidx.compose.runtime.mutableStateOf(FolderPage())
    private val addAsked = ArrayList<Int>()
    private val opened = ArrayList<Long>()

    private fun show(page: FolderPage, tv: Boolean = true, fontScale: Float = 1f, rtl: Boolean = false) {
        shownPage.value = page
        FormFactor.override(tv)
        if (tv) {
            val root = rule.activity.window.decorView.parent
            for ((method, value) in listOf("ensureTouchMode" to false, "windowFocusChanged" to true)) {
                org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                    root, method,
                    org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, value),
                )
            }
        }
        val marks = FolderMarks.of(listOf(page.folder!!), emptyMap()) { true }
        rule.setContent {
            TMPlayerTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, fontScale),
                    LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) {
                    FolderScreen(
                        page = shownPage.value,
                        mark = marks[1],
                        watch = SeriesWatch(point = { null }, finished = { it.messageId == 1L }),
                        continuing = emptyList(),
                        continueArt = emptyMap(),
                        onArtWanted = {},
                        onHome = false,
                        offline = false,
                        onMore = {},
                        onRetry = {},
                        onOrder = {},
                        onUnwatched = {},
                        onChatShown = {},
                        actions = FolderActions(
                            back = {}, play = { item, _ -> played += item.messageId }, open = { item, _ -> opened += item.messageId }, resume = {}, hold = { _, _ -> },
                            openChats = { chatsOpened++ }, chooseChats = {}, changeIcon = {},
                            setOnHome = { onHomeAsked += it }, search = { searched++ }, addFolder = { addAsked += it.id },
                        ),
                    )
                }
            }
        }
        // The tiles are arranged off the main thread.
        if (page.videos.isNotEmpty()) {
            rule.waitUntil(5_000) { rule.onAllNodes(hasText(page.videos.last().title.take(6).substringBefore('.'), substring = true)).fetchSemanticsNodes().isNotEmpty() }
        }
        settle()
    }

    private fun settle() {
        rule.mainClock.advanceTimeBy(800)
        rule.waitForIdle()
    }

    private fun press(key: Key) {
        rule.onRoot().performKeyInput { pressKey(key) }
        settle()
    }

    private fun assertFocused(text: String) {
        val focused = rule.onAllNodes(isFocused()).fetchSemanticsNodes().map { it.config.toString() }
        val found = rule.onAllNodes(isFocused() and (hasText(text, substring = true) or hasAnyAncestor(isFocused() and hasText(text, substring = true))))
        assertTrue("expected $text focused, got $focused", found.fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun theRemoteStartsOnPlayNewest_andPlaysTheNewestNotWatched() {
        show(page(12))
        assertFocused("Play newest")
        press(Key.DirectionCenter)
        assertEquals(listOf(2L), played)
    }

    @Test
    fun alongThePills_downToTheVideos_andUpToThePillLeft() {
        show(page(12))
        press(Key.DirectionRight)
        assertFocused("3 chats")
        press(Key.DirectionDown)
        assertFocused("Sample clip")
        press(Key.DirectionUp)
        assertFocused("3 chats")
        press(Key.DirectionCenter)
        assertEquals(1, chatsOpened)
    }

    @Test
    fun theVideosStartThePagesGapUnderTheButtons() {
        show(page(3))
        val pills = rule.onNodeWithTag(FOLDER_PLAY_TAG).getUnclippedBoundsInRoot()
        val card = rule.onAllNodes(hasText("Sample clip", substring = true))[0].getUnclippedBoundsInRoot()
        assertTrue("$pills then $card", card.top - pills.bottom >= 12.dp)
    }

    @Test
    fun theSearchPill_opensSearch() {
        show(page(12))
        repeat(4) { press(Key.DirectionRight) }
        // Pressed on the pill itself: the name it shows under it while focused is a second root.
        rule.onNode(isFocused() and hasContentDescription("Search")).performKeyInput { pressKey(Key.DirectionCenter) }
        settle()
        assertEquals(1, searched)
    }

    @Test
    @Config(qualifiers = PHONE)
    fun aPhoneHasSearchAndTheHomeSwitch() {
        show(page(3), tv = false)
        rule.onNode(hasContentDescription("Search")).performClick()
        rule.onNode(hasText("Add to Home")).performClick()
        assertEquals(1, searched)
        assertEquals(listOf(true), onHomeAsked)
    }

    @Test
    @Config(qualifiers = PHONE)
    fun aCardPressedObeysOpenTheVideosPageFirst() {
        show(page(3), tv = false)
        rule.onAllNodes(hasText("Sample clip", substring = true))[0].performClick()
        assertEquals(1, opened.size)
        assertEquals(emptyList<Long>(), played)
    }

    @Test
    fun aShowOfAFolderIsOneTile_asOnAChatsPage() {
        val files = listOf("Harbour.Notes.S01E03.mkv", "Harbour.Notes.S01E02.mkv", "Harbour.Notes.S01E01.mkv")
        val episodes = files.mapIndexed { index, name -> video(index + 2).copy(title = name, fileName = name) }
        show(FolderPage(folder = page(0).folder, chats = page(0).chats, names = page(0).names, videos = episodes, loading = false))
        assertEquals(1, rule.onAllNodes(hasText("Harbour Notes", substring = true)).fetchSemanticsNodes().size)
        rule.onNode(hasText("S01E02", substring = true)).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = PHONE)
    fun aPhoneSaysHowManyChatsOnce() {
        show(page(3), tv = false)
        assertEquals(1, rule.onAllNodes(hasText("3 chats")).fetchSemanticsNodes().size)
    }

    @Test
    fun aFolderWithNoVideosSaysSo() {
        show(page(0))
        rule.onNode(hasText("No videos yet")).fetchSemanticsNode()
        rule.onNode(hasTestTag(FOLDER_PLAY_TAG)).assertDoesNotExist()
    }

    @Test
    fun aReadThatFindsNothingMovesTheRemoteToTheChats() {
        show(page(0).copy(loading = true))
        assertFocused("Play newest")
        shownPage.value = page(0)
        settle()
        assertFocused("3 chats")
    }

    @Test
    fun aPageOpenedEmptyStartsOnTheChats() {
        show(page(0))
        assertFocused("3 chats")
    }

    @Test
    fun aFolderWithNoChatAddedOffersToAddIt() {
        // Through the store: the app follows it, and its answer would replace one only set here.
        val store = com.tmplayer.data.SettingsStore(rule.activity)
        val choice = com.tmplayer.data.AddedChoice(com.tmplayer.data.AddedMode.Picked, listOf(com.tmplayer.data.AddedChat(9L, "Other")))
        kotlinx.coroutines.runBlocking { store.setAddedChoice(choice) }
        com.tmplayer.data.AddedChats.set(choice)
        com.tmplayer.data.FolderBooks.update(com.tmplayer.data.Accounts.stamp) {
            com.tmplayer.data.FolderBook(listOf(com.tmplayer.data.BookFolder(ChatFolderSummary(1, "Recipes"), listOf(1L, 2L, 3L))), 7)
        }
        try {
            // The process follows the store an earlier test's app opened, so its first answer can
            // still land after the one set above and undo it: set until it holds.
            rule.waitUntil(5_000) {
                val held = com.tmplayer.data.AddedChats.ids.value == setOf(9L)
                if (!held) com.tmplayer.data.AddedChats.set(choice)
                held
            }
            show(page(0).copy(chats = emptyList()))
            rule.onNode(hasText("No videos yet")).assertDoesNotExist()
            assertFocused("Add folder")
            press(Key.DirectionCenter)
            assertEquals(listOf(1), addAsked)
        } finally {
            com.tmplayer.data.FolderBooks.clear()
            kotlinx.coroutines.runBlocking { store.setAddedChoice(com.tmplayer.data.AddedChoice()) }
            com.tmplayer.data.AddedChats.set(com.tmplayer.data.AddedChoice())
        }
    }

    private fun picture(name: String, tv: Boolean, fontScale: Float = 1f, rtl: Boolean = false) {
        show(page(14), tv, fontScale, rtl)
        val file = File("../build/device-test/review/folder-page", "$name.png").absoluteFile
        file.parentFile?.mkdirs()
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun pictureTv() = picture("tv", tv = true)

    @Test fun pictureTv13() = picture("tv-font1.3", tv = true, fontScale = 1.3f)

    @Test fun pictureTvLarge() = picture("tv-font2", tv = true, fontScale = 2f)

    @Test fun pictureTvRtl() = picture("tv-rtl", tv = true, rtl = true)

    @Test fun pictureTvRtlLarge() = picture("tv-rtl-font2", tv = true, fontScale = 2f, rtl = true)

    @Test @Config(qualifiers = PHONE) fun picturePhone() = picture("phone", tv = false)

    @Test @Config(qualifiers = PHONE) fun picturePhoneMedium() = picture("phone-font1.3", tv = false, fontScale = 1.3f)

    @Test @Config(qualifiers = PHONE) fun picturePhoneLarge() = picture("phone-font2", tv = false, fontScale = 2f)

    @Test @Config(qualifiers = PHONE) fun picturePhoneRtl() = picture("phone-rtl", tv = false, rtl = true)
}
