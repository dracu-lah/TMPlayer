package com.tmplayer.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.Modifier
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.TvHeaderEdge
import com.tmplayer.ui.components.TvNoticeStack
import com.tmplayer.ui.components.tvNoticePlacement
import com.tmplayer.ui.theme.Motion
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
import org.robolectric.util.ReflectionHelpers

/** The TV layout nudge stands in the notice slot, takes the remote on Switch, and Back is Not now. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LayoutNudgeTvTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
        TvHeaderEdge.clear(this)
        LayoutNudge.offer.value = null
    }

    private fun leaveTouchMode() {
        val root = rule.activity.window.decorView.parent
        ReflectionHelpers.callInstanceMethod<Any>(
            root, "ensureTouchMode",
            ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        ReflectionHelpers.callInstanceMethod<Any>(
            root, "windowFocusChanged",
            ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true),
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun `tv, the card sits under the header, holds Switch focused, and Back is Not now`() {
        FormFactor.override(true)
        leaveTouchMode()
        Motion.reduced = true
        TvHeaderEdge.report(this, 200)
        var bounds = androidx.compose.ui.geometry.Rect.Zero
        var later = 0
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize()) {
                    LayoutNudgeCard(
                        toTv = false,
                        onSwitch = {},
                        onLater = { later++ },
                        onNever = {},
                        modifier = Modifier.tvNoticePlacement(TvNoticeStack.Priority.Question)
                            .onGloballyPositioned { bounds = it.boundsInWindow() },
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.waitForIdle()
        assertTrue("card under the header edge: $bounds", bounds.height > 0f && bounds.top >= 200f)
        rule.onNodeWithText(L.interfaceNudgeSwitch).assertIsDisplayed()
        rule.onNodeWithText(L.interfaceNudgeSwitch).assertIsFocused()
        rule.activity.onBackPressedDispatcher.onBackPressed()
        rule.waitForIdle()
        assertEquals("Back is Not now", 1, later)
    }
}
