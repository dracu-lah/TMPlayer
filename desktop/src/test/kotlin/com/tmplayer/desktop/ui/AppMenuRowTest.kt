package com.tmplayer.desktop.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOff
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.desktop.os.AppMenuEntry
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class AppMenuRowTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val title = "Add to the app menu"

    @Test
    fun `the keyboard turns the switch on and off, and it is named`() = runComposeUiTest {
        val appDir = tmp.newFolder("mount")
        File(appDir, "usr/share/applications").mkdirs()
        File("packaging/linux/${AppMenuEntry.ENTRY}").copyTo(File(appDir, "usr/share/applications/${AppMenuEntry.ENTRY}"))
        val app = tmp.newFile("TM Player.AppImage")
        val entry = File(tmp.root, "share/applications/${AppMenuEntry.ENTRY}")
        val menu = AppMenuEntry(AppMenuEntry.AppImage(app.absolutePath, appDir), File(tmp.root, "share"))
        setContent { TmMaterialTheme(dark = true) { AppMenuRow(menu) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText(title).assertIsOff()
        assertFalse(entry.exists())

        onNodeWithText(title).performSemanticsAction(SemanticsActions.RequestFocus)
        onNodeWithText(title).performKeyInput { pressKey(Key.Enter) }
        // The switch follows the disk once the write is done.
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(title) and isOn()).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(entry.exists())
        // The system's own checker, where it is installed, takes the launcher written.
        val validate = File("/usr/bin/desktop-file-validate")
        if (validate.canExecute()) {
            val run = ProcessBuilder(validate.path, entry.path).redirectErrorStream(true).start()
            val said = run.inputStream.bufferedReader().readText()
            assertTrue(said, run.waitFor() == 0)
        }

        onNodeWithText(title).performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(title) and isOff()).fetchSemanticsNodes().isNotEmpty() }
        assertFalse(entry.exists())
    }
}
