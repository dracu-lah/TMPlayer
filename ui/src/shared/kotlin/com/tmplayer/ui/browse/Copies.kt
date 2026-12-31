package com.tmplayer.ui.browse

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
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
import com.tmplayer.data.ChatGate
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatRepository
import com.tmplayer.data.CopyHandoff
import com.tmplayer.data.MediaFacts
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaMapper
import com.tmplayer.data.PlayPolicy
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.Td
import com.tmplayer.data.VersionChoices
import com.tmplayer.data.VideoCopies
import com.tmplayer.data.copyQuality
import com.tmplayer.i18n.Messages
import com.tmplayer.ui.components.Micro
import com.tmplayer.ui.components.StepList
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.moreBelow
import com.tmplayer.ui.components.pressScale
import com.tmplayer.ui.components.rememberCover
import com.tmplayer.ui.components.tvPressScale
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import com.tmplayer.ui.theme.focusRing
import kotlinx.coroutines.launch

/**
 * What a "delete this download" confirmation says for [item]. For one version of an episode that has
 * others it names the version and says that only it goes (the episode's other versions and its
 * watched mark stay); otherwise the usual line.
 */
fun removeDownloadMessage(item: MediaItem, s: Messages): String =
    if (com.tmplayer.data.EpisodeVersions.hasOtherVersions(item)) {
        s.gridRemoveDownloadVersionMessage(title = item.title, version = com.tmplayer.data.EpisodeVersions.labelOf(item))
    } else {
        s.gridRemoveDownloadMessage(item.title)
    }

/**
 * One copy's name on a line of its own: its quality and codec, "1080p  ·  HEVC", or its size
 * where the name and Telegram say nothing about the picture.
 */
fun copyHeading(copy: MediaItem): String {
    val name = copy.fileName.ifBlank { copy.title }
    val facts = MediaFacts.read(name, copy.width, copy.height)
    val quality = VideoCopies.heightOf(copy)?.let { copy.copyQuality() }
    // A video cut into byte pieces says so: "4K  ·  7 parts  ·  HEVC", one choice, never seven.
    val pieces = com.tmplayer.data.SplitPieces.countLabel(copy)
    return listOfNotNull(quality ?: MediaMapper.formatSize(copy.sizeBytes).ifEmpty { null }, pieces, facts.videoCodec, facts.dynamicRange, facts.source)
        .joinToString("  ·  ")
}

/**
 * What the copy's name says it sounds like: its audio languages in the app's language, then the
 * audio format ("Malayalam  ·  DDP 5.1"). Null when the name says neither.
 */
fun copySound(copy: MediaItem, locale: java.util.Locale = java.util.Locale.getDefault()): String? {
    val facts = MediaFacts.read(copy.fileName.ifBlank { copy.title }, copy.width, copy.height)
    val languages = facts.languages.map { code ->
        java.util.Locale.forLanguageTag(code).getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
    }
    return (languages + listOfNotNull(facts.audio)).joinToString("  ·  ").ifEmpty { null }
}

/**
 * What else sets a copy apart, for the line under its [copyHeading]: the size (when the heading
 * did not already give it), the length, when it was posted, the chat where the copies span more
 * than one, whether it is on this device and whether its chat allows saving.
 */
fun copyDetail(
    copy: MediaItem,
    s: Messages,
    chatTitle: String?,
    started: Boolean = false,
    /** The copies listed with it, for [copyFit]. */
    among: List<MediaItem> = emptyList(),
): String = listOfNotNull(
    copyBest(copy, s, among),
    copyFit(copy, s, among),
    copy.sizeBytes.takeIf { it > 0 && VideoCopies.heightOf(copy) != null }?.let { s.formatter.size(it) },
    copy.durationSec.takeIf { it > 0 }?.let { s.formatter.duration(it.toLong()) },
    copy.date.takeIf { it > 0 }?.let { s.detailCopyPosted(s.formatter.date(it * 1000L)) },
    chatTitle?.takeIf { it.isNotBlank() }?.let { s.detailCopyFrom(it) },
    when (copy.locality) {
        MediaItem.Locality.Downloaded -> s.gridBadgeDownloaded
        MediaItem.Locality.Cached -> s.detailCopyOnDevice
        MediaItem.Locality.Remote -> null
    },
    s.detailCopyStarted.takeIf { started },
).joinToString("  ·  ")

/**
 * "Best for this device" on the copy the app plays when nothing else decides ([VideoCopies.bestForDevice]),
 * only where [among] holds two copies that differ in picture, so a list of equals says nothing. The
 * viewer's own pick, a download or a started copy may be the one playing instead; the tag still names
 * the best, and choosing another row is the switch.
 */
fun copyBest(copy: MediaItem, s: Messages, among: List<MediaItem>): String? {
    if (among.size < 2) return null
    val heights = among.mapNotNull { VideoCopies.heightOf(it) }.distinct()
    if (heights.size < 2) return null
    return if (VideoCopies.bestForDevice(among)?.id == copy.id) s.detailCopyBest else null
}

/**
 * Whether this device plays [copy] smoothly, as far as its name says (HX2,
 * [VideoCopies.playsSmoothlyHere]): "May stutter on this TV" for a copy it can only decode slowly,
 * and "Smooth on this TV" for the others, but only where [among] holds one that may stutter, so a
 * list where every copy plays well says nothing about it. Null where nothing is known.
 */
