package com.tmplayer.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A decoder error that moves the video to the other engine by itself says nothing over the picture.
 * Read from the source: the switch needs libVLC and a failing decoder, which only a device has.
 */
class EngineSwitchQuietTest {
    @Test
    fun `the engine switch after a failure puts no message up`() {
        val root = generateSequence(File(".").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile }
        val player = File(root, "app/src/main/java/com/tmplayer/player/PlayerActivity.kt").readText()
        val start = player.indexOf("if (auto != null && com.tmplayer.data.PlayerEngine.Vlc !in enginesFailed)")
        assertTrue("the automatic switch moved", start >= 0)
        val branch = player.substring(start, player.indexOf("return true", start))
        assertTrue(branch, "moveToEngine(com.tmplayer.data.PlayerEngine.Vlc, EngineReason.SwitchedAfterFailure)" in branch)
        assertFalse(branch, "feedback" in branch)
    }
}
