package com.tmplayer.player

import android.app.Activity
import android.content.res.Configuration
import android.os.Bundle
import android.view.WindowManager
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The player window across a turn and a rebuild (2026-12-15): its brightness stays where the viewer
 * put it, and its refresh rate is held ([SteadyRefreshRate]) so a turn switches no display mode.
 * [Stand] does what PlayerActivity does with its window in onCreate and onSaveInstanceState; the
 * activity itself cannot start under Robolectric.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-port-xxhdpi")
class PlayerWindowSteadyTest {

    class Stand : Activity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            SteadyRefreshRate.hold(this)
            BrightnessCarry.restore(window, savedInstanceState)
        }

        override fun onSaveInstanceState(outState: Bundle) {
            super.onSaveInstanceState(outState)
            BrightnessCarry.save(window, outState)
        }
    }

    private fun setBrightness(activity: Activity, level: Float) {
        activity.window.attributes = activity.window.attributes.also { it.screenBrightness = level }
    }

    private fun turned(to: Int): Configuration = Configuration(org.robolectric.RuntimeEnvironment.getApplication().resources.configuration).also {
        it.orientation = to
        val w = it.screenWidthDp
        it.screenWidthDp = it.screenHeightDp
        it.screenHeightDp = w
    }

    @Test
    fun `the window's brightness and refresh rate are the same after a turn and back`() {
        val controller = Robolectric.buildActivity(Stand::class.java).setup()
        setBrightness(controller.get(), 0.3f)
        val held = controller.get().window.attributes.preferredDisplayModeId
        @Suppress("DEPRECATION")
        assertEquals("the current display's mode is asked for", controller.get().windowManager.defaultDisplay.mode.modeId, held)
        controller.configurationChange(turned(Configuration.ORIENTATION_LANDSCAPE))
        assertEquals(0.3f, controller.get().window.attributes.screenBrightness, 0f)
        assertEquals(held, controller.get().window.attributes.preferredDisplayModeId)
        controller.configurationChange(turned(Configuration.ORIENTATION_PORTRAIT))
        assertEquals(0.3f, controller.get().window.attributes.screenBrightness, 0f)
        assertEquals(held, controller.get().window.attributes.preferredDisplayModeId)
    }

    @Test
    fun `a rebuilt window opens at the viewer's brightness, before its first frame`() {
        val controller = Robolectric.buildActivity(Stand::class.java).setup()
        setBrightness(controller.get(), 0.42f)
        controller.recreate()
        assertEquals(0.42f, controller.get().window.attributes.screenBrightness, 0f)
    }

    @Test
    fun `a window following the system's brightness still follows it after a rebuild`() {
        val controller = Robolectric.buildActivity(Stand::class.java).setup()
        controller.recreate()
        assertEquals(
            WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE,
            controller.get().window.attributes.screenBrightness,
            0f,
        )
    }

    @Test
    fun `a saved value that is not a level is ignored`() {
        for (bad in listOf(Float.NaN, Float.POSITIVE_INFINITY, -0.5f, 0f, 1.5f, Float.MAX_VALUE)) {
            val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
            BrightnessCarry.restore(activity.window, Bundle().apply { putFloat("player_window_brightness", bad) })
            assertEquals("$bad", WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE, activity.window.attributes.screenBrightness, 0f)
        }
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        BrightnessCarry.restore(activity.window, Bundle().apply { putString("player_window_brightness", "bright") })
        BrightnessCarry.restore(activity.window, null)
        assertEquals(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE, activity.window.attributes.screenBrightness, 0f)
    }

    @Test
    fun `the corner window lets the rate go and keeps the brightness`() {
        val activity = Robolectric.buildActivity(Stand::class.java).setup().get()
        setBrightness(activity, 0.3f)
        SteadyRefreshRate.release(activity.window)
        assertEquals(0, activity.window.attributes.preferredDisplayModeId)
        assertEquals(0.3f, activity.window.attributes.screenBrightness, 0f)
    }

    // ---- the mode chosen --------------------------------------------------------------------

    private fun mode(id: Int, hz: Float, w: Int = 1080, h: Int = 2400) = SteadyRefreshRate.Mode(id, w, h, hz)

    @Test
    fun `the fastest mode at the current resolution, as on the POCO F5`() {
        val modes = listOf(mode(4, 60f), mode(5, 120f), mode(6, 90f))
        assertEquals(5, SteadyRefreshRate.pick(mode(4, 60f), modes))
        assertEquals(5, SteadyRefreshRate.pick(mode(5, 120f), modes))
    }

    @Test
    fun `never a mode of another resolution`() {
        val modes = listOf(mode(1, 60f), mode(2, 60f, 1440, 3200), mode(3, 120f, 1440, 3200))
        assertEquals(1, SteadyRefreshRate.pick(mode(1, 60f), modes))
    }

    @Test
    fun `garbage modes and no modes ask for nothing`() {
        assertEquals(0, SteadyRefreshRate.pick(null, listOf(mode(1, 60f))))
        assertEquals(0, SteadyRefreshRate.pick(mode(1, 60f), emptyList()))
        assertEquals(0, SteadyRefreshRate.pick(mode(1, 60f, 0, 0), listOf(mode(1, 60f, 0, 0))))
        val junk = listOf(mode(7, Float.NaN), mode(8, Float.POSITIVE_INFINITY), mode(9, -120f), mode(0, 144f), mode(-3, 240f))
        assertEquals(0, SteadyRefreshRate.pick(mode(1, 60f), junk))
        assertEquals(1, SteadyRefreshRate.pick(mode(1, 60f), junk + mode(1, 60f)))
    }

    @Test
    fun `never faster than the viewer's own peak refresh rate`() {
        val modes = listOf(mode(4, 60.000004f), mode(5, 120.00001f), mode(6, 90f))
        val now = mode(4, 60.000004f)
        assertEquals(4, SteadyRefreshRate.pick(now, modes, peak = 60f))
        assertEquals(6, SteadyRefreshRate.pick(now, modes, peak = 90f))
        assertEquals(5, SteadyRefreshRate.pick(now, modes, peak = 120f))
        assertEquals("a cap under every mode asks for nothing", 0, SteadyRefreshRate.pick(now, modes, peak = 30f))
        for (none in listOf(null, Float.NaN, Float.POSITIVE_INFINITY, 0f, -60f)) {
            assertEquals("cap $none is no cap", 5, SteadyRefreshRate.pick(now, modes, peak = none))
        }
    }

    // ---- PlayerActivity's side, read from the source (the activity cannot start under Robolectric) ----

    private val source: String by lazy {
        val here = java.io.File("src/main/java/com/tmplayer/player/PlayerActivity.kt")
        (if (here.exists()) here else java.io.File("app/${here.path}")).readText()
    }

    private fun body(start: String): String {
        org.junit.Assert.assertTrue("$start is in PlayerActivity", start in source)
        return source.substringAfter(start).substringBefore("\n    }\n")
    }

    @Test
    fun `the hold goes with a stopped player, the corner window, a split screen and casting, and comes back on resume`() {
        val rule = body("private fun steadyRate() {")
        for (part in listOf("Lifecycle.State.RESUMED", "!inPictureInPicture", "isInPictureInPictureMode", "isInMultiWindowMode", "cast?.casting != true")) {
            org.junit.Assert.assertTrue(part, part in rule)
        }
        for (hook in listOf(
            "override fun onResume() {",
            "override fun onStop() {",
            "override fun onMultiWindowModeChanged(",
            "override fun onConfigurationChanged(newConfig: Configuration) {",
            "override fun onCasting(casting: Boolean) {",
        )) {
            org.junit.Assert.assertTrue("$hook asks steadyRate()", "steadyRate()" in body(hook))
        }
        org.junit.Assert.assertTrue("steadyRate()" in source.substringAfter("override fun onPictureInPictureModeChanged(").substringBefore("\n    }\n"))
        org.junit.Assert.assertFalse("nothing holds the rate around the rule", "SteadyRefreshRate.hold(this)" in source.replace(rule, ""))
    }

    @Test
    fun `the remembered brightness never overwrites a carried or dragged level`() {
        val remembered = source.substringAfter("if (touchPrefs.rememberBrightness").substringBefore("renderControlsTitle()")
        org.junit.Assert.assertTrue("saved >= TouchPrefs.BRIGHTNESS_MIN && window.attributes.screenBrightness < 0f" in remembered)
        val create = source.substringAfter("override fun onCreate(savedInstanceState: Bundle?) {").substringBefore("setContentView(R.layout.activity_player)")
        org.junit.Assert.assertTrue("restored before the first frame", "BrightnessCarry.restore(window, savedInstanceState)" in create)
    }
}