fun copyFit(copy: MediaItem, s: Messages, among: List<MediaItem>): String? {
    val smooth = VideoCopies.playsSmoothlyHere(copy) ?: return null
    if (!smooth) return s.detailCopyMayStutter(VideoCopies.deviceWord)
    return if (among.any { VideoCopies.playsSmoothlyHere(it) == false }) s.detailCopySmooth(VideoCopies.deviceWord) else null
}

/**
 * The chat each copy of [item] is in, by name: [chatTitle] for the
 * page's own chat, the name the page that found the others handed over ([CopyHandoff]) for the rest.
 */
fun copyChat(copy: MediaItem, item: MediaItem, chatTitle: String): String? =
    if (copy.chatId == item.chatId) chatTitle.ifBlank { null } else CopyHandoff.chatTitleOf(copy)

/**
 * A film posted more than once, on its detail page: one quiet line under Play naming the copy that
 * plays ("1080p  ·  1.4 GB  ·  from Film Club") with Change at its end, and under it, once Change
 * is pressed, every copy as a row of its own to choose from.
 *
 * The line is the default because most of the time the copy chosen for the viewer is the right
 * one (one already on the device, the one they started, the quality they usually watch: see
 * [VideoCopies.pick]), and a wall of chips asked a question nobody needed to answer. The rows say
 * what a chip could not: the length, the date, the chat, whether it is here already.
 *
 * Choosing a row hands the copy to [onPick], which remembers it for the video and turns the page to
 * it, so Play, the download line and the facts all speak of that copy.
 */
const val DETAIL_VERSIONS_ROW_TAG = "detail-versions-row"

/**
 * Detail page versions block (T3.42, T3.43): one compact `"N versions, 1080p, 3.2 GB"` row opening
 * the half-height expandable versions sheet (or [TvCopiesPage] on a television). Hidden when there
 * is only one copy.
 */
@Composable
internal fun Versions(
    item: MediaItem,
    onPick: ((MediaItem) -> Unit)?,
    chatTitle: String = "",
    started: (MediaItem) -> Boolean = { false },
) {
    if (item.versions.size <= 1 || onPick == null) return
    // The chats browsing may show decide which copies count, so a change of them rebuilds the list.
    val browsing by ChatGate.browsing.collectAsState()
    val choices = remember(item.versions, item.id, browsing) { VersionChoices.of(item.versions, currentId = item.id) }
    if (choices.rows.size <= 1) return
    val s = LocalStrings.current
    var open by rememberSaveable(item.id) { mutableStateOf(false) }
    val compactLine = remember(item, choices.rows.size, s) {
        listOfNotNull(
            s.detailVersions(choices.rows.size),
            VideoCopies.qualityLabel(item) ?: copyHeading(item).takeIf { it.isNotBlank() },
            item.sizeBytes.takeIf { it > 0 && VideoCopies.heightOf(item) != null }?.let { s.formatter.size(it) },
        ).distinct().joinToString("  ·  ")
    }
    val tv = !isTouch()
    val list: @Composable (Boolean, androidx.compose.ui.focus.FocusRequester?) -> Unit = { withHeader, chosenFocus ->
        CopyChooser(
            header = withHeader,
            item = item,
            choices = choices,
            chatTitle = chatTitle,
            started = started,
            chosenFocus = chosenFocus,
            onChoose = { copy ->
                open = false
                if (copy.id != item.id) onPick(copy.asVersion(item))
            },
        )
    }
    // One compact row, "N versions, quality, size": it opens the picker, and takes focus back when
    // the picker closes, so a copy picked there leaves the viewer where they were.
    val rowFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    MoreFocusReturn(open, rowFocus)
    CompactVersionsRow(
        line = compactLine,
        onClick = { open = true },
        // On a television the row runs from one safe edge to the other.
        modifier = (if (tvRowHere()) Modifier else Modifier.widthIn(max = 640.dp)).focusRequester(rowFocus),
    )
    if (open) {
        CopiesOverlay(item, choices, chatTitle, tv, onClose = { open = false }, list = list)
    }
}

