package com.tmplayer.ui.components

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Where content will appear, its skeleton is drawn, never a round loader (LD-1). This lists every
 * place that still draws a spinner, with the number of them in the file, so a new one fails here.
 * A spinner is allowed only where no content is coming: inside a pressed button or row, in a
 * one-line status, in a search field, while video buffers or casts. Bars with a real percentage
 * are not spinners and are not counted.
 */
class SpinnerPlacesSourceTest {

    private val drawn = Regex("""(?<![A-Za-z_])(IndeterminateSpinner|CircularProgressIndicator|BrandLoader|BigLoader|BusySpinner|Spinner)\s*\(""")
    private val webClass = Regex("""class="([^"]*)"""")
    private val webSpinner = Regex("""(?:[a-z-]+-)?(?:spinner|spin|loader)""")

    /** The spinner itself, its platform drawings and the shared wrappers of it. */
    private val parts = setOf("IndeterminateSpinner.kt", "SpinnerPlatformIos.kt", "SpinnerPlatformDesktop.kt", "SpinnerPlatformAndroid.kt")

    private val allowed = mapOf(
        // Not yet moved: the start loader work (SL-1) has these files. Shorten these at the join.
        "MainActivity.kt" to 1,
        "LoginScreen.kt" to 3,
        "BrandLoader.kt" to 3,
        "App.tsx" to 2,
        // Inside a pressed button or a busy row, or beside one.
        "QrScanned.kt" to 1,
        "HeroPill.kt" to 1,
        "FreeUpSpace.kt" to 1,
        "TmButton.kt" to 4,
        "SettingsScreen.kt" to 3,
        "OnlineSubtitlesSettings.kt" to 1,
        "SyncChannelScreen.kt" to 1,
        "msone-sheet.tsx" to 1,
        "FeedbackForm.kt" to 1,
        "FeedbackForm.tsx" to 2,
        "QrStep.tsx" to 2,
        // A one-line status: words say what runs, and nothing of a known shape follows in that place.
        "WorkStatusLine.kt" to 3,
        "WorkStatusLine.tsx" to 1,
        "GlobalStatusLine.kt" to 1,
        "ConnectionBanner.kt" to 1,
        "ConnectionStatus.kt" to 2,
        "TvStatus.kt" to 1,
        "SetupParts.kt" to 2,
        "AddTvDialog.kt" to 1,
        "TitleReportDialog.kt" to 1,
        "PhoneSearch.kt" to 2,
        "ProfilePicker.kt" to 1,
        "ProfileFlow.kt" to 2,
        "SignOut.kt" to 1,
        "SignOutHost.kt" to 1,
        // The page shown while a state is read with no skeleton given (every screen gives one).
        "StateScaffold.kt" to 3,
        // In a search field, while Telegram is asked about what is typed.
        "MediaGridScreen.kt" to 1,
        "ChatChrome.kt" to 1,
        // Video buffering and casting.
        "CastRemote.kt" to 2,
        "CastControls.kt" to 3,
        "PlayerOverlay.kt" to 2,
        "Chrome.tsx" to 2,
        "loader.tsx" to 1,
    )

    @Test
    fun aSpinnerIsDrawnOnlyWhereNoContentIsComing() {
        val root = generateSequence(File(".").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile }
        val sources = listOf(
            "ui/src/shared/kotlin", "ui/src/androidMain/kotlin", "ui/src/jvmMain/kotlin", "ui/src/iosMain/kotlin",
            "app/src/main/java", "desktop/src/main/kotlin", "webapp/src",
        )
        val files = sources.flatMap { path ->
            File(root, path).walkTopDown().filter { it.extension in setOf("kt", "tsx") && it.name !in parts && ".test." !in it.name }.toList()
        }
        val found = files.groupBy { it.name }.mapValues { (name, same) ->
            same.sumOf { file -> count(name, file.readLines().filterNot(::comment)) }
        }.filterValues { it > 0 }
        assertEquals("spinners outside the allowed places: draw a skeleton there (Skeleton.kt)", allowed.toSortedMap(), found.toSortedMap())
    }

    private fun comment(line: String) = line.trimStart().let { it.startsWith("*") || it.startsWith("//") || it.startsWith("/*") || it.startsWith("import ") }

    private fun count(name: String, lines: List<String>): Int = lines.sumOf { line ->
        if (name.endsWith(".tsx")) {
            webClass.findAll(line).count { match -> match.groupValues[1].split(' ').any(webSpinner::matches) }
        } else {
            drawn.findAll(line).count { !line.substring(0, it.range.first).trimEnd().endsWith("fun") }
        }
    }
}
