package com.tmplayer.desktop.os

import java.io.File
import java.nio.file.Files
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

/** A screen reader bridge this runtime lacks must not stop the toolkit starting (Sentry 4M). */
class AssistiveTechnologyGuardTest {

    private val bridge = "com.sun.java.accessibility.AccessBridge"
    private val none = emptyList<File>()

    private fun props(vararg pairs: Pair<String, String>): MutableMap<Any, Any> = HashMap<Any, Any>().apply { pairs.forEach { put(it.first, it.second) } }

    @Test
    fun `a missing bridge in the property is cleared`() {
        val p = props(AssistiveTechnologyGuard.PROPERTY to bridge)
        val dropped = AssistiveTechnologyGuard.apply(p, none) { false }
        assertEquals(listOf(bridge), dropped)
        assertEquals("", p[AssistiveTechnologyGuard.PROPERTY])
    }

    @Test
    fun `a bridge named in the user's file is cleared by an empty property so the file is never read`() {
        val dir = Files.createTempDirectory("a11y").toFile().apply { deleteOnExit() }
        val file = File(dir, ".accessibility.properties").apply {
            writeText("assistive_technologies=$bridge\n")
            deleteOnExit()
        }
        val p = props()
        val dropped = AssistiveTechnologyGuard.apply(p, listOf(file)) { false }
        assertEquals(listOf(bridge), dropped)
        assertEquals("", p[AssistiveTechnologyGuard.PROPERTY])
    }

    @Test
    fun `a bridge that loads is left alone, and only the missing one of two goes`() {
        val p = props(AssistiveTechnologyGuard.PROPERTY to "$bridge,other.Reader")
        val dropped = AssistiveTechnologyGuard.apply(p, none) { it == "other.Reader" }
        assertEquals(listOf(bridge), dropped)
        assertEquals("other.Reader", p[AssistiveTechnologyGuard.PROPERTY])

        val all = props(AssistiveTechnologyGuard.PROPERTY to bridge)
        assertTrue(AssistiveTechnologyGuard.apply(all, none) { true }.isEmpty())
        assertEquals(bridge, all[AssistiveTechnologyGuard.PROPERTY])
    }

    @Test
    fun `nothing named means nothing changes`() {
        val p = props()
        assertTrue(AssistiveTechnologyGuard.apply(p, listOf(File("/no/such/file"))) { false }.isEmpty())
        assertNull(p[AssistiveTechnologyGuard.PROPERTY])
    }

    @Test
    fun `a loader that throws counts as missing and garbage never escapes`() {
        val p = props(AssistiveTechnologyGuard.PROPERTY to " , ,$bridge,,")
        val dropped = AssistiveTechnologyGuard.apply(p, none) { error("boom") }
        assertEquals(listOf(bridge), dropped)
        assertEquals("", p[AssistiveTechnologyGuard.PROPERTY])
    }

    @Test
    fun `a running screen reader gets the bridge where nothing is named`() {
        val p = props()
        assertTrue(AssistiveTechnologyGuard.apply(p, none, { true }) { true }.isEmpty())
        assertEquals(bridge, p[AssistiveTechnologyGuard.PROPERTY])
    }

    @Test
    fun `no screen reader, or a runtime without the module, names nothing`() {
        val quiet = props()
        AssistiveTechnologyGuard.apply(quiet, none, { false }) { true }
        assertNull(quiet[AssistiveTechnologyGuard.PROPERTY])

        val trimmed = props()
        AssistiveTechnologyGuard.apply(trimmed, none, { true }) { false }
        assertNull(trimmed[AssistiveTechnologyGuard.PROPERTY])
    }

    @Test
    fun `a screen reader does not overrule what is already named, and a failing check names nothing`() {
        val off = props(AssistiveTechnologyGuard.PROPERTY to "")
        AssistiveTechnologyGuard.apply(off, none, { true }) { true }
        assertEquals("", off[AssistiveTechnologyGuard.PROPERTY])

        val broken = props()
        AssistiveTechnologyGuard.apply(broken, none, { error("boom") }) { true }
        assertEquals("", broken[AssistiveTechnologyGuard.PROPERTY])
    }

    @Test
    fun `the real defaults run without throwing on this machine`() {
        AssistiveTechnologyGuard.apply()
    }
}
