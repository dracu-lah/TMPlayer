package com.tmplayer.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.components.GroupPlace
import com.tmplayer.ui.components.groupedCard
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.theme.TileHue

/**
 * Lays the items [build] adds out as grouped cards: every run of rows between two section titles
 * (or notes) becomes one card on a phone, its first and last rows rounded and the ones between a
 * small gap apart. Only a heading or a note ends a card, whatever kinds of rows it holds.
 *
 * The pages add their rows with the plain `item { }` they always did; this scope collects them,
 * works out where each one sits in its run, and only then hands them to the list. A section title
 * goes in with [sectionTitle] and a line of small print under a group with [settingsNote], which
 * is how a run is ended.
 *
 * A television keeps one card per row instead: there a row fills with the focus colour, and a
 * block of colour inside a larger card reads less clearly from a sofa than a card of its own.
 */
internal fun LazyListScope.settingsGroups(pageHue: TileHue? = null, build: LazyListScope.() -> Unit) {
    val collected = GroupCollector(this).apply(build).entries
    // The heading each row sits under, for the television's breadcrumb (WP-07): null above the first.
    var section: (@Composable () -> String)? = null
    // The first row of every section, for the Page and Channel keys on a television (WP-75): the
    // page's first row, then the first row after each section title.
    val starts = mutableListOf<Int>()
    var opening = true
    collected.forEachIndexed { index, entry ->
        if (entry.breaks) {
            if (entry.section != null) opening = true
        } else if (opening) {
            starts += index
            opening = false
        }
    }
    collected.forEachIndexed { index, entry ->
        if (entry.section != null) section = entry.section
        if (entry.breaks) {
            item(entry.key, entry.contentType) {
                CompositionLocalProvider(LocalPageHue provides pageHue) { OutsidePaneSpec {
                    if (entry.section != null || LocalSettingsBreadcrumb.current == null) {
                        entry.content(this)
                    } else {
                        // A note can hold rows of its own (Home's Order of rows): on a television the
                        // remote coming into it brings the whole note in, as the pane draws whole items only.
                        Box(Modifier.wholeWhenFocused(), propagateMinConstraints = true) { entry.content(this@item) }
                    }
                } }
            }
            return@forEachIndexed
        }
        val under = section
        val sectionStart = starts.lastOrNull { it <= index } ?: index
        val nextSection = starts.firstOrNull { it > index } ?: -1
        val previousSection = starts.lastOrNull { it < sectionStart } ?: -1
        // The rows of this card: from the break above to the break below. A folded row is skipped, so
        // its neighbours take its corners.
        var from = index
        while (from > 0 && !collected[from - 1].breaks) from--
        var to = index
        while (to < collected.lastIndex && !collected[to + 1].breaks) to++
        val shown = (from..to).filter { collected[it].shown }
        val place = GroupPlace(first = index == shown.firstOrNull(), last = index == shown.lastOrNull())
        // A switch has no chip and a page row has one: in a card with both, the switch shows its chip
        // ([LocalMixedGroup]) so all the words start on one edge.
        val mixed = shown.any { collected[it].isSwitch } && shown.any { !collected[it].isSwitch }
        // A key of its own for a row with none: the pane finds the row again by it (WP-75).
        item(entry.key ?: settingsRowKey(index), entry.contentType) {
            CompositionLocalProvider(LocalGroupPlace provides place, LocalMixedGroup provides mixed, LocalPageHue provides pageHue) { OutsidePaneSpec {
                if (isTouch()) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = if (place.first) GROUP_GAP else 0.dp, bottom = if (place.last) GROUP_GAP else 0.dp)
                            .groupedCard(place),
                    ) {
                        entry.content(this@item)
                    }
                } else {
                    val crumb = LocalSettingsBreadcrumb.current
                    if (crumb == null) {
                        entry.content(this)
                    } else {
                        // The remote on this row names its section in the pinned header. Written
                        // from the focus callback and read only by the header, so a focus move
                        // composes the header and not the page.
                        val title = under?.invoke()
                        val requester = remember { FocusRequester() }
                        DisposableEffect(crumb, index) {
                            crumb.attach(index, requester)
                            onDispose { crumb.detach(index, requester) }
                        }
                        // The whole row is brought in, not only the small control the remote is on: the pane
                        // scrolls for the item, so the tabs of "Playing videos" alone would leave the row
                        // half under the fade at its foot (Mi TV, 2026-12-08).
                        Box(
                            Modifier.focusRequester(requester).wholeWhenFocused().onFocusChanged {
                                if (it.hasFocus) {
                                    crumb.section = title
                                    crumb.rowFocused(index, sectionStart, nextSection, previousSection)
                                }
                            },
                            propagateMinConstraints = true,
                        ) {
                            entry.content(this@item)
                        }
                    }
                }
            } }
        }
    }
}

