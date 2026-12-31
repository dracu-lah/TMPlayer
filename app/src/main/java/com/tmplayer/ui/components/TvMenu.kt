package com.tmplayer.ui.components

import com.tmplayer.ui.theme.rememberMotion
import com.tmplayer.ui.theme.focusRingOnTv
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.semantics.Role
import com.tmplayer.ui.theme.Motion
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon as M3Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme as M3MaterialTheme
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.Danger
import com.tmplayer.ui.theme.FloatingTone
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.Tv
import com.tmplayer.ui.theme.floatingSurface

/** One line of a [TvMenu]. [detail] says what the action will do when the label cannot. */
data class MenuAction(
    val label: String,
    val icon: ImageVector,
    val detail: String? = null,
    val destructive: Boolean = false,
    /** Lines with the same number share a card ([menuPlaces]); 0 where a menu is one card. */
    val group: Int = 0,
    val onSelect: () -> Unit,
)

/**
 * Where each line of a menu sits in its cards: by [MenuAction.group], and a destructive line is a
 * card of its own, so Remove is never a neighbour of anything.
 */
internal fun menuPlaces(actions: List<MenuAction>): List<GroupPlace> =
    groupPlaces(actions.mapIndexed { index, action -> if (action.destructive) -1 - index else action.group })

/**
 * The list of things that can be done to whatever the viewer was standing on.
 *
 * A television remote has no second button, so every action beyond "open it" lives behind a hold of
 * OK, which the launcher and every other TV app already train people to try.
 *
 * The remote starts on the first line. The hold that opens it ends in a release, which the
 * window ignores ([FloatingWindow]'s ignoreRelease), so that line is not run without being chosen.
 * The heading stays put at the top and Close at the foot while a long list scrolls between them.
 *
 * It ends with Close at the bottom end ([CloseButton]), as every picker and Material dialog
 * does, which Down from the last line reaches. Close is [onClose], which is [onDismiss] unless a
 * page of a bigger menu (the player's More) uses Back to step back a page and Close to shut it.
 */
@Composable
fun TvMenu(
    title: String,
    actions: List<MenuAction>,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    onClose: (() -> Unit)? = onDismiss,
    /**
     * Replaces the heading on a television (WP-02: the account's picture, name and its buttons). It is
     * given the requester the remote starts on, which it puts on its first button; the list below
     * then starts on its first line as usual and Up from there reaches the header. Not drawn on a
     * phone, whose sheet keeps the title and the lines.
     */
    header: (@Composable (first: FocusRequester) -> Unit)? = null,
    /**
     * Menu closes the menu on a television, on its release. For a menu opened by a Menu release (the
     * account's), never for one a Menu press opened ([holdable]): that press's release would close it.
     */
    closeOnMenu: Boolean = false,
    /**
     * A line under the last action on a television (WP-104: the account menu's version, which OK
     * copies). It scrolls with the list, so Down from the last action reaches it and Up returns;
     * Down from it goes on to Close, as from any last line. Not drawn on a phone, whose sheet has
     * no such line.
     */
    footer: (@Composable () -> Unit)? = null,
) {
    val s = LocalStrings.current
    val first = remember { FocusRequester() }
    // Held on a row of the television's Home: the row can be taken off from here as well.
    // Not the offline "on this phone" row, which Home's layout cannot take off.
    val row = remember { com.tmplayer.ui.browse.HomeRowAsk.focused?.takeIf { it.key != com.tmplayer.ui.browse.ON_PHONE_KEY } }
    // Named by its row: on a video's menu a bare "Remove" would read as removing the video.
    val removeRow = row?.let { "${s.homeRowHide}: ${it.title}" }.orEmpty()
    @Suppress("NAME_SHADOWING")
    val actions = if (row == null) {
        actions
    } else {
        actions + MenuAction(removeRow, com.tmplayer.ui.icons.TmIcons.VisibilityOff, group = actions.lastOrNull()?.group ?: 0) {
            com.tmplayer.ui.browse.HomeRowAsk.remove = row
            onDismiss()
        }
    }
    val touch = isTouch()

    if (touch) {
        TouchMenuSheet(title, subtitle, actions, onDismiss)
        return
    }

    // This menu is opened by a hold, so OK is still down as it appears; without ignoreRelease
    // the release would choose the first action on the viewer's behalf.
    // The tile or row that was held, taken once: the menu comes out of it.
    val owner = remember { Origin.take() }
    FloatingWindow(onDismiss = onDismiss, ignoreRelease = true, menu = true, owner = owner) {
        val panel = min(maxWidth - Tv.SafeH * 2, MENU_MAX)

        // The phone's sheet, in the middle of the screen: the sheet's fill, edge and corner.
        Column(
            Modifier
                .width(panel)
                // Inside the overscan: a long menu (the player's More) otherwise ran from the top
                // edge of the screen to the bottom, its heading and last row lost to the crop.
                .heightIn(max = maxHeight - Tv.SafeV * 2)
                .floatingSurface(FloatingTone.sheet)
                .then(
                    if (closeOnMenu) {
                        Modifier.onPreviewKeyEvent { event ->
                            if (event.key != Key.Menu) return@onPreviewKeyEvent false
                            if (event.type == KeyEventType.KeyUp) onDismiss()
                            true
                        }
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 24.dp, vertical = 20.dp),
        ) {
            if (header != null) {
                Box(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp)) { header(first) }
            } else Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, bottom = 8.dp),
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    color = Tone.text,
                    // A video is named by its file name, and one line of that is a prefix and
                    // three dots. The panel is bounded, so three lines is where it stops.
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Tone.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // A list longer than the screen (the player's More, on a 540 dp television) scrolls
            // here, under the heading, and focus moving down brings each row into view.
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = Tv.FocusClearance),
            ) {
                val places = menuPlaces(actions)
                actions.forEachIndexed { index, action ->
                    MenuRow(
                        action = action,
                        place = places[index],
                        touch = false,
                        modifier = if (index == 0 && header == null) Modifier.focusRequester(first) else Modifier,
                    )
                }
                if (footer != null) Box(Modifier.padding(top = 8.dp)) { footer() }
            }

            // The hint and Close share the last line: Close at the end, where a Material dialog
            // keeps its way out, one Down from the last action.
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    s.tvMenuHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = Tone.muted,
                    modifier = Modifier.weight(1f).padding(start = 4.dp, end = 12.dp),
                )
                // A 48 dp target, as every TV control: the button alone is 40 dp.
                if (onClose != null) CloseButton(onClose)
            }
        }

        FocusOnOpen(first)
    }
}

