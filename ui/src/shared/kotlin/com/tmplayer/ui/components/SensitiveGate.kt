package com.tmplayer.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tmplayer.data.AccountSensitive
import com.tmplayer.data.Accounts
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SensitivePolicy
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.Td
import com.tmplayer.data.Thumbnails
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The one place a screen asks whether an 18+ video's picture is drawn as it is (LG7). The decision
 * is [SensitivePolicy.reveal]: unblurred only when the viewer's "Show sensitive media without blur"
 * is on AND Telegram's account allows it; otherwise it stays blurred until the viewer reveals that
 * one video, which lasts until the app restarts. Both inputs start closed, so anything not yet
 * read leaves the picture blurred.
 */
object SensitiveGate {
    private var showSetting by mutableStateOf(false)
    private var account by mutableStateOf(AccountSensitive.BLURRED)
    private val revealed = mutableStateListOf<String>()

    /** The open profile's folder: a reveal belongs to it, so another profile never inherits one. */
    private var profile by mutableStateOf<String?>(null)

    /**
     * Keeps the inputs current for the life of the app: the open profile's blur setting (the stores
     * show each profile its own), Telegram's own option, and which profile is open. A switch
     * forgets every reveal and closes the setting until the new profile's answer arrives.
     */
    suspend fun follow(settings: SettingsStore) = follow(settings.showSensitive, Td.accountSensitive, Accounts.activeFolder)

    internal suspend fun follow(shows: Flow<Boolean>, accounts: Flow<AccountSensitive>, folders: Flow<String?>) = coroutineScope {
        launch {
            folders.collect { folder ->
                if (folder != profile) {
                    profile = folder
                    revealed.clear()
                    showSetting = false
                }
            }
        }
        combine(shows, accounts) { show, option -> show to option }
            .collect { (show, option) ->
                showSetting = show
                account = option
            }
    }

    private fun key(item: MediaItem) = "${profile.orEmpty()}|${item.id}"

    /** Whether [item]'s picture must be drawn blurred right now. Reads snapshot state, so a screen redraws on a reveal. */
    fun hidden(item: MediaItem): Boolean =
        !SensitivePolicy.reveal(item, showSetting, account) && key(item) !in revealed

    /** True when Telegram's account settings decide 18+ for this viewer, so the app's own switch has nothing to say (the setting row is then shown disabled). */
    val accountLocked: Boolean get() = SensitivePolicy.controlledByAccount(account)

    /** Shows [item]'s picture until the app restarts. */
    fun reveal(item: MediaItem) {
        if (key(item) !in revealed) revealed.add(key(item))
    }

    /**
     * What a card's press does: the first press on a blurred video reveals it and leaves focus on
     * the card; the next one (or the first, on a video that is not hidden) is [open].
     */
    fun openOrReveal(item: MediaItem, open: () -> Unit) {
        if (hidden(item)) reveal(item) else open()
    }

    /** Back to nothing revealed and the setting closed, for a test. */
    fun reset() {
        showSetting = false
        account = AccountSensitive.BLURRED
        profile = null
        revealed.clear()
    }

    /** Test seam: the inputs [follow] would have read. */
    fun set(show: Boolean, account: AccountSensitive) {
        showSetting = show
        this.account = account
    }
}

/**
 * [content] for a video drawn as it is; for an 18+ video that is still hidden, the [SensitiveCover]
 * in its place, so the sharp picture is neither composed nor fetched. The caller sizes the box it
 * sits in; the cover fills it.
 */
@Composable
fun SensitiveShield(item: MediaItem, modifier: Modifier = Modifier.fillMaxSize(), content: @Composable () -> Unit) {
    if (SensitiveGate.hidden(item)) SensitiveCover(item.miniThumbnail, modifier) else content()
}

/**
 * What an 18+ video's picture is until it is revealed: Telegram's own ~40 pixel minithumbnail
 * scaled up (already a blur, blurred further where the platform draws one), darkened, with the
 * "18+" label and where there is room the hint. Never the full thumbnail. Without a minithumbnail
 * it is the plain surface, so a missing preview shows no picture at all.
 */
@Composable
fun SensitiveCover(miniThumbnail: ByteArray?, modifier: Modifier = Modifier.fillMaxSize()) {
    val s = LocalStrings.current
    var mini by remember(miniThumbnail) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(miniThumbnail) {
        mini = miniThumbnail?.takeIf { it.isNotEmpty() }?.let { withContext(Dispatchers.Default) { Thumbnails.mini(it) } }
    }
    val real = remember { platformBlurDraws() }
    BoxWithConstraints(
        modifier.background(Tone.surface).clipToBounds().semantics { contentDescription = s.settingsSensitiveLabel },
        contentAlignment = Alignment.Center,
    ) {
        mini?.let {
            Image(
                bitmap = it,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Low,
                modifier = Modifier.fillMaxSize().then(if (real) Modifier.blur(COVER_BLUR) else Modifier),
            )
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (mini == null) 0f else 0.35f)))
        val roomForHint = maxWidth >= HINT_MIN_WIDTH && maxHeight >= HINT_MIN_HEIGHT
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SensitiveChip()
            if (roomForHint) {
                Text(
                    if (isTouch()) s.settingsSensitiveTap else s.settingsSensitivePressOk,
                    color = Color.White,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
        }
    }
}

/** The "18+" label. */
@Composable
fun SensitiveChip(modifier: Modifier = Modifier) {
    Text(
        LocalStrings.current.settingsSensitiveLabel,
        color = Color.White,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        modifier = modifier.background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

/** The chip over a hidden backdrop; a finger or a click on it reveals the video, a remote reaches the reveal from the card. */
@Composable
fun SensitiveBackdropChip(item: MediaItem, modifier: Modifier = Modifier) {
    SensitiveChip(if (isTouch()) modifier.clickable { SensitiveGate.reveal(item) } else modifier)
}

private val COVER_BLUR = 14.dp
private val HINT_MIN_WIDTH = 110.dp
private val HINT_MIN_HEIGHT = 80.dp
