package com.tmplayer

import androidx.compose.runtime.saveable.SaverScope
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import org.junit.Assert.assertEquals
import org.junit.Test

/** A chat opened from a folder's page goes Back to that page, a restored process included. */
class ChatFromFolderBackTest {

    private val chat = ChatSummary(id = 7, title = "Chat", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel)

    private fun restored(screen: Screen): Screen? {
        val saved = with(ScreenSaver) { SaverScope { true }.save(screen) }
        return saved?.let { ScreenSaver.restore(it) }
    }

    @Test
    fun backFromAChatOfAFolderIsTheFolder() {
        assertEquals(Screen.Folder(3), (restored(Screen.Media(chat, folder = 3)) as Screen.Media).back)
    }

    @Test
    fun backFromAnyOtherChatIsTheChatsPage() {
        assertEquals(Screen.Chats, (restored(Screen.Media(chat)) as Screen.Media).back)
    }
}
