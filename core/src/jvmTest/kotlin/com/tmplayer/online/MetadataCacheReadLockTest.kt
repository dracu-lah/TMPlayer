package com.tmplayer.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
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
}
