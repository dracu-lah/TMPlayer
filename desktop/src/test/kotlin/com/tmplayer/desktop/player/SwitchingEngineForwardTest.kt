package com.tmplayer.desktop.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The player screen only ever holds a [com.tmplayer.desktop.cast.SwitchingEngine]. A call it does
 * not pass on lands in the interface's default, which does nothing: Rotate picture said the picture
 * had turned and mpv never heard of it.
 */
class SwitchingEngineForwardTest {

    @Test
    fun everyCallOfThePlaybackEngineIsPassedOn() {
        val root = if (java.io.File("src/main/kotlin").exists()) java.io.File(".") else java.io.File("desktop")
        val src = java.io.File(root, "src/main/kotlin/com/tmplayer/desktop")
        val function = Regex("""\bfun (\w+)\(""")
        val calls = java.io.File(src, "player/PlaybackEngine.kt").readText().replace("\r\n", "\n")
            .substringAfter("interface PlaybackEngine {").substringBefore("\n}\n")
            .let { body -> function.findAll(body).map { it.groupValues[1] }.toSet() }
        val passed = java.io.File(src, "cast/DesktopCast.kt").readText().replace("\r\n", "\n")
            .substringAfter("class SwitchingEngine(").substringBefore("\n}\n")
            .let { body -> function.findAll(body).map { it.groupValues[1] }.toSet() }
        assertTrue("the interface was read", "setPictureRotation" in calls)
        assertEquals(emptySet<String>(), calls - passed)
    }
}
