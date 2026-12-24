package com.tmplayer.ui.sponsor

import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.MaterialTheme
import com.tmplayer.ui.components.TextLineSkeleton
import com.tmplayer.ui.components.SkeletonBox
import com.tmplayer.ui.components.skeletonSemantics
import com.tmplayer.ui.components.rememberSkeletonLabel
import com.tmplayer.ui.components.rememberShimmer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The first run's last step ([com.tmplayer.data.SetupFlow.Next.Card], owner 2026-12-08): the sponsor
 * card, full screen, once, between the chats step and Home, the same on the phone, the tablet, the
 * television and the desktop. The card itself is drawn by the host's sponsor layer
 * ([com.tmplayer.ui.about.SponsorPage], over this); this only decides whether it shows and ends the
 * setup when it is over, so nothing else of the shell is up while it is:
 *
 * 1. It waits for what the sponsor flow needs to know ([SponsorHost.firstRunReady]: the kids lock and
 *    the profile's PIN read, and a way to pay, which Play's prices can take a moment to bring), at
 *    most [FIRST_RUN_CARD_WAIT_MS].
 * 2. [SponsorHost.showFirstRun] claims it under the shared rules: never for a kids lock or a PIN
 *    profile, with no way to pay, with asking off, or when it was shown before (a second sign in on
 *    this device). Not allowed means skipped, with nothing counted as asked.
 * 3. Shown, it stays until it is answered, closed (Maybe later is the ladder's put off), or left for
 *    a payment page or the code to scan; then the setup is done ([SettingsStore.markSetupDone]) and
 *    Home shows. The in context asks (notifications, the TV home screen) are not on screen here and
 *    come after, at the moments they wait for.
 *
 * Without a [host] (a place with no sponsor flow) the step is skipped at once.
 */
@Composable
fun FirstRunSponsorStep(settings: SettingsStore, host: SponsorHost?, modifier: Modifier = Modifier) {
    LaunchedEffect(host) {
        if (host != null) {
            val _ = withTimeoutOrNull(FIRST_RUN_CARD_WAIT_MS) { snapshotFlow { host.firstRunReady }.first { it } }
            // Already up (this step was left and came back while the card stayed): wait for it, never claim it twice.
            val shown = host.firstRunOpen || host.showFirstRun()
            if (shown) snapshotFlow { host.firstRunOpen }.first { !it }
        }
        // Not cancelled by the screen going away under it: the next start must not wait for the card again.
        withContext(NonCancellable) { val _ = runCatchingCancellable { settings.markSetupDone() }.logFailure("FirstRunSponsorStep", "settings.markSetupDone") }
    }
    // Under the card, and for the moment before it: the card's own shape, a heading, its words and a button.
    val shimmer = rememberShimmer()
    val type = MaterialTheme.typography
    val label = rememberSkeletonLabel()
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 420.dp).padding(24.dp).skeletonSemantics(label),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TextLineSkeleton(shimmer, type.headlineSmall, fraction = 0.6f)
            TextLineSkeleton(shimmer, type.bodyMedium, lines = 3)
            SkeletonBox(shimmer, Modifier.width(200.dp).height(48.dp), CircleShape)
        }
    }
}

/** How long the card waits for the sponsor flow's gates and prices, in milliseconds. */
const val FIRST_RUN_CARD_WAIT_MS = 4_000L
