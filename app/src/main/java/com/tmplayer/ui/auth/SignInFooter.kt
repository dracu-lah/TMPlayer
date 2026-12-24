package com.tmplayer.ui.auth

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.tmplayer.data.FormFactor
import com.tmplayer.data.Profile
import com.tmplayer.i18n.L
import com.tmplayer.ui.connect.ProxyScreenState
import com.tmplayer.ui.connect.SignInHelpLink
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.onboarding.QuietButton
import com.tmplayer.ui.onboarding.arrowsMoveFocus
import com.tmplayer.ui.settings.rememberSendLogs
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.Tv

/**
 * Under every sign in screen: the line Telegram's terms ask for, and on a phone the help link
 * (proxy settings, for a network where Telegram is only reached through one, the own API ID, and
 * Send logs, for a sign in that is stuck with no error state to Try again from: HX request,
 * 2026-10-31, the QR pane had no way to get logs out at all).
 *
 * A television has no help here: each step ends with one "More" button ([TvSignInMore]) that
 * holds the same lines, so a remote sees one button, not three, and the line is alone at the
 * foot (owner, 2026-12-08). It sits inside the overscan like the step above it, with its own 16 dp
 * gap under that step's last button, so nothing crowds it.
 *
 * [onTryDemo] is the reviewer demo's entry (CP35), given only in the Google Play build with no
 * profile signed in: a quiet button above the help link, or above the line on a television, where
 * Down from the step's More reaches it and Up returns. It never takes the first focus.
 */
@Composable
fun SignInFooter(onTryDemo: (() -> Unit)? = null) {
    val tv = FormFactor.isTv(LocalContext.current)
    Column(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = if (tv) Tv.SafeH else 24.dp)
            // With the demo's button a television has no height to spare: the step's own margin
            // is the gap, or the logo and the buttons over it are cut.
            .padding(top = if (!tv) 6.dp else if (onTryDemo != null) 0.dp else 16.dp, bottom = if (tv) Tv.SafeV else 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (onTryDemo != null) TryDemoButton(onTryDemo)
        if (!tv) {
            // Words on a phone, not an icon (Raju pass 2, 2.4): "Can't connect? Get help" opens the
            // proxy settings and Send logs, rare and diagnostic, so one link rather than buttons
            // competing with the form.
            SignInHelpLink(
                onProxy = { ProxyScreenState.open = true },
                onSendLogs = rememberSendLogs(),
                sendLogsLabel = LocalStrings.current.logsSend,
            )
        }
        Text(
            L.authUnofficial,
            style = MaterialTheme.typography.labelSmall,
            color = Tone.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * "Try a demo": the quiet button that opens the sample videos with no Telegram account. On the
 * sign in pane and under the stalled connecting help; plain focus order, never the initial focus.
 */
@Composable
fun TryDemoButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = L.authTryDemoLabel
    QuietButton(
        L.authTryDemo,
        modifier = modifier.arrowsMoveFocus().semantics { contentDescription = label },
        onClick = onClick,
    )
}

/**
 * The demo is offered only while no profile is signed in: a signed in one has no use for it. A
 * list not loaded yet ([profiles] null) hides it, so it never flashes for a signed in user.
 */
fun demoLinkShown(profiles: List<Profile>?): Boolean = profiles != null && profiles.none { it.signedIn }

/** The stalled connecting loader's way out: the demo link, only once the sign in has stalled. */
@Composable
fun StalledDemoLink(stalled: Boolean, onTryDemo: (() -> Unit)?) {
    if (stalled && onTryDemo != null) TryDemoButton(onTryDemo)
}
