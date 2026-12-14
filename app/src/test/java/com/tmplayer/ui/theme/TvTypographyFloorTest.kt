package com.tmplayer.ui.theme

import androidx.compose.material3.Typography as M3Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.isUnspecified
import androidx.tv.material3.ColorScheme as TvColorScheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme as tvDefaultDarkColorScheme
import androidx.tv.material3.lightColorScheme as tvDefaultLightColorScheme
import com.tmplayer.data.Accent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WP-04: nothing on a television is under 14 sp, body is 16 sp, a title is a visible step above body,
 * and the two scales the television carries (tv-material's and Material 3's) are built from the one
 * [TvTypeScale], so they cannot drift.
 */
class TvTypographyFloorTest {

    private fun Typography.named(): Map<String, TextStyle> = mapOf(
        "displayLarge" to displayLarge, "displayMedium" to displayMedium, "displaySmall" to displaySmall,
        "headlineLarge" to headlineLarge, "headlineMedium" to headlineMedium, "headlineSmall" to headlineSmall,
        "titleLarge" to titleLarge, "titleMedium" to titleMedium, "titleSmall" to titleSmall,
        "bodyLarge" to bodyLarge, "bodyMedium" to bodyMedium, "bodySmall" to bodySmall,
        "labelLarge" to labelLarge, "labelMedium" to labelMedium, "labelSmall" to labelSmall,
    )

    private fun M3Typography.named(): Map<String, TextStyle> = mapOf(
        "displayLarge" to displayLarge, "displayMedium" to displayMedium, "displaySmall" to displaySmall,
        "headlineLarge" to headlineLarge, "headlineMedium" to headlineMedium, "headlineSmall" to headlineSmall,
        "titleLarge" to titleLarge, "titleMedium" to titleMedium, "titleSmall" to titleSmall,
        "bodyLarge" to bodyLarge, "bodyMedium" to bodyMedium, "bodySmall" to bodySmall,
        "labelLarge" to labelLarge, "labelMedium" to labelMedium, "labelSmall" to labelSmall,
    )

    @Test
    fun `every style of the scale is at least 14 sp`() {
        assertEquals(15, TvTypeScale.all.size)
        for ((name, step) in TvTypeScale.all) {
            assertTrue("$name is ${step.sp} sp", step.sp >= TvTypeScale.FLOOR_SP)
        }
        assertEquals(14f, TvTypeScale.FLOOR_SP, 0f)
    }

    @Test
    fun `body is 15 sp or more, body large 16 sp, and a title is a visible step above body`() {
        val s = TvTypeScale
        assertTrue(s.bodyLarge.sp >= 16f)
        assertTrue(s.bodyMedium.sp >= 15f)
        assertTrue("titleMedium is larger than bodyLarge by at least 2 sp", s.titleMedium.sp >= s.bodyLarge.sp + 2f)
        assertTrue(s.titleLarge.sp > s.titleMedium.sp && s.headlineMedium.sp > s.titleLarge.sp)
    }

    @Test
    fun `both derived scales equal the scale style by style`() {
        val tv = TvTypeScale.tvTypography().named()
        val m3 = TvTypeScale.tvM3Typography().named()
        assertEquals(TvTypeScale.all.keys, tv.keys)
        assertEquals(TvTypeScale.all.keys, m3.keys)
        for ((name, step) in TvTypeScale.all) {
            for ((which, style) in listOf("tv-material" to tv.getValue(name), "material3" to m3.getValue(name))) {
                assertEquals("$which $name size", step.sp, style.fontSize.value, 0f)
                assertEquals("$which $name weight", step.weight, style.fontWeight)
            }
        }
    }

    @Test
    fun `no derived style is under the floor and the television sets no line height of its own`() {
        for ((name, style) in TvTypeScale.tvTypography().named() + TvTypeScale.tvM3Typography().named().mapKeys { "m3 " + it.key }) {
            assertTrue("$name is ${style.fontSize.value} sp", style.fontSize.value >= TvTypeScale.FLOOR_SP)
        }
        // Correction 19: explicit line heights move every row for no proven gain, so tv-material's
        // ladder leaves them to the font (the display style keeps its own 40 sp).
        for ((name, style) in TvTypeScale.tvTypography().named()) {
            if (name in setOf("displaySmall", "displayLarge", "displayMedium", "headlineSmall", "titleSmall")) continue
            assertTrue("$name has no explicit line height", style.lineHeight.isUnspecified)
        }
    }

