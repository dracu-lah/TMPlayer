package com.tmplayer.ui.player

import com.tmplayer.ui.components.Micro
import com.tmplayer.ui.components.pressScale
import com.tmplayer.ui.components.StepList
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tmplayer.data.EndScreenRows
import com.tmplayer.data.MediaItem
import com.tmplayer.ui.browse.ContinueWords
import com.tmplayer.ui.browse.rememberVideoName
import com.tmplayer.ui.components.GeneratedCover
import com.tmplayer.ui.components.MediaArt
import com.tmplayer.ui.components.TileBadge
import com.tmplayer.ui.components.TileBadgeInset
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.rememberCover
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.online.OnlineArt
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import com.tmplayer.ui.theme.focusRingOnTv

/*
 * The screen after the last video there is (HX107): a calm card that says it ended, Replay and
 * Back, and under it what to watch next: more from this chat, Recently added, the next series.
 * One composable for the phone, the television and the desktop, over the paused last frame; the
 * players put it where their "The end" sheet was and handle Back themselves (leaving to where the
 * player was opened from). The rows are chosen by [EndScreenRows] from lists the app holds.
 */

/** What the screen says. [title] is "S2 E9" for an episode, the video's own name for a film. */
@Immutable
class PlayerEndState(
    val title: String,
    /** The show's name under the title for an episode, else null. */
    val show: String?,
    /** An episode: Back reads "Back to the series". */
    val episode: Boolean,
    val rows: EndScreenRows.Rows,
    /**
     * The next episode when there is one the end did not go on to by itself (Autoplay next is
     * off or was stopped), with its words ("S2 E10"): a button under Replay and Back plays it.
     */
    val next: MediaItem? = null,
    val nextLabel: String? = null,
)

@Immutable
class PlayerEndActions(
    val onReplay: () -> Unit,
    val onBack: () -> Unit,
    /** A card was chosen: it plays. */
    val onPlay: (MediaItem) -> Unit,
)

const val PLAYER_END_TAG = "player_end"
const val PLAYER_END_CARD_TAG = "player_end_card"
const val PLAYER_END_REPLAY_TAG = "player_end_replay"
const val PLAYER_END_BACK_TAG = "player_end_back"
const val PLAYER_END_NEXT_EPISODE_TAG = "player_end_next_episode"
const val PLAYER_END_MORE_TAG = "player_end_more"
const val PLAYER_END_RECENT_TAG = "player_end_recent"
const val PLAYER_END_NEXT_TAG = "player_end_next"

/** The tag of one video's card, for tests. */
fun playerEndTileTag(item: MediaItem): String = "player_end_tile_${item.id}"

/** The words of an ended episode for the card's title: "S2 E9", or the film's own name. */
fun playerEndTitle(item: MediaItem, s: com.tmplayer.i18n.Messages): Pair<String, String?> {
    val words = ContinueWords.of(item, s)
    // An episode: the label ("S2 E9") is the title and the show's name sits under it.
    return if (words.label != null) words.label to words.title.ifBlank { null } else words.title.ifBlank { item.title } to null
}

/**
 * The end screen over the picture. Focus starts on Replay where there is a remote or a keyboard
 * ([focusReplay]); Down reaches the rows, Left and Right move along one, and the content scrolls
 * to what has focus, so on a 480 dp high landscape phone the three rows and the card are all
 * reachable and the card is never clipped.
 */
