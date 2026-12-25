package com.tmplayer.ui.browse

import com.tmplayer.ui.components.RowSkeletons
import com.tmplayer.ui.components.StepList
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.ChatBrief
import com.tmplayer.data.TitleHit
import com.tmplayer.i18n.L
import com.tmplayer.online.PosterChoice
import com.tmplayer.online.WhereToWatch
import com.tmplayer.ui.components.TmAlertDialog
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Tone

// Any film or show by its name (HX41), as the three platforms draw it: a title with the copies
// the viewer has, or "Not in your chats", and the Where to watch sheet. Taps, focus and keys are
// the caller's, as for the result cards (SearchResultsUi.kt).

/**
 * What a title says of the viewer's copies: "3 copies in 2 chats", "Might be one of your videos",
 * and with none, only as much as the search has found out ([TitleCheck]).
 */
fun titleHitStatus(hit: TitleHit, check: TitleCheck): String = when {
    hit.inChats -> L.searchTitleCopies(hit.fileCount, hit.chatCount)
    !hit.notInChats -> L.searchTitleMaybe
    else -> when (check) {
        TitleCheck.Looking -> L.searchLookingInChats
        TitleCheck.Unfinished -> L.searchNotFoundYet
        TitleCheck.AddedChats -> L.searchNotInAddedChats
        TitleCheck.AllChats -> L.searchNotInChats
    }
}

/** The "not there" icon: only when the search finished and found nothing. */
fun titleMissing(hit: TitleHit, check: TitleCheck): Boolean =
    hit.notInChats && (check == TitleCheck.AllChats || check == TitleCheck.AddedChats)

/** "Night Train, 2019": a title as a button or a sheet names it. */
fun titleName(title: PosterChoice): String = listOfNotNull(title.title, title.year?.toString()).joinToString(", ")

/**
 * One title over the cards: its TMDB poster, the name, the facts that tell two titles of one name
 * apart ([posterChoiceFacts]), and what the viewer has of it, with the chats as avatars.
 * [highlighted] is the keyboard's or the remote's selection; [trailing] the phone's buttons.
 */
@Composable
fun SearchTitleCard(
    hit: TitleHit,
    chats: Map<Long, ChatBrief>,
    check: TitleCheck,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    posterWidth: Dp = 48.dp,
    trailing: (@Composable () -> Unit)? = null,
) {
    val status = remember(hit, check) { titleHitStatus(hit, check) }
    val chatIds = remember(hit) { hit.groups.flatMap { it.chatIds }.distinct() }
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Corner.Medium))
            .background(if (highlighted) Tone.focusFill.copy(alpha = 0.18f) else Color.Transparent)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PosterChoiceThumb(hit.title, posterWidth)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(hit.title.title, style = MaterialTheme.typography.titleSmall, color = Tone.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val facts = posterChoiceFacts(hit.title)
            if (facts.isNotEmpty()) {
                Text(facts, style = MaterialTheme.typography.bodySmall, color = Tone.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (chatIds.isNotEmpty()) AvatarStack(chatIds, chats, Modifier.weight(1f, fill = false))
                if (titleMissing(hit, check)) Icon(TmIcons.SearchRemove, contentDescription = null, tint = Tone.muted, modifier = Modifier.size(14.dp))
                Text(
                    status,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (hit.inChats) Tone.text else Tone.muted,
                    // Two lines: the longer languages and large fonts wrap rather than lose the point.
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("title-status"),
                )
            }
        }
        trailing?.invoke()
    }
}

/**
 * Titles as a sideways row above videos (T3.50): compact cards with poster, title, year/kind and
 * in-chats status, so a long list of TMDB matches never pushes videos below the fold.
 */
@Composable
fun SearchTitlesRow(
    hits: List<TitleHit>,
    chats: Map<Long, ChatBrief>,
    check: (TitleHit) -> TitleCheck,
    onPick: (TitleHit) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
) {
    if (hits.isEmpty()) return
    val whereToWatch = LocalStrings.current.searchWhereToWatch
    StepList { stepState ->
        LazyRow(
            modifier = modifier.fillMaxWidth().testTag("search-titles-row"),
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            state = stepState,
        ) {
            items(hits, key = { "title-${it.title.onlineKey}" }) { hit ->
                SearchTitleCard(
                    hit = hit,
                    chats = chats,
                    check = check(hit),
                    posterWidth = 44.dp,
                    modifier = Modifier
                        .width(260.dp)
                        .clip(RoundedCornerShape(Corner.Medium))
                        .background(Tone.surface)
                        // A title with no copy opens Where to watch, and says so to a screen reader.
                        // no-press: touch row: the ripple is the recipe
                        .clickable(onClickLabel = whereToWatch.takeIf { hit.best == null }) { onPick(hit) }
                        .testTag("title-${hit.title.onlineKey}"),
                )
            }
        }
    }
}

