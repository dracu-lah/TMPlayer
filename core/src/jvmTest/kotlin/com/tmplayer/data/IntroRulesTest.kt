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
}
