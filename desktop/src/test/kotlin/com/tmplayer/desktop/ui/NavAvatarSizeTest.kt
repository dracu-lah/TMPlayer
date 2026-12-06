package com.tmplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Account
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.UpdateScheduler
import com.tmplayer.data.WatchedStore
import com.tmplayer.desktop.DesktopPrefs
import com.tmplayer.desktop.DesktopWatchCache
import com.tmplayer.i18n.L
import com.tmplayer.ui.components.FloatingChrome
import com.tmplayer.ui.components.LocalRemoteArrows
import com.tmplayer.ui.nav.LocalBackStack
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.math.hypot

/**
 * The account's picture on the desktop's floating bar (user, 2026-12-06: it has no caption, so it
 * was too small at 22 dp). Measured at the windows the desktop has, density 1, 1.5 and 2, left to
 * right and right to left, with and without the update dot: the picture is [FloatingChrome.AvatarPicture]
 * across (twice that many pixels at density 2), its cell is the same size as the other places' and
 * the picture's centre is the cell's, on the same centre line as theirs; the update dot sits on
 * the ringed circle's rim at the top end, wholly inside the cell, mirrored in RTL.
 *
 * Pictures: set TMPLAYER_SHOTS to a folder and every case is saved there.
 */
@OptIn(ExperimentalTestApi::class)
class NavAvatarSizeTest {

    private val settings = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-avatar").resolve(SettingsStore.FILE_NAME).toFile()),
    )
    private val dir = Files.createTempDirectory("tm-avatar-extras").toFile()
    private val shell = ShellState(
        settings,
        object : DownloadRunner {
            override fun download(request: DownloadRequest) = Unit
            override fun cancel(fileId: Int) = Unit
            override fun pause(fileId: Int) = Unit
        },
        WatchedStore(WatchedStore.openDataStore(Files.createTempDirectory("tm-avatar-watched").resolve(WatchedStore.FILE_NAME).toFile())),
        services = {
            DesktopExtras(
                prefs = DesktopPrefs(dir.resolve("desktop.properties")),
                updates = UpdateScheduler(settings.updatePrefs, check = { _, _ -> false }, onSkip = {}),
                watchCache = DesktopWatchCache(settings, { dir.resolve("cache") }),
            )
        },
    )
    private val asha = Account(name = "Asha Rao", username = "asha", miniThumbnail = null, photoFileId = 0)

    private fun case(widthDp: Int, density: Float, rtl: Boolean, update: Boolean, check: ComposeUiTest.() -> Unit) {
        val name = "${widthDp}dp-x$density-${if (rtl) "rtl" else "ltr"}${if (update) "-dot" else ""}"
        runDesktopComposeUiTest((widthDp * density).toInt(), (500 * density).toInt()) {
            setContent {
                CompositionLocalProvider(
                    LocalDensity provides Density(density),
                    LocalBackStack provides shell.backStack,
                    LocalRemoteArrows provides false,
                ) {
                    TmMaterialTheme(dark = true) {
                        // Inside the theme: it provides the language's own layout direction.
                        CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                            Box(Modifier.size(widthDp.dp, 500.dp)) {
                                NavFrame(shell, if (update) NavUpdate("Update", "1.30.0") else null, asha) {}
                            }
                        }
                    }
                }
            }
            waitUntil(timeoutMillis = 10_000) { onAllNodes(hasContentDescription(L.browseTabHome) and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
            waitForIdle()
            System.getenv("TMPLAYER_SHOTS")?.takeIf { it.isNotBlank() }?.let {
                File(it).mkdirs()
                ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(it, "nav-avatar-$name.png"))
            }
            // TMPLAYER_SHOTS_ONLY: draw every case's picture and let a failed measure pass (before and after pictures).
            if (System.getenv("TMPLAYER_SHOTS_ONLY") != null) runCatching { check() } else check()
        }
    }

    private fun ComposeUiTest.bounds(matcher: androidx.compose.ui.test.SemanticsMatcher): Rect =
        onNode(matcher, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    @Test
    fun `the picture is the token's size, centred on the bar's line, with its dot on the rim`() {
        for (width in listOf(800, 1280, 1920)) for (density in listOf(1f, 1.5f, 2f)) for (rtl in listOf(false, true)) for (update in listOf(false, true)) {
            case(width, density, rtl, update) {
                val who = "${width}dp x$density ${if (rtl) "rtl" else "ltr"} ${if (update) "dot" else ""}"
                val tol = if (density == 1.5f) 1f else 0.5f
                val picture = bounds(hasTestTag(NAV_PICTURE_TAG))
                val account = bounds(hasTestTag(NAV_ACCOUNT_TAG))
                val home = bounds(hasContentDescription(L.browseTabHome) and hasClickAction())
                val places = listOf(L.browseTabHome, L.navChats, L.commonSearch, L.navDownloads)
                    .map { bounds(hasContentDescription(it) and hasClickAction()) }
                // One size token: the picture (twice the pixels at density 2, so a sharp one) and its cell.
                assertEquals("$who: picture width", FloatingChrome.AvatarPicture.value * density, picture.width, tol)
                assertEquals("$who: picture height", FloatingChrome.AvatarPicture.value * density, picture.height, tol)
                assertTrue("$who: the picture is bigger than the old 22 dp", picture.width >= 30f * density - tol)
                assertEquals("$who: the account's cell is as high as the places'", home.height, account.height, tol)
                assertEquals("$who: and as wide", home.width, account.width, tol)
                assertTrue("$who: the 48 dp target fits the cell", account.height >= FloatingChrome.AvatarTarget.value * density - tol)
                // The same centre line as every other cell, and the picture on its cell's middle.
                val lines = (places + account).map { it.center.y }
                assertTrue("$who: cells' centre lines differ: $lines", lines.max() - lines.min() <= tol)
                assertEquals("$who: picture centre down the cell", account.center.y, picture.center.y, tol)
                assertEquals("$who: picture centre across the cell", account.center.x, picture.center.x, tol)
                assertTrue("$who: the picture stays in its cell", picture.left >= account.left && picture.right <= account.right)
                if (update) {
                    val dot = bounds(hasTestTag(NAV_DOT_TAG))
                    assertEquals("$who: the dot is ${FloatingChrome.AvatarDot} across", FloatingChrome.AvatarDot.value * density, dot.width, tol)
                    // On the rim of the ring's circle (radius Avatar / 2) at the top end, 45 degrees up.
                    val rim = FloatingChrome.Avatar.value / 2 * density
                    val off = hypot(dot.center.x - picture.center.x, dot.center.y - picture.center.y)
                    assertEquals("$who: the dot's centre is on the rim", rim, off, tol * 2)
                    assertTrue("$who: the dot is above the picture's middle", dot.center.y < picture.center.y)
                    // The end side: right in LTR, left in RTL.
                    assertTrue("$who: the dot is on the end side", if (rtl) dot.center.x < picture.center.x else dot.center.x > picture.center.x)
                    assertTrue(
                        "$who: the dot $dot is clipped by the cell $account",
                        dot.left >= account.left - tol && dot.right <= account.right + tol && dot.top >= account.top - tol && dot.bottom <= account.bottom + tol,
                    )
                }
            }
        }
    }
}
