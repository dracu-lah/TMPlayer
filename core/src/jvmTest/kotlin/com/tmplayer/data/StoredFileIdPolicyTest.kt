package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * Who may still take a stored file id on trust ([Td.currentFileId]): it answers with whatever holds
 * bytes under the number, which after a restart can be a thumbnail or another video. Anything that
 * measures, shows as complete, opens, copies or removes a stored row asks [Td.provenFileId]; what is
 * left is playback, which never waits on a lookup.
 */
class StoredFileIdPolicyTest {
    private val allowed = mapOf(
        // The function itself.
        "core/src/commonMain/kotlin/com/tmplayer/data/Td.kt" to 1,
        // The interface, its Live half and the default proof of a fake whose ids never move.
        "core/src/commonMain/kotlin/com/tmplayer/data/WatchCacheRules.kt" to 4,
        // A cut video's pieces, as they are played.
        "app/src/main/java/com/tmplayer/player/PlayerActivity.kt" to 1,
        // What is about to be played, and the room made for it.
        "desktop/src/main/kotlin/com/tmplayer/desktop/player/PlayerMedia.kt" to 3,
    )

    @Test
    fun `only playback takes a stored file id on trust`() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile }
        val uses = Regex("""\bcurrentFileId\(""")
        val found = listOf("core/src/commonMain", "app/src/main", "desktop/src/main", "ui/src")
            .flatMap { File(root, it).walkTopDown().filter { f -> f.extension == "kt" && "Test" !in f.path }.toList() }
            .associate { f ->
                f.relativeTo(root).invariantSeparatorsPath to f.readLines()
                    .filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("//") }
                    .sumOf { uses.findAll(it).count() }
            }
            .filterValues { it > 0 }
        assertEquals(allowed, found)
    }
}
