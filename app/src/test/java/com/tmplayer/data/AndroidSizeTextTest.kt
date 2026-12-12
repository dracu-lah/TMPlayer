package com.tmplayer.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.i18n.SizeText
import com.tmplayer.i18n.Translator
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Storage sizes on Android read as the device's own settings write them (Q2): in thousands, so a
 * figure here and Android's App info agree instead of differing by 7 per cent.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class AndroidSizeTextTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        SizeText.platform = null
    }

    @Test
    fun `the shared formatter writes sizes the way Android's settings do`() {
        val en = Translator.english().formatter
        val bytes = 1_500_000_000L
        // 1024-based, as before: what the device's own settings would not say.
        assertEquals("1.4 GB", en.size(bytes))

        AndroidSizeText.install(context)

        assertEquals(android.text.format.Formatter.formatShortFileSize(context, bytes), en.size(bytes))
        assertEquals("1.5 GB", en.size(bytes))
        assertEquals("1.5 GB", en.bytes(bytes))
        assertEquals("350 MB", en.size(350_000_000L))
    }
}
