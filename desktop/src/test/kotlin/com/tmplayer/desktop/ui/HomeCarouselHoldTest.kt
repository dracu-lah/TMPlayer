package com.tmplayer.desktop.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.data.AccountStamp
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ShelfEntry
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the desktop carousel holds while New releases leads it, and for how long ([heldWhileLed]). */
@OptIn(ExperimentalTestApi::class)
class HomeCarouselHoldTest {

    private fun entry(name: String, id: Long, chat: Long) = ShelfEntry.File(
        MediaItem(
            chatId = chat, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 900_000_000, durationSec = 6_000,
            mimeType = "video/mp4", thumbnailFileId = 1, miniThumbnail = null, date = id.toInt(), fileName = name,
        ),
    )

    private val open = entry("Quiet Harbour 2026.mkv", 1, chat = 1)
    private val private = entry("Salt Road 2026.mkv", 2, chat = 2)
    private val other = entry("Night Train 2026.mkv", 3, chat = 3)
    private val newer = entry("Paper Kite 2026.mkv", 4, chat = 1)

    private fun row(vararg entries: ShelfEntry) =
        HomeRow.Recent(entries.toList(), loaded = true, starredOnly = false, lead = entries.toList())

    private fun picks(vararg entries: ShelfEntry) = entries.map(::FeaturedPick)

    private class Shown(
        var row: HomeRow.Recent,
        var decided: List<FeaturedPick>?,
    )

    /** One visit to Home after another: [visit] makes a new composition, [change] updates the one up. */
    private fun visits(body: (visit: (Shown, AccountStamp) -> List<FeaturedPick>?, change: (Shown) -> List<FeaturedPick>?) -> Unit) =
        runComposeUiTest {
            var at by mutableStateOf(0)
            var state by mutableStateOf<Pair<Shown, AccountStamp>?>(null)
            var got: List<FeaturedPick>? = null
            var first: List<List<FeaturedPick>?> = emptyList()
            setContent {
                val now = state ?: return@setContent
                key(at) {
                    got = heldWhileLed(now.first.row, null, now.first.decided, now.second)
                    first = first + listOf(got)
                }
            }
            var profile = AccountStamp(1, "a")
            body(
                { shown, stamp ->
                    profile = stamp
                    first = emptyList()
                    at++
                    state = shown to stamp
                    waitForIdle()
                    first.first()
                },
                { shown ->
                    state = shown to profile
                    waitForIdle()
                    got
                },
            )
        }

    private val mine = AccountStamp(1, "a")

    private fun ids(pages: List<FeaturedPick>?) = pages?.map { it.item.messageId }

    @Test
    fun `no page of the last visit stands after a profile switch, a kids lock or a hidden chat`() = visits { visit, _ ->
        visit(Shown(row(open, private), picks(private, open)), mine)
        // Another profile, its lookups not answered yet.
        assertEquals(null, visit(Shown(row(other), null), AccountStamp(2, "b")))
        visit(Shown(row(open, private), picks(private, open)), mine)
        // The kids lock turned on, or the chat hidden: its row is built without it.
        assertEquals(null, visit(Shown(row(open), null), mine))
    }

    @Test
    fun `a page the row has dropped goes at once, though the last fill still names it`() = visits { visit, change ->
        visit(Shown(row(open, private), picks(private, open)), mine)
        assertEquals(listOf(1L), ids(change(Shown(row(open), picks(private, open)))))
        assertEquals(listOf(1L), ids(change(Shown(row(open), null))))
    }

    @Test
    fun `nothing to feature passes through, as with Posters and details turned off`() = visits { visit, change ->
        visit(Shown(row(open), picks(open)), mine)
        assertEquals(emptyList<Long>(), ids(change(Shown(row(open), emptyList()))))
    }

    @Test
    fun `the next visit takes the new fill, and a visit keeps its pages in place`() = visits { visit, change ->
        visit(Shown(row(open), picks(open)), mine)
        assertEquals(listOf(1L, 4L), ids(change(Shown(row(newer, open), picks(newer, open)))))
        assertEquals(listOf(4L, 1L), ids(visit(Shown(row(newer, open), picks(newer, open)), mine)))
    }
}
