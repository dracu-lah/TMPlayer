package com.tmplayer.desktop.ui

import kotlinx.coroutines.flow.first
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import com.tmplayer.data.UiScale
import com.tmplayer.ui.theme.LocalScreenDensity
import com.tmplayer.desktop.DesktopLayout
import androidx.compose.ui.input.key.type
import kotlin.math.roundToInt

/**
 * What the command line asks of this run: `--tv` (the TV layout, in full screen, for a media PC's
 * autostart or a Plasma Bigscreen launcher), `--desktop` (the desktop layout whatever Settings
 * says), `--fullscreen` and `--windowed`. Unknown arguments are left alone: a second launch hands
 * its arguments over (tmplayer: links, `--minimized`).
 */
data class LaunchOptions(
    /** The layout for this run, over the setting until the viewer picks one; null keeps the setting. */
    val layout: DesktopLayout? = null,
    /** Full screen at the start; null leaves it to Settings' "Start in full screen". */
    val fullscreen: Boolean? = null,
    /** `--go=downloads`, `--go=search` or `--go=resume`: where the Linux launcher's actions open (WP-52); null for none. */
    val go: LaunchGo.Place? = null,
) {
    companion object {
        fun parse(args: List<String>): LaunchOptions {
            var layout: DesktopLayout? = null
            var fullscreen: Boolean? = null
            var go: LaunchGo.Place? = null
            for (raw in args) {
                LaunchGo.Place.from(raw)?.let { go = it }
                when (raw.trim().lowercase()) {
                    "--tv", "--big-screen", "--layout=tv" -> {
                        layout = DesktopLayout.Tv
                        if (fullscreen == null) fullscreen = true
                    }
                    "--desktop", "--layout=desktop" -> layout = DesktopLayout.Desktop
                    "--layout=auto" -> layout = DesktopLayout.Desktop
                    "--fullscreen", "--full-screen" -> fullscreen = true
                    "--windowed" -> fullscreen = false
                }
            }
            return LaunchOptions(layout, fullscreen, go)
        }
    }
}

/**
 * Whether the window is in the big-screen mode: the TV's top bar, the larger scale, the arrows
 * moving focus everywhere and the pointer hidden while it rests. One per process, read by the
 * shell, the grids and the player; the window sets [layout] from Settings and [override] from the
 * command line.
 */
object BigScreen {
    /** The Layout setting, as `desktop.properties` holds it. */
    var layout by mutableStateOf(DesktopLayout.Desktop)

    /** `--tv` or `--desktop` for this run, until the viewer picks a layout in Settings. */
    var override by mutableStateOf<DesktopLayout?>(null)

    /** The layout in effect. */
    val effective: DesktopLayout get() = override ?: layout

    val on: Boolean get() = effective == DesktopLayout.Tv
}

/**
 * The interface scale in the big-screen mode, for a sofa's distance: the window is made to hold
 * [ROOM_WIDTH] by [ROOM_HEIGHT] dp at the Default interface size, the viewer's Interface size
 * multiplying that, but never less than the [MIN_WIDTH] by [MIN_HEIGHT] the desktop's layouts are
 * made for, and never smaller than the desktop's own. A 1920 by 1080 television at 100 per cent is
 * 1.6 at Default and 1.8 (1067 by 600) at Larger and Largest; a 4K one at 100 per cent twice that.
 *
 * Audit against the Android TV text floor (WP-04, 14 sp on a 960 by 540 dp screen, 28 px at 1080p):
 * the desktop keeps the phone type scale, whose smallest style is 11 sp, so on a 1920 by 1080
 * television at Default it draws at 11 x 1.6 = 17.6 px, about 8.8 dp of the 960 by 540 screen. That
 * is under the TV's floor, because this room is 1200 by 675 dp (a desktop's density, more text per
 * screen than a TV app). Not changed here: raising it means a big-screen type scale of its own,
 * which is a separate piece of work.
 */
object TvScale {
    const val ROOM_WIDTH = 1200f
    const val ROOM_HEIGHT = 675f
    const val MIN_WIDTH = 960f
    const val MIN_HEIGHT = 600f

    fun factor(widthDp: Float, heightDp: Float, scale: UiScale): Float {
        if (widthDp <= 0f || heightDp <= 0f) return scale.factor
        val room = minOf(widthDp / ROOM_WIDTH, heightDp / ROOM_HEIGHT) * scale.factor
        val most = minOf(widthDp / MIN_WIDTH, heightDp / MIN_HEIGHT)
        // In steps of 0.05, so a window dragged a pixel wider does not lay the whole app out again.
        return ((room.coerceAtMost(most).coerceAtLeast(1f)) * 20f).roundToInt() / 20f
    }
}

