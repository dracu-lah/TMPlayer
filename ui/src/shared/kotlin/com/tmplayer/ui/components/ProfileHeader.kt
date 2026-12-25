package com.tmplayer.ui.components

import com.tmplayer.data.Effects
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Account
import com.tmplayer.data.Accounts
import com.tmplayer.data.Td
import com.tmplayer.data.Thumbnails
import com.tmplayer.ui.lock.ProfileAvatar
import com.tmplayer.ui.theme.Avatar
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.rememberMotionAllowed
import kotlinx.coroutines.flow.collectLatest

/** One profile's face for the Switch profile pill: its name (for the initial) and its kept photo file, or null. */
data class ProfileFace(val name: String, val photo: String?)

/**
 * The signed in account at the top of Settings on a phone or tablet (UR-13): TDLib's big photo
 * ([Avatar.Hero], drawn at its own pixel size so it is sharp), the name under it, then
 * "phone * @username" muted. The username wraps to its own line, without the bullet, when both do
 * not fit one line. With two or more profiles ([faces]) a tonal Switch profile pill follows
 * (docs/agents/multi-account.md: with one profile nothing is added). [compactHeight] (a phone on
 * its side) lays the same words out as one row, the pill at the end.
 */
@Composable
fun ProfileHeader(
    account: Account,
    switchLabel: String,
    faces: List<ProfileFace>,
    onSwitch: () -> Unit,
    modifier: Modifier = Modifier,
    compactHeight: Boolean = false,
) {
    val description = AccountLines.description(account)
    val pill = faces.size >= 2
    if (compactHeight) {
        Row(
            modifier.fillMaxWidth().padding(horizontal = SIDE, vertical = 8.dp).widthIn(max = COLUMN_MAX),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = description },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                HeroPhoto(account, ROW_PHOTO)
                Column(Modifier.weight(1f)) {
                    HeaderName(account.name, TextAlign.Start)
                    Spacer(Modifier.size(2.dp))
                    AccountLine(account, TextAlign.Start)
                }
            }
            if (pill) SwitchPill(switchLabel, faces, onSwitch)
        }
        return
    }
    Column(
        modifier.fillMaxWidth().widthIn(max = COLUMN_MAX).padding(horizontal = SIDE).padding(bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = description },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HeroPhoto(account, Avatar.Hero)
            Spacer(Modifier.size(12.dp))
            HeaderName(account.name, TextAlign.Center)
            Spacer(Modifier.size(2.dp))
            AccountLine(account, TextAlign.Center)
        }
        if (pill) {
            Spacer(Modifier.size(14.dp))
            SwitchPill(switchLabel, faces, onSwitch)
        }
    }
}

/**
 * The account as one compact row on a television's Account page and the desktop's Account section
 * (D19): a 64 dp picture ([Avatar.Card], the small photo), the name and the number and username
 * line. Not pressable: a header, not one more row.
 */
@Composable
fun CompactAccountRow(account: Account, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().heightIn(min = Avatar.Card).semantics(mergeDescendants = true) {
            contentDescription = AccountLines.description(account)
        },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        MediaArt(
            miniThumbnail = account.miniThumbnail,
            thumbnailFileId = account.photoFileId,
            modifier = Modifier.size(Avatar.Card).clip(CircleShape),
            fallback = { ProfileAvatar(account.name, null, Avatar.Card) },
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                account.name,
                style = MaterialTheme.typography.titleMedium,
                color = Tone.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            AccountLine(account, TextAlign.Start)
        }
    }
}

/** The words of the header, kept apart from the drawing so they are tested without a screen. */
object AccountLines {
    private const val LTR_ISOLATE = '⁦'
    private const val POP_ISOLATE = '⁩'

    /** The number as "+digits" for [com.tmplayer.data.PhoneFormat.formatInternational]; empty with no number (Telegram hides it). */
    fun raw(account: Account): String {
        val digits = account.phoneNumber.filter { it.isDigit() }
        return if (digits.isEmpty()) "" else "+$digits"
    }

