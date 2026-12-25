package com.tmplayer.ui.auth

import androidx.compose.animation.scaleOut
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import com.tmplayer.ui.theme.rememberMotion
import com.tmplayer.data.Effects
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Motion

/** The enlarged code is always on white, the way the plate is: contrast is what scans across a room. */
private val GROUND = Color.White
private val CLOSE_DISC = Color(0xFFEAEEF2)
private val INK = Color(0xFF40484C)
private val CLOSE_INK = Color(0xFF111111)

/** The code's side never goes past this, however large the screen. */
private val MAX_CODE = 520.dp

/** Space kept round the code, so it never touches the screen's edge. */
private const val MARGIN_DP = 24

/**
 * The sign-in code, full screen, for a phone held up to another phone's camera.
 *
 * White ground whatever the theme, the live [bitmap] (a renewed code redraws, the scanned and
 * expired veils show as on the plate), and a tap anywhere, Back, the close button or a scan
 * closes it. While it is up the screen stays on and the dialog's own window is at full
 * brightness: the window's override ends with the window, so closing, backgrounding the app and
 * a dismissed dialog all hand brightness back to the system on their own.
 *
 * Opens as a dialog does ([Motion.Role.Part]): from [Motion.DialogFrom] in the middle with a fade,
 * and leaves the same way; below Full only the fade is left, and at Off it lands at once.
 */
@Composable
fun QrEnlarged(
    bitmap: ImageBitmap?,
    scanned: Boolean,
    expired: Boolean,
    onRefresh: () -> Unit,
    onClose: () -> Unit,
) {
    val s = LocalStrings.current
    val motion = rememberMotion()
    val visible = remember { MutableTransitionState(false).apply { targetState = true } }
    val closeNow by rememberUpdatedState(onClose)
    // The close the viewer asked for: the fade runs, then the host drops the dialog.
    val leave = { visible.targetState = false }
    LaunchedEffect(visible.currentState, visible.targetState) {
        if (!visible.currentState && !visible.targetState) closeNow()
    }
    // A scan ends the dialog's job; the plate under it shows the Scanned veil.
    LaunchedEffect(scanned) { if (scanned) visible.targetState = false }

    Dialog(
        onDismissRequest = leave,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) {
            val params = window?.attributes
            if (window != null && params != null) {
                params.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
                window.attributes = params
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            onDispose {
                if (window != null) {
                    val back = window.attributes
                    back.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    window.attributes = back
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
        AnimatedVisibility(
            visibleState = visible,
            enter = fadeIn(Motion.enter(Motion.Role.Part, motion)) +
                if (motion == Effects.Full) scaleIn(Motion.enter(Motion.Role.Part, motion), initialScale = Motion.DialogFrom) else EnterTransition.None,
            exit = fadeOut(Motion.leave(Motion.Role.Part, motion)) +
                if (motion == Effects.Full) scaleOut(Motion.leave(Motion.Role.Part, motion), targetScale = Motion.DialogFrom) else ExitTransition.None,
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(GROUND)
                    // Anywhere closes it; the veil's refresh button and the close button take their own taps.
                    // no-press: the scrim, not a control
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = leave)
                    .safeDrawingPadding(),
            ) {
                Content(bitmap, scanned, expired, onRefresh)
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(48.dp)
                        .background(CLOSE_DISC, CircleShape)
                        // no-press: the enlarged code itself
                        .clickable(onClickLabel = null, role = Role.Button, onClick = leave)
                        .semantics { contentDescription = s.commonClose },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(TmIcons.Close, contentDescription = null, tint = CLOSE_INK, modifier = Modifier.size(24.dp))
                }
            }
        }
    }
}

@Composable
private fun Content(bitmap: ImageBitmap?, scanned: Boolean, expired: Boolean, onRefresh: () -> Unit) {
    val s = LocalStrings.current
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // Room for the hint under the code, so a landscape phone's code is not pushed under it.
        val side: Dp = (minOf(maxWidth, maxHeight - HINT_ROOM) - (MARGIN_DP * 2).dp).coerceIn(0.dp, MAX_CODE)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(side), contentAlignment = Alignment.Center) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = s.loginQrDescription,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                QrScannedVeil(scanned, Modifier.matchParentSize())
                QrExpiredVeil(expired && !scanned, onRefresh, Modifier.matchParentSize())
            }
            Text(
                s.loginQrEnlargedCloseHint,
                style = MaterialTheme.typography.bodyMedium,
                color = INK,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }
}

private val HINT_ROOM = 48.dp
