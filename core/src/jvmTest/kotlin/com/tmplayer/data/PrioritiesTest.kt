package com.tmplayer.data

import org.junit.Assert.assertTrue
import org.junit.Test

class PrioritiesTest {

    @Test
    fun `playback is above all, then the seam, heads, downloads and warm-up`() {
        val others = listOf(Priorities.SEAM, Priorities.DOWNLOAD, Priorities.ARCHIVE_HEAD, Priorities.WARMUP)
        assertTrue(others.all { it < Priorities.PLAYBACK })
        assertTrue(Priorities.SEAM > Priorities.DOWNLOAD)
        assertTrue(Priorities.SEAM > Priorities.ARCHIVE_HEAD && Priorities.ARCHIVE_HEAD > Priorities.DOWNLOAD)
        assertTrue(Priorities.DOWNLOAD > Priorities.WARMUP)
        assertTrue((others + Priorities.PLAYBACK).all { it in 1..32 })
    }
}
