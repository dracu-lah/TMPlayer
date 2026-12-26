package com.tmplayer.ui.downloads

import android.app.ActivityManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowActivityManager

/** BG-1: the background restriction notice, on a phone with a download unfinished and nowhere else. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-port-xhdpi")
class BackgroundRestrictedNoticeTest {

    @get:Rule(order = 0)
    val drain = DrainMainLooperRule()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() {
        OfflineDownloads.active.value.keys.forEach(OfflineDownloads::forget)
        OfflineDownloads.cutOff = false
    }

    /** The app's last ending was [reason], after an update at [updated]. */
    private fun ended(reason: Int, updated: Long = 1_000) {
        val context = rule.activity
        shadowOf(context.getSystemService(ActivityManager::class.java)).addApplicationExitInfo(
            ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder()
                .setProcessName(context.packageName).setReason(reason).setTimestamp(5_000).build(),
        )
        shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).lastUpdateTime = updated
        OfflineDownloads.cutOff = true
    }

    private fun notices(restricted: Boolean, text: () -> String = { L.downloadsBackgroundRestricted }, rows: Boolean = true): Int {
        FormFactor.override(false)
        shadowOf(rule.activity.getSystemService(ActivityManager::class.java)).setBackgroundRestricted(restricted)
        val item = MediaItem(
            chatId = 7, messageId = 90, fileId = 90, title = "Mountain railway", sizeBytes = 8L * 1024 * 1024, durationSec = 3_000,
            mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
        )
        if (rows) OfflineDownloads.note(
            OfflineDownloads.Progress(
                request = DownloadRequest.from(item, "Travel clips"),
                downloadedBytes = 3L * 1024 * 1024, totalBytes = 8L * 1024 * 1024, stage = OfflineDownloads.Stage.Paused,
            ),
        )
        rule.setContent { TMPlayerTheme { DownloadsScreen(onPlay = {}, onBack = {}) } }
        repeat(12) {
            Thread.sleep(80)
            rule.waitForIdle()
        }
        return rule.onAllNodesWithText(text()).fetchSemanticsNodes().size
    }

    @Test
    fun `said when Android restricts the app`() = assertEquals(1, notices(restricted = true))

    @Test
    fun `not said otherwise`() = assertEquals(0, notices(restricted = false))

    @Test
    @Config(sdk = [33])
    fun `said when the phone closed the app while downloading`() {
        ended(reason = 2)
        assertEquals(1, notices(restricted = false, text = { L.downloadsStoppedByPhone }))
    }

    @Test
    @Config(sdk = [33])
    fun `not said after a crash`() {
        ended(reason = 4)
        assertEquals(0, notices(restricted = false, text = { L.downloadsStoppedByPhone }))
    }

    @Test
    @Config(sdk = [33])
    fun `not said when the app was updated after the ending`() {
        ended(reason = 10, updated = 6_000)
        assertEquals(0, notices(restricted = false, text = { L.downloadsStoppedByPhone }))
    }

    @Test
    @Config(sdk = [33])
    fun `not said with nothing unfinished`() {
        ended(reason = 2)
        assertEquals(0, notices(restricted = false, text = { L.downloadsStoppedByPhone }, rows = false))
    }
}
