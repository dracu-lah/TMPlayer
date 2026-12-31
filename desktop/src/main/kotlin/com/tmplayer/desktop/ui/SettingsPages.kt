package com.tmplayer.desktop.ui

import com.tmplayer.ui.settings.seekable
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.ui.components.ToastKind
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.unit.dp
import com.tmplayer.data.AppLockSession
import com.tmplayer.data.AppLockSettings
import com.tmplayer.data.BackupRead
import com.tmplayer.data.BackupService
import com.tmplayer.data.BackupWords
import com.tmplayer.data.LogExport
import com.tmplayer.data.ResumeRewind
import com.tmplayer.data.RestorePlan
import com.tmplayer.data.SupportReminder
import com.tmplayer.data.ThemeChoice
import com.tmplayer.data.UiScale
import com.tmplayer.data.UpdateState
import com.tmplayer.data.UpdateWords
import com.tmplayer.data.Updates
import com.tmplayer.data.WhatsNew
import com.tmplayer.data.release
import com.tmplayer.desktop.DesktopLayout
import com.tmplayer.desktop.DesktopSettings
import com.tmplayer.desktop.os.DesktopLog
import com.tmplayer.desktop.os.FilePicker
import com.tmplayer.desktop.os.OpenExternal
import com.tmplayer.desktop.player.DesktopEngine
import com.tmplayer.desktop.player.DesktopEngineChoice
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.player.SyncDelays
import com.tmplayer.player.EngineAdvisor
import com.tmplayer.player.RangeChoice
import com.tmplayer.player.SubtitleStyle
import com.tmplayer.player.ToneMapChoice
import com.tmplayer.player.TouchPrefs
import com.tmplayer.player.TrackPreferences
import com.tmplayer.ui.about.About
import com.tmplayer.ui.components.JumpTarget
import com.tmplayer.ui.components.jumpTarget
import com.tmplayer.ui.components.rememberToast
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.i18n.languageRowDetail
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.lock.AppLockWords
import com.tmplayer.ui.onboarding.SetupStep
import com.tmplayer.ui.settings.adviceLine
import com.tmplayer.data.SettingsGroup
import com.tmplayer.ui.theme.Frost
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.SettingsHues
import com.tmplayer.ui.theme.TileHue
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.rememberUiScale
import kotlinx.coroutines.Dispatchers
import com.tmplayer.platform.Background
import kotlinx.coroutines.launch
import com.tmplayer.data.Effects
import com.tmplayer.data.BlurChoice
import com.tmplayer.data.FastChoice
import com.tmplayer.ui.theme.automaticOnOffIcon
import com.tmplayer.ui.theme.blurChoiceLabel
import com.tmplayer.ui.theme.blurDetail
import com.tmplayer.desktop.os.DesktopFastMode
import com.tmplayer.ui.theme.fastChoiceLabel
import com.tmplayer.ui.theme.fastModeDetail
import com.tmplayer.desktop.os.SystemAccessibility
import com.tmplayer.ui.theme.effectsDetail
import kotlinx.coroutines.withContext

/*
 * The rows of each settings page, drawn inside the page's SettingsColumn, in the phone's order
 * with the desktop's own rows where the phone has its touch ones.
 */

/** The sun, the moon, and the automatic mark for System, as on the phone. */
private fun themeIcon(choice: ThemeChoice) = when (choice) {
    ThemeChoice.System -> automaticOnOffIcon(0)
    ThemeChoice.Light -> TmIcons.Sun
    ThemeChoice.Dark -> TmIcons.Theme
}

/** What the app costs to draw on this computer ([com.tmplayer.data.FastMode]); taste is the switch under it. */
@Composable
private fun FastModeRow(settings: SettingsStore) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val choice by settings.fastChoice.collectAsState(initial = FastChoice.Automatic)
    val machine by DesktopFastMode.shared.machine.collectAsState()
    val verdict by remember(settings, machine) { settings.fastMode(machine.facts) }.collectAsState(initial = null)
    Setting(s.settingsFastMode, s.fastModeDetail(choice, verdict), icon = TmIcons.Flash) {
        Segments(FastChoice.entries, choice, { s.fastChoiceLabel(it) }, choiceIcon = { automaticOnOffIcon(it.ordinal) }) { picked -> scope.launch { settings.setFastChoice(picked) } }
    }
}

/** "Reduce animations": one switch. The system's animations off wins, and the row says so. */
@Composable
private fun EffectsRow(settings: SettingsStore) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val level by settings.effects.collectAsState(initial = Effects.Full)
    val system by SystemAccessibility.reading.collectAsState()
    val still = com.tmplayer.ui.theme.rememberReducedMotion() || system.reduceMotion == true
    Toggle(s.settingsEffects, s.effectsDetail(level, still), level.reduced, icon = TmIcons.Frames) { on ->
        scope.launch { settings.setEffects(Effects.reducing(on)) }
    }
}

/** "Reduce blur": glass and blurred backdrops, never an 18+ picture's blur. */
@Composable
private fun ReduceBlurRow(settings: SettingsStore) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val choice by settings.blurChoice.collectAsState(initial = BlurChoice.Automatic)
    Setting(s.settingsReduceBlur, s.blurDetail(choice), icon = TmIcons.Layers) {
        Segments(BlurChoice.entries, choice, { s.blurChoiceLabel(it) }, choiceIcon = { automaticOnOffIcon(it.ordinal) }) { picked ->
            scope.launch { settings.setBlurChoice(picked) }
        }
    }
}

