package com.tmplayer.player

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.tmplayer.R
import com.tmplayer.data.EndScreenData
import com.tmplayer.data.EndScreenRows
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SizeFilter
import com.tmplayer.data.WatchedStore
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.ui.player.PlayerEndActions
import com.tmplayer.ui.player.PlayerEndScreen
import com.tmplayer.ui.player.PlayerEndState
import com.tmplayer.ui.player.playerEndTitle
import com.tmplayer.ui.theme.TmMaterialTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The screen after the last video (HX107), as a [ComposeView] over the player: the shared
 * [PlayerEndScreen] from `:ui`, the one the desktop draws. The status sheet stays under it (it
 * blocks the picture's gestures and keys as it always did), so a failure to compose leaves the old
 * "Watch again" there. Back leaves through the activity's own handler, to where the player was
 * opened from; the rows come from what the app holds in memory ([EndScreenData]), never the network.
 */
class PlayerEndHost(
    private val root: FrameLayout,
    private val tv: Boolean,
    private val scope: CoroutineScope,
    /** The rows for the video that ended, from memory: [rowsFromMemory] in the player, a fixed list in a test. */
    private val rowsFor: suspend (MediaItem) -> EndScreenRows.Rows,
) {
    private var state by mutableStateOf<PlayerEndState?>(null)
    private var actions by mutableStateOf<PlayerEndActions?>(null)
    private var insets by mutableStateOf(PaddingValues(0.dp))

    val shown: Boolean get() = view.visibility == View.VISIBLE

    /**
     * The sheet under the screen. Its "Watch again" button stays visible there (it is the fallback
     * when composing fails), so while the end screen is up its views take no focus: Up from Replay,
     * with nothing above it, otherwise left Compose for that button and OK ran the replay by it.
     */
    private val sheet: ViewGroup? = root.findViewById(R.id.status_overlay)
    private var sheetFocus = ViewGroup.FOCUS_BEFORE_DESCENDANTS

    /**
     * Holds the ComposeView and keeps the D-pad inside it: when Compose has nowhere further to move
     * (Up from the first row of buttons, Left at the first, Right at the last) the view system would
     * look for the next focusable view anywhere in the window, so the search is answered with none.
     * (ComposeView is final, so the trap is the frame around it.)
     */
    private class TrappingFrame(context: android.content.Context) : FrameLayout(context) {
        override fun focusSearch(focused: View?, direction: Int): View? = null
    }

    internal val view: FrameLayout = TrappingFrame(root.context).apply {
        visibility = View.GONE
        addView(
            ComposeView(root.context).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                // Not named Content: inside apply that would resolve to ComposeView.Content.
                setContent { EndContent() }
            },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
    }

    init {
        root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    @androidx.compose.runtime.Composable
    private fun EndContent() {
        val shownState = state ?: return
        val shownActions = actions ?: return
        TmMaterialTheme(dark = true) {
            PlayerEndScreen(
                state = shownState,
                actions = shownActions,
                // A television's remote and a keyboard have no touch to start from: Replay takes the focus.
                focusReplay = tv,
                scrim = END_SCRIM,
                insets = insets,
            )
        }
    }

    /**
     * Shows the screen for [item] at once with its card, and fills the rows when they are read
     * (a moment, from memory); a video that is no longer the one ended ([hide]) is not drawn over.
     */
    fun present(item: MediaItem, episode: Boolean, next: MediaItem?, nextLabel: String?, onReplay: () -> Unit, onBack: () -> Unit, onPlay: (MediaItem) -> Unit) {
        val s = com.tmplayer.i18n.Translator.messages
        val (title, show) = playerEndTitle(item, s)
        val card = PlayerEndState(title, show, episode = episode || show != null, rows = EndScreenRows.Rows(), next = next, nextLabel = nextLabel)
        val ended = PlayerEndActions(onReplay, onBack, onPlay)
        actions = ended
        state = card
        insets = readInsets()
        if (view.visibility != View.VISIBLE) {
            sheetFocus = sheet?.descendantFocusability ?: sheetFocus
            sheet?.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        view.visibility = View.VISIBLE
        view.post { if (tv) view.requestFocus() }
        scope.launch {
            val rows = runCatching { rowsFor(item) }.getOrDefault(EndScreenRows.Rows())
            val now = state
            if (shown && now != null && actions === ended) state = PlayerEndState(now.title, now.show, now.episode, rows, now.next, now.nextLabel)
        }
    }

    /**
     * A next episode answered after the screen came up: its button is added under Replay and Back,
     * and the focus stays where it is.
     */
    fun offerNext(next: MediaItem, nextLabel: String?) {
        val now = state ?: return
        if (!shown || now.next != null) return
        state = PlayerEndState(now.title, now.show, now.episode, now.rows, next, nextLabel)
    }

    fun hide() {
        if (view.visibility != View.VISIBLE) return
        view.visibility = View.GONE
        sheet?.descendantFocusability = sheetFocus
        state = null
    }

    /** The bars and the cutout as padding for the words; the sheet runs under them. */
    private fun readInsets(): PaddingValues {
        val all = ViewCompat.getRootWindowInsets(root)
            ?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            ?: return PaddingValues(0.dp)
        val density = root.resources.displayMetrics.density
        fun dp(px: Int) = (px / density).dp
        val rtl = root.layoutDirection == View.LAYOUT_DIRECTION_RTL
        return PaddingValues(
            start = dp(if (rtl) all.right else all.left),
            top = dp(all.top),
            end = dp(if (rtl) all.left else all.right),
            bottom = dp(all.bottom),
        )
    }

    companion object {
        /**
         * Opaque: the status sheet stays under the screen, and at 95 per cent its file name and its
         * "Watch again" button still showed through as a ghost on a television (Mi TV, 2026-12-07).
         */
        internal val END_SCRIM = Color(0xFF0E0E12)

        /** The rows from what the app already holds (the caches in memory), under the viewer's lock and size limits. */
        suspend fun rowsFromMemory(settings: SettingsStore, watched: WatchedStore, item: MediaItem): EndScreenRows.Rows =
            EndScreenData.rows(
                current = item,
                watchedKeys = runCatchingCancellable { watched.watched.first().keys }.getOrDefault(emptySet()),
                kidsAllowed = com.tmplayer.data.ChatGate.awaitReady(),
                minSize = runCatchingCancellable { settings.minSizeBytes.first() }.getOrDefault(SizeFilter.DEFAULT_MIN),
                maxSize = runCatchingCancellable { settings.maxSizeBytes.first() }.getOrDefault(SizeFilter.DEFAULT_MAX),
            )
    }
}
