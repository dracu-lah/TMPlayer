package com.tmplayer.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Languages
import com.tmplayer.i18n.Translator
import com.tmplayer.online.HttpResponse
import com.tmplayer.online.HttpTransport
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.online.SpanishTitles
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** The Spanish titles row under Posters and details: only in Spanish, and picked with the remote. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SpanishTitlesRowTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val dir = TemporaryFolder()

    private val before = OnlineMetadata.current

    @After
    fun tearDown() {
        OnlineMetadata.current = before
        FormFactor.override(false)
        Translator.use(Languages.ENGLISH)
    }

    private fun show(language: String): OnlineMetadata {
        Translator.select(language, emptyList())
        FormFactor.override(true)
        val online = OnlineMetadata(
            buildKey = "test-key",
            store = MetadataStore(dir.newFile()),
            cache = MetadataCache(dir.newFolder()),
            appVersion = "test",
            http = HttpTransport { HttpResponse(404, body = "{}".toByteArray()) },
        )
        OnlineMetadata.current = online
        rule.setContent {
            TMPlayerTheme {
                LazyColumn { onlineMetadataSection(spanish = SpanishTitles.applies(Translator.messages.tag)) }
            }
        }
        rule.waitForIdle()
        remoteWindow(rule.activity.window)
        return online
    }

    /** A window the remote works in: out of touch mode and holding focus, as on a television. */
    private fun remoteWindow(window: android.view.Window) {
        val viewRoot = window.decorView.parent
        for (call in listOf("ensureTouchMode" to false, "windowFocusChanged" to true)) {
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(
                viewRoot,
                call.first,
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, call.second),
            )
        }
        rule.waitForIdle()
    }

    @Test
    fun hiddenOutsideSpanish() {
        val _ = show("de")
        assertTrue(rule.onAllNodes(hasText(L.metadataSpanishTitles)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun theRemotePicksSpain() {
        val online = show("es-419")
        val row = hasText(L.metadataSpanishTitles) and hasClickAction()
        rule.onNode(row).requestFocus()
        rule.onNode(row).assertIsFocused()
        rule.onNode(row).performKeyInput { pressKey(Key.Enter) }
        rule.waitForIdle()
        remoteWindow(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!)
        val spain = hasText(L.metadataSpanishSpain) and hasClickAction()
        rule.onNode(spain).requestFocus()
        rule.onNode(spain).assertIsFocused()
        rule.onNode(spain).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        assertEquals(SpanishTitles.Spain, online.store.now.spanishTitles)
    }
}