/** Appearance and language: the language, then theme and colours, text and layout, speed and the window. */
@Composable
internal fun AppearanceRows(state: ShellState) {
    val s = LocalStrings.current
    val settings = state.settings
    val scope = rememberCoroutineScope()
    val theme by settings.themeChoice.collectAsState(initial = ThemeChoice.Default)
    val pureBlack by settings.pureBlack.collectAsState(initial = false)
    val accent by settings.accent.collectAsState(initial = com.tmplayer.data.Accent.Default)
    val customAccent by settings.customAccent.collectAsState(initial = null)
    val typeface by settings.typeface.collectAsState(initial = com.tmplayer.data.AppTypeface.Default)
    val highContrast by settings.highContrast.collectAsState(initial = false)
    var undo by remember { mutableStateOf<com.tmplayer.data.AppearanceSnapshot?>(null) }
    androidx.compose.runtime.LaunchedEffect(undo) {
        if (undo != null) {
            kotlinx.coroutines.delay(10_000L)
            undo = null
        }
    }
    val language by settings.language.collectAsState(initial = "")
    val uiScale by rememberUiScale(settings)
    val compactNav by settings.compactNav.collectAsState(initial = false)
    val desktop by state.extras.prefs.state.collectAsState()
    var pickingLanguage by remember { mutableStateOf(false) }

    Action(s.settingsLanguage, s.languageRowDetail(language), TmIcons.Language) { pickingLanguage = true }
    Group(s.settingsSectionThemeColours)
    // The choices below, live: a card in the theme, colour, typeface and contrast as they stand.
    Setting(s.settingsAppearancePreview, "") {
        com.tmplayer.ui.components.AppearancePreview(Modifier.widthIn(max = 420.dp))
    }
    Setting(
        s.settingsTheme,
        if (theme == ThemeChoice.System) s.themeSystemDesktopDetail else theme.description,
        // Folded away under Light, Pure black is found on this row, which brings it back.
        modifier = if (theme.offersPureBlack) Modifier else Modifier.seekable(s.settingsPureBlack),
        icon = TmIcons.Theme,
    ) {
        Segments(ThemeChoice.entries, theme, { it.label }, choiceIcon = { themeIcon(it) }) { scope.launch { settings.setThemeChoice(it) } }
    }
    // Pure black, the usual switch under the theme: offered under System and Dark, folded away
    // under Light, where it would change nothing.
    val blackRow = remember { RowState() }
    com.tmplayer.ui.components.RevealUnder(theme.offersPureBlack, Modifier.layoutId(SettingsPart.Row(blackRow, switch = true))) {
        androidx.compose.runtime.CompositionLocalProvider(LocalRowState provides blackRow) {
            Toggle(s.settingsPureBlack, s.themeBlackDetail, pureBlack, icon = TmIcons.PureBlack) { on ->
                scope.launch { settings.setPureBlack(on) }
            }
        }
    }
    // The accent colour as swatches, each named by its tooltip and to a screen reader.
    Setting(s.settingsAccent, s.settingsAccentDetail, icon = TmIcons.Accent) {
        com.tmplayer.ui.components.AccentSwatches(
            accent,
            { picked -> scope.launch { settings.setAccent(picked) } },
            size = 26.dp,
            custom = customAccent,
            onCustom = { argb -> scope.launch { settings.setCustomAccent(argb) } },
        )
    }
    // Follow the system, On or Off (WP-50): the choice wins; a stored on counts as On. Choosing On or
    // Off also writes the shared flag, so a backup and the phone's row say the same; Follow leaves it.
    val systemChoices = listOf<Boolean?>(null, true, false)
    val systemLabel: @Composable (Boolean?) -> String = { if (it == null) s.themeSystem else if (it) s.commonOn else s.commonOff }
    Setting(s.settingsHighContrast, s.settingsHighContrastDetail, icon = TmIcons.Visibility) {
        Segments(systemChoices, SystemDefaults.shown(desktop.highContrast, highContrast), systemLabel) { picked ->
            state.extras.prefs.update { it.copy(highContrast = picked) }
            if (picked != null) scope.launch { settings.setHighContrast(picked) }
        }
    }
    Group(s.settingsSectionTextLayout)
    Setting(s.settingsTypeface, s.settingsTypefaceDetail, icon = TmIcons.TextSize) {
        Segments(com.tmplayer.data.AppTypeface.entries, typeface, { it.label }) { scope.launch { settings.setTypeface(it) } }
    }
    Setting(s.interfaceSize, s.interfaceSizeDetail, icon = TmIcons.TextSize) {
        // The shared sizes and the desktop's own Huge (WP-50); Ctrl+= and Ctrl+- step them, Ctrl+0 resets.
        Segments(DesktopSize.entries, DesktopSize.of(uiScale, desktop.hugeSize), { it.label }) { picked ->
            state.extras.prefs.update { it.copy(hugeSize = picked == DesktopSize.Huge) }
            if (picked != DesktopSize.Huge) scope.launch { settings.setUiScale(picked.scale) }
        }
    }
    // The big-screen mode for a computer on a television (plan 8.7). Desktop or TV, no Auto: a
    // computer cannot tell a television from a monitor, so the viewer, or `--tv`, says so.
    Setting(s.settingsLayout, s.settingsLayoutDetailDesktop, icon = TmIcons.Tv) {
        Segments(DesktopLayout.entries, BigScreen.override ?: desktop.layout, { it.label }) { picked -> pickLayout(state, picked) }
    }
    Group(s.settingsSectionSpeedEffects)
    FastModeRow(settings)
    ReduceBlurRow(settings)
    EffectsRow(settings)
    Group(s.keysGroupWindow)
    Toggle(
        s.settingsStartFullscreen,
        if (desktop.startFullscreen) s.settingsStartFullscreenOn else s.settingsStartFullscreenOff,
        desktop.startFullscreen,
        icon = TmIcons.Fullscreen,
    ) { on -> state.extras.prefs.update { it.copy(startFullscreen = on) } }
    Toggle(
        s.settingsCompactNav,
        if (compactNav) s.settingsCompactNavOn("desktop") else s.settingsCompactNavOff("desktop"),
        compactNav,
        icon = TmIcons.Grid,
    ) { on -> scope.launch { settings.setCompactNav(on) } }
    // Only where TMPlayer would draw window buttons of its own: Windows, and a tiling window
    // manager. Read at launch, so the change waits for a restart.
    if (remember { com.tmplayer.desktop.os.WindowChromeMode.current(systemTitleBar = false).inApp }) {
        Toggle(
            s.settingsSystemTitleBar,
            if (desktop.systemTitleBar) s.settingsSystemTitleBarOn else s.settingsSystemTitleBarOff,
            desktop.systemTitleBar,
            icon = TmIcons.WindowMaximize,
        ) { on -> state.extras.prefs.update { it.copy(systemTitleBar = on) } }
    }
    // Open at sign in (WP-52): off until asked, read from the OS rather than stored.
    LaunchAtLoginRow()
    AppMenuRow()

    GroupBreak()
    // Back to the defaults, with Undo in its place for a few seconds after: one row, so the
    // keyboard stays on it through both presses.
    val taken = undo
    Action(
        if (taken == null) s.settingsAppearanceDefaults else s.settingsAppearanceUndo,
        if (taken == null) s.settingsAppearanceDefaultsDetail else s.settingsAppearanceDefaultsDone,
        TmIcons.Refresh,
    ) {
        if (taken == null) {
            scope.launch { undo = settings.resetAppearance() }
        } else {
            undo = null
            scope.launch { settings.restoreAppearance(taken) }
        }
    }

    if (pickingLanguage) LanguagePopup(settings, onClose = { pickingLanguage = false })
}

/**
 * A layout picked in Settings: kept, in place of any `--tv` or `--desktop` this run started with,
 * and applied at once. Into the TV layout the window goes full screen, as a television's app is;
 * out of it, back to a window.
 */
internal fun pickLayout(state: ShellState, picked: DesktopLayout) {
    val wasTv = BigScreen.on
    state.extras.prefs.update { it.copy(layout = picked) }
    BigScreen.override = null
    BigScreen.layout = picked
    val tv = BigScreen.on
    if (tv && !wasTv) state.fullscreen = true
    if (!tv && wasTv) state.fullscreen = false
}

/**
 * Playback: what plays next, opening a video, the player's controls and the mouse, under the
 * phone's headings, then the Advanced fold. Low storage mode is on the Storage page.
 */