@Composable
fun PlayerEndScreen(
    state: PlayerEndState,
    actions: PlayerEndActions,
    modifier: Modifier = Modifier,
    focusReplay: Boolean = !isTouch(),
    /** The sheet's colour over what is behind it; a host with a sheet of its own under it makes it near opaque. */
    scrim: Color = Color.Black.copy(alpha = 0.88f),
    /** The bars and the cutout, where the host knows them; else the window's safe area is read. */
    insets: PaddingValues? = null,
) {
    val s = LocalStrings.current
    val tv = !isTouch()
    val replay = remember { FocusRequester() }
    // Down from Replay or Back lands on the first card of the first row, not on whichever card stands under the button.
    val entry = remember { FocusRequester() }
    var replayFocused by remember { mutableStateOf(false) }
    val window = LocalWindowInfo.current
    LaunchedEffect(focusReplay) {
        if (!focusReplay) return@LaunchedEffect
        // Only once the window has focus, which on a slow television can take a moment (the same wait
        // as the episode list): the buttons are attached after the first frame, so it is asked on
        // each of the next few until it has taken.
        withTimeoutOrNull(WINDOW_FOCUS_WAIT_MS) { snapshotFlow { window.isWindowFocused }.first { it } }
        repeat(FOCUS_TRIES) {
            withFrameNanos { }
            if (replayFocused) return@LaunchedEffect
            runCatching { replay.requestFocus() }
        }
    }
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(scrim)
            .testTag(PLAYER_END_TAG),
    ) {
        val compact = maxHeight < 520.dp
        val side = if (tv) 48.dp else 16.dp
        val rows = state.rows
        val entryRow = when {
            rows.moreFromChat.isNotEmpty() -> PLAYER_END_MORE_TAG
            rows.recent.isNotEmpty() -> PLAYER_END_RECENT_TAG
            rows.nextSeries != null -> PLAYER_END_NEXT_TAG
            else -> null
        }
        Column(
            Modifier
                .fillMaxSize()
                .then(if (insets != null) Modifier.padding(insets) else Modifier.windowInsetsPadding(WindowInsets.safeDrawing))
                .verticalScroll(rememberScrollState())
                .padding(vertical = if (compact) 12.dp else 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 24.dp, Alignment.CenterVertically),
        ) {
            EndedCard(state, actions, replay, { replayFocused = it }, entry.takeIf { entryRow != null }, compact, Modifier.padding(horizontal = side))
            if (rows.moreFromChat.isNotEmpty()) {
                EndRow(s.playerEndMoreChat, rows.moreFromChat, actions.onPlay, side, PLAYER_END_MORE_TAG, entry.takeIf { entryRow == PLAYER_END_MORE_TAG })
            }
            if (rows.recent.isNotEmpty()) {
                EndRow(s.playerEndRecent, rows.recent, actions.onPlay, side, PLAYER_END_RECENT_TAG, entry.takeIf { entryRow == PLAYER_END_RECENT_TAG })
            }
            rows.nextSeries?.let { next ->
                EndRow(s.playerEndNextSeries, listOf(next.play), actions.onPlay, side, PLAYER_END_NEXT_TAG, entry.takeIf { entryRow == PLAYER_END_NEXT_TAG }) { item ->
                    val words = ContinueWords.of(item, s)
                    EndCaption(next.title, words.label?.let { s.playerEndNextSeriesFrom(it) })
                }
            }
        }
    }
}

/** What a tile writes under its picture: a name and an optional second line. */
private class EndCaption(val name: String, val line: String?)

@Composable
private fun EndedCard(
    state: PlayerEndState,
    actions: PlayerEndActions,
    replay: FocusRequester,
    onReplayFocus: (Boolean) -> Unit,
    entry: FocusRequester?,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    Column(
        modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .testTag(PLAYER_END_CARD_TAG),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
    ) {
        Text(
            s.playerEndFinished(state.title),
            style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { heading() },
        )
        state.show?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White.copy(alpha = 0.72f),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (state.rows.seriesComplete) {
            Text(
                s.playerEndSeriesDone,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.72f),
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        ) {
            EndButton(
                s.playerEndReplay, actions.onReplay, primary = true,
                Modifier.weight(1f).focusRequester(replay).onFocusChanged { onReplayFocus(it.isFocused) }.downTo(entry.takeIf { state.next == null }).testTag(PLAYER_END_REPLAY_TAG),
            )
            EndButton(
                if (state.episode) s.playerEndBackSeries else s.playerEndBack, actions.onBack, primary = false,
                Modifier.weight(1f).downTo(entry.takeIf { state.next == null }).testTag(PLAYER_END_BACK_TAG),
            )
        }
        state.next?.let { upcoming ->
            EndButton(
                s.playerNextUp(state.nextLabel.orEmpty().ifBlank { upcoming.title }), { actions.onPlay(upcoming) }, primary = false,
                Modifier.fillMaxWidth().downTo(entry).testTag(PLAYER_END_NEXT_EPISODE_TAG),
            )
        }
    }
}

