package com.tmplayer.desktop.os

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

private const val SHORT_TMP = 40

class InstanceLockTest {

    /**
     * A socket's path has a 108 byte limit, so the folders here are made under a short temp
     * directory even when the build points java.io.tmpdir somewhere deep (a worktree's build
     * folder): the fallback the lock takes for a deep folder is java.io.tmpdir itself.
     */
    private val shortTmp: File = File(System.getProperty("java.io.tmpdir")).takeIf { it.absolutePath.length <= SHORT_TMP }
        ?: File("/tmp").takeIf { it.isDirectory && it.canWrite() }
        ?: File(System.getProperty("java.io.tmpdir"))

    private val tmpdirBefore: String? = System.getProperty("java.io.tmpdir")

    @get:Rule
    val tmp = TemporaryFolder(shortTmp)

    @org.junit.Before
    fun shortTempDirectory() {
        System.setProperty("java.io.tmpdir", shortTmp.absolutePath)
    }

    @org.junit.After
    fun restoreTempDirectory() {
        if (tmpdirBefore != null) System.setProperty("java.io.tmpdir", tmpdirBefore)
    }

    @Test
    fun `a second launch forwards its arguments to the first and is told to exit`() {
        val received = LinkedBlockingQueue<List<String>>()
        val first = InstanceLock(tmp.root)
        val second = InstanceLock(tmp.root)
        val third = InstanceLock(tmp.root)
        try {
            assertTrue(first.acquire(emptyList()) { received.put(it) })
            first.ready = true

            assertFalse(second.acquire(listOf("tg://resolve?domain=example", "--fullscreen")) { error("never") })
            assertEquals(listOf("tg://resolve?domain=example", "--fullscreen"), received.poll(5, TimeUnit.SECONDS))

            // No arguments is still a message: it means "show the window".
            assertFalse(third.acquire(emptyList()) { error("never") })
            assertEquals(emptyList<String>(), received.poll(5, TimeUnit.SECONDS))
        } finally {
            first.close()
            second.close()
            third.close()
        }
    }

    @Test
    fun `the lock is free again once the first closes, even with a stale socket file left`() {
        val first = InstanceLock(tmp.root)
        assertTrue(first.acquire(emptyList()) { })
        first.close()
        first.socketFile.writeText("left behind by a crash")

        val next = InstanceLock(tmp.root)
        try {
            assertTrue(next.acquire(emptyList()) { })
        } finally {
            next.close()
        }
    }

    @Test
    fun `a directory too deep for a socket path falls back to the temp directory`() {
        val deep = File(tmp.root, "a".repeat(60) + "/" + "b".repeat(60))
        val path = InstanceLock.socketPath(deep, "instance")
        assertTrue(path.absolutePath.startsWith(File(System.getProperty("java.io.tmpdir")).absolutePath))
        assertEquals(path, InstanceLock.socketPath(deep, "instance"))

        val received = LinkedBlockingQueue<List<String>>()
        val first = InstanceLock(deep)
        val second = InstanceLock(deep)
        try {
            assertTrue(first.acquire(emptyList()) { received.put(it) })
            first.ready = true
            assertFalse(second.acquire(listOf("x")) { })
            assertEquals(listOf("x"), received.poll(5, TimeUnit.SECONDS))
        } finally {
            first.close()
            second.close()
        }
    }

    @Test
    fun `a first launch with no window yet is told starting, and a later launch leaves it be`() {
        val received = LinkedBlockingQueue<List<String>>()
        val first = InstanceLock(tmp.root)
        val second = InstanceLock(tmp.root)
        try {
            assertTrue(first.acquire(emptyList()) { received.put(it) })
            // Same process, so never a candidate for ending, however long it has been starting.
            assertFalse(second.acquire(listOf("x")) { })
            assertEquals(null, received.poll(300, TimeUnit.MILLISECONDS))
        } finally {
            first.close()
            second.close()
        }
    }

    @Test
    fun `a holder stuck without a window is ended and the later launch takes over`() {
        val java = File(System.getProperty("java.home"), "bin/java").absolutePath
        val child = ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), StuckHolder::class.java.name, tmp.root.absolutePath)
            .redirectErrorStream(true)
            .start()
        try {
            // Wait for the child to take the lock and write its pid.
            val pid = File(tmp.root, "instance.pid")
            val deadline = System.currentTimeMillis() + 20_000
            while (!pid.isFile && System.currentTimeMillis() < deadline) Thread.sleep(100)
            // The message is built only on failure: reading the child's output waits for it to end, and it sleeps for a minute.
            if (!pid.isFile) {
                child.destroyForcibly().waitFor()
                fail("child never took the lock: " + child.inputStream.bufferedReader().readText().take(500))
            }

            val later = InstanceLock(tmp.root, stuckAfterMs = 0)
            try {
                assertTrue(later.acquire(emptyList()) { })
                assertFalse(child.isAlive)
            } finally {
                later.close()
            }
        } finally {
            child.destroyForcibly()
        }
    }
}

/** A first launch that takes the lock and never shows a window. */
object StuckHolder {
    @JvmStatic
    fun main(args: Array<String>) {
        InstanceLock(File(args[0])).acquire(emptyList()) { }
        Thread.sleep(60_000)
    }
}