@Composable
internal fun PlaybackRows(
    state: ShellState,
    jumps: Map<SetupStep, JumpTarget>,
    advancedOpen: Boolean = false,
    onToggleAdvanced: () -> Unit = {},
) {
    val s = LocalStrings.current
    val settings = state.settings
    val scope = rememberCoroutineScope()
    val autoplay by settings.autoplayNext.collectAsState(initial = true)
    val playChatOrder by settings.playChatOrder.collectAsState(initial = false)
    val playAllSkipWatched by settings.playAllSkipWatched.collectAsState(initial = false)
    val keepRepeat by settings.keepRepeat.collectAsState(initial = false)
    val detailFirst by settings.detailFirst.collectAsState(initial = true)
    val touchPrefs by settings.touchPrefs.collectAsState(initial = TouchPrefs())
    val resumeRewindMs by settings.resumeRewindMs.collectAsState(initial = ResumeRewind.DEFAULT_MS)
    val desktop by state.extras.prefs.state.collectAsState()

    Group(s.settingsSectionPlaysNext)
    Toggle(s.settingsAutoplay, if (autoplay) s.settingsAutoplayOn else s.settingsAutoplayOff, autoplay, icon = TmIcons.Play) {
        scope.launch { settings.setAutoplayNext(it) }
    }
    // Four short choices, so all of them at once, as the theme row has them.
    Setting(s.settingsResumeRewind, s.settingsResumeRewindDetail, icon = TmIcons.History) {
        Segments(ResumeRewind.CHOICES_MS, resumeRewindMs, { ResumeRewind.label(it) }) {
            scope.launch { settings.setResumeRewindMs(it) }
        }
    }
    Group(s.settingsSectionOpeningVideo)
    Toggle(
        s.settingsDetailFirst,
        if (detailFirst) s.settingsDetailFirstClickOn else s.settingsDetailFirstClickOff,
        detailFirst,
        icon = TmIcons.Info,
    ) { on -> scope.launch { settings.setDetailFirst(on) } }
    DefaultPlayerRow(state)
    // A TV that discovery never finds: the same dialog as the player's Cast menu, reached without starting a cast.
    var addingTv by remember { mutableStateOf(false) }
    Action(s.castAddEntry, s.settingsAddTvDetail, TmIcons.Tv) { addingTv = true }
    if (addingTv) {
        val saved by com.tmplayer.desktop.cast.DesktopCast.discovery.saved.collectAsState()
        com.tmplayer.ui.components.AddTvDialog(
            saved = saved,
            onAdd = com.tmplayer.desktop.cast.DesktopCast.discovery::add,
            onRemove = com.tmplayer.desktop.cast.DesktopCast.discovery::remove,
            onDismiss = { addingTv = false },
        )
    }
    Group(s.settingsSectionPlayerControls)
    // Low storage mode and Download the whole video first are on Storage and downloads, with the
    // rest of what decides the room TMPlayer takes (user, 2026-10-22; U20); the sound and the
    // audio language are on Subtitles and audio.
    run {
        val choices = TouchPrefs.TIMEOUT_CHOICES_MS
        Setting(
            s.settingsHideControls,
            s.settingsHideControlsDetail(TouchPrefs.timeoutLabel(touchPrefs.controlsTimeoutMs)),
            icon = TmIcons.VisibilityOff,
        ) {
            Stepper(
                onLess = { scope.launch { settings.updateTouchPrefs { it.copy(controlsTimeoutMs = TouchPrefs.step(choices, it.controlsTimeoutMs, -1)) } } },
                onMore = { scope.launch { settings.updateTouchPrefs { it.copy(controlsTimeoutMs = TouchPrefs.step(choices, it.controlsTimeoutMs, 1)) } } },
                canLess = touchPrefs.controlsTimeoutMs != choices.first(),
                canMore = touchPrefs.controlsTimeoutMs != choices.last(),
            )
        }
    }
    // Preview pictures (TP1): real frames over the seek bar, the same switch as the phone's and the TV's.
    if (com.tmplayer.data.Trickplay.PICTURES_SHOWN) {
        val previews by settings.trickplay.collectAsState(initial = true)
        Toggle(s.settingsTrickplay, if (previews) s.settingsTrickplayOn else s.settingsTrickplayOff, previews, icon = TmIcons.Frames) {
            scope.launch { settings.setTrickplay(it) }
        }
    }
    // The mouse where the phone has its gestures, then Advanced, ending in the decoder choice:
    // a first screen with "Force software decoding" on it read as jargon (Raju pass 2, 11.3).
    Group(s.settingsPageMouse)
    MouseRows(state)
    val tone by settings.pictureToneMapping.collectAsState(initial = ToneMapChoice.Auto)
    val range by settings.pictureRange.collectAsState(initial = RangeChoice.Auto)
    // Closed over a setting the viewer changed, the row names it: nothing hides without a sign.
    val changed = listOfNotNull(
        s.settingsPlayChatOrder.takeIf { playChatOrder },
        s.settingsPlayAllSkipWatched.takeIf { playAllSkipWatched },
        s.settingsKeepRepeat.takeIf { keepRepeat },
        s.settingsPictureTone.takeIf { tone != ToneMapChoice.Auto },
        s.settingsPictureRange.takeIf { range != RangeChoice.Auto },
        s.settingsEngine.takeIf { desktop.engine != DesktopEngineChoice.Automatic },
        s.settingsSoftwareDecoding.takeIf { desktop.softwareDecoding != DesktopSettings.defaultSoftwareDecoding() },
    )
    // Remembered "Advanced" fold (T3.57): closed by default, auto-opened when Settings search jumps here.
    val foldInteractions = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val foldShape = androidx.compose.foundation.shape.RoundedCornerShape(com.tmplayer.ui.theme.Corner.Medium)
    androidx.compose.foundation.layout.Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 4.dp)
            .clip(foldShape)
            .rowStates(foldInteractions, foldShape, selected = false)
            // no-press: desktop row: hover and ripple are the recipe
            .clickable(interactionSource = foldInteractions, indication = null, role = androidx.compose.ui.semantics.Role.Button, onClick = onToggleAdvanced)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text(s.settingsAdvanced, style = MaterialTheme.typography.titleSmall, color = Tone.muted)
            if (!advancedOpen && changed.isNotEmpty()) {
                Text(s.settingsFoldChanged(changed.joinToString(", ")), style = MaterialTheme.typography.bodySmall, color = Tone.muted)
            }
        }
        androidx.compose.material3.Icon(
            if (advancedOpen) TmIcons.ChevronUp else TmIcons.ChevronDown,
            contentDescription = s.settingsAdvanced,
            tint = Tone.muted,
            modifier = Modifier.size(20.dp),
        )
    }
    if (advancedOpen) {
        // After a video that is not an episode, and whether Repeat this video outlasts it (EG-F30, EG-F52).
        Toggle(s.settingsPlayChatOrder, if (playChatOrder) s.settingsPlayChatOrderOn else s.settingsPlayChatOrderOff, playChatOrder, icon = TmIcons.Layers) {
            scope.launch { settings.setPlayChatOrder(it) }
        }
        // Play all and Shuffle past what was watched (WP-32).
        Toggle(s.settingsPlayAllSkipWatched, if (playAllSkipWatched) s.settingsPlayAllSkipWatchedOn else s.settingsPlayAllSkipWatchedOff, playAllSkipWatched, icon = TmIcons.CheckCircle) {
            scope.launch { settings.setPlayAllSkipWatched(it) }
        }
        Toggle(s.settingsKeepRepeat, if (keepRepeat) s.settingsKeepRepeatOn else s.settingsKeepRepeatOff, keepRepeat, icon = TmIcons.Repeat) {
            scope.launch { settings.setKeepRepeat(it) }
        }
        // The picture (HX114, issue #40: "every video too dark"): mpv's tone mapping curve and the
        // range the decoded picture is read with. Automatic is mpv's own, as every build before; a
        // change applies from the next video.
        Group(s.settingsPicture)
        Setting(s.settingsPictureTone, s.settingsPictureToneDetail, icon = TmIcons.Palette) {
            Segments(ToneMapChoice.entries, tone, { s.toneWord(it) }) { scope.launch { settings.setPictureToneMapping(it) } }
        }
        Setting(s.settingsPictureRange, s.settingsPictureRangeDetail, icon = TmIcons.Image) {
            Segments(RangeChoice.entries, range, { s.rangeWord(it) }) { scope.launch { settings.setPictureRange(it) } }
        }
        // The default engine, with what TMPlayer recommends for this computer and why: the phone's row says the same.
        Setting(s.settingsEngine, s.adviceLine(EngineAdvisor.forDesktop()), icon = TmIcons.Play) {
            Segments(DesktopEngine.offered(), desktop.engine, { if (it == DesktopEngineChoice.Mpv) s.playerEngineMpv else s.settingsEngineAutomatic }) { choice ->
                state.extras.prefs.update { it.copy(engine = choice) }
            }
        }
        Toggle(
            s.settingsSoftwareDecoding,
            if (DesktopSettings.defaultSoftwareDecoding()) s.settingsSoftwareDecodingLinux else s.settingsSoftwareDecodingDetail,
            desktop.softwareDecoding,
            icon = TmIcons.Frames,
        ) { on -> state.extras.prefs.update { it.copy(softwareDecoding = on) } }
    }
}

/** Default player: TMPlayer, ask, a player found on this computer or a program of the viewer's own. */
@Composable
private fun DefaultPlayerRow(state: ShellState) {
    val s = LocalStrings.current
    val external = state.external
    val desktop by state.extras.prefs.state.collectAsState()
    val choice = com.tmplayer.desktop.external.DesktopChoice.parse(desktop.externalPlayer)
    var open by remember { mutableStateOf(false) }
    val players by androidx.compose.runtime.produceState<List<com.tmplayer.desktop.external.DesktopPlayer>?>(null, choice, open) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { external.players() }
    }
    fun named(name: String, there: Boolean) =
        if (there || players == null) s.settingsDefaultPlayerAppDetail(app = name) else s.externalChooserGone(app = name)
    val summary = when {
        external.sandboxed -> s.settingsDefaultPlayerSandbox
        choice is com.tmplayer.desktop.external.DesktopChoice.Known -> {
            val found = players?.firstOrNull { it.id == choice.id }
            named(found?.name ?: choice.id, found != null)
        }
        choice is com.tmplayer.desktop.external.DesktopChoice.Program -> {
            val name = com.tmplayer.desktop.external.PlayerDetector.program(choice.path).name
            named(name, players?.any { it.path == choice.path } == true)
        }
        choice == com.tmplayer.desktop.external.DesktopChoice.Ask -> s.settingsDefaultPlayerAsk
        else -> s.externalTmplayer
    }
    Action(s.settingsDefaultPlayer, summary, TmIcons.OpenExternal) { if (!external.sandboxed) open = true }
    if (open) com.tmplayer.desktop.external.DefaultPlayerDialog(external, choice, onClose = { open = false })
}

private fun com.tmplayer.i18n.Strings.toneWord(choice: ToneMapChoice): String = when (choice) {
    ToneMapChoice.Auto -> settingsPictureToneAuto
    ToneMapChoice.On -> settingsPictureToneOn
    ToneMapChoice.Off -> settingsPictureToneOff
}

private fun com.tmplayer.i18n.Strings.rangeWord(choice: RangeChoice): String = when (choice) {
    RangeChoice.Auto -> settingsPictureRangeAuto
    RangeChoice.Limited -> settingsPictureRangeLimited
    RangeChoice.Full -> settingsPictureRangeFull
}

/**
 * Subtitles and audio: how subtitles look, when they come on and in which language, the
 * soundtrack's language beside them (one set of track languages, U20), the sound, then Online
 * subtitles.
 */
