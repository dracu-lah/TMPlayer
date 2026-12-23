package com.tmplayer.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.tmplayer.App
import com.tmplayer.data.ChatRepository
import com.tmplayer.data.HandMerge
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.Td
import com.tmplayer.ui.components.MenuAction
import com.tmplayer.ui.components.TvMenu
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import kotlinx.coroutines.launch

/** "Same video as...": the chat's cards of a like name, on the phone and the television. */
@Composable
fun SameVideoMenu(item: MediaItem, settings: SettingsStore, onJoined: () -> Unit, onDismiss: () -> Unit) {
    val s = LocalStrings.current
    // Null while the chat is being searched.
    val cards by produceState<List<MediaItem>?>(initialValue = null, item.id) {
        value = runCatching {
            val repository = ChatRepository(Td.awaitAuthorizedSession().client)
            HandMerge.find(item) { query, cursors -> repository.mediaPage(item.chatId, cursors, query = query) }
        }.getOrDefault(emptyList())
    }
    val found = cards
    val actions = when {
        found == null -> listOf(MenuAction(s.commonLoading, TmIcons.Refresh) {})
        found.isEmpty() -> listOf(MenuAction(s.commonClose, TmIcons.Close, s.gridSameVideoNone, onSelect = onDismiss))
        else -> found.map { card ->
            val (label, detail) = sameVideoRow(card, s)
            MenuAction(label, TmIcons.Add, detail) {
                // On the app's scope: the menu goes at once and takes its own scope with it.
                App.backgroundScope.launch { val _ = runCatching { HandMerge.join(item, card, settings::correct) } }
                onJoined()
            }
        }
    }
    TvMenu(title = s.gridSameVideoPick, subtitle = rememberVideoName(item), actions = actions, onDismiss = onDismiss)
}
