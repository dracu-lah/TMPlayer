package com.tmplayer.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.tmplayer.data.FeedbackSender.State
import org.junit.Rule
import org.junit.Test

/** The Sent step shows the log report's TMP code under the FB code (Vivo Y36 report, 2026-12-18). */
class FeedbackSentCodesTest {

    @get:Rule
    val compose = createComposeRule()

    private val none = FeedbackActions(
        onEdit = {}, onNext = {}, onBack = {}, onSend = {}, onClose = {}, onGithub = null, onEmail = null,
        onAddShots = {}, onRemoveShot = {}, shotsOffered = false, shotKit = null,
    )

    @Test
    fun `the sent step shows both codes`() {
        compose.setContent { MaterialTheme { FeedbackBody(State.Sent("FB-7K3Q-M4XP", "TMP-7K3Q"), true, none) } }
        compose.onNodeWithTag(FeedbackTags.CODE).assertTextEquals("FB-7K3Q-M4XP")
        compose.onNodeWithTag(FeedbackTags.LOGS_CODE).assertTextEquals("TMP-7K3Q")
    }
}
