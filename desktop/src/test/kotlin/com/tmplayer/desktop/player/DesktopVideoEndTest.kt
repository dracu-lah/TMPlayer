package com.tmplayer.desktop.player

import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopVideoEndTest {

    private class Props(val values: MutableMap<String, Any> = mutableMapOf()) : MpvFormats.Props {
        override fun string(name: String) = values[name] as? String
        override fun int(name: String) = values[name] as? Int
        override fun double(name: String) = values[name] as? Double
        override fun bool(name: String) = values[name] as? Boolean
    }

    private var at = 0L
    private val lines = mutableListOf<String>()
    private val end = DesktopVideoEnd(now = { at }) { lines.add(it) }

    @Test
    fun aCacheWaitIsForDataAndTheEndSaysSo() {
        end.opened()
        val p = Props(mutableMapOf("video-codec-name" to "hevc", "estimated-frame-number" to 5, "demuxer-cache-duration" to 9.0))
        at = 1_000
        end.sample(p, playing = true)
        p.values["paused-for-cache"] = true
        p.values["demuxer-cache-duration"] = 0.1
        at = 2_000
        end.sample(p, playing = false)
        p.values["paused-for-cache"] = false
        at = 7_000
        end.sample(p, playing = true)
        end.end()
        assertTrue(lines[0], lines[0].startsWith("Wait: cause=data for=5000ms at=playing"))
        assertTrue(lines[1], "cause=line-waiting" in lines[1] && "hevc" in lines[1])
    }

    @Test
    fun noDecoderIsADecoderError() {
        end.opened()
        at = 1_000
        end.failed("-16", "vc1image", "playerCantPlay")
        end.end()
        assertTrue(lines.last(), "outcome=never-started cause=decoder-error" in lines.last())
    }

    @Test
    fun aSeekThatNeededNoWaitDoesNotTakeTheNextStall() {
        end.opened()
        val p = Props(mutableMapOf("estimated-frame-number" to 5))
        at = 1_000
        end.sample(p, playing = true)
        p.values["seeking"] = true
        at = 2_000
        end.sample(p, playing = true)
        p.values["seeking"] = false
        at = 3_000
        end.sample(p, playing = true)
        p.values["paused-for-cache"] = true
        at = 4_000
        end.sample(p, playing = false)
        p.values["paused-for-cache"] = false
        at = 7_000
        end.sample(p, playing = true)
        assertTrue(lines.toString(), lines.single().contains("at=playing"))
    }

    @Test
    fun aFailureWritesTheLineAtOnceWithTheFirstBytes() {
        end.opened()
        at = 1_000
        end.failed("-17", null, "playerCantPlay", head = byteArrayOf(0x50, 0x4B, 3, 4, 20, 0, 0, 0))
        assertTrue(lines.toString(), lines.last().startsWith("Video so far:") && "cause=archive-packed" in lines.last())
        end.opened()
        end.failed("-14", null, "playerCantPlay")
        assertTrue(lines.toString(), "cause=sound-error" in lines.last())
        end.opened()
        end.failed("-17", null, "playerCantPlay", starved = true)
        assertTrue(lines.toString(), "cause=line-waiting" in lines.last())
    }
}
