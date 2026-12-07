package com.tmplayer.data

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Shared code also runs as JavaScript (the web app), where a regex cannot start with an inline flag
 * such as `(?i)`: `new RegExp("(?i)...")` throws "Invalid group" and the whole Home failed to draw
 * (2026-12-08, HomeRows BARE_CODE). Shared code states a flag with `RegexOption` instead.
 */
class JsSafeRegexTest {
    private val inlineFlag = Regex("""\(\?[imsxuU-]+[):]""")

    private fun root(): File {
        val here = File("").absoluteFile
        return if (File(here, "settings.gradle.kts").isFile) here else here.parentFile
    }

    @Test
    fun `no shared source uses an inline regex flag`() {
        val dirs = listOf("core/src/commonMain", "core/src/pureMain", "core/src/webMain", "ui/src/shared")
        val found = dirs.flatMap { dir ->
            File(root(), dir).walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .flatMap { file ->
                    file.readLines().mapIndexedNotNull { i, line ->
                        // A comment may name the flag; code may not.
                        val code = line.substringBefore("//")
                        if (inlineFlag.containsMatchIn(code)) "${file.relativeTo(root()).path}:${i + 1}" else null
                    }
                }
                .toList()
        }
        assertTrue("inline regex flags in shared code (use RegexOption): $found", found.isEmpty())
    }
}
