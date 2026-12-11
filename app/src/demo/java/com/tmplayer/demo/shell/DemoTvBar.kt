package com.tmplayer.demo.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import com.tmplayer.data.Account
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.browse.TouchNav
import com.tmplayer.ui.browse.TvBarFrame
import com.tmplayer.ui.browse.TvBarTab
import com.tmplayer.ui.browse.TvTopBar

/** The top bar's places over a demo library with [favoriteCount] starred chats, for the television layout. */
internal fun demoTvNav(
    account: Account,
    favoriteCount: Int,
    onHome: () -> Unit = {},
    onChats: () -> Unit = {},
    onSettings: () -> Unit = {},
    onDownloads: () -> Unit = {},
    onFavourites: () -> Unit = {},
    onHistory: () -> Unit = {},
) = TouchNav(
    account = account,
    favoriteCount = favoriteCount,
    downloadCount = 0,
    updateVersion = null,
    onHome = onHome,
    onChats = onChats,
    onSearch = {},
    onSettings = onSettings,
    onFavourites = onFavourites,
    onDownloads = onDownloads,
    onHistory = { onHistory() },
    onUpdate = {},
)

/**
 * A screen under the television's top bar, as MainActivity puts it; a tab picked on it, or a row
 * of the account's menu, goes to [go] with the screen's name. Phones get [content] alone.
 */
@Composable
internal fun DemoTvBar(
    shown: Boolean,
    current: TvBarTab?,
    inProfile: Boolean,
    account: Account,
    favoriteCount: Int,
    go: (String) -> Unit,
    content: @Composable () -> Unit,
) {
    if (!FormFactor.isTv(LocalContext.current)) {
        content()
        return
    }
    val barFocus = remember { FocusRequester() }
    val pageFocus = remember { FocusRequester() }
    val bar = demoTvNav(
        account = account,
        favoriteCount = favoriteCount,
        onHome = { go("home") },
        onChats = { go("chats") },
        onSettings = { go("settings") },
        onDownloads = { go("downloads") },
    )
    TvBarFrame(
        shown = shown,
        barFocus = barFocus,
        contentFocus = pageFocus,
        bar = {
            TvTopBar(
                nav = bar,
                current = current,
                inProfile = inProfile,
                downloadsShown = inProfile,
                searchOpen = false,
                onHome = bar.onHome,
                onChats = bar.onChats,
                onSearch = { go("chats") },
                onRefresh = null,
                currentFocus = barFocus,
                contentFocus = pageFocus,
                overArt = false,
            )
        },
        content = content,
    )
}