    @Test
    fun `a tile caption on a television is a label style and both are at least 14 sp`() {
        // TileCaption no longer raises small styles: the scale carries it (TvCaptionStyleTest's old job).
        val tv = TvTypeScale.tvTypography()
        assertTrue(tv.labelMedium.fontSize.value >= 14f)
        assertTrue(tv.labelSmall.fontSize.value >= 14f)
    }

    private fun TvColorScheme.paletteRoles(): Map<String, Color> = linkedMapOf(
        "primary" to primary,
        "primaryContainer" to primaryContainer,
        "inversePrimary" to inversePrimary,
        "secondary" to secondary,
        "onSecondary" to onSecondary,
        "secondaryContainer" to secondaryContainer,
        "onSecondaryContainer" to onSecondaryContainer,
        "tertiary" to tertiary,
        "onTertiary" to onTertiary,
        "tertiaryContainer" to tertiaryContainer,
        "onTertiaryContainer" to onTertiaryContainer,
        "background" to background,
        "onBackground" to onBackground,
        "surface" to surface,
        "onSurface" to onSurface,
        "surfaceVariant" to surfaceVariant,
        "onSurfaceVariant" to onSurfaceVariant,
        "surfaceTint" to surfaceTint,
        "inverseSurface" to inverseSurface,
        "inverseOnSurface" to inverseOnSurface,
        "border" to border,
        "borderVariant" to borderVariant,
    )

    @Test
    fun `tvColors maps every secondary, tertiary and surface role and leaks no tv-material lavender defaults`() {
        val defaultDark = tvDefaultDarkColorScheme().paletteRoles()
        val defaultLight = tvDefaultLightColorScheme().paletteRoles()

        for (accent in listOf(Accent.Monochrome, Accent.Telegram, Accent.Red, Accent.Emerald)) {
            for ((modeName, dark, black, highContrast) in listOf(
                listOf("dark", true, false, false),
                listOf("black", true, true, false),
                listOf("light", false, false, false),
                listOf("high-contrast-dark", true, false, true),
                listOf("high-contrast-light", false, false, true),
            )) {
                val isDark = dark as Boolean
                val scheme = TmSchemes.of(dark = isDark, black = black as Boolean, accent = accent)
                    .highContrast(highContrast as Boolean)
                val tv = tvColors(scheme, dark = isDark)
                assertEquals("${accent.name} $modeName secondary", scheme.secondary, tv.secondary)
                assertEquals("${accent.name} $modeName onSecondary", scheme.onSecondary, tv.onSecondary)
                assertEquals("${accent.name} $modeName secondaryContainer", scheme.secondaryContainer, tv.secondaryContainer)
                assertEquals("${accent.name} $modeName onSecondaryContainer", scheme.onSecondaryContainer, tv.onSecondaryContainer)
                assertEquals("${accent.name} $modeName tertiary", scheme.tertiary, tv.tertiary)
                assertEquals("${accent.name} $modeName onTertiary", scheme.onTertiary, tv.onTertiary)
                assertEquals("${accent.name} $modeName tertiaryContainer", scheme.tertiaryContainer, tv.tertiaryContainer)
                assertEquals("${accent.name} $modeName onTertiaryContainer", scheme.onTertiaryContainer, tv.onTertiaryContainer)
                assertEquals("${accent.name} $modeName inversePrimary", scheme.inversePrimary, tv.inversePrimary)
                assertEquals("${accent.name} $modeName surfaceTint", scheme.surfaceTint, tv.surfaceTint)

                val defaults = if (isDark) defaultDark else defaultLight
                for ((role, value) in tv.paletteRoles()) {
                    // Only light onSecondary/onTertiary share pure white (#FFFFFF) with Material's light baseline.
                    if (!isDark && (role == "onSecondary" || role == "onTertiary") && value == Color.White) continue
                    assertNotEquals("${accent.name} $modeName $role leaked tv-material default", defaults.getValue(role), value)
                }
            }
        }
    }
}
