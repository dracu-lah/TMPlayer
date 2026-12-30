package com.tmplayer.desktop.os

import androidx.compose.runtime.Composable
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyShortcut
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.MenuBar
import com.tmplayer.desktop.ui.Destination
import com.tmplayer.desktop.ui.ShellState
import com.tmplayer.i18n.L
import com.tmplayer.platform.Logger
import java.awt.Desktop

/**
 * A Mac's menu bar, and its own Quit, About and Settings. The items carry no key of their own but
 * Minimise: the shell answers those keys already (ShellKeys), and a second answer would undo a
 * toggle. Not looked at on a Mac.
 */
object MacMenu {
    enum class Item { Settings, Search, Refresh, FullScreen, Minimise, Shortcuts }

    /** The menus in order, each with its title and its lines. */
    fun menus(): List<Pair<String, List<Pair<Item, String>>>> = listOf(
        L.keysShellGroupGo to listOf(
            Item.Settings to L.keysShellRowSettings,
            Item.Search to L.keysShellRowSearchPage,
        ),
        L.keysGroupWindow to listOf(
            Item.Refresh to L.keysShellRowRefresh,
            Item.FullScreen to L.keysRowFullscreen,
            Item.Minimise to L.windowMinimize,
            Item.Shortcuts to L.keysShellTitle,
        ),
    )

    /** The menu bar at the top of the screen rather than inside the window. Before AWT starts. */
    fun beforeAwt() {
        if (OsInfo.isMac) System.setProperty("apple.laf.useScreenMenuBar", "true")
    }

    /**
     * The application menu's About, Settings and Quit, which otherwise say nothing of ours and end
     * the process without a question. [quit] is given the two ways to answer: `true` when the app
     * may be ended now.
     */
    fun handlers(about: () -> Unit, settings: () -> Unit, quit: ((leave: Boolean) -> Unit) -> Unit) {
        if (!OsInfo.isMac) return
        runCatching {
            val desktop = Desktop.getDesktop()
            if (desktop.isSupported(Desktop.Action.APP_ABOUT)) desktop.setAboutHandler { about() }
            if (desktop.isSupported(Desktop.Action.APP_PREFERENCES)) desktop.setPreferencesHandler { settings() }
            if (desktop.isSupported(Desktop.Action.APP_QUIT_HANDLER)) {
                desktop.setQuitHandler { _, response -> quit { leave -> if (leave) response.performQuit() else response.cancelQuit() } }
            }
        }.onFailure { Logger.w("MacMenu", "no application menu handlers: ${it.message}") }
    }
}

/**
 * A menu line pressed: what the same key does, from the player too, which the page's lines close.
 * Behind the profile gate only the window's own lines act. [minimise] is the window's.
 */
internal fun ShellState.fromMenu(item: MacMenu.Item, minimise: () -> Unit) {
    when (item) {
        MacMenu.Item.FullScreen -> fullscreen = !fullscreen
        MacMenu.Item.Minimise -> minimise()
        else -> if (shellShown) {
            if (item != MacMenu.Item.Refresh && playerUp) closePlayer()
            when (item) {
                MacMenu.Item.Settings -> go(Destination.Settings)
                MacMenu.Item.Search -> focusSearch()
                MacMenu.Item.Shortcuts -> shortcutsOpen = true
                else -> if (!playerUp) refreshAction?.invoke()
            }
        }
    }
}

@Composable
fun FrameWindowScope.MacMenuBar(onItem: (MacMenu.Item) -> Unit) {
    if (!OsInfo.isMac) return
    MenuBar {
        MacMenu.menus().forEach { (title, items) ->
            Menu(title) {
                items.forEach { (item, label) ->
                    Item(
                        label,
                        shortcut = if (item == MacMenu.Item.Minimise) KeyShortcut(Key.M, meta = true) else null,
                        onClick = { onItem(item) },
                    )
                }
            }
        }
    }
}
