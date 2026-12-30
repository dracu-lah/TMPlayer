package com.tmplayer.ui.browse

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.createComposeRule
import com.tmplayer.data.Effects
import com.tmplayer.ui.components.BackdropArt
import com.tmplayer.ui.components.BackdropSource
import com.tmplayer.ui.components.Cover
import org.junit.Rule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmSchemes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Home carousel's turn: its order, what it passes over, its tint and its figures. */
class CarouselTurnTest {

    private val keys = listOf("a", "b", "c")

    @Test
    fun thePagesComeInOrderAndRound() {
        val pictures = HeroPictures()
        assertEquals("b", pictures.next(keys, "a"))
        assertEquals("a", pictures.next(keys, "c"))
        // A page gone in a refill counts as the first.
        assertEquals("b", pictures.next(keys, "gone"))
    }

    @Test
    fun aPageWhosePictureFailedSkipsItsTurn() {
        val pictures = HeroPictures()
        pictures.failed("b")
        assertEquals("c", pictures.next(keys, "a"))
        pictures.failed("c")
        assertEquals("a", pictures.next(keys, "b"))
        // Every other page failed: the carousel stays.
        assertNull(pictures.next(keys, "a"))
    }

    @Test
    fun aPictureThatCameAfterAllIsNotFailedAndALateTimeoutDoesNotFailAReadyOne() {
        val pictures = HeroPictures()
        assertFalse(pictures.isReady("b"))
        pictures.failed("b")
        pictures.ready("b")
        pictures.failed("b")
        assertTrue(pictures.isReady("b"))
        assertEquals("b", pictures.next(keys, "a"))
    }

    @Test
    fun noOtherPageNoStep() {
        assertEquals(0, turnStep(1, 0) { false })
        assertEquals(0, turnStep(0, 0) { false })
        assertEquals(2, turnStep(3, 2) { it == 0 })
    }

    @Test
    fun fullSubtleAndOff() {
        val full = HeroTurnMotion.of(Effects.Full)
        assertEquals(HeroTurnMotion(Motion.Medium, 50, Motion.Medium, Motion.Medium), full)
        val subtle = HeroTurnMotion.of(Effects.Subtle)
        assertEquals(0, subtle.wordsLagMs)
        // The tint changes with the short fade.
        assertEquals(subtle.pictureMs, subtle.tintMs)
        assertEquals(Motion.Short, subtle.pictureMs)
        assertEquals(HeroTurnMotion(0, 0, 0, 0), HeroTurnMotion.of(Effects.Off))
        // The system's "remove animations" wins over the setting.
        assertEquals(HeroTurnMotion.of(Effects.Off), HeroTurnMotion.of(Motion.shown(Effects.Full, systemStill = true)))
    }

    @Test
    fun theWordsReadOnEveryTint() {
        val steps = listOf(0f, 0.25f, 0.5f, 0.75f, 1f)
        val colours = steps.flatMap { r -> steps.flatMap { g -> steps.map { b -> Color(r, g, b) } } }
        for (scheme in listOf(TmSchemes.Dark, TmSchemes.Light, TmSchemes.Black)) {
            for (picture in colours) {
                val page = heroGround(picture, scheme.background)
                for (ink in listOf(scheme.onBackground, scheme.onSurfaceVariant)) {
                    assertTrue("$ink on $page from $picture", contrast(ink, page) >= 4.5f)
                }
            }
        }
    }

    @Test
    fun theHeadingReadsOnEveryGlow() {
        val steps = listOf(0f, 0.25f, 0.5f, 0.75f, 1f)
        val colours = steps.flatMap { r -> steps.flatMap { g -> steps.map { b -> Color(r, g, b) } } }
        for (scheme in listOf(TmSchemes.Dark, TmSchemes.Light, TmSchemes.Black)) {
            for (picture in colours) {
                val glow = heroGlowColour(picture, scheme.background)
                assertTrue("on $glow from $picture", contrast(scheme.onBackground, glow) >= 4.5f)
            }
        }
        assertEquals(TmSchemes.Dark.background, heroGlowColour(null, TmSchemes.Dark.background))
    }

    @Test
    fun aColourIsKeptPerPicture() {
        val one = ImageBitmap(2, 2)
        val two = ImageBitmap(2, 2)
        HeroTints.keep(one, Color.Red)
        assertTrue(HeroTints.has(one))
        assertFalse(HeroTints.has(two))
        assertEquals(Color.Red, HeroTints.of(one))
    }

    @Test
    fun theColoursKeptHoldNoPictureAlive() {
        var picture: ImageBitmap? = ImageBitmap(64, 64)
        val seen = java.lang.ref.WeakReference(picture)
        HeroTints.keep(picture!!, Color.Red)
        @Suppress("UNUSED_VALUE")
        run { picture = null }
        repeat(50) {
            if (seen.get() == null) return
            System.gc()
            Thread.sleep(10)
        }
        assertNull(seen.get())
    }

    @Test
    fun aCoveredPictureCountsAsReady() {
        // Covered art is the softened preview alone: a picture to fetch, and none that will come.
        val source = BackdropSource(null, 7, Cover("x", null, 0))
        assertTrue(heroPictureReady(source, BackdropArt(), covered = true))
        assertFalse(heroPictureReady(source, BackdropArt(), covered = false))
        assertFalse(heroPictureReady(source, null, covered = true))
    }

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aFailedPageIsTriedAgain() {
        lateinit var pictures: HeroPictures
        compose.setContent { pictures = rememberHeroPictures(keys) }
        compose.waitForIdle()
        compose.runOnIdle {
            pictures.failed("b")
        }
        compose.waitForIdle()
        assertEquals("c", pictures.next(keys, "a"))
        compose.mainClock.advanceTimeBy(HERO_RETRY_MS + 1_000)
        compose.waitForIdle()
        assertEquals("b", pictures.next(keys, "a"))
    }

    private fun contrast(a: Color, b: Color): Float {
        val (high, low) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (high + 0.05f) / (low + 0.05f)
    }
}