    /** [formatted] ("+44 7700 900123", or [raw] when no dial code is known) in an isolate, so a right to left interface never moves the plus; empty with no number. */
    fun phone(formatted: String): String = if (formatted.isEmpty()) "" else "$LTR_ISOLATE$formatted$POP_ISOLATE"

    /** "@asha" in an isolate (an Arabic interface otherwise draws "name@"); empty with no username. */
    fun username(account: Account): String =
        if (account.username.isBlank()) "" else "$LTR_ISOLATE@${account.username}$POP_ISOLATE"

    /** What a screen reader says for the header: name, number, username, whichever exist. */
    fun description(account: Account): String =
        listOf(account.name, raw(account), account.username.takeIf { it.isNotBlank() }?.let { "@$it" })
            .filter { !it.isNullOrBlank() }
            .joinToString(", ")
}

@Composable
private fun HeaderName(name: String, align: TextAlign) {
    Text(
        name,
        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
        color = Tone.text,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = align,
        modifier = Modifier.fillMaxWidth().semantics { hideFromAccessibility() },
    )
}

/** The number laid out as sign in does ([com.tmplayer.data.PhoneFormat.formatInternational], Telegram's country list and layout); "+digits" until those are known. */
@Composable
private fun rememberPhoneText(account: Account): String {
    val raw = AccountLines.raw(account)
    if (raw.isEmpty()) return ""
    val countries = com.tmplayer.ui.auth.rememberSignInCountries()
    val (_, pattern) = com.tmplayer.ui.auth.rememberInternational(raw, countries)
    return com.tmplayer.data.PhoneFormat.formatInternational(raw, countries, pattern)
}

/**
 * "phone * @username" on one line; the username alone on the next, no bullet, when the pair would
 * not fit the width. Either alone is that one. Nothing when both are empty.
 */
@Composable
private fun AccountLine(account: Account, align: TextAlign) {
    val phone = AccountLines.phone(rememberPhoneText(account))
    val user = AccountLines.username(account)
    if (phone.isEmpty() && user.isEmpty()) return
    val style = MaterialTheme.typography.bodyMedium
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val both = if (phone.isNotEmpty() && user.isNotEmpty()) "$phone$SEPARATOR$user" else phone + user
        val density = LocalDensity.current
        val oneLine = remember(both, maxWidth, density.fontScale, style) { fits(measurer, both, style, constraints.maxWidth) }
        if (oneLine || phone.isEmpty() || user.isEmpty()) {
            Text(both, style = style, color = Tone.muted, textAlign = align, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().semantics { hideFromAccessibility() })
        } else {
            Column(Modifier.fillMaxWidth()) {
                Text(phone, style = style, color = Tone.muted, textAlign = align, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().semantics { hideFromAccessibility() })
                Text(user, style = style, color = Tone.muted, textAlign = align, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().semantics { hideFromAccessibility() })
            }
        }
    }
}

private const val SEPARATOR = " • "

private fun fits(measurer: TextMeasurer, text: String, style: TextStyle, maxWidth: Int): Boolean =
    !measurer.measure(text, style, softWrap = false, maxLines = 1, constraints = Constraints(maxWidth = maxWidth)).didOverflowWidth

/**
 * TDLib's big profile photo at [size], decoded at exactly the drawn pixels. Under it, in the same
 * fixed frame (no layout jump), the blurred minithumbnail and then the small photo once cached
 * ([MediaArt]); the initial on the name's colour only when the account has no photo at all. The
 * big photo fades in over 200 ms when ready. A failed fetch while online is tried twice more with
 * a growing wait ([HeroRetry]), the small photo staying up meanwhile. Re-keyed on the active
 * profile (HX88), so a switch while Settings is open never shows the last one's picture.
 */
