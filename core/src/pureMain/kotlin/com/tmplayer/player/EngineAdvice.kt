package com.tmplayer.player

import com.tmplayer.data.PlayerEngine

/** Why an engine is recommended for this device, as a key the screens turn into one line of text. */
enum class EngineAdviceReason(val key: String) {
    /** A television, a stick or a phone with little memory: ExoPlayer is the lightest. */
    Light("light"),

    /** A capable phone or tablet with nothing known against it: ExoPlayer is the smoothest. */
    Capable("capable"),

    /** The known device list says this device plays better in VLC. */
    KnownVlc("known_vlc"),

    /** The known device list says this device plays better in ExoPlayer. */
    KnownExo("known_exo"),

    /** ExoPlayer failed to decode here before and VLC never did. */
    HistoryVlc("history_vlc"),

    /** VLC would help here, but this build or device has no VLC: ExoPlayer plays everything. */
    VlcMissing("vlc_missing"),

    /** VLC stopped unexpectedly on this device before: ExoPlayer is the safe pick. */
    VlcCrashed("vlc_crashed"),

    /** A computer: mpv is the engine TMPlayer plays with there. */
    DesktopMpv("desktop_mpv"),
}

/** The engine Automatic would pick for this device, and why. */
data class EngineAdvice(val engine: PlayerEngine, val reason: EngineAdviceReason)

/**
 * The recommended engine for a device (first run step, Settings and the desktop's row): exactly what
 * [EngineSelector.choose] picks under Automatic, so there is one decision, with a reason the
 * screens can say. Never decides anything itself; the 3D view, the viewer's choice and a pick in the player are not
 * inputs, as the recommendation is about the device, not a video.
 */
object EngineAdvisor {

    /**
     * [input] is the device as [EngineSelector] sees it (facts, history, VLC loaded, crashes);
     * [light] says the device is a television or has little memory (the app's low end probe).
     */
    fun recommend(input: EngineInput, light: Boolean): EngineAdvice {
        val decision = EngineSelector.choose(input.copy(choice = EngineChoice.Automatic, stereo3d = false, pick = null))
        val reason = when (decision.reason) {
            EngineReason.KnownDevice -> if (decision.engine == PlayerEngine.Vlc) EngineAdviceReason.KnownVlc else EngineAdviceReason.KnownExo
            EngineReason.DeviceHistory -> EngineAdviceReason.HistoryVlc
            EngineReason.VlcUnavailable -> EngineAdviceReason.VlcMissing
            EngineReason.VlcCrashed -> EngineAdviceReason.VlcCrashed
            else -> if (!input.vlcAvailable) EngineAdviceReason.VlcMissing else if (light) EngineAdviceReason.Light else EngineAdviceReason.Capable
        }
        return EngineAdvice(decision.engine, reason)
    }

    /**
     * The desktop's recommendation: it plays through libmpv, with no [EngineSelector] decision to
     * make (the selector chooses between Android's engines), so the answer is mpv.
     */
    fun forDesktop(): EngineAdvice = EngineAdvice(PlayerEngine.Mpv, EngineAdviceReason.DesktopMpv)
}
