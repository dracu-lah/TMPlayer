package com.tmplayer.ui.browse

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import com.tmplayer.data.HomeRow
import com.tmplayer.ui.components.UiState
import com.tmplayer.data.OfflineHome
import com.tmplayer.data.FormFactor
import com.tmplayer.data.ResumeRecord
import com.tmplayer.i18n.L
import com.tmplayer.tvux.TvUxChecklist
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Home with one row and the one line favourites hint under it (a new account): the remote on the
 * row still brings it up under the bar, with nothing of the banner's buttons left cut under it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvHomeEndRoomTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private fun record(id: Long) = ResumeRecord(
        chatId = -5L, messageId = id, fileId = id.toInt(), title = "Clip $id", chatTitle = "Clips",
        sizeBytes = 900_000_000, durationSec = 6_000, positionMs = 600_000, durationMs = 6_000_000, updatedAt = id,
    )

    @Test
    fun `with one row and the hint, the focused row stands under the bar and Play is not cut`() {
        FormFactor.override(true)
        Motion.reduced = true
        val records = (1L..8L).map { record(it) }
        val nav = TouchNav(
            account = null, favoriteCount = 0, downloadCount = 0, updateVersion = null,
            onHome = {}, onChats = {}, onSearch = {}, onSettings = {},
            onFavourites = {}, onDownloads = {}, onHistory = {}, onUpdate = {},
        )
        // An account past its first days: the sync question is not on the page.
        kotlinx.coroutines.runBlocking { com.tmplayer.data.SettingsStore(rule.activity.applicationContext).setKeepPlaceCardSeen() }
        val ux = TvUxChecklist(rule, "home-end")
        rule.mainClock.autoAdvance = false
        rule.setContent {
            TMPlayerTheme {
                // A banner without the online look-ups a test has none of: the offline one, led by a download.
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalOfflineHome provides OfflineHome(true, downloads = records.take(1), cached = records.map { com.tmplayer.data.ProgressKeys.of(it.chatId, it.messageId) }.toSet()),
                ) {
                BrowseScreen(
                    state = UiState.Content(BrowseData(emptyList())),
                    favorites = emptySet(),
                    continueWatching = records,
                    onRetry = {}, onOpenChat = {}, onResumeMedia = {}, onOpenSettings = {},
                    tvNav = nav,
                    picked = BrowseSection.of(BrowseTab.Home),
                    // As a new account on the stick: one row under the banner, no favourites.
                    homeRows = listOf(HomeRow.Recent(emptyList(), loaded = true)),
                    homeWatch = SeriesWatch.None,
                )
                }
            }
        }
        fun settle() = repeat(6) { Thread.sleep(60); ux.settle(300) }
        settle()
        ux.windowForRemote()
        settle()
        // From the banner down onto the row.
        repeat(2) {
            if (ux.focused().none { ux.nameOf(it).contains("Clip 1") && ux.nameOf(it).contains("Clips") }) {
                ux.key(KeyEvent.KEYCODE_DPAD_DOWN, 500)
                settle()
            }
        }
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val file = File(System.getenv("TV_SHOTS_DIR") ?: "../build/device-test/tv-downloads", "home-one-row.png").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val bar = TV_BAR_HEIGHT.value * rule.activity.resources.displayMetrics.density
        assertTrue("the remote is on the row: ${ux.focused().map { ux.nameOf(it) }}", ux.focused().any { ux.nameOf(it).contains("Clips") })
        assertTrue("the hint is there", rule.onAllNodes(hasText(L.homeFavouritesNotNow)).fetchSemanticsNodes().isNotEmpty())
        val cut = rule.onAllNodes(hasText(L.commonPlay), useUnmergedTree = true).fetchSemanticsNodes()
            .map { it.boundsInWindow }
            .filter { it.height > 0f && it.bottom > bar }
        assertTrue("Play left cut under the bar: $cut, bar $bar", cut.isEmpty())
    }
}
