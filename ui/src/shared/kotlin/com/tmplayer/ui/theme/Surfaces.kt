package com.tmplayer.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme as M3
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DeviceForm
import com.tmplayer.ui.components.deviceForm

/*
 * Everything that floats above a screen (a dialog, a sheet, a menu, a card that is not part of the
 * page) and every focus edge, as one set of figures the phone's Material theme, the television's
 * tv-material screens and the desktop all read. Before these existed the television drew its own
 * panels with their own fill, scrim and border, and it looked like a different app.
 *
 * The figures are the phone's, which are Material 3's own: a dialog is surfaceContainerHigh, a
 * sheet surfaceContainerLow and a menu one step off the page ([FloatingTone.menu]), the window
 * behind any of them is dimmed by 60 per cent, and in the dark each carries a hairline in
 * [Tone.outline] ([floatingBorder]). In a phone's daylight they are flat, as Telegram's: no
 * hairline, and what floats over the page itself (the bar, a pill, a popover) lifts off it by a
 * soft [Floating.Shadow] (user, 2026-12-12: the hairlines and deep shadows looked heavy there). The
 * desktop keeps its hairline and its menu step: its pills carry no shadow to stand in for them.
 */
object Floating {
    /** The hairline every floating surface carries, on every platform. */
    val Border = 1.dp

    /**
     * How far the screen behind a dialog is dimmed: Android's and the desktop's own dialog dim, so
     * a panel the app draws itself and a stock Material dialog sit over the same shade.
     */
    const val SCRIM_ALPHA = 0.6f

    /**
     * The shadow of anything floating over the page (the phone's bar, a pill, a round button, a
     * popover): a soft lift, about Telegram's, not an elevation. Was 6 to 8 dp, which drew a grey
     * smudge round every pill on a light page.
     */
    val Shadow = 3.dp

    /** Dialogs, sheets and the television's centred menus. */
    val DialogShape: Shape = RoundedCornerShape(Corner.ExtraLarge)

    /** A sheet pinned to the bottom of a phone: rounded where it meets the screen above it. */
    val SheetShape: Shape = RoundedCornerShape(topStart = Corner.ExtraLarge, topEnd = Corner.ExtraLarge)

    /** A menu hanging off a pointer or a button: Material's own menu corner. */
    val MenuShape: Shape = RoundedCornerShape(Corner.ExtraSmall)
}

/**
 * Frosted glass: the floating chrome over a page (the phone's bar and its pills) drawn over the page
 * blurred, as Telegram's floating bar is (measured on Nekogram, 2026-12-12: about 90 per cent fill
 * over a heavy blur, so the page shows through as colour only, never as words). Drawn by
 * [com.tmplayer.ui.components.frosted].
 */
object Frost {
    /** How far the page under the glass is blurred. */
    val Blur = 20.dp

    /** How much of the surface's own fill lies over the blurred page. */
    const val FILL_ALPHA = 0.86f

    /**
     * The viewer's Frosted bar switch (Settings, Appearance), set by the app from its settings; null
     * while never touched, which is [deviceDefault].
     */
    var wanted: Boolean? by mutableStateOf(null)

    /**
     * High contrast is on, the app's own switch or the system's high contrast text, set by the app.
     * A page showing through the glass takes contrast from the words on it, so then there is none.
     * (Android has no Reduce transparency setting to follow; iOS draws no blur at all.)
     */
    var highContrast: Boolean by mutableStateOf(false)

    /**
     * Whether a blur is drawn at all: the viewer's choice, else the device's; the platform can draw
     * one (Android 12 and later, the desktop), high contrast is off, and it is not a television,
     * where a blur over a moving page costs frames a stick does not have.
     */
    val allowed: Boolean
        get() = on && supported && !highContrast && !Motion.television

    /** Where the Frosted bar switch stands: the viewer's choice, else [deviceDefault]. */
    val on: Boolean get() = wanted ?: deviceDefault

