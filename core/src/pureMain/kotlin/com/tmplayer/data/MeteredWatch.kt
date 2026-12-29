package com.tmplayer.data

/** What [MeteredWatch] says to do with a stream that is open. */
enum class MeteredStep {
    /** Leave things as they are. */
    Nothing,

    /** Pause, stop fetching and put the mobile data question up. */
    Ask,

    /** Pause, stop fetching and say the video waits for Wi-Fi. */
    Hold,

    /** What this watch paused may go on. */
    GoOn,
}

/**
 * "On mobile data" for a video already playing: [MeteredPolicy] is asked once, at the opening, and
 * a phone that leaves Wi-Fi afterwards would otherwise go on streaming without a word.
 */
object MeteredWatch {

    /** How long the line has to stay metered, so a short handover between networks asks nothing. */
    const val SETTLE_MS = 2_000L

    fun step(
        metered: Boolean,
        /** False with no network at all, where the system calls the line unmetered too. */
        online: Boolean,
        setting: MobileData,
        fileWhole: Boolean,
        agreed: Boolean,
        sizeBytes: Long,
        casting: Boolean,
        television: Boolean,
        /** How long [metered] has been true without a break. */
        meteredForMs: Long,
        /** Whether this watch has the stream paused now. A pause of the viewer's own is not it. */
        held: Boolean,
    ): MeteredStep {
        // Losing the last network is not Wi-Fi: what is held waits until something can be told.
        if (held && !metered) return if (online) MeteredStep.GoOn else MeteredStep.Nothing
        val rest = if (held) MeteredStep.GoOn else MeteredStep.Nothing
        if (television || casting || fileWhole || !metered) return rest
        if (!held && meteredForMs < SETTLE_MS) return MeteredStep.Nothing
        val decision = MeteredPolicy.decide(
            metered = true,
            wifiOnly = setting.blocks,
            alreadyDownloaded = false,
            warnedThisSession = agreed,
            sizeBytes = sizeBytes,
            asks = setting.asks,
        )
        return when (decision) {
            MeteredDecision.Allow -> rest
            MeteredDecision.Warn -> MeteredStep.Ask
            MeteredDecision.Block -> MeteredStep.Hold
        }
    }
}
