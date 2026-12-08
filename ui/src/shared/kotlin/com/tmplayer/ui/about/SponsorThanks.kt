package com.tmplayer.ui.about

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
import com.tmplayer.ui.components.SupporterMedal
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

    /** The thanks: the picture, the medal, the developer's note, Share and Write to me. */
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
    since: String?,
    onSupported: () -> Unit,
    onNotThisTime: () -> Unit,
    onShare: () -> Unit,
    onWrite: (() -> Unit)?,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    art: Painter? = null,
    medalArt: Painter? = null,
    form: DeviceForm = deviceForm(),
) {
    var step by rememberSaveable { mutableStateOf(start) }
    val first = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    AnimatedContent(
        targetState = step,
        transitionSpec = { fadeIn(Motion.standard(Motion.Normal)) togetherWith fadeOut(Motion.standard(Motion.Fast)) },
        label = "sponsorThanks",
        modifier = modifier.fillMaxWidth().arrowsWalkFocus(focusManager),
    ) { shown ->
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (shown) {
                SponsorThanksStep.Return -> ReturnPage(first, onYes = {
                    onSupported()
                    step = SponsorThanksStep.Thanks
                }, onNo = {
                    onNotThisTime()
                    step = SponsorThanksStep.NotThisTime
                })
                SponsorThanksStep.NotThisTime -> NotThisTimePage(first, onDone)
                SponsorThanksStep.Thanks -> ThanksPage(first, since, art, medalArt, form, onShare, onWrite, onDone)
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
private fun ReturnPage(first: FocusRequester, onYes: () -> Unit, onNo: () -> Unit) {
    val s = LocalStrings.current
    HeartCircle()
    Text(s.supportReturnTitle, style = MaterialTheme.typography.headlineSmall, color = Tone.text, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
    SupportButton(s.supportReturnYes, onYes, Modifier.fillMaxWidth().focusRequester(first).testTag(ThanksTags.YES), primary = true, icon = TmIcons.Favorite)
    SupportButton(s.supportReturnNo, onNo, Modifier.fillMaxWidth().testTag(ThanksTags.NO))
}

@Composable
private fun NotThisTimePage(first: FocusRequester, onDone: () -> Unit) {
    val s = LocalStrings.current
    HeartCircle()
    Text(s.supportReturnNoNote, style = MaterialTheme.typography.titleMedium, color = Tone.text, textAlign = TextAlign.Center)
    SupportButton(s.supportThanksDone, onDone, Modifier.fillMaxWidth().focusRequester(first).testTag(ThanksTags.DONE), primary = true)
}

@Composable
private fun ThanksPage(
    first: FocusRequester,
    since: String?,
    art: Painter?,
    medalArt: Painter?,
    form: DeviceForm,
    onShare: () -> Unit,
    onWrite: (() -> Unit)?,
    onDone: () -> Unit,
) {
    val s = LocalStrings.current
    SponsorArt(art, size = if (form == DeviceForm.Tv) 128.dp else 112.dp, motion = ClayMotion.SettleThenFloat)
    Text(s.supportThanksHeadline, style = MaterialTheme.typography.headlineMedium, color = Tone.text, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
    Text(s.supportThanksBody, style = MaterialTheme.typography.titleMedium, color = Tone.text, textAlign = TextAlign.Center)
    SupporterMedal(since, art = medalArt, size = 88.dp)
    Text(s.supportThanksNote, style = MaterialTheme.typography.bodyMedium, color = Tone.muted, textAlign = TextAlign.Center)
    Text(s.supportThanksFree, style = MaterialTheme.typography.bodySmall, color = Tone.muted, textAlign = TextAlign.Center)
    SupportButton(s.supportThanksDone, onDone, Modifier.fillMaxWidth().focusRequester(first).testTag(ThanksTags.DONE), primary = true)
    SupportButton(s.supportShareRow, onShare, Modifier.fillMaxWidth().testTag(ThanksTags.SHARE), icon = TmIcons.Share)
    Text(s.supportShareDetail, style = MaterialTheme.typography.bodySmall, color = Tone.muted, textAlign = TextAlign.Center)
    if (onWrite != null) SupportButton(s.supportThanksWrite, onWrite, Modifier.fillMaxWidth().testTag(ThanksTags.WRITE), quiet = true, icon = TmIcons.Email)
}

/**
 * [SponsorThanks] in a dialog for a television and a computer; Back, Esc and a press outside are
 * Done ([onDone]). The arguments are [SponsorThanks]'s.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SponsorThanksDialog(
    start: SponsorThanksStep,
    since: String?,
    onSupported: () -> Unit,
    onNotThisTime: () -> Unit,
    onShare: () -> Unit,
    onWrite: (() -> Unit)?,
    onDone: () -> Unit,
    art: Painter? = null,
    medalArt: Painter? = null,
    form: DeviceForm = deviceForm(),
) {
    BasicAlertDialog(onDismissRequest = onDone, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        SponsorFrame(form, narrow = true, onEscape = onDone) {
            SponsorThanks(start, since, onSupported, onNotThisTime, onShare, onWrite, onDone, art = art, medalArt = medalArt, form = form)
        }
    }
}

/** Test tags of the thank-you's buttons. */
object ThanksTags {
    const val YES = "thanks-yes"
    const val NO = "thanks-no"
    const val DONE = "thanks-done"
    const val SHARE = "thanks-share"
    const val WRITE = "thanks-write"
}