@Composable
internal fun VersionSelectChip(
    label: String,
    chosen: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    description: String = label,
    tag: String? = null,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
    val tv = !isTouch()
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val hovered by interactions.collectIsHoveredAsState()
    val shape = CircleShape
    val restFill = if (chosen) Tone.selectedFill else Tone.surfaceHigh
    val fill = when {
        focused -> Tone.focusFill
        hovered && !tv -> Tone.hoverOverlay.compositeOver(restFill)
        else -> restFill
    }
    val ink = when {
        focused -> Tone.onFocusFill
        chosen -> Tone.onSelected
        else -> Tone.text
    }
    Row(
        modifier
            .pressScale(interactions, Micro.PillPressScale)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .widthIn(max = 240.dp)
            .semantics {
                contentDescription = description
                selected = chosen
            }
            .clickable(
                interactionSource = interactions,
                indication = if (tv) null else androidx.compose.foundation.LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .minimumInteractiveComponentSize()
            .clip(shape)
            .background(fill)
            .focusRing(focused, shape)
            .border(1.dp, if (chosen || focused) Color.Transparent else Tone.buttonEdge, shape)
            .padding(horizontal = 14.dp, vertical = if (tv) 8.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (leadingIcon != null) {
            Icon(leadingIcon, contentDescription = null, tint = ink, modifier = Modifier.size(16.dp))
        }
        Text(
            label,
            style = if (tv) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium,
            fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium,
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CompactVersionsRow(
    line: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tv = !isTouch()
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val hovered by interactions.collectIsHoveredAsState()
    val shape = RoundedCornerShape(Corner.Medium)
    val restFill = Tone.surface
    val fill = when {
        focused -> Tone.focusFill
        hovered && !tv -> Tone.hoverOverlay.compositeOver(restFill)
        else -> restFill
    }
    val ink = if (focused) Tone.onFocusFill else Tone.text
    Row(
        modifier
            .testTag(DETAIL_VERSIONS_ROW_TAG)
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .tvPressScale(interactions)
            .clip(shape)
            .background(fill)
            .then(if (focused) Modifier else Modifier.border(1.dp, Tone.outline.copy(alpha = 0.55f), shape))
            .focusRing(focused, shape)
            .clickable(
                interactionSource = interactions,
                indication = if (tv) null else androidx.compose.foundation.LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            TmIcons.Layers,
            contentDescription = null,
            tint = if (focused) ink else Tone.muted,
            modifier = Modifier.size(20.dp),
        )
        Text(
            line,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            TmIcons.ChevronRight,
            contentDescription = null,
            tint = if (focused) ink else Tone.muted,
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * The copies list over the page (T3.43): a half-height expandable bottom sheet on a phone (capped
 * at 90 per cent height on landscape), a centred card on the desktop, or [TvCopiesPage] on a TV.
 */
@Composable
private fun CopiesOverlay(
    item: MediaItem,
    choices: VersionChoices,
    chatTitle: String,
    tv: Boolean,
    onClose: () -> Unit,
    list: @Composable (Boolean, androidx.compose.ui.focus.FocusRequester?) -> Unit,
) {
    val s = LocalStrings.current
    val sheet = com.tmplayer.ui.components.LocalSheetHost.current?.takeIf { !tv }
    val subtitle = remember(item, choices.rows, chatTitle, s) {
        copiesSubtitle(item, choices.rows, chatTitle, s)
    }
    // The meanings of the labels these cards wear, behind the info icon.
    val notes = remember(choices.rows, s) { copyTagNotes(choices.rows.map { it.lead }, s) }
    if (tv) {
        val cover = rememberCover(item)
        // The detail page's own match and logo, from its caches: nothing is asked for here.
        val meta = com.tmplayer.ui.online.rememberMetaState(item, showOnly = true)
        val wide = meta.value?.wideUrl
        val art = rememberArtItem(item)
        val source = remember(item.id, art, cover, wide) {
            com.tmplayer.ui.components.BackdropSource(art.miniThumbnail, art.thumbnailFileId, cover, wide, gated = art, largeFileId = art.largeCoverFileId)
        }
        TvCopiesPage(
            source = source,
            title = SeriesShelf.tileTitle(item),
            meta = meta,
            subtitle = subtitle,
            notes = notes,
            onClose = onClose,
            list = { focus -> list(false, focus) },
        )
        return
    }
    val content: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // The video's name is on the page behind and the same on every card: the heading is
                // only the count and the chat. A sheet has Close in its handle row; the card has it here.
                Text(
                    subtitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Tone.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                CopyTagsInfo(notes)
                if (sheet == null) com.tmplayer.ui.components.CloseButton(onClose)
            }
            Box(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                list(false, null)
            }
        }
    }
    if (sheet != null) {
        sheet.Sheet(onDismiss = onClose, fullScreen = false) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val cap = if (maxHeight.value.isFinite() && maxHeight > 0.dp) maxHeight * 0.90f else 640.dp
                Box(Modifier.fillMaxWidth().heightIn(max = cap)) {
                    content()
                }
            }
        }
    } else {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = onClose,
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                val cap = (maxHeight * 0.90f).coerceAtLeast(240.dp)
                Column(
                    Modifier
                        .widthIn(max = 920.dp)
                        .fillMaxWidth()
                        .heightIn(max = cap)
                        .clip(com.tmplayer.ui.theme.Floating.SheetShape)
                        .background(com.tmplayer.ui.theme.FloatingTone.sheet)
                        .border(com.tmplayer.ui.theme.floatingBorder(), com.tmplayer.ui.theme.Floating.SheetShape),
                ) {
                    content()
                }
            }
        }
    }
}

/**
 * An episode's versions, chosen from its chip (issue #43): [item] is the version now playing, with
 * the episode's other versions in [MediaItem.versions]. The same list as a film's page
 * ([CopyChooser]: quality groups, the one playing marked): a half-height sheet on a phone, a page on a
 * television (focus on the chosen one, Back closes) and a card on the desktop. [onPick] is handed
 * the version chosen, once; choosing the one already playing only closes.
 */
@Composable
fun VersionsPicker(
    item: MediaItem,
    onDismiss: () -> Unit,
    onPick: (MediaItem) -> Unit,
    chatTitle: String = "",
    started: (MediaItem) -> Boolean = { false },
    /** The episode is watched (in any version): every version row says Watched. */
    watched: Boolean = false,
) {
    val choices = remember(item.versions, item.id) { VersionChoices.of(item.versions, currentId = item.id) }
    if (choices.rows.size <= 1) return
    CopiesOverlay(item, choices, chatTitle, tv = !isTouch(), onClose = onDismiss) { withHeader, focus ->
        CopyChooser(
            header = withHeader,
            item = item,
            choices = choices,
            chatTitle = chatTitle,
            started = started,
            watched = watched,
            chosenFocus = focus,
            onChoose = { copy ->
                onDismiss()
                if (copy.id != item.id) onPick(copy.asVersion(item))
            },
        )
    }
}

/**
 * A television's copies list: a page of its own over the details, the phone sheet's picture and
 * title at its top, the copies under it, the remote landing on the one that plays. Close stands
 * under the list and Back closes it too.
 */
@Composable
internal fun TvCopiesPage(
    source: com.tmplayer.ui.components.BackdropSource,
    title: String,
    meta: com.tmplayer.ui.online.MetaState<com.tmplayer.online.MetaInfo>,
    subtitle: String,
    onClose: () -> Unit,
    notes: List<String> = emptyList(),
    list: @Composable (androidx.compose.ui.focus.FocusRequester) -> Unit,
) {
    val chosen = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        // The picture and the title stay put and the copies scroll lazily under them, so the remote
        // walking down a long list never loses what the list is of.
        Column(Modifier.fillMaxSize().background(com.tmplayer.ui.theme.FloatingTone.sheet)) {
            CopiesHeader(source = source, title = title, meta = meta, subtitle = subtitle)
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = com.tmplayer.ui.theme.Tv.SafeH)
                    .padding(bottom = 8.dp),
            ) {
                Box(Modifier.fillMaxWidth().widthIn(max = 1280.dp)) { list(chosen) }
            }
            // Last in the remote's walk, under the copies; Back closes too.
            Row(
                Modifier.align(Alignment.End).padding(end = com.tmplayer.ui.theme.Tv.SafeH, bottom = com.tmplayer.ui.theme.Tv.SafeV),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CopyTagsInfo(notes)
                com.tmplayer.ui.components.CloseButton(onClose)
            }
        }
    }
    val pause = com.tmplayer.ui.components.LocalFocusPause.current
    androidx.compose.runtime.LaunchedEffect(Unit) {
        // The dialog's window takes a frame or two to be laid out and handed the focus: ask for the
        // version playing, again after a pause where the window refuses (it has no focus yet).
        com.tmplayer.ui.components.requestFocusWhenReady(chosen, pause)
    }
}

