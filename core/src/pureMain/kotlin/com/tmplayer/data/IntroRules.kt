package com.tmplayer.data

/**
 * Whether the intro carousel (UR-10) comes before the sign in: on a phone, a tablet and an iPhone,
 * on the first open of the app and again after signing out of the last profile; never on a
 * television or the desktop, never once Telegram is ready, never in the reviewer demo, never after
 * adding an account (a profile on this device has signed in before).
 */
object IntroRules {

    /** [Wait] while the stored flags are still being read, so neither screen flashes first. */
    enum class Decision { Wait, Show, Skip }

    /**
     * @param form the kind of screen; only [DeviceForm.Phone] (touch) has the intro.
     * @param seen the device's `intro_seen`, kept by sign out; null while not read.
     * @param anySignedIn a profile on this device has signed in; null while the list is not read.
     * @param afterLastSignOut the viewer has just signed out (one shot, set by the sign out flow):
     *   shown again even though [seen], once no profile is left signed in, so signing out of one of
     *   several profiles, which opens the next, never shows it.
     * @param demo the reviewer demo is running.
     * @param ready Telegram's sign in is done.
     */
    fun decide(
        form: DeviceForm,
        seen: Boolean?,
        anySignedIn: Boolean?,
        afterLastSignOut: Boolean,
        demo: Boolean,
        ready: Boolean,
    ): Decision = when {
        form != DeviceForm.Phone || ready || demo -> Decision.Skip
        anySignedIn == null -> Decision.Wait
        anySignedIn -> Decision.Skip
        afterLastSignOut -> Decision.Show
        seen == null -> Decision.Wait
        seen -> Decision.Skip
        else -> Decision.Show
    }
}
