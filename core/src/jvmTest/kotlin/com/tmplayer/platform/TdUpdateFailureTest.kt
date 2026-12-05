package com.tmplayer.platform

import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The wrapper's missing-field failure is contained off the main thread, a few times, and nothing else is (issue 29). */
class TdUpdateFailureTest {

    @BeforeTest
    fun reset() = TdUpdateFailure.reset()

    private val wrapper = NoSuchElementException("Key background is missing in the map.")

    @Test
    fun `the wrapper failure is contained off the main thread`() {
        assertTrue(TdUpdateFailure.contain(wrapper, onMainThread = false))
        assertTrue(TdUpdateFailure.contain(NoSuchElementException("Key photo is missing in the map."), onMainThread = false))
        assertTrue(TdUpdateFailure.contain(RuntimeException("boxed", wrapper), onMainThread = false))
    }

    @Test
    fun `the main thread, other errors and garbage are not`() {
        assertFalse(TdUpdateFailure.contain(wrapper, onMainThread = true))
        assertFalse(TdUpdateFailure.contain(null, onMainThread = false))
        assertFalse(TdUpdateFailure.contain(NoSuchElementException(), onMainThread = false))
        assertFalse(TdUpdateFailure.contain(NoSuchElementException("Key  is missing in the map."), onMainThread = false))
        assertFalse(TdUpdateFailure.contain(NoSuchElementException("Collection is empty."), onMainThread = false))
        assertFalse(TdUpdateFailure.contain(IllegalStateException("Key background is missing in the map."), onMainThread = false))
        val a = RuntimeException("a")
        val b = RuntimeException("b")
        a.initCause(b)
        b.initCause(a)
        assertFalse(TdUpdateFailure.contain(a, onMainThread = false))
    }

    @Test
    fun `a failure that keeps coming crashes after the limit`() {
        repeat(TdUpdateFailure.LIMIT) { assertTrue(TdUpdateFailure.contain(wrapper, onMainThread = false)) }
        assertFalse(TdUpdateFailure.contain(wrapper, onMainThread = false))
    }

    @Test
    fun `a title called Background in a message is not the wrapper failure`() {
        assertFalse(TdUpdateFailure.matches(IllegalArgumentException("Background")))
        assertFalse(TdUpdateFailure.matches(NoSuchElementException("Background")))
    }
}
