package com.tmplayer.ui.browse

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import kotlin.concurrent.Volatile
import com.tmplayer.data.MediaItem
import com.tmplayer.data.NoPosterFilter
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.VideoCorrections
import com.tmplayer.online.MetaResult
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.components.PromoCoverBook
import com.tmplayer.ui.components.rememberIsPromoCover
import com.tmplayer.ui.online.rememberMatchedState
import com.tmplayer.ui.theme.Tone

/**
 * The words of the debug "No poster only" switch, supplied by the debug and preview builds alone
 * (`app/src/dev`, installed from the app's start). This is only an interface: a release build has
 * no implementation, so [DebugGridTools.hook] stays null there, the menu gets no line and no
 * caption is drawn, and the English words below the interface exist in no release.
 */
interface DebugGridHook {
    /** The menu group's heading. */
    val groupTitle: String

    /** The switch's line. */
    val noPosterLabel: String

    /** The line under a tile that has no poster: the parsed [title] and [year] and why there is none. */
    fun caption(why: NoPosterFilter.Why, title: String, year: Int?): String
}

/**
 * Debug builds only: one switch in a chat's Sort menu, "No poster only", that hides every tile that
 * already shows a real picture and puts a caption under the rest (the parsed title and year, and why
 * there is no poster), so the owner can fix the names that still end without one. Phone, television
 * and desktop share it, since all three draw a chat's grid from [com.tmplayer.data.ShelfEntry].
 *
 * The decision is [NoPosterFilter]'s; the answers it reads are the tiles' own (the memory of
 * [OnlineMetadata], the video's thumbnail), so nothing here asks a provider anything. It is not
 * remembered between launches: a debug tool starts off.
 */
object DebugGridTools {
    /** Set once at start by the debug and preview builds; null in a release. */
    @Volatile
    var hook: DebugGridHook? = null

    /** Whether the switch is on. Only ever true where [hook] is set. */
    var noPosterOnly by mutableStateOf(false)
        private set

    private var version by mutableIntStateOf(0)

    val available: Boolean get() = hook != null

    val active: Boolean get() = hook != null && noPosterOnly

    fun toggle() {
        if (hook != null) noPosterOnly = !noPosterOnly
    }

    /**
     * What a grid adds to the inputs of its layout: 0 while off, else changes when the switch turns
     * on and whenever a tile learns that it has a poster after all (so it drops out of the list).
     */
    val stamp: Int get() = if (active) version + 1 else 0

    /** A tile found its poster: lay the list out again without it. */
    internal fun posterArrived() {
        if (active) version++
    }

    /** The screen a grid applies to its entries after its own filters, or null while off. */
    fun screener(): ((List<ShelfEntry>) -> List<ShelfEntry>)? =
        if (!active) null else { entries -> NoPosterFilter.screen(entries, ::hasPosterNow) }

    /**
     * Whether [item] wears a real picture now, from memory only: the viewer's own poster, the
     * provider's poster for a match the file backs (as a tile decides it, [OnlineMetadata.peekMatched]),
     * or Telegram's thumbnail unless it is a channel's advert.
     */
    fun hasPosterNow(item: MediaItem): Boolean {
        val own = ownPosterUrlNow(item.id)
        val poster = own ?: matchedPosterNow(item)
        val thumbnail = item.thumbnailFileId > 0 || item.miniThumbnail?.isNotEmpty() == true
        return NoPosterFilter.hasPoster(poster, thumbnail, PromoCoverBook.isPromo(item.miniThumbnail))
    }

    private fun matchedPosterNow(item: MediaItem): String? {
        val online = OnlineMetadata.current ?: return null
        val correction = VideoCorrections.current[item.id]
        if (correction?.wrongMatch == true) return null
        val asked = correction?.title?.let { com.tmplayer.online.MetaQuery.of(it, null) } ?: item.metaQuery
        val query = (correction?.pick?.forcing(asked, item.nameForParsing) ?: asked)?.showOnly() ?: return null
        val info = (online.peek(query) as? MetaResult.Found)?.info ?: return null
        return online.peekMatched(item, item.parsedName, info)?.info?.posterUrl
    }
}

/**
 * The debug caption under a tile of [item] while "No poster only" is on: the parsed title and year
 * and why there is no poster. Draws nothing while the switch is off. The answer is the tile's own
 * ([rememberMatchedState] shares the tile's lookup), so this asks nothing more of a provider. A
 * tile that turns out to have a poster tells the grid, which then leaves it out.
 */
@Composable
fun DebugPosterCaption(item: MediaItem, modifier: Modifier = Modifier) {
    val hook = DebugGridTools.hook
    if (hook == null || !DebugGridTools.active) return
    val state = rememberMatchedState(item, showOnly = true)
    val own = rememberOwnPosterUrl(item)
    val promo = rememberIsPromoCover(item.miniThumbnail)
    val matched = state.value
    val thumbnail = item.thumbnailFileId > 0 || item.miniThumbnail?.isNotEmpty() == true
    val has = NoPosterFilter.hasPoster(own ?: matched?.info?.posterUrl, thumbnail, promo)
    if (has) {
        LaunchedEffect(item.id) { DebugGridTools.posterArrived() }
        return
    }
    val why = remember(item, matched, state.settled) {
        val query = item.metaQuery?.showOnly()
        val remembered = query?.let { OnlineMetadata.current?.peek(it) }
        NoPosterFilter.why(item.parsedName, query, remembered, backed = matched != null)
    }
    val name = item.parsedName
    Text(
        hook.caption(why, name.title, name.year),
        style = MaterialTheme.typography.labelSmall,
        color = Tone.accent,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}
