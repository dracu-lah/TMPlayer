package com.tmplayer.data

import com.tmplayer.data.CalmJoin.Guard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CalmJoinTest {

    private val old = listOf(setOf("a"), setOf("b"), setOf("c"), setOf("d"))

    /** "d" folded into "b": the second card takes copies in, the last goes. */
    private val joined = listOf(setOf("a"), setOf("b", "d"), setOf("c"))

    /** "a" folded into "b": everything moves up. */
    private val moved = listOf(setOf("b", "a"), setOf("c"), setOf("d"))

    @Test
    fun `a page not used yet joins at once, by touch or mouse`() {
        assertTrue(CalmJoin.may(old, moved, Guard(lastVisible = 3)))
    }

    @Test
    fun `a used page keeps every card on screen as it was`() {
        assertFalse(CalmJoin.may(old, joined, Guard(touched = true, lastVisible = 1)))
        assertTrue(CalmJoin.may(old, joined, Guard(touched = true, lastVisible = 0)))
    }

    @Test
    fun `nothing changes while scrolling or pressed`() {
        assertFalse(CalmJoin.may(old, joined, Guard(moving = true, lastVisible = 0)))
        assertFalse(CalmJoin.may(old, joined, Guard(tv = true, moving = true, focused = 0)))
    }

    @Test
    fun `the remote's card and all before it stay, and it may take copies in`() {
        assertTrue(CalmJoin.may(old, joined, Guard(tv = true, focused = 1, lastVisible = 3)))
        assertFalse(CalmJoin.may(old, joined, Guard(tv = true, focused = 2, lastVisible = 3)))
        // The first card may take a later one in too: the remote stays on it, under its new key if the
        // lead file changed (LateShelfTvFocusTest).
        assertTrue(CalmJoin.may(old, moved, Guard(tv = true, focused = 0)))
        assertFalse(CalmJoin.may(old, moved, Guard(tv = true, focused = 2)))
    }

    @Test
    fun `with the remote off the grid what is on screen stays`() {
        assertFalse(CalmJoin.may(old, joined, Guard(tv = true, lastVisible = 3)))
    }
}