@Composable
internal fun SubtitlesRows(state: ShellState, onOpenKeys: () -> Unit = {}) {
    val s = LocalStrings.current
    val settings = state.settings
    val scope = rememberCoroutineScope()
    val subtitleStyle by settings.subtitleStyle.collectAsState(initial = SubtitleStyle())
    val trackPrefs by settings.trackPreferences.collectAsState(initial = TrackPreferences())
    var styling by remember { mutableStateOf(false) }

    // One row saying what is set; the preview and the three choices open over the page
    // (SubtitleStyleDialog), as on the phone and the TV.
    Action(
        s.settingsSubtitleStyle,
        subtitleStyle.summary(),
        TmIcons.Subtitles,
    ) { styling = true }
    SubtitleLanguageSettings(settings, trackPrefs, scope)
    AudioLanguageSetting(settings, trackPrefs, scope)
    LearntLanguagesSetting(settings, scope)
    // The sound (moved from Playback by U20), under the soundtrack's language.
    Group(s.settingsSound)
    val desktop by state.extras.prefs.state.collectAsState()
    Toggle(s.settingsDownmix, if (desktop.downmix) s.settingsDownmixOn else s.settingsDownmixOff, desktop.downmix, icon = TmIcons.VolumeUp) { on ->
        state.extras.prefs.update { it.copy(downmix = on) }
    }
    // No Even out volume here: the computer's player never reads it and its FFmpeg has no filter for it.
    // Set from the player's sound menu; here to be seen and taken away.
    val deviceAudioDelay by settings.deviceAudioDelay.collectAsState(initial = 0L)
    if (deviceAudioDelay != 0L) {
        Action(s.settingsSoundDelay, s.settingsSoundDelayDetail(SyncDelays.label(deviceAudioDelay)), TmIcons.VolumeUp, value = s.commonClear, end = RowEnd.None) {
            scope.launch { settings.setDeviceAudioDelay(0) }
        }
    }
    val volumeWarning by settings.volumeWarning.collectAsState(initial = true)
    Toggle(s.settingsVolumeWarning, if (volumeWarning) s.settingsVolumeWarningOn else s.settingsVolumeWarningOff, volumeWarning, icon = TmIcons.VolumeUp) { on ->
        scope.launch { settings.setVolumeWarning(on) }
    }
    OnlineSubtitlesGroup { OwnKeysAction("own_keys_subtitles", onOpenKeys) }

    if (styling) SubtitleStyleDialog(settings, subtitleStyle, onClose = { styling = false })
}

/**
 * The mouse in the player, where the phone has Player gestures: holding the left button to play
 * fast (the phone's Hold to speed up, the same setting, so a change on either reaches both) and
 * what the wheel does.
 */
@Composable
internal fun MouseRows(state: ShellState) {
    val s = LocalStrings.current
    val settings = state.settings
    val scope = rememberCoroutineScope()
    val touchPrefs by settings.touchPrefs.collectAsState(initial = TouchPrefs())
    val desktop by state.extras.prefs.state.collectAsState()

    Setting(s.settingsHoldSpeed, s.settingsHoldSpeedDetailDesktop, icon = SettingsGlyphs.Faster) {
        Segments(TouchPrefs.HOLD_CHOICES, touchPrefs.holdSpeed, { TouchPrefs.holdLabel(it) }) { choice ->
            scope.launch { settings.updateTouchPrefs { it.copy(holdSpeed = choice) } }
        }
    }
    Toggle(
        s.settingsWheelSeeks,
        if (desktop.wheelSeeks) s.settingsWheelSeeksOn else s.settingsWheelSeeksOff,
        desktop.wheelSeeks,
        icon = SettingsGlyphs.Mouse,
    ) { on -> state.extras.prefs.update { it.copy(wheelSeeks = on) } }
    // Esc leaves the video (WP-47): on as it always was; off keeps a stray Esc from closing one.
    Toggle(
        s.settingsEscLeavesVideo,
        if (desktop.escLeavesVideo) s.settingsEscLeavesVideoOn else s.settingsEscLeavesVideoOff,
        desktop.escLeavesVideo,
        icon = SettingsGlyphs.Mouse,
    ) { on -> state.extras.prefs.update { it.copy(escLeavesVideo = on) } }
}

/**
 * A clear waiting on its yes: what the prompt says, and what happens on Clear. [confirmLabel] and
 * [destructive] for a prompt that is not a clear (resume on other devices' turn on and delete).
 */
private class Confirm(
    val title: String,
    val message: String,
    val detail: String?,
    val confirmLabel: String? = null,
    val destructive: Boolean = true,
    val action: () -> Unit,
)

/**
 * Library: which videos show, what opens on launch, the lists and Posters and details, under the
 * phone's headings. The backup is on About and help since 2026-11-01 ([AboutRows]).
 */
