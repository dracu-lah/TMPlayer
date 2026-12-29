package com.tmplayer.data

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class PlayListingTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val settings get() = SettingsStore(app)
    private val scope = CoroutineScope(Dispatchers.Default)

    private fun install(name: String) = shadowOf(app.packageManager).installPackage(
        PackageInfo().apply {
            packageName = name
            applicationInfo = ApplicationInfo().apply {
                packageName = name
                enabled = true
            }
        },
    )

    @Before
    fun setUp() = runBlocking {
        PlayNotice.due = false
        settings.setPlayListed(false)
    }

    @After
    fun tearDown() {
        scope.cancel()
        PlayNotice.due = false
    }

    @Test
    fun `offered only by the GitHub build, switched on, with a Play Store, not installed, outside kids`() {
        assertTrue(PlayListing.offered(githubBuild = true, listed = true, storeHere = true, installed = false, kids = false))
        assertFalse("Play, F-Droid and preview builds", PlayListing.offered(false, true, true, false, false))
        assertFalse("switched off", PlayListing.offered(true, false, true, false, false))
        assertFalse("no Play Store", PlayListing.offered(true, true, false, false, false))
        assertFalse("already installed", PlayListing.offered(true, true, true, true, false))
        assertFalse("kids", PlayListing.offered(true, true, true, false, true))
    }

    @Test
    fun `the device's Play Store and an installed Play build are seen`() {
        assertFalse(PlayListing.offeredHere(app, listed = true, kids = false))
        install("com.android.vending")
        assertEquals(PlayListing.githubBuild, PlayListing.offeredHere(app, listed = true, kids = false))
        assertFalse(PlayListing.offeredHere(app, listed = false, kids = false))
        install(PlayListing.PACKAGE)
        assertFalse(PlayListing.offeredHere(app, listed = true, kids = false))
    }

    @Test
    fun `nothing comes up in the run that first hears the page is live`() = runBlocking {
        install("com.android.vending")
        val following = scope.launch { followPlayNotice(app, settings) }
        delay(300)
        settings.setPlayListed(true)
        delay(300)
        assertFalse(PlayNotice.due)
        following.cancel()
    }

    @Test
    fun `the next start shows it once, and a dismissed card stays away`() = runBlocking {
        install("com.android.vending")
        settings.setPlayListed(true)
        val first = scope.launch { followPlayNotice(app, settings) }
        withTimeout(5_000) { while (!PlayNotice.due) delay(20) }
        // Switched off again: the card goes.
        settings.setPlayListed(false)
        withTimeout(5_000) { while (PlayNotice.due) delay(20) }
        first.cancel()

        settings.setPlayListed(true)
        settings.dismissCard(CardIds.PLAY_LISTED)
        PlayNotice.due = false
        val next = scope.launch { followPlayNotice(app, settings) }
        delay(500)
        assertFalse(PlayNotice.due)
        next.cancel()
    }
}
