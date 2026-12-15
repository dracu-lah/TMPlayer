package com.tmplayer.ui.about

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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.tmplayer.data.DeviceForm
import com.tmplayer.ui.components.deviceForm
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Tone

/**
 * The code to scan with a phone, where the device has no payment app: a television and a computer
 * (S4c, S4a). Sponsor on the sheet opens it in the sheet's place.
 *
 * - **UPI** ([label] set): "Scan with your phone to sponsor ₹99", the code of the UPI link with that
 *   amount filled in ([link], `SponsorPrompt.upiLink`), the line naming the apps and the UPI ID to
 *   type by hand. [onCopy] (a computer) adds Copy the UPI ID.
 * - **Buy Me a Coffee** ([label] null): "Scan for Buy Me a Coffee" and the code of its page, where
 *   any amount is picked in the viewer's own currency. [github] says "Scan for GitHub Sponsors" for
 *   that page's code instead.
 *
 * Done ([onDone], the first stop for the remote and the keyboard) goes on to "Did it go through?";
 * Back, Esc and a press outside ([onBack]) bring the sheet back. Never in the Play build: its way
 * has no link (the hosts never build a [link] there).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SponsorScanDialog(
    link: String,
    label: String?,
    onDone: () -> Unit,
    onBack: () -> Unit,
    onCopy: (() -> Boolean)? = null,
    form: DeviceForm = deviceForm(),
    github: Boolean = false,
) {
    val done = remember { FocusRequester() }
    BasicAlertDialog(onDismissRequest = onBack, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        SponsorFrame(form, narrow = true, onEscape = onBack) {
            SponsorScanContent(link, label, onDone, onBack, onCopy, form, done, github)
        }
    }
    if (form != DeviceForm.Phone) {
        LaunchedEffect(Unit) {
            // Two frames: the dialog's window and its content are composed by then.
            withFrameNanos { }
            withFrameNanos { }
            val _ = runCatching { done.requestFocus() }
        }
    }
}

/** [SponsorScanDialog]'s page without its window, for the dialog and the render tests. [done] takes the first focus. */
@Composable
internal fun SponsorScanContent(
    link: String,
    label: String?,
    onDone: () -> Unit,
    onBack: () -> Unit,
    onCopy: (() -> Boolean)?,
    form: DeviceForm,
    done: FocusRequester = remember { FocusRequester() },
    github: Boolean = false,
) {
    val s = LocalStrings.current
    var copied by remember(link) { mutableStateOf(false) }
    val upi = label != null
    // The dialog's own focus manager: the window's would walk the page under it.
    val focusManager = LocalFocusManager.current
    Column(
        Modifier.fillMaxWidth().testTag(SponsorTags.SCAN).arrowsWalkFocus(focusManager),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            when {
                label != null -> s.supportScanTitle(label)
                github -> s.supportScanGithub
                else -> s.supportScanCoffee
            },
            style = MaterialTheme.typography.headlineSmall,
            color = Tone.text,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        // 200 dp on a television, so the whole page fits its 540 dp height without scrolling.
        QrPlate(link, s.supportQrFor(link), plate = if (form == DeviceForm.Tv) 200.dp else 230.dp)
        Text(
            if (upi) s.supportScanUpi else s.supportSponsorBmcNote,
            style = MaterialTheme.typography.bodyMedium,
            color = Tone.muted,
            textAlign = TextAlign.Center,
        )
        if (upi) {
            Text("${s.supportUpiId}: ${About.UPI_ID}", style = MaterialTheme.typography.bodyLarge, color = Tone.text, textAlign = TextAlign.Center)
        }
        SupportButton(
            s.supportThanksDone,
            onDone,
            Modifier.fillMaxWidth().focusRequester(done).testTag(SponsorTags.SCAN_DONE),
            primary = true,
        )
        if (upi && onCopy != null) {
            SupportButton(
                if (copied) s.supportUpiCopied else s.supportUpiCopy,
                { copied = onCopy() },
                Modifier.fillMaxWidth().testTag(SponsorTags.SCAN_COPY),
                icon = TmIcons.Copy,
            )
        }
        SupportButton(s.commonBack, onBack, Modifier.fillMaxWidth().testTag(SponsorTags.SCAN_BACK), icon = TmIcons.ArrowBack)
    }
}
