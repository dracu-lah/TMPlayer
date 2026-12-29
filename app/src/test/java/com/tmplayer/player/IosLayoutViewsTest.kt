package com.tmplayer.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Kotlin on iOS has no reflection, so a View class named in a layout is made there only when
 * AndroidViews.kt registers it. One left out became a plain FrameLayout, the player wrote a
 * TextView's fields into it, and the app died a few seconds after a video opened (1.29.3-3).
 */
class IosLayoutViewsTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }

    /** Views a layout names that iOS never makes from it, each with the reason. */
    private val notInflated = setOf(
        // exo_player_view.xml is Android's; the iOS PlayerView builds its own frame (PlayerViews.kt).
        "androidx.media3.ui.AspectRatioFrameLayout",
    )

    private fun named(layout: String): Set<String> =
        Regex("""<([a-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+)""").findAll(layout.replace(Regex("""<!--[\s\S]*?-->"""), ""))
            .map { it.groupValues[1] }.toSet()

    @Test
    fun `every view class the layouts name is registered on iOS`() {
        val layouts = File(root, "app/src/main/res").listFiles().orEmpty().filter { it.name.startsWith("layout") }
            .flatMap { it.listFiles().orEmpty().toList() }.filter { it.extension == "xml" }
        val wanted = layouts.flatMap { named(it.readText()) }.toSet() - notInflated
        assertTrue("No layout was read", wanted.isNotEmpty())
        val source = File(root, "ios/kit/src/iosMain/kotlin/com/tmplayer/ios/AndroidViews.kt").readText()
        val registered = Regex("""LayoutInflater\.register\("([^"]+)"\)""").findAll(source).map { it.groupValues[1] }.toSet()
        assertEquals("Register these in AndroidViews.kt", emptySet<String>(), wanted - registered)
    }

    @Test
    fun `the scan reads tags, not comments or plain widgets`() {
        assertEquals(setOf("com.a.B"), named("<!-- <com.x.Y /> --><TextView/><com.a.B android:x=\"1\"/></com.a.B>"))
    }
}
