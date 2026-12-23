package com.tmplayer.ui.about

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DeviceForm
import com.tmplayer.ui.components.ClayArt
import com.tmplayer.ui.components.ClayMotion
import com.tmplayer.ui.components.deviceForm
import com.tmplayer.ui.components.pressScale
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.FloatingTone
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import com.tmplayer.ui.theme.floatingSurface
import com.tmplayer.ui.theme.focusRing

/**
 * The slim entry point to the sponsor sheet: Home under Continue watching, a finished download,
 * an update (places 2, 6, 8). The picture (or the heart), one or two lines of [text]
 * (`support.place_card`, `place_download`, `place_update`), "Sponsor", and an X ([onDismiss]) the
 * host counts as Remind me. [onDismiss] null draws no X.
 *
 * The card body is one button that opens the sheet ([onOpen]); the X is a second, so the remote
 * has two stops: the card, then Right to the X. Under focus the card takes the focus fill, as
 * every row does; a press sinks it.
 *
 * [quiet] is the one line form for the Downloads empty state and the top of Chats (place 7): no
 * fill, no picture, no X, the words muted and "Sponsor" in the accent.
 */
@Composable
fun SponsorCard(
    text: String,
    onOpen: () -> Unit,
    onDismiss: (() -> Unit)?,
    modifier: Modifier = Modifier,
    art: Painter? = null,
    quiet: Boolean = false,
    form: DeviceForm = deviceForm(),
) {
    val s = LocalStrings.current
    val tv = form == DeviceForm.Tv
    // At the largest fonts the picture steps aside and the words get the lines they need: never cut.
    val big = LocalDensity.current.fontScale >= 1.5f
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val shape = RoundedCornerShape(if (quiet) Corner.Medium else Corner.Large)
    val fill = when {
        focused -> Tone.focusFill
        quiet -> Color.Transparent
        else -> Tone.accent.copy(alpha = 0.10f)
    }
    val ink = if (focused) Tone.onFocusFill else Tone.text
    val soft = if (focused) Tone.onFocusFill else Tone.muted
    val action = if (focused) Tone.onFocusFill else Tone.accent
    Row(
        modifier.fillMaxWidth().testTag(SponsorTags.CARD),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = if (quiet) 48.dp else if (tv) 72.dp else 64.dp)
                .pressScale(interactions)
                .clip(shape)
                .background(fill)
                .focusRing(focused, shape, rest = fill)
                .hoverable(interactions)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onOpen)
                .semantics(mergeDescendants = true) { contentDescription = "$text ${s.supportSponsorButton}" }
                .padding(horizontal = if (quiet) 12.dp else 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!quiet && !big) {
                ClayArt(art, size = 44.dp, motion = ClayMotion.Still) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(Tone.accent.copy(alpha = if (focused) 0f else 0.18f)), contentAlignment = Alignment.Center) {
                        Icon(TmIcons.Favorite, contentDescription = null, tint = if (focused) Tone.onFocusFill else Tone.accent, modifier = Modifier.size(22.dp))
                    }
                }
            }
            val words: @Composable (Modifier) -> Unit = { m ->
                Text(
                    text,
                    // Whole in at most two lines, wrapped in balance so no word is left alone on the second.
                    style = (if (quiet) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge).copy(lineBreak = LineBreak.Heading),
                    color = if (quiet) soft else ink,
                    modifier = m,
                )
            }
            val sponsor: @Composable (Modifier) -> Unit = { m ->
                Text(s.supportSponsorButton, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = action, modifier = m)
            }
            if (big) {
                // At the largest fonts the action goes under the words, so nothing is cut.
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    words(Modifier)
                    sponsor(Modifier.align(Alignment.End))
                }
            } else {
                words(Modifier.weight(1f))
                sponsor(Modifier)
            }
        }
        if (!quiet && onDismiss != null) DismissX(s.supportSheetClose, onDismiss, tv)
    }
}

/** The card's X: its own focus stop, 48 dp (56 on a TV), the ring every unfilled control takes. */
@Composable
private fun DismissX(label: String, onClick: () -> Unit, tv: Boolean) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    val size = if (tv) 56.dp else 48.dp
    Box(
        Modifier
            .size(size)
            .pressScale(interactions)
            .clip(CircleShape)
            .background(if (focused) Tone.focusFill else Color.Transparent)
            .hoverable(interactions)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(TmIcons.Close, contentDescription = null, tint = if (focused) Tone.onFocusFill else Tone.muted, modifier = Modifier.size(20.dp))
    }
}

/**
 * The player's small card at the end of a video or while the viewer paused it (place 5), beside
 * the end-of-video cards and never over a playing video (the host decides when). "Enjoyed that
 * video? Keep TMPlayer going." with Sponsor ([onOpen]) and, on a touch screen, Maybe later
 * ([onDismiss], counted as Remind me).
 *
 * It never takes the remote's focus by itself: the transport keeps it, and the viewer reaches the
 * card by moving to it. On a television Back puts it away (the host routes Back to [onDismiss]),
 * so it has no second button there, as the next-up card has none.
 */
@Composable
fun SponsorEndCard(
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    art: Painter? = null,
    form: DeviceForm = deviceForm(),
) {
    val s = LocalStrings.current
    val tv = form == DeviceForm.Tv
    Column(
        modifier
            .widthIn(max = if (tv) 380.dp else 300.dp)
            .floatingSurface(fill = FloatingTone.menu, shape = RoundedCornerShape(Corner.Large))
            .testTag(SponsorTags.END_CARD)
            .padding(start = 16.dp, top = 14.dp, end = 12.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // Still in the player: nothing beside a video moves for attention.
            ClayArt(art, size = 40.dp, motion = ClayMotion.Still) {
                Icon(TmIcons.Favorite, contentDescription = null, tint = Tone.accent, modifier = Modifier.size(26.dp))
            }
            Text(
                s.supportPlacePlayerEnd,
                style = (if (tv) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium).copy(lineBreak = LineBreak.Heading),
                color = Tone.text,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            if (!tv) SupportButton(s.supportMaybeLater, onDismiss, quiet = true)
            SupportButton(s.supportSponsorButton, onOpen, primary = true, icon = TmIcons.Favorite)
        }
    }
}
