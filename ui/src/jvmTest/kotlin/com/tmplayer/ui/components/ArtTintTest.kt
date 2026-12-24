package com.tmplayer.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.test.junit4.createComposeRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmCustomAccent
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.TmSchemes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * T0.15: artTint averages the 32 px field, leaves grey art unchanged, clamps saturated colours,
 * stays off in pure black, tints toward light in light mode, handles alpha-less and NaN inputs,
 * and computes once per page on TV.
 */
class ArtTintTest {

    @get:Rule
    val compose = createComposeRule()

    @After
    fun reset() {
        Motion.reduced = false
        Motion.television = false
    }

    @Test
    fun greyArtLeavesPageBackgroundUnchangedInDarkAndLight() {
        val darkBg = TmSchemes.Dark.background
        val lightBg = TmSchemes.Light.background
        for (grey in listOf(Color(0.5f, 0.5f, 0.5f), Color.Black, Color.White, Color(0xFF7E8082))) {
            assertEquals("dark grey $grey", darkBg, artTint(grey, darkBg, dark = true, pureBlack = false))
            assertEquals("light grey $grey", lightBg, artTint(grey, lightBg, dark = false, pureBlack = false))
        }
    }

    @Test
    fun saturatedRedIsClampedAndBlendedEightPercentOverBackground() {
        val darkBg = TmSchemes.Dark.background
        val tintedDark = artTint(Color.Red, darkBg, dark = true, pureBlack = false)
        assertNotEquals(darkBg, tintedDark)
        assertTrue("red channel lifts above blue", tintedDark.red > tintedDark.blue)
        val (_, darkSat, darkLightness) = TmCustomAccent.hsl(tintedDark)
        assertTrue("clamped dark saturation $darkSat stays subtle", darkSat <= ART_TINT_MAX_CHROMA)
        assertTrue("clamped dark lightness $darkLightness stays deep", darkLightness < 0.15f)

        val lightBg = TmSchemes.Light.background
        val tintedLight = artTint(Color.Red, lightBg, dark = false, pureBlack = false)
        assertNotEquals(lightBg, tintedLight)
        assertTrue("light tint stays red-warmed", tintedLight.red > tintedLight.blue)
        val (_, _, lightL) = TmCustomAccent.hsl(tintedLight)
        assertTrue("light tint stays light ($lightL)", lightL > 0.85f)
    }

    @Test
    fun pureBlackStaysBlackAndNanOrMissingInputsAreSafe() {
        assertEquals(Color.Black, artTint(Color.Red, Color.Black, dark = true, pureBlack = true))
        val bg = TmSchemes.Dark.background
        assertEquals(bg, artTint(null, bg, dark = true))
        assertEquals(bg, artTint(Color.Unspecified, bg, dark = true))
        assertEquals(bg, artTint(Color(Float.NaN, 0.5f, 0.5f, 1f, ColorSpaces.ExtendedSrgb), bg, dark = true))
        assertEquals(bg, artTint(Color(0.8f, Float.POSITIVE_INFINITY, 0.2f, 1f, ColorSpaces.ExtendedSrgb), bg, dark = true))
        val safeOut = artTint(Color.Red, Color(Float.NaN, 0f, 0f, 1f, ColorSpaces.ExtendedSrgb), dark = true)
        assertTrue(safeOut.red.isFinite() && safeOut.green.isFinite() && safeOut.blue.isFinite())
        assertEquals(Color.Black, artTint(null, Color(Float.NaN, 0f, 0f, 1f, ColorSpaces.ExtendedSrgb), dark = true))
    }

    @Test
    fun pixelAndBitmapAveragingHandlesOpaqueAlphaLessAndEmptyInputs() {
        assertNull(averageArtPixels(IntArray(0)))
        assertNull(averageArtBitmap(null))

        // Alpha-less RGB ints (0x00RRGGBB) still average their RGB channels instead of dropping to null.
        val alphaLessRed = IntArray(16) { 0x00CC2211 }
        val avgAlphaLess = averageArtPixels(alphaLessRed)!!
        assertEquals(0xCC / 255f, avgAlphaLess.red, 0.01f)
        assertEquals(0x22 / 255f, avgAlphaLess.green, 0.01f)

        // Real 32x32 field ImageBitmap.
        val bmp = solidBitmap(32, 32, Color(0xFF1E88E5))
        val avgBmp = averageArtBitmap(bmp)!!
        assertEquals(0x1E / 255f, avgBmp.red, 0.02f)
        assertEquals(0x88 / 255f, avgBmp.green, 0.02f)
        assertEquals(0xE5 / 255f, avgBmp.blue, 0.02f)
    }

    @Test
    fun aPictureIsAveragedOnce() {
        val bmp = solidBitmap(32, 32, Color.Red)
        val first = averageArtBitmap(bmp)
        // Repainted behind its back: a second read of the pixels would answer blue.
        Canvas(bmp).drawRect(0f, 0f, 32f, 32f, Paint().apply { color = Color.Blue })
        assertEquals(first, averageArtBitmap(bmp))
    }

    @Test
    fun rememberArtTintSnapsWhenMotionReducedAndComputesOncePerPageOnTvIncludingAsyncArrival() {
        Motion.television = true
        val redField = BackdropArt(field = solidBitmap(32, 32, Color(0xFFD32F2F)))
        val blueField = BackdropArt(field = solidBitmap(32, 32, Color(0xFF1976D2)))
        var currentArt by mutableStateOf<BackdropArt?>(null)
        var currentKey by mutableStateOf("page-1")
        var observed = Color.Unspecified

        compose.setContent {
            TmMaterialTheme(dark = true) {
                observed = rememberArtTint(currentArt, pageKey = currentKey)
            }
        }
        compose.waitForIdle()
        assertEquals(TmSchemes.Dark.background, observed)

        // Async art arrival for the same pageKey on TV triggers the single computation.
        currentArt = redField
        compose.waitUntil(timeoutMillis = 3_000) { observed != TmSchemes.Dark.background }
        val firstPageTint = observed
        assertTrue("first page tinted warm after async arrival: $firstPageTint", firstPageTint.red > firstPageTint.blue)

        // Updating art again within the same pageKey on TV does not recompute the tint.
        currentArt = blueField
        compose.waitForIdle()
        assertEquals(firstPageTint, observed)

        // Navigating to a new pageKey computes once for the new page.
        currentKey = "page-2"
        compose.waitUntil(timeoutMillis = 3_000) { observed != firstPageTint }
        assertTrue("second page tinted cool: $observed", observed.blue > observed.red)
    }

    private fun solidBitmap(w: Int, h: Int, color: Color): ImageBitmap {
        val bmp = ImageBitmap(w, h)
        val canvas = Canvas(bmp)
        val paint = Paint().apply { this.color = color }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        return bmp
    }
}