/** The region a Where to watch list is for, in the viewer's language: "United Kingdom" for GB. */
fun regionName(code: String): String {
    val locale = java.util.Locale.getDefault()
    // By its tag rather than Locale.Builder: iOS's Locale is a type alias, which cannot name a nested class.
    return runCatching { java.util.Locale.forLanguageTag("und-$code").getDisplayCountry(locale) }
        .getOrNull()?.takeIf { it.isNotBlank() } ?: code
}

/**
 * What Where to watch says: the services by kind (stream, free, rent, buy), names only, with
 * JustWatch named as TMDB asks; or that nothing is listed in the viewer's region; or why it could
 * not be asked. Null [answer] is the question on its way.
 */
@Composable
fun WhereToWatchLines(answer: WhereToWatch?, modifier: Modifier = Modifier, textColor: Color = Tone.text) {
    val s = LocalStrings.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (answer) {
            null -> RowSkeletons(2, label = s.searchWatchLooking)
            is WhereToWatch.Found -> {
                val offers = answer.offers
                listOf(s.searchWatchStream to offers.stream, s.searchWatchFree to offers.free, s.searchWatchRent to offers.rent, s.searchWatchBuy to offers.buy)
                    .filter { it.second.isNotEmpty() }
                    .forEach { (kind, names) ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(kind, style = MaterialTheme.typography.labelLarge, color = Tone.muted)
                            Text(names.joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = textColor)
                        }
                    }
                Text(regionName(offers.region), style = MaterialTheme.typography.bodySmall, color = Tone.muted)
                Text(s.searchWatchSource, style = MaterialTheme.typography.bodySmall, color = Tone.muted)
            }
            is WhereToWatch.NoneHere -> {
                Text(s.searchWatchNoneHere(regionName(answer.region)), style = MaterialTheme.typography.bodyMedium, color = textColor)
                Text(s.searchWatchSource, style = MaterialTheme.typography.bodySmall, color = Tone.muted)
            }
            WhereToWatch.Off, WhereToWatch.NoKey -> Text(s.searchWatchNeedsLookups, style = MaterialTheme.typography.bodyMedium, color = textColor)
            WhereToWatch.Unavailable -> Text(s.searchWatchUnavailable, style = MaterialTheme.typography.bodyMedium, color = textColor)
        }
    }
}

/**
 * Where to watch as a dialog, for the phone and the desktop (the television draws it in its own
 * panel): the title, the lists, and the honest ways on from "Not in your chats": search the chats
 * not added this once (HX62, never adding them), or try again when TMDB could not be reached.
 */
@Composable
fun WhereToWatchDialog(
    title: PosterChoice,
    answer: WhereToWatch?,
    looking: Boolean,
    canSearchOthers: Boolean,
    onSearchOthers: () -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit,
) {
    val s = LocalStrings.current
    TmAlertDialog(
        onDismissRequest = onClose,
        title = { Text(s.searchWhereToWatch) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(titleName(title), style = MaterialTheme.typography.titleMedium, color = Tone.text)
                if (looking) Text(s.searchLookingInChats, style = MaterialTheme.typography.bodyMedium, color = Tone.muted)
                WhereToWatchLines(answer, Modifier.testTag("where-to-watch"))
            }
        },
        confirmButton = { TextButton(onClick = onClose, modifier = Modifier.testTag("where-to-watch-close")) { Text(s.commonClose) } },
        dismissButton = when {
            answer == WhereToWatch.Unavailable -> {
                { TextButton(onClick = onRetry) { Text(s.commonTryAgain) } }
            }
            canSearchOthers -> {
                {
                    TextButton(onClick = { onClose(); onSearchOthers() }, modifier = Modifier.testTag("where-to-watch-search-others")) {
                        Icon(TmIcons.Search, contentDescription = null, modifier = Modifier.size(18.dp).padding(end = 4.dp))
                        Text(s.searchOtherChats)
                    }
                }
            }
            else -> null
        },
    )
}
