package com.tmplayer.ui.browse

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.tmplayer.data.PlayPolicy
import com.tmplayer.data.SplitPieces
import com.tmplayer.data.VersionChoices
import com.tmplayer.i18n.Messages
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import com.tmplayer.ui.theme.focusRing
import kotlin.concurrent.Volatile

/*
 * The versions list, drawn as cards (2026-12-18): the copies of one video grouped under their
 * resolution (4K, 1080p, 720p, lower), each a card with the chat it came from, what it sounds like,
 * its size, and its other facts as small coloured chips. The copy playing is the selected card (a
 * tint, a ring of the accent and a Playing chip), never a radio; a tap or OK on a card picks it.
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

    /**
     * The chat [id]: its known picture and name, else only [name] on a letter tile, else null (no
     * name is known, so the card shows no chat at all).
     */
    fun of(id: Long, name: String?): ChatBrief? =
        byId[id] ?: name?.takeIf { it.isNotBlank() }?.let { ChatBrief(id, it, ChatKind.Group) }
}

/** What a chip is about, so it takes its colour from one place ([copyChipTone]). */
enum class CopyChipKind { Playing, Codec, Hdr, Source, Subtitles, Parts, Best, Smooth, Stutter, Downloaded, OnDevice, Watched, Started, Reposted, NoSaving }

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
        .toSortedMap(compareByDescending { it })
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
    playing: Boolean,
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
    if (playing) chip(CopyChipKind.Playing, s.playerPlaying)
    chip(CopyChipKind.Best, copyBest(copy, s, among))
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
    val spoken = listOfNotNull(
        row.quality,
        head.takeIf { it != row.quality },
        size,
        chips.joinToString(", ") { it.text }.ifBlank { null },
        chat,
        quietLength,
    ).joinToString(", ")
    return CopyCardModel(head, size, chat?.takeIf { it.isNotBlank() }, quietLength, chips, spoken)
}

private fun languageNameOf(code: String, locale: java.util.Locale): String =
    java.util.Locale.forLanguageTag(code).getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }

/** The colour of a chip: the design system's accent for the format, caution for HDR and a warning, success for a good sign. */
@Composable
fun copyChipTone(kind: CopyChipKind): Color = when (kind) {
    CopyChipKind.Playing -> Tone.accent
    CopyChipKind.Codec, CopyChipKind.OnDevice, CopyChipKind.Started -> Tone.accent
    CopyChipKind.Hdr, CopyChipKind.Stutter -> Tone.caution
    CopyChipKind.Best, CopyChipKind.Smooth, CopyChipKind.Downloaded -> Tone.success
    CopyChipKind.NoSaving -> Tone.danger
    CopyChipKind.Source, CopyChipKind.Subtitles, CopyChipKind.Parts, CopyChipKind.Watched, CopyChipKind.Reposted -> Tone.muted
}

private fun copyChipIcon(kind: CopyChipKind): ImageVector? = when (kind) {
    CopyChipKind.Playing -> TmIcons.Check
    CopyChipKind.Best -> TmIcons.Star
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
    val solid = spec.kind == CopyChipKind.Playing && ink == null
    val icon = copyChipIcon(spec.kind)
    Row(
        Modifier
            .clip(CircleShape)
            .background(if (solid) Tone.accent else tone.copy(alpha = if (ink != null) 0.16f else 0.15f))
            .padding(horizontal = if (tv) 10.dp else 8.dp, vertical = if (tv) 4.dp else 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val textColour = if (solid) Tone.onAccent else tone
        if (icon != null) Icon(icon, contentDescription = null, tint = textColour, modifier = Modifier.size(if (tv) 14.dp else 12.dp))
        Text(
            spec.text,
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
            s.detailVersions(count),
            style = if (tv) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.labelMedium,
            color = Tone.muted,
        )
        Box(Modifier.weight(1f).heightIn(min = 1.dp).background(Tone.outline.copy(alpha = 0.5f)))
    }
}

/**
 * One copy as a card: the chat's picture, the words that set it apart and its size on one line, its
 * facts as chips under that. The whole card is the target (at least 56 dp tall, so 48 dp is met by a
 * wide margin); [selected] is the copy playing: tinted, ringed in the accent, with a Playing chip,
 * where a radio used to be. A card under the remote or a pointer takes the focus fill.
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
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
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
            )
            .semantics {
                this.selected = selected
                contentDescription = s.seriesCopy(model.spoken)
            }
            .clickable(
                interactionSource = interactions,
                indication = if (tv) null else androidx.compose.foundation.LocalIndication.current,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = if (tv) 10.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val avatar = if (tv) 44.dp else 38.dp
        if (brief != null) {
            ChatAvatar(brief, avatar)
        } else {
            Box(Modifier.size(avatar).clip(CircleShape).background(Tone.surfaceHigh), contentAlignment = Alignment.Center) {
                Icon(TmIcons.Video, contentDescription = null, tint = quiet, modifier = Modifier.size(avatar / 2))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    model.title,
                    style = if (tv) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (model.size != null) {
                    Text(
                        model.size,
                        style = if (tv) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (focused) ink else Tone.text,
                        maxLines = 1,
                    )
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                val place = listOfNotNull(model.chat, model.length).joinToString("  ·  ")
                if (place.isNotEmpty()) {
                    Text(
                        place,
                        style = if (tv) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.labelMedium,
                        color = quiet,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = if (tv) 280.dp else 200.dp),
                    )
                }
                model.chips.forEach { chip -> CopyChip(chip, tv, ink = if (focused) Tone.onFocusFill else null) }
            }
        }
    }
}
