package com.tmplayer.ui.browse

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.testTag
import com.tmplayer.data.LibraryQuery
import com.tmplayer.data.LibraryResult
import com.tmplayer.data.PlayPolicy
import com.tmplayer.data.VideoFacets
import com.tmplayer.i18n.Messages
import com.tmplayer.online.Genre
import com.tmplayer.ui.components.ChoicePopover
import com.tmplayer.ui.components.PopoverAnchor
import com.tmplayer.ui.components.PopoverChoice
import com.tmplayer.ui.components.TmFilterChip
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.Space
import com.tmplayer.ui.theme.Tone

/** Fewer known videos than this and there is nothing to browse: no chips and no pick. */
internal const val LIBRARY_MIN_KNOWN = 20
private const val GENRE_MIN_VIDEOS = 20
private const val GENRE_MIN_PERCENT = 30
private const val GENRE_MIN_PER_CHOICE = 4
private const val GENRE_MAX_CHOICES = 12

fun libraryOffered(result: LibraryResult): Boolean = result.known >= LIBRARY_MIN_KNOWN

/**
 * The genre bits to offer, the most videos first and then by name: none until enough videos have a
 * genre, and never in the Google Play build.
 */
fun genreChoices(result: LibraryResult, name: (Genre) -> String): List<Genre> {
    if (PlayPolicy.storeBuild) return emptyList()
    if (result.withGenre < GENRE_MIN_VIDEOS || result.withGenre * 100L < result.known * GENRE_MIN_PERCENT.toLong()) return emptyList()
    return Genre.entries.filter { (result.genres[it.bit] ?: 0) >= GENRE_MIN_PER_CHOICE }
        .sortedWith(compareByDescending<Genre> { result.genres[it.bit] ?: 0 }.thenBy { name(it) })
        .take(GENRE_MAX_CHOICES)
}

fun genreName(genre: Genre, s: Messages): String = when (genre) {
    Genre.Action -> s.libraryGenreAction
    Genre.Adventure -> s.libraryGenreAdventure
    Genre.Animation -> s.libraryGenreAnimation
    Genre.Comedy -> s.libraryGenreComedy
    Genre.Crime -> s.libraryGenreCrime
    Genre.Documentary -> s.libraryGenreDocumentary
    Genre.Drama -> s.libraryGenreDrama
    Genre.Family -> s.libraryGenreFamily
    Genre.Fantasy -> s.libraryGenreFantasy
    Genre.History -> s.libraryGenreHistory
    Genre.Horror -> s.libraryGenreHorror
    Genre.Music -> s.libraryGenreMusic
    Genre.Mystery -> s.libraryGenreMystery
    Genre.Romance -> s.libraryGenreRomance
    Genre.ScienceFiction -> s.libraryGenreSciFi
    Genre.Thriller -> s.libraryGenreThriller
    Genre.War -> s.libraryGenreWar
    Genre.Western -> s.libraryGenreWestern
    Genre.Reality -> s.libraryGenreReality
}

/** Whether any chip narrows the list; [LibraryQuery.seen] and the limit are not chips. */
val LibraryQuery.narrowed: Boolean
    get() = kind != LibraryQuery.Kind.Everything || unwatched || length != VideoFacets.Length.Any || language != null || year != null || genre != null

typealias LibraryChipFace = @Composable (label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) -> Unit

/** Which chip's card of choices is open, and where it grows from. */
class LibraryChipMenu {
    internal enum class Group { Length, Language, Year, Genre }

    internal var open: Group? by mutableStateOf(null)
    internal val anchors = Group.entries.associateWith { PopoverAnchor() }

    val isOpen: Boolean get() = open != null

    fun close() {
        open = null
    }
}

/**
 * The line of chips over the viewer's videos: Everything, Shows, Single videos, Unwatched, then
 * Length, Language, Year and Genre where there is something to choose. One row, sideways; a second
 * press of a chip takes it off. The cards of choices are [LibraryChipPopover]'s.
 */
