package com.tmplayer.data

import com.tmplayer.data.IntroRules.Decision
import org.junit.Assert.assertEquals
import org.junit.Test

/** The intro's show matrix (UR-10): first open on touch, again after the last sign out, nowhere else. */
class IntroRulesTest {

    private fun decide(
        form: DeviceForm = DeviceForm.Phone,
        seen: Boolean? = false,
        anySignedIn: Boolean? = false,
        afterLastSignOut: Boolean = false,
        demo: Boolean = false,
        ready: Boolean = false,
    ) = IntroRules.decide(form, seen, anySignedIn, afterLastSignOut, demo, ready)

    @Test
    fun `first open on a phone shows it`() = assertEquals(Decision.Show, decide())

    @Test
    fun `a television and the desktop never show it`() {
        for (form in listOf(DeviceForm.Tv, DeviceForm.Desktop)) {
            assertEquals(Decision.Skip, decide(form = form))
            assertEquals(Decision.Skip, decide(form = form, afterLastSignOut = true))
            assertEquals(Decision.Skip, decide(form = form, seen = null, anySignedIn = null))
        }
    }

    @Test
    fun `once seen it is not shown again`() = assertEquals(Decision.Skip, decide(seen = true))

    @Test
    fun `a device that has had an account signed in skips it, as adding an account does`() =
        assertEquals(Decision.Skip, decide(anySignedIn = true))

    @Test
    fun `signing out of the last profile shows it again although it was seen`() {
        assertEquals(Decision.Show, decide(seen = true, afterLastSignOut = true))
        // The device's flag not read yet: the sign out already decided.
        assertEquals(Decision.Show, decide(seen = null, afterLastSignOut = true))
    }

    @Test
    fun `signing out of one of several profiles opens the next, never the intro`() {
        assertEquals(Decision.Skip, decide(seen = true, anySignedIn = true, afterLastSignOut = true))
        assertEquals(Decision.Skip, decide(seen = false, anySignedIn = true, afterLastSignOut = true))
        assertEquals(Decision.Wait, decide(seen = true, anySignedIn = null, afterLastSignOut = true))
    }

    @Test
    fun `the demo and a ready sign in skip it`() {
        assertEquals(Decision.Skip, decide(demo = true))
        assertEquals(Decision.Skip, decide(ready = true))
        assertEquals(Decision.Skip, decide(ready = true, afterLastSignOut = true))
        assertEquals(Decision.Skip, decide(demo = true, afterLastSignOut = true))
    }

    @Test
    fun `flags not read yet wait rather than flash either screen`() {
        assertEquals(Decision.Wait, decide(seen = null))
        assertEquals(Decision.Wait, decide(anySignedIn = null))
        assertEquals(Decision.Wait, decide(seen = null, anySignedIn = null))
    }

    @Test
    fun `an update with a signed in profile and no intro_seen skips it and stores it as seen`() {
        // The old session adopted as a profile with no Telegram id yet; the device's mark says it
        // signed in.
        val signedIn = IntroRules.anySignedIn(profiles = false, bookOpen = true, mark = true)
        assertEquals(true, signedIn)
        assertEquals(Decision.Skip, decide(seen = false, anySignedIn = signedIn))
        assertEquals(true, IntroRules.markSeen(seen = false, anySignedIn = signedIn, ready = false))
        // A profile with a Telegram id counts alone, the mark not read yet.
        assertEquals(true, IntroRules.anySignedIn(profiles = true, bookOpen = true, mark = null))
    }

    @Test
    fun `signed in is unknown until both records are read, and false only when both say no`() {
        assertEquals(null, IntroRules.anySignedIn(profiles = false, bookOpen = true, mark = null))
        assertEquals(null, IntroRules.anySignedIn(profiles = null, bookOpen = true, mark = false))
        assertEquals(false, IntroRules.anySignedIn(profiles = false, bookOpen = true, mark = false))
        // No profile list on this platform: the mark decides.
        assertEquals(false, IntroRules.anySignedIn(profiles = null, bookOpen = false, mark = false))
        assertEquals(true, IntroRules.anySignedIn(profiles = null, bookOpen = false, mark = true))
        assertEquals(null, IntroRules.anySignedIn(profiles = null, bookOpen = false, mark = null))
    }

    @Test
    fun `intro_seen is stored once a profile exists or the sign in is done, and only once`() {
        assertEquals(true, IntroRules.markSeen(seen = false, anySignedIn = false, ready = true))
        assertEquals(false, IntroRules.markSeen(seen = true, anySignedIn = true, ready = true))
        assertEquals(false, IntroRules.markSeen(seen = null, anySignedIn = true, ready = false))
        assertEquals(false, IntroRules.markSeen(seen = false, anySignedIn = false, ready = false))
        assertEquals(false, IntroRules.markSeen(seen = false, anySignedIn = null, ready = false))
    }

    @Test
    fun `after a sign out the intro comes back only for the last profile on touch (UR-15)`() {
        assertEquals(IntroRules.Landing.Intro, IntroRules.afterSignOut(DeviceForm.Phone, profileLeft = false))
        assertEquals(IntroRules.Landing.SignIn, IntroRules.afterSignOut(DeviceForm.Tv, profileLeft = false))
        assertEquals(IntroRules.Landing.SignIn, IntroRules.afterSignOut(DeviceForm.Desktop, profileLeft = false))
        for (form in DeviceForm.entries) {
            assertEquals(IntroRules.Landing.NextProfile, IntroRules.afterSignOut(form, profileLeft = true))
        }
        // The landing feeds decide: the intro shows for the last sign out, even though seen.
        assertEquals(Decision.Show, decide(seen = true, afterLastSignOut = true))
    }
}
