package com.tmplayer.ui.browse

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.tmplayer.data.VideoFilter
import com.tmplayer.ui.components.ChoiceLine
import com.tmplayer.ui.components.ChoiceList
import com.tmplayer.ui.components.ChoiceSheet
import com.tmplayer.ui.components.FocusOnOpen
import com.tmplayer.ui.components.PopoverAnchor
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons

/**
 * A See all page's chips: Unwatched and Type, then a solid chip for each filter picked behind Sort
 * and filter, each pressed to take it off. A television's line also has the Sort and filter pill,
 * with Clear first while anything is on.
 */
@Composable
internal fun SeeAllChipLine(
    picks: SeeAllPicks,
    onPicks: (SeeAllPicks) -> Unit,
    chips: List<SeeAllChip>,
    onType: () -> Unit,
    typeAnchor: PopoverAnchor,
    onSort: () -> Unit,
    onClear: () -> Unit,
    /** The pill the remote comes to the first time, and after Clear: the first one. */
    first: FocusRequester,
    /** Where Down goes from every pill; null while no tile stands under them. */
    below: FocusRequester?,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    val touch = isTouch()
    Row(
        modifier
            .fillMaxWidth()
            .then(if (touch) Modifier else Modifier.focusRestorer(first).focusGroup())
            .horizontalScroll(rememberScrollState())
            .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(if (touch) 8.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val down = if (below == null) Modifier else Modifier.focusProperties { this.down = below }
        val typeLabel = if (picks.type == SeeAllType.Any) s.homeSeeAllType else seeAllTypeLabel(picks.type, s)
        val typeIcon = if (picks.type == SeeAllType.Any) TmIcons.Episodes else seeAllTypeIcon(picks.type)
        val flip = { onPicks(picks.copy(unwatched = !picks.unwatched)) }
        val releases = SeeAllFilters.releasesOffered
        val flipFresh = { onPicks(picks.copy(fresh = !picks.fresh)) }
        if (touch) {
            if (releases) {
                Box(Modifier.testTag("see-all-fresh")) {
                    TouchFilterChip(s.homeNewReleases, TmIcons.Flash, picks.fresh, onClick = flipFresh)
                }
            }
            Box(Modifier.testTag("see-all-unwatched")) {
                TouchFilterChip(s.gridFilterUnwatched, videoFilterIcon(VideoFilter.Unwatched), picks.unwatched, onClick = flip)
            }
            Box(typeAnchor.modifier.testTag("see-all-type")) {
                TouchFilterChip(typeLabel, typeIcon, picks.type != SeeAllType.Any, onClick = onType)
            }
            chips.forEach { chip ->
                Box(Modifier.testTag("see-all-chip")) {
                    TouchFilterChip(chip.label, TmIcons.Close, selected = true) { onPicks(chip.without) }
                }
            }
        } else {
            if (picks.on) {
                TvPill(s.commonClear, TmIcons.Close, modifier = down.testTag("see-all-clear"), onClick = onClear)
            }
            if (releases) {
                TvPill(s.homeNewReleases, TmIcons.Flash, chosen = picks.fresh, modifier = down.focusRequester(first).testTag("see-all-fresh"), onClick = flipFresh)
            }
            TvPill(
                s.gridFilterUnwatched, videoFilterIcon(VideoFilter.Unwatched), chosen = picks.unwatched,
                modifier = down.then(if (releases) Modifier else Modifier.focusRequester(first)).testTag("see-all-unwatched"), onClick = flip,
            )
            TvPill(typeLabel, typeIcon, chosen = picks.type != SeeAllType.Any, modifier = down.testTag("see-all-type"), onClick = onType)
            val behind = picks.behind
            TvPill(
                if (behind == 0) s.gridSort else "${s.gridSort} ($behind)", TmIcons.Sort, chosen = behind > 0,
                modifier = down.testTag("see-all-sort"), onClick = onSort,
            )
            chips.forEach { chip ->
                TvPill(chip.label, TmIcons.Close, chosen = true, modifier = down.testTag("see-all-chip")) { onPicks(chip.without) }
            }
        }
    }
}

/** The Type pill's choices on a television: the panel every picker uses. */
@Composable
internal fun SeeAllTypeSheet(picked: SeeAllType, onPick: (SeeAllType) -> Unit, onDismiss: () -> Unit) {
    val s = LocalStrings.current
    val chosen = remember { FocusRequester() }
    ChoiceSheet(title = s.homeSeeAllType, onDismiss = onDismiss, onClose = onDismiss, ignoreRelease = !isTouch()) {
        ChoiceList {
            SeeAllType.entries.forEach { type ->
                ChoiceLine(
                    seeAllTypeLabel(type, s),
                    modifier = if (type == picked) Modifier.focusRequester(chosen) else Modifier,
                    selected = type == picked,
                    onClick = { onPick(type) },
                )
            }
        }
        FocusOnOpen(chosen)
    }
}
