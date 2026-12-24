package com.tmplayer.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tmplayer.data.FolderGlyph
import com.tmplayer.data.FolderHue
import com.tmplayer.data.FolderMark
import com.tmplayer.data.FolderMarkChoice
import com.tmplayer.i18n.Messages
import com.tmplayer.ui.components.FolderMarkArt
import com.tmplayer.ui.components.escapeCloses
import com.tmplayer.ui.components.pressScale
import com.tmplayer.ui.components.tile
import com.tmplayer.ui.components.vector
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.Floating
import com.tmplayer.ui.theme.FloatingTone
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import com.tmplayer.ui.theme.floatingBorder

/** What a screen reader calls [glyph]. */
fun folderGlyphName(glyph: FolderGlyph, s: Messages): String = when (glyph) {
    FolderGlyph.FOLDER -> s.foldersIconFolder
    FolderGlyph.VIDEO -> s.foldersIconVideo
    FolderGlyph.CLAPPER -> s.foldersIconClapper
    FolderGlyph.REEL -> s.foldersIconReel
    FolderGlyph.TV -> s.foldersIconTv
    FolderGlyph.MUSIC -> s.foldersIconMusic
    FolderGlyph.NEWS -> s.foldersIconNews
    FolderGlyph.PHONE -> s.foldersIconPhone
    FolderGlyph.WORK -> s.foldersIconWork
    FolderGlyph.STUDY -> s.foldersIconStudy
    FolderGlyph.BOOK -> s.foldersIconBook
    FolderGlyph.CODE -> s.foldersIconCode
    FolderGlyph.MONEY -> s.foldersIconMoney
    FolderGlyph.GROUP -> s.foldersIconGroup
    FolderGlyph.KIDS -> s.foldersIconKids
    FolderGlyph.HOME -> s.foldersIconHome
    FolderGlyph.HEART -> s.foldersIconHeart
    FolderGlyph.STAR -> s.foldersIconStar
    FolderGlyph.SPORT -> s.foldersIconSport
    FolderGlyph.GAME -> s.foldersIconGame
    FolderGlyph.TRAVEL -> s.foldersIconTravel
    FolderGlyph.FOOD -> s.foldersIconFood
    FolderGlyph.NATURE -> s.foldersIconNature
    FolderGlyph.ART -> s.foldersIconArt
    // Never in the grid.
    else -> s.foldersIconFolder
}

fun folderHueName(hue: FolderHue, s: Messages): String = when (hue) {
    FolderHue.RED -> s.accentRed
    FolderHue.ORANGE -> s.accentOrange
    FolderHue.VIOLET -> s.accentViolet
    FolderHue.GREEN -> s.foldersColorGreen
    FolderHue.CYAN -> s.foldersColorCyan
    FolderHue.BLUE -> s.foldersColorBlue
    FolderHue.PINK -> s.accentPink
    FolderHue.SLATE -> s.foldersColorSlate
}

private val CELL = 48.dp
private val GAP = 8.dp
private val PREVIEW = 128.dp

/** From this much room the preview stands beside an 8 across grid; under it, 6 across, over it. */
private val WIDE_FROM = 560.dp

/**
 * Change icon: 24 glyphs and 8 colours, Automatic and Done. A pick is saved at once and the
 * preview follows. Arrows go cell by cell and stop at the edges; the remote starts on the glyph in
 * use. [mark] is what the folder wears now, [onChoose] saves; a null half is left as it was.
 */
@Composable
fun FolderIconDialog(
    title: String,
    mark: FolderMark,
    onGlyph: (FolderGlyph) -> Unit,
    onHue: (FolderHue) -> Unit,
    onAutomatic: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = Floating.DialogShape,
            color = FloatingTone.dialog,
            border = floatingBorder(),
            modifier = modifier.padding(16.dp).widthIn(max = 640.dp).escapeCloses(onDismiss),
        ) {
            FolderIconPicker(title, mark, onGlyph, onHue, onAutomatic, onDismiss)
        }
    }
}

