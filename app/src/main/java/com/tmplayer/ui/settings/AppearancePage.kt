package com.tmplayer.ui.settings

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme as M3Theme
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.key
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tmplayer.data.SettingsStore
import com.tmplayer.ui.components.ChoiceGroup
import com.tmplayer.data.ThemeChoice
import com.tmplayer.data.UiScale
import com.tmplayer.ui.components.ChoiceSliderRow
import com.tmplayer.ui.components.SettingIconChip
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.i18n.languageRowDetail
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.settings.seekable
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.blurChoiceLabel
import com.tmplayer.ui.theme.blurDetail
import com.tmplayer.ui.theme.effectsDetail
import com.tmplayer.ui.theme.fastChoiceLabel
import com.tmplayer.ui.theme.fastModeDetail
import com.tmplayer.ui.theme.focusRingOnTv
import com.tmplayer.ui.theme.rememberUiScale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * What the Appearance page's rows read, collected by the screen itself so the values are there before the
 * page opens and a switch never shows the default for a frame.
 */
internal class AppearanceValues(
    val dynamicColour: State<Boolean>,
    val pureBlack: State<Boolean>,
    val accent: State<com.tmplayer.data.Accent>,
    val customAccent: State<Int?>,
    val typeface: State<com.tmplayer.data.AppTypeface>,
    val highContrast: State<Boolean>,
    val highContrastFocus: State<Boolean>,
    val uiScale: State<UiScale>,
    val coverSize: State<com.tmplayer.data.CoverSize>,
    val effects: State<com.tmplayer.data.Effects>,
    /** What Back to the defaults took away, while its Undo is offered. */
    val undo: MutableState<com.tmplayer.data.AppearanceSnapshot?>,
)

@Composable
internal fun rememberAppearanceValues(settings: SettingsStore): AppearanceValues {
    val dynamicColour = settings.dynamicColour.collectAsStateWithLifecycle(initialValue = false)
    val pureBlack = settings.pureBlack.collectAsStateWithLifecycle(initialValue = false)
    val accent = settings.accent.collectAsStateWithLifecycle(initialValue = com.tmplayer.data.Accent.Default)
    val customAccent = settings.customAccent.collectAsStateWithLifecycle(initialValue = null)
    val typeface = settings.typeface.collectAsStateWithLifecycle(initialValue = com.tmplayer.data.AppTypeface.Default)
    val highContrast = settings.highContrast.collectAsStateWithLifecycle(initialValue = false)
    val highContrastFocus = settings.highContrastFocus.collectAsStateWithLifecycle(initialValue = false)
    val uiScale = rememberUiScale(settings)
    val coverSize = settings.coverSize.collectAsStateWithLifecycle(initialValue = com.tmplayer.data.CoverSize.DEFAULT)
    val effects = settings.effects.collectAsStateWithLifecycle(initialValue = com.tmplayer.data.Effects.Full)
    val undo = remember { mutableStateOf<com.tmplayer.data.AppearanceSnapshot?>(null) }
    LaunchedEffect(undo.value) {
        if (undo.value != null) {
            kotlinx.coroutines.delay(APPEARANCE_UNDO_MS)
            undo.value = null
        }
    }
    return remember {
        AppearanceValues(dynamicColour, pureBlack, accent, customAccent, typeface, highContrast, highContrastFocus, uiScale, coverSize, effects, undo)
    }
}

/**
 * Appearance and language, grouped under what each row changes: the theme and its colours (the wallpaper's
 * right above the accent it replaces), text and layout, speed and effects, then the way back to the defaults.
 */