@Composable
private fun HeroPhoto(account: Account, size: Dp) {
    val px = with(LocalDensity.current) { size.roundToPx() }.coerceAtLeast(1)
    val id = account.bigPhotoFileId
    val profile = Accounts.stamp
    var photo by remember(id, px, profile) { mutableStateOf<ImageBitmap?>(Thumbnails.peekProfileBig(id, px)) }
    LaunchedEffect(id, px, profile) {
        if (id <= 0 || photo != null) return@LaunchedEffect
        photo = HeroRetry.run(online = { Td.connected.value }) { Thumbnails.profileBig(id, px) }
        if (photo != null) return@LaunchedEffect
        // Offline at first: asked again when the line comes back.
        Td.connected.collectLatest { connected ->
            if (connected && photo == null) photo = Thumbnails.profileBig(id, px)
        }
    }
    val motion = rememberMotionAllowed()
    val shown = photo
    val alpha by animateFloatAsState(
        targetValue = if (shown != null) 1f else 0f,
        animationSpec = Motion.enter(Motion.Role.FadeLarge, if (motion) Effects.Full else Effects.Off),
        label = "heroPhoto",
    )
    val hasPhoto = id > 0 || account.photoFileId > 0 || account.miniThumbnail?.isNotEmpty() == true
    val initials: @Composable () -> Unit = {
        // The letter is sized in dp, so a larger font never pushes it past the disc.
        ProfileAvatar(account.name, null, size, letterSize = with(LocalDensity.current) { (size * LETTER_SHARE).toSp() })
    }
    Box(Modifier.size(size).testTag(PHOTO_TAG).clip(CircleShape)) {
        if (hasPhoto) {
            MediaArt(
                miniThumbnail = account.miniThumbnail,
                thumbnailFileId = account.photoFileId,
                modifier = Modifier.size(size),
                fallback = initials,
            )
        } else {
            initials()
        }
        if (shown != null) {
            Image(shown, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size).alpha(alpha))
        }
    }
}

/** The big photo's fetch with its retries: kept apart from the screen so the policy is tested without one. */
object HeroRetry {
    /** Tries after the first one. */
    const val RETRIES = 2

    /** The wait before retry n (1 based): 2 s, then 4 s. */
    fun backoffMs(retry: Int): Long = 2_000L * retry

    /**
     * [block] once, and again up to [RETRIES] times with [backoffMs] while it gives null and the
     * line is [online]; offline it stops at once (the caller waits for the line). Null when all fail.
     */
    suspend fun <T : Any> run(
        online: () -> Boolean,
        wait: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
        block: suspend () -> T?,
    ): T? {
        for (attempt in 0..RETRIES) {
            block()?.let { return it }
            if (!online() || attempt == RETRIES) return null
            wait(backoffMs(attempt + 1))
        }
        return null
    }
}

/** The tonal "Switch profile" pill: two 24 dp faces ringed in the pill colour and overlapping by 6 dp, the label, a chevron. */
@Composable
private fun SwitchPill(label: String, faces: List<ProfileFace>, onClick: () -> Unit) {
    val container = MaterialTheme.colorScheme.secondaryContainer
    val source = remember { MutableInteractionSource() }
    Row(
        Modifier
            .pressScale(source, Micro.PillPressScale)
            .heightIn(min = 40.dp)
            .clip(CircleShape)
            .background(container)
            .clickable(interactionSource = source, indication = androidx.compose.material3.ripple(), role = Role.Button, onClick = onClick)
            .padding(start = 10.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
            faces.take(2).forEach { face ->
                Box(Modifier.size(28.dp).clip(CircleShape).background(container).padding(2.dp)) {
                    ProfileAvatar(face.name, face.photo, 24.dp, letterSize = with(LocalDensity.current) { 12.dp.toSp() })
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(4.dp))
        Icon(com.tmplayer.ui.icons.TmIcons.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(18.dp))
    }
}

/** Inside the list's own 16 dp margin: 32 dp from the screen edge, like the section headers. */
private val SIDE = 16.dp
private val COLUMN_MAX = 600.dp
private val ROW_PHOTO = 72.dp
/** The test tag of the header's picture. */
const val PHOTO_TAG = "profile-header-photo"
private const val LETTER_SHARE = 0.4f
