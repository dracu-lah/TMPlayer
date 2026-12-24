package com.tmplayer.ui.about

import com.tmplayer.ui.theme.rememberMotion
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.tmplayer.data.DeviceForm
import com.tmplayer.ui.components.ClayMotion
import com.tmplayer.ui.components.deviceForm
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone

/** Which page of the thank-you is up. */
enum class SponsorThanksStep {
    /** Back from UPI or Buy Me a Coffee: "Did it go through?" (nothing can tell the app). */
    Return,

    /** The viewer said it did not: a kind line and Done. */
    NotThisTime,

    /** The thanks: the picture, "Thank you" and Done, nothing else (owner, 2026-12-08). */
    Thanks,
}

/**
 * The thank-you (place 10), shown once after a gift.
 *
 * - [SponsorThanksStep.Return] (UPI and Buy Me a Coffee, which cannot tell the app): "Did it go
 *   through?" with "Yes, I supported" ([onSupported], the host keeps the honour badge with
 *   `store.markSupporter`) and "Not this time" ([onNotThisTime], nothing is kept), the same size.
 * - [SponsorThanksStep.NotThisTime]: "Nothing lost. Thank you for trying." and Done.
 * - [SponsorThanksStep.Thanks] (Play starts here, since the store confirms): the thank-you picture
 *   ([art], settling in and floating), "Thank you", the body, the medal ([since], [medalArt]), the
 *   developer's own note, "every feature stays free", then Done ([onDone]), Share TMPlayer
 *   ([onShare]) and Write to me ([onWrite]; null hides it).
 *
 * On a television and a computer the first button of each page takes the focus as the page comes
 * up ([form] other than a phone). Done and Back both call [onDone]; on Play the host consumes the
 * purchase there (`SupporterBilling.consumeAfterThanks`).
 */
@Composable
fun SponsorThanks(
    start: SponsorThanksStep,
    onSupported: () -> Unit,
    onNotThisTime: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    art: Painter? = null,
    form: DeviceForm = deviceForm(),
) {
    var step by rememberSaveable { mutableStateOf(start) }
    val first = remember { FocusRequester() }
    val motion = rememberMotion()
    val focusManager = LocalFocusManager.current
    AnimatedContent(
        targetState = step,
        transitionSpec = { fadeIn(Motion.enter(Motion.Role.FadeLarge, motion)) togetherWith fadeOut(Motion.leave(Motion.Role.Fade, motion)) },
        label = "sponsorThanks",
        modifier = modifier.fillMaxWidth().arrowsWalkFocus(focusManager),
    ) { shown ->
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (shown) {
                SponsorThanksStep.Return -> ReturnPage(first, art, onYes = {
                    onSupported()
                    step = SponsorThanksStep.Thanks
                }, onNo = {
                    onNotThisTime()
                    step = SponsorThanksStep.NotThisTime
                })
                SponsorThanksStep.NotThisTime -> NotThisTimePage(first, art, onDone)
                SponsorThanksStep.Thanks -> ThanksPage(first, art, form, onDone)
            }
        }
    }
    if (form != DeviceForm.Phone) {
        LaunchedEffect(step) {
            // The page is composed once the cross-fade has made it.
            withFrameNanos { }
            withFrameNanos { }
            val _ = runCatching { first.requestFocus() }
        }
    }
}

@Composable
private fun ReturnPage(first: FocusRequester, art: Painter?, onYes: () -> Unit, onNo: () -> Unit) {
    val s = LocalStrings.current
    SponsorArt(art, size = 96.dp)
    Text(s.supportReturnTitle, style = MaterialTheme.typography.headlineSmall, color = Tone.text, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
    SupportButton(s.supportReturnYes, onYes, Modifier.fillMaxWidth().focusRequester(first).testTag(ThanksTags.YES), primary = true, icon = TmIcons.Favorite)
    SupportButton(s.supportReturnNo, onNo, Modifier.fillMaxWidth().testTag(ThanksTags.NO))
}

@Composable
private fun NotThisTimePage(first: FocusRequester, art: Painter?, onDone: () -> Unit) {
    val s = LocalStrings.current
    SponsorArt(art, size = 96.dp)
    Text(s.supportReturnNoNote, style = MaterialTheme.typography.titleMedium, color = Tone.text, textAlign = TextAlign.Center)
    SupportButton(s.supportThanksDone, onDone, Modifier.fillMaxWidth().focusRequester(first).testTag(ThanksTags.DONE), primary = true)
}

@Composable
private fun ThanksPage(first: FocusRequester, art: Painter?, form: DeviceForm, onDone: () -> Unit) {
    val s = LocalStrings.current
    SponsorArt(art, size = if (form == DeviceForm.Tv) 128.dp else 112.dp, motion = ClayMotion.SettleThenFloat)
    Text(s.supportThanksHeadline, style = MaterialTheme.typography.headlineMedium, color = Tone.text, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
    SupportButton(s.supportThanksDone, onDone, Modifier.fillMaxWidth().focusRequester(first).testTag(ThanksTags.DONE), primary = true)
}

/**
 * [SponsorThanks] in a dialog for a television and a computer; Back, Esc and a press outside are
 * Done ([onDone]). The arguments are [SponsorThanks]'s.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SponsorThanksDialog(
    start: SponsorThanksStep,
    onSupported: () -> Unit,
    onNotThisTime: () -> Unit,
    onDone: () -> Unit,
    art: Painter? = null,
    form: DeviceForm = deviceForm(),
) {
    BasicAlertDialog(onDismissRequest = onDone, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        SponsorFrame(form, narrow = true, onEscape = onDone) {
            SponsorThanks(start, onSupported, onNotThisTime, onDone, art = art, form = form)
        }
    }
}

/** Test tags of the thank-you's buttons. */
object ThanksTags {
    const val YES = "thanks-yes"
    const val NO = "thanks-no"
    const val DONE = "thanks-done"
}
