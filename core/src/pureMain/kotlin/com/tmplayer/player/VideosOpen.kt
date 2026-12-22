package com.tmplayer.player

/**
 * Settings, Playback, "Videos open": which way up a player starts on a phone. The rotate button still
 * turns one video, and what it was turned to is carried to the next episode, never saved.
 */
enum class VideosOpen {
    Sideways,
    Follow,
    Upright,
    ;

    companion object {
        /** [Sideways] for nothing stored and for a word this version does not know. */
        fun from(stored: String?): VideosOpen = entries.firstOrNull { it.name == stored } ?: Sideways
    }
}
