package com.tmplayer.player

import com.tmplayer.data.DecoderHint
import com.tmplayer.data.DeviceFacts
import com.tmplayer.data.PlayerEngine
import com.tmplayer.data.ProgressKeys
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The engine sheet's rules (T9): the picks, their store, the selector's rule 1b and the lag watch. */
class EngineSwitchTest {

    private val pixel = DeviceFacts(manufacturer = "Google", model = "Pixel 8", device = "shiba", hardware = "zuma", sdk = 35)

    // ---- EnginePick --------------------------------------------------------------------------

    @Test
    fun `picks read back from their keys and nothing else`() {
        for (pick in EnginePick.entries) assertEquals(pick, EnginePick.from(pick.key))
        assertEquals(EnginePick.Software, EnginePick.from("  SW "))
        for (bad in listOf(null, "", " ", "exoplayer", "hw+", "software", "x".repeat(5_000), "sw;", "\u0000")) {
            assertNull(EnginePick.from(bad), "$bad")
        }
    }

    @Test
    fun `the chip names what plays`() {
        assertEquals(EnginePick.Hardware, EnginePick.of(PlayerEngine.ExoPlayer, software = false))
        assertEquals(EnginePick.Software, EnginePick.of(PlayerEngine.ExoPlayer, software = true))
        assertEquals(EnginePick.Vlc, EnginePick.of(PlayerEngine.Vlc, software = true))
        assertEquals("SW", EngineDecision(PlayerEngine.ExoPlayer, EngineReason.VideoPick, DecoderHint.Software).pick.chip)
        assertEquals("HW", EngineDecision(PlayerEngine.ExoPlayer, EngineReason.Default).pick.chip)
        assertEquals("VLC", EngineDecision(PlayerEngine.Vlc, EngineReason.Default).pick.chip)
        assertEquals("MPV", EngineDecision(PlayerEngine.Mpv, EngineReason.VideoPick).pick.chip)
    }

    // ---- the per video store -----------------------------------------------------------------

    @Test
    fun `per video picks round trip`() {
        val a = ProgressKeys.of(-1001234567890L, 42L)
        val b = ProgressKeys.of(77L, 12L)
        val picks = EnginePicks.None.with(a, EnginePick.Software).with(b, EnginePick.Vlc)
        val back = EnginePicks.decode(picks.encode())
        assertEquals(EnginePick.Software, back.pickFor(a))
        assertEquals(EnginePick.Vlc, back.pickFor(b))
        assertEquals(picks.encode(), back.encode())
        assertNull(back.with(a, null).pickFor(a))
        assertEquals(1, back.with(a, null).size)
    }

    @Test
    fun `garbage entries are skipped and the rest kept`() {
        val good = ProgressKeys.of(5L, 6L)
        val stored = "junk;=sw;5_6=sw;abc_1=vlc;7_8=nonsense;9_10=;;-1_2=mpv=x;${"9".repeat(30)}_1=hw;" + "\u0000;"
        val picks = EnginePicks.decode(stored)
        assertEquals(EnginePick.Software, picks.pickFor(good))
        assertEquals(1, picks.size)
        for (bad in listOf(null, "", ";;;", "x".repeat(EnginePicks.MAX * 64 + 1), "=", "5_6")) {
            assertEquals(0, EnginePicks.decode(bad).size, "$bad")
        }
        // A bad key is never stored.
        assertEquals(0, EnginePicks.None.with("not a key", EnginePick.Vlc).size)
        assertEquals(0, EnginePicks.None.with("1_2=hw;3_4", EnginePick.Vlc).size)
    }

    @Test
    fun `the store keeps the newest picks only`() {
        var picks = EnginePicks.None
        for (i in 1..(EnginePicks.MAX + 25)) picks = picks.with(ProgressKeys.of(1L, i.toLong()), EnginePick.Software)
        assertEquals(EnginePicks.MAX, picks.size)
        assertNull(picks.pickFor(ProgressKeys.of(1L, 1L)))
        assertEquals(EnginePick.Software, picks.pickFor(ProgressKeys.of(1L, (EnginePicks.MAX + 25).toLong())))
        // Picking an old one again makes it the newest, so it survives the next trim.
        val first = ProgressKeys.of(1L, 26L)
        picks = picks.with(first, EnginePick.Vlc).with(ProgressKeys.of(2L, 1L), EnginePick.Hardware)
        assertEquals(EnginePick.Vlc, picks.pickFor(first))
        assertEquals(EnginePicks.MAX, EnginePicks.decode(picks.encode()).size)
    }

