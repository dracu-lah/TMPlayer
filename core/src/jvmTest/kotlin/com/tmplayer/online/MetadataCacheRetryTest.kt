package com.tmplayer.online

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.nio.file.Files

/** Windows refuses to replace a file a reader holds open: the move is tried again. */
class MetadataCacheRetryTest {

    @Test
    fun `an entry held open for a moment is still written`() {
        val dir = Files.createTempDirectory("tm-meta-retry").toFile()
        try {
            val cache = MetadataCache(dir)
            cache.putLogo("title", LogoAnswer("https://example.test/one.png"))
            val real = cache.move
            var refused = 2
            cache.move = { from, to -> if (refused-- > 0) throw IOException("in use") else real(from, to) }
            cache.putLogo("title", LogoAnswer("https://example.test/two.png"))
            assertEquals("https://example.test/two.png", cache.logo("title")?.url)
        } finally {
            dir.deleteRecursively()
        }
    }
}
