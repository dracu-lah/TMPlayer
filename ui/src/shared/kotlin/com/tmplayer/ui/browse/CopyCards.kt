package com.tmplayer.ui.browse

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tmplayer.data.ChatBrief
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaText
import com.tmplayer.data.PlayPolicy
import com.tmplayer.data.SplitPieces
import com.tmplayer.data.VersionChoices
import com.tmplayer.i18n.Messages
import com.tmplayer.ui.components.Micro
import com.tmplayer.ui.components.factsLine
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.pressScale
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import com.tmplayer.ui.theme.focusRing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

/*
 * The versions list, drawn as cards (2026-12-18): the copies of one video grouped under their
 * resolution (4K, 1080p, 720p, lower), each a compact card with what sets it apart: what it sounds
 * like, its size, and its other facts as small coloured chips. What every card shares (the chat,
 * the length, a codec all have) is left off the cards ([withoutShared]). The copy playing is the
 * selected card (a tint and a ring of the accent), never a radio or a label; a tap or OK on a card
 * picks it, and the three dots at its end open that version's full details ([CopyDetails]).
 * The data side ([groupCopyRows], [copyCardModel]) is plain functions so a test reads them without
 * a screen.
 */

/** Which chats' pictures the cards wear: the browse's chat list, kept as it loads ([ChatBriefs.remember]). */
object ChatBriefs {
    @Volatile
    private var byId: Map<Long, ChatBrief> = emptyMap()

    /** Replaces what is known with [chats]: the whole list, so a chat that left the list leaves here. */
    fun remember(chats: List<ChatSummary>) {
        byId = HashMap<Long, ChatBrief>(chats.size * 2).also { map -> chats.forEach { map[it.id] = ChatBrief.of(it) } }
    }

    /** Chats the list did not read (a pick reads only the picks), fetched as their cards open. */
    private val fetched = mutableStateMapOf<Long, ChatBrief>()