@Composable
internal fun LibraryRows(state: ShellState, chatList: List<com.tmplayer.data.ChatSummary>, jumps: Map<SetupStep, JumpTarget>, onOpenKeys: () -> Unit = {}) {
    val s = LocalStrings.current
    val settings = state.settings
    val scope = rememberCoroutineScope()
    val toast = rememberToast()
    val openLast by settings.openLastChat.collectAsState(initial = false)
    val lastChatId by settings.lastChatId.collectAsState(initial = 0L)
    val rememberSearches by settings.rememberSearches.collectAsState(initial = true)
    val newVideoAlerts by settings.newVideoAlerts.collectAsState(initial = false)
    val history by settings.continueWatching.collectAsState(initial = emptyList())
    // Only those the kids lock shows, as the Favourites section counts them.
    val storedFavourites by settings.favorites.collectAsState(initial = emptySet())
    val allowedChats by com.tmplayer.data.ChatGate.browsing.collectAsState()
    val favourites = remember(storedFavourites, allowedChats) { com.tmplayer.data.KidsLock.favourites(storedFavourites, allowedChats) }
    val watchedList by state.watched.history.collectAsState(initial = emptyList())
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    val undoToast = com.tmplayer.ui.components.rememberActionToast()
    val historyCards = historyCardCount(state)
    val clearHistory = rememberClearAllConfirm(
        count = historyCards,
        title = s.browseClearHistoryTitle,
        message = s.browseClearHistoryMessage(historyCards),
        detail = s.browseClearHistoryDetail,
    ) {
        runHistoryEdit(scope, state, undoToast, toast, { s.browseHistoryCleared }, s.browseUndo) { st, w -> com.tmplayer.data.HistoryEdits.clear(st, w) }
    }

    // What opens first, in the same card as which videos show, as on the phone and the TV.
    val lastChatTitle = remember(chatList, lastChatId) { chatList.firstOrNull { it.id == lastChatId }?.title }
    Toggle(
        s.settingsOpenLastChat,
        when {
            lastChatTitle != null -> s.settingsOpenLastChatNamed(lastChatTitle)
            lastChatId != 0L -> s.settingsOpenLastChatUnnamed
            else -> s.settingsOpenLastChatOff
        },
        openLast,
        icon = TmIcons.History,
    ) { scope.launch { settings.setOpenLastChat(it) } }
    if (openLast && lastChatId != 0L) {
        Action(s.settingsForgetLastChat, s.settingsForgetLastChatDetail, TmIcons.Close, end = RowEnd.None) {
            scope.launch {
                settings.forgetLastChat()
                // The row goes away on success, so the toast is the only sign.
                toast(s.settingsForgotLastChat, ToastKind.Success)
            }
        }
    }
    // The carousel and Home's other rows are on Settings' Home page (HomeLayoutRows).

    // Video size limits: the one-press switch (also in a chat's Sort menu, R1) and the numbers under it, the
    // smallest and the largest video shown (2026-12, the rows R1 took out came back as choices). All three
    // write the two stored values; the switch reads on from 50 MB up. A choice that would put the smallest
    // at or above the largest is refused with a plain line and keeps the old value.
    Group(s.settingsSizeLimits)
    val sizeMin by settings.minSizeBytes.collectAsState(initial = com.tmplayer.data.SizeFilter.DEFAULT_MIN)
    val sizeMax by settings.maxSizeBytes.collectAsState(initial = com.tmplayer.data.SizeFilter.DEFAULT_MAX)
    val hidingSmall = com.tmplayer.data.SizeFilter.hidesSmallClips(sizeMin)
    // Folded only at "Any size": a 10 or 25 MB limit leaves the switch off and still hides videos.
    val anySize = com.tmplayer.data.SizeFilter.effectiveMin(sizeMin) == com.tmplayer.data.SizeFilter.FLOOR
    val sizeWarn: (com.tmplayer.data.SizeFilter.SizeCheck) -> Unit = { check -> check.refusal?.let { toast(it, ToastKind.Warning) } }
    Toggle(
        s.settingsHideSmallClips,
        if (hidingSmall) s.settingsHideSmallClipsOn else s.settingsHideSmallClipsOff,
        hidingSmall,
        // Folded, the smallest row is not drawn: a search for it lands on its switch.
        modifier = if (anySize) Modifier.seekable(s.settingsSmallest) else Modifier,
        icon = TmIcons.FilterHorizontal,
    ) { on -> scope.launch { runCatchingCancellable { settings.setHideSmallClips(on) }.onSuccess(sizeWarn).onFailure { toast(com.tmplayer.data.Failures.humanise(it)) } } }
    // The small-clip limit folds under its switch; the largest works without it, so it stays.
    if (!anySize) ChoiceSetting(
        s.settingsSmallest,
        s.settingsSizeSmallestDetail,
        TmIcons.FilterHorizontal,
        com.tmplayer.data.SizeFilter.minLabel(sizeMin),
        com.tmplayer.data.SizeFilter.minChoices(sizeMin).map { bytes ->
            MenuChoice(com.tmplayer.data.SizeFilter.minLabel(bytes), null, bytes == sizeMin) {
                scope.launch { runCatchingCancellable { settings.setMinSizeBytes(bytes) }.onSuccess(sizeWarn).onFailure { toast(com.tmplayer.data.Failures.humanise(it)) } }
            }
        },
    )
    ChoiceSetting(
        s.settingsLargest,
        s.settingsSizeLargestDetail,
        TmIcons.FilterHorizontal,
        com.tmplayer.data.SizeFilter.maxLabel(sizeMax),
        com.tmplayer.data.SizeFilter.maxChoices(sizeMax).map { bytes ->
            MenuChoice(com.tmplayer.data.SizeFilter.maxLabel(bytes), null, bytes == sizeMax) {
                scope.launch { runCatchingCancellable { settings.setMaxSizeBytes(bytes) }.onSuccess(sizeWarn).onFailure { toast(com.tmplayer.data.Failures.humanise(it)) } }
            }
        },
    )
    // Reset only while a limit is set, so the row is never a button that does nothing.
    if (!com.tmplayer.data.SizeFilter.isDefault(sizeMin, sizeMax)) {
        Action(
            s.settingsSizeReset,
            s.settingsSizeLimitsResetDetail(
                com.tmplayer.data.SizeFilter.describe(com.tmplayer.data.SizeFilter.DEFAULT_MIN, com.tmplayer.data.SizeFilter.DEFAULT_MAX),
            ),
            TmIcons.Refresh,
            end = RowEnd.None,
        ) { scope.launch { runCatchingCancellable { settings.resetSizeLimits() }.onFailure { toast(com.tmplayer.data.Failures.humanise(it)) } } }
    }
    Text(
        com.tmplayer.data.SizeFilter.hiddenLine(sizeMin, sizeMax),
        style = MaterialTheme.typography.bodySmall,
        color = Tone.muted,
        modifier = Modifier.padding(start = SETTING_INSET, end = SETTING_INSET, top = 4.dp),
    )

    // The lists TMPlayer keeps: recent searches, then a clear for each list with anything in it.
    Group(s.settingsLists)
    // Off forgets the searches already kept, which is what switching it off is for.
    Toggle(
        s.settingsRememberSearches,
        if (rememberSearches) s.settingsRememberSearchesOn else s.settingsRememberSearchesOff,
        rememberSearches,
        icon = TmIcons.Search,
    ) { on -> scope.launch { settings.setRememberSearches(on) } }
    // The picker: the chats added decide what Chats, Home and search show (HX27). The one list of
    // which chats TMPlayer shows: a chat's "Remove from TMPlayer" unticks a chat here (2026-11-01).
    val added by com.tmplayer.data.AddedChats.choice.collectAsState()
    Action(
        s.pickerRowTitle,
        com.tmplayer.ui.browse.chosenChatsDetail(added, s),
        TmIcons.ChatsMany,
    ) { com.tmplayer.ui.browse.AddChatsState.open = true }
    if (favourites.isNotEmpty()) Action(s.settingsClearFavourites, s.settingsClearFavouritesDetail(favourites.size), TmIcons.Close, end = RowEnd.None) {
        confirm = Confirm(
            title = s.settingsFavouritesClearTitle,
            message = s.settingsFavouritesClearMessage(favourites.size),
            detail = s.settingsFavouritesClearDetail,
        ) {
            scope.launch {
                val count = favourites.size
                settings.clearFavorites(allowedChats)
                toast(s.settingsFavouritesCleared(count), ToastKind.Success)
            }
        }
    }
    // One Clear history, as History's own: Continue watching and Watched together, Watch later
    // kept, asked first (HX59) and said with Undo.
    if (history.isNotEmpty() || watchedList.isNotEmpty()) {
        Action(s.browseClearHistory, s.browseClearHistoryDetail, TmIcons.Close, end = RowEnd.None, onClick = clearHistory)
    }

    OnlineMetadataGroup(Modifier.jumpTarget(jumps.getValue(SetupStep.Posters))) { OwnKeysAction("own_keys", onOpenKeys) }

    confirm?.let { asked ->
        ConfirmDialog(
            title = asked.title,
            message = asked.message,
            detail = asked.detail,
            confirmLabel = asked.confirmLabel ?: s.commonClear,
            destructive = asked.destructive,
            onConfirm = {
                confirm = null
                asked.action()
            },
            onDismiss = { confirm = null },
        )
    }
}

/**
 * Account and security (2026-11-01): App lock (the PIN, asking for it on open, the kids lock and
 * its chats), then where the account is signed in and Sign out, which were a row and a button of
 * their own on the list before.
 */
@Composable
internal fun PrivacyRows(state: ShellState, onPin: (DesktopPinFlow) -> Unit, onKidsChats: () -> Unit) {
    val s = LocalStrings.current
    val settings = state.settings
    val scope = rememberCoroutineScope()
    val appLock by settings.appLock.collectAsState(initial = AppLockSettings())

    Group(s.lockTitle)
    if (!appLock.pinSet) {
        Action(s.lockSetPin, s.lockSetPinDetail, TmIcons.Lock) { onPin(DesktopPinFlow.Set) }
    } else {
        Action(s.lockChangePin, s.lockChangePinDetail, TmIcons.Lock) { onPin(DesktopPinFlow.ChangeCheck) }
        Toggle(s.lockOnOpen, s.lockOnOpenDetail, appLock.onOpen, icon = TmIcons.VisibilityOff) { on ->
            // Whoever switches it on has just given the PIN to reach this page.
            if (on) AppLockSession.unlock()
            scope.launch { settings.setLockOnOpen(on) }
        }
    }
    Toggle(s.lockKids, AppLockWords.kidsDetail(appLock), appLock.kids, icon = TmIcons.Group) { on ->
        when {
            // The lock is only as good as the PIN that guards its switch.
            !appLock.pinSet -> onPin(DesktopPinFlow.SetForKids)
            !on -> scope.launch { settings.setKidsLock(false) }
            else -> {
                scope.launch { settings.setKidsLock(true) }
                if (appLock.kidsChats.isEmpty()) onKidsChats()
            }
        }
    }
    Action(s.lockAllowedChats, s.lockAllowedChatsDetail(count = appLock.kidsChats.size), TmIcons.List) { onKidsChats() }
    Group(com.tmplayer.ui.lock.ChatsTabWords.title)
    com.tmplayer.ui.lock.ChatsTabRow(
        modifier = Modifier.seekable(com.tmplayer.ui.lock.ChatsTabWords.title),
        chosen = appLock.chatsTab,
        onPick = { tab ->
            if (tab == com.tmplayer.data.ChatsTab.Pin && !appLock.pinSet) {
                onPin(DesktopPinFlow.SetForChats)
            } else {
                scope.launch { settings.setChatsTab(tab) }
            }
        },
    )
    if (appLock.pinSet) {
        Action(
            s.lockRemovePin,
            s.lockRemovePinDetail,
            TmIcons.Close,
            titleColor = MaterialTheme.colorScheme.error,
            hue = TileHue.Red,
        ) { onPin(DesktopPinFlow.Remove) }
    }
    Text(
        s.lockForgot,
        style = MaterialTheme.typography.bodySmall,
        color = Tone.muted,
        modifier = Modifier.padding(horizontal = SETTING_INSET),
    )
    // What leaves this computer and what the privacy page says about it (moved from About and help
    // by U20): the one switch that sends anything, beside the page explaining it.
    Group(s.settingsPrivacy)
    // 18+ videos stay blurred unless this is on AND Telegram's own account allows it (LG7); disabled with the reason when the account decides.
    val showSensitive by settings.showSensitive.collectAsState(initial = false)
    val locked = com.tmplayer.ui.components.SensitiveGate.accountLocked
    Toggle(
        s.settingsShowSensitive,
        if (locked) s.settingsShowSensitiveAccount else s.settingsShowSensitiveDetail,
        showSensitive && !locked,
        icon = TmIcons.VisibilityOff,
        enabled = !locked,
    ) { on -> scope.launch { settings.setShowSensitive(on) } }
    Action(s.settingsPrivacy, s.settingsPrivacyComputer, TmIcons.Lock, end = RowEnd.External) {
        OpenExternal.browse(About.PRIVACY)
    }
    // The one setting that sends anything anywhere but Telegram and GitHub, off until it is asked
    // for (CP102g). A build with no DSN has nowhere to send a report, so the row is not drawn.
    if (com.tmplayer.desktop.DesktopCrashReports.available) {
        val crashReports by settings.crashReports.collectAsState(initial = false)
        Toggle(
            s.settingsCrashReports,
            if (crashReports) s.settingsCrashReportsOn else s.settingsCrashReportsOff,
            crashReports,
            icon = TmIcons.Warning,
        ) { on ->
            scope.launch {
                val _ = runCatchingCancellable { settings.setCrashReports(on) }.logFailure("SettingsPages", "settings.setCrashReports")
                withContext(Dispatchers.IO) {
                    if (on) com.tmplayer.desktop.DesktopCrashReports.start(true) else com.tmplayer.desktop.DesktopCrashReports.stop()
                }
            }
        }
    }
}

