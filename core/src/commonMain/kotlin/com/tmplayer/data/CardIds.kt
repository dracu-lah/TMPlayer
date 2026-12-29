package com.tmplayer.data

/**
 * The ids of the informational cards a viewer can close with a close button, as stored by
 * [SettingsStore.dismissCard]. The older cards keep their own flags (the device card, the first
 * video tip, the online metadata note); a new card gets an id here instead of a key of its own.
 */
object CardIds {
    /** Home's "TMPlayer is moving to org.tmplayer" card (GitHub build, phone). */
    const val MIGRATION = "migration"

    /** Home's "animations and effects are all on" card, on a weak device. */
    const val EFFECTS_WEAK = "effects_weak"

    /** Home's "Fast mode is on" card, shown once. */
    const val FAST_MODE = "fast_mode"

    /** Home's "TMPlayer is on Google Play" card (GitHub build), shown once. */
    const val PLAY_LISTED = "play_listed"

    /** Home's "star a chat" card under the rows. */
    const val FAVOURITES_HINT = "favourites_hint"

    /** The Notifications page's "notifications are off" card. Revived once they are on again. */
    const val NOTIFICATIONS_OFF = "notifications_off"

    /** Permanent explanatory lines (DismissibleNote), one id each. */
    const val NOTE_SORT_LOADED = "note_sort_loaded"
    const val NOTE_SELF_DESTRUCT = "note_self_destruct"
    const val NOTE_SELECTION_MIX = "note_selection_mix"
    const val NOTE_NOT_IN_CHAT = "note_not_in_chat"
    const val NOTE_AUTO_SAVED = "note_auto_saved"
    const val NOTE_FROM_NAME = "note_from_name"
    const val NOTE_EPISODES_GESTURE = "note_episodes_gesture"
}