internal fun LazyListScope.appearanceRows(
    values: AppearanceValues,
    settings: SettingsStore,
    scope: CoroutineScope,
    s: com.tmplayer.i18n.Strings,
    touch: Boolean,
    landing: FocusRequester,
    sheets: SettingsSheets,
    context: android.content.Context,
    language: String,
    themeChoice: ThemeChoice,
    /** A new interface size is being tried: when the question was asked (WP-10). */
    onSizeTried: (Long) -> Unit,
) {
    val dynamicColour by values.dynamicColour
    val pureBlack by values.pureBlack
    val accent by values.accent
    val customAccent by values.customAccent
    val typeface by values.typeface
    val highContrast by values.highContrast
    val highContrastFocus by values.highContrastFocus
    val uiScale by values.uiScale
    val coverSize by values.coverSize
    val effects by values.effects
    var appearanceUndo by values.undo

    // The language first (WP-08): the page is called Appearance and language, and a person who
    // cannot read the app looks for it before anything else. It takes the remote's first focus.
    item(key = "language") {
        ActionRow(
            title = s.settingsLanguage,
            subtitle = s.languageRowDetail(language),
            icon = TmIcons.Language,
            modifier = Modifier.focusRequester(landing),
            onClick = { sheets.pickingLanguage = true },
        )
    }

    sectionTitle { s.settingsSectionThemeColours }
    // The choices below, live: a card drawn in the theme, colour, typeface and contrast as they stand.
    item(key = "appearance_preview") {
        com.tmplayer.ui.components.AppearancePreview(
            Modifier.padding(horizontal = if (touch) 16.dp else 4.dp, vertical = 8.dp),
        )
    }

    // First, on both devices: a stick often lives on a screen in a bright room, so the theme
    // is worth offering there too.
    item(key = "theme") {
        if (touch) {
            ThemePicker(
                current = themeChoice,
                onPick = { scope.launch { settings.setThemeChoice(it) } },
            )
        } else {
            // Segments are a thumb control and cannot be reached with a D-pad. The stepper is
            // the same one the size limits use, so Left and Right already mean "change this".
            StepperRow(
                title = s.settingsTheme,
                subtitle = themeChoice.tvDescription,
                value = themeChoice.label,
                icon = TmIcons.Theme,
                canDecrease = themeChoice.ordinal > 0,
                canIncrease = themeChoice.ordinal < ThemeChoice.entries.lastIndex,
                onStep = { direction ->
                    val next = ThemeChoice.entries.getOrNull(themeChoice.ordinal + direction)
                    if (next != null) scope.launch { settings.setThemeChoice(next) }
                },
                onWrap = { scope.launch { settings.setThemeChoice(ThemeChoice.entries.first()) } },
            )
        }
    }

    // Pure black, the usual switch under the theme: wherever the app can be dark, so
    // System and Dark, and folded away under Light. Right under Theme on a TV too, one
    // press of Down away.
    foldingItem(shown = !touch || themeChoice.offersPureBlack, key = "pure_black") {
        if (touch) {
            com.tmplayer.ui.components.RevealUnder(themeChoice.offersPureBlack) {
                ToggleRow(
                    title = s.settingsPureBlack,
                    subtitle = s.themeBlackDetail,
                    icon = TmIcons.PureBlack,
                    checked = pureBlack,
                    onToggle = { scope.launch { settings.setPureBlack(!pureBlack) } },
                )
            }
        } else {
            // A television never folds this row away: with the remote on Theme, Right
            // to Light would pull every row under it up (U-TV-57). Under Light it stays,
            // faded, saying why, and the remote skips it.
            ToggleRow(
                title = s.settingsPureBlack,
                subtitle = if (themeChoice.offersPureBlack) s.themeBlackDetail else s.settingsOnlyWithDarkTheme,
                icon = TmIcons.PureBlack,
                checked = pureBlack,
                enabled = themeChoice.offersPureBlack,
                onToggle = { scope.launch { settings.setPureBlack(!pureBlack) } },
            )
        }
    }

    if (touch) {
        // Android 11 and earlier has no wallpaper palette to read, so the row would be a
        // switch that changes nothing.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            switchItem(key = "wallpaper_colours") {
                ToggleRow(
                    title = s.settingsWallpaperColours,
                    subtitle = if (dynamicColour) {
                        s.settingsWallpaperColoursOn
                    } else {
                        s.settingsWallpaperColoursOff
                    },
                    icon = TmIcons.Palette,
                    checked = dynamicColour,
                    onToggle = { scope.launch { settings.setDynamicColour(!dynamicColour) } },
                )
            }
        }
    }

    // The accent colour, under the theme it is drawn in. The phone's wallpaper colours win
    // when they are on, so there the swatches are faded and the line says why.
    item(key = "accent") {
        AccentRow(
            selected = accent,
            wallpaper = touch && dynamicColour && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
            onPick = { scope.launch { settings.setAccent(it) } },
            custom = customAccent,
            onCustom = { argb -> scope.launch { settings.setCustomAccent(argb) } },
        )
    }

    switchItem(key = "high_contrast") {
        ToggleRow(
            title = s.settingsHighContrast,
            subtitle = s.settingsHighContrastDetail,
            // An eye, not the moon Pure black wears one row above.
            icon = TmIcons.Visibility,
            checked = highContrast,
            onToggle = { scope.launch { settings.setHighContrast(!highContrast) } },
        )
    }

    // T8, television only: the focus ring thicker still, with a line round it (FocusStyle).
    if (!touch) {
        switchItem(key = "high_contrast_focus") {
            ToggleRow(
                title = s.settingsHighContrastFocus,
                subtitle = s.settingsHighContrastFocusDetail,
                icon = TmIcons.Visibility,
                checked = highContrastFocus,
                onToggle = { scope.launch { settings.setHighContrastFocus(!highContrastFocus) } },
            )
        }
    }

    sectionTitle { s.settingsSectionTextLayout }
    // The letters: three faces the system already has, all in sight under a thumb; the remote's stepper.
    item(key = "typeface") {
        if (touch) SegmentedChoiceRow(
            title = s.settingsTypeface,
            icon = TmIcons.TextSize,
            choices = com.tmplayer.data.AppTypeface.entries,
            selected = typeface,
            label = { it.label },
            detail = s.settingsTypefaceDetail,
            tag = { "typeface_${it.name}" },
            switchTag = "typeface_choices",
            onPick = { scope.launch { settings.setTypeface(it) } },
        ) else StepperRow(
            title = s.settingsTypeface,
            subtitle = s.settingsTypefaceDetail,
            value = typeface.label,
            icon = TmIcons.TextSize,
            canDecrease = typeface.ordinal > 0,
            canIncrease = typeface.ordinal < com.tmplayer.data.AppTypeface.entries.lastIndex,
            onStep = { direction ->
                com.tmplayer.data.AppTypeface.entries.getOrNull(typeface.ordinal + direction)?.let { next ->
                    scope.launch { settings.setTypeface(next) }
                }
            },
            onWrap = { scope.launch { settings.setTypeface(com.tmplayer.data.AppTypeface.entries.first()) } },
        )
    }

    // The interface size (CP59), the same stepper on both devices: four sizes are too
    // many words for segments across a phone, and Left and Right already mean "change
    // this" on a TV. The whole screen, this row included, grows or shrinks as it moves.
    item(key = "interface_size") {
        if (touch) ChoiceSliderRow(
            title = s.interfaceSize,
            detail = s.interfaceSizeDetail,
            icon = TmIcons.TextSize,
            count = UiScale.entries.size,
            position = uiScale.ordinal,
            labelAt = { UiScale.entries[it].label },
            // Applied when the thumb lifts, not while it is dragged, or the screen would resize under
            // the finger; then "Keep this size?" follows, as with the arrows (WP-10).
            onCommit = { at ->
                val next = UiScale.entries[at]
                if (next != uiScale) {
                    scope.launch {
                        settings.tryUiScale(next, uiScale)
                        onSizeTried(android.os.SystemClock.elapsedRealtime())
                    }
                }
            },
            modifier = Modifier.seekable(s.interfaceSize),
        ) else StepperRow(
            title = s.interfaceSize,
            subtitle = s.interfaceSizeDetail,
            value = uiScale.label,
            icon = TmIcons.TextSize,
            canDecrease = uiScale.ordinal > 0,
            canIncrease = uiScale.ordinal < UiScale.entries.lastIndex,
            // The size applies at once and the question "Keep this size?" follows (WP-10): a stray
            // press can never leave a screen nobody can read.
            onStep = { direction ->
                val next = uiScale.step(direction)
                if (next != uiScale) {
                    scope.launch {
                        settings.tryUiScale(next, uiScale)
                        onSizeTried(android.os.SystemClock.elapsedRealtime())
                    }
                }
            },
            // OK takes the next size, from the largest back to the smallest: it can be taken back now.
            onWrap = {
                scope.launch {
                    settings.tryUiScale(UiScale.entries.first(), uiScale)
                    onSizeTried(android.os.SystemClock.elapsedRealtime())
                }
            },
            // A held Right steps once in 600 ms, so the answer is asked at most that often.
            repeatStepMs = SIZE_REPEAT_MS,
        )
    }

    // The television's cover size (user, 2026-12-06): how large posters are in Home, a chat and a
    // video's page. The same stepper as the interface size, Left and Right; OK takes the next one.
    if (!touch) {
        item(key = "cover_size") {
            StepperRow(
                title = s.interfaceCoverSize,
                subtitle = s.interfaceCoverSizeDetail,
                value = coverSize.label,
                icon = TmIcons.Grid,
                canDecrease = coverSize.ordinal > 0,
                canIncrease = coverSize.ordinal < com.tmplayer.data.CoverSize.entries.lastIndex,
                onStep = { direction -> scope.launch { settings.setCoverSize(coverSize.step(direction)) } },
                onWrap = { scope.launch { settings.setCoverSize(com.tmplayer.data.CoverSize.entries.first()) } },
            )
        }
    }

    // The layout (HX78): Automatic, TV or Phone and tablet. A generic TV box reports no
    // television, so the way to the TV layout has to be here, reachable by the remote
    // on the touch layout as much as by touch on the TV one.
    item(key = "layout") {
        ActionRow(
            title = s.interfaceLayout,
            subtitle = s.layoutRowDetail(
                remember { com.tmplayer.data.FormFactor.choice(context) },
                remember { com.tmplayer.data.FormFactor.autoIsTv(context) },
            ),
            icon = if (touch) TmIcons.Phone else TmIcons.Tv,
            onClick = { sheets.pickingLayout = true },
        )
    }

    sectionTitle { s.settingsSectionSpeedEffects }
    // What the app costs to draw on this device; taste is the switch under it.
    item(key = "fast_mode") {
        val facts = remember { com.tmplayer.data.LowEndProbe.facts(context) }
        val choice by settings.fastChoice.collectAsStateWithLifecycle(initialValue = com.tmplayer.data.FastChoice.Automatic)
        val verdict by remember(settings, facts) { settings.fastMode(facts) }.collectAsStateWithLifecycle(initialValue = null)
        val choices = com.tmplayer.data.FastChoice.entries
        // A thumb sees all three at once; the remote keeps the stepper.
        if (touch) SegmentedChoiceRow(
            title = s.settingsFastMode,
            icon = TmIcons.Flash,
            choices = choices,
            selected = choice,
            label = { s.fastChoiceLabel(it) },
            detail = s.fastModeDetail(choice, verdict),
            tag = { "fast_mode_${it.stored}" },
            switchTag = "fast_mode_choices",
            onPick = { scope.launch { settings.setFastChoice(it) } },
            choiceIcon = { com.tmplayer.ui.theme.automaticOnOffIcon(it.ordinal) },
        ) else StepperRow(
            title = s.settingsFastMode,
            subtitle = s.fastModeDetail(choice, verdict),
            value = s.fastChoiceLabel(choice),
            icon = TmIcons.Flash,
            canDecrease = choice != choices.first(),
            canIncrease = choice != choices.last(),
            onStep = { direction ->
                val next = choices[(choices.indexOf(choice) + direction).coerceIn(0, choices.lastIndex)]
                scope.launch { settings.setFastChoice(next) }
            },
            onWrap = { scope.launch { settings.setFastChoice(choices.first()) } },
        )
    }

    // Glass and blurred backdrops; never the blur over an 18+ picture ([ReduceBlur]).
    if (reduceBlurShown()) {
        item(key = "reduce_blur") {
            val choice by settings.blurChoice.collectAsStateWithLifecycle(initialValue = com.tmplayer.data.BlurChoice.Automatic)
            val choices = com.tmplayer.data.BlurChoice.entries
            if (touch) SegmentedChoiceRow(
                title = s.settingsReduceBlur,
                icon = TmIcons.Layers,
                choices = choices,
                selected = choice,
                label = { s.blurChoiceLabel(it) },
                detail = s.blurDetail(choice),
                tag = { "reduce_blur_${it.stored}" },
                switchTag = "reduce_blur_choices",
                onPick = { scope.launch { settings.setBlurChoice(it) } },
                choiceIcon = { com.tmplayer.ui.theme.automaticOnOffIcon(it.ordinal) },
            ) else StepperRow(
                title = s.settingsReduceBlur,
                subtitle = s.blurDetail(choice),
                value = s.blurChoiceLabel(choice),
                icon = TmIcons.Layers,
                canDecrease = choice != choices.first(),
                canIncrease = choice != choices.last(),
                onStep = { direction ->
                    val next = choices[(choices.indexOf(choice) + direction).coerceIn(0, choices.lastIndex)]
                    scope.launch { settings.setBlurChoice(next) }
                },
                onWrap = { scope.launch { settings.setBlurChoice(choices.first()) } },
            )
        }
    }

    // How much moves and is drawn: one switch for motion, effects and glass.
    switchItem(key = "effects") {
        val still = com.tmplayer.ui.theme.rememberReducedMotion()
        ToggleRow(
            title = s.settingsEffects,
            subtitle = s.effectsDetail(effects, still),
            icon = TmIcons.Frames,
            checked = effects.reduced,
            onToggle = { scope.launch { settings.setEffects(com.tmplayer.data.Effects.reducing(!effects.reduced)) } },
        )
    }

    // Under no heading and in a card of its own: it takes every group above back.
    settingsNote(key = "appearance_end") {}
    // Back to the defaults, with Undo in its place for a few seconds after.
    item(key = "appearance_defaults") {
        // One row whose words change, so the remote stays on it through both presses.
        val taken = appearanceUndo
        ActionRow(
            title = if (taken == null) s.settingsAppearanceDefaults else s.settingsAppearanceUndo,
            subtitle = if (taken == null) s.settingsAppearanceDefaultsDetail else s.settingsAppearanceDefaultsDone,
            icon = TmIcons.Refresh,
            onClick = {
                if (taken == null) {
                    scope.launch { appearanceUndo = settings.resetAppearance() }
                } else {
                    appearanceUndo = null
                    scope.launch { settings.restoreAppearance(taken) }
                }
            },
        )
    }
}

