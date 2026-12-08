package com.tmplayer.ui.about

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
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
 * The sponsor card as a page of its own, the whole window: the first run's last step (owner,
 * 2026-12-08, "sponsor screens should be shown on onboarding"). The words, the steps and the way
 * rows are [SponsorSheet]'s, so a way added there shows here; this only gives them the screen
 * (safe area, a scroll when the window is short, one centred column) instead of a sheet or a dialog.
 *
 * The first control takes the remote or the keyboard (Sponsor, the way rows, the slider), as in the
 * sheet. Back (the remote's, the phone's button or swipe) calls [onBack], which the host answers with
 * one step back and, from the first step, Maybe later; Esc calls [onEscape], the whole card put off.
 * The arguments are [SponsorSheet]'s.
 */
@Composable
fun SponsorPage(
    way: SponsorWay,
    step: SponsorStep,
    onStep: (SponsorStep) -> Unit,
    onSponsor: (SponsorNotch) -> Unit,
    onCoffee: () -> Unit,
    onClose: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onGithub: () -> Unit = {},
    onEscape: () -> Unit = onClose,
    onContinue: () -> Unit = onClose,
    busy: Boolean = false,
    note: String? = null,
    art: Painter? = null,
    form: DeviceForm = deviceForm(),
) {
    val hold = remember { ClayHold() }
    BackHandler(enabled = true, onBack = onBack)
    val outer = when (form) {
        DeviceForm.Tv -> Modifier.padding(horizontal = Tv.SafeH, vertical = Tv.SafeV)
        DeviceForm.Desktop -> Modifier.padding(horizontal = 40.dp, vertical = 28.dp)
        DeviceForm.Phone -> Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 20.dp, vertical = 16.dp)
    }
    CompositionLocalProvider(LocalClayHold provides hold) {
        Box(
            modifier
                .fillMaxSize()
                .background(Tone.background)
                .escapeCloses(onEscape)
                .holdClayOnKeys(hold)
                .then(outer)
                .verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.Center,
        ) {
            SponsorSheet(
                modifier = Modifier.widthIn(max = PAGE_COLUMN_MAX),
                way = way,
                step = step,
                onStep = onStep,
                onSponsor = onSponsor,
                onCoffee = onCoffee,
                onClose = onClose,
                onGithub = onGithub,
                asking = true,
                onContinue = onContinue,
                busy = busy,
                note = note,
                art = art,
                form = form,
            )
        }
    }
}

/** The card's column on the page: the dialog's width, so the page and the sheet read alike. */
private val PAGE_COLUMN_MAX: Dp = 440.dp