/**
 * Draws [content] at the viewer's interface size, and in the big-screen mode at [TvScale]'s size
 * for the window it fills. Always the same provider, so a change of layout or of size recomposes
 * in place rather than throwing the tree's state away.
 */
@Composable
fun ProvideInterfaceScale(
    scale: UiScale,
    bigScreen: Boolean,
    /** Desktop only: the Huge step, 1.5, which the shared [UiScale] does not have (WP-50). */
    huge: Boolean = false,
    /** The OS text size (SystemAccessibility), on top of the interface size as Android's font scale is. */
    textScale: Float = 1f,
    content: @Composable () -> Unit,
) {
    val base = LocalDensity.current
    // Linux with a fractional output scale (LinuxScale): the part of it AWT cannot apply on X11.
    val extra = com.tmplayer.desktop.os.LinuxScale.extraDensity
    val factor = if (bigScreen) {
        // Read only in the big-screen mode: a desktop window being resized recomposes nothing here.
        val window = LocalWindowInfo.current.containerSize
        TvScale.factor(window.width / (base.density * extra), window.height / (base.density * extra), scale)
    } else {
        DesktopSize.of(scale, huge).factor
    }
    val font = base.fontScale * textScale
    val scaled = remember(base.density, font, factor, extra) { Density(base.density * factor * extra, font) }
    // The start's card stays at the screen's own dp, the splash's size, whatever the interface size.
    val screen = remember(base.density, font, extra) { Density(base.density * extra, font) }
    CompositionLocalProvider(LocalDensity provides scaled, LocalScreenDensity provides screen, content = content)
}

/**
 * The interface sizes the desktop offers (WP-50): the shared [UiScale]'s four and [Huge], 1.5,
 * which only a computer needs (a television has its own scale and a phone its font setting), so it
 * lives here and core's [UiScale] is unchanged. [Huge] is a desktop choice (`huge_size` in
 * desktop.properties) on top of the stored [UiScale], which it leaves alone.
 */
enum class DesktopSize(val scale: UiScale, val factor: Float) {
    Smaller(UiScale.Smaller, UiScale.Smaller.factor),
    Default(UiScale.Default, UiScale.Default.factor),
    Larger(UiScale.Larger, UiScale.Larger.factor),
    Largest(UiScale.Largest, UiScale.Largest.factor),
    Huge(UiScale.Largest, 1.5f),
    ;

    /** The word on the segment, in the UI language. */
    val label: String get() = if (this == Huge) com.tmplayer.i18n.L.interfaceSizeHuge else scale.label

    /** The size [direction] steps away, or this one at either end. */
    fun step(direction: Int): DesktopSize = entries.getOrNull(ordinal + direction) ?: this

    companion object {
        /** The size for the stored [scale] and the Huge choice. */
        fun of(scale: UiScale, huge: Boolean): DesktopSize = if (huge) Huge else entries.first { it != Huge && it.scale == scale }
    }
}

/** Ctrl+= and Ctrl+- (Cmd on a Mac) step the interface size, Ctrl+0 puts it back to Default (WP-50). */
internal object InterfaceSize {

    /** [direction] 1 larger, -1 smaller, 0 back to Default. A step at either end changes nothing. */
    suspend fun step(settings: com.tmplayer.data.SettingsStore, prefs: com.tmplayer.desktop.DesktopPrefs, direction: Int) {
        val now = DesktopSize.of(settings.uiScale.first(), prefs.now.hugeSize)
        apply(settings, prefs, if (direction == 0) DesktopSize.Default else now.step(direction))
    }

    suspend fun apply(settings: com.tmplayer.data.SettingsStore, prefs: com.tmplayer.desktop.DesktopPrefs, size: DesktopSize) {
        prefs.update { it.copy(hugeSize = size == DesktopSize.Huge) }
        // Huge leaves the shared size as it was, so a step back down from it lands on Largest.
        if (size != DesktopSize.Huge) settings.setUiScale(size.scale)
    }
}

/**
 * The TV bar's items, for the shell to put the remote back on: Back from a page lands on the
 * page's own item, and leaving a menu opened from the picture lands on the picture.
 */
@Stable
class TvBarFocus {
    val picture = FocusRequester()
    val search = FocusRequester()
    val home = FocusRequester()
    val chats = FocusRequester()
    val downloads = FocusRequester()

    /** The Choose chats button, after the places: Back from that screen puts the remote on it. */
    val chooseChats = FocusRequester()

    /** The button opened Choose chats, so closing it returns the remote to the button. */
    var chooseChatsPressed = false

    /** Whether the remote is on the bar. */
    var focused by mutableStateOf(false)
        internal set

    /** Whether the bar is on screen (it is not over a chat, which brings its own bar). */
    var shown by mutableStateOf(false)
        internal set

    /**
     * Home's carousel runs up under the bar, its picture with it (the Android TV app's `underBar`):
     * the page then starts at the window's top instead of below the bar, and the bar is drawn over it.
     */
    var overArt by mutableStateOf(false)

