package com.tmplayer.ui.components

import com.tmplayer.ui.theme.rememberMotion
import com.tmplayer.data.Effects
import com.tmplayer.R
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.Animatable
import com.tmplayer.ui.theme.Motion
import android.view.WindowManager
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.tmplayer.ui.theme.Floating
import com.tmplayer.ui.theme.LocalOnFloating

/**
 * The window every panel the app draws itself floats in: the television's prompts, menus and QR
 * codes, and the phone's support codes.
 *
 * A window of its own rather than a Box over the layout, because drawn inline a panel is an
 * ordinary sibling and anything composed after it would cover it. The dim behind it is the
 * window's own, set to [Floating.SCRIM_ALPHA], which is what a stock Material dialog gets on the
 * phone and the desktop. These panels used to paint an 82 per cent black layer as well, on top of
 * the window's dim, so the television's screen went near black behind every prompt.
 *
 * The content is centred in the whole screen and told it sits on a floating surface, so a button
 * at rest takes the step above the panel's fill rather than vanishing into it.
 *
 * It moves as docs/agents/motion.md has it: a dialog grows from [Motion.DialogFrom] in the middle
 * ([Motion.Role.Part]), a menu from [Motion.SmallFrom] out of the part that was held ([owner],
 * [Motion.Role.Small]), both only fading below Full. The way out is the system's fade of the window
 * ([R.style.TmWindowOut]), so the caller and the remote are back on the first frame and the leaving
 * panel takes no key; a weak television cuts.
 *
 * @param menu a list of actions rather than a dialog.
 * @param owner where the menu was asked from ([Origin.take]); null grows from the middle.
 * @param ignoreRelease for a panel opened by a hold of OK, whose release would otherwise choose
 *   the first thing in it on the viewer's behalf.
 */
@Composable
fun FloatingWindow(
    onDismiss: () -> Unit,
    ignoreRelease: Boolean = false,
    /**
     * Lay the window under the system bars and keep them hidden, for a panel that fills the
     * screen over the player (a full-screen [ChoiceSheet]); it pads itself clear of a cutout.
     */
    immersive: Boolean = false,
    /** A panel with a field: the window shrinks above the on-screen keyboard rather than sitting under it. */
    resizeForKeyboard: Boolean = false,
    /** Dim what is behind; off for a popover that draws its own scrim ([com.tmplayer.ui.components.ChoicePopover]). */
    dim: Boolean = true,
    menu: Boolean = false,
    owner: Origin? = null,
    /** True while something typed would be lost: a press beside the panel is passed over. */
    keepOnOutsidePress: Boolean = false,
    content: @Composable BoxWithConstraintsScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = !immersive, dismissOnClickOutside = !keepOnOutsidePress),
    ) {
        val view = LocalView.current
        val window = (view.parent as? DialogWindowProvider)?.window
        val shown = rememberMotion()
        val role = if (menu) Motion.Role.Small else Motion.Role.Part
        val weak = Motion.cheap(role)
        // A panel over the whole screen (immersive) would show its edges growing, so it fades.
        val grows = shown == Effects.Full && !weak && !immersive
        val share = remember { Animatable(if (shown == Effects.Off) 1f else 0f) }
        LaunchedEffect(Unit) { share.animateTo(1f, Motion.enter(if (weak) Motion.Role.Fade else role, shown)) }
        SideEffect {
            window?.setWindowAnimations(if (shown == Effects.Off || weak) 0 else R.style.TmWindowOut)
            if (dim) {
                window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                window?.setDimAmount(Floating.SCRIM_ALPHA)
            } else {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            }
            @Suppress("DEPRECATION")
            if (resizeForKeyboard) window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            if (immersive && window != null) {
                // Cutouts are Android 9's; an older phone has none to draw under.
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                    window.attributes = window.attributes.apply {
                        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
                WindowCompat.getInsetsController(window, view).apply {
                    hide(WindowInsetsCompat.Type.systemBars())
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            }
        }
        CompositionLocalProvider(LocalOnFloating provides true) {
            BoxWithConstraints(
                Modifier
                    .fillMaxSize()
                    // Read in the layer alone: a step of it composes and lays out nothing. The dim is the window's own.
                    .graphicsLayer {
                        val at = share.value
                        alpha = at
                        if (!grows) return@graphicsLayer
                        val from = if (menu) Motion.SmallFrom else Motion.DialogFrom
                        scaleX = from + (1f - from) * at
                        scaleY = scaleX
                        val held = owner?.pressed?.center
                        if (held != null && size.width > 0f && size.height > 0f) {
                            transformOrigin = TransformOrigin(held.x / size.width, held.y / size.height)
                        }
                    }
                    .then(if (ignoreRelease) Modifier.ignoreStrayRelease() else Modifier),
                contentAlignment = Alignment.Center,
                content = content,
            )
        }
    }
}