@Composable
fun LibraryChips(
    result: LibraryResult,
    query: LibraryQuery,
    onQuery: (LibraryQuery) -> Unit,
    menu: LibraryChipMenu,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = Space.X4),
    firstChip: FocusRequester? = null,
    /** How one chip is drawn: a television draws its own pill. */
    face: LibraryChipFace = { label, selected, chipModifier, onClick ->
        TmFilterChip(selected = selected, onClick = onClick, label = { Text(label) }, selectedFill = Tone.selectedFill, modifier = chipModifier)
    },
    /** What ends the row: a television keeps "Pick one for me" here, so the remote has one row. */
    trailing: @Composable () -> Unit = {},
) {
    val s = LocalStrings.current
    Row(
        // Up from the videos comes back to the chip the remote left.
        modifier.fillMaxWidth().focusRestorer().focusGroup().horizontalScroll(rememberScrollState()).padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(Space.X2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        @Composable
        fun chip(tag: String, label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) =
            face(label, selected, modifier.testTag("library-chip-$tag"), onClick)
        chip("everything", s.libraryEverything, !query.narrowed, firstChip?.let { Modifier.focusRequester(it) } ?: Modifier) {
            onQuery(LibraryQuery(seen = query.seen, includeSensitive = query.includeSensitive, limit = query.limit))
        }
        fun kind(kind: LibraryQuery.Kind) =
            onQuery(query.copy(kind = if (query.kind == kind) LibraryQuery.Kind.Everything else kind))
        chip("shows", s.gridFilterShows, query.kind == LibraryQuery.Kind.Shows) { kind(LibraryQuery.Kind.Shows) }
        chip("singles", s.gridFilterSingles, query.kind == LibraryQuery.Kind.Singles) { kind(LibraryQuery.Kind.Singles) }
        chip("unwatched", s.gridFilterUnwatched, query.unwatched) { onQuery(query.copy(unwatched = !query.unwatched)) }

        @Composable
        fun group(group: LibraryChipMenu.Group, tag: String, label: String, chosen: String?) =
            chip(tag, chosen ?: label, chosen != null, menu.anchors.getValue(group).modifier) { menu.open = group }
        group(
            LibraryChipMenu.Group.Length, "length", s.gridFilterLengthLabel,
            query.length.takeIf { it != VideoFacets.Length.Any }?.let { videoLengthLabel(it, s) },
        )
        if (result.languages.isNotEmpty() || query.language != null) {
            group(LibraryChipMenu.Group.Language, "language", s.gridFilterLanguageLabel, query.language?.let { videoLanguageLabel(it, s) })
        }
        if (result.years.isNotEmpty() || query.year != null) {
            group(LibraryChipMenu.Group.Year, "year", s.gridSortYear, query.year?.toString())
        }
        if (genreChoices(result) { genreName(it, s) }.isNotEmpty() || query.genre != null) {
            group(LibraryChipMenu.Group.Genre, "genre", s.libraryGenre, query.genre?.let { bit -> Genre.entries.getOrNull(bit)?.let { genreName(it, s) } })
        }
        trailing()
    }
}

/** The open chip's card of choices. Call it last in a box that fills the screen. */
@Composable
fun LibraryChipPopover(result: LibraryResult, query: LibraryQuery, onQuery: (LibraryQuery) -> Unit, menu: LibraryChipMenu) {
    val s = LocalStrings.current
    LibraryChipMenu.Group.entries.forEach { group ->
        val anchor = menu.anchors.getValue(group)
        // -1 and "" stand for "Any": the popover's values are never null.
        val choices: List<PopoverChoice<String>> = remember(group, result, query, s) {
            val any = PopoverChoice("", s.gridFilterAny)
            when (group) {
                LibraryChipMenu.Group.Length -> VideoFacets.Length.entries.map { PopoverChoice(it.name, videoLengthLabel(it, s)) }
                LibraryChipMenu.Group.Language -> listOf(any) + result.languages.map { PopoverChoice(it, videoLanguageLabel(it, s)) }
                LibraryChipMenu.Group.Year -> listOf(any) + result.years.map { PopoverChoice(it.toString(), it.toString()) }
                LibraryChipMenu.Group.Genre -> listOf(any) + genreChoices(result) { genreName(it, s) }.map { PopoverChoice(it.bit.toString(), genreName(it, s)) }
            }
        }
        ChoicePopover(
            open = menu.open == group,
            anchor = anchor,
            choices = choices,
            selected = when (group) {
                LibraryChipMenu.Group.Length -> query.length.name
                LibraryChipMenu.Group.Language -> query.language.orEmpty()
                LibraryChipMenu.Group.Year -> query.year?.toString().orEmpty()
                LibraryChipMenu.Group.Genre -> query.genre?.toString().orEmpty()
            },
            onPick = { picked ->
                onQuery(
                    when (group) {
                        LibraryChipMenu.Group.Length -> query.copy(length = VideoFacets.Length.entries.firstOrNull { it.name == picked } ?: VideoFacets.Length.Any)
                        LibraryChipMenu.Group.Language -> query.copy(language = picked.ifEmpty { null })
                        LibraryChipMenu.Group.Year -> query.copy(year = picked.toIntOrNull())
                        LibraryChipMenu.Group.Genre -> query.copy(genre = picked.toIntOrNull())
                    },
                )
                menu.close()
            },
            onDismiss = menu::close,
            focusChosen = true,
        )
    }
}

/**
 * "{count} videos in your chats", and under it why the Genre chip is missing or incomplete: Posters
 * and details off, or videos with no known genre. The Google Play build says nothing about genres.
 */
@Composable
fun LibraryNotes(result: LibraryResult, postersOn: Boolean, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    Column(modifier.padding(horizontal = Space.X4)) {
        Text(s.libraryCount(result.videos), style = MaterialTheme.typography.bodySmall, color = Tone.muted)
        val note = when {
            PlayPolicy.storeBuild -> null
            !postersOn -> s.libraryGenreOff
            genreChoices(result) { genreName(it, s) }.isNotEmpty() && result.withGenre < result.known ->
                s.libraryGenreNote(result.withGenre, result.known)
            else -> null
        }
        if (result.truncated) Text(s.libraryReadLimit(result.known), style = MaterialTheme.typography.bodySmall, color = Tone.muted)
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = Tone.muted)
    }
}
