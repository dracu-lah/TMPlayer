package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SplitPieces
import com.tmplayer.data.VersionChoices
import com.tmplayer.i18n.L
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.MetaKind
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.ui.components.BackdropSource
import com.tmplayer.ui.online.MetaState
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tv
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** A television's versions: the detail page's card from safe edge to safe edge, the count the same everywhere, the name where no logo is. */
@OptIn(ExperimentalTestApi::class)
class TvVersionsTest {

    @get:Rule
    val compose = createComposeRule()

    @After
    fun restore() {
        Motion.reduced = false
        OnlineMetadata.current = null
    }

    private fun file(id: Long, name: String, size: Long) = MediaItem(
        chatId = 7L, messageId = id, fileId = id.toInt(), title = name, sizeBytes = size, durationSec = 5_000,
        mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 1_700_000_000, fileName = name,
    )

    /** A cut video in two parts, its second part also listed alone, and a smaller copy: two versions. */
    private val item: MediaItem by lazy {
        val one = file(1, "Harbour.Notes.2024.1080p.mkv.001", 4_000_000_000)
        val two = file(2, "Harbour.Notes.2024.1080p.mkv.002", 3_000_000_000)
        val cut = SplitPieces.joined(listOf(one, two))
        cut.copy(versions = listOf(cut, two, file(3, "Harbour.Notes.2024.720p.mkv", 1_000_000_000)))
    }

    private fun detail(tvRow: Boolean, width: Int, height: Int) {
        Motion.reduced = true
        compose.setContent {
            CompositionLocalProvider(LocalTvRowOverride provides tvRow) {
                TmMaterialTheme(dark = true) {
                    Box(Modifier.size(width.dp, height.dp)) {
                        MediaDetailScreen(item = item, chatTitle = "Archive", watched = null, finished = false, rows = emptyList(), onClose = {}, onOpenItem = {})
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `the versions card runs from one safe edge to the other on a television`() {
        detail(tvRow = true, width = 960, height = 540)
        val row = compose.onNodeWithTag(DETAIL_VERSIONS_ROW_TAG).getUnclippedBoundsInRoot()
        assertEquals(Tv.SafeH.value, row.left.value, 1f)
        assertEquals(960f - Tv.SafeH.value, row.right.value, 1f)
    }

    @Test
    fun `the Home card, the detail page and the versions page say the same number`() {
        val two = L.detailVersions(2)
        assertEquals(two, L.detailVersions(com.tmplayer.data.VideoCopies.versionCount(item, allowed = null)))
        assertEquals(two, DetailRowFacts.of(item, item.title, null, false, s = L.messages).versions)
        assertEquals(2, VersionChoices.of(item.versions, currentId = item.id, allowed = null).rows.size)
        detail(tvRow = true, width = 960, height = 540)
        compose.onNodeWithText(two, substring = true).assertExists()
    }

    @Test
    fun `the versions page sets the title in type where there is no logo`() {
        val meta = MetaInfo(provider = com.tmplayer.online.MetaProvider.Tmdb, id = "1", kind = MetaKind.Film, title = "Harbour Notes")
        compose.setContent {
            TmMaterialTheme(dark = true) {
                Box(Modifier.size(960.dp, 540.dp)) {
                    TvCopiesPage(
                        source = BackdropSource(null, 0, com.tmplayer.ui.components.Cover("Harbour Notes", null, 0)),
                        title = "Harbour Notes",
                        meta = MetaState(meta, settled = true),
                        subtitle = L.detailVersions(2),
                        onClose = {},
                        list = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag(COPIES_TITLE_TAG, useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Harbour Notes").assertExists()
    }
}
