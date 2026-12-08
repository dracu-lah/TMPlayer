package com.tmplayer.ui.sponsor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tmplayer.R
import com.tmplayer.data.FormFactor
import com.tmplayer.data.OnboardingSteps
import com.tmplayer.data.SponsorPlace
import com.tmplayer.data.Store
import com.tmplayer.ui.about.SponsorSheet
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.Tone

/** The test tag of the first run's sponsor page. */
const val SPONSOR_SETUP_TAG = "sponsor-setup"

/**
 * The first run's sponsor page on a phone, a tablet and a television (place 1), after the chats and the player
 * steps: the same sheet as every other place, as a full page, with the line that says where to find
 * it again. Shown once ([OnboardingSteps.Step.Support] stores how it ended).
 *
 * It never takes the shared clock: showing it only moves the first ask anywhere else to day 3 of use
 * ([SponsorHost.claimSetup]). Back, Continue at nothing and Close end it as skipped and change
 * nothing else; "Remind me in 7 days" and "Don't ask again" mean what they say, for every place.
 * Sponsor and Buy Me a Coffee end it as opened, and the return asks how it went over the shell.
 */
@Composable
internal fun SponsorSetupPage(host: SponsorHost, onEnd: (OnboardingSteps.Outcome) -> Unit) {
    val way = host.way ?: return
    val context = LocalContext.current
    val s = LocalStrings.current
    val ui by Store.billing.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { val _ = host.claimSetup() }
    // A television puts the remote on the slider (Sponsor outside India) once the page is drawn.
    val tv = remember(context) { FormFactor.isTv(context) }
    val first = remember { FocusRequester() }
    if (tv) {
        LaunchedEffect(Unit) {
            repeat(3) {
                withFrameNanos { }
                if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            }
        }
    }
    val skip = { onEnd(OnboardingSteps.Outcome.Skipped) }
    BackHandler(onBack = skip)
    Box(
        Modifier
            .fillMaxSize()
            .background(Tone.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag(SPONSOR_SETUP_TAG),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SponsorSheet(
                way = way,
                onSponsor = { notch ->
                    sponsor(context, host, SponsorPlace.Setup, notch)
                    // Play's sheet keeps the page under it until the store answers.
                    if (notch.productId == null) onEnd(OnboardingSteps.Outcome.Opened)
                },
                onCoffee = {
                    coffee(context, host, SponsorPlace.Setup)
                    onEnd(OnboardingSteps.Outcome.Opened)
                },
                onRemind = {
                    host.remindLater(SponsorPlace.Setup)
                    skip()
                },
                onNever = {
                    host.never(SponsorPlace.Setup)
                    skip()
                },
                onClose = skip,
                busy = ui.busy,
                note = playNote(ui, s),
                art = painterResource(R.drawable.clay_sponsor),
                firstFocus = first,
            )
            Text(
                s.supportPlaceSetupNote,
                style = MaterialTheme.typography.bodySmall,
                color = Tone.muted,
                textAlign = TextAlign.Center,
            )
        }
    }
    // Play confirmed the gift made from this page: the thanks goes over the shell, the page ends.
    LaunchedEffect(ui.thanks) { if (ui.thanks) onEnd(OnboardingSteps.Outcome.Opened) }
}
