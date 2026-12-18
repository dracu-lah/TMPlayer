package com.tmplayer.ui.about

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DeviceForm
import com.tmplayer.ui.components.ClayHold
import com.tmplayer.ui.components.LocalClayHold
import com.tmplayer.ui.components.deviceForm
import com.tmplayer.ui.components.escapeCloses
import com.tmplayer.ui.components.holdClayOnKeys
import com.tmplayer.ui.nav.BackHandler
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.Tv

/**
 * The automatic sponsor ask as a page of its own, the whole window (owner, 2026-12-08): the first
 * run's last step and the reminder ladder's asks (day 3, 7, 14, 30). One amount slider that starts
 * on the second notch and one primary button, with NO close button and NO Maybe later link:
 * "Continue" at 0 ([onContinue], no payment), "Sponsor <amount>" at any other notch, which goes on
 * to the list of ways and each way's own pay step with the amount already chosen. The words, the
 * steps and the way rows are [SponsorSheet]'s ([SponsorSheet] with `page = true`); this only gives
 * them the screen (safe area, a scroll when the window is short, one centred column).
 *
 * The slider takes the remote or the keyboard first, then Down walks to the button. An app never
 * traps Back (Android and Play review): Back (the remote's, the phone's button or swipe) calls
 * [onBack], which the host answers with one step back from the list and, from the slider, exactly
 * Continue; Esc calls [onEscape], also Continue. [index] and [onPick] keep the slider's value in the
 * host. The other arguments are [SponsorSheet]'s.
 */
@Composable
fun SponsorPage(
    way: SponsorWay,
    step: SponsorStep,
    onStep: (SponsorStep) -> Unit,
    onSponsor: (SponsorNotch) -> Unit,
    onCoffee: () -> Unit,
    onContinue: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onGithub: () -> Unit = {},
    onEscape: () -> Unit = onContinue,
    index: Int = -1,
    onPick: (Int) -> Unit = {},
    busy: Boolean = false,
    note: String? = null,
    art: Painter? = null,
    form: DeviceForm = deviceForm(),
    supportNote: Boolean = false,
) {
    val hold = remember { ClayHold() }
    BackHandler(enabled = true, onBack = onBack)
    val outer = when (form) {
        DeviceForm.Tv -> Modifier.padding(horizontal = Tv.SafeH, vertical = Tv.SafeV)
        DeviceForm.Desktop -> Modifier.padding(horizontal = 40.dp, vertical = 28.dp)
        DeviceForm.Phone -> Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 20.dp, vertical = 16.dp)
    }
    CompositionLocalProvider(LocalClayHold provides hold) {
        BoxWithConstraints(modifier.fillMaxSize()) {
            // A window too short for the picture (a television at 720p, a phone on its side) is compact.
            val compact = maxHeight < COMPACT_BELOW
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Tone.background)
                    .escapeCloses(onEscape)
                    .holdClayOnKeys(hold)
                    .then(outer)
                    .verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.Center,
            ) {
                SponsorSheet(
                    modifier = Modifier.widthIn(max = if (compact) COMPACT_COLUMN_MAX else PAGE_COLUMN_MAX),
                    compact = compact,
                    way = way,
                    step = step,
                    onStep = onStep,
                    onSponsor = onSponsor,
                    onCoffee = onCoffee,
                    onClose = onContinue,
                    onGithub = onGithub,
                    asking = true,
                    onContinue = onContinue,
                    page = true,
                    initialIndex = index,
                    onPick = onPick,
                    busy = busy,
                    note = note,
                    art = art,
                    form = form,
                    supportNote = supportNote,
                )
            }
        }
    }
}

/** The card's column on the page: the dialog's width, so the page and the sheet read alike. */
private val PAGE_COLUMN_MAX: Dp = 440.dp

/** Below this window height the page drops its picture and widens its column so the button shows without a scroll. */
private val COMPACT_BELOW: Dp = 480.dp
private val COMPACT_COLUMN_MAX: Dp = 640.dp
