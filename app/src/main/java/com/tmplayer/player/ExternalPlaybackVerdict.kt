package com.tmplayer.player

/**
 * The player's "may this video leave Telegram's hands" answer ([savable]: null until known), and the
 * same answer told to the screen's other outlets each time it changes (SEC2-01). On iOS the engine's
 * AirPlay (Control Center's and the lock screen's route button, not only the More panel's row) is
 * allowed only while this is true: a chat that restricts saving, or one not yet asked, never plays on
 * another screen. Android has nothing to tell and answers with a no-op.
 */
internal class ExternalPlaybackVerdict(private val tell: (Boolean) -> Unit) {
    var savable: Boolean? = null
        set(value) {
            field = value
            tell(value == true)
        }
}

/**
 * The one rule for every way a video leaves TMPlayer's own player: Chromecast, DLNA, another app
 * and AirPlay (LG5). Allowed only when Telegram has said the chat lets the video be saved; a chat
 * that restricts it, a lookup that failed and a lookup not answered yet all stay local (fail closed).
 */
internal object HandOffGate {
    /** [carriedProtected]: the intent already said the chat restricts saving. [lookup]: [com.tmplayer.data.Td.mayHandOff]'s answer, null when not asked yet. */
    fun allowed(carriedProtected: Boolean, lookup: Boolean?): Boolean = !carriedProtected && lookup == true

    /** A cast that is running must end, and the video plays here, once the answer is no. */
    fun mustStopCast(casting: Boolean, allowed: Boolean): Boolean = casting && !allowed
}
