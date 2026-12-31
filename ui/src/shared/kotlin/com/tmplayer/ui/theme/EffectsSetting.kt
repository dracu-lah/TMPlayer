package com.tmplayer.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.tmplayer.data.BlurChoice
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.data.CardIds
import com.tmplayer.data.DeviceMemory
import com.tmplayer.data.Effects
import com.tmplayer.data.FastChoice
import com.tmplayer.data.FastFacts
import com.tmplayer.data.FastReason
import com.tmplayer.data.FastVerdict
import com.tmplayer.data.SettingsStore
import com.tmplayer.i18n.Strings
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** The line under the switch: what [level] does, or that the system has animations off, which wins. */
fun Strings.effectsDetail(level: Effects, systemStill: Boolean): String = when {
    systemStill -> settingsEffectsSystem
    level == Effects.Full -> settingsEffectsFullDetail
    level == Effects.Subtle -> settingsEffectsSubtleDetail
    else -> settingsEffectsOffDetail
}

/**
 * Home's card on a weak device, "animations are all on". [due] is read from the store at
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
suspend fun followEffectsNotice(settings: SettingsStore) {
    combine(settings.effectsChoice, settings.cardDismissed(CardIds.EFFECTS_WEAK)) { choice, closed -> choice == null && !closed }
        .collect { EffectsNotice.due = it }
}

/** The words of one "Reduce blur" choice. */
fun Strings.blurChoiceLabel(choice: BlurChoice): String = when (choice) {
    BlurChoice.Automatic -> settingsLanguageAutomatic
    BlurChoice.On -> commonOn
    BlurChoice.Off -> commonOff
}

/**
 * The line under "Reduce blur": what it does, or under Automatic what it is doing now and why.
 * [fast] wins over every choice, so it is said first. [glass] is whether this device draws glass at
 * all: reducing animations only takes that away.
 */
fun Strings.blurDetail(
    choice: BlurChoice,
    fast: Boolean = Motion.lowEnd,
    deviceOff: Boolean = Frost.deviceOff,
    effectsFull: Boolean = Motion.level == Effects.Full,
    glass: Boolean = Frost.supported && !Motion.television,
): String = when {
    fast -> settingsReduceBlurOnFast
    choice != BlurChoice.Automatic -> settingsReduceBlurDetail
    deviceOff -> settingsReduceBlurOnDevice
    glass && !effectsFull -> settingsReduceBlurOnEffects
    else -> settingsReduceBlurOffNow
}

/** The icon beside each choice of Fast mode and "Reduce blur". */
fun automaticOnOffIcon(at: Int): ImageVector = when (at) {
    0 -> TmIcons.Chip
    1 -> TmIcons.Check
    else -> TmIcons.Close
}

/** The value on the Fast mode row. */
fun Strings.fastChoiceLabel(choice: FastChoice): String = when (choice) {
    FastChoice.Automatic -> settingsLanguageAutomatic
    FastChoice.On -> commonOn
    FastChoice.Off -> commonOff
}

/** The line under the Fast mode row: what it does, or under Automatic what it is doing now and why. */
fun Strings.fastModeDetail(choice: FastChoice, verdict: FastVerdict?): String {
    if (choice != FastChoice.Automatic || verdict == null) return settingsFastModeDetail
    return when (verdict.reason) {
        FastReason.Memory, FastReason.OldSystem -> settingsFastModeOnDevice
        FastReason.Renderer -> settingsFastModeOnRenderer
        FastReason.SlowFrames -> settingsFastModeOnSlow
        FastReason.None, FastReason.FullByHand, FastReason.Hand -> settingsFastModeOffNow
    }
}

/**
 * Home's one-time card "Fast mode is on". [due] is read from the store at start ([followFastNotice])
 * and only ever goes away after that: a card arriving on an open Home would move the row under the
 * remote. A verdict reached later waits for the next start.
 */
object FastNotice {
    var due: Boolean by mutableStateOf(false)

    private var cards by mutableStateOf(0)

    /** The card is on screen now: other questions wait for it. */
    val cardUp: Boolean get() = cards > 0

    /** The card's host says it came on screen ([up]) or left it. */
    fun cardShown(up: Boolean) {
        cards = (cards + if (up) 1 else -1).coerceAtLeast(0)
    }

    /** Pure: once, only for what Automatic did, and to nobody while the kids lock is on. */
    fun shows(choice: FastChoice, on: Boolean, closed: Boolean, kids: Boolean): Boolean =
        choice == FastChoice.Automatic && on && !closed && !kids
}

/** Keeps [FastNotice.due] for the life of the process. */
suspend fun followFastNotice(settings: SettingsStore, facts: FastFacts) {
    var first = true
    combine(
        settings.fastChoice,
        settings.fastMode(facts),
        // An answered "animations are all on" card was this device's one notice: no second one.
        combine(settings.cardDismissed(CardIds.FAST_MODE), settings.cardDismissed(CardIds.EFFECTS_WEAK)) { fast, effects -> fast || effects },
        settings.appLock.map { it.kids },
    ) { choice, verdict, closed, kids -> FastNotice.shows(choice, verdict.on, closed, kids) }
        .distinctUntilChanged()
        .collect {
            FastNotice.due = it && (first || FastNotice.due)
            first = false
        }
}