    @Test
    fun `the lag quiet set round trips and stays bounded`() {
        var set = VideoKeySet.None
        for (i in 1..(VideoKeySet.MAX + 3)) set = set.plus(ProgressKeys.of(3L, i.toLong()))
        val back = VideoKeySet.decode(set.encode() + ";garbage;;1_")
        assertEquals(VideoKeySet.MAX, back.size)
        assertTrue(ProgressKeys.of(3L, (VideoKeySet.MAX + 3).toLong()) in back)
        assertFalse(ProgressKeys.of(3L, 1L) in back)
        assertEquals(0, VideoKeySet.decode("not;keys").size)
    }

    // ---- the popover, a stored pick in this build, the chip's words ---------------------------

    @Test
    fun `the popover is Auto HW and SW alone without the other engines`() {
        val facts = EngineSheetFacts(playing = EnginePick.Hardware, vlcInBuild = false, vlcOnDevice = false, mpvInBuild = false, mpvOnDevice = false)
        assertEquals(listOf(null, EnginePick.Hardware, EnginePick.Software), EngineSwitch.popover(facts))
        // The system player is behind the same flag as VLC.
        assertEquals(EngineBlock.NotInBuild, EngineSwitch.options(facts).single { it.pick == EnginePick.System }.block)
    }

    @Test
    fun `a build with the other engines adds the ones this video can use`() {
        val facts = EngineSheetFacts(playing = EnginePick.Hardware, vlcInBuild = true, vlcOnDevice = true, mpvInBuild = false, mpvOnDevice = false)
        assertEquals(listOf(null, EnginePick.Hardware, EnginePick.Software, EnginePick.Vlc, EnginePick.System), EngineSwitch.popover(facts))
        // A video only ExoPlayer plays (pieces, a cast, 3D) keeps the three lines.
        assertEquals(listOf(null, EnginePick.Hardware, EnginePick.Software), EngineSwitch.popover(facts.copy(exoOnly = true)))
    }

    @Test
    fun `a stored pick of an engine the build lacks reads as Auto`() {
        for (pick in listOf(EnginePick.Vlc, EnginePick.Mpv, EnginePick.System)) {
            assertNull(EngineSwitch.kept(pick, sideEngines = false), "$pick")
            assertEquals(pick, EngineSwitch.kept(pick, sideEngines = true))
        }
        for (pick in listOf(EnginePick.Hardware, EnginePick.Software)) assertEquals(pick, EngineSwitch.kept(pick, sideEngines = false))
        assertNull(EngineSwitch.kept(null, sideEngines = true))
    }

    @Test
    fun `the chip says Auto and what decodes, or the forced pick`() {
        assertEquals("Auto HW", EngineChip.label(null, EnginePick.Hardware, "Auto"))
        assertEquals("Auto SW", EngineChip.label(null, EnginePick.Software, "Auto"))
        assertEquals("HW", EngineChip.label(EnginePick.Hardware, EnginePick.Hardware, "Auto"))
        // A forced pick wins over what decodes for the moment (SW picked, the frames not back yet).
        assertEquals("SW", EngineChip.label(EnginePick.Software, EnginePick.Hardware, "Auto"))
        assertEquals("Automatik SW", EngineChip.label(null, EnginePick.Software, "Automatik"))
    }

    // ---- the sheet's lines ------------------------------------------------------------------

    @Test
    fun `the sheet greys what this build, device or video cannot take`() {
        val facts = EngineSheetFacts(playing = EnginePick.Hardware, vlcInBuild = true, vlcOnDevice = true, mpvInBuild = true, mpvOnDevice = false)
        val lines = EngineSwitch.options(facts).associateBy { it.pick }
        assertEquals(EnginePick.entries, EngineSwitch.options(facts).map { it.pick })
        assertTrue(lines.getValue(EnginePick.Hardware).playing)
        assertNull(lines.getValue(EnginePick.Software).block)
        assertNull(lines.getValue(EnginePick.Vlc).block)
        assertEquals(EngineBlock.NotOnDevice, lines.getValue(EnginePick.Mpv).block)
        assertNull(lines.getValue(EnginePick.System).block)

        val fdroid = EngineSwitch.options(facts.copy(vlcInBuild = false, mpvInBuild = false)).associateBy { it.pick }
        assertEquals(EngineBlock.NotInBuild, fdroid.getValue(EnginePick.Vlc).block)
        assertEquals(EngineBlock.NotInBuild, fdroid.getValue(EnginePick.Mpv).block)

        val pieces = EngineSwitch.options(facts.copy(exoOnly = true)).associateBy { it.pick }
        assertNull(pieces.getValue(EnginePick.Software).block)
        assertEquals(EngineBlock.ExoOnly, pieces.getValue(EnginePick.Vlc).block)
        assertEquals(EngineBlock.ExoOnly, pieces.getValue(EnginePick.System).block)

        val restricted = EngineSwitch.options(facts.copy(streamable = false)).associateBy { it.pick }
        assertEquals(EngineBlock.NoStream, restricted.getValue(EnginePick.System).block)

        val crashed = EngineSwitch.options(facts.copy(crashed = setOf(PlayerEngine.Vlc))).associateBy { it.pick }
        assertTrue(crashed.getValue(EnginePick.Vlc).crashedHere)
        assertNull(crashed.getValue(EnginePick.Vlc).block)
    }