/**
 * The top of the television copies page: the video's picture fading into the sheet, the title and
 * the count on its foot.
 */
@Composable
private fun CopiesHeader(
    source: com.tmplayer.ui.components.BackdropSource,
    title: String,
    meta: com.tmplayer.ui.online.MetaState<com.tmplayer.online.MetaInfo>,
    subtitle: String,
) {
    val sheetColour = com.tmplayer.ui.theme.FloatingTone.sheet
    Box(Modifier.fillMaxWidth().height(COPIES_HEADER_TV).clipToBounds()) {
        com.tmplayer.ui.components.ArtBackdrop(source, Modifier.matchParentSize())
        Box(
            Modifier
                .matchParentSize()
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        0f to sheetColour.copy(alpha = 0.15f),
                        0.55f to sheetColour.copy(alpha = 0.55f),
                        1f to sheetColour,
                    ),
                ),
        )
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = com.tmplayer.ui.theme.Tv.SafeH, vertical = 12.dp)) {
            // The title's logo where the detail page has one, else (none, or it will not load) the name in type.
            com.tmplayer.ui.online.TitleArt(
                meta.value,
                maxWidth = TITLE_LOGO_WIDTH,
                maxHeight = TV_LOGO_HEIGHT,
                settled = meta.settled,
                name = title,
                modifier = Modifier.testTag(COPIES_TITLE_TAG).semantics {
                    heading()
                    contentDescription = title
                },
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Tone.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(com.tmplayer.ui.components.factsLine(subtitle), style = MaterialTheme.typography.bodyMedium, color = Tone.muted, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

const val COPIES_TITLE_TAG = "copies-title"

private val COPIES_HEADER_TV = 190.dp

/** "7 versions  ·  Film Club", or "7 versions  ·  in 3 chats". */
private fun copiesSubtitle(item: MediaItem, rows: List<VersionChoices.VersionRow>, chatTitle: String, s: Messages): String {
    val chats = rows.mapNotNull { row -> copyChat(row.lead, item, chatTitle) }.distinct()
    return listOfNotNull(
        s.detailVersions(rows.size),
        if (chats.size > 1) s.detailCopyInChats(chats.size) else chats.firstOrNull(),
    ).joinToString("  ·  ")
}

/**
 * Every copy of [item] to choose from (T3.43), grouped under its resolution and drawn as cards
 * ([CopyCard]): the chat's picture and name, the sound and size, the other facts as chips. The copy
 * playing is the selected card and takes the focus first. Lazy, so 300 copies open within one
 * frame; two columns where the list is wide (a television, a tablet, the desktop card).
 */
@Composable
internal fun CopyChooser(
    header: Boolean,
    item: MediaItem,
    choices: VersionChoices,
    chatTitle: String,
    started: (MediaItem) -> Boolean,
    watched: Boolean = false,
    chosenFocus: androidx.compose.ui.focus.FocusRequester? = null,
    tv: Boolean = !isTouch(),
    onChoose: (MediaItem) -> Unit,
) {
    val s = LocalStrings.current
    val rows = choices.rows
    val allLeads = remember(rows) { rows.map { it.lead } }
    val chatOf: (MediaItem) -> String? = { copyChat(it, item, chatTitle) }
    val chats = remember(rows, item.id, chatTitle) { rows.mapNotNull { chatOf(it.lead) }.distinct() }
    val touch = !tv
    val still = com.tmplayer.ui.components.rememberLessMotion()
    val tick = com.tmplayer.ui.components.rememberStepTick()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var picked by remember(item.id) { mutableStateOf<String?>(null) }
    val choose: (MediaItem) -> Unit = { copy ->
        if (picked == null) {
            if (!touch || still) {
                onChoose(copy)
            } else {
                picked = copy.id
                tick()
                scope.launch {
                    kotlinx.coroutines.delay(CHOICE_SHOWN_MS)
                    onChoose(copy)
                }
            }
        }
    }
    // What every card would say the same is left off them (the details keep it all).
    val cardModels = remember(rows, allLeads, chats, choices.datesDiffer, watched, started, s) {
        val built = rows.map { row ->
            copyCardModel(
                row, allLeads, choices.datesDiffer, chatOf(row.lead),
                started = row.same.any(started), watched = watched, s = s,
            )
        }
        rows.map { it.lead.id }.zip(withoutShared(built)).toMap()
    }
    CopyCardList(
        rows = rows,
        models = cardModels,
        playingId = item.id,
        tv = tv,
        selected = { row -> picked?.let { id -> row.same.any { it.id == id } } ?: row.same.any { it.id == item.id } },
        onChoose = { row -> choose(row.lead) },
        focusRequester = chosenFocus,
        leadingCount = if (header) 1 else 0,
        // The television's page: Close stands under the list, so its foot fades rather than being cut.
        fadeInto = if (tv && !header) com.tmplayer.ui.theme.FloatingTone.sheet else null,
        leading = {
            if (header) {
                item(key = "copies-header") {
                    Text(
                        copiesSubtitle(item, rows, chatTitle, s),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Tone.text,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                }
            }
        },
    )
}

/**
 * The cards of a versions list, shared by the detail page's sheet ([CopyChooser]) and the player's:
 * grouped under their resolution, two symmetric columns where the list is wide, the three dots on a
 * card opening its details. [selected] marks the card chosen; [playingId] picks the card the list
 * opens scrolled to and the one that takes [focusRequester]. [below] draws extra lines under a card
 * that is playing (the player's lighter Telegram qualities), [leading] items above the first group
 * ([leadingCount] of them).
 */
@Composable
fun CopyCardList(
    rows: List<VersionChoices.VersionRow>,
    models: Map<String, CopyCardModel>,
    playingId: String,
    tv: Boolean,
    selected: (VersionChoices.VersionRow) -> Boolean,
    onChoose: (VersionChoices.VersionRow) -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
    focusOn: (VersionChoices.VersionRow) -> Boolean = { row -> row.same.any { it.id == playingId } },
    leadingCount: Int = 0,
    leading: LazyListScope.() -> Unit = {},
    below: (@Composable (VersionChoices.VersionRow) -> Unit)? = null,
    /** The plain colour the list stands on, where its foot fades while more follows ([moreBelow]); null for none. */
    fadeInto: Color? = null,
) {
    val s = LocalStrings.current
    val touch = !tv
    val groups = remember(rows, s) { groupCopyRows(rows, s) }
    // The pictures of the chats the list did not read, fetched as the cards open.
    val cardChats = remember(rows, models, tv) { rows.filter { tv || models[it.lead.id]?.chat != null }.map { it.lead.chatId } }
    LaunchedEffect(cardChats) {
        ChatBriefs.fetch(cardChats) { id ->
            ChatRepository(Td.awaitAuthorizedSession().client).summary(id)
        }
    }
    var detailsOf by remember(playingId) { mutableStateOf<CopyDetails?>(null) }
    detailsOf?.let { details -> CopyDetailsSheet(details, onClose = { detailsOf = null }, tv = tv) }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // A television's cards run the width of the screen, one a line.
        val columns = if (maxWidth >= WIDE_LIST && !tv) 2 else 1
        val entries = remember(groups, columns) { copyListEntries(groups, columns) }
        val chosenIndex = remember(entries, playingId) {
            entries.indexOfFirst { e -> e is CopyEntry.Line && e.rows.any { r -> r.same.any { it.id == playingId } } }.coerceAtLeast(0)
        }
        val listState = rememberLazyListState(initialFirstVisibleItemIndex = if (chosenIndex > 2) chosenIndex - 1 + leadingCount else 0)
        // The row the remote is on stays clear of the fade.
        com.tmplayer.ui.components.EdgeStep(start = 0.dp, end = com.tmplayer.ui.components.MoreBelow.Fade, enabled = fadeInto != null) {
            StepList(listState) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxWidth().then(
                        if (fadeInto == null) Modifier else Modifier.moreBelow(listState, fadeInto, Tone.muted),
                    ),
                    contentPadding = PaddingValues(start = if (touch) 12.dp else 0.dp, end = if (touch) 12.dp else 0.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(if (tv) 10.dp else 8.dp),
                ) {
                    leading()
                    itemsIndexed(entries, key = { _, e -> e.key }) { index, entry ->
                        when (entry) {
                            is CopyEntry.Header -> CopyGroupHeader(entry.group.label, entry.group.key, entry.group.rows.size)
                            is CopyEntry.Line -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (tv) 10.dp else 8.dp)) {
                                Row(
                                    // Only two side by side need one height; a lone card takes its own, wrapped chips and all.
                                    Modifier.fillMaxWidth().then(if (columns > 1) Modifier.height(IntrinsicSize.Min) else Modifier),
                                    horizontalArrangement = Arrangement.spacedBy(if (tv) 10.dp else 8.dp),
                                ) {
                                    entry.rows.forEach { row ->
                                        val copy = row.lead
                                        val here = row.same.any { it.id == playingId }
                                        val model = models[row.lead.id] ?: return@forEach
                                        CopyCard(
                                            model = model,
                                            // A television's card always has its picture: the chat's, else its letter.
                                            brief = if (tv) {
                                                ChatBriefs.of(copy.chatId, model.chatName) ?: ChatBrief(copy.chatId, "", ChatKind.Group)
                                            } else {
                                                model.chat?.let { ChatBriefs.of(copy.chatId, it) }
                                            },
                                            selected = selected(row),
                                            onClick = { onChoose(row) },
                                            modifier = Modifier.weight(1f).then(if (columns > 1) Modifier.fillMaxHeight() else Modifier),
                                            focusRequester = focusRequester?.takeIf { focusOn(row) },
                                            tv = tv,
                                            tag = if (here) COPY_PLAYING_TAG else COPY_CARD_TAG,
                                            onMore = { detailsOf = model.details },
                                        )
                                    }
                                    // An odd last row keeps its column's width, so it never stretches across.
                                    repeat(columns - entry.rows.size) { Spacer(Modifier.weight(1f)) }
                                }
                                if (below != null) entry.rows.filter { r -> r.same.any { it.id == playingId } }.forEach { below(it) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One item of the lazy list: a resolution's heading, or a line of one or two cards. */
internal sealed class CopyEntry(val key: String) {
    class Header(val group: CopyGroup) : CopyEntry("h-${group.key}")
    class Line(val rows: List<VersionChoices.VersionRow>) : CopyEntry("l-${rows.first().lead.id}")
}

/** [groups] as list items, [columns] cards to a line. */
internal fun copyListEntries(groups: List<CopyGroup>, columns: Int): List<CopyEntry> =
    groups.flatMap { group -> listOf<CopyEntry>(CopyEntry.Header(group)) + group.rows.chunked(columns.coerceAtLeast(1)).map { CopyEntry.Line(it) } }

/** The list turns to two columns from this width. */
private val WIDE_LIST = 720.dp

const val COPY_CARD_TAG = "copy-card"
const val COPY_PLAYING_TAG = "copy-card-playing"

/** One copy in [CopyChooser]: a radio, `quality · codec · source` as the title, and its details under that. */
@Composable
private fun CopyOption(
    copy: MediaItem,
    title: String,
    what: String,
    facts: String,
    chosen: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
    /** What a screen reader calls it: the copy's quality, or for Telegram's own copies of one file, each one's own name. */
    name: String = copyHeading(copy),
) {
    val s = LocalStrings.current
    val tv = !isTouch()
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val hovered by interactions.collectIsHoveredAsState()
    val shape = RoundedCornerShape(Corner.Medium)
    val tint by androidx.compose.animation.animateColorAsState(
        if (chosen) Tone.selectedFill.copy(alpha = 0.12f) else Color.Transparent,
        com.tmplayer.ui.theme.Motion.standard(com.tmplayer.ui.theme.Motion.Fast),
        label = "copyTint",
    )
    Row(
        modifier
            .tvPressScale(interactions)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .fillMaxWidth()
            .clip(shape)
            .background(
                when {
                    focused -> Tone.focusFill
                    hovered && !tv -> Tone.hoverOverlay.compositeOver(tint)
                    else -> tint
                },
            )
            .focusRing(focused, shape)
            .semantics {
                selected = chosen
                contentDescription = s.seriesCopy(name)
            }
            .clickable(interactionSource = interactions, indication = if (tv) null else androidx.compose.foundation.LocalIndication.current, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        val ink = if (focused) Tone.onFocusFill else Tone.text
        RadioMark(chosen, focused)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (what.isNotEmpty()) Text(what, style = MaterialTheme.typography.bodySmall, color = if (focused) ink else Tone.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (facts.isNotEmpty()) Text(facts, style = MaterialTheme.typography.bodySmall, color = if (focused) ink.copy(alpha = 0.8f) else Tone.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (!copy.canBeSaved) Icon(TmIcons.Lock, contentDescription = null, tint = if (focused) ink else Tone.muted, modifier = Modifier.size(18.dp))
    }
}

/** The round mark of a choice: a ring, filled at its centre on the chosen one. */
@Composable
private fun RadioMark(chosen: Boolean, focused: Boolean, modifier: Modifier = Modifier) {
    val ink = if (focused) Tone.onFocusFill else Tone.text
    Box(
        modifier
            .size(20.dp)
            .clip(CircleShape)
            .border(2.dp, if (chosen) (if (focused) ink else Tone.accent) else ink.copy(alpha = 0.5f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        // The dot grows into the ring chosen and shrinks out of the one left, so the choice is
        // seen to move; with less motion asked for it only appears.
        val still = com.tmplayer.ui.components.rememberLessMotion()
        val dot by androidx.compose.animation.core.animateFloatAsState(
            if (chosen) 1f else 0f,
            if (still) androidx.compose.animation.core.snap() else if (chosen) com.tmplayer.ui.components.Micro.release() else com.tmplayer.ui.theme.Motion.standard(com.tmplayer.ui.theme.Motion.Fast),
            label = "radioDot",
        )
        if (dot > 0f) {
            Box(
                Modifier
                    .size(10.dp)
                    .graphicsLayer {
                        scaleX = dot
                        scaleY = dot
                    }
                    .clip(CircleShape)
                    .background(if (focused) ink else Tone.accent),
            )
        }
    }
}

/** How long a copy picked by a finger shows as chosen before the sheet closes. */
private const val CHOICE_SHOWN_MS = 220L

/**
 * For a file posted more than once: "in 2 chats" where the posts are in different chats, else
 * "posted twice"; null for a file posted once.
 */
fun postedAgain(same: List<MediaItem>, s: Messages): String? {
    if (same.size <= 1) return null
    val chats = same.map { it.chatId }.distinct().size
    return if (chats > 1) s.detailCopyInChats(chats) else s.detailCopyPostedTimes(same.size)
}

/** "1080p  ·  1.4 GB  ·  from Film Club" and the count of copies, with Change at the end: one target. */
@Composable
private fun CopySummary(summary: String, count: String, action: String, onClick: () -> Unit) {
    val tv = !isTouch()
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val shape = RoundedCornerShape(Corner.Medium)
    Row(
        Modifier
            .fillMaxWidth()
            .pressScale(interactions, Micro.PillPressScale)
            .clip(shape)
            // Only the outline: a filled block here read as one more card on a page already made
            // of them. On a television the focus fill takes the outline's place.
            .background(if (focused) Tone.focusFill else Color.Transparent)
            .then(if (focused) Modifier else Modifier.border(1.dp, Tone.buttonEdge, shape))
            .focusRing(focused, shape)
            .clickable(interactionSource = interactions, indication = if (tv) null else androidx.compose.foundation.LocalIndication.current, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = if (tv) 12.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val ink = if (focused) Tone.onFocusFill else Tone.text
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(summary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(count, style = MaterialTheme.typography.labelMedium, color = if (focused) ink.copy(alpha = 0.8f) else Tone.muted, maxLines = 1)
        }
        Text(action, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = if (focused) ink else Tone.accent, maxLines = 1)
    }
}

/**
 * One copy in the list: a round mark (filled on the copy that plays), its quality in full, and
 * what else sets it apart under that ([copyDetail]). The whole row is the target.
 */
@Composable
internal fun CopyRow(
    copy: MediaItem,
    detail: String,
    chosen: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** The languages and audio format the name states ([copySound]); null for none. */
    sound: String? = null,
    /** The file's own name, last and quiet, for whoever wants to read exactly what it is. */
    fileName: String? = null,
) {
    val s = LocalStrings.current
    val tv = !isTouch()
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val shape = RoundedCornerShape(Corner.Medium)
    val heading = remember(copy) { copyHeading(copy) }
    Row(
        modifier
            .fillMaxWidth()
            .tvPressScale(interactions)
            .clip(shape)
            .background(
                when {
                    focused -> Tone.focusFill
                    chosen -> Tone.accent.copy(alpha = 0.12f)
                    else -> Color.Transparent
                },
            )
            .focusRing(focused, shape)
            .border(1.dp, if (chosen && !focused) Tone.accent.copy(alpha = 0.5f) else if (focused) Color.Transparent else Tone.outline, shape)
            .semantics {
                selected = chosen
                contentDescription = s.seriesCopy(heading)
            }
            .clickable(interactionSource = interactions, indication = if (tv) null else androidx.compose.foundation.LocalIndication.current, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = if (tv) 12.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val ink = if (focused) Tone.onFocusFill else Tone.text
        RadioMark(chosen, focused)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(heading, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sound != null) {
                Text(sound, style = MaterialTheme.typography.labelMedium, color = if (focused) ink else Tone.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (detail.isNotEmpty()) {
                Text(detail, style = MaterialTheme.typography.labelMedium, color = if (focused) ink.copy(alpha = 0.8f) else Tone.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (fileName != null) {
                Text(fileName, style = MaterialTheme.typography.labelSmall, color = if (focused) ink.copy(alpha = 0.7f) else Tone.muted.copy(alpha = 0.8f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (!copy.canBeSaved) {
            Icon(TmIcons.Lock, contentDescription = null, tint = if (focused) ink else Tone.muted, modifier = Modifier.size(18.dp))
        }
    }
}

/**
 * Telegram's own lighter copies of a big video (CP80), on its detail page: one quiet line under
 * the copies naming the one that plays ("As uploaded  ·  1080p  ·  2 GB", or "Telegram's 720p")
 * with Change at its end, and under it, once pressed, the upload and each of Telegram's copies to
 * choose from. The choice goes to the player through [com.tmplayer.data.QualityWish]; the page
 * itself, its download line and its facts keep speaking of the upload, which is what a download
 * keeps.
 */
@Composable
fun TelegramQualityLine(item: MediaItem) {
    val qualities = item.qualities
    if (qualities.isEmpty() || item.isJoined) return
    val s = LocalStrings.current
    var open by rememberSaveable(item.id) { mutableStateOf(false) }
    // 0 is the upload; null is no choice made, which also plays the upload unless the player
    // finds the line too slow or Save mobile data on.
    var chosen by remember(item.id) { mutableStateOf(com.tmplayer.data.QualityWish.peek(item.chatId, item.messageId)) }
    val uploadName = listOfNotNull(
        s.detailUploadQuality,
        VideoCopies.heightOf(item)?.let { item.copyQuality() },
        item.sizeBytes.takeIf { it > 0 }?.let { s.formatter.size(it) },
    ).joinToString("  ·  ")
    val playing = qualities.firstOrNull { it.height == chosen }
    val summary = playing?.let { q ->
        listOfNotNull(
            s.detailTelegramQuality(com.tmplayer.data.TelegramQualities.label(q.height)),
            q.sizeBytes.takeIf { it > 0 }?.let { s.formatter.size(it) },
        ).joinToString("  ·  ")
    } ?: uploadName
    val count = s.detailTelegramQualities + ": " + qualities.joinToString(", ") { com.tmplayer.data.TelegramQualities.label(it.height) }
    val pick: (Int) -> Unit = { height ->
        chosen = height
        com.tmplayer.data.QualityWish.request(item.chatId, item.messageId, height)
        open = false
    }
    Column(Modifier.widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        CopySummary(
            summary = summary,
            count = count,
            action = if (open) s.detailCopyDone else s.detailCopyChange,
            onClick = { open = !open },
        )
        AnimatedVisibility(open) {
            Column {
                val touch = isTouch()
                CopyOption(
                    copy = item,
                    title = s.detailUploadQuality,
                    what = listOfNotNull(VideoCopies.heightOf(item)?.let { item.copyQuality() }, MediaFacts.of(item).videoCodec).joinToString("  ·  "),
                    facts = item.sizeBytes.takeIf { it > 0 }?.let { s.formatter.size(it) }.orEmpty(),
                    chosen = playing == null,
                    onClick = { pick(0) },
                )
                qualities.forEach { q ->
                    CopyOption(
                        copy = item,
                        title = s.detailTelegramQuality(com.tmplayer.data.TelegramQualities.label(q.height)),
                        what = s.detailTelegramQualityDetail,
                        facts = listOfNotNull(
                            q.sizeBytes.takeIf { it > 0 }?.let { s.formatter.size(it) },
                            q.codec.uppercase(java.util.Locale.ROOT).replace("H265", "HEVC").replace("H264", "H.264").ifBlank { null },
                        ).joinToString("  ·  "),
                        chosen = playing == q,
                        onClick = { pick(q.height) },
                        name = s.detailTelegramQuality(com.tmplayer.data.TelegramQualities.label(q.height)),
                    )
                }
            }
        }
    }
}

/**
 * One plain line for each tag the listed [copies] carry in their names (WEB-DL, HDRip, AV1, HEVC,
 * HDR...), source first, then the format, then the colour range, each once, in the order a copy
 * first shows it. The Copies list reads like a spec sheet to someone who never met "WEB-DL", and
 * rows that differ only by size gave no hint which to pick (T5). Tags no line knows are left out.
 */
fun copyTagNotes(copies: List<MediaItem>, s: Messages): List<String> {
    val facts = copies.map { MediaFacts.read(it.fileName.ifBlank { it.title }, it.width, it.height) }
    val notes = ArrayList<String>()
    fun note(line: String?) {
        if (line != null && line !in notes) notes.add(line)
    }
    // The Play build names no release source: only format notes (codec, colour range).
    val sourceFacts = if (PlayPolicy.storeBuild) emptyList() else facts
    sourceFacts.forEach { f ->
        note(
            when (f.source) {
                "WEB-DL" -> s.detailCopyTagWebDl
                "WEBRip" -> s.detailCopyTagWebrip
                "Blu-ray" -> s.detailCopyTagBluray
                "HDTV" -> s.detailCopyTagHdtv
                "HDRip" -> s.detailCopyTagHdrip
                "DVD" -> s.detailCopyTagDvd
                else -> null
            },
        )
    }
    facts.forEach { f ->
        note(
            when (val codec = f.videoCodec) {
                "HEVC" -> s.detailCopyTagHevc
                "H.264" -> s.detailCopyTagH264
                "AV1" -> s.detailCopyTagAv1
                "VP9" -> s.detailCopyTagVp9
                "XviD", "DivX" -> s.detailCopyTagOldCodec(codec)
                else -> null
            },
        )
    }
    facts.forEach { f ->
        note(
            when (val range = f.dynamicRange) {
                "Dolby Vision" -> s.detailCopyTagDolbyVision
                "HDR10+", "HDR10", "HDR" -> s.detailCopyTagHdr(range)
                else -> null
            },
        )
    }
    return notes
}