/**
 * Account (WP-08): who is signed in, where (the devices), keeping the place on every device, the
 * profiles on this computer and Sign out, which asks first. The page is behind Settings' PIN, so a
 * profile's sign out stays behind it too.
 */
@Composable
internal fun AccountRows(state: ShellState) {
    val s = LocalStrings.current
    val settings = state.settings
    val scope = rememberCoroutineScope()
    var confirmSignOut by remember { mutableStateOf(false) }
    Group(s.settingsAccountSignedIn)
    // Where the account is signed in, and ending a session (CP83): behind this page's PIN.
    Action(s.settingsDevices, s.settingsDevicesDetail, TmIcons.Phone) { com.tmplayer.ui.settings.DevicesScreenState.open = true }
    Group(s.settingsSectionSync)
    // Keep my place on all my devices (FQ12, moved here from Library): the one switch for the sync
    // file in the viewer's own Saved Messages, the privacy line as its words. Turning it on is the
    // answer to the question, so it asks nothing more; off keeps the file, which the row below
    // takes away.
    val toast = rememberToast()
    val resumeSync by settings.resumeSync.collectAsState(initial = false)
    val resumeSyncStatus by settings.resumeSyncStatus.collectAsState(initial = null)
    val resumeSyncAt by settings.resumeSyncAt.collectAsState(initial = 0L)
    val resumeSyncRunning by com.tmplayer.data.ResumeSync.running.collectAsState()
    val syncBackupAt by com.tmplayer.data.SyncAnswerBackup.savedAt.collectAsState()
    var syncConfirm by remember { mutableStateOf<Confirm?>(null) }
    Toggle(s.syncplaceSwitch, if (resumeSync) s.syncplaceSwitchOn else s.syncplaceSwitchOff, resumeSync, icon = TmIcons.History) { on ->
        if (on) {
            scope.launch {
                settings.setResumeSync(true)
                settings.setKeepPlaceCardSeen()
                com.tmplayer.data.ResumeSync.syncSoon(settings, afterMs = 0)
            }
            toast(s.syncplaceStarted)
        } else {
            scope.launch { settings.setResumeSync(false) }
        }
    }
    // What goes into the file, in one plain line, in full under the switch.
    Text(
        s.syncplacePrivacy,
        style = MaterialTheme.typography.bodySmall,
        color = Tone.muted,
        modifier = Modifier.padding(horizontal = SETTING_INSET),
    )
    // Where the file and the backups are kept: Saved Messages, or a private channel of the viewer's
    // own with only them in it (HX87). Its page has the guide.
    val syncChannel by settings.syncChannel.collectAsState(initial = null)
    val syncChannelBlock by settings.syncChannelBlock.collectAsState(initial = null)
    Action(
        s.syncchannelRowTitle,
        com.tmplayer.ui.settings.syncChannelRowLine(s, syncChannel, syncChannelBlock),
        TmIcons.Account,
    ) { com.tmplayer.ui.settings.SyncChannelScreenState.open = true }
    if (resumeSync) {
        // Sync now, with how the last sync went under it; Replace when the file there could not
        // be read, which asks first. Run in the app's own scope, so leaving Settings does not
        // stop it half way.
        Action(
            com.tmplayer.data.SyncWords.action(resumeSyncStatus),
            com.tmplayer.data.SyncWords.status(resumeSyncStatus, resumeSyncAt, resumeSyncRunning),
            TmIcons.Refresh,
            end = RowEnd.None,
            enabled = !resumeSyncRunning,
        ) {
            if (resumeSyncStatus?.kind == com.tmplayer.data.SyncStatus.Kind.Unreadable) {
                syncConfirm = Confirm(
                    title = s.settingsResumeSyncReplaceTitle,
                    message = s.settingsResumeSyncReplaceMessage,
                    detail = null,
                    confirmLabel = s.settingsResumeSyncReplace,
                ) {
                    com.tmplayer.platform.Background.scope.launch {
                        com.tmplayer.data.ResumeSync.sync(settings, manual = true, replace = true)
                    }
                }
            } else {
                com.tmplayer.platform.Background.scope.launch { com.tmplayer.data.ResumeSync.sync(settings, manual = true) }
            }
        }
        // The lists from before a destructive answer, put back through a sync (HX96 review).
        if (com.tmplayer.data.SyncAnswerBackup.fresh(syncBackupAt, System.currentTimeMillis())) {
            Action(
                s.syncplaceConflictRestore,
                s.syncplaceConflictRestoreDetail(s.formatter.dateTime(syncBackupAt)),
                TmIcons.History,
                end = RowEnd.None,
                enabled = !resumeSyncRunning,
            ) {
                toast(s.syncplaceConflictRestored, ToastKind.Success)
                com.tmplayer.platform.Background.scope.launch { runCatchingCancellable { com.tmplayer.data.ResumeSync.restoreBefore(settings) } }
            }
        }
        Action(
            s.settingsResumeSyncDelete,
            s.settingsResumeSyncDeleteDetail,
            TmIcons.Delete,
            end = RowEnd.None,
            titleColor = MaterialTheme.colorScheme.error,
            hue = TileHue.Red,
        ) {
            syncConfirm = Confirm(
                title = s.settingsResumeSyncDeleteTitle,
                message = s.settingsResumeSyncDeleteMessage,
                detail = null,
                confirmLabel = s.commonDelete,
            ) {
                scope.launch {
                    val deleted = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                        runCatchingCancellable { com.tmplayer.data.ResumeSync.turnOffAndDelete(settings) }.getOrDefault(false)
                    }
                    toast(if (deleted) s.settingsResumeSyncDeleted else s.settingsResumeSyncDeleteFailed, if (deleted) ToastKind.Success else ToastKind.Error)
                }
            }
        }
    }
    syncConfirm?.let { asked ->
        ConfirmDialog(
            title = asked.title,
            message = asked.message,
            detail = asked.detail,
            confirmLabel = asked.confirmLabel ?: s.commonClear,
            destructive = asked.destructive,
            onConfirm = {
                syncConfirm = null
                asked.action()
            },
            onDismiss = { syncConfirm = null },
        )
    }
    ProfileRows(state)
    // Last, under the card rather than in it: the one press here that ends the session. It asks first.
    SignOutButton(s.settingsSignOut) { confirmSignOut = true }
    if (confirmSignOut) SignOutDialog(state, onDismiss = { confirmSignOut = false })
}

/**
 * The profiles on this computer (HX88): Switch profile and Remove all accounts once there are two,
 * Add account while there is room (one profile too: it is how a second one is added). Each press
 * goes through the process's [com.tmplayer.ui.lock.ProfileFlow], which draws what it asks (the app
 * lock's PIN, the question while a video plays, the picker) over this page.
 */
