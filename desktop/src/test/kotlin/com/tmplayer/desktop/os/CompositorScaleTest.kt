package com.tmplayer.desktop.os

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompositorScaleTest {

    private val sway = """[
      {"name":"HDMI-A-1","scale":1.0,"focused":false,"active":true,"current_mode":{"width":3840,"height":2160},"rect":{"x":0,"y":0,"width":3840,"height":2160}},
      {"name":"eDP-1","scale":1.25,"focused":true,"active":true,"current_mode":{"width":1920,"height":1080,"refresh":60008},"rect":{"x":3840,"y":0,"width":1536,"height":864}}
    ]"""

    @Test fun swayFocusedOutputWinsOverTheFirst() {
        val o = CompositorScale.parseSway(sway)!!
        assertEquals(1.25, o.scale, 0.0)
        assertEquals(1920, o.physicalWidth)
        assertEquals(1536, o.logicalWidth)
        assertTrue(o.fractional)
    }

    @Test fun swayWithNoFocusedOutputTakesTheFirstActive() {
        val o = CompositorScale.parseSway(sway.replace("\"focused\":true", "\"focused\":false"))!!
        assertEquals(1.0, o.scale, 0.0)
        assertFalse(o.fractional)
    }

    @Test fun swayNoActiveOutputIsNull() {
        assertNull(CompositorScale.parseSway("""[{"name":"x","scale":1.25,"focused":false,"active":false}]"""))
        assertNull(CompositorScale.parseSway("[]"))
    }

    @Test fun hyprland() {
        val text = """[{"id":0,"name":"eDP-1","width":1920,"height":1080,"scale":1.25,"focused":true},
            {"id":1,"name":"DP-1","width":2560,"height":1440,"scale":1.00,"focused":false}]"""
        val o = CompositorScale.parseHyprland(text)!!
        assertEquals(1.25, o.scale, 0.0)
        assertEquals(1920, o.physicalWidth)
        assertEquals(1536, o.logicalWidth)
        assertNull(CompositorScale.parseHyprland(text.replace("\"focused\":true", "\"focused\":false")))
    }

    @Test fun hyprlandForceZeroScaling() {
        assertEquals(true, CompositorScale.parseForceZeroScaling("""{"option":"xwayland:force_zero_scaling","int":1,"set":true}"""))
        assertEquals(false, CompositorScale.parseForceZeroScaling("""{"option":"xwayland:force_zero_scaling","int":0,"set":false}"""))
        assertNull(CompositorScale.parseForceZeroScaling("""{"option":"x"}"""))
        assertNull(CompositorScale.parseForceZeroScaling("""{"int":"1"}"""))
    }

    @Test fun niri() {
        val text = """{"name":"eDP-1","modes":[{"width":1920,"height":1080,"refresh_rate":60008},{"width":1280,"height":720}],
            "current_mode":0,"logical":{"x":0,"y":0,"width":1536,"height":864,"scale":1.25,"transform":"Normal"}}"""
        val o = CompositorScale.parseNiri(text)!!
        assertEquals(1.25, o.scale, 0.0)
        assertEquals(1920, o.physicalWidth)
        assertEquals(1536, o.logicalWidth)
        assertNull(CompositorScale.parseNiri(text.replace("\"current_mode\":0", "\"current_mode\":7")))
        assertNull(CompositorScale.parseNiri("null"))
    }

    @Test fun xrandrWidth() {
        assertEquals(1920, CompositorScale.parseXrandrWidth("Screen 0: minimum 16 x 16, current 1920 x 1080, maximum 32767 x 32767\nXWAYLAND0 connected"))
        assertEquals(1536, CompositorScale.parseXrandrWidth("Screen 0: minimum 16 x 16, current 1536 x 864, maximum 32767 x 32767"))
        assertNull(CompositorScale.parseXrandrWidth("no screen"))
    }

    @Test fun xIsUnscaledOnlyWhenTheWidthsMatch() {
        val o = OutputScale(1.25, 1920, 1536)
        assertTrue(CompositorScale.xIsUnscaled(o, 1920))
        assertFalse(CompositorScale.xIsUnscaled(o, 1536))
        assertFalse(CompositorScale.xIsUnscaled(o, null))
    }

    @Test fun fractional() {
        assertTrue(CompositorScale.isFractional(1.25))
        assertTrue(CompositorScale.isFractional(2.5))
        assertFalse(CompositorScale.isFractional(1.0))
        assertFalse(CompositorScale.isFractional(2.0))
        assertFalse(CompositorScale.isFractional(Double.NaN))
    }

    @Test fun pickedByTheCompositorsOwnVariable() {
        assertEquals(CompositorScale.Kind.Sway, CompositorScale.kind(mapOf("SWAYSOCK" to "/x")))
        assertEquals(CompositorScale.Kind.Hyprland, CompositorScale.kind(mapOf("HYPRLAND_INSTANCE_SIGNATURE" to "x")))
        assertEquals(CompositorScale.Kind.Niri, CompositorScale.kind(mapOf("NIRI_SOCKET" to "/x")))
        assertNull(CompositorScale.kind(mapOf("XDG_CURRENT_DESKTOP" to "GNOME")))
    }

    @Test fun garbageNeverThrows() {
        val bad = listOf(
            null, "", "   ", "null", "[", "{", """[{"name":"x""", "x".repeat(1_000_000 + 1), "[".repeat(100_000),
            """[{"focused":true,"scale":"1.25","current_mode":{"width":1920}}]""",
            """[{"focused":true,"scale":NaN,"current_mode":{"width":1920}}]""",
            """[{"focused":true,"scale":-1,"current_mode":{"width":1920},"rect":{"width":1536}}]""",
            """[{"focused":true,"scale":0,"current_mode":{"width":1920},"rect":{"width":1536}}]""",
            """[{"focused":true,"scale":1e9,"current_mode":{"width":1920},"rect":{"width":1536}}]""",
            """[{"focused":true,"scale":1.25,"current_mode":{"width":0},"rect":{"width":1536}}]""",
            """[{"focused":true,"scale":"1,25","current_mode":{"width":1920},"rect":{"width":1536}}]""",
            "[1,2,3]", """{"a":[]}""", "\u0000\u0001",
        )
        for (t in bad) {
            assertNull(CompositorScale.parseSway(t))
            assertNull(CompositorScale.parseHyprland(t))
            assertNull(CompositorScale.parseNiri(t))
            assertNull(CompositorScale.parseForceZeroScaling(t))
            assertNull(CompositorScale.parseXrandrWidth(t))
        }
    }
}
