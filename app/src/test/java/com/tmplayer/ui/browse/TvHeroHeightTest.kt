package com.tmplayer.ui.browse

import androidx.compose.ui.unit.dp
import com.tmplayer.ui.online.heroLogoBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The television's Home hero ends at 65 per cent of the window (TH-1), worked out from the window alone. */
class TvHeroHeightTest {

    @Test
    fun `at 1080p the hero ends at 352 dp and at 720p at 313`() {
        assertEquals(352f, (TV_BAR_HEIGHT + tvFeaturedHeight(540.dp)).value, 0.5f)
        assertEquals(313f, (TV_BAR_HEIGHT + tvFeaturedHeight(480.dp)).value, 0.5f)
    }

    @Test
    fun `it ends no lower than 352 dp and no higher than 300`() {
        assertEquals(TV_HERO_END_MAX, TV_BAR_HEIGHT + tvFeaturedHeight(2160.dp))
        assertEquals(TV_HERO_END_MIN, TV_BAR_HEIGHT + tvFeaturedHeight(300.dp))
    }

    @Test
    fun `a logo of any shape takes the same area within the box`() {
        val cases = mapOf(1.65f to (173f to 105f), 3.5f to (302f to 86f), 8.7f to (448f to 51f), 15.6f to (448f to 29f))
        for ((ratio, wanted) in cases) {
            val box = heroLogoBox(ratio, 105f)!!
            assertEquals("width at $ratio", wanted.first, box.width, 1.5f)
            assertEquals("height at $ratio", wanted.second, box.height, 1.5f)
        }
    }

    @Test
    fun `short room shrinks the logo and no shape gives none`() {
        assertEquals(66f, heroLogoBox(1.65f, 66f)!!.height, 0.1f)
        assertTrue(heroLogoBox(1.65f, 1f)!!.height >= 28f)
        assertNull(heroLogoBox(0f, 100f))
        assertNull(heroLogoBox(Float.NaN, 100f))
        assertNull(heroLogoBox(-2f, 100f))
        assertTrue(heroLogoBox(1000f, 100f)!!.width <= 448f)
    }

    @Test
    fun `short height gives up the third line, then the name's size, then the second line`() {
        fun fit(available: Float) = heroFit(
            available = available, step = 18f, facts = 12f, descWanted = 3, descReserved = 0,
            desc = { n -> (n - 1) * 24f + 12f }, logoFull = 0f, blockHeight = 56f,
            nameStart = 1, nameInk = { size, lines -> HERO_NAME_SIZES[size] * lines }, isName = true,
        )
        assertEquals(3, fit(200f).descLines)
        assertEquals(2, fit(180f).descLines)
        assertEquals(38f, fit(180f).nameSp, 0.1f)
        assertTrue(fit(150f).nameSp < 38f)
        assertEquals(1, fit(100f).descLines)
        assertEquals(1, fit(60f).nameLines)
    }

    @Test
    fun `names are sized by their length, wide letters counting twice`() {
        assertEquals(0, heroNameStep("Orbit Nine"))
        assertEquals(1, heroNameStep("Harvest of Small Bells"))
        assertEquals(2, heroNameStep("A Long Way Round The Northern Lighthouses"))
        assertEquals(3, heroNameStep("The Remarkably Patient and Occasionally Mistaken Travels of Two Inspectors"))
        assertEquals(1, heroNameStep("静かな北の灯台守の旅と山羊"))
    }
}