@Composable
internal fun ProfileRows(state: ShellState) {
    val s = LocalStrings.current
    val flow = remember { com.tmplayer.desktop.profiles.DesktopProfiles.flow() }
    val list by remember(flow) {
        flow?.switcher?.profiles ?: kotlinx.coroutines.flow.MutableStateFlow(com.tmplayer.data.AccountRules.adopted(0L))
    }.collectAsState()
    val several = com.tmplayer.data.ProfilePicker.atLaunch(list)
    var confirmRemoveAll by remember { mutableStateOf(false) }
    val canAdd = flow?.switcher?.listUnread != true && com.tmplayer.data.AccountRules.canAdd(list)
    if (several || canAdd) Group(s.settingsSectionProfiles)
    if (several) {
        Action(s.profilesSwitchProfile, list.active?.shownName.orEmpty(), TmIcons.Person) { flow?.ask() }
    }
    if (canAdd) {
        Action(s.profilesAdd, s.profilesAddDetail(count = com.tmplayer.data.AccountRules.MAX), TmIcons.PersonAdd) { flow?.add() }
    }
    if (several) {
        Action(
            s.profilesRemoveAll,
            s.profilesRemoveAllDetail,
            TmIcons.Delete,
            titleColor = MaterialTheme.colorScheme.error,
            hue = SettingsHues.ofRow("remove_all_accounts", SettingsGroup.Accounts),
        ) { confirmRemoveAll = true }
    }
    if (confirmRemoveAll) {
        ConfirmDialog(
            title = s.profilesRemoveAllTitle,
            message = s.profilesRemoveAllBody,
            confirmLabel = s.profilesRemoveAll,
            destructive = true,
            onDismiss = { confirmRemoveAll = false },
            onConfirm = {
                confirmRemoveAll = false
                flow?.removeAll(deleteDownloads = false) { result ->
                    if (result is com.tmplayer.data.SignOutResult.SignedOut) {
                        java.awt.EventQueue.invokeLater {
                            state.showChatsUnasked()
                        }
                    }
                }
            },
        )
    }
}

/**
 * Downloads and data, under the storage rows (WP-08): the backup, to a file and back. Settings,
 * lists and resume points, never the Telegram sign in.
 */
@Composable
internal fun BackupRows(state: ShellState, version: String) {
    val s = LocalStrings.current
    val settings = state.settings
    val scope = rememberCoroutineScope()
    val toast = rememberToast()
    // A backup file picked, with what restoring it would change, while the prompt is up.
    var restorePlan by remember { mutableStateOf<RestorePlan?>(null) }
    val backups = remember(settings, state.watched, version) {
        BackupService(settings, state.watched, OnlineMetadata.current?.store, version, bookmarks = state.bookmarks)
    }
    Group(s.backupSection)
    Action(s.backupBackUp, s.backupBackUpDetail, TmIcons.Download) {
        scope.launch {
            val file = FilePicker.save(s.backupSaveTitle, backups.fileName(), "json") ?: return@launch
            val saved = withContext(Dispatchers.IO) { runCatchingCancellable { file.writeText(backups.export()) }.isSuccess }
            toast(if (saved) s.backupSavedTo(file.absolutePath) else s.backupFailed, if (saved) ToastKind.Success else ToastKind.Error)
        }
    }
    // A restore under way (WP-97): the row says so and does nothing when pressed again.
    val restoring by com.tmplayer.data.RestoreRun.running.collectAsState()
    Action(s.backupRestore, if (restoring) s.backupRestoring else s.backupRestoreDetail, TmIcons.Refresh, enabled = !restoring) {
        scope.launch {
            val file = FilePicker.open(s.backupPickTitle, "json") ?: return@launch
            val text = withContext(Dispatchers.IO) {
                // No backup comes near this; a video picked by mistake is not read whole.
                runCatching { file.takeIf { it.length() <= 32L * 1024 * 1024 }?.readText() }.getOrNull()
            }
            if (text == null) {
                toast(s.backupReadFailed, ToastKind.Error)
                return@launch
            }
            when (val read = backups.read(text)) {
                is BackupRead.Ok -> {
                    val plan = backups.plan(read.backup)
                    if (plan.nothing) toast(s.backupRestoreNothing) else restorePlan = plan
                }
                else -> BackupWords.refusal(read)?.let { toast(it) }
            }
        }
    }

    restorePlan?.let { plan ->
        ConfirmDialog(
            title = s.backupRestoreTitle,
            message = BackupWords.restoreMessage(plan),
            detail = s.backupRestoreUntouched,
            confirmLabel = s.backupRestoreConfirm,
            destructive = false,
            onConfirm = {
                restorePlan = null
                // Once at a time, off the window's thread, and the truth when it fails (RestoreRun); for
                // the profile open now, so a switch from the profile menu part way stops it (SEC2-04).
                com.tmplayer.data.RestoreRun.start(
                    work = { withContext(Dispatchers.IO) { backups.restore(plan.backup) } },
                ) { outcome ->
                    when (outcome) {
                        com.tmplayer.data.RestoreRun.Outcome.Done -> toast(s.backupRestored, ToastKind.Success)
                        com.tmplayer.data.RestoreRun.Outcome.Failed -> toast(s.backupRestoreFailed, ToastKind.Error)
                        com.tmplayer.data.RestoreRun.Outcome.AlreadyRunning -> Unit
                    }
                }
            },
            onDismiss = { restorePlan = null },
        )
    }
}

/** The row that opens Own keys and services, on Home and library and on Subtitles and audio. */
@Composable
private fun OwnKeysAction(id: String, onClick: () -> Unit) {
    val s = LocalStrings.current
    Action(s.settingsPageOwnKeys, s.settingsPageOwnKeysSummary, TmIcons.Lock, hue = SettingsHues.ofRow(id, SettingsGroup.OwnKeys), onClick = onClick)
}

/** The viewer's own keys and subtitle sources. */
@Composable
internal fun OwnKeysRows() {
    OnlineMetadataGroup(keys = true)
    OnlineSubtitlesGroup(keys = true)
}

/**
 * Help (WP-08): the tour, what is new, the ways to reach the developer, the keyboard sheet, and the
 * two pages under it, Redo setup choices and Troubleshooting.
 */
@Composable
internal fun HelpRows(state: ShellState, onOpenPage: (SettingsCategory) -> Unit) {
    val s = LocalStrings.current
    val settings = state.settings
    val scope = rememberCoroutineScope()
    var whatsNew by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf<com.tmplayer.data.FeedbackReport.Kind?>(null) }
    Action(s.settingsTour, s.settingsTourBody, TmIcons.Help) { scope.launch { settings.openTour() } }
    Action(s.settingsWhatsNew, s.settingsWhatsNewDetail(WhatsNew.VERSION), TmIcons.StarOutline) { whatsNew = true }
    Action(s.settingsChangelog, s.settingsChangelogDetail, TmIcons.List, end = RowEnd.External) {
        OpenExternal.browse(WhatsNew.CHANGELOG)
    }
    val inbox = com.tmplayer.data.FeedbackReports.available
    Action(s.settingsReportProblem, if (inbox) s.settingsReportProblemDetailInbox else s.settingsReportProblemDetail, TmIcons.Bug) {
        reporting = com.tmplayer.data.FeedbackReport.Kind.Problem
    }
    // HX64: an idea, written here with the inbox, else on GitHub's feature request page.
    Action(s.settingsRequestFeature, s.settingsRequestFeatureDetail, TmIcons.Send) {
        reporting = com.tmplayer.data.FeedbackReport.Kind.Feature
    }
    // The shell's keys, as the sheet "?" and F1 open (WP-51).
    Action(s.settingsKeyboardShortcuts, s.keysShellTitle, TmIcons.List) { state.shortcutsOpen = true }
    Action(s.settingsRedoSetupChoices, s.setupChoicesSummary, TmIcons.Checklist, hue = SettingsHues.ofRow("setup_choices", SettingsGroup.Help)) { onOpenPage(SettingsCategory.SetupChoices) }
    Action(s.settingsPageTroubleshooting, s.settingsPageTroubleshootingSummary, TmIcons.Logs, hue = SettingsHues.ofRow("troubleshooting", SettingsGroup.Help)) { onOpenPage(SettingsCategory.Troubleshooting) }

    if (whatsNew) WhatsNewPopup(onClose = { whatsNew = false })
    reporting?.let { kind -> FeedbackPopup(onClose = { reporting = null }, kind = kind) }
}

/**
 * Troubleshooting, under Help (WP-08): the proxy for a network where Telegram is blocked, the logs
 * to attach to a report, and for developers the name report.
 */
