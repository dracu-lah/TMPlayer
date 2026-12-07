package com.tmplayer.player

import com.tmplayer.data.DeviceFacts
import com.tmplayer.data.PlayerEngine
import kotlin.test.Test
import kotlin.test.assertEquals

/** The recommended engine is what Automatic picks, with a reason per device class. */
class EngineAdviceTest {

    private val tanix = DeviceFacts(manufacturer = "Tanix", model = "TX6", device = "tx6", hardware = "sun50iw6p1", sdk = 28)
    private val pixel = DeviceFacts(manufacturer = "Google", model = "Pixel 8", device = "shiba", hardware = "zuma", sdk = 35)

    private fun input(device: DeviceFacts, history: EngineHistory = EngineHistory.None, vlc: Boolean = true, crashes: Int = 0) =
        EngineInput(EngineChoice.Automatic, device, history, vlcAvailable = vlc, vlcCrashes = crashes)

    @Test
    fun `a capable phone gets ExoPlayer and a television or a small phone gets the light reason`() {
        assertEquals(EngineAdvice(PlayerEngine.ExoPlayer, EngineAdviceReason.Capable), EngineAdvisor.recommend(input(pixel), light = false))
        assertEquals(EngineAdvice(PlayerEngine.ExoPlayer, EngineAdviceReason.Light), EngineAdvisor.recommend(input(pixel), light = true))
    }

    @Test
    fun `the recommendation is what the selector picks under Automatic, for every row`() {
        val rows = listOf(
            input(pixel),
            input(tanix),
            input(tanix, vlc = false),
            input(pixel, EngineHistory(exoPlayerFailures = 2)),
            input(pixel, EngineHistory(exoPlayerFailures = 2), vlc = false),
            input(pixel, EngineHistory(exoPlayerFailures = 5, vlcFailures = 1)),
            input(tanix, crashes = EngineCrashes.AUTOMATIC_LIMIT),
        )
        for (row in rows) {
            for (light in listOf(false, true)) {
                assertEquals(EngineSelector.choose(row).engine, EngineAdvisor.recommend(row, light).engine, "$row $light")
            }
        }
    }

    @Test
    fun `the viewer's own choice and the 3D view do not change the recommendation`() {
        val picked = input(pixel).copy(choice = EngineChoice.Vlc, stereo3d = true, pick = EnginePick.Vlc)
        assertEquals(EngineAdvice(PlayerEngine.ExoPlayer, EngineAdviceReason.Capable), EngineAdvisor.recommend(picked, light = false))
    }

    @Test
    fun `reasons for the known list, the history, a missing VLC and crashes`() {
        assertEquals(EngineAdvice(PlayerEngine.Vlc, EngineAdviceReason.KnownVlc), EngineAdvisor.recommend(input(tanix), light = true))
        assertEquals(EngineAdvice(PlayerEngine.Vlc, EngineAdviceReason.HistoryVlc), EngineAdvisor.recommend(input(pixel, EngineHistory(exoPlayerFailures = 2)), light = false))
        assertEquals(EngineAdvice(PlayerEngine.ExoPlayer, EngineAdviceReason.VlcMissing), EngineAdvisor.recommend(input(tanix, vlc = false), light = true))
        assertEquals(EngineAdvice(PlayerEngine.ExoPlayer, EngineAdviceReason.VlcMissing), EngineAdvisor.recommend(input(pixel, vlc = false), light = false))
        assertEquals(EngineAdvice(PlayerEngine.ExoPlayer, EngineAdviceReason.VlcCrashed), EngineAdvisor.recommend(input(tanix, crashes = EngineCrashes.AUTOMATIC_LIMIT), light = true))
    }

    @Test
    fun `the desktop recommends mpv, which it plays with`() {
        assertEquals(EngineAdvice(PlayerEngine.Mpv, EngineAdviceReason.DesktopMpv), EngineAdvisor.forDesktop())
    }

    @Test
    fun `every reason has a distinct key`() {
        assertEquals(EngineAdviceReason.entries.size, EngineAdviceReason.entries.map { it.key }.toSet().size)
    }
}