/** Down from this button goes to [entry] where there is one. */
private fun Modifier.downTo(entry: FocusRequester?): Modifier =
    if (entry == null) this else this.focusProperties { down = entry }

@Composable
private fun EndButton(label: String, onClick: () -> Unit, primary: Boolean, modifier: Modifier = Modifier) {
    val tv = !isTouch()
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val shape = RoundedCornerShape(Corner.Medium)
    // On a television the focus fill alone marks the button the remote is on: Replay at rest is drawn
    // as Back is, since its accent fill there read as a second focused button (Mi TV, 2026-12-07).
    val accented = primary && !tv
    val fill = when {
        focused -> Tone.focusFill
        accented -> Tone.accent
        else -> Color.White.copy(alpha = 0.12f)
    }
    val ink = when {
        focused -> Tone.onFocusFill
        accented -> Tone.onAccent
        else -> Color.White
    }
    Box(
        modifier
            .heightIn(min = 48.dp)
            .pressScale(interactions, Micro.PillPressScale)
            .clip(shape)
            .background(fill)
            .focusRingOnTv(focused, shape)
            .then(if (!focused && !accented) Modifier.border(1.dp, Color.White.copy(alpha = 0.24f), shape) else Modifier)
            .clickable(
                interactionSource = interactions,
                indication = if (tv) null else androidx.compose.foundation.LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = ink,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EndRow(
    title: String,
    items: List<MediaItem>,
    onPlay: (MediaItem) -> Unit,
    side: androidx.compose.ui.unit.Dp,
    tag: String,
    entry: FocusRequester? = null,
    caption: (@Composable (MediaItem) -> EndCaption)? = null,
) {
    Column(Modifier.fillMaxWidth().testTag(tag), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = side).semantics { heading() },
        )
        val tileWidth = if (isTouch()) 168.dp else 232.dp
        // One tile per id: a repeat in the list would crash the keyed row.
        val tiles = remember(items) { items.distinctBy { it.id } }
        StepList { stepState ->
            LazyRow(
                contentPadding = PaddingValues(horizontal = side, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                state = stepState,
            ) {
                itemsIndexed(tiles, key = { _, item -> item.id }) { index, item ->
                    EndTile(item, tileWidth, caption?.invoke(item), if (index == 0) entry else null, onClick = { onPlay(item) })
                }
            }
        }
    }
}

/** One video: its picture, how long it is, and its name under it (two lines at most). */
@Composable
private fun EndTile(
    item: MediaItem,
    width: androidx.compose.ui.unit.Dp,
    caption: EndCaption?,
    entry: FocusRequester?,
    onClick: () -> Unit,
) {
    val s = LocalStrings.current
    val tv = !isTouch()
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val shape = RoundedCornerShape(Corner.Medium)
    val name = caption?.name ?: rememberVideoName(item)
    val cover = rememberCover(item)
    Column(
        Modifier
            .width(width)
            .pressScale(interactions, Micro.PillPressScale)
            .then(if (entry != null) Modifier.focusRequester(entry) else Modifier)
            .testTag(playerEndTileTag(item))
            .clip(shape)
            .focusRingOnTv(focused, shape)
            .then(if (focused) Modifier.border(2.dp, Tone.focusFill, shape) else Modifier)
            .clickable(
                interactionSource = interactions,
                indication = if (tv) null else androidx.compose.foundation.LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(Corner.Small))) {
            com.tmplayer.ui.components.SensitiveShield(item) {
                OnlineArt(item, Modifier.fillMaxSize()) {
                    MediaArt(item.miniThumbnail, item.thumbnailFileId, Modifier.fillMaxSize(), showCoverTitle = false) {
                        GeneratedCover(cover, Modifier.fillMaxSize(), showTitle = false)
                    }
                }
            }
            if (item.durationSec > 0) {
                TileBadge(
                    s.formatter.duration(item.durationSec.toLong()),
                    Modifier.align(Alignment.BottomEnd).padding(TileBadgeInset),
                )
            }
        }
        Text(
            name,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        caption?.line?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** How long the open-time focus waits for the window to take focus before trying anyway. */
private const val WINDOW_FOCUS_WAIT_MS = 600L

/** Frames Replay is asked for focus on before giving up. */
private const val FOCUS_TRIES = 12
