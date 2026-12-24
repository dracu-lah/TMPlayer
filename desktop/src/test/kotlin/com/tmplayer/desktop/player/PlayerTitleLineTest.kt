package com.tmplayer.desktop.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import com.tmplayer.data.MediaItem
import com.tmplayer.online.MatchBasis
import com.tmplayer.online.MatchedMeta
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.MetaKind
import com.tmplayer.online.MetaProvider
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class PlayerTitleLineTest {

    private fun video(id: Long, fileName: String) = MediaItem(
        chatId = 7,
        messageId = id,
        fileId = 0,
        title = fileName,
        sizeBytes = 1,
        durationSec = 6000,
        mimeType = "video/mp4",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = 0,
        fileName = fileName,
        caption = "",
    )

    @Test
    fun theNextVideoNeverShowsTheLastOnesTitle() = runComposeUiTest {
        val dune = MatchedMeta(MetaInfo(MetaProvider.Tmdb, "1", MetaKind.Film, "Dune", 1984), MatchBasis.TitleAndYear)
        var item by mutableStateOf(video(1, "Dune.1984.mkv"))
        var line = ""
        var peeks = 0
        var draws by mutableStateOf(0)
        setContent {
            draws
            line = rememberPlayerTitle(
                item,
                null,
                peek = { peeks++; null },
                find = { if (it.messageId == 1L) dune else awaitCancellation() },
            ).text
        }
        waitForIdle()
        assertEquals("Dune (1984)", line)
        draws = 1
        waitForIdle()
        assertEquals(1, peeks)
        item = video(2, "Night.Train.2019.mkv")
        waitForIdle()
        assertEquals("Night Train (2019)", line)
    }
}
