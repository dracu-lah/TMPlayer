package com.tmplayer.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Home's cards read logos and extras on several threads while another writes: a read waits for nobody. */
class MetadataCacheReadLockTest {

    @Test
    fun `a read does not wait for the writers' lock`() {
        val dir = Files.createTempDirectory("tm-meta-lock").toFile()
        try {
            val cache = MetadataCache(dir)
            cache.putLogo("title", LogoAnswer("https://example.test/logo.png"))
            cache.putExtras("title", MetaExtras())
            val done = CountDownLatch(1)
            var logo: LogoAnswer? = null
            var extras: MetaExtras? = null
            synchronized(cache) {
                thread {
                    logo = cache.logo("title")
                    extras = cache.extras("title")
                    done.countDown()
                }
                assertTrue("a read waited for the lock", done.await(5, TimeUnit.SECONDS))
            }
            assertEquals("https://example.test/logo.png", logo?.url)
            assertEquals(MetaExtras(), extras)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `a write that cannot land leaves no temporary file behind`() {
        val dir = Files.createTempDirectory("tm-meta-tmp").toFile()
        try {
            val cache = MetadataCache(dir)
            cache.putLogo("title", LogoAnswer("https://example.test/one.png"))
            // A folder with something in it where the entry goes: neither delete nor rename can pass.
            val entry = File(dir, "logos").listFiles()!!.single()
            entry.delete()
            File(entry, "held").mkdirs()
            cache.putLogo("title", LogoAnswer("https://example.test/two.png"))
            assertEquals(emptyList<String>(), File(dir, "logos").listFiles()!!.map { it.name }.filter { it.endsWith(".tmp") })
        } finally {
            dir.deleteRecursively()
        }
    }
}
