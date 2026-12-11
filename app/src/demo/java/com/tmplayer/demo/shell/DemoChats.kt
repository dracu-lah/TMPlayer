package com.tmplayer.demo.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.tmplayer.data.ChatSummary
import com.tmplayer.promo.PromoCatalog

/**
 * The chat list over a fixture's [chats], each with its picture from [pictures]. [folderIds] says
 * which account folders a chat sits in (none by default).
 */
@Composable
fun demoChats(
    chats: List<PromoCatalog.Chat>,
    pictures: PromoCatalog.Pictures,
    folderIds: (Long) -> List<Int> = { emptyList() },
): List<ChatSummary> = remember {
    chats.map { chat ->
        ChatSummary(chat.id, chat.title, chat.avatar?.let(pictures::bytes), 0, chat.kind, folderIds = folderIds(chat.id))
    }
}
