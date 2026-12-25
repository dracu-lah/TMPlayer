package com.tmplayer.player.browse

import com.tmplayer.ui.theme.DOT_SEPARATOR
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tmplayer.data.runCatchingInterruptible
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.components.ChoiceLazyList
import com.tmplayer.ui.components.ChoiceLine
import com.tmplayer.ui.components.ChoiceList
import com.tmplayer.ui.components.ChoiceSheet
import com.tmplayer.ui.components.FocusOnOpen
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.pageKeys
import com.tmplayer.ui.components.pageTile
import com.tmplayer.ui.components.rememberPageTiles
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What the subtitle file browser needs from the screen that hosts it: the [browser] over the real
 * disk, what Android lets the app read, and a way to ask for that. The player activity is one; a
 * test brings a fake.
 */
interface SubtitleBrowseAccess {
    val browser: SubtitleBrowser

    fun access(): StorageRoots.Access

    /** Asks Android for the read permission; [done] runs with whether it was granted. */
    fun requestAccess(done: (Boolean) -> Unit)
}

/**
 * The television's subtitle file browser, as a page of the subtitle picker: the volumes (internal
 * storage, a USB drive) and TMPlayer's own folder, then folders and subtitle files, driven by the
 * remote alone.
 *
 * OK opens a folder or loads a file ([onPick], after the file is checked again); Back goes up one
 * folder, then to the volumes, then [onLeave]. After Back the remote lands on the folder it came
 * out of. The folder list is lazy (a folder of five thousand entries composes a screenful), with
 * the Page keys as every long list has them. A folder that cannot be read, has nothing to show, or
 * a device that hides files from the app say so in plain words, and the remote starts on the
 * line that helps (Try again, Allow access, Close).
 */