@Composable
internal fun TroubleshootingRows(state: ShellState) {
    val s = LocalStrings.current
    val settings = state.settings
    val scope = rememberCoroutineScope()
    val toast = rememberToast()
    val developerOptions by settings.developerOptions.collectAsState(initial = false)
    // A proxy (CP77), for a network where Telegram is blocked: the connecting help's own screen.
    val proxyOn by com.tmplayer.data.Td.proxyOn.collectAsState()
    Action(s.proxyTitle, if (proxyOn) s.proxyInUse else s.proxySettingsDetailOff, TmIcons.Wifi) {
        com.tmplayer.ui.connect.ProxyScreenState.open = true
    }
    // Beside the proxy (HX112): the viewer's own API ID, for a network that limits or blocks TMPlayer's.
    val pair by com.tmplayer.data.Td.apiPair.collectAsState()
    val pairLine = when {
        pair.damaged -> s.apiidDamagedEnter
        pair.pending -> s.apiidPending
        pair.inUse != null -> s.apiidInUseOwn(pair.inUse?.id.toString())
        else -> s.apiidBuiltIn
    }
    Action(s.apiidTitle, pairLine, TmIcons.Lock) {
        com.tmplayer.ui.connect.ApiIdScreenState.open = true
    }
    // The logs to attach to that report (CP59), scrubbed of names and ids before they are written.
    Action(s.logsSave, s.logsSaveDetail, TmIcons.Logs, end = RowEnd.None) {
        scope.launch {
            val lines = withContext(Dispatchers.IO) { DesktopLog.recentLines(LogExport.MAX_LINES) }
            if (lines.isEmpty()) {
                toast(s.logsEmpty)
                return@launch
            }
            val file = FilePicker.save(s.logsSaveTitle, LogExport.fileName(), "txt") ?: return@launch
            val saved = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    val known = LogExport.knownNames(settings, state.watched)
                    file.writeText(LogExport.report(desktopFeedbackFacts(), lines, known))
                }.isSuccess
            }
            toast(if (saved) s.logsSavedTo(file.absolutePath) else s.logsFailed, if (saved) ToastKind.Success else ToastKind.Error)
        }
    }
    // Developers only (see DevOptions): how the last chat's file names were read.
    if (developerOptions || DevOptions.forced) {
        Action(s.logsNameReport, s.logsNameReportDetail, TmIcons.Checklist, end = RowEnd.None) {
            scope.launch {
                val file = withContext(Dispatchers.IO) { runCatching { saveNameCheck() } }
                file.onSuccess { toast(if (it == null) s.logsNameReportEmpty else s.logsNameReportSaved(it.absolutePath)) }
                    .onFailure { toast(s.logsFailed, ToastKind.Error) }
            }
        }
    }
}

/**
 * About (WP-08): the version and its updates (only where this build updates itself), the licence
 * and notices, Support and About TMPlayer, and the privacy note at the end.
 */
@Composable
internal fun AboutRows(state: ShellState, version: String, onShowAbout: () -> Unit) {
    val s = LocalStrings.current
    val settings = state.settings
    val scope = rememberCoroutineScope()
    val toast = rememberToast()
    val notifyUpdates by settings.updateNotify.collectAsState(initial = true)
    val testVersions by settings.updateTestVersions.collectAsState(initial = false)
    var askTestVersions by remember { mutableStateOf(false) }
    val updateState by Updates.state.collectAsState()
    val supportCounters by settings.supportCounters.collectAsState(initial = SupportReminder.Counters())
    var supporting by remember { mutableStateOf(false) }

    state.extras.updates?.let { updates ->
        Group(s.settingsVersion)
        updateState.release?.let { offered ->
            Action(
                UpdateWords.settingsRow(offered),
                UpdateWords.youHave(version),
                TmIcons.Refresh,
                titleColor = Tone.caution,
                iconTint = Tone.caution,
            ) { state.updatePopup = true }
        }
        var checking by remember { mutableStateOf(false) }
        Action(
            s.settingsCheckUpdates,
            s.settingsAppVersion(version),
            TmIcons.Refresh,
            value = if (checking) s.settingsChecking else null,
            end = RowEnd.None,
            enabled = !checking,
        ) {
            checking = true
            scope.launch {
                updates.checkNow()
                checking = false
                // Anything to offer opens the popup, a skipped version included; the rest is a
                // sentence.
                when (val after = Updates.state.value) {
                    is UpdateState.Available -> state.updatePopup = true
                    is UpdateState.Failed -> {
                        toast(after.message)
                        Updates.dismiss()
                    }
                    else -> toast(s.settingsUpToDate(version), ToastKind.Success)
                }
            }
        }
        Toggle(s.settingsUpdateNotify, s.settingsUpdateNotifyDetail, notifyUpdates, icon = TmIcons.Bell) { on ->
            scope.launch { settings.setUpdateNotify(on) }
        }
        // GitHub pre-releases (RL1). On asks first, with what it means; off is not asked.
        Toggle(
            s.settingsTestVersions,
            if (testVersions) s.settingsTestVersionsOn else s.settingsTestVersionsOff,
            testVersions,
            icon = TmIcons.Warning,
        ) { on ->
            if (on) {
                askTestVersions = true
            } else {
                scope.launch {
                    settings.setUpdateTestVersions(false)
                    Updates.testVersionsSwitched(on = false, skipped = settings.updatePrefs.skippedVersion())
                }
            }
        }
    }
    if (askTestVersions) {
        ConfirmDialog(
            title = s.confirmTestVersionsTitle,
            message = s.confirmTestVersionsMessage,
            detail = s.confirmTestVersionsDetail,
            confirmLabel = s.confirmTurnOn,
            destructive = false,
            onConfirm = {
                askTestVersions = false
                scope.launch {
                    settings.setUpdateTestVersions(true)
                    Updates.testVersionsSwitched(on = true, skipped = settings.updatePrefs.skippedVersion())
                }
            },
            onDismiss = { askTestVersions = false },
        )
    }

    Action(s.settingsLawfulUse, s.settingsLawfulUseDetail, TmIcons.Gavel, end = RowEnd.External) {
        OpenExternal.browse(About.LEGAL)
    }
    // The sponsor sheet with one Close (S4a), never the shared clock; left out under the kids lock
    // or a PIN on the profile. The old window where no shell host is drawn (the render tests).
    val sponsor = com.tmplayer.ui.sponsor.LocalSponsor.current
    if (sponsor != null) {
        if (sponsor.available) {
            Action(
                if (supportCounters.supporter) About.SUPPORT_THANKS_TITLE else About.SUPPORT_TITLE,
                s.supportPlaceCard,
                TmIcons.Favorite,
                hue = com.tmplayer.ui.theme.TileHue.Pink,
            ) { sponsor.openFromSettings() }
        }
    } else if (SupportReminder.enabled) {
        Action(
            if (supportCounters.supporter) About.SUPPORT_THANKS_TITLE else About.SUPPORT_TITLE,
            s.settingsSupportDetail,
            TmIcons.Favorite,
            hue = com.tmplayer.ui.theme.TileHue.Pink,
        ) { supporting = true }
        // The occasional support notification's switch is on the Notifications page (CP76).
    }
    Action(s.settingsAbout, s.settingsAboutDetail(version), TmIcons.Info) { onShowAbout() }
    Text(
        s.settingsPrivacyNote,
        style = MaterialTheme.typography.bodyMedium,
        color = Tone.muted,
        modifier = Modifier.padding(start = SETTING_INSET, end = SETTING_INSET, top = 12.dp),
    )

    if (supporting) SupportPopup(onClose = { supporting = false }, onStarred = { Background.scope.launch { val _ = runCatchingCancellable { settings.markSupportStarred() }.logFailure("SettingsPages", "settings.markSupportStarred") } })
}

/**
 * Notifications (CP76): every system notification TMPlayer may post, one switch each, the phone's
 * page with the desktop's wording. Off but for the finished downloads until the viewer turns one
 * on; the checks behind them run while the app is open, minimised too (DesktopChecks).
 */
@Composable
internal fun NotificationRows(state: ShellState) {
    val s = LocalStrings.current
    val settings = state.settings
    val scope = rememberCoroutineScope()
    val supportCounters by settings.supportCounters.collectAsState(initial = SupportReminder.Counters())
    val rows = buildList {
        add(Triple(com.tmplayer.data.Notice.Downloads, s.settingsAlertDownloads, s.settingsAlertDownloadsDetail))
        add(Triple(com.tmplayer.data.Notice.NewEpisodes, s.settingsAlertEpisodes, s.settingsAlertEpisodesDetailDesktop))
        add(Triple(com.tmplayer.data.Notice.NewVideos, s.settingsNewVideos, s.settingsNewVideosDetailDesktop))
        add(Triple(com.tmplayer.data.Notice.MissingPieces, s.settingsAlertPieces, s.settingsAlertPiecesDetail))
        if (Updates.enabled) add(Triple(com.tmplayer.data.Notice.UpdateReady, s.settingsAlertUpdate, s.settingsAlertUpdateDetailDesktop))
        if (SupportReminder.enabled && !supportCounters.finished) {
            add(Triple(com.tmplayer.data.Notice.Support, s.settingsSponsorReminders, s.settingsSponsorRemindersDetail))
        }
    }
    for ((notice, title, detail) in rows) {
        val on by settings.noticeOn(notice).collectAsState(initial = notice.defaultOn)
        Toggle(title, detail, on, icon = TmIcons.Bell) { next ->
            scope.launch { settings.setNoticeOn(notice, next) }
        }
    }
}