    // ---- EngineSelector, rule 1b ------------------------------------------------------------

    private fun input(
        pick: EnginePick?,
        choice: EngineChoice = EngineChoice.Automatic,
        vlc: Boolean = true,
        mpv: Boolean = true,
        device: Boolean = false,
        crashes: Int = 0,
        stereo: Boolean = false,
    ) = EngineInput(
        choice = choice, device = pixel, stereo3d = stereo, vlcAvailable = vlc, pick = pick, pickFromDevice = device,
        mpvAvailable = mpv, pickCrashes = crashes,
    )

    @Test
    fun `a pick wins over Settings and the automatic rules`() {
        val sw = EngineSelector.choose(input(EnginePick.Software, choice = EngineChoice.Vlc))
        assertEquals(PlayerEngine.ExoPlayer, sw.engine)
        assertEquals(DecoderHint.Software, sw.decoder)
        assertEquals(EngineReason.VideoPick, sw.reason)
        assertEquals(EnginePick.Software, sw.pick)

        val hw = EngineSelector.choose(input(EnginePick.Hardware, choice = EngineChoice.Vlc, device = true))
        assertEquals(PlayerEngine.ExoPlayer, hw.engine)
        assertEquals(DecoderHint.Device, hw.decoder)
        assertEquals(EngineReason.DevicePick, hw.reason)

        for (pick in listOf(EnginePick.Vlc, EnginePick.Mpv, EnginePick.System)) {
            val decision = EngineSelector.choose(input(pick, choice = EngineChoice.ExoPlayer))
            assertEquals(pick.engine, decision.engine, pick.name)
            assertEquals(pick, decision.pick)
        }
        // No pick: as before.
        assertEquals(EngineReason.UserChoice, EngineSelector.choose(input(null, choice = EngineChoice.Vlc)).reason)
    }

    @Test
    fun `a pick that cannot run here plays on the device decoder and says why`() {
        val noMpv = EngineSelector.choose(input(EnginePick.Mpv, mpv = false))
        assertEquals(PlayerEngine.ExoPlayer, noMpv.engine)
        assertEquals(EngineReason.PickUnavailable, noMpv.reason)
        assertEquals(EnginePick.Hardware, noMpv.pick)
        assertEquals(EngineReason.PickUnavailable, EngineSelector.choose(input(EnginePick.Vlc, vlc = false)).reason)
        val crashed = EngineSelector.choose(input(EnginePick.Mpv, crashes = EngineCrashes.AUTOMATIC_LIMIT))
        assertEquals(PlayerEngine.ExoPlayer, crashed.engine)
        assertEquals(EngineReason.PickCrashed, crashed.reason)
        // ExoPlayer picks never count crashes: they are Java failures, never a native mark.
        assertEquals(EngineReason.VideoPick, EngineSelector.choose(input(EnginePick.Software, crashes = 5)).reason)
        // The 3D view still wins over everything.
        assertEquals(EngineReason.Stereo3d, EngineSelector.choose(input(EnginePick.Vlc, stereo = true)).reason)
    }

    @Test
    fun `a pick is never moved by itself after a failure`() {
        val running = EngineDecision(PlayerEngine.ExoPlayer, EngineReason.VideoPick, DecoderHint.Device)
        assertNull(EngineSelector.afterFailure(input(EnginePick.Hardware), running, EngineFailure.Decoder, 0))
        // Without a pick the old automatic switch is unchanged.
        val auto = EngineSelector.afterFailure(input(null), EngineDecision(PlayerEngine.ExoPlayer, EngineReason.Default), EngineFailure.Decoder, 0)
        assertEquals(PlayerEngine.Vlc, auto?.engine)
        // From any picked native engine the other engine offered is ExoPlayer.
        assertEquals(PlayerEngine.ExoPlayer, EngineSelector.toOffer(input(null), PlayerEngine.Mpv))
        assertEquals(PlayerEngine.ExoPlayer, EngineSelector.toOffer(input(null), PlayerEngine.System))
    }

    @Test
    fun `a native crash in any picked engine is read from its mark`() {
        val now = 1_800_000_000_000L
        for (engine in listOf(PlayerEngine.Vlc, PlayerEngine.Mpv, PlayerEngine.System)) {
            val mark = EngineMark(engine, now - 60_000L, 4_000L)
            assertEquals(mark, EngineMark.decode(mark.encode()))
            assertTrue(EngineCrashes.isNativeCrash(mark, LastExit.NativeCrash, now), engine.name)
            assertFalse(EngineCrashes.isNativeCrash(mark, LastExit.Ended, now), engine.name)
        }
        assertFalse(EngineCrashes.isNativeCrash(EngineMark(PlayerEngine.ExoPlayer, now, 0L), LastExit.NativeCrash, now))
        assertFalse(EngineCrashes.isVlcCrash(EngineMark(PlayerEngine.Mpv, now, 0L), LastExit.NativeCrash, now))
    }

