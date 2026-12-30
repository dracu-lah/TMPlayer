package com.tmplayer.ui.update

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tmplayer.data.FormFactor
import com.tmplayer.data.Release
import com.tmplayer.data.UpdateFeed
import com.tmplayer.ui.auth.QrCode
import com.tmplayer.ui.components.FloatingWindow
import com.tmplayer.ui.components.PhonePad
import com.tmplayer.ui.components.TmButton
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.openWeb
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.floatingSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Where "the release page" points: the offered release's own page, or the list of releases when
 * nothing is on offer.
 */
internal fun releasePageUrl(release: Release?): String =
    release?.pageUrl?.takeIf { it.isNotBlank() } ?: UpdateFeed.RELEASES_PAGE

/** The address as a person would type it into a phone: no scheme in front. */
internal fun readableUrl(url: String): String = url.removePrefix("https://").removePrefix("http://")

/**
 * Opens a link (the release page, an About link), and says whether that worked.
 *
 * A phone hands it to [openWeb]. A television mostly has none, and the ones that do have a
 * browser nobody wants to type into with a remote, so a TV answers false and the caller shows
 * [ReleasePageQrDialog] instead. So does a phone with no browser installed.
 */
internal fun openLink(context: Context, url: String): Boolean {
    if (FormFactor.isTv(context)) return false
    return openWeb(context, url)
}

/**
 * The press on a link that leaves the app: an ad's, a chat's, the feedback's. A phone hands it to
 * [onPhone]. A television never launches a browser (Play's TV rules): the press opens [LinkQrDialog]
 * for [what] instead, drawn here, which Back closes.
 */
@Composable
internal fun rememberOutsideLink(what: String, onPhone: (String) -> Unit): (String) -> Unit {
    val context = LocalContext.current
    val phone by rememberUpdatedState(onPhone)
    var qr by rememberSaveable { mutableStateOf<String?>(null) }
    qr?.let { LinkQrDialog(url = it, what = what, onClose = { qr = null }) }
    return remember(context) { { url -> if (FormFactor.isTv(context)) qr = url else phone(url) } }
}

/** The release page as a QR code, for a television without a browser. */
@Composable
fun ReleasePageQrDialog(url: String, onClose: () -> Unit) {
    val s = LocalStrings.current
    LinkQrDialog(url = url, what = s.updateTheReleasePage, onClose = onClose)
}

/**
 * A link as a QR code, for a television without a browser: the code, the address in words for
 * anybody who would rather type it, and Close, which holds the remote's focus.
 *
 * The code is the sign in screen's renderer, black on a white plate, for the same reason: it has
 * to read across a room.
 *
 * @param what the page, as it reads after "Open": "the release page", "the privacy page".
 */
@Composable
fun LinkQrDialog(url: String, what: String, onClose: () -> Unit) {
    val s = LocalStrings.current
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = url) {
        value = withContext(Dispatchers.Default) { QrCode.render(url, QR_PIXELS) }
    }
    val close = remember { FocusRequester() }

    FloatingWindow(onDismiss = onClose, ignoreRelease = true) {
        val panel = min(maxWidth - PhonePad.Side * 2, PANEL_MAX)
        val plate: @Composable () -> Unit = {
            Box(
                Modifier
                    .size(PLATE)
                    .clip(RoundedCornerShape(Corner.ExtraLarge))
                    .background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                bitmap?.let {
                    Image(
                        bitmap = it,
                        contentDescription = s.updateQrFor(what = what),
                        // A scanner needs a quiet margin of the code's own white to find it.
                        modifier = Modifier.fillMaxSize().padding(12.dp),
                    )
                }
            }
        }
        val words: @Composable ColumnScope.() -> Unit = {
            Text(
                s.updateOpenOnPhone(what = what),
                // The heading size of every other panel the app draws (pickers, What's new, QR codes).
                style = MaterialTheme.typography.headlineSmall,
                color = Tone.text,
            )
            Text(
                s.updateNoBrowser,
                style = MaterialTheme.typography.bodyLarge,
                color = Tone.muted,
            )
            // A very long address is cut short, so Close stays on the screen; the code holds all of it.
            Text(
                readableUrl(url).removePrefix("mailto:"),
                style = MaterialTheme.typography.bodyLarge,
                color = Tone.text,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            TmButton(onClick = onClose, modifier = Modifier.focusRequester(close)) { Text(s.commonClose) }
        }

        val frame = Modifier
            .width(panel)
            .floatingSurface()
            .padding(28.dp)
        // Side by side on a television, which is wide and short; stacked on a phone held upright.
        if (panel >= SIDE_BY_SIDE) {
            Row(frame, horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                plate()
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), content = words)
            }
        } else {
            Column(
                frame,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                plate()
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), content = words)
            }
        }
    }

    // Close is the only thing on the pane, so the remote starts there.
    LaunchedEffect(Unit) { val _ = runCatching { close.requestFocus() } }
}

/** The code's plate: big enough to scan from a sofa, small enough to sit beside its words. */
private val PLATE = 240.dp

/** Pixels the code is drawn at, so it stays crisp on a 4K panel. */
private const val QR_PIXELS = 560

private val PANEL_MAX = 680.dp

/** Narrower than this and the code goes above the words rather than beside them. */
private val SIDE_BY_SIDE = 560.dp