    suspend fun fetch(ids: List<Long>, read: suspend (Long) -> ChatSummary?) {
        ids.distinct().filterNot { it in byId || it in fetched }.forEach { id ->
            val chat = try {
                read(id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                null
            }
            if (chat != null) fetched[id] = ChatBrief.of(chat)
        }
    }

    /** A sign out or an account switch. */
    fun forget() {
        byId = emptyMap()
        fetched.clear()
    }

    /**
     * The chat [id]: its known picture and name, else only [name] on a letter tile, else null (no
     * name is known, so the card shows no chat at all).
     */
    fun of(id: Long, name: String?): ChatBrief? =
        byId[id] ?: fetched[id] ?: name?.takeIf { it.isNotBlank() }?.let { ChatBrief(id, it, ChatKind.Group) }
}

/** What a chip is about, so it takes its colour from one place ([copyChipTone]). */
enum class CopyChipKind { Codec, Hdr, Source, Subtitles, Parts, Smooth, Stutter, Downloaded, OnDevice, Watched, Started, Reposted, NoSaving }

/** One small fact on a card. */
data class CopyChipSpec(val kind: CopyChipKind, val text: String)

/** One resolution's heading and its rows. [key] is the group's height (2160, 1440, 1080, 720, 0 for lower, -1 for not stated). */
data class CopyGroup(val key: Int, val label: String, val rows: List<VersionChoices.VersionRow>)

/** What a card says, worked out from a row. */
data class CopyCardModel(
    /** The line in bold: the languages and sound, else the quality, else "Quality not stated". */
    val title: String,
    /** The file's size at the title's end; null where it is not known. */
    val size: String?,
    /** The chat's name, where the list spans chats or the page names its own; null for none. */
    val chat: String?,
    /** The length, quiet, after the chat's name. */
    val length: String?,
    val chips: List<CopyChipSpec>,
    /** What a screen reader says for the card. */
    val spoken: String,
    /** The card's full facts, for the more button. */
    val details: CopyDetails,
    /**
     * The name as written in Telegram, on one safe line: the file name, else the caption's first
     * line; null when neither says anything. A television's card shows it.
     */
    val telegramName: String? = null,
    /** [chat] before what every card shares was left off: a television's card always names it. */
    val chatName: String? = null,
)

/** One version's full facts: a label and its words, in the order a details sheet lists them. */
data class CopyDetails(
    /** The file name, whole; the title where there is no name. */
    val fileName: String,
    /** The post's caption, whole; null for none. */
    val caption: String?,
    /** Label and value pairs: size, length, resolution, codecs, audio, subtitles, chat, date. */
    val facts: List<Pair<String, String>>,
)

/** The group a picture of [height] lines is listed under. */
fun copyGroupKey(height: Int?): Int = when {
    height == null || height <= 0 -> -1
    height >= 2160 -> 2160
    height >= 1440 -> 1440
    height >= 1080 -> 1080
    height >= 720 -> 720
    else -> 0
}

/** [rows] under their resolution, the sharpest first and "not stated" last; each group keeps the order of [rows]. */
fun groupCopyRows(rows: List<VersionChoices.VersionRow>, s: Messages): List<CopyGroup> =
    rows.groupBy { copyGroupKey(it.height) }
        .entries.sortedByDescending { it.key }
        .map { (key, group) ->
            val label = when (key) {
                2160 -> "4K"
                1440 -> "1440p"
                1080 -> "1080p"
                720 -> "720p"
                0 -> s.detailCopyGroupLower
                else -> s.detailCopyOther
            }
            CopyGroup(key, label, group)
        }

/**
 * The card for [row]. Every field may be missing (a name that says nothing, an unknown size, no chat):
 * what is not known is left out, never filled with a placeholder, except the title, which falls back
 * to "Quality not stated" so a card is never blank.
 */
fun copyCardModel(
    row: VersionChoices.VersionRow,
    among: List<MediaItem>,
    datesDiffer: Boolean,
    chat: String?,
    started: Boolean,
    watched: Boolean,
    s: Messages,
    locale: java.util.Locale = java.util.Locale.getDefault(),
): CopyCardModel {
    val copy = row.lead
    val sound = (row.languages.map { code -> languageNameOf(code, locale) } + listOfNotNull(row.audio))
        .filter { it.isNotBlank() }.distinct().joinToString("  ·  ").ifBlank { null }
    val head = sound ?: row.quality?.takeIf { it.isNotBlank() } ?: s.detailCopyOther
    val size = row.sizeBytes.takeIf { it > 0 }?.let { SplitPieces.sizeFact(copy, s.formatter.size(it)) }
    val chips = ArrayList<CopyChipSpec>()
    fun chip(kind: CopyChipKind, text: String?) {
        if (!text.isNullOrBlank() && chips.none { it.text == text }) chips.add(CopyChipSpec(kind, text))
    }
    chip(CopyChipKind.Codec, row.videoCodec)
    chip(CopyChipKind.Hdr, row.dynamicRange)
    // The Play build names no release source, as the notes under the picker leave it out.
    if (!PlayPolicy.storeBuild) chip(CopyChipKind.Source, row.source)
    chip(CopyChipKind.Parts, SplitPieces.countLabel(copy))
    chip(CopyChipKind.Subtitles, s.detailTrackSubtitles.takeIf { row.hasSubtitles })
    val fit = copyFit(copy, s, among)
    chip(if ((com.tmplayer.data.VideoCopies.playsSmoothlyHere(copy) == false)) CopyChipKind.Stutter else CopyChipKind.Smooth, fit)
    when (copy.locality) {
        MediaItem.Locality.Downloaded -> chip(CopyChipKind.Downloaded, s.gridBadgeDownloaded)
        MediaItem.Locality.Cached -> chip(CopyChipKind.OnDevice, s.detailCopyOnDevice)
        MediaItem.Locality.Remote -> Unit
    }
    chip(CopyChipKind.Watched, s.seriesWatchedLabel.takeIf { watched })
    chip(CopyChipKind.Started, s.detailCopyStarted.takeIf { started && !watched })
    chip(CopyChipKind.Reposted, postedAgain(row.same, s))
    chip(CopyChipKind.NoSaving, s.detailCopyNoSaving.takeIf { !copy.canBeSaved })
    val length = copy.durationSec.takeIf { it > 0 }?.let { s.formatter.duration(it.toLong()) }
    val posted = copy.date.takeIf { datesDiffer && it > 0 }?.let { s.detailCopyPosted(s.formatter.date(it * 1000L)) }
    val quietLength = listOfNotNull(length, posted).joinToString("  ·  ").ifBlank { null }
    val details = copyDetails(row, chat, s, locale)
    val spoken = listOfNotNull(
        row.quality,
        head.takeIf { it != row.quality },
        size,
        chips.joinToString(", ") { it.text }.ifBlank { null },
        chat,
        quietLength,
    ).joinToString(", ")
    val place = chat?.takeIf { it.isNotBlank() }
    return CopyCardModel(head, size, place, quietLength, chips, spoken, details, telegramName(copy), place)
}

/** [CopyCardModel.telegramName]: a cut video's parts are read by the name they share. */
private fun telegramName(copy: MediaItem): String? {
    val file = if (copy.isJoined) SplitPieces.baseOf(copy.fileName) else copy.fileName
    return MediaText.oneLine(file, NAME_CHARS)
        ?: copy.caption.take(NAME_CHARS * 8).lineSequence().firstNotNullOfOrNull { MediaText.oneLine(it, NAME_CHARS) }
}

private const val NAME_CHARS = 200

/** The details show a name whole; past this it is no name. */
private const val DETAILS_NAME_CHARS = 1024

/**
 * Every fact of [row]'s copy for the details sheet, nothing left out for being shared: the file's
 * name and caption, then the size, length, picture, codec, sound, subtitles, chat and date, each
 * only where it is known. Labels reuse the strings the details page and the player already have.
 */
fun copyDetails(row: VersionChoices.VersionRow, chat: String?, s: Messages, locale: java.util.Locale = java.util.Locale.getDefault()): CopyDetails {
    val copy = row.lead
    val facts = ArrayList<Pair<String, String>>()
    fun fact(label: String, value: String?) {
        if (!value.isNullOrBlank()) facts.add(label to value)
    }
    fact(s.detailSize, row.sizeBytes.takeIf { it > 0 }?.let { s.formatter.size(it) })
    fact(s.detailLength, copy.durationSec.takeIf { it > 0 }?.let { s.formatter.duration(it.toLong()) })
    val picture = if (copy.width > 0 && copy.height > 0) "${copy.width} x ${copy.height}" else null
    fact(s.detailResolution, listOfNotNull(row.quality, picture).distinct().joinToString("  ·  "))
    fact(s.playerDetailsLabelVideoCodec, listOfNotNull(row.videoCodec, row.dynamicRange, SplitPieces.countLabel(copy)).joinToString("  ·  "))
    val sound = (row.languages.map { code -> languageNameOf(code, locale) } + listOfNotNull(row.audio))
        .filter { it.isNotBlank() }.distinct().joinToString("  ·  ")
    fact(s.detailTracks, listOfNotNull(sound.ifBlank { null }, s.detailTrackSubtitles.takeIf { row.hasSubtitles }).joinToString("  ·  "))
    fact(s.detailRoundChat, chat)
    fact(s.detailPosted, copy.date.takeIf { it > 0 }?.let { s.formatter.date(it * 1000L) })
    return CopyDetails(
        fileName = MediaText.oneLine(copy.fileName, DETAILS_NAME_CHARS) ?: MediaText.oneLine(copy.title, DETAILS_NAME_CHARS).orEmpty(),
        caption = copy.caption.trim().takeIf { it.isNotEmpty() },
        facts = facts,
    )
}

/**
 * [models] with what every card says the same left off (2026-12-18): a chat all share (the sheet's
 * heading names it), a length all share, a chip all carry. With one card nothing is shared, so it
 * keeps its facts. The details keep everything.
 */
fun withoutShared(models: List<CopyCardModel>): List<CopyCardModel> {
    if (models.size < 2) return models
    val sharedChips = models.map { m -> m.chips.map { it.text }.toSet() }.reduce { a, b -> a intersect b }
    val sameChat = models.map { it.chat }.distinct().size == 1
    val sameLength = models.map { it.length }.distinct().size == 1
    return models.map { m ->
        m.copy(
            chat = if (sameChat) null else m.chat,
            length = if (sameLength) null else m.length,
            chips = m.chips.filter { it.text !in sharedChips },
        )
    }
}

private fun languageNameOf(code: String, locale: java.util.Locale): String =
    java.util.Locale.forLanguageTag(code).getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }

