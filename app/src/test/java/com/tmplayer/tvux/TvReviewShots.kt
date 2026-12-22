package com.tmplayer.tvux

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import java.io.File
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every television page of [SCREENS] as a picture for review, before and after a change to the
 * design system: at font 1.0 and 1.3, and right to left. Draws only when TV_SHOTS_DIR names a folder.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvReviewShots(private val screen: String, private val pass: String) {

    companion object {
        private val BIG = setOf("chatList", "details", "tvSearch", "history", "settings:Playback", "chatGrid")

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}-{1}")
        fun cases(): List<Array<Any>> = SCREENS.filter { it.content != null && it.name != "downloads" }.flatMap { spec ->
            buildList {
                add(arrayOf<Any>(spec.name, "f100"))
                if (spec.name in BIG) {
                    add(arrayOf<Any>(spec.name, "f130"))
                    add(arrayOf<Any>(spec.name, "rtl"))
                }
            }
        }
    }

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private val fixtures = Fixtures()

    @After
    fun tearDown() {
        fixtures.close()
        FormFactor.override(false)
        Motion.reduced = false
    }

    @Test
    fun shot() {
        val out = System.getenv("TV_SHOTS_DIR")
        assumeTrue(out != null)
        val spec = SCREENS.first { it.name == screen }
        val content = spec.content ?: return
        val ux = TvUxChecklist(rule, screen)
        FormFactor.override(true)
        rule.mainClock.autoAdvance = false
        val body = content(fixtures)
        rule.setContent {
            TMPlayerTheme {
                val base = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(base.density, if (pass == "f130") 1.3f else 1f),
                    LocalLayoutDirection provides if (pass == "rtl") LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) {
                    Box(Modifier.fillMaxSize().background(Tone.background)) { body() }
                }
            }
        }
        if (spec.remoteFirst) ux.windowForRemote()
        repeat(6) { Thread.sleep(100); ux.settle(300) }
        ux.windowForRemote()
        repeat(10) { if (ux.focused().isEmpty()) { Thread.sleep(50); ux.settle(300) } }
        spec.prepare(ux)
        val file = File(out, "${screen.replace(':', '-')}-$pass.png").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