    /**
     * Whether an untouched switch may be on. The Android app turns this off: phones and tablets
     * start without the blur, since the fast displays among them are not measured yet (user,
     * 2026-12-22). The desktop keeps it.
     */
    @Volatile
    var startsOn: Boolean = true

    /** Whether this device draws the live blur smoothly; where not, turning it on asks first. */
    val canCope: Boolean get() = deviceCapable && !Motion.lowEnd

    /** What an untouched switch stands at. */
    val deviceDefault: Boolean get() = startsOn && canCope

    /**
     * Whether this phone can re-blur the page behind the bar every frame, set by the app from
     * [capableOfBlur] at start. A live blur on a 60 Hz mid-range GPU cost frames on every scroll
     * and tab switch (measured on a Poco M2 Pro, 2026-12-21), so those phones get the flat surface.
     */
    @Volatile
    var deviceCapable: Boolean = true

    /** Media Performance Class from which a phone is taken to draw the live blur smoothly. */
    const val MIN_PERFORMANCE_CLASS = 12

    /** The refresh rate (Hz) over which a display counts as a fast one. */
    const val FAST_DISPLAY_HZ = 60.5f

    /**
     * The tier rule: blur only on a phone that is not low-RAM, whose display can go faster than
     * 60 Hz, and that declares Media Performance Class 12 or more ([performanceClass] 0 is none).
     */
    fun capableOfBlur(peakRefreshHz: Float, performanceClass: Int, lowRam: Boolean): Boolean =
        !lowRam && peakRefreshHz > FAST_DISPLAY_HZ && performanceClass >= MIN_PERFORMANCE_CLASS

    /** Whether this platform can draw the blur at all: Android 12 and later, the desktop. */
    val supported: Boolean get() = blurSupported
}

/**
 * Glass over a playing video: the player's round buttons, its pills and the cards that group its
 * buttons, on the phone, the tablet, the television and the desktop (design/player-glass). The
 * same glass as the sheets and the floating bar on Home and Chats (user, 2026-12-12): their dark
 * fill ([FloatingTone.sheet], the dark scheme's surfaceContainerLow) at [Frost.FILL_ALPHA] over the
 * picture blurred by [Frost.Blur] where [Frost.allowed], edged by [floatingBorder]'s hairline. The
 * player is dark whatever the app's theme, so the dark scheme's figures, which white glyphs read on.
 *
 * The Android drawables (player_glass_fill and player_glass_edge in colors.xml) carry the same
 * figures; `PlayerGlassTest` holds them equal.
 */
object VideoGlass {
    /** The sheet's fill at the frosted surfaces' [Frost.FILL_ALPHA], over the (blurred, where allowed) picture. */
    val Fill = TmSchemes.Dark.surfaceContainerLow.copy(alpha = Frost.FILL_ALPHA)

    /** The hairline round every piece of glass: [floatingBorder]'s, the dark scheme's outline. */
    val Edge = TmSchemes.Dark.outlineVariant

    /** The hairline's width: the one every floating surface has. */
    val EdgeWidth = Floating.Border
}

/**
 * The edge that says "this is where the remote, or the keyboard, is".
 *
 * Focus is never carried by colour alone. On a video tile it is three things at once, all over
 * [Motion.Fast]: an [Edge] ring in [Tone.accent] round the art only (no panel round the caption),
 * the art growing to [Motion.FocusScale] about its centre, and the caption going from
 * [Tone.muted] to [Tone.text]. A row or a pill that fills under focus has its fill as the second
 * signal instead of the scale. With reduced motion ([rememberReducedMotion]) the scale is dropped
 * and the ring remains.
 *
 * These are the phone's and the desktop's widths. What a screen draws is [FocusStyle] (read from
 * [LocalFocusStyle] by [focusRing], [focusEdge] and [focusDrawn]): these two values on a
 * phone, a thicker ring on the television, and thicker still with its High contrast focus switch.
 */