/** The colour of a chip: the design system's accent for the format, caution for HDR and a warning, success for a good sign. */
@Composable
fun copyChipTone(kind: CopyChipKind): Color = when (kind) {
    CopyChipKind.Codec, CopyChipKind.OnDevice, CopyChipKind.Started -> Tone.accent
    CopyChipKind.Hdr, CopyChipKind.Stutter -> Tone.caution
    CopyChipKind.Smooth, CopyChipKind.Downloaded -> Tone.success
    CopyChipKind.NoSaving -> Tone.danger
    CopyChipKind.Source, CopyChipKind.Subtitles, CopyChipKind.Parts, CopyChipKind.Watched, CopyChipKind.Reposted -> Tone.muted
}

private fun copyChipIcon(kind: CopyChipKind): ImageVector? = when (kind) {
    CopyChipKind.Downloaded -> TmIcons.Download
    CopyChipKind.Subtitles -> TmIcons.Subtitles
    CopyChipKind.NoSaving -> TmIcons.Lock
    else -> null
}

/** The colour of a resolution's heading. */
@Composable
private fun groupTone(key: Int): Color = when (key) {
    2160, 1440 -> Tone.accent
    1080 -> Tone.success
    else -> Tone.muted
}

/** A small tinted pill: [kind]'s colour at a low fill, its words in the colour. A row in focus draws it in the row's ink. */
@Composable
private fun CopyChip(spec: CopyChipSpec, tv: Boolean, ink: Color?) {
    val tone = ink ?: copyChipTone(spec.kind)
    val icon = copyChipIcon(spec.kind)
    Row(
        Modifier
            .clip(CircleShape)
            .background(tone.copy(alpha = if (ink != null) 0.16f else 0.15f))
            .padding(horizontal = if (tv) 10.dp else 8.dp, vertical = if (tv) 4.dp else 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val textColour = tone
        if (icon != null) Icon(icon, contentDescription = null, tint = textColour, modifier = Modifier.size(if (tv) 14.dp else 12.dp))
        Text(
            factsLine(spec.text),
            style = if (tv) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = textColour,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 220.dp),
        )
    }
}

