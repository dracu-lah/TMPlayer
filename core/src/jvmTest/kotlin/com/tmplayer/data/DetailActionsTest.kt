package com.tmplayer.data

import com.tmplayer.data.DetailAction.AddWatchLater
import com.tmplayer.data.DetailAction.CancelDownload
import com.tmplayer.data.DetailAction.Download
import com.tmplayer.data.DetailAction.InDownloads
import com.tmplayer.data.DetailAction.MarkUnwatched
import com.tmplayer.data.DetailAction.MarkWatched
import com.tmplayer.data.DetailAction.OpenChat
import com.tmplayer.data.DetailAction.OpenElsewhere
import com.tmplayer.data.DetailAction.Play
import com.tmplayer.data.DetailAction.RemoveDownload
import com.tmplayer.data.DetailAction.RemoveWatchLater
import com.tmplayer.data.DetailAction.Resume
import com.tmplayer.data.DetailAction.SaveToDownloads
import com.tmplayer.data.DetailAction.Share
import com.tmplayer.data.DetailAction.StartOver
import com.tmplayer.data.DetailAction.FixVideo
import com.tmplayer.data.DetailAction.JoinCopies
import com.tmplayer.data.DetailAction.SplitCopy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailActionsTest {

    /** The phone's grid: everything a platform can offer is on. */
    private val phoneGrid = DetailContext(canBeSaved = true, canHandOff = true, hasClipboard = true)

    @Test
    fun `a fresh video on the phone's grid`() {
        assertEquals(
            listOf(Play, DetailAction.SelectVideos, MarkWatched, Download),
            DetailActions.of(phoneGrid.copy(canSelect = true)),
        )
    }

    @Test
    fun `a saved position offers Resume and Start over in place of Play`() {
        val actions = DetailActions.of(phoneGrid.copy(resumeMs = 2_050_000))
        assertEquals(listOf(Resume, StartOver, MarkWatched), actions.take(3))
        assertFalse(Play in actions)
    }

    @Test
    fun `watched turns the mark around`() {
        val actions = DetailActions.of(phoneGrid.copy(finished = true))
        assertTrue(MarkUnwatched in actions)
        assertFalse(MarkWatched in actions)
    }

    @Test
    fun `a protected chat streams and nothing more`() {
        val restricted = phoneGrid.copy(canBeSaved = false, cached = true)
        val actions = DetailActions.of(restricted)
        assertEquals(listOf(Play, MarkWatched, DetailAction.DownloadNotAllowed), actions)
        assertTrue(actions.none(DetailActions::keepsACopy))
        // Watching state still works there, with a saved position.
        assertEquals(listOf(Resume, StartOver, MarkUnwatched, DetailAction.DownloadNotAllowed), DetailActions.of(restricted.copy(resumeMs = 1, finished = true)))
    }

    @Test
    fun `Download follows the version on the page`() {
        // The page turns to the chosen copy, so the line is that copy's: greyed for one, live for another.
        val copies = listOf(false, true, false).map { DetailActions.of(phoneGrid.copy(canBeSaved = it)) }
        assertEquals(listOf(DetailAction.DownloadNotAllowed, Download, DetailAction.DownloadNotAllowed), copies.map { list -> list.single { it == Download || it == DetailAction.DownloadNotAllowed } })
        // Kept or coming down already: that is what the page says, never the greyed button.
        assertFalse(DetailAction.DownloadNotAllowed in DetailActions.of(phoneGrid.copy(canBeSaved = false, copyInDownloads = true)))
        assertFalse(DetailAction.DownloadNotAllowed in DetailActions.of(phoneGrid.copy(canBeSaved = false, downloading = true)))
    }

    @Test
    fun `a copy kept before the chat was protected can still be removed, never shared`() {
        val actions = DetailActions.of(phoneGrid.copy(canBeSaved = false, inDownloads = true))
        assertEquals(listOf(Play, MarkWatched, InDownloads, RemoveDownload), actions)
    }

    @Test
    fun `downloaded on the phone offers removing, sharing and another app`() {
        assertEquals(
            listOf(Play, MarkWatched, InDownloads, RemoveDownload, Share, OpenElsewhere),
            DetailActions.of(phoneGrid.copy(inDownloads = true)),
        )
    }

    @Test
    fun `a default player other than TMPlayer keeps Play in TMPlayer right under Play`() {
        val external = DetailActions.of(phoneGrid.copy(externalDefault = true))
        assertEquals(listOf(Play, DetailAction.PlayInTmPlayer), external.take(2))
        val resuming = DetailActions.of(phoneGrid.copy(externalDefault = true, resumeMs = 5_000))
        assertEquals(listOf(Resume, StartOver, DetailAction.PlayInTmPlayer), resuming.take(3))
        // With TMPlayer as the player there is no way back to offer.
        assertFalse(DetailAction.PlayInTmPlayer in DetailActions.of(phoneGrid))
    }

    @Test
    fun `another app can take a video still coming down only where it can be streamed`() {
        val streaming = phoneGrid.copy(canStreamElsewhere = true)
        val actions = DetailActions.of(streaming)
        assertTrue(OpenElsewhere in actions)
        // Sharing a file needs the whole file; a stream is not a file to send.
        assertFalse(Share in actions)
        assertFalse(OpenElsewhere in DetailActions.of(phoneGrid))
        // Never for a chat that restricts saving, and never where nothing can be handed over.
        assertFalse(OpenElsewhere in DetailActions.of(streaming.copy(canBeSaved = false)))
        assertFalse(OpenElsewhere in DetailActions.of(streaming.copy(canHandOff = false)))
    }

    @Test
    fun `whole in the cache saves to Downloads rather than fetching`() {
        val actions = DetailActions.of(phoneGrid.copy(cached = true))
        assertTrue(SaveToDownloads in actions)
        assertFalse(Download in actions)
        assertTrue(Share in actions)
    }

    @Test
    fun `on the queue, the one download line is cancelling it`() {
        val actions = DetailActions.of(phoneGrid.copy(downloading = true, cached = true))
        assertTrue(CancelDownload in actions)
        assertFalse(Download in actions)
        assertFalse(SaveToDownloads in actions)
    }

    @Test
    fun `an up next card with no place still offers Remove from history`() {
        val card = DetailContext(canBeSaved = true, canRemoveFromHistory = true, inContinue = true)
        assertTrue(DetailAction.RemoveFromHistory in DetailActions.of(card))
        assertTrue(DetailAction.RemoveFromHistory !in DetailActions.of(card.copy(inContinue = false)))
    }

    @Test
    fun `the television has no other app and no clipboard`() {
        val tv = DetailContext(canBeSaved = true, inDownloads = true)
        assertEquals(listOf(Play, MarkWatched, InDownloads, RemoveDownload), DetailActions.of(tv))
    }

    @Test
    fun `outside the chat, Home and search offer the chat and no selecting`() {
        val home = DetailContext(canBeSaved = true, outsideChat = true)
        assertEquals(listOf(Play, MarkWatched, Download, OpenChat), DetailActions.of(home))
    }

    @Test
    fun `watch later sits beside the watched mark, restricted chats included`() {
        assertEquals(listOf(Play, MarkWatched, AddWatchLater, DetailAction.DownloadNotAllowed), DetailActions.of(DetailContext(canBeSaved = false, watchLater = false)))
        val saved = DetailActions.of(phoneGrid.copy(watchLater = true))
        assertEquals(listOf(Play, MarkWatched, RemoveWatchLater, Download), saved.take(4))
        assertFalse(DetailActions.keepsACopy(AddWatchLater))
    }

    @Test
    fun `a card still grouped after its years were kept apart can be split again`() {
        val base = DetailContext(canBeSaved = false, canCorrect = true)
        assertEquals(listOf(JoinCopies, SplitCopy, FixVideo), DetailActions.of(base.copy(grouped = true, unmerged = true, matched = true)).takeLast(3))
        assertEquals(listOf(JoinCopies, FixVideo), DetailActions.of(base.copy(unmerged = true, matched = true)).takeLast(2))
    }

    @Test
    fun `corrections come last, Fix this video after Not the same video, and none of them keeps a copy`() {
        val base = DetailContext(canBeSaved = false, canCorrect = true)
        assertEquals(listOf(Play, MarkWatched, DetailAction.DownloadNotAllowed, FixVideo), DetailActions.of(base))
        // One line whatever the match is: matched, turned down or never found.
        assertEquals(listOf(SplitCopy, FixVideo), DetailActions.of(base.copy(grouped = true, matched = true)).takeLast(2))
        assertEquals(listOf(JoinCopies, FixVideo), DetailActions.of(base.copy(separated = true, wrongMatch = true)).takeLast(2))
        assertEquals(DetailActions.of(base.copy(matched = true)), DetailActions.of(base.copy(wrongMatch = true)))
        assertFalse(DetailActions.of(DetailContext(canBeSaved = true)).contains(FixVideo))
        assertFalse(listOf(SplitCopy, JoinCopies, FixVideo).any(DetailActions::keepsACopy))
    }

    @Test
    fun `the report lives inside Fix this video, so an inbox adds no line of its own`() {
        val base = DetailContext(canBeSaved = true, canCorrect = true)
        assertEquals(DetailActions.of(base), DetailActions.of(base.copy(canReportTitle = true)))
        assertEquals(1, DetailActions.of(base.copy(canReportTitle = true, matched = true, grouped = true)).count { it == FixVideo })
        // Where nothing can be corrected (a screen that would not redraw), there is no sheet either.
        assertFalse(DetailActions.of(DetailContext(canBeSaved = true, canReportTitle = true)).contains(FixVideo))
        // It sends names, never a copy of the video: a chat that restricts saving still gets it.
        assertTrue(DetailActions.of(base.copy(canBeSaved = false, canReportTitle = true)).contains(FixVideo))
    }

    @Test
    fun `another copy kept says so and offers no second download`() {
        val actions = DetailActions.of(phoneGrid.copy(grouped = true, copyInDownloads = true))
        assertTrue(InDownloads in actions)
        assertFalse(Download in actions)
        assertFalse(SaveToDownloads in actions)
        // The copy that is kept is removed from its own page, not from this one's.
        assertFalse(RemoveDownload in actions)
        // Nothing of this file is here to hand over.
        assertFalse(Share in actions)
    }

    @Test
    fun `this file kept or coming down wins over another copy kept`() {
        assertEquals(
            listOf(InDownloads, RemoveDownload),
            DetailActions.of(phoneGrid.copy(inDownloads = true, copyInDownloads = true)).filter { it == InDownloads || it == RemoveDownload },
        )
        val coming = DetailActions.of(phoneGrid.copy(downloading = true, copyInDownloads = true))
        assertTrue(CancelDownload in coming)
        assertFalse(InDownloads in coming)
    }

    @Test
    fun `a named list sits under Watch later, for a restricted chat too, and only where the panel offers it`() {
        assertEquals(listOf(Play, MarkWatched, AddWatchLater, DetailAction.AddToList, DetailAction.DownloadNotAllowed), DetailActions.of(DetailContext(canBeSaved = false, watchLater = false, lists = true)))
        assertFalse(DetailAction.AddToList in DetailActions.of(DetailContext(canBeSaved = true)))
        assertFalse(DetailActions.keepsACopy(DetailAction.AddToList))
    }

    @Test
    fun `Report is last, only where the platform reports, and in a restricted chat too`() {
        assertFalse(DetailAction.Report in DetailActions.of(phoneGrid))
        val actions = DetailActions.of(phoneGrid.copy(canReport = true, canCorrect = true))
        assertEquals(DetailAction.Report, actions.last())
        assertEquals(listOf(Play, MarkWatched, DetailAction.DownloadNotAllowed, DetailAction.Report), DetailActions.of(phoneGrid.copy(canBeSaved = false, canReport = true)))
        assertFalse(DetailActions.keepsACopy(DetailAction.Report))
    }

    @Test
    fun `the demo keeps Report but leaves out Share, Open elsewhere, Save to gallery, Copy link and comments`() {
        val full = phoneGrid.copy(inDownloads = true, canExport = true, comments = 3, canStreamElsewhere = true, canReport = true, canCorrect = true)
        val real = DetailActions.of(full)
        assertTrue(Share in real && OpenElsewhere in real && DetailAction.ExportCopy in real && DetailAction.CommentVideos in real)
        val demo = DetailActions.of(full.copy(demo = true))
        assertTrue(DetailAction.Report in demo)
        assertFalse(FixVideo in demo)
        assertTrue(FixVideo in DetailActions.of(full))
        assertTrue(demo.none { it in setOf(Share, OpenElsewhere, DetailAction.ExportCopy, DetailAction.CommentVideos, DetailAction.CopyLink) })
    }

    @Test
    fun `in the demo a saved clip has no Remove and one coming down offers Stop`() {
        val saved = DetailActions.of(phoneGrid.copy(inDownloads = true, demo = true))
        assertTrue(DetailAction.InDownloads in saved)
        assertFalse(DetailAction.RemoveDownload in saved)
        assertTrue(DetailAction.RemoveDownload in DetailActions.of(phoneGrid.copy(inDownloads = true)))
        assertTrue(DetailAction.CancelDownload in DetailActions.of(phoneGrid.copy(downloading = true, demo = true)))
    }

    @Test
    fun `a paused download offers Resume beside Cancel, a running one Cancel alone`() {
        val held = DetailActions.of(phoneGrid.copy(downloading = true, downloadHeld = true))
        assertEquals(held.indexOf(DetailAction.CancelDownload) - 1, held.indexOf(DetailAction.ResumeDownload))
        assertFalse(DetailAction.ResumeDownload in DetailActions.of(phoneGrid.copy(downloading = true)))
        assertFalse(DetailAction.ResumeDownload in DetailActions.of(phoneGrid.copy(downloadHeld = true)))
    }

    @Test
    fun `the held menu, page by line`() {
        val list = DetailContext(canBeSaved = true, canSelect = true, watchLater = false, lists = true, canHandOff = true, canStreamElsewhere = true)
        val rows = listOf(
            "chat grid" to (list to "Play,SelectVideos,MarkWatched,AddWatchLater,AddToList,Download,OpenElsewhere"),
            "history, part way" to (list.copy(resumeMs = 5_000, canRemoveFromHistory = true, outsideChat = true) to
                "Resume,SelectVideos,MarkWatched,AddWatchLater,AddToList,Download,RemoveFromHistory|StartOver,OpenElsewhere,OpenChat"),
            "watch later" to (list.copy(watchLater = true, outsideChat = true) to
                "Play,SelectVideos,MarkWatched,RemoveWatchLater,AddToList,Download|OpenElsewhere,OpenChat"),
            "restricted chat, and a kids profile on it" to (list.copy(canBeSaved = false) to "Play,SelectVideos,MarkWatched,AddWatchLater,AddToList"),
            "home" to (DetailContext(canBeSaved = true, watchLater = false, outsideChat = true) to "Play,MarkWatched,AddWatchLater,Download,OpenChat"),
        )
        for ((page, row) in rows) {
            val (context, expected) = row
            // Details is the menu's own line.
            val menu = DetailActions.heldMenu(DetailActions.of(context), own = 1)
            val got = menu.main.joinToString(",") { it.name } + menu.more.joinToString(",") { it.name }.let { if (it.isEmpty()) "" else "|$it" }
            assertEquals(page, expected, got)
        }
        val restricted = DetailActions.of(list.copy(canBeSaved = false, cached = true))
        assertTrue(restricted.none(DetailActions::keepsACopy))
        assertFalse(listOf(Download, Share, DetailAction.CopyLink).any { it in restricted })
    }

    @Test
    fun `a paused download keeps Resume and Cancel on the held menu's download line, not under More`() {
        val held = DetailContext(
            canBeSaved = true, canSelect = true, watchLater = false, lists = true, canHandOff = true,
            canStreamElsewhere = true, outsideChat = true, downloading = true, downloadHeld = true,
        )
        val menu = DetailActions.heldMenu(DetailActions.of(held), own = 1)
        assertTrue(menu.main.containsAll(listOf(DetailAction.ResumeDownload, DetailAction.CancelDownload)))
        assertTrue(DetailActions.beforePageRemove(DetailAction.ResumeDownload))
    }

    @Test
    fun `a held menu reads in three groups and never steps back`() {
        fun group(vararg actions: DetailAction, want: Int) =
            actions.forEach { assertEquals("$it", want, DetailActions.heldGroup(it)) }
        group(DetailAction.Resume, DetailAction.Play, DetailAction.SelectVideos, want = 0)
        group(
            DetailAction.MarkWatched, DetailAction.MarkUnwatched, DetailAction.AddWatchLater, DetailAction.RemoveWatchLater,
            DetailAction.AddToList, DetailAction.Download, DetailAction.DownloadNotAllowed, DetailAction.SaveToDownloads,
            DetailAction.InDownloads, DetailAction.RemoveDownload, DetailAction.ResumeDownload, DetailAction.CancelDownload,
            want = 1,
        )
        group(DetailAction.RemoveFromHistory, DetailAction.StartOver, DetailAction.Share, DetailAction.Report, want = 2)
        for (own in listOf(0, 8)) {
            val menu = DetailActions.heldMenu(DetailAction.entries, own)
            val groups = (menu.main + menu.more).map(DetailActions::heldGroup)
            assertEquals(groups.sorted(), groups)
        }
    }
}
