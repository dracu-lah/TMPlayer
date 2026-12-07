package com.tmplayer.ui.settings

import com.tmplayer.data.PlayerEngine
import com.tmplayer.i18n.Strings
import com.tmplayer.player.EngineAdvice
import com.tmplayer.player.EngineAdviceReason

/*
 * The words for the recommended engine ([com.tmplayer.player.EngineAdvisor]): one place, so the
 * first run's step, Settings' engine row and the desktop's row say the same thing.
 */

/** The engine's own name, which is the same in every language. */
fun Strings.adviceEngineName(engine: PlayerEngine): String = when (engine) {
    PlayerEngine.ExoPlayer -> settingsEngineExoplayer
    PlayerEngine.Vlc -> settingsEngineVlc
    PlayerEngine.Mpv -> playerEngineMpv
    PlayerEngine.System -> playerEngineSystem
}

/** One sentence: why [reason] makes the recommended engine the right one for this device. */
fun Strings.adviceReason(reason: EngineAdviceReason): String = when (reason) {
    EngineAdviceReason.Light -> settingsEngineReasonLight
    EngineAdviceReason.Capable -> settingsEngineReasonCapable
    EngineAdviceReason.KnownVlc -> settingsEngineReasonKnownVlc
    EngineAdviceReason.KnownExo -> settingsEngineReasonKnownExo
    EngineAdviceReason.HistoryVlc -> settingsEngineReasonHistoryVlc
    EngineAdviceReason.VlcMissing -> settingsEngineReasonVlcMissing
    EngineAdviceReason.VlcCrashed -> settingsEngineReasonVlcCrashed
    EngineAdviceReason.DesktopMpv -> settingsEngineReasonDesktopMpv
}

/** "Recommended for this device: ExoPlayer. ExoPlayer is the lightest..." for a settings row. */
fun Strings.adviceLine(advice: EngineAdvice): String =
    settingsEngineRecommendedLine(engine = adviceEngineName(advice.engine), reason = adviceReason(advice.reason))