/**
 * A resolution's heading over its cards: the name in a pill in the group's colour, how many
 * versions, and a hairline to the edge. Not a stop for the remote; the cards under it are.
 */
@Composable
fun CopyGroupHeader(label: String, key: Int, count: Int, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val tv = !isTouch()
    val tone = groupTone(key)
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = if (tv) 14.dp else 10.dp, bottom = 2.dp, start = 4.dp)
            .semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            label,
            style = if (tv) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = tone,
            modifier = Modifier.clip(CircleShape).background(tone.copy(alpha = 0.14f)).padding(horizontal = 12.dp, vertical = 3.dp),
        )
        Text(
            factsLine(s.detailVersions(count)),
            style = if (tv) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.labelMedium,
            color = Tone.muted,
        )
        Box(Modifier.weight(1f).heightIn(min = 1.dp).background(Tone.outline.copy(alpha = 0.5f)))
    }
}

/**
 * One copy as a compact card: what sets it apart on a line (the sound and the size), its few other
 * facts under that, and the three dots at the end when [onMore] is given. The chat's picture shows
 * only where [brief] is given (the chats differ). The main part is the target (at least 56 dp
 * tall); [selected] is the copy playing or picked: tinted and ringed in the accent, nothing
 * written. The dots are a stop of their own, one step right of the card for the remote, and open
 * the version's details. A card under the remote or a pointer takes the focus fill.
 */