    // ---- the lag watch, on a fake clock --------------------------------------------------------

    /** Feeds [watch] one sample a second from [fromMs] for [seconds], dropping [dropsPerSecond], position moving unless [stalled]. */
    private class Feed(val watch: LagWatch) {
        var now = 0L
        var position = 0L
        var dropped = 0L
        val fired = mutableListOf<Long>()

        fun run(seconds: Int, dropsPerSecond: Long = 0, stalled: Boolean = false, playing: Boolean = true, buffering: Boolean = false, software: Boolean = false, hidden: Boolean = false) {
            repeat(seconds) {
                now += 1_000L
                if (!stalled && playing && !buffering) position += 1_000L
                dropped += dropsPerSecond
                if (watch.sample(now, position, dropped, playing, ready = !buffering, buffering = buffering, hidden = hidden, software = software)) fired += now
            }
        }
    }

    @Test
    fun `sustained dropped frames raise the offer once, after two bad windows`() {
        val feed = Feed(LagWatch())
        feed.watch.seeked(0L)
        feed.run(4)
        feed.run(10, dropsPerSecond = 5)
        assertTrue(feed.fired.isEmpty(), "one bad window is not lag")
        feed.run(11, dropsPerSecond = 5)
        assertEquals(1, feed.fired.size)
        assertTrue(feed.fired.single() in 20_000L..26_000L, "fired at ${feed.fired}")
        feed.run(60, dropsPerSecond = 10)
        assertEquals(1, feed.fired.size, "never twice in one video")
    }

    @Test
    fun `a short burst of drops is not lag`() {
        val feed = Feed(LagWatch())
        repeat(6) {
            feed.run(10, dropsPerSecond = 5)
            feed.run(10, dropsPerSecond = 0)
        }
        assertTrue(feed.fired.isEmpty())
    }

    @Test
    fun `a stall while playing raises the offer, buffering never does`() {
        val buffering = Feed(LagWatch())
        buffering.run(5)
        buffering.run(60, buffering = true)
        assertTrue(buffering.fired.isEmpty(), "waiting for the network is not the decoder's fault")

        val stall = Feed(LagWatch())
        stall.run(5)
        stall.run(3, stalled = true)
        assertTrue(stall.fired.isEmpty())
        stall.run(2, stalled = true)
        assertEquals(listOf(9_000L), stall.fired, "4 s after the position last moved, at 5 s")
    }

    @Test
    fun `quiet on software, hidden, paused, after a seek and once dismissed`() {
        val software = Feed(LagWatch())
        software.run(60, dropsPerSecond = 20, software = true)
        software.run(20, stalled = true, software = true)
        assertTrue(software.fired.isEmpty())

        val hidden = Feed(LagWatch())
        hidden.run(60, dropsPerSecond = 20, hidden = true)
        assertTrue(hidden.fired.isEmpty())

        val paused = Feed(LagWatch())
        paused.run(60, stalled = true, playing = false)
        assertTrue(paused.fired.isEmpty())

        val dismissed = Feed(LagWatch(quiet = true))
        dismissed.run(60, dropsPerSecond = 20)
        dismissed.run(20, stalled = true)
        assertTrue(dismissed.fired.isEmpty())

        // A seek: the position jumps and stands still while it loads; the quiet time covers it.
        val seek = Feed(LagWatch())
        seek.run(5)
        seek.watch.seeked(seek.now)
        seek.run(2, stalled = true)
        seek.run(1)
        seek.run(3, stalled = true)
        assertTrue(seek.fired.isEmpty())
    }

    @Test
    fun `a decoder counter that goes back starts the window again`() {
        val feed = Feed(LagWatch())
        feed.run(10, dropsPerSecond = 5)
        feed.dropped = 0
        feed.run(20, dropsPerSecond = 5)
        assertTrue(feed.fired.isEmpty(), "the window began again at the reset")
        feed.run(11, dropsPerSecond = 5)
        assertEquals(1, feed.fired.size)
    }

    @Test
    fun `every engine says what it can do`() {
        for (pick in EnginePick.entries) EngineCaps.of(pick)
        assertTrue(EngineCaps.of(EnginePick.Hardware).exoExtras)
        assertFalse(EngineCaps.of(EnginePick.Software).hdr)
        assertTrue(EngineCaps.of(EnginePick.Vlc).needsLoopback)
        assertFalse(EngineCaps.of(EnginePick.System).subtitles)
    }
}
