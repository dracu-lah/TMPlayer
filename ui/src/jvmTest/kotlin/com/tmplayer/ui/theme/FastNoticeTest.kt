package com.tmplayer.ui.theme

import com.tmplayer.data.CardIds
import com.tmplayer.data.FastChoice
import com.tmplayer.data.FastFacts
import com.tmplayer.data.FastReason
import com.tmplayer.data.FastVerdict
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.Languages
import com.tmplayer.i18n.Translator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** When Home says Fast mode came on, and that every language has its words. */
class FastNoticeTest {

    private val weak = FastFacts(totalMemoryBytes = 1_000_000_000L)
    private val scope = CoroutineScope(Dispatchers.Default)

    private fun store() = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-fast-notice").toFile().resolve(SettingsStore.FILE_NAME)),
    )

    @After
    fun tearDown() {
        scope.cancel()
        FastNotice.due = false
    }

    @Test
    fun `only for what Automatic did, once, and never on a child's Home`() {
        for (choice in FastChoice.entries) for (on in listOf(false, true)) for (closed in listOf(false, true)) for (kids in listOf(false, true)) {
            val expected = choice == FastChoice.Automatic && on && !closed && !kids
            assertEquals("$choice $on $closed $kids", expected, FastNotice.shows(choice, on, closed, kids))
        }
    }

    private suspend fun until(due: Boolean) = withTimeout(5_000) { while (FastNotice.due != due) delay(20) }

    @Test
    fun `it is due at start, goes when answered and never arrives on an open app`() = runBlocking {
        val settings = store()
        scope.launch { followFastNotice(settings, weak) }
        until(true)
        settings.dismissCard(CardIds.FAST_MODE)
        until(false)
        settings.reviveCard(CardIds.FAST_MODE)
        delay(300)
        assertFalse(FastNotice.due)
    }

    @Test
    fun `not with Fast mode Off, and not after Keep on the next start`() = runBlocking {
        val off = store().apply { setFastChoice(FastChoice.Off) }
        val kept = store().apply { dismissCard(CardIds.FAST_MODE) }
        for (settings in listOf(off, kept)) {
            scope.launch { followFastNotice(settings, weak) }
            delay(300)
            assertFalse(FastNotice.due)
        }
    }

    @Test
    fun `an answered animations card counts as answered, and Automatic still applies`() = runBlocking {
        val settings = store().apply { dismissCard(CardIds.EFFECTS_WEAK) }
        scope.launch { followFastNotice(settings, weak) }
        delay(300)
        assertFalse(FastNotice.due)
        assertEquals(FastVerdict(true, FastReason.Memory), settings.fastMode(weak).first())
    }

    @Test
    fun `every locale has the setting and the card in its own words`() {
        val en = Translator.english()
        for (language in Languages.all) {
            val s = Translator.load(language.tag)
            val lines = listOf(
                s.settingsFastMode, s.settingsFastModeDetail, s.settingsFastModeOnDevice, s.settingsFastModeOnSlow,
                s.settingsFastModeOnRenderer, s.settingsFastModeOffNow, s.settingsFastModeCardTitle, s.settingsFastModeCardBody,
            )
            assertTrue(language.tag, lines.all { it.isNotBlank() })
            assertFalse(language.tag, lines.any { '\u2013' in it || '\u2014' in it })
            assertTrue(language.tag, s.text("settings.keywords_fast_mode").contains("lag"))
            if (language.tag != Languages.ENGLISH) {
                assertNotEquals(language.tag, en.settingsFastModeCardBody, s.settingsFastModeCardBody)
                assertNotEquals(language.tag, en.settingsFastModeDetail, s.settingsFastModeDetail)
            }
        }
    }

    @Test
    fun `every locale has Reduce blur in its own words`() {
        val en = Translator.english()
        for (language in Languages.all) {
            val s = Translator.load(language.tag)
            val lines = listOf(
                s.settingsReduceBlur, s.settingsReduceBlurDetail, s.settingsReduceBlurOnDevice,
                s.settingsReduceBlurOnEffects, s.settingsReduceBlurOnFast, s.settingsReduceBlurOffNow,
            )
            assertTrue(language.tag, lines.all { it.isNotBlank() })
            assertFalse(language.tag, lines.any { '\u2013' in it || '\u2014' in it })
            assertTrue(language.tag, s.text("settings.keywords_reduce_blur").contains("blur"))
            if (language.tag != Languages.ENGLISH) {
                assertNotEquals(language.tag, en.settingsReduceBlurDetail, s.settingsReduceBlurDetail)
                assertNotEquals(language.tag, en.settingsEffectsFullDetail, s.settingsEffectsFullDetail)
            }
        }
    }
}