/**
 * The same menu as the sheet a phone expects.
 *
 * [PhoneSheet] brings the drag handle, the working scrim, the swipe-down dismiss and the
 * bottom-of-the-screen position a thumb can actually reach, none of which has to be written here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TouchMenuSheet(
    title: String,
    subtitle: String?,
    actions: List<MenuAction>,
    onDismiss: () -> Unit,
) {
    // The handle is the one every other sheet on the phone draws, which is how a thumb already
    // knows this thing can be pulled down. A long name in landscape makes the menu taller than the
    // screen, so it scrolls, and only then keeps its scrolling to itself (see [keepScrollInSheet]):
    // a menu that fits is pulled down from anywhere.
    PhoneSheet(onDismissRequest = onDismiss) {
        val scroll = rememberScrollState()
        Column(
            Modifier
                .then(if (scroll.canScrollForward || scroll.canScrollBackward) Modifier.keepScrollInSheet() else Modifier)
                .verticalScroll(scroll)
                .padding(bottom = 24.dp),
        ) {
            // The heading is what the sheet is about rather than something that can be chosen, so
            // it sits in a section header's padding, not in a row, and it takes the scheme's text
            // colour rather than the content colour the sheet inherits. It gets as many lines as
            // it needs: a video's file name cut to one line is a row of dots that names nothing.
            Column(
                Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                M3Text(
                    title,
                    style = M3MaterialTheme.typography.titleLarge,
                    color = Tone.text,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    M3Text(
                        subtitle,
                        style = M3MaterialTheme.typography.bodyMedium,
                        color = Tone.muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            val places = menuPlaces(actions)
            actions.forEachIndexed { index, action ->
                MenuRow(action = action, place = places[index], touch = true, modifier = Modifier.padding(horizontal = 16.dp))
            }
        }
    }
}

@Composable
private fun MenuRow(action: MenuAction, place: GroupPlace, touch: Boolean, modifier: Modifier = Modifier) {
    // The television's row is a filled tile that changes colour under focus, because focus is the
    // only thing it has to say where it is. The phone's is a list item on a card shared with the
    // rows of its group.
    if (touch) {
        val destructive = action.destructive
        ListItem(
            // no-press: touch row: the ripple is the recipe
            modifier = modifier
                .groupedCard(place, color = Tone.cardOnSheet)
                .clickable(role = Role.Button, onClick = action.onSelect)
                .heightIn(min = 56.dp),
            headlineContent = {
                M3Text(action.label, maxLines = 3, overflow = TextOverflow.Ellipsis)
            },
            // Three lines: a phone's card is narrow enough that a sentence which fits on a
            // television lands here as half a sentence and three dots, at large text most of all.
            supportingContent = action.detail?.let {
                { M3Text(it, maxLines = 3, overflow = TextOverflow.Ellipsis) }
            },
            leadingContent = {
                M3Icon(action.icon, contentDescription = null, modifier = Modifier.size(24.dp))
            },
            colors = ListItemDefaults.colors(
                // The card behind is the fill; the destructive one is also told apart by its colour.
                containerColor = Color.Transparent,
                headlineColor = if (destructive) Tone.danger else Tone.text,
                leadingIconColor = if (destructive) Tone.danger else Tone.muted,
                supportingColor = if (destructive) Tone.danger else Tone.muted,
            ),
        )
        return
    }

    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val background by animateColorAsState(
        targetValue = when {
            focused && action.destructive -> Danger
            focused -> Tone.focusFill
            else -> Tone.surfaceHigh
        },
        animationSpec = Motion.enter(Motion.Role.Focus, rememberMotion()),
        label = "menuRow",
    )
    val foreground = when {
        focused -> Tone.onFocusFill
        action.destructive -> Danger
        else -> Tone.text
    }

    // The card's gap and, in high contrast, its line; the tile's own fill is drawn here, so that it
    // scales with the press. No clip: a layer for each row is slow on a weak television (HX76).
    val shape = groupedCardShape(place)
    Row(
        modifier
            .fillMaxWidth()
            .groupedCard(place, color = Color.Transparent)
            .tvPressScale(interactions)
            .background(background, shape)
            .focusRingOnTv(focused, shape)
            .clickable(
                interactionSource = interactions,
                // Nothing on a TV reacts to a press with a ripple, and the focus colour is the
                // whole feedback.
                indication = null,
                role = Role.Button,
                onClick = action.onSelect,
            )
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            action.icon,
            contentDescription = null,
            tint = foreground,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.fillMaxWidth()) {
            Text(
                action.label,
                style = MaterialTheme.typography.titleMedium,
                color = foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (action.detail != null) {
                Text(
                    action.detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (focused) Tone.onFocusFill.copy(alpha = 0.85f) else Tone.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** As wide as this menu ever gets, on any screen. */
private val MENU_MAX = 480.dp