@Composable
@OptIn(ExperimentalLayoutApi::class)
fun CopyCard(
    model: CopyCardModel,
    brief: ChatBrief?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    tv: Boolean = !isTouch(),
    tag: String? = null,
    onMore: (() -> Unit)? = null,
) {
    val s = LocalStrings.current
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val hovered by interactions.collectIsHoveredAsState()
    val shape = RoundedCornerShape(Corner.Medium)
    val rest by animateColorAsState(
        if (selected) Tone.accent.copy(alpha = 0.14f).compositeOver(Tone.surface) else Tone.surface,
        Motion.standard(Motion.Fast),
        label = "copyCardFill",
    )
    val fill = when {
        focused -> Tone.focusFill
        hovered && !tv -> Tone.hoverOverlay.compositeOver(rest)
        else -> rest
    }
    val ink = if (focused) Tone.onFocusFill else Tone.text
    val quiet = if (focused) Tone.onFocusFill.copy(alpha = 0.8f) else Tone.muted
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = if (tv) 64.dp else 56.dp)
            .clip(shape)
            .background(fill)
            .focusRing(focused, shape)
            .border(
                if (selected && !focused) 1.5.dp else 1.dp,
                when {
                    focused -> Color.Transparent
                    selected -> Tone.accent.copy(alpha = 0.7f)
                    else -> Tone.outline.copy(alpha = 0.55f)
                },
                shape,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .pressScale(interactions, Micro.PillPressScale)
                .then(if (tag != null) Modifier.testTag(tag) else Modifier)
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .semantics {
                    this.selected = selected
                    val name = model.telegramName.takeIf { tv }
                    contentDescription = s.seriesCopy(listOfNotNull(model.spoken, name).joinToString(", "))
                }
                .clickable(
                    interactionSource = interactions,
                    indication = if (tv) null else androidx.compose.foundation.LocalIndication.current,
                    role = Role.RadioButton,
                    onClick = onClick,
                )
                .padding(start = 12.dp, end = if (onMore != null) 4.dp else 12.dp, top = if (tv) 10.dp else 8.dp, bottom = if (tv) 10.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (brief != null) ChatAvatar(brief, if (tv) 40.dp else 34.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        factsLine(model.title),
                        style = if (tv) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (model.size != null) {
                        Text(
                            factsLine(model.size),
                            style = if (tv) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = ink,
                            maxLines = 1,
                        )
                    }
                }
                if (tv && model.telegramName != null) {
                    Text(
                        model.telegramName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = quiet,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().testTag(COPY_NAME_TAG),
                    )
                }
                // A television names the chat on every card, the same in one place or not.
                val chat = if (tv) MediaText.oneLine(brief?.title, NAME_CHARS) else model.chat
                val place = listOfNotNull(chat, model.length).joinToString("  ·  ")
                // The parts are said beside the size already.
                val chips = if (tv && model.size != null) model.chips.filter { it.kind != CopyChipKind.Parts } else model.chips
                if (place.isNotEmpty() || chips.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (place.isNotEmpty()) {
                            Text(
                                factsLine(place),
                                style = if (tv) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.labelMedium,
                                color = quiet,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                // A television's card is the width of the screen: nothing to cap, at any font size.
                                modifier = if (tv) Modifier else Modifier.widthIn(max = 200.dp),
                            )
                        }
                        chips.forEach { chip -> CopyChip(chip, tv, ink = if (focused) Tone.onFocusFill else null) }
                    }
                }
            }
        }
        if (onMore != null) CopyMoreButton(onMore, tv)
    }
}

