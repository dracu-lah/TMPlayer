package com.tmplayer.ui.components

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A2: a microphone only where the device has a speech recogniser to hand the words to. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VoiceSearchOfferedTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun offered(): Boolean {
        var voice: (() -> Unit)? = null
        rule.setContent { voice = rememberVoiceSearch("Say it") {} }
        rule.waitForIdle()
        return voice != null
    }

    @Test
    fun `no recogniser, no microphone`() = assertEquals(false, offered())

    @Suppress("DEPRECATION")
    @Test
    fun `a recogniser gives a microphone`() {
        val recogniser = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                packageName = "com.example.speech"
                name = "Recogniser"
            }
        }
        shadowOf(rule.activity.packageManager).addResolveInfoForIntent(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), recogniser)
        assertEquals(true, offered())
    }
}
