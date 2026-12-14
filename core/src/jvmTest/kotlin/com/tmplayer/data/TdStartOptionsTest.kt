package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TdStartOptionsTest {

    @Test
    fun `every option set at start stays on this device`() {
        val unknown = TdStartOptions.ON_READY.map { it.first }.filterNot { it in TdStartOptions.LOCAL_ONLY }
        assertEquals("not read in TDLib's source as local only: $unknown", emptyList<String>(), unknown)
    }

    @Test
    fun `every value is one onReady can send`() {
        TdStartOptions.ON_READY.forEach { (name, value) ->
            assertTrue("$name is ${value::class.simpleName}", value is Boolean || value is Int)
        }
        assertEquals(TdStartOptions.ON_READY.size, TdStartOptions.ON_READY.map { it.first }.toSet().size)
    }

    @Test
    fun `network counts are not written to the binlog while a video streams`() {
        assertTrue("disable_persistent_network_statistics" to true in TdStartOptions.ON_READY)
    }

    @Test
    fun `no option is set by name anywhere else`() {
        val core = if (File("core/src").isDirectory) File("core") else File(".")
        assertTrue("run from the repository or core/", core.resolve("src/commonMain").isDirectory)
        val roots = listOf("src", "../app/src", "../desktop/src", "../ui/src", "../ios").map(core::resolve).filter { it.isDirectory }
        val named = Regex("""setOption\(\s*"([a-z_]+)"""")
        val found = roots.flatMap { root ->
            root.walk().filter { it.isFile && it.extension == "kt" && "Test" !in it.name && it.name != "MpvPlaybackEngine.kt" }
                .flatMap { file -> named.findAll(file.readText()).map { "${file.name}: ${it.groupValues[1]}" } }
                .toList()
        }
        assertEquals("set options through TdStartOptions so the local-only check sees them", emptyList<String>(), found)
    }
}