/** The three dots at a card's end: a round stop of its own, 48 dp, its focus a fill of its own. */
@Composable
private fun CopyMoreButton(onClick: () -> Unit, tv: Boolean) {
    val s = LocalStrings.current
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val hovered by interactions.collectIsHoveredAsState()
    Box(
        Modifier
            .padding(end = 4.dp)
            .size(48.dp)
            .testTag(COPY_MORE_TAG)
            .pressScale(interactions)
            .clip(CircleShape)
            .background(
                when {
                    focused -> Tone.focusFill
                    hovered && !tv -> Tone.hoverOverlay
                    else -> Color.Transparent
                },
            )
            .focusRing(focused, CircleShape)
            .semantics { contentDescription = s.commonMoreOptions }
            .clickable(
                interactionSource = interactions,
                indication = if (tv) null else androidx.compose.foundation.LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(TmIcons.MoreHoriz, contentDescription = null, tint = if (focused) Tone.onFocusFill else Tone.muted, modifier = Modifier.size(22.dp))
    }
}

/** The test tag of a television card's line with the name written in Telegram. */
const val COPY_NAME_TAG = "copy-name"

/** The test tag of a card's three dots. */
const val COPY_MORE_TAG = "copy-more"

/**
 * One version's details over the list: the file name and caption whole, then each fact on a line
 * of its own under its label. A bottom sheet on a phone or the desktop, a centred card on a
 * television; it ends in Close (a phone's sheet has it in the handle row), and a swipe, Back, Esc
 * or a tap outside closes it too.
 */
@Composable
fun CopyDetailsSheet(details: CopyDetails, onClose: () -> Unit, tv: Boolean = !isTouch()) {
    val host = com.tmplayer.ui.components.LocalSheetHost.current?.takeIf { !tv }
    val scroll = androidx.compose.foundation.rememberScrollState()
    val scope = rememberCoroutineScope()
    val step = with(LocalDensity.current) { 120.dp.toPx() }
    val body: @Composable ColumnScope.() -> Unit = {
        androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().heightIn(max = 560.dp)) {
            androidx.compose.foundation.layout.Column(
                Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .verticalScroll(scroll)
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .padding(bottom = if (host == null) 0.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    details.fileName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Tone.text,
                    modifier = Modifier.testTag(COPY_DETAILS_TAG).semantics { heading() },
                )
                details.caption?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Tone.muted) }
                details.facts.forEach { (label, value) ->
                    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(label, style = MaterialTheme.typography.bodyMedium, color = Tone.muted, modifier = Modifier.widthIn(min = 88.dp, max = 120.dp))
                        Text(value, style = MaterialTheme.typography.bodyMedium, color = Tone.text, modifier = Modifier.weight(1f))
                    }
                }
            }
            // Under the words, not among them: the card opens at the name, and Close stays in view.
            if (host == null) {
                val close = remember { androidx.compose.ui.focus.FocusRequester() }
                com.tmplayer.ui.components.CloseButton(
                    onClose,
                    Modifier
                        .align(Alignment.End)
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                        .focusRequester(close)
                        // Close is the card's one stop, so Up and Down move the words above it.
                        .onPreviewKeyEvent { event ->
                            val by = when (event.key) {
                                Key.DirectionDown -> step
                                Key.DirectionUp -> -step
                                else -> return@onPreviewKeyEvent false
                            }
                            if (event.type == KeyEventType.KeyDown) scope.launch { scroll.animateScrollBy(by, Motion.standard()) }
                            true
                        },
                )
                if (tv) com.tmplayer.ui.components.FocusWhenUp(close, key = "copy-details")
            }
        }
    }
    if (host != null) {
        host.Sheet(onDismiss = onClose, fullScreen = false, content = body)
    } else {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = onClose,
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onClose() } }, contentAlignment = Alignment.Center) {
                val shape = com.tmplayer.ui.theme.Floating.DialogShape
                Column(
                    Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .clip(shape)
                        .background(com.tmplayer.ui.theme.FloatingTone.sheet)
                        .border(com.tmplayer.ui.theme.floatingBorder(), shape)
                        .pointerInput(Unit) { detectTapGestures { } },
                    content = body,
                )
            }
        }
    }
}

/** The test tag of the details sheet's title. */
const val COPY_DETAILS_TAG = "copy-details"
