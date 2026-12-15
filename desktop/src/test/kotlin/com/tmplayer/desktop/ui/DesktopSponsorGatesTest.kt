package com.tmplayer.desktop.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.data.ChatGate
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SupportReminder
import com.tmplayer.platform.Background
import com.tmplayer.ui.sponsor.SponsorHost
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files

/**
 * The desktop sheet fails closed (DR7): a kids lock, or a lock not read yet, leaves the host
 * unavailable and its gates unread; an ordinary profile gets the sheet.
 */
@OptIn(ExperimentalTestApi::class)
class DesktopSponsorGatesTest {

    private val settings = SettingsStore(
        SettingsStore.openDataStore(Files.createTempDirectory("tm-gates").resolve(SettingsStore.FILE_NAME).toFile()),
    )

    @Before
    fun before() {
        SupportReminder.asking = true
        SupportReminder.links = true
    }

    @After
    fun after() {
        ChatGate.set(null)
    }

    private fun androidx.compose.ui.test.ComposeUiTest.wire(host: SponsorHost) {
        setContent { TmMaterialTheme(dark = true) { WireDesktopSponsor(host) } }
        waitForIdle()
    }

    @Test
    fun `a kids lock gives no sheet`() = runComposeUiTest {
        ChatGate.set(setOf(1L))
        val host = SponsorHost(settings, Background.scope)
        wire(host)
        assertTrue(host.kidsLock)
        assertFalse(host.available)
    }

    @Test
    fun `a lock not read yet gives no sheet and gates not read`() = runComposeUiTest {
        ChatGate.unreadForTest()
        val host = SponsorHost(settings, Background.scope)
        wire(host)
        assertTrue(host.kidsLock)
        assertFalse(host.gatesRead)
        assertFalse(host.available)
    }

    @Test
    fun `an ordinary profile gets the sheet`() = runComposeUiTest {
        ChatGate.set(null)
        val host = SponsorHost(settings, Background.scope)
        wire(host)
        waitUntil(timeoutMillis = 5_000) { host.gatesRead }
        assertFalse(host.kidsLock)
        assertTrue(host.available)
    }
}