/** A section's heading, which also closes the card above it. */
internal fun LazyListScope.sectionTitle(text: @Composable () -> String) {
    if (this is GroupCollector) {
        sectionEntry(text)
    } else {
        item(contentType = SectionBreak) { SectionTitle(text()) }
    }
}

/**
 * A section without a heading on screen, for a group whose first row already says its name: the card
 * above closes with the same gap, and the breadcrumb and the Page keys still take [name] as a section.
 */
internal fun LazyListScope.sectionGap(name: @Composable () -> String) {
    if (this is GroupCollector) {
        gapEntry(name)
    } else {
        item(contentType = SectionBreak) { SectionGap() }
    }
}

@Composable
private fun SectionGap() {
    Spacer(Modifier.height(if (isTouch()) 24.dp else 12.dp))
}

/**
 * A row that is a switch ([ToggleRow]): plain, without a chip. A run of them sits in a card of
 * its own, apart from the rows that open something.
 */
internal fun LazyListScope.switchItem(key: Any? = null, content: @Composable LazyItemScope.() -> Unit) {
    item(key = key, contentType = SwitchRow, content = content)
}

/**
 * A row that can fold away ([com.tmplayer.ui.components.RevealUnder]): while it is not [shown] it
 * takes no corner of its card, and no height or gap.
 */
internal fun LazyListScope.foldingItem(shown: Boolean, key: Any? = null, content: @Composable LazyItemScope.() -> Unit) {
    item(key = key, contentType = if (shown) null else FoldedRow, content = content)
}

/** Small print under a group, outside its card. */
internal fun LazyListScope.settingsNote(key: Any? = null, content: @Composable LazyItemScope.() -> Unit) {
    item(key = key, contentType = GroupBreak, content = content)
}

/**
 * Where the row being drawn sits in its group, for a row that wants to know (a range row drawing
 * its own panel). [GroupPlace.Alone] outside [settingsGroups].
 */
internal val LocalGroupPlace = staticCompositionLocalOf { GroupPlace.Alone }

/**
 * The tile hue of the Settings page being drawn, or null on the category list: a row that opens
 * something takes it unless it asks for another ([ActionRow]).
 */
internal val LocalPageHue = staticCompositionLocalOf<TileHue?> { null }

/** Whether the card of the row being drawn holds both switches and rows that open something. */
internal val LocalMixedGroup = staticCompositionLocalOf { false }

/** The content type of a switch row ([switchItem]). */
private object SwitchRow

/** The content type of a row folded away ([foldingItem]). */
private object FoldedRow

/** The content type that marks an item as outside the cards: a note. */
private object GroupBreak

/**
 * The content type of a section's heading, a break too: the television's pane leaves a heading out
 * at its foot while the heading's first row is not drawn with it ([wholeItemsBand]).
 */
internal object SectionBreak

/** The room above a group's first row and below its last. */
private val GROUP_GAP = 6.dp

private class Entry(
    val key: Any?,
    val contentType: Any?,
    val content: @Composable LazyItemScope.() -> Unit,
    /** The heading's words when this entry is a section title, else null. */
    val section: (@Composable () -> String)? = null,
) {
    val breaks: Boolean get() = contentType === GroupBreak || contentType === SectionBreak

    val isSwitch: Boolean get() = contentType === SwitchRow

    val shown: Boolean get() = contentType !== FoldedRow
}

/**
 * The scope [settingsGroups] hands the pages. Every item is held back until the page is built;
 * anything else a list can be asked for goes straight to the real list, which no settings page
 * does.
 */
private class GroupCollector(target: LazyListScope) : LazyListScope by target {
    val entries = mutableListOf<Entry>()

    /** A section title: a break like a note, which also names the rows under it. */
    fun sectionEntry(text: @Composable () -> String) {
        entries += Entry(null, SectionBreak, { SectionTitle(text()) }, section = text)
    }

    /** [sectionGap]. */
    fun gapEntry(name: @Composable () -> String) {
        entries += Entry(null, SectionBreak, { SectionGap() }, section = name)
    }

    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        entries += Entry(key, contentType, content)
    }

    override fun items(
        count: Int,
        key: ((index: Int) -> Any)?,
        contentType: (index: Int) -> Any?,
        itemContent: @Composable LazyItemScope.(index: Int) -> Unit,
    ) {
        repeat(count) { index ->
            entries += Entry(key?.invoke(index), contentType(index), content = { itemContent(index) })
        }
    }
}
