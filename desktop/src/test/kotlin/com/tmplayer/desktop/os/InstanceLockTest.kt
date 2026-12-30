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
    fun `a holder stuck without a window is ended and the later launch takes over`() = withStuckHolder { child ->
        val later = InstanceLock(tmp.root, stuckAfterMs = 0)
        try {
            assertTrue(later.acquire(emptyList()) { })
            assertFalse(child.isAlive)
        } finally {
            later.close()
        }
    }

    @Test
    fun `a stuck copy in another AppImage mount is ended`() = withStuckHolder { child ->
        val later = InstanceLock(tmp.root, stuckAfterMs = 0, facts = mounted(child))
        try {
            assertTrue(later.acquire(emptyList()) { })
            assertFalse(child.isAlive)
        } finally {
            later.close()
        }
    }

    @Test
    fun `another program, another user or a reused process id is left running`() = withStuckHolder { child ->
        val refused = listOf(
            mounted(child) { it.copy(command = "/usr/bin/java") },
            mounted(child) { it.copy(user = "somebody-else") },
            mounted(child) { it.copy(started = java.time.Instant.now().plusSeconds(60)) },
        )
        for (facts in refused) {
            val later = InstanceLock(tmp.root, stuckAfterMs = 0, facts = facts)
            try {
                assertFalse(later.acquire(emptyList()) { })
                assertTrue(child.isAlive)
            } finally {
                later.close()
            }
        }
    }

    @Test
    fun `a copy in another mount that does not answer is left running`() = withStuckHolder { child ->
        val later = InstanceLock(tmp.root, stuckAfterMs = 0, facts = mounted(child))
        // Without its socket nothing says whether its window is up.
        assertTrue(later.socketFile.delete())
        try {
            assertFalse(later.acquire(emptyList()) { })
            assertTrue(child.isAlive)
        } finally {
            later.close()
        }
    }

    @Test
    fun `a copy in another mount whose window is up is handed to and left running`() = withStuckHolder("ready") { child ->
        val later = InstanceLock(tmp.root, stuckAfterMs = 0, facts = mounted(child))
        try {
            assertFalse(later.acquire(emptyList()) { })
            assertTrue(child.isAlive)
        } finally {
            later.close()
        }
    }

    @Test
    fun `only the launcher of a mount or an extracted AppImage may stand for another`() {
        val start = java.time.Instant.parse("2026-01-01T00:00:00Z")
        fun facts(command: String?, user: String? = "me") = InstanceLock.ProcessFacts(command, user, start)
        fun ends(holder: String?, self: String, starting: Boolean = true, ageMs: Long = 61_000) =
            InstanceLock.mayEnd(facts(holder), facts(self), starting, start.plusSeconds(1), start.plusMillis(ageMs), 60_000)

        val tail = "usr/lib/tmplayer/bin/TMPlayer"
        val mount = "/tmp/.mount_TMPlaybebMEH/$tail"
        assertTrue(ends("/tmp/.mount_TMPlaybIjnDl/$tail", mount))
        assertTrue(ends("/var/tmp/appimage_extracted_0a1b2c/$tail", mount))
        assertFalse(ends("/opt/tmplayer/bin/TMPlayer", mount))
        assertFalse(ends("/home/me/.mount_x/bin/TMPlayer", mount))
        assertFalse(ends("/tmp/.mount_Other/usr/lib/other/bin/TMPlayer", mount))
        assertFalse(ends("/tmp/.mount_TMPlaybIjnDl/$tail (deleted)", mount))
        assertFalse(ends("/tmp/.mount_TMPlaybIjnDl/$tail", "/opt/tmplayer/bin/TMPlayer"))
        assertFalse(ends(null, mount))
        assertFalse(ends("/tmp/.mount_TMPlaybIjnDl/$tail", mount, starting = false))
        assertFalse(ends("/tmp/.mount_TMPlaybIjnDl/$tail", mount, ageMs = 59_000))
        assertFalse(InstanceLock.mayEnd(facts(mount, null), facts(mount + "x", null), true, start, start.plusSeconds(99), 0))
    }

    /** The real processes' facts, as if each ran from a mount of its own; [change] spoils the holder's. */
    private fun mounted(
        child: Process,
        change: (InstanceLock.ProcessFacts) -> InstanceLock.ProcessFacts = { it },
    ): (ProcessHandle) -> InstanceLock.ProcessFacts = { process ->
        val holder = process.pid() == child.pid()
        val facts = InstanceLock.ProcessFacts.of(process)
            .copy(command = "/tmp/.mount_TMPlay${if (holder) "A" else "B"}/usr/lib/tmplayer/bin/TMPlayer")
        if (holder) change(facts) else facts
    }

    /** Runs [check] against a child of this test that holds the lock; no other process is ever ended. */
    private fun withStuckHolder(vararg args: String, check: (Process) -> Unit) {
        val java = File(System.getProperty("java.home"), "bin/java").absolutePath
        val child = ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), StuckHolder::class.java.name, tmp.root.absolutePath, *args)
            .redirectErrorStream(true)
            .start()
        try {
            // Wait for the child to take the lock, write its pid and listen.
            val pid = File(tmp.root, "instance.pid")
            val socket = InstanceLock.socketPath(tmp.root, "instance")
            val deadline = System.currentTimeMillis() + 20_000
            while (!(pid.isFile && pid.length() > 0 && socket.exists()) && System.currentTimeMillis() < deadline) Thread.sleep(100)
            // The message is built only on failure: reading the child's output waits for it to end, and it sleeps for a minute.
            if (!socket.exists()) {
                child.destroyForcibly().waitFor()
                fail("child never took the lock: " + child.inputStream.bufferedReader().readText().take(500))
            }
            check(child)
        } finally {
            child.destroyForcibly()
        }
    }
}

/** A first launch that takes the lock and never shows a window, unless told to say it has one. */
object StuckHolder {
    @JvmStatic
    fun main(args: Array<String>) {
        val lock = InstanceLock(File(args[0]))
        lock.ready = args.getOrNull(1) == "ready"
        lock.acquire(emptyList()) { }
        Thread.sleep(60_000)
    }
}
