package com.tmplayer.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The shared update state when a store reports it (Google Play's in-app updates, [Updates.viaStore]):
 * only a build with a store can move it, the version line shows a waiting update, and none of the
 * release feed's own paths runs.
 */
class StoreUpdateStateTest {

    private val release = Release(version = "1.29.0", pageUrl = "https://example.org/r")

    /** Back to nothing on offer, whichever test ran before: only a store build can move the state. */
    private fun reset() {
        Updates.viaStore = true
        Updates.storeState(UpdateState.Idle, answered = false)
        Updates.viaStore = false
    }

    @Before
    fun setUp() {
        Updates.enabled = false
        Updates.viaStore = false
        reset()
    }

    @After
    fun tearDown() {
        Updates.viaStore = false
        Updates.enabled = true
        reset()
    }

    @Test
    fun `a build with no store ignores a store's answer`() {
        Updates.storeState(UpdateState.Available(release))
        assertEquals(UpdateState.Idle, Updates.state.value)
    }

    @Test
    fun `a store build shows the surfaces though the feed is off`() {
        assertTrue(!Updates.visible)
        Updates.viaStore = true
        assertTrue(Updates.visible)
        assertTrue(!Updates.enabled)
    }

    @Test
    fun `a store's answer moves the state and notes that it answered`() {
        Updates.viaStore = true
        Updates.storeState(UpdateState.Available(release))
        assertEquals(UpdateState.Available(release), Updates.state.value)
        assertTrue(Updates.answeredAt.value > 0L)
        Updates.storeState(UpdateState.Downloaded(release), answered = false)
        assertEquals(release, Updates.state.value.release)
    }

    @Test
    fun `the feed's check and download do nothing in a store build`() = kotlinx.coroutines.runBlocking {
        Updates.viaStore = true
        Updates.storeState(UpdateState.Available(release))
        assertEquals(false, Updates.check(quiet = false))
        assertEquals(null, Updates.download(release, java.io.File("unused")))
        assertEquals(UpdateState.Available(release), Updates.state.value)
    }

    @Test
    fun `an update downloaded and waiting is not skipped away, and the version line says so`() {
        Updates.viaStore = true
        Updates.storeState(UpdateState.Downloaded(release))
        Updates.skip()
        assertEquals(UpdateState.Downloaded(release), Updates.state.value)
        assertEquals(VersionState.Available("1.29.0"), VersionLine.state(UpdateState.Downloaded(release), Updates.visible, 1L))
    }

    @Test
    fun `a skipped offer goes, and a failure keeps the release for a retry`() {
        Updates.viaStore = true
        Updates.storeState(UpdateState.Available(release))
        Updates.skip()
        assertEquals(UpdateState.Idle, Updates.state.value)
        Updates.storeState(UpdateState.Failed("no", release))
        Updates.dismiss()
        assertEquals(UpdateState.Available(release), Updates.state.value)
    }
}
