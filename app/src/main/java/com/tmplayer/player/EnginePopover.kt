package com.tmplayer.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalView
import com.tmplayer.ui.components.ChoicePopover
import com.tmplayer.ui.components.FloatingWindow
import com.tmplayer.ui.components.PopoverChoice
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.rememberPopoverAnchor
import com.tmplayer.ui.i18n.LocalStrings

/**
 * The engine chip's popover (2026-12-12, replacing the engine sheet): Auto, HW and SW for this
 * video, the one in force ticked, grown out of the chip ([chipOnScreen], the chip's bounds on the
 * screen). Another engine is a line only in a build with the other engines. No notes and no
 * device-wide line: the device's default is Settings' Video decoder.
 *
 * Its own window over the player, as every player sheet is, so the remote's keys go to it: on a
 * television the focus starts on the line in force, Up and Down move, OK picks, Back closes. On a
 * phone or a tablet a tap outside closes it too.
 */
@Composable
internal fun EnginePopover(
    choices: List<EnginePick?>,
    current: EnginePick?,
    chipOnScreen: Rect?,
    onPick: (EnginePick?) -> Unit,
    onDismiss: () -> Unit,
) {
    val s = LocalStrings.current
    val touch = isTouch()
    FloatingWindow(onDismiss = onDismiss, ignoreRelease = !touch, immersive = true, dim = false) {
        val anchor = rememberPopoverAnchor()
        val view = LocalView.current
        LaunchedEffect(chipOnScreen) {
            val chip = chipOnScreen ?: return@LaunchedEffect
            // The chip was measured on the screen; the card is placed in this window.
            val here = IntArray(2).also { view.getLocationOnScreen(it) }
            anchor.pin(chip.translate(-here[0].toFloat(), -here[1].toFloat()))
        }
        // Closed for the first frame, so the card grows out of the chip rather than appearing.
        var open by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { open = true }
        Box(Modifier.fillMaxSize()) {
            ChoicePopover(
                open = open,
                anchor = anchor,
                choices = choices.map { PopoverChoice(it, engineLine(it, s.playerEngineAuto)) },
                selected = current,
                onPick = onPick,
                onDismiss = onDismiss,
                focusChosen = !touch,
            )
        }
    }
}

/** A line's words: Auto, or the pick's own chip text (HW, SW, VLC...). */
internal fun engineLine(pick: EnginePick?, auto: String): String = pick?.chip ?: auto
