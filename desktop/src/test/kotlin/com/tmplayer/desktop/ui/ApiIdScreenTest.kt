package com.tmplayer.desktop.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.data.ApiPair
import com.tmplayer.data.ApiPairOutcome
import com.tmplayer.data.ApiPairStatus
import com.tmplayer.i18n.L
import com.tmplayer.ui.connect.API_HASH_FIELD_TAG
import com.tmplayer.ui.connect.API_HASH_SECOND_TAG
import com.tmplayer.ui.connect.API_ID_FIELD_TAG
import com.tmplayer.ui.connect.API_ID_STATUS_TAG
import com.tmplayer.ui.connect.API_RESET_TAG
import com.tmplayer.ui.connect.API_SAVE_TAG
import com.tmplayer.ui.connect.ApiIdPane
import com.tmplayer.ui.i18n.ProvideStrings
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Your own API ID" on the desktop (HX112): one hash box, a link to my.telegram.org, a wrong pair
 * refused, a pending pair said, and "Use the built in ID again" sending the built in pair.
 */
@OptIn(ExperimentalTestApi::class)
class ApiIdScreenTest {

    private val hash = "0123456789abcdef0123456789abcdef"

    @Test
    fun `a wrong pair is refused, a whole one is saved, and the built in ID comes back`() = runComposeUiTest {
        val chosen = ArrayList<ApiPair?>()
        var outcome = ApiPairOutcome.Pending
        setContent {
            ProvideStrings {
                TmMaterialTheme(dark = true) {
                    ApiIdPane(
                        status = ApiPairStatus(inUse = ApiPair.of(7, hash), wanted = ApiPair.of(7, hash)),
                        onSignOut = null,
                        severalAccounts = false,
                        choose = { pair -> chosen += pair; outcome },
                        onClose = {},
                    )
                }
            }
        }
        onNodeWithTag(API_ID_STATUS_TAG).assertIsDisplayed()
        onNodeWithText(L.apiidInUseOwn("7")).assertIsDisplayed()
        onNodeWithText(L.apiidOpenSite).assertIsDisplayed()
        onNodeWithTag(API_HASH_SECOND_TAG).assertDoesNotExist()

        onNodeWithTag(API_ID_FIELD_TAG).performTextReplacement("42")
        onNodeWithTag(API_HASH_FIELD_TAG).performTextReplacement(hash.take(31))
        onNodeWithTag(API_SAVE_TAG).performClick()
        waitForIdle()
        onNodeWithText(L.apiidHashWrong).assertIsDisplayed()
        assertTrue(chosen.isEmpty())

        onNodeWithTag(API_HASH_FIELD_TAG).performTextReplacement(hash)
        onNodeWithTag(API_SAVE_TAG).performClick()
        waitForIdle()
        assertEquals(listOf(ApiPair.of(42, hash)), chosen)
        onNodeWithText(L.apiidPending).assertIsDisplayed()

        outcome = ApiPairOutcome.InUse
        onNodeWithTag(API_RESET_TAG).performClick()
        waitForIdle()
        assertEquals(listOf(ApiPair.of(42, hash), null), chosen)
    }
}
