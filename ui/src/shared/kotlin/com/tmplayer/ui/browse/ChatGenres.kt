package com.tmplayer.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.tmplayer.data.LibraryIndex
import com.tmplayer.data.LibraryResult
import com.tmplayer.data.VideoFacets
import com.tmplayer.online.Genre
import com.tmplayer.ui.i18n.LocalStrings

/** What a chat's Sort and filter knows of its videos' genres. */
data class ChatGenres(val bits: Map<String, Long> = emptyMap(), val offered: List<Genre> = emptyList()) {
    /** [stored] without a genre that cannot be offered now, so a remembered pick never empties the chat. */
    fun effective(stored: VideoFacets): VideoFacets =
        if (stored.genre == null || offered.any { it.bit == stored.genre }) stored else stored.copy(genre = null)
}

/** [chatId]'s genres from the library on the device, under the same rules as the Genre chip. */
@Composable
fun rememberChatGenres(chatId: Long): ChatGenres {
    val s = LocalStrings.current
    val version by LibraryIndex.version.collectAsState()
    val held by produceState(ChatGenres(), chatId, version, s) {
        val (known, bits) = LibraryIndex.chatGenres(chatId)
        val counts = HashMap<Int, Int>()
        for (mask in bits.values) for (genre in Genre.entries) if (mask and (1L shl genre.bit) != 0L) counts[genre.bit] = (counts[genre.bit] ?: 0) + 1
        val result = LibraryResult.NONE.copy(known = known, withGenre = bits.size, genres = counts)
        value = ChatGenres(bits, genreChoices(result) { genreName(it, s) })
    }
    return held
}
