package com.tmplayer.data

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** How much playing leaves behind on this device: one video on a TV and in Low storage mode. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class WatchCacheRuleHereTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val settings = SettingsStore(context)

    @Before
    fun disk() {
        org.robolectric.shadows.ShadowStatFs.registerStats(context.filesDir, 10_000_000, 5_000_000, 5_000_000)
        org.robolectric.shadows.ShadowStatFs.registerStats(AndroidPaths.cacheDir(context), 10_000_000, 5_000_000, 5_000_000)
    }

    @After
    fun clear() {
        FormFactor.override(false)
        runBlocking { settings.setLowStorageMode(false) }
    }

    private fun rule() = runBlocking { WatchCache.ruleHere(context) }

    @Test
    fun `a phone with room keeps more than one, a TV and Low storage mode one`() {
        FormFactor.override(false)
        assertTrue(rule() is CacheRule.WhileRoom)
        FormFactor.override(true)
        assertEquals(CacheRule.OneVideo, rule())
        FormFactor.override(false)
        runBlocking { settings.setLowStorageMode(true) }
        assertEquals(CacheRule.OneVideo, rule())
    }

    @Test
    fun `the log says why one video is kept, and the note is told the same`() = runBlocking {
        FormFactor.override(false)
        org.robolectric.shadows.ShadowLog.clear()
        assertTrue(rule() is CacheRule.WhileRoom)
        assertTrue(said().isEmpty())
        assertEquals(false, WatchCache.keepsOne(context, 0))
        settings.setLowStorageMode(true)
        assertEquals(CacheRule.OneVideo, rule())
        assertTrue(said().single().contains("Stream mode is on"))
        assertEquals(true, WatchCache.keepsOne(context, 0))
    }

    private fun said() = org.robolectric.shadows.ShadowLog.getLogsForTag("WatchCache").map { it.msg }
}