object Focus {
    /** Round a tile, a card or a chat row: thick enough to find from a sofa. */
    val Edge = 3.dp

    /**
     * Round a row that also fills under focus, in daylight only (see [focusRing]): the fill is the
     * signal there, and the ring is what lifts it above the page.
     */
    val Ring = 2.dp
}

/**
 * True inside a dialog or a sheet. A control at rest takes the step above the surface it sits on,
 * and a dialog is already [Tone.dialog], so its controls take the step above that.
 */
val LocalOnFloating = staticCompositionLocalOf { false }

/** The role each floating thing is filled with, by what it is. */
object FloatingTone {
    /** A dialog: a question, a prompt, the QR codes. */
    val dialog: Color
        @Composable @ReadOnlyComposable get() = M3.colorScheme.surfaceContainerHigh

    /** A sheet of choices, and the television's menu, which is the phone's sheet in the middle of the screen. */
    val sheet: Color
        @Composable @ReadOnlyComposable get() = M3.colorScheme.surfaceContainerLow

    /**
     * A menu hanging off a pointer or a button, and the floating chrome over a page (the phone's
     * bar, its pills, a toast). On a phone close to the page, as Telegram's floating bar is (user,
     * 2026-12-12: the grey step read as a different colour from the page): in daylight the lightest
     * step, white over the page with a soft shadow; in the dark one step over the page, and two on
     * pure black, where one step would be lost against the black. Elsewhere Material's menu step.
     */
    val menu: Color
        @Composable @ReadOnlyComposable get() = when {
            deviceForm() != DeviceForm.Phone -> M3.colorScheme.surfaceContainer
            !LocalDarkTheme.current -> M3.colorScheme.surfaceContainerLowest
            LocalPureBlack.current -> M3.colorScheme.surfaceContainer
            else -> M3.colorScheme.surfaceContainerLow
        }

    /** The dim behind a dialog. */
    val scrim: Color
        @Composable @ReadOnlyComposable get() = M3.colorScheme.scrim.copy(alpha = Floating.SCRIM_ALPHA)

    /**
     * A control at rest (a button, a row): one step above whatever it sits on, so it is still a
     * shape when the remote is somewhere else.
     */
    val control: Color
        @Composable @ReadOnlyComposable get() =
            if (LocalOnFloating.current) M3.colorScheme.surfaceContainerHighest else M3.colorScheme.surfaceContainerHigh
}

/**
 * The hairline round a floating surface, in the scheme's outline. On a television in the dark theme
 * there is none: the surface step against the dim already separates it (user, 2026-11-25), and in
 * daylight, where the step is small, it is the television's faint outline. On a phone in daylight
 * there is none either: a sheet or a dialog is set apart by the dim behind it, and the chrome over
 * the page by its [Floating.Shadow] (user, 2026-12-12). The desktop draws it in both themes.
 */
@Composable
@ReadOnlyComposable
fun floatingBorder(): BorderStroke =
    if (floatingBorderDrawn(tv = LocalFocusStyle.current.tv, form = deviceForm(), dark = LocalDarkTheme.current)) {
        BorderStroke(Floating.Border, Tone.outline)
    } else {
        BorderStroke(0.dp, Color.Transparent)
    }

/** Whether [floatingBorder] draws its hairline: see there. */
internal fun floatingBorderDrawn(tv: Boolean, form: DeviceForm, dark: Boolean): Boolean = when {
    tv -> !dark
    form == DeviceForm.Phone -> dark
    else -> true
}

/**
 * A panel the app draws itself as a floating surface: clipped to [shape], filled with [fill] and
 * edged with the same hairline a stock Material dialog is given here.
 */
@Composable
fun Modifier.floatingSurface(
    fill: Color = FloatingTone.dialog,
    shape: Shape = Floating.DialogShape,
): Modifier = clip(shape).background(fill).border(floatingBorder(), shape)
