package com.tmplayer.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPullTest {
    private val height = 1_000

    @Test
    fun `the picture follows the finger to its point, then gives way`() {
        assertEquals(0f, PullMath.offset(-50f, height), 0f)
        assertEquals(100f, PullMath.offset(100f, height), 0f)
        assertEquals(250f, PullMath.offset(250f, height), 0f)
        assertEquals(350f, PullMath.offset(550f, height), 0f)
        assertEquals(1f, PullMath.scale(0f, height), 0f)
        assertEquals(PullMath.SCALE_AT_REACH, PullMath.scale(900f, height), 0.001f)
    }

    @Test
    fun `where the throw is heading decides`() {
        assertTrue(PullMath.commits(260f, 0f, height))
        assertFalse(PullMath.commits(200f, 0f, height))
        assertTrue("thrown down", PullMath.commits(200f, 800f, height))
        assertFalse("thrown back up", PullMath.commits(300f, -900f, height))
    }

    @Test
    fun `a view not laid out never moves or commits`() {
        assertEquals(0f, PullMath.offset(300f, 0), 0f)
        assertEquals(1f, PullMath.scale(300f, 0), 0f)
        assertFalse(PullMath.commits(300f, 5_000f, 0))
    }
}