@Composable
internal fun SubtitleBrowserSheet(
    browse: SubtitleBrowseAccess,
    systemPicker: (() -> Unit)?,
    onLeave: () -> Unit,
    onClose: () -> Unit,
    onPick: (SubtitleBrowser.Resolved) -> Unit,
) {
    val touch = isTouch()
    val scope = rememberCoroutineScope()
    val closeFocus = remember { FocusRequester() }
    val rowFocus = remember { FocusRequester() }
    val trail = remember { mutableStateListOf<Step>() }
    var restoreKey by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var access by remember { mutableStateOf(browse.access()) }
    var denied by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val here = trail.lastOrNull()
    val listing by produceState<SubtitleBrowser.Listing?>(null, here?.path, reload) {
        value = null
        val dir = here?.path ?: return@produceState
        value = try {
            withContext(Dispatchers.IO) { browse.browser.list(dir) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            com.tmplayer.platform.JobFailures.handle("subtitleBrowser", e)
            SubtitleBrowser.Listing.Unreadable
        }
    }

    val goUp: () -> Unit = {
        if (trail.isNotEmpty()) {
            restoreKey = trail.removeAt(trail.lastIndex).key
            notice = null
        } else {
            onLeave()
        }
    }
    val open: (Step) -> Unit = { step ->
        if (trail.size < MAX_DEPTH) {
            trail += step
            restoreKey = null
            notice = null
        }
    }
    val pick: (SubtitleBrowser.SubFile) -> Unit = { file ->
        if (!busy) {
            busy = true
            scope.launch {
                val resolved = try {
                    withContext(Dispatchers.IO) { browse.browser.resolveFile(file.path) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                busy = false
                if (resolved == null) {
                    notice = L.tracksBrowseChanged
                    reload++
                } else {
                    onPick(resolved)
                }
            }
        }
    }
    val allow: () -> Unit = {
        browse.requestAccess { granted ->
            access = browse.access()
            denied = !granted
            reload++
        }
    }

    ChoiceSheet(
        title = L.tracksBrowseFiles,
        note = if (trail.isEmpty()) L.tracksBrowseNote else crumbs(trail),
        onDismiss = goUp,
        onClose = onClose,
        closeFocus = closeFocus,
        ignoreRelease = !touch,
        fullScreen = true,
    ) {
        notice?.let { Message(it) }
        val shown = listing
        when {
            here == null -> {
                if (access.limited) Message(L.tracksBrowseLimited)
                val roots = remember(browse) { browse.browser.roots }
                val lines = buildList {
                    accessLines(access, denied, allow)
                    roots.forEach { root ->
                        add(Row("root:${root.path}", root.label, null, if (root.kind == BrowseRoot.Kind.App) TmIcons.Folder else TmIcons.FolderOpen) { open(Step(root.label, root.path, "root:${root.path}")) })
                    }
                    pickerLine(systemPicker)
                }
                SmallList(lines, restoreKey, rowFocus, closeFocus, listKey = "roots:$reload")
            }

            shown == null -> {
                Message(L.commonLoading)
                FocusOnOpen(closeFocus, key = here.path)
            }

            shown !is SubtitleBrowser.Listing.Ok -> {
                Message(L.tracksBrowseUnreadable)
                if (access.limited) Message(L.tracksBrowseLimited)
                val lines = buildList {
                    add(Row("retry", L.commonTryAgain, null, TmIcons.Refresh) { reload++ })
                    accessLines(access, denied, allow)
                    pickerLine(systemPicker)
                }
                SmallList(lines, null, rowFocus, closeFocus, listKey = "bad:${here.path}:$reload")
            }

            shown.isEmpty -> {
                Message(L.tracksBrowseEmpty)
                if (access.limited) Message(L.tracksBrowseLimited)
                val lines = buildList {
                    accessLines(access, denied, allow)
                    pickerLine(systemPicker)
                }
                SmallList(lines, null, rowFocus, closeFocus, listKey = "empty:${here.path}:$reload")
            }

            else -> FolderList(shown, here.path, restoreKey, rowFocus, closeFocus, open, pick)
        }
    }
}

/** One step of the way in: what the folder is called, where it is, and the key of the line that opened it. */
private class Step(val name: String, val path: String, val key: String)

/** A focusable line of the small lists. */
private class Row(val key: String, val title: String, val detail: String?, val icon: ImageVector?, val enabled: Boolean = true, val onClick: () -> Unit)

private const val MAX_DEPTH = 48

/** The words about what Android lets the app read, and the line that asks, where the case calls for them. */
private fun MutableList<Row>.accessLines(access: StorageRoots.Access, denied: Boolean, allow: () -> Unit) {
    if (!access.granted && access.askable) {
        add(Row("allow", L.tracksBrowseAllow, if (denied) L.tracksBrowseDenied else L.tracksBrowseNeedsAccess, TmIcons.LockOpen) { allow() })
    }
}

private fun MutableList<Row>.pickerLine(systemPicker: (() -> Unit)?) {
    systemPicker?.let { pick -> add(Row("system", L.playerLoadSubtitleFile, null, TmIcons.Folder) { pick() }) }
}

/** The way in written out: volume, folder, folder. A long one keeps its first and last two steps. */
private fun crumbs(trail: List<Step>): String {
    val names = trail.map { "⁨${it.name}⁩" }
    val kept = if (names.size > 4) listOf(names.first(), "…") + names.takeLast(2) else names
    return kept.joinToString(" / ")
}

/** A short list of lines (the volumes, the way out of an error) in the sheet's own scrolling column. */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.SmallList(
    lines: List<Row>,
    restoreKey: String?,
    rowFocus: FocusRequester,
    closeFocus: FocusRequester,
    listKey: Any,
) {
    val target = lines.firstOrNull { it.key == restoreKey } ?: lines.firstOrNull { it.enabled } ?: lines.firstOrNull()
    if (lines.isNotEmpty()) {
        ChoiceList {
            lines.forEach { line ->
                ChoiceLine(
                    title = line.title,
                    detail = line.detail,
                    icon = line.icon,
                    enabled = line.enabled,
                    modifier = if (line === target) Modifier.focusRequester(rowFocus) else Modifier,
                    onClick = line.onClick,
                )
            }
        }
    }
    FocusOnOpen(if (target != null) rowFocus else closeFocus, key = listKey)
}

/** The files and folders of one folder, lazy, with the remote landing on [restoreKey] or the first line. */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.FolderList(
    ok: SubtitleBrowser.Listing.Ok,
    dir: String,
    restoreKey: String?,
    rowFocus: FocusRequester,
    closeFocus: FocusRequester,
    open: (Step) -> Unit,
    pick: (SubtitleBrowser.SubFile) -> Unit,
) {
    val rows = remember(ok) { ok.folders.map { Entry.Dir(it) } + ok.files.map { Entry.File(it) } }
    val tiles = rememberPageTiles()
    val sizes = Translator.messages.formatter
    val state = androidx.compose.runtime.key(dir, ok) { rememberLazyListState() }
    val targetKey = rows.firstOrNull { it.key == restoreKey }?.key ?: rows.first().key
    Column(Modifier.weight(1f, fill = false).pageKeys(state, tiles)) {
        ChoiceLazyList(state) {
            items(rows, key = { it.key }) { entry ->
                val focus = if (entry.key == targetKey) Modifier.focusRequester(rowFocus) else Modifier
                when (entry) {
                    is Entry.Dir -> ChoiceLine(
                        title = isolate(entry.folder.name),
                        icon = TmIcons.Folder,
                        modifier = Modifier.pageTile(tiles, entry.key).then(focus),
                    ) { open(Step(entry.folder.name, entry.folder.path, entry.key)) }

                    is Entry.File -> {
                        val file = entry.file
                        val note = when (file.note) {
                            SubtitleBrowser.Note.None -> null
                            SubtitleBrowser.Note.TooBig -> L.tracksBrowseTooBig
                            SubtitleBrowser.Note.Empty -> L.tracksBrowseEmptyFile
                            SubtitleBrowser.Note.VobSub -> L.tracksBrowseVobsub
                        }
                        ChoiceLine(
                            title = isolate(file.name),
                            detail = listOfNotNull(sizes.size(file.size), note).joinToString(DOT_SEPARATOR),
                            icon = TmIcons.Subtitles,
                            enabled = file.note == SubtitleBrowser.Note.None,
                            modifier = Modifier.pageTile(tiles, entry.key).then(focus),
                        ) { pick(file) }
                    }
                }
            }
            if (ok.cut) {
                item(key = "cut") { Message(L.tracksBrowseCut(SubtitleBrowser.MAX_SHOWN.toString())) }
            }
        }
    }
    FocusLanding(state, rows.indexOfFirst { it.key == targetKey }, rowFocus, closeFocus, key = Pair(dir, ok))
}

/**
 * Scrolls to the line the remote lands on and focuses it once it is composed; the Close button when
 * there is no such line. Nothing on a touch screen.
 */
@Composable
private fun FocusLanding(state: LazyListState, index: Int, rowFocus: FocusRequester, closeFocus: FocusRequester, key: Any) {
    if (isTouch()) return
    LaunchedEffect(key) {
        if (index < 0) {
            val _ = runCatching { closeFocus.requestFocus() }
            return@LaunchedEffect
        }
        // One line above, so the line before it shows too; then a frame for the item to be placed.
        val _ = runCatchingInterruptible { state.scrollToItem((index - 1).coerceAtLeast(0)) }
        withFrameNanos { }
        val landed = runCatching { rowFocus.requestFocus() }.getOrDefault(false)
        if (!landed) { val _ = runCatching { closeFocus.requestFocus() } }
    }
}

private sealed interface Entry {
    val key: String

    class Dir(val folder: SubtitleBrowser.Folder) : Entry {
        override val key: String = "dir:${folder.path}"
    }

    class File(val file: SubtitleBrowser.SubFile) : Entry {
        override val key: String = "file:${file.path}"
    }
}

/** A name inside a line of another language's direction: its own first strong letter decides how it runs. */
private fun isolate(name: String): String = "⁨$name⁩"

/** A sentence in a quiet box over the lines, the way the picker says what went wrong. */
@Composable
private fun Message(text: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(Corner.Medium))
            .background(Tone.surfaceHigh)
            .padding(12.dp),
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Tone.text)
    }
}
