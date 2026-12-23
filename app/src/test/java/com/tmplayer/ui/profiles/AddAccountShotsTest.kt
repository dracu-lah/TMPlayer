package com.tmplayer.ui.profiles

import android.graphics.Bitmap
import com.tmplayer.ui.browse.tvSheetWidth
import com.tmplayer.ui.browse.SheetPanel
import androidx.compose.ui.unit.dp
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.Alignment
import androidx.compose.runtime.remember
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.tmplayer.data.AuthState
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.auth.LoginScreen
import com.tmplayer.ui.lock.ProfileFlow
import com.tmplayer.ui.lock.ProfilesGate
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

/**
 * Every step of Add account as a picture, on a television and a phone (font 1.0, 2.0 and right to
 * left). Draws only when ADD_ACCOUNT_SHOTS_DIR names a folder.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class AddAccountShotsTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private var kit: ProfileKit? = null
    private val out = System.getenv("ADD_ACCOUNT_SHOTS_DIR")

    @After
    fun tearDown() {
        kit?.platform?.hold?.complete(Unit)
        kit?.close()
        FormFactor.override(false)
        Motion.reduced = false
    }

    private enum class Step { Picker, Ask, Wait, Error, SignIn }

    @Test @Config(qualifiers = TV) fun tvSheet() {
        assumeTrue(out != null)
        FormFactor.override(true)
        rule.setContent {
            TMPlayerTheme {
                Box(Modifier.fillMaxSize().background(Tone.background), contentAlignment = Alignment.CenterEnd) {
                    SheetPanel(
                        width = tvSheetWidth(960.dp), first = remember { FocusRequester() }, account = null, profile = null,
                        name = "Asha", username = "asha", favouriteCount = 0, watchingCount = 0, watchedCount = 0, several = false,
                        updateVersion = null, onFavourites = {}, onHistory = {}, onWatchLater = {}, onSettings = {},
                        onSwitchOrAdd = {}, onRefresh = null, onUpdate = {}, onAbout = {}, onClose = {}, title = "Asha",
                    )
                }
            }
        }
        rule.waitForIdle()
        save("tv-0-account-sheet")
    }

    @Test @Config(qualifiers = TV) fun tvPicker() = shot("tv-1-picker", Step.Picker, tv = true)
    @Test @Config(qualifiers = TV) fun tvAsk() = shot("tv-2-pressed", Step.Ask, tv = true)
    @Test @Config(qualifiers = TV) fun tvWait() = shot("tv-3-wait", Step.Wait, tv = true)
    @Test @Config(qualifiers = TV) fun tvError() = shot("tv-4-error", Step.Error, tv = true)
    @Test @Config(qualifiers = TV) fun tvSignIn() = shot("tv-5-sign-in", Step.SignIn, tv = true)
    @Test @Config(qualifiers = TV) fun tvRtl() = shot("tv-2-pressed-rtl", Step.Ask, tv = true, rtl = true)

    @Test @Config(qualifiers = PHONE) fun phonePicker() = shot("phone-1-picker", Step.Picker)
    @Test @Config(qualifiers = PHONE) fun phoneAsk() = shot("phone-2-pressed", Step.Ask)
    @Test @Config(qualifiers = PHONE) fun phoneWait() = shot("phone-3-wait", Step.Wait)
    @Test @Config(qualifiers = PHONE) fun phoneError() = shot("phone-4-error", Step.Error)
    @Test @Config(qualifiers = PHONE) fun phoneSignIn() = shot("phone-5-sign-in", Step.SignIn)
    @Test @Config(qualifiers = PHONE) fun phoneBig() = shot("phone-2-pressed-font2", Step.Ask, font = 2f)
    @Test @Config(qualifiers = PHONE) fun phonePickerBig() = shot("phone-1-picker-font2", Step.Picker, font = 2f)
    @Test @Config(qualifiers = PHONE) fun phoneRtl() = shot("phone-2-pressed-rtl", Step.Ask, rtl = true)
    @Test @Config(qualifiers = PHONE) fun phoneSignInRtl() = shot("phone-5-sign-in-rtl", Step.SignIn, rtl = true)

    private fun shot(name: String, step: Step, tv: Boolean = false, font: Float = 1f, rtl: Boolean = false) {
        assumeTrue(out != null)
        Motion.reduced = true
        if (tv) FormFactor.override(true)
        val k = (if (step == Step.Picker) ProfileKit("Asha", "Ben") else ProfileKit("Asha")).also { kit = it }
        if (step == Step.SignIn) runBlocking { k.switcher.add() }
        if (step == Step.Error) k.base.free = 1L shl 20
        if (step == Step.Wait) k.platform.hold = CompletableDeferred()
        val flow: ProfileFlow = k.flow()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            TMPlayerTheme {
                val base = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(base.density, font),
                    LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        ProfilesGate(flow, signInStep = step == Step.SignIn) {
                            if (step == Step.SignIn) {
                                LoginScreen(state = AuthState.Qr("tg://login?token=AAAA"), onSubmitPassword = {}, submitError = null)
                            } else {
                                Text("Home", color = Tone.text)
                            }
                        }
                    }
                }
            }
        }
        settle()
        // Past the picker at launch, into the open profile's shell.
        if (step == Step.SignIn) {
            rule.runOnIdle { flow.close() }
            settle()
        }
        if (step == Step.Ask || step == Step.Wait || step == Step.Error) {
            rule.runOnIdle { flow.add() }
            settle()
            // The page that says what happens, once there is one: on to what follows it.
            val next = hasText("Continue") and hasClickAction()
            if (step != Step.Ask && rule.onAllNodes(next).fetchSemanticsNodes().isNotEmpty()) {
                rule.onNode(next).performClick()
                settle()
            }
        }
        save(name)
    }

    private fun save(name: String) {
        val bitmap = rule.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap()
        val file = File(out!!).apply { mkdirs() }.resolve("$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The flow's work runs on its own threads: real time passes between the frames. */
    private fun settle() {
        repeat(30) {
            rule.mainClock.advanceTimeBy(100)
            Thread.sleep(30)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private companion object {
        const val TV = "w960dp-h540dp-land-television-night-xhdpi"
        const val PHONE = "w360dp-h740dp-port-night-xhdpi"
    }
}
