package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.tmplayer.data.LibraryHit
import com.tmplayer.data.MediaItem
import com.tmplayer.data.RandomPick
import com.tmplayer.ui.components.ButtonGlyph
import com.tmplayer.ui.components.LocalTvDialogButton
import com.tmplayer.ui.components.PressButton
import com.tmplayer.ui.components.PressOutlinedButton
import com.tmplayer.ui.components.WideTitleCard
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Space
import com.tmplayer.ui.theme.Tone

/** What "Pick one for me" has shown this session: nothing comes back until the pool is used up. */
class PickSession {
    private val shown = HashSet<String>()
    private var last: String? = null

    /** One of [pool] not shown yet; [gone] are ids that no longer open. */
    fun next(pool: List<LibraryHit>, gone: Set<String> = emptySet()): LibraryHit? {
        val there = pool.filter { it.entry.id !in gone }
        if (there.all { it.entry.id in shown }) shown.removeAll(there.mapTo(HashSet()) { it.entry.id })
        val hit = RandomPick.pick(there, { it.entry.id }, { it.entry.id in shown }, last) ?: return null
        shown.add(hit.entry.id)
        last = hit.entry.id
        return hit
    }
}

/**
 * The picked video, waiting: it never starts by itself. [item] is null when nothing is left to
 * pick, and the card then offers the watched videos ([onIncludeWatched]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PickCard(
    item: MediaItem?,
    title: String,
    facts: String,
    chatName: String,
    onPlay: (MediaItem) -> Unit,
    onAnother: () -> Unit,
    onClose: () -> Unit,
    onIncludeWatched: (() -> Unit)? = null,
) {
    val s = LocalStrings.current
    Dialog(onDismissRequest = onClose) {
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) { // size-ok: a dialog card, between Large and ExtraLarge
            val first = remember { FocusRequester() }
            LaunchedEffect(item == null) {
                // The dialog's buttons are not laid out on its first frame: asked then, the remote is left on nothing.
                withFrameNanos { }
                val _ = runCatching { first.requestFocus() }
            }
            Column(
                Modifier.widthIn(max = 360.dp).verticalScroll(rememberScrollState()).padding(Space.X4).testTag("pick-card"),
                verticalArrangement = Arrangement.spacedBy(Space.X2),
            ) {
                if (item == null) {
                    Text(s.libraryWatchedAll, style = MaterialTheme.typography.bodyLarge, color = Tone.text)
                } else {
                    WideTitleCard(title = title, onClick = { onPlay(item) }, video = item, width = 328.dp)
                    if (facts.isNotEmpty()) Text(facts, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
                    if (chatName.isNotEmpty()) Text(chatName, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.X2), verticalArrangement = Arrangement.spacedBy(Space.X2)) {
                    if (item != null) {
                        PickButton(s.commonPlay, TmIcons.Play, { onPlay(item) }, Modifier.focusRequester(first).testTag("pick-play"), primary = true)
                        PickButton(s.libraryPickAnother, TmIcons.Dice, onAnother, Modifier.testTag("pick-another"))
                    } else if (onIncludeWatched != null) {
                        PickButton(s.libraryIncludeWatched, null, onIncludeWatched, Modifier.focusRequester(first).testTag("pick-include"), primary = true)
                    }
                    PickButton(s.commonClose, null, onClose, Modifier.testTag("pick-close"))
                }
            }
        }
    }
}

/** One button of the pick card: the television's own where there is one, else Material's. */
@Composable
private fun PickButton(label: String, icon: ImageVector?, onClick: () -> Unit, modifier: Modifier, primary: Boolean = false) {
    val tv = LocalTvDialogButton.current
    when {
        tv != null -> tv(label, icon, onClick, modifier)
        primary -> PressButton(onClick = onClick, modifier = modifier) {
            if (icon != null) ButtonGlyph(icon)
            Text(label)
        }
        else -> PressOutlinedButton(onClick = onClick, modifier = modifier) {
            if (icon != null) ButtonGlyph(icon)
            Text(label)
        }
    }
}
