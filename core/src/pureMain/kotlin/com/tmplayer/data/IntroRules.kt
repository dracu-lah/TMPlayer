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

    /**
     * Whether a profile on this device has signed in, from both records of it: the profile list
     * ([profiles], a profile with a Telegram id) and the device's signed in mark ([mark], set on
     * every ready sign in since HX23 and cleared by Sign out). An update from a version before
     * profiles adopts the old session as a profile with no Telegram id until it is ready again, so
     * the mark is what keeps the intro from such a viewer. Null while either is still being read.
     *
     * @param bookOpen the profile list exists on this platform; without it only the mark counts.
     */
    fun anySignedIn(profiles: Boolean?, bookOpen: Boolean, mark: Boolean?): Boolean? = when {
        profiles == true || mark == true -> true
        mark == null || (bookOpen && profiles == null) -> null
        else -> false
    }

    /**
     * Whether to store `intro_seen` now without the intro: once a profile exists or Telegram is
     * ready, so a later open never has to wait on the profile list to know the intro is done.
     */
    fun markSeen(seen: Boolean?, anySignedIn: Boolean?, ready: Boolean): Boolean =
        seen == false && (anySignedIn == true || ready)

    /** Where the shell lands once a sign out went through (UR-15, D24). */
    enum class Landing {
        /** The intro, then the sign in: touch, no profile left signed in. */
        Intro,

        /** Straight to the sign in: a television or the desktop, no profile left signed in. */
        SignIn,

        /** Another profile opened in its place: its Home (or the picker with two or more left). */
        NextProfile,
    }

    /**
     * The landing after a sign out of the open profile. [profileLeft] is whether another profile
     * opened in its place; only signing out of the last one brings the intro back, and only on touch.
     * The answer is what [decide]'s `afterLastSignOut` is set from: true only for [Landing.Intro].
     */
    fun afterSignOut(form: DeviceForm, profileLeft: Boolean): Landing = when {
        profileLeft -> Landing.NextProfile
        form == DeviceForm.Phone -> Landing.Intro
        else -> Landing.SignIn
    }
}
