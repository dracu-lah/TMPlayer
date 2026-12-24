package com.tmplayer.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * UX-F: one act, one word and one sign, on the phone, the television, the desktop and the shared
 * screens. Each act has its one catalog key and English words, its one icon where it has a sign,
 * and the other keys that once said the same, which no screen may use again.
 */
class ActionWordsTest {

    private class Act(
        val key: String,
        val words: String,
        val icon: String? = null,
        /** How the source says the act, to find the lines that must draw [icon]. */
        val said: Regex? = null,
        val retired: List<String> = emptyList(),
    )

    private val acts = listOf(
        Act("common.try_again", "Try again", retired = listOf("commonRetry", "commonReload", "playerReload")),
        Act("common.open_elsewhere", "Open in another app", "OpenExternal", Regex("s\\.commonOpenElsewhere\\b"), listOf("gridOpenInOtherPlayer")),
        Act("common.delete", "Delete"),
        Act("common.back", "Back", retired = listOf("playerGoBack", "playerEndBack")),
        Act("player.quiet_loud_scenes", "Quiet loud scenes", retired = listOf("settingsNightMode", "playerNightModeChip")),
        Act("player.copies", "Versions", retired = listOf("searchCopies")),
        Act("detail.watch_later_add", "Add to Watch later", "Clock", Regex("detailWatchLaterAdd\\b")),
    )

    private val root: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "settings.gradle.kts").exists() }

    private val sources: List<File> = listOf("app/src/main", "desktop/src/main", "ui/src/shared", "core/src/pureMain")
        .flatMap { File(root, it).walk().filter { f -> f.extension == "kt" && "i18n" !in f.path }.toList() }

    private val english = File(root, "core/src/commonMain/resources/i18n/en.json").readText()

    private fun words(key: String): String? {
        val (section, name) = key.split('.')
        val body = english.substringAfter("\n  \"$section\": {").substringBefore("\n  }")
        return Regex("\\n +\"$name\": \"([^\"]*)\"").find(body)?.groupValues?.get(1)
    }

    @Test
    fun `each act has its own words`() {
        for (act in acts) assertEquals(act.key, act.words, words(act.key))
    }

    @Test
    fun `no screen says an act in its old words`() {
        assertTrue(sources.size > 100)
        for (old in acts.flatMap { it.retired }) {
            val use = Regex("\\b(s|L|messages)\\.$old\\b|\\.current\\.$old\\b")
            assertEquals(old, emptyList<String>(), sources.filter { use.containsMatchIn(it.readText()) }.map { it.name })
        }
    }

    @Test
    fun `an act with a sign never wears another`() {
        for (act in acts.filter { it.icon != null }) {
            val drawn = sources.flatMap { file ->
                file.readLines().filter { act.said!!.containsMatchIn(it) && "TmIcons." in it }.map { file.name to it }
            }
            assertTrue("${act.key} is drawn somewhere", drawn.isNotEmpty())
            for ((file, line) in drawn) assertTrue("$file: ${line.trim()}", "TmIcons.${act.icon}" in line)
        }
    }

    @Test
    fun `Watch later is never a bookmark`() {
        val wrong = sources.flatMap { file ->
            val lines = file.readLines()
            lines.indices.filter { "TmIcons.Bookmark" in lines[it] }
                .filter { i -> lines.subList(maxOf(0, i - 4), i + 1).any { "WatchLater" in it } }
                .map { "${file.name}:${it + 1}" }
        }
        assertEquals(emptyList<String>(), wrong)
    }
}