/** How long Undo stands in for Back to the defaults. */
private const val APPEARANCE_UNDO_MS = 10_000L

/**
 * Light, dark or whatever the phone is set to, as one group of three rather than three rows.
 *
 * The cells say only "System", "Light" and "Dark" under an icon, since a third of a phone's width is not
 * much room; the sentence explaining the chosen one sits under the group, where it has the whole width.
 */
@Composable
private fun ThemePicker(current: ThemeChoice, onPick: (ThemeChoice) -> Unit) {
    val s = LocalStrings.current
    // No title on a phone (the cells say it), but the search still finds it as Theme.
    Column(Modifier.seekable(s.settingsTheme).fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        ChoiceGroup(
            choices = ThemeChoice.entries,
            selected = current,
            title = { it.label },
            onPick = onPick,
            label = s.settingsTheme,
            icon = ::themeIcon,
            // The word alone is ambiguous read aloud, so the spoken answer is the sentence.
            spoken = { it.description },
        )
        M3Text(
            current.description,
            style = M3Theme.typography.bodyMedium,
            color = M3Theme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

private fun themeIcon(choice: ThemeChoice): ImageVector = when (choice) {
    ThemeChoice.System -> com.tmplayer.ui.theme.automaticOnOffIcon(0)
    ThemeChoice.Light -> TmIcons.Sun
    ThemeChoice.Dark -> TmIcons.Theme
}

/**
 * The accent colour: the row's chip, title and line, and under them the swatches, which are the
 * whole control (no words, each named for a screen reader). On a television the row itself takes
 * no focus: Down from Theme lands on the chosen swatch's row, and Left and Right walk the colours.
 * With the wallpaper's colours in use ([wallpaper]) the swatches are faded and take nothing.
 */
@Composable
private fun AccentRow(
    selected: com.tmplayer.data.Accent,
    wallpaper: Boolean,
    onPick: (com.tmplayer.data.Accent) -> Unit,
    custom: Int? = null,
    onCustom: ((Int) -> Unit)? = null,
) {
    val s = LocalStrings.current
    val touch = isTouch()
    // A television: the remote is on one swatch, so the whole card takes the row look (a step up in
    // fill and the ring, not the accent fill, which would swallow the swatch of the same colour).
    var childFocused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(Corner.Large)
    val shown = com.tmplayer.data.Accent.entries.filter { it != com.tmplayer.data.Accent.Custom || onCustom != null }
    val at = shown.indexOf(selected)
    Column(
        Modifier
            .seekable(s.settingsAccent)
            .fillMaxWidth()
            .then(
                if (touch) {
                    Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                } else {
                    Modifier
                        // The card is one group for a screen reader (and for the focus tests, which
                        // read its whole look as the swatch's neighbour).
                        .semantics { isTraversalGroup = true }
                        .onFocusChanged { childFocused = it.hasFocus }
                        .clip(shape)
                        .background(if (childFocused) Tone.surfaceHigh else Tone.surface)
                        .focusRingOnTv(childFocused, shape)
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                },
            ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SettingIconChip(TmIcons.Accent)
            Spacer(Modifier.size(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    s.settingsAccent,
                    style = if (touch) M3Theme.typography.bodyLarge else MaterialTheme.typography.titleMedium,
                    color = Tone.text,
                )
                Text(
                    if (wallpaper) s.settingsAccentWallpaper else s.settingsAccentDetail,
                    style = if (touch) M3Theme.typography.bodyMedium else MaterialTheme.typography.bodyMedium,
                    color = Tone.muted,
                )
            }
            if (!touch && at >= 0) {
                Spacer(Modifier.size(12.dp))
                com.tmplayer.ui.components.ValueChevrons(
                    value = selected.label,
                    canDecrease = at > 0,
                    canIncrease = at < shown.lastIndex,
                    focused = childFocused,
                    ink = Tone.text,
                )
            }
        }
        com.tmplayer.ui.components.AccentSwatches(
            selected = selected,
            onPick = onPick,
            enabled = !wallpaper,
            size = if (touch) 30.dp else 34.dp,
            modifier = Modifier.padding(start = 46.dp, top = 8.dp),
            custom = custom,
            onCustom = onCustom,
        )
    }
}
