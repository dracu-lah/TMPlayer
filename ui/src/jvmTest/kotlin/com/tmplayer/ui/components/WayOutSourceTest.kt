package com.tmplayer.ui.components

import java.io.File
import org.junit.Test
import org.junit.Assert.assertTrue

/**
 * A file that opens a window or a sheet of its own must also draw a way out of it (CB-1): a button,
 * or one of the shared parts that brings Close with it. Back and a tap outside are not enough, for
 * a viewer who cannot see them.
 */
class WayOutSourceTest {

    private val opens = Regex("""(?<![A-Za-z])(Dialog|BasicAlertDialog|ModalBottomSheet|FloatingWindow)\(\s*(onDismiss|onDismissRequest)\b""")
    private val waysOut = Regex("""CloseButton|confirmButton|dismissButton|TextButton|TmButton|TmSecondaryButton|ReviewButton|TvPill|OverlayButton|PressIconButton""")

    /** A window with no button of its own: what it holds draws the way out, or it is a picture. */
    private val drawnElsewhere = setOf("ShowMenu.kt", "DetailHero.kt", "FloatingWindow.kt")

    /** Windows whose way out is another part: each file must still hold the line that draws it. */
    private val ownWayOut = mapOf(
        // A plain menu with no Close (user, 2026-12-24): Back, and the remote's Menu key.
        "TvAccountSheet.kt" to "event.key == Key.Menu",
        "SponsorScan.kt" to "SupportButton(s.commonBack, onBack",
        "SponsorSheet.kt" to "s.supportSheetClose",
        "SponsorThanks.kt" to "SupportButton(s.supportThanksDone, onDone",
        "SupportCards.kt" to "SupportButton(s.commonClose, onClose",
        "EnginePopover.kt" to "ChoicePopover(",
        // The kids lock's PIN pad, whose Cancel is its own.
        "Chats.kt" to "KidsPinPad(",
        // The Chats tab's PIN pad, the app's and the desktop's: its Cancel is its own too.
        "ChatsDoor.kt" to "onCancel = door::drop",
        "ChatsTabDoor.kt" to "onCancel = state::dropChatsAsk",
        "FolderIconDialog.kt" to "HeroPill(s.commonDone, onDone",
        // A remote only: Back closes it, a Close button was taken out on purpose (AS-1).
        "TvAccountSheet.kt" to "onDismissRequest = close",
        "QrEnlarged.kt" to "contentDescription = s.commonClose",
        // Pages: a finger gets the round Back or Close, a remote has Back.
        // Close is a PickButton, which the list of buttons above does not name.
        "PickCard.kt" to "PickButton(s.commonClose, null, onClose",
        "ListPage.kt" to "FloatingBackButton(",
        "MediaDetailSheet.kt" to "onClose = back",
        "SeriesScreens.kt" to "else motion.close).takeIf { touch }",
    )

    @Test
    fun everyWindowHasAWayOutOnScreen() {
        val root = generateSequence(File(".").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile }
        val sources = listOf("ui/src/shared/kotlin", "app/src/main/java", "desktop/src/main/kotlin")
        val missing = sources.flatMap { File(root, it).walkTopDown().filter { f -> f.extension == "kt" }.toList() }
            .filter { it.name !in drawnElsewhere }
            .filter { file ->
                val text = file.readText()
                opens.containsMatchIn(text) && !waysOut.containsMatchIn(text) && ownWayOut[file.name]?.let { it in text } != true
            }
            .map { it.name }
        assertTrue("no way out on screen: $missing", missing.isEmpty())
    }
}
