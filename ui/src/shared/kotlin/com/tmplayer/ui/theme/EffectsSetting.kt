package com.tmplayer.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tmplayer.data.CardIds
import com.tmplayer.data.DeviceMemory
import com.tmplayer.data.Effects
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.Strings
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** The choice's name. */
fun Strings.effectsName(level: Effects): String = when (level) {
    Effects.Full -> settingsEffectsFull
    Effects.Subtle -> settingsEffectsSubtle
    Effects.Off -> commonOff
}

/** The line under the setting: what [level] does, or that the system has animations off, which wins. */
fun Strings.effectsDetail(level: Effects, systemStill: Boolean): String = when {
    systemStill -> settingsEffectsSystem
    level == Effects.Full -> settingsEffectsFullDetail
    level == Effects.Subtle -> settingsEffectsSubtleDetail
    else -> settingsEffectsOffDetail
}

/**
 * Home's card on a weak device, "animations and effects are all on". [due] is read from the store at
 * start ([followEffectsNotice]), before Home is composed, so the card stands there from the first
 * frame instead of arriving and pushing the rows.
 */
object EffectsNotice {
    /** Nobody has picked a level and the card was never answered. */
    var due: Boolean by mutableStateOf(false)

    /** Whether the card shows, pure: only with everything on, on a weak device that is moving. */
    fun shows(due: Boolean, level: Effects, weak: Boolean, systemStill: Boolean): Boolean =
        due && level == Effects.Full && weak && !systemStill

    @Composable
    fun shown(): Boolean = shows(due, Motion.level, Motion.lowEnd || DeviceMemory.short, rememberReducedMotion())
}

/** Keeps [EffectsNotice.due] as the store has it, for the life of the process. */
suspend fun followEffectsNotice(settings: SettingsStore) = coroutineScope {
    launch {
        combine(settings.effectsChoice, settings.cardDismissed(CardIds.EFFECTS_WEAK)) { choice, closed -> choice == null && !closed }
            .collect { EffectsNotice.due = it }
    }
    Unit
}