/** [FolderIconDialog]'s inside, apart so a picture or a key test can stand it on a page. */
@Composable
fun FolderIconPicker(
    title: String,
    mark: FolderMark,
    onGlyph: (FolderGlyph) -> Unit,
    onHue: (FolderHue) -> Unit,
    onAutomatic: () -> Unit,
    onDone: () -> Unit,
) {
    val s = LocalStrings.current
    BoxWithConstraints(Modifier.padding(24.dp)) {
        val wide = maxWidth >= WIDE_FROM
        val across = if (wide) 8 else 6
        val colourAcross = if (wide) 8 else 4
        val glyphs = remember(across) { FolderGlyph.entries.take(FolderGlyph.PICKABLE).chunked(across) }
        val hues = remember(colourAcross) { FolderHue.entries.chunked(colourAcross) }
        // One requester a cell, row by row: glyphs, colours, then Automatic and Done.
        val focus = remember(across) {
            (glyphs.map { it.size } + hues.map { it.size } + 2).map { size -> List(size) { FocusRequester() } }
        }
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        fun walk(row: Int, column: Int): Modifier = Modifier.focusRequester(focus[row][column]).focusProperties {
            val before = focus[row].getOrNull(column - 1) ?: FocusRequester.Cancel
            val after = focus[row].getOrNull(column + 1) ?: FocusRequester.Cancel
            left = if (rtl) after else before
            right = if (rtl) before else after
            up = focus.getOrNull(row - 1)?.let { it[minOf(column, it.lastIndex)] } ?: FocusRequester.Cancel
            // Into the buttons' row from a colour: Automatic, whatever the column.
            down = focus.getOrNull(row + 1)?.let { it[if (row + 1 == focus.lastIndex) 0 else minOf(column, it.lastIndex)] } ?: FocusRequester.Cancel
        }
        val inUse = mark.glyph.ordinal.takeIf { mark.emoji == null && it < FolderGlyph.PICKABLE }
        LaunchedEffect(Unit) {
            val at = inUse ?: 0
            val _ = runCatching { focus[at / across][at % across].requestFocus() }
        }

        val preview: @Composable () -> Unit = {
            FolderMarkArt(mark, PREVIEW, HomeTileShape, lit = { 1f })
        }
        val grid: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(GAP)) {
                glyphs.forEachIndexed { row, line ->
                    Row(horizontalArrangement = Arrangement.spacedBy(GAP)) {
                        line.forEachIndexed { column, glyph ->
                            val chosen = mark.emoji == null && mark.glyph == glyph
                            val name = folderGlyphName(glyph, s)
                            Cell(walk(row, column), name, chosen, { onGlyph(glyph) }) { focused ->
                                val fill = when {
                                    focused -> Tone.focusFill
                                    chosen -> mark.hue.tile.fill
                                    else -> Color.Transparent
                                }
                                val ink = when {
                                    focused && chosen -> mark.hue.tile.fill
                                    focused -> Tone.onFocusFill
                                    chosen -> Color.White
                                    else -> Tone.text
                                }
                                Box(Modifier.size(CELL).background(fill), contentAlignment = Alignment.Center) {
                                    Icon(glyph.vector, contentDescription = null, tint = ink, modifier = Modifier.size(26.dp))
                                }
                            }
                        }
                    }
                }
                hues.forEachIndexed { row, line ->
                    Row(horizontalArrangement = Arrangement.spacedBy(GAP)) {
                        line.forEachIndexed { column, hue ->
                            val chosen = mark.hue == hue
                            Cell(walk(glyphs.size + row, column), folderHueName(hue, s), chosen, { onHue(hue) }) { focused ->
                                Box(
                                    Modifier.size(CELL).background(if (focused) Tone.focusFill else Color.Transparent),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        Modifier.size(36.dp).then(if (chosen) Modifier.border(2.dp, if (focused) Tone.onFocusFill else Tone.text, CircleShape) else Modifier),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Box(Modifier.size(26.dp).clip(CircleShape).background(hue.tile.fill))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        val buttons = focus.size - 1
        Column(
            Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                color = Tone.text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    preview()
                    grid()
                }
            } else {
                preview()
                grid()
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HeroPill(s.foldersIconAutomatic, onAutomatic, walk(buttons, 0), icon = null, calm = true)
                HeroPill(s.commonDone, onDone, walk(buttons, 1), icon = null, calm = true)
            }
        }
    }
}

/** One choice of the grid, a [CELL] square that says [name] and whether it is the one in use. */
@Composable
private fun Cell(modifier: Modifier, name: String, chosen: Boolean, onClick: () -> Unit, content: @Composable (focused: Boolean) -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    Box(
        modifier
            .pressScale(interactions)
            .clip(RoundedCornerShape(12.dp))
            .semantics {
                contentDescription = name
                selected = chosen
            }
            .clickable(interactionSource = interactions, indication = null, role = Role.RadioButton, onClick = onClick),
    ) {
        content(focused)
    }
}