    /** Home's rows have scrolled up under the bar, which then takes the page's ground behind it. */
    var scrolled by mutableStateOf(false)

    internal fun requesterFor(place: NavPlace?): FocusRequester = when (place) {
        NavPlace.Home -> home
        NavPlace.Chats -> chats
        NavPlace.Search -> search
        NavPlace.Downloads -> downloads
        null -> picture
    }
}

/**
 * The keys a remote sends beyond the arrows and Enter, as they reach the window. A Flirc, an MCE
 * receiver, a CEC adapter or LIRC mostly send keyboard keys (Esc or Backspace for Back, the media
 * keys); some send keys the JDK has no name for, which arrive with only the system's own code
 * (Windows' virtual key, X11's key code), read here.
 */
enum class RemoteKey { Back, PlayPause, Play, Pause, Stop, Next, Previous, Rewind, FastForward, Home, Menu }

object RemoteKeys {
    /** Which system a raw code came from: the same number means different keys on each. */
    enum class System { Windows, Linux, Mac }

    /**
     * The remote key for a press the JDK could not name ([VK_UNDEFINED][UNDEFINED]), from its
     * [rawCode]: Windows' virtual key codes, and X11's key codes (the kernel's plus 8), which
     * XWayland passes on unchanged. A Mac's remotes reach the system's media controls, not keys.
     */
    fun classify(keyCode: Int, rawCode: Long, system: System): RemoteKey? {
        if (keyCode != UNDEFINED) return null
        return when (system) {
            System.Windows -> WINDOWS[rawCode]
            System.Linux -> X11[rawCode]
            System.Mac -> null
        }
    }

    const val UNDEFINED = 0

    /** VK_BROWSER_BACK, VK_BROWSER_HOME, VK_MEDIA_*, VK_PLAY and VK_APPS (winuser.h). */
    private val WINDOWS = mapOf(
        0xA6L to RemoteKey.Back,
        0xACL to RemoteKey.Home,
        0xB0L to RemoteKey.Next,
        0xB1L to RemoteKey.Previous,
        0xB2L to RemoteKey.Stop,
        0xB3L to RemoteKey.PlayPause,
        0xFAL to RemoteKey.Play,
        0x5DL to RemoteKey.Menu,
    )

    /** KEY_BACK, KEY_HOMEPAGE, KEY_MENU, KEY_*SONG, KEY_STOPCD, KEY_PLAYPAUSE, KEY_PLAY and the rest, plus 8. */
    private val X11 = mapOf(
        166L to RemoteKey.Back,
        180L to RemoteKey.Home,
        147L to RemoteKey.Menu,
        171L to RemoteKey.Next,
        173L to RemoteKey.Previous,
        174L to RemoteKey.Stop,
        172L to RemoteKey.PlayPause,
        208L to RemoteKey.Play,
        215L to RemoteKey.Play,
        209L to RemoteKey.Pause,
        176L to RemoteKey.Rewind,
        216L to RemoteKey.FastForward,
    )

    /**
     * The raw code in an AWT key event's [paramString] (`rawCode=166`), the one public place the
     * JDK says it; null where it does not.
     */
    fun rawCodeIn(paramString: String): Long? {
        val at = paramString.indexOf("rawCode=")
        if (at < 0) return null
        val digits = paramString.substring(at + 8).takeWhile { it.isDigit() || it == '-' }
        return digits.toLongOrNull()
    }
}

/** How long the pointer may rest in the big-screen mode before it is hidden. */
const val CURSOR_IDLE_MS = 3_000L

/** The [RemoteKey] a key press is, for a key the JDK has no name for; null for every other key. */
fun remoteKeyOf(event: androidx.compose.ui.input.key.KeyEvent): RemoteKey? {
    if (event.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return null
    val native = event.nativeKeyEvent as? java.awt.event.KeyEvent ?: return null
    if (native.keyCode != RemoteKeys.UNDEFINED) return null
    val raw = RemoteKeys.rawCodeIn(native.paramString()) ?: return null
    val system = when {
        com.tmplayer.desktop.os.OsInfo.isWindows -> RemoteKeys.System.Windows
        com.tmplayer.desktop.os.OsInfo.isMac -> RemoteKeys.System.Mac
        else -> RemoteKeys.System.Linux
    }
    return RemoteKeys.classify(native.keyCode, raw, system)
}

/**
 * In the big-screen mode, a list or grid that remembers the item the remote was on, so coming
 * back into it (Down from the bar, the end of a video) lands there rather than on its first item.
 * Each list the page nests needs it: Compose remembers one level of focus per list.
 */
fun Modifier.remembersRemoteItem(): Modifier = if (BigScreen.on) then(Modifier.focusRestorer()) else this
